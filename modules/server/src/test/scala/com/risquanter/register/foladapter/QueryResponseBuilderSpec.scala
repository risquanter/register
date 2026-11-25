package com.risquanter.register.foladapter

import zio.test.*
import io.github.iltotore.iron.autoRefine

import com.risquanter.register.domain.data.iron.NodeId
import com.risquanter.register.http.responses.QueryMatch
import com.risquanter.register.simulation.LossDistribution
import com.risquanter.register.testutil.ConfigTestLoader.withCfg
import com.risquanter.register.testutil.RiskResultTestSupport.leafOf
import com.risquanter.register.testutil.TestHelpers

import vql.result.{EvaluationOutput, VagueQueryResult}
import vql.typed.{Value, TypeId}
import vql.quantifier.AtLeast
import vql.sampling.{SamplingParams, ProportionEstimate}

/** Tests for [[QueryResponseBuilder]] — maps fol-engine `EvaluationOutput[Value]`
  * to register's `QueryResponse`.
  *
  * Covers:
  *   - Node-value projection via `extract[NodeId]`
  *   - Non-node sorts are filtered out (Loss, Probability)
  *   - A node-sorted value whose carrier is not a `NodeId` is filtered out
  *   - The order of the matches: by figure, then by node id
  *   - All scalar fields pass through correctly
  *   - Empty evaluation output
  */
object QueryResponseBuilderSpec extends ZIOSpecDefault with TestHelpers:

  private val nodeSort = RiskTreeKnowledgeBase.NodeSort
  private val lossSort = TypeId("Loss")

  private val cyberId    = nodeId("cyber")
  private val hardwareId = nodeId("hardware")
  private val aId        = nodeId("a")
  private val bId        = nodeId("b")

  private def nodeVal(id: NodeId): Value =
    Value(nodeSort, id)

  /** A result losing `loss` in every one of five trials, so its figure is `loss`. */
  private def flat(id: NodeId, loss: Long): LossDistribution =
    withCfg(5)(leafOf(id, (0 to 4).map(_ -> loss).toMap, None))

  private def makeEstimate(proportion: Double, successes: Int, sampleSize: Int): ProportionEstimate =
    ProportionEstimate(
      proportion = proportion,
      sampleSize = sampleSize,
      successes  = successes,
      confidenceInterval = (proportion, proportion), // exact mode
      marginOfError = 0.0,
      params = SamplingParams.exact
    )

  private def makeResult(
    satisfied: Boolean,
    proportion: Double,
    rangeSize: Int,
    satisfyingCount: Int
  ): VagueQueryResult =
    VagueQueryResult(
      satisfied          = satisfied,
      proportion         = proportion,
      confidenceInterval = (proportion, proportion),
      quantifier         = AtLeast(0.5),
      domainSize         = rangeSize,
      sampleSize         = rangeSize,
      satisfyingCount    = satisfyingCount,
      estimate           = makeEstimate(proportion, satisfyingCount, rangeSize)
    )

  override def spec: Spec[TestEnvironment & zio.Scope, Any] =
    suite("QueryResponseBuilder")(
      test("maps satisfying Node values to NodeIds, and passes the scalar fields and the matches through") {
        val output = EvaluationOutput(
          result = makeResult(satisfied = true, proportion = 1.0, rangeSize = 2, satisfyingCount = 2),
          rangeElements = Set(nodeVal(cyberId), nodeVal(hardwareId)),
          satisfyingElements = Set(nodeVal(cyberId), nodeVal(hardwareId))
        )
        val matches  = List(QueryMatch(cyberId, 7L), QueryMatch(hardwareId, 3L))
        val response = QueryResponseBuilder.from(output, "test query", matches)
        assertTrue(
          response.satisfied == true,
          response.proportion == 1.0,
          response.rangeSize == 2,
          response.satisfyingCount == 2,
          QueryResponseBuilder.matchedNodeIds(output).toSet == Set(cyberId, hardwareId),
          response.matches == matches,
          response.queryEcho == "test query"
        )
      },
      test("filters out non-node sorts from satisfying elements") {
        val output = EvaluationOutput(
          result = makeResult(satisfied = true, proportion = 1.0, rangeSize = 3, satisfyingCount = 3),
          rangeElements = Set(nodeVal(cyberId), nodeVal(hardwareId), Value(lossSort, 5000L)),
          satisfyingElements = Set(nodeVal(cyberId), Value(lossSort, 5000L))
        )
        // Only the node value should resolve — the Loss value is filtered by sort
        assertTrue(QueryResponseBuilder.matchedNodeIds(output) == List(cyberId))
      },
      test("filters out a node-sorted value whose carrier is not a NodeId") {
        val output = EvaluationOutput(
          result = makeResult(satisfied = true, proportion = 1.0, rangeSize = 1, satisfyingCount = 1),
          rangeElements = Set(Value(nodeSort, "not-an-id")),
          satisfyingElements = Set(Value(nodeSort, "not-an-id"))
        )
        assertTrue(QueryResponseBuilder.matchedNodeIds(output).isEmpty)
      },
      test("ranked orders the matches by figure, largest first, and equal figures by node id") {
        val inherent = Map(
          cyberId    -> flat(cyberId, 400L),
          hardwareId -> flat(hardwareId, 900L),
          aId        -> flat(aId, 400L),
          bId        -> flat(bId, 400L)
        )
        val ranked = QueryResponseBuilder.ranked(List(bId, cyberId, aId, hardwareId), inherent)
        val tied   = List(aId, bId, cyberId).sorted
        assertTrue(
          ranked.map(_.nodeId) == hardwareId :: tied,
          ranked.map(m => (m.cappedMeanLoss: Long)) == List(900L, 400L, 400L, 400L)
        )
      },
      test("empty evaluation output produces empty response") {
        val output = EvaluationOutput(
          result = makeResult(satisfied = false, proportion = 0.0, rangeSize = 0, satisfyingCount = 0),
          rangeElements = Set.empty[Value],
          satisfyingElements = Set.empty[Value]
        )
        val matched  = QueryResponseBuilder.matchedNodeIds(output)
        val response = QueryResponseBuilder.from(output, "empty", QueryResponseBuilder.ranked(matched, Map.empty))
        assertTrue(
          response.satisfied == false,
          response.proportion == 0.0,
          response.rangeSize == 0,
          response.satisfyingCount == 0,
          matched.isEmpty,
          response.matches.isEmpty,
          response.queryEcho == "empty"
        )
      },
      test("sampleSize equals rangeSize in exact mode") {
        val output = EvaluationOutput(
          result = makeResult(satisfied = true, proportion = 0.5, rangeSize = 4, satisfyingCount = 2),
          rangeElements = Set(nodeVal(cyberId), nodeVal(hardwareId), nodeVal(aId), nodeVal(bId)),
          satisfyingElements = Set(nodeVal(cyberId), nodeVal(hardwareId))
        )
        val response = QueryResponseBuilder.from(output, "q", Nil)
        assertTrue(response.sampleSize == response.rangeSize)
      }
    )

end QueryResponseBuilderSpec
