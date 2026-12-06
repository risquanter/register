package app.state

import com.raquo.laminar.api.L.*

import scala.scalajs.js

import app.chart.CurveKey
import app.core.ZJS.*
import app.core.RequestFailure
import com.risquanter.register.domain.data.{MitigationSelection, RiskTree}
import com.risquanter.register.domain.data.iron.{BranchChoice, CommitHash, MitigationId, NodeId, TreeId, UserId, WorkspaceKeySecret}
import com.risquanter.register.domain.data.iron.HexColor.HexColor
import com.risquanter.register.http.endpoints.WorkspaceTreeEndpoints
import com.risquanter.register.http.requests.LECCurvesMultiRequest
import com.risquanter.register.http.responses.{LECCurvesResponse, LECNodeSeries, TreeStructureResponse, TreeSummaryResponse}

/** Reactive state for viewing server-persisted risk trees.
  *
  * Owns the data lifecycle for the tree-list and selected tree structure,
  * plus UI navigation state (expand/collapse/select).
  *
  * The card's grid and the LEC spec are delegated to `LECChartState`.
  *
  * A tree request is built from the event that causes it, and takes the key,
  * the tree, the branch and the pin sampled with that event: a branch change,
  * the workspace key appearing, a move of the pin, a tree chosen for the card
  * from outside, a tree selected, and the refresh below.
  *
  * Views receive this as a constructor argument (ADR-019 Pattern 2).
  *
  * @param keySignal          Read-only signal providing the active workspace key.
  * @param treeListState      The shared, branch-keyed tree-list owner (one per
  *                           app, `Main`). This class reads its own branch's
  *                           slice and forwards refresh requests, so a
  *                           mutation seen through any view refreshes the one
  *                           list every view reads.
  * @param activeBranchSignal This tab's active branch (BranchChoice) — BranchBar.
  *                           This class re-reads the list and the selected
  *                           tree on a branch change, so every consumer of
  *                           this state gets current data on a branch switch
  *                           without wiring that reload itself.
  * @param atSignal           The commit the reads are pinned to; `None` is the head.
  * @param treeChoices        The tree chosen for the card from outside it, for a
  *                           comparison card: a tree to show, or none.
  * @param userPalette        Palette family for checked nodes, passed through to
  *                           `LECChartState` and read by the card for the tint
  *                           of its boxes. A signal so the family follows this
  *                           slot's own palette (`CompareSlotState.palette` /
  *                           `CompareState.baselinePalette`) — the grid's
  *                           cells match the slot's curve family.
  * @param branchDisplay      Renders a `BranchChoice` as its display name for
  *                           `chartOrigin` (legend origin lines). Injected as a
  *                           function so this state layer doesn't import the
  *                           component that owns the naming; `None` keeps
  *                           legends one-line.
  * @param sendStructure      Starts one tree read for a workspace, tree, branch and commit, and gives its answer.
  * @param sendCurves         Starts one curve request, passed through to `LECChartState`.
  */
final class TreeViewState(
  keySignal:          StrictSignal[Option[WorkspaceKeySecret]],
  treeListState:      TreeListState,
  activeBranchSignal: StrictSignal[BranchChoice],
  atSignal:           StrictSignal[Option[CommitHash]],
  treeChoices:        EventStream[Option[TreeId]],
  val userPalette:    Signal[Vector[HexColor]],
  branchDisplay:      Option[BranchChoice => String],
  sendStructure:      (WorkspaceKeySecret, TreeId, BranchChoice, Option[CommitHash])
                        => EventStream[Either[RequestFailure, TreeStructureResponse]],
  sendCurves:         (WorkspaceKeySecret, TreeId, LECCurvesMultiRequest, BranchChoice, Option[CommitHash])
                        => EventStream[Either[RequestFailure, LECCurvesResponse]]
):

  // Set by a caller (DesignView) immediately before it reverts the active branch
  // itself (a declined confirm dialog) — suppresses exactly that one echo so the
  // revert doesn't trigger a redundant reload that could clobber what the caller
  // just chose to keep. Cleared automatically after being consumed once.
  private val suppressNextReloadVar: Var[Boolean] = Var(false)
  def suppressNextReload(): Unit = suppressNextReloadVar.set(true)

  // ── Available trees (summary list) ────────────────────────────
  // This branch's slice of the shared, branch-keyed list — read-only; writes
  // go through TreeListState (`loadTreeList`/`ensureTreeListLoaded` below).
  val availableTrees: Signal[LoadState[List[TreeSummaryResponse]]] =
    treeListState.listFor(activeBranchSignal)

  // ── Selected tree (full structure with nodes) ─────────────────
  val selectedTreeId: Var[Option[TreeId]] = Var(None)

  private val structureVar: Var[LoadState[TreeStructureResponse]] = Var(LoadState.Idle)
  private val selectedTreeVar: Var[LoadState[RiskTree]] = Var(LoadState.Idle)

  /** The structure read as answered: the tree, each mitigation's resolved
    * scope and the stale overrides. The request pipeline writes it. */
  val structure: StrictSignal[LoadState[TreeStructureResponse]] = structureVar.signal

  /** The tree of `structure`. */
  val selectedTree: StrictSignal[LoadState[RiskTree]] = selectedTreeVar.signal

  // ── UI state (uses NodeId per ADR-001 §3) ─────────────────────
  val expandedNodes: Var[Set[NodeId]] = Var(Set.empty)
  val selectedNodeId: Var[Option[NodeId]] = Var(None)

  /** Legend origin line for this view's chart series — "branch · tree name",
    * degrading to the branch alone while the tree name hasn't loaded; None
    * when no `branchDisplay` function is configured (legends stay one-line).
    * The display function is injected (Main passes
    * `BranchBar.branchDisplayName`) so this state layer doesn't import the
    * component layer. Feeds the single chart's legend (via `chartState`),
    * the side-by-side panels, and the Overlay side labels. */
  val chartOrigin: Signal[Option[String]] =
    branchDisplay match
      case None => Val(None)
      case Some(display) =>
        activeBranchSignal.combineWith(selectedTree).map { (b, t) =>
          val branch = display(b)
          Some(t match
            case LoadState.Loaded(tree) => s"$branch · ${tree.name.value}"
            case _                      => branch)
        }

  // ── Chart state (delegated) ───────────────────────────────────
  val chartState: LECChartState = LECChartState(
    keySignal, selectedTreeId.signal, selectedTree, activeBranchSignal, atSignal,
    userPalette, chartOrigin, sendCurves)

  // ── Tree requests ─────────────────────────────────────────────

  /** What started a tree request. */
  private enum LoadOrigin:
    /** A tree switch, a branch switch, a key appearing: the boxes were cleared. */
    case Switch
    /** A move of the history slider: the grid is kept as it is. */
    case Rewind
    /** The refresh button: the grid is kept to the nodes the answer holds. */
    case Refresh

  /** What one tree request does: `None` clears the tree, and a request's
    * stream gives its answer with what started it. */
  private type TreeTrigger =
    RequestTrigger[Either[RequestFailure, (LoadOrigin, TreeStructureResponse)]]

  /** The read of `tree` with the values given, carrying `origin` back with its
    * answer. `None` sends nothing, because no workspace key is held. */
  private def readWith(
    key:    Option[WorkspaceKeySecret],
    tree:   TreeId,
    branch: BranchChoice,
    at:     Option[CommitHash],
    origin: LoadOrigin
  ): Option[TreeTrigger] =
    key.map(k => Some(() => sendStructure(k, tree, branch, at).map(_.map(origin -> _))))

  /** The requests the refresh sends. */
  private val clickRequests = new EventBus[TreeTrigger]

  /** The selected tree read again on the branch switched to, unless the switch
    * was suppressed. */
  private val branchChanged: EventStream[Option[TreeTrigger]] =
    activeBranchSignal.changes
      .withCurrentValueOf(suppressNextReloadVar.signal, selectedTreeId.signal, keySignal, atSignal)
      .map {
        case (_, true, _, _, _)                 => None
        case (branch, false, tree, key, at)     => tree.flatMap(readWith(key, _, branch, at, LoadOrigin.Switch))
      }

  /** The selected tree's first read once a workspace key appears. */
  private val keyAppeared: EventStream[Option[TreeTrigger]] =
    keySignal.changes.collect { case Some(key) => key }
      .withCurrentValueOf(selectedTreeId.signal, activeBranchSignal, atSignal)
      .map((key, tree, branch, at) => tree.flatMap(readWith(Some(key), _, branch, at, LoadOrigin.Switch)))

  /** The selected tree read again at the pin moved to. */
  private val pinMoved: EventStream[Option[TreeTrigger]] =
    atSignal.changes
      .withCurrentValueOf(keySignal, selectedTreeId.signal, activeBranchSignal)
      .map((at, key, tree, branch) => tree.flatMap(readWith(key, _, branch, at, LoadOrigin.Rewind)))

  /** A tree chosen from outside: another tree is read, the tree held is kept,
    * and no tree clears the one held. */
  private val treeChosen: EventStream[Option[TreeTrigger]] =
    treeChoices
      .withCurrentValueOf(selectedTreeId.signal, keySignal, activeBranchSignal, atSignal)
      .map {
        case (Some(chosen), held, key, branch, at) if !held.contains(chosen) =>
          readWith(key, chosen, branch, at, LoadOrigin.Switch)
        case (None, Some(_), _, _, _) => Some(None)
        case _                        => None
      }

  /** The trees selected through `selectTree`. */
  private val treeSelections = new EventBus[TreeId]

  /** A selected tree read with the key, the branch and the pin as they are
    * when the selection is emitted. */
  private val treeSelected: EventStream[Option[TreeTrigger]] =
    treeSelections.events
      .withCurrentValueOf(keySignal, activeBranchSignal, atSignal)
      .map((tree, key, branch, at) => readWith(key, tree, branch, at, LoadOrigin.Switch))

  /** A request superseded by a newer one, or by a clear, takes its origin
    * with it, so a stale answer never lands after a newer request started.
    * A refresh's answer first keeps the card's checked boxes, expanded rows
    * and selected row to the nodes the reloaded tree holds. Then the tree is
    * written, before the structure, so a reader of the structure finds its
    * tree already current. The sole writer samples each Var it wrote, to skip
    * an equal write: consumers of `selectedTree` recompute on every set. */
  loadStatePipeline(
    EventStream.merge(branchChanged, keyAppeared, pinMoved, treeChosen, treeSelected)
      .collect { case Some(trigger) => trigger }
      .mergeWith(clickRequests.events)
  ).withCurrentValueOf(selectedTreeVar.signal, structureVar.signal).foreach { (loaded, heldTree, heldStructure) =>
    loaded match
      case LoadState.Loaded((LoadOrigin.Refresh, response)) =>
        val ids = response.tree.index.nodes.keySet
        chartState.keepTo(ids)
        expandedNodes.update(_.intersect(ids))
        selectedNodeId.update(_.filter(ids.contains))
      case _ => ()
    val v    = loaded.map((_, response) => response)
    val tree = v.map(_.tree)
    if heldTree != tree then selectedTreeVar.set(tree)
    if heldStructure != v then structureVar.set(v)
  }(using unsafeWindowOwner)

  // ── What a switch resets ──────────────────────────────────────
  // Each cause above that switches the tree or the branch clears the rows'
  // state and the chart's boxes. These observers write state and send no
  // request.

  /** Clear the rows' state and the chart's checked boxes, for a switch: the
    * nodes they name may not be in what is loaded next. */
  private def resetForSwitch(): Unit =
    expandedNodes.set(Set.empty)
    selectedNodeId.set(None)
    chartState.reset()

  // ensureLoaded, not refresh: switching back to an already-fetched branch
  // shows its cached list instantly; only a never-fetched branch costs a
  // request. Mutations keep the cache honest via `TreeListState.refresh`.
  activeBranchSignal.changes
    .withCurrentValueOf(suppressNextReloadVar.signal, selectedTreeId.signal)
    .foreach {
      case (_, true, _) => suppressNextReloadVar.set(false)
      case (branch, false, tree) =>
        treeListState.ensureLoaded(branch)
        tree.foreach(_ => resetForSwitch())
    }(using unsafeWindowOwner)

  // A workspace key appearing for the first time (bootstrap via Create, or a
  // returning session's URL key) means this instance's branch needs its first
  // real fetch — a caller's own onMountCallback-driven `ensureTreeListLoaded()`
  // (e.g. TreeListView) races the key not existing yet at that mount and
  // silently no-ops. TreeListState's own key subscription already re-fetches
  // main; this covers an instance sitting on a scenario branch at that moment.
  keySignal.changes.collect { case Some(_) => () }
    .withCurrentValueOf(activeBranchSignal, selectedTreeId.signal)
    .foreach { (branch, tree) =>
      treeListState.ensureLoaded(branch)
      tree.foreach(_ => resetForSwitch())
    }(using unsafeWindowOwner)

  // A tree chosen from outside is selected with a switch's resets, and no tree
  // empties the chart's whole grid with the selection.
  treeChoices
    .withCurrentValueOf(selectedTreeId.signal)
    .foreach {
      case (Some(chosen), held) if !held.contains(chosen) =>
        selectedTreeId.set(Some(chosen))
        resetForSwitch()
      case (None, Some(_)) =>
        selectedTreeId.set(None)
        chartState.reset()
        chartState.clearGrid()
      case _ => ()
    }(using unsafeWindowOwner)

  /** The mitigations the user columns name that the tree at this revision
    * does not hold. */
  val absentSelected: Signal[Set[MitigationId]] =
    chartState.grid.combineWith(selectedTree).map {
      case (grid, LoadState.Loaded(tree)) =>
        val held = tree.mitigationIds
        grid.userColumns.values
          .flatMap(selection => SelectionEdit.present(selection, held).toOption.fold(Set.empty)(_._2))
          .toSet
      case _ => Set.empty
    }.distinct

  // ── Convenience accessors (preserve call-site compatibility) ──
  // Read-only signals — views should never .set() chart state directly.
  // The grid changes through `chartState`'s edits (ADR-019: the owner
  // changes its state).
  /** Each requested selection's curves as answered (read-only). Vega-Lite spec built client-side. */
  def curveCache: Signal[LoadState[Map[MitigationSelection, Map[NodeId, LECNodeSeries]]]] = chartState.curveCache.signal
  /** Curve → hex colour map for the chart and the grid's cells (read-only). */
  def curveColorMap: Signal[Map[CurveKey, HexColor]] = chartState.curveColorMap
  /** Vega-Lite spec lifecycle for the LEC chart (read-only). */
  def specSignal: Signal[LoadState[js.Dynamic]] = chartState.specSignal

  /** Commit a picked colour for one curve. */
  def setColorOverride(curve: CurveKey, hex: HexColor): Unit = chartState.setColorOverride(curve, hex)
  /** Remove the colour picked for a curve (revert to auto). */
  def clearColorOverride(curve: CurveKey): Unit = chartState.clearColorOverride(curve)
  /** Temporarily preview a colour for a curve (live swatch hover). */
  def setPreview(curve: CurveKey, hex: HexColor): Unit = chartState.setPreview(curve, hex)
  /** Clear the transient preview (swatch hover ended or picker closed). */
  def clearPreview(): Unit = chartState.clearPreview()

  // ── Actions ───────────────────────────────────────────────────

  /** Force-refresh this branch's tree list (mutation just landed, or the
    * user clicked refresh/retry). Supersedes an in-flight fetch for the
    * same branch; other branches are untouched. The branch is read as it is
    * when the mutation landed or the user clicked. */
  def loadTreeList(): Unit =
    treeListState.refresh(activeBranchSignal.now())

  /** Fetch this branch's tree list only if it isn't already loaded or in
    * flight — the mount-time entry point (TreeListView). The branch is read
    * as it is at the mount. */
  def ensureTreeListLoaded(): Unit =
    treeListState.ensureLoaded(activeBranchSignal.now())

  /** Select a tree by id, with a switch's resets, and read it. The key, the
    * branch and the pin are sampled when the selection is emitted, so a
    * handler that switches the branch before it selects reads on the branch
    * switched to. */
  def selectTree(id: TreeId): Unit =
    selectedTreeId.set(Some(id))
    resetForSwitch()
    treeSelections.emit(id)

  /** Reload the selected tree and its curves, keeping the card's grid on the
    * nodes the reloaded tree holds. Where a column names a mitigation the
    * curves wait for the tree read. No-op when no tree is selected. The tree,
    * the key, the branch and the pin are read as they are at the click. */
  def refreshSelectedTree(): Unit =
    selectedTreeId.now()
      .flatMap(readWith(keySignal.now(), _, activeBranchSignal.now(), atSignal.now(), LoadOrigin.Refresh))
      .foreach(clickRequests.emit)
    chartState.refreshCurves()

  def toggleExpanded(nodeId: NodeId): Unit =
    expandedNodes.update { nodes =>
      if nodes.contains(nodeId) then nodes - nodeId else nodes + nodeId
    }

  def selectNode(nodeId: NodeId): Unit =
    selectedNodeId.set(Some(nodeId))

  /** Expand `tree` to reveal all given nodes.
    *
    * For each node, adds its entire ancestor path to `expandedNodes`.
    * Additive — preserves existing expand/collapse state.
    */
  def expandToRevealNodes(tree: RiskTree, nodeIds: Set[NodeId]): Unit =
    expandedNodes.update(_ ++ nodeIds.flatMap(tree.index.ancestorPath))

object TreeViewState extends WorkspaceTreeEndpoints:
  /** The send the app uses: the workspace tree endpoint, called as the user
    * `userIdAccessor` returns when the send starts. */
  def overHttp(
    userIdAccessor: () => Option[UserId.Authenticated]
  ): (WorkspaceKeySecret, TreeId, BranchChoice, Option[CommitHash])
       => EventStream[Either[RequestFailure, TreeStructureResponse]] =
    (key, tree, branch, at) =>
      getWorkspaceTreeStructureEndpoint((userIdAccessor(), key, tree, branch, at)).toOutcomeEventStream
