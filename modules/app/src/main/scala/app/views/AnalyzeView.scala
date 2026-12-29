package app.views

import com.raquo.laminar.api.L.*
import com.raquo.laminar.codecs.BooleanAsAttrPresenceCodec
import zio.NonEmptyChunk

import scala.scalajs.js

import app.components.{FormInputs, BranchBar, BranchCard, SlotPalettePicker, Icons, HistorySlider, LecChartControls, FailureNotice, MitigationPanel, Switch}
import app.chart.{CardPalette, ChartSeries, LECSpecBuilder, ColorAssigner, CompareColorAssigner, CurveKey, GridColumn, KeptChart, PinnedAxes}
import app.state.{TreeViewState, TreeHistoryState, AnalyzeQueryState, LoadState, ChartFrames, ChartHoverBridge, ChartParamStore, ScenarioState, AppConfigState, CardLayout, CardSeed, CompareLayout, CompareState, CompareSlot, CompareTarget, CurveGrid, LECChartState, SideSnapshot, SlotCoordinate, toCoordinate}
import com.risquanter.register.domain.data.{LECNodeCurve, RiskNode, RiskTree}
import com.risquanter.register.domain.data.iron.{BranchChoice, CommitHash, MitigationId, NodeId, TreeId}
import com.risquanter.register.domain.data.iron.HexColor.HexColor
import com.risquanter.register.http.endpoints.WorkspaceTreeEndpoints

/** Analyze view — tree inspection, query pane, and LEC chart (ADR-028).
  *
  * Structural wrapper that composes components into the Analyze layout:
  *
  *   analyze-panel (one column, page-level scroll)
  *   ├── saved-tree-panel (Load Trees), full width, framed like the Query panel
  *   │   ├── title row: "Load Trees" + refresh of every card + sliding
  *   │   │   Stacked ⇄ Side-by-side toggle
  *   │   ├── slot-card stack — one BranchCard per slot, stacked or side by
  *   │   │   side (scrolling sideways past each card's minimum width), each
  *   │   │   with its (scenario, tree) picker and palette control in the
  *   │   │   header and its own TreeDetailView in the body: baseline first
  *   │   │   (Pin curves + copy + eye), then one comparand card per row
  *   │   │   (Pin curves + copy + mirror + eye + remove; ✎ markers + mirror
  *   │   │   lock in the body)
  *   │   └── footer: add-tree button + sliding Overlay ⇄ Side-by-side toggle
  *   ├── Query textarea (monospace) + Run button + parse error
  *   ├── QueryResultCard (satisfied badge, proportion, matches)
  *   └── LECChartView in an adaptive panel
  *
  * Owns reactive subscriptions for:
  *   - Auto-expand: expands tree to reveal query-matched nodes
  *   - Run boxes: a card's query run checks its matches under Inherent
  *   - Seeding: a comparison card is filled once when its tree arrives
  *
  * A card's tree and curve requests are started by its own `TreeViewState`
  * and `LECChartState`.
  */
object AnalyzeView:

  /** The curves one side draws, per node, each with its column. */
  private[views] type DrawnCurves = Map[NodeId, List[(GridColumn, LECNodeCurve)]]

  /** How long keystroke validation of the query waits for further typing, in
    * milliseconds. Chosen by this project. */
  private val QueryValidateDebounceMillis: Int = 300

  /** The size of one side-by-side panel's chart, in pixels. Chosen by this
    * project. */
  private val PanelChartWidth: Int  = 460
  private val PanelChartHeight: Int = 340

  /** The tooltips of a card's action buttons. */
  private val CopyTooltip: String          = "Copy into a new comparison"
  private val RemoveTooltip: String        = "Remove this comparison"
  private val MirrorOnTooltip: String      = "Stop mirroring the baseline's checked boxes and its query"
  private val MirrorOffTooltip: String     = "Mirror the baseline's checked boxes and its query"
  private val ShowInChartTooltip: String   = "Show in chart"
  private val HideFromChartTooltip: String = "Hide from chart"

  /** The tooltip of the Load Trees panel's refresh button. */
  private val RefreshAllTooltip: String =
    "Refresh all trees: reload every card's tree list, tree and curves, and run the last query again"

  /** The label of a card's box that holds its checked boxes against a run. */
  private val PinCurvesLabel: String = "Pin curves"

  /** The hover text of a control with nothing to say. */
  private val NoTooltip: String = ""

  /** The view's headings, labels and button texts. */
  private val LoadTreesTitle: String      = "Load Trees"
  private val CompareTreeLabel: String    = "+ Compare tree"
  private val QueryTitle: String          = "Query"
  private val QueryFieldLabel: String     = "Query Expression"
  private val QueryPlaceholder: String    = "Q[>=]^{2/3} x (leaf(x), gt_loss(p95(x, \"inherent\"), 5000000))"
  private val InstantValidateLabel: String = " Instant validation"
  private val EvaluatingLabel: String     = "Evaluating…"
  private val RunLabel: String            = "Run"
  private val CopyGlyph: String           = "⧉"
  private val RemoveGlyph: String         = "−"
  private val SameTreeOption: String      = "same tree as active"

  /** `KeyboardEvent.key` of the Enter key, fixed by the UI Events
    * specification. */
  private val EnterKey: String = "Enter"

  /** The `<select>` value meaning nothing is chosen, a contract with the
    * tree picker's own empty option. */
  private val NothingChosen: String = ""

  /** The Overlay chart's series-id suffix and legend mark of the baseline, and
    * the series-id suffix of the comparison card in pool slot `poolIdx`. */
  private val BaselineSlotLabel: String  = "active"
  private val BaselineLegendMark: String = " (active)"
  /** The legend text of a side whose branch is not chosen. */
  private val NoBranchName: String       = ""
  private def comparandSlotLabel(poolIdx: Int): String = s"s${poolIdx + 1}"

  /** The HTML `inert` attribute, a contract with the browser: an element
    * holding it, and everything in it, takes no click and no focus. */
  private val InertAttr: HtmlAttr[Boolean] = htmlAttr("inert", BooleanAsAttrPresenceCodec)

  /** The CSS `display` of the baseline's scenario control with its hover box,
    * shown and hidden. */
  private val ShownPicker: String  = "flex"
  private val HiddenPicker: String = "none"

  /** One comparand slot's Overlay-chart inputs, combined per emission: the
    * curves its card draws, the nodes its card holds a checked box for, those
    * of them its last query run matched, its chosen target, its legend origin
    * ("branch · tree"), and the colour its card gives each curve. */
  private final case class SlotOverlayInput(
    curves:  LoadState[DrawnCurves],
    visible: Set[NodeId],
    matched: Set[NodeId],
    target:  CompareTarget,
    origin:  Option[String],
    colors:  Map[CurveKey, HexColor]
  )

  /** @param compareSlots One bundle per comparand pool slot (cap:
    *                     `CompareState.ComparedSlotCount`): each carries its
    *                     own `TreeViewState` — an independent tree view and
    *                     grid on the slot's chosen branch — its own hash-diff
    *                     state, and its palette family. A pool slot is live
    *                     only while its index is in `compareState.rows`. A
    *                     checked box's identity across branches is the card and the
    *                     cell.
    * @param openOverride Opens the Design view's override edit popup on one
    *                     absolute statement of the tree at the head of the
    *                     branch given. Offered from the baseline card while it
    *                     shows the head.
    * @param designUnsaved True while the Design view holds unsaved work, which
    *                     disables that link until the work is saved.
    */
  def apply(
    treeViewState: TreeViewState,
    queryState: AnalyzeQueryState,
    scenarioState: ScenarioState,
    appConfigState: AppConfigState,
    compareState: CompareState,
    compareSlots: Vector[CompareSlot],
    baselineHistoryState: TreeHistoryState,
    openOverride: (BranchChoice, TreeId, MitigationId) => Unit,
    designUnsaved: Signal[Boolean]
  ): HtmlElement =

    /** The baseline slot's palette, for the baseline card's swatch. The
      * baseline's `TreeViewState` is built on this same `baselinePalette` in
      * `Main`, so the swatch matches its curves. */
    val activePalette: Signal[CardPalette] =
      compareState.baselinePalette.signal

    // Hover bridges — one per chart surface. The active branch's chart and
    // tree card share `hoverBridge`; each slot's card and its side-by-side
    // panel share that slot's own bridge, so hovering a row highlights only
    // its own card, and in side-by-side each panel's chart↔card hover works
    // with the curves' own series ids.
    val hoverBridge = new ChartHoverBridge()
    val slotHoverBridges = compareSlots.map(_ => new ChartHoverBridge())

    // One param store for every chart surface in this view: the annotation
    // toggles and interpolation choice survive not only re-embeds but also
    // display-mode switches, which replace the chart component instances.
    val chartParams = new ChartParamStore

    // The frames of each chart surface: the single or overlay chart, the
    // baseline's side-by-side panel, and each slot's panel. Held here, so a
    // surface rebuilt by a layout change shows the chart it drew before.
    val overlayFrames       = new ChartFrames
    val baselinePanelFrames = new ChartFrames
    val slotPanelFrames     = compareSlots.map(_ => new ChartFrames)

    // ── Compare slots ──────────────────────────────────────────────
    // The baseline's nodes with a curve: its checked nodes, as `chartState`
    // derives them.
    val visibleNodeIds: Signal[Set[NodeId]] = treeViewState.chartState.visibleCurves

    /** Why the baseline's branch and tree pickers are blocked: the baseline is
      * pinned to an earlier commit. Empty at the head. */
    val pickersBlockedBy: Signal[List[String]] =
      compareState.baselineAt.signal.map(_.fold(List.empty[String])(_ => List(BlockedMessages.SwitchWhilePinned)))

    /** Per-slot ✎ markers. A slot outside `rows`, or one with no chosen
      * target, holds a reset (empty) diff state, so no extra gating is
      * needed here. */
    val slotChangedNodeIds: Vector[Signal[Set[NodeId]]] =
      compareSlots.map(_.diffState.changedNodeIds)

    /** Comparand slots taking part right now, as (poolIdx, branch) in row
      * order — `engagedSlots` run over the row-ordered targets with its
      * returned row positions translated back to pool indices. */
    def engagedPoolSlots(rowTs: Vector[(Int, CompareTarget)]): Vector[(Int, BranchChoice)] =
      engagedSlots(rowTs.map(_._2))
        .map { (rowPos, branch) => (rowTs(rowPos)._1, branch) }

    /** Per-slot Overlay inputs (`SlotOverlayInput`): the curves the slot's
      * card draws (deduplicated at their producer), the nodes its card holds
      * a checked box for, independent of the tab's own, its chosen target, and
      * the colours its card draws its curves in. */
    val slotOverlayInputs: Signal[Vector[SlotOverlayInput]] =
      Signal.combineSeq(compareSlots.map { slot =>
        slot.treeViewState.chartState.drawnCurves
          .combineWithFn(slot.treeViewState.chartState.visibleCurves, slot.treeViewState.chartState.matchedDrawn,
            slot.state.target.signal,
            slot.treeViewState.chartOrigin,
            slot.treeViewState.chartState.curveColorMap)(SlotOverlayInput.apply)
      }).map(_.toVector)

    /** What the single chart surface draws (used for both layouts whenever
      * the panel grid is not shown). No visible comparand side → the
      * baseline's own single-branch spec, untouched (baseline hidden with no
      * comparands → Idle). Overlay with visible comparands → the baseline
      * (unless hidden) plus every visible comparand contributes its own
      * grid's curves, coloured by branch family (`CompareColorAssigner`).
      * Series ids carry a stable per-pool-slot label (`active`/`s1`/`s2`…),
      * so a slot keeps its chart identity regardless of row position; the
      * legend shows the side as "branch · tree" (baseline marked "(active)").
      *
      * The Overlay series follow `arrival` over the visible sides: Loading
      * until every side holding a checked box has its answer, so the chart on
      * screen stays and the next chart is drawn once. Sides that have all
      * arrived and draw no curve give no series, which is the chart with axes
      * and no curve. */
    val combinedChart: Signal[Either[LoadState[js.Dynamic], OverlayChart]] =
      // Every input is deduplicated: each emission builds a NEW js.Dynamic in
      // overlay, and LECChartView draws a new frame per emission.
      // specSignal, the drawn curves and the visible sets are distinct at
      // their producers; layout/rows/hidden/targets/activeBranch only change
      // on genuine user action.
      compareState.layout.signal
        .combineWith(
          treeViewState.chartState.specSignal
            .combineWith(treeViewState.chartState.drawnCurves, visibleNodeIds, treeViewState.chartState.matchedDrawn,
              treeViewState.chartOrigin,
              treeViewState.chartState.curveColorMap),
          compareState.rowTargets
            .combineWith(compareState.hiddenFlags, compareState.baselineHidden.signal)
            .combineWith(slotOverlayInputs, scenarioState.activeBranch.signal)
        )
        .map {
          case (layout, (singleSpec, thisCurves, thisVisible, thisMatched, thisOrigin, thisColors),
                (rowTs, hidden, baselineHidden, slotInputs, activeBranch)) =>
            // Visible comparand sides: the engaged ones minus the eye-hidden
            // ones.
            val visibleComparands =
              engagedPoolSlots(rowTs).collect { case (pi, _) if !hidden(pi) => pi }
            (layout, visibleComparands.isEmpty) match
              // With comparands in side by side, the panel grid renders them and this signal isn't mounted.
              case (_, true) | (CompareLayout.SideBySide, false) =>
                Left(baselineHidden match
                  case true  => LoadState.Idle
                  case false => singleSpec)
              case (CompareLayout.Overlay, false) =>
                val baselineSide =
                  Option.unless(baselineHidden)(CompareColorAssigner.OverlaySide(curvesOf(thisCurves), thisVisible, thisMatched, thisColors,
                    BaselineSlotLabel, thisOrigin.getOrElse(BranchBar.branchDisplayName(activeBranch)) + BaselineLegendMark))
                val comparandSides = visibleComparands.map(pi => (pi, slotInputs(pi)))
                val shown =
                  Option.unless(baselineHidden)((thisCurves, thisVisible)).toVector ++
                    comparandSides.map((_, input) => (input.curves, input.visible))
                Right(OverlayChart(
                  shown.exists((_, checked) => checked.nonEmpty),
                  arrival(shown).map { _ =>
                    CompareColorAssigner.pairForOverlay(baselineSide.toVector ++ comparandSides.map { (pi, input) =>
                      val branchName = input.target.toCoordinate.map(c => BranchBar.branchDisplayName(c.branch)).getOrElse(NoBranchName)
                      CompareColorAssigner.OverlaySide(curvesOf(input.curves), input.visible, input.matched, input.colors,
                        comparandSlotLabel(pi), input.origin.getOrElse(branchName))
                    })
                  }
                ))
        }

    /** The last Overlay chart that had a curve, which an Overlay chart with
      * checked boxes and no curve takes its axes and its legend entries from.
      * Nothing while the baseline card's own chart is shown, which keeps its
      * own. */
    val overlayKept: Signal[Option[KeptChart]] =
      combinedChart.scanLeft(overlayKeptAfter(None, _))(overlayKeptAfter)

    /** The specification of the single chart surface: the baseline card's own
      * chart, or the Overlay chart built from its series once every visible
      * card holding a checked box has its answer. */
    val combinedSpecSignal: Signal[LoadState[js.Dynamic]] =
      combinedChart.combineWith(overlayKept).map {
        case (Left(spec), _)        => spec
        case (Right(overlay), kept) =>
          overlay.series.map(LECSpecBuilder.buildFromSeries(_, pinned = None, kept = kept, responsive = true, zoomable = true))
      }

    /** Per-slot Side-by-side inputs — the slot's drawn curves, its checked
      * nodes, those of them its last query run matched, its own curve colour
      * map, since each panel keeps its normal single-branch curve colours,
      * and its legend origin. */
    val slotPanelInputs: Signal[Vector[(LoadState[DrawnCurves], Set[NodeId], Set[NodeId], Map[CurveKey, HexColor], Option[String])]] =
      Signal.combineSeq(compareSlots.map { slot =>
        slot.treeViewState.chartState.drawnCurves
          .combineWith(slot.treeViewState.chartState.visibleCurves, slot.treeViewState.chartState.matchedDrawn,
            slot.treeViewState.chartState.curveColorMap, slot.treeViewState.chartOrigin)
      }).map(_.toVector)

    /** Whether a card draws a curve of a node its last query run matched. */
    val matchesDrawn: Signal[Boolean] =
      Signal.combineSeq(
        (treeViewState +: compareSlots.map(_.treeViewState)).map(_.chartState.matchedDrawn)
      ).map(_.exists(_.nonEmpty)).distinct

    /** The Side-by-side panels' charts — the active branch's panel plus one
      * per slot (Idle for a slot that isn't engaged), each branch's own curves
      * in its own normal single-branch curve colours, with the shared extents
      * of all engaged panels' visible curves (per-panel autoscaling would
      * silently defeat the comparison). Emitted together so every panel
      * always shares one `PinnedAxes` computation. */
    val sideBySideCharts: Signal[PanelCharts] =
      compareState.baselineHidden.signal
        .combineWith(
          treeViewState.chartState.drawnCurves
            .combineWith(visibleNodeIds, treeViewState.chartState.matchedDrawn, treeViewState.chartState.curveColorMap,
              treeViewState.chartOrigin),
          compareState.rowTargets
            .combineWith(compareState.hiddenFlags, slotPanelInputs)
        )
        .map {
          case (baselineHidden, (thisCurves, thisVisible, thisMatched, thisColors, thisOrigin),
                (rowTs, hidden, slotInputs)) =>
            // Panels shown = the engaged slots minus the eye-hidden ones — so
            // the panel grid always agrees with the overlay and the card stack
            // on which sides show. Hidden panels also drop out of the shared
            // pinned-axis extents.
            val visiblePool =
              engagedPoolSlots(rowTs).collect { case (pi, _) if !hidden(pi) => pi }.toSet
            panelCharts(
              PanelInput(!baselineHidden, thisCurves, thisVisible, thisMatched, thisColors, thisOrigin),
              slotInputs.zipWithIndex.map { case ((curves, visible, matched, colors, origin), pi) =>
                PanelInput(visiblePool.contains(pi), curves, visible, matched, colors, origin)
              }
            )
        }

    /** What the panels keep of the last charts that had a curve: the axes
      * they shared, and each panel's own legend entries. */
    val sideBySideKept: Signal[PanelsKept] =
      sideBySideCharts.scanLeft(
        panelsKeptAfter(PanelsKept(None, None, compareSlots.map(_ => None)), _)
      )(panelsKeptAfter)

    /** Side-by-side panel specs — the active branch's panel, then one per
      * slot. Every panel is pinned to the same axes: those the shown panels'
      * curves give, or, while no panel draws a curve, those they last gave. */
    val sideBySideSpecs: Signal[(LoadState[js.Dynamic], Vector[LoadState[js.Dynamic]])] =
      sideBySideCharts.combineWith(sideBySideKept).map { (charts, kept) =>
        (panelSpec(charts.baseline, kept.axes, kept.baseline),
         charts.slots.zip(kept.slots).map((chart, slotKept) => panelSpec(chart, kept.axes, slotKept)))
      }

    /** Per slot, what seeding its card reads, sampled by the two seeding
      * subscriptions. */
    val seedInputs: Vector[Signal[SeedInput]] =
      compareSlots.map(seedInput(treeViewState, _))

    // ── Node lookup for name resolution in QueryResultCard ───────
    val nodeLookup: Signal[Map[NodeId, RiskNode]] =
      treeViewState.selectedTree.map(_.toOption.fold(Map.empty)(_.index.nodes))

    // Each slot is one self-contained card: its (tree, branch) picker in the
    // header, its own tree view in the body — baseline first, one comparand card
    // per tree (keyed by pool index so a card keeps its element and picker DOM as
    // rows change). Comparand cards carry the ✎ markers and the mirror lock, and
    // start collapsed, expanding when their tree loads. The title row holds the
    // refresh of every card and the switch between stacked and side by side.
    // The add-tree button and the chart layout toggle sit in the footer below
    // the cards.
    val savedTreePanel = div(
      cls := "saved-tree-panel",
      div(
        cls := "load-trees-header",
        h3(cls := "load-trees-title", LoadTreesTitle),
        button(
          cls := "refresh-btn",
          tpe := "button",
          title := RefreshAllTooltip,
          Icons.refresh("refresh-icon"),
          // A card not holding a tree ignores the tree reload (a slot's
          // selectedTreeId is cleared whenever its row is torn down). The last
          // query runs again against the reloaded tree, and a mirroring slot
          // runs it again when its own tree arrives.
          onClick --> { _ =>
            (treeViewState +: compareSlots.map(_.treeViewState)).foreach { view =>
              view.loadTreeList()
              view.refreshSelectedTree()
            }
            queryState.reloadResult()
          }
        ),
        renderSlidingToggle(compareState.cardLayout.signal, CardLayout.values.toSeq, _.label, compareState.cardLayout.set)
      ),
      div(
        cls := "slot-card-stack",
        cls <-- compareState.cardLayout.signal.map {
          case CardLayout.Stacked    => "slot-card-stack--stacked"
          case CardLayout.SideBySide => "slot-card-stack--side-by-side"
        },
        BranchCard(
          header = renderBaselineHead(
            treeViewState, scenarioState, appConfigState, compareState,
            baselineHistoryState, pickersBlockedBy
          ),
          // The override link edits the head of the active branch, so it is
          // offered only while the baseline shows the head; the body is built
          // again when the baseline moves on or off it.
          body = div(
            child <-- compareState.baselineAt.signal.map(_.isEmpty).distinct.map { atHead =>
              TreeDetailView(
                treeViewState, queryState.satisfyingNodeIds, hoverBridge,
                // The baseline is what every comparand is diffed against, so
                // it marks no node as changed.
                changedNodeIds = Signal.fromValue(Set.empty),
                // Rewinding the baseline does NOT lock the grid — the pin is
                // a read dimension; a checked box still draws through history.
                selectionLocked = Val(false),
                pinnedAt = compareState.baselineAt.signal
                  .combineWith(baselineHistoryState.commits)
                  .map { (at, commits) => at.flatMap(h => commits.find(_.commitHash == h)) },
                structure = treeViewState.structure,
                staleAction = if atHead then
                  MitigationPanel.StaleBadgeAction.OpensPopup(
                    // The tree and branch as they are at the click on the
                    // stale badge: the popup edits what the user saw.
                    id => treeViewState.selectedTreeId.now().foreach(tree =>
                      openOverride(scenarioState.activeBranch.now(), tree, id)),
                    designUnsaved.map(Option.when(_)(BlockedMessages.DesignUnsavedWork).toList)
                  )
                else MitigationPanel.StaleBadgeAction.ReadOnly
              ).amend(cls := "tree-detail-view--in-card")
            }
          ),
          // Same as a comparand card: starts collapsed (header only), expands to
          // host the tree when one loads.
          initiallyOpen = false,
          expandOn = treeViewState.selectedTree.changes
                       .collect { case LoadState.Loaded(t) => t.id }.distinct.mapToUnit
        ),
        children <-- compareState.rows.signal.split(identity) { (poolIdx, _, _) =>
          val slot = compareSlots(poolIdx)
          BranchCard(
            header = renderComparandHead(
              scenarioState, slot, poolIdx, compareState,
              activeTreeId = treeViewState.selectedTreeId.signal
            ),
            body = TreeDetailView(
                     slot.treeViewState,
                     queryMatchedNodes = slot.queryState.satisfyingNodeIds,
                     hoverBridge = slotHoverBridges(poolIdx),
                     changedNodeIds = slotChangedNodeIds(poolIdx),
                     // Lock only while Mirror is on. A rewound slot (at set) stays
                     // interactive — rewind is a read dimension, not a lock.
                     selectionLocked = slot.state.mirror.signal,
                     pinnedAt = slot.state.atSignal
                       .combineWith(slot.historyState.commits)
                       .map { (at, commits) => at.flatMap(h => commits.find(_.commitHash == h)) },
                     structure = slot.treeViewState.structure,
                     // A comparand shows another branch or an earlier commit,
                     // which the Design view does not edit.
                     staleAction = MitigationPanel.StaleBadgeAction.ReadOnly
                   ).amend(cls := "tree-detail-view--in-card"),
            initiallyOpen = false,
            expandOn = slot.treeViewState.selectedTree.changes
                         .collect { case LoadState.Loaded(t) => t.id }.distinct.mapToUnit
          )
        }
      ),
      div(
        cls := "load-trees-footer",
        FormInputs.blockable(
          button(
            cls := "compare-add-btn",
            tpe := "button",
            CompareTreeLabel,
            onClick --> (_ => compareState.addRow())
          ),
          addTreeBlockedBy(compareState)
        ),
        renderSlidingToggle(compareState.layout.signal, CompareLayout.values.toSeq, _.label, compareState.layout.set)
      )
    )

    val analyzePanel = div(
      cls := "analyze-panel",
      // ── Reactive subscriptions (bound to element lifecycle) ────
      // Auto-expand: reveal query-matched nodes in tree
      queryState.queryResult.signal.changes.withCurrentValueOf(treeViewState.selectedTree) --> {
        case (LoadState.Loaded(resp), LoadState.Loaded(tree)) if resp.satisfied && resp.matches.nonEmpty =>
          treeViewState.expandToRevealNodes(tree, resp.matches.map(_.nodeId).toSet)
        case _ => ()
      },
      // Per card, the baseline's and each slot's: the matches of the card's
      // last run go to its chart state, for the colours, and a run's answer
      // checks its matches under Inherent on the grid and Pin curves sampled
      // with it.
      ((treeViewState -> queryState) +: compareSlots.map(slot => slot.treeViewState -> slot.queryState))
        .flatMap { (view, query) =>
          List[Modifier[HtmlElement]](
            query.satisfyingNodeIds.changes --> view.chartState.satisfyingNodeIds.writer,
            query.runSettled.withCurrentValueOf(view.chartState.grid, view.chartState.curvesPinned) -->
              { (matches, before, pinned) =>
                view.chartState.applyMatches(matches.map(_.nodeId), before, pinned)
              }
          )
        },
      // Clear the previous tree's query result on tree switch, as the chart's
      // reset does for its boxes, so a stale query's matched nodes can't mark
      // the newly selected tree's rows.
      treeViewState.selectedTreeId.signal.changes --> { _ => queryState.resetResult() },
      // A branch switch reads the same tree on the other branch, and a move of
      // the baseline's history slider reads it at another commit. The last
      // query runs again there.
      scenarioState.activeBranch.signal.changes --> { _ => queryState.reloadResult() },
      compareState.baselineAt.signal.changes --> { _ => queryState.reloadResult() },
      // A change of the baseline's branch while it is pinned returns the pin
      // to the head: the pin named a commit of the branch left behind. The
      // pickers are blocked while pinned, so this is a change no picker made,
      // such as the active scenario being deleted. The pin is sampled with the
      // branch change, and written only when one is held.
      scenarioState.activeBranch.signal.changes
        .withCurrentValueOf(compareState.baselineAt.signal)
        .collect { case (_, Some(_)) => Option.empty[CommitHash] } --> compareState.baselineAt.writer,
      // Per slot: its card runs the baseline's last query against its own
      // tree while its Mirror is on, and holds no query result while it is
      // off. Decided again when the baseline's last run changes, when the
      // slot's Mirror changes, and when the slot's tree arrives.
      compareSlots.map { slot =>
        EventStream.merge(
          queryState.lastRun.changes.mapToUnit,
          slot.state.mirror.signal.changes.mapToUnit,
          slot.treeViewState.selectedTree.changes.collect { case LoadState.Loaded(_) => () }
        ).withCurrentValueOf(queryState.lastRun, slot.state.mirror.signal) --> { (request, mirror) =>
          slot.queryState.follow(request.filter(_ => mirror))
        }
      },
      // A tree switch empties the baseline's grid: the other tree holds other
      // nodes and other mitigations. A slot following the active tree switched
      // tree with it, and is emptied the same way. A rewind keeps every grid.
      treeViewState.selectedTreeId.signal.changes
        .withCurrentValueOf(Signal.combineSeq(compareSlots.map(_.state.target.signal))) --> { (_, targets) =>
        treeViewState.chartState.clearGrid()
        compareSlots.zip(targets).foreach { (slot, target) =>
          target.toCoordinate.foreach { c =>
            c.treeOverride match
              case None    => slot.treeViewState.chartState.clearGrid()
              case Some(_) => ()
          }
        }
      },
      // The selected tree is held but absent at the branch or commit read —
      // nothing valid left to point at. Clears the tree picker back to "nothing
      // selected", giving a genuine "back to the initial state" result rather than
      // a picker still showing a tree that no longer resolves to anything. Unlike
      // DesignView's handling of the same event, this never needs to confirm
      // first — Analyze has no in-progress draft that this could discard. A
      // baseline with no tree selected has no pin either: its slider has no
      // stops, so a pin kept there could not be moved. The pin is sampled with
      // the absence, and written only when one is held.
      treeViewState.selectedTree.changes
        .collect { case LoadState.TreeAbsent(failure) => failure }
        .withCurrentValueOf(compareState.baselineAt.signal) --> { (_, pin) =>
          treeViewState.selectedTreeId.set(None)
          pin.foreach(_ => compareState.baselineAt.set(None))
        },
      // Per slot: reload the diff whenever the selected tree, the tab's own
      // active branch, or the slot's place changes. Slot empty → reset to
      // Idle. Debounced as long as the slot's curve request — both follow the
      // slot's target, so an undebounced diff fetch racing ahead of the
      // (still-debounced) curve fetch would briefly label stale curve data
      // with the newly-chosen branch's name.
      compareSlots.map { slot =>
        treeViewState.selectedTreeId.signal
          .combineWith(slot.state.placeSignal, scenarioState.activeBranch.signal, compareState.baselineAt.signal)
          .changes.debounce(LECChartState.FetchDebounceMillis) --> {
            case (Some(activeTid), Some((branch, treeOverride, at)), activeBranch, baselineAt)
                if treeOverride.forall(_ == activeTid) &&
                   (branch != activeBranch || at != baselineAt) =>
              // Same-tree only (shared node lineage), and the two sides differ in
              // branch or in point-in-time — cross-branch diff, or past-vs-current
              // on one branch when a history stop is rewound. A cross-tree slot
              // (override names a different tree) has no lineage; two sides at the
              // same (branch, pin) have nothing to diff. Both get no diff.
              slot.diffState.loadDiff(activeTid, activeBranch, baselineAt, branch, at)
            case _ =>
              slot.diffState.reset()
          }
      },
      // Per slot: load the slider's stops for the slot's (effective tree,
      // branch); reset when the slot holds no tree.
      compareSlots.map { slot =>
        treeViewState.selectedTreeId.signal
          .combineWith(slot.state.placeSignal)
          .changes.debounce(LECChartState.FetchDebounceMillis) --> { (activeTid, place) =>
            comparandHistory(activeTid, place) match
              case Some((treeId, branch)) => slot.historyState.loadHistory(treeId, branch, WorkspaceTreeEndpoints.DefaultHistoryLimit)
              case None                   => slot.historyState.reset()
          }
      },
      // Baseline slider stops: the active tree's history on the active branch.
      treeViewState.selectedTreeId.signal
        .combineWith(scenarioState.activeBranch.signal)
        .changes.debounce(LECChartState.FetchDebounceMillis) --> {
          case (Some(tid), branch) => baselineHistoryState.loadHistory(tid, branch, WorkspaceTreeEndpoints.DefaultHistoryLimit)
          case _                   => baselineHistoryState.reset()
        },
      // Per slot: reset the slot's target when the scenario it names is
      // deleted from the shared list (reachable via any view's per-row
      // delete). Driven by list changes only, and trusted only from a Loaded
      // list. Without this the picker's option disappears (DOM shows the
      // placeholder) while the Var keeps the stale value, so fetches keep
      // firing against it. It samples its own target with the trigger, and is
      // triggered only by the external signal (ADR-019, Self-Correcting
      // Reactive Var).
      compareSlots.map { slot =>
        scenarioState.scenarios.changes.withCurrentValueOf(slot.state.target.signal) --> { (list, target) =>
          (target, list) match
            case (CompareTarget.Target(SlotCoordinate(BranchChoice.Scenario(name), _, _)), LoadState.Loaded(l))
                if !l.exists(_.name == name) =>
              slot.state.target.set(CompareTarget.NotChosen)
            case _ => ()
        }
      },
      // Per slot: a slot PINNED to a tree that no longer exists on its branch
      // (its branch was re-pointed while the override was kept, or the tree was
      // deleted) would otherwise dead-end with no recovery. Clear the whole
      // slot when its pinned tree is absent from the slot branch's loaded tree
      // list — the same authoritative-list evidence the deletion reset above
      // uses. A follow-active slot (no pinned override) is never touched: a
      // tree the active tab browses to that is missing on the slot's branch
      // leaves the choice as it is.
      compareSlots.map { slot =>
        slot.treeViewState.availableTrees.changes.withCurrentValueOf(slot.state.target.signal) --> { (list, target) =>
          (target, list) match
            case (CompareTarget.Target(SlotCoordinate(_, Some(tid), _)), LoadState.Loaded(trees))
                if !trees.exists(_.id == tid) =>
              slot.state.target.set(CompareTarget.NotChosen)
            case _ => ()
        }
      },
      // Per slot: a card that comes to show another tree or another branch is
      // owed boxes. The slot's tree view selects the tree its target chooses
      // (`CompareSlotState.treeChoices`).
      compareSlots.map { slot =>
        slot.treeViewState.selectedTreeId.signal.changes.collect { case Some(_) => () } -->
          { _ => slot.state.pendingSeed.update(_.afterSwitch) }
      },
      compareSlots.map { slot =>
        slot.state.branchSignal.changes --> { _ => slot.state.pendingSeed.update(_.afterSwitch) }
      },
      // Card seeding, per slot: a card is filled when its tree arrives while
      // the card is owed boxes, which it is from coming to show a tree or a
      // branch it did not show before until it is filled. A move of its
      // history slider and a refresh reload the tree of a card that is owed
      // nothing, so they fill nothing. The seed is the baseline's counterparts
      // on the compared branch (same node id present in its tree), checked
      // under Inherent. A baseline that is empty, or holds only the active
      // root, falls back to the active tree's root, which becomes a real,
      // persistent checked box on the active card. A card whose tree loads
      // first waits, and the active tree's own Loaded transition seeds it.
      compareSlots.zip(seedInputs).map { (slot, inputs) =>
        slot.treeViewState.selectedTree.changes
          .collect { case LoadState.Loaded(compareTree) => compareTree }
          .withCurrentValueOf(inputs) --> { (compareTree, in) =>
            seedCompareCard(treeViewState, slot, compareTree, in)
          }
      },
      compareSlots.zip(seedInputs).map { (slot, inputs) =>
        treeViewState.selectedTree.changes
          .collect { case LoadState.Loaded(_) => () }
          .withCurrentValueOf(slot.treeViewState.selectedTree, inputs) --> {
            case (LoadState.Loaded(compareTree), in) => seedCompareCard(treeViewState, slot, compareTree, in)
            case _                                   => ()
          }
      },
      // Per slot: turning its Mirror on unchecks its Pin curves box and sets
      // the slot's grid to the mirror source, hidden marks included, with no
      // run box: the run the slot now starts checks its own.
      compareSlots.map { slot =>
        slot.state.mirror.signal.changes.filter(identity)
          .withCurrentValueOf(treeViewState.chartState.grid, slot.treeViewState.selectedTree) -->
          { (_, baselineGrid, slotTree) =>
            slot.treeViewState.chartState.setCurvesPinned(false)
            slot.treeViewState.chartState.setGrid(mirrorSource(baselineGrid, Set.empty, slotTree))
          }
      },
      // Per slot: while its Mirror is on, a change of the baseline's grid or
      // of the slot's tree makes the slot's grid follow the mirror source,
      // built with the run boxes the slot's grid holds when the change
      // arrives. The slot keeps its own hidden marks. Mirror off leaves the
      // grid as it is and enables the card's boxes again.
      compareSlots.map { slot =>
        treeViewState.chartState.grid
          .combineWith(slot.treeViewState.selectedTree)
          .distinct.changes
          .withCurrentValueOf(slot.state.mirror.signal, slot.treeViewState.chartState.grid)
          .collect { case (baselineGrid, slotTree, true, slotGrid) =>
            mirrorSource(baselineGrid, slotGrid.checkedByRun, slotTree)
          } --> { source => slot.treeViewState.chartState.follow(source) }
      },
      // Per slot: the rows above every node that becomes checked on the card
      // are expanded, so a box the card receives can be seen.
      compareSlots.map { slot =>
        slot.treeViewState.chartState.grid.map(_.checkedNodes).distinct
          .changes.scanLeft(NodesChecked.none)(NodesChecked.next)
          .changes
          .withCurrentValueOf(slot.treeViewState.selectedTree) --> {
            case (step, LoadState.Loaded(tree)) => slot.treeViewState.expandToRevealNodes(tree, step.added)
            case _                              => ()
          }
      },
      // ── Load Trees band: one card per tree ──────────────────────
      savedTreePanel,
      // ── Query input panel ───────────────────────────────────────
      div(
        cls := "analyze-query-panel",
        div(
          cls := "analyze-query-header",
          h3(QueryTitle)
        ),
        div(
          cls := "form-field",
          label(cls := "form-label", QueryFieldLabel),
          textArea(
            cls := "form-input form-textarea query-textarea",
            placeholder := QueryPlaceholder,
            rows := 3,
            controlled(
              value <-- queryState.queryInput.signal,
              onInput.mapToValue --> queryState.queryInput
            ),
            onBlur.mapToUnit --> (_ => queryState.validateNow()),
            onKeyDown --> { ev =>
              if (ev.ctrlKey || ev.metaKey) && ev.key == EnterKey then
                ev.preventDefault()
                queryState.executeQuery()
            }
          ),
          // Debounced keystroke validation — active only when instant validate is on
          queryState.queryInput.signal.changes
            .debounce(QueryValidateDebounceMillis)
            .withCurrentValueOf(queryState.instantValidate.signal)
            .collect { case (_, true) => () } --> { _ => queryState.validateNow() }
        ),
        // Instant validation switch
        div(
          cls := "form-field query-instant-validate",
          Switch(InstantValidateLabel, queryState.instantValidate.signal, Val(false), Val(NoTooltip),
            queryState.instantValidate.set)
        ),
        // Inline parse error (client-side validation)
        child.maybe <-- queryState.parseError.map(_.map { msg =>
          div(cls := "query-parse-error", span(cls := "form-error", msg))
        }),
        // Inline server domain error (400 query failures)
        child.maybe <-- queryState.queryServerError.signal.map(_.map { msg =>
          div(cls := "query-server-error", span(cls := "form-error", msg))
        }),
        // Run button row
        div(
          cls := "query-actions",
          FormInputs.blockable(
            button(
              cls := "btn btn-primary query-run-btn",
              child <-- queryState.isExecuting.map {
                case true  => span(EvaluatingLabel)
                case false => span(RunLabel)
              },
              onClick --> (_ => queryState.executeQuery())
            ),
            queryState.isExecuting
              .combineWith(queryState.queryInput.signal, treeViewState.selectedTreeId.signal)
              .map {
                case (true, _, _) => List(BlockedMessages.QueryEvaluating)
                case (false, text, tree) =>
                  Option.when(tree.isEmpty)(BlockedMessages.QueryNoTree).toList ++
                    Option.when(text.isBlank)(BlockedMessages.QueryBlank).toList
              }
          )
        )
      ),
      // ── Query result card ───────────────────────────────────────
      QueryResultCard(queryState.queryResult.signal, nodeLookup),
      // ── LEC chart panel ─────────────────────────────────────────
      // Side-by-side with at least one visible comparand side → one chart per
      // side on shared pinned axes; every other state (Overlay, or
      // side-by-side with no visible comparand) → the single chart driven by
      // `combinedSpecSignal`. Rendered off a derived key, deduplicated: the
      // pool indices of the panels the grid shows, and no index while the
      // single chart is shown. An active-branch switch that leaves the visible
      // set unchanged must not tear down and re-embed every panel (the panels'
      // own spec signals already react to the branch change), and a click on a
      // card's eye in Overlay must not build the single chart's element again.
      // The baseline panel is shown or hidden reactively inside the grid so
      // its eye toggle doesn't rebuild the whole grid.
      div(
        cls := "analyze-lec-panel",
        // The one native control panel (interpolation + annotation toggles) for
        // the whole chart area, driving the shared `chartParams` — so it applies
        // to the single/overlay chart and every side-by-side panel at once.
        LecChartControls(chartParams.signal, matchesDrawn, chartParams.setInterpolation, chartParams.toggleAnnotation),
        div(
          cls := "analyze-lec-chart-area",
          child <-- compareState.layout.signal
            .combineWith(compareState.rowTargets, compareState.hiddenFlags)
            .map { (layout, rowTs, hidden) =>
              layout match
                case CompareLayout.SideBySide => engagedPoolSlots(rowTs).collect { case (pi, _) if !hidden(pi) => pi }
                case CompareLayout.Overlay    => Vector.empty[Int]
            }
            .distinct
            .map {
              case visible if visible.nonEmpty =>
                div(
                  cls := "lec-panel-grid",
                  child <-- compareState.baselineHidden.signal.map {
                    case true  => emptyNode
                    case false =>
                      chartPanel(
                        scenarioState.activeBranch.signal.map(BranchBar.branchDisplayName),
                        activePalette.map(CardPalette.swatch),
                        sideBySideSpecs.map(_._1),
                        baselinePanelFrames,
                        hoverBridge,
                        chartParams
                      )
                  },
                  visible.map { pi =>
                    chartPanel(
                      compareSlots(pi).state.branchSignal.map(BranchBar.branchDisplayName),
                      compareSlots(pi).state.palette.signal.map(CardPalette.swatch),
                      sideBySideSpecs.map(_._2(pi)),
                      slotPanelFrames(pi),
                      slotHoverBridges(pi),
                      chartParams
                    )
                  }
                )
              case _ =>
                div(
                  cls := "lec-chart-surface",
                  // Checked nodes absent at a rewound commit are dropped from the
                  // chart; the notice counts them so a vanished curve is explained.
                  child.maybe <-- treeViewState.chartState.droppedSelections.map { dropped =>
                    Option.when(dropped.nonEmpty)(div(cls := "dropped-selections-notice",
                      NoticeMessages.droppedSelections(dropped.size)))
                  },
                  // Mitigations a column names that are absent at a rewound commit
                  // are left out of the request; the notice says how many.
                  child.maybe <-- treeViewState.absentSelected.map { absent =>
                    Option.when(absent.nonEmpty)(div(cls := "dropped-selections-notice",
                      NoticeMessages.absentMitigations(absent.size)))
                  },
                  LECChartView(combinedSpecSignal, overlayFrames, hoverBridge, chartParams)
                )
            }
        )
      )
    )

    div(
      cls := "analyze-view",
      analyzePanel
    )

  /** The curves a side draws, or none while they have not loaded. */
  private def curvesOf(drawn: LoadState[DrawnCurves]): DrawnCurves = drawn.toOption.getOrElse(Map.empty)

  /** The (tree, branch) whose history a comparand's slider shows: the slot's
    * own tree override, else the tab's tree, on the slot's branch. None while
    * the tab holds no tree or the slot no target. */
  private def comparandHistory(
    activeTid: Option[TreeId],
    place: Option[(BranchChoice, Option[TreeId], Option[CommitHash])]
  ): Option[(TreeId, BranchChoice)] =
    (activeTid, place) match
      case (Some(tid), Some((branch, treeOverride, _))) => Some((treeOverride.getOrElse(tid), branch))
      case _                                            => None

  /** Copy-for-compare: duplicate this side into the next free comparand slot.
    * Blocked when every slot is in use. `snapshot` reads the side when
    * clicked, and is empty for a slot with nothing chosen. */
  private def renderCopyButton(compareState: CompareState, snapshot: () => Option[SideSnapshot]): HtmlElement =
    FormInputs.blockable(
      button(
        cls := "slot-card-copy",
        tpe := "button",
        title := CopyTooltip,
        CopyGlyph,
        onClick --> (_ => snapshot().foreach(compareState.copyToNextFree))
      ),
      addTreeBlockedBy(compareState)
    )

  /** Why adding or copying a tree is blocked: every comparand slot is in use. */
  private def addTreeBlockedBy(compareState: CompareState): Signal[List[String]] =
    compareState.rows.signal.map { rows =>
      Option.when(rows.size >= CompareState.ComparedSlotCount)(BlockedMessages.compareFull(CompareState.ComparedSlotCount)).toList
    }

  /** A slot's failed load, shown in the slot's card where its result would
    * be, with a retry when one is offered. */
  private def slotFailure[A](result: Signal[LoadState[A]], retry: Signal[Option[() => Unit]]): HtmlElement =
    div(
      child.maybe <-- result.combineWith(retry).map {
        case (LoadState.Failed(f), r) => Some(FailureNotice(f, r))
        case _                        => None
      }
    )


  /** One side-by-side panel's spec: the panel's curves' own lifecycle carried
    * over the built spec, on the axes every panel shares. A panel with no
    * curve takes its legend entries from `kept`. */
  private def panelSpec(chart: PanelChart, axes: Option[PinnedAxes], kept: Option[KeptChart]): LoadState[js.Dynamic] =
    chart.curves.map(LECSpecBuilder.build(_, matched = chart.matched, origin = chart.origin,
      width = PanelChartWidth, height = PanelChartHeight, pinned = axes, kept = kept))

  /** Whether the Overlay chart can be built: `Loaded` when every side holding
    * a checked box has its answer, `Loading` while one has not, `Failed` with
    * the first failure in side order, `Idle` when no side holds a checked box.
    * A side is one visible card's drawn curves with its checked nodes. A side
    * with a checked node and `Idle` curves has not arrived, because its
    * request is sent `LECChartState.FetchDebounceMillis` after its grid
    * changed.
    * {{{
    * arrival(Vector((Loaded(curves), Set(n1)), (Idle, Set(n2))))   // Loading: the second side's request is due
    * arrival(Vector((Loaded(empty), Set(n1))))                     // Loaded(()): every checked column is hidden
    * arrival(Vector((Failed(f), Set.empty)))                       // Idle: the side holds no checked box
    * }}}
    */
  private[views] def arrival(sides: Vector[(LoadState[DrawnCurves], Set[NodeId])]): LoadState[Unit] =
    sides.collect { case (curves, checked) if checked.nonEmpty => askedSide(curves) }
      .foldLeft[LoadState[Unit]](LoadState.Idle)(laterArrival)

  /** The arrival of one side that holds a checked box. */
  private def askedSide(curves: LoadState[DrawnCurves]): LoadState[Unit] = curves match
    case LoadState.Idle | LoadState.Loading => LoadState.Loading
    case LoadState.Loaded(_)                => LoadState.Loaded(())
    case LoadState.Failed(failure)          => LoadState.Failed(failure)

  /** The later of two arrivals in the order `Idle`, `Loaded`, `Loading`,
    * `Failed`. Of two failures, the first stays. */
  private def laterArrival(first: LoadState[Unit], second: LoadState[Unit]): LoadState[Unit] =
    (first, second) match
      case (LoadState.Failed(_), _)                             => first
      case (_, LoadState.Failed(_))                             => second
      case (LoadState.Loading, _) | (_, LoadState.Loading)      => LoadState.Loading
      case (LoadState.Loaded(_), _) | (_, LoadState.Loaded(_))  => LoadState.Loaded(())
      case (LoadState.Idle, LoadState.Idle)                     => LoadState.Idle

  /** The Overlay chart: whether a visible card holds a checked box, and the
    * chart's series once every such card's answer has arrived. */
  private[views] final case class OverlayChart(anyChecked: Boolean, series: LoadState[Vector[ChartSeries]])

  /** What the Overlay chart keeps after `chart`: `KeptChart.after` over the
    * Overlay series, and nothing while the baseline card's own chart is
    * shown. */
  private[views] def overlayKeptAfter(
    previous: Option[KeptChart],
    chart:    Either[LoadState[js.Dynamic], OverlayChart]
  ): Option[KeptChart] = chart match
    case Left(_)        => None
    case Right(overlay) => KeptChart.after(previous, overlay.anyChecked, overlay.series)

  /** One Side by side panel's inputs: whether the panel is shown, and its
    * card's drawn curves, checked nodes, matched nodes, curve colours and
    * legend origin. */
  private[views] final case class PanelInput(
    shown:   Boolean,
    curves:  LoadState[DrawnCurves],
    visible: Set[NodeId],
    matched: Set[NodeId],
    colors:  Map[CurveKey, HexColor],
    origin:  Option[String]
  )

  /** One Side by side panel's chart: its curves paired with their colours,
    * with the matched nodes and the legend origin. The curves are `Idle` for
    * a panel that is not shown, and for one whose card holds no checked
    * box. */
  private[views] final case class PanelChart(
    curves:  LoadState[Vector[(LECNodeCurve, GridColumn, HexColor)]],
    matched: Set[NodeId],
    origin:  Option[String]
  ):
    /** Whether the panel keeps what it kept: false for an `Idle` panel, which
      * has nothing to draw. */
    def anyChecked: Boolean = curves match
      case LoadState.Idle                                                => false
      case LoadState.Loading | LoadState.Loaded(_) | LoadState.Failed(_) => true

    /** The panel's series, in the state of its curves. */
    def series: LoadState[Vector[ChartSeries]] = curves.map(LECSpecBuilder.series(_, matched, origin))

  /** The Side by side panels' charts, the baseline's and one per slot, with
    * the axes the shown panels' curves give. */
  private[views] final case class PanelCharts(axes: Option[PinnedAxes], baseline: PanelChart, slots: Vector[PanelChart])

  /** The panels' charts from their inputs. While a shown panel whose card
    * holds a checked box has not arrived, every such panel is `Loading`,
    * except a failed one, which is `Failed` at once. A panel drawn before the
    * others' answers arrive would be drawn again on other axes once they do.
    * A failed panel adds no curve to the axes, so it holds no panel back. A
    * shown panel whose card holds no checked box draws no chart, so it is
    * `Idle` throughout.
    */
  private[views] def panelCharts(baseline: PanelInput, slots: Vector[PanelInput]): PanelCharts =
    val shown = (baseline +: slots).filter(_.shown)
    val awaited = shown.exists(panel => panel.visible.nonEmpty && askedSide(panel.curves) == LoadState.Loading)
    def pairsOf(panel: PanelInput): Vector[(LECNodeCurve, GridColumn, HexColor)] =
      ColorAssigner.pairWithColors(curvesOf(panel.curves), panel.visible, panel.colors)
    def chartOf(panel: PanelInput): PanelChart =
      PanelChart(
        (panel.shown, panel.visible.nonEmpty, awaited, panel.curves) match
          case (false, _, _, _) | (true, false, _, _)                                       => LoadState.Idle
          case (true, true, true, LoadState.Failed(failure))                                => LoadState.Failed(failure)
          case (true, true, true, LoadState.Idle | LoadState.Loading | LoadState.Loaded(_)) => LoadState.Loading
          case (true, true, false, curves)                                                  => curves.map(_ => pairsOf(panel)),
        panel.matched, panel.origin)
    PanelCharts(PinnedAxes.fromCurves(shown.flatMap(pairsOf).map(_._1)), chartOf(baseline), slots.map(chartOf))

  /** What the Side by side panels keep of the last charts that had a curve:
    * the axes the panels shared, and each panel's own chart. */
  private[views] final case class PanelsKept(axes: Option[PinnedAxes], baseline: Option[KeptChart], slots: Vector[Option[KeptChart]])

  /** What the panels keep after `charts`. The axes are those the charts
    * give, or else the axes kept, and nothing while no shown panel's card
    * holds a checked box. Each panel's chart follows `KeptChart.after`. */
  private[views] def panelsKeptAfter(previous: PanelsKept, charts: PanelCharts): PanelsKept =
    PanelsKept(
      (charts.baseline +: charts.slots).exists(_.anyChecked) match
        case false => None
        case true  => charts.axes.orElse(previous.axes),
      KeptChart.after(previous.baseline, charts.baseline.anyChecked, charts.baseline.series),
      previous.slots.zip(charts.slots).map((kept, chart) => KeptChart.after(kept, chart.anyChecked, chart.series))
    )

  /** One tile of the side-by-side grid: swatch + branch name header over
    * that branch's own chart. */
  private def chartPanel(
    branchName: Signal[String],
    swatchColor: Signal[HexColor],
    spec: Signal[LoadState[js.Dynamic]],
    frames: ChartFrames,
    bridge: ChartHoverBridge,
    paramStore: ChartParamStore
  ): HtmlElement =
    div(
      cls := "lec-panel",
      div(
        cls := "lec-panel-header",
        span(cls := "color-swatch", styleAttr <-- swatchColor.map(c => s"background-color: ${c.value};")),
        span(cls := "lec-panel-name", child.text <-- branchName)
      ),
      LECChartView(spec, frames, bridge, paramStore)
    )

  /** Header for the baseline slot card: a picker row (scenario + tree, the
    * bare `TreeListView`, which keeps the tree-list loading logic, then the
    * palette control at the row's end), the history slider, and an action row
    * (Pin curves, copy, eye). */
  private def renderBaselineHead(
    treeViewState: TreeViewState,
    scenarioState: ScenarioState,
    appConfigState: AppConfigState,
    compareState: CompareState,
    baselineHistoryState: TreeHistoryState,
    pickersBlockedBy: Signal[List[String]]
  ): HtmlElement =
    // Whether the baseline card's scenario menu is open.
    val scenarioMenuOpen: Var[Boolean] = Var(false)
    div(
      cls := "slot-card-content",
      div(
        cls := "slot-card-picker",
        // Both pickers are blocked while the baseline is pinned to an earlier
        // commit, which another branch or tree may not hold. The panel's
        // refresh button is not. A blocked scenario control is inert, so
        // neither the pointer nor the keyboard opens its menu. Its wrapper is
        // hidden with it while scenarios are off.
        TreeListView(
          treeViewState,
          onNewTree = None,
          leadingControl = Some(
            FormInputs.blockable(
              BranchBar.picker(
                scenarioState,
                scenarioState.activeBranch.signal.map(Some(_)),
                scenarioMenuOpen,
                scenarioState.switchTo
              ).amend(InertAttr <-- pickersBlockedBy.map(_.nonEmpty)),
              pickersBlockedBy
            ).amend(display <-- appConfigState.scenariosEnabled.signal.map(if _ then ShownPicker else HiddenPicker))
          ),
          selectBlockedBy = pickersBlockedBy,
          bare = true
        ),
        SlotPalettePicker(
          compareState.baselinePalette.signal,
          compareState.baselinePalette.set,
          () => compareState.baselinePalette.set(CardPalette.Default)
        )
      ),
      // History slider under the picker: rewind the baseline to an earlier stop.
      div(
        cls := "slot-card-slider",
        HistorySlider(baselineHistoryState.commits, compareState.baselineAt.signal, compareState.baselineAt.set(_)),
        slotFailure(
          baselineHistoryState.history.signal,
          treeViewState.selectedTreeId.signal.combineWith(scenarioState.activeBranch.signal).map { (tid, branch) =>
            tid.map(t => () => baselineHistoryState.loadHistory(t, branch, WorkspaceTreeEndpoints.DefaultHistoryLimit))
          }
        )
      ),
      // Actions row — Pin curves, copy-for-compare and the eye, right-aligned,
      // the eye lining up with the comparand rows' rightmost button. The copy
      // carries the baseline's grid as it is, with the boxes its run checked.
      div(
        cls := "slot-card-actions",
        renderPinCurves(treeViewState.chartState, disabledWhile = Val(false)),
        renderCopyButton(compareState, () =>
          // The baseline as it is at the user's copy click.
          Some(SideSnapshot(
            SlotCoordinate.activeTab(scenarioState.activeBranch.now(), compareState.baselineAt.now()),
            treeViewState.chartState.grid.now()
          ))
        ),
        renderEyeToggle(compareState.baselineHidden.signal, () => compareState.baselineHidden.update(!_))
      )
    )

  /** Header for a comparand slot card: picker row (scenario + tree, then the
    * palette control at the row's end) over an action row (Pin curves, copy,
    * mirror, eye, remove) so the buttons never crowd the selects in a narrow
    * card. Mirror makes this slot's grid follow the baseline's; eye hides only
    * its chart contribution; remove tears it down. */
  private def renderComparandHead(
    scenarioState: ScenarioState,
    slot: CompareSlot,
    poolIdx: Int,
    compareState: CompareState,
    activeTreeId: Signal[Option[TreeId]]
  ): HtmlElement =
    div(
      cls := "slot-card-content",
      div(
        cls := "slot-card-picker",
        renderBranchPicker(scenarioState, slot),
        SlotPalettePicker(
          slot.state.palette.signal,
          slot.state.palette.set,
          () => slot.state.palette.set(slot.state.defaultPalette)
        )
      ),
      // History slider under the picker: rewind this comparand to an earlier
      // stop (past-vs-current against the baseline at head).
      div(
        cls := "slot-card-slider",
        HistorySlider(slot.historyState.commits, slot.state.atSignal, slot.state.setAt(_)),
        slotFailure(
          slot.historyState.history.signal,
          activeTreeId.combineWith(slot.state.placeSignal).map { (tid, place) =>
            comparandHistory(tid, place).map((treeId, branch) =>
              () => slot.historyState.loadHistory(treeId, branch, WorkspaceTreeEndpoints.DefaultHistoryLimit))
          }
        ),
        // The changed-node markers of this slot's tree come from the diff.
        slotFailure(slot.diffState.diffResult.signal, Val(None))
      ),
      div(
        cls := "slot-card-actions",
        // Pin curves is blocked while Mirror is on, so the card's boxes have
        // one owner.
        FormInputs.blockable(
          renderPinCurves(slot.treeViewState.chartState, disabledWhile = slot.state.mirror.signal),
          slot.state.mirror.signal.map(Option.when(_)(BlockedMessages.PinWhileMirrored).toList)
        ),
        renderCopyButton(compareState, () =>
          // The slot as it is at the user's copy click.
          slot.state.target.now().toCoordinate.map(c =>
            SideSnapshot(c, slot.treeViewState.chartState.grid.now()))
        ),
        renderMirrorToggle(slot.state.mirror.signal, () => slot.state.mirror.update(!_)),
        renderEyeToggle(slot.state.hidden.signal, () => slot.state.hidden.update(!_)),
        button(
          cls := "slot-card-remove",
          tpe := "button",
          title := RemoveTooltip,
          RemoveGlyph,
          onClick --> (_ => compareState.removeRow(poolIdx))
        )
      )
    )

  /** A card's Pin curves switch: while it is on, a query run leaves the
    * card's checked boxes as they are, and the card's marks still move. */
  private def renderPinCurves(chart: LECChartState, disabledWhile: Signal[Boolean]): HtmlElement =
    Switch(
      PinCurvesLabel,
      chart.curvesPinned,
      disabledWhile,
      chart.curvesPinned.map(if _ then NoticeMessages.CurvesPinned else NoTooltip),
      chart.setCurvesPinned
    ).amend(cls := "form-preview-toggle")

  /** Mirror toggle: while on, this row's grid follows the baseline's columns,
    * selections and the boxes the user checked there, kept to the nodes in
    * this row's tree, the row runs the baseline's last query against its own
    * tree, and the row's boxes are disabled. The row hides and shows its own
    * columns. */
  private def renderMirrorToggle(mirror: Signal[Boolean], toggle: () => Unit): HtmlElement =
    button(
      cls := "mirror-toggle",
      cls("mirror-toggle--on") <-- mirror,
      tpe := "button",
      title <-- mirror.map {
        case true  => MirrorOnTooltip
        case false => MirrorOffTooltip
      },
      Icons.mirror("mirror-icon"),
      onClick --> (_ => toggle())
    )

  /** Eye toggle bound to a hidden flag (the baseline's or a slot's): shows the
    * open eye while charted, the struck-through eye while hidden. */
  private def renderEyeToggle(hidden: Signal[Boolean], toggle: () => Unit): HtmlElement =
    button(
      cls := "eye-toggle",
      cls("eye-toggle--hidden") <-- hidden,
      tpe := "button",
      title <-- hidden.map {
        case true  => ShowInChartTooltip
        case false => HideFromChartTooltip
      },
      child <-- hidden.map {
        case true  => Icons.eyeOff("eye-icon")
        case false => Icons.eye("eye-icon")
      },
      onClick --> (_ => toggle())
    )

  /** A sliding toggle over a closed set: every option's label sits in one pill
    * track, and the thumb slides under the current one. */
  private def renderSlidingToggle[A](
    current: Signal[A],
    options: Seq[A],
    label:   A => String,
    choose:  A => Unit
  ): HtmlElement =
    div(
      cls := "compare-layout-toggle",
      span(
        cls := "compare-layout-thumb",
        styleAttr <-- current.map(c =>
          s"width: ${100.0 / options.size}%; transform: translateX(${options.indexOf(c) * 100}%);")
      ),
      options.map { l =>
        button(
          cls := "compare-layout-option",
          cls("compare-layout-option--active") <-- current.map(_ == l),
          tpe := "button",
          label(l),
          onClick --> (_ => choose(l))
        )
      }
    )

  /** The comparison cards holding a chosen target, as (slot index, branch) in
    * slot order. */
  private[views] def engagedSlots(targets: Vector[CompareTarget]): Vector[(Int, BranchChoice)] =
    targets.zipWithIndex.flatMap { (target, i) => target.toCoordinate.map(c => (i, c.branch)) }

  /** Pure seeding rule for a branch entering the comparison.
    *
    * Baseline holding a node other than the active root → the counterparts of
    * the whole baseline on the compared branch (same node id present in that
    * branch's tree), in deterministic id order, capped.
    * Baseline empty, or holding only the active root → the active tree's root:
    * it is returned as the node to check on the ACTIVE card (a real, persistent
    * checked box) unless the baseline already holds it, and seeds the compare
    * side with the active root where its counterpart exists, otherwise with the
    * compare tree's own root — so a cross-tree slot, whose node ids are
    * disjoint from the active tree's, still gets a root-vs-root two-sided
    * comparison instead of a blank compare side, whichever slot's pass checked
    * the active root first.
    *
    * @return (node to check on the active card, nodes to check on the compare
    *         card)
    */
  private[views] def computeSeed(
    baseline: Set[NodeId],
    activeRoot: Option[NodeId],
    compareTreeNodeIds: Set[NodeId],
    compareRoot: Option[NodeId],
    cap: Int
  ): (Option[NodeId], List[NodeId]) =
    NonEmptyChunk.fromIterableOption(baseline -- activeRoot) match
      case Some(_) => (None, baseline.toList.filter(compareTreeNodeIds.contains).sortBy(_.value).take(cap))
      case None    => (activeRoot.filterNot(baseline.contains), activeRoot.filter(compareTreeNodeIds.contains).orElse(compareRoot).toList)

  /** The grid a mirroring slot follows: the baseline's hand-checked boxes kept
    * to the nodes the slot's tree holds, plus the slot's own run boxes. While
    * the slot's tree is not loaded it is the baseline's grid without checked
    * boxes. */
  private def mirrorSource(baseline: CurveGrid, runBoxes: Set[NodeId], slotTree: LoadState[RiskTree]): CurveGrid =
    slotTree.toOption.fold(baseline.withNoneChecked) { tree =>
      val held = tree.nodeIds
      baseline.handOnly.restrictedTo(held).withRunBoxes(runBoxes.intersect(held))
    }

  /** The nodes checked on a card, and those among them that the last change
    * added. */
  private[views] final case class NodesChecked(held: Set[NodeId], added: Set[NodeId])

  private[views] object NodesChecked:
    val none: NodesChecked = NodesChecked(Set.empty, Set.empty)

    /** The step to `now` from `before`.
      * {{{
      * next(NodesChecked(Set(a), Set(a)), Set(a, b))   // NodesChecked(Set(a, b), Set(b))
      * }}}
      */
    def next(before: NodesChecked, now: Set[NodeId]): NodesChecked =
      NodesChecked(now, now -- before.held)

  /** What seeding one comparand card reads, sampled with the event that seeds
    * it: the slot's target, what its card is owed, its Mirror flag and its
    * grid, and the tab's grid and loaded tree. */
  private final case class SeedInput(
    target:       CompareTarget,
    pendingSeed:  CardSeed,
    mirror:       Boolean,
    slotGrid:     CurveGrid,
    baselineGrid: CurveGrid,
    activeTree:   LoadState[RiskTree]
  )

  /** The values `seedCompareCard` decides on for `slot`, combined into one
    * signal so a seeding subscription samples them with its trigger. */
  private def seedInput(treeViewState: TreeViewState, slot: CompareSlot): Signal[SeedInput] =
    slot.state.target.signal
      .combineWith(slot.state.pendingSeed.signal, slot.state.mirror.signal,
        slot.treeViewState.chartState.grid, treeViewState.chartState.grid, treeViewState.selectedTree)
      .map(SeedInput.apply.tupled)

  /** One seeding pass for a slot's card, whose tree `compareTree` is loaded.
    * It fills the card with what the card is owed, and the card is then owed
    * nothing.
    *
    * A copy takes the grid it carries, kept to the nodes its tree holds. A
    * card owed the baseline's counterparts takes the derived seed, which waits
    * for the tab's tree to load: the tab's own load seeds every waiting card.
    * That seed is checked under Inherent through `checkAll`, on the grids
    * sampled with the event, so the limit applies. A mirroring card takes nothing and is owed nothing, because its
    * grid follows the baseline, and seeding it must not check the active root
    * on the baseline through the empty-baseline fallback.
    *
    * The baseline read is every box the active card held when the seeding
    * event fired, the boxes its run checked included. A root checked by a pass
    * on an earlier event is a nonempty baseline. A root checked by another
    * slot's pass on the same event is not, because that write runs after the
    * event.
    */
  private def seedCompareCard(
    treeViewState: TreeViewState,
    slot:          CompareSlot,
    compareTree:   RiskTree,
    in:            SeedInput
  ): Unit =
    val compareIds = compareTree.nodeIds
    val slotChart  = slot.treeViewState.chartState
    (in.target, in.pendingSeed, in.mirror, in.activeTree) match
      case (CompareTarget.NotChosen, _, _, _) | (_, CardSeed.NotOwed, _, _) => ()
      case (CompareTarget.Target(_), CardSeed.Copied(_) | CardSeed.FromBaseline, true, _) =>
        slot.state.pendingSeed.set(CardSeed.NotOwed)
      case (CompareTarget.Target(_), CardSeed.Copied(grid), false, _) =>
        slot.state.pendingSeed.set(CardSeed.NotOwed)
        slotChart.setGrid(grid.restrictedTo(compareIds))
      case (CompareTarget.Target(_), CardSeed.FromBaseline, false, LoadState.Loaded(activeTree)) =>
        slot.state.pendingSeed.set(CardSeed.NotOwed)
        val (rootToSelect, seeds) =
          computeSeed(in.baselineGrid.checkedNodes, Some(activeTree.rootId), compareIds, Some(compareTree.rootId),
            LECChartState.MaxCheckedNodes)
        rootToSelect.foreach(root => treeViewState.chartState.checkAll(GridColumn.Inherent, List(root), in.baselineGrid))
        slotChart.checkAll(GridColumn.Inherent, seeds, in.slotGrid)
      // The tab's tree is not loaded: the card stays owed, and that load seeds it.
      case (CompareTarget.Target(_), CardSeed.FromBaseline, false, _) => ()

  /** Scenario control and tree picker for one Compare slot, the scenario
    * first. Every branch and every tree of the chosen branch is offered,
    * whatever the baseline and the other slots show. The tree `<select>` is
    * disabled until a scenario is chosen.
    */
  private def renderBranchPicker(scenarioState: ScenarioState, slot: CompareSlot): HtmlElement =
    // Whether this card's scenario menu is open.
    val scenarioMenuOpen: Var[Boolean] = Var(false)

    // A scenario choice sets the coordinate's branch, preserving any tree
    // override already chosen. Another branch is read at its head: the pin
    // named a version of the branch left behind. The card keeps its columns,
    // and its checked boxes go with the reload.
    def chooseBranch(branch: BranchChoice): Unit =
      slot.state.target.update { held =>
        CompareTarget.Target(SlotCoordinate(branch, held.toCoordinate.flatMap(_.treeOverride), None))
      }

    // Tree select sets the coordinate's tree override: "" = follow the tab's
    // active tree (default); a tree id = pin this slot to that tree
    // (cross-tree compare). Only meaningful once a branch is chosen. A tree
    // switch empties the slot's grid, as it does the baseline's.
    def applyTreeOverride(raw: String): Unit =
      // The slot's coordinate as it is at the user's tree choice.
      slot.state.target.now() match
        case CompareTarget.Target(coord) =>
          val over = raw match
            case NothingChosen => None
            case id            => TreeId.fromString(id).toOption
          slot.treeViewState.chartState.clearGrid()
          slot.state.target.set(CompareTarget.Target(coord.copy(treeOverride = over)))
        case CompareTarget.NotChosen => ()

    // Tree options come from the slot's own branch's tree list (the slot's
    // TreeViewState tracks the slot's chosen branch).
    val treeOptions: Signal[List[(String, String)]] =
      slot.treeViewState.availableTrees.map(_.toOption.fold(Nil)(_.map(t => t.id.value.toString -> t.name.value)))

    // A tree can only be chosen once a branch is.
    val treeDisabled: Signal[Boolean] =
      slot.state.target.signal.map {
        case CompareTarget.NotChosen => true
        case CompareTarget.Target(_) => false
      }

    div(
      cls := "slot-select-pair",
      BranchBar.picker(
        scenarioState,
        slot.state.target.signal.map(_.toCoordinate.map(_.branch)),
        scenarioMenuOpen,
        chooseBranch
      ),
      select(
        cls := "compare-tree-select",
        cls("compare-select--disabled") <-- treeDisabled,
        disabled <-- treeDisabled,
        children <-- treeOptions.map { trees =>
          ((NothingChosen -> SameTreeOption) :: trees).map { (v, treeLabel) =>
            option(value := v, treeLabel)
          }
        },
        controlled(
          value <-- slot.state.target.signal.map {
            case CompareTarget.Target(coord) => coord.treeOverride.map(_.value.toString).getOrElse(NothingChosen)
            case CompareTarget.NotChosen     => NothingChosen
          },
          onInput.mapToValue --> { raw => applyTreeOverride(raw) }
        )
      )
    )
