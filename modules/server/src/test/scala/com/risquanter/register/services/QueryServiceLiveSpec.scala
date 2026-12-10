package com.risquanter.register.services

import zio.*
import zio.test.*
import io.github.iltotore.iron.autoRefine
import zio.prelude.NonEmptyList

import com.risquanter.register.auth.{Authority, Checked, TestChecked}
import com.risquanter.register.common.FolSymbols.QuerySort
import com.risquanter.register.configs.TestConfigs
import com.risquanter.register.domain.data.{
  RiskLeaf, RiskPortfolio, RiskNode, RiskTree,
  Mitigation, MitigationTarget, MitigationPrecedence, TargetingPredicate,
  ResultTransformSpec, MitigationSelection
}
import com.risquanter.register.simulation.LossDistribution
import com.risquanter.register.testutil.RiskResultTestSupport.leafOf
import com.risquanter.register.domain.data.iron.{
  BranchRef, CommitHash, NodeId, MitigationId, QueryLiteral, QueryText, Revision, SafeName, SeedEntityId, SeedVarId, TreeId, WorkspaceId
}

import com.risquanter.register.domain.errors.{
  ErrorLocation, ErrorSubject, Failure, FieldProblem, TrustZone, ValidationError
}
import com.risquanter.register.http.errors.{BindProblem, Positioned, QueryPosition, QueryProblem}
import com.risquanter.register.foladapter.RiskTreeKnowledgeBase
import com.risquanter.register.repositories.RiskTreeRepository
import com.risquanter.register.services.cache.{CachedResultResolver, CachedResultResolverLive, ContentCacheRegistry, MitigationScopeResolverRegistry}
import com.risquanter.register.telemetry.TelemetryLive
import com.risquanter.register.testutil.TestHelpers
import com.risquanter.register.testutil.ConfigTestLoader.withCfg

import vql.error.QueryError
import vql.logic.ParsedQuery
import vql.parser.VagueQueryParser
import vql.result.EvaluationOutput
import vql.sampling.{EvaluationMode, HDRConfig}
import vql.semantics.VagueSemantics
import vql.typed.{FolModel, QueryBinder, Value}

/** Tests for [[QueryServiceLive]] — specifically [[MitigationSelectionScan]],
  * the part that decides which mitigation valuations a bound query references so
  * the service precomputes exactly those result maps — plus the parse → bind →
  * evaluate integration through [[RiskTreeKnowledgeBase]] that the service's
  * `evaluate` drives, `evaluate`'s handling of a failure computing a
  * referenced selection, the version it reads, and the order of its matches.
  * The full ZIO/HTTP round trip is covered in the serverIt `QueryEndpointSpec`.
  */
object QueryServiceLiveSpec extends ZIOSpecDefault with TestHelpers:

  // ── Fixture tree: root → { a, b } (two independent leaves) ───────────

  private val rootId = nodeId("qsl-root")
  private val aId    = nodeId("qsl-a")
  private val bId    = nodeId("qsl-b")

  private val rootP = unsafeGet(RiskPortfolio.create(subject = ErrorSubject.Request,
    id = rootId.value, name = "Root", childIds = Vector(aId, bId), parentId = None), "portfolio")
  private val aLeaf = unsafeGet(RiskLeaf.create(subject = ErrorSubject.Request,
    id = aId.value, name = "Alpha", probability = 0.2,
    shape = lognormalShape(100L, 100000L), parentId = Some(rootId), seedVarId = 1L), "leaf")
  private val bLeaf = unsafeGet(RiskLeaf.create(subject = ErrorSubject.Request,
    id = bId.value, name = "Beta", probability = 0.2,
    shape = lognormalShape(100L, 100000L), parentId = Some(rootId), seedVarId = 2L), "leaf")

  private val allNodes: Map[NodeId, RiskNode] = Map(rootId -> rootP, aId -> aLeaf, bId -> bLeaf)

  private val mAlphaId = mitigationId("m-alpha")
  private val mAlpha = Mitigation.create(
    mAlphaId,
    SafeName.fromString("Alpha Mitigation").toOption.get,
    MitigationTarget.Predicate(TargetingPredicate.create("leaf(x)", ErrorSubject.Request).toEither.toOption.get),
    resultStage(ResultTransformSpec.CapLosses(1000L)),
    MitigationPrecedence.default
  ).toEither.toOption.get

  private val tree = RiskTree.fromNodesUnsafe(
    id     = treeId("qsl-tree"),
    name   = SafeName.fromString("QSL Tree").toOption.get,
    nodes  = allNodes.values.toSeq,
    rootId = rootId,
    seedVarHighWater = Some(SeedVarId.fromLong(1000L).toOption.get),
    mitigations = List(mAlpha)
  )

  // ── Per-selection results ────────────────────────────────────────────
  //
  // Inherent: both leaves have a flat 100 loss → p95 = 100 for both.
  // Residual: Alpha (the mitigated leaf) is knocked down to 10; Beta unchanged.
  // So with threshold 50: inherent → {a, b} exceed; residual → only {b}.

  private def flat(id: NodeId, v: Long): LossDistribution =
    withCfg(5)(leafOf(id, Map(0 -> v, 1 -> v, 2 -> v, 3 -> v, 4 -> v), None))

  private val inherentResults = Map(aId -> flat(aId, 100L), bId -> flat(bId, 100L))
  private val residualResults  = Map(aId -> flat(aId, 10L),  bId -> flat(bId, 100L))

  private val resolvedScopes: Map[MitigationId, Set[NodeId]] = Map(mAlphaId -> Set(aId))

  private val kb = RiskTreeKnowledgeBase(
    RiskTreeKnowledgeBase.schemaFor(tree),
    Map(
      MitigationSelection.Inherent -> inherentResults,
      MitigationSelection.Residual -> residualResults
    ),
    resolvedScopes
  )

  // ── Helpers ────────────────────────────────────────────────────────

  /** Bind a query against `kb`'s catalog and scan for referenced selections. */
  private def referenced(text: String): Set[MitigationSelection] =
    val parsed = VagueQueryParser.parse(text).toOption.get
    val bound  = QueryBinder.bind(parsed, kb.catalog).toOption.get
    MitigationSelectionScan.referenced(bound, tree)

  /** Parse → build FolModel → evaluate; return the satisfying node ids. */
  private def satisfyingNodeIds(text: String): Set[NodeId] =
    val parsed = VagueQueryParser.parse(text).toOption.get
    val out = (for
      fm <- FolModel(kb.catalog, kb.model)
      o  <- evaluateExact(parsed, fm)
    yield o).toOption.get
    out.satisfyingElements.flatMap(v => v.raw match { case id: NodeId => Some(id); case _ => None }).toSet

  /** Evaluates every element of the range, with no answer variables, as the service does. */
  private def evaluateExact(parsed: ParsedQuery, fm: FolModel): Either[QueryError, EvaluationOutput[Value]] =
    VagueSemantics.evaluateTyped(
      query = parsed,
      folModel = fm,
      answerTuple = Map.empty,
      mode = EvaluationMode.Exact,
      hdrConfig = HDRConfig.default
    )

  /** A query's text, and the query the parser reads from it. */
  private def query(source: String): (QueryText.QueryText, ParsedQuery) =
    (QueryText.fromString(source).toOption.get, VagueQueryParser.parse(source).toOption.get)

  // ── Spec ───────────────────────────────────────────────────────────

  def spec = suite("QueryServiceLiveSpec")(
    scanSuite,
    evaluationSuite,
    serviceSuite
  )

  private val everyMitigation: Set[MitigationSelection] =
    Set(MitigationSelection.single(mAlphaId))

  private val scanSuite = suite("MitigationSelectionScan.referenced")(
    test("the inherent constant references the Inherent valuation") {
      assertTrue(referenced("""Q[>=]^{1/1} x (leaf(x), gt_loss(p95(x, "inherent"), 50))""") == Set(MitigationSelection.Inherent))
    },
    test("the residual constant references the Residual valuation") {
      assertTrue(referenced("""Q[>=]^{1/1} x (leaf(x), gt_loss(p95(x, "residual"), 50))""") == Set(MitigationSelection.Residual))
    },
    test("a bound mitigation variable fans out to one Selected per tree mitigation (OD-4=A)") {
      // p95(x, m) with m bound by `exists m` reads the single-mitigation Selected
      // valuation of every mitigation in the tree.
      assertTrue(
        referenced("""Q[>=]^{1/1} x (leaf(x), exists m . (mitigate(x, m) /\ gt_loss(p95(x, m), 50)))""") == everyMitigation
      )
    },
    test("a query with no value function references no selection") {
      assertTrue(referenced("""Q[>=]^{1/1} x (leaf(x), mitigated(x))""") == Set.empty[MitigationSelection])
    },
    test("distinct constants in one query are both referenced") {
      assertTrue(
        referenced("""Q[>=]^{1/1} x (leaf(x), gt_loss(p95(x, "inherent"), 50) /\ gt_loss(p95(x, "residual"), 50))""")
          == Set(MitigationSelection.Inherent, MitigationSelection.Residual)
      )
    }
  )

  private val evaluationSuite = suite("parse → bind → evaluate through the KB")(
    test("mitigated(x) returns exactly the resolved-scope node set") {
      assertTrue(satisfyingNodeIds("""Q[>=]^{1/1} x (leaf(x), mitigated(x))""") == Set(aId))
    },
    test("unmitigated(x) returns the complement over the leaves") {
      assertTrue(satisfyingNodeIds("""Q[>=]^{1/1} x (leaf(x), unmitigated(x))""") == Set(bId))
    },
    test("p95(x, inherent) < t sees both leaves above threshold; residual reflects the applied mitigation") {
      // Inherent: both a,b have p95 = 100 > 50 → {a, b}.
      // Residual: a is knocked to p95 = 10 (not > 50), b stays 100 → {b} only.
      val inherentHits = satisfyingNodeIds("""Q[>=]^{1/1} x (leaf(x), gt_loss(p95(x, "inherent"), 50))""")
      val residualHits = satisfyingNodeIds("""Q[>=]^{1/1} x (leaf(x), gt_loss(p95(x, "residual"), 50))""")
      assertTrue(
        inherentHits == Set(aId, bId),
        residualHits == Set(bId)
      )
    },
    test("lec at a threshold of zero counts every trial, and above zero only the trials with a loss at or above it") {
      // Alpha loses 100 in one trial of five and nothing in the other four.
      val sparseKb = RiskTreeKnowledgeBase(
        RiskTreeKnowledgeBase.schemaFor(tree),
        Map(MitigationSelection.Inherent -> Map(
          aId -> withCfg(5)(leafOf(aId, Map(0 -> 100L), None)),
          bId -> flat(bId, 100L)
        )),
        resolvedScopes
      )
      def hits(text: String): Set[NodeId] =
        (for
          fm  <- FolModel(sparseKb.catalog, sparseKb.model)
          out <- evaluateExact(VagueQueryParser.parse(text).toOption.get, fm)
        yield out.satisfyingElements.flatMap(v => v.raw match { case id: NodeId => Some(id); case _ => None }).toSet)
          .toOption.get
      assertTrue(
        hits("""Q[>=]^{1/1} x (leaf(x), gt_prob(lec(x, 0, "inherent"), 0.99))""") == Set(aId, bId),
        hits("""Q[>=]^{1/1} x (leaf(x), gt_prob(lec(x, 1, "inherent"), 0.5))""") == Set(bId)
      )
    }
  )

  // ── evaluate, against a resolver that fails ────────────────────────

  private val entity: SeedEntityId.SeedEntityId = SeedEntityId.fromLong(1L).toOption.get
  private val readCommit: CommitHash           = CommitHash.fromString("a" * 40).toOption.get

  /** What the resolver fails with: a broken index guarantee, a fault of this service. */
  private val resolverFailure: Failure = Failure.rejected(TrustZone.Service, NonEmptyChunk(ValidationError(
    ErrorLocation.Whole, FieldProblem.LeafUnreachable)), Nil)

  /** A repository holding `tree` alone; `evaluate` only reads it. */
  private val oneTreeRepo: RiskTreeRepository = repoHolding(tree)

  /** A repository holding `held` alone. */
  private def repoHolding(held: RiskTree): RiskTreeRepository = new RiskTreeRepository:
    private def unused = ZIO.die(new NotImplementedError("unused by evaluate"))
    def create(wsId: WorkspaceId, t: RiskTree, branch: BranchRef): IO[Failure,RiskTree] = unused
    def update(wsId: WorkspaceId, id: TreeId, op: RiskTree => RiskTree, branch: BranchRef): IO[Failure,RiskTree] = unused
    def delete(wsId: WorkspaceId, id: TreeId, branch: BranchRef): IO[Failure,RiskTree] = unused
    def revert(wsId: WorkspaceId, id: TreeId, toCommit: CommitHash, branch: BranchRef): IO[Failure,RiskTree] = unused
    def getById(wsId: WorkspaceId, id: TreeId, rev: Revision): IO[Failure,Option[(RiskTree, CommitHash)]] =
      ZIO.succeed(Some((held, readCommit)))
    def getAllForWorkspace(wsId: WorkspaceId, rev: Revision): IO[Failure,List[RiskTree]] = unused

  private val earlierCommit: CommitHash = CommitHash.fromString("b" * 40).toOption.get

  /** The tree as it stood at `earlierCommit`: the root over Alpha alone. */
  private val earlierTree = RiskTree.fromNodesUnsafe(
    id     = tree.id,
    name   = SafeName.fromString("QSL Tree").toOption.get,
    nodes  = Seq(
      unsafeGet(RiskPortfolio.create(subject = ErrorSubject.Request,
        id = rootId.value, name = "Root", childIds = Vector(aId), parentId = None), "portfolio"),
      aLeaf
    ),
    rootId = rootId,
    seedVarHighWater = Some(SeedVarId.fromLong(1000L).toOption.get),
    mitigations = Nil
  )

  /** A repository holding `tree` at the head of every branch and `earlierTree`
    * at `earlierCommit`. Any other commit holds nothing. */
  private val versionedRepo: RiskTreeRepository = new RiskTreeRepository:
    private def unused = ZIO.die(new NotImplementedError("unused by evaluate"))
    def create(wsId: WorkspaceId, t: RiskTree, branch: BranchRef): IO[Failure,RiskTree] = unused
    def update(wsId: WorkspaceId, id: TreeId, op: RiskTree => RiskTree, branch: BranchRef): IO[Failure,RiskTree] = unused
    def delete(wsId: WorkspaceId, id: TreeId, branch: BranchRef): IO[Failure,RiskTree] = unused
    def revert(wsId: WorkspaceId, id: TreeId, toCommit: CommitHash, branch: BranchRef): IO[Failure,RiskTree] = unused
    def getById(wsId: WorkspaceId, id: TreeId, rev: Revision): IO[Failure,Option[(RiskTree, CommitHash)]] =
      ZIO.succeed(rev match
        case Revision.Head(_)                     => Some((tree, readCommit))
        case Revision.Pinned(_, `earlierCommit`)  => Some((earlierTree, earlierCommit))
        case Revision.Pinned(_, _) | Revision.At(_) => None)
    def getAllForWorkspace(wsId: WorkspaceId, rev: Revision): IO[Failure,List[RiskTree]] = unused

  private val gammaId = nodeId("qsl-gamma")

  /** The root over Alpha and Gamma, whose losses are far larger than Alpha's. */
  private val rankTree = RiskTree.fromNodesUnsafe(
    id     = treeId("qsl-rank-tree"),
    name   = SafeName.fromString("QSL Rank Tree").toOption.get,
    nodes  = Seq(
      unsafeGet(RiskPortfolio.create(subject = ErrorSubject.Request,
        id = rootId.value, name = "Root", childIds = Vector(aId, gammaId), parentId = None), "portfolio"),
      aLeaf,
      unsafeGet(RiskLeaf.create(subject = ErrorSubject.Request,
        id = gammaId.value, name = "Gamma", probability = 0.9,
        shape = lognormalShape(10000000L, 100000000L), parentId = Some(rootId), seedVarId = 3L), "leaf")
    ),
    rootId = rootId,
    seedVarHighWater = Some(SeedVarId.fromLong(1000L).toOption.get),
    mitigations = Nil
  )

  /** A resolver whose every computation fails with `resolverFailure`. */
  private val failingResolver: CachedResultResolver = new CachedResultResolver:
    def ensureCached(
      tree: RiskTree, nodeId: NodeId, seedEntityId: SeedEntityId.SeedEntityId, includeProvenance: Boolean,
      selection: MitigationSelection, resolvedScopes: Map[MitigationId, Set[NodeId]]
    ): IO[Failure, LossDistribution] = ZIO.fail(resolverFailure)
    def ensureCachedAll(
      tree: RiskTree, nodeIds: Set[NodeId], seedEntityId: SeedEntityId.SeedEntityId, includeProvenance: Boolean,
      selection: MitigationSelection, resolvedScopes: Map[MitigationId, Set[NodeId]]
    ): IO[Failure, Map[NodeId, LossDistribution]] = ZIO.fail(resolverFailure)

  private val serviceSuite = suite("QueryServiceLive.evaluate")(
    test("a failure computing a referenced selection reaches the caller as that failure") {
      given Checked[Authority] = TestChecked.value
      val (text, parsed) = query("""Q[>=]^{1/1} x (leaf(x), gt_loss(p95(x, "inherent"), 50))""")
      (for
        svc  <- ZIO.service[QueryService]
        exit <- svc.evaluate(WorkspaceId(safeId("qsl-ws")), tree.id, text, parsed, entity, BranchRef.Main, None).exit
      yield assertTrue(exit.causeOption.flatMap(_.failureOption) == Some(resolverFailure)))
        .provide(
          ZLayer.succeed(oneTreeRepo),
          ZLayer.succeed(failingResolver),
          MitigationScopeResolverRegistry.layer,
          TestConfigs.telemetryLayer >>> TelemetryLive.configured,
          QueryServiceLive.layer
        )
    },
    test("a query naming a node the tree does not hold is Rejected at Client with the literal its sort cannot read") {
      // The bind fails before any selection is computed, so the failing
      // resolver is never reached.
      given Checked[Authority] = TestChecked.value
      val (text, parsed) = query("""Q[>=]^{1/1} x (eq(x, node_named("NoSuchNode")), leaf(x))""")
      (for
        svc  <- ZIO.service[QueryService]
        exit <- svc.evaluate(WorkspaceId(safeId("qsl-ws")), tree.id, text, parsed, entity, BranchRef.Main, None).exit
      yield assertTrue(exit.causeOption.flatMap(_.failureOption) == Some(Failure.rejected(
        TrustZone.Client,
        NonEmptyChunk(ValidationError(
          ErrorLocation.Whole,
          FieldProblem.Query(QueryProblem.Unbound(NonEmptyList(Positioned(
            QueryPosition.Unknown(),
            BindProblem.UnreadableLiteral(QueryLiteral.fromString("NoSuchNode").toOption.get, QuerySort.NodeNameLiteral)
          ))))
        )),
        Nil
      ))))
        .provide(
          ZLayer.succeed(oneTreeRepo),
          ZLayer.succeed(failingResolver),
          MitigationScopeResolverRegistry.layer,
          TestConfigs.telemetryLayer >>> TelemetryLive.configured,
          QueryServiceLive.layer
        )
    },
    test("a query naming a mitigation finds the leaves whose 95th percentile that mitigation lowers") {
      // MFA caps the loss of Alpha alone, far below Alpha's inherent 95th
      // percentile. Beta is outside its scope, so Beta's figure under MFA is
      // its inherent figure and is not lower.
      given Checked[Authority] = TestChecked.value
      val mfa = Mitigation.create(
        mitigationId("mfa"),
        SafeName.fromString("MFA").toOption.get,
        MitigationTarget.Predicate(
          TargetingPredicate.create(s"""eq(x, node_id("${aId.value}"))""", ErrorSubject.Request).toEither.toOption.get),
        resultStage(ResultTransformSpec.CapLosses(150L)),
        MitigationPrecedence.default
      ).toEither.toOption.get
      val mfaTree = RiskTree.fromNodesUnsafe(
        id     = treeId("qsl-mfa-tree"),
        name   = SafeName.fromString("QSL MFA Tree").toOption.get,
        nodes  = allNodes.values.toSeq,
        rootId = rootId,
        seedVarHighWater = Some(SeedVarId.fromLong(1000L).toOption.get),
        mitigations = List(mfa)
      )
      val (text, parsed) = query(
        """Q[>=]^{1/2} x (leaf(x), exists m . (mitigation_named(m, "MFA") /\ gt_loss(p95(x, "inherent"), p95(x, m))))"""
      )
      (for
        svc      <- ZIO.service[QueryService]
        response <- svc.evaluate(WorkspaceId(safeId("qsl-mfa-ws")), mfaTree.id, text, parsed, entity, BranchRef.Main, None)
      yield assertTrue(
        response.matches.map(_.nodeId) == List(aId),
        response.rangeSize == 2,
        response.satisfied
      ))
        .provide(
          ZLayer.succeed(repoHolding(mfaTree)),
          CachedResultResolverLive.layer,
          ContentCacheRegistry.layer,
          ZLayer.succeed(TestConfigs.simulation),
          MitigationScopeResolverRegistry.layer,
          TestConfigs.telemetryLayer >>> TelemetryLive.configured,
          QueryServiceLive.layer
        )
    },
    test("a query at an earlier commit sees that commit's tree") {
      // The head holds both leaves and the earlier commit holds Alpha alone.
      given Checked[Authority] = TestChecked.value
      val (text, parsed) = query("""Q[>=]^{1/1} x (leaf(x), leaf(x))""")
      val wsId           = WorkspaceId(safeId("qsl-at-ws"))
      (for
        svc     <- ZIO.service[QueryService]
        atHead  <- svc.evaluate(wsId, tree.id, text, parsed, entity, BranchRef.Main, None)
        earlier <- svc.evaluate(wsId, tree.id, text, parsed, entity, BranchRef.Main, Some(earlierCommit))
      yield assertTrue(
        atHead.matches.map(_.nodeId).toSet == Set(aId, bId),
        earlier.matches.map(_.nodeId) == List(aId),
        earlier.rangeSize == 1
      ))
        .provide(
          ZLayer.succeed(versionedRepo),
          CachedResultResolverLive.layer,
          ContentCacheRegistry.layer,
          ZLayer.succeed(TestConfigs.simulation),
          MitigationScopeResolverRegistry.layer,
          TestConfigs.telemetryLayer >>> TelemetryLive.configured,
          QueryServiceLive.layer
        )
    },
    test("a commit the branch does not hold is refused as the curve request refuses it: NotFound at the at parameter") {
      given Checked[Authority] = TestChecked.value
      val (text, parsed) = query("""Q[>=]^{1/1} x (leaf(x), leaf(x))""")
      val wsId           = WorkspaceId(safeId("qsl-at-ws"))
      val outside        = CommitHash.fromString("c" * 40).toOption.get
      (for
        svc      <- ZIO.service[QueryService]
        exit     <- svc.evaluate(wsId, tree.id, text, parsed, entity, BranchRef.Main, Some(outside)).exit
        expected <- RiskTreeRepository.treeAbsent(wsId, tree.id, Revision.Pinned(BranchRef.Main, outside)).flip
      yield assertTrue(exit.causeOption.flatMap(_.failureOption) == Some(expected)))
        .provide(
          ZLayer.succeed(versionedRepo),
          ZLayer.succeed(failingResolver),
          MitigationScopeResolverRegistry.layer,
          TestConfigs.telemetryLayer >>> TelemetryLive.configured,
          QueryServiceLive.layer
        )
    },
    test("the matches come ordered by their figure, largest first") {
      // Gamma occurs more often than Alpha and loses far more when it does.
      given Checked[Authority] = TestChecked.value
      val (text, parsed) = query("""Q[>=]^{1/1} x (leaf(x), leaf(x))""")
      (for
        svc      <- ZIO.service[QueryService]
        response <- svc.evaluate(WorkspaceId(safeId("qsl-rank-ws")), rankTree.id, text, parsed, entity, BranchRef.Main, None)
        figures   = response.matches.map(m => (m.cappedMeanLoss: Long))
      yield assertTrue(
        response.matches.map(_.nodeId) == List(gammaId, aId),
        figures.head > figures.last,
        response.queryEcho == text
      ))
        .provide(
          ZLayer.succeed(repoHolding(rankTree)),
          CachedResultResolverLive.layer,
          ContentCacheRegistry.layer,
          ZLayer.succeed(TestConfigs.simulation),
          MitigationScopeResolverRegistry.layer,
          TestConfigs.telemetryLayer >>> TelemetryLive.configured,
          QueryServiceLive.layer
        )
    }
  )

end QueryServiceLiveSpec
