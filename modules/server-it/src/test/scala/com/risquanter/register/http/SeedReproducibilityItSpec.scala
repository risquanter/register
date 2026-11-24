package com.risquanter.register.http

import zio.*
import zio.test.*
import sttp.client3.*
import sttp.client3.ziojson.*

import com.risquanter.register.auth.{Authority, Checked, TestChecked}
import com.risquanter.register.configs.IrminConfig
import com.risquanter.register.configs.TestConfigs
import com.risquanter.register.domain.data.{MitigationSelection, RiskTree, RiskLeaf, LECPoint, TrialId, Loss}
import com.risquanter.register.domain.data.iron.{WorkspaceId, SeedEntityId, NodeId, BranchRef, Revision}
import com.risquanter.register.domain.errors.Failure
import com.risquanter.register.http.HttpTestHarness.HarnessConfig
import com.risquanter.register.http.requests.{RiskTreeDefinitionRequest, RiskPortfolioDefinitionRequest, RiskLeafDefinitionRequest, DistributionShapeRequest, CurveValuationRequest, LECCurvesMultiRequest}
import com.risquanter.register.http.responses.{LECCurvesResponse, TreeStructureResponse, TreeSummaryResponse, WorkspaceBootstrapResponse}
import com.risquanter.register.http.support.{SttpClientFixture, DemoSpecSupport}
import com.risquanter.register.domain.data.LECNodeCurve.QuantileLevel
import com.risquanter.register.infra.irmin.IrminClientLive
import com.risquanter.register.repositories.{RiskTreeRepository, RiskTreeRepositoryIrmin}
import com.risquanter.register.services.{RiskTreeService, RiskTreeServiceLive}
import com.risquanter.register.services.cache.{CachedResultResolver, CachedResultResolverLive, ContentCacheRegistry, MitigationScopeResolverRegistry}
import com.risquanter.register.services.pipeline.InvalidationHandler
import com.risquanter.register.services.sse.SSEHub
import com.risquanter.register.telemetry.TelemetryLive
import com.risquanter.register.testcontainers.IrminCompose
import com.risquanter.register.testutil.TestHelpers.safeId

/** System-level reproducibility integration:
  *
  *   1. persist → "restart" → re-simulate → identical figures: the same Irmin
  *      store is read back through a completely fresh server stack (new repo,
  *      client, cache, resolver — the in-process equivalent of a restarted
  *      server container), and re-simulation reproduces every figure.
  *   2. The export → import round trip at system level: seed identities
  *      read from one server's API reproduce identical figures on a different
  *      server instance when the seedEntityId is pinned.
  *   3. Order-independence: the demo-simple and demo-enterprise trees produce
  *      identical figures regardless of creation order, asserted directly.
  */
object SeedReproducibilityItSpec extends ZIOSpecDefault:
  private given Checked[Authority] = TestChecked.value

  private val RootKey = "<root>"
  private val wsId: WorkspaceId = WorkspaceId(safeId("seed-repro-it-ws"))
  private val entity1: SeedEntityId.SeedEntityId = SeedEntityId.fromLong(1L).toOption.get

  // ── Part 1: restart-equivalent persistence (Irmin-backed service stack) ──

  private type Stack = RiskTreeService & CachedResultResolver & RiskTreeRepository

  /** A complete, independent service stack over the given Irmin instance —
    * building it twice models two server processes sharing one store.
    */
  private def freshStack(cfg: IrminConfig): ZLayer[Any, Throwable, Stack] =
    ZLayer.make[Stack](
      ZLayer.succeed(cfg),
      IrminClientLive.layer,
      RiskTreeRepositoryIrmin.layer,
      RiskTreeServiceLive.layer,
      TestConfigs.simulationLayer,
      CachedResultResolverLive.layer,
      ContentCacheRegistry.layer,
      MitigationScopeResolverRegistry.layer,
      InvalidationHandler.live,
      SSEHub.live,
      TestConfigs.telemetryLayer >>> TelemetryLive.configured
    )

  /** Every leaf's and the root's outcomes, keyed by leaf name / RootKey. */
  private def figures(resolver: CachedResultResolver)(tree: RiskTree, entity: SeedEntityId.SeedEntityId): IO[Failure, Map[String, Map[TrialId, Loss]]] =
    val leaves = tree.nodes.collect { case l: RiskLeaf => l }
    for
      leafFigs <- ZIO.foreach(leaves)(l =>
                    resolver.ensureCached(tree, l.id, entity, selection = MitigationSelection.Inherent, resolvedScopes = Map.empty)
                      .map(r => l.name.value -> r.outcomes))
      root     <- resolver.ensureCached(tree, tree.rootId, entity, selection = MitigationSelection.Inherent, resolvedScopes = Map.empty)
    yield leafFigs.toMap + (RootKey -> root.outcomes)

  private def leafDef(name: String, parent: String): RiskLeafDefinitionRequest =
    RiskLeafDefinitionRequest(
      name = name,
      parentName = Some(parent),
      probability = 0.25,
      distributionShape = DistributionShapeRequest.Lognormal(
        minLoss = 1000L, maxLoss = 50000L
      ),
      seedVarId = None
    )

  private def treeReq(treeName: String): RiskTreeDefinitionRequest =
    RiskTreeDefinitionRequest(
      name = treeName,
      portfolios = Seq(RiskPortfolioDefinitionRequest("Repro Root", None)),
      leaves = Seq(leafDef("Cyber Attack", "Repro Root"), leafDef("Fraud", "Repro Root")),
      newMitigations = Nil
    )

  // ── Parts 2 & 3: full HTTP servers (in-memory repo, production sim config) ──

  private val prodHarness = HarnessConfig(simulation = DemoSpecSupport.productionSimulationConfig)

  /** Run `f` against a freshly started HTTP server, then tear it down. */
  private def withServer[A](f: SttpClientFixture.Client => Task[A]): Task[A] =
    ZIO.scoped {
      ZLayer.makeSome[Scope, SttpClientFixture.Client](
        HttpTestHarness.inMemoryServer(prodHarness),
        SttpClientFixture.layer
      ).build.map(_.get[SttpClientFixture.Client]).flatMap(f)
    }

  private def bootstrap(client: SttpClientFixture.Client, req: RiskTreeDefinitionRequest, seedEntityId: Option[Long]): Task[WorkspaceBootstrapResponse] =
    val u = seedEntityId match
      case Some(e) => uri"${client.baseUrl}/workspaces?seedEntityId=$e"
      case None    => uri"${client.baseUrl}/workspaces"
    basicRequest.header("X-Branch", "main").post(u).body(req)
      .response(asJson[WorkspaceBootstrapResponse]).send(client.backend)
      .flatMap(r => ZIO.fromEither(r.body))

  private def addTree(client: SttpClientFixture.Client, key: String, req: RiskTreeDefinitionRequest): Task[TreeSummaryResponse] =
    basicRequest.header("X-Branch", "main").post(uri"${client.baseUrl}/w/$key/risk-trees").body(req)
      .response(asJson[TreeSummaryResponse]).send(client.backend)
      .flatMap(r => ZIO.fromEither(r.body))

  private def structure(client: SttpClientFixture.Client, key: String, treeId: String): Task[RiskTree] =
    basicRequest.header("X-Branch", "main").get(uri"${client.baseUrl}/w/$key/risk-trees/$treeId/structure")
      .response(asJson[TreeStructureResponse]).send(client.backend)
      .flatMap(r => ZIO.fromEither(r.body).map(_.tree))

  /** LEC curves + quantiles for the root and every leaf, keyed by node name —
    * node IDs are ULIDs and differ across servers, names are the stable key.
    */
  private def curvesByName(client: SttpClientFixture.Client, key: String, tree: RiskTree): Task[Map[String, (Vector[LECPoint], Map[QuantileLevel, Double])]] =
    val nodeIds: List[NodeId] = tree.rootId :: tree.nodes.collect { case l: RiskLeaf => l.id }.toList
    basicRequest.header("X-Branch", "main").post(uri"${client.baseUrl}/w/$key/risk-trees/${tree.id.value}/nodes/lec-multi")
      .body(
        CurveValuationRequest.create(MitigationSelection.Inherent, nodeIds)
          .flatMap(valuation => LECCurvesMultiRequest.create(List(valuation)))
          .toEither.toOption.get)
      .response(asJson[LECCurvesResponse]).send(client.backend)
      .flatMap(r => ZIO.fromEither(r.body))
      // The request states one valuation, so the answer holds one.
      .map(_.valuations.flatMap(_.curves.values).map(_.curve).map(c => (c.name.value: String) -> (c.curve, c.quantiles)).toMap)

  override def spec =
    suite("SeedReproducibilityItSpec")(

      test("figures survive a restart: persist to Irmin, reload through a fresh stack, re-simulate → identical") {
        for
          cfg <- ZIO.service[IrminConfig]
          persisted <- ZIO.scoped {
            freshStack(cfg).build.flatMap { env =>
              for
                tree <- env.get[RiskTreeService].create(wsId, treeReq("Restart Reload Tree"), BranchRef.Main)
                figs <- figures(env.get[CachedResultResolver])(tree, entity1)
              yield (tree.id, figs)
            }
          }
          (treeId, before) = persisted
          after <- ZIO.scoped {
            freshStack(cfg).build.flatMap { env =>
              for
                treeOpt <- env.get[RiskTreeRepository].getById(wsId, treeId, Revision.Head(BranchRef.Main)).map(_.map(_._1))
                tree    <- ZIO.fromOption(treeOpt).orElseFail(new RuntimeException(s"tree ${treeId.value} not found after reload"))
                figs    <- figures(env.get[CachedResultResolver])(tree, entity1)
              yield figs
            }
          }
        yield assertTrue(after == before, before(RootKey).nonEmpty)
      },

      test("export → import onto a fresh server with pinned seedEntityId reproduces identical figures (round trip, system level)") {
        val entityPin = 4242L
        val sourceReq = treeReq("Round Trip Tree")
        for
          exported <- withServer { client =>
            for
              boot   <- bootstrap(client, sourceReq, seedEntityId = Some(entityPin))
              key     = boot.workspaceKey.reveal
              tree   <- structure(client, key, boot.tree.id.value)
              seeds   = tree.nodes.collect { case l: RiskLeaf => (l.name.value: String) -> l.seedVarId.value }.toMap
              curves <- curvesByName(client, key, tree)
            yield (seeds, curves)
          }
          (seeds, sourceCurves) = exported
          importedCurves <- withServer { client =>
            val importReq = sourceReq.copy(
              leaves = sourceReq.leaves.map(l => l.copy(seedVarId = Some(seeds(l.name))))
            )
            for
              boot   <- bootstrap(client, importReq, seedEntityId = Some(entityPin))
              key     = boot.workspaceKey.reveal
              tree   <- structure(client, key, boot.tree.id.value)
              curves <- curvesByName(client, key, tree)
            yield curves
          }
        yield assertTrue(
          importedCurves == sourceCurves,
          sourceCurves.values.exists(_._1.nonEmpty)
        )
      },

      test("demo-simple and demo-enterprise trees yield identical figures in both creation orders") {
        def run(first: RiskTreeDefinitionRequest, second: RiskTreeDefinitionRequest): Task[Map[String, Map[String, (Vector[LECPoint], Map[QuantileLevel, Double])]]] =
          withServer { client =>
            for
              boot    <- bootstrap(client, first, seedEntityId = None)
              key      = boot.workspaceKey.reveal
              added   <- addTree(client, key, second)
              tree1   <- structure(client, key, boot.tree.id.value)
              tree2   <- structure(client, key, added.id.value)
              curves1 <- curvesByName(client, key, tree1)
              curves2 <- curvesByName(client, key, tree2)
            yield Map(first.name -> curves1, second.name -> curves2)
          }
        for
          simpleFirst     <- run(DemoSimpleScriptSpec.demoTreeRequest, DemoEnterpriseScriptSpec.demoTreeRequest)
          enterpriseFirst <- run(DemoEnterpriseScriptSpec.demoTreeRequest, DemoSimpleScriptSpec.demoTreeRequest)
        yield assertTrue(
          simpleFirst == enterpriseFirst,
          simpleFirst.values.forall(_.values.exists(_._1.nonEmpty))
        )
      }
    ).provideLayerShared(IrminCompose.irminConfigLayer) @@ TestAspect.sequential @@ TestAspect.withLiveClock
