package app.state

import zio.ZIO
import com.raquo.laminar.api.L.*

import app.core.{LocalProblem, ViewFailure}
import app.core.ZJS.*
import com.risquanter.register.domain.data.iron.{BranchChoice, UserId, WorkspaceKeySecret, ScenarioName}
import com.risquanter.register.http.endpoints.ScenarioEndpoints
import com.risquanter.register.http.requests.{CreateScenarioRequest, ScenarioSourceDto}
import com.risquanter.register.http.responses.{ScenarioResponse, ScenarioSummaryResponse}

/** Per-view active-branch selection, used by `BranchBar`. Design and Analyze
  * each construct their own instance —
  * "which branch is this view's own context" is exactly the part that must
  * differ between them.
  *
  * The workspace's actual scenario *list* is not this class's own state —
  * it lives in `listState: ScenarioListState`, a single instance shared by
  * every `ScenarioState` (see that class's doc for why the list isn't
  * per-view the way `activeBranch` is). `create`/`delete` here still perform
  * the mutation (they need this instance's own `keySignal`/`activeBranch`),
  * but hand the resulting refresh to `listState` — the shared list is never
  * written to directly by more than one code path.
  *
  * `activeBranch` is per-tab, in-memory only — `BranchChoice.Main` is the
  * default — and is never persisted to the URL or storage,
  * the same choice already made for `TreeViewState.selectedTreeId`: a page
  * refresh or a link opened in a new tab starts back on main, which is the
  * safe default, not data loss (nothing server-side depends on this value).
  *
  * @param keySignal      Read-only signal providing the active workspace key.
  * @param listState      Shared scenario list — see `ScenarioListState`.
  * @param userIdAccessor Returns the current user identity (None in capability-only mode).
  */
final class ScenarioState(
  keySignal: StrictSignal[Option[WorkspaceKeySecret]],
  listState: ScenarioListState,
  userIdAccessor: () => Option[UserId.Authenticated]
) extends ScenarioEndpoints:

  /** This view's branch context — one internal spelling, no bare Option. */
  val activeBranch: Var[BranchChoice] = Var(BranchChoice.Main)

  /** Read-only view of the shared scenario list — see `ScenarioListState`. */
  def scenarios: StrictSignal[LoadState[List[ScenarioSummaryResponse]]] = listState.scenarios

  /** The last Loaded list, held across refresh cycles — what branch-picking
    * `<select>`s build their options from (see `ScenarioListState`). */
  def lastLoadedScenarios: StrictSignal[List[ScenarioSummaryResponse]] = listState.lastLoadedScenarios

  /** Fetch the workspace's scenario list. No-op if no workspace is active. */
  def refresh(): Unit = listState.refresh()

  /** Switch this view's active branch. */
  def switchTo(choice: BranchChoice): Unit =
    activeBranch.set(choice)

  /** Each emission says which scenarios no longer exist. This view falls back
    * to main when its own branch is one of them. The active branch is sampled
    * with the emission, so no observer reads it outside the graph. */
  private val scenariosGone = new EventBus[ScenarioName.ScenarioName => Boolean]

  scenariosGone.events.withCurrentValueOf(activeBranch.signal).foreach {
    case (gone, BranchChoice.Scenario(current)) if gone(current) => activeBranch.set(BranchChoice.Main)
    case _                                                       => ()
  }(using unsafeWindowOwner)

  // Falls back to main if this view's active branch disappears from the
  // shared list — whether deleted through this view or any other. Reacts
  // only to `listState.scenarios`, the external signal that actually
  // invalidates the value, never to `activeBranch`'s own changes — so this
  // can't race a caller's own `switchTo` (ADR-019 Pattern 6). `Loaded` only:
  // Idle/Loading/Failed aren't confirmation the branch is actually gone.
  listState.scenarios.changes.foreach {
    case LoadState.Loaded(list) =>
      val names = list.map(_.name).toSet
      scenariosGone.emit(name => !names.contains(name))
    case _ => ()
  }(using unsafeWindowOwner)

  /** Create a scenario, forked from `forkOf` (`None` = main's current head).
    * On success: refreshes the shared list and switches this view to the
    * new branch. Every other `ScenarioState` instance sees the new scenario
    * via the same shared list, independent of this switch.
    */
  def create(
    name: ScenarioName.ScenarioName,
    forkOf: Option[ScenarioName.ScenarioName],
    submitState: Var[SubmitState[ScenarioResponse]]
  ): Unit =
    // The key as it is at the user's submit, which is the workspace they acted in.
    keySignal.now() match
      case None =>
        submitState.set(SubmitState.Failed(LocalProblem.NoActiveWorkspace))
      case Some(key) =>
        submitState.set(SubmitState.Submitting)
        // forkOf None = fork from main's head; Some(n) = fork from scenario n's
        // head. Forking from a commit (ScenarioSourceDto.Commit) is not offered here.
        val source = forkOf.fold[ScenarioSourceDto](ScenarioSourceDto.Branch(BranchChoice.Main))(n =>
          ScenarioSourceDto.Branch(BranchChoice.Scenario(n)))
        createScenarioEndpoint((userIdAccessor(), key, CreateScenarioRequest(name, source)))
          .tap(response => ZIO.succeed {
            submitState.set(SubmitState.Success(response))
            listState.refresh()
            switchTo(BranchChoice.Scenario(response.name))
          })
          .tapError(f => ZIO.succeed(submitState.set(SubmitState.Failed(f))))
          .runJs

  /** Delete a scenario via its compare-and-set precondition. Fetches the
    * head fresh right before deleting — rather than trusting the shared
    * list's last loaded value — so a delete clicked immediately after
    * `create()` (before that create's own refresh has resolved) still finds
    * the just-created scenario and its real head, instead of silently
    * no-op'ing against a stale or still-loading list. No-op if the scenario
    * is already gone by the time the fresh fetch resolves.
    *
    * Resets this instance's own `activeBranch` synchronously, in the same
    * success callback, if it was pointing at the branch just deleted — this
    * instance knows for certain the branch is gone; it doesn't need to wait
    * on the separate list refresh below to find out. The `listState.refresh()`
    * call is still what lets *every other* `ScenarioState` instance's own
    * branch-fallback subscription (above) notice the deletion — that path is
    * necessarily async (another instance only learns about it by observing
    * the shared list), but this instance's own knowledge shouldn't depend on
    * that refresh succeeding. A failure is held in `deleteFailure`, which the
    * scenario's row in the menu renders.
    */
  def delete(name: ScenarioName.ScenarioName): Unit =
    // The key as it is at the user's click, which is the workspace they acted in.
    keySignal.now() match
      case None => ()
      case Some(key) =>
        deleteFailure.set(None)
        listScenariosEndpoint((userIdAccessor(), key))
          .flatMap { fresh =>
            fresh.scenarios.find(_.name == name) match
              case Some(s) =>
                deleteScenarioEndpoint((userIdAccessor(), key, name, s.head))
                  .tap(_ => ZIO.succeed {
                    scenariosGone.emit(_ == name)
                    listState.refresh()
                  })
              // Already gone, deleted elsewhere: refresh so the stale row goes too.
              case None => ZIO.succeed(listState.refresh())
          }
          .tapError(f => ZIO.succeed(deleteFailure.set(Some((name, f)))))
          .runJs

  /** The scenario whose delete failed last, and why; cleared when a delete starts. */
  val deleteFailure: Var[Option[(ScenarioName.ScenarioName, ViewFailure)]] = Var(None)
