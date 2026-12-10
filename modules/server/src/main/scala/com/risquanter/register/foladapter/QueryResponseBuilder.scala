package com.risquanter.register.foladapter

import com.risquanter.register.domain.data.LECNodeCurve.QuantileLevel
import com.risquanter.register.domain.data.iron.{NodeId, QueryText}
import com.risquanter.register.foladapter.RiskTreeKnowledgeBase.given
import com.risquanter.register.http.responses.{QueryMatch, QueryResponse}
import com.risquanter.register.simulation.{LECGenerator, LossDistribution}

import vql.result.EvaluationOutput
import vql.typed.{Value, extract}

/** Constructs [[QueryResponse]] from typed vql-engine evaluation results.
  *
  * This lives in `server` (not `common`) because it depends on
  * `EvaluationOutput[Value]` from the vql-engine library, which is a
  * server-only dependency. `QueryResponse` itself remains a pure data
  * carrier in `common` for frontend consumption.
  */
object QueryResponseBuilder:

  /** The quantile a match's figure caps each trial's loss at: the one the
    * chart trims a curve's tail at, so the figure is the area of the part of
    * the curve the chart draws. */
  private val FigureCap: QuantileLevel = QuantileLevel.P995

  /** The matched nodes, in the engine's order.
    *
    * Satisfying elements arrive as a `Vector[Value]` in the domain's order:
    * sort-tagged runtime values from the typed pipeline. Node-sorted values are projected to `NodeId` via
    * `extract[NodeId]`; non-node values (Loss, Probability) are filtered out
    * since they do not represent tree nodes.
    */
  def matchedNodeIds(output: EvaluationOutput[Value]): List[NodeId] =
    output.satisfyingElements.toList
      .filter(_.sort == RiskTreeKnowledgeBase.NodeSort)
      .flatMap(_.extract[NodeId].toOption)

  /** `matched` with each node's figure, largest first, equal figures by node id.
    * A node `inherent` does not hold is left out.
    *
    * {{{
    * // figures: fraud 900000, cyber 400000, outage 400000; cyber's id sorts first
    * ranked(List(outage, cyber, fraud), inherent)
    * // List(QueryMatch(fraud, 900000), QueryMatch(cyber, 400000), QueryMatch(outage, 400000))
    * }}}
    */
  def ranked(matched: List[NodeId], inherent: Map[NodeId, LossDistribution]): List[QueryMatch] =
    matched
      .flatMap(id => inherent.get(id).map(result => QueryMatch(id, LECGenerator.cappedMeanLoss(result, FigureCap))))
      .sortBy(m => (-(m.cappedMeanLoss: Long), m.nodeId))

  /** Builds a response from vql-engine typed evaluation output.
    *
    * @param output    Evaluation output containing result, range, and satisfying elements
    * @param queryEcho The query's text as the request sent it
    * @param matches   The matched nodes with their figures, in the answer's order
    */
  def from(output: EvaluationOutput[Value], queryEcho: QueryText.QueryText, matches: List[QueryMatch]): QueryResponse =
    QueryResponse(
      satisfied       = output.satisfied,
      proportion      = output.proportion,
      rangeSize       = output.rangeElements.size,
      sampleSize      = output.rangeElements.size,
      satisfyingCount = output.satisfyingElements.size,
      matches         = matches,
      queryEcho       = queryEcho
    )
