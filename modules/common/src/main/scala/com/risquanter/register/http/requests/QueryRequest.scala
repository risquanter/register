package com.risquanter.register.http.requests

import zio.json.{DeriveJsonCodec, JsonCodec}
import zio.prelude.NonEmptyList
import lexer.VariableText
import vql.parser.VagueQueryParser
import vql.logic.ParsedQuery

import com.risquanter.register.domain.data.iron.{QueryText, QueryVariable}
import com.risquanter.register.http.errors.{Positioned, QueryPosition, QueryProblem}

/** Request body for vague-quantifier query evaluation.
  *
  * Contains the query text in the FOL vague-quantifier syntax. Its length is
  * bounded by the decoder, so a text over the bound is refused before a handler
  * runs. Parsing happens at the boundary via `resolve()`.
  *
  * @param query FOL query text, e.g. `Q[>=]^{2/3} x (leaf(x), gt_loss(p95(x, "inherent"), 5000000))`
  */
final case class QueryRequest(query: QueryText.QueryText)

object QueryRequest:
  given JsonCodec[QueryRequest] = DeriveJsonCodec.gen

  /** The query text parsed once, where the request enters (ADR-001).
    *
    * Parses the text with the engine's `VagueQueryParser.parse` and refuses a
    * query the service cannot answer: text the parser refused, and a query
    * naming answer variables, because the service evaluates yes-or-no queries
    * only. The controller turns the refusal into a failure.
    *
    * The parser returns only refusals of the text, each typed to what its
    * lexer emits, and it accepts a variable only under `QueryVariable`'s rule,
    * so a refusal that does not translate and a variable that does not refine
    * are defects and throw.
    *
    * {{{
    * resolve(request)   // request.query is "Q[>=]^{1/2} x (leaf(x), leaf(x)) (y)"
    * // Left(AnswerVariablesNotSupported(NonEmptyList(Positioned(Unknown(), y))))
    * }}}
    */
  def resolve(req: QueryRequest): Either[QueryProblem, ParsedQuery] =
    VagueQueryParser.parse(req.query.value) match
      case Left(err) =>
        Left(QueryProblem.fromQueryError(err).fold(
          reason => throw new IllegalStateException(s"The query parser returned an error that refuses no text: $reason"),
          identity))
      case Right(parsed) =>
        parsed.answerVars match
          case Nil          => Right(parsed)
          case head :: tail =>
            Left(QueryProblem.AnswerVariablesNotSupported(
              NonEmptyList(head, tail*).map(name => Positioned(QueryPosition.Unknown(), answerVariable(name)))))

  /** A name the parser accepted as a variable, as the variable it is. */
  private def answerVariable(name: VariableText): QueryVariable.QueryVariable =
    QueryVariable.fromString(name.value).fold(
      reason => throw new IllegalStateException(s"The query parser accepted a variable outside QueryVariable's rule: $reason"),
      identity)
