package app.views

import com.raquo.laminar.api.L.*

import app.components.FailureNotice
import app.state.LoadState
import com.risquanter.register.domain.data.RiskNode
import com.risquanter.register.domain.data.iron.NodeId
import com.risquanter.register.http.responses.QueryResponse

/** Result card for vague quantifier query evaluation (ADR-028).
  *
  * Shows satisfied badge, proportion bar, count, matching nodes, query echo.
  * States: Idle, Loading, Loaded, and Failed, which renders the failure in the
  * card where the query was run.
  *
  * Accepts a node-lookup signal for resolving node names in the
  * matching-nodes list.
  *
  * Pure derived view — owns no state (ADR-019 Pattern 4).
  */
object QueryResultCard:

  /** The card's prompt while no query has run, and its text while one runs. */
  private val IdlePrompt: String  = "Enter a query and press Run to evaluate."
  private val Evaluating: String  = "Evaluating query…"

  /** The verdict badge's two texts. */
  private val Satisfied: String    = "SATISFIED"
  private val NotSatisfied: String = "NOT SATISFIED"

  /** A proportion of 1 is 100 percent. */
  private val PercentPerWhole: Double = 100.0

  private val MatchesLabel: String = "Matching nodes:"
  private val NoMatches: String    = "No matching nodes."

  def apply(
    resultSignal: Signal[LoadState[QueryResponse]],
    nodeLookup: Signal[Map[NodeId, RiskNode]] = Signal.fromValue(Map.empty)
  ): HtmlElement =
    div(
      cls := "query-result-card",
      child <-- resultSignal.combineWith(nodeLookup).map {
        // The idle rendering is the card's prompt to run a query.
        case (LoadState.Idle, _)        => renderIdle
        case (LoadState.Loading, _)     => renderLoading
        // A refusal of the query text is shown under the input instead and
        // leaves the result idle, so this is every other failure of the run.
        case (LoadState.Failed(f), _)   => FailureNotice(f, None)
        case (LoadState.Loaded(r), lookup) => renderResult(r, lookup)
      }
    )

  // ── State renderers ───────────────────────────────────────────

  private def renderIdle: HtmlElement =
    div(
      cls := "query-result-idle",
      p(IdlePrompt)
    )

  private def renderLoading: HtmlElement =
    div(
      cls := "query-result-loading",
      p(Evaluating)
    )

  private def renderResult(r: QueryResponse, nodeLookup: Map[NodeId, RiskNode]): HtmlElement =
    val (satisfiedCls, satisfiedText) = r.satisfied match
      case true  => ("badge-satisfied", Satisfied)
      case false => ("badge-not-satisfied", NotSatisfied)
    val pct = (r.proportion * PercentPerWhole).round.toInt

    div(
      cls := "query-result-loaded",
      // Verdict badge
      div(
        cls := "query-result-verdict",
        span(cls := s"query-badge $satisfiedCls", satisfiedText),
        span(cls := "query-echo", r.queryEcho.value)
      ),
      // Proportion bar
      div(
        cls := "query-result-proportion",
        div(
          cls := "proportion-bar-track",
          div(
            cls := "proportion-bar-fill",
            width := s"$pct%"
          )
        ),
        span(cls := "proportion-label", s"$pct% (${r.satisfyingCount} of ${r.rangeSize})")
      ),
      // Matching nodes, in the answer's order — resolved to "Name (id: ULID)"
      // when possible
      r.matches match
        case Nil =>
          div(cls := "query-result-matches", span(cls := "matches-label", NoMatches))
        case matches =>
          div(
            cls := "query-result-matches",
            span(cls := "matches-label", MatchesLabel),
            ul(
              cls := "matches-list",
              matches.map { matched =>
                val nid   = matched.nodeId
                val label = nodeLookup.get(nid) match
                  case Some(node) => s"${node.name} (id: ${nid.value})"
                  case None       => nid.value
                li(label)
              }
            )
          )
    )
