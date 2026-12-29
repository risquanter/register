package app.state

import zio.prelude.Validation
import zio.test.*
import com.raquo.laminar.api.L.*
import com.raquo.airstream.ownership.ManualOwner

import io.github.iltotore.iron.*

import scala.collection.mutable
import scala.scalajs.js

import app.chart.{CardPalette, ColorAssigner, CurveKey, GridColumn, PaletteData, UserColumn}
import app.core.{LocalProblem, RequestFailure}
import com.risquanter.register.domain.data.{
  LECNodeCurve, LECPoint, Mitigation, MitigationPrecedence, MitigationSelection, MitigationSpec, MitigationTarget,
  RelativeLikelihood, RelativeSeverity, RiskLeaf, RiskPortfolio, RiskTree, ScopeOutcome, ScopeRestriction, TargetingPredicate
}
import com.risquanter.register.domain.data.iron.{BranchChoice, CommitHash, MitigationId, NodeId, Probability, SafeName, ScenarioName, TreeId, WorkspaceKeySecret}
import com.risquanter.register.domain.data.iron.HexColor.HexColor
import com.risquanter.register.domain.errors.{ErrorLocation, ErrorSubject, FieldName}
import com.risquanter.register.testutil.TestHelpers.{lognormalShape, retentionFactor, unsafeGet}
import com.risquanter.register.http.requests.LECCurvesMultiRequest
import com.risquanter.register.http.responses.{CurveValuationResponse, LECCurvesResponse, LECNodeSeries, MitigationScopeEntry, TreeStructureResponse}

/** Tests for `LECChartState`: its edits of the card's grid, the boxes a query
  * run checks and Pin curves holding them, the colours of the checked boxes,
  * the curve request a grid builds, the form an answer is held in, and the
  * curves drawn from it. */
object LECChartStateSpec extends ZIOSpecDefault:

  private def node(i: Int): NodeId = NodeId.fromString(f"01HX9ABCDE00000000000000$i%02d").toOption.get

  private val n1 = node(1)
  private val n2 = node(2)
  private val n3 = node(3)

  private def inherentOf(n: NodeId): CurveKey = CurveKey(n, GridColumn.Inherent)

  private val noLoss: Probability = 0.5

  /** A curve told apart from another by its average annual loss alone. */
  private def curve(id: NodeId, averageAnnualLoss: Double): LECNodeCurve =
    LECNodeCurve(id, SafeName.fromString("Node").toOption.get, Vector.empty, Map.empty, averageAnnualLoss, noLoss)

  /** A curve of `id` whose points run from no loss to `lossMax`. */
  private def curveTo(id: NodeId, lossMax: Long): LECNodeCurve =
    LECNodeCurve(id, SafeName.fromString("Node").toOption.get,
      Vector(LECPoint(0L, noLoss), LECPoint(lossMax, 0.01)), Map.empty, 1.0, noLoss)

  /** Whether `spec` is a chart whose loss axis is pinned to run from 0 to
    * `lossMax`. */
  private def declaresLossDomain(spec: LoadState[js.Dynamic], lossMax: Long): Boolean =
    spec.toOption.exists(s => js.JSON.stringify(s).contains(s"\"domain\":[0,$lossMax]"))

  /** A state with no workspace and no tree, on `tree`, which sends nothing. */
  private def newState(tree: StrictSignal[LoadState[RiskTree]]): LECChartState =
    new LECChartState(
      keySignal      = Val(Option.empty[WorkspaceKeySecret]),
      selectedTreeId = Val(Option.empty[TreeId]),
      selectedTree   = tree,
      structure      = Val(LoadState.Idle),
      branchSignal   = Val(BranchChoice.Main),
      atSignal       = Val(Option.empty[CommitHash]),
      userPalette    = Val(CardPalette.OrangeAqua),
      origin         = Val(None),
      sendCurves     = (_, _, _, _, _) => EventStream.empty
    )

  private def newState: LECChartState = newState(Val[LoadState[RiskTree]](LoadState.Idle))

  /** A state with no workspace, on `treeHoldingM` with `structure` as its
    * structure read, which sends nothing. */
  private def structuredState(structure: Var[LoadState[TreeStructureResponse]]): LECChartState =
    new LECChartState(
      keySignal      = Val(Option.empty[WorkspaceKeySecret]),
      selectedTreeId = Val(Option.empty[TreeId]),
      selectedTree   = Val[LoadState[RiskTree]](LoadState.Loaded(treeHoldingM)),
      structure      = structure.signal,
      branchSignal   = Val(BranchChoice.Main),
      atSignal       = Val(Option.empty[CommitHash]),
      userPalette    = Val(CardPalette.OrangeAqua),
      origin         = Val(None),
      sendCurves     = (_, _, _, _, _) => EventStream.empty
    )

  /** One curve request the state sent. */
  private final case class Sent(
    key: WorkspaceKeySecret, treeId: TreeId, request: LECCurvesMultiRequest, branch: BranchChoice, at: Option[CommitHash])

  private val key     = WorkspaceKeySecret.fromString("abcdefghijklmnopqrstuv").toOption.get
  private val earlier   = CommitHash.fromString("a" * 40).toOption.get
  private val scenarioB = BranchChoice.Scenario(ScenarioName.fromString("scenario-b").toOption.get)

  /** A state on `treeHoldingM` in workspace `key`, whose sends are recorded in
    * `sent`. `tree` is the tree read's state, `at` the pin and `branch` the
    * active branch. */
  private def sendingState(
    tree:   Var[LoadState[RiskTree]],
    at:     Var[Option[CommitHash]],
    branch: Var[BranchChoice],
    sent:   Var[List[Sent]]
  ): LECChartState =
    new LECChartState(
      keySignal      = Val(Option(key)),
      selectedTreeId = Val(Option(treeHoldingM.id)),
      selectedTree   = tree.signal,
      structure      = Val(LoadState.Idle),
      branchSignal   = branch.signal,
      atSignal       = at.signal,
      userPalette    = Val(CardPalette.OrangeAqua),
      origin         = Val(None),
      sendCurves     = (k, t, r, b, a) => { sent.update(_ :+ Sent(k, t, r, b, a)); EventStream.empty }
    )

  /** The request the grid asking for `wanted` makes against `treeHoldingM`. */
  private def requestOf(wanted: Map[GridColumn, (MitigationSelection, Set[NodeId])]): LECCurvesMultiRequest =
    LECChartState.requestFor(wanted, held = Some(Set(mitigation))).get.toOption.get

  private val inherentN1 = Map[GridColumn, (MitigationSelection, Set[NodeId])](
    GridColumn.Inherent -> (MitigationSelection.Inherent, Set(n1)))

  private val mitigation = MitigationId(n2.toSafeId)
  private val other      = MitigationId(n1.toSafeId)
  private val selectingM: MitigationSelection.Enumerated = MitigationSelection.single(mitigation)

  private val columnA = GridColumn.User(UserColumn.A)
  private val columnB = GridColumn.User(UserColumn.B)

  private val inherentAtN1  = curve(n1, 100.0)
  private val mitigatedAtN1 = curve(n1, 50.0)
  private val inherentAtN2  = curve(n2, 70.0)

  /** The answer held: n1 and n2 under Inherent, n1 under the selection. */
  private val held: Map[MitigationSelection, Map[NodeId, LECNodeSeries]] = Map(
    MitigationSelection.Inherent -> Map(n1 -> LECNodeSeries(inherentAtN1, Nil), n2 -> LECNodeSeries(inherentAtN2, Nil)),
    selectingM                   -> Map(n1 -> LECNodeSeries(mitigatedAtN1, List(mitigation)))
  )

  /** Inherent holds n1 and n2, and column A holds n1 under the selection. */
  private val asked: Map[GridColumn, (MitigationSelection, Set[NodeId])] = Map(
    GridColumn.Inherent -> (MitigationSelection.Inherent, Set(n1, n2)),
    columnA             -> (selectingM, Set(n1))
  )

  /** What a request states, as (selection, nodes) per valuation in order. */
  private def stated(
    result: Option[Either[LocalProblem, LECCurvesMultiRequest]]
  ): Option[List[(MitigationSelection, List[NodeId])]] =
    result.flatMap(_.toOption).map(_.valuations.map(v => v.selection -> v.nodeIds))

  def spec = suite("LECChartState")(

    test("a check past the limit is refused, leaves the grid unchanged and emits the notice") {
      val owner = new ManualOwner
      val state = newState
      var refusals = 0
      state.selectionCapReached.foreach(_ => refusals += 1)(using owner)
      (1 to LECChartState.MaxCheckedNodes).foreach(i => state.setChecked(GridColumn.Inherent, node(i), on = true))
      val full = state.grid.now()
      state.setChecked(GridColumn.Inherent, node(LECChartState.MaxCheckedNodes + 1), on = true)
      val afterRefusal = state.grid.now()
      owner.killSubscriptions()
      assertTrue(
        full.checkedNodes.size == LECChartState.MaxCheckedNodes,
        afterRefusal == full,
        refusals == 1
      )
    },

    test("setChecked checks and unchecks one cell's box") {
      val state = newState
      state.setChecked(GridColumn.Residual, n1, on = true)
      val wasChecked = state.grid.now().isChecked(GridColumn.Residual, n1)
      state.setChecked(GridColumn.Residual, n1, on = false)
      assertTrue(wasChecked, state.grid.now() == CurveGrid.empty)
    },

    test("setGrid replaces the whole grid, and an equal grid changes nothing that is asked for") {
      val owner = new ManualOwner
      val state = newState
      var emissions = 0
      state.requested.foreach(_ => emissions += 1)(using owner)
      val afterObserve = emissions               // the initial (empty) emission
      val withChecked = CurveGrid.empty.check(GridColumn.Inherent, n1, LECChartState.MaxCheckedNodes).get

      state.setGrid(withChecked)
      val afterSet = state.grid.now()
      val emissionsAfterSet = emissions

      state.setGrid(withChecked)                    // identical → nothing new is asked for
      val emissionsAfterNoop = emissions

      state.clearGrid()                          // different → wholesale replace
      val afterClear = state.grid.now()

      owner.killSubscriptions()
      assertTrue(
        afterObserve == 1,
        afterSet == withChecked,
        emissionsAfterSet == afterObserve + 1,
        emissionsAfterNoop == emissionsAfterSet,
        afterClear == CurveGrid.empty
      )
    },

    test("the column edits add, edit, hide and remove a user column") {
      val state = newState
      state.addColumn()
      state.editSelection(UserColumn.A, _ => Validation.succeed(selectingM))
      state.toggleHidden(columnA)
      val edited = state.grid.now()
      state.removeColumn(UserColumn.A)
      assertTrue(
        edited.columns == List(GridColumn.Inherent, GridColumn.Residual, columnA),
        edited.userSelection(UserColumn.A) == selectingM,
        edited.isHidden(columnA),
        state.grid.now() == CurveGrid.empty
      )
    },

    test("reset clears the checked boxes and keeps the columns") {
      val state = newState
      state.addColumn()
      state.setChecked(columnA, n1, on = true)
      state.reset()
      assertTrue(
        state.grid.now().checkedNodes.isEmpty,
        state.grid.now().columns == List(GridColumn.Inherent, GridColumn.Residual, columnA)
      )
    },

    test("applyMatches checks a run's matches, and with Pin curves on changes no box") {
      val state = newState
      state.setChecked(GridColumn.Inherent, n1, on = true)
      state.applyMatches(List(n2), state.grid.now(), state.curvesPinned.now())
      val applied = state.grid.now()
      state.setCurvesPinned(true)
      state.applyMatches(List(n3), state.grid.now(), state.curvesPinned.now())
      assertTrue(
        applied.checkedNodes == Set(n1, n2),
        applied.checkedByRun == Set(n2),
        state.grid.now() == applied
      )
    },

    test("applyMatches emits the limit notice when the limit refuses a match, and none while Pin curves is on") {
      val owner = new ManualOwner
      val state = newState
      var refusals = 0
      state.selectionCapReached.foreach(_ => refusals += 1)(using owner)
      val tooMany = (1 to LECChartState.MaxCheckedNodes + 1).map(node).toList
      state.applyMatches(tooMany, state.grid.now(), state.curvesPinned.now())
      val afterRun = refusals
      state.setCurvesPinned(true)
      state.applyMatches(tooMany, state.grid.now(), state.curvesPinned.now())
      owner.killSubscriptions()
      assertTrue(
        state.grid.now().checkedNodes.size == LECChartState.MaxCheckedNodes,
        afterRun == 1,
        refusals == 1
      )
    },

    test("reset and clearGrid uncheck Pin curves") {
      val state = newState
      state.setCurvesPinned(true)
      val pinned = state.curvesPinned.now()
      state.reset()
      val afterReset = state.curvesPinned.now()
      state.setCurvesPinned(true)
      state.clearGrid()
      assertTrue(pinned, !afterReset, !state.curvesPinned.now())
    },

    test("a box the run checked and a box the user checked both take the card's palette, and a change of the matches changes no colour") {
      val owner = new ManualOwner
      val state = newState
      var colours = Map.empty[CurveKey, HexColor]
      var emissions = 0
      state.curveColorMap.foreach { c => colours = c; emissions += 1 }(using owner)
      state.setChecked(GridColumn.Inherent, n1, on = true)
      state.setChecked(GridColumn.Inherent, n3, on = true)
      state.satisfyingNodeIds.set(Set(n1, n2))
      state.applyMatches(List(n1, n2), state.grid.now(), state.curvesPinned.now())
      val afterRun = colours
      val emissionsAfterRun = emissions
      // The matches move while Pin curves holds the boxes.
      state.setCurvesPinned(true)
      state.satisfyingNodeIds.set(Set(n3))
      state.applyMatches(List(n3), state.grid.now(), state.curvesPinned.now())
      owner.killSubscriptions()
      assertTrue(
        afterRun == Map(
          inherentOf(n1) -> ColorAssigner.shade(CardPalette.OrangeAqua,inherentOf(n1)),
          inherentOf(n2) -> ColorAssigner.shade(CardPalette.OrangeAqua,inherentOf(n2)),
          inherentOf(n3) -> ColorAssigner.shade(CardPalette.OrangeAqua,inherentOf(n3))
        ),
        colours == afterRun,
        emissions == emissionsAfterRun
      )
    },

    test("a Residual box on a node whose box the run checked takes the card's palette, as its Inherent curve does") {
      val owner = new ManualOwner
      val state = newState
      var colours = Map.empty[CurveKey, HexColor]
      state.curveColorMap.foreach(colours = _)(using owner)
      state.satisfyingNodeIds.set(Set(n1))
      state.applyMatches(List(n1), state.grid.now(), state.curvesPinned.now())
      state.setChecked(GridColumn.Residual, n1, on = true)
      owner.killSubscriptions()
      val residual = CurveKey(n1, GridColumn.Residual)
      assertTrue(colours == Map(
        inherentOf(n1) -> ColorAssigner.shade(CardPalette.OrangeAqua,inherentOf(n1)),
        residual       -> ColorAssigner.shade(CardPalette.OrangeAqua,residual)
      ))
    },

    test("a chart with checked boxes and no curve takes the axes of the last curve drawn while it was not observed") {
      val first  = new ManualOwner
      val state  = newState
      val curves = LoadState.Loaded(Map[MitigationSelection, Map[NodeId, LECNodeSeries]](
        MitigationSelection.Inherent -> Map(
          n1 -> LECNodeSeries(curveTo(n1, 5000000L), Nil),
          n2 -> LECNodeSeries(curveTo(n2, 200000L), Nil))))
      var shown: LoadState[js.Dynamic] = LoadState.Idle
      state.specSignal.foreach(shown = _)(using first)
      state.setChecked(GridColumn.Inherent, n1, on = true)
      state.curveCache.set(curves)
      val drawnFirst = shown
      // The chart leaves the screen while its boxes change.
      first.killSubscriptions()
      state.setChecked(GridColumn.Inherent, n1, on = false)
      state.setChecked(GridColumn.Inherent, n2, on = true)
      state.curveCache.set(curves)
      state.toggleHidden(GridColumn.Inherent)
      val again = new ManualOwner
      state.specSignal.foreach(shown = _)(using again)
      again.killSubscriptions()
      assertTrue(
        drawnFirst.toOption.nonEmpty,
        declaresLossDomain(shown, 200000L)
      )
    },

    test("matchedDrawn holds a match only while its box is checked") {
      val owner = new ManualOwner
      val state = newState
      var matched = Set.empty[NodeId]
      state.matchedDrawn.foreach(matched = _)(using owner)
      state.satisfyingNodeIds.set(Set(n1, n2))
      val unchecked = matched
      state.setChecked(GridColumn.Residual, n1, on = true)
      val checked = matched
      state.setChecked(GridColumn.Residual, n1, on = false)
      owner.killSubscriptions()
      assertTrue(unchecked.isEmpty, checked == Set(n1), matched.isEmpty)
    },

    test("a picked colour colours its one curve, and removing its column forgets it") {
      val owner  = new ManualOwner
      val state  = newState
      var colours = Map.empty[CurveKey, HexColor]
      state.curveColorMap.foreach(colours = _)(using owner)
      // A shade no curve of the card's palette can take.
      val picked = PaletteData.Emerald.last
      val underA = CurveKey(n1, columnA)
      state.addColumn()
      state.setChecked(GridColumn.Inherent, n1, on = true)
      state.setChecked(columnA, n1, on = true)
      state.setColorOverride(ColorAssigner.CurveColorKey(underA, ColorAssigner.CurveColorKind.Own), picked)
      val afterPick = colours
      state.removeColumn(UserColumn.A)
      state.addColumn()
      state.setChecked(columnA, n1, on = true)
      owner.killSubscriptions()
      assertTrue(
        afterPick(underA) == picked,
        afterPick(inherentOf(n1)) == ColorAssigner.shade(CardPalette.OrangeAqua,inherentOf(n1)),
        colours(underA) == ColorAssigner.shade(CardPalette.OrangeAqua,underA)
      )
    },

    test("a matched node with no checked box has no colour and no curve asked for") {
      val owner = new ManualOwner
      val state = newState
      var colours = Map.empty[CurveKey, HexColor]
      state.curveColorMap.foreach(colours = _)(using owner)
      state.satisfyingNodeIds.set(Set(n1))
      owner.killSubscriptions()
      assertTrue(colours.isEmpty, state.grid.now().requested.isEmpty)
    },

    test("keepTo drops a box on a node outside the set and keeps the columns") {
      val state = newState
      state.addColumn()
      state.setChecked(columnA, n1, on = true)
      state.setChecked(GridColumn.Inherent, n2, on = true)
      state.applyMatches(List(n3), state.grid.now(), state.curvesPinned.now())
      state.keepTo(Set(n2))
      val kept = state.grid.now()
      assertTrue(
        kept.checkedNodes == Set(n2),
        kept.checkedByRun.isEmpty,
        kept.columns == List(GridColumn.Inherent, GridColumn.Residual, columnA)
      )
    },

    test("a request states one valuation per distinct sent selection, in column order, with nodes in identifier order") {
      val result = LECChartState.requestFor(asked, held = Some(Set(mitigation)))
      assertTrue(stated(result) == Some(List(
        MitigationSelection.Inherent -> List(n1, n2),
        selectingM                   -> List(n1)
      )))
    },

    test("two columns with equal selections share one valuation naming the union of their nodes") {
      val twice = Map[GridColumn, (MitigationSelection, Set[NodeId])](
        columnA -> (selectingM, Set(n1)),
        columnB -> (selectingM, Set(n2))
      )
      val result = LECChartState.requestFor(twice, held = Some(Set(mitigation)))
      assertTrue(stated(result) == Some(List(selectingM -> List(n1, n2))))
    },

    test("a column that applies nothing shares the Inherent valuation") {
      val nothing = Map[GridColumn, (MitigationSelection, Set[NodeId])](
        GridColumn.Inherent -> (MitigationSelection.Inherent, Set(n1)),
        columnA             -> (MitigationSelection.Inherent, Set(n2))
      )
      val result = LECChartState.requestFor(nothing, held = Some(Set.empty))
      assertTrue(stated(result) == Some(List(MitigationSelection.Inherent -> List(n1, n2))))
    },

    test("a request names only the mitigations the tree holds") {
      val both = MitigationSelection.create(Map(
        mitigation -> ScopeRestriction.FullScope,
        other      -> ScopeRestriction.FullScope
      )).toOption.get
      val result = LECChartState.requestFor(Map(columnA -> (both, Set(n1))), held = Some(Set(mitigation)))
      assertTrue(stated(result) == Some(List(selectingM -> List(n1))))
    },

    test("the Residual column is sent as Residual whatever the tree holds") {
      val residual = Map[GridColumn, (MitigationSelection, Set[NodeId])](
        GridColumn.Residual -> (MitigationSelection.Residual, Set(n1)))
      assertTrue(
        stated(LECChartState.requestFor(residual, held = Some(Set.empty))) ==
          Some(List(MitigationSelection.Residual -> List(n1))),
        stated(LECChartState.requestFor(residual, held = None)) ==
          Some(List(MitigationSelection.Residual -> List(n1)))
      )
    },

    test("a request waits while the tree's mitigations are unknown and a column names a mitigation") {
      val inherentOnly = Map[GridColumn, (MitigationSelection, Set[NodeId])](
        GridColumn.Inherent -> (MitigationSelection.Inherent, Set(n1)))
      assertTrue(
        LECChartState.requestFor(asked, held = None).isEmpty,
        LECChartState.requestFor(inherentOnly, held = None).exists(_.isRight)
      )
    },

    test("a request its constructor refuses becomes a failed form") {
      val tooMany = (0 to RiskTree.MaxNodes).map(i => NodeId.fromString(f"01HX9ABCDE0000000000$i%06d").toOption.get).toSet
      val refused = Map[GridColumn, (MitigationSelection, Set[NodeId])](
        GridColumn.Inherent -> (MitigationSelection.Inherent, tooMany))
      assertTrue(LECChartState.requestFor(refused, held = None) match
        case Some(Left(LocalProblem.FormInvalid(errors))) => errors.nonEmpty
        case _                                            => false)
    },

    test("an answer is held by the selection each valuation repeats") {
      val response = LECCurvesResponse(List(
        CurveValuationResponse(selectingM, Map(n1 -> LECNodeSeries(mitigatedAtN1, List(mitigation)))),
        CurveValuationResponse(MitigationSelection.Inherent, Map(
          n1 -> LECNodeSeries(inherentAtN1, Nil),
          n2 -> LECNodeSeries(inherentAtN2, Nil)
        ))
      ))
      assertTrue(LECChartState.curvesBySelection(response) == held)
    },

    test("each node is drawn once per shown column holding it, in column order") {
      assertTrue(LECChartState.drawn(asked, hidden = Set.empty, Set(mitigation), held) == Some(Map(
        n1 -> List(GridColumn.Inherent -> inherentAtN1, columnA -> mitigatedAtN1),
        n2 -> List(GridColumn.Inherent -> inherentAtN2)
      )))
    },

    test("a hidden column's curves are left out") {
      assertTrue(
        LECChartState.drawn(asked, hidden = Set(columnA), Set(mitigation), held) == Some(Map(
          n1 -> List(GridColumn.Inherent -> inherentAtN1),
          n2 -> List(GridColumn.Inherent -> inherentAtN2)
        )),
        LECChartState.drawn(asked, hidden = Set(GridColumn.Inherent), Set(mitigation), held) == Some(Map(
          n1 -> List(columnA -> mitigatedAtN1)
        ))
      )
    },

    test("a column whose mitigation the tree does not hold is drawn from the valuation it was sent as") {
      // Column A's selection is sent without the absent mitigation, which is Inherent.
      assertTrue(LECChartState.drawn(asked, hidden = Set.empty, Set.empty, held).flatMap(_.get(n1)) ==
        Some(List(GridColumn.Inherent -> inherentAtN1, columnA -> inherentAtN1)))
    },

    test("a shown column whose selection the answer does not hold yet draws nothing until the answer arrives") {
      // The answer holds the Inherent valuation alone; column A asks for the selection holding the mitigation.
      val inherentOnly = held - selectingM
      assertTrue(LECChartState.drawn(asked, hidden = Set.empty, Set(mitigation), inherentOnly) == None)
    },

    test("a hidden column whose selection the answer does not hold yet leaves the shown columns drawn") {
      val inherentOnly = held - selectingM
      assertTrue(LECChartState.drawn(asked, hidden = Set(columnA), Set(mitigation), inherentOnly) == Some(Map(
        n1 -> List(GridColumn.Inherent -> inherentAtN1),
        n2 -> List(GridColumn.Inherent -> inherentAtN2)
      )))
    },

    test("a tree switch that resets the chart in the same transaction empties the grid") {
      // `TreeViewState.selectTree` sets the tree id and resets the chart in one
      // transaction, and `AnalyzeView` empties the grid when the id changes.
      val owner  = new ManualOwner
      val state  = newState
      state.addColumn()
      state.setChecked(columnA, n1, on = true)
      val treeId = Var(0)
      treeId.signal.changes.foreach(_ => state.clearGrid())(using owner)
      val select = new EventBus[Unit]
      select.events.foreach { _ =>
        treeId.set(1)
        state.reset()
      }(using owner)
      select.emit(())
      val after = state.grid.now()
      owner.killSubscriptions()
      assertTrue(after == CurveGrid.empty)
    },

    test("a tree read in flight keeps the mitigations of the tree last loaded for the curves drawn") {
      val owner = new ManualOwner
      val tree  = Var[LoadState[RiskTree]](LoadState.Loaded(treeHoldingM))
      val state = newState(tree.signal)
      state.addColumn()
      state.editSelection(UserColumn.A, _ => Validation.succeed(selectingM))
      state.setChecked(GridColumn.Inherent, n1, on = true)
      state.setChecked(columnA, n1, on = true)
      state.curveCache.set(LoadState.Loaded(held))
      var drawn: LoadState[Map[NodeId, List[(GridColumn, LECNodeCurve)]]] = LoadState.Idle
      state.drawnCurves.foreach(drawn = _)(using owner)
      val beforeTheRead = drawn
      tree.set(LoadState.Loading)
      val duringTheRead = drawn
      owner.killSubscriptions()
      val expected: LoadState[Map[NodeId, List[(GridColumn, LECNodeCurve)]]] =
        LoadState.Loaded(Map(n1 -> List(GridColumn.Inherent -> inherentAtN1, columnA -> mitigatedAtN1)))
      assertTrue(beforeTheRead == expected, duringTheRead == expected)
    },

    test("a tree read that failed settles the curves as that failure, in place of the curves held") {
      val owner = new ManualOwner
      val tree  = Var[LoadState[RiskTree]](LoadState.Loaded(treeHoldingM))
      val state = newState(tree.signal)
      state.setChecked(GridColumn.Inherent, n1, on = true)
      state.curveCache.set(LoadState.Loaded(held))
      var drawn: LoadState[Map[NodeId, List[(GridColumn, LECNodeCurve)]]] = LoadState.Idle
      state.drawnCurves.foreach(drawn = _)(using owner)
      val before = drawn
      tree.set(LoadState.Failed(LocalProblem.NoActiveWorkspace))
      val after = drawn
      owner.killSubscriptions()
      assertTrue(
        before == LoadState.Loaded(Map(n1 -> List(GridColumn.Inherent -> inherentAtN1))),
        after == LoadState.Failed(LocalProblem.NoActiveWorkspace)
      )
    },

    test("a change of what the grid asks for is sent once it has held, with the key, tree, branch and pin") {
      val sent   = Var(List.empty[Sent])
      val branch = Var[BranchChoice](BranchChoice.Main)
      val state  = sendingState(Var(LoadState.Loaded(treeHoldingM)), Var(Option(earlier)), branch, sent)
      state.setChecked(GridColumn.Inherent, n1, on = true)
      branch.set(scenarioB)
      val beforeTheWait = sent.now()
      for _ <- Live.live(zio.ZIO.sleep(zio.Duration.fromMillis(LECChartState.FetchDebounceMillis * 3L)))
      yield assertTrue(
        beforeTheWait.isEmpty,
        sent.now() == List(Sent(key, treeHoldingM.id, requestOf(inherentN1), scenarioB, Some(earlier)))
      )
    },

    test("a move of the pin sends the grid's request at the pin moved to") {
      val sent  = Var(List.empty[Sent])
      val at    = Var(Option.empty[CommitHash])
      val state = sendingState(Var(LoadState.Loaded(treeHoldingM)), at, Var[BranchChoice](BranchChoice.Main), sent)
      state.setChecked(GridColumn.Inherent, n1, on = true)
      at.set(Some(earlier))
      assertTrue(sent.now() == List(Sent(key, treeHoldingM.id, requestOf(inherentN1), BranchChoice.Main, Some(earlier))))
    },

    test("a move of the pin while a column names a mitigation waits for the tree read, and the read's tree is sent with") {
      val sent  = Var(List.empty[Sent])
      val tree  = Var[LoadState[RiskTree]](LoadState.Loaded(treeHoldingM))
      val at    = Var(Option.empty[CommitHash])
      val state = sendingState(tree, at, Var[BranchChoice](BranchChoice.Main), sent)
      state.addColumn()
      state.editSelection(UserColumn.A, _ => Validation.succeed(selectingM))
      state.setChecked(columnA, n1, on = true)
      at.set(Some(earlier))
      val afterTheMove = sent.now()
      tree.set(LoadState.Loading)
      tree.set(LoadState.Loaded(treeHoldingM))
      assertTrue(
        afterTheMove.isEmpty,
        sent.now() == List(Sent(key, treeHoldingM.id, requestOf(Map(columnA -> (selectingM, Set(n1)))), BranchChoice.Main, Some(earlier)))
      )
    },

    test("refreshCurves sends the grid's request at the click, and waits for the tree read while a column names a mitigation") {
      val sent  = Var(List.empty[Sent])
      val state = sendingState(Var(LoadState.Loaded(treeHoldingM)), Var(Option(earlier)), Var[BranchChoice](BranchChoice.Main), sent)
      state.setChecked(GridColumn.Inherent, n1, on = true)
      state.refreshCurves()
      val inherentOnly = sent.now()
      state.addColumn()
      state.editSelection(UserColumn.A, _ => Validation.succeed(selectingM))
      state.setChecked(columnA, n1, on = true)
      state.refreshCurves()
      assertTrue(
        inherentOnly == List(Sent(key, treeHoldingM.id, requestOf(inherentN1), BranchChoice.Main, Some(earlier))),
        sent.now() == inherentOnly
      )
    },

    test("checkAll checks the nodes, and the limit notice follows the grid it is given") {
      val owner = new ManualOwner
      val state = newState
      var refusals = 0
      state.selectionCapReached.foreach(_ => refusals += 1)(using owner)
      val tooMany = (1 to LECChartState.MaxCheckedNodes + 1).map(node).toList
      state.checkAll(GridColumn.Inherent, tooMany, CurveGrid.empty)
      val checkedCount = state.grid.now().checkedNodes.size
      state.clearGrid()
      state.checkAll(GridColumn.Inherent, List(n1), CurveGrid.empty)
      owner.killSubscriptions()
      assertTrue(
        checkedCount == LECChartState.MaxCheckedNodes,
        state.grid.now().checkedByRun.isEmpty,
        refusals == 1
      )
    },

    test("several boxes checked in one transaction are all kept") {
      val owner = new ManualOwner
      val state = newState
      val seed  = new EventBus[Unit]
      seed.events.foreach { _ =>
        state.setChecked(GridColumn.Inherent, n1, on = true)
        state.setChecked(GridColumn.Inherent, n2, on = true)
      }(using owner)
      seed.emit(())
      val after = state.grid.now()
      owner.killSubscriptions()
      assertTrue(after.isChecked(GridColumn.Inherent, n1), after.isChecked(GridColumn.Inherent, n2))
    },

    test("the first request moves the cache from Idle to Loading, and a superseded request's answer never lands") {
      val answers = mutable.ListBuffer.empty[EventBus[Either[RequestFailure, LECCurvesResponse]]]
      val state   = answeringState(answers)
      state.setChecked(GridColumn.Inherent, n1, on = true)
      val atStart = state.curveCache.now()
      state.refreshCurves()
      val afterTheFirst = state.curveCache.now()
      state.refreshCurves()
      answers(0).emit(Right(answerOf(inherentAtN1)))
      val afterTheStaleAnswer = state.curveCache.now()
      answers(1).emit(Right(answerOf(inherentAtN2)))
      assertTrue(
        atStart == LoadState.Idle,
        afterTheFirst == LoadState.Loading,
        afterTheStaleAnswer == LoadState.Loading,
        state.curveCache.now() == LoadState.Loaded(LECChartState.curvesBySelection(answerOf(inherentAtN2)))
      )
    },

    test("an outcome equal to the cache is not written, and one that differs from a value written directly is") {
      val owner = new ManualOwner
      val state = newState
      var writes = 0
      state.curveCache.signal.changes.foreach(_ => writes += 1)(using owner)
      state.clearCurves()
      val afterAnEqualOutcome = writes
      state.curveCache.set(LoadState.Loaded(held))
      state.clearCurves()
      val afterTheDirectWrite = (writes, state.curveCache.now())
      state.clearCurves()
      owner.killSubscriptions()
      assertTrue(
        afterAnEqualOutcome == 0,
        afterTheDirectWrite == (2, LoadState.Idle),
        writes == 2
      )
    },

    test("a request and a clear made in one transaction land in the order made") {
      val owner   = new ManualOwner
      val answers = mutable.ListBuffer.empty[EventBus[Either[RequestFailure, LECCurvesResponse]]]
      val state   = answeringState(answers)
      state.setChecked(GridColumn.Inherent, n1, on = true)
      val requestThenClear = new EventBus[Unit]
      val clearThenRequest = new EventBus[Unit]
      requestThenClear.events.foreach { _ => state.refreshCurves(); state.clearCurves() }(using owner)
      clearThenRequest.events.foreach { _ => state.clearCurves(); state.refreshCurves() }(using owner)
      requestThenClear.emit(())
      val afterTheClear = state.curveCache.now()
      clearThenRequest.emit(())
      val afterTheRequest = state.curveCache.now()
      owner.killSubscriptions()
      assertTrue(afterTheClear == LoadState.Idle, afterTheRequest == LoadState.Loading)
    },

    test("deriveDropped: a checked node the tree lacks is dropped") {
      assertTrue(LECChartState.deriveDropped(Set(leafOfM, n1), LoadState.Loaded(treeHoldingM)) == Set(n1))
    },

    test("deriveDropped: a checked node the tree holds is not dropped") {
      assertTrue(LECChartState.deriveDropped(Set(leafOfM, rootOfM), LoadState.Loaded(treeHoldingM)) == Set.empty)
    },

    test("deriveDropped: a tree Idle, Loading or Failed drops nothing") {
      assertTrue(
        LECChartState.deriveDropped(Set(n1), LoadState.Idle) == Set.empty,
        LECChartState.deriveDropped(Set(n1), LoadState.Loading) == Set.empty,
        LECChartState.deriveDropped(Set(n1), LoadState.Failed(LocalProblem.NoActiveWorkspace)) == Set.empty
      )
    },

    test("the leaf's curve under A is mitigated while A holds M at full scope, and while A holds M at the leaf only") {
      val full     = gridWith(MitigationSelection.single(mitigation))
      val leafOnly = gridWith(selectionOf(Set(leafOfM)))
      assertTrue(
        LECChartState.mitigatedCurves(full, structureOfM) == Set((leafOfM, UserColumn.A)),
        LECChartState.mitigatedCurves(leafOnly, structureOfM) == Set((leafOfM, UserColumn.A))
      )
    },

    test("the leaf's curve is not mitigated while A holds M at other nodes only, nor under Inherent or Residual, and the root's curve under A never is") {
      val elsewhere = gridWith(selectionOf(Set(rootOfM)))
      val full      = gridWith(MitigationSelection.single(mitigation))
      assertTrue(
        LECChartState.mitigatedCurves(elsewhere, structureOfM).isEmpty,
        LECChartState.mitigatedCurves(full, structureOfM).forall((node, _) => node == leafOfM),
        full.checkedCurves.exists(_.column == GridColumn.Inherent),
        full.checkedCurves.exists(_ == CurveKey(rootOfM, columnA))
      )
    },

    test("a structure not loaded mitigates nothing, and a reload in flight keeps the leaf mitigated") {
      val owner     = new ManualOwner
      val structure = Var[LoadState[TreeStructureResponse]](LoadState.Idle)
      val state     = structuredState(structure)
      var mitigated = Set.empty[(NodeId, UserColumn)]
      state.mitigatedCurves.foreach(mitigated = _)(using owner)
      state.setGrid(gridWith(MitigationSelection.single(mitigation)))
      val notLoaded = mitigated
      structure.set(LoadState.Loaded(structureOfM))
      val loaded = mitigated
      structure.set(LoadState.Loading)
      val reloading = mitigated
      owner.killSubscriptions()
      assertTrue(notLoaded.isEmpty, loaded == Set((leafOfM, UserColumn.A)), reloading == loaded)
    },

    test("unchecking M returns the curve to its own colour, and checking it again shows the mitigated pick made before") {
      val owner     = new ManualOwner
      val structure = Var[LoadState[TreeStructureResponse]](LoadState.Loaded(structureOfM))
      val state     = structuredState(structure)
      var colours   = Map.empty[CurveKey, HexColor]
      var own       = Map.empty[CurveKey, HexColor]
      state.curveColorMap.foreach(colours = _)(using owner)
      state.ownColorMap.foreach(own = _)(using owner)
      val underA = CurveKey(leafOfM, columnA)
      val picked = PaletteData.Purple.head
      state.setGrid(gridWith(MitigationSelection.single(mitigation)))
      state.setColorOverride(ColorAssigner.CurveColorKey(underA, ColorAssigner.CurveColorKind.Mitigated), picked)
      val withM = colours(underA)
      state.editSelection(UserColumn.A, SelectionEdit.toggleWhole(_, mitigation))
      val withoutM = colours(underA)
      state.editSelection(UserColumn.A, SelectionEdit.toggleWhole(_, mitigation))
      val again = colours(underA)
      owner.killSubscriptions()
      assertTrue(
        withM == picked,
        withoutM == ColorAssigner.shade(CardPalette.OrangeAqua, underA),
        own(underA) == withoutM,
        again == picked
      )
    }
  )

  private val leafOfM: NodeId = NodeId.fromString("01HX9ABCDE0000000000000032").toOption.get
  private val rootOfM: NodeId = NodeId.fromString("01HX9ABCDE0000000000000031").toOption.get

  /** The structure read of `treeHoldingM`, with `M` resolved to its leaf. */
  private lazy val structureOfM: TreeStructureResponse =
    TreeStructureResponse(treeHoldingM, List(MitigationScopeEntry(mitigation, ScopeOutcome.Resolved(Set(leafOfM)))), Set.empty)

  /** `M` applied at `nodes` only. */
  private def selectionOf(nodes: Set[NodeId]): MitigationSelection.Enumerated =
    unsafeGet(
      ScopeRestriction.nodesOnly(nodes, ErrorLocation.requestField(FieldName.Mitigations))
        .flatMap(restriction => MitigationSelection.create(Map(mitigation -> restriction))),
      "selection")

  /** A grid with column A stating `selection`, and the leaf of `M` checked
    * under Inherent, Residual and A, and its root under A. */
  private def gridWith(selection: MitigationSelection.Enumerated): CurveGrid =
    val cap  = LECChartState.MaxCheckedNodes
    val withA = CurveGrid.empty.addColumn.get.editSelection(UserColumn.A, _ => Validation.succeed(selection)).toOption.get
    List(GridColumn.Inherent -> leafOfM, GridColumn.Residual -> leafOfM, columnA -> leafOfM, columnA -> rootOfM)
      .foldLeft(withA)((grid, cell) => grid.check(cell._1, cell._2, cap).get)

  /** A state on `treeHoldingM` in workspace `key`. Each send adds the bus its
    * answer is emitted on to `answers`, in the order sent. */
  private def answeringState(
    answers: mutable.ListBuffer[EventBus[Either[RequestFailure, LECCurvesResponse]]]
  ): LECChartState =
    new LECChartState(
      keySignal      = Val(Option(key)),
      selectedTreeId = Val(Option(treeHoldingM.id)),
      selectedTree   = Val[LoadState[RiskTree]](LoadState.Loaded(treeHoldingM)),
      structure      = Val(LoadState.Idle),
      branchSignal   = Val(BranchChoice.Main),
      atSignal       = Val(Option.empty[CommitHash]),
      userPalette    = Val(CardPalette.OrangeAqua),
      origin         = Val(None),
      sendCurves     = (_, _, _, _, _) => {
        val answer = new EventBus[Either[RequestFailure, LECCurvesResponse]]
        answers += answer
        answer.events
      }
    )

  /** An answer holding `curve` for its node under Inherent. */
  private def answerOf(curve: LECNodeCurve): LECCurvesResponse =
    LECCurvesResponse(List(
      CurveValuationResponse(MitigationSelection.Inherent, Map(curve.id -> LECNodeSeries(curve, Nil)))
    ))

  /** A tree holding the mitigation `selectingM` names. */
  private val treeHoldingM: RiskTree =
    val rootUlid = "01HX9ABCDE0000000000000031"
    val leafUlid = "01HX9ABCDE0000000000000032"
    val rootId   = NodeId.fromString(rootUlid).toOption.get
    val root = unsafeGet(RiskPortfolio.createFromStrings(subject = ErrorSubject.Request,
      id = rootUlid, name = "Root", childIds = Vector(leafUlid), parentId = None), "root")
    val leaf = unsafeGet(RiskLeaf.create(subject = ErrorSubject.Request,
      id = leafUlid, name = "Leaf", probability = 0.3, shape = lognormalShape(1000L, 5000L),
      parentId = Some(rootId), seedVarId = 1L), "leaf")
    val m = unsafeGet(Mitigation.create(
      mitigation,
      SafeName.fromString("M").toOption.get,
      MitigationTarget.Predicate(unsafeGet(TargetingPredicate.create("leaf(x)", ErrorSubject.Request), "target")),
      MitigationSpec.LeafRelative(RelativeLikelihood.Scale(retentionFactor(0.5)), RelativeSeverity.Keep),
      MitigationPrecedence(0)
    ), "mitigation")
    RiskTree.fromNodesUnsafe(TreeId.fromString("01HX9ABCDE0000000000000035").toOption.get,
      SafeName.fromString("Tree").toOption.get, Seq(root, leaf), rootId, Some(leaf.seedVarId), mitigations = Seq(m))
