# Architecture

**This document owns how the system is built**: layer boundaries, dependency
direction, data flow through a simulation, the repository and cache contracts,
and the concurrency model. Everything in it describes the code as it now is.

It does not own three things. The domain concepts — what a risk, a loss
distribution, an LEC or a mitigation *is* — are in
[docs/user/TERMINOLOGY.md](../user/TERMINOLOGY.md), and how the figures are
computed from them is in [docs/dev/CONCEPTS.md](CONCEPTS.md). The binding design
constraints are in the `adr-constraints` skill. What is being built and whether
it is done is in [docs/dev/plans/](plans/) — so this document carries no
roadmap, no future sections and no status markers.

---

## 📋 Table of Contents

1. [Executive Summary](#executive-summary)
2. [Current Architecture State](#current-architecture-state)
3. [Architectural Considerations](#architectural-considerations)
4. [Technology Stack](#technology-stack)
5. [Domain Model](#domain-model)
6. [Layered Architecture](#layered-architecture)
7. [Data Flow](#data-flow)
8. [Storage and the Read Path](#storage-and-the-read-path)
9. [Validation Strategy](#validation-strategy)
10. [Parallel Execution Model](#parallel-execution-model)
11. [Testing Strategy](#testing-strategy)
12. [Data Volume and Caching](#data-volume-and-caching)
13. [Scope and Responsibilities](#scope-and-responsibilities)
14. [Appendix A: HDR Histogram for Million-Scale Trials](#appendix-a-hdr-histogram-for-million-scale-trials)

---

## Executive Summary

**Risquanter** is a functional Scala application for hierarchical Monte Carlo risk simulation. It lets users model risk portfolios as trees, simulate them, and analyse Loss Exceedance Curves (LECs).

- The simulation engine runs in parallel.
- The domain model is typed with Iron refinement types.
- Domain, service and HTTP layers are separate.
- A refusal is typed: a `ValidationError` is a location and a `FieldProblem`, both closed sets. The sentence is rendered where it is shown, and `ValidationErrorCode` is derived from the problem.
- The version comes from `build.sbt` through BuildInfo.
- Trial outcomes are stored sparsely.
- Configuration is read by ZIO Config from `application.conf`, with environment-variable overrides.
- Logging goes through ZIO and Logback in plain text.
- Request DTOs are decoded through the domain's smart constructors, so validation happens while parsing.

---

## Current Architecture State

### Design properties

#### 1. **Type Safety with Iron Refinement Types**
```scala
// Compile-time validation with zero runtime overhead
type SafeIdStr = String :| Match["^[0-9A-HJKMNP-TV-Z]{26}$"]  // ULID (Crockford base32)
type Probability = Double :| (GreaterEqual[0.0] & LessEqual[1.0])
```

**Benefits:**
- Impossible to pass invalid data to domain models
- Errors caught at compile time
- Self-documenting code (types encode constraints)

#### 2. **Error Accumulation with ZIO Prelude**
```scala
// Parallel validation - collects ALL errors, not just first failure
val validated = idValidation
  .zipPar(nameValidation)
  .zipPar(probabilityValidation)
```

**Benefits:**
- Better UX (users see all errors at once)
- Functional approach (no exceptions)
- Composable validation logic

#### 3. **Flat ADT for Risk Trees**
```scala
sealed trait RiskNode
case class RiskLeaf(..., parentId: Option[NodeId]) extends RiskNode
case class RiskPortfolio(..., childIds: Array[NodeId], parentId: Option[NodeId]) extends RiskNode
```

**Benefits:**
- Flat node collection with ID references (not recursive nesting)
- Type-safe pattern matching with compiler-verified exhaustive matching
- Enables O(1) node lookup via `TreeIndex`

#### 4. **Parallel Execution**
```scala
// ZIO structured concurrency for tree traversal
ZIO.collectAllPar(children.map(simulate)).withParallelism(8)

// ZIO fiber batches for CPU-bound trial loss sampling
ZIO.foreachPar(batches)(batch => ZIO.attempt(batch.map(sampleLoss)))
  .withParallelism(parallelism)
```

**Benefits:**
- Efficient utilization of multi-core CPUs
- Configurable parallelism
- Deterministic results (same seed = same output)

#### 5. **Clean Layer Dependency Injection**
```scala
val appLayer = ZLayer.make[WorkspaceTreeController & Server](
  Server.default,
  RiskTreeRepositoryInMemory.layer,
  CachedResultResolverLive.layer,
  ContentCacheRegistry.layer,
  MitigationScopeResolverRegistry.layer,
  RiskTreeServiceLive.layer,
  ZLayer.fromZIO(WorkspaceTreeController.makeZIO)
)
```

**Benefits:**
- Type-safe dependency resolution
- No manual wiring
- Testable (can swap implementations)

---

## Architectural Considerations

### **DTO/Domain Model Separation**

**Approach:** Validation-during-parsing with private intermediate DTOs

**Key Design Points:**
- Request DTOs use plain types (String, Double, Long)
- Custom JSON decoders validate via smart constructors during deserialization
- Private domain constructors enforce validation
- A response is either a view of a domain aggregate or the outcome of an operation, and the two take different shapes: a view declares its wire shape privately in the aggregate's own companion, an outcome is a public sealed enum with a derived discriminated codec (ADR-038)
- The projection onto the wire is owned by the source type, named `toWire`, and returns a typed value; `fromWire` is its total inverse (ADR-038)
- Error accumulation collects all validation errors in one pass
- Field paths use ID-based format (e.g., `"riskLeaf[id=cyber].probability"`)
- Every failure is one `Failure`: a variant naming what happened (`Rejected`, `NotFound`, `Conflict`, `AccessDenied`, `Unanswered`, `Expired`, `NotSupported`) around a `Core` holding the trust zone the failing value came from, the located errors as a `NonEmptyChunk`, and the typed diagnostics. A state no validated input reaches is a defect and dies instead (ADR-010, ADR-033)
- `Failure.toWire` is the one projection onto the wire. It is total over `(variant, zone)`. A value from the `Client` zone answers its own `WireError` case, and so do an outage, a missing capability and a denial the mesh or the authorization service decided. Every other pair answers `InternalFault`. The zone and the diagnostics are dropped on every arm, and the log level is derived from the zone (ADR-002, ADR-035)

**What the separation delivers:**
- Typed end to end: the shared module is cross-compiled, so the browser decodes into the same refined types the server encoded from, and a range or character-set restriction JSON cannot carry is still known on both sides
- Validation guarantee: a decoder routed through the smart constructor re-checks every invariant, so a decoded aggregate is as trustworthy as a constructed one — in the browser as well as on the server
- Confidential identifiers cannot reach the wire by accident: the identifiers ADR-036 confines carry no serialiser, so a wire-facing type naming one fails to compile (ADR-038)
- Better UX: Users see all errors at once, not fail-fast
- Testability: Can test HTTP, validation, and business logic independently

---

### **Structured Logging**

ZIO logging (`ZIO.logInfo`, `logWarning`, `logDebug`, `logError`) used throughout all service layers per ADR-002. Routed via `zio-logging-slf4j2` bridge to Logback with env-configurable levels (`LOG_LEVEL`). OpenTelemetry tracing and metrics are a separate pipeline from logging, wired by `TelemetryLive.configured` as a single SDK serving both signals. Which exporter it builds comes from `register.telemetry.exporter`, which defaults to `otlp` and is overridden per environment with `REGISTER_TELEMETRY_EXPORTER`. Under `otlp` the data goes to the collector, which republishes it in Prometheus format on port 8889; under `console` it is printed on the server's own output, for running without a collector.

Logback writes plain text. Request-ID correlation and user context headers are concerns of the deployment, not of the application.

---

## Technology Stack

Versions are pinned in `build.sbt` and `project/build.properties`, which are the
only record of them.

- **Language and build:** Scala 3, sbt, Scala.js for the frontend.
- **Effects:** ZIO (effects, concurrency, dependency injection) and ZIO Prelude
  (`Validation`, type classes).
- **Types:** Iron (refinement types, opaque types).
- **Distributions and randomness:** the first-party libraries
  `metalog-distribution` and `hdr-rng`.
- **Queries:** the first-party library `vql-engine`.
- **HTTP:** Tapir (endpoint definitions), ZIO HTTP (server), ZIO JSON
  (serialisation).
- **Configuration:** ZIO Config over Typesafe Config.
- **Logging:** ZIO Logging, its SLF4J bridge, and Logback.
- **Observability:** ZIO Telemetry and the OpenTelemetry SDK, with OTLP and
  console exporters.
- **Testing:** ZIO Test with property tests, ScalaCheck generators through Iron,
  and Docker Compose for the integration tests' Irmin.
- **Frontend:** Laminar, built with Vite.

---

## Domain Model

### **Risk Tree Structure**

```
RiskNode (sealed trait)
├── RiskLeaf (terminal node - actual risk)
│   ├── id: NodeId                              // ULID-based nominal wrapper
│   ├── name: SafeName
│   ├── probability: Probability (0.0 <= p <= 1.0)
│   ├── shape: DistributionShape                 // one of the two modes below
│   │   ├── Metalog(anchors, terms)              // percentiles paired with losses
│   │   └── Lognormal(bounds)                    // the 90% interval's two bounds
│   └── parentId: Option[NodeId]                 // None for root
│
└── RiskPortfolio (branch node - aggregation)
    ├── id: NodeId
    ├── name: SafeName
    ├── childIds: Array[NodeId]                  // ID references (flat)
    └── parentId: Option[NodeId]                 // None for root
```

### **Domain Entities**

```scala
// Configuration (persisted, no simulation results)
final case class RiskTree private (
  id: TreeId,                          // ULID-based nominal wrapper
  name: SafeName.SafeName,
  nodes: Seq[RiskNode],                // Flat collection (not nested root)
  rootId: NodeId,                      // Root node reference
  index: TreeIndex,                    // O(1) node lookup by NodeId
  seedVarHighWater: SeedVarId.SeedVarId, // Highest seed variable assigned so far
  mitigations: Seq[Mitigation]         // Tree-level risk reductions
)

// Node identity uses nominal wrapper (ADR-018)
case class NodeId(toSafeId: SafeId.SafeId)
case class TreeId(toSafeId: SafeId.SafeId)

// A risk reduction, recorded on the tree rather than on the nodes it affects
final case class Mitigation private (
  id: MitigationId,
  name: SafeName.SafeName,
  target: MitigationTarget,            // Predicate resolved server-side to a node set
  spec: MitigationSpec,                // LeafStage (rewrites parameters) or ResultStage (rewrites outcomes)
  precedence: MitigationPrecedence     // Global application order
)

// Simulation results are per-node. Every consumer receives the same concrete
// type, whether the node was simulated or aggregated: it carries figures only,
// so its size is bounded by its own node rather than by the subtree beneath it.
final case class LossDistribution private (
  nodeId: NodeId,
  trials: TrialOutcomes,                       // after this node's own mitigation layer
  source: TrialOutcomes,                       // the figures that layer was applied to
  applied: List[MitigationApplicationRecord],  // empty = no layer bound here
  provenance: Option[NodeProvenance]           // a simulated leaf has one; a portfolio none
) extends LECCurve

// Whether a node was simulated or aggregated is an internal matter, private to
// the resolver's package. Only `PortfolioLosses.create` can build an aggregate,
// and it derives the total from exactly the children it is given, so an
// aggregate can never disagree with what it aggregates.
private[cache] sealed trait NodeLosses
private[cache] final case class LeafLosses private (
  nodeId: NodeId, trials: TrialOutcomes, provenance: NodeProvenance
) extends NodeLosses
private[cache] final case class PortfolioLosses private (
  nodeId: NodeId, trials: TrialOutcomes, children: List[LossDistribution]
) extends NodeLosses
```

**Key Design Decision: No Raw Trial Data Stored**
- ✅ Store: the leaf's distribution parameters (percentiles, quantiles or the
  90% confidence interval bounds) plus its seed variable — a few dozen bytes
- ❌ Don't store: raw trial arrays (~80KB for 10K trials)
- **Benefit:** Compact storage, reproducible results, fast deserialization. The
  trial outcomes are re-derived from the stored parameters and the recorded
  seeds, so a re-simulation reproduces the same figures exactly.

### **Sparse Storage: Current Implementation Benefits**

The current sparse storage approach using `Map[TrialId, Loss]` provides excellent scaling characteristics:

- **10 000 trials** - a sparse map holds 100 to 5 000 entries for a low-probability event
- **More trials on one machine** - the trials of a leaf are split into batches that run on several cores
- **Trials across machines** - every draw is a pure function of its inputs, so trial ranges can be computed apart and merged
- **Exact aggregation** - losses are merged trial by trial, so a portfolio's total is exact at any trial count
- **Reproducibility** - every trial can be recomputed from the stored parameters and seeds

**Why sparse storage works well:**
- **Memory efficiency for low-probability events:** A 0.01 probability risk with 10,000 trials stores ~100 map entries (~1.6KB), not 10,000 entries
- **Parallel-friendly:** Pure functions enable lock-free parallelization at both trial and risk levels
- **Identity-based aggregation:** Associative merge operation scales to arbitrary tree depths without recomputation
- **Deterministic parallelism:** HDR-based PRNG ensures identical results regardless of parallelization strategy

See [Appendix A: HDR Histogram for Million-Scale Trials](#appendix-a-hdr-histogram-for-million-scale-trials) for detailed comparison with alternative approaches.

---

## Layered Architecture

```
┌─────────────────────────────────────────────────┐
│ HTTP Layer (modules/server)                     │
│  - Controllers: Request/response handling       │
│  - Endpoints: Tapir route definitions           │
│  - Middleware: CORS, error handling             │
└─────────────────────────────────────────────────┘
                     ↓
┌─────────────────────────────────────────────────┐
│ Service Layer (modules/server)                  │
│  - RiskTreeService: Business logic              │
│  - CachedResultResolver: Simulation orchestration │
│  - ContentCacheRegistry/ContentCache:            │
│    content-addressed leaf result caching         │
│    (one instance per seed entity id)             │
│  - MitigationScopeResolverRegistry/              │
│    MitigationScopeResolver: resolves each        │
│    mitigation's targeting predicate to a node    │
│    set (per workspace)                           │
└─────────────────────────────────────────────────┘
                     ↓
┌─────────────────────────────────────────────────┐
│ Domain Layer (modules/common)                   │
│  - RiskNode: ADT for risk trees                 │
│  - RiskTree: Aggregate root                     │
│  - Mitigation: Tree-level risk reduction        │
│  - Smart Constructors: Validation logic         │
│  - Iron Types: Refinement types                 │
└─────────────────────────────────────────────────┘
                     ↓
┌─────────────────────────────────────────────────┐
│ Simulation Engine (modules/server)              │
│  - Simulator: Monte Carlo execution             │
│  - RiskSampler: Distribution sampling           │
│  - Metalog: Distribution fitting                │
└─────────────────────────────────────────────────┘
                     ↓
┌─────────────────────────────────────────────────┐
│ Repository Layer (modules/server)               │
│  - RiskTreeRepository: Persistence interface    │
│  - InMemory: no history, no scenarios           │
│  - Irmin: commits, history and scenarios        │
└─────────────────────────────────────────────────┘
```

**Dependency Rules:**
- HTTP → Service → Domain ✅
- Service → Repository ✅
- Domain → Nothing (pure) ✅
- HTTP ❌→ Repository (bypass service)
- HTTP ❌→ Simulation (bypass service)

---

## Data Flow

### **1. Create Risk Tree (Config Only)**
```
POST /w/{key}/risk-trees

JSON Request
  ↓
RiskTreeDefinitionRequest (DTO)
  ↓ [Validation]
RiskTree (Domain)
  ↓ [Repository]
Persisted RiskTree
  ↓ [RiskTree.toWire]
201 Created, Location: risk-trees/{treeId}, body TreeSummaryResponse (id and name)
```

The workspace bootstrap, `POST /workspaces`, answers the same way: `201` with
`Location: w/{key}`, and a body carrying the key and the first tree's summary.
The two `Location` values are relative references, so each resolves against the
request's own path to the new resource.

### **2. Compute LEC (On-Demand)**
```
POST /w/{key}/risk-trees/{treeId}/nodes/{nodeId}/prob-of-exceedance

Load RiskTree from Repository
  ↓
CachedResultResolver.ensureCached(tree, nodeId, seedEntityId,
                                  includeProvenance, selection, resolvedScopes)
  │
  │  selection says which mitigation valuation to return, and the request
  │  body states it. Inherent is the raw figure with no mitigation applied.
  │  resolvedScopes carries the node set each mitigation was resolved to.
  │
  ├─→ Cache hit: Return cached LossDistribution
  │
  └─→ Cache miss:
      ├─→ RiskLeaf: Create Metalog → Sample trials → LossDistribution
      └─→ RiskPortfolio: Simulate children in parallel → Aggregate
  ↓
LossDistribution (leaf content cached in ContentCache by ContentHash; portfolios re-aggregated per read)
  ↓
LECCurve.probOfExceedance(threshold)
  ↓
Probability (JSON number in [0, 1])
```

`POST /w/{key}/risk-trees/{treeId}/nodes/lec-multi` takes the same path for
several valuations, each a selection and the nodes wanted under it. It ends in
one `LECGenerator.generateCurvePointsMulti` call, which samples every curve of
every valuation at one shared set of thresholds. It answers
`LECCurvesResponse`, an object whose `valuations` field lists one
`CurveValuationResponse` per valuation, in request order. Each repeats its
selection and maps node id to `LECNodeSeries`: a `LECNodeCurve`, whose
`quantiles` map is keyed by `QuantileLevel` (`P90`, `P95`, `P99`, `P995`), and
the mitigations that reached the node.

A tree the workspace holds but the read's branch or commit lacks answers `404`
with a `NotFoundKind` naming which: `TreeNotOnBranch` with the branch, or
`TreeNotAtCommit`. This holds on every tree read: summary, structure,
probability of exceedance, lec-multi, update and query. A tree the workspace
does not hold answers `404` with `Unknown`, the same answer as an unknown key.

**Key Insight:** Configuration (POST) and computation (the analysis reads) are separate.
- **POST:** Fast, synchronous, persists tree definition
- **Analysis reads:** Compute per node, cache leaf results, incremental recomputation

---

## Storage and the Read Path

The names this section fixes are the ones to use when writing about persistence,
here and in plans. They are the names the code uses.

### What the pieces are called

**Irmin backend** — the content-addressed store that holds trees between
requests. Content-addressed means a value is identified by the hash of its
contents, which is what gives Irmin its Git-like history and branching. It is
reached over GraphQL, and `RiskTreeRepositoryIrmin` is the only component that
talks to it.

**Stored tree** — a risk tree that has been saved into the Irmin backend. A tree
that has never been saved is not a stored tree, and nothing about this section
applies to it.

**Node value** — the JSON text one node is saved as. A tree is not one document:
each `RiskNode` is written separately, at its own `IrminPath`. A tree with twelve
leaves is twelve node values.

**Saved mitigation** — a mitigation is stored under its own path prefix, not
inside a node value, and is read back by `readMitigationsAt` rather than by the
method that reads nodes.

**Tree read** — reconstructing a stored tree. `readNodesAt` lists the node paths
at a commit, fetches each node value, and decodes each one.

**Decode** — turning one node value back into a `RiskLeaf` or a `RiskPortfolio`.
`RiskTreeRepositoryIrmin.decodeStoredNode` attempts the leaf decoder first and
the portfolio decoder second, because a node value carries no field saying which
it is. `decodeNode` wraps it to add the storage path to the failure message, and
is the form the read path calls. The scenario merge reads the same blobs through
`decodeStoredNode` to predict a merge's node set.

### Validation runs on the way out, not only on the way in

This is the non-obvious property, and the reason the vocabulary above matters when
a validation rule changes.

`RiskLeaf`'s JSON decoder is `mapOrFail` over `RiskLeaf.create`, the same smart
constructor that validates an incoming API request. Decoding a saved leaf
therefore re-runs the full validation that accepted it originally. Validation is
not a gate the data passes once on the way in; it runs again on every tree read.

Two consequences follow.

**Tightening a validation rule reaches data already saved.** The cause is that
the rule runs during decode. The symptom is that a node value saved under the
looser rule stops decoding. Because `readNodesAt` fails on the first node that
will not decode, the effect is not a single bad leaf — the whole tree read fails,
so the tree does not open at all. The fix is to establish before tightening a
rule that no stored tree holds a value the new rule rejects.

**A failed leaf decode is reported as a portfolio error.** The cause is the order
in `decodeStoredNode`: the leaf decoder is tried first, and when it fails the
portfolio decoder is tried on the same node value. `Either.orElse` keeps the second error
and discards the first. The symptom is a message complaining about missing
portfolio fields, naming nothing about the field that actually failed. When
diagnosing a decode failure on a leaf, the reported error is not the real one.

---

## Validation Strategy

### **Layer 1: Iron Refinement Types (Compile-Time)**
```scala
type SafeIdStr = String :| Match["^[0-9A-HJKMNP-TV-Z]{26}$"]
```
- **When:** Compile time (if literal) or smart constructor call
- **What:** Primitive validation (length, format, range)
- **Error:** Compile error, or a located `ValidationError`

### **Layer 2: Smart Constructors**
```scala
// RiskLeaf.create, in RiskNode.scala
def create(
  id: String,
  name: String,
  probability: Double,
  shape: DistributionShape,
  parentId: Option[NodeId],
  seedVarId: Long,
  subject: ErrorSubject
): Validation[ValidationError, RiskLeaf] = {
  val idV        = toValidation(ValidationUtil.refineId(id, ErrorLocation.Field(subject, FieldName.Id)))
  val nameV      = toValidation(ValidationUtil.refineName(name, ErrorLocation.Field(subject, FieldName.Name)))
  val probV      = toValidation(ValidationUtil.refineProbability(probability, ErrorLocation.Field(subject, FieldName.Probability)))
  val seedVarIdV = toValidation(ValidationUtil.refineSeedVarId(seedVarId, ErrorLocation.Field(subject, FieldName.SeedVarId)))

  Validation.validateWith(idV, nameV, probV, seedVarIdV) { … }
}
```
- **When:** Domain object creation
- **What:** Every field refined, each refusal carrying its location. The loss
  distribution arrives as a `DistributionShape`, which its own constructor has
  already checked.
- **Error:** Accumulated via `Validation.validateWith`, so one answer reports
  every refused field

### **Layer 3: Service Layer (Orchestration)**
```scala
// RiskTreeServiceLive.create
_        <- RiskTreeDefinitionRequest.requireWithinCeilings(req).toZIOValidation(TrustZone.Client)
…
resolved <- RiskTreeDefinitionRequest.resolve(req, idGeneratorFrom(ids)).toZIOValidation(TrustZone.Client)
```
- **When:** The service's entry step
- **What:** The size ceilings are checked before the request's size drives any
  work. `resolve` then refines the whole command, so every refused entry of the
  request is reported together.
- **Error:** `IO[Failure, A]`, with the refusals as a `Rejected` at the
  `Client` zone

---

## Parallel Execution Model

### **Two Levels of ZIO Concurrency**

#### **Level 1: ZIO Structured Concurrency (Tree Traversal)**
```scala
// Ensure child results are cached (parallel)
ZIO.foreachPar(
  childIds.map(childId => resolver.ensureCached(tree, childId))
)
```

**Benefits:**
- **Structured:** Parent waits for all children
- **Interruptible:** Can cancel mid-execution
- **Error handling:** Failures don't crash thread pool
- **Configurable:** `withParallelism(n)` controls concurrency

#### **Level 2: ZIO Fiber Batches (Trial Loss Sampling)**

`Simulator.performTrials` splits the two phases of a leaf simulation by cost.
The occurrence filter is one draw and one comparison per trial, so it runs
sequentially. Loss sampling is an inverse-CDF evaluation costing far more, so
it is split across fibers:

```scala
val batchSize = math.max(1, successfulTrials.size / parallelism)
ZIO.foreachPar(successfulTrials.grouped(batchSize).toVector) { batch =>
  ZIO.attempt(batch.map(trial => (trial, sampler.sampleLoss(trial.toLong))))
}.map(_.flatten.toMap).withParallelism(parallelism)
```

**Properties:**
- **Batched, not per-trial:** one fiber per batch, batch size derived from the
  parallelism, so fiber overhead is paid once per batch
- **Sequential below 100 successful trials:** under that size the fiber
  overhead outweighs the split
- **Default parallelism:** one fiber per available processor
- **Deterministic at any parallelism:** sampling is a pure function of the HDR
  stream coordinates, so the same seeds give the same outcomes however the
  batches are scheduled
- **Sparse:** zero-loss trials are never materialized

---

## Testing Strategy

### **Current Test Coverage**
- **Common Module:** domain model, validation, Iron types, tree operations
- **Server Module:** service, simulation, HTTP, cache, SSE, provenance
- **Focus:** Simulation determinism, parallel execution, tree aggregation, content-addressed cache transparency

### **Test Pyramid**

```
           /\
          /  \  End-to-end smoke suites (BATS against built images)
         /────\
        /      \  Integration tests (serverIt: Irmin and Postgres in Docker)
       /────────\
      /          \  Unit tests (commonJVM, server, app)
     /────────────\
    /              \  Property tests (algebraic laws)
   /────────────────\
```

### **Test Categories**

#### **1. Property-Based Tests**
```scala
test("Identity law: x + 0 = x") {
  check(Gen.long) { loss =>
    val zero = Identity[Loss].identity
    Identity[Loss].combine(loss, zero) == loss
  }
}

test("Associativity: (a + b) + c = a + (b + c)") { ... }
test("Commutativity: a + b = b + a") { ... }
```

#### **2. Smart Constructor Tests**
```scala
test("rejects an id that is not a ULID") {
  val result = RiskLeaf.create(id = "ab", ...)
  assertTrue(result.isFailure)
}

test("accumulates all field validation errors") {
  val result = RiskLeaf.create(
    id = "x",              // Not a ULID
    name = "",             // Empty
    probability = 2.0      // Out of range
  )
  result.toEither match {
    case Left(errors) =>
      assertTrue(
        errors.length >= 3,
        errors.mkString("; ").contains("id"),
        errors.mkString("; ").contains("name"),
        errors.mkString("; ").contains("prob")
      )
  }
}
```

#### **3. Simulation Tests**
```scala
test("determinism: same seed produces identical results") {
  val run1 = Simulator.simulate(samplers, nTrials = 500, parallelism = 2)
  val run2 = Simulator.simulate(samplers, nTrials = 500, parallelism = 2)
  assertTrue(run1.map(_.outcomes) == run2.map(_.outcomes))
}

test("parallel vs sequential produce identical results") {
  val seq = Simulator.simulateSequential(samplers, nTrials = 800)
  val par = Simulator.simulate(samplers, nTrials = 800, parallelism = 8)
  assertTrue(seq.map(_.outcomes).toSet == par.map(_.outcomes).toSet)
}
```

---

## Data Volume and Caching

### **No Streaming/Pagination Needed**
**Why?**
- ✅ Tree depth: Typically 3-5 levels (fits in memory)
- ✅ Tree size: Hundreds of nodes, not millions
- ✅ Metalog storage: ~100 bytes per node (compact)
- ✅ Frontend: Needs full tree for expand/collapse
- ✅ Scenarios: Need full results for comparison (can't compare partial data)

**Handling large result sets:**
- ❌ Raw trial data not returned (10K doubles = 80KB) - Metalog representation used instead
- ❌ Tree node pagination not required - full tree loaded on demand

### **Caching Strategy** (content-addressed)

The domain terms used here — random stream, seed, seed entity id, fingerprint,
cache entry — are defined in `docs/user/TERMINOLOGY.md` §1.6 and at the end of
`docs/dev/CONCEPTS.md` Part 2. This section says how they map onto the code.

**What a draw depends on.** Every random number comes from
`HDR.generate(counter, entityId, varId, seed3, seed4)` in the `hdr-rng` library,
Hubbard's counter-based generator (WSC 2019). It is a pure function of five
integers. `SeedDerivation.streams` is the single place those integers are
chosen for a leaf:

| HDR input | Value | Varies with |
|---|---|---|
| `counter` | trial index, `0 until nTrials` | the trial |
| `varId` | `2 × seedVarId` (occurrence), `2 × seedVarId + 1` (loss) | the leaf |
| `entityId` | the workspace's `seedEntityId` | the workspace |
| `seed3`, `seed4` | `SimulationConfig.defaultSeed3`, `defaultSeed4` | the deployment |

`RiskSampler` turns the two streams into a trial's outcome: the occurrence
number is compared with the leaf's probability, and the loss number is passed to
the distribution's quantile function. Distribution parameters never enter the
generator.

**What is cached.** Leaf trial outcomes only (`LeafSimResult`: `TrialOutcomes`
plus the content-only `NodeProvenance`). Drawing them is the expensive step;
portfolio totals are re-aggregated from children on every read
(`PortfolioLosses.create`), and curves are rendered per request against a shared
tick domain (`LECGenerator.generateCurvePointsMulti`). Result-stage mitigation
transforms are applied after the fold and never cached; param-stage transforms
rewrite the leaf before hashing, so they change the key (ADR-034).

**The key.** A leaf's losses depend on its probability, its distribution, its
`seedVarId`, the `seedEntityId`, the two deployment seeds and `nTrials`. The last
three are read from configuration at startup and are constant for the lifetime
of the in-memory cache, so they are not in the key. That is an assumption, not a
check: if any of them became a per-request value, it would have to join the key.
The remaining four are held in two levels:

```scala
// Level 1 — one ContentCache per seedEntityId. The workspace id takes no part.
trait ContentCacheRegistry:
  def forWorkspace(seedEntityId: SeedEntityId): UIO[ContentCache]

// Level 2 — the leaf's fingerprint selects the entry.
trait ContentCache:
  def get(key: ContentHash): UIO[Option[LeafSimResult]]
  def put(key: ContentHash, value: LeafSimResult): UIO[Unit]
  def stats: UIO[CacheStats]

// fingerprint: ContentHash = sha256(LeafSimContent(seedVarId, probability, shape))
//   computed by ContentHashIndex.hashOf on every read
```

The lookup is `Map[SeedEntityId, Map[ContentHash, LeafSimResult]]`. The
fingerprint excludes the entity id because it doubles as an absolute
mitigation's base stamp, which must describe the leaf alone. Two entity ids
never share an instance, because the same fingerprint draws different losses
under them. One entity id has one instance. Each workspace holds one entity id
today, so the registry holds one instance per workspace as a consequence, and
`forWorkspace` is named for that coincidence rather than for its key.

**No invalidation.** The fingerprint is recomputed from content on every read,
so an edited leaf misses by itself and a renamed or moved one hits. Old entries
become unreachable orphans. `EvictionStrategy` exists to reclaim them, and its
only implementation, `NoOpEvictionStrategy`, reclaims nothing: entries live
until the process restarts, and a deleted workspace's instance is not released.

**Dropping is always safe.** Because an entry is a pure function of its key,
removing an entry or a whole instance at any moment changes no figure. The next
read misses, re-simulates the leaf and stores the same losses. So any eviction
or release, present or future, may drop an instance without checking who else
draws with its entity id. The cost of dropping too early is a re-simulation,
never a wrong result.

## Scope and Responsibilities

### **Component Responsibilities**

| Component | Responsibility | Where it runs |
|-----------|---------------|--------|
| **Ingress** | TLS, rate limiting, routing | Infrastructure |
| **Service mesh** | Token validation, mTLS, telemetry | Infrastructure |
| **Keycloak** | Identity provider (OAuth2/OIDC) | Infrastructure |
| **OPA** | Coarse role checks in the mesh | Infrastructure |
| **SpiceDB** | Relationships for fine-grained authorization | Infrastructure |
| **register-server** | Business logic, simulation, authorization checks | This repository |
| **Irmin** | Risk trees, their history and scenarios | This repository's compose stack |
| **PostgreSQL** | Workspace records | This repository's compose stack |

### **What the application does not do**
- Parse or validate sign-in tokens: the service mesh does.
- Manage passwords: Keycloak does.
- Terminate TLS: the ingress does.
- Write authorization relationships: provisioning outside the application does (ADR-024).

### **What the application does**
- Reads the user's identity and roles from the mesh-injected headers `x-user-id` and `x-user-roles`.
- Checks each protected request against SpiceDB in `fine-grained` mode, failing closed (ADR-024, ADR-030).
- Runs the business logic and the simulation.

---

## Appendix A: HDR Histogram for Million-Scale Trials

**Decision:** High Dynamic Range (HDR) Histogram approach evaluated and determined to be **Not Applicable**

> **Note:** This appendix discusses **HDR Histogram** (a data structure for recording value distributions), not to be confused with **HDR PRNG** (the deterministic pseudo-random number generator used elsewhere in this codebase for reproducible sampling).

### What is HDR Histogram?

High Dynamic Range (HDR) Histogram is a space-efficient data structure for recording and analyzing value distributions. It uses logarithmic bucketing to compress millions of observations into a fixed-size histogram (~10-50KB) while maintaining configurable precision.

**Typical benefits:**
- Constant memory footprint regardless of sample count
- O(1) percentile queries
- Histogram merging for distributed aggregation
- Efficient serialization for persistence

### Why HDR Histogram Was Considered

For large-scale Monte Carlo simulations (1M+ trials), memory consumption of sparse storage could become a concern:
- Current sparse map: 1M trials × 50% probability × 12 bytes/entry = ~6MB per risk
- HDR histogram: Fixed ~10-50KB regardless of trial count

This appears to offer a 100x memory reduction for high-volume simulations.

### Why HDR Histogram Is Not Used

**Critical incompatibility with trial-level aggregation:**

The current architecture requires exact trial-by-trial summation for portfolio aggregation:

```scala
// Required aggregation semantics:
val allTrialIds = Set(0, 1, 2, ..., 9999)
allTrialIds.map { trialId =>
  trialId -> (
    riskA.outcomeOf(trialId) + 
    riskB.outcomeOf(trialId) + 
    riskC.outcomeOf(trialId)
  )
}
```

HDR histograms cannot provide `outcomeOf(trialId)` - they only know "bucket 5000-6000 had 47 occurrences". This breaks:

1. **Exact aggregation:** Cannot sum losses for specific trial IDs across risks
2. **Monoid composition:** `TrialOutcomes.combine` requires trial-level granularity
3. **Hierarchical merge:** Bottom-up tree aggregation depends on matching trial sequences
4. **Provenance/reproducibility:** Cannot reconstruct exact trial outcomes from bucketed histogram

### Technical Comparison

| Aspect | Sparse Storage (Current) | HDR Histogram (Rejected) |
|--------|-------------------------|-------------------------|
| **Memory (10k trials, p=0.01)** | ~1.6KB (100 entries) | ~10KB (fixed overhead) |
| **Memory (1M trials, p=0.5)** | ~6MB (500k entries) | ~50KB (compressed) |
| **Trial-level access** | ✅ O(1) lookup by trialId | ❌ Not supported |
| **Exact aggregation** | ✅ Trial-wise summation | ❌ Approximate merge |
| **Parallel scaling** | ✅ Lock-free pure functions | ⚠️ Synchronized updates |
| **Distributed compute** | ✅ Partition trials across workers | ❌ Loses trial alignment |
| **Provenance** | ✅ Full trial reconstruction | ❌ Lossy compression |
| **Percentile queries** | ✅ O(log n) via lazy TreeMap | ✅ O(1) from histogram |

### Alternative Scaling Path: Horizontal Distribution

Instead of algorithmic compression (HDR), the current architecture scales horizontally through referential transparency:

```scala
// Each worker computes disjoint trial range
workers.map { case (worker, trialRange) =>
  worker.execute {
    val sampler = RiskSampler.fromDistribution(...)
    trialRange.map(t => t -> sampler.sampleLoss(t)).toMap
  }
}.reduce { (mapA, mapB) =>
  // Merge disjoint maps - O(n) but no trial overlap
  mapA ++ mapB
}
```

**Benefits of horizontal scaling:**
- Pure functions enable trivial distribution (no coordination)
- Deterministic PRNG allows any trial partitioning strategy  
- Associative merge preserves exact aggregation semantics
- Works with current codebase (zero architectural changes)

### Conclusion

Sparse storage using `Map[TrialId, Loss]` is the optimal approach because:

1. **Sparse efficiency:** Already memory-efficient for typical low-probability events
2. **Exact semantics:** Preserves mathematical correctness of portfolio aggregation
3. **Horizontal scaling:** Achieves 100M+ trial scale through distribution, not approximation
4. **Provenance intact:** Maintains full reproducibility guarantees
5. **Architecture simplicity:** No need for storage abstraction layer or mode switching

HDR Histogram would require fundamental architecture changes (approximate merge, loss of provenance) for questionable memory savings at scales the application is unlikely to encounter.

**Decision:** Mark HDR Histogram as "Evaluated - Not Applicable" and continue with sparse storage approach.

---

### **Key Architectural Decisions**

The architecture decision records themselves are the single source of truth:
every `docs/dev/decision-records/ADR-*.md` file present is in force, whatever its
Status field says (see the ADR meta-template, `ADR-00X.md`, for structure). A
record that is no longer in force is moved to `docs/archive/decision-records/`,
where it stays readable and is not maintained against the code. No summary copy
is maintained here — a duplicated index drifts from the files it summarizes.

