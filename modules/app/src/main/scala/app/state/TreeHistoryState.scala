package app.state

import com.raquo.laminar.api.L.*

import app.core.ZJS.*
import app.core.*
import com.risquanter.register.domain.data.iron.{BranchChoice, PositiveInt, TreeId, UserId, WorkspaceKeySecret}
import com.risquanter.register.http.endpoints.WorkspaceTreeEndpoints
import com.risquanter.register.http.responses.{TreeHistoryResponse, TreeHistoryEntry}

/** Reactive state for one (tree, branch)'s commit history — the stop list a
  * `HistorySlider` renders. Entries are oldest-first, as `getHistory` returns
  * them (commit-DAG ancestry order), so they map directly to the slider's
  * left-to-right fill with no reordering. The compared branch's own curves and
  * changed-node markers live in its `LECChartState`/`ChangedNodesState`; this
  * holds only the history axis.
  */
final class TreeHistoryState(
  keySignal: StrictSignal[Option[WorkspaceKeySecret]],
  userIdAccessor: () => Option[UserId.Authenticated] = () => None
) extends WorkspaceTreeEndpoints:

  // Not written directly by `loadHistory`/`reset`: driven from the EventBus-fed
  // `flatMapSwitch` pipeline below, so a stale response can never land after a
  // newer request has started. Same mechanism as `ChangedNodesState`.
  val history: Var[LoadState[TreeHistoryResponse]] = Var(LoadState.Idle)

  /** A request still waiting for the workspace key, or `None` for a reset. The
    * key is sampled when the ask is emitted, so a caller observing another
    * signal never reads it outside the graph. */
  private val historyAsks =
    new EventBus[Option[WorkspaceKeySecret => () => EventStream[Either[RequestFailure, TreeHistoryResponse]]]]

  // The sole writer reads the Var it wrote, to skip an equal write: callers
  // fire on every emission of a combined signal, `Var.set` emits even when the
  // value is unchanged, and an unguarded write would rebuild the slider for a
  // change that never happened. An ask with no key settles at Idle.
  ZJS.loadStatePipeline(
    historyAsks.events.withCurrentValueOf(keySignal).map((ask, key) => ask.zip(key).map((a, k) => a(k)))
  ).foreach { v =>
    if history.now() != v then history.set(v)
  }(using unsafeWindowOwner)

  /** Fetch `treeId`'s commit history on `branch` (oldest-first, most recent `n`). */
  def loadHistory(treeId: TreeId, branch: BranchChoice, n: PositiveInt = WorkspaceTreeEndpoints.DefaultHistoryLimit): Unit =
    historyAsks.emit(Some(key => () =>
      getTreeHistoryEndpoint((userIdAccessor(), key, treeId, branch, n)).toOutcomeEventStream
    ))

  /** Also supersedes an in-flight fetch, if one was still running. */
  def reset(): Unit =
    historyAsks.emit(None)

  /** Oldest-first commit stops for the slider; empty for any non-loaded state. */
  val commits: Signal[List[TreeHistoryEntry]] = history.signal.map(TreeHistoryState.deriveCommits)

object TreeHistoryState:
  /** Pure derivation extracted from `commits` so it's testable without a
    * Laminar `Var`/`Signal` harness. */
  def deriveCommits(result: LoadState[TreeHistoryResponse]): List[TreeHistoryEntry] = result match
    case LoadState.Loaded(resp) => resp.entries
    case _                      => Nil
