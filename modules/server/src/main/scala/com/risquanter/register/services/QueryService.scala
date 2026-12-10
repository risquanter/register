package com.risquanter.register.services

import zio.*

import com.risquanter.register.domain.data.iron.{TreeId, WorkspaceId, SeedEntityId, BranchRef, CommitHash, QueryText}
import com.risquanter.register.domain.errors.{ErrorLocation, Failure, FieldProblem, TrustZone, ValidationError}
import com.risquanter.register.http.errors.QueryProblem
import com.risquanter.register.http.responses.QueryResponse
import com.risquanter.register.auth.{Authority, Checked}

import vql.error.QueryError
import vql.logic.ParsedQuery

/** Service layer for vague quantifier query evaluation (ADR-028).
  *
  * Accepts a pre-parsed `ParsedQuery` (parsed at the HTTP boundary via
  * `QueryRequest.resolve()`) and evaluates it against a risk tree's
  * structural and simulation data using the `vql.typed` many-sorted pipeline.
  *
  * No parsing or raw-string validation happens here: a service method
  * receives values already validated (ADR-001).
  */
trait QueryService:

  /** Evaluate a vague quantifier query against a risk tree.
    *
    * Steps:
    * 1. Load tree + ensure all leaf simulations are cached
    * 2. Build `RiskTreeKnowledgeBase` → `TypeCatalog` + `RuntimeModel`
    * 3. Evaluate with `VagueSemantics.evaluateTyped` over every element
    * 4. Order the matched nodes by their figure
    * 5. Map `EvaluationOutput[Value]` → `QueryResponse`
    *
    * @param wsId   Workspace that owns the target risk tree
    * @param treeId  Target risk tree identifier
    * @param text    The query's text as the request sent it, which the answer echoes
    * @param parsed  Pre-parsed query (from `QueryRequest.resolve()`)
    * @param branch Target branch. The controller must have already verified
    *   `branch` belongs to `wsId` — see `ActiveBranch.resolve`; this method
    *   trusts it.
    * @param at The commit of `branch` to run against, or `None` for its head.
    *   A commit outside the branch's history is refused.
    * @return Query response with satisfaction result and the matched nodes,
    *   largest figure first
    */
  def evaluate(
    wsId: WorkspaceId, treeId: TreeId, text: QueryText.QueryText, parsed: ParsedQuery,
    seedEntityId: SeedEntityId.SeedEntityId, branch: BranchRef, at: Option[CommitHash]
  )(using Checked[Authority]): IO[Failure, QueryResponse]

object QueryService:

  /** The caller's refused query, located at the whole request.
    *
    * {{{
    * rejected(QueryProblem.Unparseable(Positioned(QueryPosition.Unknown(), ParseProblem.ToleranceOutOfRange())))
    * // Rejected at Client: (Whole, Query(Unparseable(Positioned(Unknown(), ToleranceOutOfRange()))))
    * }}}
    */
  def rejected(problem: QueryProblem): Failure =
    Failure.rejected(TrustZone.Client, NonEmptyChunk(ValidationError(ErrorLocation.Whole, FieldProblem.Query(problem))), Nil)

  /** The failure an engine error is: the caller's refused query, or a defect
    * when the error is a fault in how this service wired the knowledge base,
    * which no query reaches (ADR-033 §5). The defect names the engine case and
    * no caller text beyond a variable name. */
  def refused(err: QueryError): IO[Failure, Nothing] =
    QueryProblem.fromQueryError(err) match
      case Right(problem) => ZIO.fail(rejected(problem))
      case Left(reason)   =>
        ZIO.die(new IllegalStateException(s"The query engine reported a fault in this service's knowledge base: $reason"))

  def evaluate(
    wsId: WorkspaceId, treeId: TreeId, text: QueryText.QueryText, parsed: ParsedQuery,
    seedEntityId: SeedEntityId.SeedEntityId, branch: BranchRef, at: Option[CommitHash]
  )(using Checked[Authority]): ZIO[QueryService, Failure, QueryResponse] =
    ZIO.serviceWithZIO[QueryService](_.evaluate(wsId, treeId, text, parsed, seedEntityId, branch, at))
