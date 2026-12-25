package app.views

import zio.test.*

import app.chart.GridColumn
import app.state.{CompareTarget, CurveGrid, LECChartState, SlotCoordinate}
import com.risquanter.register.domain.data.iron.{BranchChoice, NodeId, ScenarioName, TreeId}

/** Pure tests for `AnalyzeView`'s comparison rules: `computeSeed` (which
  * nodes a compare card gets checked when its branch enters the comparison),
  * `engagedSlots` (which slots take part) and `NodesChecked.next` (which
  * nodes a card's last change checked).
  */
object AnalyzeViewSeedSpec extends ZIOSpecDefault:

  private def nid(i: Int): NodeId =
    NodeId.fromString(f"01HX9ABCDE00000000000000$i%02d").toOption.get

  private val root  = nid(99)
  private val croot = nid(88)
  private val leaf1 = nid(1)
  private val leaf2 = nid(2)
  private val leaf3 = nid(3)

  private val tid  = TreeId.fromString("01HX9ABCDE0000000000000001").toOption.get
  private val tid2 = TreeId.fromString("01HX9ABCDE0000000000000002").toOption.get

  private val scenarioB = BranchChoice.Scenario(ScenarioName.fromString("scenario-b").toOption.get)

  /** A coordinate at the head. */
  private def coord(branch: BranchChoice, treeOverride: Option[TreeId]): SlotCoordinate =
    SlotCoordinate(branch, treeOverride, None)

  def spec = suite("AnalyzeView pure helpers")(

    test("NodesChecked.next: a node added is in added and held") {
      val step = AnalyzeView.NodesChecked.next(AnalyzeView.NodesChecked(Set(leaf1), Set(leaf1)), Set(leaf1, leaf2))
      assertTrue(step == AnalyzeView.NodesChecked(Set(leaf1, leaf2), Set(leaf2)))
    },

    test("NodesChecked.next: a node removed is in neither set") {
      val step = AnalyzeView.NodesChecked.next(AnalyzeView.NodesChecked(Set(leaf1, leaf2), Set(leaf2)), Set(leaf1))
      assertTrue(step == AnalyzeView.NodesChecked(Set(leaf1), Set.empty))
    },

    test("NodesChecked.next: the same set twice adds nothing") {
      val first  = AnalyzeView.NodesChecked.next(AnalyzeView.NodesChecked.none, Set(leaf1, leaf2))
      val second = AnalyzeView.NodesChecked.next(first, Set(leaf1, leaf2))
      assertTrue(
        first.added == Set(leaf1, leaf2),
        second == AnalyzeView.NodesChecked(Set(leaf1, leaf2), Set.empty)
      )
    },

    test("nonempty baseline seeds only its counterparts on the compare branch, no root involved") {
      val (rootToSelect, seeds) = AnalyzeView.computeSeed(
        baseline           = Set(leaf1, leaf2),
        activeRoot         = Some(root),
        compareTreeNodeIds = Set(leaf2, leaf3, root),
        compareRoot        = Some(croot),
        cap                = LECChartState.MaxCheckedNodes
      )
      assertTrue(rootToSelect.isEmpty, seeds == List(leaf2))
    },

    test("empty baseline falls back to the root: selected on the active card and seeded where a counterpart exists") {
      val (rootToSelect, seeds) = AnalyzeView.computeSeed(
        baseline           = Set.empty,
        activeRoot         = Some(root),
        compareTreeNodeIds = Set(root, leaf2),
        compareRoot        = Some(croot),
        cap                = LECChartState.MaxCheckedNodes
      )
      assertTrue(rootToSelect.contains(root), seeds == List(root))
    },

    test("root fallback selects on the active card and seeds nothing when neither the active root has a counterpart nor a compare root is available") {
      val (rootToSelect, seeds) = AnalyzeView.computeSeed(
        baseline           = Set.empty,
        activeRoot         = Some(root),
        compareTreeNodeIds = Set(leaf2, leaf3),
        compareRoot        = None,
        cap                = LECChartState.MaxCheckedNodes
      )
      assertTrue(rootToSelect.contains(root), seeds.isEmpty)
    },

    test("cross-tree empty baseline: active root absent from the compare tree seeds the compare tree's own root") {
      val (rootToSelect, seeds) = AnalyzeView.computeSeed(
        baseline           = Set.empty,
        activeRoot         = Some(root),
        compareTreeNodeIds = Set(leaf2, leaf3, croot),
        compareRoot        = Some(croot),
        cap                = LECChartState.MaxCheckedNodes
      )
      assertTrue(rootToSelect.contains(root), seeds == List(croot))
    },

    test("cross-tree nonempty baseline: no intersection seeds empty and returns None for the active card") {
      val (rootToSelect, seeds) = AnalyzeView.computeSeed(
        baseline           = Set(leaf1),
        activeRoot         = Some(root),
        compareTreeNodeIds = Set(leaf2, leaf3, croot),
        compareRoot        = Some(croot),
        cap                = LECChartState.MaxCheckedNodes
      )
      assertTrue(rootToSelect.isEmpty, seeds.isEmpty)
    },

    test("a baseline holding only the active root counts as empty: a cross-tree card falls back to its own root and the root is not checked again") {
      val (rootToSelect, seeds) = AnalyzeView.computeSeed(
        baseline           = Set(root),
        activeRoot         = Some(root),
        compareTreeNodeIds = Set(leaf2, croot),
        compareRoot        = Some(croot),
        cap                = LECChartState.MaxCheckedNodes
      )
      assertTrue(rootToSelect.isEmpty, seeds == List(croot))
    },

    test("a baseline holding the root and another node seeds the counterparts of both") {
      val (rootToSelect, seeds) = AnalyzeView.computeSeed(
        baseline           = Set(root, leaf2),
        activeRoot         = Some(root),
        compareTreeNodeIds = Set(root, leaf2),
        compareRoot        = Some(croot),
        cap                = LECChartState.MaxCheckedNodes
      )
      assertTrue(rootToSelect.isEmpty, seeds == List(leaf2, root))
    },

    test("no active tree loaded and empty baseline seeds nothing") {
      val (rootToSelect, seeds) = AnalyzeView.computeSeed(
        baseline           = Set.empty,
        activeRoot         = None,
        compareTreeNodeIds = Set(leaf1, leaf2),
        compareRoot        = None,
        cap                = LECChartState.MaxCheckedNodes
      )
      assertTrue(rootToSelect.isEmpty, seeds.isEmpty)
    },

    test("seeds are capped in deterministic id order") {
      val many = (1 to 15).map(nid).toSet
      val (rootToSelect, seeds) = AnalyzeView.computeSeed(
        baseline           = many,
        activeRoot         = Some(root),
        compareTreeNodeIds = many,
        compareRoot        = None,
        cap                = LECChartState.MaxCheckedNodes
      )
      assertTrue(
        rootToSelect.isEmpty,
        seeds.length == 13,
        seeds == seeds.sortBy(_.value),
        seeds == many.toList.sortBy(_.value).take(13)
      )
    },

    test("seeding from the baseline's checked nodes takes the boxes its run checked with the ones the user checked") {
      val cap      = LECChartState.MaxCheckedNodes
      val baseline = CurveGrid.empty.check(GridColumn.Residual, leaf2, cap).get.withMatches(List(leaf1), cap).grid
      val (rootToSelect, seeds) = AnalyzeView.computeSeed(
        baseline           = baseline.checkedNodes,
        activeRoot         = Some(root),
        compareTreeNodeIds = Set(leaf1, leaf2, leaf3, root),
        compareRoot        = Some(croot),
        cap                = LECChartState.MaxCheckedNodes
      )
      assertTrue(baseline.checkedByRun == Set(leaf1), rootToSelect.isEmpty, seeds == List(leaf1, leaf2))
    },

    test("engagedSlots returns every chosen target in slot order, two targets on one place included") {
      val targets = Vector(
        CompareTarget.Target(coord(scenarioB, Some(tid))),
        CompareTarget.Target(coord(BranchChoice.Main, Some(tid2))),
        CompareTarget.Target(coord(scenarioB, Some(tid)))
      )
      val engaged = AnalyzeView.engagedSlots(targets)
      assertTrue(engaged == Vector((0, scenarioB), (1, BranchChoice.Main), (2, scenarioB)))
    },

    test("engagedSlots leaves out a slot with no chosen target and keeps the others' slot indices") {
      val targets = Vector(
        CompareTarget.NotChosen,
        CompareTarget.Target(coord(scenarioB, None))
      )
      val engaged = AnalyzeView.engagedSlots(targets)
      assertTrue(engaged == Vector((1, scenarioB)))
    }
  )
