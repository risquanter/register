package com.risquanter.register.services

import zio.*
import zio.test.*

import com.risquanter.register.http.requests.{RiskTreeDefinitionRequest, RiskPortfolioDefinitionRequest, RiskLeafDefinitionRequest, DistributionShapeRequest, RiskTreeUpdateRequest, RiskPortfolioUpdateRequest, RiskLeafUpdateRequest}
import io.github.iltotore.iron.autoRefine
import com.risquanter.register.domain.data.{MitigationSelection, RiskTree, RiskLeaf, RiskPortfolio}
import com.risquanter.register.domain.data.iron.{WorkspaceId, SeedEntityId, BranchRef}
import com.risquanter.register.domain.errors.Failure
import com.risquanter.register.repositories.RiskTreeRepositoryInMemory
import com.risquanter.register.services.cache.{CachedResultResolver, MitigationScopeResolverRegistry}
import com.risquanter.register.telemetry.TelemetryLive
import com.risquanter.register.testutil.TestHelpers.safeId
import com.risquanter.register.auth.{Authority, Checked, TestChecked}

/** Pins an aggregate against its leaves' current parameters when one update
  * both moves a leaf and changes it.
  *
  * A move and a parameter change are independent facts about the same node, so
  * a single request carrying both is where a stale leaf result is most likely
  * to reach an aggregate: code that treats them as alternatives keeps one and
  * loses the other. Under content addressing the edited leaf hashes to a new
  * key and misses the cache, so the root must equal the analytic value for the
  * new parameters.
  *
  * Every leaf has a minimum loss of at least 1000, so any occurrence produces a
  * loss of at least 1 and the root's exceedance probability at 1 is
  * P = 1 − ∏(1 − pᵢ). The spec drives the whole service path — create, read the
  * curve, one update carrying both changes, read again — and checks the
  * measured root figure both against that value and against the figure a stale
  * leaf would produce.
  */
object AggregateFreshnessAfterLeafMoveSpec extends ZIOSpecDefault {
  private given Checked[Authority] = TestChecked.value

  private type Env = RiskTreeService & CachedResultResolver

  private val wsId: WorkspaceId = WorkspaceId(safeId("aggregate-freshness-ws"))
  private val entity1: SeedEntityId.SeedEntityId = SeedEntityId.fromLong(1L).toOption.get

  private def service[A](f: RiskTreeService => IO[Failure, A]): ZIO[Env, Failure, A] =
    ZIO.serviceWithZIO[RiskTreeService](f)

  private def shape(minLoss: Long = 1000L, maxLoss: Long = 50000L): DistributionShapeRequest =
    DistributionShapeRequest.Lognormal(minLoss = minLoss, maxLoss = maxLoss)

  private def leafDef(name: String, parent: String, probability: Double): RiskLeafDefinitionRequest =
    RiskLeafDefinitionRequest(
      name = name,
      parentName = Some(parent),
      probability = probability,
      distributionShape = shape(),
      seedVarId = None
    )

  /** Root
    *   ├─ Sub
    *   │   ├─ Cyber  (p = 0.25)  ← will be reparented to Root AND p → 0.6
    *   │   └─ Hw     (p = 0.25)
    *   └─ Fraud      (p = 0.25)
    */
  private val createReq = RiskTreeDefinitionRequest(
    name = "Freshness Tree",
    portfolios = Seq(
      RiskPortfolioDefinitionRequest("Root", None),
      RiskPortfolioDefinitionRequest("Sub", Some("Root"))
    ),
    leaves = Seq(
      leafDef("Cyber", "Sub", 0.25),
      leafDef("Hw", "Sub", 0.25),
      leafDef("Fraud", "Root", 0.25)
    ),
    newMitigations = Nil
  )

  private def leafIdByName(tree: RiskTree, name: String): String =
    tree.nodes.collectFirst { case l: RiskLeaf if l.name.value == name => l.id.value }.get

  private def portfolioUpd(tree: RiskTree, name: String, parent: Option[String]): RiskPortfolioUpdateRequest =
    val id = tree.nodes.collectFirst { case p: RiskPortfolio if p.name.value == name => p.id.value }.get
    RiskPortfolioUpdateRequest(id = id, name = name, parentName = parent)

  private def leafUpd(id: String, name: String, parent: String, probability: Double): RiskLeafUpdateRequest =
    RiskLeafUpdateRequest(
      id = id,
      name = name,
      parentName = Some(parent),
      probability = probability,
      distributionShape = shape(),
      seedVarId = None
    )

  override def spec: Spec[TestEnvironment & Scope, Any] =
    suite("aggregate freshness after a leaf is moved and edited in one update")(

      test("a leaf moved and re-parameterised in one update yields the analytic root exceedance for its new parameters") {
        // All leaves have minLoss ≥ 1000, so any occurrence produces loss ≥ 1:
        // P(root loss ≥ 1) = 1 − ∏(1 − pᵢ)
        val staleAnalytic   = 1.0 - math.pow(1.0 - 0.25, 3)                  // 0.578…, the figure a stale leaf gives
        val correctAnalytic = 1.0 - (1.0 - 0.6) * (1.0 - 0.25) * (1.0 - 0.25) // 0.775

        for
          created <- service(_.create(wsId, createReq, BranchRef.Main))
          resolver <- ZIO.service[CachedResultResolver]

          // Simulate the whole tree before the edit, so every cache path is warm
          // when the update arrives
          before <- resolver.ensureCached(created, created.rootId, entity1, selection = MitigationSelection.Inherent, resolvedScopes = Map.empty)

          // ONE update: Cyber moves Sub → Root AND its probability 0.25 → 0.6
          updated <- service(_.update(wsId, created.id, RiskTreeUpdateRequest(
            name = "Freshness Tree",
            portfolios = Seq(
              portfolioUpd(created, "Root", None),
              portfolioUpd(created, "Sub", Some("Root"))
            ),
            leaves = Seq(
              leafUpd(leafIdByName(created, "Cyber"), "Cyber", "Root", probability = 0.6),
              leafUpd(leafIdByName(created, "Hw"), "Hw", "Sub", probability = 0.25),
              leafUpd(leafIdByName(created, "Fraud"), "Fraud", "Root", probability = 0.25)
            ),
            newPortfolios = Seq.empty,
            newLeaves = Seq.empty,
            mitigations = Nil,
            newMitigations = Nil
          ), BranchRef.Main))

          after   <- resolver.ensureCached(updated, updated.rootId, entity1, selection = MitigationSelection.Inherent, resolvedScopes = Map.empty)
          measured = after.probOfExceedance(1L)
        yield assertTrue(
          // 10K trials ⇒ MC σ ≈ 0.004; ±0.02 pins the correct value…
          math.abs(measured - correctAnalytic) < 0.02,
          // …and is more than 10σ away from the figure a stale leaf gives (≈ 0.578)
          math.abs(measured - staleAnalytic) > 0.1,
          before.probOfExceedance(1L) > 0.0
        )
      }
    ).provide(
      RiskTreeServiceLive.layer,
      RiskTreeRepositoryInMemory.layer,
      com.risquanter.register.configs.TestConfigs.simulationLayer,
      com.risquanter.register.services.cache.CachedResultResolverLive.layer,
      com.risquanter.register.services.cache.ContentCacheRegistry.layer,
      MitigationScopeResolverRegistry.layer,
      com.risquanter.register.services.pipeline.InvalidationHandler.live,
      com.risquanter.register.services.sse.SSEHub.live,
      com.risquanter.register.configs.TestConfigs.telemetryLayer >>> TelemetryLive.configured
    ) @@ TestAspect.sequential @@ TestAspect.withLiveClock
}
