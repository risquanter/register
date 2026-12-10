# File inventory — PLAN-VQL-ENGINE-0-24-ADOPTION.md

The approval hook reads this file to decide whether a gated edit is
permitted. A gated edit is allowed only when the edited file appears on a
bullet line below, written as a full repo-relative path. Text that is not a
bullet line authorizes nothing.

Only the user writes this file, through `.claude/bin/approve-inventory`.

- build.sbt
- modules/common/src/main/scala/com/risquanter/register/common/FolSymbols.scala
- modules/common/src/main/scala/com/risquanter/register/common/ValuationBasis.scala
- modules/common/src/main/scala/com/risquanter/register/domain/data/iron/OpaqueTypes.scala
- modules/common/src/main/scala/com/risquanter/register/http/errors/QueryProblem.scala
- modules/common/src/main/scala/com/risquanter/register/http/errors/BindProblem.scala
- modules/common/src/main/scala/com/risquanter/register/http/requests/QueryRequest.scala
- modules/common/src/main/scala/com/risquanter/register/http/responses/QueryResponse.scala
- modules/server/src/main/scala/com/risquanter/register/foladapter/RiskTreeKnowledgeBase.scala
- modules/server/src/main/scala/com/risquanter/register/foladapter/QueryResponseBuilder.scala
- modules/server/src/main/scala/com/risquanter/register/services/QueryService.scala
- modules/server/src/main/scala/com/risquanter/register/services/QueryServiceLive.scala
- modules/server/src/main/scala/com/risquanter/register/services/cache/MitigationScopeResolver.scala
- modules/server/src/main/scala/com/risquanter/register/http/controllers/QueryController.scala
- modules/app/src/main/scala/app/views/QueryResultCard.scala
- modules/common/src/test/scala/com/risquanter/register/http/errors/ParseProblemSpec.scala
- modules/common/src/test/scala/com/risquanter/register/http/errors/BindProblemSpec.scala
- modules/common/src/test/scala/com/risquanter/register/http/errors/QueryProblemSpec.scala
- modules/common/src/test/scala/com/risquanter/register/http/requests/QueryRequestSpec.scala
- modules/common/src/test/scala/com/risquanter/register/domain/data/iron/OpaqueTypesSpec.scala
- modules/common/src/test/scala/com/risquanter/register/common/FolSymbolsSpec.scala
- modules/server/src/test/scala/com/risquanter/register/foladapter/BinderIntegrationSpec.scala
- modules/server/src/test/scala/com/risquanter/register/foladapter/QueryResponseBuilderSpec.scala
- modules/server/src/test/scala/com/risquanter/register/foladapter/RiskTreeKnowledgeBaseSpec.scala
- modules/server/src/test/scala/com/risquanter/register/domain/errors/QueryProblemFromQueryErrorSpec.scala
- modules/server/src/test/scala/com/risquanter/register/services/QueryServiceLiveSpec.scala
- modules/server/src/test/scala/com/risquanter/register/services/cache/MitigationScopeResolverSpec.scala
- modules/app/src/test/scala/app/state/AnalyzeQueryStateSpec.scala
- modules/app/package.json
- modules/app/package-lock.json
- project/plugins.sbt
- project/build.properties
- project/build.sbt
- project/project/DependencyHashes.scala
- dependency-hashes.txt
- project/dependency-hashes.txt
- containers/builders/Dockerfile.graalvm-builder
- containers/builders/Dockerfile.irmin-builder
- containers/dev/Dockerfile.bats-runner
- containers/prod/Dockerfile.frontend-prod
- containers/prod/Dockerfile.irmin-prod
- containers/prod/Dockerfile.register-prod
- docker-compose.yml
- docker-compose.server-it.yml
- tests/bats/run-suites.sh
- docs/dev/VERSION-UPGRADE-PROTOCOL.md
- docs/user/IMAGE-BUILD-REFERENCE.md
- docs/test/TESTING.md
- README.md
- docs/dev/decision-records/ADR-020-supply-chain-security.md
- docs/dev/decision-records/ADR-026-container-image-strategy.md
- docs/dev/decision-records/ADR-027-frontend-nginx-serving.md
- modules/common/src/test/scala/com/risquanter/register/domain/data/TargetingPredicateSpec.scala
- modules/server/src/test/scala/com/risquanter/register/domain/errors/FailureSpec.scala
