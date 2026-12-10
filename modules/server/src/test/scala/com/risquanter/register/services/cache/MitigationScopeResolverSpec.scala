package com.risquanter.register.services.cache

import zio.*
import zio.test.*
import io.github.iltotore.iron.autoRefine

import com.risquanter.register.domain.data.{
  RiskTree, RiskLeaf, RiskPortfolio, RiskNode,
  Mitigation, MitigationTarget, MitigationSpec, MitigationPrecedence, TargetingPredicate,
  RelativeLikelihood, RelativeSeverity, ResultTransformSpec, ScopeOutcome
}
import com.risquanter.register.common.FolSymbols.QuerySort
import com.risquanter.register.domain.data.iron.{NodeId, QueryLiteral, QueryWord, TreeId, BranchRef, CommitHash, WorkspaceId, SafeName, SeedVarId}
import com.risquanter.register.domain.errors.ErrorSubject
import com.risquanter.register.http.errors.{BindProblem, QuerySymbolName}
import com.risquanter.register.testutil.TestHelpers

/** Tests for [[MitigationScopeResolver]] — turning each mitigation's stored
  * targeting predicate into its applied node-id scope against a tree version,
  * with per-mitigation failure isolation, stage-domain restriction, granular
  * failure classification, and per-tree-version / per-workspace memoization.
  */
object MitigationScopeResolverSpec extends ZIOSpecDefault with TestHelpers:

  // ── Fixture tree ─────────────────────────────────────────────────────
  //
  //   Servers (portfolio, root)
  //   ├── AppTier (portfolio)
  //   │   ├── Web (leaf)
  //   │   └── DB  (leaf)
  //   └── Edge (leaf)
  //
  // leaves: Web, DB, Edge   portfolios: Servers, AppTier

  private def literal(s: String): QueryLiteral.QueryLiteral = QueryLiteral.fromString(s).toOption.get

  private def symbol(s: String): QuerySymbolName = QuerySymbolName.Word(QueryWord.fromString(s).toOption.get)

  /** A stored predicate using a predicate the catalog does not hold, so it
    * fails to bind against every tree version. */
  private val staleSource: String = """named_risk(x, "Gone")"""
  private val staleProblem: BindProblem = BindProblem.UnknownPredicate(symbol("named_risk"))

  private val serversId = nodeId("servers")
  private val appTierId = nodeId("apptier")
  private val webId     = nodeId("web")
  private val dbId      = nodeId("db")
  private val edgeId    = nodeId("edge")

  private val servers = unsafeGet(RiskPortfolio.create(subject = ErrorSubject.Request,
    id = serversId.value, name = "Servers",
    childIds = Vector(appTierId, edgeId), parentId = None), "portfolio")
  private val appTier = unsafeGet(RiskPortfolio.create(subject = ErrorSubject.Request,
    id = appTierId.value, name = "AppTier",
    childIds = Vector(webId, dbId), parentId = Some(serversId)), "portfolio")
  private def leaf(id: NodeId, nm: String, seed: Long, parent: NodeId): RiskLeaf =
    unsafeGet(RiskLeaf.create(subject = ErrorSubject.Request,
      id = id.value, name = nm, probability = 0.2,
      shape = lognormalShape(1000L, 50000L), parentId = Some(parent), seedVarId = seed), "leaf")
  private val web  = leaf(webId, "Web", 1L, appTierId)
  private val db   = leaf(dbId, "DB", 2L, appTierId)
  private val edge = leaf(edgeId, "Edge", 3L, serversId)

  private val allNodes: Map[NodeId, RiskNode] =
    Map(serversId -> servers, appTierId -> appTier, webId -> web, dbId -> db, edgeId -> edge)

  private def mkTree(mitigations: Mitigation*): RiskTree =
    RiskTree.fromNodesUnsafe(
      id     = treeId("scope-tree"),
      name   = SafeName.fromString("Scope Tree").toOption.get,
      nodes  = allNodes.values.toSeq,
      rootId = serversId,
      seedVarHighWater = Some(SeedVarId.fromLong(1000L).toOption.get),
      mitigations = mitigations.toList
    )

  // ── Mitigation builders ──────────────────────────────────────────────

  private val leafSpec: MitigationSpec =
    MitigationSpec.LeafRelative(RelativeLikelihood.Scale(retentionFactor(0.5)), RelativeSeverity.Keep)
  private val resultSpec: MitigationSpec =
    resultStage(ResultTransformSpec.CapLosses(1000000L))

  private def mit(label: String, predSrc: String, spec: MitigationSpec): Mitigation =
    Mitigation.create(
      mitigationId(label),
      SafeName.fromString(label).toOption.get,
      MitigationTarget.Predicate(TargetingPredicate.create(predSrc, ErrorSubject.Request).toEither.toOption.get),
      spec,
      MitigationPrecedence.default
    ).toEither.toOption.get

  // ── Resolution context ───────────────────────────────────────────────

  private val rev1 = CommitHash.fromString("a" * 40).toOption.get
  private val rev2 = CommitHash.fromString("b" * 40).toOption.get
  private val rev3 = CommitHash.fromString("c" * 40).toOption.get
  private def ctx(rev: CommitHash) =
    ScopeResolutionContext(treeId("scope-tree"), BranchRef.Main, rev)

  private def newResolver: UIO[MitigationScopeResolverLive] =
    Ref.make(Map.empty[(TreeId, BranchRef), Vector[(CommitHash, ResolvedScopes)]])
      .map(MitigationScopeResolverLive(_))

  // ── Spec ─────────────────────────────────────────────────────────────

  override def spec: Spec[TestEnvironment & Scope, Any] =
    suite("MitigationScopeResolver")(

      test("happy path — predicate resolves to the matching leaf ids") {
        // leaves under AppTier = {Web, DB}; Edge is under Servers, excluded.
        val m = mit("m-happy", s"""leaf(x) /\\ descendant_of(x, node_id("${appTierId.value}"))""", resultSpec)
        for
          r   <- newResolver
          out <- r.resolve(ctx(rev1), mkTree(m))
        yield assertTrue(out.outcomes(m.id) == ScopeOutcome.Resolved(Set(webId, dbId)))
      },

      test("logFailures writes one bounded line, beginning with the count and naming at most 20 mitigations, however many failed") {
        val stale = (1 to 50).map(i => mit(s"m-stale-$i", staleSource, leafSpec))
        // At most 20 entries of at most 300 characters each, a cut marker and a separator.
        val entryBound = 300 + "… (message truncated)".length + "; ".length
        for
          r     <- newResolver
          out   <- r.resolve(ctx(rev1), mkTree(stale*))
          _     <- ResolvedScopes.logFailures(out)
          lines <- ZTestLogger.logOutput
          line   = lines.map(_.message()).filter(_.startsWith("MitigationScopeResolver:"))
        yield assertTrue(
          line.size == 1,
          line.head.startsWith("MitigationScopeResolver: 50 mitigation(s)"),
          line.head.endsWith(" and 30 more"),
          line.head.length <= "MitigationScopeResolver: 50 mitigation(s) did not resolve against this tree version: ".length +
            20 * entryBound + " and 30 more".length
        )
      },

      test("logFailures names the lowest identifiers, in identifier order") {
        val stale  = (1 to 50).map(i => mit(s"m-stale-$i", staleSource, leafSpec))
        val sorted = stale.map(_.id.value).sorted
        for
          r     <- newResolver
          out   <- r.resolve(ctx(rev1), mkTree(stale*))
          _     <- ResolvedScopes.logFailures(out)
          lines <- ZTestLogger.logOutput
          line   = lines.map(_.message()).filter(_.startsWith("MitigationScopeResolver:")).head
          named  = sorted.take(20).map(id => line.indexOf(s"$id -> "))
        yield assertTrue(
          named.forall(_ >= 0),
          named == named.sorted,
          sorted.drop(20).forall(id => !line.contains(s"$id -> "))
        )
      },

      test("stage-domain restriction — ResultStage keeps portfolios, LeafStage drops them") {
        // portfolio(x) satisfies {Servers, AppTier}. ResultStage domain = all
        // nodes → kept; LeafStage domain = leaves → intersection empty.
        val mResult = mit("m-pf-result", "portfolio(x)", resultSpec)
        val mLeaf   = mit("m-pf-leaf", "portfolio(x)", leafSpec)
        for
          r   <- newResolver
          out <- r.resolve(ctx(rev1), mkTree(mResult, mLeaf))
        yield assertTrue(
          out.appliedScopes(mResult.id) == Set(serversId, appTierId),
          out.appliedScopes(mLeaf.id)   == Set.empty[NodeId]
        )
      },

      test("per-mitigation isolation + granularity — a stale predicate fails in place, the valid one resolves") {
        val mStale = mit("m-stale", staleSource, resultSpec)
        val mOk    = mit("m-ok", "leaf(x)", resultSpec)
        for
          r   <- newResolver
          out <- r.resolve(ctx(rev1), mkTree(mStale, mOk))
        yield assertTrue(
          out.outcomes(mStale.id) == ScopeOutcome.Failed(NonEmptyChunk(staleProblem)),
          out.appliedScopes(mStale.id) == Set.empty[NodeId],
          out.outcomes(mOk.id) == ScopeOutcome.Resolved(Set(webId, dbId, edgeId))
        )
      },

      test("a malformed id is a literal its sort cannot read") {
        val mBadId = mit("m-badid", """eq(x, node_id("not-an-id"))""", resultSpec)
        for
          r   <- newResolver
          out <- r.resolve(ctx(rev1), mkTree(mBadId))
        yield assertTrue(
          out.outcomes(mBadId.id) == ScopeOutcome.Failed(NonEmptyChunk(BindProblem.UnreadableLiteral(literal("not-an-id"), QuerySort.NodeIdLiteral)))
        )
      },

      test("a node id written as a number is a literal of the kind its sort does not take") {
        val mNumId = mit("m-numid", "eq(x, node_id(42))", resultSpec)
        for
          r   <- newResolver
          out <- r.resolve(ctx(rev1), mkTree(mNumId))
        yield assertTrue(
          out.outcomes(mNumId.id) == ScopeOutcome.Failed(NonEmptyChunk(BindProblem.LiteralKindMismatch(literal("42"), QuerySort.NodeIdLiteral)))
        )
      },

      test("a target whose variable is a mitigation fails with a sort mismatch") {
        // The literal names the tree's own mitigation, so the bind succeeds and
        // the sort of `x` is what refuses the target.
        val m = mit("m-mitsort", """mitigation_named(x, "m-mitsort")""", resultSpec)
        for
          r   <- newResolver
          out <- r.resolve(ctx(rev1), mkTree(m))
        yield assertTrue(out.outcomes(m.id) match
          case ScopeOutcome.Failed(errs) => errs.toList match
            case BindProblem.SortMismatch(_, QuerySort.Node, QuerySort.Mitigation) :: Nil => true
            case _                                                                        => false
          case _ => false)
      },

      test("a deleted node's identifier binds and matches nothing") {
        val gone = idStr("gone")
        val m    = mit("m-gone", s"""eq(x, node_id("$gone")) \\/ eq(x, node_id("${webId.value}"))""", resultSpec)
        for
          r   <- newResolver
          out <- r.resolve(ctx(rev1), mkTree(m))
        yield assertTrue(out.outcomes(m.id) == ScopeOutcome.Resolved(Set(webId)))
      },

      test("projection — appliedScopes maps Resolved to its set and Failed to the empty set") {
        val mOk    = mit("m-ok", "leaf(x)", resultSpec)
        val mStale = mit("m-stale", staleSource, resultSpec)
        for
          r   <- newResolver
          out <- r.resolve(ctx(rev1), mkTree(mOk, mStale))
        yield assertTrue(
          out.appliedScopes == Map(
            mOk.id    -> Set(webId, dbId, edgeId),
            mStale.id -> Set.empty[NodeId]
          ),
          out.failures.keySet == Set(mStale.id)
        )
      },

      test("memoization is per tree version; a slot holds the head and one pinned revision") {
        // Reference identity shows a hit: the cached ResolvedScopes object comes
        // back. After the first pass, alternating between two revisions hits on
        // both.
        val t = mkTree(mit("m-ok", "leaf(x)", resultSpec))
        for
          r <- newResolver
          a <- r.resolve(ctx(rev1), t)
          b <- r.resolve(ctx(rev1), t)   // memo hit
          c <- r.resolve(ctx(rev2), t)   // new revision → recompute, rev1 kept second
          d <- r.resolve(ctx(rev1), t)   // hit
          e <- r.resolve(ctx(rev2), t)   // hit
        yield assertTrue(b eq a, !(c eq a), d eq a, e eq c)
      },

      test("a third revision evicts the least recently used of the two") {
        val t = mkTree(mit("m-ok", "leaf(x)", resultSpec))
        for
          r <- newResolver
          a <- r.resolve(ctx(rev1), t)
          c <- r.resolve(ctx(rev2), t)
          _ <- r.resolve(ctx(rev1), t)   // rev1 most recent, rev2 least
          _ <- r.resolve(ctx(rev3), t)   // evicts rev2
          d <- r.resolve(ctx(rev1), t)   // still held
          e <- r.resolve(ctx(rev2), t)   // evicted → recompute
        yield assertTrue(d eq a, !(e eq c))
      },

      test("a hit on an older revision keeps the newer one, behind it") {
        val t = mkTree(mit("m-ok", "leaf(x)", resultSpec))
        for
          memo <- Ref.make(Map.empty[(TreeId, BranchRef), Vector[(CommitHash, ResolvedScopes)]])
          r     = MitigationScopeResolverLive(memo)
          a    <- r.resolve(ctx(rev1), t)
          _    <- r.resolve(ctx(rev2), t)
          b    <- r.resolve(ctx(rev1), t)   // hit
          slot <- memo.get.map(_.getOrElse((ctx(rev1).treeId, ctx(rev1).branch), Vector.empty))
        yield assertTrue(b eq a, slot.map(_._1) == Vector(rev1, rev2))
      },

      test("per-workspace isolation — one resolver instance per WorkspaceId") {
        val ws1 = WorkspaceId(safeId("ws-1"))
        val ws2 = WorkspaceId(safeId("ws-2"))
        for
          ref   <- Ref.make(Map.empty[WorkspaceId, MitigationScopeResolver])
          scope  = MitigationScopeResolverRegistryLive(ref)
          r1    <- scope.forWorkspace(ws1)
          r1b   <- scope.forWorkspace(ws1)
          r2    <- scope.forWorkspace(ws2)
        yield assertTrue(r1 eq r1b, !(r1 eq r2))
      }
    )

end MitigationScopeResolverSpec
