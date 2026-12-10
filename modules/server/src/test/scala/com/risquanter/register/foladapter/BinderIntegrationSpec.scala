package com.risquanter.register.foladapter

import zio.test.*

import com.risquanter.register.domain.data.{MitigationSelection, RiskLeaf, RiskPortfolio, RiskNode}
import com.risquanter.register.simulation.LossDistribution
import com.risquanter.register.testutil.RiskResultTestSupport.leafOf
import com.risquanter.register.domain.data.RiskTree
import com.risquanter.register.domain.errors.ErrorSubject
import com.risquanter.register.domain.data.iron.NodeId
import com.risquanter.register.domain.data.iron.SafeName
import com.risquanter.register.domain.data.iron.SeedVarId
import com.risquanter.register.domain.errors.{Alphabet, FieldProblem, ValidationErrorCode}
import com.risquanter.register.testutil.TestHelpers
import com.risquanter.register.testutil.ConfigTestLoader.withCfg

import vql.parser.VagueQueryParser
import vql.sampling.{EvaluationMode, HDRConfig}
import vql.semantics.VagueSemantics
import vql.error.TypeCheckError
import vql.typed.{FolModel, QueryBinder}

/** Integration tests for the parse → bind path against a register-side
  * [[RiskTreeKnowledgeBase]], with nodes named through `node_named("…")`.
  *
  * Covers five cases:
  *   - end-to-end parse + bind + evaluate; range projects to node ids
  *   - unknown node name rejected by binder with `UnparseableConstant`
  *   - a bare quoted name in a node position rejected with `UnknownConstantOrLiteral`
  *   - injection-shaped node name refused when the name is built
  *   - injection-shaped query refused at parse or bind
  */
object BinderIntegrationSpec extends ZIOSpecDefault with TestHelpers:

  // ── 4-node fixture (mirrors RiskTreeKnowledgeBaseSpec) ────────────

  private val rootId     = nodeId("root")
  private val itId       = nodeId("it-risk")
  private val cyberId    = nodeId("cyber")
  private val hardwareId = nodeId("hardware")

  private val rootPortfolio = unsafeGet(RiskPortfolio.create(subject = ErrorSubject.Request,
    id   = rootId.value, name = "Root",
    childIds = Vector(itId), parentId = None
  ), "portfolio")
  private val itPortfolio = unsafeGet(RiskPortfolio.create(subject = ErrorSubject.Request,
    id   = itId.value, name = "IT Risk",
    childIds = Vector(cyberId, hardwareId), parentId = Some(rootId)
  ), "portfolio")
  private val cyberLeaf = unsafeGet(RiskLeaf.create(subject = ErrorSubject.Request,
    id = cyberId.value, name = "Cyber",
    probability = 0.25, shape = lognormalShape(1000L, 50000L), parentId = Some(itId),
    seedVarId = 1L
  ), "leaf")
  private val hardwareLeaf = unsafeGet(RiskLeaf.create(subject = ErrorSubject.Request,
    id = hardwareId.value, name = "Hardware",
    probability = 0.10, shape = lognormalShape(500L, 10000L), parentId = Some(itId),
    seedVarId = 2L
  ), "leaf")

  private val allNodes: Map[NodeId, RiskNode] =
    Map(rootId -> rootPortfolio, itId -> itPortfolio, cyberId -> cyberLeaf, hardwareId -> hardwareLeaf)

  private val tree = RiskTree.fromNodesUnsafe(
    id     = treeId("test-tree"),
    name   = SafeName.fromString("Test Tree").toOption.get,
    nodes  = allNodes.values.toSeq,
    rootId = rootId,
    seedVarHighWater = Some(SeedVarId.fromLong(1000L).toOption.get),
    mitigations = Nil
  )

  // Five-trial outcomes; large enough that gt_loss(p95(x, "inherent"), 1000) is true for both leaves.
  private val cyberResult = withCfg(5) {
    leafOf(cyberId, Map(0 -> 0L, 1 -> 5000L, 2 -> 10000L, 3 -> 20000L, 4 -> 50000L), None)
  }
  private val hardwareResult = withCfg(5) {
    leafOf(hardwareId, Map(0 -> 500L, 1 -> 1000L, 2 -> 1000L, 3 -> 2000L, 4 -> 8000L), None)
  }
  private val rootResult = withCfg(5) {
    leafOf(rootId, Map(0 -> 500L, 1 -> 6000L, 2 -> 11000L, 3 -> 22000L, 4 -> 58000L), None)
  }
  private val itResult = withCfg(5) {
    leafOf(itId, Map(0 -> 500L, 1 -> 6000L, 2 -> 11000L, 3 -> 22000L, 4 -> 58000L), None)
  }
  private val results: Map[NodeId, LossDistribution] =
    Map(rootId -> rootResult, itId -> itResult, cyberId -> cyberResult, hardwareId -> hardwareResult)

  private val kb = RiskTreeKnowledgeBase(
    RiskTreeKnowledgeBase.schemaFor(tree),
    Map(MitigationSelection.Inherent -> results),
    Map.empty
  )

  private val idToName: Map[NodeId, String] =
    allNodes.map { case (id, n) => id -> n.name.value }

  override def spec: Spec[TestEnvironment & zio.Scope, Any] =
    suite("BinderIntegrationSpec — parse + bind against RiskTreeKnowledgeBase")(

      test("B1: node_named scope query parses, binds, and evaluates with satisfying = {Cyber, Hardware}") {
        // node_named("IT Risk") binds via the node-name literal validator to
        // Value(Node, itId) — a NodeId, not a string.
        // Both leaf descendants of IT Risk satisfy gt_loss(p95(x, "inherent"), 1000) with the
        // 5-trial fixture; satisfying elements carry their NodeIds.
        val text   = """Q[>=]^{1/2} x (leaf_descendant_of(x, node_named("IT Risk")), gt_loss(p95(x, "inherent"), 1000))"""
        val parsed = VagueQueryParser.parse(text).toOption.get
        val result = for
          folModel <- FolModel(kb.catalog, kb.model)
          output   <- VagueSemantics.evaluateTyped(
                        query = parsed,
                        folModel = folModel,
                        answerTuple = Map.empty,
                        mode = EvaluationMode.Exact,
                        hdrConfig = HDRConfig.default
                      )
        yield output
        val satisfyingNames = result.toOption.map { out =>
          out.satisfyingElements.flatMap(v => v.raw match { case id: NodeId => idToName.get(id); case _ => None }).toSet
        }
        assertTrue(
          result.isRight,
          satisfyingNames.contains(Set("Cyber", "Hardware"))
        )
      },

      test("B2: unknown node name → Left(UnparseableConstant)") {
        // The node-name literal validator is present, so a name no node has
        // fails as UnparseableConstant (a validator rejected it) rather than
        // UnknownConstantOrLiteral (no validator at all).
        val text = """Q[>=]^{1/2} x (leaf_descendant_of(x, node_named("Nonexistent")), gt_loss(p95(x, "inherent"), 1000))"""
        val parsed = VagueQueryParser.parse(text).toOption.get
        val bound  = QueryBinder.bind(parsed, kb.catalog)
        assertTrue(
          bound.isLeft,
          bound.left.toOption.exists(_.exists {
            case TypeCheckError.UnparseableConstant(_, name) => name.value == "Nonexistent"
            case _                                           => false
          })
        )
      },

      test("B5: a bare quoted name in a node position → Left(UnknownConstantOrLiteral), though the node exists") {
        // The node sort has no literal validator, so the quoted text binds
        // nowhere in that position.
        val text = """Q[>=]^{1/2} x (leaf_descendant_of(x, "IT Risk"), gt_loss(p95(x, "inherent"), 1000))"""
        val parsed = VagueQueryParser.parse(text).toOption.get
        val bound  = QueryBinder.bind(parsed, kb.catalog)
        assertTrue(
          bound.isLeft,
          bound.left.toOption.exists(_.exists {
            case TypeCheckError.UnknownConstantOrLiteral(name) => name.value == "IT Risk"
            case _                                             => false
          })
        )
      },

      test("B3: injection-shaped node name is rejected at SafeName construction with a clear error") {
        // SafeName enforces ^[A-Za-z0-9 /\\-]+$, so the characters `"` and `)`
        // used in the canonical injection payload `foo")` are forbidden on every
        // construction path. This test documents that:
        //   1. The injection-shaped name is rejected (not silently accepted)
        //   2. The rejection produces a structured ValidationError with a user-readable message
        //   3. The error code is INVALID_PATTERN so clients can distinguish it from
        //      REQUIRED_FIELD or INVALID_LENGTH
        val payloadName = """foo")"""
        val result = SafeName.fromString(payloadName)

        assertTrue(
          result.isLeft,
          result.left.exists(_.exists(e => FieldProblem.code(e.problem) == ValidationErrorCode.INVALID_PATTERN)),
          result.left.exists(_.exists(_.problem == FieldProblem.InvalidCharacters(Alphabet.NodeName)))
        )
      },

      test("B4: injection-shaped query string is rejected at parse or bind level — not evaluated") {
        // Documents the structural guarantee: if a node name were ever interpolated
        // into a query string (it is not — names are looked up via Map.get only),
        // the resulting malformed query would be caught before any dispatcher lambda
        // is invoked.
        //
        // Attack shape: "IT Risk" is a valid constant; the closing " terminates the
        // literal, and the characters that follow (`, gt_loss(p95(x, "inherent"), 0)`) would be
        // injection candidates. The trailing `""` (empty string literal) in argument
        // position produces either a parse error or an arity mismatch at bind time.
        //
        // If this test fails (assertTrue on a false value), the parser returned a
        // successful evaluation result for injection-shaped input. Stop immediately
        // and consult the user — do not attempt to work around the failure.
        val text = """Q[>=]^{1/2} x (leaf_descendant_of(x, node_named("IT Risk")), gt_loss(p95(x, "inherent"), 0"))"""
        val rejected = VagueQueryParser.parse(text) match
          case Left(_)       => true
          case Right(parsed) => QueryBinder.bind(parsed, kb.catalog).isLeft
        assertTrue(rejected)
      }
    )

end BinderIntegrationSpec
