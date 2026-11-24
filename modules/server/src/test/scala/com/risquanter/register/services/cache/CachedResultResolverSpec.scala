package com.risquanter.register.services.cache

import zio.*
import zio.test.*
import io.github.iltotore.iron.*
import com.risquanter.register.configs.{SimulationConfig, TestConfigs}
import com.risquanter.register.telemetry.TelemetryLive
import com.risquanter.register.domain.data.{RiskNode, RiskLeaf, RiskPortfolio, RiskTree, Mitigation, MitigationTarget, MitigationSpec, MitigationPrecedence, TargetingPredicate, ResultTransformSpec, RelativeLikelihood, RelativeSeverity, MitigationSelection}
import com.risquanter.register.mitigation.MitigationApplication
import com.risquanter.register.simulation.LossDistribution
import com.risquanter.register.domain.data.iron.{SafeId, SafeName, TreeId, NodeId, SeedEntityId, MitigationId, ValidationUtil}
import com.risquanter.register.domain.errors.{ErrorLocation, ErrorSubject, Failure, FieldName, FieldProblem, PeerZone, TrustZone, ValidationError}
import com.risquanter.register.testutil.TestHelpers.*

/** Content-addressed resolver: cache-aside, per-workspace isolation, leaf-only caching, orphan semantics, and the ADR-034 F mitigation fold. */
object CachedResultResolverSpec extends ZIOSpecDefault {

  /** Transform parameters are fixtures here, so one location stands for all:
    * each refinement succeeds and no test reads where a refusal would report. */
  private val paramAt: ErrorLocation = ErrorLocation.requestField(FieldName.Mitigations)

  private val testEntity: SeedEntityId.SeedEntityId = SeedEntityId.fromLong(1L).toOption.get

  // Test fixture: Simple risk tree for testing (flat node format)
  private val rootIdStr  = safeId("root").value.toString
  private val risk1IdStr = safeId("risk1").value.toString
  private val risk2IdStr = safeId("risk2").value.toString

  val risk1Leaf = unsafeGet(RiskLeaf.create(subject = ErrorSubject.Request,
    id = risk1IdStr,
    name = "Risk 1",
    probability = 0.1,
    shape = lognormalShape(10000L, 50000L),
    parentId = Some(nodeId("root")),
    seedVarId = 1L
  ), "leaf")

  val risk2Leaf = unsafeGet(RiskLeaf.create(subject = ErrorSubject.Request,
    id = risk2IdStr,
    name = "Risk 2",
    probability = 0.2,
    shape = lognormalShape(5000L, 20000L),
    parentId = Some(nodeId("root")),
    seedVarId = 2L
  ), "leaf")

  val rootNode: RiskNode = unsafeGet(RiskPortfolio.createFromStrings(subject = ErrorSubject.Request,
    id = rootIdStr,
    name = "Root Portfolio",
    childIds = Vector(risk1IdStr, risk2IdStr),
    parentId = None
  ), "portfolio")

  val allNodes = Seq(rootNode, risk1Leaf, risk2Leaf)
  val rootId = nodeId("root")
  val risk1Id = nodeId("risk1")
  val risk2Id = nodeId("risk2")

  // Create test RiskTree
  val testTreeId: TreeId = treeId("test-tree")
  val testTree = unsafeGet(
    RiskTree.fromNodes(
      id = testTreeId,
      name = SafeName.SafeName("Test Tree".refineUnsafe),
      nodes = allNodes,
      rootId = rootId,
      seedVarHighWater = None,
      mitigations =Nil
    ),
    "Test fixture has invalid RiskTree"
  )

  // Content-hash keys are derived from leaf content, not node identity
  val risk1Key = ContentHashIndex.hashOf(risk1Leaf)
  val risk2Key = ContentHashIndex.hashOf(risk2Leaf)

  // ── Mitigation fixtures ──────────────────────────────────────────────
  // Targeting resolves server-side, so each test supplies the resolved scope
  // explicitly via `scopes(...)`; the predicate here is a well-formed stand-in.
  private val pred: MitigationTarget =
    MitigationTarget.Predicate(TargetingPredicate.create("leaf(x)", ErrorSubject.Request).toEither.toOption.get)

  private def mitName(s: String): SafeName.SafeName = SafeName.fromString(s).toOption.get

  private def scopes(pairs: (Mitigation, Set[NodeId])*): Map[MitigationId, Set[NodeId]] =
    pairs.iterator.map { case (m, ns) => m.id -> ns }.toMap

  private def treeWith(mits: Mitigation*): RiskTree = unsafeGet(
    RiskTree.fromNodes(
      id = testTreeId,
      name = SafeName.SafeName("Test Tree".refineUnsafe),
      nodes = allNodes,
      rootId = rootId,
      seedVarHighWater = None,
      mitigations =mits.toList
    ),
    "Mitigated fixture has invalid RiskTree"
  )

  private def resultCap(label: String, cap: Long,
                        precedence: MitigationPrecedence = MitigationPrecedence.default): Mitigation =
    Mitigation.create(
      mitigationId(label), mitName(label), pred,
      resultStage(ResultTransformSpec.CapLosses(ValidationUtil.refineLossCap(cap, paramAt).toOption.get)),
      precedence).toEither.toOption.get

  private def leafScaleSeverity(label: String, factor: Double): Mitigation =
    Mitigation.create(
      mitigationId(label), mitName(label), pred,
      MitigationSpec.LeafRelative(
        RelativeLikelihood.Keep,
        RelativeSeverity.ScaleSeverity(ValidationUtil.refineRetentionFactor(factor, paramAt).toOption.get)),
      MitigationPrecedence.default).toEither.toOption.get

  // Test layer with all dependencies
  val testLayer: ZLayer[Any, Throwable, CachedResultResolver & ContentCacheRegistry] =
    ZLayer.make[CachedResultResolver & ContentCacheRegistry](
      ContentCacheRegistry.layer,
      ZLayer.succeed(TestConfigs.simulation),
      TestConfigs.telemetryLayer >>> TelemetryLive.configured,
      CachedResultResolverLive.layer
    )

  def spec = suite("CachedResultResolverSpec")(

    suite("ensureCached - content-addressed cache behavior")(

      test("cache miss: simulates and caches the identity-free content under the content hash") {
        for {
          resolver   <- ZIO.service[CachedResultResolver]
          caches     <- ZIO.service[ContentCacheRegistry]
          cache      <- caches.forWorkspace(testEntity)

          // Verify cache is empty initially
          initialCached <- cache.get(risk1Key)
          _ <- ZIO.succeed(assertTrue(initialCached.isEmpty))

          // Call ensureCached - should simulate
          result <- resolver.ensureCached(testTree, risk1Id, testEntity, selection = MitigationSelection.Inherent, resolvedScopes = Map.empty)

          // Verify result carries the requested node's identity
          _ <- ZIO.succeed(assertTrue(result.nodeId == risk1Id))

          // Verify content is now cached under the leaf's content hash
          cachedResult <- cache.get(risk1Key)
        } yield assertTrue(
          cachedResult.isDefined,
          // Cached value is identity-free: same outcomes, no node ID anywhere
          cachedResult.get.outcomes.outcomes == result.outcomes
        )
      },

      test("cache hit: returns cached content and counts a hit") {
        for {
          resolver   <- ZIO.service[CachedResultResolver]
          caches     <- ZIO.service[ContentCacheRegistry]
          cache      <- caches.forWorkspace(testEntity)

          // First call: simulate and cache
          firstResult  <- resolver.ensureCached(testTree, risk1Id, testEntity, selection = MitigationSelection.Inherent, resolvedScopes = Map.empty)
          statsBefore  <- cache.stats

          // Second call: served from cache
          secondResult <- resolver.ensureCached(testTree, risk1Id, testEntity, selection = MitigationSelection.Inherent, resolvedScopes = Map.empty)
          statsAfter   <- cache.stats
        } yield assertTrue(
          firstResult.outcomes == secondResult.outcomes,
          firstResult.nodeId == secondResult.nodeId,
          statsAfter.hits > statsBefore.hits
        )
      },

      test("simulates portfolio by aggregating children — portfolio results are never cached") {
        for {
          resolver   <- ZIO.service[CachedResultResolver]
          caches     <- ZIO.service[ContentCacheRegistry]
          cache      <- caches.forWorkspace(testEntity)

          risk1Result <- resolver.ensureCached(testTree, risk1Id, testEntity, selection = MitigationSelection.Inherent, resolvedScopes = Map.empty)
          risk2Result <- resolver.ensureCached(testTree, risk2Id, testEntity, selection = MitigationSelection.Inherent, resolvedScopes = Map.empty)
          rootResult  <- resolver.ensureCached(testTree, rootId, testEntity, selection = MitigationSelection.Inherent, resolvedScopes = Map.empty)
          allTrialIds  = risk1Result.outcomes.keySet ++ risk2Result.outcomes.keySet
          stats       <- cache.stats
        } yield assertTrue(
          rootResult.nodeId == rootId,
          // Deterministic seeds: both leaves fire in at least one trial
          allTrialIds.nonEmpty,
          // Every trial in either child: root outcome = pointwise sum (missing = 0)
          allTrialIds.forall { t =>
            rootResult.outcomes.getOrElse(t, 0L) ==
              risk1Result.outcomes.getOrElse(t, 0L) +
              risk2Result.outcomes.getOrElse(t, 0L)
          },
          // Only the two leaf entries exist — portfolios are never cached
          stats.entries == 2
        )
      },

      test("param edit strands the old entry (orphan) and the new content misses the old key") {
        // Same leaf identity, changed probability → different content hash
        val editedLeaf = unsafeGet(RiskLeaf.create(subject = ErrorSubject.Request,
          id = risk1IdStr,
          name = "Risk 1",
          probability = 0.6,
          shape = lognormalShape(10000L, 50000L),
          parentId = Some(nodeId("root")),
          seedVarId = 1L
        ), "leaf")
        val editedTree = unsafeGet(
          RiskTree.fromNodes(
            id = testTreeId,
            name = SafeName.SafeName("Test Tree".refineUnsafe),
            nodes = Seq(rootNode, editedLeaf, risk2Leaf),
            rootId = rootId,
            seedVarHighWater = None,
            mitigations =Nil
          ),
          "Edited fixture has invalid RiskTree"
        )
        val editedKey = ContentHashIndex.hashOf(editedLeaf)

        for {
          resolver   <- ZIO.service[CachedResultResolver]
          caches     <- ZIO.service[ContentCacheRegistry]
          cache      <- caches.forWorkspace(testEntity)

          // Original content cached under its hash
          _         <- resolver.ensureCached(testTree, risk1Id, testEntity, selection = MitigationSelection.Inherent, resolvedScopes = Map.empty)
          origEntry <- cache.get(risk1Key)

          // Edited content: different key ⇒ MISS ⇒ fresh simulation
          statsBefore <- cache.stats
          edited      <- resolver.ensureCached(editedTree, risk1Id, testEntity, selection = MitigationSelection.Inherent, resolvedScopes = Map.empty)
          statsAfter  <- cache.stats

          // Old entry still present but unreachable from the edited tree (orphan)
          orphan   <- cache.get(risk1Key)
          newEntry <- cache.get(editedKey)
        } yield assertTrue(
          editedKey != risk1Key,
          origEntry.isDefined,
          statsAfter.misses > statsBefore.misses,
          orphan.isDefined,   // stranded — eviction's job, never served for edited content
          newEntry.isDefined,
          // The edited simulation really used the new params — figures differ
          edited.outcomes != origEntry.get.outcomes.outcomes
        )
      },

      test("content-identical leaves in different trees share one cache entry") {
        // Same leaf content under a different tree/name → same content hash
        val otherTree = unsafeGet(
          RiskTree.fromNodes(
            id = treeId("other-tree"),
            name = SafeName.SafeName("Other Tree".refineUnsafe),
            nodes = Seq(
              unsafeGet(RiskPortfolio.createFromStrings(subject = ErrorSubject.Request,
                id = rootIdStr,
                name = "Other Root",
                childIds = Vector(risk1IdStr),
                parentId = None
              ), "portfolio"),
              risk1Leaf
            ),
            rootId = rootId,
            seedVarHighWater = None,
            mitigations =Nil
          ),
          "Other fixture has invalid RiskTree"
        )

        for {
          resolver   <- ZIO.service[CachedResultResolver]
          caches     <- ZIO.service[ContentCacheRegistry]
          cache      <- caches.forWorkspace(testEntity)

          first       <- resolver.ensureCached(testTree, risk1Id, testEntity, selection = MitigationSelection.Inherent, resolvedScopes = Map.empty)
          statsBefore <- cache.stats
          second      <- resolver.ensureCached(otherTree, risk1Id, testEntity, selection = MitigationSelection.Inherent, resolvedScopes = Map.empty)
          statsAfter  <- cache.stats
        } yield assertTrue(
          // Cross-tree hit: figures identical, no second entry created
          first.outcomes == second.outcomes,
          statsAfter.hits > statsBefore.hits,
          statsAfter.entries == statsBefore.entries
        )
      }
    ),

    suite("ensureCachedAll - batch operations")(

      test("caches multiple nodes in one call") {
        for {
          resolver   <- ZIO.service[CachedResultResolver]
          caches     <- ZIO.service[ContentCacheRegistry]
          cache      <- caches.forWorkspace(testEntity)

          // Call with multiple node IDs
          results <- resolver.ensureCachedAll(testTree, Set(risk1Id, risk2Id), testEntity, selection = MitigationSelection.Inherent, resolvedScopes = Map.empty)

          // Verify all are now cached under their content hashes
          cached1 <- cache.get(risk1Key)
          cached2 <- cache.get(risk2Key)
        } yield assertTrue(
          // Verify all results returned
          results.size == 2,
          results.contains(risk1Id),
          results.contains(risk2Id),
          cached1.isDefined,
          cached2.isDefined
        )
      },

      test("handles empty set") {
        for {
          resolver <- ZIO.service[CachedResultResolver]
          results <- resolver.ensureCachedAll(testTree, Set.empty, testEntity, selection = MitigationSelection.Inherent, resolvedScopes = Map.empty)
        } yield assertTrue(results.isEmpty)
      },

      test("mix of cached and uncached nodes") {
        for {
          resolver <- ZIO.service[CachedResultResolver]

          // Pre-cache risk1
          _ <- resolver.ensureCached(testTree, risk1Id, testEntity, selection = MitigationSelection.Inherent, resolvedScopes = Map.empty)

          // Call with both cached and uncached
          results <- resolver.ensureCachedAll(testTree, Set(risk1Id, risk2Id), testEntity, selection = MitigationSelection.Inherent, resolvedScopes = Map.empty)

        } yield assertTrue(
          // Verify both returned
          results.size == 2,
          results.contains(risk1Id),
          results.contains(risk2Id)
        )
      }
    ),

    suite("workspace isolation")(

      test("different seedEntityIds resolve to separate caches") {
        val otherEntity: SeedEntityId.SeedEntityId = SeedEntityId.fromLong(2L).toOption.get
        for {
          resolver   <- ZIO.service[CachedResultResolver]
          caches     <- ZIO.service[ContentCacheRegistry]

          _      <- resolver.ensureCached(testTree, risk1Id, testEntity, selection = MitigationSelection.Inherent, resolvedScopes = Map.empty)
          cacheB <- caches.forWorkspace(otherEntity)
          // Workspace B never simulated anything: same content hash, no entry
          crossHit <- cacheB.get(risk1Key)
        } yield assertTrue(crossHit.isEmpty)
      }
    ),

    suite("error handling")(

      test("a node the tree's index does not hold is Rejected at Service") {
        val invalidId = nodeId("nonexistent")

        for {
          resolver <- ZIO.service[CachedResultResolver]
          result   <- resolver.ensureCached(testTree, invalidId, testEntity, selection = MitigationSelection.Inherent, resolvedScopes = Map.empty).flip
        } yield assertTrue(
          result == Failure.rejected(TrustZone.Service, NonEmptyChunk(ValidationError(
            ErrorLocation.nodeField(invalidId, FieldName.Id), FieldProblem.NodeNotInIndex)), Nil)
        )
      },

      test("a portfolio whose children's losses overflow when summed is Rejected at the store's zone") {
        // Both leaves occur in every trial and each loses about 4.8e18, so
        // every trial's sum passes Long.MaxValue (about 9.22e18).
        def hugeLeaf(id: String, seedVarId: Long): RiskNode = unsafeGet(RiskLeaf.create(subject = ErrorSubject.Request,
          id = safeId(id).value.toString,
          name = id,
          probability = 1.0,
          shape = lognormalShape(4_700_000_000_000_000_000L, 5_000_000_000_000_000_000L),
          parentId = Some(nodeId("hugeRoot")),
          seedVarId = seedVarId
        ), "leaf")
        val hugeRootId = nodeId("hugeRoot")
        val hugeRoot: RiskNode = unsafeGet(RiskPortfolio.createFromStrings(subject = ErrorSubject.Request,
          id = safeId("hugeRoot").value.toString,
          name = "Huge Root",
          childIds = Vector(safeId("huge1").value.toString, safeId("huge2").value.toString),
          parentId = None
        ), "portfolio")
        val hugeTree = unsafeGet(
          RiskTree.fromNodes(
            id = treeId("huge-tree"),
            name = SafeName.SafeName("Huge Tree".refineUnsafe),
            nodes = Seq(hugeRoot, hugeLeaf("huge1", 1L), hugeLeaf("huge2", 2L)),
            rootId = hugeRootId,
            seedVarHighWater = None,
            mitigations = Nil
          ),
          "Overflow fixture has invalid RiskTree"
        )

        for {
          resolver <- ZIO.service[CachedResultResolver]
          result   <- resolver.ensureCached(hugeTree, hugeRootId, testEntity, selection = MitigationSelection.Inherent, resolvedScopes = Map.empty).flip
        } yield assertTrue(
          result == Failure.rejected(TrustZone.Peer(PeerZone.Store), NonEmptyChunk(ValidationError(
            ErrorLocation.nodeField(hugeRootId, FieldName.AggregatedLoss), FieldProblem.AggregatedLossOverflow)), Nil)
        )
      }
    ),

    suite("telemetry verification")(

      test("records simulation on cache miss") {
        // Note: This is a basic test. Full telemetry testing would require
        // test doubles or inspecting the telemetry backend.
        for {
          resolver <- ZIO.service[CachedResultResolver]

          // This should trigger simulation and record metrics
          _ <- resolver.ensureCached(testTree, risk1Id, testEntity, selection = MitigationSelection.Inherent, resolvedScopes = Map.empty)

          // Telemetry is recorded through the layer this suite provides, which
          // exports to the process's own output rather than to a collector this
          // test can read back, so nothing asserts on the spans or metrics.
        } yield assertCompletes
      }
    ),

    suite("mitigation edge-fold (ADR-034)")(

      test("un-mitigated: a tree carrying a mitigation still resolves raw under selection Inherent, no layer applied") {
        val cap = resultCap("cap-root", 1L)   // would bind hard if applied
        val tree = treeWith(cap)
        for {
          resolver <- ZIO.service[CachedResultResolver]
          raw  <- resolver.ensureCached(testTree, rootId, testEntity, selection = MitigationSelection.Inherent, resolvedScopes = Map.empty)  // mitigation-free tree
          none <- resolver.ensureCached(tree, rootId, testEntity, selection = MitigationSelection.Inherent, resolvedScopes = Map.empty)      // mitigation present, selection Inherent
        } yield assertTrue(
          // The layer is empty, and an empty layer leaves the figures unchanged.
          none.applied.isEmpty,
          none.trials eq none.source,
          // Byte-identical to the mitigation-free resolution
          none.outcomes == raw.outcomes,
          none.nodeId == rootId
        )
      },

      test("ResultStage cap on a leaf: caps that leaf's outcomes; an unscoped leaf is identity") {
        for {
          resolver <- ZIO.service[CachedResultResolver]
          raw   <- resolver.ensureCached(testTree, risk1Id, testEntity, selection = MitigationSelection.Inherent, resolvedScopes = Map.empty)
          rawMax = raw.outcomes.values.maxOption.getOrElse(2L)
          cap    = math.max(1L, rawMax / 2)      // derived from the raw run → guaranteed to bind
          m      = resultCap("cap-leaf", cap)
          tree   = treeWith(m)
          mit   <- resolver.ensureCached(tree, risk1Id, testEntity, selection = MitigationSelection.Residual, resolvedScopes =scopes(m -> Set(risk1Id)))
          raw2  <- resolver.ensureCached(tree, risk2Id, testEntity, selection = MitigationSelection.Inherent, resolvedScopes = Map.empty)
          mit2  <- resolver.ensureCached(tree, risk2Id, testEntity, selection = MitigationSelection.Residual, resolvedScopes =scopes(m -> Set(risk1Id)))
        } yield assertTrue(
          // Every trial: mitigated = min(raw, cap)
          raw.outcomes.forall { case (t, loss) => mit.outcomes.getOrElse(t, 0L) == math.min(loss, cap) },
          mit.outcomes.values.forall(_ <= cap),
          mit.outcomes != raw.outcomes,          // the cap bound
          // identity for a leaf the mitigation does not scope
          mit2.outcomes == raw2.outcomes
        )
      },

      test("ResultStage cap on a portfolio: raw aggregate = sum(children); mitigated = cap(sum), children kept") {
        for {
          resolver <- ZIO.service[CachedResultResolver]
          rawRoot <- resolver.ensureCached(testTree, rootId, testEntity, selection = MitigationSelection.Inherent, resolvedScopes = Map.empty)
          raw1    <- resolver.ensureCached(testTree, risk1Id, testEntity, selection = MitigationSelection.Inherent, resolvedScopes = Map.empty)
          raw2    <- resolver.ensureCached(testTree, risk2Id, testEntity, selection = MitigationSelection.Inherent, resolvedScopes = Map.empty)
          rawMax   = rawRoot.outcomes.values.maxOption.getOrElse(2L)
          cap      = math.max(1L, rawMax / 2)
          m        = resultCap("cap-root", cap)
          tree     = treeWith(m)
          mitRoot <- resolver.ensureCached(tree, rootId, testEntity, selection = MitigationSelection.Residual, resolvedScopes =scopes(m -> Set(rootId)))
        } yield assertTrue(
          // Raw aggregate stays the pristine commutative sum of children (ADR-034 Decision 3)
          rawRoot.applied.isEmpty,
          rawRoot.outcomes.forall { case (t, loss) =>
            loss == raw1.outcomes.getOrElse(t, 0L) + raw2.outcomes.getOrElse(t, 0L)
          },
          // Mitigated aggregate = f_P applied to the combined (here raw) total
          rawRoot.outcomes.forall { case (t, loss) =>
            mitRoot.outcomes.getOrElse(t, 0L) == math.min(loss, cap)
          },
          mitRoot.outcomes.values.forall(_ <= cap),
          mitRoot.outcomes != rawRoot.outcomes,
          // The layer is carried as a record, with the aggregate it was applied
          // to kept beside it.
          mitRoot.applied.map(_.mitigationId) == List(m.id),
          mitRoot.source.outcomes == rawRoot.outcomes,
          !(mitRoot.trials eq mitRoot.source)
        )
      },

      test("compositional fold: caps on a child and its ancestor compose by position, order-independent") {
        for {
          resolver <- ZIO.service[CachedResultResolver]
          raw1    <- resolver.ensureCached(testTree, risk1Id, testEntity, selection = MitigationSelection.Inherent, resolvedScopes = Map.empty)
          raw2    <- resolver.ensureCached(testTree, risk2Id, testEntity, selection = MitigationSelection.Inherent, resolvedScopes = Map.empty)
          rawRoot <- resolver.ensureCached(testTree, rootId, testEntity, selection = MitigationSelection.Inherent, resolvedScopes = Map.empty)
          capChild = math.max(1L, raw1.outcomes.values.maxOption.getOrElse(2L) / 2)
          capRoot  = math.max(1L, rawRoot.outcomes.values.maxOption.getOrElse(2L) * 2 / 3)
          mc       = resultCap("cap-child", capChild)
          mr       = resultCap("cap-root", capRoot)
          treeAB   = treeWith(mc, mr)
          treeBA   = treeWith(mr, mc)
          sel      = scopes(mc -> Set(risk1Id), mr -> Set(rootId))
          rootAB  <- resolver.ensureCached(treeAB, rootId, testEntity, selection = MitigationSelection.Residual, resolvedScopes =sel)
          rootBA  <- resolver.ensureCached(treeBA, rootId, testEntity, selection = MitigationSelection.Residual, resolvedScopes =sel)
        } yield assertTrue(
          // Authoring order of the two mitigations does not change the result
          rootAB.outcomes == rootBA.outcomes,
          // Positional fold: cap the child first, add the untouched sibling, then cap the total
          (raw1.outcomes.keySet ++ raw2.outcomes.keySet).forall { t =>
            rootAB.outcomes.getOrElse(t, 0L) ==
              math.min(math.min(raw1.outcomes.getOrElse(t, 0L), capChild) + raw2.outcomes.getOrElse(t, 0L), capRoot)
          },
          rootAB.applied.map(_.mitigationId) == List(mr.id)
        )
      },

      test("a selection binding only below the root leaves the root's layer empty while changing its figures") {
        for {
          resolver <- ZIO.service[CachedResultResolver]
          raw1    <- resolver.ensureCached(testTree, risk1Id, testEntity, selection = MitigationSelection.Inherent, resolvedScopes = Map.empty)
          rawRoot <- resolver.ensureCached(testTree, rootId, testEntity, selection = MitigationSelection.Inherent, resolvedScopes = Map.empty)
          capChild = math.max(1L, raw1.outcomes.values.maxOption.getOrElse(2L) / 2)
          mc       = resultCap("cap-child", capChild)
          tree     = treeWith(mc)
          mitRoot <- resolver.ensureCached(tree, rootId, testEntity, selection = MitigationSelection.Residual, resolvedScopes = scopes(mc -> Set(risk1Id)))
        } yield assertTrue(
          // Nothing binds at the root, so its own layer is empty and `source`
          // equals `trials` by reference.
          mitRoot.applied.isEmpty,
          mitRoot.trials eq mitRoot.source,
          // The figures still differ from the un-mitigated reading: `source` is
          // the combine of the mitigated children, not the raw aggregate.
          mitRoot.outcomes != rawRoot.outcomes
        )
      },

      test("LeafStage mitigation changes the leaf's cache key and figures; the raw entry is untouched") {
        val scale = leafScaleSeverity("scale-leaf", 0.5)
        val tree  = treeWith(scale)
        val effTree = effectiveTreeFor(tree, scale)
        val effKey  = ContentHashIndex.hashOf(effTree.index.nodes(risk1Id).asInstanceOf[RiskLeaf])
        for {
          resolver   <- ZIO.service[CachedResultResolver]
          caches     <- ZIO.service[ContentCacheRegistry]
          cache      <- caches.forWorkspace(testEntity)
          raw   <- resolver.ensureCached(testTree, risk1Id, testEntity, selection = MitigationSelection.Inherent, resolvedScopes = Map.empty)
          mit   <- resolver.ensureCached(tree, risk1Id, testEntity, selection = MitigationSelection.Residual, resolvedScopes =scopes(scale -> Set(risk1Id)))
          rawEntry <- cache.get(risk1Key)
          effEntry <- cache.get(effKey)
        } yield assertTrue(
          effKey != risk1Key,             // param-stage changed the content hash
          mit.outcomes != raw.outcomes,   // and the simulated figures
          rawEntry.isDefined,             // raw entry present and untouched
          effEntry.isDefined              // mitigated entry cached under the new key
        )
      }
    )

  ).provide(testLayer) @@ TestAspect.sequential

  /** The effective (param-stage-baked) tree for one LeafStage mitigation scoping
    * `risk1`, used to derive the mitigated leaf's content hash. */
  private def effectiveTreeFor(tree: RiskTree, m: Mitigation): RiskTree =
    MitigationApplication
      .effectiveTree(tree, MitigationSelection.Residual, scopes(m -> Set(risk1Id)))
      .toEither.toOption.get
}
