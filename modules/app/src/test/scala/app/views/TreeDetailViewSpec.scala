package app.views

import zio.test.*

import app.chart.{GridColumn, UserColumn}
import app.state.MitigationReadout
import com.risquanter.register.domain.data.{
  Mitigation, MitigationPrecedence, MitigationSpec, MitigationTarget, RelativeLikelihood,
  RelativeSeverity, RiskLeaf, RiskPortfolio, RiskTree, ScopeOutcome, TargetingPredicate
}
import com.risquanter.register.domain.data.iron.{NodeId, SafeName, TreeId}
import com.risquanter.register.domain.errors.ErrorSubject
import com.risquanter.register.http.responses.{MitigationScopeEntry, TreeStructureResponse}
import com.risquanter.register.testutil.TestHelpers.{lognormalShape, mitigationId, retentionFactor, unsafeGet}

/** Pure tests for the sentences a tree card's cells show. */
object TreeDetailViewSpec extends ZIOSpecDefault:

  private val rootUlid  = "01HX9ABCDE0000000000000001"
  private val leafUlid  = "01HX9ABCDE0000000000000002"
  private val otherUlid = "01HX9ABCDE0000000000000003"

  private val rootId  = NodeId.fromString(rootUlid).toOption.get
  private val leafId  = NodeId.fromString(leafUlid).toOption.get
  private val otherId = NodeId.fromString(otherUlid).toOption.get

  private def name(s: String): SafeName.SafeName = SafeName.fromString(s).toOption.get

  private val root = unsafeGet(RiskPortfolio.createFromStrings(subject = ErrorSubject.Request,
    id = rootUlid, name = "Root", childIds = Vector(leafUlid, otherUlid), parentId = None), "root")

  private def leaf(id: String, leafName: String, seed: Long): RiskLeaf =
    unsafeGet(RiskLeaf.create(subject = ErrorSubject.Request,
      id = id, name = leafName, probability = 0.3, shape = lognormalShape(1000L, 5000L),
      parentId = Some(rootId), seedVarId = seed), leafName)

  private val mitigated   = leaf(leafUlid, "Mitigated", 1L)
  private val unmitigated = leaf(otherUlid, "Unmitigated", 2L)

  /** Scoped at `mitigated` only. */
  private val control: Mitigation =
    unsafeGet(Mitigation.create(
      mitigationId("control"),
      name("control"),
      MitigationTarget.Predicate(unsafeGet(TargetingPredicate.create(s"""eq(x, node_id("$leafUlid"))""", ErrorSubject.Request), "target")),
      MitigationSpec.LeafRelative(RelativeLikelihood.Scale(retentionFactor(0.5)), RelativeSeverity.Keep),
      MitigationPrecedence(0)
    ), "mitigation")

  private val response = TreeStructureResponse(
    RiskTree.fromNodesUnsafe(TreeId.fromString("01HX9ABCDE0000000000000005").toOption.get, name("Tree"),
      Seq(root, mitigated, unmitigated), rootId, Some(unmitigated.seedVarId), mitigations = Seq(control)),
    List(MitigationScopeEntry(control.id, ScopeOutcome.Resolved(Set(leafId)))),
    Set.empty
  )

  def spec = suite("TreeDetailView")(

    test("nodeCellNote, Residual: what a click draws at a node a mitigation is scoped at, and at a portfolio above it") {
      assertTrue(
        residualNote(leafId) == NoticeMessages.ShowResidual,
        residualNote(rootId) == NoticeMessages.ShowResidual
      )
    },

    test("nodeCellNote, Residual: a node no mitigation reaches says its Residual curve equals its Inherent curve") {
      assertTrue(residualNote(otherId) == NoticeMessages.ResidualEqualsInherent)
    },

    test("nodeCellNote, Inherent: what a click draws, and that the query matched the node where it did") {
      assertTrue(
        TreeDetailView.nodeCellNote(GridColumn.Inherent, cyber, matched = false, reached = true) == NoticeMessages.ShowInherent,
        TreeDetailView.nodeCellNote(GridColumn.Inherent, cyber, matched = true, reached = false) == NoticeMessages.MatchedByQuery
      )
    },

    test("nodeCellNote, a user column: the combined effect of the node's selected mitigations, by the node's name") {
      val note = TreeDetailView.nodeCellNote(GridColumn.User(UserColumn.A), cyber, matched = false, reached = true)
      assertTrue(
        note == NoticeMessages.showSelected(cyber),
        note == "Show the combined effect of Cyber's selected mitigations"
      )
    },

    test("the mitigation rows' sentences name the mitigation and the node") {
      assertTrue(
        NoticeMessages.applyEverywhere(name("MFA")) == "Apply MFA wherever it is scoped, in this column",
        NoticeMessages.applyAt(name("MFA"), cyber) == "Apply MFA at Cyber, in this column"
      )
    }
  )

  private val cyber = name("Cyber")

  /** The Residual cell's note of `node` in `response`, with `reached` read
    * from the response as the view reads it. */
  private def residualNote(node: NodeId): String =
    TreeDetailView.nodeCellNote(GridColumn.Residual, cyber, matched = false,
      reached = MitigationReadout.badgeAt(response, node).nonEmpty)
