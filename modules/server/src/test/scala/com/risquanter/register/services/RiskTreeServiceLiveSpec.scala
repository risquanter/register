package com.risquanter.register.services

import zio.*
import zio.test.*
import io.github.iltotore.iron.*

import com.risquanter.register.http.requests.{
  AbsoluteReplacementRequest, BaseStampChoice, CurveValuationRequest, DistributionShapeRequest, MitigationDefinitionRequest, MitigationSpecRequest,
  MitigationUpdateRequest, RelativeLikelihoodRequest, RelativeSeverityRequest, RiskLeafDefinitionRequest,
  RiskLeafUpdateRequest, RiskPortfolioDefinitionRequest, RiskPortfolioUpdateRequest, RiskTreeDefinitionRequest,
  RiskTreeUpdateRequest
}
import com.risquanter.register.domain.data.{RiskTree, RiskNode, RiskLeaf, RiskPortfolio}
import com.risquanter.register.domain.data.{AbsoluteReplacement, Mitigation, MitigationTarget, MitigationSpec, MitigationPrecedence, MitigationSelection, ScopeOutcome, ScopeRestriction, TargetingPredicate, RelativeLikelihood, RelativeSeverity, ResultTransformSpec}
import com.risquanter.register.domain.data.iron.{NonNegativeInt, ValidationUtil}
import com.risquanter.register.domain.data.iron.{BranchChoice, ContentHash, SafeName, NodeId, MitigationId, QueryWord, TreeId, WorkspaceId, SeedEntityId, BranchRef, ScenarioName, Revision, CommitHash}
import com.risquanter.register.http.errors.{BindProblem, QuerySymbolName}
import com.risquanter.register.configs.TestConfigs
import com.risquanter.register.repositories.RiskTreeRepository
import com.risquanter.register.services.cache.{
  CachedResultResolverLive, ContentCacheRegistry, ContentHashIndex, MitigationScopeResolver, MitigationScopeResolverLive,
  MitigationScopeResolverRegistry, MitigationStaleness, ResolvedScopes
}
import com.risquanter.register.services.pipeline.{InvalidationHandler, InvalidationResult}
import com.risquanter.register.services.sse.SSEHub
import com.risquanter.register.domain.errors.{
  BoundedCollection, Core, ErrorLocation, ErrorSubject, Failure, FieldName, FieldProblem, PeerZone,
  SubmittedMitigations, TrustZone, ValidationError, ValidationErrorCode
}
import com.risquanter.register.telemetry.TelemetryLive
import com.risquanter.register.syntax.*
import com.risquanter.register.testutil.TestHelpers.{
  safeId, nodeId, treeId, mitigationId, unsafeGet, lognormalShape, residualProbability, retentionFactor, resultStage
}
import com.risquanter.register.auth.{Authority, Checked, TestChecked}


object RiskTreeServiceLiveSpec extends ZIOSpecDefault {
  // Service-level test: operates below the authorization layer.
  // TestChecked provides the Checked[Authority] proof required by protected service methods.
  private given Checked[Authority] = TestChecked.value

  // Concise service accessor pattern. The error type is `Failure` because that
  // is what the service declares; widening it to `Throwable` here would hide
  // which failures a call can produce.
  private def service[A](f: RiskTreeService => IO[Failure, A]): ZIO[RiskTreeService, Failure, A] =
    ZIO.serviceWithZIO[RiskTreeService](f)

  /** The refusals of a `Rejected` from the client, as the validation errors
    * they were built from, or `None` for any other failure. */
  private def clientRefusals(error: Failure): Option[List[ValidationError]] =
    error match
      case Failure.Rejected(Core(TrustZone.Client, errors, _)) =>
        Some(errors.toList.map((location, problem) => ValidationError(location, problem)))
      case _ => None

  /** One valuation of a curve request: `nodes` under `selection`. */
  private def valuation(selection: MitigationSelection, nodes: Iterable[NodeId]): CurveValuationRequest =
    unsafeGet(CurveValuationRequest.create(selection, nodes.toList), "valuation")

  // Stub repository factory - creates fresh instance per test.
  // Keyed by (WorkspaceId, BranchRef, TreeId): writes land on the branch they
  // target and reads resolve a branch head only. A scenario branch starts empty
  // here — this stub does not model Irmin's fork-time inheritance from main, so
  // the unit tests below exercise only post-divergence cases; fork inheritance
  // is covered by the HTTP-level integration test.
  private def makeStubRepo = new RiskTreeRepository {
    private val db = collection.mutable.Map[(WorkspaceId, BranchRef, TreeId), RiskTree]()

    override def create(wsId: WorkspaceId, riskTree: RiskTree, branch: BranchRef): IO[Failure,RiskTree] = ZIO.succeed {
      db += ((wsId, branch, riskTree.id) -> riskTree)
      riskTree
    }

    // A missing key here is a test that did not seed what it reads, which is a
    // defect in the test rather than a failure the service should handle.
    override def update(wsId: WorkspaceId, id: TreeId, op: RiskTree => RiskTree, branch: BranchRef): IO[Failure,RiskTree] = ZIO.attempt {
      val riskTree = db((wsId, branch, id))
      val updated = op(riskTree)
      db += ((wsId, branch, id) -> updated)
      updated
    }.orDie

    override def delete(wsId: WorkspaceId, id: TreeId, branch: BranchRef): IO[Failure,RiskTree] = ZIO.attempt {
      val riskTree = db((wsId, branch, id))
      db -= ((wsId, branch, id))
      riskTree
    }.orDie

    override def revert(wsId: WorkspaceId, id: TreeId, toCommit: CommitHash, branch: BranchRef): IO[Failure,RiskTree] =
      ZIO.die(new UnsupportedOperationException("revert not exercised in this stub"))

    override def getById(wsId: WorkspaceId, id: TreeId, rev: Revision): IO[Failure,Option[(RiskTree, CommitHash)]] =
      rev match
        case Revision.Head(branch) => ZIO.succeed(db.get((wsId, branch, id)).map(t => (t, CascadeTestStubs.stubCommit)))
        case Revision.At(_) | Revision.Pinned(_, _) => ZIO.die(new UnsupportedOperationException("commit-pinned reads not exercised in this stub"))

    override def getAllForWorkspace(wsId: WorkspaceId, rev: Revision): IO[Failure,List[RiskTree]] =
      rev match
        case Revision.Head(branch) => ZIO.succeed(db.collect { case ((wid, b, _), tree) if wid == wsId && b == branch => tree }.toList)
        case Revision.At(_) | Revision.Pinned(_, _) => ZIO.die(new UnsupportedOperationException("commit-pinned reads not exercised in this stub"))
  }
  
  private val stubWsId: WorkspaceId = WorkspaceId(safeId("test-workspace-live"))
  private val testEntity: SeedEntityId.SeedEntityId = SeedEntityId.fromLong(1L).toOption.get
  private val stubRepoLayer = ZLayer.fromFunction(() => makeStubRepo)

  // Valid request with single leaf node
  private val validRequest = RiskTreeDefinitionRequest(
    name = "Test Risk Tree",
    portfolios = Seq.empty,
    leaves = Seq(
      RiskLeafDefinitionRequest(
        name = "Test Risk",
        parentName = None,
        probability = 0.75,
        distributionShape = DistributionShapeRequest.Lognormal(minLoss = 1000L, maxLoss = 50000L),
        seedVarId = None
      )
    ),
    newMitigations = Nil
  )

  // ── Seed-identity test helpers ──────────────────────────────────────

  private def leafDef(name: String, parent: String): RiskLeafDefinitionRequest =
    RiskLeafDefinitionRequest(
      name = name,
      parentName = Some(parent),
      probability = 0.25,
      distributionShape = DistributionShapeRequest.Lognormal(minLoss = 1000L, maxLoss = 50000L),
      seedVarId = None
    )

  /** Two-leaf tree under "Seed Root": "Cyber Attack" and "Fraud". */
  private def seedTreeRequest(treeName: String): RiskTreeDefinitionRequest =
    RiskTreeDefinitionRequest(
      name = treeName,
      portfolios = Seq(RiskPortfolioDefinitionRequest("Seed Root", None)),
      leaves = Seq(leafDef("Cyber Attack", "Seed Root"), leafDef("Fraud", "Seed Root")),
      newMitigations = Nil
    )

  private def seedsByName(tree: RiskTree): Map[String, Long] =
    tree.nodes.collect { case l: RiskLeaf => l.name.value -> l.seedVarId.value }.toMap

  private def leafIdByName(tree: RiskTree, name: String): String =
    leafNodeId(tree, name).value

  private def leafNodeId(tree: RiskTree, name: String): NodeId =
    tree.nodes.collectFirst { case l: RiskLeaf if l.name.value == name => l.id }.get

  private def portfolioUpd(tree: RiskTree, name: String): RiskPortfolioUpdateRequest =
    val id = tree.nodes.collectFirst { case p: RiskPortfolio if p.name.value == name => p.id.value }.get
    RiskPortfolioUpdateRequest(id = id, name = name, parentName = None)

  private def leafUpd(id: String, name: String, parent: String): RiskLeafUpdateRequest =
    RiskLeafUpdateRequest(
      id = id,
      name = name,
      parentName = Some(parent),
      probability = 0.25,
      distributionShape = DistributionShapeRequest.Lognormal(minLoss = 1000L, maxLoss = 50000L),
      seedVarId = None
    )

  // ── Per-branch uniqueness helpers ───────────────────────────────────

  private val scenarioBranch: BranchRef =
    BranchRef.scenario(stubWsId, ScenarioName.fromString("test-scenario").toOption.get).toOption.get

  /** Rename a `seedTreeRequest`-shaped tree, keeping its "Seed Root" portfolio,
    * its "Cyber Attack"/"Fraud" leaves and its mitigations unchanged. */
  private def renameOnly(tree: RiskTree, newName: String): RiskTreeUpdateRequest =
    RiskTreeUpdateRequest(
      name = newName,
      portfolios = Seq(portfolioUpd(tree, "Seed Root")),
      leaves = Seq(
        leafUpd(leafIdByName(tree, "Cyber Attack"), "Cyber Attack", "Seed Root"),
        leafUpd(leafIdByName(tree, "Fraud"), "Fraud", "Seed Root")
      ),
      newPortfolios = Seq.empty,
      newLeaves = Seq.empty,
      mitigations = keptMitigations(tree),
      newMitigations = Nil
    )

  /** Every mitigation of `tree`, as the entries that keep it unchanged. */
  private def keptMitigations(tree: RiskTree): Seq[MitigationUpdateRequest] =
    tree.mitigations.map(MitigationUpdateRequest.fromMitigation)

  /** `tree` without its "Fraud" leaf, which the request therefore deletes. */
  private def dropFraud(tree: RiskTree): RiskTreeUpdateRequest =
    renameOnly(tree, tree.name.value).copy(
      leaves = Seq(leafUpd(leafIdByName(tree, "Cyber Attack"), "Cyber Attack", "Seed Root")))

  /** `tree` with "Cyber Attack" re-estimated to a likelihood of 0.6, submitting
    * `mitigations` as its kept entries. */
  private def reEstimateCyber(tree: RiskTree, mitigations: Seq[MitigationUpdateRequest]): RiskTreeUpdateRequest =
    renameOnly(tree, tree.name.value).copy(
      leaves = Seq(
        leafUpd(leafIdByName(tree, "Cyber Attack"), "Cyber Attack", "Seed Root").copy(probability = 0.6),
        leafUpd(leafIdByName(tree, "Fraud"), "Fraud", "Seed Root")
      ),
      mitigations = mitigations
    )

  /** A kept entry that re-affirms its absolute statement. */
  private def restamped(entry: MitigationUpdateRequest): MitigationUpdateRequest =
    entry.spec match
      case absolute: MitigationSpecRequest.LeafAbsolute => entry.copy(spec = absolute.copy(stamp = BaseStampChoice.Restamp))
      case _                                            => entry

  private val halveAll: MitigationSpec =
    MitigationSpec.LeafRelative(RelativeLikelihood.Scale(retentionFactor(0.5)), RelativeSeverity.Keep)

  /** A new mitigation halving every leaf's likelihood. */
  private def halveAllDef(name: String): MitigationDefinitionRequest =
    MitigationDefinitionRequest(
      name, Some("leaf(x)"),
      MitigationSpecRequest.LeafRelative(RelativeLikelihoodRequest.Scale(0.5), RelativeSeverityRequest.Keep),
      MitigationPrecedence.default)

  /** A new absolute statement that the leaf `anchor` occurs with probability 0.05. */
  private def pinDef(name: String, anchor: String): MitigationDefinitionRequest =
    MitigationDefinitionRequest(
      name, None,
      MitigationSpecRequest.LeafAbsolute(AbsoluteReplacementRequest.Likelihood(0.05), anchor, BaseStampChoice.KeepIfUnchanged),
      MitigationPrecedence.overrideFinal)

  /** The same statement stored on `tree`'s leaf `leafName`, stamped with that leaf as `tree` holds it. */
  private def pin(tree: RiskTree, label: String, leafName: String): Mitigation =
    val anchor = leafNamed(tree, leafName)
    targeted(label, TargetingPredicate.ofNode(anchor.id).source,
      MitigationSpec.LeafAbsolute(
        AbsoluteReplacement.Likelihood(residualProbability(0.05)), anchor.id, ContentHashIndex.hashOf(anchor)))

  private def leafNamed(tree: RiskTree, name: String): RiskLeaf =
    tree.nodes.collectFirst { case l: RiskLeaf if l.name.value == name => l }.get

  /** The base stamp of `tree`'s absolute statement named `name`. */
  private def stampOf(tree: RiskTree, name: String): Option[ContentHash] =
    tree.mitigations.collectFirst {
      case Mitigation(_, n, _, MitigationSpec.LeafAbsolute(_, _, stamp), _) if n.value == name => stamp
    }

  // ── Mitigation helpers ──────────────────────────────────────────────

  /** A well-formed mitigation. Scope resolution is a server concern settled
    * elsewhere, so any member of the targeting fragment serves here; what these
    * tests exercise is whether the mitigation survives the update path. */
  private def mitigation(label: String): Mitigation =
    unsafeGet(
      Mitigation.create(
        id = mitigationId(label),
        name = SafeName.fromString(label).toOption.get,
        target = MitigationTarget.Predicate(TargetingPredicate.create("leaf(x)", ErrorSubject.Request).toEither.toOption.get),
        spec = MitigationSpec.LeafRelative(
          RelativeLikelihood.Scale(retentionFactor(0.5)), RelativeSeverity.Keep),
        precedence = MitigationPrecedence.default
      ),
      "mitigation"
    )

  /** A mitigation targeting the nodes `predicate` selects. */
  private def targeted(label: String, predicate: String, spec: MitigationSpec): Mitigation =
    unsafeGet(
      Mitigation.create(
        id = mitigationId(label),
        name = SafeName.fromString(label).toOption.get,
        target = MitigationTarget.Predicate(TargetingPredicate.create(predicate, ErrorSubject.Request).toEither.toOption.get),
        spec = spec,
        precedence = MitigationPrecedence.default
      ),
      "mitigation"
    )

  private val cyberControlId: MitigationId = mitigationId("cyber-control")

  /** Halves the likelihood of `tree`'s leaf named "Cyber Attack", which it
    * names by identifier. */
  private def cyberControl(tree: RiskTree): Mitigation =
    targeted("cyber-control", s"""eq(x, node_id("${leafIdByName(tree, "Cyber Attack")}"))""",
      MitigationSpec.LeafRelative(RelativeLikelihood.Scale(retentionFactor(0.5)), RelativeSeverity.Keep))

  /** Caps every leaf's loss at `cap`. */
  private def leafCap(cap: Long): Mitigation =
    targeted("leaf-cap", "leaf(x)",
      resultStage(ResultTransformSpec.CapLosses(
        ValidationUtil.refineLossCap(cap, ErrorLocation.requestField(FieldName.Cap)).toOption.get)))

  /** Attach mitigations to an already-stored tree by writing through the
    * repository, so a test reaches stored state without the request path it
    * exercises. */
  private def seedMitigations(repo: RiskTreeRepository, tree: RiskTree, ms: Mitigation*): IO[Failure, RiskTree] =
    repo.update(
      stubWsId,
      tree.id,
      t => RiskTree.fromNodesUnsafe(t.id, t.name, t.nodes, t.rootId, Some(t.seedVarHighWater), ms.toList),
      BranchRef.Main
    )

  // ── revert fixtures ──────────────────────────────────────────────────────
  // revert is the only operation whose storage half reads at the target commit
  // and never at the head, so it is the only one that can repair a stored tree
  // that breaks a tree invariant. These fixtures pin that a failing head read
  // does not stop it, and that the notification degrades to naming every node
  // rather than being skipped.

  private val revertRootId = nodeId("revert-root")
  private val revertLeafId = nodeId("revert-leaf")

  private val revertedTree: RiskTree =
    val leaf = unsafeGet(RiskLeaf.create(subject = ErrorSubject.Request,
      id = revertLeafId.value.toString,
      name = "Restored Leaf",
      probability = 0.2,
      shape = lognormalShape(1000L, 20000L),
      parentId = Some(revertRootId),
      seedVarId = 1L
    ), "revert leaf")
    val root = unsafeGet(RiskPortfolio.createFromStrings(subject = ErrorSubject.Request,
      id = revertRootId.value.toString,
      name = "Restored Root",
      childIds = Vector(revertLeafId.value.toString),
      parentId = None
    ), "revert root")
    unsafeGet(RiskTree.fromNodes(
      id = treeId("revert-tree"),
      name = SafeName.SafeName("Restored Tree".refineUnsafe),
      nodes = Seq(root, leaf),
      rootId = revertRootId,
      seedVarHighWater = None,
      mitigations = Nil
    ), "revert tree")

  /** Repository stub for the revert path. `headReadFails` models a stored tree
    * that breaks a tree invariant: every head read fails, while the read at the
    * target commit that `revert` performs internally still succeeds.
    */
  private def revertRepo(headReadFails: Boolean) = new RiskTreeRepository {
    override def revert(wsId: WorkspaceId, id: TreeId, toCommit: CommitHash, branch: BranchRef): IO[Failure,RiskTree] =
      ZIO.succeed(revertedTree)

    override def getById(wsId: WorkspaceId, id: TreeId, rev: Revision): IO[Failure, Option[(RiskTree, CommitHash)]] =
      if headReadFails then ZIO.fail(Failure.rejected(
        TrustZone.Peer(PeerZone.Store),
        NonEmptyChunk(ValidationError(ErrorLocation.Whole, FieldProblem.DuplicateNodeName(SafeName.fromString("Restored Leaf").toOption.get, 2.refineUnsafe))),
        Nil
      ))
      else ZIO.succeed(Some((revertedTree, CascadeTestStubs.stubCommit)))

    override def create(wsId: WorkspaceId, riskTree: RiskTree, branch: BranchRef) = ZIO.die(new NotImplementedError("unused"))
    override def update(wsId: WorkspaceId, id: TreeId, op: RiskTree => RiskTree, branch: BranchRef) = ZIO.die(new NotImplementedError("unused"))
    override def delete(wsId: WorkspaceId, id: TreeId, branch: BranchRef) = ZIO.die(new NotImplementedError("unused"))
    override def getAllForWorkspace(wsId: WorkspaceId, rev: Revision) = ZIO.die(new NotImplementedError("unused"))
  }

  /** Records which notification the service chose, which is the thing under
    * test — the real handler publishes to a hub and reports only counts.
    */
  private final class RecordingInvalidationHandler(
    calls: Ref[List[(String, List[NodeId])]]
  ) extends InvalidationHandler {

    private def record(kind: String, ids: List[NodeId]): UIO[InvalidationResult] =
      calls.update(_ :+ (kind, ids)).as(InvalidationResult(invalidatedNodes = ids, subscribersNotified = 0))

    override def handleMutation(oldTree: RiskTree, newTree: RiskTree, branch: BranchChoice): UIO[InvalidationResult] =
      record("mutation", newTree.index.nodes.keys.toList)
    override def handleTreeDeletion(tree: RiskTree, branch: BranchChoice): UIO[InvalidationResult] =
      record("deletion", tree.index.nodes.keys.toList)
    override def handleWholeTreeChange(tree: RiskTree, branch: BranchChoice): UIO[InvalidationResult] =
      record("wholeTree", tree.index.nodes.keys.toList)
  }

  private def revertSuite = suite("revertTree — the head read is not fatal")(
    test("a readable head reverts and the before-state reaches handleMutation") {
      for
        calls   <- Ref.make(List.empty[(String, List[NodeId])])
        svc     <- ZIO.service[RiskTreeService].provide(
                     RiskTreeServiceLive.layer,
                     ZLayer.succeed[RiskTreeRepository](revertRepo(headReadFails = false)),
                     ZLayer.succeed[InvalidationHandler](new RecordingInvalidationHandler(calls)),
                     TestConfigs.simulationLayer,
                     CachedResultResolverLive.layer,
                     ContentCacheRegistry.layer,
                     MitigationScopeResolverRegistry.layer,
                     TestConfigs.telemetryLayer >>> TelemetryLive.configured
                   )
        result  <- svc.revertTree(stubWsId, revertedTree.id, CascadeTestStubs.stubCommit, BranchRef.Main)
        recorded <- calls.get
      yield assertTrue(
        result.id == revertedTree.id,
        recorded.map(_._1) == List("mutation")
      )
    },
    test("a failing head read still reverts, and the whole-tree notification fires instead") {
      for
        calls   <- Ref.make(List.empty[(String, List[NodeId])])
        svc     <- ZIO.service[RiskTreeService].provide(
                     RiskTreeServiceLive.layer,
                     ZLayer.succeed[RiskTreeRepository](revertRepo(headReadFails = true)),
                     ZLayer.succeed[InvalidationHandler](new RecordingInvalidationHandler(calls)),
                     TestConfigs.simulationLayer,
                     CachedResultResolverLive.layer,
                     ContentCacheRegistry.layer,
                     MitigationScopeResolverRegistry.layer,
                     TestConfigs.telemetryLayer >>> TelemetryLive.configured
                   )
        result  <- svc.revertTree(stubWsId, revertedTree.id, CascadeTestStubs.stubCommit, BranchRef.Main)
        recorded <- calls.get
      yield assertTrue(
        result.id == revertedTree.id,
        recorded.map(_._1) == List("wholeTree"),
        // every node of the restored tree is named, so a subscriber converges
        recorded.head._2.toSet == revertedTree.index.nodes.keys.toSet
      )
    }
  )

  /** Whether a refusal is about this field, whichever node it names. The
    * subject varies with the submitted position, and these tests are about the
    * field that failed rather than about which row carried it. */
  private def mentions(field: FieldName)(error: ValidationError): Boolean =
    error.location match
      case ErrorLocation.Field(_, actual) => actual == field
      case _                              => false

  /** The caller's refusal of a tree name another tree on the branch holds. */
  private def duplicateName(name: String): Failure =
    Failure.rejected(
      TrustZone.Client,
      NonEmptyChunk(ValidationError(
        ErrorLocation.requestField(FieldName.Name),
        FieldProblem.TreeNameAlreadyExists(SafeName.fromString(name).toOption.get)
      )),
      Nil
    )

  private def failedWith(exit: Exit[Failure, Any], expected: Failure): Boolean =
    exit.causeOption.flatMap(_.failureOption).contains(expected)

  override def spec: Spec[TestEnvironment & Scope, Any] =
    suite("RiskTreeServiceLive")(
      test("create validates and persists risk tree config") {
        val program = service(_.create(stubWsId, validRequest, BranchRef.Main))

        program.assert { result =>
          result.id.value.nonEmpty &&
            result.name == SafeName.SafeName("Test Risk Tree".refineUnsafe) &&
            (result.root match { case _: RiskLeaf => true; case _ => false })
        }
      },

      test("create accepts hierarchical RiskNode structure") {
        val hierarchicalRequest = RiskTreeDefinitionRequest(
          name = "Hierarchical Tree",
          portfolios = Seq(
            RiskPortfolioDefinitionRequest(name = "Operational Risk", parentName = None)
          ),
          leaves = Seq(
            RiskLeafDefinitionRequest(
              name = "Cyber Attack",
              parentName = Some("Operational Risk"),
              probability = 0.25,
              distributionShape = DistributionShapeRequest.Lognormal(minLoss = 1000L, maxLoss = 50000L),
              seedVarId = None
            ),
            RiskLeafDefinitionRequest(
              name = "Fraud",
              parentName = Some("Operational Risk"),
              probability = 0.15,
              distributionShape = DistributionShapeRequest.Lognormal(minLoss = 500L, maxLoss = 10000L),
              seedVarId = None
            )
          ),
          newMitigations = Nil
        )

        val program = service(_.create(stubWsId, hierarchicalRequest, BranchRef.Main))

        program.assert { result =>
          val root = result.root.asInstanceOf[RiskPortfolio]
          result.id.value.nonEmpty &&
            root.childIds.length == 2 &&
            result.index.descendants(result.rootId).size == 3
        }
      },

      test("root NodeId is present in tree nodes (ADR-018 nominal identity)") {
        // Verifies that RiskNode.id (NodeId) matches rootId (NodeId) via
        // structural equality — the same invariant guarded by ensureRootPresent
        val program = service(_.create(stubWsId, validRequest, BranchRef.Main))

        program.assert { tree =>
          val rootId = tree.rootId
          // NodeId-to-NodeId lookup must find the root
          tree.nodes.exists(_.id == rootId) &&
            // The index (keyed by NodeId) must also resolve it
            tree.index.nodes.contains(rootId) &&
            // root accessor (index lookup by NodeId) must succeed
            tree.root.id == rootId
        }
      },

      test("create fails with invalid name") {
        val invalidRequest = validRequest.copy(name = "")
        val program = service(_.create(stubWsId, invalidRequest, BranchRef.Main)).flip

        program.assert(clientRefusals(_).exists(_.exists(mentions(FieldName.Name))))
      },

      test("create fails with invalid probability") {
        val invalidRequest = validRequest.copy(
          leaves = Seq(validRequest.leaves.head.copy(probability = 1.5))
        )
        val program = service(_.create(stubWsId, invalidRequest, BranchRef.Main)).flip

        program.assert(clientRefusals(_).exists(_.exists(mentions(FieldName.Probability))))
      },

      test("create above the node ceiling is refused by the count alone") {
        val oversized = validRequest.copy(leaves = Seq.fill(RiskTree.MaxNodes + 1)(validRequest.leaves.head))
        val program = service(_.create(stubWsId, oversized, BranchRef.Main)).flip

        program.assert(clientRefusals(_).contains(List(ValidationError(
          ErrorLocation.Whole,
          FieldProblem.TooMany(BoundedCollection.Nodes, NonNegativeInt.count(RiskTree.MaxNodes + 1), RiskTree.MaxNodes)
        ))))
      },

      test("update above the node ceiling is refused by the count alone") {
        val program = for {
          tree  <- service(_.create(stubWsId, seedTreeRequest("Ceiling Tree"), BranchRef.Main))
          added  = Seq.fill(RiskTree.MaxNodes)(leafDef("Extra", "Seed Root"))
          error <- service(_.update(stubWsId, tree.id, renameOnly(tree, tree.name.value).copy(newLeaves = added), BranchRef.Main)).flip
        } yield error

        program.assert(clientRefusals(_).exists(_.map(_.problem) == List(
          FieldProblem.TooMany(BoundedCollection.Nodes, NonNegativeInt.count(RiskTree.MaxNodes + 3), RiskTree.MaxNodes)
        )))
      },

      test("getById returns risk tree when exists, and reports the repository's commit unchanged") {
        val program = for {
          created <- service(_.create(stubWsId, validRequest, BranchRef.Main))
          found   <- service(_.getById(stubWsId, created.id, Revision.Head(BranchRef.Main)))
        } yield (created, found)

        // The service passes the repository's commit through: it neither drops
        // nor mints one of its own.
        program.assert {
          case (created, Some((found, commit))) =>
            found.id == created.id &&
              found.name == created.name &&
              commit == CascadeTestStubs.stubCommit
          case _ => false
        }
      },

      test("getById returns None when not exists") {
        val program = service(_.getById(stubWsId, treeId("nonexistent"), Revision.Head(BranchRef.Main)))

        program.assert(_ == None)
      },

      // ========================================
      // Query APIs (ADR-015)
      // ========================================
      test("probOfExceedance returns probability for given threshold") {
        val program = for {
          tree <- service(_.create(stubWsId, validRequest, BranchRef.Main))
          rootId = tree.rootId
          
          // Test at multiple thresholds
          prob1 <- service(_.probOfExceedance(stubWsId, tree.id, rootId, 1000L, testEntity, false, BranchRef.Main, None, MitigationSelection.Inherent))   // Low threshold
          prob2 <- service(_.probOfExceedance(stubWsId, tree.id, rootId, 25000L, testEntity, false, BranchRef.Main, None, MitigationSelection.Inherent))  // Mid threshold
          prob3 <- service(_.probOfExceedance(stubWsId, tree.id, rootId, 50000L, testEntity, false, BranchRef.Main, None, MitigationSelection.Inherent))  // High threshold
        } yield (prob1.probability, prob2.probability, prob3.probability)

        program.assert { case (prob1, prob2, prob3) =>
          // Probabilities should be in range [0, 1]
          prob1 >= 0 && prob1 <= 1 &&
            prob2 >= 0 && prob2 <= 1 &&
            prob3 >= 0 && prob3 <= 1 &&
            // Higher thresholds should have lower exceedance probability
            prob1 >= prob2 && prob2 >= prob3
        }
      },

      test("probOfExceedance returns deterministic results") {
        val program = for {
          tree <- service(_.create(stubWsId, validRequest, BranchRef.Main))
          rootId = tree.rootId
          
          // Call twice with same threshold
          prob1 <- service(_.probOfExceedance(stubWsId, tree.id, rootId, 10000L, testEntity, false, BranchRef.Main, None, MitigationSelection.Inherent))
          prob2 <- service(_.probOfExceedance(stubWsId, tree.id, rootId, 10000L, testEntity, false, BranchRef.Main, None, MitigationSelection.Inherent))
        } yield (prob1, prob2)

        program.assert { case (prob1, prob2) =>
          prob1 == prob2  // Should be identical (cached result)
        }
      },

      // ========================================
      // Provenance Filtering (Service Layer)
      // ========================================

      test("getLECCurvesMulti returns curves for multiple nodes") {
        val hierarchicalRequest = RiskTreeDefinitionRequest(
          name = "Multi-Node Test",
          portfolios = Seq(RiskPortfolioDefinitionRequest("Multi Root", None)),
          leaves = Seq(
            RiskLeafDefinitionRequest(
              name = "Leaf 1",
              parentName = Some("Multi Root"),
              probability = 0.3,
              distributionShape = DistributionShapeRequest.Lognormal(minLoss = 1000L, maxLoss = 30000L),
              seedVarId = None
            ),
            RiskLeafDefinitionRequest(
              name = "Leaf 2",
              parentName = Some("Multi Root"),
              probability = 0.2,
              distributionShape = DistributionShapeRequest.Lognormal(minLoss = 2000L, maxLoss = 40000L),
              seedVarId = None
            )
          ),
          newMitigations = Nil
        )

        val program = for {
          tree <- service(_.create(stubWsId, hierarchicalRequest, BranchRef.Main))
          idsByName = tree.index.nodes.map((nid, n) => n.name.value.toString -> nid).toMap
          leaf1Id = idsByName("Leaf 1")
          leaf2Id = idsByName("Leaf 2")
          answer <- service(_.getLECCurvesMulti(stubWsId, tree.id,
                      List(valuation(MitigationSelection.Inherent, Set(leaf1Id, leaf2Id))), testEntity, false, BranchRef.Main, None))
        } yield answer

        program.assert { answer =>
          answer.map(_.curves.size) == List(2) &&
            answer.flatMap(_.curves.values).forall(_.curve.curve.nonEmpty)
        }
      },

      test("getLECCurvesMulti uses shared tick domain") {
        val hierarchicalRequest = RiskTreeDefinitionRequest(
          name = "Shared Tick Test",
          portfolios = Seq(RiskPortfolioDefinitionRequest("Shared Root", None)),
          leaves = Seq(
            RiskLeafDefinitionRequest(
              name = "Node A",
              parentName = Some("Shared Root"),
              probability = 0.3,
              distributionShape = DistributionShapeRequest.Lognormal(minLoss = 5000L, maxLoss = 15000L),
              seedVarId = None
            ),
            RiskLeafDefinitionRequest(
              name = "Node B",
              parentName = Some("Shared Root"),
              probability = 0.2,
              distributionShape = DistributionShapeRequest.Lognormal(minLoss = 10000L, maxLoss = 50000L),
              seedVarId = None
            )
          ),
          newMitigations = Nil
        )

        val program = for {
          tree <- service(_.create(stubWsId, hierarchicalRequest, BranchRef.Main))
          idsByName = tree.index.nodes.map((nid, n) => n.name.value.toString -> nid).toMap
          nodeAId = idsByName("Node A")
          nodeBId = idsByName("Node B")
          
          answer <- service(_.getLECCurvesMulti(stubWsId, tree.id,
                      List(valuation(MitigationSelection.Inherent, Set(nodeAId, nodeBId))), testEntity, false, BranchRef.Main, None))
        } yield (answer.head.curves, nodeAId, nodeBId)

        program.assert { case (curves, nodeAId, nodeBId) =>
          val curveA = curves(nodeAId).curve.curve
          val curveB = curves(nodeBId).curve.curve
          
          // Both curves should have same number of points (shared tick domain)
          curveA.size == curveB.size &&
            // Loss values should be identical (shared ticks)
            curveA.map(_.loss) == curveB.map(_.loss)
        }
      },

      test("getLECCurvesMulti rejects a valuation naming no node") {
        for {
          tree <- service(_.create(stubWsId, validRequest, BranchRef.Main))
          exit <- service(_.getLECCurvesMulti(stubWsId, tree.id,
                    List(valuation(MitigationSelection.Inherent, Nil)), testEntity, false, BranchRef.Main, None)).exit
        } yield assertTrue(
          exit.isFailure
        )
      },

      test("getLECCurvesMulti fails on an absent node with the default (omitAbsent = false)") {
        val missing = NodeId.fromString("01HX9ABCDE0000000000000099").toOption.get
        for {
          tree <- service(_.create(stubWsId, validRequest, BranchRef.Main))
          exit <- service(_.getLECCurvesMulti(stubWsId, tree.id,
                    List(valuation(MitigationSelection.Inherent, Set(tree.rootId, missing))), testEntity, false, BranchRef.Main, None)).exit
        } yield assertTrue(exit.isFailure)
      },

      test("getLECCurvesMulti omits absent nodes and returns the present ones when omitAbsent = true") {
        val missing = NodeId.fromString("01HX9ABCDE0000000000000099").toOption.get
        for {
          tree   <- service(_.create(stubWsId, validRequest, BranchRef.Main))
          answer <- service(_.getLECCurvesMulti(stubWsId, tree.id,
                      List(
                        valuation(MitigationSelection.Inherent, Set(tree.rootId, missing)),
                        valuation(MitigationSelection.Residual, Set(tree.rootId, missing))
                      ), testEntity, false, BranchRef.Main, None, true))
        } yield assertTrue(
          answer.size == 2,
          answer.forall(_.curves.contains(tree.rootId)),
          answer.forall(!_.curves.contains(missing))
        )
      },

      test("getLECCurvesMulti with omitAbsent returns empty when every requested node is absent") {
        val missing1 = NodeId.fromString("01HX9ABCDE0000000000000099").toOption.get
        val missing2 = NodeId.fromString("01HX9ABCDE0000000000000098").toOption.get
        for {
          tree   <- service(_.create(stubWsId, validRequest, BranchRef.Main))
          answer <- service(_.getLECCurvesMulti(stubWsId, tree.id,
                      List(valuation(MitigationSelection.Inherent, Set(missing1, missing2))), testEntity, false, BranchRef.Main, None, true))
        } yield assertTrue(answer.map(_.curves.isEmpty) == List(true))
      },

      // ========================================
      // Seed identity assignment
      // ========================================

      test("create assigns seedVarIds 1..n in sorted-name order and sets the watermark") {
        val request = RiskTreeDefinitionRequest(
          name = "Seed Order Tree",
          portfolios = Seq(RiskPortfolioDefinitionRequest("Seed Root", None)),
          leaves = Seq(
            leafDef("Zeta Risk", "Seed Root"),
            leafDef("Alpha Risk", "Seed Root"),
            leafDef("Mid Risk", "Seed Root")
          ),
          newMitigations = Nil
        )
        val program = service(_.create(stubWsId, request, BranchRef.Main))
        program.assert { tree =>
          val seeds = seedsByName(tree)
          seeds == Map("Alpha Risk" -> 1L, "Mid Risk" -> 2L, "Zeta Risk" -> 3L) &&
            tree.seedVarHighWater.value == 3L
        }
      },

      test("recreating the same tree yields the same seedVarIds") {
        val request = seedTreeRequest("Recreate A")
        val program = for {
          first  <- service(_.create(stubWsId, request, BranchRef.Main))
          second <- service(_.create(stubWsId, seedTreeRequest("Recreate B"), BranchRef.Main))
        } yield (first, second)
        program.assert { case (first, second) =>
          seedsByName(first) == seedsByName(second)
        }
      },

      test("update preserves surviving leaves' seedVarIds, including across a rename") {
        val program = for {
          created <- service(_.create(stubWsId, seedTreeRequest("Rename Tree"), BranchRef.Main))
          leafId   = leafIdByName(created, "Cyber Attack")
          updated <- service(_.update(stubWsId, created.id, RiskTreeUpdateRequest(
            name = "Rename Tree",
            portfolios = Seq(portfolioUpd(created, "Seed Root")),
            leaves = Seq(
              leafUpd(leafId, "Cyber Attack Renamed", "Seed Root"),
              leafUpd(leafIdByName(created, "Fraud"), "Fraud", "Seed Root")
            ),
            newPortfolios = Seq.empty,
            newLeaves = Seq.empty,
            mitigations = Nil,
            newMitigations = Nil
          ), BranchRef.Main))
        } yield (created, updated)
        program.assert { case (created, updated) =>
          val before = seedsByName(created)
          val after  = seedsByName(updated)
          after("Cyber Attack Renamed") == before("Cyber Attack") &&
            after("Fraud") == before("Fraud") &&
            updated.seedVarHighWater == created.seedVarHighWater
        }
      },

      test("create with provided seedVarIds: fixed IDs kept, auto-assignment continues above them") {
        val request = RiskTreeDefinitionRequest(
          name = "Provided Seed Tree",
          portfolios = Seq(RiskPortfolioDefinitionRequest("Seed Root", None)),
          leaves = Seq(
            leafDef("Pinned Risk", "Seed Root").copy(seedVarId = Some(5L)),
            leafDef("Auto Beta", "Seed Root"),
            leafDef("Auto Alpha", "Seed Root")
          ),
          newMitigations = Nil
        )
        val program = service(_.create(stubWsId, request, BranchRef.Main))
        program.assert { tree =>
          seedsByName(tree) == Map("Pinned Risk" -> 5L, "Auto Alpha" -> 6L, "Auto Beta" -> 7L) &&
            tree.seedVarHighWater.value == 7L
        }
      },

      test("update: a provided seedVarId clashing with a surviving leaf's ID is rejected") {
        val program = for {
          created <- service(_.create(stubWsId, seedTreeRequest("Clash Tree"), BranchRef.Main))
          clashId  = seedsByName(created)("Cyber Attack")
          exit <- service(_.update(stubWsId, created.id, RiskTreeUpdateRequest(
            name = "Clash Tree",
            portfolios = Seq(portfolioUpd(created, "Seed Root")),
            leaves = Seq(
              leafUpd(leafIdByName(created, "Cyber Attack"), "Cyber Attack", "Seed Root"),
              leafUpd(leafIdByName(created, "Fraud"), "Fraud", "Seed Root")
            ),
            newPortfolios = Seq.empty,
            newLeaves = Seq(leafDef("Usurper", "Seed Root").copy(seedVarId = Some(clashId))),
            mitigations = Nil,
            newMitigations = Nil
          ), BranchRef.Main)).exit
        } yield exit
        program.assert {
          case Exit.Failure(cause) =>
            cause.failureOption.flatMap(clientRefusals).exists(_.exists(e =>
              e.problem match
                case FieldProblem.SeedVarIdInUse(_, _) => true
                case _                                 => false))
          case Exit.Success(_) => false
        }
      },

      test("update: a stored leaf listed under portfolios is refused, and the stored tree is unchanged") {
        val program = for {
          created <- service(_.create(stubWsId, seedTreeRequest("Kind Tree"), BranchRef.Main))
          fraudId  = leafIdByName(created, "Fraud")
          exit    <- service(_.update(stubWsId, created.id, RiskTreeUpdateRequest(
            name = "Kind Tree",
            portfolios = Seq(
              portfolioUpd(created, "Seed Root"),
              RiskPortfolioUpdateRequest(id = fraudId, name = "Fraud", parentName = Some("Seed Root"))
            ),
            leaves = Seq(leafUpd(leafIdByName(created, "Cyber Attack"), "Cyber Attack", "Seed Root")),
            newPortfolios = Seq.empty,
            newLeaves = Seq(leafDef("Under Fraud", "Fraud")),
            mitigations = Nil,
            newMitigations = Nil
          ), BranchRef.Main)).exit
          after   <- service(_.getById(stubWsId, created.id, Revision.Head(BranchRef.Main)))
        } yield (created, exit, after)
        program.assert { case (created, exit, after) =>
          val refused = exit match
            case Exit.Failure(cause) =>
              cause.failureOption.flatMap(clientRefusals)
                .exists(_.exists(e => FieldProblem.code(e.problem) == ValidationErrorCode.INVALID_NODE_TYPE))
            case Exit.Success(_) => false
          refused && after.map(_._1).contains(created)
        }
      },

      test("update: a provided seedVarId may deliberately resurrect a freed ID") {
        val program = for {
          created <- service(_.create(stubWsId, seedTreeRequest("Resurrect Tree"), BranchRef.Main))
          freedId  = seedsByName(created)("Cyber Attack")
          // Delete "Cyber Attack", then re-add a leaf explicitly claiming its freed ID.
          after <- service(_.update(stubWsId, created.id, RiskTreeUpdateRequest(
            name = "Resurrect Tree",
            portfolios = Seq(portfolioUpd(created, "Seed Root")),
            leaves = Seq(leafUpd(leafIdByName(created, "Fraud"), "Fraud", "Seed Root")),
            newPortfolios = Seq.empty,
            newLeaves = Seq(leafDef("Cyber Attack Reborn", "Seed Root").copy(seedVarId = Some(freedId))),
            mitigations = Nil,
            newMitigations = Nil
          ), BranchRef.Main))
        } yield (freedId, created, after)
        program.assert { case (freedId, created, after) =>
          seedsByName(after)("Cyber Attack Reborn") == freedId &&
            after.seedVarHighWater == created.seedVarHighWater
        }
      },

      test("update: a new leaf gets highWater+1; a deleted leaf's ID is never reused") {
        val program = for {
          created <- service(_.create(stubWsId, seedTreeRequest("HighWater Tree"), BranchRef.Main))
          // Delete "Cyber Attack" (drop it), add "New Risk"
          afterDelete <- service(_.update(stubWsId, created.id, RiskTreeUpdateRequest(
            name = "HighWater Tree",
            portfolios = Seq(portfolioUpd(created, "Seed Root")),
            leaves = Seq(leafUpd(leafIdByName(created, "Fraud"), "Fraud", "Seed Root")),
            newPortfolios = Seq.empty,
            newLeaves = Seq(leafDef("New Risk", "Seed Root")),
            mitigations = Nil,
            newMitigations = Nil
          ), BranchRef.Main))
        } yield (created, afterDelete)
        program.assert { case (created, after) =>
          val freedId = seedsByName(created)("Cyber Attack")
          val newId   = seedsByName(after)("New Risk")
          newId == created.seedVarHighWater.value + 1 &&
            newId != freedId &&
            after.seedVarHighWater.value == newId
        }
      },

      // ========================================
      // Per-branch uniqueness
      // ========================================
      suite("Per-branch uniqueness")(
        test("same tree name on two branches is allowed") {
          val program = for {
            _  <- service(_.create(stubWsId, validRequest.copy(name = "Shared Name"), BranchRef.Main))
            t2 <- service(_.create(stubWsId, validRequest.copy(name = "Shared Name"), scenarioBranch))
          } yield t2
          program.assert(_.name == SafeName.SafeName("Shared Name".refineUnsafe))
        },

        test("duplicate tree name within a scenario branch is rejected") {
          val program = for {
            _    <- service(_.create(stubWsId, validRequest.copy(name = "Dup Name"), scenarioBranch))
            exit <- service(_.create(stubWsId, validRequest.copy(name = "Dup Name"), scenarioBranch)).exit
          } yield exit
          program.assert(failedWith(_, duplicateName("Dup Name")))
        },

        test("update rename to a name taken on the same branch is rejected") {
          val program = for {
            _    <- service(_.create(stubWsId, seedTreeRequest("Name A"), BranchRef.Main))
            b    <- service(_.create(stubWsId, seedTreeRequest("Name B"), BranchRef.Main))
            exit <- service(_.update(stubWsId, b.id, renameOnly(b, "Name A"), BranchRef.Main)).exit
          } yield exit
          program.assert(failedWith(_, duplicateName("Name A")))
        },

        test("update rename to a name held only on another branch is allowed") {
          val program = for {
            _       <- service(_.create(stubWsId, seedTreeRequest("Name N"), BranchRef.Main))
            t       <- service(_.create(stubWsId, seedTreeRequest("Name T"), scenarioBranch))
            renamed <- service(_.update(stubWsId, t.id, renameOnly(t, "Name N"), scenarioBranch))
          } yield renamed
          program.assert(_.name == SafeName.SafeName("Name N".refineUnsafe))
        }
      ),

      // ========================================
      // Analysis under a mitigation selection
      // ========================================
      // "Seed Root" holds "Cyber Attack" and "Fraud". `cyberControl` reaches the
      // first leaf only, so the root is reached through a descendant and "Fraud"
      // is not reached at all.
      suite("Analysis under a mitigation selection")(
        test("the mitigation-free selection answers one curve per node, naming no mitigation") {
          val program = for {
            repo    <- ZIO.service[RiskTreeRepository]
            created <- service(_.create(stubWsId, seedTreeRequest("Inherent Read"), BranchRef.Main))
            seeded  <- seedMitigations(repo, created, cyberControl(created))
            answer  <- service(_.getLECCurvesMulti(stubWsId, seeded.id,
                         List(valuation(MitigationSelection.Inherent, seeded.index.nodes.keySet)), testEntity,
                         false, BranchRef.Main, None, false))
          } yield (seeded, answer)

          program.assert { case (seeded, answer) =>
            answer.map(_.curves.keySet) == List(seeded.index.nodes.keySet) &&
              answer.flatMap(_.curves.values).forall(_.withMitigations.isEmpty)
          }
        },

        test("under the residual selection a reached node names its mitigations; an unreached one has its curve and names none") {
          val program = for {
            repo    <- ZIO.service[RiskTreeRepository]
            created <- service(_.create(stubWsId, seedTreeRequest("Residual Read"), BranchRef.Main))
            seeded  <- seedMitigations(repo, created, cyberControl(created))
            answer  <- service(_.getLECCurvesMulti(stubWsId, seeded.id,
                         List(
                           valuation(MitigationSelection.Inherent, seeded.index.nodes.keySet),
                           valuation(MitigationSelection.Residual, seeded.index.nodes.keySet)
                         ), testEntity, false, BranchRef.Main, None, false))
          } yield (seeded, answer)

          program.assert { case (seeded, answer) =>
            val List(inherent, residual) = answer.map(_.curves)
            val named = (name: String) => residual.get(leafNodeId(seeded, name)).map(_.withMitigations)
            inherent.values.forall(_.withMitigations.isEmpty) &&
              named("Cyber Attack") == Some(List(cyberControlId)) &&
              named("Fraud") == Some(Nil) &&
              residual.get(seeded.rootId).map(_.withMitigations) == Some(List(cyberControlId)) &&
              // An unreached node's curve is the same under both selections.
              residual.get(leafNodeId(seeded, "Fraud")).map(_.curve) == inherent.get(leafNodeId(seeded, "Fraud")).map(_.curve)
          }
        },

        test("an answer holds exactly the requested curves, in request order, each valuation repeating its selection") {
          val program = for {
            repo    <- ZIO.service[RiskTreeRepository]
            created <- service(_.create(stubWsId, seedTreeRequest("Requested Curves"), BranchRef.Main))
            seeded  <- seedMitigations(repo, created, cyberControl(created))
            cyber    = leafNodeId(seeded, "Cyber Attack")
            fraud    = leafNodeId(seeded, "Fraud")
            answer  <- service(_.getLECCurvesMulti(stubWsId, seeded.id,
                         List(
                           valuation(MitigationSelection.Residual, Set(cyber)),
                           valuation(MitigationSelection.Inherent, Set(seeded.rootId, fraud))
                         ), testEntity, false, BranchRef.Main, None, false))
          } yield (seeded, cyber, fraud, answer)

          program.assert { case (seeded, cyber, fraud, answer) =>
            answer.map(_.selection) == List(MitigationSelection.Residual, MitigationSelection.Inherent) &&
              answer.map(_.curves.keySet) == List(Set(cyber), Set(seeded.rootId, fraud))
          }
        },

        test("the residual selection answers what the selection of every mitigation at its whole scope answers") {
          val cap = leafCap(40000L)
          val program = for {
            repo    <- ZIO.service[RiskTreeRepository]
            created <- service(_.create(stubWsId, seedTreeRequest("Residual Equals All"), BranchRef.Main))
            seeded  <- seedMitigations(repo, created, cyberControl(created), cap)
            every    = unsafeGet(
                         MitigationSelection.create(seeded.mitigations.map(_.id -> ScopeRestriction.FullScope).toMap),
                         "selection")
            answer  <- service(_.getLECCurvesMulti(stubWsId, seeded.id,
                         List(
                           valuation(MitigationSelection.Residual, seeded.index.nodes.keySet),
                           valuation(every, seeded.index.nodes.keySet)
                         ), testEntity, false, BranchRef.Main, None, false))
          } yield answer

          program.assert { answer =>
            val List(residual, every) = answer.map(_.curves)
            residual.nonEmpty && residual == every
          }
        },

        test("curves of different valuations share their loss ticks") {
          val program = for {
            repo    <- ZIO.service[RiskTreeRepository]
            created <- service(_.create(stubWsId, seedTreeRequest("Shared Ticks"), BranchRef.Main))
            seeded  <- seedMitigations(repo, created, cyberControl(created))
            answer  <- service(_.getLECCurvesMulti(stubWsId, seeded.id,
                         List(
                           valuation(MitigationSelection.Inherent, Set(seeded.rootId)),
                           valuation(MitigationSelection.Residual, Set(leafNodeId(seeded, "Cyber Attack")))
                         ), testEntity, false, BranchRef.Main, None, false))
          } yield answer

          program.assert { answer =>
            val ticks = answer.flatMap(_.curves.values).map(_.curve.curve.map(_.loss))
            ticks.size == 2 && ticks.forall(_.nonEmpty) && ticks.distinct.size == 1
          }
        },

        test("mitigations the tree lacks are refused together across valuations, in id order") {
          val absentB = mitigationId("absent-b")
          val absentA = mitigationId("absent-a")
          val program = for {
            created <- service(_.create(stubWsId, seedTreeRequest("Absent Across Valuations"), BranchRef.Main))
            exit    <- service(_.getLECCurvesMulti(stubWsId, created.id,
                         List(
                           valuation(MitigationSelection.single(absentB), Set(created.rootId)),
                           valuation(MitigationSelection.single(absentA), Set(created.rootId))
                         ), testEntity, false, BranchRef.Main, None, false)).exit
          } yield exit

          program.map { exit =>
            val refusals = exit.causeOption.flatMap(_.failureOption).flatMap(clientRefusals)
            val expected = List(absentA, absentB).sortBy(_.value).map(id =>
              ValidationError(ErrorLocation.Field(ErrorSubject.Mitigation(id), FieldName.Id), FieldProblem.MitigationNotFound))
            assertTrue(refusals.contains(expected))
          }
        },

        test("the exceedance read answers one figure, naming the mitigations that reach the node") {
          val program = for {
            repo    <- ZIO.service[RiskTreeRepository]
            created <- service(_.create(stubWsId, seedTreeRequest("Exceedance Read"), BranchRef.Main))
            seeded  <- seedMitigations(repo, created, cyberControl(created))
            atFraud <- service(_.probOfExceedance(stubWsId, seeded.id, leafNodeId(seeded, "Fraud"), 1000L,
                         testEntity, false, BranchRef.Main, None, MitigationSelection.Residual))
            atRoot  <- service(_.probOfExceedance(stubWsId, seeded.id, seeded.rootId, 1000L,
                         testEntity, false, BranchRef.Main, None, MitigationSelection.Residual))
          } yield (atFraud, atRoot)

          program.assert { case (atFraud, atRoot) =>
            atFraud.withMitigations.isEmpty && atRoot.withMitigations == List(cyberControlId)
          }
        },

        test("a selection with a mitigation that cannot be applied is refused alike by both requests, at a node it does not reach") {
          // The factor takes the leaf's lower bound below one whole unit, which
          // the shape cannot hold.
          def unappliable(tree: RiskTree): Mitigation =
            targeted("cyber-control", s"""eq(x, node_id("${leafIdByName(tree, "Cyber Attack")}"))""",
              MitigationSpec.LeafRelative(RelativeLikelihood.Keep, RelativeSeverity.ScaleSeverity(retentionFactor(1e-12))))
          val program = for {
            repo    <- ZIO.service[RiskTreeRepository]
            created <- service(_.create(stubWsId, seedTreeRequest("Unappliable Read"), BranchRef.Main))
            seeded  <- seedMitigations(repo, created, unappliable(created))
            fraud    = leafNodeId(seeded, "Fraud")
            figure  <- service(_.probOfExceedance(stubWsId, seeded.id, fraud, 1000L,
                         testEntity, false, BranchRef.Main, None, MitigationSelection.Residual)).exit
            curve   <- service(_.getLECCurvesMulti(stubWsId, seeded.id,
                         List(valuation(MitigationSelection.Residual, Set(fraud))), testEntity,
                         false, BranchRef.Main, None, false)).exit
          } yield (figure, curve)

          program.map { case (figure, curve) =>
            val figureRefusals = figure.causeOption.flatMap(_.failureOption).flatMap(clientRefusals)
            val curveRefusals  = curve.causeOption.flatMap(_.failureOption).flatMap(clientRefusals)
            assertTrue(figureRefusals.exists(_.nonEmpty), figureRefusals == curveRefusals)
          }
        },

        test("a cap above the threshold leaves the probability unchanged and is still named") {
          // A cap moves a loss down to the cap, so a loss at or above a lower
          // threshold stays at or above it.
          val cap = leafCap(40000L)
          val program = for {
            repo     <- ZIO.service[RiskTreeRepository]
            created  <- service(_.create(stubWsId, seedTreeRequest("Cap Read"), BranchRef.Main))
            seeded   <- seedMitigations(repo, created, cap)
            leaf      = leafNodeId(seeded, "Cyber Attack")
            inherent <- service(_.probOfExceedance(stubWsId, seeded.id, leaf, 10000L,
                          testEntity, false, BranchRef.Main, None, MitigationSelection.Inherent))
            residual <- service(_.probOfExceedance(stubWsId, seeded.id, leaf, 10000L,
                          testEntity, false, BranchRef.Main, None, MitigationSelection.Residual))
          } yield (inherent, residual)

          program.assert { case (inherent, residual) =>
            residual.probability == inherent.probability &&
              inherent.withMitigations.isEmpty &&
              residual.withMitigations == List(cap.id)
          }
        },

        test("a selection naming mitigations the tree lacks is refused once per mitigation, in id order") {
          val absentB = mitigationId("absent-b")
          val absentA = mitigationId("absent-a")
          val program = for {
            created <- service(_.create(stubWsId, seedTreeRequest("Absent Read"), BranchRef.Main))
            selection = unsafeGet(
                          MitigationSelection.create(Map(
                            absentB -> ScopeRestriction.FullScope,
                            absentA -> ScopeRestriction.FullScope
                          )),
                          "selection")
            exit    <- service(_.probOfExceedance(stubWsId, created.id, created.rootId, 1000L,
                         testEntity, false, BranchRef.Main, None, selection)).exit
          } yield exit

          program.map { exit =>
            val refusals = exit.causeOption.flatMap(_.failureOption).flatMap(clientRefusals)
            val expected = List(absentA, absentB).sortBy(_.value).map(id =>
              ValidationError(ErrorLocation.Field(ErrorSubject.Mitigation(id), FieldName.Id), FieldProblem.MitigationNotFound))
            assertTrue(refusals.contains(expected))
          }
        },

        test("a mitigation-free read resolves no scope, and a mitigated read resolves once") {
          for
            asked    <- Ref.make(0)
            counting  = new MitigationScopeResolverRegistry:
                          def forWorkspace(workspaceId: WorkspaceId): UIO[MitigationScopeResolver] =
                            asked.update(_ + 1) *>
                              Ref.make(Map.empty[(TreeId, BranchRef), Vector[(CommitHash, ResolvedScopes)]])
                                .map(MitigationScopeResolverLive(_))
            env      <- (ZIO.service[RiskTreeService] <*> ZIO.service[RiskTreeRepository]).provide(
                          RiskTreeServiceLive.layer,
                          stubRepoLayer,
                          ZLayer.succeed[MitigationScopeResolverRegistry](counting),
                          TestConfigs.simulationLayer,
                          CachedResultResolverLive.layer,
                          ContentCacheRegistry.layer,
                          InvalidationHandler.live,
                          SSEHub.live,
                          TestConfigs.telemetryLayer >>> TelemetryLive.configured
                        )
            (svc, repo) = env
            created  <- svc.create(stubWsId, seedTreeRequest("No Resolution"), BranchRef.Main)
            seeded   <- seedMitigations(repo, created, cyberControl(created))
            _        <- svc.getLECCurvesMulti(stubWsId, seeded.id,
                          List(valuation(MitigationSelection.Inherent, seeded.index.nodes.keySet)), testEntity,
                          false, BranchRef.Main, None, false)
            _        <- svc.probOfExceedance(stubWsId, seeded.id, seeded.rootId, 1000L,
                          testEntity, false, BranchRef.Main, None, MitigationSelection.Inherent)
            inherent <- asked.get
            _        <- svc.getLECCurvesMulti(stubWsId, seeded.id,
                          List(
                            valuation(MitigationSelection.Residual, seeded.index.nodes.keySet),
                            valuation(MitigationSelection.single(cyberControlId), seeded.index.nodes.keySet)
                          ), testEntity, false, BranchRef.Main, None, false)
            residual <- asked.get
          yield assertTrue(inherent == 0, residual == 1)
        }
      ),

      suite("The structure read")(
        test("answers the tree with each mitigation's resolved scope and no stale override") {
          val cap = leafCap(40000L)
          val program = for {
            repo      <- ZIO.service[RiskTreeRepository]
            created   <- service(_.create(stubWsId, seedTreeRequest("Structure Read"), BranchRef.Main))
            seeded    <- seedMitigations(repo, created, cyberControl(created), cap)
            structure <- service(_.getStructure(stubWsId, seeded.id, BranchRef.Main, None))
          } yield (seeded, structure)

          program.assert { case (seeded, (tree, scopes, stale)) =>
            tree == seeded &&
              scopes.outcomes == Map(
                cyberControlId -> ScopeOutcome.Resolved(Set(leafNodeId(seeded, "Cyber Attack"))),
                cap.id          -> ScopeOutcome.Resolved(Set(leafNodeId(seeded, "Cyber Attack"), leafNodeId(seeded, "Fraud")))
              ) &&
              stale.isEmpty
          }
        },

        test("a rename leaves the scope of a mitigation naming that node unchanged") {
          val program = for {
            repo      <- ZIO.service[RiskTreeRepository]
            created   <- service(_.create(stubWsId, seedTreeRequest("Renamed Read"), BranchRef.Main))
            seeded    <- seedMitigations(repo, created, cyberControl(created))
            renamed    = RiskTreeUpdateRequest(
                           name = "Renamed Read",
                           portfolios = Seq(portfolioUpd(seeded, "Seed Root")),
                           leaves = Seq(
                             leafUpd(leafIdByName(seeded, "Cyber Attack"), "Cyber Breach", "Seed Root"),
                             leafUpd(leafIdByName(seeded, "Fraud"), "Fraud", "Seed Root")
                           ),
                           newPortfolios = Seq.empty,
                           newLeaves = Seq.empty,
                           mitigations = keptMitigations(seeded),
                           newMitigations = Nil
                         )
            _         <- service(_.update(stubWsId, seeded.id, renamed, BranchRef.Main))
            structure <- service(_.getStructure(stubWsId, seeded.id, BranchRef.Main, None))
          } yield (seeded, structure)

          program.assert { case (seeded, (_, scopes, _)) =>
            scopes.outcomes == Map(cyberControlId -> ScopeOutcome.Resolved(Set(leafNodeId(seeded, "Cyber Attack"))))
          }
        },

        test("answers the bind problems of a stored predicate the catalog no longer reads") {
          val stale = targeted("stale-control", """named_risk(x, "Fraud")""",
            MitigationSpec.LeafRelative(RelativeLikelihood.Scale(retentionFactor(0.5)), RelativeSeverity.Keep))
          val program = for {
            repo      <- ZIO.service[RiskTreeRepository]
            created   <- service(_.create(stubWsId, seedTreeRequest("Stale Read"), BranchRef.Main))
            seeded    <- seedMitigations(repo, created, stale)
            structure <- service(_.getStructure(stubWsId, seeded.id, BranchRef.Main, None))
          } yield structure

          program.assert { case (_, scopes, _) =>
            scopes.outcomes == Map(stale.id -> ScopeOutcome.Failed(NonEmptyChunk(
              BindProblem.UnknownPredicate(QuerySymbolName.Word(QueryWord.fromString("named_risk").toOption.get)))))
          }
        },

        test("fails with the tree-absent failure at a revision that lacks the tree") {
          // A scenario branch starts empty in this stub, so its head lacks a
          // tree created on main.
          val program = for {
            created  <- service(_.create(stubWsId, seedTreeRequest("Absent Structure"), BranchRef.Main))
            expected <- RiskTreeRepository.treeAbsent(stubWsId, created.id, Revision.Head(scenarioBranch)).flip
            exit     <- service(_.getStructure(stubWsId, created.id, scenarioBranch, None)).exit
          } yield (exit, expected)

          program.map((exit, expected) => assertTrue(failedWith(exit, expected)))
        }
      ),

      // ========================================
      // Mitigations through the tree write path
      // ========================================
      // The update request enumerates the mitigations as it does the nodes, so
      // a mitigation it lists is kept and one it omits is deleted (ADR-017 §4).
      // An absolute statement's base stamp is computed here, from its anchor
      // leaf, which the repository-level MitigationPersistenceItSpec cannot see.
      suite("Mitigations through the tree write path")(
        test("create starts a tree with no mitigations when it submits none") {
          service(_.create(stubWsId, validRequest, BranchRef.Main)).assert(_.mitigations.isEmpty)
        },

        test("create stores a submitted mitigation under a minted id") {
          val request = seedTreeRequest("Create With").copy(newMitigations = Seq(halveAllDef("halve-all")))
          service(_.create(stubWsId, request, BranchRef.Main)).assert { tree =>
            tree.mitigations.map(_.name.value) == Seq("halve-all") &&
              tree.mitigations.map(_.spec) == Seq(halveAll)
          }
        },

        test("create refuses an absolute statement at its anchor, because a create has no stored leaf") {
          val anchor  = "01H0R8Z3F5J2N4R8Z3F5J2N4R8"
          val request = seedTreeRequest("Create Absolute").copy(newMitigations = Seq(pinDef("pin", anchor)))
          service(_.create(stubWsId, request, BranchRef.Main)).exit.map { exit =>
            val subject = ErrorSubject.mitigationAtIndex(SubmittedMitigations.NewMitigations, 0)
            assertTrue(exit.causeOption.flatMap(_.failureOption).flatMap(clientRefusals).exists(_.contains(
              ValidationError(ErrorLocation.Field(subject, FieldName.Anchor), FieldProblem.AnchorNotInTree))))
          }
        },

        test("update keeps the mitigations it lists") {
          val program = for {
            repo    <- ZIO.service[RiskTreeRepository]
            created <- service(_.create(stubWsId, seedTreeRequest("Keep Listed"), BranchRef.Main))
            seeded  <- seedMitigations(repo, created, mitigation("cyber-control"), mitigation("flood-control"))
            updated <- service(_.update(stubWsId, seeded.id, renameOnly(seeded, "Kept"), BranchRef.Main))
            reread  <- service(_.getById(stubWsId, seeded.id, Revision.Head(BranchRef.Main)))
          } yield (seeded, updated, reread)

          program.assert { case (seeded, updated, reread) =>
            updated.mitigations.toSet == seeded.mitigations.toSet &&
              updated.name == SafeName.SafeName("Kept".refineUnsafe) &&
              reread.exists((t, _) => t.mitigations.toSet == seeded.mitigations.toSet)
          }
        },

        test("update deletes a mitigation it omits") {
          val program = for {
            repo    <- ZIO.service[RiskTreeRepository]
            created <- service(_.create(stubWsId, seedTreeRequest("Omit One"), BranchRef.Main))
            seeded  <- seedMitigations(repo, created, mitigation("cyber-control"), mitigation("flood-control"))
            request  = renameOnly(seeded, "Omit One").copy(
                         mitigations = keptMitigations(seeded).filter(_.name == "cyber-control"))
            updated <- service(_.update(stubWsId, seeded.id, request, BranchRef.Main))
          } yield updated

          program.assert(_.mitigations.map(_.name.value) == Seq("cyber-control"))
        },

        test("an update that deletes a node keeps a mitigation it lists") {
          val program = for {
            repo    <- ZIO.service[RiskTreeRepository]
            created <- service(_.create(stubWsId, seedTreeRequest("Node Drop"), BranchRef.Main))
            seeded  <- seedMitigations(repo, created, mitigation("surviving-control"))
            updated <- service(_.update(stubWsId, seeded.id, dropFraud(seeded), BranchRef.Main))
          } yield updated

          program.assert { updated =>
            !updated.nodes.exists(_.name.value == "Fraud") &&
              updated.mitigations.map(_.name.value) == Seq("surviving-control")
          }
        },

        test("update refuses a kept entry naming no stored mitigation, at that entry's id") {
          val unknown = mitigation("never-stored")
          val program = for {
            created <- service(_.create(stubWsId, seedTreeRequest("Unknown Kept"), BranchRef.Main))
            request  = renameOnly(created, "Unknown Kept").copy(
                         mitigations = Seq(MitigationUpdateRequest.fromMitigation(unknown)))
            exit    <- service(_.update(stubWsId, created.id, request, BranchRef.Main)).exit
          } yield exit

          program.map { exit =>
            assertTrue(exit.causeOption.flatMap(_.failureOption).flatMap(clientRefusals).exists(_.contains(
              ValidationError(
                ErrorLocation.Field(ErrorSubject.Mitigation(unknown.id), FieldName.Id),
                FieldProblem.StoredMitigationNotInTree))))
          }
        },

        test("a new absolute statement is stamped with its anchor leaf as the update builds it") {
          val program = for {
            created <- service(_.create(stubWsId, seedTreeRequest("New Absolute"), BranchRef.Main))
            request  = renameOnly(created, "New Absolute").copy(
                         newMitigations = Seq(pinDef("pin", leafIdByName(created, "Cyber Attack"))))
            updated <- service(_.update(stubWsId, created.id, request, BranchRef.Main))
          } yield updated

          program.assert { updated =>
            stampOf(updated, "pin") == Some(ContentHashIndex.hashOf(leafNamed(updated, "Cyber Attack"))) &&
              MitigationStaleness.staleOverrides(updated).isEmpty
          }
        },

        test("an unchanged kept absolute statement keeps its stamp, so editing its leaf reports it stale") {
          val program = for {
            repo    <- ZIO.service[RiskTreeRepository]
            created <- service(_.create(stubWsId, seedTreeRequest("Keep Stamp"), BranchRef.Main))
            seeded  <- seedMitigations(repo, created, pin(created, "pin", "Cyber Attack"))
            updated <- service(_.update(stubWsId, seeded.id, reEstimateCyber(seeded, keptMitigations(seeded)), BranchRef.Main))
          } yield (seeded, updated)

          program.assert { case (seeded, updated) =>
            stampOf(updated, "pin") == stampOf(seeded, "pin") &&
              MitigationStaleness.staleOverrides(updated) == Set(mitigationId("pin"))
          }
        },

        test("Restamp re-stamps a kept absolute statement to its anchor leaf as the update builds it") {
          val program = for {
            repo    <- ZIO.service[RiskTreeRepository]
            created <- service(_.create(stubWsId, seedTreeRequest("Restamp"), BranchRef.Main))
            seeded  <- seedMitigations(repo, created, pin(created, "pin", "Cyber Attack"))
            updated <- service(_.update(stubWsId, seeded.id,
                         reEstimateCyber(seeded, keptMitigations(seeded).map(restamped)), BranchRef.Main))
          } yield updated

          program.assert { updated =>
            stampOf(updated, "pin") == Some(ContentHashIndex.hashOf(leafNamed(updated, "Cyber Attack"))) &&
              MitigationStaleness.staleOverrides(updated).isEmpty
          }
        },

        test("an absolute statement whose anchor leaf the update deletes is stamped from the stored leaf") {
          val program = for {
            repo    <- ZIO.service[RiskTreeRepository]
            created <- service(_.create(stubWsId, seedTreeRequest("Deleted Anchor"), BranchRef.Main))
            seeded  <- seedMitigations(repo, created, pin(created, "pin", "Fraud"))
            request  = dropFraud(seeded).copy(mitigations = keptMitigations(seeded).map(restamped))
            updated <- service(_.update(stubWsId, seeded.id, request, BranchRef.Main))
          } yield (seeded, updated)

          program.assert { case (seeded, updated) =>
            stampOf(updated, "pin") == Some(ContentHashIndex.hashOf(leafNamed(seeded, "Fraud"))) &&
              MitigationStaleness.staleOverrides(updated).isEmpty
          }
        }
      ),

      revertSuite
    ).provide(
      RiskTreeServiceLive.layer,
      stubRepoLayer,
      TestConfigs.simulationLayer,
      CachedResultResolverLive.layer,
      ContentCacheRegistry.layer,
      MitigationScopeResolverRegistry.layer,
      InvalidationHandler.live,
      SSEHub.live,
      // Telemetry layers require TelemetryConfig
      TestConfigs.telemetryLayer >>> TelemetryLive.configured
    ) @@ TestAspect.sequential @@ TestAspect.withLiveClock @@ TestAspect.withLiveRandom
}
