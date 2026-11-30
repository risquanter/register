package app.state

import com.raquo.laminar.api.L.*

import app.core.ZJS.*
import app.core.RequestFailure
import com.risquanter.register.domain.data.iron.{BranchChoice, UserId, WorkspaceKeySecret}
import com.risquanter.register.http.endpoints.WorkspaceLifecycleEndpoints
import com.risquanter.register.http.responses.{ScenarioSummaryResponse, TreeSummaryResponse}

/** The workspace's tree lists, one per branch — genuinely shared server
  * state, the same ownership argument as `ScenarioListState`: which trees
  * exist on a branch doesn't change meaning depending on which view is
  * looking. A single instance is constructed once (`Main`) and consumed by
  * every `TreeViewState`, so a mutation through Design's builder refreshes
  * the one list Analyze is also reading — the stale-Analyze-list bug this
  * class exists to close.
  *
  * Keyed by `BranchChoice`, the single internal branch spelling: each
  * branch's list has its own entry and its own request pipeline,
  * so a fetch for one branch can never overwrite another branch's list, and
  * a newer fetch for the same branch supersedes the older one
  * (`ZJS.loadStatePipeline` per branch — same shape as `ScenarioListState`).
  *
  * The map is exposed only as per-branch read-only slices (`listFor`); all
  * writes go through `refresh`/`ensureLoaded`/`seedMain` and the internal
  * subscriptions below.
  *
  * @param keySignal      Read-only signal providing the active workspace key.
  * @param scenarios      The shared scenario list (`ScenarioListState.scenarios`)
  *                       — drives pruning of entries for deleted scenarios.
  * @param userIdAccessor Returns the current user identity (None in capability-only mode).
  */
final class TreeListState(
  keySignal: StrictSignal[Option[WorkspaceKeySecret]],
  scenarios: StrictSignal[LoadState[List[ScenarioSummaryResponse]]],
  userIdAccessor: () => Option[UserId.Authenticated] = () => None
) extends WorkspaceLifecycleEndpoints:

  private val byBranchVar: Var[Map[BranchChoice, LoadState[List[TreeSummaryResponse]]]] =
    Var(Map.empty)

  /** One branch's list as a signal — a branch with no entry has simply never
    * been fetched and reads as `Idle`. Distinct, because every write to the
    * map emits and downstream views react to `.changes`: an equal list, or a
    * write to another branch's entry, reaches no consumer. */
  def listFor(branch: Signal[BranchChoice]): Signal[LoadState[List[TreeSummaryResponse]]] =
    branch.combineWith(byBranchVar.signal).map((b, m) => m.getOrElse(b, LoadState.Idle)).distinct

  // One lazily-created trigger bus + pipeline per branch. The pipeline is the
  // per-branch supersede boundary: emitting a new request (or a reset) makes
  // `flatMapSwitch` drop whatever the previous request for THAT branch was
  // still doing, while other branches' in-flight fetches are untouched.
  // Single-threaded JS — a plain mutable map is safe here.
  private val triggers = collection.mutable.Map.empty[
    BranchChoice,
    EventBus[RequestTrigger[Either[RequestFailure, List[TreeSummaryResponse]]]]
  ]

  private def busFor(branch: BranchChoice) =
    triggers.getOrElseUpdate(branch, {
      val bus = new EventBus[RequestTrigger[Either[RequestFailure, List[TreeSummaryResponse]]]]
      loadStatePipeline(bus.events).foreach(storeResult(branch))(using unsafeWindowOwner)
      bus
    })

  /** One pipeline emission → the map, applied to the map as it is at the
    * write. `Idle` (a reset, or the workspace-sentinel failure) removes the
    * entry instead of storing it — "missing = Idle" is the map's invariant,
    * and storing Idle would resurrect entries the pruning/clear subscriptions
    * below just removed. An equal write is absorbed by `listFor`.
    */
  private def storeResult(branch: BranchChoice)(v: LoadState[List[TreeSummaryResponse]]): Unit =
    byBranchVar.update(m => v match
      case LoadState.Idle => m - branch
      case _              => m.updated(branch, v)
    )

  // A refresh or an ensure-loaded call emits its branch, and the workspace key
  // and the map are sampled with it, so a call from an observer of another
  // signal never reads either outside the graph.
  private val refreshAsks = new EventBus[BranchChoice]
  private val ensureAsks  = new EventBus[BranchChoice]

  refreshAsks.events.withCurrentValueOf(keySignal).foreach {
    case (branch, Some(key)) =>
      busFor(branch).emit(Some(() =>
        listWorkspaceTreesEndpoint((userIdAccessor(), key, branch)).map(_.trees).toOutcomeEventStream
      ))
    case (_, None) => ()
  }(using unsafeWindowOwner)

  ensureAsks.events.withCurrentValueOf(byBranchVar.signal).foreach { (branch, m) =>
    m.get(branch) match
      case Some(LoadState.Loaded(_)) | Some(LoadState.Loading) => ()
      case _                                                   => refreshAsks.emit(branch)
  }(using unsafeWindowOwner)

  /** Fetch `branch`'s tree list unconditionally, superseding any still-running
    * fetch for the same branch. No-op if no workspace is active. Call after a
    * mutation on `branch`, or for an explicit user refresh. */
  def refresh(branch: BranchChoice): Unit = refreshAsks.emit(branch)

  /** Fetch `branch`'s list only if it isn't already Loaded or in flight —
    * the mount/branch-switch entry point. Several consumers asking for the
    * same branch at startup (both views' TreeListView mounts, plus each
    * TreeViewState's own key subscription) collapse to one request instead
    * of the historical three; switching back to an already-fetched branch
    * shows its cached list instantly. */
  def ensureLoaded(branch: BranchChoice): Unit = ensureAsks.emit(branch)

  /** Seed main's list from data already fetched elsewhere
    * (`WorkspaceState.preValidate`'s startup listing) so nobody re-requests
    * what that call just returned. An equal write is absorbed by `listFor`. */
  def seedMain(trees: List[TreeSummaryResponse]): Unit =
    byBranchVar.update(_.updated(BranchChoice.Main, LoadState.Loaded(trees)))

  // A workspace key change invalidates every cached list (they belong to the
  // old workspace). Resets are emitted into every existing bus FIRST so any
  // in-flight fetch for the old workspace is dropped by its pipeline and can
  // never land its stale list into the fresh map; then the map is cleared.
  // Main is re-fetched eagerly — every tab starts on main (ScenarioState) and
  // needs it immediately; scenario branches refill lazily via ensureLoaded.
  keySignal.changes.foreach { key =>
    triggers.values.foreach(_.emit(None))
    byBranchVar.set(Map.empty)
    key.foreach(_ => refresh(BranchChoice.Main))
  }(using unsafeWindowOwner)

  // Prune entries for scenarios that no longer exist — reacts to the shared
  // scenario list and samples its own map with it. Only a Loaded list is
  // trusted as evidence a branch is gone (Idle/Loading/Failed are not),
  // mirroring ScenarioState's branch-fallback subscription. The dropped
  // branch's bus also gets a reset so an in-flight fetch for it dies rather
  // than resurrecting the entry. Removing (not just emptying) the entry means
  // a later re-created scenario with the same name starts from Idle and
  // fetches fresh.
  scenarios.changes.withCurrentValueOf(byBranchVar.signal).foreach {
    case (LoadState.Loaded(list), m) =>
      val names = list.map(_.name).toSet
      val stale = m.keys.collect {
        case b @ BranchChoice.Scenario(name) if !names.contains(name) => b
      }.toSet
      if stale.nonEmpty then
        stale.foreach(b => triggers.get(b).foreach(_.emit(None)))
        byBranchVar.update(_.removedAll(stale))
    case _ => ()
  }(using unsafeWindowOwner)
