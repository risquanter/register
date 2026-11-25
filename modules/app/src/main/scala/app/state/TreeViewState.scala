package app.state

import com.raquo.laminar.api.L.*

import scala.scalajs.js

import app.core.ZJS.*
import app.core.RequestFailure
import com.risquanter.register.domain.data.{MitigationSelection, RiskTree}
import com.risquanter.register.domain.data.iron.{BranchChoice, CommitHash, MitigationId, NodeId, TreeId, UserId, WorkspaceKeySecret}
import com.risquanter.register.domain.data.iron.HexColor.HexColor
import com.risquanter.register.http.endpoints.WorkspaceTreeEndpoints
import com.risquanter.register.http.responses.{LECNodeSeries, TreeStructureResponse, TreeSummaryResponse}

/** Reactive state for viewing server-persisted risk trees.
  *
  * Owns the data lifecycle for the tree-list and selected tree structure,
  * plus UI navigation state (expand/collapse/select).
  *
  * The card's grid and the LEC spec are delegated to `LECChartState`.
  *
  * Views receive this as a constructor argument (ADR-019 Pattern 2).
  *
  * Extends workspace lifecycle/tree endpoint traits to access workspace-scoped Tapir endpoint
  * definitions for ZJS bridge calls.
  *
  * @param keySignal          Read-only signal providing the active workspace key.
  * @param treeListState      The shared, branch-keyed tree-list owner (one per
  *                           app, `Main`). This class reads its own branch's
  *                           slice and forwards refresh requests, so a
  *                           mutation seen through any view refreshes the one
  *                           list every view reads.
  * @param userIdAccessor     Returns the current user identity (None in capability-only mode).
  * @param activeBranchSignal This tab's active branch (BranchChoice) — BranchBar.
  *                           A signal, not just a pull accessor: this class owns the
  *                           "branch changed, re-fetch the list and whatever tree is
  *                           selected" reactivity internally (mirrors `LECChartState`'s
  *                           internal `unsafeWindowOwner` subscription) so every consumer
  *                           of this state gets current data on a branch switch without
  *                           having to remember to wire that reload themselves.
  * @param atSignal           The commit the reads are pinned to; `None` is the head.
  * @param userPalette        Palette family for checked nodes, passed through to
  *                           `LECChartState` and read by the card for the tint
  *                           of its boxes. A signal so the family follows this
  *                           slot's own palette (`CompareSlotState.palette` /
  *                           `CompareState.baselinePalette`) — the tree
  *                           highlights match the slot's curve family.
  * @param branchDisplay      Renders a `BranchChoice` as its display name for
  *                           `chartOrigin` (legend origin lines). Injected as a
  *                           function so this state layer doesn't import the
  *                           component that owns the naming; `None` keeps
  *                           legends one-line.
  */
final class TreeViewState(
  keySignal: StrictSignal[Option[WorkspaceKeySecret]],
  treeListState: TreeListState,
  userIdAccessor: () => Option[UserId.Authenticated],
  activeBranchSignal: StrictSignal[BranchChoice],
  atSignal: StrictSignal[Option[CommitHash]],
  val userPalette: Signal[Vector[HexColor]],
  branchDisplay: Option[BranchChoice => String]
) extends WorkspaceTreeEndpoints:

  private def branchAccessor(): BranchChoice = activeBranchSignal.now()
  private def atAccessor(): Option[CommitHash] = atSignal.now()

  // A rewind (pin change) re-reads the selected tree at the new pin and
  // re-fetches the grid's curves there, WITHOUT clearing the checked boxes — so the
  // same curves scrub back and forth through history (nodes absent at the pin
  // drop via the `droppedSelections` notice and return on moving forward).
  // Distinct from a branch/tree switch, which clears the checked boxes.
  atSignal.changes.foreach(_ => rewindReload())(using unsafeWindowOwner)

  // Set by a caller (DesignView) immediately before it reverts the active branch
  // itself (a declined confirm dialog) — suppresses exactly that one echo so the
  // revert doesn't trigger a redundant reload that could clobber what the caller
  // just chose to keep. Cleared automatically after being consumed once.
  private val suppressNextReloadVar: Var[Boolean] = Var(false)
  def suppressNextReload(): Unit = suppressNextReloadVar.set(true)

  activeBranchSignal.changes.foreach { branch =>
    if suppressNextReloadVar.now() then
      suppressNextReloadVar.set(false)
    else
      // ensureLoaded, not refresh: switching back to an already-fetched
      // branch shows its cached list instantly; only a never-fetched branch
      // costs a request. Mutations keep the cache honest via
      // `TreeListState.refresh` (see loadTreeList / TreeBuilderView).
      treeListState.ensureLoaded(branch)
      reloadAfterSwitch()
  }(using unsafeWindowOwner)

  // A workspace key appearing for the first time (bootstrap via Create, or a
  // returning session's URL key) means this instance's branch needs its first
  // real fetch — a caller's own onMountCallback-driven `ensureTreeListLoaded()`
  // (e.g. TreeListView) races the key not existing yet at that mount and
  // silently no-ops. TreeListState's own key subscription already re-fetches
  // main; this covers an instance sitting on a scenario branch at that moment.
  keySignal.changes.collect { case Some(_) => () }.foreach { _ =>
    treeListState.ensureLoaded(branchAccessor())
    reloadAfterSwitch()
  }(using unsafeWindowOwner)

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
    * scope and the stale overrides. The fetch pipeline writes it. */
  val structure: StrictSignal[LoadState[TreeStructureResponse]] = structureVar.signal

  /** The tree of `structure`. */
  val selectedTree: StrictSignal[LoadState[RiskTree]] = selectedTreeVar.signal

  /** What started a tree request. */
  private enum LoadOrigin:
    /** A tree switch, a branch switch, a key appearing: the boxes were cleared. */
    case Switch
    /** A move of the history slider: the grid is kept as it is. */
    case Rewind
    /** The refresh button: the grid is kept to the nodes the answer holds. */
    case Refresh

  // Not written directly by `loadTreeStructure`/`deselectTree`: driven from
  // the EventBus-fed `flatMapSwitch` pipeline below. A newer load or a
  // deselect drops the subscription to whatever the previous request was
  // still doing, so a stale response can never land after a newer request
  // has started, regardless of which round trip finishes first. A request
  // carries what started it and its answer carries that back, so a
  // superseded request takes its origin with it.
  private val treeTrigger =
    new EventBus[Option[() => EventStream[Either[RequestFailure, (LoadOrigin, TreeStructureResponse)]]]]

  // A refresh's answer first keeps the card's checked boxes, expanded rows and
  // selected row to the nodes the reloaded tree holds. Then the tree is
  // written. Idempotency guard: `Var.set` doesn't dedupe by value, and
  // consumers of `selectedTree` recompute on every set; only write on a real
  // change. The tree is written before the structure, so a reader of the
  // structure finds its tree already current.
  loadStatePipeline(treeTrigger.events).foreach { loaded =>
    loaded match
      case LoadState.Loaded((LoadOrigin.Refresh, response)) =>
        val ids = response.tree.nodes.map(_.id).toSet
        chartState.keepTo(ids)
        expandedNodes.update(_.intersect(ids))
        selectedNodeId.update(_.filter(ids.contains))
      case _ => ()
    val v    = loaded.map((_, response) => response)
    val tree = v.map(_.tree)
    if selectedTreeVar.now() != tree then selectedTreeVar.set(tree)
    if structureVar.now() != v then structureVar.set(v)
  }(using unsafeWindowOwner)

  // A curve read whose columns name a mitigation waits for the tree, because
  // the request may name only the mitigations the tree holds. Once the tree is
  // loaded the grid's curves are read. A tree read that failed fails the
  // curves with it, so the chart shows that failure and no curve of the tree
  // read before.
  structure.changes.foreach {
    case LoadState.Loaded(_) =>
      if LECChartState.namesMitigation(chartState.currentRequest) then chartState.reloadCurrentCurves()
    case LoadState.Failed(failure) => chartState.failCurves(failure)
    case LoadState.Idle | LoadState.Loading => ()
  }(using unsafeWindowOwner)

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
    keySignal, selectedTreeId.signal, selectedTree, userIdAccessor, branchAccessor, atAccessor,
    userPalette, chartOrigin)

  /** The mitigations the user columns name that the tree at this revision
    * does not hold. */
  val absentSelected: Signal[Set[MitigationId]] =
    chartState.grid.combineWith(selectedTree).map {
      case (grid, LoadState.Loaded(tree)) =>
        val held = tree.mitigations.map(_.id).toSet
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
  /** Node → hex colour map for chart curves and tree highlights (read-only). */
  def nodeColorMap: Signal[Map[NodeId, HexColor]] = chartState.nodeColorMap
  /** Vega-Lite spec lifecycle for the LEC chart (read-only). */
  def specSignal: Signal[LoadState[js.Dynamic]] = chartState.specSignal

  /** Commit a manual colour override for a node's chart curve. */
  def setColorOverride(nodeId: NodeId, hex: HexColor): Unit = chartState.setColorOverride(nodeId, hex)
  /** Remove the manual colour override for a node (revert to auto). */
  def clearColorOverride(nodeId: NodeId): Unit = chartState.clearColorOverride(nodeId)
  /** Temporarily preview a colour for a node (live swatch hover). */
  def setPreview(nodeId: NodeId, hex: HexColor): Unit = chartState.setPreview(nodeId, hex)
  /** Clear the transient preview (swatch hover ended or picker closed). */
  def clearPreview(): Unit = chartState.clearPreview()

  // ── Actions ───────────────────────────────────────────────────

  /** Force-refresh this branch's tree list (mutation just landed, or the
    * user clicked refresh/retry). Supersedes an in-flight fetch for the
    * same branch; other branches are untouched. */
  def loadTreeList(): Unit =
    treeListState.refresh(branchAccessor())

  /** Fetch this branch's tree list only if it isn't already loaded or in
    * flight — the mount-time entry point (TreeListView). */
  def ensureTreeListLoaded(): Unit =
    treeListState.ensureLoaded(branchAccessor())

  /** Emit only the structure fetch at the current (branch, pin) — no chart,
    * expand, or node-selection resets. Shared by `loadTreeStructure` (after
    * its resets) and `reloadKeepingGrid` (which keeps the grid's checked
    * boxes). The answer carries `origin` back. */
  private def emitStructureFetch(id: TreeId, origin: LoadOrigin): Unit =
    keySignal.now() match
      case Some(key) =>
        treeTrigger.emit(Some(() =>
          getWorkspaceTreeStructureEndpoint((userIdAccessor(), key, id, branchAccessor(), atAccessor()))
            .toOutcomeEventStream
            .map(_.map(origin -> _))
        ))
      case None => ()

  /** Fetch the full tree structure for the given id, resetting UI + chart
    * state — the path of a tree switch and a branch switch. The grid's
    * checked boxes go, because the nodes they name may not be in what is
    * loaded next, and its columns stay. */
  def loadTreeStructure(id: TreeId): Unit =
    expandedNodes.set(Set.empty)
    selectedNodeId.set(None)
    chartState.reset()
    emitStructureFetch(id, LoadOrigin.Switch)

  /** The selected tree read again after its branch changed or the workspace
    * key appeared, as a switch: the checked boxes go. No-op when no tree is
    * selected. */
  private def reloadAfterSwitch(): Unit =
    selectedTreeId.now().foreach(loadTreeStructure)

  /** Re-read the selected tree and re-fetch the grid's curves, preserving the
    * grid. Where a column names a mitigation the curves wait for the tree
    * read, which the structure subscription above reads them for; the tree
    * still loaded is the one read before. No-op when no tree is selected. */
  private def reloadKeepingGrid(origin: LoadOrigin): Unit =
    selectedTreeId.now().foreach(emitStructureFetch(_, origin))
    if !LECChartState.namesMitigation(chartState.currentRequest) then chartState.reloadCurrentCurves()

  /** Pin change (history slider): the selected tree and its curves at the new
    * pin. */
  private def rewindReload(): Unit =
    reloadKeepingGrid(LoadOrigin.Rewind)

  /** Select a tree by id — sets `selectedTreeId` and triggers structure fetch. */
  def selectTree(id: TreeId): Unit =
    selectedTreeId.set(Some(id))
    loadTreeStructure(id)

  /** Reload the selected tree and its curves, keeping the card's grid on the
    * nodes the reloaded tree holds. No-op when no tree is selected. */
  def refreshSelectedTree(): Unit =
    reloadKeepingGrid(LoadOrigin.Refresh)

  /** Clear the tree selection entirely — id, loaded structure, and chart
    * state with its whole grid, which must be cleared together. No-op when
    * no tree is selected. */
  def deselectTree(): Unit =
    selectedTreeId.now() match
      case Some(_) =>
        selectedTreeId.set(None)
        // Resolves the pipeline to Idle and supersedes any in-flight load.
        treeTrigger.emit(None)
        chartState.reset()
        chartState.clearGrid()
      case None => ()

  def toggleExpanded(nodeId: NodeId): Unit =
    expandedNodes.update { nodes =>
      if nodes.contains(nodeId) then nodes - nodeId else nodes + nodeId
    }

  def selectNode(nodeId: NodeId): Unit =
    selectedNodeId.set(Some(nodeId))

  /** Expand the tree to reveal all given nodes.
    *
    * For each node, adds its entire ancestor path to `expandedNodes`.
    * Additive — preserves existing expand/collapse state.
    */
  def expandToRevealNodes(nodeIds: Set[NodeId]): Unit =
    selectedTree.now() match
      case LoadState.Loaded(tree) =>
        val ancestors = nodeIds.flatMap(tree.index.ancestorPath)
        expandedNodes.update(_ ++ ancestors)
      case _ => ()
