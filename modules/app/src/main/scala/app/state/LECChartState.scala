package app.state

import com.raquo.laminar.api.L.*

import scala.scalajs.js
import zio.prelude.Validation

import app.chart.{CardPalette, ColorAssigner, CurveKey, GridColumn, KeptChart, LECSpecBuilder, UserColumn}
import app.chart.ColorAssigner.CurveColorKey
import app.core.ZJS.*
import app.core.{LocalProblem, RequestFailure, ViewFailure}
import com.risquanter.register.domain.data.{RiskTree, LECNodeCurve, MitigationSelection}
import com.risquanter.register.domain.data.iron.{BranchChoice, CommitHash, MitigationId, NodeId, TreeId, UserId, WorkspaceKeySecret}
import com.risquanter.register.domain.data.iron.HexColor.HexColor
import com.risquanter.register.domain.errors.ValidationError
import com.risquanter.register.http.endpoints.WorkspaceAnalysisEndpoints
import com.risquanter.register.http.requests.{CurveValuationRequest, LECCurvesMultiRequest}
import com.risquanter.register.http.responses.{LECCurvesResponse, LECNodeSeries, TreeStructureResponse}

/** One card's chart state, separated from tree navigation.
  *
  * Owns the card's grid — its columns, the selection each states and the
  * nodes checked in each — and the curves fetched for it. The view changes the
  * grid only through the edits below, and a checked box past
  * `LECChartState.MaxCheckedNodes` is refused.
  *
  * Fetches through `lec-multi`, one valuation per distinct selection among
  * the columns holding a checked box. The Vega-Lite spec is built client-side from
  * the curves of the columns not hidden.
  *
  * A curve request is built from the event that causes it, and takes the key,
  * the tree, the branch and the pin sampled with that event: a change of what
  * the grid asks for, a tree read settling, a move of the pin, and the
  * refresh button.
  *
  * @param keySignal      Read-only signal providing the active workspace key.
  * @param selectedTreeId Signal for the currently selected tree ID.
  * @param selectedTree   Signal for the currently loaded tree structure.
  * @param structure      The structure read of the same tree, which holds
  *                       each mitigation's resolved scope.
  * @param branchSignal   The card's branch.
  * @param atSignal       The commit the reads are pinned to; `None` is the head.
  * @param userPalette    The card's palette. A signal: it follows this
  *                       slot's own palette (`CompareSlotState.palette` /
  *                       `CompareState.baselinePalette`), so the card's cells
  *                       and its curves in the Overlay chart have one colour.
  * @param origin         Second legend line of every series ("branch · tree").
  * @param sendCurves     Starts one curve request for a workspace, tree, request, branch and commit, and gives its answer.
  */
final class LECChartState(
  keySignal:      StrictSignal[Option[WorkspaceKeySecret]],
  selectedTreeId: StrictSignal[Option[TreeId]],
  selectedTree:   StrictSignal[LoadState[RiskTree]],
  structure:      Signal[LoadState[TreeStructureResponse]],
  branchSignal:   StrictSignal[BranchChoice],
  atSignal:       StrictSignal[Option[CommitHash]],
  userPalette:    Signal[CardPalette],
  origin:         Signal[Option[String]],
  sendCurves:     (WorkspaceKeySecret, TreeId, LECCurvesMultiRequest, BranchChoice, Option[CommitHash])
                    => EventStream[Either[RequestFailure, LECCurvesResponse]]
):

  // ── Grid state ────────────────────────────────────────────────
  private val gridVar: Var[CurveGrid] = Var(CurveGrid.empty)

  /** The card's grid. Changed only through the edits below. */
  val grid: StrictSignal[CurveGrid] = gridVar.signal

  /** The nodes the card's last query run matched, for the marks and the
    * matches highlight (set from AnalyzeView). A match holds a curve only
    * where its box is checked. */
  val satisfyingNodeIds: Var[Set[NodeId]] = Var(Set.empty)

  private val curvesPinnedVar: Var[Boolean] = Var(false)

  /** Whether the card's boxes hold against a run. */
  val curvesPinned: StrictSignal[Boolean] = curvesPinnedVar.signal

  /** Each requested selection's curves, by node, from the `lec-multi` answer.
    * Keyed by the selection each valuation repeats and by `NodeId`, matching
    * the domain types end-to-end (ADR-001 §3).
    *
    * Written only by the request pipeline below, so a new request or a reset
    * supersedes whatever the previous request was still doing and a stale
    * response can never overwrite a newer one. Same mechanism as
    * `ChangedNodesState.diffResult` and `TreeListState`.
    */
  val curveCache: Var[LoadState[Map[MitigationSelection, Map[NodeId, LECNodeSeries]]]] = Var(LoadState.Idle)

  /** Colours picked, each for one of a curve's two colours (mutated via
    * `setColorOverride`/`clearColorOverride`). */
  private val colorOverrides: Var[Map[CurveColorKey, HexColor]] = Var(Map.empty)

  /** Transient preview override for live swatch hover.
    * When `Some`, this temporarily replaces one of a curve's colours
    * without committing to `colorOverrides`.
    * Mutated via `setPreview`/`clearPreview`.
    */
  private val previewOverride: Var[Option[(CurveColorKey, HexColor)]] = Var(None)

  // ── Derived signals ───────────────────────────────────────────

  /** The picks with the live preview laid over them. */
  private val picks: Signal[Map[CurveColorKey, HexColor]] =
    colorOverrides.signal.combineWith(previewOverride.signal).map {
      case (overrides, Some((key, hex))) => overrides.updated(key, hex)
      case (overrides, None)             => overrides
    }.distinct

  /** The structure read last loaded. Kept while a reload is in flight,
    * because the curves drawn stay on screen. */
  private val lastStructure: Signal[Option[TreeStructureResponse]] =
    LECChartState.lastLoaded(structure)

  /** The checked leaves under a user column that have a mitigation on in
    * that column. */
  val mitigatedCurves: Signal[Set[(NodeId, UserColumn)]] =
    grid.combineWith(lastStructure)
      .map((g, s) => s.fold(Set.empty[(NodeId, UserColumn)])(LECChartState.mitigatedCurves(g, _)))
      .distinct

  /** The nodes checked in at least one column, distinct. */
  private val checkedNodes: Signal[Set[NodeId]] = grid.map(_.checkedNodes).distinct

  /** The nodes whose curves are rendered in the chart: the checked nodes. */
  // .distinct at the producer (on checkedNodes and on curveColorMap below), not
  // at each consumer: Var.set emits even when the value is unchanged, and every
  // consumer of these signals rebuilds something expensive (the Vega spec in
  // specSignal, AnalyzeView's combined overlay spec, per-row tree
  // styling). Deduplicating once here absorbs any no-op upstream write —
  // e.g. a query re-run writing an equal satisfyingNodeIds set — for all of
  // them.
  val visibleCurves: Signal[Set[NodeId]] = checkedNodes

  /** Checked nodes the tree at the pinned commit does not hold. Drives the
    * "not present at this point in time" notice; the chart omits them. */
  val droppedSelections: Signal[Set[NodeId]] =
    checkedNodes
      .combineWith(selectedTree)
      .map(LECChartState.deriveDropped)
      .distinct

  /** The nodes the card's last query run matched that hold a checked box. */
  val matchedDrawn: Signal[Set[NodeId]] =
    satisfyingNodeIds.signal.combineWith(checkedNodes).map(_.intersect(_)).distinct

  private val checkedCurves: Signal[Set[CurveKey]] = grid.map(_.checkedCurves).distinct

  /** Each drawn curve's colour in the chart and in its cell's control: its
    * mitigated colour while mitigated, its own colour otherwise. */
  val curveColorMap: Signal[Map[CurveKey, HexColor]] =
    checkedCurves
      .combineWith(mitigatedCurves, userPalette, picks)
      .map(ColorAssigner.assign)
      .distinct

  /** Each drawn curve's own colour, which its node cell's square shows and
    * edits whether or not the curve is mitigated. */
  val ownColorMap: Signal[Map[CurveKey, HexColor]] =
    checkedCurves
      .combineWith(userPalette, picks)
      .map((checked, palette, p) => ColorAssigner.assign(checked, Set.empty, palette, p))
      .distinct

  /** What the next curve request states, emitted only when it changes. */
  val requested: Signal[Map[GridColumn, (MitigationSelection, Set[NodeId])]] =
    grid.map(_.requested).distinct

  // ── Curve requests ────────────────────────────────────────────

  /** The requests the refresh button and the resets send. */
  private val clickRequests = new EventBus[LECChartState.CurvesTrigger]

  /** The request for the grid's request `asked`, read with the values given.
    * Nothing asked for clears the cache. A request this state cannot build
    * settles the cache as a failed form, with the refusals it was built with.
    * `None` sends nothing: no workspace or tree is selected, or a selection
    * names a mitigation and the tree is not loaded to check it against. */
  private def requestWith(
    asked:  Map[GridColumn, (MitigationSelection, Set[NodeId])],
    key:    Option[WorkspaceKeySecret],
    treeId: Option[TreeId],
    tree:   LoadState[RiskTree],
    branch: BranchChoice,
    at:     Option[CommitHash]
  ): Option[LECChartState.CurvesTrigger] =
    (key, treeId) match
      case _ if asked.isEmpty => Some(None)
      case (Some(k), Some(id)) =>
        LECChartState.requestFor(asked, LECChartState.heldBy(tree)).map { built =>
          Some(() =>
            built match
              case Left(problem)   => EventStream.fromValue(Left(problem), emitOnce = true)
              case Right(request)  => sendCurves(k, id, request, branch, at).map(_.map(LECChartState.curvesBySelection))
          )
        }
      case _ => None

  /** A change of what the grid asks for, once it has held for
    * `FetchDebounceMillis`. */
  private val askedChanged: EventStream[LECChartState.CurvesTrigger] =
    requested.changes.debounce(LECChartState.FetchDebounceMillis)
      .withCurrentValueOf(keySignal, selectedTreeId, selectedTree, branchSignal, atSignal)
      .map((asked, key, treeId, tree, branch, at) => requestWith(asked, key, treeId, tree, branch, at))
      .collect { case Some(trigger) => trigger }

  /** A tree read settling. A column naming a mitigation waits for the tree,
    * because the request may name only the mitigations the tree holds. A tree
    * read that failed fails the curves with it, so the chart shows that
    * failure and no curve of the tree read before. */
  private val treeSettled: EventStream[LECChartState.CurvesTrigger] =
    selectedTree.changes
      .withCurrentValueOf(requested, keySignal, selectedTreeId, branchSignal, atSignal)
      .map {
        case (tree @ LoadState.Loaded(_), asked, key, treeId, branch, at) if LECChartState.namesMitigation(asked) =>
          requestWith(asked, key, treeId, tree, branch, at)
        case (LoadState.Failed(failure), _, _, _, _, _) =>
          Some(Some(() => EventStream.fromValue(Left(failure), emitOnce = true)))
        case _ => None
      }
      .collect { case Some(trigger) => trigger }

  /** A move of the pin, which keeps the grid. A column naming a mitigation
    * waits for the tree read at the new pin. */
  private val pinMoved: EventStream[LECChartState.CurvesTrigger] =
    atSignal.changes
      .withCurrentValueOf(requested, keySignal, selectedTreeId, selectedTree, branchSignal)
      .map { (at, asked, key, treeId, tree, branch) =>
        if LECChartState.namesMitigation(asked) then None else requestWith(asked, key, treeId, tree, branch, at)
      }
      .collect { case Some(trigger) => trigger }

  // The sole writer samples the cache it wrote, to skip an equal write: Var.set
  // emits even when the value is unchanged, and an unguarded write would
  // rebuild the chart spec for a no-op.
  requestPipeline[
    Either[ViewFailure, Map[MitigationSelection, Map[NodeId, LECNodeSeries]]],
    LoadState[Map[MitigationSelection, Map[NodeId, LECNodeSeries]]]
  ](
    EventStream.merge(askedChanged, treeSettled, pinMoved, clickRequests.events),
    idle    = LoadState.Idle,
    loading = LoadState.Loading,
    settle  = {
      case Right(curves) => LoadState.Loaded(curves)
      case Left(failure) => LoadState.Failed(failure)
    }
  ).withCurrentValueOf(curveCache.signal).foreach { (v, held) =>
    if held != v then curveCache.set(v)
  }(using unsafeWindowOwner)

  /** The mitigations of the tree last loaded. Kept while a reload is in
    * flight, because the curves held were asked with them. */
  private val lastHeld: Signal[Set[MitigationId]] =
    LECChartState.lastLoaded(selectedTree).map(_.fold(Set.empty)(_.mitigationIds))

  /** The curves the card draws, per node, each with its column. Loading while
    * the curves held do not answer what the grid asks, so the chart on screen
    * stays until the answer arrives. */
  val drawnCurves: Signal[LoadState[Map[NodeId, List[(GridColumn, LECNodeCurve)]]]] =
    curveCache.signal.distinct
      .combineWith(requested, grid.map(_.hidden).distinct, lastHeld)
      .map { (cacheState, asked, hidden, held) =>
        cacheState.flatMap(curves => LECChartState.drawn(asked, hidden, held, curves).map(LoadState.Loaded(_)).getOrElse(LoadState.Loading))
      }
      // lastHeld re-emits on every tree state; an equal result is not passed on.
      .distinct

  /** What the chart is built from: the drawn curves paired with their
    * colours, whether a box is checked, the matched nodes and the legend
    * origin. */
  // All inputs are deduplicated (structural equality on LoadState/Set/Map — at
  // their definitions above): every emission builds a NEW js.Dynamic in
  // `specSignal`, and LECChartView draws a new frame for it. Without the
  // dedup, any no-op Var write upstream (e.g. TreeDetailView's
  // close-picker-on-any-click → clearPreview chain) drew the chart again on
  // every plain tree click.
  private val chartInputs: Signal[LECChartState.ChartInputs] =
    drawnCurves
      .combineWith(visibleCurves, curveColorMap, matchedDrawn, origin)
      .map { (drawnState, visible, colorMap, matched, o) =>
        LECChartState.ChartInputs(visible.nonEmpty, drawnState.map(ColorAssigner.pairWithColors(_, visible, colorMap)), matched, o)
      }

  /** The last chart that had a curve, which a chart with checked boxes and no
    * curve takes its axes and its legend entries from. Nothing while no box
    * is checked. */
  private val keptChart: Signal[Option[KeptChart]] =
    chartInputs.scanLeft(LECChartState.keptAfter(None, _))(LECChartState.keptAfter)

  /** Complete Vega-Lite spec ready for `vegaEmbed`, derived reactively from
    * the drawn curves, visible node set, colour assignments and matched
    * nodes.
    *
    * Composes `ColorAssigner.pairWithColors` → `LECSpecBuilder.build`
    * inside `LoadState.map`, eliminating manual Idle/Loading/Failed threading.
    */
  val specSignal: Signal[LoadState[js.Dynamic]] =
    chartInputs.combineWith(keptChart).map { (inputs, kept) =>
      inputs.anyChecked match
        // Idle when no box is checked. Without this arm, unchecking the last
        // node's box causes a transient Loaded emission (curveCache still
        // holds stale data) before the fetch subscription resets curveCache
        // to Idle, and LECChartView would start drawing a chart for it.
        case false => LoadState.Idle
        case true  =>
          inputs.curves.map { curves =>
            LECSpecBuilder.build(
              curves,
              matched = inputs.matched,
              origin = inputs.origin,
              pinned = None,
              kept = kept,
              responsive = true,
              zoomable = true
            )
          }
    }

  // ── Grid edits (ADR-019: the owner changes its state) ────────

  private val capReachedBus: EventBus[Unit] = new EventBus[Unit]

  /** Emits when a checked box is refused because `MaxCheckedNodes` nodes already hold
    * one. The view that took the click shows the notice beside the tree. */
  val selectionCapReached: EventStream[Unit] = capReachedBus.events

  /** Apply `change` to the grid as it is when the write runs. A write made
    * inside a transaction is queued, so an edit computed from the grid read
    * beforehand would undo an edit queued ahead of it.
    *
    * {{{
    * // in one transaction, on a grid holding column A with a checked box
    * change(_ => CurveGrid.empty)   // queued first
    * change(_.withNoneChecked)         // runs on the empty grid: the result is empty
    * }}}
    *
    * `Var.update` emits even when the grid is unchanged, so what is derived
    * from `grid` is `distinct`. */
  private def change(next: CurveGrid => CurveGrid): Unit =
    gridVar.update(next)

  /** Check or uncheck one cell's box. A checked box the limit refuses leaves the grid as it
    * is and emits on `selectionCapReached`. The refusal is decided on the
    * grid read now, because the notice answers the click that asked. */
  def setChecked(column: GridColumn, node: NodeId, on: Boolean): Unit =
    val cap = LECChartState.MaxCheckedNodes
    (on, gridVar.now().check(column, node, cap)) match
      case (true, Some(_)) => change(grid => grid.check(column, node, cap).getOrElse(grid))
      case (true, None)    => capReachedBus.emit(())
      case (false, _)      => change(_.uncheck(column, node))

  /** Add the next free user column. Does nothing when all are held. */
  def addColumn(): Unit =
    change(grid => grid.addColumn.getOrElse(grid))

  /** Remove a user column, its checked boxes and the colours picked for its
    * curves. */
  def removeColumn(column: UserColumn): Unit =
    change(_.removeColumn(column))
    colorOverrides.update(_.filterNot((key, _) => key.curve.column == GridColumn.User(column)))

  /** Apply `edit` to a user column's selection. An edit its constructor
    * refuses leaves the grid as it is. */
  def editSelection(
    column: UserColumn,
    edit:   MitigationSelection.Enumerated => Validation[ValidationError, MitigationSelection.Enumerated]
  ): Unit =
    change(grid => grid.editSelection(column, edit).toOption.getOrElse(grid))

  def toggleHidden(column: GridColumn): Unit =
    change(_.toggleHidden(column))

  /** Replace the grid whole, for turning the mirror on and a copy's seed. */
  def setGrid(grid: CurveGrid): Unit =
    change(_ => grid)

  /** Take `source`'s columns, selections and checked boxes, keeping this grid's own
    * hidden marks. For a card that mirrors another. */
  def follow(source: CurveGrid): Unit =
    change(_.following(source))

  /** Empty the grid, for a tree switch. With no box left to hold, Pin curves
    * is unchecked. */
  def clearGrid(): Unit =
    change(_ => CurveGrid.empty)
    curvesPinnedVar.set(false)

  /** Keep the checked boxes on `nodes` only, for a refresh. */
  def keepTo(nodes: Set[NodeId]): Unit =
    change(_.restrictedTo(nodes))

  def setCurvesPinned(on: Boolean): Unit =
    curvesPinnedVar.set(on)

  /** Apply a run's matches, in the answer's order, unless curves are pinned.
    * `before` and `pinned` are the grid and Pin curves sampled with the
    * answer, and `before` decides the limit notice. */
  def applyMatches(matches: List[NodeId], before: CurveGrid, pinned: Boolean): Unit =
    val cap = LECChartState.MaxCheckedNodes
    pinned match
      case true  => ()
      case false =>
        change(_.withMatches(matches, cap).grid)
        if before.withMatches(matches, cap).pastLimit then capReachedBus.emit(())

  /** Check `nodes` under `column`, each refused past the limit. `before` is the
    * grid sampled with the event, and decides the limit notice. */
  def checkAll(column: GridColumn, nodes: List[NodeId], before: CurveGrid): Unit =
    val cap = LECChartState.MaxCheckedNodes
    change(_.withChecked(column, nodes, cap).grid)
    if before.withChecked(column, nodes, cap).pastLimit then capReachedBus.emit(())

  // ── Actions ───────────────────────────────────────────────────

  /** Commit a picked colour for one of a curve's two colours. */
  def setColorOverride(key: CurveColorKey, hex: HexColor): Unit =
    colorOverrides.update(_ + (key -> hex))
    previewOverride.set(None)

  /** Remove the colour picked for one of a curve's two colours (revert to auto). */
  def clearColorOverride(key: CurveColorKey): Unit =
    colorOverrides.update(_ - key)
    previewOverride.set(None)

  /** Temporarily preview one of a curve's two colours (live swatch hover). */
  def setPreview(key: CurveColorKey, hex: HexColor): Unit =
    previewOverride.set(Some((key, hex)))

  /** Clear the transient preview (swatch hover ended or picker closed). Both
    * readers of the preview end in `.distinct`, so a write over an already
    * empty preview goes no further. */
  def clearPreview(): Unit = previewOverride.set(None)

  /** Reset chart state for a switch of the tree or the branch: the checked
    * boxes go, Pin curves with them, and the columns stay. Also supersedes an
    * in-flight curve fetch, if one was still running. */
  def reset(): Unit =
    change(_.withNoneChecked)
    curvesPinnedVar.set(false)
    satisfyingNodeIds.set(Set.empty)
    clearCurves()
    colorOverrides.set(Map.empty)
    previewOverride.set(None)

  /** Reset the curve cache to Idle, superseding an in-flight fetch. */
  def clearCurves(): Unit =
    clickRequests.emit(None)

  /** Fetch the grid's curves again at the pin, for the refresh button. Where
    * a column names a mitigation the curves wait for the tree read. The grid,
    * the key, the tree, the branch and the pin are read as they are at the
    * click. */
  def refreshCurves(): Unit =
    val asked = gridVar.now().requested
    if !LECChartState.namesMitigation(asked) then
      requestWith(asked, keySignal.now(), selectedTreeId.now(), selectedTree.now(), branchSignal.now(), atSignal.now())
        .foreach(clickRequests.emit)

object LECChartState extends WorkspaceAnalysisEndpoints:
  /** The most nodes a card may hold a checked box for, chosen by this project. */
  val MaxCheckedNodes: Int = 13

  /** How long a curve request waits for further changes of what the grid asks
    * for, in milliseconds. Chosen by this project. The Analyze view's diff
    * and history fetches wait as long, so a card's curves and its diff are
    * requested for the same state. */
  val FetchDebounceMillis: Int = 100

  /** What one curve request does: `None` clears the cache, and a request's
    * stream gives its curves or why they are refused. */
  private type CurvesTrigger =
    RequestTrigger[Either[ViewFailure, Map[MitigationSelection, Map[NodeId, LECNodeSeries]]]]

  /** The curve request's flags: the card draws no provenance, and a rewound
    * read drops the nodes that do not exist at the pinned commit rather than
    * failing the whole chart. */
  private val IncludeProvenance: Boolean = false
  private val OmitAbsent: Boolean        = true

  /** The send the app uses: the workspace curve endpoint, called as the user
    * `userIdAccessor` returns when the send starts. A node absent at the
    * pinned commit is left out of the answer, and is reported by
    * `droppedSelections`. */
  def overHttp(
    userIdAccessor: () => Option[UserId.Authenticated]
  ): (WorkspaceKeySecret, TreeId, LECCurvesMultiRequest, BranchChoice, Option[CommitHash])
       => EventStream[Either[RequestFailure, LECCurvesResponse]] =
    (key, treeId, request, branch, at) =>
      getWorkspaceLECCurvesMultiEndpoint(
        (userIdAccessor(), key, treeId, IncludeProvenance, request, branch, at, OmitAbsent)
      ).toOutcomeEventStream

  /** What a card's chart is built from: whether the card holds a checked box,
    * its drawn curves paired with their colours, the matched nodes and the
    * legend origin. */
  private final case class ChartInputs(
    anyChecked: Boolean,
    curves:     LoadState[Vector[(LECNodeCurve, GridColumn, HexColor)]],
    matched:    Set[NodeId],
    origin:     Option[String]
  )

  /** What the chart keeps after `inputs`: `KeptChart.next` over their series.
    * Curves that have not loaded give no series, so the chart kept stays. */
  private def keptAfter(previous: Option[KeptChart], inputs: ChartInputs): Option[KeptChart] =
    KeptChart.next(previous, inputs.anyChecked,
      inputs.curves.toOption.fold(Vector.empty)(LECSpecBuilder.series(_, inputs.matched, inputs.origin)))

  /** The value last loaded, kept while a reload is in flight and after a
    * failure. `None` until a first load. */
  private def lastLoaded[A](state: Signal[LoadState[A]]): Signal[Option[A]] =
    state.scanLeft(_.toOption)((previous, read) => read.toOption.orElse(previous))

  /** The mitigations of a loaded tree, or none while it is not loaded. */
  private def heldBy(tree: LoadState[RiskTree]): Option[Set[MitigationId]] =
    tree.toOption.map(_.mitigationIds)

  /** The checked leaves under a user column at which a mitigation scoped
    * there is on in that column.
    *
    * {{{
    * // m is scoped at leaf L; column A applies m at L, column B applies nothing
    * mitigatedCurves(grid, structure)   // Set((L, A))
    * }}}
    */
  def mitigatedCurves(grid: CurveGrid, structure: TreeStructureResponse): Set[(NodeId, UserColumn)] =
    val leaves = structure.tree.index.leafIds
    grid.checkedCurves.collect {
      case CurveKey(node, GridColumn.User(user))
        if leaves.contains(node) &&
          MitigationReadout.scopingAt(structure, node)
            .exists(m => SelectionEdit.appliesAt(grid.userSelection(user), m.id, node)) =>
        (node, user)
    }

  /** Whether a column of `requested` states a selection that names a
    * mitigation, so that the request needs the tree's mitigations. */
  private[state] def namesMitigation(requested: Map[GridColumn, (MitigationSelection, Set[NodeId])]): Boolean =
    requested.values.exists((selection, _) => MitigationSelection.entries(selection).nonEmpty)

  /** `selection` without the mitigations not in `held`. `Inherent` and
    * `Residual` name none and pass unchanged. */
  def sentSelection(selection: MitigationSelection, held: Set[MitigationId]): Validation[ValidationError, MitigationSelection] =
    selection match
      case enumerated: MitigationSelection.Enumerated => SelectionEdit.present(enumerated, held).map(_._1)
      case MitigationSelection.Residual               => Validation.succeed(MitigationSelection.Residual)

  /** The curve request for `requested`: one valuation per distinct sent
    * selection, naming the union of its columns' nodes in identifier order.
    * `None` when a requested selection names a mitigation and `held` is not
    * known. `Left` when a constructor refuses it. `requested` is not empty.
    *
    * {{{
    * // Inherent holds n1; column A applies m and holds n1
    * requestFor(asked, held = Some(Set(m)))   // Some(Right(n1 under Inherent, n1 under m))
    * requestFor(asked, held = Some(Set()))    // Some(Right(n1 under Inherent)): A now applies nothing
    * requestFor(asked, held = None)           // None
    * }}}
    */
  def requestFor(
    requested: Map[GridColumn, (MitigationSelection, Set[NodeId])],
    held:      Option[Set[MitigationId]]
  ): Option[Either[LocalProblem, LECCurvesMultiRequest]] =
    val inColumnOrder = GridColumn.all.flatMap(requested.get)
    val sentV = (held, namesMitigation(requested)) match
      case (Some(ids), _) =>
        Some(Validation.validateAll(inColumnOrder.map((selection, nodes) => sentSelection(selection, ids).map(_ -> nodes))))
      case (None, false) => Some(Validation.succeed(inColumnOrder))
      case (None, true)  => None
    sentV.map { v =>
      v.flatMap(valuationsFor)
        .flatMap(LECCurvesMultiRequest.create)
        .toEither.left.map(errors => LocalProblem.FormInvalid(errors.toList))
    }

  /** One valuation per distinct selection of `sent`, in first-seen order,
    * naming the union of the nodes asked for under it. */
  private def valuationsFor(
    sent: List[(MitigationSelection, Set[NodeId])]
  ): Validation[ValidationError, List[CurveValuationRequest]] =
    val nodesUnder = sent.groupMapReduce(_._1)(_._2)(_ ++ _)
    Validation.validateAll(
      sent.map(_._1).distinct.map(selection =>
        CurveValuationRequest.create(selection, nodesUnder(selection).toList.sortBy(_.value)))
    )

  /** The answer's valuations, keyed by the selection each repeats. */
  def curvesBySelection(response: LECCurvesResponse): Map[MitigationSelection, Map[NodeId, LECNodeSeries]] =
    response.valuations.map(valuation => valuation.selection -> valuation.curves).toMap

  /** The curves to draw: for each column of `requested` not in `hidden`, the
    * curve of each of its nodes under its sent selection. `None` while a shown
    * column's sent selection has no valuation in `curves`, because the answer
    * to the request naming it has not arrived. A column whose selection cannot
    * be sent is left out. A node's curves are in column order.
    *
    * {{{
    * // Inherent and A both hold n1; A is hidden
    * drawn(asked, hidden = Set(A), held, curves)            // Some(n1 -> [Inherent -> its inherent curve])
    * // A asks for a selection the answer does not hold yet
    * drawn(asked, hidden = Set.empty, held, inherentOnly)   // None
    * }}}
    */
  def drawn(
    requested: Map[GridColumn, (MitigationSelection, Set[NodeId])],
    hidden:    Set[GridColumn],
    held:      Set[MitigationId],
    curves:    Map[MitigationSelection, Map[NodeId, LECNodeSeries]]
  ): Option[Map[NodeId, List[(GridColumn, LECNodeCurve)]]] =
    val shown =
      for
        column             <- GridColumn.all.filterNot(hidden.contains)
        (selection, nodes) <- requested.get(column).toList
        sent               <- sentSelection(selection, held).toOption.toList
      yield (column, nodes, curves.get(sent))
    shown.forall(_._3.isDefined) match
      case false => None
      case true =>
        val perColumn =
          for
            (column, nodes, answered) <- shown
            byNode                    <- answered.toList
            node                      <- nodes.toList
            series                    <- byNode.get(node).toList
          yield node -> (column -> series.curve)
        Some(perColumn.groupMap(_._1)(_._2))

  /** The checked nodes `tree` does not hold. A tree not loaded holds no
    * answer, so nothing is dropped. */
  def deriveDropped(selected: Set[NodeId], tree: LoadState[RiskTree]): Set[NodeId] =
    tree.toOption.fold(Set.empty[NodeId])(t => selected -- t.nodeIds)
