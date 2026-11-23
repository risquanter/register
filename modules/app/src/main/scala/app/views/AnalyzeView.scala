package app.views

import com.raquo.laminar.api.L.*
import zio.NonEmptyChunk

import scala.scalajs.js

import app.components.{FormInputs, BranchBar, BranchCard, SlotPalettePicker, Icons, HistorySlider, LecChartControls, FailureNotice, MitigationPanel}
import app.chart.{LECSpecBuilder, ColorAssigner, CompareColorAssigner, GridColumn, PaletteData, PinnedAxes}
import app.state.{TreeViewState, TreeHistoryState, AnalyzeQueryState, LoadState, ChartHoverBridge, ChartParamStore, ScenarioState, AppConfigState, CardLayout, CompareLayout, CompareState, CompareSlot, CompareSlotState, CompareTarget, CurveGrid, LECChartState, SideSnapshot, SlotCoordinate, toCoordinate}
import com.risquanter.register.domain.data.{LECNodeCurve, RiskNode, RiskTree}
import com.risquanter.register.domain.data.iron.{BranchChoice, CommitHash, MitigationId, NodeId, TreeId, ScenarioName}
import com.risquanter.register.domain.data.iron.HexColor.HexColor

/** Analyze view — tree inspection, query pane, and LEC chart (ADR-028).
  *
  * Structural wrapper that composes components into the Analyze layout:
  *
  *   analyze-panel (one column, page-level scroll)
  *   ├── Query textarea (monospace) + Run button + parse error
  *   ├── QueryResultCard (satisfied badge, proportion, matches)
  *   ├── saved-tree-panel (Load Trees), full width
  *   │   ├── title row: "Load Trees" + sliding Stacked ⇄ Side-by-side toggle
  *   │   ├── slot-card stack — one BranchCard per slot, stacked or side by
  *   │   │   side (scrolling sideways past each card's minimum width), each
  *   │   │   with its (tree, branch) picker in the header and its own
  *   │   │   TreeDetailView in the body: baseline first (swatch + selects +
  *   │   │   refresh + eye), then one comparand card per row (swatch +
  *   │   │   selects + mirror + eye + remove; ✎ markers + mirror lock in the
  *   │   │   body)
  *   │   └── footer: add-tree button + sliding Overlay ⇄ Side-by-side toggle
  *   └── LECChartView in an adaptive panel
  *
  * Owns reactive subscriptions for:
  *   - Auto-expand: expands tree to reveal query-matched nodes
  *   - Auto-LEC: fires a card's curve request when what its grid and the
  *     query ask for changes
  */
object AnalyzeView:

  /** The curves one side draws, per node, each with its column. */
  private type DrawnCurves = Map[NodeId, List[(GridColumn, LECNodeCurve)]]

  /** How long a fetch waits for further changes of what it reads, in
    * milliseconds. Chosen by this project. One value for every fetch, so a
    * card's curves and its diff are requested for the same state. */
  private val FetchDebounceMillis: Int = 100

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
  private val MirrorOnTooltip: String      = "Stop mirroring the baseline's checked boxes"
  private val MirrorOffTooltip: String     = "Mirror the baseline's checked boxes"
  private val ShowInChartTooltip: String   = "Show in chart"
  private val HideFromChartTooltip: String = "Hide from chart"

  /** One comparand slot's Overlay-chart inputs, combined per emission: the
    * curves its card draws, the nodes its card holds a checked box for, its chosen
    * target, its palette family, its legend origin ("branch · tree"), and its
    * explicit per-node colour picks. */
  private final case class SlotOverlayInput(
    curves:         LoadState[DrawnCurves],
    visible:        Set[NodeId],
    target:         CompareTarget,
    palette:        Vector[HexColor],
    origin:         Option[String],
    explicitColors: Map[NodeId, HexColor]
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

    /** The baseline slot's colour family (default Aqua). Slot-keyed, not
      * branch: colours the baseline's overlay curves, its side-by-side panel
      * and card swatch, matching the single chart's own `nodeColorMap` (whose
      * `TreeViewState` is built on this same `baselinePalette` in `Main`). */
    val activePalette: Signal[Vector[HexColor]] =
      compareState.baselinePalette.signal

    /** Fire query against selected tree. No-op if no tree is selected. */
    def runQuery(): Unit = queryState.executeQuery()

    // Hover bridges — one per chart surface. The active branch's chart and
    // tree card share `hoverBridge`; each slot's card and its side-by-side
    // panel share that slot's own bridge, so hovering a row highlights only
    // its own card, and in side-by-side each panel's chart↔tree hover works
    // with plain node-id curve ids.
    val hoverBridge = new ChartHoverBridge()
    val slotHoverBridges = compareSlots.map(_ => new ChartHoverBridge())

    // One param store for every chart surface in this view: the annotation
    // toggles and interpolation choice survive not only re-embeds but also
    // display-mode switches, which replace the chart component instances.
    val chartParams = new ChartParamStore

    // ── Compare slots ──────────────────────────────────────────────
    // The baseline's nodes with a curve: the query's matches and the checked
    // nodes, as `chartState` derives them.
    val visibleNodeIds: Signal[Set[NodeId]] = treeViewState.chartState.visibleCurves

    /** Per-slot ✎ markers. A slot outside `rows`, or one with no chosen
      * target, holds a reset (empty) diff state, so no extra gating is
      * needed here. */
    val slotChangedNodeIds: Vector[Signal[Set[NodeId]]] =
      compareSlots.map(_.diffState.changedNodeIds)

    /** Comparand slots taking part right now, as (poolIdx, branch) in row
      * order — `engagedSlots` run over the row-ordered targets with its
      * returned row positions translated back to pool indices. */
    def engagedPoolSlots(
      rowTs: Vector[(Int, CompareTarget)],
      activeBranch: BranchChoice,
      activeTid: Option[TreeId],
      activeAt: Option[CommitHash]
    ): Vector[(Int, BranchChoice)] =
      engagedSlots(rowTs.map(_._2), activeBranch, activeTid, activeAt)
        .map { (rowPos, branch) => (rowTs(rowPos)._1, branch) }

    /** The baseline tab's place, as every engagement check reads it. */
    val activeTabSignal: Signal[(BranchChoice, Option[TreeId], Option[CommitHash])] =
      scenarioState.activeBranch.signal.combineWith(
        treeViewState.selectedTreeId.signal, compareState.baselineAt.signal)

    /** Per-slot Overlay inputs (`SlotOverlayInput`): the curves the slot's
      * card draws (deduplicated at their producer), the nodes its card holds
      * a checked box for — independent of the tab's own (the query pane runs against
      * the tab's active branch, so a slot's query set stays empty) — its
      * chosen target, and its palette family (the branch's assignment, or the
      * slot's default). */
    val slotOverlayInputs: Signal[Vector[SlotOverlayInput]] =
      Signal.combineSeq(compareSlots.map { slot =>
        slot.treeViewState.chartState.drawnCurves
          .combineWithFn(slot.treeViewState.chartState.visibleCurves, slot.state.target.signal, slot.state.palette.signal,
            slot.treeViewState.chartOrigin,
            slot.treeViewState.chartState.explicitColors)(SlotOverlayInput.apply)
      }).map(_.toVector)

    /** The single chart surface (used for both layouts whenever the panel
      * grid is not shown). No visible comparand side → the baseline's own
      * single-branch spec, untouched (baseline hidden with no comparands →
      * Idle). Overlay with visible comparands → the baseline (unless hidden)
      * plus every visible comparand contributes its own grid's curves,
      * coloured by branch family (`CompareColorAssigner`). Series ids carry
      * a stable per-pool-slot label (`active`/`s1`/`s2`…), so a slot keeps
      * its chart identity regardless of row position; the legend shows the
      * side as "branch · tree" (baseline marked "(active)").
      *
      * A side whose curves haven't landed yet simply contributes nothing on
      * this emission and fills in when its fetch settles — an already-drawn
      * partial chart is worth more than blanking to a loading state. Only
      * checked nodes with no curve at all show Loading. */
    val combinedSpecSignal: Signal[LoadState[js.Dynamic]] =
      // Every input is deduplicated: each map run below builds a NEW
      // js.Dynamic in overlay, and LECChartView re-embeds per emission.
      // specSignal, the drawn curves and the visible sets are distinct at
      // their producers; layout/rows/hidden/targets/activeBranch only change
      // on genuine user action.
      compareState.layout.signal
        .combineWith(
          treeViewState.chartState.specSignal
            .combineWith(treeViewState.chartState.drawnCurves, visibleNodeIds, activePalette,
              treeViewState.chartOrigin,
              treeViewState.chartState.explicitColors),
          compareState.rowTargets
            .combineWith(compareState.hiddenFlags, compareState.baselineHidden.signal)
            .combineWith(slotOverlayInputs, activeTabSignal)
        )
        .map {
          case (layout, (singleSpec, thisCurves, thisVisible, thisPalette, thisOrigin, thisExplicitColors),
                (rowTs, hidden, baselineHidden, slotInputs, (activeBranch, activeTid, baselineAt))) =>
            // Visible comparand sides: engaged (tab-collision + duplicate-place
            // dedup) minus the eye-hidden ones. Hide is a display filter only —
            // a hidden earlier slot still wins the dedup, so its duplicate
            // stays inert regardless.
            val visibleComparands =
              engagedPoolSlots(rowTs, activeBranch, activeTid, baselineAt).collect { case (pi, _) if !hidden(pi) => pi }
            (layout, visibleComparands.isEmpty) match
              // With comparands in side by side, the panel grid renders them and this signal isn't mounted.
              case (_, true) | (CompareLayout.SideBySide, false) =>
                if baselineHidden then LoadState.Idle else singleSpec
              case (CompareLayout.Overlay, false) =>
                val baselineSide =
                  Option.unless(baselineHidden)(CompareColorAssigner.OverlaySide(curvesOf(thisCurves), thisVisible, thisPalette, "active",
                    thisOrigin.getOrElse(BranchBar.branchDisplayName(activeBranch)) + " (active)",
                    thisExplicitColors))
                val comparandSides = visibleComparands.map(pi => (pi, slotInputs(pi)))
                val curvesToCheck =
                  Option.unless(baselineHidden)(thisCurves).toVector ++ comparandSides.map(_._2.curves)
                curvesToCheck.collectFirst { case LoadState.Failed(failure) => failure } match
                  case Some(failure) => LoadState.Failed(failure)
                  case None =>
                    val sides = baselineSide.toVector ++ comparandSides.map { (pi, input) =>
                      val branchName = input.target.toCoordinate.map(c => BranchBar.branchDisplayName(c.branch)).getOrElse("")
                      CompareColorAssigner.OverlaySide(curvesOf(input.curves), input.visible, input.palette, s"s${pi + 1}",
                        input.origin.getOrElse(branchName), input.explicitColors)
                    }
                    val paired = CompareColorAssigner.pairForOverlay(sides)
                    if paired.nonEmpty then LoadState.Loaded(LECSpecBuilder.buildFromSeries(paired, pinned = None, responsive = true, zoomable = true))
                    else if (baselineHidden || thisVisible.isEmpty) && comparandSides.forall(_._2.visible.isEmpty) then LoadState.Idle
                    else LoadState.Loading
        }

    /** Per-slot Side-by-side inputs — as `slotOverlayInputs` plus the slot's
      * own node colour map, since each panel keeps its normal single-branch
      * node colours. */
    val slotPanelInputs: Signal[Vector[(LoadState[DrawnCurves], Set[NodeId], Map[NodeId, HexColor], Option[String])]] =
      Signal.combineSeq(compareSlots.map { slot =>
        slot.treeViewState.chartState.drawnCurves
          .combineWith(slot.treeViewState.chartState.visibleCurves, slot.treeViewState.nodeColorMap,
            slot.treeViewState.chartOrigin)
      }).map(_.toVector)

    /** Side-by-side panel specs — the active branch's panel plus one per
      * slot (Idle for a slot that isn't engaged), each branch's own curves
      * in its own normal single-branch node colours, every panel pinned to
      * the shared extents of all engaged panels' visible curves (per-panel
      * autoscaling would silently defeat the comparison). Emitted together
      * so every panel always shares one `PinnedAxes` computation. */
    val sideBySideSpecs: Signal[(LoadState[js.Dynamic], Vector[LoadState[js.Dynamic]])] =
      compareState.baselineHidden.signal
        .combineWith(
          treeViewState.chartState.drawnCurves
            .combineWith(visibleNodeIds, treeViewState.nodeColorMap, treeViewState.chartOrigin),
          compareState.rowTargets
            .combineWith(compareState.hiddenFlags, slotPanelInputs, activeTabSignal)
        )
        .map {
          case (baselineHidden, (thisCurves, thisVisible, thisColors, thisOrigin),
                (rowTs, hidden, slotInputs, (activeBranch, activeTid, baselineAt))) =>
            // Panels shown = engaged (tab collision + duplicate-place dedup)
            // minus the eye-hidden ones — so the panel grid always agrees with
            // the overlay and the card stack on which sides show. Hidden panels
            // also drop out of the shared pinned-axis extents.
            val visiblePool =
              engagedPoolSlots(rowTs, activeBranch, activeTid, baselineAt).collect { case (pi, _) if !hidden(pi) => pi }.toSet
            val thisPairs = ColorAssigner.pairWithColors(curvesOf(thisCurves), thisVisible, thisColors)
            val slotPairs = slotInputs.zipWithIndex.map { case ((curves, visible, colors, _), pi) =>
              Option.when(visiblePool.contains(pi))(ColorAssigner.pairWithColors(curvesOf(curves), visible, colors))
            }
            val baselinePairsForPin = if baselineHidden then Vector.empty else thisPairs
            val pinned = PinnedAxes.fromCurves((baselinePairsForPin ++ slotPairs.flatten.flatten).map(_._1))
            val slotSpecs = slotInputs.zip(slotPairs).map {
              case ((curves, visible, _, origin), Some(pairs)) => panelSpec(curves, visible, pairs, pinned, origin)
              case (_, None)                                   => LoadState.Idle
            }
            (panelSpec(thisCurves, thisVisible, thisPairs, pinned, thisOrigin), slotSpecs)
        }

    /** Per slot, what seeding its card reads, sampled by the two seeding
      * subscriptions. */
    val seedInputs: Vector[Signal[SeedInput]] =
      compareSlots.map(seedInput(treeViewState, _, compareState, scenarioState))

    // ── Node lookup for name resolution in QueryResultCard ───────
    val nodeLookup: Signal[Map[NodeId, RiskNode]] =
      treeViewState.selectedTree.map {
        case LoadState.Loaded(tree) => tree.nodes.map(n => n.id -> n).toMap
        case _                      => Map.empty
      }

    // Each slot is one self-contained card: its (tree, branch) picker in the
    // header, its own tree view in the body — baseline first, one comparand card
    // per tree (keyed by pool index so a card keeps its element and picker DOM as
    // rows change). Comparand cards carry the ✎ markers and the mirror lock, and
    // start collapsed, expanding when their tree loads. The title row switches
    // the cards between stacked and side by side; the add-tree button and the
    // chart layout toggle sit in the footer below the cards.
    val savedTreePanel = div(
      cls := "saved-tree-panel",
      div(
        cls := "load-trees-header",
        h3(cls := "load-trees-title", "Load Trees"),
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
            baselineHistoryState,
            // The slot refresh is a no-op for slots not holding a tree (a slot's
            // selectedTreeId is cleared whenever its row is torn down), so it's safe
            // to pass ungated. The last query runs again against the reloaded tree.
            onRefreshExtra = () =>
              compareSlots.foreach(_.treeViewState.refreshSelectedTree())
              queryState.reloadResult()
          ),
          // The override link edits the head of the active branch, so it is
          // offered only while the baseline shows the head; the body is built
          // again when the baseline moves on or off it.
          body = div(
            child <-- compareState.baselineAt.signal.map(_.isEmpty).distinct.map { atHead =>
              TreeDetailView(
                treeViewState, queryState.satisfyingNodeIds, hoverBridge,
                // Rewinding the baseline does NOT lock the grid — the pin is
                // a read dimension; a checked box still draws through history.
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
                    designUnsaved.map(if _ then List(BlockedMessages.DesignUnsavedWork) else Nil)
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
              otherSlots = compareSlots.map(_.state).filterNot(_ eq slot.state),
              activeTreeId = treeViewState.selectedTreeId.signal
            ),
            body = TreeDetailView(
                     slot.treeViewState,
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
            "+ Compare tree",
            onClick --> (_ => compareState.addRow())
          ),
          compareFullBlockers(compareState)
        ),
        renderSlidingToggle(compareState.layout.signal, CompareLayout.values.toSeq, _.label, compareState.layout.set)
      )
    )

    val analyzePanel = div(
      cls := "analyze-panel",
      // ── Reactive subscriptions (bound to element lifecycle) ────
      // Auto-expand: reveal query-matched nodes in tree
      queryState.queryResult.signal.changes --> {
        case LoadState.Loaded(resp) if resp.satisfied && resp.satisfyingNodeIds.nonEmpty =>
          treeViewState.expandToRevealNodes(resp.satisfyingNodeIds.toSet)
        case _ => ()
      },
      // Sync satisfyingNodeIds into chartState for visibleCurves derivation
      queryState.satisfyingNodeIds.changes --> { ids =>
        treeViewState.chartState.satisfyingNodeIds.set(ids)
      },
      // Clear the previous tree's query result on tree switch — mirrors
      // chartState.reset() (called from TreeViewState.loadTreeStructure)
      // so a stale query's matched nodes can't leak into the newly
      // selected tree's chart / Compare curve fetch.
      treeViewState.selectedTreeId.signal.changes --> { _ => queryState.resetResult() },
      // A branch switch reads the same tree on the other branch, and the last
      // query runs again there.
      scenarioState.activeBranch.signal.changes --> { _ => queryState.reloadResult() },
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
      // first — Analyze has no in-progress draft that this could discard.
      treeViewState.selectedTree.changes
        .collect { case LoadState.TreeAbsent(_) => () } --> { _ =>
          treeViewState.selectedTreeId.set(None)
        },
      // Auto-LEC: fetch the baseline's curves when what its grid and the query
      // ask for changes. Nothing asked for clears the cache.
      treeViewState.chartState.requested.changes
        .debounce(FetchDebounceMillis) --> { _ =>
          treeViewState.chartState.reloadCurrentCurves()
        },
      // Per slot: reload the diff whenever the selected tree, the tab's own
      // active branch, or the slot's place changes. Slot empty → reset to
      // Idle. Debounced in
      // step with the curve-fetch subscription below — both read the slot's
      // target, so an undebounced diff fetch racing ahead of the (still-
      // debounced) curve fetch would briefly label stale curve data with
      // the newly-chosen branch's name.
      compareSlots.map { slot =>
        treeViewState.selectedTreeId.signal
          .combineWith(slot.state.placeSignal, scenarioState.activeBranch.signal, compareState.baselineAt.signal)
          .changes.debounce(FetchDebounceMillis) --> {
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
          .changes.debounce(FetchDebounceMillis) --> { (activeTid, place) =>
            comparandHistory(activeTid, place) match
              case Some((treeId, branch)) => slot.historyState.loadHistory(treeId, branch)
              case None                   => slot.historyState.reset()
          }
      },
      // Baseline slider stops: the active tree's history on the active branch.
      treeViewState.selectedTreeId.signal
        .combineWith(scenarioState.activeBranch.signal)
        .changes.debounce(FetchDebounceMillis) --> {
          case (Some(tid), branch) => baselineHistoryState.loadHistory(tid, branch)
          case _                   => baselineHistoryState.reset()
        },
      // Per slot: reset the slot's target when it stops being a
      // valid choice. Two independent triggers, deliberately kept separate so
      // a scenario-list refresh can never be mistaken for a branch change:
      //   - the tab's own (branch, effective tree) pair moving onto the slot
      //     (a side compared against itself) — driven by active-branch changes
      //     only;
      //   - the scenario the slot names being deleted from the shared list
      //     (reachable via any view's per-row delete) — driven by list changes
      //     only, and trusted only from a Loaded list.
      // Without this the picker's option disappears (DOM shows the placeholder)
      // while the Var keeps the stale value, so fetches keep firing against it.
      // Tree browsing on the active tab is NOT a reset trigger: a collision
      // caused by switching the active tree onto the slot leaves the slot
      // chosen but disengaged (the effective-tree subscription handles that)
      // and re-engages when the tree moves away — reversible, never destroyed.
      // Each samples its own target and the tab's selected tree with the
      // trigger, and is triggered only by the external signal (ADR-019,
      // Self-Correcting Reactive Var).
      compareSlots.map { slot =>
        // Samples the baseline pin but is NOT triggered by it — a rewind must
        // never clear a comparand's chosen target.
        scenarioState.activeBranch.signal.changes
          .withCurrentValueOf(slot.state.target.signal, treeViewState.selectedTreeId.signal,
            compareState.baselineAt.signal) --> {
            case (active, CompareTarget.Target(coord), activeTid, baselineAt)
                if coord.collidesWith(active, activeTid, baselineAt) =>
              slot.state.target.set(CompareTarget.NotChosen)
            case _ => ()
          }
      },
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
      // disengages reversibly rather than invalidating the choice.
      compareSlots.map { slot =>
        slot.treeViewState.availableTrees.changes.withCurrentValueOf(slot.state.target.signal) --> { (list, target) =>
          (target, list) match
            case (CompareTarget.Target(SlotCoordinate(_, Some(tid), _)), LoadState.Loaded(trees))
                if !trees.exists(_.id == tid) =>
              slot.state.target.set(CompareTarget.NotChosen)
            case _ => ()
        }
      },
      // Per slot: point the slot's tree view at its EFFECTIVE tree — the
      // slot's tree override if it pins one (cross-tree compare), otherwise
      // the tab's own selected tree (the default: the slot follows the active
      // tree). Drop its state when the row is torn down (target cleared) or
      // there is no effective tree. A slot sharing the tab's place loads its
      // tree too, so a copy shows its card and its grid can be edited;
      // it stays out of the chart until its coordinate differs (engagement),
      // and `seedCompareCard` seeds it only from a copy's pending seed.
      // No "wait for the branch to catch up" guard is needed: the slot's
      // branch is derived from the same `target`, so it never lags the tree
      // across a transaction (the slot's own branch subscription refetches on
      // a branch change independently).
      compareSlots.map { slot =>
        treeViewState.selectedTreeId.signal
          .combineWith(slot.state.target.signal)
          .changes
          .withCurrentValueOf(slot.treeViewState.selectedTreeId.signal) --> {
            case (activeTid, CompareTarget.Target(coord), current) =>
              coord.effectiveTree(activeTid) match
                case Some(tid) if !current.contains(tid) => slot.treeViewState.selectTree(tid)
                case Some(_)                             => ()
                case None                                => slot.treeViewState.deselectTree()
            case _ =>
              slot.treeViewState.deselectTree()
          }
      },
      // Card seeding, per slot: a branch ENTERS the comparison exactly when
      // its card's tree finishes (re)loading with no node checked —
      // choosing or changing the slot's target, switching the selected tree,
      // and the refresh button all clear the card's checked boxes before their
      // fetch, while a toggle off/on with unchanged target+tree reloads
      // nothing, so preserved checked boxes are never re-seeded. The seed is
      // the baseline's counterparts on the compared branch (same node id
      // present in its tree), checked under Inherent. A baseline that is empty,
      // or holds only the active root, falls back to the active tree's root,
      // which becomes a real, persistent checked box on the active card. A card
      // whose tree loads first waits, and the active tree's own Loaded
      // transition seeds it.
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
      // Per slot: fetch its branch's curves for its own grid — the
      // counterpart of the tab's own Auto-LEC subscription above.
      compareSlots.map { slot =>
        slot.treeViewState.chartState.requested.changes
          .debounce(FetchDebounceMillis) --> { _ =>
            slot.treeViewState.chartState.reloadCurrentCurves()
          }
      },
      // Per slot: turning its Mirror on sets the slot's grid to the mirror
      // source, hidden marks included.
      compareSlots.map { slot =>
        slot.state.mirror.signal.changes.filter(identity)
          .withCurrentValueOf(treeViewState.chartState.grid, treeViewState.chartState.satisfyingNodeIds.signal,
            slot.treeViewState.selectedTree) --> { (_, baselineGrid, query, slotTree) =>
            slot.treeViewState.chartState.setGrid(mirrorSource(baselineGrid, query, slotTree))
          }
      },
      // Per slot: while its Mirror is on, a change of the baseline's grid, of
      // the query's matches or of the slot's tree makes the slot's grid follow
      // the mirror source. The slot keeps its own hidden marks. Mirror off
      // leaves the grid as it is and enables the card's boxes again.
      compareSlots.map { slot =>
        treeViewState.chartState.grid
          .combineWith(treeViewState.chartState.satisfyingNodeIds.signal, slot.treeViewState.selectedTree)
          .distinct.changes
          .withCurrentValueOf(slot.state.mirror.signal)
          .collect { case (baselineGrid, query, slotTree, true) => mirrorSource(baselineGrid, query, slotTree) } -->
          { source => slot.treeViewState.chartState.follow(source) }
      },
      // ── Query input panel ───────────────────────────────────────
      div(
        cls := "analyze-query-panel",
        div(
          cls := "analyze-query-header",
          h3("Query")
        ),
        div(
          cls := "form-field",
          label(cls := "form-label", "Query Expression"),
          textArea(
            cls := "form-input form-textarea query-textarea",
            placeholder := "Q[>=]^{2/3} x (leaf(x), gt_loss(p95(x, \"inherent\"), 5000000))",
            rows := 3,
            controlled(
              value <-- queryState.queryInput.signal,
              onInput.mapToValue --> queryState.queryInput
            ),
            onBlur.mapToUnit --> (_ => queryState.validateNow()),
            onKeyDown --> { ev =>
              if (ev.ctrlKey || ev.metaKey) && ev.key == "Enter" then
                ev.preventDefault()
                runQuery()
            }
          ),
          // Debounced keystroke validation — active only when instant validate is on
          queryState.queryInput.signal.changes
            .debounce(QueryValidateDebounceMillis)
            .withCurrentValueOf(queryState.instantValidate.signal)
            .collect { case (_, true) => () } --> { _ => queryState.validateNow() }
        ),
        // Instant validation checkbox
        div(
          cls := "form-field query-instant-validate",
          label(
            cls := "form-label-inline",
            input(
              typ := "checkbox",
              controlled(
                checked <-- queryState.instantValidate.signal,
                onInput.mapToChecked --> queryState.instantValidate
              )
            ),
            span(" Instant validation")
          )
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
                case true  => span("Evaluating…")
                case false => span("Run")
              },
              onClick --> (_ => runQuery())
            ),
            queryState.isExecuting.combineWith(queryState.queryInput.signal).map {
              case (true, _)                     => List(BlockedMessages.QueryEvaluating)
              case (false, text) if text.isBlank => List(BlockedMessages.QueryBlank)
              case (false, _)                    => Nil
            }
          )
        )
      ),
      // ── Query result card ───────────────────────────────────────
      QueryResultCard(queryState.queryResult.signal, nodeLookup),
      // ── Load Trees band: one card per tree ──────────────────────
      savedTreePanel,
      // ── LEC chart panel ─────────────────────────────────────────
      // Side-by-side with at least one visible comparand side → one chart per
      // side on shared pinned axes; every other state (Overlay, or
      // side-by-side with no visible comparand) → the single chart driven by
      // `combinedSpecSignal`. Rendered off the derived (layout, visible-side
      // pool indices) key, deduplicated — an active-branch switch that leaves
      // the visible set unchanged must not tear down and re-embed every panel
      // (the panels' own spec signals already react to the branch change). The
      // baseline panel is shown or hidden reactively inside the grid so its
      // eye toggle doesn't rebuild the whole grid.
      div(
        cls := "analyze-lec-panel",
        // The one native control panel (interpolation + annotation toggles) for
        // the whole chart area, driving the shared `chartParams` — so it applies
        // to the single/overlay chart and every side-by-side panel at once.
        LecChartControls(chartParams.signal, chartParams.setInterpolation, chartParams.toggleAnnotation),
        div(
          cls := "analyze-lec-chart-area",
          child <-- compareState.layout.signal
            .combineWith(compareState.rowTargets, compareState.hiddenFlags, activeTabSignal)
            .map { (layout, rowTs, hidden, activeTab) =>
              val (activeBranch, activeTid, baselineAt) = activeTab
              val visibleComparands =
                engagedPoolSlots(rowTs, activeBranch, activeTid, baselineAt).collect { case (pi, _) if !hidden(pi) => pi }
              (layout, visibleComparands)
            }
            .distinct
            .map {
              case (CompareLayout.SideBySide, visible) if visible.nonEmpty =>
                div(
                  cls := "lec-panel-grid",
                  child <-- compareState.baselineHidden.signal.map {
                    case true  => emptyNode
                    case false =>
                      chartPanel(
                        scenarioState.activeBranch.signal.map(BranchBar.branchDisplayName),
                        activePalette.map(PaletteData.familySwatch),
                        sideBySideSpecs.map(_._1),
                        hoverBridge,
                        chartParams
                      )
                  },
                  visible.map { pi =>
                    chartPanel(
                      compareSlots(pi).state.branchSignal.map(BranchBar.branchDisplayName),
                      compareSlots(pi).state.palette.signal.map(PaletteData.familySwatch),
                      sideBySideSpecs.map(_._2(pi)),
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
                  LECChartView(combinedSpecSignal, hoverBridge, chartParams)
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
  private def curvesOf(drawn: LoadState[DrawnCurves]): DrawnCurves = drawn match
    case LoadState.Loaded(curves) => curves
    case _                        => Map.empty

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
        "⧉",
        onClick --> (_ => snapshot().foreach(compareState.copyToNextFree))
      ),
      compareFullBlockers(compareState)
    )

  /** Why adding or copying a tree is blocked: every comparand slot is in use. */
  private def compareFullBlockers(compareState: CompareState): Signal[List[String]] =
    compareState.rows.signal.map { rows =>
      if rows.size >= CompareState.ComparedSlotCount then List(BlockedMessages.compareFull(CompareState.ComparedSlotCount))
      else Nil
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


  /** One side-by-side panel's spec lifecycle — mirrors `LECChartState
    * .specSignal`'s shape (no visible node → Idle; otherwise the drawn
    * curves' own lifecycle carried over the built spec), plus the shared
    * pinned axes every panel agrees on. */
  private def panelSpec(
    cacheState: LoadState[DrawnCurves],
    visible: Set[NodeId],
    pairs: Vector[(LECNodeCurve, GridColumn, HexColor)],
    pinned: Option[PinnedAxes],
    origin: Option[String]
  ): LoadState[js.Dynamic] =
    if visible.isEmpty then LoadState.Idle
    else cacheState.map(_ => LECSpecBuilder.build(pairs, origin = origin, width = PanelChartWidth, height = PanelChartHeight, pinned = pinned))

  /** One tile of the side-by-side grid: swatch + branch name header over
    * that branch's own chart. */
  private def chartPanel(
    branchName: Signal[String],
    swatchColor: Signal[HexColor],
    spec: Signal[LoadState[js.Dynamic]],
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
      LECChartView(spec, bridge, paramStore)
    )

  /** Header for the baseline slot card: swatch + tree/branch picker (the bare
    * `TreeListView`, which keeps the tree-list loading logic) + refresh + the
    * baseline eye — one picker row (the baseline carries a single action). */
  private def renderBaselineHead(
    treeViewState: TreeViewState,
    scenarioState: ScenarioState,
    appConfigState: AppConfigState,
    compareState: CompareState,
    baselineHistoryState: TreeHistoryState,
    onRefreshExtra: () => Unit
  ): HtmlElement =
    div(
      cls := "slot-card-content",
      div(
        cls := "slot-card-picker",
        SlotPalettePicker(
          compareState.baselinePalette.signal,
          compareState.baselinePalette.set,
          () => compareState.baselinePalette.set(PaletteData.Aqua)
        ),
        TreeListView(
          treeViewState,
          onNewTree = None,
          leadingControl = Some(BranchBar.picker(scenarioState, appConfigState.scenariosEnabled.signal)),
          onRefreshExtra = onRefreshExtra,
          bare = true
        )
      ),
      // History slider under the picker: rewind the baseline to an earlier stop.
      div(
        cls := "slot-card-slider",
        HistorySlider(baselineHistoryState.commits, compareState.baselineAt.signal, compareState.baselineAt.set(_)),
        slotFailure(
          baselineHistoryState.history.signal,
          treeViewState.selectedTreeId.signal.combineWith(scenarioState.activeBranch.signal).map { (tid, branch) =>
            tid.map(t => () => baselineHistoryState.loadHistory(t, branch))
          }
        )
      ),
      // Actions row — copy-for-compare and the eye, right-aligned, the eye
      // lining up with the comparand rows' rightmost button. The copy carries
      // the baseline's grid with the query's matches checked under Inherent,
      // which is what the baseline draws.
      div(
        cls := "slot-card-actions",
        renderCopyButton(compareState, () =>
          // The baseline as it is at the user's copy click.
          val chart = treeViewState.chartState
          Some(SideSnapshot(
            SlotCoordinate.activeTab(scenarioState.activeBranch.now(), compareState.baselineAt.now()),
            chart.grid.now().withInherentChecked(chart.satisfyingNodeIds.now())
          ))
        ),
        renderEyeToggle(compareState.baselineHidden.signal, () => compareState.baselineHidden.update(!_))
      )
    )

  /** Header for a comparand slot card: picker row (swatch + tree/branch picker)
    * over an action row (copy, mirror, eye, remove) so the buttons never crowd
    * the selects in a narrow card. Mirror makes this slot's grid follow the
    * baseline's; eye hides only its chart contribution; remove tears it down. */
  private def renderComparandHead(
    scenarioState: ScenarioState,
    slot: CompareSlot,
    poolIdx: Int,
    compareState: CompareState,
    otherSlots: Vector[CompareSlotState],
    activeTreeId: Signal[Option[TreeId]]
  ): HtmlElement =
    div(
      cls := "slot-card-content",
      div(
        cls := "slot-card-picker",
        SlotPalettePicker(
          slot.state.palette.signal,
          slot.state.palette.set,
          () => slot.state.palette.set(slot.state.defaultPalette)
        ),
        renderBranchPicker(scenarioState, slot, otherSlots, activeTreeId)
      ),
      // History slider under the picker: rewind this comparand to an earlier
      // stop (past-vs-current against the baseline at head).
      div(
        cls := "slot-card-slider",
        HistorySlider(slot.historyState.commits, slot.state.atSignal, slot.state.setAt(_)),
        slotFailure(
          slot.historyState.history.signal,
          activeTreeId.combineWith(slot.state.placeSignal).map { (tid, place) =>
            comparandHistory(tid, place).map((treeId, branch) => () => slot.historyState.loadHistory(treeId, branch))
          }
        ),
        // The changed-node markers of this slot's tree come from the diff.
        slotFailure(slot.diffState.diffResult.signal, Val(None))
      ),
      div(
        cls := "slot-card-actions",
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
          "−",
          onClick --> (_ => compareState.removeRow(poolIdx))
        )
      )
    )

  /** Mirror toggle: while on, this row's grid follows the baseline's columns,
    * selections and checked boxes, kept to the nodes in this row's tree, and
    * the row's boxes are disabled. The row hides and shows its own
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

  /** Slots taking part in the comparison right now, as (slot index, branch)
    * in slot order. A slot is engaged when it holds a chosen target whose
    * place (branch, effective tree, pin) differs from the tab's own — the
    * tab at its current pin `activeAt` (`baselineAt`) — AND from every earlier
    * engaged slot's. A duplicate is inert (earlier slot wins), exactly like a
    * tab collision: the slot's target is untouched, so it re-engages as soon
    * as a tree, branch or pin change differentiates it. */
  private[views] def engagedSlots(
    targets:      Vector[CompareTarget],
    activeBranch: BranchChoice,
    activeTreeId: Option[TreeId],
    activeAt:     Option[CommitHash]
  ): Vector[(Int, BranchChoice)] =
    targets.zipWithIndex
      .foldLeft((Vector.empty[SlotCoordinate], Vector.empty[(Int, BranchChoice)])) {
        case ((engaged, acc), (t, i)) =>
          t.toCoordinate match
            case Some(c)
                if !c.collidesWith(activeBranch, activeTreeId, activeAt) &&
                   !engaged.exists(e => c.samePlaceAs(e, activeTreeId)) =>
              (engaged :+ c, acc :+ (i, c.branch))
            case _ => (engaged, acc)
      }
      ._2

  /** Branch-select values to hide: a branch is excluded when picking it would
    * duplicate another slot's current coordinate. Picking a branch keeps the
    * slot's tree override and reads the head, so that is the coordinate
    * compared. */
  private[views] def excludedBranchValues(
    ownOverride: Option[TreeId],
    otherCoords: Vector[SlotCoordinate],
    activeTid: Option[TreeId]
  ): Set[String] =
    otherCoords
      .filter(c => SlotCoordinate(c.branch, ownOverride, None).samePlaceAs(c, activeTid))
      .map(c => BranchBar.branchOptionValue(c.branch))
      .toSet

  /** Tree-override values to hide (including "" = follow-active): a value is
    * excluded when choosing it would make this slot's coordinate equal another
    * slot's current one. Choosing a tree keeps the slot's pin, so that is the
    * coordinate compared. The same-branch restriction falls out of
    * `samePlaceAs` (a different-branch other can never match). An unparseable
    * non-empty value yields no candidate and so excludes nothing — it is
    * never treated as follow-active. */
  private[views] def excludedTreeOverrideValues(
    ownBranch: BranchChoice,
    ownAt: Option[CommitHash],
    overrideValues: List[String],   // "" plus each available tree id string
    otherCoords: Vector[SlotCoordinate],
    activeTid: Option[TreeId]
  ): Set[String] =
    overrideValues.filter { v =>
      val candidate = v match
        case "" => Some(SlotCoordinate(ownBranch, None, ownAt))
        case id => TreeId.fromString(id).toOption.map(t => SlotCoordinate(ownBranch, Some(t), ownAt))
      candidate.exists(cand => otherCoords.exists(c => cand.samePlaceAs(c, activeTid)))
    }.toSet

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
    cap: Int = LECChartState.MaxCheckedNodes
  ): (Option[NodeId], List[NodeId]) =
    NonEmptyChunk.fromIterableOption(baseline -- activeRoot) match
      case Some(_) => (None, baseline.toList.filter(compareTreeNodeIds.contains).sortBy(_.value).take(cap))
      case None    => (activeRoot.filterNot(baseline.contains), activeRoot.filter(compareTreeNodeIds.contains).orElse(compareRoot).toList)

  /** The grid a copied slot takes: the source's, with its checked boxes kept to the
    * nodes the slot's tree holds. It replaces the seed `computeSeed` would
    * derive. */
  private[views] def copySeed(pending: CurveGrid, compareTreeNodeIds: Set[NodeId]): CurveGrid =
    pending.restrictedTo(compareTreeNodeIds)

  /** The grid a mirroring slot follows: the baseline's, with the query's
    * matches checked under Inherent and its checked boxes kept to the nodes the slot's
    * tree holds. A slot on another tree shares no node, so it has no checked box.
    * While the slot's tree is not loaded it is the baseline's grid without
    * checked boxes. */
  private def mirrorSource(baseline: CurveGrid, query: Set[NodeId], slotTree: LoadState[RiskTree]): CurveGrid =
    slotTree match
      case LoadState.Loaded(tree) => copySeed(baseline.withInherentChecked(query), tree.nodes.map(_.id).toSet)
      case _                      => baseline.withNoneChecked

  /** What seeding one comparand card reads, sampled with the event that seeds
    * it: the slot's target, pending copy grid, Mirror flag and grid, and the
    * tab's branch, tree id, pin, query matches, grid and loaded tree. */
  private final case class SeedInput(
    target:       CompareTarget,
    pendingSeed:  Option[CurveGrid],
    mirror:       Boolean,
    slotGrid:     CurveGrid,
    activeBranch: BranchChoice,
    activeTreeId: Option[TreeId],
    baselineAt:   Option[CommitHash],
    query:        Set[NodeId],
    baselineGrid: CurveGrid,
    activeTree:   LoadState[RiskTree]
  )

  /** The values `seedCompareCard` decides on for `slot`, combined into one
    * signal so a seeding subscription samples them with its trigger. */
  private def seedInput(
    treeViewState: TreeViewState,
    slot:          CompareSlot,
    compareState:  CompareState,
    scenarioState: ScenarioState
  ): Signal[SeedInput] =
    slot.state.target.signal
      .combineWith(slot.state.pendingSeed.signal, slot.state.mirror.signal, slot.treeViewState.chartState.grid,
        scenarioState.activeBranch.signal, treeViewState.selectedTreeId.signal)
      .combineWith(compareState.baselineAt.signal, treeViewState.chartState.satisfyingNodeIds.signal,
        treeViewState.chartState.grid, treeViewState.selectedTree)
      .map(SeedInput.apply.tupled)

  /** One entry-time seeding pass for a slot's card. No-op unless the slot
    * holds a chosen target and its card has no node checked — an entry event
    * always clears the checked boxes first, and preserved or deliberately removed
    * checked boxes are respected. A copy's pending seed wins over the derived seed and
    * is cleared once used, keeping only the checked boxes the slot's tree holds. A
    * mirroring row is skipped, and a pending seed it carries is dropped: its
    * grid is driven by the baseline sync, which supersedes entry seeding (and
    * must not check the active root on the baseline through the empty-baseline
    * fallback). So is a slot whose
    * coordinate equals the tab's, which charts nothing. The derived seed waits
    * for the tab's tree to load, and the tab's own load seeds every waiting
    * card. It is checked under Inherent through `setChecked`, so the limit
    * applies. The
    * baseline read includes the active card's checked boxes as they were when
    * the seeding event fired. A root checked by a pass on an earlier event is a
    * nonempty baseline. A root checked by another slot's pass on the same event
    * is not, because that write runs after the event.
    */
  private def seedCompareCard(
    treeViewState: TreeViewState,
    slot:          CompareSlot,
    compareTree:   RiskTree,
    in:            SeedInput
  ): Unit =
    val compareIds = compareTree.nodes.map(_.id).toSet
    val slotChart  = slot.treeViewState.chartState
    (in.target, in.pendingSeed, in.mirror, in.activeTree) match
      case (CompareTarget.Target(_), Some(_), true, _) =>
        slot.state.pendingSeed.set(None)
      case (CompareTarget.Target(_), Some(seed), false, _) if in.slotGrid.checkedNodes.isEmpty =>
        slot.state.pendingSeed.set(None)
        slotChart.setGrid(copySeed(seed, compareIds))
      case (CompareTarget.Target(coord), None, false, LoadState.Loaded(activeTree))
          if in.slotGrid.checkedNodes.isEmpty &&
             !coord.collidesWith(in.activeBranch, in.activeTreeId, in.baselineAt) =>
        val active = treeViewState.chartState
        val baseline = in.query ++ in.baselineGrid.checkedNodes
        val (rootToSelect, seeds) =
          computeSeed(baseline, Some(activeTree.rootId), compareIds, Some(compareTree.rootId))
        rootToSelect.foreach(active.setChecked(GridColumn.Inherent, _, on = true))
        seeds.foreach(slotChart.setChecked(GridColumn.Inherent, _, on = true))
      case _ => ()

  /** Branch picker for one Compare slot — options are `scenarioState
    * .scenarios` plus `main`. The tab's own active branch is offered too: a
    * slot on the active branch is a valid comparison once it pins a different
    * tree, so that collision is resolved through the tree select rather than by
    * hiding the branch. A branch that would duplicate another slot's current
    * (branch, effective tree) pair is shown disabled (greyed), not removed — so
    * the same branch can occupy two slots on different trees, the picker never
    * lets two slots show the identical comparison, and it always keeps
    * displaying this slot's chosen branch. `""` in the DOM
    * `<select>` means "nothing chosen yet" — a third state `BranchBar`'s
    * own picker doesn't need to represent, so the option list and sentinel
    * come from `BranchBar` (shared with `BranchBar.picker`, Analyze's
    * baseline-branch selector) but the `CompareTarget` parsing stays local
    * to Compare.
    */
  private def renderBranchPicker(
    scenarioState: ScenarioState,
    slot: CompareSlot,
    otherSlots: Vector[CompareSlotState],
    activeTreeId: Signal[Option[TreeId]]
  ): HtmlElement =
    // Branch select sets the coordinate's branch, preserving any tree
    // override already chosen; clearing it clears the whole slot. Another
    // branch is read at its head: the pin named a version of the branch left
    // behind. The card keeps its columns, and its checked boxes go with the reload.
    def parseBranch(raw: String): CompareTarget =
      // The slot's tree override as it is at the user's branch choice.
      val existingOverride = slot.state.target.now().toCoordinate.flatMap(_.treeOverride)
      def onBranch(branch: BranchChoice): CompareTarget =
        CompareTarget.Target(SlotCoordinate(branch, existingOverride, None))
      raw match
        case ""                     => CompareTarget.NotChosen
        case BranchBar.mainSentinel => onBranch(BranchChoice.Main)
        case name =>
          ScenarioName.fromString(name).toOption
            .map(n => onBranch(BranchChoice.Scenario(n)))
            .getOrElse(CompareTarget.NotChosen)

    // Tree select sets the coordinate's tree override: "" = follow the tab's
    // active tree (default); a tree id = pin this slot to that tree
    // (cross-tree compare). Only meaningful once a branch is chosen. A tree
    // switch empties the slot's grid, as it does the baseline's.
    def applyTreeOverride(raw: String): Unit =
      // The slot's coordinate as it is at the user's tree choice.
      slot.state.target.now() match
        case CompareTarget.Target(coord) =>
          val over = raw match
            case "" => None
            case id => TreeId.fromString(id).toOption
          slot.treeViewState.chartState.clearGrid()
          slot.state.target.set(CompareTarget.Target(coord.copy(treeOverride = over)))
        case CompareTarget.NotChosen => ()

    // The full branch list is always offered; a branch that would duplicate
    // another slot's current (branch, effective tree) pair is shown disabled
    // (greyed), not removed, so the picker keeps displaying this slot's chosen
    // branch. The tab's active branch is offered too — its collision with the
    // active pair is resolvable in place via the tree select.
    val optionEntries: Signal[List[(String, String)]] =
      BranchBar.branchOptionEntries(scenarioState.lastLoadedScenarios)

    val disabledBranchValues: Signal[Set[String]] = activeTreeId
      .combineWith(slot.state.target.signal, Signal.combineSeq(otherSlots.map(_.target.signal)))
      .map { (activeTid, own, otherTargets) =>
        excludedBranchValues(
          own.toCoordinate.flatMap(_.treeOverride),
          otherTargets.flatMap(_.toCoordinate).toVector,
          activeTid
        )
      }

    // Tree options come from the slot's own branch's tree list (the slot's
    // TreeViewState tracks the slot's chosen branch).
    val treeOptions: Signal[List[(String, String)]] =
      slot.treeViewState.availableTrees.map {
        case LoadState.Loaded(trees) => trees.map(t => t.id.value.toString -> t.name.value)
        case _                       => Nil
      }

    // A tree can only be chosen once a branch is.
    val treeDisabled: Signal[Boolean] =
      slot.state.target.signal.map(_ == CompareTarget.NotChosen)

    // Tree-override values — "same tree as active" (`""`) included — that would
    // make this slot's (branch, effective tree) pair equal another slot's
    // current pair. A tree is taken only by another slot on the SAME branch as
    // this one; with no branch chosen nothing is excluded (the whole select is
    // disabled then anyway). Wired as a per-option `disabled` on top of
    // `treeDisabled`, so the tree select enforces the same no-duplicate-pair
    // rule the branch select already does.
    val excludedTreeOverrides: Signal[Set[String]] =
      slot.state.target.signal
        .combineWith(activeTreeId, treeOptions, Signal.combineSeq(otherSlots.map(_.target.signal)))
        .map { (own, activeTid, trees, otherTargets) =>
          own.toCoordinate match
            case None => Set.empty
            case Some(ownCoord) =>
              excludedTreeOverrideValues(
                ownCoord.branch,
                ownCoord.at,
                "" :: trees.map(_._1),
                otherTargets.flatMap(_.toCoordinate).toVector,
                activeTid
              )
        }

    div(
      cls := "slot-select-pair",
      select(
        cls := "compare-tree-select",
        cls("compare-select--disabled") <-- treeDisabled,
        disabled <-- treeDisabled,
        children <-- treeOptions.combineWith(excludedTreeOverrides).map { (trees, excluded) =>
          (("" -> "same tree as active") :: trees).map { (v, treeLabel) =>
            option(value := v, disabled := excluded.contains(v), treeLabel)
          }
        },
        controlled(
          value <-- slot.state.target.signal.map {
            case CompareTarget.Target(coord) => coord.treeOverride.map(_.value.toString).getOrElse("")
            case CompareTarget.NotChosen     => ""
          },
          onInput.mapToValue --> { raw => applyTreeOverride(raw) }
        )
      ),
      select(
        cls := "compare-branch-select",
        onMountCallback(_ => scenarioState.refresh()),
        option(value := "", "— compare against —"),
        FormInputs.splitOptions(optionEntries, disabledBranchValues),
        controlled(
          value <-- slot.state.target.signal.map {
            case CompareTarget.NotChosen     => ""
            case CompareTarget.Target(coord) => BranchBar.branchOptionValue(coord.branch)
          },
          onInput.mapToValue --> { raw => slot.state.target.set(parseBranch(raw)) }
        )
      )
    )
