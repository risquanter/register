package app.state

import com.raquo.laminar.api.L.*

import app.core.ZJS.*
import com.risquanter.register.domain.data.iron.{UserId, WorkspaceKeySecret}
import com.risquanter.register.http.endpoints.ScenarioEndpoints
import com.risquanter.register.http.responses.ScenarioSummaryResponse

/** The workspace's actual scenario list — genuinely shared server state, not
  * per-view, the same way `WorkspaceState`'s key isn't per-view: it doesn't
  * change meaning depending on which view is looking at it. A single
  * `ScenarioListState` is constructed once (`Main`) and passed to every
  * `ScenarioState` instance, so a scenario created or deleted through any
  * one view's `ScenarioState.create`/`delete` is immediately visible through
  * every other instance's `scenarios` too — there is one list, not a copy
  * per view that could fall out of sync.
  *
  * `scenarios` is exposed read-only (`StrictSignal`, not `Var`) — the only
  * way to change it is `refresh()`, called internally by this class and by
  * `ScenarioState.create`/`delete` after their own mutation completes. There
  * is no public `Var` a holder could write to directly and silently
  * desync every other instance from what the server actually has.
  *
  * @param keySignal      Read-only signal providing the active workspace key.
  * @param userIdAccessor Returns the current user identity (None in capability-only mode).
  */
final class ScenarioListState(
  keySignal: StrictSignal[Option[WorkspaceKeySecret]],
  userIdAccessor: () => Option[UserId.Authenticated]
) extends ScenarioEndpoints:

  private val scenariosVar: Var[LoadState[List[ScenarioSummaryResponse]]] = Var(LoadState.Idle)

  val scenarios: StrictSignal[LoadState[List[ScenarioSummaryResponse]]] = scenariosVar.signal

  /** The most recent Loaded list, held across the Loading (and any Failed)
    * states a `refresh()` cycles `scenarios` through. Branch-picking
    * `<select>`s render their option lists from this: options built from
    * `scenarios` directly empty out during every refresh, and a removed
    * `<option>` drops the browser's native selection even though the backing
    * Var still holds the value — the select then shows its placeholder until
    * the Var itself next emits. Consumers that need *evidence* a scenario is
    * gone (deletion pruning) must keep reading `scenarios` and trust only
    * `Loaded`. */
  val lastLoadedScenarios: StrictSignal[List[ScenarioSummaryResponse]] = {
    val v: Var[List[ScenarioSummaryResponse]] = Var(Nil)
    // The sole writer samples the Var it wrote, to skip an equal write: the
    // branch selects rebuild their options on every set.
    scenariosVar.signal.changes.map(_.toOption).collect { case Some(list) => list }
      .withCurrentValueOf(v.signal)
      .foreach { (list, held) => if held != list then v.set(list) }(using unsafeWindowOwner)
    v.signal
  }

  // Refreshes route through `ZJS.loadStatePipeline` rather than a direct
  // `loadInto`: `create()`/`delete()` both call `refresh()`, so two fetches
  // can be in flight at once, and with `loadInto` the older response could
  // resolve last and overwrite the newer list — a stale list that predates a
  // just-created scenario would then trip every `ScenarioState`'s
  // branch-fallback subscription and silently kick the creating view off the
  // branch it just switched to. The pipeline's `flatMapSwitch` drops the
  // superseded request instead. The sole writer samples the Var it wrote, to
  // skip an equal write: `Var.set` emits even when the value is unchanged, and
  // downstream subscriptions (the branch fallbacks) react to `.changes`.
  //
  // A refresh emits a request still waiting for the workspace key, and the key
  // is sampled with it, so a refresh called from an observer of another signal
  // never reads the key outside the graph.
  private val refreshAsks = new EventBus[Unit]

  loadStatePipeline(
    refreshAsks.events.withCurrentValueOf(keySignal).collect { case Some(key) =>
      Some(() => listScenariosEndpoint((userIdAccessor(), key)).map(_.scenarios).toOutcomeEventStream)
    }
  ).withCurrentValueOf(scenariosVar.signal).foreach { (v, held) =>
    if held != v then scenariosVar.set(v)
  }(using unsafeWindowOwner)

  /** Fetch the workspace's scenario list. No-op if no workspace is active.
    * A newer refresh supersedes any still-running one. */
  def refresh(): Unit = refreshAsks.emit(())

  // A workspace key appearing for the first time (bootstrap via Create, or a
  // returning session's URL key) means `scenarios` needs its first real
  // fetch — a caller's own onMountCallback-driven `refresh()` (e.g.
  // BranchBar.toolbar, BranchBar.picker) races the key not existing yet at
  // that mount and silently no-ops (the `None` case above).
  keySignal.changes.collect { case Some(_) => () }.foreach { _ => refresh() }(using unsafeWindowOwner)
