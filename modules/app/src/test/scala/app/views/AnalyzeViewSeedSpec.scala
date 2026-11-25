package app.views

import zio.test.*

import app.chart.GridColumn
import app.state.{CompareTarget, CurveGrid, LECChartState, SlotCoordinate}
import com.risquanter.register.domain.data.iron.{BranchChoice, NodeId, ScenarioName, TreeId}

/** Pure tests for `AnalyzeView`'s comparison rules: `computeSeed` (which
  * nodes a compare card gets checked when its branch enters the comparison),
  * `copySeed` (the grid a copied card gets instead) and `engagedSlots` (which
  * slots take part).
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

    test("nonempty baseline seeds only its counterparts on the compare branch, no root involved") {
      val (rootToSelect, seeds) = AnalyzeView.computeSeed(
        baseline           = Set(leaf1, leaf2),
        activeRoot         = Some(root),
        compareTreeNodeIds = Set(leaf2, leaf3, root),
        compareRoot        = Some(croot)
      )
      assertTrue(rootToSelect.isEmpty, seeds == List(leaf2))
    },

    test("empty baseline falls back to the root: selected on the active card and seeded where a counterpart exists") {
      val (rootToSelect, seeds) = AnalyzeView.computeSeed(
        baseline           = Set.empty,
        activeRoot         = Some(root),
        compareTreeNodeIds = Set(root, leaf2),
        compareRoot        = Some(croot)
      )
      assertTrue(rootToSelect.contains(root), seeds == List(root))
    },

    test("root fallback selects on the active card and seeds nothing when neither the active root has a counterpart nor a compare root is available") {
      val (rootToSelect, seeds) = AnalyzeView.computeSeed(
        baseline           = Set.empty,
        activeRoot         = Some(root),
        compareTreeNodeIds = Set(leaf2, leaf3),
        compareRoot        = None
      )
      assertTrue(rootToSelect.contains(root), seeds.isEmpty)
    },

    test("cross-tree empty baseline: active root absent from the compare tree seeds the compare tree's own root") {
      val (rootToSelect, seeds) = AnalyzeView.computeSeed(
        baseline           = Set.empty,
        activeRoot         = Some(root),
        compareTreeNodeIds = Set(leaf2, leaf3, croot),
        compareRoot        = Some(croot)
      )
      assertTrue(rootToSelect.contains(root), seeds == List(croot))
    },

    test("cross-tree nonempty baseline: no intersection seeds empty and returns None for the active card") {
      val (rootToSelect, seeds) = AnalyzeView.computeSeed(
        baseline           = Set(leaf1),
        activeRoot         = Some(root),
        compareTreeNodeIds = Set(leaf2, leaf3, croot),
        compareRoot        = Some(croot)
      )
      assertTrue(rootToSelect.isEmpty, seeds.isEmpty)
    },

    test("a baseline holding only the active root counts as empty: a cross-tree card falls back to its own root and the root is not checked again") {
      val (rootToSelect, seeds) = AnalyzeView.computeSeed(
        baseline           = Set(root),
        activeRoot         = Some(root),
        compareTreeNodeIds = Set(leaf2, croot),
        compareRoot        = Some(croot)
      )
      assertTrue(rootToSelect.isEmpty, seeds == List(croot))
    },

    test("a baseline holding the root and another node seeds the counterparts of both") {
      val (rootToSelect, seeds) = AnalyzeView.computeSeed(
        baseline           = Set(root, leaf2),
        activeRoot         = Some(root),
        compareTreeNodeIds = Set(root, leaf2),
        compareRoot        = Some(croot)
      )
      assertTrue(rootToSelect.isEmpty, seeds == List(leaf2, root))
    },

    test("no active tree loaded and empty baseline seeds nothing") {
      val (rootToSelect, seeds) = AnalyzeView.computeSeed(
        baseline           = Set.empty,
        activeRoot         = None,
        compareTreeNodeIds = Set(leaf1, leaf2),
        compareRoot        = None
      )
      assertTrue(rootToSelect.isEmpty, seeds.isEmpty)
    },

    test("seeds are capped in deterministic id order") {
      val many = (1 to 15).map(nid).toSet
      val (rootToSelect, seeds) = AnalyzeView.computeSeed(
        baseline           = many,
        activeRoot         = Some(root),
        compareTreeNodeIds = many,
        compareRoot        = None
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
        compareRoot        = Some(croot)
      )
      assertTrue(baseline.checkedByRun == Set(leaf1), rootToSelect.isEmpty, seeds == List(leaf1, leaf2))
    },

    test("a copy carries the boxes the source's run checked, kept to the nodes the slot's tree holds") {
      val cap     = LECChartState.MaxCheckedNodes
      val carried = CurveGrid.empty.check(GridColumn.Inherent, leaf2, cap).get.withMatches(List(leaf1, leaf3), cap).grid
      val seeded  = AnalyzeView.copySeed(carried, compareTreeNodeIds = Set(leaf1, leaf2, croot))
      assertTrue(seeded.checkedNodes == Set(leaf1, leaf2), seeded.checkedByRun == Set(leaf1))
    },

    test("a copy's pending seed wins: the source's columns, with its checked boxes kept to the nodes the slot's tree holds, and no root fallback") {
      val cap = LECChartState.MaxCheckedNodes
      val pending = List(leaf3, leaf1, root)
        .foldLeft(CurveGrid.empty.addColumn.get)((grid, n) => grid.check(GridColumn.Inherent, n, cap).get)
      val seeded = AnalyzeView.copySeed(pending, compareTreeNodeIds = Set(leaf1, leaf3, croot))
      val (_, derived) = AnalyzeView.computeSeed(Set.empty, Some(root), Set(leaf1, leaf3, croot), Some(croot))
      assertTrue(
        seeded.checkedNodes == Set(leaf1, leaf3),
        seeded.columns == pending.columns,
        derived.toSet != seeded.checkedNodes
      )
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
