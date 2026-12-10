package com.risquanter.register.http.controllers

import zio.*
import zio.telemetry.opentelemetry.tracing.Tracing
import sttp.tapir.server.ServerEndpoint

import com.risquanter.register.auth.{AuthorizationService, Checked, Permission, ResourceRef, ResourceType, UserContextExtractor}
import com.risquanter.register.http.endpoints.WorkspaceQueryEndpoints
import com.risquanter.register.http.requests.QueryRequest
import com.risquanter.register.services.QueryService
import com.risquanter.register.services.workspace.WorkspaceStore
import com.risquanter.register.http.errors.TreeScope

/** Query controller — wires `QueryRequest.resolve()` to `QueryService.evaluate()`.
  *
  * The controller inspects no query content (ADR-001). It calls `resolve()` at
  * the HTTP boundary, turns its refusal into a failure through
  * `QueryService.rejected`, and forwards the typed `ParsedQuery` to the service.
  *
  * Authorization layers:
  *  - Layer 0: [[WorkspaceStore.resolveTreeWorkspace]] validates the workspace key
  *    and asserts the tree belongs to that workspace.
  *  - Layer 1: [[UserContextExtractor.extract]] fails closed when `requirePresent`
  *    is injected via `register.auth.mode=identity`. The `UserId` is bound as
  *    `userId` because it is immediately consumed by the Layer 2 check.
  *  - Layer 2: `authzService.check(userId, Permission.AnalyzeRun, ResourceRef(RiskTree, treeId))`
  *    call is present in this controller, but the SpiceDB backend is not yet
  *    deployed. Currently resolved by [[AuthorizationServiceNoOp]], which
  *    always permits; full enforcement activates once SpiceDB is provisioned.
  *    The application reads authorization state and never writes it (ADR-024).
  */
class QueryController private (
  queryService: QueryService,
  workspaceStore: WorkspaceStore,
  authzService: AuthorizationService,
  userCtx: UserContextExtractor,
  tracing: Tracing
) extends BaseController
  with WorkspaceQueryEndpoints:

  // `wireEither` reads the active span to name the trace a failure ran under.
  private given Tracing = tracing

  val queryTree: ServerEndpoint[Any, Task] = queryWorkspaceTreeEndpoint.serverLogic {
    case (maybeUserId, key, treeId, req, activeBranch, at) =>
      (for
        userId <- userCtx.requireAuthenticated(maybeUserId)
        given Checked[Permission] <- authzService.check(userId, Permission.AnalyzeRun, ResourceRef(ResourceType.RiskTree, treeId.toSafeId))
        ws     <- workspaceStore.resolveTreeWorkspace(key, treeId)
        branch <- ActiveBranch.resolve(ws.id, activeBranch)
        parsed <- ZIO.fromEither(QueryRequest.resolve(req)).mapError(QueryService.rejected)
        result <- queryService.evaluate(ws.id, treeId, req.query, parsed, ws.seedEntityId, branch, at)
      yield result).wireEither(TreeScope.InTree(treeId))
  }

  override val routes: List[ServerEndpoint[Any, Task]] = List(queryTree)

object QueryController:
  val makeZIO: ZIO[QueryService & WorkspaceStore & AuthorizationService & UserContextExtractor & Tracing, Nothing, QueryController] =
    for
      queryService <- ZIO.service[QueryService]
      workspaceStore <- ZIO.service[WorkspaceStore]
      authzService <- ZIO.service[AuthorizationService]
      userCtx <- ZIO.service[UserContextExtractor]
      tracing <- ZIO.service[Tracing]
    yield QueryController(queryService, workspaceStore, authzService, userCtx, tracing)
