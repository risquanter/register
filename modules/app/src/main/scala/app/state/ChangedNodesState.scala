package app.state

import com.raquo.laminar.api.L.*

import app.core.ZJS.*
import app.core.*
import com.risquanter.register.domain.data.iron.{BranchChoice, CommitHash, NodeId, TreeId, UserId, WorkspaceKeySecret}
import com.risquanter.register.http.endpoints.WorkspaceTreeEndpoints
import com.risquanter.register.http.responses.{ChangedNodesResponse, ChangedNodesStatus}

/** Reactive state for the content-hash changed-nodes comparison between the
  * tab's active branch and the compared branch — feeds the ✎ markers on the
  * compare card's tree view. The compared branch's own LEC curves are NOT here:
  * the compare card's own `TreeViewState`/`LECChartState` instance fetches them,
  * exactly like the tab's own chart state does for the active branch.
  */
final class ChangedNodesState(
  keySignal: StrictSignal[Option[WorkspaceKeySecret]],
  userIdAccessor: () => Option[UserId.Authenticated]
) extends WorkspaceTreeEndpoints:

  // Not written directly by `loadDiff`/`reset`: driven from the EventBus-fed
  // `flatMapSwitch` pipeline below (`ZJS.loadStatePipeline`). A new call to
  // either method drops the subscription to whatever the previous request
  // was still doing, so a stale response can never land after a newer
  // request has started, regardless of which round trip finishes first.
  // Same mechanism as `AnalyzeQueryState`'s outcome pipeline.
  val diffResult: Var[LoadState[ChangedNodesResponse]] = Var(LoadState.Idle)

  /** A request still waiting for the workspace key, or `None` for a reset. The
    * key is sampled when the ask is emitted, so a caller observing another
    * signal never reads it outside the graph. */
  private val diffAsks =
    new EventBus[Option[WorkspaceKeySecret => () => EventStream[Either[RequestFailure, ChangedNodesResponse]]]]

  // The sole writer samples the Var it wrote, to skip an equal write: callers
  // fire on every emission of a combined signal, `Var.set` emits even when the
  // value is unchanged, and an unguarded write would rebuild `AnalyzeView`'s
  // Vega chart for a change that never happened. An ask with no key settles at
  // Idle.
  ZJS.loadStatePipeline(
    diffAsks.events.withCurrentValueOf(keySignal).map((ask, key) => ask.zip(key).map((a, k) => a(k)))
  ).withCurrentValueOf(diffResult.signal).foreach { (v, held) =>
    if held != v then diffResult.set(v)
  }(using unsafeWindowOwner)

  /** Fetch the changed nodes for `treeId` between `activeBranch@activeAt` and
    * `compareBranch@compareAt`. Each `at` is `None` at the live head and
    * `Some(commit)` when that side's history slider is rewound — the compare
    * card rewound against the baseline at head is the past-vs-current view. */
  def loadDiff(
    treeId: TreeId,
    activeBranch: BranchChoice,
    activeAt: Option[CommitHash],
    compareBranch: BranchChoice,
    compareAt: Option[CommitHash]
  ): Unit =
    diffAsks.emit(Some(key => () =>
      getChangedNodesEndpoint((
        userIdAccessor(), key, treeId,
        activeBranch, activeAt,
        compareBranch, compareAt
      )).toOutcomeEventStream
    ))

  /** Also supersedes an in-flight fetch, if one was still running. */
  def reset(): Unit =
    diffAsks.emit(None)

  /** Nodes with a non-`"identical"` status — empty (not an error) for any
    * non-`"ok"` `status`, mirroring the service's own missing-tree semantics
    * (a tree missing on one or both sides has nothing to mark as changed).
    */
  val changedNodeIds: Signal[Set[NodeId]] = diffResult.signal.map(ChangedNodesState.deriveChangedNodeIds)

object ChangedNodesState:
  /** Pure derivation extracted from `changedNodeIds` so it's testable without
    * a Laminar `Var`/`Signal` harness. */
  def deriveChangedNodeIds(result: LoadState[ChangedNodesResponse]): Set[NodeId] = result match
    case LoadState.Loaded(ChangedNodesResponse(ChangedNodesStatus.Ok(entries))) =>
      entries.filter(_.status.differs).map(_.nodeId).toSet
    case _ => Set.empty
