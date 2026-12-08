package app.state

import zio.test.*
import com.raquo.laminar.api.L.*
import com.raquo.airstream.ownership.ManualOwner

import app.chart.{CardPalette, GridColumn}
import app.core.RequestFailure
import com.risquanter.register.domain.data.{RiskLeaf, RiskPortfolio, RiskTree}
import com.risquanter.register.domain.data.iron.{BranchChoice, CommitHash, NodeId, SafeName, ScenarioName, TreeId, WorkspaceKeySecret}
import com.risquanter.register.domain.errors.ErrorSubject
import com.risquanter.register.http.responses.TreeStructureResponse
import com.risquanter.register.testutil.TestHelpers.{lognormalShape, unsafeGet}

/** Tests for the tree reads `TreeViewState` sends: what each cause reads with
  * — a selection, a selection made after a branch switch in the same
  * handler, a branch change, a suppressed branch change, the workspace key
  * appearing, a move of the pin, a tree chosen from outside — and what the
  * answer of a refresh and of a pin move keeps of the card's grid. */
object TreeViewStateSpec extends ZIOSpecDefault:

  /** One tree read the state sent. */
  private final case class Sent(key: WorkspaceKeySecret, tree: TreeId, branch: BranchChoice, at: Option[CommitHash])

  private val key       = WorkspaceKeySecret.fromString("abcdefghijklmnopqrstuv").toOption.get
  private val scenarioB = BranchChoice.Scenario(ScenarioName.fromString("scenario-b").toOption.get)
  private val earlier   = CommitHash.fromString("a" * 40).toOption.get
  private val outsider  = NodeId.fromString("01HX9ABCDE0000000000000039").toOption.get

  /** A tree of a root and one leaf. */
  private val tree: RiskTree =
    val rootUlid = "01HX9ABCDE0000000000000031"
    val leafUlid = "01HX9ABCDE0000000000000032"
    val rootId   = NodeId.fromString(rootUlid).toOption.get
    val root = unsafeGet(RiskPortfolio.createFromStrings(subject = ErrorSubject.Request,
      id = rootUlid, name = "Root", childIds = Vector(leafUlid), parentId = None), "root")
    val leaf = unsafeGet(RiskLeaf.create(subject = ErrorSubject.Request,
      id = leafUlid, name = "Leaf", probability = 0.3, shape = lognormalShape(1000L, 5000L),
      parentId = Some(rootId), seedVarId = 1L), "leaf")
    RiskTree.fromNodesUnsafe(TreeId.fromString("01HX9ABCDE0000000000000035").toOption.get,
      SafeName.fromString("Tree").toOption.get, Seq(root, leaf), rootId, Some(leaf.seedVarId), mitigations = Nil)

  private val other = TreeId.fromString("01HX9ABCDE0000000000000036").toOption.get

  /** The inputs one state is driven by, and what it sent. */
  private final class Rig(initialKey: Option[WorkspaceKeySecret]):
    val keyVar  = Var(initialKey)
    val branch  = Var[BranchChoice](BranchChoice.Main)
    val at      = Var(Option.empty[CommitHash])
    val choices = new EventBus[Option[TreeId]]
    val answers = new EventBus[Either[RequestFailure, TreeStructureResponse]]
    val sent    = Var(List.empty[Sent])
    val state   = new TreeViewState(
      keySignal          = keyVar.signal,
      treeListState      = new TreeListState(keyVar.signal, Val(LoadState.Idle), () => None),
      activeBranchSignal = branch.signal,
      atSignal           = at.signal,
      treeChoices        = choices.events,
      userPalette        = Val(CardPalette.OrangeAqua),
      branchDisplay      = None,
      sendStructure      = (k, t, b, a) => { sent.update(_ :+ Sent(k, t, b, a)); answers.events },
      sendCurves         = (_, _, _, _, _) => EventStream.empty
    )

  def spec = suite("TreeViewState")(

    test("selectTree reads the tree with the key, branch and pin as they are") {
      val rig = Rig(Some(key))
      rig.at.set(Some(earlier))
      rig.state.selectTree(tree.id)
      assertTrue(
        rig.sent.now() == List(Sent(key, tree.id, BranchChoice.Main, Some(earlier))),
        rig.state.selectedTreeId.now().contains(tree.id)
      )
    },

    test("selectTree in a handler that switched the branch first reads on the branch switched to") {
      val rig   = Rig(Some(key))
      val owner = new ManualOwner
      val click = new EventBus[Unit]
      click.events.foreach { _ => rig.branch.set(scenarioB); rig.state.selectTree(tree.id) }(using owner)
      click.emit(())
      owner.killSubscriptions()
      assertTrue(rig.sent.now().last == Sent(key, tree.id, scenarioB, None))
    },

    test("a branch change reads the selected tree on the branch switched to, and clears the rows and the boxes") {
      val rig = Rig(Some(key))
      rig.state.selectTree(tree.id)
      rig.state.expandedNodes.set(Set(tree.rootId))
      rig.state.chartState.setChecked(GridColumn.Inherent, tree.rootId, on = true)
      rig.branch.set(scenarioB)
      assertTrue(
        rig.sent.now().drop(1) == List(Sent(key, tree.id, scenarioB, None)),
        rig.state.expandedNodes.now().isEmpty,
        rig.state.chartState.grid.now().checkedNodes.isEmpty
      )
    },

    test("a suppressed branch change reads nothing, and the next one reads again") {
      val rig = Rig(Some(key))
      rig.state.selectTree(tree.id)
      rig.state.suppressNextReload()
      rig.branch.set(scenarioB)
      val afterSuppressed = rig.sent.now().drop(1)
      rig.branch.set(BranchChoice.Main)
      assertTrue(
        afterSuppressed.isEmpty,
        rig.sent.now().drop(1) == List(Sent(key, tree.id, BranchChoice.Main, None))
      )
    },

    test("the workspace key appearing reads the selected tree with it") {
      val rig = Rig(None)
      rig.state.selectTree(tree.id)
      val withoutKey = rig.sent.now()
      rig.keyVar.set(Some(key))
      assertTrue(
        withoutKey.isEmpty,
        rig.sent.now() == List(Sent(key, tree.id, BranchChoice.Main, None))
      )
    },

    test("a move of the pin reads the selected tree at the pin moved to, and keeps the boxes") {
      val rig = Rig(Some(key))
      rig.state.selectTree(tree.id)
      rig.state.chartState.setChecked(GridColumn.Inherent, tree.rootId, on = true)
      rig.at.set(Some(earlier))
      assertTrue(
        rig.sent.now().drop(1) == List(Sent(key, tree.id, BranchChoice.Main, Some(earlier))),
        rig.state.chartState.grid.now().checkedNodes == Set(tree.rootId)
      )
    },

    test("a tree chosen from outside is read and selected, the same tree again reads nothing, and none clears the tree") {
      val rig = Rig(Some(key))
      rig.choices.emit(Some(tree.id))
      val first = rig.sent.now()
      rig.choices.emit(Some(tree.id))
      val again = rig.sent.now()
      rig.choices.emit(Some(other))
      val switched = rig.state.selectedTreeId.now()
      rig.state.chartState.setChecked(GridColumn.Inherent, tree.rootId, on = true)
      rig.choices.emit(None)
      assertTrue(
        first == List(Sent(key, tree.id, BranchChoice.Main, None)),
        again == first,
        rig.sent.now().drop(1) == List(Sent(key, other, BranchChoice.Main, None)),
        switched.contains(other),
        rig.state.selectedTreeId.now().isEmpty,
        rig.state.selectedTree.now() == LoadState.Idle,
        rig.state.chartState.grid.now() == CurveGrid.empty
      )
    },

    test("a refresh's answer keeps the boxes to the nodes the tree holds, and a pin move's answer keeps them all") {
      val rig      = Rig(Some(key))
      val response = TreeStructureResponse(tree, Nil, Set.empty)
      rig.state.selectTree(tree.id)
      rig.state.chartState.setChecked(GridColumn.Inherent, tree.rootId, on = true)
      rig.state.chartState.setChecked(GridColumn.Inherent, outsider, on = true)
      rig.at.set(Some(earlier))
      rig.answers.emit(Right(response))
      val afterRewind = rig.state.chartState.grid.now().checkedNodes
      rig.state.refreshSelectedTree()
      rig.answers.emit(Right(response))
      assertTrue(
        rig.sent.now().last == Sent(key, tree.id, BranchChoice.Main, Some(earlier)),
        afterRewind == Set(tree.rootId, outsider),
        rig.state.chartState.grid.now().checkedNodes == Set(tree.rootId),
        rig.state.selectedTree.now() == LoadState.Loaded(tree)
      )
    },

    test("a read moves the tree and the structure from Idle to Loading, and a reader of the structure finds its tree current") {
      val rig      = Rig(Some(key))
      val owner    = new ManualOwner
      val response = TreeStructureResponse(tree, Nil, Set.empty)
      var seen     = List.empty[(LoadState[TreeStructureResponse], LoadState[RiskTree])]
      rig.state.structure.changes
        .withCurrentValueOf(rig.state.selectedTree)
        .foreach(pair => seen = seen :+ pair)(using owner)
      rig.state.selectTree(tree.id)
      rig.answers.emit(Right(response))
      owner.killSubscriptions()
      assertTrue(seen == List(
        (LoadState.Loading, LoadState.Loading),
        (LoadState.Loaded(response), LoadState.Loaded(tree))
      ))
    },

    test("a read that supersedes a read in flight writes neither the tree nor the structure again") {
      val rig   = Rig(Some(key))
      val owner = new ManualOwner
      var treeWrites      = 0
      var structureWrites = 0
      rig.state.selectedTree.changes.foreach(_ => treeWrites += 1)(using owner)
      rig.state.structure.changes.foreach(_ => structureWrites += 1)(using owner)
      rig.state.selectTree(tree.id)
      rig.state.selectTree(other)
      owner.killSubscriptions()
      assertTrue(
        treeWrites == 1,
        structureWrites == 1,
        rig.state.selectedTree.now() == LoadState.Loading,
        rig.sent.now().map(_.tree) == List(tree.id, other)
      )
    },

    test("a tree selected and then cleared from outside in one handler ends cleared") {
      val rig   = Rig(Some(key))
      val owner = new ManualOwner
      val click = new EventBus[Unit]
      click.events.foreach { _ => rig.state.selectTree(tree.id); rig.choices.emit(None) }(using owner)
      click.emit(())
      owner.killSubscriptions()
      assertTrue(
        rig.state.selectedTreeId.now().isEmpty,
        rig.state.selectedTree.now() == LoadState.Idle,
        rig.state.structure.now() == LoadState.Idle
      )
    }
  )
