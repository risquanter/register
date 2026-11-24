package com.risquanter.register.services.cache

import zio.*
import com.risquanter.register.domain.data.{MitigationSelection, RiskTree}
import com.risquanter.register.simulation.LossDistribution
import com.risquanter.register.domain.data.iron.{NodeId, SeedEntityId, MitigationId}
import com.risquanter.register.domain.errors.Failure

/**
  * Service for resolving a node's LossDistribution with the cache-aside
  * pattern (ADR-015).
  *
  * Core primitive: `ensureCached` checks cache first, simulates on miss.
  * All query APIs compose on top of this primitive.
  *
  * Methods take a `RiskTree` parameter to access tree-scoped TreeIndex.
  *
  * == Separation of Concerns ==
  * - ContentCache: Pure content-addressed storage (get/put; no invalidation —
  *   an edited leaf hashes to a new key and misses naturally)
  * - CachedResultResolver: Orchestration (content hashing + cache + simulation)
  *
  * == Mitigation ==
  * `selection` chooses which mitigations a resolution applies and `resolvedScopes`
  * carries the server-resolved per-mitigation node sets. Param-stage transforms
  * are baked into the effective tree so they change the cache-key content;
  * result-stage transforms become each node's own layer, applied at the read
  * edge and never cached (ADR-034). Every caller states both: `Inherent` with
  * any scopes resolves the un-mitigated tree through the same path.
  *
  * == Usage Pattern ==
  * {{{
  * // Query APIs become simple compositions:
  * def probOfExceedance(tree: RiskTree, nodeId: NodeId, threshold: NonNegativeLong) =
  *   resolver.ensureCached(tree, nodeId, seedEntityId, selection = selection, resolvedScopes = scopes)
  *     .map(_.probOfExceedance(threshold))
  * }}}
  */
trait CachedResultResolver {

  /**
    * Ensure result is cached for a node.
    *
    * Cache-aside pattern (content-addressed):
    * 1. Compute the node's content hash from the effective tree (ContentHashIndex)
    * 2. Leaf hit: return cached content with this node's ID attached
    * 3. Leaf miss: simulate, cache under the content hash, return
    * 4. Portfolio: aggregate the mitigated children on every read (never cached)
    * 5. Apply this node's own layer to the figures just derived
    *
    * @param tree Risk tree containing the node (provides TreeIndex)
    * @param nodeId Node identifier
    * @param seedEntityId Owning workspace's stochastic identity (HDR Entity axis) —
    *                     threaded explicitly from the controller's resolved workspace
    * @param includeProvenance Recorded as a tracing attribute only. Provenance is
    *   always captured at simulation; the service layer decides what to return.
    * @param selection Which mitigations to apply. `Inherent` applies none.
    * @param resolvedScopes Server-resolved per-mitigation node sets. `Inherent` reads none of them.
    * @return LossDistribution (from cache or freshly simulated)
    */
  def ensureCached(
    tree: RiskTree,
    nodeId: NodeId,
    seedEntityId: SeedEntityId.SeedEntityId,
    includeProvenance: Boolean = false,
    selection: MitigationSelection,
    resolvedScopes: Map[MitigationId, Set[NodeId]]
  ): IO[Failure,LossDistribution]

  /**
    * Batch version of ensureCached for multiple nodes.
    *
    * Optimized for multi-node display (e.g., split pane LEC comparison).
    * Nodes with cached results are returned immediately; only missing
    * nodes trigger simulation.
    *
    * @param tree Risk tree containing the nodes
    * @param nodeIds Set of node identifiers
    * @param seedEntityId Owning workspace's stochastic identity (HDR Entity axis)
    * @param includeProvenance Recorded as a tracing attribute only. Provenance is
    *   always captured at simulation; the service layer decides what to return.
    * @param selection Which mitigations to apply. `Inherent` applies none.
    * @param resolvedScopes Server-resolved per-mitigation node sets. `Inherent` reads none of them.
    * @return Map from nodeId to LossDistribution
    */
  def ensureCachedAll(
    tree: RiskTree,
    nodeIds: Set[NodeId],
    seedEntityId: SeedEntityId.SeedEntityId,
    includeProvenance: Boolean = false,
    selection: MitigationSelection,
    resolvedScopes: Map[MitigationId, Set[NodeId]]
  ): IO[Failure,Map[NodeId, LossDistribution]]
}

object CachedResultResolver {

  // Accessor methods for ZIO service pattern
  def ensureCached(
    tree: RiskTree,
    nodeId: NodeId,
    seedEntityId: SeedEntityId.SeedEntityId,
    includeProvenance: Boolean = false,
    selection: MitigationSelection,
    resolvedScopes: Map[MitigationId, Set[NodeId]]
  ): ZIO[CachedResultResolver, Failure,LossDistribution] =
    ZIO.serviceWithZIO[CachedResultResolver](_.ensureCached(tree, nodeId, seedEntityId, includeProvenance, selection, resolvedScopes))

  def ensureCachedAll(
    tree: RiskTree,
    nodeIds: Set[NodeId],
    seedEntityId: SeedEntityId.SeedEntityId,
    includeProvenance: Boolean = false,
    selection: MitigationSelection,
    resolvedScopes: Map[MitigationId, Set[NodeId]]
  ): ZIO[CachedResultResolver, Failure,Map[NodeId, LossDistribution]] =
    ZIO.serviceWithZIO[CachedResultResolver](_.ensureCachedAll(tree, nodeIds, seedEntityId, includeProvenance, selection, resolvedScopes))
}
