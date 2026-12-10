package com.risquanter.register.http.responses

import zio.json.{DeriveJsonCodec, JsonCodec}
import com.risquanter.register.domain.data.iron.{NodeId, NonNegativeLong, QueryText}
import com.risquanter.register.domain.data.iron.given

/** One node the query matched, with the figure the matches are ordered by:
  * the node's mean inherent loss with each trial's loss capped at its P99.5. */
final case class QueryMatch(nodeId: NodeId, cappedMeanLoss: NonNegativeLong)

object QueryMatch:
  given JsonCodec[QueryMatch] = DeriveJsonCodec.gen

/** Result of evaluating a proportional screening query over a risk tree.
  *
  * A query such as "at least 2/3 of leaves have P95 above 5M" produces
  * a boolean verdict together with the actual proportion and the specific
  * nodes that matched, so the frontend can highlight them in the tree.
  *
  * @param satisfied       true when the actual proportion meets the quantifier threshold
  * @param proportion      fraction of in-scope nodes that satisfy the condition (0.0–1.0)
  * @param rangeSize       total number of nodes the quantifier ranges over
  * @param sampleSize      number of nodes actually evaluated (equals rangeSize for exact mode)
  * @param satisfyingCount how many of those nodes satisfy the scope condition
  * @param matches         the nodes that satisfied the condition, largest figure
  *                        first, equal figures by node id
  * @param queryEcho       the query's text as the request sent it
  */
final case class QueryResponse(
  satisfied: Boolean,
  proportion: Double,
  rangeSize: Int,
  sampleSize: Int,
  satisfyingCount: Int,
  matches: List[QueryMatch],
  queryEcho: QueryText.QueryText
)

object QueryResponse:
  given JsonCodec[QueryResponse] = DeriveJsonCodec.gen
