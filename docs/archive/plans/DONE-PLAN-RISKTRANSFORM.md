# PLAN — RiskTransform (Mitigation): Knowledge Consolidation & Open Decisions

Status: **Implemented.** Every item has landed green. M4 slices 9 and 10
(§7.6.18, §7.6.19) were the last code, and BATS suites C and A passed on 2026-11-20.
The last step, routing the "loss is dampened" material into user documentation,
landed on 2026-11-20.
Created 2026-07-16. On 2026-07-17 the user decided
and the following was implemented: B.8 defect fixes, D2 Option 1 (delete `Equal`),
D6 Option 1 (retarget to `TrialOutcomes`); D3 was decided (Option 1, cache raw)
as policy — no code exists to wire it yet. D1 is decided (stratified
`TransformSpec` + `TransformPipeline` design locked; build deferred to the first
consumer; the trait was later renamed `ResultTransformSpec` — §7 OD-2 ruling
2026-08-08, `TransformPipeline` unchanged). D4 was decided on 2026-09-14 (§4 D4,
§8.16). D5 is ruled by §7.6.2 Decision 2: the client-facing mitigation contract is
split by surface, and ADR-040 and the ADR-017 amendment state it. M4 slices 1, 2,
3, 4, 5, 7 and 8 have landed; slice 6 (§7.6.17) is approved and implemented.
Source material: `PLAN-MONOID-RISKRESULT-AND-MITIGATION.md` Part B (B.0–B.8, which
remains the historical record and scoring of the design space),
`docs/archive/plans/milestone-2b-cache-and-decisions.md` (DD-15 through DD-19),
ADR-001 (correct-by-construction), ADR-003 (provenance).
Purpose: a single pickup point for mitigation work. Every decision below follows
the decision-guide format: goal and context, options, recommendation (labelled).

---

## 1. Current state — verified facts (updated 2026-07-17)

- `RiskTransform` is a `case class` wrapping a single function
  `run: TrialOutcomes => TrialOutcomes` (retargeted 2026-07-17, decision D6), in
  `modules/common/.../domain/data/RiskTransform.scala` — a shared module, so it
  is public API for both server and frontend builds.
- Operations: `applyDeductible`, `capLosses`, `scaleLosses`, `insurancePolicy`,
  `filterBelowThreshold`. All work per-trial on the sparse
  `Map[TrialId, Loss]` inside `TrialOutcomes`.
- Constructor parameters are Iron-refined (`NonNegativeLong` /
  `NonNegativeDouble`); the four single-parameter constructors are total.
  `insurancePolicy` returns `Validation` for the cross-field rule
  `cap > deductible` (B.8 fixes, implemented 2026-07-17).
- `Identity[RiskTransform]` is lawful (ordered composition, `l` then `r`);
  property tests live in `RiskTransformSpec`, including a property that every
  transform preserves `nTrials` (required by the `TrialOutcomes.combine`
  alignment invariant).
- **Zero production callers.** No service, controller, or endpoint references
  the type (grep-verified 2026-07-16 and 2026-07-17). Consequence: the fixes
  above were local, non-breaking edits; anything further becomes a breaking
  change the moment a call path exists.
- No transform records provenance (ADR-003 gap) — see D4.
- A transform applies to any node's result, leaf or portfolio, by acting on
  its `trials` field (since D6; before that it accepted only
  `RiskResult`, so portfolio results were out of reach).
- The pipeline stage is decided: B3, result-stage endomorphism (monoid plan
  B.5/B.6). Portfolio-stage mitigation (B4) was scored and not chosen; if it
  ever returns, it must be an operation applied after aggregation, outside the
  combine (it would otherwise break the associativity law).

## 2. Defects (monoid plan B.8) — ✅ FIXED 2026-07-17

Fixed before any production wiring existed, as required. What was done:

1–3. The three `require` guards (scale factor ≥ 0, deductible ≥ 0,
cap > deductible) are gone. Single-field rules moved into Iron-refined
parameter types (`NonNegativeLong`, new alias `NonNegativeDouble` with
`ValidationUtil.refineNonNegativeDouble`), making `applyDeductible`,
`capLosses`, `scaleLosses`, and `filterBelowThreshold` total. The cross-field
rule lives in `insurancePolicy`, which returns
`Validation[ValidationError, RiskTransform]`. `capLosses` and
`filterBelowThreshold` gained the non-negativity constraint they previously
lacked (user-approved narrowing).

4. `given Equal[RiskTransform] = Equal.default` deleted (decision D2 below).

Also removed: `RiskResult.withOutcomes`, whose only callers were the transform
constructors (user-approved; zero call sites after D6).

**Shared root cause (still true for the remaining decisions):** a transform is
an opaque function, not data. It cannot be compared, hashed, serialized, or
logged. D1, D4, and D5 all run into this fact.

## 3. Constraints inherited from the locked cache decisions

- **DD-16/DD-18:** cache keys hash only simulation-relevant projections; cache
  values are identity-free content. A function can never enter a key or a
  value — only reified parameter data stored in the node's JSON can.
- **DD-15 → Option B:** portfolio results are not cached. The transform-versus-
  portfolio-cache interaction is therefore moot for now; the leaf path is the
  only cached path.
- **DD-19 (closed 2026-07-18 → (c)+(d) + A′):** `riskId` deleted; `NodeProvenance`
  becomes the content-only record; provenance lives on `RiskResult` only,
  attribution is structural. D4 below is thereby unblocked (itself still open).

## 4. Decisions

### D1 — Reify transforms as data (`TransformSpec`)? — ✅ DECIDED (2026-07-17): stratified design locked, build deferred

> **Naming update (2026-08-08, §7 OD-2 ruling):** the trait sketched below ships
> as `ResultTransformSpec` (two-stage naming: it is specifically the
> result-stage spec, sibling to `RiskLeafTransform`). `TransformPipeline` keeps
> its name. The sketch is preserved verbatim as the decision record.

**Decision (user, 2026-07-17):** Reify, with the **stratified** design — atomic
operations plus a flat pipeline, no recursion:

```scala
sealed trait TransformSpec  // pure data: comparable, hashable, serializable
object TransformSpec {
  final case class ApplyDeductible(deductible: NonNegativeLong)       extends TransformSpec
  final case class CapLosses(cap: NonNegativeLong)                    extends TransformSpec
  final case class ScaleLosses(factor: NonNegativeDouble)             extends TransformSpec
  final case class FilterBelowThreshold(threshold: NonNegativeLong)   extends TransformSpec
  final case class InsurancePolicy private (deductible: NonNegativeLong, cap: NonNegativeLong)
      extends TransformSpec
  object InsurancePolicy {   // cross-field rule cap > deductible (ADR-001)
    def create(deductible: NonNegativeLong, cap: NonNegativeLong)
        : Validation[ValidationError, InsurancePolicy]
  }

  def toTransform(spec: TransformSpec): RiskTransform   // single exhaustive match
  given Equal[TransformSpec] = Equal.default            // lawful: structural equality on scalar data
  given JsonCodec[TransformSpec]                        // discriminated; per-case Raw + mapOrFail
                                                        // (DistributionParams precedent, Provenance.scala)
}

final case class TransformPipeline(steps: List[TransformSpec])
object TransformPipeline {
  val empty: TransformPipeline = TransformPipeline(Nil)
  given Identity[TransformPipeline]   // list concatenation; empty = identity;
                                      // associative, deliberately NOT commutative (order matters)
  def toTransform(p: TransformPipeline): RiskTransform =
    p.steps.foldLeft(RiskTransform.identityTransform)((acc, s) => acc.andThen(TransformSpec.toTransform(s)))
  // law to test: toTransform(a <> b) behaves as toTransform(a) andThen toTransform(b)
}
```

Design properties the decision rests on: the pipeline is an ordered list —
position is application order; interpretation folds front-to-back with
`andThen`; combining pipelines is list concatenation (appends, never reorders);
equality means same operations in the same order. Flattening is safe because
composition is associative; order is never touched. The rejected recursive
alternative (`Sequence` as a case of the trait) gave the same ordered sequence
multiple representations, required special recursive serialization
(trigger #7), and departed from the repo's flatten-recursion storage strategy
(`RiskPortfolio.childIds`, `RiskTree`'s private wire shape). Full ADR-by-ADR constraint sweep:
conversation record 2026-07-17; every accepted ADR is satisfied without
exception or workaround.

**Build is deferred to the first consumer** (D5 endpoint, D4 provenance
wiring, or other concrete mitigation use case). Reason: `RiskTransform` has
zero production callers, so building now would add public shared-module API
with zero call sites — a MUST-FIX dead-code state under the
code-quality-review checklist (§4). Implementation starts from the sketch
above.

Original decision write-up kept below for the record.

**Decision goal and context.** Equality, caching, API exposure, and provenance
all fail on the same fact: a transform is an opaque function. The decision is
whether to introduce a data description of a transform — a sealed trait with
one case per operation, carrying Iron-refined parameters — plus an interpreter
that builds the executable `RiskTransform` from it. New type in a shared
module → decision trigger #4.

**Options.**

1. **Reify.** `sealed trait TransformSpec` (data, validated by smart
   constructors) + interpreter to `RiskTransform` (function). The spec is
   comparable, hashable, serializable; the function becomes internal machinery.
   Cost: a new shared type with codec and tests.
2. **Stay function-only.** Fix the B.8 defects in place (Iron parameters on the
   smart constructors, delete the `Equal` instance) and keep no data form.
   Cost: transforms remain unstorable and uncomparable; any later caching, API,
   or provenance work reopens this decision under breaking-change pressure.

**Recommendation (mine):** Option 1, but sequenced with the first real use
case rather than built speculatively now. Do the B.8 Iron fixes on the
constructors either way — they are independent of reification.

### D2 — The unlawful `Equal[RiskTransform]` instance — ✅ DECIDED & DONE (Option 1, 2026-07-17)

**Decision goal and context.** The instance was wrong and consumed by
nothing; it waited in a shared module for a caller to trip over it. A lawful
`Equal` cannot be written for a bare function (function equality is
undecidable; reference comparison and sample-based comparison are both
incorrect), so the only real fix is deriving `Equal` from reified data —
which is D1.

**Decision (user, 2026-07-17): Option 1 — deleted.** If D1 Option 1 later
reifies transforms, reintroduce `Equal` derived from the spec, with a
law-suite case that exercises it directly. Option 2 (keep until D1 resolves)
was rejected: it left a known-unlawful instance public in `common` for no
benefit.

### D3 — Caching policy for mitigated results (monoid B.7 decision 3) — ✅ DECIDED (Option 1, 2026-07-17)

**Decision (user, 2026-07-17): Option 1 — cache raw simulation results; apply
the transform at the resolver edge on every read.** Consequences: transform
parameters never enter the `LeafSimContent` cache-key projection (DD-16), and
milestone-2b Phase A can design the cache key without any transform fields.
No code exists to wire yet; this is policy, recorded for Phase A and for the
first mitigation wiring. Original decision text kept below for the record.

**Decision goal and context.** When a transform is wired into the read path,
does the cache store the raw simulation result (transform applied on every
read) or the post-transform result (transform identity in the key)? Must be
decided before wiring; it also decides whether transform parameters enter the
`LeafSimContent` projection (DD-16).

**Options.**

1. **Cache raw; apply the transform at the resolver edge on every read.** The
   key excludes transform parameters (they do not affect the cached raw
   content). One cache entry serves any number of transform variants —
   comparing mitigation scenarios over the same risks costs zero extra
   simulations. Per-read cost: one linear pass over the outcomes map.
2. **Cache post-transform results.** The key must include the transform's
   reified spec (requires D1 Option 1): one entry per (content, spec) pair.
   Saves the per-read pass; multiplies entries per mitigation variant.

**Recommendation (mine):** Option 1. It matches the locked identity-at-the-
edge design (DD-16/DD-18: the cache stores what was simulated; everything
request-specific is attached at the edge), and the avoided work is a linear
map pass, not a simulation. Revisit only if measurement shows transform
application dominating read latency.

### D4 — Provenance of a transform application (monoid B.7 decision 5) — ✅ DECIDED (2026-09-14)

A transform application is analytically meaningful and must be explainable
(ADR-003), so it needs a representation for "transform X with parameters Y was
applied". That representation is `MitigationApplicationRecord`, and §8.16 rules
where the records live: on the `applied` field of the `ValuationResult` the
mitigated fold returns, server-side. They are not carried on the wire; the
response tags each reading with `withMitigations`, and the client already holds
each mitigation's `spec` and `resolvedScope` from the tree read (§7.6.2
Decision 4).

The derivation behind this placement is in
[`docs/scratch/MITIGATION-VALUATION-EXPLAINED.md`](../../scratch/MITIGATION-VALUATION-EXPLAINED.md);
consult it before re-opening the question.

### D5 — Client-facing mitigation API (monoid B.7 decision 4) — ✅ DECIDED (§7.6.2 Decision 2)

If mitigation becomes a concept clients send and receive, that is an API-shape
decision (trigger #1) requiring its own ADR. It presupposed D1 Option 1 (only
data can cross the API boundary). §7.6.2 Decision 2 rules the contract split by
surface: the analysis read contract is ADR-040, and the tree write path is the
ADR-017 amendment (§7.6.9).

### D6 — Transform input type (added 2026-07-17) — ✅ DECIDED & DONE (Option 1)

**Decision goal and context.** Monoid Part A introduced `TrialOutcomes` (trial
count + sparse trial→loss map) as a standalone type, which did not exist when
`RiskTransform` was written against `RiskResult`. Every operation only reads
and writes the loss map; none touches node identity or provenance. The B.8
constructor rewrite forced the question: fix the input type in the same pass,
or rewrite the constructors twice.

**Decision (user, 2026-07-17): Option 1 — `run: TrialOutcomes => TrialOutcomes`.**
A transform now applies to any node's result (leaf or portfolio) via its
`trials` field and cannot see identity or provenance. The alternative
(keep `RiskResult => RiskResult`) preserved the portfolio limitation and
guaranteed a second, breaking rewrite once callers exist. Accepted cost:
`nTrials` is visible to a transform; a `RiskTransformSpec` property asserts
every constructor-built transform preserves it. This does not reopen the
pipeline-stage decision (B3 stands).

## 5. Sequencing (updated 2026-07-17)

1. ~~B.8 `require` fixes + D2~~ ✅ done 2026-07-17, together with D6.
2. ~~D3 before any wiring~~ ✅ decided 2026-07-17 (Option 1, cache raw).
3. ~~D1 design~~ ✅ decided 2026-07-17 (stratified `TransformSpec` +
   `TransformPipeline`; sketch in D1 above; trait since renamed
   `ResultTransformSpec` — §7 OD-2). **D1 build** lands in §7 M1 (the first
   consumer has arrived).
4. Remaining, in order of external trigger:
   - **D1 build** — with the first consumer, starting from the locked sketch.
   - ~~**D4**~~ ✅ decided 2026-09-14 (§4 D4, §8.16).
   - ~~**D5**~~ ✅ ruled by §7.6.2 Decision 2; ADR-040 holds the read contract.
5. None of the remaining items blocks milestone-2b Phase A.

---

## 6. First-consumer concept (high level — not a build spec yet)

Recorded at concept level. Signatures, codecs, and file inventory are deferred
to a build plan; this section fixes the shape of the idea, not the details.

**Mitigation is a first-class, explicit domain concept — not a baked parameter
edit.** It must be visible, queryable, toggleable, comparable with/without, and
recorded as a provenance step. Dissolving a mitigation into edited node numbers
and keeping only a metadata trace is rejected.

- **Two stages, named.** `RiskResultTransform` (result-stage,
  `TrialOutcomes => TrialOutcomes` — the current `RiskTransform`, to be renamed)
  for effects with no parameter preimage (hard cap, deductible).
  `RiskLeafTransform` (parameter-stage, `RiskLeaf => RiskLeaf`) for
  likelihood/severity parameter changes — a **product** of a `LikelihoodTransform`
  on the probability and a `DistributionTransform` on the distribution, either
  component the identity. Product (disjoint fields, commuting), unlike the
  result-stage pipeline, which is an ordered, non-commutative composition.
  (`docs/archive/plans/DONE-PLAN-LOSS-SHAPE-ALGEBRA.md` has since replaced the product with a coproduct of
  a relative and an absolute case, and the arrow's object with `LeafParams` rather
  than the whole leaf — see the supersession note at §7.1.3. The relative case is
  still a product of two commuting components.)
- **Explicit representation, stored in versioned tree content** — either on the
  affected node or associated with the tree with a transparent node mapping.
- **Effective node derived at resolution:** parameter-stage before simulation,
  result-stage at the resolve edge (D3). Caching the effective
  (post-parameter-mitigation) leaf's simulation is an orthogonal efficiency
  choice, keyed on effective content; it does not touch the explicitness
  requirement.
- **Targeting is a transparent node predicate; mechanism VQL.** **Decided:
  tree-associated** — `RiskTree` gains a top-level `mitigations` collection in the
  versioned blob; on-node is only the degenerate single-node mapping. **Range
  expressiveness decided (B):** extend the *typed* range to full formulas
  (`∧`/`¬`/`∃`, closed-world negation) rather than adapter-derived predicates — a
  sibling vql-engine change (`docs/archive/plans/MITIGATION-PRE-PLANNING.md` §P-4). A
  mitigation's targeting predicate is a **restricted** sublanguage (closed in x, no answer variables, no quantifiers, no mitigation-state predicates; §8.4-3. Targeting ranges over the node sort only, and mitigation-state predicates are permanently barred (self-reference/fixpoint), so there is no other sort to quantify over — the no-quantifier rule costs no expressiveness).

**Open research feeding this concept:**

- **VQL soundness for targeting.** Exact-mode FOL predicate over the node domain
  gives crisp, deterministic, reproducible selection — sound for targeting.
  Keep two uncertainties separate: mitigation **coverage/rollout** across a
  population of nodes/instances is a sound vague-quantifier + sampler use;
  mitigation **efficiency/effect-size** on one node is not a quantifier concept
  and belongs in the Monte Carlo layer as a distribution-valued transform
  parameter sampled per trial. Conflating them is a category error.
- **Asset / knowledge-graph transferability.** The VQL knowledge base is a
  relational fact store already shaped around assets–risks–mitigations (engine
  example domain). Register currently feeds only the risk tree
  (`RiskTreeKnowledgeBase`: domain = tree nodes, structural predicates + sim
  functions). An asset / company-configuration graph is additive — a second KB
  source joined to risks by type/instance — and needs no engine change. The
  explicit-mitigation + VQL-targeting model transfers directly, with targeting
  predicates ranging over asset-graph relations instead of tree structure —
  asset attributes would be modelled as relational predicates (the same atom
  shape as today's `leaf(x)` / `child_of(x, …)`), since the targeting fragment
  admits predicate atoms but no attribute-access or function terms; keeping
  mitigation explicit is precisely what makes that future join possible. Node
  identity should move from name-based to stable-id-based before this.

**Scope.** Risk planning does not include asset scope. The mitigation design
targets the risk tree only. The requirements below keep an asset / knowledge-graph
extension open without building it now.

**Requirements carried into the build plan:**

- **Source-agnostic targeting.** The mitigation's targeting predicate must not be
  hard-wired to tree structure. It selects a set of targets through an interface
  that ranges over tree nodes today and can range over asset-graph elements later,
  with no change to the mitigation entity or its persistence — only the predicate's
  backing source changes.
- **Stable-id identity.** Mitigation targeting resolves to and stores stable node
  ids, never node names. The name-keyed VQL domain
  (`RiskTreeKnowledgeBase`, `Value(Asset, node.name.value)`) must be reconciled to
  id-based identity so targeting survives duplicate/renamed names and future
  multi-instance asset elements. The mechanism was ruled on 2026-11-13 as
  §7.6.12 decision 16: the browser rewrites every name to an identifier, and
  the server refuses a predicate that holds a name.

**Algebra (settled framing).** Three complementary structures, none in conflict:

1. **Commutative** aggregation monoid on `TrialOutcomes` — per-trial sum of
   children (ADR-009). Job: combine siblings into a portfolio.
2. **Non-commutative** mitigation-composition monoid on transforms — ordered
   composition (`Identity[RiskTransform]` / `Identity[TransformPipeline]`). Job:
   stack several controls on one node, in order.
3. **Monoid action** `Mits × Tree → Tree` — a scoped set of mitigations acting on
   a tree, folded at the right stage. Job: "apply these mitigations to this tree."
   Refinement: it is a **trace monoid** — scoped mitigations commute iff their
   scopes are disjoint, so order matters only where scopes overlap.

Consequences that follow from this framing:

- **Associativity invariant.** The aggregation combine is a pure per-trial sum
  with no mitigation logic. A mitigation transforms the values a combine
  **consumes** (a leaf operand) or **produces** (a node's finished aggregate),
  never the summation **step** — which keeps aggregation lawful (the old B4 point).
- **Scope ≠ affected set.** A mitigation directly transforms its **scoped** nodes;
  the **effect propagates** to all ancestors via aggregation (a portfolio benefits
  without being in scope). UI/provenance distinguish *directly-scoped* from
  *affected-by-descendant*.
- **Resolution is the action.** Because mitigations live in tree content, applying
  them is effectively `Tree → ResolvedTree`; resolving each predicate's scope
  against the tree is part of computing the action, so it recomputes per
  tree-version (memoized). Binding (type-check) is schema-stable and independent of
  ordinary tree edits.

---

## 7. Build plan (continuation, 2026-08-08)

Implements the §6 concept and the rulings recorded in
`docs/archive/plans/MITIGATION-PRE-PLANNING.md` ("Decisions (ruled)"). The sibling
vql-engine work is delegated under the contract
`../vague-quantifier-logic/PROMPT-VQL-RANGE-AND-TARGETING.md` (AC-1…AC-10);
this plan designs against those acceptance criteria and contains **no engine
changes**.

### 7.0 Phases and dependencies

| Phase | Scope | Module(s) | Depends on |
|---|---|---|---|
| **M1** | Domain model: renames, reified transform specs, `Mitigation` entity, tree-level collection + codecs, pure application algebra | `common` (+ tests) | nothing |
| **M2** | Persistence + resolution: Irmin storage paths, resolver-edge wiring (effective tree, result-stage application), mitigation-application record, override staleness detection | `server` (+ tests, server-it) | M1 |
| **M3** | VQL targeting & analytics: `Predicate` target variant, targeting-sublanguage validation, scope resolution via `satisfyingSet`, KB schema (`Mitigation` sort, `mitigate`, precomputed `mitigated`/`unmitigated`), KB memoization (P-2/P-3), engine version bump | `common`, `server`, `build.sbt` | M1, M2, engine AC-1…AC-10 delivered |
| **M4** | API surface + frontend: tree-PUT mitigation buckets, LEC endpoint selection parameter, per-node readings tagged with the mitigations that produced them, mitigation selection UI (see OD-3), two-tier badges, override edit-popup + stale badge | `common`, `server`, `app` | M1–M3 (badges/selection UI need only M1–M2; predicate-scope UI needs M3) |
| **M5** | Mitigation-aware change visibility: problem space recorded in §7.7 — **no design yet, planned only after M1–M4 have landed** (user ruling on OD-4, 2026-08-08) | TBD | M1–M4 landed |

**Staging superseded for targeting (2026-08-10):** §8.2 is the
authoritative phase map — targeting (the `Predicate` variant, sublanguage
validation, scope resolution) moves from M3 into M1R, and KB + scope
memoization moves into M2. The M1 sections below describe the as-built
`Nodes`-based code, which stays until M1R lands (§8.2); §7.1.4's
target-invariant lines and §7.3's targeting bullets are superseded by §8.

**Detail level.** M1 and M2 are specified to implementation grade below (exact
signatures, file inventory). M3 and M4 are scoped as work items with their
interfaces named but not frozen; each is elevated to implementation grade in a
continuation section of THIS document (§7.5, §7.6) and presented for approval
before its first source edit (G3). Rationale: M3's exact signatures depend on
the delivered engine API (AC-5's final shape), and M4's on what M2/M3 actually
expose — freezing them now would speculate. This staging is itself an open
decision (OD-1) until approved.

**Versioning.** PATCH bump on landing each phase (mirror `APP_VERSION` to
`.env` and `.env.irmin`); MINOR when this plan closes. The M3 vql-engine bump
is a first-party sibling artifact (`com.risquanter %%% vql-engine`): exact pin
per ADR-020 §1; the 14-day cooldown (§10) targets external publishers and does
not apply, noted here as the pin-site rationale.

### 7.1 M1 — Domain model (`common`)

#### 7.1.1 Rename `RiskTransform` → `RiskResultTransform`

File `domain/data/RiskTransform.scala` is renamed to
`RiskResultTransform.scala`; the type, companion, and all members keep their
current shapes with only the type name changed (behaviour untouched):

```scala
case class RiskResultTransform(run: TrialOutcomes => TrialOutcomes) {
  def apply(outcomes: TrialOutcomes): TrialOutcomes
  def andThen(that: RiskResultTransform): RiskResultTransform
  def compose(that: RiskResultTransform): RiskResultTransform
}
object RiskResultTransform {
  val identityTransform: RiskResultTransform
  given Identity[RiskResultTransform]
  given Debug[RiskResultTransform]
  def applyDeductible(deductible: NonNegativeLong): RiskResultTransform
  def capLosses(cap: PositiveLong): RiskResultTransform
  def scaleLosses(factor: RetentionFactor): RiskResultTransform
  def insurancePolicy(deductible: NonNegativeLong, cap: PositiveLong): Validation[ValidationError, RiskResultTransform]
  def filterBelowThreshold(threshold: NonNegativeLong): RiskResultTransform
}
```

Test suite `RiskTransformSpec.scala` renamed to `RiskResultTransformSpec.scala`
(assertions unchanged). The stale comment in `iron/OpaqueTypes.scala` line ~80
referencing `RiskTransform.scaleLosses` is updated in the same pass.

#### 7.1.2 Result-stage spec reified (D1 sketch, renamed)

D1's locked sketch is built now (the first consumer has arrived), with the
trait renamed `TransformSpec` → `ResultTransformSpec` to match the two-stage
naming. **This is a deviation from D1's approved names — flagged as OD-2.**
New file `domain/data/ResultTransformSpec.scala`:

```scala
sealed trait ResultTransformSpec
object ResultTransformSpec {
  final case class ApplyDeductible(deductible: NonNegativeLong)     extends ResultTransformSpec
  final case class CapLosses(cap: PositiveLong)                     extends ResultTransformSpec
  final case class ScaleLosses(factor: RetentionFactor)             extends ResultTransformSpec
  final case class FilterBelowThreshold(threshold: NonNegativeLong) extends ResultTransformSpec
  final case class InsurancePolicy private (deductible: NonNegativeLong, cap: PositiveLong)
      extends ResultTransformSpec
  object InsurancePolicy {
    def create(deductible: NonNegativeLong, cap: PositiveLong)
        : Validation[ValidationError, InsurancePolicy]              // cross-field: cap > deductible
  }
  def toTransform(spec: ResultTransformSpec): RiskResultTransform   // single exhaustive match
  given Equal[ResultTransformSpec] = Equal.default
  given JsonCodec[ResultTransformSpec]   // discriminated; per-case Raw + mapOrFail (DistributionParams precedent)
}

final case class TransformPipeline(steps: List[ResultTransformSpec])
object TransformPipeline {
  val empty: TransformPipeline
  given Identity[TransformPipeline]      // list concatenation; associative, NOT commutative
  given Equal[TransformPipeline] = Equal.default
  given JsonCodec[TransformPipeline]
  def toTransform(p: TransformPipeline): RiskResultTransform
  // law (tested): toTransform(a <> b) ≙ toTransform(a) andThen toTransform(b)
}
```

#### 7.1.3 Param-stage: `RiskLeafTransform` product

**SUPERSEDED by `docs/archive/plans/DONE-PLAN-LOSS-SHAPE-ALGEBRA.md`, which has landed. The signatures
below must not be implemented; they are the record of what M1 was authorized to
build.** What ships in `domain/data/RiskLeafTransform.scala` is three coproducts in
place of the product, and the relative and absolute kinds are now separate types
rather than an `Override` case inside each component:

```scala
sealed trait RelativeLikelihood        // Keep | Scale(factor: RetentionFactor)
sealed trait RelativeSeverity          // Keep | ScaleSeverity(factor: RetentionFactor)
sealed trait AbsoluteReplacement       // Likelihood(probability) | Severity(shape) | Both(probability, shape)
final case class LeafParams(probability: Probability, shape: DistributionShape)
object RiskLeafTransform               // no constructor: the severity-scaling arithmetic only
```

Four consequences for reading the rest of this plan. `LikelihoodTransform` is
`RelativeLikelihood` and `DistributionTransform` splits into `RelativeSeverity` and
`AbsoluteReplacement`. `OverrideDistributionParams` is gone, and an absolute
replacement names a whole `DistributionShape` instead of six optional fields, so
there is no mode invariant left for it to re-validate. `RiskLeafTransform` is no
longer a product case class, so it has no `identity` value and no codec; the
identity arrow is `MitigationSpec.LeafRelative(Keep, Keep)`. And `applyTo` moved to
`LeafStageSpec` and now transforms `LeafParams` rather than a whole `RiskLeaf`,
because identity, name, parent and seed identity are outside a transform's reach.
`RetentionFactor` and `ResidualProbability` are `case class` wrappers rather than
the Iron aliases the comment below names.

```scala
sealed trait LikelihoodTransform
object LikelihoodTransform {
  case object Keep extends LikelihoodTransform                              // identity component
  final case class Scale(factor: RetentionFactor) extends LikelihoodTransform
      // factor and probability are both at most 1, so probability × factor stays
      // inside Probability's closed [0, 1] domain and needs no clamp
  final case class Override(probability: ResidualProbability) extends LikelihoodTransform
      // strictly above zero: an author may declare a leaf that never occurs,
      // a mitigation may not assert that a risk has been prevented
  given Equal[LikelihoodTransform] = Equal.default
  given JsonCodec[LikelihoodTransform]
}

sealed trait DistributionTransform
object DistributionTransform {
  case object Keep extends DistributionTransform
  final case class ScaleSeverity(factor: RetentionFactor) extends DistributionTransform
      // lognormal: scales minLoss/maxLoss, flooring the lower bound and taking the
      // ceiling of the upper so the fitted interval can only widen;
      // expert: scales quantiles — one semantic op per representation
  final case class Override(params: OverrideDistributionParams) extends DistributionTransform
  given Equal[DistributionTransform] = Equal.default
  given JsonCodec[DistributionTransform]
}

// Iron aliases in iron/OpaqueTypes.scala + refine helpers in iron/ValidationUtil.scala:
// type RetentionFactor     = Double :| (Greater[0.0] & LessEqual[1.0])
// type ResidualProbability = Double :| (Greater[0.0] & LessEqual[1.0])
// def refineRetentionFactor(value: Double, fieldPath: String): Either[List[ValidationError], RetentionFactor]
// def refineResidualProbability(value: Double, fieldPath: String): Either[List[ValidationError], ResidualProbability]

/** Absolute replacement of a leaf's distribution — the expert-supplied post-mitigation shape.
  * Same mode invariant as RiskLeaf (expert ⇒ percentiles+quantiles; lognormal ⇒ minLoss<maxLoss),
  * validated once via a shared helper extracted from RiskLeaf.create (see 7.1.6). */
final case class OverrideDistributionParams private (
  distributionType: DistributionType,
  percentiles: Option[Array[Double]],
  quantiles: Option[Array[Double]],
  minLoss: Option[PositiveLong],
  maxLoss: Option[PositiveLong],
  terms: Option[PositiveInt]
)
object OverrideDistributionParams {
  def create(
    distributionType: DistributionType,
    percentiles: Option[Array[Double]],
    quantiles: Option[Array[Double]],
    minLoss: Option[PositiveLong],
    maxLoss: Option[PositiveLong],
    terms: Option[PositiveInt],
    fieldPrefix: String = "overrideParams"
  ): Validation[ValidationError, OverrideDistributionParams]
  given Equal[OverrideDistributionParams]        // structural; array fields compared by content
  given JsonCodec[OverrideDistributionParams]
}

/** Product of the two independent components; either may be Keep (identity). */
final case class RiskLeafTransform(
  likelihood: LikelihoodTransform,
  distribution: DistributionTransform
)
object RiskLeafTransform {
  val identity: RiskLeafTransform = RiskLeafTransform(LikelihoodTransform.Keep, DistributionTransform.Keep)
  /** Interpret onto a leaf; the output is a normal RiskLeaf revalidated through RiskLeaf.create. */
  def applyTo(t: RiskLeafTransform, leaf: RiskLeaf): Validation[ValidationError, RiskLeaf]
  given Equal[RiskLeafTransform] = Equal.default
  given JsonCodec[RiskLeafTransform]
}
```

#### 7.1.4 `Mitigation` entity + tree collection

`iron/OpaqueTypes.scala` gains the ADR-018 nominal wrapper (with Tapir/JSON
codecs following the `NodeId` pattern):

```scala
case class MitigationId(toSafeId: SafeId.SafeId)
object MitigationId {
  def fromString(s: String): Either[List[ValidationError], MitigationId]
  // JsonEncoder/JsonDecoder/Schema/Tapir Codec — NodeId pattern
}
```

New file `domain/data/Mitigation.scala`:

```scala
/** SUPERSEDED by §8 (2026-08-10 ruling): explicit-set general targeting is retired;
  * targeting is predicate-first against the delivered vql-engine 0.11.0 contract.
  * The signature below is the as-built M1 state until the §8 rework phase lands. */
sealed trait MitigationTarget
object MitigationTarget {
  final case class Nodes(ids: Set[NodeId]) extends MitigationTarget   // non-empty (checked in Mitigation.create)
  given Equal[MitigationTarget] = Equal.default
  given JsonCodec[MitigationTarget]
}

/** Global cross-mitigation order: ascending numeric key, MitigationId string as the stable
  * tiebreak. The key is the stored source of truth (merge-stable); UI ordering is a skin. */
final case class MitigationPrecedence(key: Int)
object MitigationPrecedence {
  val overrideBaseline: MitigationPrecedence = MitigationPrecedence(-1000)  // preset: applied first, relative ops blend on top
  val default: MitigationPrecedence          = MitigationPrecedence(0)
  val overrideFinal: MitigationPrecedence    = MitigationPrecedence(1000)   // preset: applied last, asserts the mitigated state
  given Equal[MitigationPrecedence] = Equal.default
  given JsonCodec[MitigationPrecedence]
}

sealed trait MitigationSpec
object MitigationSpec {
  /** SUPERSEDED by docs/archive/plans/DONE-PLAN-LOSS-SHAPE-ALGEBRA.md, which has landed: the one LeafStage
    * case is now two, and the stamp is required by the type rather than by a rule.
    * What ships is a `sealed trait LeafStageSpec extends MitigationSpec` grouping
    * `LeafRelative(likelihood: RelativeLikelihood, severity: RelativeSeverity)` and
    * `LeafAbsolute(replacement: AbsoluteReplacement, anchor: NodeId, baseStamp: ContentHash)`.
    * Because only the absolute case carries the anchor and the stamp, and carries
    * both unconditionally, the "REQUIRED iff either component is an Override" rule
    * below no longer exists: a relative statement has nowhere to put a stamp and an
    * absolute one cannot be written without one. Param-stage; leaves only. */
  final case class LeafStage(transform: RiskLeafTransform, overrideBaseStamp: Option[ContentHash]) extends MitigationSpec
  /** Result-stage; any node. */
  final case class ResultStage(pipeline: TransformPipeline) extends MitigationSpec
  given Equal[MitigationSpec] = Equal.default
  given JsonCodec[MitigationSpec]
}

final case class Mitigation private (
  id: MitigationId,
  name: SafeName.SafeName,
  target: MitigationTarget,
  spec: MitigationSpec,
  precedence: MitigationPrecedence
)
object Mitigation {
  /** Cross-field rules (accumulated):
    *  - target Nodes set non-empty
    *  - spec LeafStage with an Override component ⇒ target is a single node AND overrideBaseStamp defined
    *  - spec LeafStage without Override ⇒ overrideBaseStamp empty
    */
  def create(
    id: MitigationId,
    name: SafeName.SafeName,
    target: MitigationTarget,
    spec: MitigationSpec,
    precedence: MitigationPrecedence
  ): Validation[ValidationError, Mitigation]
  given Equal[Mitigation] = Equal.default
  given JsonCodec[Mitigation]
  given Schema[Mitigation]
}

/** One record per applied mitigation. It sits on the `applied` field of the
  * `LossDistribution` the mitigated fold returns, and never inside
  * `NodeProvenance`, which carries no identity. It does not cross the wire:
  * a response tags each reading with the mitigation ids that shaped it, and the
  * client already holds each mitigation's spec and resolved scope from the tree
  * read. (Placement specified by `DONE-PLAN-FBF-VALUATION-TRANSPLANT.md` §3.2.) */
final case class MitigationApplicationRecord(
  mitigationId: MitigationId,
  spec: MitigationSpec,
  resolvedScope: Set[NodeId],
  precedence: MitigationPrecedence
)
object MitigationApplicationRecord {
  given JsonCodec[MitigationApplicationRecord]
  given Schema[MitigationApplicationRecord]
}
```

`domain/data/RiskTree.scala` changes:

```scala
final case class RiskTree(
  id: TreeId,
  name: SafeName.SafeName,
  nodes: Seq[RiskNode],
  rootId: NodeId,
  index: TreeIndex,
  seedVarHighWater: SeedVarId.SeedVarId,
  mitigations: Seq[Mitigation] = Nil          // new field, default keeps all call sites source-compatible
)

// RiskTreeRaw gains  mitigations: Option[Seq[Mitigation]]  (absent in pre-existing blobs → Nil)
// fromNodes / fromNodesUnsafe gain  mitigations: Seq[Mitigation] = Nil  and validate:
//  - mitigation ids unique;  names unique among mitigations (future VQL constants)
//  - every MitigationTarget.Nodes id resolves in the TreeIndex
//  - LeafStage targets are leaves;  (ResultStage targets: any node)
```

#### 7.1.5 Application algebra (pure, shared)

New file `domain/data/MitigationApplication.scala` — the monoid action
`Mits × Tree → Tree`, in `common` so the frontend can later preview
effective parameters client-side:

```scala
/** Which mitigations to apply, each optionally restricted to a subset of its scope
  * (per-(mitigation, node) enablement — OD-3 ruling 2026-08-09). Crosses the wire in
  * M4 in the request body (Decision 3). A NodesOnly restriction intersects with the
  * mitigation's resolved scope at application time: ids outside the current scope no-op. */
sealed trait MitigationSelection
object MitigationSelection {
  case object None extends MitigationSelection
  case object All extends MitigationSelection
  final case class Selected(entries: Map[MitigationId, ScopeRestriction]) extends MitigationSelection
  given JsonCodec[MitigationSelection]
}

sealed trait ScopeRestriction
object ScopeRestriction {
  case object FullScope extends ScopeRestriction                        // whole resolved scope (global toggle)
  final case class NodesOnly(ids: Set[NodeId]) extends ScopeRestriction // explicit per-node enablement
  given JsonCodec[ScopeRestriction]
}

// The two nullary cases shipped as `Inherent` and `Residual`, matching ADR-034's
// valuation names; `None`/`All` above is the pre-rename sketch.

object MitigationApplication {

  /** Per-node applicable mitigations, ascending precedence key, MitigationId tiebreak. */
  def scoped(tree: RiskTree, selection: MitigationSelection): Map[NodeId, List[Mitigation]]

  /** The action's param-stage half: every scoped leaf replaced by its transformed self
    * (Override wins per precedence; relative ops compose in order). Output is a normal
    * RiskTree revalidated through RiskTree.fromNodes — closure by construction. */
  def effectiveTree(tree: RiskTree, selection: MitigationSelection): Validation[ValidationError, RiskTree]

  /** The action's result-stage half for one node: the composed pipeline of every
    * ResultStage mitigation scoping this node, in precedence order (identity when none). */
  def resultTransformFor(nodeId: NodeId, scoped: Map[NodeId, List[Mitigation]]): RiskResultTransform

  /** Applications performed for a resolution — the D-4 records (resolvedScope = the
    * target sets as resolved against this tree version). */
  def applicationRecords(tree: RiskTree, selection: MitigationSelection): List[MitigationApplicationRecord]
}
```

`staleOverrides` (staleness layer 1) is **deliberately NOT here** — it lives in
the server module (§7.2.2a). Decision record: OD-6.

Associativity invariant (tested): `effectiveTree` touches only leaves'
persisted params; `resultTransformFor` is applied by the resolver to a node's
finished `TrialOutcomes` (operand or finished aggregate) — never inside
`TrialOutcomes.combine`.

#### 7.1.6 Shared mode-fields invariant

**SUPERSEDED by `docs/archive/plans/DONE-PLAN-LOSS-SHAPE-ALGEBRA.md`, which has landed. This helper must
not be implemented, and nothing is left for it to do.** The mode rule it shares was
a rule because one type held both modes' fields as `Option`s. `DistributionShape`
is a coproduct whose `Metalog` case holds `QuantileAnchors` and whose `Lognormal`
case holds a `LossRange`, so neither case has an absent field to check for and the
"present" half of the rule is not expressible. The ordering half lives in
`LossRange`'s own smart constructor, and the percentile-quantile pairing half in
`QuantileAnchors`'s. `validateModeFields` and the four `RiskNode.validate*` helpers
are gone, and so is the second caller the extraction existed for —
`OverrideDistributionParams` no longer exists, and an absolute replacement names a
whole validated `DistributionShape`.

The original text follows as the record of what was authorized:

The RiskLeaf mode rule (expert ⇒ percentiles+quantiles present; lognormal ⇒
minLoss < maxLoss) currently lives in `RiskLeaf` (require + create). It is
extracted into one helper used by both `RiskLeaf.create` and
`OverrideDistributionParams.create` (boyscout: single definition):

```scala
// in domain/data/RiskNode.scala (companion-level helper, exact home at implementation)
private[data] def validateModeFields(
  distributionType: DistributionType,
  percentiles: Option[Array[Double]],
  quantiles: Option[Array[Double]],
  minLoss: Option[NonNegativeLong],
  maxLoss: Option[NonNegativeLong],
  fieldPrefix: String
): Validation[ValidationError, Unit]
```

#### 7.1.7 M1 tests

- `RiskResultTransformSpec` (renamed; unchanged assertions).
- New `ResultTransformSpecSpec`: codec round-trip per case; `Equal` lawfulness;
  pipeline law `toTransform(a <> b) ≙ toTransform(a) andThen toTransform(b)`;
  `Identity[TransformPipeline]` laws.
- New `RiskLeafTransformSpec`: `applyTo` produces a valid leaf for every op on
  both representations; `Keep`/`Keep` is identity; `Scale` multiplies the
  probability and stays in range without a clamp; `ScaleSeverity` rounds a
  lognormal's bounds outward and is refused when the lower bound would fall
  below 1; Override replaces wholesale; property — output leaf always passes
  `RiskLeaf.create`.
- New `MitigationEntitySpec`: `Mitigation.create` cross-field rules (all
  accumulation paths); codec round-trip; precedence ordering incl. tiebreak.
- New `MitigationApplicationSpec`: `scoped` ordering; `effectiveTree` closure +
  Override absorption + baseline/final preset semantics; `resultTransformFor`
  composition order. (Staleness tests are M2 —
  `MitigationStaleness` lives server-side, OD-6.)
- `RiskTree` codec: old-format JSON (no `mitigations` key) decodes to `Nil`;
  round-trip with mitigations; `fromNodes` rejects dangling target ids,
  duplicate mitigation ids/names, LeafStage targeting a portfolio.

### 7.2 M2 — Persistence and resolution (`server`)

> **⚠️ This section (2026-08-08) predates §8.6/§8.7 (M1R, 2026-08-13/14) and
> the M2 resolver-edge rulings in §8.8 (2026-08-15); its resolver signatures are
> reconciled in §8.14 (M2 slice 3, implementation-grade), which is the source of
> truth for the trait shape.** The algebra takes
> `resolvedScopes: Map[MitigationId, Set[NodeId]]` (§8.6), not `selection` alone;
> scope is produced by a new `MitigationScopeResolver` (§8.2, §8.8 M2-D1); the
> resolver's per-mitigation output is a `ScopeOutcome` coproduct (§8.8 M2-D2);
> and the resolver is `CachedResultResolver` (§8.8 M2-D4). Still current here:
> the storage shape (§7.2.1), the D3 caching rule (§7.2.2 step 2 — raw
> simulations cached, result-stage transforms applied at the edge), and the
> override staleness function (§7.2.2a, OD-6).

#### 7.2.1 Storage (ADR-004a mapping extended)

One Irmin path per mitigation, mirroring the per-node convention — this is
what makes disjoint mitigation edits auto-merge and puts mitigation conflicts
under the existing byte-level pre-check (ADR-032) with no new machinery:

```
workspaces/<wsId>/risk-trees/<treeId>/mitigations/<mitigationId>  → Mitigation JSON
```

```scala
// infra/irmin/WorkspaceStoragePaths.scala
def treeMitigations(wsId: WorkspaceId, treeId: TreeId): String

// repositories/RiskTreeRepositoryIrmin.scala
//  - writeTree: one IrminTreeEntry per mitigation ("mitigations/{id}") beside meta + nodes
//    (DD-7 whole-subtree replacement keeps working: omitted mitigation = deleted)
//  - read path (getById / getAtCommit): read mitigations/* and pass into RiskTree.fromNodes
```

`RiskTreeRepositoryInMemory` stores whole `RiskTree` values and is expected to
need no change; it is in the inventory in case compilation surfaces one.

#### 7.2.2 Resolver-edge wiring

The resolver trait and its `ensureCached` / `ensureCachedAll` signatures are
specified in §8.14 (`CachedResultResolver`, implementation-grade) — the source
of truth for the trait shape. The wiring below is the behaviour those signatures
serve.

`CachedResultResolverLive` behaviour for a non-`None` selection:

1. `MitigationApplication.effectiveTree(tree, selection)` once per resolution;
   validation failure → `ValidationFailed` (typed channel, ADR-010).
2. `ContentHashIndex.build(effectiveTree)` — cache keys are the **effective**
   leaf content. DD-16's `LeafSimContent` and the cache value shape are
   untouched; a param-mitigated leaf is simply different content. D3 stands:
   the cache stores raw simulations; result-stage transforms are applied at
   the edge on every read and never cached.
3. In `distributionOf`, after a node's result exists (leaf hit/miss or portfolio
   aggregate), match `resultTransformFor(node.id, scoped)`: `None` returns the
   node's outcomes unchanged, `Some(t)` applies `t.run` to its `trials`
   **before returning it to the parent** — the transform acts on the combine's
   operand or finished aggregate, never inside the combine (ADR-009 associativity
   honoured).
4. Tracing: `mitigation.selection` and per-resolution applied-count attributes
   (ADR-002).

The with/without comparison is two resolver calls (`None` vs a selection) —
cheap by design: raw leaf simulations are shared through the content cache
whenever param-stage mitigation leaves a leaf untouched.

#### 7.2.2a Override staleness detection (server — OD-6)

New file `services/cache/MitigationStaleness.scala`:

```scala
/** Staleness layer 1: overrides whose stored base stamp no longer matches the
  * target leaf's current LeafSimContent hash. Fires on any edit path (form,
  * merge, API PUT, time-travel revert); renames/reparents do not fire (DD-16
  * projection). Diagnostic predicate — resolution ignores staleness (frozen
  * expert opinion is the ruled semantics); consumers are handlers that put
  * `staleMitigationIds` into read/update response payloads. */
object MitigationStaleness {
  def staleOverrides(tree: RiskTree): Set[MitigationId]  // compares via ContentHashIndex.hashOf
}
```

Stamp writing is likewise server-side: the tree-PUT path computes
`overrideBaseStamp = ContentHashIndex.hashOf(targetLeaf)` when an Override
arrives or is re-affirmed (M4 wires the endpoints; M2 delivers the function
and its tests).

#### 7.2.3 M2 tests

- `RiskResultResolverSpec` extensions: selection `None` bit-identical to
  today; param-stage: effective leaf simulated + cached under effective hash
  (raw entry untouched — both keys coexist); result-stage leaf transform
  applied before parent aggregation (portfolio aggregate reflects it);
  result-stage on portfolio applied after aggregation; `Only(ids)` subset;
  precedence order respected end-to-end; application records returned/logged.
- `CacheTransparencySpec` extension: with/without pairs share raw-leaf cache
  entries for out-of-scope leaves.
- New `MitigationStalenessSpec`: stale fires on sim-relevant base edits only
  (probability/distribution change → stale; rename/reparent → NOT stale,
  DD-16); re-stamp clears; non-Override mitigations never reported; resolution
  output identical with and without staleness present.
- `serverIt` (`RiskTreeRepositoryIrminSpec` + a new `MitigationPersistenceItSpec`
  if clearer): create/update/read round-trip with mitigations; omitted
  mitigation deleted; branch fork + disjoint mitigation edits merge cleanly;
  same-mitigation edits conflict (byte-level pre-check, ADR-032).

### 7.3 M3 — VQL targeting & analytics (work items; elevate before build)

Superseded in part by §8: the targeting items below (Predicate variant,
sublanguage validation, scope resolution) moved into M1R, and KB
memoization into M2; the remaining M3 scope is listed in §8.2.

- **Engine bump**: `vql-engine` to the AC-1…AC-10 release (exact pin in
  `build.sbt`; breaking `ParsedQuery.range` widening absorbed at the register
  HTTP boundary).
- **`MitigationTarget.Predicate`** (as-built, per §8): the targeting predicate
  is validated in the cross-compiled `common` boundary constructor
  `TargetingPredicate.create` — length-refine → `FOLParser.parse` (the FOL
  formula grammar has no vague-quantifier or answer-variable production, so
  `Q[...]`/answer variables fail at parse by construction) → then three
  accumulated checks on the parsed formula: targeting-fragment membership via
  `FragmentCheck.check(formula, Fragment.Targeting)` (no quantifier nodes, no
  function terms), exactly one free variable, and no `mitigate`/`mitigated`/
  `unmitigated` predicate. New parser boundary → row in ADR-029 §3's table (no
  interpolation; length-capped source; parse-don't-re-parse).
- **Scope resolution** via the engine's `satisfyingSet` (AC-5), resolved per
  tree-version, memoized; resolved sets feed `MitigationApplicationRecord.resolvedScope`.
- **KB schema**: `Mitigation` sort; binary `mitigate(node, mitigation)`;
  precomputed unary `mitigated(x)` / `unmitigated(x)` via the existing
  precomputed-set dispatcher pattern (P-3).
- **KB memoization** (P-2): `RiskTreeKnowledgeBase` built per tree-version
  (keyed on workspace/tree/branch content identity), not per query; the
  mitigation precomputes ride the same memoized build. **ADR-028 Decision 5
  ("model built per-query") must be amended in the same change** (doc sweep).
- **Range use**: analytics over mitigated/unmitigated populations arrive free
  with AC-1/AC-2 once the KB predicates exist; register-side work is KB-only.

### 7.4 M4 — API surface + frontend (work items; elevate before build)

- **Tree PUT buckets**: `RiskTreeUpdateRequest` gains both mitigation buckets
  (ADR-017 pattern: identity-preserving `mitigations` + `newMitigations`).
  `RiskTreeDefinitionRequest` is the create DTO and by ADR-017 Decision 1
  carries no id-bearing bucket, so it gains `newMitigations` only. Tapir
  endpoint shape change (Decision Trigger #1 — covered by this plan once §7.6
  freezes the DTOs). This is D5's scope; which ADR the DTO/endpoint design
  lands in is open (§7.6.1 Decision 2 — ADR-034 does not cover it).
  With the buckets present the mitigation collection follows the node
  collection's omission-means-delete rule, so one request writes the whole
  aggregate. That makes the tree PUT a whole-tree PUT again: today the request
  enumerates the node set, the tree name and `seedVarHighWater` but has no
  mitigation field at all, which is why `RiskTreeServiceLive.update` carries
  `mitigations = oldTree.mitigations` over from its own read. Landing the
  buckets must delete that carry-over and its comment and resolve mitigations
  from the request instead; left in place it would make the new buckets inert.
- **LEC endpoints**: one `MitigationSelection` per request (Decision 11),
  carried in a **JSON request body on both endpoints** (Decision 3), which makes
  `prob-of-exceedance` a POST. `Inherent` is the wire spelling of "no
  mitigations" and is identity, so a caller that does not select anything reads
  exactly the figure it reads today. A response carries the inherent curves and
  the curves under that one selection, each tagged with the mitigation ids that
  produced it (`withMitigations`); the `MitigationApplicationRecord` layer stays
  server-side on the valuation and is not carried on the wire, because its `spec`
  and `resolvedScope` are already in the client's hands from the tree read
  (Decision 4, and §8.16 for where the records live). Comparing
  several selections means several requests, one per Compare slot. Each toggle
  issues its own request; there is no server-push refetch on this path — the
  notification channel carries node invalidation only, and no browser consumer
  for it exists (Decision 1).
- **Tree read**: the structure endpoint gains each mitigation's **resolved scope
  and `ScopeOutcome`** (Decision 12), so the selection interface can draw a
  mitigation's rows, and show which mitigations no longer match any node, before
  anything is ticked. The mitigation definitions themselves already cross the
  wire — `RiskTree.mitigations` is part of the tree's serialized form. The
  resolved scopes travel beside the tree in the same response, not inside
  `RiskTree`, which is the persisted content type.
- **Frontend**: per-mitigation selection UI per OD-3's refined model —
  mitigation child-styled rows under scoped nodes (per-(mitigation, node)
  enablement) + global tri-state control; a curve is identified by
  (node, variant), where a variant is one selection and `Inherent` is the empty
  selection — a node has one curve per variant, never a fixed pair, since the
  mitigations in a selection compose into a single valuation. **A selection is a
  set**: any subset of the tree's mitigations can be applied together, each with
  its own scope restriction, and the comparison axis is between selections —
  `{m1, m2, m3}` against `{m1, m2}` is two variants, one per Compare slot, and
  the difference between their curves is m3's contribution in the presence of
  the others. A single-mitigation selection is the one-element case, not a
  distinct concept. Because one request carries one selection (Decision 11),
  comparing several selections costs one slot each, and the slot pool is one per
  palette family — at most eight selections on screen together. The content
  cache absorbs most of the repetition: two selections agreeing on a leaf's
  param-stage transforms produce the same leaf content and hit the same entry,
  and a result-stage mitigation changes no leaf content at all, so N selections
  cost N round trips rather than N simulations; within-view
  variant curves beside the inherent one, with a client-side display mode giving
  a purely mitigated (residual-risk) view — granularity per OD-3c; colour stays
  node identity and a variant is distinguished by **point-marker shape**
  (Decision 7), with the curve cap counting nodes; **Compare slots
  gain mitigation selection as a slot dimension** (Decision 6) with a
  copy-for-compare gesture (variant comparison: inherent vs fw vs fw+IDS as
  slots, overlay/side-by-side, slot-keyed colours; comparand slots display their
  variant only, baseline shows the inherent curve);
  toggle↔curve colour consistency; two-tier badges (directly-scoped solid,
  affected-by-descendant faint + tooltip); override edit-popup flow (ADR-019
  Pattern 6 state machine) + stale badge surfacing; ADR-019
  ownership rules throughout.
- **Change notification**: `InvalidationHandler.computeAffectedNodes` diffs node
  membership and node content hashes only, so a mitigation edit changes every
  affected node's results while the diff reports nothing. M4 extends it to diff
  the mitigation collection and publish the affected nodes (Decision 1), which
  gives `InvalidationHandler` a scope-resolver dependency on the write path. The
  browser has no consumer for these messages, so M4's publish reaches zero
  subscribers; building the consumer is M5 scope (§7.7), not an M4 omission.
- **Semantic diff**: `ChangedNodesService` compares node domain hashes only —
  a mitigation edit changes results without changing any node hash. Ruled
  (OD-4): recorded as phase M5, §7.7 — planned after M1–M4 land.

### 7.4.1 User-facing documentation deliverable (lands with M3/M4)

The dynamic-scope behaviour needs user documentation; the worked example below
is the preserved seed text (user ruling 2026-08-09). Placement across the
existing docs when the feature ships:

- `README.md` → new "Mitigations" entry under **Features**: high-level
  description (explicit first-class mitigations, two stages, predicate
  targeting with auto-scope, with/without comparison) — a few sentences, no
  walkthrough.
- `docs/user/API-TUTORIAL.md` → new mitigation section carrying the **full
  worked example below** (it is the step-by-step walkthrough document).
- `docs/user/TERMINOLOGY.md` → entries: *mitigation*, *targeting predicate*,
  *scope* vs *resolved scope*, *param-stage* vs *result-stage*, *override*,
  *precedence*.
- `docs/user/VQL-QUERY-EXAMPLES.md` → targeting-predicate examples +
  mitigated/unmitigated population queries (cross-linked from the tutorial).
- `docs/user/API-TUTORIAL.md` (same section) → **wire-format reference
  examples** for the mitigation payloads (user ruling 2026-08-10, security
  review F5): the mitigation entity, the op-discriminated
  `ResultTransformSpec` shapes, the two leaf-stage specs, target/selection JSON —
  worked request/response bodies. These examples are the worked walkthrough of
  the wire format; the OpenAPI document states the shape itself, because every
  request type derives its schema from the same `Raw` its codec reads, so the
  published description and the bytes cannot disagree (ADR-038 §1).

**Seed text — dynamic predicate scope, worked example:**

Say Firewall has the targeting predicate `leaf(x) /\ descendant_of(x, "Servers")`
— every leaf under the `Servers` portfolio — instead of an explicit node list.
Structural targeting is what makes scope dynamic; prefix or substring matching on
names is **not** expressible in the targeting fragment (no function terms), so
"all `srv-*` leaves" is spelled as membership under a parent. (The KB domain
elements are node ids, so the concrete constant is the `Servers` portfolio's id,
filled by the node picker; the name is shown here only for readability.)

- Tree version 1 has leaves `srv-web` and `srv-db`. The predicate resolves to
  `{srv-web, srv-db}`. Firewall is enabled globally (full scope): both leaves
  are mitigated; the tree read reports Firewall's
  `resolvedScope = {srv-web, srv-db}`, and both leaves' readings name Firewall in
  `withMitigations`.
- You add a leaf `srv-mail` under `Servers` (tree version 2). Scope re-resolves per tree
  version, so `srv-mail` enters Firewall's scope automatically. Because the
  enablement is full-scope, `srv-mail` is mitigated with no further action,
  and the tree read at version 2 reports the three-node set. Reading version 1
  still reports two nodes — scope is a function of the tree version, so past
  versions are not retro-altered.
- Same story but Firewall was enabled per-node on `srv-web` only: after adding
  `srv-mail`, only `srv-web` stays mitigated. A restriction is an explicit
  list; new scope members are not silently pulled into it. `srv-mail` shows
  Firewall's row (in scope, badge visible) unticked until clicked.
- You delete `srv-web` while the per-node restriction names it: the stored id
  no longer intersects the resolved scope, so the selection applies nothing —
  a no-op, not an error. Selections are client-side view state, so nothing
  persistent goes stale.

### 7.5 M3 implementation-grade elevation — analytics VQL: monomorphic mitigation-selection argument + targeting predicates (rewritten 2026-09-10)

This rewrite supersedes the 2026-09-08 draft (which kept `p95`/`p99`/`lec`
mitigation-free and modelled selection as three predicates only). Two rulings
drive it:

- **M3 analytics-VQL decisions (2026-09-10):** D6=C (per-call selection
  argument), OD-1=A (ship both the selection argument *and* the screening
  predicates), OD-2=C (by-name and by-id are two separate identity predicates),
  OD-4=A (a what-if bound variable fans out to one precomputed residual per
  mitigation; unbounded fan-out accepted), OD-5=D (`getById` returns the
  resolved `CommitHash` in place), M3-D2=A (`mitigated(x)` = union of *Resolved*
  scopes only), M3-D5 (`unmitigated` ships as the complement of the same set).
- **Monomorphic per-sort surface syntax (2026-09-10):** register declares a
  *distinct identity symbol per entity sort* rather than asking the engine for
  sort polymorphism. Consequence: **the engine needs no change** — vql stays at
  0.17.0. Node identity predicates are renamed to the uniform scheme
  (`named_risk`/`risk_id`, Decision 1=A); mitigation identity uses the parallel
  pair (`mitigation_named`/`mitigation_id`); the scheme extends later to
  `asset_named`/`asset_id`. The two aggregate valuations are mitigation-sort
  *constants* `inherent`/`residual` (Decision 2 renamed the ADT cases to match:
  `MitigationSelection.Inherent`/`.Residual`; no `Raw`/`All`/`None` terminology
  anywhere — vql surface or Scala).

Everything upstream of M3 has landed and is exploited here rather than rebuilt:

- M1R (§8.6): vql adoption sweep, `TargetingPredicate` + parser boundary.
- M2 slice 2 (§8.13): `MitigationScopeResolver` + `ResolvedScopes` + per-`(TreeId,
  BranchRef, CommitHash)` memoization; `MitigationScopeResolverRegistry` per-workspace factory.
- M2 slice 3 (§8.14): `CachedResultResolver.ensureCached`/`ensureCachedAll`
  already take `selection: MitigationSelection` and `resolvedScopes`;
  `MitigationApplication.effectiveTree` already bakes a selection into a
  content-addressed effective tree, so precomputing one result map per selection
  reuses the existing cache with no new machinery.
- M2 slice 4 (§8.15): override staleness detection.

What genuinely remains for M3: (1) surface mitigations in the query language —
the selection argument on the value functions plus the identity and screening
predicates; (2) wire `QueryServiceLive` to bind once, discover the referenced
selections, precompute one result set per selection, and resolve scopes; (3) the
terminology/naming rulings; (4) the ADR-028 memoization rider.

#### 7.5.1 Scope

In scope:

1. `MitigationSelection` case rename `None`→`Inherent`, `All`→`Residual`
   (Decision 2) across `common` + every server call site + specs + the wire
   codec kind strings. `Selected(entries: Map[MitigationId, ScopeRestriction])`
   is unchanged; a specific/what-if mitigation is a single-entry `FullScope`
   selection.
2. `RiskTreeKnowledgeBase`: add the `Mitigation` domain sort and the two
   mitigation literal sorts; the `inherent`/`residual` constants; the identity
   predicates `mitigation_named`/`mitigation_id`; the screening predicates
   `mitigate`/`mitigated`/`unmitigated`; the mitigation-sort selection argument
   on `p95`/`p99`/`lec` (D6=C arity break). Results become keyed by
   `MitigationSelection`. Node identity predicates renamed `named`→`named_risk`,
   `has_id`→`risk_id` (Decision 1=A); `eq` unchanged.
3. `QueryServiceLive`: resolve scopes via the per-workspace `MitigationScopeResolverRegistry`;
   bind once against the catalog; walk the bound AST for referenced selections;
   precompute one result map per selection; build the KB from the
   selection-keyed results and resolved scopes.
4. `RiskTreeRepository.getById` returns `(RiskTree, CommitHash)` in place (OD-5=D).
5. `FolSymbols.reservedNames` gains the renamed/new symbols and the two
   constants; the mirror definition and its drift test extend to cover constant
   names (previously functions ∪ predicates only).
6. ADR-028 Decision 5 memoization rider.

Out of scope (M4 territory):

- DTO/endpoint changes for mitigation-aware queries; projecting `MitigationId`
  in `QueryResponseBuilder`; frontend consumption.
- The mitigation create/update API and its DTO-level reserved-name gate for
  mitigation names — M3 uses a KB-level alarm-on-bypass for mitigation names
  (`mitigationNameCollisions`), mirroring the existing node pattern.
- The enumerated-subset selection form `{a,b}` (engine list-valued argument —
  routed to `../vague-quantifier-logic/docs/PROMPT-SET-VALUED-ARGUMENT-TERM.md`).

#### 7.5.2 Surface syntax and selection semantics

The value functions gain a mitigation-selection *term* in their last argument
slot; the term's sort is `Mitigation`. Three kinds of term are accepted there,
and only three (the slot has no quoted-literal validator, so a bare `"…"` in it
never binds):

| Surface form | Term kind at bind | `MitigationSelection` |
|---|---|---|
| `p95(x, "inherent")` | `ConstRef("inherent", Mitigation)` | `Inherent` (raw, mitigation-free) |
| `p95(x, "residual")` | `ConstRef("residual", Mitigation)` | `Residual` (all applicable) |
| `∃m : mitigation . … ∧ p95(x, m) …` | `VarRef(m: Mitigation)` | `Selected(Map(mᵢ.id → FullScope))` per every mitigation `mᵢ` |

Specific selection is expressed by *constraining* the bound variable, exactly
mirroring node identity:

```
p95(x, "inherent") < 500000                                                    // raw
p95(x, "residual") < 500000                                                    // all applicable
∃m : mitigation . mitigation_named(m, "IT Risk mitigation") ∧ p95(x, m) < 500000   // specific, by name
∃m : mitigation . mitigation_id(m, "01H…")                 ∧ p95(x, m) < 500000   // specific, by id
∃m : mitigation .                                            p95(x, m) < 500000   // what-if over all
```

Why the two constants are the *name string* at runtime: the engine evaluates a
`ConstRef(name, sort)` to `Value(sort, name)` (the IR carries no payload —
[vql `TypedSemantics`]), while a bound `∃m : mitigation` carries a
`MitigationId` drawn from the runtime domain. The KB dispatcher discriminates on
that carrier: the string `"inherent"`/`"residual"` maps to the aggregate cases,
a `MitigationId` maps to a single-entry `Selected`. Constants are resolved by
name separately from the `∃`-domain enumeration, so `inherent`/`residual` are
**not** members of `∃m : mitigation` — a what-if ranges over real mitigations
only.

Why the specific-by-name and what-if forms are indistinguishable at precompute
time: `p95(x, m)` carries a `VarRef` regardless of any `mitigation_named`
constraint elsewhere in the formula. `referencedSelections` therefore fans a
bound mitigation variable out to a `Selected` per mitigation (OD-4=A). The
`mitigation_named`/`mitigation_id` constraint narrows *which* bindings satisfy
the formula at evaluation; it does not narrow what is precomputed. Unbounded
fan-out over `tree.mitigations` is the accepted cost of OD-4=A.

Each surface case maps to the existing `MitigationSelection` ADT (ADR-034
valuations): `inherent` → `Inherent` → (raw, ∅); `residual` → `Residual` →
(mitigated, all applicable); a bound/specific `m` → `Selected(Map(id →
FullScope))` → (mitigated, {m}).

#### 7.5.3 Exact signatures

**(a) `MitigationSelection` case rename** —
`modules/common/src/main/scala/com/risquanter/register/domain/data/MitigationApplication.scala`.
`None`→`Inherent`, `All`→`Residual` (Decision 2); `Selected` unchanged. The
scaladoc, the `scoped` match arms, and the wire codec kind strings move with the
names:

```scala
object MitigationSelection {
  /** Mitigation-free valuation (ADR-034 raw): no mitigation applied. The default
    * on every existing read path (OD-5). Named for the domain term (inherent
    * risk = before controls) and to avoid shadowing `scala.None`. */
  case object Inherent extends MitigationSelection
  /** Residual valuation (ADR-034): every applicable mitigation applied
    * (residual risk = after controls). */
  case object Residual extends MitigationSelection
  final case class Selected(entries: Map[MitigationId, ScopeRestriction]) extends MitigationSelection

  given Equal[MitigationSelection] = Equal.default
  private case class Raw(kind: String, entries: Option[Map[MitigationId, ScopeRestriction]])
  private object Raw { given c: JsonCodec[Raw] = DeriveJsonCodec.gen }
  given codec: JsonCodec[MitigationSelection] = JsonCodec(
    JsonEncoder[Raw].contramap {
      case Inherent          => Raw("inherent", scala.None)
      case Residual          => Raw("residual", scala.None)
      case Selected(entries) => Raw("selected", Some(entries))
    },
    JsonDecoder[Raw].mapOrFail {
      case Raw("inherent", scala.None)    => Right(Inherent)
      case Raw("residual", scala.None)    => Right(Residual)
      case Raw("selected", Some(entries)) => Right(Selected(entries))
      case other => Left(s"invalid mitigation selection kind '${other.kind}'")
    }
  )
}
```

The `scoped` match arm `case MitigationSelection.None => Nil` becomes
`case MitigationSelection.Inherent => Nil`; `case MitigationSelection.All =>`
becomes `case MitigationSelection.Residual =>`. The wire codec is not yet
consumed by any endpoint (M4), so changing the kind strings is not a live API
break; it keeps one vocabulary end-to-end.

Call-site migration (rename only): `CachedResultResolver.scala` and
`CachedResultResolverLive.scala` defaults `= MitigationSelection.None` →
`= MitigationSelection.Inherent`; specs `CachedResultResolverSpec`,
`MitigationStalenessSpec`, `MitigationApplicationSpec`.

**(b) `RiskTreeKnowledgeBase` companion — sorts, constants, `Extract`** —
`modules/server/src/main/scala/com/risquanter/register/foladapter/RiskTreeKnowledgeBase.scala`:

```scala
object RiskTreeKnowledgeBase:
  val NodeSort: TypeId                  = TypeId("Node")
  val NodeNameLiteralSort: TypeId       = TypeId("NodeNameLiteral")
  val NodeIdLiteralSort: TypeId         = TypeId("NodeIdLiteral")
  /** Domain sort for tree-level mitigations. Carrier: `MitigationId`. A
    * `DomainType` so `∃m : mitigation …` is well-typed and the runtime domain
    * enumerates the tree's mitigations. */
  val MitigationSort: TypeId            = TypeId("Mitigation")
  /** Value sort for a mitigation reference written as a quoted NAME literal
    * (`mitigation_named(m, "IT Risk")`). Carrier: `MitigationId`, resolved at
    * bind time by the name→id validator. */
  val MitigationNameLiteralSort: TypeId = TypeId("MitigationNameLiteral")
  /** Value sort for a mitigation reference written as a quoted ID literal
    * (`mitigation_id(m, "01H…")`). Carrier: `MitigationId` via `fromString`. */
  val MitigationIdLiteralSort: TypeId   = TypeId("MitigationIdLiteral")

  /** The two aggregate-valuation constants. Mitigation-sort so they sit in the
    * value functions' selection slot; reserved names (see FolSymbols) because a
    * constant of this sort in any other slot binds as `TypeMismatch`. */
  val InherentConst: String = "inherent"
  val ResidualConst: String = "residual"

  given Extract[NodeId] with … // unchanged
  given Extract[MitigationId] with
    def apply(v: Value): Either[String, MitigationId] = v.raw match
      case id: MitigationId => Right(id)
      case other            =>
        Left(s"Extract[MitigationId]: expected MitigationId carrier for sort '${v.sort.value}', got $other")
```

**(c) `RiskTreeKnowledgeBase` constructor — results keyed by selection** — same file:

```scala
class RiskTreeKnowledgeBase(
  tree:               RiskTree,
  resultsBySelection: Map[MitigationSelection, Map[NodeId, LossDistribution]],
  resolvedScopes:     Map[MitigationId, Set[NodeId]]
):
  val mitigationSort: TypeId            = RiskTreeKnowledgeBase.MitigationSort
  val mitigationNameLiteralSort: TypeId = RiskTreeKnowledgeBase.MitigationNameLiteralSort
  val mitigationIdLiteralSort: TypeId   = RiskTreeKnowledgeBase.MitigationIdLiteralSort
```

`resolvedScopes` is the caller's `ResolvedScopes.appliedScopes` projection
(Failed outcomes already excluded — the projection every consumer uses, M3-D2=A).
`resultsBySelection` holds one result map per selection the query references
(precomputed by `QueryServiceLive`); an empty map is valid when the query uses
no value function.

**(d) Mitigation name→id + alarm-on-bypass** — same file, mirroring the node
`riskNameToId`/`riskNameCollisions`:

```scala
val mitigationNameToId: Map[String, MitigationId] =
  tree.mitigations.iterator.collect {
    case m if !reservedFolNames.contains(m.name.value) => m.name.value -> m.id
  }.toMap

/** Mitigation names skipped because they collide with a reserved catalog
  * symbol/constant. Empty in the supported flow; surfaced for the orchestrating
  * service to log, exactly like `riskNameCollisions` for node names. */
val mitigationNameCollisions: List[String] =
  tree.mitigations.map(_.name.value)
    .filter(reservedFolNames.contains).distinct.sorted
    .map(n => s"reserved-mitigation:$n")
```

**(e) Catalog additions / renames** — `types` gains
`DomainType(mitigationSort)`, `ValueType(mitigationNameLiteralSort)`,
`ValueType(mitigationIdLiteralSort)`; `constants` gains the two valuation
constants; the value functions gain the selection slot; the node identity
predicates are renamed and the mitigation identity/screening predicates added:

```scala
constants = Map(
  InherentConst -> mitigationSort,
  ResidualConst -> mitigationSort
),
functions = Map(
  SymbolName("p95") -> FunctionSig(List(nodeSort, mitigationSort), lossSort),
  SymbolName("p99") -> FunctionSig(List(nodeSort, mitigationSort), lossSort),
  SymbolName("lec") -> FunctionSig(List(nodeSort, lossSort, mitigationSort), probabilitySort)
),
predicates = Map(
  SymbolName("leaf")               -> PredicateSig(List(nodeSort)),
  SymbolName("portfolio")          -> PredicateSig(List(nodeSort)),
  SymbolName("child_of")           -> PredicateSig(List(nodeSort, nodeSort)),
  SymbolName("descendant_of")      -> PredicateSig(List(nodeSort, nodeSort)),
  SymbolName("leaf_descendant_of") -> PredicateSig(List(nodeSort, nodeSort)),
  SymbolName("gt_loss")            -> PredicateSig(List(lossSort, lossSort)),
  SymbolName("gt_prob")            -> PredicateSig(List(probabilitySort, probabilitySort)),
  SymbolName("eq")                 -> PredicateSig(List(nodeSort, nodeSort)),
  SymbolName("named_risk")         -> PredicateSig(List(nodeSort, nodeNameLiteralSort)),   // was "named"
  SymbolName("risk_id")            -> PredicateSig(List(nodeSort, nodeIdLiteralSort)),     // was "has_id"
  SymbolName("mitigation_named")   -> PredicateSig(List(mitigationSort, mitigationNameLiteralSort)),
  SymbolName("mitigation_id")      -> PredicateSig(List(mitigationSort, mitigationIdLiteralSort)),
  SymbolName("mitigate")           -> PredicateSig(List(nodeSort, mitigationSort)),
  SymbolName("mitigated")          -> PredicateSig(List(nodeSort)),
  SymbolName("unmitigated")        -> PredicateSig(List(nodeSort))
),
literalValidators = Map(
  // node validators unchanged (comment references named_risk/risk_id):
  nodeSort                  -> ((s: String) => riskNameToId.get(s)),
  nodeNameLiteralSort       -> ((s: String) => riskNameToId.get(s)),
  nodeIdLiteralSort         -> ((s: String) => NodeId.fromString(s).toOption),
  lossSort                  -> ((s: String) => s.toLongOption.filter(_ >= 0L)),
  probabilitySort           -> ((s: String) => s.toDoubleOption.filter(d => d >= 0.0 && d <= 1.0)),
  mitigationNameLiteralSort -> ((s: String) => mitigationNameToId.get(s)),                 // mitigation_named's 2nd arg
  mitigationIdLiteralSort   -> ((s: String) => MitigationId.fromString(s).toOption)         // mitigation_id's 2nd arg
)
```

No `literalValidator` is registered for `mitigationSort` itself: the value
functions' selection slot accepts only the two constants or a bound variable — a
bare quoted literal there deliberately fails to bind.

**(f) Dispatcher — selection extraction, value functions, identity, screening**:

```scala
// Maps a mitigation-sort argument Value to the selection it denotes. The
// inherent/residual constants arrive as their own name string (ConstRef →
// Value(sort, name)); a bound ∃m carries a MitigationId from the domain.
private def selectionOf(v: Value): Either[String, MitigationSelection] = v.raw match
  case RiskTreeKnowledgeBase.InherentConst => Right(MitigationSelection.Inherent)
  case RiskTreeKnowledgeBase.ResidualConst => Right(MitigationSelection.Residual)
  case id: MitigationId                    =>
    Right(MitigationSelection.Selected(Map(id -> ScopeRestriction.FullScope)))
  case other =>
    Left(s"mitigation selection: unrecognised carrier '$other' in sort '${v.sort.value}'")

private def resultsFor(sel: MitigationSelection): Either[String, Map[NodeId, LossDistribution]] =
  resultsBySelection.get(sel).toRight(
    s"no precomputed results for selection '$sel' (referencedSelections omitted it)"
  )

private def lookupResult(rs: Map[NodeId, LossDistribution], id: NodeId, ctx: String) =
  rs.get(id).toRight(s"$ctx: no simulation result for node '${id.value}'")

// functions:
SymbolName("p95") -> { args =>
  for
    id  <- args(0).extract[NodeId]
    sel <- selectionOf(args(1))
    rs  <- resultsFor(sel)
    r   <- lookupResult(rs, id, "p95")
  yield percentile(r, 0.95)
},
SymbolName("p99") -> { args => /* args(1) selection, percentile 0.99 */ },
SymbolName("lec") -> { args =>
  for
    id        <- args(0).extract[NodeId]
    threshold <- args(1).extract[Long]
    sel       <- selectionOf(args(2))
    rs        <- resultsFor(sel)
    r         <- lookupResult(rs, id, "lec")
  yield r.probOfExceedance(threshold)
}

// M3-D5 approach (a): unmitigated is the complement of the SAME set mitigated
// reads, so `unmitigated ≡ ¬mitigated` holds by construction.
private val mitigatedIds: Set[NodeId] =
  resolvedScopes.valuesIterator.foldLeft(Set.empty[NodeId])(_ union _)

private val mitigationIdentity: List[Value] => Either[String, Boolean] = args =>
  for
    a <- args(0).extract[MitigationId]
    b <- args(1).extract[MitigationId]
  yield a == b

// predicates:
SymbolName("eq")               -> nodeIdentity,
SymbolName("named_risk")       -> nodeIdentity,       // was "named"
SymbolName("risk_id")          -> nodeIdentity,       // was "has_id"
SymbolName("mitigation_named") -> mitigationIdentity,
SymbolName("mitigation_id")    -> mitigationIdentity,
SymbolName("mitigate")         -> { args =>
  for
    node <- args(0).extract[NodeId]
    mid  <- args(1).extract[MitigationId]
  yield resolvedScopes.getOrElse(mid, Set.empty).contains(node)
},
SymbolName("mitigated")   -> { args => args(0).extract[NodeId].map(mitigatedIds.contains) },
SymbolName("unmitigated") -> { args => args(0).extract[NodeId].map(id => !mitigatedIds.contains(id)) }
```

**(g) Domain population** — `RuntimeModel.domains` gains the mitigation domain:

```scala
private val mitigationDomain: Set[Value] =
  tree.mitigations.iterator.map(m => Value(mitigationSort, m.id)).toSet

val model: RuntimeModel = RuntimeModel(
  domains    = Map(nodeSort -> nodeDomain, mitigationSort -> mitigationDomain),
  dispatcher = dispatcher
)
```

**(h) Reserved symbols** —
`modules/common/src/main/scala/com/risquanter/register/common/FolSymbols.scala`.
The mirror now covers functions ∪ predicates ∪ constants:

```scala
val reservedNames: Set[String] = Set(
  // predicates
  "leaf", "portfolio", "child_of", "descendant_of", "leaf_descendant_of",
  "gt_loss", "gt_prob", "eq", "named_risk", "risk_id",
  "mitigation_named", "mitigation_id", "mitigate", "mitigated", "unmitigated",
  // functions
  "p95", "p99", "lec",
  // mitigation-sort aggregate-valuation constants
  "inherent", "residual"
)
```

The C4 drift test in `RiskTreeKnowledgeBaseSpec` currently asserts
`reservedFolNames == functions ∪ predicates`; it must widen to
`functions ∪ predicates ∪ constants.keySet`.

**(i) `getById` returns the resolved commit hash (OD-5=D)** —
`modules/server/src/main/scala/com/risquanter/register/repositories/RiskTreeRepository.scala:30`:

```scala
def getById(wsId: WorkspaceId, id: TreeId, rev: Revision): Task[Option[(RiskTree, CommitHash)]]
```

Ripple (from the OD-5=D ruling): `RiskTreeRepositoryIrmin.scala:85` plumbs the
hash `loadTreeAt`/`TreeWithMeta` already resolved; `RiskTreeRepositoryInMemory.scala:77`
returns a deterministic synthetic hash (dev/test-only backend);
`RiskTreeServiceLive` threads the hash through its private read helpers
(`getTreeOrFail`, `lookupNodeInTree`, `lookupNodesInTree`). Per the later F8
ruling the widening reaches the public `RiskTreeService` trait as well, and the
hash is discarded at the wire boundary by the three controller call sites; the
Tapir endpoint shapes are unchanged. Decision Trigger #4 — pre-ruled OD-5=D.

**(j) `QueryServiceLive` wiring** —
`modules/server/src/main/scala/com/risquanter/register/services/QueryServiceLive.scala`.
Add `MitigationScopeResolverRegistry` (the per-workspace resolver factory, mirrors
`ContentCacheRegistry`; one resolver instance per workspace, so cross-workspace scope
contamination is structurally impossible). `evaluate` binds once against the
catalog to discover referenced selections, precomputes one result map per
selection, then builds the KB:

```scala
class QueryServiceLive private (
  repo:          RiskTreeRepository,
  resolver:      CachedResultResolver,
  scopeResolver: MitigationScopeResolverRegistry,        // NEW
  tracing:       Tracing
) extends QueryService:

  override def evaluate(wsId, treeId, parsed, seedEntityId, branch): Task[QueryResponse] =
    traced("evaluate") {
      for
        (tree, commitHash) <- repo.getById(wsId, treeId, Revision.Head(branch)).flatMap {
                                case Some(t) => ZIO.succeed(t)
                                case None    => ZIO.fail(treeNotFound(treeId))
                              }
        mitResolver <- scopeResolver.forWorkspace(wsId)                    // UIO
        resolved    <- mitResolver.resolve(ScopeResolutionContext(treeId, branch, commitHash), tree)
        allNodeIds   = tree.index.nodes.keySet

        // Bind once against the (results-independent) catalog to learn which
        // selections the query references. The catalog is identical to the
        // eval-time KB's catalog (both built from `tree`), so this bind is sound.
        // A bind failure here needs no handling: precompute nothing and let
        // `evaluateTyped` below re-bind and surface the classified error, exactly
        // as today (no new error path).
        kbShell      = RiskTreeKnowledgeBase(tree, Map.empty, resolved.appliedScopes)
        selections   = QueryBinder.bind(parsed, kbShell.catalog)
                          .map(b => MitigationSelectionScan.referenced(b, tree))
                          .getOrElse(Set.empty[MitigationSelection])

        // One precompute per selection over that selection's effective tree; the
        // content-addressed cache dedups identical effective trees, so no new
        // cache machinery. Inherent → base results; Residual/Selected → residual.
        resultsBySelection <- ZIO.foreach(selections.toList) { sel =>
                                resolver.ensureCachedAll(tree, allNodeIds, seedEntityId,
                                    selection = sel, resolvedScopes = resolved.appliedScopes)
                                  .mapError(_ => FolQueryFailure.SimulationNotCached(treeId): Throwable)
                                  .map(sel -> _)
                              }.map(_.toMap)

        kb           = RiskTreeKnowledgeBase(tree, resultsBySelection, resolved.appliedScopes)
        _           <- logNameCollisions(kb)          // node + mitigation collisions
        _           <- logResolutionFailures(resolved) // ResolvedScopes.failures, ADR-002
        folModel    <- ZIO.fromEither(FolModel(kb.catalog, kb.model)).mapError(FolQueryFailure.fromQueryError)
        output      <- ZIO.fromEither(VagueSemantics.evaluateTyped(parsed, folModel,
                          answerTuple = Map.empty, samplingParams = SamplingParams.exact,
                          hdrConfig = HDRConfig.default)).mapError(FolQueryFailure.fromQueryError)
        response     = QueryResponseBuilder.from(output, parsed.toString)
      yield response
    }

object QueryServiceLive:
  val layer: ZLayer[
    RiskTreeRepository & CachedResultResolver & MitigationScopeResolverRegistry & Tracing,
    Nothing, QueryService
  ] = ZLayer { … }
```

`evaluateTyped` re-binds `parsed` internally; the referenced-selections bind is a
second, pure, cheap bind against the same catalog (accepted — no lower-level
`BoundQuery` eval entry point is used).

**(k) `referencedSelections` walk** — a small register-side helper
(`MitigationSelectionScan` object in the same file). Walks every `BoundFormula`
in the bound query (range + scope + any satisfying formula); at each
`BoundTerm.FnApp("p95"|"p99"|"lec", args, _)` it inspects the mitigation-slot
term (last arg for `p95`/`p99`, arg index 2 for `lec`):

```scala
object MitigationSelectionScan:
  def referenced(bound: BoundQuery, tree: RiskTree): Set[MitigationSelection] =
    // fold over BoundFormula/BoundTerm; at a value-function FnApp:
    //   ConstRef(InherentConst, _) => + Inherent
    //   ConstRef(ResidualConst, _) => + Residual
    //   VarRef(BoundVar(_, MitigationSort)) =>
    //       ++ tree.mitigations.map(m => Selected(Map(m.id -> FullScope)))   // OD-4=A fan-out
    //   (LiteralRef here is impossible — no mitigationSort literal validator)
    …
```

**(l) `MitigationScopeResolverLive` internal KB construction** —
`modules/server/src/main/scala/com/risquanter/register/services/cache/MitigationScopeResolverLive.scala`.
The targeting-only KB construction becomes
`RiskTreeKnowledgeBase(tree, Map.empty, Map.empty)` (results-free / scopes-free;
targeting evaluates predicates only). No signature change.

**(m) `Application.scala`** —
`modules/server/src/main/scala/com/risquanter/register/Application.scala` adds
`MitigationScopeResolverRegistry.layer` to the layer graph (built in M2, no live call site
until now) and updates the `QueryServiceLive.layer` requirement.

**(n) App default/placeholder query strings** — the arity break makes the
current `p95(x)` defaults invalid. `modules/app/.../AnalyzeQueryState.scala:37`
and `modules/app/.../views/AnalyzeView.scala:518` migrate `p95(x)` →
`p95(x, "inherent")`.

**(o) ADR-028 Decision 5 amendment** —
`docs/dev/decision-records/ADR-028-vague-quantifier-query-pane.md`: rider
recording that the analytics KB shell is built per query, but its `results` (via
`CachedResultResolver`, per selection) and `resolvedScopes` (via
`MitigationScopeResolver`) are memoized upstream per tree version — so the
per-query construction is cheap wiring, not the work.

#### 7.5.4 Decisions — all ruled (no open decisions)

Every M3 decision is ruled; this section records the outcome and its provenance.
The earlier M3-D1…M3-D6 draft labels are folded in where they map to a ruling.

- **D6 = C (per-call selection argument).** `p95`/`p99` become 2-ary, `lec`
  3-ary, with a mitigation-sort selection term. Hard arity break — every
  existing `p95(x)`/`p99(x)`/`lec(x,l)` migrates (§7.5.6).
- **Selection surface = monomorphic per-sort (2026-09-10).** Two aggregate
  constants `inherent`/`residual`; specific selection via `mitigation_named` /
  `mitigation_id` constraining a bound `∃m : mitigation`; what-if via an
  unconstrained bound variable (§7.5.2). Supersedes the earlier OD-2 "two
  literal sub-sorts on the selection argument" framing (now two identity
  predicates) and the earlier "raw"/"all" reserved-word framing (now `inherent`/
  `residual` mitigation-sort constants).
- **OD-1 = A.** Ship both layers: the selection argument on the value functions
  *and* the screening predicates `mitigate`/`mitigated`/`unmitigated`.
- **OD-4 = A.** A what-if bound variable fans out to one precomputed residual per
  mitigation; unbounded fan-out accepted (§7.5.2 rationale).
- **OD-5 = D.** `getById` returns `Option[(RiskTree, CommitHash)]` in place — one
  honest method that reports which concrete head it loaded, no second call, no
  race. The
  memo-keys-on-`CommitHash` half landed at M2 §8.13; OD-5=D only settles how the
  query path acquires the hash. (Replaces the earlier M3-D3, whose Option B
  `getByIdAt` companion is rejected as a permanent near-duplicate and whose
  Option A/C are unsound — the race and the content-token staleness.)
- **M3-D1 (constructor) = required parameters.** `resultsBySelection` and
  `resolvedScopes` are both required (no defaults) — a default would silently
  make `mitigate`/`mitigated` return false and `p95` fail for every input.
- **M3-D2 = A.** `mitigated(x)` = union of *Resolved* scopes only
  (`ResolvedScopes.appliedScopes`, Failed excluded). A node covered only by a
  Failed mitigation reads `unmitigated(x) = true`. The failure surface stays on
  the mitigation panel (ADR-028), not the analytics KB. Verified against code
  2026-09-10: general targeting stores source text and re-resolves per tree
  version (HYBRID dynamic scoping); a rename makes a `named_risk(x,"…")`
  predicate bind-fail → `ScopeOutcome.Failed`, a by-design drift signal
  (ADR-016). `risk_id`/`overrideAnchor` are rename-stable but deliberately not
  the default for name-based targeting.
- **M3-D4 (sort kind) = `DomainType`.** `Mitigation` is quantifiable so
  `∃m : mitigation …` is well-typed and the runtime domain enumerates the tree's
  mitigations. Matches how `Node` is declared.
- **M3-D5 = ship `unmitigated` first-class, approach (a).** `unmitigated(x)` is
  the complement of the *same* precomputed `mitigatedIds` set that `mitigated(x)`
  reads, so `unmitigated ≡ ¬mitigated` holds by construction. (The engine has no
  formula-level predicate aliasing, so the "not-mitigated" definition lives at
  the implementation level — one shared set, two dispatcher arms — never a query
  rewrite.)
- **Decision 1 = A (node predicate rename).** `named`→`named_risk`,
  `has_id`→`risk_id`; `eq` unchanged. Uniform `named_<sort>`/`<sort>_id` scheme,
  extensible to `asset_named`/`asset_id`. Small internal blast radius (3 source +
  3 test files + demo scripts + reserved-names mirror), no persisted queries yet.
- **Decision 2 (ADT case names).** `MitigationSelection.None`→`Inherent`,
  `All`→`Residual`. One vocabulary end-to-end: surface `inherent`/`residual`,
  ADT `Inherent`/`Residual`, ADR-034 raw/residual valuations. No `Raw`/`All`/
  `None` terminology in vql or Scala.

#### 7.5.5 ADR alignment (complete sweep — every register ADR checked explicitly)

**Namespace note.** Two ADR namespaces meet in the KB: register's own ADRs
(`docs/dev/decision-records/`) and vql-engine's ADRs (external artifact, cited
in the KB scaladoc). The sort-type *mechanism* (`DomainType`/`ValueType`,
`Extract[_]` consumer carrier) is vql-engine's — the KB comments cite vql
ADR-014 / vql ADR-015 §2 for it. Those are **not** register ADR-014 (RiskResult
Caching Strategy) or register ADR-015 (RiskResult Cache Integration); this
section labels vql-engine references as such to keep them distinct. (The shipped
KB comment `ValueType (ADR-014)` at `RiskTreeKnowledgeBase.scala:289` is a bare,
namespace-ambiguous citation — a pre-existing comment-only nit, not an M3
change; flagged, not fixed here.)

**Bearing on M3:**

- **ADR-001** (Validation / Iron / smart constructors): compliant. `RiskTree`
  supplies already-validated `MitigationId`; the KB never sees raw strings, and
  `resolvedScopes` is a projection of validated domain values.
- **ADR-010** (Error handling — typed channel): compliant. The resolver isolates
  every per-mitigation failure into `ResolvedScopes` and exposes no error channel
  (`UIO`); `QueryServiceLive` keeps the existing typed `FolQueryFailure` path. No
  new error condition is introduced.
- **ADR-014 / ADR-015 register** (RiskResult caching / cache integration): the KB
  reads simulation `results` through `CachedResultResolver.ensureCachedAll`
  exactly as today — content-addressed, no invalidation — but now once per
  referenced selection (Inherent → base tree; Residual/Selected → effective
  tree). Identical effective trees share cache entries by content address, so the
  per-selection fan-out adds no new cache machinery. Which valuation a query reads
  is fixed per call by its selection term (D6=C), not a global mode.
- **ADR-018** (Nominal wrappers): compliant. `MitigationId` is a nominal wrapper
  over `SafeId` (`OpaqueTypes.scala`); `Extract[MitigationId]` matches on that
  distinct runtime type, exactly mirroring `Extract[NodeId]` (vql ADR-015 §2
  consumer-carrier pattern).
- **ADR-020** (Supply chain): no dependency change. vql-engine already pinned at
  0.17.0; no new artifact, no cooldown/pin action.
- **ADR-028 + appendix** (Vague-quantifier query pane): (a) the sort-catalog
  design lives here, so declaring `Mitigation` a quantifiable domain sort plus the
  two mitigation literal sorts, renaming the node identity predicates
  (`named`→`named_risk`, `has_id`→`risk_id`), and adding the two valuation
  constants and the mitigation identity/screening predicates are register-side
  ADR-028 decisions applying vql-engine's sort mechanism — the appendix's
  predicate/sort/constant/function table is updated accordingly, and the value
  functions gain the selection argument. (b) Decision 5 amendment — "model
  *shell* built per-query; inputs (per-selection results + resolved scopes)
  memoized upstream per tree version", included in this slice.
- **ADR-029** (Input injection — parse, don't re-parse): compliant. The three
  predicates are registered catalog symbols, not string-interpolated; query
  source stays a single parse at the endpoint; no new parser boundary or
  interpolation surface.
- **ADR-030** (Authz at the orchestration boundary) + **ADR-024** (PEP pattern):
  compliant, and reinforced. No new endpoint; the query endpoint's existing
  capability gate is unchanged. `MitigationScopeResolverRegistry.forWorkspace(wsId)` takes a
  server-derived `WorkspaceId`, and the one-resolver-per-workspace design makes
  cross-workspace scope contamination structurally impossible — a tenancy
  isolation property, not just an absence of new surface.
- **ADR-031** (Startup readiness vs request-path resilience): compliant.
  `MitigationScopeResolverRegistry.layer` is a pure `Ref.make` with no external dependency, so
  it adds no startup-readiness dependency; `resolve` is `UIO`, so it adds no new
  request-path failure mode.
- **ADR-032** (Content equality — domain hash vs storage hash): **bears on
  OD-5=D.** A mitigation's resolved scope depends on node *names*
  (`named_risk(x, …)`), and the domain content hash omits names (reports
  `Identical` on a rename), while the Irmin storage hash changes on any byte edit
  including a rename. `ScopeResolutionContext.revision` is therefore the Irmin
  `CommitHash` (storage relation, ADR-032 §3; DD-16) — exactly the hash `getById`
  now returns in place (OD-5=D). A domain content token would serve a stale scope
  after a rename.
- **ADR-034** (Mitigation valuation model): **governs the selection argument.**
  ADR-034 defines two valuations — raw (mitigation-free, cached,
  content-addressed) and residual (derived at the read edge, never stored). The
  selection term names which one per call: `inherent` → raw, `residual`/specific
  → residual. Both already exist by design, so the argument invents no machinery.
  The ADT case names `Inherent`/`Residual` (Decision 2) are the register-code
  spelling of ADR-034's two valuations.
- **ADR-035** (Error leakage prevention): compliant. M3 adds **no** new
  `AppError`/`FolQueryFailure` subtype (it reuses `FolQueryFailure.fromQueryError`),
  so the compile-time exhaustive-`encode` guarantee is undisturbed. The new
  `Extract[MitigationId]` `Left` message interpolates the carrier and is a
  server-side carrier-mismatch signal that a well-formed query never reaches; it
  must not be echoed to the wire (it flows through `ErrorResponse.encode`
  sanitisation like every other internal message).
- **ADR-036** (Confidential internal identifiers): checked, no violation.
  `MitigationId` is a **client-facing** domain identifier — it appears in the
  `Mitigation` / `MitigationApplication` DTOs in `common` and is decoded from the
  wire via `MitigationId.fromString` — so it is in the same class as `NodeId` /
  `TreeId`, not a confined identifier like `WorkspaceId`. Surfacing it in the KB
  domain is therefore not a boundary crossing that ADR-036 forbids. M3 also does
  not project it into responses: `QueryResponseBuilder` filters
  `satisfyingElements` to `NodeSort` before extracting, so a `Mitigation`-sort
  value is structurally unprojectable. (Consistency note for the verification
  plan: `satisfyingCount`/`rangeSize` count the raw sets, so they stay equal to
  `satisfyingNodeIds.size` only while the query's free variable is `Node` — M3's
  single-free-node-variable shape holds this; an M4 query with a free `Mitigation`
  variable would diverge and is out of scope here.)
- **ADR-002** (Logging): minor observability item. The resolver exposes
  `ResolvedScopes.failures` (per-mitigation drift signals); `QueryServiceLive`
  should log these the way it already logs `kb.riskNameCollisions`. Not a blocker;
  fold into the wiring.
- **ADR-003** (Provenance/reproducibility): compliant. Resolved scopes and
  results are reproducible from stored inputs; the per-tree-version memo is a
  cache, not a provenance log.
- **ADR-009** (TrialOutcomes monoid aggregation): compliant. M3 changes no
  aggregation; it bears only transitively through ADR-034's raw fold.
- **ADR-033** (Exception boundaries): compliant. The KB dispatcher and the
  resolver are throw-free (`Either` / `UIO`); M3 adds no `catch` and no new
  Scala.js↔JS boundary.

**No bearing (checked, explicitly):** ADR-004a/004b (persistence SSE/WebSocket
proposals), ADR-005 (cached subtree aggregates proposal), ADR-006 (real-time
collaboration proposal), ADR-007 (scenario branching — M3 reads at an existing
branch head, no branching change), ADR-011 (import conventions — implementation style, not a design
bearing), ADR-012 (service mesh / JWT at waypoint — no app-code auth change),
ADR-016 (config management — no config change), ADR-017 (tree API / create-vs-update
DTOs — M4), ADR-019 (frontend — M4), ADR-021 (capability URLs — unchanged), ADR-022
(secret handling — `MitigationId` is not a credential; ADR-036 §3 confirms it is
lighter than a credential), ADR-023 (local dev TLS), ADR-025 (SPA routing), ADR-026
(container image strategy), ADR-027 (frontend nginx serving), ADR-INFRA-006 (DB
credentials), ADR-00X (meta template).

#### 7.5.6 Verification plan

Whole-suite-green is the bar (global CLAUDE.md rule). All four tiers must be green:

```bash
sbt commonJVM/test
sbt server/test
sbt app/test
sbt serverIt/test
```

**Arity-break + rename migration (must land in the same change or nothing
compiles).** Every existing `p95(x)`/`p99(x)`/`lec(x,l)` occurrence gains the
selection argument (`inherent` unless the test's intent is residual); every
`named(`/`has_id(` query string is renamed to `named_risk(`/`risk_id(`.
Occurrences: `BinderIntegrationSpec`, `QueryEndpointSpec`, `DemoSimpleScriptSpec`,
`DemoEnterpriseScriptSpec`, `TargetingPredicateSpec`, and the two app
default/placeholder strings (`AnalyzeQueryState.scala:37`, `AnalyzeView.scala:518`).

New / extended coverage:

- `RiskTreeKnowledgeBaseSpec`:
  - `mitigate(x, m)` binds and evaluates for {node in scope, node out of scope,
    mitigation absent from `resolvedScopes`};
  - `mitigated(x)` = union of resolved-scope nodes; a Failed mitigation
    contributes nothing (M3-D2=A); `unmitigated(x)` is the exact complement of
    that same set over the node domain (M3-D5 approach (a));
  - `p95(x, "inherent")` reads base results; `p95(x, "residual")` and a bound
    `p95(x, m)` read the corresponding precomputed residual;
  - `mitigation_named(m, "…")` / `mitigation_id(m, "…")` bind and reduce to
    `MitigationId` equality; `named_risk`/`risk_id` behave as `named`/`has_id`
    did;
  - `inherent`/`residual` used in a node slot fail to bind (TypeMismatch); a
    node or mitigation named `inherent`/`residual` is surfaced via the collision
    diagnostics (`riskNameCollisions` / `mitigationNameCollisions`);
  - the C4 drift test widened to `functions ∪ predicates ∪ constants.keySet`.
- `MitigationSelectionScan` unit test: constant → Inherent/Residual; a bound
  mitigation variable fans out to one `Selected` per `tree.mitigations` element
  (OD-4=A); a query with no value function yields the empty set.
- `QueryServiceLiveSpec` / integration: a `mitigated(x)` query returns the node
  set `MitigationScopeResolver` reports; `p95(x, "residual") < t` reflects applied
  mitigations while `p95(x, "inherent") < t` does not, end-to-end; `getById`'s
  `(RiskTree, CommitHash)` tuple leaves public `RiskTreeService` behaviour
  unchanged.
- `MitigationApplicationSpec`, `CachedResultResolverSpec`, `MitigationStalenessSpec`:
  updated for the `Inherent`/`Residual` rename (behaviour unchanged).

M4 test surface (endpoints, DTOs, frontend) stays out of this slice.

#### 7.5.7 File inventory (append to shared `## File inventory` on approval)

Sources — `common`:
- `modules/common/src/main/scala/com/risquanter/register/domain/data/MitigationApplication.scala` (ADT rename + `scoped` arms + codec kinds)
- `modules/common/src/main/scala/com/risquanter/register/common/FolSymbols.scala` (reserved-name mirror incl. constants)

Sources — `server`:
- `modules/server/src/main/scala/com/risquanter/register/foladapter/RiskTreeKnowledgeBase.scala`
- `modules/server/src/main/scala/com/risquanter/register/services/QueryServiceLive.scala` (wiring + `MitigationSelectionScan`)
- `modules/server/src/main/scala/com/risquanter/register/Application.scala`
- `modules/server/src/main/scala/com/risquanter/register/services/cache/MitigationScopeResolverLive.scala`
- `modules/server/src/main/scala/com/risquanter/register/services/cache/CachedResultResolver.scala` (default rename)
- `modules/server/src/main/scala/com/risquanter/register/services/cache/CachedResultResolverLive.scala` (default rename)
- `modules/server/src/main/scala/com/risquanter/register/repositories/RiskTreeRepository.scala` (getById → tuple)
- `modules/server/src/main/scala/com/risquanter/register/repositories/RiskTreeRepositoryIrmin.scala`
- `modules/server/src/main/scala/com/risquanter/register/repositories/RiskTreeRepositoryInMemory.scala`
- `modules/server/src/main/scala/com/risquanter/register/services/RiskTreeServiceLive.scala` (three `.map(_.map(_._1))` discards)

Sources — `app` (arity-break migration of default query strings):
- `modules/app/src/main/scala/app/state/AnalyzeQueryState.scala`
- `modules/app/src/main/scala/app/views/AnalyzeView.scala`

Tests:
- `modules/server/src/test/scala/com/risquanter/register/foladapter/RiskTreeKnowledgeBaseSpec.scala`
- `modules/server/src/test/scala/com/risquanter/register/foladapter/BinderIntegrationSpec.scala`
- `modules/server/src/test/scala/com/risquanter/register/services/QueryServiceLiveSpec.scala`
- `modules/common/src/test/scala/com/risquanter/register/domain/data/MitigationApplicationSpec.scala`
- `modules/common/src/test/scala/com/risquanter/register/domain/data/TargetingPredicateSpec.scala`
- `modules/server/src/test/scala/com/risquanter/register/services/cache/CachedResultResolverSpec.scala`
- `modules/server/src/test/scala/com/risquanter/register/services/cache/MitigationStalenessSpec.scala`
- `modules/server-it/src/test/scala/com/risquanter/register/http/QueryEndpointSpec.scala`
- `modules/server-it/src/test/scala/com/risquanter/register/http/DemoSimpleScriptSpec.scala`
- `modules/server-it/src/test/scala/com/risquanter/register/http/DemoEnterpriseScriptSpec.scala`

Docs:
- `docs/dev/decision-records/ADR-028-vague-quantifier-query-pane.md` (Decision 5 rider + predicate table rename/additions + example arity)
- `docs/dev/decision-records/ADR-028-appendix-technical-design.md` (schema tables: predicate rename/additions, mitigation constants, value-function selection arg; example arity)

The full repo-relative paths above must be added as bullets under the shared
top-level `## File inventory` heading before the hook will allow the edits; the
`QueryServiceLiveSpec.scala` path is created by this slice if absent.


Ammendment:
- `modules/server/src/test/scala/com/risquanter/register/repositories/RiskTreeReadConsistencySpec.scala`
- `modules/server/src/test/scala/com/risquanter/register/repositories/RiskTreeRepositoryInMemoryBranchSpec.scala`
- `modules/server-it/src/test/scala/com/risquanter/register/infra/irmin/IrminRevertSemanticsSpec.scala`
- `modules/server-it/src/test/scala/com/risquanter/register/services/PinnedReadAuthorizationItSpec.scala`
- `modules/server-it/src/test/scala/com/risquanter/register/services/TreeRevertItSpec.scala`

### 7.6 M4 implementation-grade elevation

Written for slices 1 to 5 (§7.6.4 names the slices). Those five carry exact
signatures, ADR alignment, a verification plan and a file inventory. Slice 6 —
the interface and the user documentation — is elevated at §7.6.17. §7.6.12
lists the decisions. All are ruled or void. Decision 11, which gates M4 slice 2,
was ruled on 2026-11-15. The valuation type slice 1 consumes is built, specified by
[`DONE-PLAN-FBF-VALUATION-TRANSPLANT.md`](../../archive/plans/DONE-PLAN-FBF-VALUATION-TRANSPLANT.md) and
landed as the one concrete `LossDistribution`, so no sub-slice of §8.16 remains
to gate. No M4 source edit is authorized until the approval token names this
plan and the edited file appears in the shared `## File inventory`.

**Re-elevated 2026-11-13.** Slices 1, 3, 4 and 5 were restated against the code
as it stands after `DONE-PLAN-ERROR-WIRE-BOUNDARY.md`,
`DONE-PLAN-TYPED-ERROR-STRUCTURE.md` and `DONE-PLAN-UES-UNIFIED-ERROR-SHAPE.md`
landed, and against ADR-037, ADR-038 and ADR-039, all three accepted after the
September elevation. Each restated slice opens by naming what moved. Slice 2 is
left as recorded, because decision 11 gates it and is ruled when that slice is
the work in hand. No ruling in §7.6.2 or §7.6.12 is changed. The re-elevation
raised three questions, recorded at the end of §7.6.12. Existing rulings answer
two of them. The third, decision 14, was ruled on 2026-11-13 and changes no
slice text.
Decisions 15 and 16 were ruled on 2026-11-13 and are recorded in the same place:
a node is written as a function term, and a stored predicate holds identifiers
only. The engine release they waited on is vql-engine 0.19.0, and §7.6.15
elevates both as slice 7. No text of slices 1, 3, 4 and 5 depends on them.
Two rulings are
restated in a later record's terms: the curve answer keeps its enclosing object
(§7.6.3), and the new decision record is numbered ADR-040 (Decision 2).

**Signatures below use the current names of the two per-workspace registries:
`ContentCacheRegistry` and `MitigationScopeResolverRegistry`, both handing out
their instance via `forWorkspace(...)`.**

**Reasoning source.** Where a question about the mitigated value's type, the two
folds, the identity case, or `flatten` is ambiguous in the sections below, the
derivation that settles it is
[`docs/scratch/MITIGATION-VALUATION-EXPLAINED.md`](../../scratch/MITIGATION-VALUATION-EXPLAINED.md).
It builds the vocabulary, the raw fold, the obstruction, the Option F ruling and
each consequence in order, and it is the record to consult before re-deciding any
of them. Individual sections below point at the specific part that governs them.

#### 7.6.0 Design anchors

The mitigation design tenets, each verified against source. Every M4 decision is
checked against this list, and a decision that contradicts one is wrong or the
anchor is wrong — neither is settled silently.

| # | Anchor | Enforced at |
|---|---|---|
| A1 | Two valuations, never one merged value. Raw is the mitigation-free fold and is cached; mitigated is a second fold at the read edge and is never stored. Why one valuation cannot serve both is derived in the reasoning document, Part 3 | ADR-034 §1 |
| A2 | Stage determines **where** a mitigation may apply: `LeafStage` leaves only, `ResultStage` any node | the stage-domain intersection in `MitigationScopeResolverLive.resolveOne` |
| A3 | Stage determines **when** it applies and therefore whether it is cached. `LeafStage` is baked in **before** hashing, so a mitigated leaf hashes differently and becomes its own content-addressed entry. `ResultStage` is applied **after** the lookup returns and is never cached | `CachedResultResolverLive` steps 1–3 |
| A4 | Composition within a node is function composition in precedence order, not addition. Leaf: `foldLeft(applyTo)`. Result: `reduceOption(_.andThen(_))`. Order `(precedence.key, id.value)` | `MitigationApplication` |
| A5 | A node's mitigated value folds its children's **mitigated** values, never the raw aggregate with a transform laid over it. The worked example is in the reasoning document, Part 4 | ADR-034 §1, §3 |
| A6 | Portfolios are never cached; the aggregate is recomputed on every read | `CachedResultResolverLive` step 4 |
| A7 | **A selection is a set** — any subset of the tree's mitigations, each with its own scope restriction — and one selection yields exactly **one** mitigated valuation per node. Several mitigations scoping a node compose into one curve, not one curve each. A single-mitigation selection is the one-element case, not a distinct concept. The comparison axis is between selections | `MitigationSelection.Selected`; follows from A4 |
| A8 | Scope is resolved server-side, per tree version, from a predicate. A predicate that stops binding makes that one mitigation a no-op plus a drift signal; it never fails the request | `MitigationScopeResolverLive`; `ScopeOutcome` |
| A9 | A selection restricts and can never extend — `NodesOnly` intersects the resolved scope, so an out-of-scope id silently does nothing | `MitigationApplication.scoped` |
| A10 | The defaults are identity: `Inherent` with empty scopes makes the whole mitigation path a no-op, so an unchanged caller gets an unchanged **figure**. This anchor constrains figures, not representation: an unchanged caller receives a `LossDistribution` whose outcomes are identical to what it reads today, with an empty `applied` list and `trials` the same object as `source` | OD-5; the resolver's default arguments |
| A11 | Nothing mitigated is ever persisted. The effective tree is built per request and discarded | ADR-034 §5 and its persistence code smell |
| A12 | The cache stores **content**, never mitigations. A param-stage mitigation is cached because it produces new content; a result-stage mitigation is not cached because it produces none | `ContentHashIndex`, `LeafSimContent` |

**A12 stated as one sentence:** a param-stage mitigation changes what must be
simulated; a result-stage mitigation changes what is done with a simulation.

**Reasoning source for A1, A5, A6 and A10.** These four state the two-fold model
and its identity case. Their derivation — why a result transform is not a monoid
homomorphism, why no single valuation can satisfy both the cache invariant and an
aggregate cap, and what type the mitigated value therefore has — is in
[`docs/scratch/MITIGATION-VALUATION-EXPLAINED.md`](../../scratch/MITIGATION-VALUATION-EXPLAINED.md).
§8.16 records the rulings that follow from it. An ambiguity in any section below
about the mitigated value's type, the identity case or `flatten` is resolved
there, not by re-deriving it.

**Why a leaf is stored and a portfolio is not.** The cache key is
`sha256(LeafSimContent.toJson)`, and `LeafSimContent` is `seedVarId,
probability, distributionType, percentiles, quantiles, minLoss, maxLoss, terms`
— no node id, no name, no parent. The value is `LeafSimResult(outcomes,
provenance)`, also carrying no identity. So a mitigated leaf is not marked as a
mitigation anywhere and produces no tree version; it is an ordinary leaf whose
parameters happen to have come from a transform, and a user who typed those same
numbers by hand would hit the same entry. `seedVarId` rides through the transform
unchanged, so the mitigated leaf draws the same stochastic stream as the raw one
and the two curves are a controlled comparison rather than two experiments.

A leaf is stored because a param-mitigated leaf **must be simulated** — a leaf
with one set of distribution parameters and a leaf with another are different
stochastic processes, with no derive-from-raw shortcut — and simulation is the
expensive operation whose result is a pure function of content. That argument is
complete without reference to mitigations.

A portfolio result is not stored for three separate reasons. Combining children
is a fold while simulating is the expensive step, so a portfolio cache avoids
nothing (portfolios still get content hashes — `sha256` of the sorted child
hashes — but those serve change detection). A cached **raw** aggregate cannot
produce the mitigated one, by A5. And a cached **mitigated** aggregate would need
the selection in its key, which is exactly what content addressing avoids and
what A11 forbids.

**Worked example.** Tree `P → {Q → {a, b}, c}`. One `LeafStage` mitigation
("Patch cadence") pulls leaf `a` from 9 to 5; one `ResultStage` mitigation
("Cyber insurance") caps `Q` at 15. Per-trial dollars in millions, `b = 8`,
`c = 1`:

| Read | Selection | Effective tree | Cache | Q | P |
|---|---|---|---|---|---|
| 1 | `Inherent` | input | `h_a`, `h_b`, `h_c` all miss → simulate → store | 9+8 = 17 | 18 |
| 2 | Patch cadence | `a → a'` | `h_a'` miss → store; `h_b`, `h_c` hit | 5+8 = 13 | 14 |
| 3 | Insurance | input | all three hit | cap15(17) = 15 | 16 |
| 4 | both | `a → a'` | all three hit | cap15(13) = 13 | 14 |

Four analyses, four cache entries, four leaf simulations; read 4 costs none. The
shortcut A5 forbids is visible at read 4: applying the cap to a cached
`Q_raw = 17` gives 15, while the correct value is 13, and the gap is exactly
Patch cadence's effect on `a`, which capping the raw total never sees.

#### 7.6.1 Pre-elevation review register

Input to the M4 elevation. Every entry was verified against source, not against
plan text. Severity and straightforward-fix flags are as assessed at review
time; the Status column is current.

| # | Finding | Sev | Status |
|---|---|---|---|
| F1 | Tree PUT silently deletes every mitigation: `RiskTreeServiceLive.create`/`update` called `RiskTree.fromNodes` without `mitigations`, and `writeTree`'s whole-subtree `set_tree` (DD-7) deletes every `mitigations/{id}` blob the call omits. Latent while no write path creates mitigations; live data loss at M4. `MitigationPersistenceItSpec` exercises the repository, not the service, so it could not catch this | high | **Fixed.** Defaults removed from the `RiskTree` constructor, `fromNodes` and `fromNodesUnsafe` so the compiler forces intent; `create` passes `Nil`, `update` carries `oldTree.mitigations`; service-level regression tests added to `RiskTreeServiceLiveSpec` |
| F2 | **Ruled (Decision 1 = B).** The refetch mechanism §7.4 cited does not exist on the client (the SPA has no SSE consumer at all; SSE lives only under `modules/server/`), and `InvalidationHandler.computeAffectedNodes` diffs node membership and node content hashes only, so it is blind to mitigation-only edits | med | Open → Decision 1 |
| F3 | D5 is open and its designated ADR does not cover the API: §7.4 points at ADR-034, which explicitly scopes transform definitions out. No ADR covers the client-facing mitigation API. D4 likewise open, with `applicationRecords` built but consumed nowhere | high | Ruled → Decision 2 |
| F4 | `overrideBaseStamp` is server-computed by ruling (§8.15) but client-supplied by the `Mitigation` codec, which decodes it straight off the wire | high | **Specified, not implemented.** Discharged structurally at §7.6.6: the request-side spec type carries no base-stamp field at all, so a client cannot send one; the stamp is computed from the anchored leaf |
| F5 | The selection payload has no size bound: neither `ScopeRestriction.NodesOnly.ids` nor `MitigationSelection.Selected.entries` is bounded. Derived bounds 10 000 (tree node ceiling) and 1 000 (`MaxMitigations`), both from ADR-017 §6 domain cardinalities; the 8 MiB `RequestStreaming.Disabled(cfg.maxRequestBytes)` cap covers the aggregate | med-high | **Specified, not implemented** (§7.6.5). The elevation adds a third bound F5 did not name: the requested node list, bounded by the same tree node ceiling |
| F6 | Where the selection rides is unresolved, and the plan's stated answer does not fit the endpoints | med | Ruled → Decision 3 |
| F7 | The response type cannot carry what ADR-034 and OD-3 require: `Map[NodeId, LECNodeCurve]` has no room for two valuations or for per-valuation provenance | med | Ruled → Decision 4; shape at §7.6.3 |
| F8 | The scope resolver is not reachable from the LEC path: `MitigationScopeResolverRegistry` is wired into `QueryServiceLive` only, and `RiskTreeServiceLive` discarded the `CommitHash` | med | **Fixed.** `RiskTreeService.getById` widened to `(RiskTree, CommitHash)`; the three controller callers discard the hash at the wire boundary. Supersedes the confinement formerly recorded in §7.5.3 (i) and §7.5.4, both now corrected |
| F9 | §8.7 Finding 3's required validating decoder has an unclear trigger: `MitigationApplicationRecord`'s derived codec re-validates nothing, so a tampered record decodes cleanly | med | **Closed, no action.** The record is outbound only; both inbound paths (targeting expression, persisted mitigation) already re-validate. See Decision 5 |
| F10 | Mitigation selection collides with Compare slot identity: OD-3 wants selection as a slot dimension, but `SlotCoordinate.samePairAs` does not carry it | med | Ruled → Decision 6 |
| F11 | **Ruled (Decision 7).** `LECChartState` caps user-selected nodes at 13 and `ColorAssigner` assigns one colour per node, which a second curve per node breaks. The cap counts nodes; a variant is drawn with point-marker shape, colour staying node identity | med | Ruled → Decision 7 |
| F12 | New nodes and new mitigations cannot reference each other in one PUT: `overrideAnchor` is a `NodeId` and `risk_id` literals need ids, but ADR-017 create buckets carry no ids — the server mints them | low-med | Ruled → Decision 8; the name-uniqueness debt it carried is discharged (`requireDistinctNodeNames`) |
| F13 | §7.4's create-DTO wording contradicted ADR-017 Decision 1 by giving `RiskTreeDefinitionRequest` an identity-preserving bucket | low | **Fixed** (§7.4 first bullet) |
| F14 | §7.4.1's user-documentation deliverable has zero coverage and is already due: `docs/user/VQL-QUERY-EXAMPLES.md`, `TERMINOLOGY.md` and `API-TUTORIAL.md` contain no occurrence of "mitigat"; the deliverable is scoped to "M3/M4" and M3 landed at 0.10.31/0.10.32 | low (blocking under G8) | Open — scheduled in slice 6 (§7.6.4); writable now that the wire shapes are ruled |
| F15 | Stale docs and comments to sweep | low | **Fixed.** ADR-034 status → "Accepted (implemented)"; `CachedResultResolver`/`CachedResultResolverLive` `None` → `Inherent` (3 sites); ADR-017 `obsoleteNodeIds` row corrected to the whole-subtree `set_tree` semantics. Not stale after all: `RiskTreeRequests.resolveUpdate`, which exists as a delegating entry point |
| F16 | The plan's ADR-alignment table predates ADR-034, ADR-035 and ADR-036 | low | **Fixed** (rows added) |
| F17 | A tree PUT can leave `overrideAnchor` pointing at a node the same request deleted. `validateMitigations` checks duplicate ids, duplicate names and the 1 000 cap only — it does not cross-check `MitigationSpec.LeafStage.overrideAnchor: Option[NodeId]` against the node collection, and its docstring places scope resolution outside the tree invariants. Predicate targets are not references — they are re-resolved per tree version, and a non-binding predicate is a designed per-mitigation no-op drift signal — but `overrideAnchor` is a stored reference to a ULID that, once its node is deleted, can never bind again. F12 is the forward case (a new node and a new mitigation referencing each other before ids are minted); this is the backward case | med | Ruled → Decision 9 |

Two further items came from the complex-tier review of the F1/F8 change:

| # | Finding | Sev | Status |
|---|---|---|---|
| R1 | Lost update in the tree-update path: `RiskTreeServiceLive.update` precomputes a whole replacement tree from its own earlier read, then passes `_ => riskTree` to `repo.update`, which discards the fresh read it just performed. No compare-and-swap anywhere in the write path, so two overlapping PUTs silently drop one client's edit. Pre-existing; predates mitigations and applies equally to node content, tree name and `seedVarHighWater` | should-fix | Ruled: fix properly via optimistic concurrency keyed on `CommitHash`. Scoped out to `PLAN-TREE-WRITE-CONCURRENCY.md` (NEEDS REVIEW, not implementation-grade), whose write-shape ruling is a version token first, then server-side diff-and-merge — options in `PLAN-TREE-WRITE-CONCURRENCY-APPENDIX-WRITE-SHAPE.md` |
| R2 | `CommitHash` described as "the storage-relation revision (ADR-032 §3)" in two trait scaladocs. ADR-032 §3 is about per-node byte hashing for merge-conflict prediction, not commit identity | note | **Fixed** in both `RiskTreeService` and `RiskTreeRepository` |

#### 7.6.2 Decision register — all twelve ruled

The M4 elevation's decision set, in decision-number order. Decisions 11 and 12
were added during the ruling session; both were absent from the review that
produced F1–F17. Decision 5 turned out not to be a decision and is recorded as
closed. **Decision 9 was re-ruled on 2026-09-14** and now reads the opposite way
from its first ruling; the entry states both the new ruling and why it changed.

1. **Does M4 make mitigation edits visible to the change-notification channel?**
   (F2) **RULED B.** Yes. `computeAffectedNodes` gains a mitigation-collection
   diff and publishes the affected nodes, which gives `InvalidationHandler` a
   scope-resolver dependency on the write path. The browser consumer is M5
   scope, so M4's publish reaches zero subscribers by design.

2. **Where does the client-facing mitigation API contract live?** (F3)
   **RULED B — split by surface.** The mitigation buckets amend ADR-017, whose
   "Four Buckets" decision would otherwise describe a tree PUT that no longer
   exists. The read side becomes a new **ADR-040**, which covers the analysis
   read contract as a whole — pin, branch header, selection, response — not only
   its mitigation-shaped part, and which follows the ADR-00X meta template. The
   ruling named it ADR-037. That number has since been taken by
   `ADR-037-in-code-constants.md`, and ADR-040 is the next free one.

3. **How does the selection cross the wire?** (F6) **RULED A — a JSON body on
   both analysis endpoints; `prob-of-exceedance` becomes a POST.** A selection
   is a set (A7), so the payload is a map of up to 1 000 mitigation entries,
   each of which may carry up to 10 000 node ids under
   `ScopeRestriction.NodesOnly` (F5's bounds); a URL cannot be designed against
   the typical case when the bound is that large. At those bounds a selection
   carries up to ten million node ids, which exceeds the request-line limit of
   every common server and proxy, so a query string is not a viable carrier for
   it at any size near the bound. One further argument holds independently:
   `lec-multi` is already a POST with a JSON body, so a body on both endpoints
   is one encoding rather than two.

   Three consequences, each verified against source:
   - **`MitigationSelection.Inherent` is the wire spelling of "no mitigations",
   and it is identity.** `MitigationApplication.scoped` returns `Nil` for it,
   so `effectiveTree` applies no transform and `resultTransformFor` yields
   `None`. The tree is rebuilt through `RiskTree.fromNodes` with unchanged
   node values, so `LeafSimContent` hashes identically and no cache entry
   fragments.
   - **Existing figures and assertions do not move.**
   `CachedResultResolver.ensureCached` and `ensureCachedAll` already declare
   `selection: MitigationSelection = MitigationSelection.Inherent` and
   `resolvedScopes` defaulted in the trait, and `RiskTreeServiceLive` calls
   them without either argument. The same defaulting carries to
   `RiskTreeService.probOfExceedance` and `getLECCurvesMulti`, so every
   service-level call site compiles and asserts unchanged.
   - **Only one existing test re-encodes a request.**
   `SeedReproducibilityItSpec` posts a bare `List[NodeId]` body to
   `lec-multi` and moves to the request object. `prob-of-exceedance` has no
   HTTP-level test and no browser consumer — `getWorkspaceProbOfExceedanceEndpoint`
   is referenced only by its own definition and its controller — so the method
   change costs no test at all. `LECChartState` is the one production caller
   to change.

   The request body is **required**, not optional: a Tapir `jsonBody` cannot be
   absent, and `Inherent` is the explicit spelling of the empty selection, so an
   optional body would add a second way to say the same thing.

   Doc sweep this ruling makes due when the change lands (not before — the
   endpoint is a GET today): the method column in
   `docs/dev/plans/IMPLEMENTATION-PLAN.md` and the endpoint row in
   `docs/dev/plans/AUTHORIZATION-PLAN.md`.

4. **What shape does the analysis response take?** (F7) **RULED 2026-09-13 —
   the shape is written out with examples at §7.6.3.** The response is keyed by
   node id; each node carries a list of series, and each series is a curve plus
   `withMitigations`, the mitigations that shaped it. The inherent series is the
   entry whose list is empty, so it is a case of the general structure rather
   than a separately named field — which is what finally retires the
   mitigated-twin framing that kept reappearing as a field name. A node the
   selection does not reach carries one series only.

   `withMitigations` reads as every mitigation that shaped this curve: those
   applied at the node plus every one applied below it. The union is required,
   not cosmetic: no mitigation scopes a portfolio directly when only its leaves
   are targeted, so an "applied here" reading would leave both of the root's
   entries tagged with an empty list and nothing would distinguish them.

   Three things the earlier framing expected in this response are **not** in it.
   The per-request facts have no home here because there are none: a ticked
   mitigation that contributed nothing is visible as an identifier appearing in
   no node's `withMitigations`, and why it contributed nothing reaches the
   interface earlier through the tree read, which carries each mitigation's
   resolved scope and `ScopeOutcome` under Decision 12. The full
   `MitigationApplicationRecord` list is redundant for the same reason — its
   `spec` and `resolvedScope` are both already in the client's hands from that
   tree read. And no staleness or revision-stamp field is carried, because
   immutable versioning excludes the condition one would report (§7.6.3).

5. **Does M4's record decode trigger §8.7 Finding 3's required validator?** (F9)
   **CLOSED — no action in M4, and none required.** Not a decision: the question
   dissolves once the paths are named.

   The obligation fires on an **inbound** decode path — a record arriving from
   somewhere the server does not control. Both such paths are already validated,
   and were before M4 began:
   - **The targeting expression**, on every path. `MitigationTarget`'s codec is
   `JsonCodec[TargetingPredicate].transform(...)` and `TargetingPredicate`'s own
   decode re-runs `create`.
   - **The persisted mitigation**, on every tree PUT. `Mitigation`'s codec is a
   `mapOrFail` calling `Mitigation.create`, so the 1-to-10 pipeline step limit
   and the Override stamp/anchor pairing both run on stored content.

   `MitigationApplicationRecord` only travels outward: the server builds it and
   sends it to the browser, which displays it. Re-checking a value the server
   itself produced, inside the client it was sent to, defends against nobody —
   there is no third party between them. The record's generated decoder stays as
   it is. The obligation stays correctly conditional on a client sending a record
   back, or on one being stored and read again; neither path exists, and if one
   is ever built the check lands with it.

6. **Does mitigation selection join `SlotCoordinate`?** (F10) **RULED A**, and
   under Decision 11 it is the only workable option rather than a preference:
   two slots differing only in selection would hold identical coordinates,
   `engagedSlots` would make the second inert, and no coordinate change could
   ever differentiate it.

7. **What does the curve cap count, and how is a variant drawn?** (F11)
   **RULED: the cap counts nodes; a variant is drawn with point-marker shape.**
   Colour stays node identity. Stroke dash was rejected — it already carries the
   tail-quantile rule annotations on this chart. A second colour palette was
   rejected on supply: `PaletteData` defines eight named families and
   `CompareState` spends all eight, one per slot, under a `require`.

8. **How does a client attach an override to a node created in the same
   request?** (F12) **RULED: a name-based anchor**, resolved server-side against
   the `SafeName`-keyed resolved-node map the request resolver already builds for
   parent resolution. The verification debt is discharged: `RiskTree.fromNodes`
   runs `requireDistinctNodeNames`, so a name identifies at most one node in a
   tree and the anchor is unambiguous.

   **Re-ruled (user, 2026-11-14): this ruling gives way to §7.6.12 decision
   16.** The browser writes identifiers into a predicate and the server refuses
   names. A leaf created in a save has no identifier until the server allocates
   one, so no predicate can name it in that save. An override on a new leaf
   takes two saves: the leaf first, then the override. The request's anchor is
   the identifier of a leaf that already exists. Its exact field is written
   with the request shape, in §7.6.12 decision 11.

9. **What happens to an `overrideAnchor` whose node the same PUT deletes?**
   (F17) **RULED — accept the request; staleness is the mechanism.** No
   cross-check is added to `validateMitigations`. A mitigation whose anchor names
   a node that no longer exists is a legal tree that reports itself stale:
   `MitigationStaleness.isStale` already ends with the arm that treats a missing
   or no-longer-leaf anchor as stale, and slice 3 delivers the result in
   `staleMitigationIds` on every structure read.

   This reverses an earlier ruling of "reject the request", and the reason is the
   experience each option can actually deliver. Rejection turns a deleted anchor
   into a failed PUT, so the information exists only as a transient string bound
   to one submission attempt: a reload loses it, and the node deletion the user
   asked for is not saved either. The failure also cannot be routed to the
   mitigation it concerns — `ValidationError` carries a field name, a code and a
   message, and no node or mitigation id as data — so no interface can offer
   "keep the node or retarget the override". Acceptance puts the same information
   in persisted, addressable, per-mitigation state that survives a reload and is
   acted on when the user chooses, which is the affordance that was wanted, and
   the staleness machinery for it is already designed and built.

   Two consequences follow. The `case _ => true` arm in `MitigationStaleness`
   stays reachable and is the specified behaviour, not a leftover. And a stored
   tree carrying a dangling anchor stays decodable, so `fromNodes` does not
   tighten on this point.

   **Re-ruled (user, 2026-11-14): a deleted anchor makes the override a no-op,
   and it is not reported stale.** The user's words: "same treatment as
   everything else. so this would also make it a noop simply". This follows
   the principle ruled with §7.6.12 decision 14: a mitigation with nothing to
   apply to is a no-op and is not flagged. The request is still accepted, and a
   tree carrying a dangling anchor still decodes. "Stale" now means one thing:
   the anchor leaf exists and its content hash differs from the stamp.

   M4 slice 3, which delivers `staleMitigationIds`, makes the change. In
   `modules/server/src/main/scala/com/risquanter/register/services/cache/MitigationStaleness.scala`,
   `isStale` keeps its signature and its last arm changes:

   ```scala
   // before
       // The anchor is gone, or is no longer a leaf. A stored anchor that names
       // nothing can never bind again, so the override is reported stale rather
       // than rejected — a tree carrying one is valid and stays decodable.
       case _                    => true
   // after
       // The anchor is gone, or is no longer a leaf. The override then applies
       // to no node, which is a no-op like any mitigation with nothing to
       // apply to, so it is not reported.
       case _                    => false
   ```

   The comment above that arm is replaced by the one shown. In
   `MitigationStalenessSpec.scala` the test "anchor leaf deleted → reported
   stale" becomes "anchor leaf deleted → not reported", and it asserts the
   empty set.

   **The reporting design stays recorded for later reference.** It is kept in
   three places and none of them is deleted. The first is the ruling text and
   its reasoning above. The second is §8.15, which holds what staleness means
   (Part 1), the `MitigationStaleness.scala` contract with the reporting arm,
   and OD-8 with both options and their worked cases. The third is the "before"
   block above. Reinstating the report is that one arm returning `true` again,
   with the test asserting the override's id.

11. **Does one analysis request carry one selection or several named variants?**
   **RULED A — one selection per request.** Comparing several selections is
   therefore several requests, one per Compare slot, which is what makes
   Decision 6 load-bearing.

   **Reversed for the curve read on 2026-11-22** by MTR-D-6 in
   `docs/archive/plans/DONE-PLAN-MITIGATION-TREE-ROWS.md`: a curve request states a
   list of valuations, each with its own selection, and every curve of the
   answer shares one loss axis. The exceedance read still carries one
   selection. Do not implement the curve read from the ruling above.

12. **Where does the client get mitigation definitions and resolved scopes?**
   **RULED A — the tree read carries them.** The resolved scope is a function
   of the tree version and nothing else, so shipping it with the tree makes it
   definitionally consistent with the nodes it describes; every other placement
   opens a window where scopes and nodes come from different revisions. It also
   puts the warnings about mitigations that no longer match any node on the
   editing screen, which is where a user can act on them.

   Scope of the change, corrected against source: **mitigation definitions
   already cross the wire.** `RiskTree` carries `mitigations: Seq[Mitigation]`
   and its codec emits the field (omitted when empty, for pre-mitigation
   payloads), so `getWorkspaceTreeStructureEndpoint` — the read
   `TreeViewState` uses — already returns them. What is missing is the
   **resolved scopes and each mitigation's `ScopeOutcome`**.

   Those must not be added to `RiskTree`. `RiskTree` is the persisted content
   type: it is what the PUT carries and what Irmin stores, so a server-computed,
   per-revision resolution result placed inside it would persist derived
   mitigation state, against A11, and would claim tree-version independence it
   does not have, against A8. The structure endpoint's response therefore
   returns a type holding the tree and the resolved scopes side by
   side; its exact shape is written in the §7.6 elevation.

**Carried question, now answered.** What `ScopeResolutionContext` means for a
`Revision.At` pinned read was carried without a decision number. It is resolved
by the capacity-2 memo (§8.4-5): a pinned read occupies the second slot and the
head entry survives, so alternating between head and a pin no longer recomputes
both.

#### 7.6.3 Analysis request and response shapes

The ruled request and response shapes of the two analysis endpoints, with worked
examples and the reason behind each rule. Every shape question is settled. What
is still missing is the elevation, not the design: this section carries no exact
Tapir signature, no file inventory and no verification plan, so on its own it
confers no plan coverage.

**Naming principle.** The JSON field names reuse the existing domain wording
wherever the concept is the same, so that a reader moving between the wire
format and `MitigationSelection` meets one vocabulary rather than two.
`fullScope` and `nodesOnly` are the names of the two `ScopeRestriction` cases and
are used verbatim on the wire.

**Shape.** The body carries the requested nodes and one selection (Decision 11).
The selection is two lists, one per gesture the interface offers: a mitigation
ticked on its own control applies across its whole resolved scope; a mitigation
ticked on one of its rows beneath a node applies at that node only. The
interface also offers an "All mitigations" control, which needs no third list —
it fills `fullScope` with every mitigation the tree holds, as ruled below.

```json
{
  "nodeIds": ["01HQ8ZK3", "01HQ8ZK7"],
  "selection": {
    "fullScope": ["m-backups"],
    "nodesOnly": [ { "node": "01HQ8ZK3", "mitigation": "m-insurance" } ]
  }
}
```

**No conversion.** The body's `selection` decodes into `MitigationSelection`
itself, through `MitigationSelection.create` (§7.6.5). The controller passes the
decoded value on, so the resolver, the cache path and the query-language path
keep the signatures they have.

| Body | `MitigationSelection` |
|---|---|
| `fullScope: ["m-backups"]` and `nodesOnly: [{01HQ8ZK3, m-insurance}]` | `Selected(Map(m-backups -> FullScope, m-insurance -> NodesOnly(Set(01HQ8ZK3))))` |
| both lists empty | `Inherent` |

**A mitigation named in both lists — ruled 2026-09-13.** The two lists are both
statements that a mitigation is on, so they combine by union and cannot
conflict. A mitigation ticked on its own control is on across its whole resolved
scope; naming it again beneath one of its nodes states something already true.
The conversion therefore yields `FullScope` for that mitigation and the decoder
accepts the input rather than rejecting it. This agrees with what
`MitigationApplication.scoped` already computes: `FullScope` yields the resolved
scope, `NodesOnly` yields the resolved scope intersected with the named nodes,
and the union of those two is the resolved scope.

**A state this shape cannot express, deliberately.** `NodesOnly(Set.empty)` —
a mitigation switched on and applied to no node — has no spelling here, because
a mitigation is named only by appearing in `fullScope` or by having at least one
entry in `nodesOnly`. The hand-written `ScopeRestriction` codec the type carries
today accepts an empty `ids` array and produces that state, which is
indistinguishable in effect from the mitigation being off. Slice 1 deletes that
codec, and `MitigationSelection.create` never builds an empty `NodesOnly`
(§7.6.5).

**A named mitigation that is not in the tree — ruled 2026-09-13: reject.** A
selection names mitigations by `MitigationId`, never by name. An identifier the
tree does not hold at the served revision fails the request; there is no
time-travel exemption, so scrubbing the pin back past a mitigation's creation
while that mitigation is ticked breaks the chart, and that is intended. The two
cases are deliberately different: naming a mitigation that applies to nothing is
a valid request whose answer is "no effect", which the response shows by that
mitigation appearing in no node's series; naming a mitigation that does not
exist is a broken request.

The check cannot live in the JSON decoder. The decoder validates that a
`MitigationId` is well formed — the Iron refinement — but has no tree to look it
up in; the tree is loaded afterwards, at a revision chosen by the branch header
and the `at` pin. Membership is a lookup, not a validation, so the check belongs
immediately after the tree is loaded, where the scope resolver already runs.
`RiskTree.validateMitigations` draws the same line for the write path: unique
ids, unique names and the collection bound are tree invariants, while resolving
a predicate against a version is a server-side concern.

**Renaming a mitigation is not a failure and not a behaviour change**, because
identification is by identifier. The curve is unaffected and only the interface's
labels go stale. Renaming a *node* is the case that changes behaviour: targeting
predicates reference node names, so a node rename can change which nodes a
mitigation binds to while leaving the domain content hash identical.

**The "All mitigations" control enumerates — ruled 2026-09-13, no `residual`
spelling on the wire.** The interface offers a single control that turns every
mitigation on. It sends them in `fullScope` using the structure above; no extra
field and no extra case are needed. Enumeration is exact rather than a snapshot
that might have gone stale, because a tree version is immutable: the client
enumerated the mitigations of a version it read, and a request is answered at
the version it names, so the list it sends is the list that version holds. A
mitigation created after that read is absent from the list and is not applied,
which is exactly what the request asked for; a mitigation the tree does not hold
at the served revision is rejected by the rule above. `Residual` stays a
`MitigationSelection` case, because the query language's `residual` literal
produces it (`RiskTreeKnowledgeBase.scala:476`); the analysis endpoint's body
simply never constructs it.

**No staleness mechanism is needed, by construction.** Irmin stores immutable
versions and every save appends a new one, so a version a client has read stays
readable and unchanged forever. There is no mutable authoritative tree for a
client's view to diverge from, and therefore no condition where a selection
panel silently describes a tree that no longer exists. Which version an answer
describes is a choice the request makes: a request naming a revision is served
at that revision, and a request naming none is served at branch head, which is
equally what was asked for. Simultaneous editors change nothing here — each save
appends a commit and neither invalidates the other's read; simultaneous editing
resolves on the write path, as a merge. Proposals to stamp responses with the
served revision, to have the server compare a client-supplied basis revision
against branch head, or to return the current node and mitigation inventory on
every chart response were all raised and withdrawn on this ground.

**Response shape — ruled 2026-09-13.** The response is keyed by node id. Each
node carries a list of series, and each series is a curve together with the
mitigations that shaped it. The inherent series is the entry whose mitigation
list is empty — a case of the general structure rather than a separately named
field, which is what retires the "mitigated twin" framing for good.

The map below is the value of the one field, `curves`, of the response object
`LECCurvesResponse`. The endpoint answers that object today, and ADR-038 §3
rules that "a response body is never a bare primitive or a bare collection", so
the object stays and the map is not the body itself.

```json
{
  "01HQ8ZK3": [
    { "curve": { "id": "01HQ8ZK3", "name": "Ransomware",
                 "curve": [ {"loss": 1000000, "exceedanceProbability": 0.41} ],
                 "quantiles": {"p95": 24000000.0},
                 "averageAnnualLoss": 3100000.0, "probabilityOfNoLoss": 0.55 },
      "withMitigations": [] },
    { "curve": { "id": "01HQ8ZK3", "name": "Ransomware",
                 "curve": [ {"loss": 1000000, "exceedanceProbability": 0.22} ],
                 "quantiles": {"p95": 11000000.0},
                 "averageAnnualLoss": 1400000.0, "probabilityOfNoLoss": 0.72 },
      "withMitigations": ["m-backups"] }
  ],
  "01HQ8ROOT": [
    { "curve": { "id": "01HQ8ROOT", "name": "Total", "curve": [ ... ] },
      "withMitigations": [] },
    { "curve": { "id": "01HQ8ROOT", "name": "Total", "curve": [ ... ] },
      "withMitigations": ["m-backups"] }
  ],
  "01HQ8ZK9": [
    { "curve": { "id": "01HQ8ZK9", "name": "Phishing", "curve": [ ... ] },
      "withMitigations": [] }
  ]
}
```

Reading that example: Ransomware is inside the applied scope of `m-backups`, so
it carries a second series. The root carries one too, because a portfolio's
mitigated value folds its children's mitigated values (A5). Phishing is reached
by nothing and carries one series only.

**The three rules the shape encodes.**

1. The inherent series is always present and is never replaced. A selection adds
   curves; it does not substitute them.
2. A node the selection reaches carries exactly one additional series, holding
   the combined effect of every mitigation applied at it — never one series per
   mitigation, because the mitigations scoping a node compose into a single
   valuation (A4, A7).
3. A node the selection does not reach — neither inside an applied mitigation's
   effective scope nor an ancestor of such a node — carries no additional
   series. It is omitted rather than returned as a duplicate of the inherent one.

**`withMitigations` is every mitigation that shaped this curve**: those applied
at the node itself, plus every mitigation applied anywhere below it. The union
is what makes a portfolio's two series distinguishable. No mitigation scopes the
root directly in the example above, so an "applied here" reading would give both
of the root's entries an empty list and nothing would tell them apart. A
result-stage mitigation scoping a portfolio directly is included as well, since
result-stage mitigations may attach to any node.

The list's order is significant at a leaf and not at a portfolio.
`MitigationApplication.scoped` sorts by `(precedence.key, id.value)`, and at a
leaf that is the order the transforms compose in. At a portfolio the list
gathers mitigations applied at different nodes, which never compose with each
other, so the order there is determinism only and carries no meaning.

**Nothing else belongs in this response.** The response object has the one field
`curves` and no per-request content beside it. A mitigation that was ticked and contributed
nothing is observable directly: the client knows what it sent, and an identifier
appearing in no node's `withMitigations` contributed to no curve here. Why it
contributed nothing — a predicate that no longer binds, or one that resolves to
nothing once intersected with the stage domain — reaches the interface earlier
and more usefully through the tree read, which carries each mitigation's
resolved scope and `ScopeOutcome` (Decision 12) so the panel can mark a
mitigation as matching nothing before anything is ticked. The full application
records add nothing either: their `spec` comes from `RiskTree.mitigations` and
their `resolvedScope` from that same tree read, both already in the client's
hands.

#### 7.6.4 Delivery slices

M4 lands in eight slices. The order is forced by what each slice depends on: the
wire types come first because everything else consumes them, and the interface
comes last because it consumes all of them. Slicing is how the work is
sequenced, not permission to stop partway — the plan is done when every slice
has landed green (G8).

| Slice | What it delivers | Elevated | Status |
|---|---|---|---|
| 1 | The analysis read path: request and response types, both endpoint signatures, the controller and service threading, the scope-resolver call, and the smallest browser change that keeps the app compiling | §7.6.5 | Landed |
| 2 | The tree write path: the two mitigation buckets on the tree PUT, the override anchor checked against the saved tree's leaves, and the server-computed override stamp. A deleted anchor leaf makes the override a no-op that is not reported as stale (Decision 9) | §7.6.6 | Landed, 0.20.5 |
| 3 | The tree structure read: resolved scopes, resolution failures and stale-override ids beside the tree | §7.6.7 | Landed |
| 4 | Change notification: the mitigation-collection diff, and the scope memo's capacity-2 amendment | §7.6.8 | Landed |
| 5 | The two decision records: the ADR-017 amendment and the new ADR-040 | §7.6.9 | Landed |
| 6 | The interface and the user documentation | §7.6.17 | Landed, 0.24.7, routine and complex review fixes in, all tiers green including BATS |
| 7 | Adopting vql-engine 0.19.0: the node-returning functions, the removal of `named_risk`, `risk_id` and the bare quoted node name, the rename of `named_mitigation` to `mitigation_named`, the refusal of a name in a stored predicate, and the 4096-character source bound. Lands before slice 2 | §7.6.15 | Landed |
| 8 | Adopting vql-engine 0.20.0 and mapping its nesting-depth refusals. Lands before slice 2 | §7.6.16 | Landed, 0.20.5 |
| 9 | Adopting vql-engine 0.22.0, taking up 0.21.0's ordered domains with it | §7.6.18 | Landed, 0.24.4, all tiers green including BATS |
| 10 | Adopting vql-engine 0.23.0: the engine inspects a targeting formula, and register's five walks over `Formula` are deleted | §7.6.19 | Implemented, 2026-11-18; the four tiers without an image rebuild green, BATS due |

Slices 2 to 5 are specified below and carry no open decision. Slice 2's one
decision, §7.6.12 decision 11, the submitted form of a leaf-stage mitigation, is
ruled. Slice 1 consumes
the valuation type, which is specified by
[`DONE-PLAN-FBF-VALUATION-TRANSPLANT.md`](../../archive/plans/DONE-PLAN-FBF-VALUATION-TRANSPLANT.md) and
carries no open decisions.
Slice 6 is elevated at §7.6.17. Its first two decisions were ruled on
2026-09-15, and the elevation raised decision 21, ruled on 2026-11-16.
§7.6.12 records all three with the rest.

#### 7.6.5 M4 slice 1 — the analysis read path

**What this slice changes, in plain terms.** Today both analysis endpoints
answer one question each: the exceedance probability at a node, and the loss
exceedance curves of several nodes. Neither can be asked "and what would these
look like with these mitigations applied". This slice adds that: each request
carries one mitigation selection, and each answer carries the mitigation-free
reading plus, for every node the selection reaches, one more reading under it.

**Reasoning source.** This slice reads the resolver and turns what it returns
into curves. What the resolver returns is ruled in §8.17 and specified in §8.18:
`IO[Failure, LossDistribution]` and `IO[Failure, Map[NodeId, LossDistribution]]`, as
`CachedResultResolver` declares them today, with `LossDistribution` now a single concrete type denoting one
node's value under one selection rather than a base class with two cases. The
signatures written below are therefore exactly right as they stand; nothing in
this slice waits on that sub-slice except the ability to compile against it. The
derivation behind the type is in
[`docs/scratch/MITIGATION-VALUATION-EXPLAINED.md`](../../scratch/MITIGATION-VALUATION-EXPLAINED.md).
Any ambiguity below about which valuation a value represents is resolved by
§8.17 and that document, never by re-deriving it here.

**What the 2026-11-13 re-elevation changed in this slice.** The signatures below
replace the ones this section carried from September. Four things in the code
moved underneath them:

- A refusal is `ValidationError(location: ErrorLocation, problem: FieldProblem)`.
  It has no `field`, `code` or `message`, and `ValidationFailed` no longer exists.
  A service fails with `Failure.rejected(TrustZone.Client, …)`.
- Every service method fails with `IO[Failure, A]` and takes
  `(using Checked[Authority])` (ADR-010, ADR-030).
- A controller ends with `.wireEither(TreeScope.InTree(treeId))`, which projects
  a `Failure` onto the wire.
- `MitigationSelection` and `ScopeRestriction` live in the `server` module, in
  `modules/server/src/main/scala/com/risquanter/register/mitigation/MitigationApplication.scala`,
  with public constructors and unbounded collections.

**The selection is a domain value, and the request body decodes into it.** The
September text declared a second public type, `MitigationSelectionRequest`, put
the two bounds on it, and converted it to `MitigationSelection` afterwards. Three
passages of the records rule that shape out:

- ADR-001 §1: "A domain object is constructed only through a `create()` … JSON
  decoders call the smart constructor, so no raw object bypasses validation."
- ADR-001 §5: "A domain aggregate is declared `final case class X private (...)`,
  with all construction routed through a smart constructor".
- ADR-038 §1: "The endpoint declares the domain type. That type owns a private
  case class whose fields are the wire fields, and decodes through its own smart
  constructor", so that "there is no public twin class to keep in step".

So this slice does four things instead. `MitigationSelection` and
`ScopeRestriction` move to `common`, because a shared endpoint must name them.
Their constructors become private and one `create` carries both bounds. The
two-list wire form of §7.6.3 becomes a private `Raw` in `MitigationSelection`'s
companion. The request bodies declare the domain type, so no request-side
selection type and no conversion function exist.

Two records accepted after September also bear on the shapes. ADR-037 §3 gives a
constant one definition, so the bounds read `RiskTree`'s bounds instead of
restating them. ADR-038 §3 says "a response body is never a bare primitive or a
bare collection", so the curve answer keeps its `LECCurvesResponse` wrapper and
the exceedance figure is a `Probability`.

**`modules/common/src/main/scala/com/risquanter/register/domain/data/RiskTree.scala`** — the two collection
bounds lose their `private` modifier and change in no other way. Both figures
are chosen by this project (ADR-017 §6, the domain cardinalities):

```scala
  /** Upper bound on a tree's node count — a resource limit against oversized
    * trees on merges, store-loads, and programmatic construction. */
  val MaxNodes: NonNegativeInt = 10000

  /** Persisted-content bound on the mitigation collection. */
  val MaxMitigations: NonNegativeInt = 1000
```

**New file — `modules/common/src/main/scala/com/risquanter/register/domain/data/MitigationSelection.scala`.**
It holds `ScopeRestriction`, `MitigationSelection` and the one entry type of the
wire form. The first two move here from
`modules/server/src/main/scala/com/risquanter/register/mitigation/MitigationApplication.scala`.
Their definitions name only `NodeId`, `MitigationId` and codec types, so nothing
server-only comes with them. Family: the domain aggregates in
`modules/common/src/main/scala/com/risquanter/register/domain/data/`, whose
existing member `Mitigation` is declared `final case class Mitigation private (…)`
with `create` as its sole gate and a private `Raw` wire shape in its companion.

```scala
package com.risquanter.register.domain.data

import zio.json.{DeriveJsonCodec, JsonCodec, JsonDecoder, JsonEncoder}
import zio.prelude.{Equal, Validation}
import sttp.tapir.Schema

import com.risquanter.register.domain.data.iron.{MitigationId, NodeId, NonNegativeInt}
import com.risquanter.register.domain.errors.{ErrorLocation, ErrorSubject, FieldName, FieldProblem, ValidationError}
import com.risquanter.register.http.codecs.IronTapirCodecs.given

/** How far one selected mitigation reaches: its whole resolved scope, or the
  * named nodes only. A `NodesOnly` set intersects with the mitigation's
  * resolved scope at application time, so an id outside that scope does
  * nothing.
  */
sealed trait ScopeRestriction

object ScopeRestriction:
  case object FullScope extends ScopeRestriction

  /** Built only by `MitigationSelection.create`, which bounds the set and never
    * builds an empty one. */
  final case class NodesOnly private[data] (ids: Set[NodeId]) extends ScopeRestriction

  given Equal[ScopeRestriction] = Equal.default

/** One tick on a mitigation's row beneath a node: that mitigation applies at
  * that node and nowhere else.
  */
final case class NodeMitigationEntry(node: NodeId, mitigation: MitigationId)

object NodeMitigationEntry:
  given codec: JsonCodec[NodeMitigationEntry] = DeriveJsonCodec.gen[NodeMitigationEntry]
  given schema: Schema[NodeMitigationEntry]   = Schema.derived[NodeMitigationEntry]

/** Which mitigations a valuation applies, each across its whole resolved scope
  * or at named nodes only. `Inherent` applies none. `Residual` applies every
  * mitigation the tree holds. `Selected` applies the ones it names.
  */
sealed trait MitigationSelection

object MitigationSelection:

  /** A selection stated by naming its mitigations, which is what a request body
    * can state. `Residual` is not one: it means every mitigation of a tree, so
    * it has no statement without that tree, and only the query language's
    * `residual` constant produces it. */
  sealed trait Enumerated extends MitigationSelection

  /** The mitigation-free valuation: no mitigation applied. */
  case object Inherent extends Enumerated

  /** Every mitigation the tree holds, each across its whole resolved scope. */
  case object Residual extends MitigationSelection

  /** The named mitigations. Never empty, and within both bounds: `create` and
    * `single` are the only ways to build one. */
  final case class Selected private[MitigationSelection] (entries: Map[MitigationId, ScopeRestriction]) extends Enumerated

  given Equal[MitigationSelection] = Equal.default

  /** One mitigation across its whole resolved scope. Total, because one entry
    * breaks no bound. */
  def single(id: MitigationId): Enumerated =
    new Selected(Map(id -> ScopeRestriction.FullScope))

  /** The selection two lists state. `fullScope` holds the mitigations that are
    * on across their whole resolved scope, and `nodesOnly` the per-node ticks.
    * Both lists empty is `Inherent`. A mitigation named in both lists applies
    * across its whole resolved scope, because both lists say it is on and the
    * wider statement subsumes the narrower.
    *
    * A selection names at most as many mitigations as a tree can hold, and
    * ticks one mitigation at no more nodes than a tree can hold. Both bounds
    * are `RiskTree`'s own, and every breach is reported together. Whether the
    * named mitigations exist is not checked here: that is a lookup against a
    * loaded tree.
    *
    * {{{
    * create(Nil, Nil)                                        // Inherent
    * create(List(m1), List((n1, m2), (n2, m2), (n1, m1)))
    * // Selected(Map(m1 -> FullScope, m2 -> NodesOnly(Set(n1, n2))))
    * create(1001 distinct ids, Nil)
    * // fails: [request.Mitigations] too many mitigations: 1001 exceeds the limit of 1000
    * }}}
    */
  def create(
    fullScope: List[MitigationId],
    nodesOnly: List[NodeMitigationEntry]
  ): Validation[ValidationError, Enumerated] =
    val full  = fullScope.toSet
    val named = full ++ nodesOnly.map(_.mitigation)

    val countV: Validation[ValidationError, Unit] =
      if named.sizeIs <= RiskTree.MaxMitigations then Validation.succeed(())
      else Validation.fail(ValidationError(
        ErrorLocation.requestField(FieldName.Mitigations),
        FieldProblem.TooManyMitigations(NonNegativeInt.count(named.size), RiskTree.MaxMitigations)
      ))

    val perMitigationV: Validation[ValidationError, Unit] =
      Validation.validateAll(
        nodesOnly.groupBy(_.mitigation).toList.sortBy(_._1.value).collect {
          case (id, ticks) if ticks.sizeIs > RiskTree.MaxNodes =>
            Validation.fail(ValidationError(
              ErrorLocation.Field(ErrorSubject.Mitigation(id), FieldName.Nodes),
              FieldProblem.TooManyNodes(NonNegativeInt.count(ticks.size), RiskTree.MaxNodes)
            ))
        }
      ).as(())

    Validation.validateWith(countV, perMitigationV) { (_, _) =>
      val restricted: Map[MitigationId, ScopeRestriction] =
        nodesOnly
          .filterNot(entry => full.contains(entry.mitigation))
          .groupMap(_.mitigation)(_.node)
          .view.mapValues(nodes => ScopeRestriction.NodesOnly(nodes.toSet))
          .toMap
      val entries = restricted ++ full.map(_ -> ScopeRestriction.FullScope)
      if entries.isEmpty then Inherent else new Selected(entries)
    }

  /** The wire fields. Either list may be omitted and means the empty list. */
  private case class Raw(
    fullScope: Option[List[MitigationId]],
    nodesOnly: Option[List[NodeMitigationEntry]]
  )
  private object Raw { given c: JsonCodec[Raw] = DeriveJsonCodec.gen }

  private def fromRaw(raw: Raw): Validation[ValidationError, Enumerated] =
    create(raw.fullScope.getOrElse(Nil), raw.nodesOnly.getOrElse(Nil))

  /** The two lists a selection is stated by, each in identifier order. */
  private def toRaw(selection: Enumerated): Raw = selection match
    case Inherent => Raw(Some(Nil), Some(Nil))
    case Selected(entries) =>
      val ordered = entries.toList.sortBy(_._1.value)
      Raw(
        Some(ordered.collect { case (id, ScopeRestriction.FullScope) => id }),
        Some(ordered.flatMap {
          case (id, ScopeRestriction.NodesOnly(ids)) => ids.toList.sortBy(_.value).map(NodeMitigationEntry(_, id))
          case (_, ScopeRestriction.FullScope)       => Nil
        })
      )

  /** Decode runs `create`, so a decoded selection is as trustworthy as a
    * constructed one, on the server and in the browser. Declared for
    * `Enumerated`, so a body cannot state `Residual` and the encoder is total. */
  given codec: JsonCodec[Enumerated] = JsonCodec(
    JsonEncoder[Raw].contramap(toRaw),
    JsonDecoder[Raw].mapOrFail(raw =>
      fromRaw(raw).toEither.left.map(_.toChunk.map(ValidationError.describe).mkString("; ")))
  )

  /** Derived from `Raw`, the shape the codec reads and writes, and mapped
    * through the constructor the decoder uses (ADR-038 §1). */
  given schema: Schema[Enumerated] =
    Schema.derived[Raw].map(raw => fromRaw(raw).toEither.toOption)(toRaw)
```

**Superseded by §7.6.19:** the two bounds in `create` call
`RiskTree.requireMitigationCount` and `RiskTree.requireNodeCount`, and both
refuse with `FieldProblem.TooMany`. `TooManyMitigations` and `TooManyNodes`,
named here and in §7.6.11, no longer exist. Do not implement the two checks
above.

Five points about that file.

**Why the codec is declared for `Enumerated` and not for `MitigationSelection`.**
A codec has two directions. The decoder turns a body into a value, and the
encoder turns a value into a body. The browser uses the encoder to send a
request, so the encoder must have an answer for every value of the type it is
declared for. `MitigationSelection` has three cases. §7.6.3 rules that the body
has no spelling for the third one, `Residual`, because the two lists can only
name mitigations and `Residual` means "every mitigation of a tree". So a codec
declared for `MitigationSelection` would have nothing to write for `Residual`.
`Enumerated` is the name for the two cases the body can state, `Inherent` and
`Selected`. It is a subtype of `MitigationSelection`, so the service takes the
decoded value as it is, with no conversion. The name is §7.6.3's own word: the
"All mitigations" control "enumerates".

**`create` and the wire form are a build-and-parse pair, and a law test pins
them.** For every selection `s` that `create` can build, decoding what the
encoder writes for `s` gives `s` back. `create` never builds a `Selected` with
no entries and never builds a `NodesOnly` with no nodes, so each selection has
exactly one representation and the law is an equality.

**The two codecs the types carry today are deleted.** `ScopeRestriction` and
`MitigationSelection` each have a hand-written codec tagged with a string kind:
`"full"`, `"nodes"`, `"inherent"`, `"residual"`, `"selected"`. No production code
reads either. One assertion in `MitigationApplicationSpec` round-trips them, and
the law test above replaces it. `ScopeRestriction` then has no codec at all,
because it never crosses on its own.

**Two server sites build a `Selected` directly today, and both go through
`single`.** They are `MitigationSelectionScan.referenced` in `QueryServiceLive.scala`
and `selectionOf` in `RiskTreeKnowledgeBase.scala`. Each builds
`MitigationSelection.Selected(Map(id -> ScopeRestriction.FullScope))`, and each
now reads `MitigationSelection.single(id)`.

**No refusal carries a sentence.** Each is a location and a `FieldProblem` case,
and `ValidationMessages.render` writes the sentence where it is shown (ADR-035).
The refusals reuse existing cases, found by the family search in
`modules/common/src/main/scala/com/risquanter/register/domain/errors/ErrorLocation.scala`:
`FieldProblem.TooManyMitigations(count, limit)` and
`FieldProblem.TooManyNodes(count, limit)` already state a count against a limit,
and `RiskTree` raises both for the same two bounds. The locations reuse existing
`FieldName` cases as well. `FieldName.Mitigations` names the mitigation
collection, and `FieldName.Nodes` is where the empty-node-list refusal below is
already located. The per-mitigation refusal puts the mitigation in the
location's subject, `ErrorSubject.Mitigation(id)`. So this slice adds no
`FieldName` case, where the September text added three. The per-mitigation bound
reports every mitigation that breaks it, in identifier order. The September body
reported the first one only, which contradicted its own docstring.

**`modules/server/src/main/scala/com/risquanter/register/mitigation/MitigationApplication.scala`** — the
definitions of `ScopeRestriction` and `MitigationSelection` leave this file, with
their codecs. `MitigationApplication` imports the two types from
`com.risquanter.register.domain.data`. The same import change reaches every
other server file that names them: `CachedResultResolver.scala`,
`CachedResultResolverLive.scala`, `QueryServiceLive.scala` and
`RiskTreeKnowledgeBase.scala`.

`effectiveTree` changes in one respect: a refusal from a leaf-stage spec names
the mitigation as well as the leaf. Today the fold passes
`ErrorSubject.ExistingNode(leaf.id)` for every spec, so with two leaf-stage
mitigations on one leaf the refusal cannot say which one failed. This slice is
the first to let a browser send a selection, so it is the first time a browser
can receive that refusal. The subject is the new `ErrorSubject.MitigationAtNode`,
specified under `ErrorLocation.scala` below. `LeafStageSpec.applyTo` already
takes a subject, so its signature is unchanged. The leaf case of `effectiveTree`
keeps each spec's mitigation identifier beside it:

```scala
        case leaf: RiskLeaf =>
          perNode.get(leaf.id).map(_.collect {
            case m @ Mitigation(_, _, _, spec: LeafStageSpec, _) => m.id -> spec
          }) match {
            case Some(specs) if specs.nonEmpty =>
              specs
                .foldLeft(Validation.succeed(LeafParams(leaf.probability, leaf.shape)): Validation[ValidationError, LeafParams]) {
                  case (accV, (mitigationId, spec)) =>
                    accV.flatMap(params =>
                      LeafStageSpec.applyTo(spec, params, ErrorSubject.MitigationAtNode(mitigationId, leaf.id)))
                }
```

The rest of the case is unchanged. A result-stage refusal keeps naming the node
alone, with `ErrorSubject.ExistingNode`. It judges the combined result of every
result-stage mitigation on that node, so no single mitigation is responsible for
it. That reading is the plan's.

The scaladoc of `LeafStageSpec.applyTo` in
`modules/common/src/main/scala/com/risquanter/register/domain/data/Mitigation.scala`
says "`subject` names the leaf being transformed". After this change the subject
names the mitigation applied at that leaf, so the sentence is brought to current
state in the same pass. No code in that file changes.

**New file — `modules/common/src/main/scala/com/risquanter/register/http/requests/AnalysisRequests.scala`.**
The two request bodies. Neither restates a domain type: a body is the requested
nodes beside the selection, and no domain value holds that pair.

```scala
package com.risquanter.register.http.requests

import zio.json.{DeriveJsonCodec, JsonCodec, JsonDecoder, JsonEncoder}
import zio.prelude.Validation
import sttp.tapir.Schema

import com.risquanter.register.domain.data.{MitigationSelection, RiskTree}
import com.risquanter.register.domain.data.iron.{NodeId, NonNegativeInt}
import com.risquanter.register.domain.errors.{ErrorLocation, FieldName, FieldProblem, ValidationError}
import com.risquanter.register.http.codecs.IronTapirCodecs.given

/** Body of the multi-node curve read: the nodes to draw, and the one selection
  * the answer is computed under.
  */
final case class LECCurvesMultiRequest private (
  nodeIds: List[NodeId],
  selection: MitigationSelection.Enumerated
)

object LECCurvesMultiRequest:

  /** A request asks for at most as many nodes as a tree can hold. */
  def create(
    nodeIds: List[NodeId],
    selection: MitigationSelection.Enumerated
  ): Validation[ValidationError, LECCurvesMultiRequest] =
    if nodeIds.sizeIs <= RiskTree.MaxNodes then
      Validation.succeed(new LECCurvesMultiRequest(nodeIds, selection))
    else
      Validation.fail(ValidationError(
        ErrorLocation.requestField(FieldName.Nodes),
        FieldProblem.TooManyNodes(NonNegativeInt.count(nodeIds.size), RiskTree.MaxNodes)
      ))

  private case class Raw(nodeIds: List[NodeId], selection: Option[MitigationSelection.Enumerated])
  private object Raw { given c: JsonCodec[Raw] = DeriveJsonCodec.gen }

  private def fromRaw(raw: Raw): Validation[ValidationError, LECCurvesMultiRequest] =
    create(raw.nodeIds, raw.selection.getOrElse(MitigationSelection.Inherent))

  private def toRaw(r: LECCurvesMultiRequest): Raw = Raw(r.nodeIds, Some(r.selection))

  /** Decode runs `create`, so no value of this type exists that breaks the
    * bound. An absent `selection` means the inherent reading. */
  given codec: JsonCodec[LECCurvesMultiRequest] = JsonCodec(
    JsonEncoder[Raw].contramap(toRaw),
    JsonDecoder[Raw].mapOrFail(raw =>
      fromRaw(raw).toEither.left.map(_.toChunk.map(ValidationError.describe).mkString("; ")))
  )

  /** Derived from `Raw`, the shape the codec reads and writes (ADR-038 §1): the
    * constructor is private, and the optionality of `selection` is a property
    * of `Raw`. */
  given schema: Schema[LECCurvesMultiRequest] =
    Schema.derived[Raw].map(raw => fromRaw(raw).toEither.toOption)(toRaw)

/** Body of the exceedance-probability read. The node and the threshold stay
  * where they are — in the path and the query string — so the body carries the
  * selection alone.
  */
final case class ProbOfExceedanceRequest(selection: MitigationSelection.Enumerated)

object ProbOfExceedanceRequest:
  private case class Raw(selection: Option[MitigationSelection.Enumerated])
  private object Raw { given c: JsonCodec[Raw] = DeriveJsonCodec.gen }

  private def fromRaw(raw: Raw): ProbOfExceedanceRequest =
    ProbOfExceedanceRequest(raw.selection.getOrElse(MitigationSelection.Inherent))

  private def toRaw(r: ProbOfExceedanceRequest): Raw = Raw(Some(r.selection))

  given codec: JsonCodec[ProbOfExceedanceRequest] = JsonCodec(
    JsonEncoder[Raw].contramap(toRaw),
    JsonDecoder[Raw].map(fromRaw)
  )

  /** Derived from `Raw` so the published description shows `selection` as
    * optional, which is what the codec reads. The decode is total, so the
    * mapping never fails. */
  given schema: Schema[ProbOfExceedanceRequest] =
    Schema.derived[Raw].map(raw => Some(fromRaw(raw)))(toRaw)
```

**Superseded by §7.6.19:** `LECCurvesMultiRequest.create` calls
`RiskTree.requireNodeCount`, which refuses with `FieldProblem.TooMany`. Do not
implement the `if` above.

Four points about that file.

`ProbOfExceedanceRequest` has a public constructor because it holds no rule of
its own. Its one field is a selection that `create` already built, and any
selection is a valid body.

The node-count bound on `nodeIds` is the bound `docs/dev/TODO.md` item 40 asks
for. **Item 40 is marked closed when this slice lands.** F5 bounded the selection
payload and said nothing about the requested node list, and an unbounded list on
an endpoint that also carries a selection is the same defect in a second place.

The empty-`nodeIds` case is deliberately **not** moved into the decoder.
`RiskTreeServiceLive` already refuses it with `FieldProblem.NodeIdsEmpty` at
`ErrorLocation.requestField(FieldName.Nodes)`, a test asserts that, and moving
the check would change the refusal a caller sees for no gain.

Each schema in this file and in `MitigationSelection.scala` is derived from that
type's own `Raw` and mapped onto the type, which is the convention ADR-038 §1
states and `RiskTree` follows. `Schema.any` is not used: it publishes an
unconstrained value, so the two endpoints that carry the bounds would state
neither the shape nor the bound.

**`modules/common/src/main/scala/com/risquanter/register/domain/errors/ErrorLocation.scala`** — one new
`FieldProblem` case, for a selection naming a mitigation the tree does not hold.
Family: the `FieldProblem` enum, in the group headed "Workspace limits and
lookups the services report in a Rejected", whose existing member is
`case NodeNotFound`. No existing case denotes this: `NodeNotFound`,
`ScenarioNotFound` and `CommitNotFound` each name a different subject. The
pattern is a subject-named `…NotFound` case carrying nothing the location
already carries, so the mitigation's identifier rides in the location.

```scala
  case NodeNotFound
  case MitigationNotFound
```

```scala
    case MitigationNotFound                         => ValidationErrorCode.NOT_FOUND
```

The same file gains one `ErrorSubject` case, for the refusal `effectiveTree`
raises above. Family: the `ErrorSubject` enum, whose existing member is
`case Mitigation(mitigationId: MitigationId)`. No existing case holds both a
mitigation and a node. `NodeAtIndex(collection, index)` is the precedent for a
subject with two parts: a position alone named four different rows, as a leaf
alone names every mitigation applied to it. Both identifiers are resource names,
which cross the client boundary in both directions (ADR-036), so the case keeps
the enum's guarantee that no subject holds a confidential value. The pair goes
in the subject and not in a `FieldProblem` case, because a problem case carries
what its sentence names "and nothing else" and does not repeat what the location
carries. The three mitigation problem cases are therefore unchanged. Approved by
the user on 2026-11-14.

```scala
  /** A mitigation as applied to one node. */
  case MitigationAtNode(mitigationId: MitigationId, nodeId: NodeId)
```

`describeSubject`, the one exhaustive match on the enum, gains its arm:

```scala
    case ErrorSubject.MitigationAtNode(m, n) => s"mitigation ${m.value} at node ${n.value}"
```

The derived codec writes the case as `"kind": "MitigationAtNode"` with the two
identifiers, and the published schema gains it. No browser code matches on
`ErrorSubject`, so the Scala.js module needs no arm.

**`modules/common/src/main/scala/com/risquanter/register/domain/data/iron/ValidationMessages.scala`** gains the
matching arm in `render`, beside `NodeNotFound`'s:

```scala
    case FieldProblem.MitigationNotFound           => "Mitigation not found in tree"
```

**New file — `modules/common/src/main/scala/com/risquanter/register/http/responses/AnalysisResponses.scala`.**

```scala
package com.risquanter.register.http.responses

import zio.json.{DeriveJsonCodec, JsonCodec}
import sttp.tapir.Schema

import com.risquanter.register.domain.data.LECNodeCurve
import com.risquanter.register.domain.data.iron.{MitigationId, Probability}
import com.risquanter.register.domain.data.iron.given
import com.risquanter.register.http.codecs.IronTapirCodecs.given

/** One drawn curve together with the mitigations that shaped it.
  *
  * `withMitigations` names every mitigation whose resolved scope covers this
  * node or any node below it — decided by scope, so a selected mitigation that
  * covers nothing here is absent and a covering mitigation is named whether or
  * not it visibly bent this curve. The mitigation-free curve is the entry whose
  * list is empty, which is why there is no separately named field for it.
  */
final case class LECNodeSeries(curve: LECNodeCurve, withMitigations: List[MitigationId])

object LECNodeSeries:
  given codec: JsonCodec[LECNodeSeries] = DeriveJsonCodec.gen[LECNodeSeries]
  given schema: Schema[LECNodeSeries]   = Schema.derived[LECNodeSeries]

/** One exceedance probability together with the mitigations that shaped it.
  *
  * `withMitigations` is read exactly as `LECNodeSeries.withMitigations`: the
  * mitigations whose resolved scope covers this node or any node below it,
  * neither the set the caller selected nor the set that moved the number. It is
  * empty exactly when no selected mitigation reached this node, which is the
  * only way a caller can tell an unmitigated figure from a mitigated one that
  * happens to match it — a cap set above the queried threshold leaves the
  * probability unchanged while still being named here.
  */
final case class ExceedanceSeries(probability: Probability, withMitigations: List[MitigationId])

object ExceedanceSeries:
  given codec: JsonCodec[ExceedanceSeries] = DeriveJsonCodec.gen[ExceedanceSeries]
  given schema: Schema[ExceedanceSeries]   = Schema.derived[ExceedanceSeries]
```

`probability` is a `Probability` and not a `Double`: the endpoint answers
`jsonBody[Probability]` today, and ADR-038 §3 rules out a raw primitive where a
refined type exists. `IronTapirCodecs` already declares `Schema[MitigationId]`
and `Schema[Probability]`, so that file is not edited.

**`modules/common/src/main/scala/com/risquanter/register/http/responses/LECCurvesResponse.scala`** — the
existing wrapper stays and its map's value type becomes the list of readings:

```scala
/** The curves lec-multi answers, per requested node present in the tree at the
  * revision read: the mitigation-free reading first, and a second reading when
  * the selection reaches the node. Every curve is sampled at the same loss
  * ticks, so the set draws on one axis.
  */
final case class LECCurvesResponse(curves: Map[NodeId, List[LECNodeSeries]])
```

**`modules/common/src/main/scala/com/risquanter/register/http/endpoints/WorkspaceAnalysisEndpoints.scala`** — both endpoints:

```scala
  val getWorkspaceProbOfExceedanceEndpoint =
    authedBaseEndpoint
      .tag("workspaces")
      .name("getWorkspaceProbOfExceedance")
      .description("Get probability of exceeding a loss threshold (workspace-scoped) under one mitigation selection; optional `at` commit pin")
      .in(nodesRoute / path[NodeId]("nodeId") / "prob-of-exceedance")
      .post
      .in(query[Long]("threshold"))
      .in(query[Boolean]("includeProvenance").default(false))
      .in(jsonBody[ProbOfExceedanceRequest].description("The mitigation selection this reading is computed under"))
      .in(branchHeader)
      .in(query[Option[CommitHash]]("at").description("Commit pin for point-in-time read — absent = branch head."))
      .out(jsonBody[ExceedanceSeries])

  val getWorkspaceLECCurvesMultiEndpoint =
    authedBaseEndpoint
      .tag("workspaces")
      .name("getWorkspaceLECCurvesMulti")
      .description("Get LEC curves for multiple nodes (workspace-scoped) under one mitigation selection; optional `at` commit pin")
      .in(nodesRoute / "lec-multi")
      .post
      .in(query[Boolean]("includeProvenance").default(false))
      .in(jsonBody[LECCurvesMultiRequest].description("Requested node IDs and the mitigation selection"))
      .in(branchHeader)
      .in(query[Option[CommitHash]]("at").description("Commit pin for point-in-time read — absent = branch head."))
      .in(query[Boolean]("omitAbsent").default(false)
        .description("When true, requested node IDs absent from the tree at this revision are omitted from the result instead of failing the request (point-in-time reads)."))
      .out(jsonBody[LECCurvesResponse])
```

The exceedance endpoint becomes a POST. That is Decision 3 and it is not
cosmetic: a selection can name a thousand mitigations, each ticked at up to ten
thousand nodes, so at the bound it carries ten million node ids and cannot ride
in a query string at any size approaching that.

**`modules/server/src/main/scala/com/risquanter/register/services/RiskTreeService.scala`** — the two
analysis methods:

```scala
  /** Exceedance probability at a threshold for one node, under one mitigation
    * selection.
    *
    * One reading, computed under the selection the caller passed.
    * `withMitigations` names the mitigations whose resolved scope reached this
    * node or any node below it, and is empty exactly when none did — which is
    * also the whole answer for the mitigation-free selection. A caller wanting
    * the mitigation-free figure alongside a mitigated one asks twice; the two
    * probabilities share no tick domain and need no shared request.
    *
    * `branch` and `at` are taken separately rather than as a `Revision`
    * because the scope resolver memoizes per (tree, branch) and `Revision.At`
    * carries a commit with no branch. The method composes the `Revision` the
    * repository reads at.
    */
  def probOfExceedance(
    wsId: WorkspaceId,
    treeId: TreeId,
    nodeId: NodeId,
    threshold: Long,
    seedEntityId: SeedEntityId.SeedEntityId,
    includeProvenance: Boolean,
    branch: BranchRef,
    at: Option[CommitHash],
    selection: MitigationSelection = MitigationSelection.Inherent
  )(using Checked[Authority]): IO[Failure, ExceedanceSeries]

  /** LEC curves for several nodes on one shared tick domain, under one
    * mitigation selection.
    *
    * Each node carries the mitigation-free curve first, and a second curve when
    * the selection reaches it. Every curve in the answer — both valuations of
    * every node — is evaluated against one tick domain, so any two of them can
    * be read against each other.
    */
  def getLECCurvesMulti(
    wsId: WorkspaceId,
    treeId: TreeId,
    nodeIds: Set[NodeId],
    seedEntityId: SeedEntityId.SeedEntityId,
    includeProvenance: Boolean,
    branch: BranchRef,
    at: Option[CommitHash],
    omitAbsent: Boolean = false,
    selection: MitigationSelection = MitigationSelection.Inherent
  )(using Checked[Authority]): IO[Failure, Map[NodeId, List[LECNodeSeries]]]
```

`threshold: Long` stays as the method has it today. It is not changed by this
slice.

**`modules/server/src/main/scala/com/risquanter/register/services/RiskTreeServiceLive.scala`** — the class gains
one dependency, named as `QueryServiceLive` names its own, and six private
members.

```scala
class RiskTreeServiceLive private (
  repo: RiskTreeRepository,
  resolver: CachedResultResolver,
  scopeResolvers: MitigationScopeResolverRegistry,
  invalidationHandler: InvalidationHandler,
  simulationConfig: SimulationConfig,
  tracing: Tracing,
  operationsCounter: Counter[Long]
) extends RiskTreeService {
```

```scala
  val layer: ZLayer[RiskTreeRepository & CachedResultResolver & MitigationScopeResolverRegistry & InvalidationHandler & SimulationConfig & Tracing & Meter, Throwable, RiskTreeService]
```

```scala
  /** The read coordinate for a (branch, pin) pair. */
  private def revisionOf(branch: BranchRef, at: Option[CommitHash]): Revision =
    at.fold[Revision](Revision.Head(branch))(Revision.At(_))

  /** The refusal of a mitigation the tree does not hold. */
  private def mitigationAbsent(id: MitigationId): ValidationError =
    ValidationError(
      ErrorLocation.Field(ErrorSubject.Mitigation(id), FieldName.Id),
      FieldProblem.MitigationNotFound
    )

  /** Refuse a selection naming a mitigation this tree version does not hold,
    * accumulating every such mitigation in identifier order. Naming a
    * mitigation that applies to nothing is a valid request whose answer is "no
    * effect"; naming one that does not exist is a broken request. The check
    * cannot live in the JSON decoder, which has no tree to look an id up in. */
  private def requireKnownMitigations(tree: RiskTree, selection: MitigationSelection): IO[Failure, Unit] =
    selection match
      case MitigationSelection.Selected(entries) =>
        refuseAll(
          (entries.keySet -- tree.mitigations.map(_.id)).toList.sortBy(_.value).map(mitigationAbsent)
        )
      case MitigationSelection.Inherent | MitigationSelection.Residual => ZIO.unit

  /** Per-mitigation resolved scopes for this tree version. A mitigation-free
    * reading applies nothing, so nothing needs resolving and the resolver is
    * not called at all. */
  private def resolvedScopesFor(
    wsId: WorkspaceId,
    treeId: TreeId,
    branch: BranchRef,
    commit: CommitHash,
    tree: RiskTree,
    selection: MitigationSelection
  ): UIO[ResolvedScopes] = selection match
    case MitigationSelection.Inherent => ZIO.succeed(ResolvedScopes(Map.empty))
    case MitigationSelection.Residual | MitigationSelection.Selected(_) =>
      for
        mitResolver <- scopeResolvers.forWorkspace(wsId)
        scopes      <- mitResolver.resolve(ScopeResolutionContext(treeId, branch, commit), tree)
        _           <- ResolvedScopes.logFailures(scopes)
      yield scopes

  /** The mitigations whose resolved scope covers this node or any node below
    * it, in the order `MitigationApplication.scoped` composes them. Computed per
    * requested node, so the cost follows the requested subtrees rather than the
    * whole tree.
    *
    * Membership is decided by scope alone, which makes this list two things it
    * is easy to mistake it for, and neither of them:
    *
    *   - It is not the set the caller selected. A selected mitigation whose
    *     scope covers nothing in this subtree is absent from it.
    *   - It is not the set that changed the figure. A mitigation whose scope
    *     covers the subtree is present even when the reading is identical to
    *     the mitigation-free one — a cap set above an exceedance threshold
    *     moves trials down to the cap, and trials already at or above that
    *     threshold stay above it. Deciding "did this change the figure" would
    *     require computing the mitigation-free reading as well, which the
    *     single-reading exceedance answer deliberately does not do.
    *
    * The list is also the reached test: it is empty exactly when neither the
    * node nor any descendant is inside an applied mitigation's scope. On the
    * curve response such a node carries no second reading. */
  private def withMitigationsFor(
    tree: RiskTree,
    scoped: Map[NodeId, List[Mitigation]],
    nodeId: NodeId
  ): List[MitigationId] =
    tree.index.descendants(nodeId).toList
      .flatMap(scoped.getOrElse(_, Nil))
      .distinct
      .sorted
      .map(_.id)

  /** Key for the one shared tick-domain computation. Both valuations of a node
    * must be evaluated against the same ticks, or the two curves land on
    * different x-axes and cannot be read against each other; keying by
    * (node, mitigated) puts them through a single
    * `LECGenerator.generateCurvePointsMulti` call. */
  private case class SeriesKey(nodeId: NodeId, mitigated: Boolean)

  /** One node's curve from its evaluated points and its own result. */
  private def curveOf(
    node: RiskNode,
    points: Vector[(Long, Probability)],
    result: LossDistribution
  ): LECNodeCurve =
    LECNodeCurve(
      node.id,
      node.name,
      points.map { case (loss, prob) => LECPoint(loss, prob) },
      LECGenerator.calculateQuantiles(result),
      LECGenerator.averageAnnualLoss(result),
      LECGenerator.probabilityOfNoLoss(result)
    )
```

`curveOf` takes a result that is present, where the September text took an
`Option` and substituted figures for an absent one. The current method builds a
curve only for a node that has both a result and a node record, and this keeps
that.

`getLECCurvesMulti`'s body, replacing the current one from the tree lookup
onward. Everything before the lookup — the tracing attributes and the
empty-`nodeIds` refusal — stays as it is, and so does the `omitAbsent` log line:

```scala
        (tree, commit, nodesMap) <- lookupNodesInTree(wsId, treeId, nodeIds, revisionOf(branch, at), omitAbsent)
        presentIds = nodesMap.keySet
        _         <- requireKnownMitigations(tree, selection)
        scopes    <- resolvedScopesFor(wsId, treeId, branch, commit, tree, selection)
        applied    = scopes.appliedScopes
        scoped     = MitigationApplication.scoped(tree, selection, applied)

        inherent  <- resolver.ensureCachedAll(tree, presentIds, seedEntityId, includeProvenance)
        mitigated <- selection match
                       case MitigationSelection.Inherent =>
                         ZIO.succeed(Map.empty[NodeId, LossDistribution])
                       case MitigationSelection.Residual | MitigationSelection.Selected(_) =>
                         resolver.ensureCachedAll(tree, presentIds, seedEntityId, includeProvenance, selection, applied)

        // One tick domain for every curve in the answer, both valuations included.
        points = LECGenerator.generateCurvePointsMulti(
                   inherent.map((id, result) => SeriesKey(id, mitigated = false) -> result) ++
                   mitigated.map((id, result) => SeriesKey(id, mitigated = true) -> result),
                   simulationConfig.curveTickCount,
                   simulationConfig.curveTailCutoff
                 )

        series = nodesMap.map { (id, node) =>
                   val reached = withMitigationsFor(tree, scoped, id)
                   val base = for
                     result <- inherent.get(id)
                     curve  <- points.get(SeriesKey(id, mitigated = false))
                   yield LECNodeSeries(curveOf(node, curve, result), Nil)
                   val extra = for
                     result <- mitigated.get(id) if reached.nonEmpty
                     curve  <- points.get(SeriesKey(id, mitigated = true))
                   yield LECNodeSeries(curveOf(node, curve, result), reached)
                   id -> (base.toList ++ extra.toList)
                 }
        _ <- tracing.setAttribute("curves_generated", series.size.toLong)
      } yield series
```

`probOfExceedance` shares the lookup, the known-mitigation check and the scope
resolution, and diverges after them: it reads one node, generates no curve, and
resolves once rather than twice, because it answers under the caller's selection
alone.

```scala
        (tree, commit, _) <- lookupNodeInTree(wsId, treeId, nodeId, revisionOf(branch, at))
        _        <- requireKnownMitigations(tree, selection)
        scopes   <- resolvedScopesFor(wsId, treeId, branch, commit, tree, selection)
        applied   = scopes.appliedScopes
        scoped    = MitigationApplication.scoped(tree, selection, applied)
        reached   = withMitigationsFor(tree, scoped, nodeId)

        result   <- if reached.isEmpty
                    then resolver.ensureCached(tree, nodeId, seedEntityId, includeProvenance)
                    else resolver.ensureCached(tree, nodeId, seedEntityId, includeProvenance, selection, applied)
      } yield ExceedanceSeries(result.probOfExceedance(threshold), reached)
```

The empty-`reached` branch drops the selection rather than passing one that
reaches nothing. Both branches return the same figure in that case — a selection
scoping no node in this subtree leaves the effective subtree and its content
hash unchanged — so the branch is there to keep the mitigation-free read on the
path it already has, not to correct a result.

**`modules/server/src/main/scala/com/risquanter/register/services/cache/MitigationScopeResolver.scala`** gains one
shared logging helper, moved out of `QueryServiceLive` with its body unchanged,
so both readers of a resolution report drift the same way:

```scala
object ResolvedScopes:
  /** Per-mitigation drift signals (ADR-002): a predicate that no longer binds
    * makes that one mitigation a no-op, never a request failure, so this only
    * logs. */
  def logFailures(resolved: ResolvedScopes): UIO[Unit] =
    ZIO.when(resolved.failures.nonEmpty)(
      ZIO.logWarning(
        s"MitigationScopeResolver: ${resolved.failures.size} mitigation(s) did not " +
        s"resolve against this tree version: " +
        resolved.failures.map((id, errs) => s"${id.value} -> ${errs.map(BindProblem.describe).mkString("[", "; ", "]")}").mkString("; ")
      )
    ).unit
```

`QueryServiceLive.logResolutionFailures` is deleted and its one call site reads
`ResolvedScopes.logFailures(resolved)`.

**`modules/server/src/main/scala/com/risquanter/register/http/controllers/WorkspaceAnalysisController.scala`** — both
handlers take the new tuple, forward the branch and the pin instead of composing
a `Revision`, and keep `wireEither`:

```scala
  val probOfExceedance: ServerEndpoint[Any, Task] = getWorkspaceProbOfExceedanceEndpoint.serverLogic {
    case (maybeUserId, key, treeId, nodeId, threshold, includeProvenance, body, activeBranch, at) =>
      (for
        userId <- userCtx.requireAuthenticated(maybeUserId)
        given Checked[Permission] <- authzService.check(userId, Permission.AnalyzeRun, ResourceRef(ResourceType.RiskTree, treeId.toSafeId))
        ws     <- workspaceStore.resolveTreeWorkspace(key, treeId)
        branch <- ActiveBranch.resolve(ws.id, activeBranch)
        result <- riskTreeService.probOfExceedance(
                    ws.id, treeId, nodeId, threshold, ws.seedEntityId, includeProvenance,
                    branch, at, body.selection)
      yield result).wireEither(TreeScope.InTree(treeId))
  }

  val getLECCurvesMulti: ServerEndpoint[Any, Task] = getWorkspaceLECCurvesMultiEndpoint.serverLogic {
    case (maybeUserId, key, treeId, includeProvenance, body, activeBranch, at, omitAbsent) =>
      (for
        userId <- userCtx.requireAuthenticated(maybeUserId)
        given Checked[Permission] <- authzService.check(userId, Permission.AnalyzeRun, ResourceRef(ResourceType.RiskTree, treeId.toSafeId))
        ws     <- workspaceStore.resolveTreeWorkspace(key, treeId)
        branch <- ActiveBranch.resolve(ws.id, activeBranch)
        curves <- riskTreeService.getLECCurvesMulti(
                    ws.id, treeId, body.nodeIds.toSet, ws.seedEntityId, includeProvenance,
                    branch, at, omitAbsent, body.selection)
      yield LECCurvesResponse(curves)).wireEither(TreeScope.InTree(treeId))
  }
```

**`modules/server/src/main/scala/com/risquanter/register/Application.scala`** — `RiskTreeServiceLive.layer` now also
requires `MitigationScopeResolverRegistry`, which the application already
provides to `QueryServiceLive`; the layer's type widens and no wiring line moves.
Every test that builds the layer provides the registry as well. §7.6.13 names
those files.

**The browser, minimally.** Changing a shared endpoint definition breaks the
Scala.js module, so this slice carries the smallest change that keeps it
compiling and its behaviour identical: `LECChartState.loadCurves` sends the new
body with the empty selection, and takes each node's mitigation-free curve out
of the answer. The variant-aware cache belongs to slice 6.

```scala
  def loadCurves(nodeIds: List[NodeId]): Unit =
    (keySignal.now(), selectedTreeId.now()) match
      case (Some(key), Some(treeId)) =>
        curvesTrigger.emit(Some(() =>
          getWorkspaceLECCurvesMultiEndpoint(
            // omitAbsent = true: a rewound read must drop nodes that don't exist
            // at the pinned commit (surfaced via droppedSelections) rather
            // than fail the whole chart.
            (userIdAccessor(), key, treeId, false,
             LECCurvesMultiRequest.create(nodeIds, MitigationSelection.Inherent)
               .getOrElse(throw new IllegalStateException("selection request rejected its own empty value")),
             branchAccessor(), atAccessor(), true)
          ).map(response => LECChartState.inherentCurves(response.curves)).toOutcomeEventStream
        ))
      case _ => () // No workspace or tree selected — nothing to do
```

```scala
object LECChartState:
  /** Each node's mitigation-free curve — the series whose mitigation list is
    * empty. Every node always has one, so a node missing from the result is a
    * node absent at this revision, which is what `deriveDropped` reports. */
  def inherentCurves(curves: Map[NodeId, List[LECNodeSeries]]): Map[NodeId, LECNodeCurve] =
    curves.flatMap { case (id, series) =>
      series.find(_.withMitigations.isEmpty).map(id -> _.curve)
    }
```

The `getOrElse` above throws on a value that cannot fail for the selection — the
empty selection breaks no bound. It can fail for the node list: the chart caps
user-selected nodes at 13 (F11), which is below `RiskTree.MaxNodes`, so the
throw is unreachable while that cap stands. It is the wrong shape for the
finished code. Slice 6 replaces the whole call with one that carries a real
selection and handles a rejected one. `LECCurvesMultiRequest` exposes no total
constructor deliberately, so this is the one place the tension shows.

#### 7.6.6 M4 slice 2 — the tree write path carries mitigations

**Landed, 0.20.5, all tiers green including BATS.** This is M4's slice 2, not
M2's. M2 slice 2 (§8.13 — the mitigation scope resolver and its per-workspace
registry) is unrelated work that shares a number.

**It lands after slice 8 (§7.6.16), which adopts vql-engine 0.20.0 and its
T-014 depth bound** (user, 2026-11-15). It also carries the bucket paragraph of
the ADR-017 amendment that §7.6.9 specifies, because that paragraph describes this
slice's tree PUT. This slice is the first that stores a
targeting predicate. A 4096-character source can nest deeply enough to overflow
0.19.0's parser stack (§7.6.12 decision 20), and T-014 bounds that depth.

**What this slice changes, in plain terms.** A mitigation can be stored today
and read back, but no request can create one: the tree PUT has no mitigation
field, and `RiskTreeServiceLive.update` carries the previous version's
mitigations forward so that the omission does not delete them. This slice gives
the request both mitigation buckets, deletes the carry-over, and closes the two
reference problems the buckets create.

**Approved by the user on 2026-11-15, with §7.6.12 decision 11 ruled and its
re-affirmation question ruled A.** The signatures below replace the draft that
named the superseded param-stage shape. That draft carried
`MitigationSpecRequest.LeafStage(transform: RiskLeafTransform, overrideAnchorName: Option[String])`,
a name-based anchor, a request-level `requireDistinctMitigations`, and
`buildMitigations` returning `Task`. None of those is built.

**The placement rule.** ADR-001 §2 states it: "A command refined as a whole
checks every kind of rule in one `Validation`, inside its `resolve` function, so
that every refusal is reported together and each is located at its entry." So
every field whose value can be refused is a primitive on the wire, and every
nested coproduct with such a field has a request mirror. The mirror pattern is
`DistributionShapeRequest`: a sealed trait of primitive cases, a gate that
refines at a subject, and an inverse. A field whose decoder refuses nothing
keeps its refined type: `precedence` is `MitigationPrecedence`, whose codec is
`JsonCodec[Int].transform(...)`.

**The anchor and the stamp.** An absolute statement's anchor is the identifier
of a stored leaf (decision 8, re-ruled 2026-11-14). The request carries no base
stamp. The server computes it with `ContentHashIndex.hashOf`, which is in
`server`, so stamping happens in the service once the nodes are built. A kept
absolute statement keeps its stored stamp when its replacement and anchor are
unchanged and its choice is `KeepIfUnchanged`. Otherwise the stamp is the hash
of the anchor leaf as this save builds it. If the save deletes that leaf, the
stored leaf is hashed, and the override applies to nothing (decision 9). The
server never re-stamps an unchanged statement on its own: the browser sends
every mitigation back on every save, so automatic re-stamping would clear every
stale report on the next save.

**Re-affirmation (decision 11, option A, user, 2026-11-15).** `Restamp` is how an
author records that the figures still hold after the leaf changed. The
override keeps its identifier, so a selection naming it keeps working.

**Omission means deletion.** The mitigation collections are required keys, like
the node collections. An update that lists no mitigation deletes every
mitigation the tree had. The carry-over `mitigations = oldTree.mitigations` in
`RiskTreeServiceLive.update` is deleted. The browser sends back every mitigation
it loaded, so a save from the tree builder keeps them. This slice is the first
that lets the API create a mitigation, so without that round trip the next
browser save would delete it.

**`modules/common/src/main/scala/com/risquanter/register/http/requests/MitigationRequests.scala`** — new file:

```scala
/** A submitted mitigation effect, mirroring `MitigationSpec` case for case with
  * primitives in place of refined values. */
@jsonDiscriminator(MitigationSpec.StageField)
sealed trait MitigationSpecRequest:
  def toSpec(subject: ErrorSubject): Validation[ValidationError, RiskTreeRequests.ResolvedSpec]

object MitigationSpecRequest:
  final case class LeafRelative(
    likelihood: RelativeLikelihoodRequest,
    severity:   RelativeSeverityRequest
  ) extends MitigationSpecRequest

  final case class LeafAbsolute(
    replacement: AbsoluteReplacementRequest,
    anchor:      String,            // → NodeId by ValidationUtil.refineId, at FieldName.Anchor
    stamp:       BaseStampChoice
  ) extends MitigationSpecRequest

  final case class ResultStage(
    pipeline: List[ResultTransformSpecRequest]   // → MitigationSpec.ResultStage.create, at FieldName.Spec
  ) extends MitigationSpecRequest

  def fromSpec(spec: MitigationSpec): MitigationSpecRequest

/** Whether a kept absolute statement keeps the stamp it was stored with. */
@jsonDiscriminator(BaseStampChoice.TagField)   // companion: final val TagField = "kind"
enum BaseStampChoice:
  /** Keep the stored stamp when the replacement and the anchor are unchanged;
    * otherwise, and on a new mitigation, stamp the anchor leaf now. */
  case KeepIfUnchanged
  /** Stamp the anchor leaf now: the author re-affirms the statement. */
  case Restamp

@jsonDiscriminator(RiskLeafTransform.OpField)
sealed trait RelativeLikelihoodRequest:
  def toLikelihood(subject: ErrorSubject): Validation[ValidationError, RelativeLikelihood]
object RelativeLikelihoodRequest:
  case object Keep extends RelativeLikelihoodRequest
  final case class Scale(factor: Double) extends RelativeLikelihoodRequest          // → RetentionFactor, at FieldName.Factor
  def fromLikelihood(likelihood: RelativeLikelihood): RelativeLikelihoodRequest

@jsonDiscriminator(RiskLeafTransform.OpField)
sealed trait RelativeSeverityRequest:
  def toSeverity(subject: ErrorSubject): Validation[ValidationError, RelativeSeverity]
object RelativeSeverityRequest:
  case object Keep extends RelativeSeverityRequest
  final case class ScaleSeverity(factor: Double) extends RelativeSeverityRequest    // → RetentionFactor, at FieldName.Factor
  def fromSeverity(severity: RelativeSeverity): RelativeSeverityRequest

@jsonDiscriminator(RiskLeafTransform.ReplacesField)
sealed trait AbsoluteReplacementRequest:
  def toReplacement(subject: ErrorSubject): Validation[ValidationError, AbsoluteReplacement]
object AbsoluteReplacementRequest:
  final case class Likelihood(probability: Double) extends AbsoluteReplacementRequest // → ResidualProbability, at FieldName.Probability
  final case class Severity(shape: DistributionShapeRequest) extends AbsoluteReplacementRequest
  final case class Both(probability: Double, shape: DistributionShapeRequest) extends AbsoluteReplacementRequest
  def fromReplacement(replacement: AbsoluteReplacement): AbsoluteReplacementRequest

@jsonDiscriminator(ResultTransformSpec.OpField)
sealed trait ResultTransformSpecRequest:
  def toStep(subject: ErrorSubject): Validation[ValidationError, ResultTransformSpec]
object ResultTransformSpecRequest:
  final case class ApplyDeductible(deductible: Long) extends ResultTransformSpecRequest
  final case class CapLosses(cap: Long) extends ResultTransformSpecRequest
  final case class ScaleLosses(factor: Double) extends ResultTransformSpecRequest
  final case class FilterBelowThreshold(threshold: Long) extends ResultTransformSpecRequest
  final case class InsurancePolicy(deductible: Long, cap: Long) extends ResultTransformSpecRequest
  def fromStep(step: ResultTransformSpec): ResultTransformSpecRequest

/** Create bucket: a mitigation the request adds. No id; the server mints it. */
final case class MitigationDefinitionRequest(
  name:       String,                 // → SafeName by refineNameField
  target:     String,                 // → TargetingPredicate by TargetingPredicate.create
  spec:       MitigationSpecRequest,
  precedence: MitigationPrecedence
)

/** Identity-preserving bucket: a stored mitigation the request keeps, by id. */
final case class MitigationUpdateRequest(
  id:         String,                 // → MitigationId by ValidationUtil.refineId
  name:       String,
  target:     String,
  spec:       MitigationSpecRequest,
  precedence: MitigationPrecedence
)
object MitigationUpdateRequest:
  /** A stored mitigation as the entry that keeps it unchanged. */
  def fromMitigation(m: Mitigation): MitigationUpdateRequest
```

Each sealed trait and entry type has a derived codec and a declared schema,
both naming its discriminator.

**The two tree requests** gain required collections:

```scala
final case class RiskTreeDefinitionRequest(
  name: String,
  portfolios: Seq[RiskPortfolioDefinitionRequest],
  leaves: Seq[RiskLeafDefinitionRequest],
  newMitigations: Seq[MitigationDefinitionRequest]
)

final case class RiskTreeUpdateRequest(
  name: String,
  portfolios: Seq[RiskPortfolioUpdateRequest],
  leaves: Seq[RiskLeafUpdateRequest],
  newPortfolios: Seq[RiskPortfolioDefinitionRequest],
  newLeaves: Seq[RiskLeafDefinitionRequest],
  mitigations: Seq[MitigationUpdateRequest],
  newMitigations: Seq[MitigationDefinitionRequest]
)

object RiskTreeUpdateRequest:
  def resolve(
    req: RiskTreeUpdateRequest,
    stored: TreeIndex,
    storedMitigations: Seq[Mitigation],
    newId: IdGenerator
  ): Validation[ValidationError, ResolvedUpdate]
```

`RiskTreeDefinitionRequest.resolve(req, newId)` keeps its signature. A create
has no stored leaves, so every absolute statement in it is refused at its
anchor with `AnchorNotInTree`.

**The anchor's own refusals** (user, 2026-11-15). An anchor is refused with two
`FieldProblem` cases of its own, because the stored-node cases' sentences
direct the author to a node bucket:

```scala
// ErrorLocation.scala, FieldProblem
case AnchorNotInTree      // ValidationErrorCode.MISSING_REFERENCE
case AnchorIsPortfolio    // ValidationErrorCode.INVALID_NODE_TYPE

// ValidationMessages.scala
case FieldProblem.AnchorNotInTree   => "this id is not a leaf of the saved tree; an absolute statement names a saved leaf"
case FieldProblem.AnchorIsPortfolio => "this id is a portfolio; an absolute statement names a leaf"
```

`requireStoredAnchors` matches the stored node itself rather than calling
`requireStoredNodeOfKind`.

**`modules/common/src/main/scala/com/risquanter/register/http/requests/RiskTreeRequests.scala`:**

```scala
  /** A submitted mitigation, refined and checked against the stored tree. */
  final case class ResolvedMitigation(
    subject:    ErrorSubject,
    id:         MitigationId,
    name:       SafeName.SafeName,
    target:     MitigationTarget,
    spec:       ResolvedSpec,
    precedence: MitigationPrecedence
  )

  /** A spec that is final, or an absolute statement whose stamp the service
    * computes from the anchor leaf the request builds. */
  enum ResolvedSpec:
    case Complete(spec: MitigationSpec)
    case Unstamped(replacement: AbsoluteReplacement, anchor: NodeId)

  // ResolvedCreate and ResolvedUpdate each gain: mitigations: Seq[ResolvedMitigation]

  def resolveUpdate(
    req: RiskTreeUpdateRequest, stored: TreeIndex, storedMitigations: Seq[Mitigation], newId: IdGenerator
  ): Validation[ValidationError, ResolvedUpdate]

  private[requests] def refineMitigationDefs(
    mitigations: Seq[MitigationDefinitionRequest],
    newId: IdGenerator
  ): Validation[ValidationError, Seq[ResolvedMitigation]]

  private[requests] def refineExistingMitigations(
    mitigations: Seq[MitigationUpdateRequest],
    stored: Seq[Mitigation]
  ): Validation[ValidationError, Seq[ResolvedMitigation]]

  /** Every kept entry names a stored mitigation, and none is named twice. */
  private[requests] def requireStoredMitigations(
    mitigations: Seq[MitigationUpdateRequest],
    stored: Seq[Mitigation]
  ): Validation[ValidationError, Unit]

  /** Every unstamped statement's anchor names a stored leaf. */
  private[requests] def requireStoredAnchors(
    mitigations: Seq[ResolvedMitigation],
    stored: Map[NodeId, RiskNode]
  ): Validation[ValidationError, Unit]

  /** Refuses each key at its second and later listing; every first listing goes to `check`. */
  private[requests] def checkFirstListings[K](listed: Seq[K])(
    check: K => Validation[ValidationError, Unit],
    listedTwice: K => ValidationError
  ): Validation[ValidationError, Unit]

  /** The id names a stored node of `kind`, refused at `location` otherwise. */
  private[requests] def requireStoredNodeOfKind(
    id: NodeId, kind: NodeKind, stored: Map[NodeId, RiskNode], location: ErrorLocation
  ): Validation[ValidationError, Unit]
```

`requireStoredNodes` is rewritten over the last two with its behaviour
unchanged. Mitigation names and identifiers are unique by `RiskTree.fromNodes`,
the aggregate invariant, so the request layer adds no duplicate check of its own.

**`modules/common/src/main/scala/com/risquanter/register/domain/errors/ErrorLocation.scala`:**

```scala
enum ErrorSubject:
  /** A submitted mitigation pointed at by its position, because it has no id
    * yet or because its id is what failed to refine. */
  case MitigationAtIndex(collection: SubmittedMitigations, index: NonNegativeInt)

object ErrorSubject:
  def mitigationAtIndex(collection: SubmittedMitigations, index: Int): ErrorSubject

enum SubmittedMitigations:
  case Mitigations, NewMitigations

enum FieldName:   … case Anchor
enum FieldProblem:
  … case StoredMitigationListedTwice   // DUPLICATE_VALUE
  … case StoredMitigationNotInTree     // MISSING_REFERENCE
```

A kept entry whose id refines is reported as `ErrorSubject.Mitigation(id)`.

**Two signatures gain the subject, so a refusal inside an entry is located at
that entry.** Their codecs pass `ErrorSubject.Request`, which is today's
location:

```scala
// TargetingPredicate.scala
def create(source: String, subject: ErrorSubject): Validation[ValidationError, TargetingPredicate]

// ResultTransformSpec.scala — each case companion states its refinement once,
// and its codec and the request gate both call it
object ApplyDeductible:      def refine(deductible: Long, subject: ErrorSubject): Validation[ValidationError, ApplyDeductible]
object CapLosses:            def refine(cap: Long, subject: ErrorSubject): Validation[ValidationError, CapLosses]
object ScaleLosses:          def refine(factor: Double, subject: ErrorSubject): Validation[ValidationError, ScaleLosses]
object FilterBelowThreshold: def refine(threshold: Long, subject: ErrorSubject): Validation[ValidationError, FilterBelowThreshold]
object InsurancePolicy:
  def refine(deductible: Long, limit: Long, subject: ErrorSubject): Validation[ValidationError, InsurancePolicy]
```

`InsurancePolicy.create` and the `cap` field name are superseded by §10.4.

**`modules/server/src/main/scala/com/risquanter/register/services/RiskTreeServiceLive.scala`:**

```scala
  /** The resolved mitigations as stored ones, each unstamped statement stamped
    * with its anchor leaf as built, or as stored when the request deletes it.
    * `resolve` checked every anchor against the stored leaves, so a miss is a
    * broken invariant and dies. */
  private def stampMitigations(
    resolved: Seq[RiskTreeRequests.ResolvedMitigation],
    built: Seq[RiskNode],
    stored: Map[NodeId, RiskNode]
  ): IO[Failure, Seq[Mitigation]]
```

`create` passes `stampMitigations(resolved.mitigations, nodes, Map.empty)`
instead of `Nil`, and `update` passes
`stampMitigations(resolved.mitigations, nodes, oldTree.index.nodes)` instead of
`oldTree.mitigations`. Both `allocateIds` calls add `req.newMitigations.size`.

**`modules/app/src/main/scala/app/state/TreeBuilderState.scala`** keeps the
loaded tree's mitigations. `toUpdateRequest` sends them as
`loaded.map(MitigationUpdateRequest.fromMitigation)` with `newMitigations = Nil`,
and `toRequest` sends `newMitigations = Nil`.

**Decision 9's arm, which slice 3 did not change.** The re-ruling of 2026-11-14
assigned the last arm of `MitigationStaleness.isStale` to slice 3, and slice 3
landed without it. It lands here, with the plan's before and after in §7.6.2,
and `MitigationStalenessSpec`'s "anchor leaf deleted" case asserts "not
reported".

**`modules/common/src/main/scala/com/risquanter/register/domain/data/RiskTree.scala`**
is unchanged. `validateMitigations` gains no anchor cross-check, so a tree
carrying an anchor to a deleted leaf stays decodable.

**Hand-written bodies.** `tests/bats/helpers/setup.bash`,
`examples/demo-simple-curl.sh`, `examples/demo-enterprise-curl.sh`,
`examples/demo-enterprise-tree.json`, `examples/stage-compare-slots.sh`,
`examples/stage-history-slider-curl.sh` and `docs/user/API-TUTORIAL.md` gain
the new keys. The tutorial gains the mitigation buckets.

**Tests.**
- `MitigationRequestsSpec`: each gate and each refusal at its entry, the
  inverse of each gate, and `fromMitigation` followed by `resolve` keeping the
  stamp.
- `RiskTreeDefinitionRequestsSpec`: a kept entry naming no stored mitigation, an
  entry listed twice, an anchor naming no stored leaf or naming a portfolio,
  and a create refusing an absolute statement.
- `RiskTreeServiceLiveSpec`: a new absolute statement is stamped, an unchanged
  one keeps its stamp, `Restamp` re-stamps, a deleted anchor leaf stamps from
  the stored leaf, and an update omitting a mitigation deletes it.
- `TreeBuilderStateSpec`: the update request carries the loaded mitigations.
- `MitigationStalenessSpec`: a deleted anchor is not reported.

#### 7.6.7 M4 slice 3 — the tree read carries resolved scopes

**What this slice changes, in plain terms.** The selection interface has to draw
a mitigation's row under every node it currently scopes, and has to say which
mitigations no longer match anything, before the user ticks anything. The
mitigation definitions already cross the wire inside the tree. What is missing
is the resolution of each predicate against this tree version, and the ids of
overrides whose stored stamp no longer matches the leaf they were authored
against.

**What the 2026-11-13 re-elevation changed in this slice.** The September text
mapped a server enum `ScopeResolutionFailure` onto a wire type
`ScopeFailureView(code: String, detail: String)`. That enum no longer exists. A
predicate that does not bind is now reported as `BindProblem` values:
`ScopeOutcome.Failed(errors: NonEmptyChunk[BindProblem])`. `BindProblem` is
already a wire type in `common`, with a derived codec and schema, and it already
crosses to the client inside a refused query. So `ScopeFailureView` is not
written. A string code for a closed set is also the shape ADR-038 names "String
Standing In for a Closed Set". The "internal-error" code has no successor: a
stored predicate that fails to re-parse or to evaluate is a defect and throws,
so it never reaches an outcome.

**One mitigation's resolution crosses as `ScopeOutcome` itself.** A predicate's
resolution has two alternatives: it bound and gives a node set, or it did not
bind and gives the problems. §8.13 ruled `ScopeOutcome` "a coproduct" of exactly
those two cases, and §7.6.2 Decision 12 names "each mitigation's `ScopeOutcome`"
as what the tree read carries. ADR-038 §2 states the same shape for any outcome
with alternatives: "Each case carries its own payload, so a match is
exhaustive". The September text instead declared three fields side by side, a
scope and a failure list on every mitigation. That form can hold a non-empty
scope beside failures, a state the server never produces, and it tells a bound
predicate matching nothing from a failed one only by whether a list is empty.
The enum exists today in
`modules/server/src/main/scala/com/risquanter/register/services/cache/MitigationScopeResolver.scala`
with no codec, so it does not cross the wire yet. A second enum with the same
two cases would be the same set under another name, so `ScopeOutcome` moves to
`common` and gains a derived codec, and no view enum is written. On the wire one
entry reads, with the `BindProblem` fields abbreviated:

```json
{ "mitigationId": "m1", "outcome": { "kind": "Resolved", "scope": ["01HQ8ZK3", "01HQ8ZK7"] } }
{ "mitigationId": "m1", "outcome": { "kind": "Resolved", "scope": [] } }
{ "mitigationId": "m1", "outcome": { "kind": "Failed",   "errors": [ { "kind": "UnreadableLiteral", "text": "Servers", "sort": … } ] } }
```

**New file — `modules/common/src/main/scala/com/risquanter/register/domain/data/ScopeOutcome.scala`.**
The enum moves here from
`modules/server/src/main/scala/com/risquanter/register/services/cache/MitigationScopeResolver.scala`
with its three members unchanged. What is added is the tag key, the codec and
the schema.

```scala
package com.risquanter.register.domain.data

import zio.NonEmptyChunk
import zio.json.{DeriveJsonCodec, JsonCodec, JsonDecoder, JsonEncoder, jsonDiscriminator}
import sttp.tapir.{Schema, Validator}
import sttp.tapir.generic.Configuration

import com.risquanter.register.domain.data.iron.NodeId
import com.risquanter.register.http.codecs.IronTapirCodecs.given
import com.risquanter.register.http.errors.BindProblem

/** One mitigation's resolution against one tree version. `Failed` carries why
  * the predicate does not bind against that version, such as a quoted node
  * that was renamed or deleted. It still contributes an empty applied scope: a
  * predicate that does not bind makes that one mitigation a no-op and never
  * fails a request.
  */
@jsonDiscriminator(ScopeOutcome.TagField)
enum ScopeOutcome:
  case Resolved(scope: Set[NodeId])
  case Failed(errors: NonEmptyChunk[BindProblem])

  def toEither: Either[NonEmptyChunk[BindProblem], Set[NodeId]] = this match
    case Resolved(scope) => Right(scope)
    case Failed(errs)    => Left(errs)

  def scopeOrEmpty: Set[NodeId] = this match
    case Resolved(scope) => scope
    case Failed(_)       => Set.empty

  def failures: Option[NonEmptyChunk[BindProblem]] = this match
    case Resolved(_)  => None
    case Failed(errs) => Some(errs)

object ScopeOutcome:
  /** The key naming which case a payload states, read by the decoder and
    * published in the schema. */
  final val TagField = "kind"

  /** A failure's problems cross as a non-empty array, so a failure that names
    * no problem cannot be decoded. */
  private given nonEmptyChunkEncoder[A: JsonEncoder]: JsonEncoder[NonEmptyChunk[A]] =
    IronTapirCodecs.nonEmptyEncoder[NonEmptyChunk[A], A](_.toList)
  private given nonEmptyChunkDecoder[A: JsonDecoder]: JsonDecoder[NonEmptyChunk[A]] =
    IronTapirCodecs.nonEmptyDecoder[NonEmptyChunk[A], A](NonEmptyChunk.fromIterableOption)
  private given nonEmptyChunkSchema[A: Schema]: Schema[NonEmptyChunk[A]] =
    IronTapirCodecs.nonEmptySchema[NonEmptyChunk[A], A](_.toList, NonEmptyChunk.fromIterableOption)

  given codec: JsonCodec[ScopeOutcome] = DeriveJsonCodec.gen[ScopeOutcome]

  given schema: Schema[ScopeOutcome] =
    given Configuration = Configuration.default.withDiscriminator(TagField)
    Schema.derived[ScopeOutcome]
```

**One rule for a non-empty collection on the wire (§7.6.12 decision 17).** `QueryProblem` in
`modules/common/src/main/scala/com/risquanter/register/http/errors/QueryProblem.scala`
already stated the rule for `NonEmptyList`: the collection crosses as a JSON
array, the decoder refuses an empty one, and the schema publishes a minimum size
of 1. `ScopeOutcome` needs the same rule for `NonEmptyChunk`. The two types
differ, so no single given covers both. The rule is written once, as three plain
functions in
`modules/common/src/main/scala/com/risquanter/register/http/codecs/IronTapirCodecs.scala`,
and each companion declares its own private givens from them. Plain functions
rather than givens keep the instances out of every file that imports
`IronTapirCodecs.given`.

```scala
  /** The refusal of an empty array where at least one element is required. */
  private val NonEmptyRefusal: String = "expected at least one element"

  def nonEmptyEncoder[N, A: JsonEncoder](toList: N => List[A]): JsonEncoder[N] =
    JsonEncoder[List[A]].contramap(toList)

  def nonEmptyDecoder[N, A: JsonDecoder](fromList: List[A] => Option[N]): JsonDecoder[N] =
    JsonDecoder[List[A]].mapOrFail(list => fromList(list).toRight(NonEmptyRefusal))

  def nonEmptySchema[N, A: Schema](toList: N => List[A], fromList: List[A] => Option[N]): Schema[N] =
    Schema.schemaForIterable[A, List]
      .validate(Validator.minSize[A, List](1))
      .map(fromList)(toList)
```

`QueryProblem`'s three givens become calls to the same functions with
`NonEmptyList[A]`, `_.toList` and `NonEmptyList.fromIterableOption`. The wire
form and the refusal text are unchanged. `sbt commonJVM/compile` and
`sbt commonJS/compile` pass with the helper in place.

`MitigationScopeResolver.scala`, `MitigationScopeResolverLive.scala` and
`MitigationScopeResolverSpec.scala` import the enum from
`com.risquanter.register.domain.data`.

**New file — `modules/common/src/main/scala/com/risquanter/register/http/responses/TreeStructureResponse.scala`.**

```scala
package com.risquanter.register.http.responses

import zio.json.{DeriveJsonCodec, JsonCodec}
import sttp.tapir.Schema

import com.risquanter.register.domain.data.{RiskTree, ScopeOutcome}
import com.risquanter.register.domain.data.iron.MitigationId
import com.risquanter.register.http.codecs.IronTapirCodecs.given

/** One mitigation beside its resolution against the tree version this read
  * returned. `Resolved` with an empty scope is a predicate that bound correctly
  * and matched nothing — a different situation from `Failed`, and the interface
  * says so differently.
  */
final case class MitigationScopeEntry(mitigationId: MitigationId, outcome: ScopeOutcome)

object MitigationScopeEntry:
  given codec: JsonCodec[MitigationScopeEntry] = DeriveJsonCodec.gen[MitigationScopeEntry]
  given schema: Schema[MitigationScopeEntry]   = Schema.derived[MitigationScopeEntry]

/** The structure read: the tree, each mitigation's resolved scope for this
  * version, and the overrides whose stored base stamp no longer matches the
  * leaf they were authored against.
  *
  * The scopes travel beside the tree rather than inside it. `RiskTree` is the
  * persisted content type — what a PUT carries and what the store holds — so a
  * server-computed, per-version resolution placed inside it would persist
  * derived mitigation state and would claim a version-independence it does not
  * have.
  */
final case class TreeStructureResponse(
  tree: RiskTree,
  mitigationScopes: List[MitigationScopeEntry],
  staleMitigationIds: Set[MitigationId]
)

object TreeStructureResponse:
  given codec: JsonCodec[TreeStructureResponse] = DeriveJsonCodec.gen[TreeStructureResponse]
  given schema: Schema[TreeStructureResponse]   = Schema.derived[TreeStructureResponse]
```

Family search for the two new types. `TreeStructureResponse` joins the response
wire types, in
`modules/common/src/main/scala/com/risquanter/register/http/responses/`, whose
existing member `LECCurvesResponse` is a `final case class` with a derived codec
and a derived schema in its companion. `MitigationScopeEntry` joins the list
entries that pair an identifier with that item's outcome, whose existing member
is `NodeChangeEntry(nodeId: NodeId, status: NodeChangeStatus)` in
`ChangedNodesResponse.scala`, so it follows that member's `<Subject>Entry`
naming. No existing type holds a tree beside its resolved scopes, and none holds
one mitigation's resolved scope.

**What a `BindProblem` in this answer discloses.** ADR-035 §5 permits a refusal
to carry words and literals of query-language text in typed fields, and gives as
one ground that "the answer returns only to the caller who sent the text". Here
the text is a stored predicate, and the reader may be a different holder of the
workspace key than its author. The inference that this is still sound is this
plan's and not the record's: the same answer already carries every mitigation's
predicate source in full, inside `tree.mitigations`, so a `BindProblem` names
nothing the answer does not already contain. Slice 5 writes that sentence into
ADR-035 §5.

**`modules/server/src/main/scala/com/risquanter/register/services/cache/MitigationScopeResolver.scala`** gains the
wire projection on `ResolvedScopes`. The source owns it and it returns a typed
value (ADR-038 §5); the server module already depends on the shared one:

```scala
final case class ResolvedScopes(outcomes: Map[MitigationId, ScopeOutcome]):
  ...
  /** Wire form: one view per mitigation, in identifier order. Use only at the
    * wire boundary. */
  def toWire: List[MitigationScopeEntry] =
    outcomes.toList.sortBy((id, _) => id.value).map(MitigationScopeEntry(_, _))
```

**`RiskTreeService`** gains one method rather than widening `getById`:

```scala
  /** The tree at this read coordinate, together with each mitigation's resolved
    * scope for that version and the ids of overrides whose base stamp is stale.
    * Fails with `RiskTreeRepository.treeAbsent` when the revision lacks the
    * tree.
    *
    * Separate from `getById` because resolving scopes builds a knowledge base
    * and evaluates every predicate. `getById` is on the update path's pre-read
    * and on the cascade paths, none of which consume a resolution, and none of
    * which should pay for one.
    */
  def getStructure(wsId: WorkspaceId, id: TreeId, branch: BranchRef, at: Option[CommitHash])(
    using Checked[Authority]
  ): IO[Failure, (RiskTree, ResolvedScopes, Set[MitigationId])]
```

The September signature returned an `Option` of the triple and left the
controller to turn `None` into a failure. The structure handler already fails an
absent tree with `RiskTreeRepository.treeAbsent`, and `RiskTreeServiceLive` has
`getTreeOrFail` for exactly that, so the method fails instead of answering
`None`.

**`RiskTreeServiceLive`** — the implementation, and one new case of the private
`Operation` enum the metrics counter labels. Family: `Operation`, in
`RiskTreeServiceLive`'s companion, whose existing member is
`case GetById extends Operation("getById")`. The label is a contract with the
metrics dashboards, declared and not derived (ADR-037 §2), and is chosen here.

```scala
    case GetStructure      extends Operation("getStructure")
```

```scala
  override def getStructure(wsId: WorkspaceId, id: TreeId, branch: BranchRef, at: Option[CommitHash])(
    using Checked[Authority]
  ): IO[Failure, (RiskTree, ResolvedScopes, Set[MitigationId])] =
    (for
      (tree, commit) <- getTreeOrFail(wsId, id, revisionOf(branch, at))
      mitResolver    <- scopeResolvers.forWorkspace(wsId)
      scopes         <- mitResolver.resolve(ScopeResolutionContext(id, branch, commit), tree)
      _              <- ResolvedScopes.logFailures(scopes)
    yield (tree, scopes, MitigationStaleness.staleOverrides(tree))).tapBoth(
      error => recordOperation(Operation.GetStructure, success = false, Some(extractErrorContext(error))),
      _ => recordOperation(Operation.GetStructure, success = true, None)
    )
```

**`modules/common/src/main/scala/com/risquanter/register/http/endpoints/WorkspaceTreeEndpoints.scala`** — the
structure endpoint's output becomes `.out(jsonBody[TreeStructureResponse])`. No
input changes.

**`modules/server/src/main/scala/com/risquanter/register/http/controllers/WorkspaceTreeController.scala`** — the
handler builds the wire type from the domain values:

```scala
  val getTreeStructure: ServerEndpoint[Any, Task] = getWorkspaceTreeStructureEndpoint.serverLogic {
    case (maybeUserId, key, treeId, activeBranch, at) =>
      (for
        userId <- userCtx.requireAuthenticated(maybeUserId)
        given Checked[Permission] <- authzService.check(userId, Permission.ViewTree, ResourceRef(ResourceType.RiskTree, treeId.toSafeId))
        ws     <- workspaceStore.resolveTreeWorkspace(key, treeId)
        branch <- ActiveBranch.resolve(ws.id, activeBranch)
        loaded <- riskTreeService.getStructure(ws.id, treeId, branch, at)
        (tree, scopes, stale) = loaded
      yield TreeStructureResponse(tree, scopes.toWire, stale)).wireEither(TreeScope.InTree(treeId))
  }
```

**The browser, minimally.** `TreeViewState.emitStructureFetch` now receives the
response object. The minimal adaptation takes the tree out of it before the
stream is built, so every existing consumer of `selectedTree` is untouched:

```scala
          getWorkspaceTreeStructureEndpoint((userIdAccessor(), key, id, branchAccessor(), atAccessor()))
            .map(_.tree).toOutcomeEventStream
```

The scopes and the stale ids are carried and unused until slice 6, which is where
a consumer for them exists.

**Readers outside the browser.** Every other reader of this route took the
answer as a bare tree, so each reads it under `tree` now:

- `modules/server-it/src/test/scala/com/risquanter/register/http/HttpApiIntegrationSpec.scala`
  and `modules/server-it/src/test/scala/com/risquanter/register/http/SeedReproducibilityItSpec.scala`
  decode `TreeStructureResponse` and take `.tree`.
- `examples/demo-enterprise-curl.sh`, `examples/demo-enterprise-httpie.sh`,
  `examples/stage-history-slider-curl.sh` and `examples/stage-history-slider-httpie.sh`
  read `.tree.nodes[]`.
- `examples/stage-compare-slots.sh` and `tests/perf/measure-simulation.sh` take
  `.tree` from the answer before reading `.rootId` and `.nodes`.

#### 7.6.8 M4 slice 4 — change notification sees mitigation edits

**What this slice changes, in plain terms.** When a tree is saved, the server
tells subscribers which nodes' figures changed. It computes that from the node
collection alone, so editing a mitigation — which changes every scoped node's
mitigated figures — reports nothing at all. This slice makes the diff see the
mitigation collection.

**`MitigationScopeResolver.scala`** exposes resolution as a pure function, which
is what the write path can actually call:

```scala
object MitigationScopeResolver:
  /** Resolve every mitigation's predicate against `tree` without consulting or
    * writing the memo. The write path has neither a workspace-scoped resolver
    * instance nor the commit hash a memo entry is keyed by, and resolution is
    * cheap to repeat: one knowledge-base build plus one quantifier-free
    * evaluation per mitigation. */
  def resolveUncached(tree: RiskTree): ResolvedScopes
```

`computeAll`, `resolveOne`, `satisfyingIds`, `bindProblem` and `defect` move
from `MitigationScopeResolverLive` into this object unchanged — none of them
reads instance state — and the live resolver's miss
branch calls `MitigationScopeResolver.resolveUncached(tree)`. This is how
Decision 1's "scope-resolver dependency on the write path" is discharged:
`InvalidationHandler` gains no constructor parameter and no layer requirement,
because `handleMutation` is given two trees and a branch and has neither a
workspace nor a commit to key a memo with.

**`InvalidationHandler.scala`** — the diff:

```scala
  /** Nodes whose mitigated figures changed because the mitigation collection
    * changed.
    *
    * A mitigation is compared on what it does — its target, its spec and its
    * precedence — so renaming one contributes nothing, which is correct: a name
    * changes no figure. A mitigation whose effect changed affects every node in
    * either version's scope. A mitigation whose effect is unchanged but whose
    * scope moved — a node was added, removed or moved into or out of what its
    * predicate matches — affects exactly the nodes the two scopes disagree on.
    *
    * Resolving both versions costs two knowledge-base builds per mutation,
    * which is the same order as the tree-diff this method already performs and
    * orders of magnitude below a simulation.
    */
  private def mitigationAffectedNodes(oldTree: RiskTree, newTree: RiskTree): Set[NodeId] = {
    val oldScopes = MitigationScopeResolver.resolveUncached(oldTree).appliedScopes
    val newScopes = MitigationScopeResolver.resolveUncached(newTree).appliedScopes
    val oldById   = oldTree.mitigations.map(m => m.id -> m).toMap
    val newById   = newTree.mitigations.map(m => m.id -> m).toMap

    (oldById.keySet ++ newById.keySet).flatMap { id =>
      val before = oldScopes.getOrElse(id, Set.empty)
      val after  = newScopes.getOrElse(id, Set.empty)
      val effectChanged = oldById.get(id).map(mitigationEffect) != newById.get(id).map(mitigationEffect)
      if effectChanged then before ++ after
      else (before ++ after) -- (before intersect after)
    }.filter(newTree.index.nodes.contains)
  }

  /** What a mitigation does, as a comparison key: its target, its spec and
    * its precedence. Every field these hold is a value or an immutable
    * sequence, so the derived `==` is content equality, as it is for a node.
    * The name is deliberately not part of the key. */
  private def mitigationEffect(m: Mitigation): (MitigationTarget, MitigationSpec, MitigationPrecedence) =
    (m.target, m.spec, m.precedence)
```

The September text encoded the key as a JSON string, on the ground that a
transform can carry arrays, which compare by reference. No mitigation type holds
an array now: `Mitigation.scala` and `RiskLeafTransform.scala` contain no
`Array[`. `computeAffectedNodes` compares nodes by `==` for the same reason, so
the mitigation key does too.

`computeAffectedNodes` returns `(affectedFromAdded ++ affectedFromRemoved ++ affectedFromChanged ++ mitigationAffectedNodes(oldTree, newTree), removed)`,
and every affected node still expands to its ancestor path in the existing
caller. The browser has no consumer for these messages, so this publish reaches
zero subscribers by design; building the consumer is M5 (§7.7), not an omission
here.

**The scope memo becomes capacity 2.** §8.4-5's amendment lands in this slice
because the read path it serves is slice 1's: a reader alternating between the
branch head and a pinned revision currently misses on every call and gains
nothing from the memo.

```scala
/** Memoizes resolved scopes per tree version. Each (tree, branch) slot holds at
  * most two revisions, most recently used first, so a pinned historic read
  * takes the second position and the head entry survives. The bound is a
  * property of the structure, not an eviction policy.
  *
  * The memo read and write are not atomic. Each write rebuilds the slot from
  * its content at the moment of writing, so a hit never drops an entry another
  * fiber stored in between, and the exact-revision hit guard never serves a
  * mismatched scope.
  */
final case class MitigationScopeResolverLive(
  memo: Ref[Map[(TreeId, BranchRef), Vector[(CommitHash, ResolvedScopes)]]]
) extends MitigationScopeResolver:

  override def resolve(context: ScopeResolutionContext, tree: RiskTree): UIO[ResolvedScopes] =
    val slot = (context.treeId, context.branch)
    memo.get.map(_.getOrElse(slot, Vector.empty)).flatMap { entries =>
      entries.find(_._1 == context.revision) match
        case Some(hit) =>
          memo.update { m =>
            val current = m.getOrElse(slot, Vector.empty).filterNot(_._1 == context.revision)
            m.updated(slot, (hit +: current).take(MitigationScopeResolverLive.SlotCapacity))
          }.as(hit._2)
        case None =>
          val resolved = MitigationScopeResolver.resolveUncached(tree)
          memo.update { m =>
            val current = m.getOrElse(slot, Vector.empty).filterNot(_._1 == context.revision)
            m.updated(slot, ((context.revision, resolved) +: current).take(MitigationScopeResolverLive.SlotCapacity))
          }.as(resolved)
    }

object MitigationScopeResolverLive:
  /** Revisions one (tree, branch) slot holds: the branch head and one pinned
    * revision. */
  val SlotCapacity: PositiveInt = IronConstants.Two
```

`MitigationScopeResolverRegistry.forWorkspace` constructs the widened `Ref` type:

```scala
          memo <- Ref.make(Map.empty[(TreeId, BranchRef), Vector[(CommitHash, ResolvedScopes)]])
```

#### 7.6.9 M4 slice 5 — the two decision records

Decision 2 ruled that the client-facing mitigation contract is split by surface.
Both documents land with the code they describe, not after it.

**Written on 2026-11-15:** ADR-040, the ADR-035 §5 sentence, the ADR-015 resolver
signatures, ADR-017's completed route table, and the three routing entries. ADR-038
§3 gained its paragraph on ADR-040, because the routing rule writes an interaction
into both records. The bucket paragraph of the ADR-017 amendment describes slice
2's tree PUT, so by this section's own rule it lands with slice 2 (§7.6.6).

**`docs/dev/decision-records/ADR-017-tree-api-design.md` — amendment.** The
"Four Buckets" decision describes a tree PUT that this plan changes, so leaving
it as it stands would make it wrong. The amendment records that the update
request carries two further buckets, `mitigations` and `newMitigations`; that
the create request carries `newMitigations` only, because Decision 1 of that
same ADR keeps id-bearing buckets out of create requests; that omission of the
mitigation collection deletes it, exactly as for nodes; and that an override
anchor is the identifier of a leaf that already exists (Decision 8). The
amendment also records that a tree PUT whose mitigation carries an override
anchor naming an absent node is accepted, and that the resulting mitigation
applies to no node and is not reported (Decision 9).

**The same amendment completes that ADR's HTTP surface table.** The table no
longer lists a cache-invalidation route: it now states that no such endpoint
exists. It still lists the six tree CRUD routes only, and omits every other
workspace-scoped endpoint — `changed-nodes`, `history`, `revert`,
`nodes/{nodeId}/prob-of-exceedance`, `nodes/lec-multi`, `query`, the five
`scenarios` routes, `rotate`, and workspace delete. Completing the table is part
of this amendment, not a separate change: the mitigation buckets are being added
to a table that does not currently describe the surface it claims to.

**`docs/dev/decision-records/ADR-035-error-leakage-prevention.md` — one sentence
added to §5.** §5 governs what of the caller's query text a refusal may carry,
and names two carriers, `QueryProblem` and
`FieldProblem.TargetingPredicateUnparseable`. The structure read is not a
refusal: it succeeds and reports on stored predicates, so §5 does not govern it
and nothing in §5 forbids it. The sentence states the scope: the structure
read's `ScopeOutcome.Failed` carries `BindProblem` values with the same typed
fields, the answer carrying them already holds each predicate's source in
`tree.mitigations`, and the panel writes them through Laminar's typed DOM calls.
Of §5's three grounds, "The answer returns only to the caller who sent the text"
does not hold as worded, because the reader may not be the author, and the
source already crossing in the same answer is what replaces it.

**What the new record owes the routing document.** The `adr-constraints` skill
requires a new record to be placed in all three of its layers in the same plan.
ADR-040 gets a Layer 2 row; an entry under the Layer 1 activity "Adding or
changing an endpoint, a DTO, or anything else on the wire"; and a Layer 3 row for
ADR-040 × ADR-038, because the curve answer's enclosing object is ruled by
ADR-038 §3 and described by ADR-040. The skill's Layer 2 check is then run and
prints nothing.

**`docs/dev/decision-records/ADR-040-analysis-read-contract.md` — new, following the
ADR-00X template.** It covers the analysis read contract as a whole rather than
its mitigation-shaped part: the required branch header, the optional `at` pin
and what it means, why both analysis endpoints take a JSON body, the selection's
two-list form and its conversion, the rule that a named-but-absent mitigation
fails the request while a mitigation that applies to nothing does not, the
two response shapes and the one reading of `withMitigations` they share — the
curve endpoint answers a list of readings per node so that both valuations land
on one tick domain, the exceedance endpoint answers one reading because a single
probability has no axis to share — the payload bounds,
and the reason there is no staleness or revision field — stored versions are
immutable, so a request is answered at the version it names and there is nothing
for a client's view to diverge from.

**Scope of the ADR amendments — RULED 2026-09-15 (user).** Slice 5 amends the
records marked "Amended, slice 5" in §7.6.10, which are now ADR-015, ADR-017 and
ADR-035, and it creates ADR-040.
ADR-003, ADR-009 and ADR-034 were amended ahead of this slice by
`DONE-PLAN-FBF-VALUATION-TRANSPLANT.md`, because the type change made parts of them
uncompilable and the sweep landed with it. ADR-033 was renamed to the new
constructor in that sweep and has since gained `LossDistribution.decorate` as
its second conversion site, so it too needs nothing from slice 5.

Two statements the ruling also asked for, both already wrong before this plan
touched them and both now corrected in that sweep:

- ADR-003's Implementation table claimed optional provenance capture was
  implemented via an `includeProvenance` flag. The flag sets a tracing attribute
  and nothing else, and no production caller passes `true`. The row now says so.
- ADR-003's Decision 4 and ADR-009 §5 both published
  `group.children.collect { case r: RiskResult => r.nodeId -> r.provenances }`
  as the provenance derivation. That pattern existed nowhere in `src/main` and
  no longer compiles; both records now describe `LossDistribution.leafProvenances`.

These two were the follow-up step ADR housekeeping task T4 left open, and both
are now closed. T4 itself closed earlier: ADR-003 was rewritten on 2026-09-25 to
state the boundary-assigned seed-identity decision and to fold its
per-node-provenance section into Decision 4, leaving both statements above
untouched; the valuation sweep then corrected them in the sections that rewrite
produced — Decision 4 and the Implementation table row "Optional provenance
capture". Slice 5 therefore has no ADR-003 or ADR-009 work left.

Editing a paragraph while leaving an adjacent falsehood in it is the drift the
docs-as-current-state rule exists to stop, so both were fixed together. Everything
else the 2026-09-15 ADR review found is housekeeping and is tracked in
[`docs/dev/ADR-HOUSEKEEPING.md`](../ADR-HOUSEKEEPING.md), not in this plan.

#### 7.6.10 ADR alignment

| ADR | Bearing | Status |
|---|---|---|
| ADR-001 (validate once, at the boundary) | The request body's selection decodes into the domain type `MitigationSelection` through its smart constructor `create`, which carries both bounds (§1). `Selected` and `NodesOnly` have private constructors, so no selection exists that breaks a bound (§5). The controllers pass the decoded value on and convert nothing (§2). The one check deliberately outside the decoder — whether a named mitigation exists — is a lookup against a loaded tree, not a field format rule, and the plan says so where it is placed | Compliant |
| ADR-001 §2 (Iron types in JSON bodies need an explicit Tapir schema) | `IronTapirCodecs` already declares `Schema[MitigationId]` and `Schema[Probability]`, and the new wire types use them | Compliant |
| ADR-002 (drift signals, not failures) | A predicate that no longer binds makes one mitigation a no-op and is logged; it never fails a read | Compliant |
| ADR-003 (provenance and reproducibility) | A leaf's record sits on its own `LossDistribution` in `provenance`, and a subtree's records are read by resolving each leaf under its own identifier — no walk descends through a returned value. ADR-003's Implementation table claimed optional provenance capture was implemented via `includeProvenance`, which sets a tracing attribute only | Amended by `DONE-PLAN-FBF-VALUATION-TRANSPLANT.md` |
| ADR-004a (storage mapping) | Unchanged: mitigations are already stored as `mitigations/{id}` blobs and this plan adds no storage shape | Compliant |
| ADR-009 (associativity of the aggregate) | Result-stage transforms still apply to a finished node value, never inside the summation — compliant and unchanged. §2 enumerated two subtypes of a sealed hierarchy that no longer exists, and §5 published a `children.collect { case r: RiskResult => … }` pattern that no longer compiles; both now describe the one concrete value and the `private[cache]` family beneath it | Amended by `DONE-PLAN-FBF-VALUATION-TRANSPLANT.md` |

| ADR-010 (typed errors, accumulated) | Every new and changed service method fails with `IO[Failure, A]`. Every refusal is a `ValidationError` of a location and a `FieldProblem` case, raised as `Failure.rejected(TrustZone.Client, …)`, and independent checks accumulate through `Validation.validateWith` | Compliant |
| ADR-014 (render-time curve computation) | Both valuations of every requested node go through one `generateCurvePointsMulti` call, so the shared tick domain covers them together | Compliant |
| ADR-015 (query APIs compose on `ensureCached`) | The mitigated reading is a second `ensureCached`/`ensureCachedAll` call with a selection, not a new resolution path — compliant. The ADR still writes the resolver trait out verbatim in a form two generations old; the return type is already as narrow as decision 2 asked, because `LossDistribution` ceased to be a base class | Amended, slice 5 |

| ADR-017 (tree API design) | The tree PUT gains two buckets; the ADR is amended rather than contradicted. The route table was completed in slice 5, and the bucket paragraph lands with slice 2 | Route table amended, slice 5; buckets with slice 2 |
| ADR-040 (analysis read contract) | Written in slice 5 to state slice 1's read contract; its interaction with ADR-038 §3 is written into both records | New, slice 5 |
| ADR-018 (nominal id wrappers) | `MitigationId` stays distinct from `NodeId` and `TreeId` throughout the new types | Compliant |
| ADR-019 (frontend ownership rules) | Slice 1's browser change touches one state class and adds one pure function beside it; no component gains state | Compliant |
| ADR-024 (application as a pure enforcement point) | Both analysis handlers keep their `AnalyzeRun` check and the structure handler keeps `ViewTree`; the method change on one endpoint moves no check | Compliant |
| ADR-030 (authorization proof in the signature) | `probOfExceedance`, `getLECCurvesMulti` and the new `getStructure` each declare `(using Checked[Authority])`, and each controller binds `given Checked[Permission]` from `authzService.check` before the call | Compliant |
| ADR-032 (two equality relations) | The mitigation diff compares encoded content, not values, for the same array-equality reason the node diff already does | Compliant |
| ADR-033 (narrowest sound catch) | `LossDistribution.decorate` catches `ArithmeticException` from the layer's own arithmetic and converts it to a `ValidationError`; `PortfolioLosses.create` does the same for the combine. Both catches name the exception the code they wrap is documented to raise, and ADR-033's Implementation table lists both sites | Amended |
| ADR-034 (mitigation valuation model) | Two valuations, never one merged value; the mitigated aggregate folds mitigated children; nothing mitigated is persisted. Its Decision 4 now writes out the shipped five-field `LossDistribution`, and its §6 carries the rule that no mitigation may eliminate a risk | Amended by `DONE-PLAN-FBF-VALUATION-TRANSPLANT.md` and `DONE-PLAN-LOGNORMAL-BOUND-POSITIVITY.md` |
| ADR-035 (error leakage prevention) | No refusal carries a sentence: each is a location and a `FieldProblem` case, rendered where it is shown. The structure read carries a non-binding predicate's `BindProblem` values, whose typed fields are the ones §5 permits. §5 governs refusals and the structure read is not one, so §5 gains a sentence stating that scope | Amended, slice 5 |
| ADR-036 (confidential internal identifiers) | `WorkspaceId` and `BranchRef` stay on internal service signatures and never cross the client boundary. `TreeId`, `NodeId` and `MitigationId` are not confined by this record: it names `WorkspaceId` as its subject and shows `nodeId` as a client-safe reporting field, and every lookup taking a client-supplied node id resolves it inside a tree the caller is already authorized for. The new subject `ErrorSubject.MitigationAtNode` holds a `MitigationId` and a `NodeId` and nothing else, so a refusal located there names only values the caller's own request already reached | Compliant |
| ADR-037 (constants and closed sets) | The request bounds read `RiskTree.MaxNodes` and `RiskTree.MaxMitigations` instead of restating them (§3). `MitigationScopeResolverLive.SlotCapacity` is a named constant stating what it holds. The `Operation.GetStructure` label is declared (§2). No new parameter is a defaulted `Option` (§4) | Compliant |
| ADR-038 (response wire shapes) | The curve answer keeps its `LECCurvesResponse` object and the exceedance figure is a `Probability` (§3). The endpoint declares the domain type `MitigationSelection`, which owns its two-list wire shape as a private `Raw` and decodes through `create`, so no public twin of it exists (§1). One mitigation's resolution is the two-case enum `ScopeOutcome` with a derived discriminated codec, not a product that can hold a scope beside failures (§2). `ResolvedScopes.toWire` is owned by the source and returns a typed value (§5). A non-binding predicate is reported as `BindProblem` values, not as a string code | Compliant |
| ADR-039 (trust-boundary ingress) | Each request decoder routes through its smart constructor, so a decoded body satisfies both bounds on the server and in the browser. The browser decodes `LECCurvesResponse` and `TreeStructureResponse` through the same shared types, and `tree` inside the structure answer decodes through `RiskTree.fromNodes` | Compliant |

#### 7.6.11 Verification plan

New tests, by the behaviour each one pins:

- `modules/common/src/test/scala/com/risquanter/register/domain/data/MitigationSelectionSpec.scala`
  (new) — `create` answers `Inherent` for two empty lists, the entry map for the
  two-list form, `FullScope` for a mitigation named in both lists, and
  `NodesOnly` holding every node a mitigation is ticked at; each bound is refused
  at its own location with `TooManyMitigations` or `TooManyNodes`, both bounds
  accumulate, and two mitigations each ticked at too many nodes are both
  reported; an omitted list decodes as empty; and the law: for every selection
  `create` builds, decoding what the encoder writes gives the same selection.
- `modules/common/src/test/scala/com/risquanter/register/http/requests/AnalysisRequestsSpec.scala`
  (new) — a node list above the bound is refused with `TooManyNodes` at
  `FieldName.Nodes`; an absent `selection` decodes as `Inherent` in both bodies.
- `modules/common/src/test/scala/com/risquanter/register/domain/data/ScopeOutcomeSpec.scala`
  (new) — both cases round-trip through the codec, and a `Failed` with an empty
  problem array is refused by the decoder.
- `modules/server/src/test/scala/com/risquanter/register/mitigation/MitigationApplicationSpec.scala`
  (existing) — the assertion that round-trips the two deleted codecs is removed,
  and every selection the spec builds goes through `create` or `single`; with two
  leaf-stage mitigations on one leaf and the second one refused, the refusal is
  located at `ErrorSubject.MitigationAtNode` naming the second mitigation and the
  leaf. A result-stage refusal is raised in `LossDistribution.scala`, not here,
  and its location at the node is already pinned by `LossDistributionSpec` and
  `RiskResultTransformSpec`, which this slice does not change.
- `modules/common/src/test/scala/com/risquanter/register/http/requests/MitigationRequestsSpec.scala` —
  a malformed predicate is rejected at the DTO boundary; a request-side
  duplicate mitigation id and a duplicate name are each rejected; the request
  spec type has no field in which a base stamp could be sent.
- `modules/common/src/test/scala/com/risquanter/register/domain/data/RiskTreeSpec.scala` (or the
  existing mitigation entity spec) — a tree whose override anchor names a node
  that is not in the tree still builds and still decodes, because Decision 9
  makes that a no-op rather than a validation failure; duplicate
  mitigation ids, duplicate mitigation names and an over-large collection each
  still fail.
- `modules/server/src/test/scala/com/risquanter/register/services/cache/MitigationStalenessSpec.scala` —
  a mitigation whose override anchor names a deleted node is not reported, and
  a mitigation whose anchor names a node that is no longer a leaf is not
  reported.
- `modules/server/src/test/scala/com/risquanter/register/services/RiskTreeServiceLiveSpec.scala` — the
  mitigation-free reading is always present and first; a node inside an applied
  scope carries exactly one further reading; a node outside every applied scope
  carries one reading only; a portfolio above a scoped leaf carries a second
  reading whose `withMitigations` names the descendant's mitigations; the
  exceedance endpoint answers one reading rather than a list, with an empty
  `withMitigations` for a node no applied scope reaches and the descendant's
  mitigations named for a portfolio above a scoped leaf; a cap set above the
  queried threshold leaves that endpoint's probability equal to the
  mitigation-free figure while `withMitigations` still names the mitigation,
  which is what makes the field load-bearing rather than decorative; a
  selection naming two absent mitigations is refused with
  `FieldProblem.MitigationNotFound` once per mitigation, each located at its own
  `ErrorSubject.Mitigation`; a
  mitigation-free request performs one resolution pass and no scope resolution;
  the structure read answers each mitigation's resolved scope, answers the
  `BindProblem` values of a mitigation whose predicate names a renamed node, and
  fails with the tree-absent failure at a revision that lacks the tree;
  a tree PUT carrying mitigation buckets stores them, and a PUT omitting the
  buckets clears them.
- `modules/server/src/test/scala/com/risquanter/register/services/pipeline/InvalidationHandlerSpec.scala`
  (new, or added to the existing pipeline spec) — adding a mitigation publishes
  its scope and the ancestors; removing one publishes the scope it had; renaming
  a mitigation publishes nothing; changing a mitigation's precedence publishes
  its whole scope; adding a node into a predicate's match publishes the
  difference between the two scopes, including the new node, which the node
  diff alone does not name. A stored predicate names a
  node by identifier (§7.6.12 decision 16), so a rename cannot move a scope.
- `modules/server/src/test/scala/com/risquanter/register/services/cache/MitigationScopeResolverSpec.scala` —
  alternating between head and one pinned revision hits the memo on both after
  the first pass; a third revision evicts the least recently used of the two.
- `modules/server/src/test/scala/com/risquanter/register/http/controllers/WorkspaceAnalysisControllerSpec.scala`
  (new) — the exceedance endpoint answers a POST with a body; an oversized
  selection is a 400 before the handler runs; the structure endpoint returns the
  resolved scopes and the stale ids beside the tree.
- `modules/app/src/test/scala/app/state/LECChartStateSpec.scala` — `inherentCurves`
  takes the empty-mitigation series and drops nothing else.
- `modules/server-it/src/test/scala/com/risquanter/register/http/SeedReproducibilityItSpec.scala` — updated
  to the request object, its assertions unchanged.
- `modules/server-it/src/test/scala/com/risquanter/register/services/MitigationPersistenceItSpec.scala` —
  extended with a round trip through the service: a PUT creating a mitigation,
  a structure read returning its resolved scope, and a curve read under a
  selection naming it. Slice 3 writes the structure read and the curve read
  against a mitigation stored through the repository, because the PUT that
  carries mitigations is slice 2's. Slice 2 replaces that repository write with
  the PUT.
- `modules/server-it/src/test/scala/com/risquanter/register/http/HttpApiIntegrationSpec.scala`
  (new test) — a tree carrying a result-stage mitigation is created over the real
  HTTP API and read back with its `TransformPipeline` intact, step order and all.
  No test sends a mitigation over HTTP today: the persistence spec reaches Irmin
  through the repository rather than the wire, and every mitigation it builds is a
  leaf-stage one, so the result-stage branch has never crossed a real boundary.
  The gap matters because that branch's decoder is hand-assembled — five per-case
  codecs chained behind an `op` discriminator, each re-validating its Iron fields —
  and an in-process round trip only ever feeds a decoder bytes its own encoder
  produced. Mitigations have no endpoints of their own; they ride inside the tree
  payload, so the tree create and read calls are where this is exercised.

Commands that must be green before any slice is reported done. The complete run
is all four:

```
sbt 'commonJVM/test; server/test'
sbt app/test
docker ps -a --filter name=register_it_ -q | xargs -r docker rm -f; docker network ls --filter name=register_it_ -q | xargs -r docker network rm; docker volume ls --filter name=register_it_ -q | xargs -r docker volume rm; echo "--- remaining register_it_ containers/networks/volumes ---"; for k in "ps -a" "network ls" "volume ls"; do docker $k --filter name=register_it_ -q | wc -l; done
sbt 'serverIt/test'
```

The cleanup clears leaked containers, networks and volumes, and its last three
lines each print `0`. It is a mandatory pre-step for the integration tier, not
crash recovery. These four run after each slice.

The BATS suites need the server and frontend images at the current
`APP_VERSION`, so they run once, when slices 1 to 5 have landed and the four
commands above are green. The user runs them:

```
tests/bats/run-suites.sh C A
```

Suite C is the in-memory gate. Suite A is the end-to-end run with Irmin
persistence, and it is due because slices 1 to 4 change what the server image
answers.

Each slice lands with a PATCH version bump in `build.sbt`, mirrored into `.env`
and `.env.irmin`; closing M4 is the MINOR bump.

#### 7.6.12 The slice decisions

Decisions 1 to 10 are all closed — each is ruled or void, and each records its own
resolution in place. Three questions the 2026-11-13 re-elevation raised are
recorded at the end of this section: two with the rulings that answer them, and
decision 14. Decisions 15 and 16, ruled on 2026-11-13, come before decision 14,
which was ruled after them on the same day. Decision 11, the leaf-stage
mitigation's request shape, was opened after the other ten by work outside this
plan, gates slice 2, and was ruled on 2026-11-15. Decision 17 was ruled on 2026-11-15 out of slice 3's family
search. All of them are listed here so the elevation states them rather than
implying them.

**The `ValuationResult` sub-slice does not exist and no decision below gates
slice 1.** §8.16 ruled a fourth case of a sealed `LossDistribution` hierarchy;
that shape was superseded first by §8.17 and then by
[`DONE-PLAN-FBF-VALUATION-TRANSPLANT.md`](../../archive/plans/DONE-PLAN-FBF-VALUATION-TRANSPLANT.md), which
landed one concrete `LossDistribution` carrying figures only, with the aggregate
claim on a `private[cache]` family beneath it. Decisions 1, 2, 3, 4, 9 and 10
below all ask where that fourth case lives, what it extends, or how its removal
is sequenced, so each is void rather than answered; decision 5 was answered by
inspection and decision 8 was ruled and has landed. Decisions 6 and 7 are slice
6's, and both were ruled on 2026-09-15. Each records its own resolution in
place, and the text is kept so the sequence of rulings stays readable.

Decision 11 is not one of that set. It did not exist when the other ten were
written, and it records its own ruling in place.

Numbering is kept stable because other sections reference these by number.
Decision 5 was answered by checking the inventory rather than by a ruling, so it
keeps its slot and records the answer in place.

The two decisions opened in place of 9 and 10 — what happens to
`LossDistribution.merge`, and what `Equal[LossDistribution]` compares — are
decisions 4 and 5 of
[`DONE-PLAN-FBF-VALUATION-TRANSPLANT.md`](../../archive/plans/DONE-PLAN-FBF-VALUATION-TRANSPLANT.md) §10. Both
were ruled there and both have landed.

**What the following asked of the §8.16 design.** §8.16 ruled that design; none
of the following was ruled by it, and each would have changed what the code
looked like. The reasoning that produced the design, and the shape that replaced
it, are in
[`docs/scratch/MITIGATION-VALUATION-EXPLAINED.md`](../../scratch/MITIGATION-VALUATION-EXPLAINED.md),
which is the record to read before any of this is re-opened.

**Ruled 2026-09-15 (user):** decisions 1, 2, 3, 4, 6 and 7 below, each recorded
in place. Decision 5 was answered by checking the inventory rather than by a
ruling. Two new questions were raised while ruling 1 and 2 and are recorded as
decisions 8, 9 and 10 at the end of this section.

1. **Where `ValuationResult` is defined.** It extends `LossDistribution`, whose
   hierarchy is sealed in
   `modules/common/src/main/scala/com/risquanter/register/domain/data/LossDistribution.scala`.
   Scala 3 permits a subclass of a sealed class only in the **same source file** —
   not the same directory and not the same package — so keeping the hierarchy
   sealed means the type goes in that file. That places a read-edge concept in the
   shared domain module, which every other valuation type already sits in. The
   alternative — unsealing the hierarchy to put it in `server` — trades an
   enforced invariant for module placement, and the invariant is load-bearing:
   sealing is what makes the exhaustiveness check in the subsection "The sealed
   hierarchy gains a third case" a compile error rather than a silent omission,
   and ADR-035 §1 relies on the same mechanism for the error hierarchy.

   **RULED 2026-09-15 (user): keep the hierarchy sealed.** Unsealing is off the
   table. Which module the sealed file lives in is a separate question and is
   decision 8 below.
2. **The resolver trait's return type.** `ensureCached` and `ensureCachedAll`
   return `Task[LossDistribution]` and `Task[Map[NodeId, LossDistribution]]`.
   Under uniform wrapping every returned value is a `ValuationResult`, so the
   return type can be narrowed to say so, or left wide. Narrowing states the fact
   in the type and is the reason the decorator exists.

   **Corrected baseline (2026-09-15).** An earlier version of this decision said
   narrowing "moves every stub and test that wires the resolver layer". That is
   wrong. `CachedResultResolverLive` is the only implementation of the trait in
   the repository; no test implements it, and every test wires
   `CachedResultResolverLive.layer`. The three production consumers — two in
   `RiskTreeServiceLive`, one in `QueryServiceLive` — read the returned values
   through members inherited `final` from the base class, so narrowing is
   source-compatible for them. `RiskTreeKnowledgeBase` keeps its
   `Map[NodeId, LossDistribution]` parameter and still accepts a narrowed map,
   because `Map` is covariant in its value type. The edit is the trait's two
   signatures, the companion's two accessors and the two overrides in the live
   implementation.

   **RULED 2026-09-15 (user): narrow it.** Two questions raised while ruling this
   are recorded as decisions 9 and 10 below; both bear on what is being narrowed
   to, so the signature is not written until they are settled.

   **Satisfied differently, 2026-09-25 — §8.17.** Both are now moot. The return
   type stays `LossDistribution`, and the narrowing is achieved by that type
   ceasing to be a base class with two cases and becoming a node's value under
   one selection.
3. **Where the wrapping happens.** Either `CachedResultResolverLive`'s recursion
   builds the decorator directly at each node, or a separate function decorates
   what the existing recursion returns. This is the remaining part of the
   "second traversal or threaded pair" question §8.14 left to the code step.

   One consequence to weigh that §8.14 did not state: a fold that threads a pair —
   the raw value and the mitigated value together — would let a single resolver
   call return both readings, which would collapse §7.6.5's two `ensureCachedAll`
   calls into one. It is not free. Each call today builds its own effective tree
   via `MitigationApplication.effectiveTree` and its own
   `ContentHashIndex.build(effective)`, and the whole recursion looks nodes up
   through that effective tree. A pair-threaded fold would have to carry both
   trees and both hash indexes, because a parameter-stage transform gives a leaf a
   different content hash in the mitigated pass than in the raw one. Whether that
   is worth removing one traversal is the decision; the reasoning document's Part 9
   describes the read path as resolving twice, so two calls is the shape that
   document assumes and the one §7.6.5 currently writes.

   **RULED 2026-09-15 (user): second traversal, two calls.** The threaded pair is
   rejected on a ground the options list did not carry: a caller may ask for more
   than two valuations at once. The analytics query language already binds an
   existential over mitigations, so a request can reference several selections in
   one evaluation, and §7.6.2 precomputes one result map per referenced selection.
   A fold threading a fixed pair serves exactly two readings and would have to be
   generalised or abandoned the moment a third is asked for, whereas repeating a
   one-selection traversal per selection scales without redesign. The repeated
   work is the portfolio combines; the expensive half, leaf simulation, is shared
   through the content-addressed cache wherever the effective leaf content is
   unchanged.

   The post-hoc decoration option that appeared in earlier framings is withdrawn
   as not viable: `applied` needs the records scoped to that node and `source`
   needs the combine of the mitigated children, and both exist only during the
   fold, so a pass over its finished output would have to re-walk the tree and
   re-derive them.
4. **Whether `flatten`'s removal travels with this sub-slice or lands
   separately.** It touches the same file and the same sealed hierarchy, which
   argues for one change; it is also a deletion with no dependency on
   `ValuationResult`, which argues for landing it first and alone so the
   `ValuationResult` diff carries no unrelated deletion.

   **RULED 2026-09-15 (user): lands separately, first.** The deletion is its own
   landing — the abstract member on `LossDistribution`, the overrides on
   `RiskResult` and `RiskResultGroup`, and the two assertions in
   `LossDistributionSpec.scala` — taken green before any `ValuationResult` work
   starts. It has no dependency on the decorator and is banked even if decisions 8,
   9 or 10 hold the sub-slice up. `docs/scratch/MITIGATION-VALUATION-EXPLAINED.md`
   §12.4 records the shape to reach for should the method ever return; it stays
   unruled.
5. **The file inventory delta.** Checked against the inventory as it stands, the
   answer is that **no bullet has to be added** for the sub-slice as ruled:

   - `LossDistribution.scala`, `CachedResultResolver.scala`,
     `CachedResultResolverLive.scala`, `RiskResultTransform.scala`,
     `CascadeTestStubs.scala`, `ProvenanceSpec.scala`,
     `CachedResultResolverSpec.scala`, `CacheTransparencySpec.scala` and
     `RiskResultTransformSpec.scala` are already bullets.
   - `LossDistributionSpec.scala` is **not** a bullet and does not need to be. It
     sits under `modules/common/src/test/`, and the enforcement hook authorises a
     module's test tree whenever the plan lists any file under that module's
     `src/main` — which it does many times over.

   What remains genuinely conditional is decision 2: if the resolver trait's
   return type is narrowed, every stub implementing that trait moves, and each
   such file must be re-checked against the inventory before it is edited.

**Gating slice 6.**

6. **The exceedance endpoint's answer shape.** §7.6.3 wrote out the curve
   response and not this one. Three shapes were on the table: the curve
   endpoint's three rules applied unchanged, so that a node answers a list with
   the mitigation-free reading always present and first; a bare probability with
   selections refused outright; or one reading under the caller's selection,
   carrying `withMitigations`. It is recorded as a decision because the shape was
   derived here rather than ruled at §7.6.3, and because the endpoint has no
   in-repository client, which is what made every one of the three affordable.

   **Baseline the ruling rests on.** Who actually consumes this
   endpoint was checked, because it decides whether changing its shape costs
   anything. `GET /w/{key}/risk-trees/{treeId}/nodes/{nodeId}/prob-of-exceedance`
   is defined in `WorkspaceAnalysisEndpoints.scala` and wired in
   `WorkspaceAnalysisController.scala:38`. Nothing else calls it: the browser
   module contains no reference to it, no integration test exercises it, and no
   BATS suite touches it. It is a published endpoint with no in-repository client.

   The curve endpoint it would be made to match answers with `LECNodeCurve`
   (`LEC.scala:52`) — node id, name, the curve points on a shared tick domain,
   the tail quantiles, the average annual loss and the probability of no loss.
   §7.6.3 ruled that a node's answer becomes a **list** of such readings rather
   than one, for a single reason: a node can be read under more than one
   valuation in one request, and the list is how the mitigation-free reading and
   the mitigated readings are returned together so they share one tick domain
   and can be drawn on one chart. Each entry carries `withMitigations` naming the
   mitigations that shaped it, with the empty list marking the mitigation-free
   reading.

   The exceedance endpoint returns a single probability, which has no tick domain
   and needs no shared axis. So the list is not forced on it by the same argument
   that forced it on the curve endpoint.

   **RULED 2026-09-15 (user): one `ExceedanceSeries`, not a list of them.** The
   endpoint answers the selection the caller passed, and answers it once. A
   caller who wants the mitigation-free figure beside a mitigated one asks
   twice, which costs a second tree read and a second scope resolution and no
   second simulation, because leaf results are content-addressed and the second
   request reads them from cache.

   The reading keeps `withMitigations` rather than collapsing to a bare
   probability, and that is the part of the ruling that carries weight. A bare
   number cannot say whether any mitigation reached this node, and a second
   request does not recover it: a mitigation whose scope reaches the node can
   leave `probOfExceedance` at one threshold bit-identical to the inherent
   figure — a cap set above the threshold moves every trial above the cap down
   to it, and each of those trials was already at or above the threshold and
   still is. So equal probabilities do not mean nothing applied, and only
   `withMitigations` distinguishes the two cases.

   `withMitigations` is read here exactly as it is on the curve endpoint, by the
   same `withMitigationsFor` function: the mitigations whose **resolved scope**
   covers this node or any node below it, ordered by
   `(precedence.key, id.value)`. It is not the set the caller sent, and it is
   not the set that changed the number. A requested mitigation scoping nothing
   in this subtree is absent from it; a mitigation scoping the subtree is
   present even when the probability did not move. A test of "did it change this
   figure" would require computing the inherent reading too, which is the second
   call this shape deliberately does not make.

   The ruling also removes a resolver call: the list shape resolved twice inside
   one request to build both entries, and one reading resolves once.
7. **Whether M4 ships mitigation authoring.** §7.4's interface list covers
   selecting mitigations, drawing their effect, comparing selections, the
   badges, and the override edit popup. It does not say whether a user can
   create a mitigation and write its targeting predicate in the interface. Slice
   2 gives the API the ability; whether slice 6 builds the authoring screen, or
   M4 ships with mitigations authored through the API alone, decides a large
   part of slice 6's size.

   **RULED 2026-09-15 (user): M4 ships selection and visualisation only.**
   Mitigations are authored through the API for the duration of M4. Slice 6 builds
   what §7.4 lists and no authoring screen.

   The predicate editor gets **its own plan document**, not a continuation section
   here — this plan is already too large to absorb it. That plan follows M4 in the
   implementation sequence. M4's closing report ends with an explicit instruction
   to start it, so the gap M4 ships with is handed forward rather than discovered
   later: until the editor exists, a mitigation cannot be created without calling
   the API directly.

The two original slice-6 decisions kept their wording and were renumbered 6 and 7.

**Two obligations on M4's closing report, recorded here so neither is
rediscovered.** It ends with the instruction to start the predicate-editor plan,
per the ruling above. It also marks `docs/dev/TODO.md` item 40 closed: that item
asks for a maximum size on the multi-LEC endpoint's node-id list, and slice 1's
`LECCurvesMultiRequest` adds precisely that bound. If the bound ships ahead of
the rest of M4, item 40 is marked closed then rather than at the end.

**Raised while ruling decisions 1 and 2 (2026-09-15). These gate the sub-slice.**

8. **Which module the sealed hierarchy lives in.** Decision 1 settled that the
   hierarchy stays sealed, which pins every subtype to one source file. It did not
   settle which module that file sits in, and the review had wrongly treated
   `common` as forced. Moving the whole file to `server` keeps the sealing intact,
   because sealing constrains the file, not the module.

   Checked 2026-09-15: outside `server`, nothing uses the hierarchy in code.
   `LEC.scala` and `Provenance.scala` in `common/src/main` name `RiskResult` and
   `RiskResultGroup` only inside scaladoc. The browser's single occurrence, in
   `LECSpecBuilder.scala:404`, is also a comment. `server` has five files in
   `src/main` and ten in `src/test`. The live code users outside `server` are four
   files in `common/src/test`: `LossDistributionSpec.scala`,
   `RiskResultTestSupport.scala`, `PreludeOrdUsageSpec.scala` and
   `ConfigTestLoader.scala` — those would move with it. The dependency direction
   permits the move: `server` depends on `commonJVM`, so `SimulationConfig`,
   `NodeId`, `Loss` and `TrialId` all still resolve. A move also stops the
   hierarchy being cross-compiled into the Scala.js artifact, where nothing uses
   it.

   **RULED 2026-09-15 (user): move it to `server`.** The work is scoped in its
   own document,
   [`DONE-PLAN-LOSSDISTRIBUTION-TO-SERVER.md`](../../archive/plans/DONE-PLAN-LOSSDISTRIBUTION-TO-SERVER.md),
   and lands **before** the `ValuationResult` sub-slice, so the third subtype is
   written once in its final home rather than written here and moved afterwards.

   Two facts that document establishes and this decision did not anticipate.
   The hierarchy is not the only server-only code in `common`:
   `RiskResultTransform.scala` and `MitigationApplication.scala` have the same
   property, and moving the group rather than the one file is what lets
   `LossDistribution.scala` move whole instead of being split around
   `TrialOutcomes`. And the argument that the move shrinks the browser bundle is
   false — the Scala.js linker already strips every one of these types, measured
   at zero occurrences in the linked output. The case is placement, not size.

   Consequences for this plan when that one lands: the inventory entries for
   `LossDistribution.scala` and `RiskResultTransformSpec.scala` both change path,
   and ADR-009 gains a second reason to be amended in slice 5 — it gives file
   paths for every item as well as enumerating the two subtypes.

9. **Whether `RiskResult` and `RiskResultGroup` stop being part of any consumer-
   facing surface, and what follows.** If decision 2's narrowing lands, the
   resolver hands back only `ValuationResult`, and the two older subtypes are
   reachable only through its `source` field. The question is whether they then
   become an implementation detail that should be closed off, and relatedly which
   code still needs to match across the whole hierarchy at all.

   Checked 2026-09-15: after `flatten` is deleted (decision 4) the only production
   match over the hierarchy is `descendantProvenances` at
   `CachedResultResolverLive.scala:201`. Note the naming trap — `RiskLeaf` and
   `RiskPortfolio` are **tree node** types and are unaffected by any of this;
   `RiskResult` and `RiskResultGroup` are the **computed value** types. Only the
   second pair is in question.

   **Answered by decision 2 of [`DONE-PLAN-FBF-VALUATION-TRANSPLANT.md`](../../archive/plans/DONE-PLAN-FBF-VALUATION-TRANSPLANT.md) §10.**
   The two internal cases are `LeafLosses` and `PortfolioLosses`, cases of a
   `private[cache]` `NodeLosses` living beside the resolver in
   `services/cache/NodeLosses.scala`. The package split that follows is on the
   test side only: a spec outside `services.cache` cannot name them, so the
   aggregate's suites live in `NodeLossesSpec`. There is no provenance walk any
   more — a subtree's records come from resolving each leaf under its own
   identifier.

10. **Whether `ValuationResult` should be a subtype of `LossDistribution` at all,
    and whether its name carries its meaning.** A decorator that wraps a value of
    a type and is also a member of that type is a deliberate choice, not a
    necessity. The alternative is a separate type holding a `LossDistribution`,
    which would leave the sealed hierarchy at two members and remove every
    exhaustiveness consequence — at the cost that consumers must unwrap before
    reading a figure. The name is a second, independent question:
    `docs/scratch/MITIGATION-VALUATION-EXPLAINED.md` §8.2 records only why it is
    *not* called `MitigatedResult`, and does not argue that "valuation" is the
    right word against the vocabulary the rest of the domain uses.

    **MOOT 2026-09-25 — §8.17.** There is no new type and no hierarchy for it to
    join. `LossDistribution` stops being a hierarchy and becomes the mitigated
    value itself, so neither the subtype question nor the name question exists.

11. **What a request carries for a leaf-stage mitigation.** §7.6.6 writes out
    `MitigationSpecRequest` with a `LeafStage(transform: RiskLeafTransform, …)`
    case. `RiskLeafTransform` is no longer a type a request could carry:
    `docs/archive/plans/DONE-PLAN-LOSS-SHAPE-ALGEBRA.md` replaced the param-stage product with the
    `LeafRelative`/`LeafAbsolute` pair over `RelativeLikelihood`,
    `RelativeSeverity` and `AbsoluteReplacement`, and that is the stored side
    only — no request type mentions mitigations at all today. So the submitted
    form of a leaf-stage mitigation is undecided rather than renamed. Two
    sub-questions sit inside it: whether the request mirrors the stored coproduct
    case for case, and how a relative statement that names only one component is
    submitted, since the stored form always carries both.

    **RULED (user, 2026-11-15): the mitigation buckets follow the node buckets.**
    The tree request is a command refined as a whole. Its mitigation entries are
    raw request types, refined by `RiskTreeDefinitionRequest.resolve` and
    `RiskTreeUpdateRequest.resolve` in the same `Validation` as the nodes, at the
    service's entry step, and every refusal is located at its entry. ADR-001 §2
    is amended in the same ruling so that it states this placement: a value-object
    invariant is checked in the codec, an aggregate invariant in the aggregate's
    smart constructor, and a command precondition against stored state at the
    application service's entry step. A command refined as a whole checks all
    three there, because a decoder refusal reaches the caller as one `Unreadable`
    at `ErrorLocation.Whole`. ADR-017 §3 and the `adr-constraints` Layer 3 row
    ADR-001 × ADR-017 name the reconciliation. The second sub-question is
    answered by the stored type: a relative statement about one part writes
    `Keep` for the other. An absolute statement's anchor is the identifier of a
    leaf that already exists (decisions 8 and 9), and the server computes its
    base stamp. §7.6.6's request types are rewritten on this basis.

    **Re-affirmation, RULED A (user, 2026-11-15).** An absolute statement
    carries `stamp: BaseStampChoice`. `KeepIfUnchanged` keeps a kept statement's
    stored stamp while its replacement and anchor are unchanged, and `Restamp`
    re-stamps it, which is how an author records that the figures still hold
    after the leaf changed. The alternative, re-creating the mitigation, was not
    chosen because it changes the identifier that selections name.

**Raised by the 2026-11-13 re-elevation and answered by existing rulings.**
Each question was first presented as open and was then found settled. Slices 1
and 3 are written under these answers.

- **What the structure read tells the client about a mitigation whose predicate
  does not bind: the typed reasons.** §8.13 (ruled 2026-08-28) keeps "the
  user-actionable distinctions — a renamed/deleted node, a malformed id, a type
  error" separate. Decision 12 (§7.6.2) sends "each mitigation's `ScopeOutcome`"
  to the editing screen, "where a user can act on them". A reason kept in the
  server log reaches no user, so `ScopeOutcome.Failed(errors)` crosses as
  §7.6.7 writes it. ADR-035 §5 governs refusals, and slice 5 adds the sentence
  stating that scope (§7.6.9).
- **How `MitigationSelection` represents the inherent and the residual
  valuation: three cases, and the request body declares `Enumerated`.** §7.6.3
  (ruled 2026-09-13): "`Residual` stays a `MitigationSelection` case, because
  the query language's `residual` literal produces it […]; the analysis
  endpoint's body simply never constructs it." The body decodes into the
  selection itself, so its type is narrowed to the cases it can state, as
  §7.6.5 writes it.

**Ruled on 2026-11-13.** Both waited on an engine release, vql-engine 0.19.0,
which is published. §7.6.15 elevates both as slice 7, and decisions 18 to 20 are
the questions that elevation raised.

15. **How a predicate names a node in a position that today reads a name only.**
    **RULED (user, 2026-11-13): node-returning functions, delivered by an engine
    release.** A node is written as a function term in any node position:
    `descendant_of(x, node_id("01HQ8ZK3…"))`,
    `eq(x, node_named("Ransomware Attack"))`. `node_named` and `node_id` are
    working names. Both are register's functions, defined in
    `RiskTreeKnowledgeBase`, so register's catalog fixes the names. The alternative considered
    was a pair of suffixed predicates, `_named` and `_id`, for each of
    `child_of`, `descendant_of` and `leaf_descendant_of`. It is not built.

    What follows from the ruling:

    - **`named_risk` and `risk_id` are removed when the function form lands.**
      `eq(x, node_named(…))` and `eq(x, node_id(…))` say the same thing. The
      user's words: "we ditch it once they land (or the node function)". The
      bare quoted name in `eq(x, "name")` goes with them: "we will remove it for
      consistency. deliberately". This supersedes §8.12's "Both are kept
      deliberately".
    - **The targeting fragment has to admit node-returning functions.** §8.4-3
      records the user direction of 2026-08-10: the "term rule admits no
      function application, which excludes the simulation functions
      grammatically rather than by symbol whitelist". `p95`, `p99` and `lec`
      stay excluded. How the engine tells a node-returning function from a
      simulation function is the engine plan's to decide.
    - **The engine refuses such a function today.** A function whose return
      sort is a domain type is refused as
      `TypeCatalogError.FunctionReturnIsDomainType`, in
      `vql/typed/TypeCatalog.scala` of the `vague-quantifier-logic` repository.
      That repository's `docs/TODOS.md` holds the lift as T-004, "DEFERRED
      pending use case". The same file records a second route as T-012, tagged
      literals such as `id"01BX…"`, which was not the route ruled here.
    - **ADR-029 §3 states the rule this supersedes.** Its
      `TargetingPredicate.create` row reads "restricted to the targeting
      fragment (no quantifiers, no function terms)". The user ruled on
      2026-11-13 that the record gives way: "I want the node returnign
      function". The tagged-literal route of T-012 is not taken. The amendment
      is owed by the slice that adopts the engine release.
    - **One premise is not verified, and it belongs to the engine plan.** That
      the binder accepts a function term in a node position. What a node
      function does when its argument names no node is ruled by decision 14.
    - **The published examples use the predicates this removes.** Q-E to Q-H in
      `examples/demo-enterprise-curl.sh` and
      `examples/demo-enterprise-httpie.sh`, the section "Selecting one risk, or
      a set picked by hand" in `docs/user/VQL-QUERY-EXAMPLES.md`, and two rows
      of the reference table in `docs/user/API-TUTORIAL.md` are rewritten when
      the function form lands.

16. **Whether a stored targeting predicate may hold a node name.** **RULED
    (user, 2026-11-13): no.** The user's words: "the client should offer a
    rewrite preview option and the server rewrites everything mandatory". When a
    predicate is saved, the server replaces every name reference with the
    identifier the name resolves to in the tree being saved. The stored source
    is the rewritten one.

    **Re-ruled (user, later on 2026-11-13): the browser rewrites, and the server
    refuses a name.** The browser replaces every name with its identifier and
    shows the result. It sends only the identifier form. The server refuses a
    targeting predicate that holds a name, and it stores the text it receives
    once that text passes its checks. The user accepted the condition stated
    with the recommendation: "It holds if authors seldom target a node in the
    same save that creates it." No helper endpoint is built, because the query
    engine and `TargetingPredicate` are in `common`, which compiles for the
    browser.

    This is the mechanism for §6's requirement that "Mitigation targeting
    resolves to and stores stable node ids, never node names". §8.12 had made
    that requirement unreachable for a structural predicate, because it narrowed
    "the `Node`-sort literal validator to **name-only**". Decision 15 gives a
    structural position an identifier form, and this decision uses it.

    What follows from the ruling:

    - **It waits on decision 15's engine release.** Until a structural position
      can hold an identifier, "every leaf under `Servers`" has no identifier
      form. So the tree write path of slice 2 stores no predicate before that
      release is adopted. Nothing has to be migrated: no request type carries
      mitigations today (decision 11).
    - **A stored predicate no longer follows a name onto a different node.**
      This supersedes the guidance in "Task — user-documentation stub: targeting
      semantics under node renames" to "Use `named_risk(…)` when the scope
      should track a *name*". A new leaf under `Servers` is still included,
      because that comes from the tree structure and not from a name.
    - **A rename changes no stored predicate's scope.** §8.4-1 allows "a
      hand-written name-based predicate" and flags its drift. The author may
      still type one in the browser, which rewrites it before sending, so drift
      by rename cannot occur.
    - **The browser's rewrite works on the parsed formula and prints it back
      to text.** It resolves each name against the tree the browser holds. The
      values written into the text are `NodeId`s, whose refinement admits no
      character that carries meaning to the parser. The server stores the text
      it was sent, so ADR-029 §3's "never re-serialised or interpolated" stays
      true, and only "no function terms" gives way, for decision 15. One
      premise is not verified: that `FOLPrinter.print` followed by a parse
      returns the same formula. A law test on the pair settles it.
    - **The server refuses a name in a stored predicate.** That covers
      `node_named(…)` and a quoted name in a node position. The refusal's wire
      shape is written when this decision is elevated. A screening query still
      accepts names.
    - **A predicate cannot refer to a node created in the same save.** That
      node has no identifier until the server allocates one. The author saves
      the tree first, then writes the predicate and saves again. This
      conflicts with decision 8, whose name-based anchor exists so that an
      override can be attached to a node created in the same request. The user
      ruled on 2026-11-14 that decision 8 gives way (§7.6.2).
    - **The length bound has to be restated.** `TargetingPredicate.create`
      bounds the source at 256 characters, a figure chosen by this project. It
      applies to the identifier form, the one text the author sees and the
      server receives. A hand-picked list of ten nodes is over 400 characters
      in that form. Whether the bound is raised is ruled when this decision is
      elevated.
    - **The structure read returns identifiers.** Slice 3 returns each
      mitigation's stored source. The interface shows a name for each identifier
      by looking it up in the tree it already holds. That belongs to slice 6.
    - **The browser's rewrite belongs to the predicate editor**, which
      decision 7 puts outside M4 and which has its own plan document, not yet
      written.
    - **A screening query is not stored and is not rewritten.** A name it quotes
      that no node has is refused, as today.

**Ruled on 2026-11-13, after decisions 15 and 16.**

14. **What a mitigation does when its stored predicate refers to a node that no
    longer exists.** The question was first asked about names: whether
    `named_risk(x, "Web") \/ named_risk(x, "DB")` still applies to `Web` after
    `DB` is renamed. The code says no. The engine's binder refuses the whole
    formula when any one literal is unreadable, so the mitigation applies to
    nothing. §8.1's ruling of 2026-08-10 isolates a failure per mitigation
    rather than per request, and its recorded motivation is that "the request as
    a whole never fails because one stored predicate went stale". It does not
    consider a predicate with one stale reference among several, and neither
    does anchor A8. The user-facing note on renaming points the other way: "a
    node whose name no longer matches — because it was renamed or deleted —
    silently drops out of scope". The behaviour comes from the engine and was
    never ruled.

    Decision 16 changes what can occur. A stored predicate holds identifiers
    only, so a rename changes nothing and the case above cannot arise. What
    remains is a reference to a node that no longer exists. It arises in two
    ways: a save deletes a node that a predicate refers to, or a merge brings
    together a reference made on one branch and a deletion made on the other.
    §8.4-4 records that a merge passes no write check.

    For an identifier the code behaves differently from the name case. The
    literal validator of `risk_id` is `NodeId.fromString`, which checks the
    format only. An identifier that names no node therefore binds, the atom is
    false for every node, and the rest of the predicate applies. Nothing is
    reported. That behaviour was not ruled either.

    Decision 15 makes this a design input. The behaviour is no longer inherited
    from the binder's literal lookup: what a node function does when its
    argument names no node has to be specified in the engine plan. Three options
    were put to the user on 2026-11-13: the whole mitigation stops applying and
    is flagged; the reference matches nothing, the rest applies, and the outcome
    lists the missing references; or the second where the reference sits in a
    positive position and the first where it sits under a negation.

    **RULED (user, 2026-11-13): a reference to a node that does not exist
    matches no node, the rest of the predicate applies, and nothing is
    reported.** The user's words: "SQL also doesnt warn is a joins output is
    changes because one jointable changes", and "the mitigation has nothing it
    applies to: simply a no-op". Every tree version is stored, so an earlier
    state stays recoverable. A function comparing two tree states is to be
    built if it is needed, and no item of this plan builds it.

    The ruling states two principles and names none of the three options.
    Reading it as the second option without its list is mine, and it is
    reversible: a join does not drop every row because one joined row is gone.

    What follows:

    - **`node_id` returns the identifier it is given, whether or not a node
      has it.** Every node predicate in `RiskTreeKnowledgeBase` compares
      identifiers. An identifier no node has equals no node and is no node's
      parent or ancestor, so every atom taking it is false, and no value for a
      missing node is needed. `node_id` is register's function, and the engine
      release only has to let a function return a node.
    - **Under a negation the target set grows.** `leaf(x) /\
      ~descendant_of(x, node_id(…))` covers every leaf once that portfolio is
      deleted. Moving the portfolio's leaves elsewhere has the same effect, and
      the same principle accepts both.
    - **A mitigation whose target set is empty is a no-op, and it is not
      flagged.**
    - **No save warns that it changes a mitigation's target set.** The save
      confirmation, the report of target-set changes, the preview route and the
      save response with a confirmation-required case were designed in
      conversation on 2026-11-13 and are withdrawn. None was written into this
      plan. A tree save stays one request with its current response.
    - **The structure read gains no list of missing references.** Slice 3's
      wire shape is unchanged by this decision.
    - **A name that resolves to no node cannot be rewritten.** The browser has
      no identifier to write for it, and the server refuses every name in a
      stored predicate (decision 16). A screening query refuses it as it does
      today.
    - **A deleted node no longer makes a stored predicate fail to bind.**
      `ScopeOutcome.Failed` remains for a stored predicate the current catalog
      cannot read. Of §8.13's distinctions, "a renamed/deleted node" no longer
      arises.
    - **The same principle re-rules Decision 9.** An override whose anchor
      leaf is deleted is a no-op and is not reported stale (§7.6.2, re-ruled
      2026-11-14).

17. **Where the wire rule for a non-empty collection is stated.** **RULED
    (user, 2026-11-15): B.** The slice-3 family search found that
    `ScopeOutcome`'s three private givens for `NonEmptyChunk` restate the rule
    `QueryProblem`'s givens state for `NonEmptyList`. The two collection types
    differ, so no single given serves both.
    - A: keep two private copies, as §7.6.7 first specified.
    - B: state the rule once, as three plain functions in `IronTapirCodecs`, and
      have each companion declare its private givens from them.
    - C: change `ScopeOutcome.Failed` to `NonEmptyList` and reuse
      `QueryProblem`'s givens made public.

    B was chosen because the rule is then written once, while each companion's
    instances stay out of other files' implicit scope. C would have changed a
    member type that moves unchanged. §7.6.7 states the functions.

    The same family search renamed `MitigationScopeView` to
    `MitigationScopeEntry` (user, 2026-11-15), after the family's member
    `NodeChangeEntry`.

**Raised on 2026-11-15 by the slice 7 elevation (§7.6.15). All three are ruled.**

18. **The two node functions' names.** Decision 15 calls `node_named` and
    `node_id` "working names". They are keywords of the query language, which
    authors type and documents print. **RULED A (user, 2026-11-15), with the
    existing names renamed to match: "specificall whereever we have a named_
    prefix, make a _named postfix instead".** The one such keyword is the
    predicate `named_mitigation`, which becomes `mitigation_named` and stays a
    predicate. `mitigation_id` already has the shape and is unchanged.
    - A: keep `node_id` and `node_named`. They read as "the node with this id"
      and "the node with this name", and the engine plan, the handover item and
      every document draft already use them.
    - B: other names the user chooses.

19. **Whether a bare quoted name stays readable in a node position.** Today
    `descendant_of(x, "AppTier")` binds, because the node sort's literal
    validator reads a name. Decision 15 records "The bare quoted name in
    `eq(x, "name")` goes with them: "we will remove it for consistency.
    deliberately"". That validator serves every node position, not only `eq`.
    Decision 16 separately says the server refuses "a quoted name in a node
    position" in a stored predicate, which presumes the form still exists.
    The two cannot both be read literally. **RULED A (user, 2026-11-15):
    "remove everywhere".** The node sort's literal validator is register's, in
    `RiskTreeKnowledgeBase.schemaFor`, so the removal needs no engine change. The
    mitigation sort already has no validator.
    - A: remove the node sort's literal validator. Every node position takes
      `node_named(…)` or `node_id(…)`, in screening queries and in stored
      predicates alike. A query reads `descendant_of(x, node_named("AppTier"))`.
      The cost: every quoted node name in the examples, user documents and six
      test suites is rewritten. `BindProblem`'s sentence for a quoted literal
      gains the hint naming the two functions, because "Nothing in this tree is
      named "AppTier"" would be wrong when `AppTier` exists.
    - B: keep the validator for screening queries, and refuse a quoted literal in
      a node position in a stored predicate. A screening query keeps
      `descendant_of(x, "AppTier")`. The cost: two spellings of the same
      reference remain, and the refusal needs each predicate's parameter sorts.

20. **The targeting source's length bound.** `TargetingSource` admits 1 to 256
    characters, a figure chosen by this project. In the identifier form one
    hand-picked node costs about 48 characters: `eq(x, node_id("` is 15, the
    identifier 26, `"))` 3, and the joining ` \/ ` 4. So 256 holds five nodes.
    **RULED: 4096 (user, 2026-11-15).** It holds about 85 hand-picked nodes. At
    the 1 000-mitigation ceiling that is 4 MB of predicate text, under the 8 MiB
    `REGISTER_MAX_REQUEST_BYTES` body cap. Widening admits more, so every stored
    source still decodes.
    - A: keep 256.
    - B: raise it.

    > **Re-ruled (user, 2026-11-16): 2048, for the targeting source and for a
    > screening query's text alike.** The security review of M4 measured the
    > server's native image at 0.22.0, with vql-engine 0.20.0. A targeting source
    > `p(x,x,…)` of 1 536 arguments parses. One of 1 792 arguments, which is
    > 3 586 characters, throws `StackOverflowError` in the engine's `parseList`
    > and ends the process. The engine's nesting bound does not count the
    > arguments of a list. A text of 2 048 characters holds at most 1 023
    > arguments. The bound stays at 2 048 after the engine bounds an argument
    > list, which is vql-engine's T-015 in its `docs/TODOS.md`, so that each
    > bound alone stops the overflow. 2 048 characters hold 42 hand-picked
    > nodes, and 1 000 such sources are 2 MB of text. Narrowing refuses a stored
    > source of 2 049 to 4 096 characters when its tree is read.

    The bound does not limit parse depth. vql-engine 0.19.0's formula parser has
    no depth bound and throws `StackOverflowError` on 260 nested parentheses
    around one atom, which is 524 characters, or on a chain of 200 atoms joined
    by `\/`, which is 1 198 characters. These were measured on a 1 MiB thread
    stack. Inside a ZIO effect under the default runtime that error ends the
    process. The depth bound is vql-engine's T-014 in its `docs/TODOS.md`, and
    slice 2 lands only after register adopts the release carrying it, expected
    to be 0.20.0 (§7.6.6).

**Raised while elevating slice 6 (2026-11-15). This gates the override edit popup.**

21. **Where the override edit popup saves.** The popup edits an existing
    absolute statement's figures and re-affirms it. Saving is a whole-tree PUT,
    because the tree PUT is the only write and omission deletes (ADR-017 §4).
    Today only the Design view writes a tree. Review finding R1 is unresolved:
    two overlapping PUTs silently drop one client's edit, and its fix is
    `PLAN-TREE-WRITE-CONCURRENCY.md`, which is a draft.
    - **A — the popup saves from the Analyze view.** It builds the PUT from the
      tree the card loaded, with the one mitigation replaced. A second writer
      appears. A save from a card loaded before a Design save reverts that save's
      node edits, and a later Design save reverts the popup's edit.
    - **B — the popup lives in the Design view.** It edits the builder's loaded
      mitigations, and Design's existing save writes them. One writer per tab
      stays, and Design's dirty tracking and confirm guards cover the edit. The
      Analyze view's stale badge tells the user to edit the override in Design.
    - **C — the popup moves to the predicate-editor plan.** This re-rules
      decision 7's scope. Slice 6 ships the stale badge only, and an override is
      re-affirmed through the API until the editor exists.

    **RULED B (user, 2026-11-16), with a link from the badge.** The stale badge
    in the Analyze view carries a link that switches to the Design view with the
    tree loaded and the popup open on that statement. The popup lives in the
    Design view and edits the builder's loaded mitigations. Design's existing
    save writes them, so one view per tab still writes trees.

    The Design view shows no mitigation today, so the popup needs a list of the
    tree's absolute statements to open from. That list and the link are slice 6
    work.

    The ruling holds while R1 is unresolved. `PLAN-TREE-WRITE-CONCURRENCY.md` §9
    carries a step to revisit option A once its version check has landed.

**Raised by the M4 complex review (2026-11-15).**

22. **What an absolute statement's target may be.** `MitigationScopeResolver.resolveOne`
    scopes every mitigation by its predicate alone and never reads the anchor.
    An absolute statement whose predicate matches more than its anchor therefore
    sets figures on leaves nobody assessed against them. §8.4-1 ruled a write
    check that the predicate's resolution equals `{overrideAnchor}`, and §8.4-4
    ruled apply-at-anchor with a scope-drift signal. Neither was built.
    - **A** — build both rulings, with the drift signal as a new `ScopeOutcome`
      case on the wire.
    - **B** — the write check and apply-at-anchor, with no drift signal.
    - **C** — the predicate decides, and ADR-017 §4 and the glossary are
      rewritten.
    - **D (user-proposed, 2026-11-16)** — the target of an absolute statement is
      its anchor and nothing else. A merge, a rename or an added leaf can then
      never widen it, because a node identifier names at most one node and never
      changes. A merge keeps a mitigation's fields together, because it compares
      each stored path's whole value. A merge also refuses a node that changed
      kind (`StoredNodeKindDiffers`). Two forms were considered: keep the
      `target` field and refuse any form other than `eq(x, node_id("<anchor>"))`,
      or derive the target from the anchor.

    **RULED D, derived (user, 2026-11-16).** An absolute statement carries no
    target in the request, and a request that sends one is refused. The server
    writes `eq(x, node_id("<anchor>"))` itself and stores it, so storage and the
    resolver stay uniform. The read response still shows the target.

    What follows from the ruling:

    - The derived target's scope is `{anchor}` while the anchor leaf exists and
      empty once it is deleted. §8.4-1's resolution check and scope-drift signal,
      and §8.4-4's apply-at-anchor, have nothing left to act on.
    - A deleted anchor leaves the statement applying to no node and not stale,
      which ADR-017 §4 and the glossary already state.
    - The request shape changes, which is a DTO change. Its signatures are
      presented as a Signature Echo before any code.

#### 7.6.13 File inventory — M4 slices 1 to 5

These lines append to the shared `## File inventory` section on approval. Files
already listed there for M1, M1R, M2 or M3 are repeated only where this plan
edits them again; the hook matches on presence, so a repeat is harmless and an
omission is a denial.

```
- `modules/common/src/main/scala/com/risquanter/register/http/requests/AnalysisRequests.scala`
- `modules/common/src/main/scala/com/risquanter/register/http/requests/MitigationRequests.scala`
- `modules/common/src/main/scala/com/risquanter/register/http/requests/RiskTreeRequests.scala`
- `modules/common/src/main/scala/com/risquanter/register/http/requests/RiskTreeDefinitionRequest.scala`
- `modules/common/src/main/scala/com/risquanter/register/http/requests/RiskTreeUpdateRequest.scala`
- `modules/common/src/main/scala/com/risquanter/register/http/responses/AnalysisResponses.scala`
- `modules/common/src/main/scala/com/risquanter/register/http/responses/TreeStructureResponse.scala`
- `modules/common/src/main/scala/com/risquanter/register/http/endpoints/WorkspaceAnalysisEndpoints.scala`
- `modules/common/src/main/scala/com/risquanter/register/http/endpoints/WorkspaceTreeEndpoints.scala`
- `modules/common/src/main/scala/com/risquanter/register/http/responses/LECCurvesResponse.scala`
- `modules/common/src/main/scala/com/risquanter/register/domain/errors/ErrorLocation.scala`
- `modules/common/src/main/scala/com/risquanter/register/domain/data/iron/ValidationMessages.scala`
- `modules/common/src/main/scala/com/risquanter/register/domain/data/RiskTree.scala`
- `modules/common/src/main/scala/com/risquanter/register/domain/data/Mitigation.scala`
- `modules/common/src/main/scala/com/risquanter/register/domain/data/MitigationSelection.scala`
- `modules/common/src/main/scala/com/risquanter/register/domain/data/ScopeOutcome.scala`
- `modules/common/src/test/scala/com/risquanter/register/domain/data/MitigationSelectionSpec.scala`
- `modules/common/src/test/scala/com/risquanter/register/domain/data/ScopeOutcomeSpec.scala`
- `modules/common/src/test/scala/com/risquanter/register/http/requests/AnalysisRequestsSpec.scala`
- `modules/server/src/main/scala/com/risquanter/register/services/cache/CachedResultResolver.scala`
- `modules/server/src/main/scala/com/risquanter/register/services/cache/CachedResultResolverLive.scala`
- `modules/server/src/main/scala/com/risquanter/register/foladapter/RiskTreeKnowledgeBase.scala`
- `modules/server/src/test/scala/com/risquanter/register/services/QueryServiceLiveSpec.scala`
- `modules/server/src/test/scala/com/risquanter/register/services/cache/CachedResultResolverSpec.scala`
- `modules/server/src/test/scala/com/risquanter/register/services/cache/MitigationStalenessSpec.scala`
- `modules/server/src/test/scala/com/risquanter/register/foladapter/BinderIntegrationSpec.scala`
- `modules/server/src/test/scala/com/risquanter/register/foladapter/RiskTreeKnowledgeBaseSpec.scala`
- `modules/common/src/test/scala/com/risquanter/register/http/requests/MitigationRequestsSpec.scala`
- `modules/common/src/test/scala/com/risquanter/register/domain/data/RiskTreeBoundsSpec.scala`
- `modules/common/src/test/scala/com/risquanter/register/domain/data/MitigationEntitySpec.scala`
- `modules/server/src/main/scala/com/risquanter/register/services/RiskTreeService.scala`
- `modules/server/src/main/scala/com/risquanter/register/services/RiskTreeServiceLive.scala`
- `modules/server/src/main/scala/com/risquanter/register/services/QueryServiceLive.scala`
- `modules/server/src/main/scala/com/risquanter/register/mitigation/MitigationApplication.scala`
- `modules/server/src/test/scala/com/risquanter/register/mitigation/MitigationApplicationSpec.scala`
- `modules/server/src/test/scala/com/risquanter/register/http/DecodeFailureStatusSurfaceSpec.scala`
- `modules/server-it/src/test/scala/com/risquanter/register/services/TreeRevertItSpec.scala`
- `modules/server/src/main/scala/com/risquanter/register/services/cache/MitigationScopeResolver.scala`
- `modules/server/src/main/scala/com/risquanter/register/services/cache/MitigationScopeResolverLive.scala`
- `modules/server/src/main/scala/com/risquanter/register/services/cache/MitigationScopeResolverRegistry.scala`
- `modules/server/src/main/scala/com/risquanter/register/services/pipeline/InvalidationHandler.scala`
- `modules/server/src/main/scala/com/risquanter/register/http/controllers/WorkspaceAnalysisController.scala`
- `modules/server/src/main/scala/com/risquanter/register/http/controllers/WorkspaceTreeController.scala`
- `modules/server/src/main/scala/com/risquanter/register/Application.scala`
- `modules/server/src/test/scala/com/risquanter/register/services/RiskTreeServiceLiveSpec.scala`
- `modules/server/src/test/scala/com/risquanter/register/services/CascadeTestStubs.scala`
- `modules/server/src/test/scala/com/risquanter/register/services/AggregateFreshnessAfterLeafMoveSpec.scala`
- `modules/server/src/test/scala/com/risquanter/register/services/SeedStabilitySpec.scala`
- `modules/server/src/test/scala/com/risquanter/register/services/pipeline/InvalidationHandlerSpec.scala`
- `modules/server/src/test/scala/com/risquanter/register/services/cache/MitigationScopeResolverSpec.scala`
- `modules/server/src/test/scala/com/risquanter/register/http/controllers/WorkspaceAnalysisControllerSpec.scala`
- `modules/server/src/test/scala/com/risquanter/register/http/controllers/RiskTreeControllerSpec.scala`
- `modules/server/src/test/scala/com/risquanter/register/http/controllers/RouteSecurityRegressionSpec.scala`
- `modules/server/src/test/scala/com/risquanter/register/http/controllers/WorkspaceLifecycleControllerSpec.scala`
- `modules/app/src/main/scala/app/state/LECChartState.scala`
- `modules/app/src/main/scala/app/state/TreeViewState.scala`
- `modules/app/src/test/scala/app/state/LECChartStateSpec.scala`
- `modules/server-it/src/test/scala/com/risquanter/register/http/HttpTestHarness.scala`
- `modules/server-it/src/test/scala/com/risquanter/register/http/support/StubHttpTestHarness.scala`
- `modules/server-it/src/test/scala/com/risquanter/register/http/SeedReproducibilityItSpec.scala`
- `modules/server-it/src/test/scala/com/risquanter/register/http/HttpApiIntegrationSpec.scala`
- `modules/server-it/src/test/scala/com/risquanter/register/services/MitigationPersistenceItSpec.scala`
- `modules/common/src/main/scala/com/risquanter/register/http/codecs/IronTapirCodecs.scala`
- `modules/common/src/main/scala/com/risquanter/register/http/errors/QueryProblem.scala`
```

Five documents change outside the gated tree and are listed for scope, not for
the hook: `docs/dev/decision-records/ADR-017-tree-api-design.md`,
`docs/dev/decision-records/ADR-015.md` and
`docs/dev/decision-records/ADR-035-error-leakage-prevention.md` (amended),
`docs/dev/decision-records/ADR-040-analysis-read-contract.md` (new, and it does
not exist yet; slice 5 creates it), and
`.claude/skills/adr-constraints/SKILL.md` (ADR-040 placed in its three layers).

The 2026-11-13 re-elevation changed this list. `IronTapirCodecs.scala` no longer
gains the schema it was first to gain, because that schema already exists.
Decision 17 edits it instead, to hold the non-empty collection functions, and
edits `QueryProblem.scala` to declare its givens from them.
`LECCurvesResponse.scala`, `ErrorLocation.scala`, `ValidationMessages.scala`,
`RiskTree.scala` and `MitigationApplication.scala` are edited by slice 1 as
§7.6.5 states. `DecodeFailureStatusSurfaceSpec.scala` and `TreeRevertItSpec.scala`
each build `RiskTreeServiceLive.layer`, and the September list did not name them.
`MitigationSelection.scala` and `ScopeOutcome.scala` are new files in `common`
that receive the types moved out of `server`. `CachedResultResolver.scala`,
`CachedResultResolverLive.scala` and `RiskTreeKnowledgeBase.scala`, and the five
server specs listed after them, name `MitigationSelection` and change their
import and their construction of a selection. `MitigationSelectionRequestSpec.scala`
is no longer written, because the type it named does not exist.

Why each non-obvious entry is here. `QueryServiceLive.scala` loses its private
resolution-failure logger to the shared one. `CascadeTestStubs.scala` is the
only other implementation of `RiskTreeService`, so every signature change
reaches it. `AggregateFreshnessAfterLeafMoveSpec`, `SeedStabilitySpec`,
`RiskTreeControllerSpec`, `RouteSecurityRegressionSpec`,
`WorkspaceLifecycleControllerSpec`, `HttpTestHarness` and `StubHttpTestHarness`
each build `RiskTreeServiceLive.layer`, which now also requires
`MitigationScopeResolverRegistry`. `TreeViewState.scala` and `LECChartState.scala` are the
two browser call sites of the endpoints whose signatures change, and without
them the Scala.js module does not compile.

#### 7.6.14 Terminology impact

Two terms are affected, and the rest of the glossary's mitigation vocabulary is
already current.

**Affected: Part 4's framing, and the selection concept it does not name.** The
decision is design anchor A7 — a selection is any subset of the tree's
mitigations, each with its own scope restriction, and one selection yields one
mitigated valuation per node. The glossary presented inherent and residual as the
two valuations. Under A7 they are the empty and the full selection, and a
selection between them is reachable in a screening query that names a single
mitigation. Part 4 is reframed and a Part 4.5 defines selection and restriction.

**Not affected, checked against the shipped code rather than against this plan.**
A mitigation's three parts; predicate targeting replacing the explicit set
(§8.4-1); the pipeline's one-to-ten bound; precedence's three named values and
its identifier tiebreak; the five result-stage operations; scope-disjoint
mitigations commuting; the parameter-stage arrow over a leaf's two parts; one
control that is relative in one part and absolute in the other being two
mitigations; layer; the raw valuation; the trial default; the mitigation ceiling.

**Decisions 15 and 16 affect no term.** The glossary says a mitigation targets
"a condition that resolves to a set of nodes", and gives "Every leaf under the
Technology portfolio" as the example. Neither sentence says how the condition
names a node, and its screening-query examples name no node. **Nor does
decision 14.** The glossary does not say what a condition does when it refers
to a node that no longer exists.

**M5 cannot be assessed.** §7.7 records a problem space with no design, so it has
no decisions to pair a term against. The assessment is owed when M5 is designed.

**Affected: 3.6 Relative and absolute statements** (approved by the user,
2026-11-15). Decision 11, ruled A, makes a stale statement stay stale until its
author re-affirms it. Decision 9, as re-ruled, makes a statement whose leaf is
deleted a no-op that is not reported. The entry's fix paragraph now says the
fingerprint is taken when the statement was written or last re-affirmed, what
re-affirming records, and what a deleted leaf does.

**Slice 7 affects no term, and neither do decisions 18 to 20.** Slice 7 changes
how a query names a node, and the glossary's only screening-query examples,
`p95(x, "residual")` and `p95(x, m)` in Part 4.5, name no node.

#### 7.6.15 M4 slice 7 — adopting vql-engine 0.19.0 (decisions 15, 16, 18, 19 and 20)

**What this slice changes, in plain terms.** A query or a targeting predicate
names a node through one of two functions, `node_id("01HQ8ZK3…")` and
`node_named("Ransomware Attack")`, in any position that takes a node:
`descendant_of(x, node_id("01HQ8ZK3…"))`. The predicates `named_risk` and
`risk_id` are removed, because `eq(x, node_named(…))` and `eq(x, node_id(…))`
say the same thing (decision 15). A bare quoted name no longer stands for a node
anywhere, so `descendant_of(x, "AppTier")` is written
`descendant_of(x, node_named("AppTier"))` (decision 19). The predicate
`named_mitigation` is renamed `mitigation_named` (decision 18). A stored
targeting predicate may name a node by its identifier only, so
`TargetingPredicate.create` refuses `node_named` (decision 16), and its source
may run to 4096 characters (decision 20). The browser's rewrite of names into
identifiers belongs to the predicate editor, which decision 7 puts outside M4.

**Why it lands before slice 2.** Decision 16 says "the tree write path of slice 2
stores no predicate before that release is adopted". Slice 7 therefore lands
first. It touches no file slice 2 is specified to change except
`TargetingPredicate.scala`, which slice 2 only calls.

**The engine release, as it reaches register.** vql-engine 0.19.0 is tagged
`v0.19.0` in the `vague-quantifier-logic` repository, and its plan is
`docs/PLAN-node-returning-functions.md` there, ruled `NRF-D-1` A. Three surface
changes bear on this slice, read from the sibling checkout:

- `Fragment.Targeting` is `case Targeting(admittedFunctions: Set[SymbolName])`
  in `core/src/main/scala/vql/fragment/Fragment.scala`. `Targeting(Set.empty)`
  admits no function. An admitted application's arguments are checked by the same
  rule, so `node_id(p95(x, "inherent"))` is still refused.
- `TypeCatalog.domainReturningFunctions: Set[SymbolName]` in
  `core/src/main/scala/vql/typed/TypeCatalog.scala` returns "Functions whose
  declared return sort is a domain type".
- A catalog function may return a domain sort. The engine does not check that
  the result is an element of the registered domain, so `node_id` of an
  identifier no node has yields a value every node atom is false on. That is
  decision 14's ruling, reached without code of register's own.

`build.sbt` line 45 pins `vqlEngineVersion = "0.18.0"`, and this slice sets it to
`"0.19.0"`. A first-party `com.risquanter` artifact is exempt from the 14-day
cooldown (ADR-020 §10).

**The tree-independent half of the catalog moves to `common`.**
`TargetingPredicate.create` runs in `common`, and the admitted set is
`domainReturningFunctions` of a catalog holding register's signatures. Today the
whole catalog is built in `RiskTreeKnowledgeBase.schemaFor` in `server`, but only
its literal validators read the tree. The sorts, constants, functions and
predicates do not. So they are declared once in `FolSymbols`, and `schemaFor`
builds its catalog from them plus the validators. `TypeCatalog`'s constructor is
private and its `copy` is private with it, so `schemaFor` calls
`TypeCatalog.unsafe` with the shared parts rather than extending a shared value.

One consequence follows and is in scope. `FolSymbols.reservedNames` is today "A
manually maintained mirror of the predicate symbol names declared in the
`RiskTreeKnowledgeBase` catalog", kept in `common` because "the `server`-side
catalog is not on the dependency graph". Once the signatures are in `common`,
that reason no longer holds, so the set is derived from them. The C4 test in
`RiskTreeKnowledgeBaseSpec`, which asserts the set equals the catalog's symbol
union, stays and now passes by construction.

**New and changed signatures — `modules/common/src/main/scala/com/risquanter/register/common/FolSymbols.scala`.**

```scala
  /** The query language's node-returning functions: each names one node by a
    * literal, and may stand in any position that takes a node.
    *
    * `symbol` is the name the query engine binds, so it is declared rather than
    * derived from the case name (ADR-037).
    *
    * {{{
    * descendant_of(x, node_id("01HQ8ZK3…"))
    * eq(x, node_named("Ransomware Attack"))
    * }}}
    */
  enum NodeFunction(val symbol: String):
    case ById   extends NodeFunction("node_id")
    case ByName extends NodeFunction("node_named")

  /** The query language's predicates. `symbol` is the name the engine binds
    * (ADR-037). */
  enum QueryPredicate(val symbol: String):
    case Leaf             extends QueryPredicate("leaf")
    case Portfolio        extends QueryPredicate("portfolio")
    case ChildOf          extends QueryPredicate("child_of")
    case DescendantOf     extends QueryPredicate("descendant_of")
    case LeafDescendantOf extends QueryPredicate("leaf_descendant_of")
    case GtLoss           extends QueryPredicate("gt_loss")
    case GtProb           extends QueryPredicate("gt_prob")
    case Eq               extends QueryPredicate("eq")
    case MitigationNamed  extends QueryPredicate("mitigation_named")
    case MitigationIdOf   extends QueryPredicate("mitigation_id")
    case Mitigate         extends QueryPredicate("mitigate")
    case Mitigated        extends QueryPredicate("mitigated")
    case Unmitigated      extends QueryPredicate("unmitigated")

  // on QuerySort, beside `symbol`:
  /** The type the engine's catalog declares for this sort. */
  def typeId: TypeId = TypeId(symbol)

  /** The tree-independent half of the knowledge base's catalog: every sort,
    * constant, function and predicate signature. The server adds the literal
    * validators, which read the tree.
    */
  object Signatures:
    val types: Set[TypeDecl]
    val constants: Map[String, TypeId]
    val functions: Map[SymbolName, FunctionSig]
    val predicates: Map[SymbolName, PredicateSig]

    /** The signatures as a catalog with no literal validator. It decides which
      * functions a targeting predicate admits, and binds nothing. */
    val catalog: TypeCatalog

    /** The functions a targeting predicate admits: those returning a node.
      *
      * {{{
      * targetingFunctions  // Set(SymbolName("node_id"), SymbolName("node_named"))
      * }}}
      */
    val targetingFunctions: Set[SymbolName]

  val reservedNames: Set[String]   // derived: function ∪ predicate ∪ constant names of `Signatures`
```

The bodies are the maps `schemaFor` declares today, with four changes:
`named_risk` and `risk_id` are gone, `node_id` and `node_named` are added,
`named_mitigation` is `mitigation_named` (decision 18), and every name is read
from `ValueFunction`, `NodeFunction`, `QueryPredicate` or `ValuationBasis`:

```scala
    val functions: Map[SymbolName, FunctionSig] = Map(
      SymbolName(ValueFunction.P95.symbol) -> FunctionSig(List(node, mitigation), loss),
      SymbolName(ValueFunction.P99.symbol) -> FunctionSig(List(node, mitigation), loss),
      SymbolName(ValueFunction.Lec.symbol) -> FunctionSig(List(node, loss, mitigation), probability),
      SymbolName(NodeFunction.ById.symbol)   -> FunctionSig(List(nodeIdLiteral), node),
      SymbolName(NodeFunction.ByName.symbol) -> FunctionSig(List(nodeNameLiteral), node)
    )
```

Family search.
- `NodeFunction` joins the declared-symbol enums of `FolSymbols`, whose member
  `enum ValueFunction(val symbol: String)` carries `case P95 extends
  ValueFunction("p95")`. No existing enum names a node-returning function.
- `QueryPredicate` joins the same family. Its cases are the bare predicate
  strings that `schemaFor`, the dispatcher and `reservedNames` each spell out
  today. Those three places are what make it a recognised set, and the
  `boyscout` skill's obligation 4 creates it.
- `Signatures` has no existing family. No type in `common` holds catalog
  signatures, and the one in `server` is the `Schema` case class, which also
  holds the tree and the name maps.
- `QuerySort.typeId` replaces the eight
  `val NodeSort: TypeId = TypeId(QuerySort.Node.symbol)` declarations in
  `RiskTreeKnowledgeBase`'s companion. Those vals stay as the server's names
  and are written `QuerySort.Node.typeId`.

**`modules/common/src/main/scala/com/risquanter/register/domain/data/TargetingPredicate.scala`.**
The fragment check admits the node functions, and a sixth check refuses a name:

```scala
  private def checkFragment(formula: Formula[FOL]): Either[ValidationError, Unit] =
    FragmentCheck.check(formula, Fragment.Targeting(FolSymbols.Signatures.targetingFunctions))
      .left.map(v => err(fragmentProblem(v)))

  /** A stored predicate names a node by its identifier only, so a name cannot
    * follow a rename onto a different node. */
  private def requireNoNodeName(formula: Formula[FOL]): Either[ValidationError, Unit]

  /** The function names applied anywhere in the formula's terms, nested
    * applications included. */
  private def appliedFunctions(formula: Formula[FOL]): Set[String]
```

**Superseded by §7.6.19:** `requireNoNodeName` and `appliedFunctions` are
deleted. The engine refuses `node_named` as a function the targeting fragment
does not admit. Do not implement the two signatures above.

`requireNoNodeName` joins the three accumulated checks in `create`, so a
predicate breaking two rules reports both. It looks for `node_named` alone. A
quoted literal in a node position binds nowhere after decision 19, so it needs no
check of its own.

**`modules/common/src/main/scala/com/risquanter/register/domain/errors/ErrorLocation.scala`**
gains one `FieldProblem` case, beside `TargetingMitigationStateReferenced`:

```scala
  case TargetingNodeNameReferenced
  // in the code mapping:
  case TargetingNodeNameReferenced                => ValidationErrorCode.CONSTRAINT_VIOLATION
```

**`modules/common/src/main/scala/com/risquanter/register/domain/data/iron/ValidationMessages.scala`**
gains its sentence:

```scala
    case FieldProblem.TargetingNodeNameReferenced    =>
      "A targeting predicate names a node by its identifier, node_id(\"…\"), never by its name"
```

The sentence for `TargetingFunctionNotAllowed`, "Targeting predicates may not use
function application", stops being true once `node_id` is admitted. It becomes
"Targeting predicates may apply no function other than node_id(\"…\")".

This is the refusal's wire shape decision 16 left to the elevation. It is a case
of the existing `FieldProblem` coproduct, so it crosses in a `Rejected` at
`FieldName.TargetingSource` with the other targeting refusals, and needs no new
type.

**`modules/server/src/main/scala/com/risquanter/register/foladapter/RiskTreeKnowledgeBase.scala`.**

- `schemaFor` builds `TypeCatalog.unsafe(Signatures.types, Signatures.constants,
  Signatures.functions, Signatures.predicates, literalValidators)`. Its validators
  lose the `nodeSort` entry (decision 19), so the node sort reads no literal, as
  the mitigation sort reads none today.
- The dispatcher's `functions` gains the two node functions. Each returns the
  `NodeId` its argument's validator produced:
  ```scala
      SymbolName(NodeFunction.ById.symbol)   -> (args => args(0).extract[NodeId]),
      SymbolName(NodeFunction.ByName.symbol) -> (args => args(0).extract[NodeId])
  ```
- The `named_risk` and `risk_id` entries are removed, and the
  `named_mitigation` key is `mitigation_named`. Every predicate key is read
  from `QueryPredicate`.
- The scaladoc's sort, function and predicate tables state the new catalog.

**`MitigationScopeResolverLive.scala`.** Its comment on `satisfyingIds` says bind
"fails when a quoted node was renamed or deleted". Under decision 16 that no
longer arises: a deleted node's identifier binds and matches nothing (decision 14).
What remains is a stored predicate the current catalog cannot read. The comment is
corrected to say so.

**`QuerySort.NodeReferences`** names the sorts whose unreadable literal means an
absent node, today `Set(Node, NodeNameLiteral)`. After decision 19 the `Node`
sort reads no literal, so the set is `Set(NodeNameLiteral)`.

A quoted literal in a position whose sort has no validator raises
`TypeCheckError.UnknownConstantOrLiteral`. This is vql-engine 0.19.0's
`QueryBinder.scala`, lines 209 to 217:

```scala
            catalog.literalValidators.get(expected) match
              case Some(v) => ...
              case None    =>
                Left(List(TypeCheckError.UnknownConstantOrLiteral(LiteralText(name))))
```

`BindProblem` reads that error as `UnknownConstant`. Today `namesAbsentNode`
answers `true` for it, and `describe` says "Nothing in this tree is named …".
After decision 19 both are wrong for `descendant_of(x, "AppTier")` when
`AppTier` exists, and they are already wrong for `p95(x, "Firewall")`, whose
mitigation position reads no literal. A node named by a name no node has now
arrives as `UnreadableLiteral` at `NodeNameLiteral`, through `node_named`, and
that case keeps its sentence and its absent-node answer. So in
`modules/common/src/main/scala/com/risquanter/register/http/errors/BindProblem.scala`:

```scala
  def namesAbsentNode(problem: BindProblem): Boolean = problem match
    case UnreadableLiteral(_, sort)    => QuerySort.NodeReferences.contains(sort)
    case UnknownConstant(_) | UnknownPredicate(_) | UnknownFunction(_) | ArityMismatch(_, _, _, _) |
         SortMismatch(_, _, _) | ConflictingSorts(_, _, _) | UnconstrainedVariable(_) | NotQuantifiable(_) => false

    case UnknownConstant(text) =>
      s"${doubleQuoted(text.value)} stands where the query takes no quoted text. A node is written node_named(\"…\") or node_id(\"…\")"
```

A query whose only problem is such a literal therefore answers `BIND_FAILED`
where it answered `UNKNOWN_REFERENCE`.

**The source bound (decision 20).** `TargetingSource` is
`String :| (MinLength[1] & MaxLength[256])` in `OpaqueTypes.scala`, and
`TargetingPredicate` restates 256 as `MaxSourceLength`. Both become 4096.
Widening the bound only admits more, so every stored source still decodes.

A source of 4096 characters can hold 260 nested parentheses, which overflow
vql-engine 0.19.0's parser stack (decision 20). `TargetingPredicate.create`
parses every stored source again on read, so one such source stored in a tree
would end the server process on each read of that tree. A depth bound in the
engine's parser, vql-engine T-014, removes this.

**Documents swept by this slice.**
- ADR-029 §3, row `TargetingPredicate.create`: "restricted to the targeting
  fragment (no quantifiers, no function terms)" becomes "restricted to the
  targeting fragment (no quantifiers, and no function term other than a
  node-returning function)". "no mitigation-state predicate" gains "and no node
  name". The length figure follows decision 20.
- ADR-028, the predicate table rows for `named_risk` and `risk_id` (lines 110
  and 111), are replaced by function rows for `node_id` and `node_named`. The
  `named_mitigation` row (line 112) is renamed `mitigation_named`.
- ADR-028 appendix, the same rows (lines 56, 57 and 63), and the mention on
  line 77.
- `docs/user/VQL-QUERY-EXAMPLES.md`, section "Selecting one risk, or a set
  picked by hand", and the reference table in `docs/user/API-TUTORIAL.md`
  (lines 227 and 228).
- `examples/demo-enterprise-curl.sh` and `examples/demo-enterprise-httpie.sh`,
  queries Q-E to Q-H. Every quoted name in a node position is rewritten as
  `node_named(…)` too (decision 19), in those two scripts,
  `examples/demo-simple-curl.sh`, `examples/demo-simple-httpie.sh`,
  `examples/stage-screenshots.sh`, and the two user documents.
- `docs/dev/TODO.md` item 67 is closed.
- `README.md`, the three query examples, which also gain the mitigation
  argument `"inherent"` their value functions take.

**Terminology impact.** None. `docs/user/TERMINOLOGY.md` names no query keyword
and no length bound.

**Tests.**
- `TargetingPredicateSpec`:
  - `descendant_of(x, node_id("<ulid>"))` is accepted;
  - `p95(x, "inherent")` and `node_id(p95(x, "inherent"))` are refused with
    `TargetingFunctionNotAllowed`;
  - `eq(x, node_named("Web"))` is refused with `TargetingNodeNameReferenced`;
  - a predicate holding both a quantifier and `node_named` reports both
    refusals.
- `RiskTreeKnowledgeBaseSpec`:
  - `eq(x, node_named("Web"))` and `eq(x, node_id(<Web's id>))` each satisfy
    exactly Web;
  - `descendant_of(x, node_id(<an id no node has>))` satisfies nothing, and its
    negation under `leaf(x)` satisfies every leaf (decision 14);
  - `named_risk` and `risk_id` are unknown predicates;
  - `targetingFunctions` is exactly the two node functions;
  - the C4 test is unchanged.
- `MitigationScopeResolverSpec`:
  - the predicates written with names are rewritten with `node_id`;
  - the "malformed id vs unknown name" case becomes `node_id("not-an-id")`, an
    unreadable `NodeIdLiteral`;
  - a predicate naming a deleted node's identifier resolves without it.
- `RiskTreeServiceLiveSpec`:
  - `cyberControl` is built from the created tree's identifier;
  - slice 3's renamed-node case becomes two cases. A rename leaves the scope
    unchanged. A stored predicate using a predicate the catalog no longer
    holds, `named_risk(x, "Fraud")` written through the repository, answers
    `UnknownPredicate`.
- `BinderIntegrationSpec`: `descendant_of(x, "AppTier")` with `AppTier` in
  the tree raises `UnknownConstantOrLiteral`.
- `modules/common/src/test/scala/com/risquanter/register/http/errors/BindProblemSpec.scala`
  asserts today that `namesAbsentNode(UnknownConstant(literal("Cyber")))` holds
  and pins `describe`'s sentence for it. Both assertions change, because the
  behaviour they pin changes under decision 19: `namesAbsentNode` is `false` for
  `UnknownConstant`, and `describe` gives the new sentence.
- `QueryServiceLiveSpec`, `QueryProblemFromQueryErrorSpec` and
  `QueryRequestSpec` replace `named_risk` with `eq(x, node_named(…))`.
- `RiskTreeKnowledgeBaseSpec` writes `mitigation_named` where it writes
  `named_mitigation`.
- `TargetingPredicateSpec`: a source of 4096 characters is accepted, and one
  of 4097 is refused with the length problem.
- The quoted-name node positions in
  `MitigationScopeResolverSpec`, `RiskTreeKnowledgeBaseSpec`,
  `BinderIntegrationSpec`, `QueryEndpointSpec`, `DemoSimpleScriptSpec` and
  `DemoEnterpriseScriptSpec` are rewritten as `node_named(…)`, with their
  assertions unchanged.

**Commands.** These are the same four commands as every slice, in §7.6.11, with
the leaked-state cleanup before `sbt 'serverIt/test'`. Slice 7 changes shipped
code, so it takes a PATCH bump.

**ADR alignment.**
- ADR-029: deviates where decision 15 ruled it gives way, and is amended in this
  slice as stated above.
- ADR-028: the predicate tables are amended in this slice.
- ADR-037: compliant. The new symbols are enums with declared spellings, and the
  predicate strings become a set.
- ADR-020: compliant. The pin is exact, and the artifact is first-party.
- ADR-035 §5: compliant. A `BindProblem` still carries literals within their
  alphabets, and the engine's literal alphabet is unchanged by 0.19.0.
- ADR-001 and ADR-039: compliant. `create` stays the one boundary, and the
  stored-read path decodes through it.
- ADR-018: compliant. `node_id` returns the existing `NodeId`.

**Inventory.** `QueryServiceLive.scala` carries `named_mitigation` in a comment,
and that comment is renamed with the predicate. Every source file named above is
on `PLAN-RISKTRANSFORM-INVENTORY.md` except one:
- `modules/common/src/test/scala/com/risquanter/register/http/errors/BindProblemSpec.scala`

#### 7.6.16 M4 slice 8 — adopting vql-engine 0.20.0 (approved by the user, 2026-11-15)

**Landed, 0.20.5, all tiers green including BATS.**

**What this slice changes, in plain terms.** vql-engine 0.20.0 bounds parse
depth, which is that repository's T-014. Its plan is
`docs/PLAN-parse-depth-bound.md` in the `vague-quantifier-logic` repository.
`FOLParser.parse` and `VagueQueryParser.parse` make one pass over the tokens
before parsing. That pass, `parser.NestingBound.check`, refuses a text whose
parentheses nest deeper than `MaxParenthesisDepth = 64`, or which holds more
than `MaxOperators = 256` operator tokens and quantified variables. Both limits
are fixed by the engine. The lexer is iterative. Text inside both limits parses
to the same tree as under 0.19.0.

The refusal reaches register in two forms:
- `ParseError.Nesting(failure: NestingFailure, position: SourcePosition)`,
  whose position is always `SourcePosition.Unknown`;
- `ParseRefusal.Nesting(failure: NestingFailure)`.

This slice lands before slice 2, which is the first to store a predicate. It
also closes a crash the query endpoint has under 0.19.0, where about 524
characters of nested parentheses overflow the stack.

**`build.sbt`:** `vqlEngineVersion` goes from `"0.19.0"` to `"0.20.0"`. A
first-party artifact is exempt from the cooldown (ADR-020 §10).

**`modules/common/src/main/scala/com/risquanter/register/http/errors/QueryProblem.scala`:**

```scala
/** Why the parser refused the text before reading it: a limit on its nesting
  * was passed. The engine's `parser.NestingFailure`. */
@jsonDiscriminator(QueryPosition.TagField)
enum NestingProblem:
  case ParenthesesTooDeep(limit: NonNegativeInt)
  case TooManyOperators(limit: NonNegativeInt)

// ParseProblem gains
  case Nesting(failure: NestingProblem)

// fromRefusal gains
    case ParseRefusal.Nesting(failure) => nesting(failure).map(Nesting(_))

// fromFormulaError gains
    case FormulaParseError.Nesting(failure, position) =>
      for
        position <- QueryPosition.fromSource(position)
        failure  <- nesting(failure)
      yield Positioned(position, Nesting(failure))

  private def nesting(failure: NestingFailure): Either[String, NestingProblem]
```

The family is the register enums that mirror an engine enum. `LexProblem`
mirrors `lexer.LexFailure`, and no existing type describes a nesting limit. The
limit reuses `NonNegativeInt` and the existing `count`, as `FractionOutOfRange`
does. The two sentences are "The text nests its parentheses deeper than 64
levels" and "The text holds more than 256 operators and quantified variables",
with no character clause, because the position is `Unknown`. ADR-035 §5
permits the case: it carries the engine's constant limit and no text of the
caller's.

**Tests.**
- `ParseProblemSpec`: both mappings and both sentences.
- `QueryRequestSpec`: a scope of 300 conjoined atoms, parsed by the engine,
  gives `Unparseable(Nesting(TooManyOperators(256)))`.
- `TargetingPredicateSpec`: 65 nested parentheses give
  `TargetingPredicateUnparseable` carrying `Nesting(ParenthesesTooDeep(64))`.

#### 7.6.17 M4 slice 6 — the selection interface and the user documentation

**Status: approved by the user on 2026-11-17, the override edit popup's
signatures included, and implemented on 2026-11-17.** No decision is open. §7.6.12 decision 21 placed the popup in the Design view on 2026-11-16. Everything else below
is derived from rulings already given, and each derivation names the ruling it
rests on.

**What this slice changes, in plain terms.** The server already answers every
question the interface needs. The structure read returns each mitigation's
resolved scope and the ids of stale overrides (slice 3). The curve read takes a
selection and answers each node with its mitigation-free reading and, where the
selection reaches the node, a second reading (slice 1). The browser uses none of
it. It sends the empty selection, keeps only the mitigation-free curve, and
drops the scopes on arrival. This slice builds the interface §7.4 lists, and
writes the user documentation §7.4.1 lists.

**What this slice does not build.** No screen creates a mitigation or writes a
targeting predicate. §7.6.12 decision 7 ruled that M4 ships selection and
visualisation only, and that the predicate editor gets its own plan document.
The browser's change-notification consumer is M5 (§7.7, Decision 1).

##### The selection, and who owns it

A selection is a `MitigationSelection.Enumerated`, the type the request body
already carries. The browser holds the same type, because
`MitigationSelection.create` is the only way to build one and its bounds then
hold in the browser too (ADR-001, ADR-040 §2). No second selection type is
written: the pair of lists `create` takes is the selection's statement, and the
interface edits that statement through `create`.

Two owners, by Decision 6. The baseline is the active tab, not a slot, so its
selection lives in `CompareState` beside `baselineAt`. A comparand's selection
is part of its `SlotCoordinate`, because two slots differing only in selection
must be distinct pairs.

**`modules/app/src/main/scala/app/state/CompareState.scala`:**

```scala
final case class SlotCoordinate(
  branch: BranchChoice,
  treeOverride: Option[TreeId],
  at: Option[CommitHash],
  selection: MitigationSelection.Enumerated
):
  def samePairAs(other: SlotCoordinate, activeTree: Option[TreeId]): Boolean   // compares selection too
  def collidesWith(
    activeBranch: BranchChoice, activeTree: Option[TreeId],
    activeAt: Option[CommitHash], activeSelection: MitigationSelection.Enumerated
  ): Boolean
  /** Same branch, effective tree and pin, whatever the selections. */
  def samePlaceAs(other: SlotCoordinate, activeTree: Option[TreeId]): Boolean

object SlotCoordinate:
  def activeTab(branch: BranchChoice, at: Option[CommitHash], selection: MitigationSelection.Enumerated): SlotCoordinate

/** Which readings a view draws for each charted node. */
enum CurveDisplay:
  case Inherent, Mitigated, Both

final class CompareSlotState(val defaultPalette: Vector[HexColor]):
  // existing members unchanged
  val display: Var[CurveDisplay] = Var(CurveDisplay.Mitigated)
  /** The node selection a copy carries until its tree loads. */
  val pendingSeed: Var[Option[Set[NodeId]]] = Var(None)
  /** The slot's selection, derived from `target` like `atSignal`. */
  val selectionSignal: Signal[MitigationSelection.Enumerated]
  /** The slot's (branch, tree override, pin), distinct, so a selection change
    * does not re-fire what depends on the place only. */
  val placeSignal: Signal[Option[(BranchChoice, Option[TreeId], Option[CommitHash])]]
  def setSelection(selection: MitigationSelection.Enumerated): Unit

final class CompareState:
  // existing members unchanged
  val baselineSelection: Var[MitigationSelection.Enumerated] = Var(MitigationSelection.Inherent)
  val baselineDisplay: Var[CurveDisplay] = Var(CurveDisplay.Both)
  /** Claim the next free comparand slot and copy `source` into it. `None` when every slot is in use. */
  def copyToNextFree(source: SideSnapshot): Option[Int]

/** A side's complete state as copy-for-compare duplicates it (OD-3). */
final case class SideSnapshot(coordinate: SlotCoordinate, nodeSelection: Set[NodeId], display: CurveDisplay)
```

`removeRow` also resets `display` and `pendingSeed`. `at` loses its `= None`
default under the boyscout rule, and every call site passes it.
`excludedBranchValues` and `excludedTreeOverrideValues` build their candidate
as the coordinate the pick produces, because `samePairAs` now compares the pin
and the selection. A branch pick reads the head under no mitigation. A tree
pick keeps the slot's pin and resets its selection, by the tree-switch rule
below. Before, the tree-override candidate passed no pin, so it compared as
live head whatever the slot's own pin was.

**Why the two display defaults differ.** OD-3 rules that "comparand slots with
a selection display their variant curves only (baseline shows raw)", and §7.4
calls for "within-view variant curves beside the inherent one". `Both` on the
baseline satisfies both statements. With the baseline's selection empty, which
is the start of the copy-for-compare flow OD-3 describes, `Both` draws the
mitigation-free reading only. With a selection, it draws both readings. A
comparand defaults to `Mitigated`. OD-3c ruled the control as a per-view and
per-slot tri-mode, so the user changes either default.

**Family search.** `CurveDisplay` joins the app's display enums in
`CompareState.scala`, beside `CompareLayout` (`case Overlay, SideBySide`). No
existing enum names readings. `SideSnapshot` has no existing type holding a
coordinate with a node selection. `CompareTarget.Target` holds the coordinate
only.

##### Editing a selection

**`modules/app/src/main/scala/app/state/SelectionEdit.scala` (new):**

```scala
/** How much of one mitigation a selection applies. */
enum MitigationToggle:
  case Off, Partial, On

/** The interface's edits of a selection, each built through `MitigationSelection.create`. */
object SelectionEdit:
  def toggleOf(selection: MitigationSelection.Enumerated, id: MitigationId): MitigationToggle
  def appliesAt(selection: MitigationSelection.Enumerated, id: MitigationId, node: NodeId): Boolean
  /** Off or Partial becomes On; On becomes Off. */
  def toggleWhole(selection: MitigationSelection.Enumerated, id: MitigationId): Validation[ValidationError, MitigationSelection.Enumerated]
  /** Flip the mitigation at one node of its resolved scope. */
  def toggleAt(
    selection: MitigationSelection.Enumerated, id: MitigationId, node: NodeId, scope: Set[NodeId]
  ): Validation[ValidationError, MitigationSelection.Enumerated]
  /** The part of the selection naming mitigations the tree holds, and the ids dropped. */
  def present(
    selection: MitigationSelection.Enumerated, held: Set[MitigationId]
  ): Validation[ValidationError, (MitigationSelection.Enumerated, Set[MitigationId])]
```

`toggleAt` reads the resolved scope, because a per-node change to a mitigation
that is `On` leaves it applied at every other node of its scope:

```
On,           Ctrl+Click n   → NodesOnly(scope − n), or Off when that is empty
NodesOnly(s), Ctrl+Click n   → NodesOnly(s ⊕ n), On when that equals scope, Off when empty
Off,          Ctrl+Click n   → NodesOnly({n}), or On when scope is {n}
```

A failed edit leaves the selection unchanged. It cannot occur while the ids come
from the loaded tree, because the tree holds both of `create`'s bounds
(`RiskTree.MaxMitigations`, `RiskTree.MaxNodes`).

**Family search.** `SelectionEdit` is an operations object over
`MitigationSelection`, like `ColorAssigner` over colour maps. It restates no
rule: every result is built by `create`. `MitigationToggle` has no existing
equivalent. `ScopeRestriction` states how far a selected mitigation reaches,
and holds no `Off` case.

##### The structure read in the browser

**`modules/app/src/main/scala/app/state/TreeViewState.scala`:**

```scala
final class TreeViewState(
  keySignal: StrictSignal[Option[WorkspaceKeySecret]],
  treeListState: TreeListState,
  userIdAccessor: () => Option[UserId.Authenticated],
  activeBranchSignal: StrictSignal[BranchChoice],
  atSignal: StrictSignal[Option[CommitHash]],
  selectionSignal: StrictSignal[MitigationSelection.Enumerated],
  display: Signal[CurveDisplay],
  userPalette: Signal[Vector[HexColor]],
  branchDisplay: Option[BranchChoice => String]
):
  /** The structure read as answered. The fetch pipeline writes it. */
  val structure: StrictSignal[LoadState[TreeStructureResponse]]
  /** Derived from `structure`. */
  val selectedTree: StrictSignal[LoadState[RiskTree]]
  /** Selected mitigations the tree at this revision does not hold. */
  val absentSelected: Signal[Set[MitigationId]]
```

The existing defaults on `userIdAccessor`, `activeBranchSignal`, `atSignal` and
`userPalette` go. `atSignal` and `userPalette` are not `Option`s, but every
caller then states every input, as the new two must be stated. A selection
change re-reads the current curves at the same pin, as a rewind does
(`chartState.reloadCurrentCurves()`). `selectedTree` stops being a `Var`, and
its ten `.signal` call sites drop that member.

**`modules/app/src/main/scala/app/state/MitigationReadout.scala` (new):**

```scala
/** What the tree card shows for one node: mitigations scoped at it, or only below it. */
enum CoverageBadge:
  case Scoped(mitigations: NonEmptyChunk[Mitigation])
  case BelowOnly(mitigations: NonEmptyChunk[Mitigation])

/** Lookups over one structure read. */
object MitigationReadout:
  /** In precedence order, `(precedence.key, id.value)`, the order application uses. */
  def mitigations(response: TreeStructureResponse): List[Mitigation]
  def scopeOf(response: TreeStructureResponse, id: MitigationId): Set[NodeId]
  def failuresOf(response: TreeStructureResponse, id: MitigationId): Option[NonEmptyChunk[BindProblem]]
  def scopingAt(response: TreeStructureResponse, node: NodeId): List[Mitigation]
  def badgeAt(response: TreeStructureResponse, node: NodeId): Option[CoverageBadge]
  /** Each node the predicate names, with its name in this tree version. */
  def namedNodes(response: TreeStructureResponse, id: MitigationId): List[(NodeId, Option[SafeName.SafeName])]
```

**Family search.** `TreeStructureResponse` already holds the tree, the scope
entries and the stale ids. This object adds lookups over it and holds no data
of its own. `CoverageBadge` has no existing equivalent.

**`modules/common/src/main/scala/com/risquanter/register/domain/data/TargetingPredicate.scala`:**

```scala
  /** The nodes the predicate names by `node_id("…")`, in source order. The
    * stored source already passed `create`, so the re-parse cannot fail. */
  def referencedNodes(predicate: TargetingPredicate): List[NodeId]
```

The structure read returns identifiers, and the interface shows a name for each
one by looking it up in the tree it holds (§7.6.12 decision 15). An identifier
no node has shows as the identifier alone, and is not flagged (decision 14).

##### Reading curves under a selection

**`modules/app/src/main/scala/app/state/LECChartState.scala`:**

```scala
final class LECChartState(
  keySignal: StrictSignal[Option[WorkspaceKeySecret]],
  selectedTreeId: StrictSignal[Option[TreeId]],
  selectedTree: StrictSignal[LoadState[RiskTree]],
  userIdAccessor: () => Option[UserId.Authenticated],
  branchAccessor: () => BranchChoice,
  atAccessor: () => Option[CommitHash],
  selectionAccessor: () => MitigationSelection.Enumerated,
  display: Signal[CurveDisplay],
  userPalette: Signal[Vector[HexColor]],
  origin: Signal[Option[String]]
):
  val curveCache: Var[LoadState[Map[NodeId, List[LECNodeSeries]]]]

object LECChartState:
  /** The readings a view draws, per node, under `display`. */
  def readings(curves: Map[NodeId, List[LECNodeSeries]], display: CurveDisplay): Map[NodeId, List[(CurveVariant, LECNodeCurve)]]
  def deriveDropped(selected: Set[NodeId], cache: LoadState[Map[NodeId, List[LECNodeSeries]]]): Set[NodeId]
```

`readings` replaces `inherentCurves`. `Inherent` keeps the reading whose
`withMitigations` is empty. `Mitigated` keeps the other reading where the node
has one, and the mitigation-free reading where it does not, because a node the
selection does not reach has that as its figure under the selection. `Both`
keeps every reading. The variant is read off the reading
(`withMitigations` empty or not), never off the display mode, so a curve's
marker always says which valuation it is (ADR-040 §4).

`loadCurves` builds the request as `SelectionEdit.present` then
`LECCurvesMultiRequest.create`. A refusal from either lands in the cache as
`LoadState.Failed(LocalProblem.FormInvalid(errors))`, the browser's case for
"the form's own validation rejected the input before it was sent". This
replaces the `getOrElse(throw …)` slice 1 left (§7.6.5). `present` drops
selected mitigations the tree at this revision does not hold, because ADR-040
§3 refuses a request naming one, and `TreeViewState.absentSelected` names them
in a notice beside the chart. A rewind keeps the selection, as it keeps the
node selection.

##### Drawing a reading

**`modules/app/src/main/scala/app/chart/LECSpecBuilder.scala`:**

```scala
/** Which valuation a drawn curve is. `markerShape` is the Vega-Lite shape name,
  * a contract with Vega rather than a serialised spelling. */
enum CurveVariant(val markerShape: String):
  case Inherent  extends CurveVariant("circle")
  case Mitigated extends CurveVariant("triangle-up")

final case class ChartSeries(
  curve: LECNodeCurve, variant: CurveVariant, colour: HexColor,
  seriesId: String, label: String, origin: Option[String]
)

object LECSpecBuilder:
  /** One marker every this many loss ticks, chosen by this project: ten markers on a curve of 100 ticks. */
  val MarkerStride: Int = 10
  def build(
    curves: Vector[(LECNodeCurve, CurveVariant, HexColor)],
    origin: Option[String], width: Int, height: Int,
    pinned: Option[PinnedAxes], responsive: Boolean, zoomable: Boolean
  ): js.Dynamic
```

Colour stays node identity, and the variant is a point-marker shape (Decision
7). A mitigated series' id is the node id followed by `~mitigated`, so a node's
two readings are two series. The mitigation-free series keeps the bare node id,
so every existing single-reading chart is unchanged. A shape legend names the
two variants. The defaults on `width`, `height`, `responsive` and `zoomable`
stay. They are not `Option`s, and every caller already relies on them.

**`modules/app/src/main/scala/app/chart/ColorAssigner.scala`** and
**`CompareColorAssigner.scala`** carry the variant through.
`pairWithColors` takes `Map[NodeId, List[(CurveVariant, LECNodeCurve)]]` and
returns `Vector[(LECNodeCurve, CurveVariant, HexColor)]`.
`OverlaySide.curves` takes the same map, and the series id gains the variant
suffix ahead of the slot label.

##### The tree card

**`modules/app/src/main/scala/app/components/MitigationPanel.scala` (new)**, a
stateless component (ADR-019 Pattern 5) at the top of each card's body:

```scala
object MitigationPanel:
  def apply(
    structure: Signal[LoadState[TreeStructureResponse]],
    selection: Signal[MitigationSelection.Enumerated],
    onToggleWhole: MitigationId => Unit,
    locked: Signal[Boolean]
  ): HtmlElement
```

There is one line per mitigation, in precedence order. Each line has:
- a tri-state checkbox, indeterminate for `Partial`;
- the name, and the stage;
- a warning when the predicate does not bind, `Failed`, with each
  `BindProblem.describe` sentence in its tooltip;
- the stale badge for an id in `staleMitigationIds`;
- the predicate's source in its tooltip, each `node_id` shown with its name.

A mitigation whose scope is empty gets no mark (decision 14). The panel is
locked while the row mirrors the baseline, as the node selection is.

**`modules/app/src/main/scala/app/views/TreeDetailView.scala`** gains these
parameters:

```scala
    structure: Signal[LoadState[TreeStructureResponse]],
    selection: Signal[MitigationSelection.Enumerated],
    onSelectionEdit: (MitigationSelection.Enumerated => Validation[ValidationError, MitigationSelection.Enumerated]) => Unit,
```

It renders the same tree from `structure` that it renders today. Under each
node it renders one child-styled row per mitigation whose resolved scope holds
that node. On each row:
- the tick shows `SelectionEdit.appliesAt`;
- Ctrl+Click calls `toggleAt` through `onSelectionEdit`;
- the stale badge shows on an absolute statement's row.

Each node row carries its `CoverageBadge`. `Scoped` is drawn solid,
`BelowOnly` faint, and each lists the mitigations in its tooltip (§7.4's
two-tier badges). `onSelectionEdit` takes the edit rather than the result, so
the owner applies it to the current value, and two edits in one tick cannot
overwrite each other. The owner is `CompareState.baselineSelection` or
`CompareSlotState.setSelection`.

**`modules/app/src/main/scala/app/views/AnalyzeView.scala`** carries the
remaining wiring:
- **Display mode.** A three-way display control sits in each card's action row,
  bound to `baselineDisplay` or the slot's `display`.
- **Copy-for-compare.** A copy button sits on the baseline card and on every
  comparand card. It calls `copyToNextFree`, and is blocked with
  `BlockedMessages.compareFull` when no slot is free.
- **A copied slot's tree.** A copied slot starts with its source's coordinate.
  So the tree-loading rule loads a slot's tree whenever it shares a place with
  the active tab (`samePlaceAs`). Before, it deselected on any collision.
- **What stays inert.** Engagement still drops a slot whose whole coordinate
  equals the active tab's or an earlier slot's. A copy therefore draws nothing
  until its selection, pin or tree diverges. That is Decision 6's point: no
  coordinate change could otherwise differentiate it.
- **Seeding a copy.** `seedCompareCard` takes `pendingSeed` ahead of
  `computeSeed` when one is set, and clears it.
- **Resetting a selection.** A tree switch resets the selection of the side
  whose tree changed to `Inherent`, as it resets the node selection. A rewind
  does not.
- **Diff and history reloads.** Every subscription that reloads a slot's diff or
  history reads `placeSignal` instead of `target.signal`. A tick then fetches
  curves only.

**`modules/app/src/main/scala/app/views/NoticeMessages.scala` (new)** holds the
sentences a view shows beside a control. `BlockedMessages` says why a button is
disabled and `ErrorMessages` says what failed, and neither fits a notice:

```scala
object NoticeMessages:
  def droppedSelections(count: Int): String     // the existing inline sentence, moved
  def absentMitigations(count: Int): String     // "n selected mitigation(s) not present at this point in time"
  val SelectionMirrored: String                 // TreeDetailView's existing inline sentence, moved
```

`Main` passes each `TreeViewState` its selection and display signals. The
baseline gets `compareState.baselineSelection.signal` and `baselineDisplay`. A
slot gets `selectionSignal.observe(using unsafeWindowOwner)` and its `display`.
The Design view's tree view gets `Val(Inherent)` and `Val(CurveDisplay.Inherent)`.

##### The override edit popup — in the Design view

§7.4 lists an "override edit-popup flow (ADR-019 Pattern 6 state machine) +
stale badge surfacing". The stale badge is specified above. The popup edits an
existing absolute statement's figures and re-affirms it, so its save sends
`BaseStampChoice.Restamp` (§7.6.12 decision 11).

§7.6.12 decision 21 places it in the Design view:
- The stale badge on an Analyze row carries a link. The link switches to the
  Design view with the tree loaded and the popup open on that statement.
- The Design view gains a list of the tree's absolute statements, which is where
  the popup opens.
- The popup edits the builder's loaded mitigations. Design's existing save
  writes them, so its unsaved-edit tracking and confirm guards cover the edit.

**Where the link appears.** The Design view edits the head of the active
branch. So the link appears only where the stale row shows that head: on the
baseline card while `baselineAt` is `None`. A comparand slot and a rewound
baseline show the badge without the link. They are read-only views of another
branch or an earlier commit, and opening the popup there would edit something
other than what the row shows.

**The state machine.** `modules/app/src/main/scala/app/state/OverrideEdit.scala`
(new), following `FormMode` (ADR-019 Pattern 6):

```scala
/** The override edit popup's state: closed, waiting for the Design view to
  * load the tree a link named, or open on one absolute statement. */
enum OverrideEdit:
  case Closed
  case Pending(tree: TreeId, id: MitigationId)
  case Open(id: MitigationId)

/** What moves the popup. */
enum OverrideEditEvent:
  /** The Design list's edit button, on the loaded tree. */
  case OpenOn(id: MitigationId)
  /** An Analyze link: open `id` once the Design view has loaded `tree`. */
  case Requested(tree: TreeId, id: MitigationId)
  /** The builder loaded `tree`, holding the absolute statements `held`. */
  case TreeLoaded(tree: TreeId, held: Set[MitigationId])
  /** The builder started a new tree. */
  case TreeCleared
  case Applied, Cancelled

object OverrideEdit:
  /** The one transition function. */
  def next(state: OverrideEdit, event: OverrideEditEvent, held: Set[MitigationId]): OverrideEdit
```

| From | Event | To |
|---|---|---|
| `Closed` | `OpenOn(id)`, `id` held | `Open(id)` |
| `Closed` | `Requested(t, id)` | `Pending(t, id)` |
| `Pending(t, id)` | `TreeLoaded(t, held)`, `id` in `held` | `Open(id)` |
| `Pending(t, id)` | `TreeLoaded` of another tree, or without `id`; `TreeCleared` | `Closed` |
| `Open(id)` | `Applied`, `Cancelled`, `TreeLoaded`, `TreeCleared` | `Closed` |
| any | any other event | unchanged |

`held` is the loaded tree's absolute statements, so an `OpenOn` naming one the
tree no longer holds stays `Closed`. The popup is modal, so `OpenOn` while
`Open` changes nothing. Declining the Design view's unsaved-draft confirm means
`TreeLoaded` never arrives for the linked tree. The next tree load then closes
the pending request.

A failed load of the linked tree also sends no `TreeLoaded`, so the request
stays pending, and a second link to another statement of that tree is ignored
while it does. The user ruled on 2026-11-17 that this stays: a failed load is
shown as an error, and reloading the page clears the pending request.

```scala
/** The popup's state, created once in `Main` and passed to both views. */
final class OverrideEditState:
  val edit: Var[OverrideEdit] = Var(OverrideEdit.Closed)
  def dispatch(event: OverrideEditEvent, held: Set[MitigationId]): Unit
```

Family: the app's state machines. `FormMode` in `FormMode.scala` is the member
followed: an enum of states with pure transitions. No existing machine has a
case waiting for another view to load.

**The builder's edits.** `TreeBuilderState.scala`:

```scala
/** One absolute statement of the loaded tree, with the figures it will be saved with. */
final case class AbsoluteStatementRow(
  mitigation: Mitigation,
  anchor:     NodeId,
  figures:    AbsoluteReplacement,
  affirmed:   Boolean
)

  /** Statements re-affirmed in the popup since the load, with their figures. */
  private val affirmedVar: Var[Map[MitigationId, AbsoluteReplacement]]

  /** The loaded absolute statements, in precedence order. */
  val absoluteStatements: Signal[List[AbsoluteStatementRow]]

  /** Record the popup's figures for `id`. A save then re-affirms it. */
  def affirm(id: MitigationId, figures: AbsoluteReplacement): Unit
```

`toUpdateRequest` sends an affirmed statement as
`MitigationSpecRequest.LeafAbsolute(fromReplacement(figures), anchor.value,
BaseStampChoice.Restamp)`, and every other loaded mitigation through
`MitigationUpdateRequest.fromMitigation` as today. `isDirty`, `isDirtySignal`
and `differsFromLoaded` count a non-empty `affirmedVar` as a change, so the
existing confirm guards cover an applied but unsaved edit. `loadFromTree`,
`startNewTree` and `markJustSaved` clear it. The popup changes which parts a
statement replaces never: the figures keep the stored case, `Likelihood`,
`Severity` or `Both`.

Family: `AbsoluteStatementRow` sits beside `LeafDraft` and `PortfolioDraft`,
the builder's row types. No existing type pairs a mitigation with the figures
it will be saved with.

**The popup's form.** `OverridePopup.scala` creates one form state per
opening, as `RiskLeafFormView` creates its `RiskLeafFormState`. The class lives
in `modules/app/src/main/scala/app/state/AbsoluteFiguresFormState.scala` (new),
beside `RiskLeafFormState.scala` and `PortfolioFormState.scala`, the other form
states:

```scala
/** The figures of one absolute statement, as the popup's fields hold them. */
final class AbsoluteFiguresFormState(initial: AbsoluteReplacement, subject: ErrorSubject):
  val probabilityVar: Var[String]          // shown for Likelihood and Both
  val distributionModeVar: Var[DistributionMode]
  // percentiles, quantiles, terms, minLoss, maxLoss: as RiskLeafFormState, shown for Severity and Both
  /** The figures, every field's refusal accumulated, keeping `initial`'s case. */
  def toReplacement: Validation[ValidationError, AbsoluteReplacement]
```

The shape is read by the function `RiskLeafFormState` reads its own with, moved
unchanged to its companion so both forms call it:

```scala
object RiskLeafFormState:
  def shapeFrom(
    mode: DistributionMode, percentiles: String, quantiles: String,
    terms: Located[String], minLoss: Located[String], maxLoss: Located[String],
    subject: ErrorSubject
  ): Validation[ValidationError, DistributionShape]
```

The likelihood is refined by `ValidationUtil.refineResidualProbability`, the
rule `AbsoluteReplacementRequest.Likelihood` applies, after the percent-scale
reading the leaf form uses. A range refusal is re-worded on the entered scale,
as the leaf form re-words its own to `ValueRange.Percent`. That needs a case
of its own, because the residual range refuses 0 and `Percent` admits it, so
`ValueRange` in `ErrorLocation.scala` gains `ResidualPercent`, with the
sentence "Mitigated probability must be greater than 0 and at most 100 — a
mitigation reduces the chance a risk occurs, so it cannot remove the
possibility entirely" (ruled by the user, 2026-11-17, option A of two: a new
case, against entering the popup's likelihood as a fraction). The server never
sends it, and the published refusal schema gains the case.

The popup draws its shape inputs with the leaf form's own code, moved out of
`RiskLeafFormView` into a component both forms call (ruled by the user,
2026-11-17, option A of two: a shared component, against five input calls
written again in the popup). The leaf form's field enum nests the same set
(ruled by the user, 2026-11-17, option A of two: nest, against keeping
`RiskLeafField` flat with a mapping). The shapes, approved with the family
search's four findings folded in:

```scala
// modules/app/src/main/scala/app/state/FormState.scala
/** The five text inputs a loss distribution is entered in, each with the field
  * its refusals name. */
enum ShapeInput(val field: FieldName):
  case Percentiles, Quantiles, Terms, MinLoss, MaxLoss   // each extends ShapeInput(FieldName.<same>)
object ShapeInput:
  def label(input: ShapeInput): String
  def placeholder(input: ShapeInput): String
  def filter(input: ShapeInput): String => Boolean
  def inputMode(input: ShapeInput): String

/** A form holding a loss distribution's mode and its five shape inputs. The
  * members are named as the forms already name them. */
trait ShapeFieldsForm:
  def distributionModeVar: Var[DistributionMode]
  def percentilesVar: Var[String]      // and quantilesVar, termsVar, minLossVar, maxLossVar
  def percentilesError: Signal[List[String]]   // and the other four
  def impliedRatioWarning: Signal[Option[String]]
  def inputIdOf(input: ShapeInput): String
  def markShapeTouched(input: ShapeInput): Unit
  def fillShape(text: ShapeFieldText): Unit    // concrete: writes the mode and the five inputs

object FormState:   // the trait's parse helpers as plain functions
  def parseDouble(s: String): Option[Double]
  def parseLong(s: String): Option[Long]
  def parseDoubleList(s: String): List[Double]
  def parseRequired[A](input: Located[String], parse: String => Option[A], expected: ExpectedInput): Validation[ValidationError, Located[A]]

// modules/app/src/main/scala/app/state/RiskLeafFormState.scala
enum RiskLeafField:
  case Name, Parent, Probability
  case Shape(input: ShapeInput)
  case FormLevel
object RiskLeafFormState:
  def shapeFrom(...): Validation[ValidationError, DistributionShape]   // moved unchanged
  private[state] def readTerms(input: Located[String]): Validation[ValidationError, Option[Int]]
  def percentInput(input: Located[String]): Validation[ValidationError, Located[Double]]
  def impliedRatioAdvisory(mode: DistributionMode, percentiles: String, quantiles: String): Option[String]
  val probabilityFilter: String => Boolean
  val percentileDecimals: Int          // 0: percentiles are whole numbers

// modules/app/src/main/scala/app/state/FormMode.scala
final case class ShapeFieldText(mode: DistributionMode, percentiles: String, quantiles: String,
                                terms: String, minLoss: String, maxLoss: String):
  def hasText: Boolean
// FieldSnapshot.LeafFields(name, parent, probability, shape: ShapeFieldText)
object FormMode:
  def shapeToFieldText(shape: DistributionShape): ShapeFieldText

// modules/app/src/main/scala/app/state/DistributionMode.scala
object DistributionMode:
  def label(mode: DistributionMode): String
  val options: List[(DistributionMode, String)]

// modules/app/src/main/scala/app/components/ShapeFields.scala (new)
object ShapeFields:
  def metalog(form: ShapeFieldsForm, isDisabled: Signal[Boolean], showLockIcon: Signal[Boolean]): HtmlElement
  def lognormal(form: ShapeFieldsForm, isDisabled: Signal[Boolean], showLockIcon: Signal[Boolean]): HtmlElement

// modules/app/src/main/scala/app/state/AbsoluteFiguresFormState.scala (new)
enum AbsoluteFiguresField:
  case Probability
  case Shape(input: ShapeInput)
  case FormLevel
final class AbsoluteFiguresFormState(val initial: AbsoluteReplacement, subject: ErrorSubject)
    extends SubmitRefusals[AbsoluteFiguresField], ShapeFieldsForm
```

`AbsoluteStatementList.figuresText` is `private[app]`, so the popup shows the
current figures in the list's own words. The popup's refusals name
`ErrorSubject.Mitigation(id)`, and it closes by Cancel only, since a click
outside it would drop typed figures.

**The components.**

```scala
// modules/app/src/main/scala/app/components/AbsoluteStatementList.scala (new), stateless (Pattern 5)
object AbsoluteStatementList:
  def apply(
    rows:     Signal[List[AbsoluteStatementRow]],
    stale:    Signal[Set[MitigationId]],
    nodeName: Signal[NodeId => Option[SafeName.SafeName]],
    onEdit:   MitigationId => Unit,
    locked:   Signal[Boolean]
  ): HtmlElement

// modules/app/src/main/scala/app/views/OverridePopup.scala (new)
object OverridePopup:
  def apply(
    edit:     Signal[OverrideEdit],
    rows:     Signal[List[AbsoluteStatementRow]],
    nodeName: Signal[NodeId => Option[SafeName.SafeName]],
    onApply:  (MitigationId, AbsoluteReplacement) => Unit,
    onCancel: () => Unit
  ): HtmlElement
```

`OverridePopup.apply` takes the same `nodeName` the list takes, so the popup
names the anchor as the list row does (approved by the user, 2026-11-17).

**The helpers the implementation added.** The routine review of 2026-11-17
found these in the code and in no block above. Each has a call site and serves
behaviour this section specifies, and the user approved recording them:

```scala
// modules/app/src/main/scala/app/state/LECChartState.scala
object LECChartState:
  /** The curve request for `nodeIds` under `selection`, restricted to the
    * mitigations in `held`. `None` while the tree's mitigations are not known
    * and the selection names some: the request waits for the tree. */
  def requestFor(
    nodeIds: List[NodeId],
    selection: MitigationSelection.Enumerated,
    held: Option[Set[MitigationId]]
  ): Option[Either[LocalProblem, LECCurvesMultiRequest]]

// modules/app/src/main/scala/app/chart/LECSpecBuilder.scala
object LECSpecBuilder:
  def seriesIdOf(node: NodeId, variant: CurveVariant): String          // the node id, `~mitigated` appended for Mitigated
  def labelOf(curve: LECNodeCurve, variant: CurveVariant): String      // the node's name, " (mitigated)" appended for Mitigated

// modules/app/src/main/scala/app/state/TreeBuilderState.scala
object TreeBuilderState:
  /** A loaded mitigation as the save submits it: `Restamp` with the popup's
    * figures where it was re-affirmed, as loaded otherwise. */
  def submitted(mitigation: Mitigation, affirmed: Map[MitigationId, AbsoluteReplacement]): MitigationUpdateRequest
  /** The absolute statements in precedence order, with the figures each will be saved with. */
  def absoluteRows(mitigations: List[Mitigation], affirmed: Map[MitigationId, AbsoluteReplacement]): List[AbsoluteStatementRow]

// modules/app/src/main/scala/app/views/TreeDetailView.scala
object TreeDetailView:
  /** One selection edit, as `SelectionEdit` builds them. */
  type SelectionUpdate = MitigationSelection.Enumerated => Validation[ValidationError, MitigationSelection.Enumerated]

// modules/app/src/main/scala/app/state/AbsoluteFiguresFormState.scala
object AbsoluteFiguresField:
  def label(field: AbsoluteFiguresField): String                 // the leaf form's labels; FormLevel is "This statement"
  def inputId(field: AbsoluteFiguresField): String               // prefixed "figures", unique beside the leaf form
  private[app] def inputsFor(location: ErrorLocation): Set[AbsoluteFiguresField]   // the leaf form's routing, kept to the popup's inputs
```

`TreeViewState` reads the current curves again when its structure load
completes under a non-empty selection. That is the second half of
`requestFor`'s wait: a request held back for the tree is sent once the tree is
known.

`seriesIdOf` returns `String` because a Vega series id is a string the chart
library matches exactly. `labelOf` returns `String` because a legend entry is
display text built from a `SafeName`, and no refined type holds display text
with a suffix. `label` and `inputId` return `String` for the same reason as
`RiskLeafField.label` and `RiskLeafField.inputId`: a label is display text and
an id is a DOM attribute.

Each list row shows the statement's name, its anchor's name in this tree or its
identifier, its figures, the stale badge when the structure read lists it, a
mark when it is affirmed and unsaved, and an edit button. The list is locked
while a node form is mid-edit, as the forms lock each other. The popup shows
the anchor's name in this tree or its identifier, the current figures, the form, and Apply and Cancel. Apply runs
`toReplacement`, shows the refusals in place on failure, and on success calls
`onApply` then dispatches `Applied`.

**The wiring.**
- `DesignView.apply` gains `overrideEditState: OverrideEditState`. It renders
  `AbsoluteStatementList` under the tree preview and `OverridePopup` beside the
  merge modal. Its load subscription dispatches `TreeLoaded` after
  `commitLoad`, and its new-tree paths dispatch `TreeCleared`. `onApply` calls
  `builderState.affirm`.
- The stale badge comes from the Design view's `TreeViewState.structure`.
- `MitigationPanel.apply` and `TreeDetailView` gain
  `staleAction: MitigationPanel.StaleBadgeAction`, one value per card (ruled by
  the user, 2026-11-17):

  ```scala
  /** What the stale badge offers where it is shown. */
  enum StaleBadgeAction:
    /** Opens the popup, disabled while `blockedBy` holds a reason. */
    case OpensPopup(open: MitigationId => Unit, blockedBy: Signal[List[String]])
    /** A comparand slot or a rewound baseline: nothing to open here. */
    case ReadOnly
    /** A Design list row, whose Edit button opens the popup. */
    case EditInPlace

  def staleBadge(id: MitigationId, action: StaleBadgeAction): HtmlElement
  ```

  `AnalyzeView` passes `OpensPopup` on the baseline card while `baselineAt` is
  `None`, and `ReadOnly` elsewhere. `AbsoluteStatementList` passes
  `EditInPlace`. The badge's label is "stale" in every view, and its tooltip
  names what can be done about it there. `OpensPopup` wraps the link in
  `FormInputs.blockable`, because a browser shows no tooltip on a disabled
  button.
- The link is disabled while the Design view holds unsaved work, so following
  it never discards a draft. `AnalyzeView.apply` gains
  `designUnsaved: Signal[Boolean]` and blocks the link with
  `BlockedMessages.DesignUnsavedWork`. `TreeBuilderState` gains
  `def hasUnsavedWork: Boolean` and `val hasUnsavedWorkSignal: Signal[Boolean]`,
  one rule read both ways, and `DesignView`'s confirm guards call the method.
- `Main` creates the `OverrideEditState`. The Analyze link dispatches
  `Requested(tree, id)`, switches the Design view's `ScenarioState` to the
  Analyze view's branch, selects the tree in the Design view's `TreeViewState`,
  and calls `navState.navigate(Section.Design)`. The two views keep separate
  branches, and the link opens the statement on the branch its row shows
  (ruled by the user, 2026-11-17). `AnalyzeView.apply` gains
  `openOverride: (BranchChoice, TreeId, MitigationId) => Unit` to hand the
  request to `Main`.

**Tests.**
- `OverrideEditSpec` (new) covers every row of the transition table.
- `TreeBuilderStateSpec` covers:
  - `affirm` making the builder dirty;
  - `toUpdateRequest` sending `Restamp` for an affirmed statement and
    `KeepIfUnchanged` for the rest;
  - `loadFromTree` clearing the affirmed statements;
  - `hasUnsavedWork` and `hasUnsavedWorkSignal` agreeing, true after a tree
    edit and while a node form is mid-edit on an unchanged tree.
- `RiskLeafFormStateSpec` keeps its shape cases through the moved `shapeFrom`,
  and covers `impliedRatioAdvisory` as a function of its arguments.
- `FormModeSpec` covers `shapeToFieldText` for each mode.
- `OverrideEditSpec` also covers `OverrideEditState.dispatch`.
- `AbsoluteFiguresFormStateSpec` (new) covers:
  - `toReplacement` keeping `initial`'s case for each of `Likelihood`,
    `Severity` and `Both`;
  - a likelihood outside `refineResidualProbability`'s range refused at its
    field;
  - a refused likelihood and a refused shape reported together under `Both`.

##### The user documentation

Each document follows `doc-writing-style`. Every example is run against the
code at the time of writing, as §7.4.1 and the targeting-note task require.

- `README.md` gains a "Mitigations" entry under Features, and its Analyze view
  section describes the panel, the rows, the display control and
  copy-for-compare.
- `docs/user/API-TUTORIAL.md` gains a mitigation section. It carries:
  - §7.4.1's worked example, with the predicate written
    `leaf(x) /\ descendant_of(x, node_id("…"))`, because a stored predicate
    holds identifiers only (decision 16);
  - the wire-format examples;
  - the targeting note in its decision-16 form: a rename changes no scope, and
    a deleted node leaves the target set with nothing reported (decision 14).
- `docs/user/VQL-QUERY-EXAMPLES.md` gains a targeting-predicate section. Its
  existing "The mitigation argument" section covers the mitigated population
  queries.
- `docs/user/TERMINOLOGY.md` gains the two entries in the terminology impact
  below, once approved.

The targeting-note task (the "Task — user-documentation stub" section near the
end of this plan) is discharged here, because its note lives in these
documents. The task that routes the "loss is dampened" material stays last, as
it says.

##### ADR alignment

| Record | Finding |
|---|---|
| ADR-019 | Compliant. Selection and display are owned by `CompareState` and the slot states; components take signals and callbacks; `MitigationPanel` owns no state; the popup is a Pattern 6 state machine owned by the Design view (decision 21) |
| ADR-001 | Compliant. Every selection is built by `MitigationSelection.create`; every request by `LECCurvesMultiRequest.create` |
| ADR-040 | Compliant. §2 body selection; §3 absent mitigations are dropped before sending and named in a notice; §4 the variant is read off `withMitigations` |
| ADR-038 | Compliant. The decoded responses are read as their types state; no field is reinterpreted |
| ADR-029 | Compliant. Mitigation names and predicate sources render as text nodes and `title` attributes through Laminar's typed setters |
| ADR-037 | Compliant. `CurveDisplay`, `CurveVariant` and `MitigationToggle` are enums; `MarkerStride` names its origin; `markerShape` is a Vega contract |
| ADR-010 | Compliant. A refused request is `LocalProblem.FormInvalid`, rendered inline |
| ADR-033 | Compliant. No catch is added |
| ADR-034 | Compliant. The browser computes no figure; it draws the readings the server returns |

##### Tests

- `SelectionEditSpec` (new) covers:
  - every transition in the table above;
  - `toggleOf` on each case;
  - `present`, dropping an absent mitigation and keeping the rest.
- `MitigationReadoutSpec` (new) covers:
  - the precedence order;
  - `scopingAt`;
  - `badgeAt` for a scoped node, for a node with only a descendant scoped, and
    for an unscoped node;
  - `namedNodes`, with an identifier no node has.
- `TargetingPredicateSpec` covers `referencedNodes` in source order, with
  repeats and with none.
- `LECChartStateSpec` covers:
  - `readings` under each display mode, for a node with one reading and a node
    with two;
  - the `inherentCurves` case, restated as `readings(…, Inherent)`;
  - a refused request becoming `FormInvalid`.
- `CompareStateSpec` covers:
  - `samePairAs` telling two selections apart;
  - `samePlaceAs` ignoring them;
  - `copyToNextFree` claiming the lowest free slot and refusing when full;
  - `removeRow` resetting display and pending seed.
- `AnalyzeViewSeedSpec` covers:
  - `engagedSlots` keeping a slot whose selection differs from the active tab's;
  - a pending seed winning over `computeSeed`.
- `CompareColorAssignerSpec` covers a node's two readings on one side, as two
  series.
- `TreeHistoryStateSpec`'s `deriveDropped` cases take the new cache type.

##### Verification

```bash
sbt 'commonJVM/test; server/test'   # green
sbt app/test                        # green
# register_it_ cleanup, then
sbt serverIt/test                   # green
```

The BATS suites C and A run at the end of the slice. No BATS test reaches the
interface, so they confirm that the images build and the stack answers.

##### Terminology impact

Two concepts the interface puts in front of the user have no glossary entry.
Both are new entries, presented for approval with this section:
- **Targeting predicate**, which §3.1 describes only as "a condition that
  resolves to a set of nodes".
- **Resolved scope.**

No existing entry changes meaning.

##### File inventory

Every path is listed in the block presented with this section.

#### 7.6.18 M4 slice 9 — adopting vql-engine 0.22.0 (approved by the user, 2026-11-17)

**Landed, 0.24.4, all tiers green including BATS.** No pinned figure moved.

**Origin.** The user ruled on 2026-11-17 to adopt 0.22.0 at once and not to
adopt 0.21.0 on its own. 0.21.0's changes therefore arrive in this slice.

**What the two releases change, in plain terms.** The engine's `CHANGELOG.md`,
in the `vague-quantifier-logic` repository, lists these breaking changes:

- 0.21.0: "`RuntimeModel.domains` holds an `OrderedDomain` per sort. A domain
  is built with `OrderedDomain.of(carriers)(using Ordering[A])`, which sorts
  the carriers once. An ordering that ranks two distinct carriers equal is
  refused with `IllegalArgumentException`."
- 0.21.0: every sampling entry takes its population as `IndexedSeq[A]`, and
  `estimateWithSampling`'s `sampler` has no default.
- 0.21.0: "A dispatcher refusal fails a formula only when it could change the
  result", under Kleene's strong three-valued logic.
- 0.22.0: `TypeCatalogError` and `DeclarationSite` are declared in `vql.error`.

**What reaches register.**

1. **The domains.** `RiskTreeKnowledgeBase` builds its two domains as
   `Set[Value]` today. Under 0.21.0 a domain holds the carriers themselves,
   `NodeId` and `MitigationId`, and `RuntimeModel` wraps each in `Value`.
   Building one needs an ordering on the carrier that ranks no two distinct
   identifiers equal.
2. **The sampling entries.** Register calls none of them directly. It reaches
   sampling only through `VagueSemantics`, so the signature changes need no
   edit.
3. **A refusal that cannot change a result.** Register's dispatcher refuses in
   two places: `resultsFor`, when no results exist for a selection, and
   `lookupResult`, when no result exists for a node. Both arise only when a
   query reaches a node `QueryServiceLive` did not simulate. Under 0.21.0 such a
   query returns its result where the refusal cannot change it, and fails
   otherwise, as before.
4. **The order a sample is drawn in.** A vague quantifier samples by position in
   the ordered domain, where it sampled in a `Set`'s iteration order. A figure a
   test pinned from a sample may therefore change. If one does, work stops at
   decision trigger 8, and the change is presented.
5. **The moved types.** Register names neither `TypeCatalogError` nor
   `DeclarationSite`, so the move needs no import change. `TypeCatalog.unsafe`
   changed only the text it gives when it refuses a declaration, and register's
   two catalogs are fixed and accepted.

**`build.sbt`:** `vqlEngineVersion` goes from `"0.20.0"` to `"0.22.0"`. A
first-party artifact is exempt from the cooldown (ADR-020 §10). 0.22.0 is
published on Maven Central.

**`modules/common/src/main/scala/com/risquanter/register/domain/data/iron/OpaqueTypes.scala`**,
in the companions of `NodeId` and `MitigationId`:

```scala
  /** Identifier order: the ULID's text, which sorts by creation time. Two
    * distinct identifiers never compare equal. */
  given ordering: scala.math.Ordering[NodeId] = scala.math.Ordering.by(_.value)

  /** Identifier order: the ULID's text, which sorts by creation time. Two
    * distinct identifiers never compare equal. */
  given ordering: scala.math.Ordering[MitigationId] = scala.math.Ordering.by(_.value)
```

Family search. The family is the type-class instances in the identifier
wrappers' companions, such as `given JsonEncoder[NodeId]`. No identifier
wrapper carries an `Ordering`. `Mitigation.requireDistinctIds` writes the
`MitigationId` ordering inline as `(using scala.math.Ordering.by(_.value))`, and
that inline copy is replaced by the given. The inline orderings for `SafeName`
in `requireDistinctNames` and for `SeedVarId` in `SeedVarId.requireDistinct`
order other types and stay. `Mitigation.applicationOrder` then reads
`scala.math.Ordering.by(m => (m.precedence.key, m.id))`, which is the same
order.

The text order is chosen here. Any order that ranks no two identifiers equal
meets the engine's requirement, and the text order needs no tree.

**`modules/server/src/main/scala/com/risquanter/register/foladapter/RiskTreeKnowledgeBase.scala`:**

```scala
  /** Domain elements: every node identifier, in identifier order. */
  private val nodeDomain: OrderedDomain = OrderedDomain.of(tree.index.nodes.keys)

  /** Domain elements: every mitigation identifier, in identifier order. This is
    * what `∃m : mitigation …` ranges over; the `inherent`/`residual` constants
    * are resolved separately and are not members. */
  private val mitigationDomain: OrderedDomain = OrderedDomain.of(tree.mitigations.map(_.id))
```

`OrderedDomain` is imported from `vql.typed` beside `RuntimeModel`.

**Tests.**

- `RiskTreeKnowledgeBaseSpec`'s domain suite reads each domain's `carriers`.
  It keeps its four assertions, and gains "the node domain lists the
  identifiers in identifier order".
- `OpaqueTypesSpec`: for each of the two orderings, a list and its reverse sort
  to one list, and two distinct identifiers never compare equal.
- The four tiers that need no image rebuild, then BATS suites C and A, because
  the slice ends a phase.

**Terminology impact.** None. No glossary entry describes a domain's order.

**ADR alignment.** ADR-020 §10: compliant, first-party exemption. ADR-028:
compliant, the model is still built per query from the tree. ADR-037: compliant,
no constant is added. ADR-018: compliant, each wrapper stays a nominal
`case class`.

##### File inventory

Every path is on `PLAN-RISKTRANSFORM-INVENTORY.md`.

#### 7.6.19 M4 slice 10 — adopting vql-engine 0.23.0, the engine's inspection of a targeting formula

**Status: approved by the user and implemented, 2026-11-18.** The four tiers
without an image rebuild are green. BATS suites C and A are due.

**Complex-review fix, approved 2026-11-18.** `mitigation_named` and
`mitigation_id` are admitted in a target, and each gives the free variable the
Mitigation sort. Such a target bound, evaluated to mitigations, and lost them
all when each value was lifted to a `NodeId`, so the scope resolved empty and
was not reported. Under ruling D1 the typed bind at resolution catches the
sort. `MitigationScopeResolver.satisfyingIds` now requires the bound variable
to be a Node and otherwise returns `Failed` with a `SortMismatch` from Node to
the variable's sort. That is the report TERMINOLOGY 3.9 states for a predicate
that does not fit. `MitigationScopeResolverSpec` pins it with
`mitigation_named(x, "m-mitsort")`.

**Security-review fixes, approved 2026-11-19.** The slice's security review
found two pre-existing defects on the tree-write path, and the user ruled on
both, plus three consolidations:

1. `RiskTreeRequests.collectAllWithIndex` appended to a `List`, so refining n
   entries cost about n²/2 copies before any ceiling was checked. It now
   accumulates into a `Vector`.
2. The node and mitigation ceilings were checked only in `RiskTree.fromNodes`,
   after every entry was refined, so a refused write's work, response and log
   line grew with the request body. Both `resolve` functions now run
   `requireWithinCeilings` first and refuse by the count alone (the user chose
   Option A). ADR-001 §1 and §2 and ADR-017 §3 and §6 state the carve-out.
3. The count rule written at seven sites is one rule,
   `ValidationUtil.requireAtMost`, with `RiskTree.requireNodeCount` and
   `RiskTree.requireMitigationCount` binding the tree's two limits.
4. `TooManyChildren`, `TooManyNodes`, `TooManyMitigations` and
   `PipelineTooLong` are one case, `FieldProblem.TooMany(collection:
   BoundedCollection, count, limit)`. `TargetingQuantifierDepthExceeded` reads
   `(found, limit)`. Both are wire changes, carried by the plan's MINOR
   close-out bump.
5. A refusal's log line had two bounds, a per-problem allowlist in `Failure`
   and a whole-line cut in `ResolvedScopes.logFailures`. Both now call
   `Failure.boundedLogLine`: at most 20 entries (`LoggedEntryLimit`, chosen
   here), each cut to 300 characters, then " and N more". ADR-035 §5 and
   ADR-029 §3 state it.

The signatures these fixes add or change, as implemented:

```scala
// ErrorLocation.scala — beside SubmittedCollection and SubmittedMitigations
enum BoundedCollection:
  case Nodes, Mitigations, Children, PipelineSteps

object BoundedCollection:
  given codec: JsonCodec[BoundedCollection] = DeriveJsonCodec.gen[BoundedCollection]

  given schema: Schema[BoundedCollection] =
    given Configuration = discriminated
    Schema.derived[BoundedCollection]

// FieldProblem — replaces TooManyChildren, TooManyNodes, TooManyMitigations, PipelineTooLong
case TooMany(collection: BoundedCollection, count: NonNegativeInt, limit: NonNegativeInt)
// FieldProblem — fields reordered
case TargetingQuantifierDepthExceeded(found: NonNegativeInt, limit: NonNegativeInt)

// ValidationUtil
def requireAtMost(
    collection: BoundedCollection,
    count: NonNegativeInt,
    limit: NonNegativeInt,
    location: ErrorLocation
): Validation[ValidationError, Unit]

// RiskTree companion
def requireNodeCount(count: NonNegativeInt, location: ErrorLocation): Validation[ValidationError, Unit]
def requireMitigationCount(count: NonNegativeInt, location: ErrorLocation): Validation[ValidationError, Unit]

// RiskTreeRequests
private[requests] def requireWithinCeilings(
  nodeCount: NonNegativeInt,
  mitigationCount: NonNegativeInt
): Validation[ValidationError, Unit]

// RiskTreeDefinitionRequest companion — the former body of resolve, run after requireWithinCeilings
private def refine(req: RiskTreeDefinitionRequest, newId: IdGenerator): Validation[ValidationError, ResolvedCreate]

// RiskTreeUpdateRequest companion — the same split
private def refine(
  req: RiskTreeUpdateRequest,
  stored: TreeIndex,
  storedMitigations: Seq[Mitigation],
  newId: IdGenerator
): Validation[ValidationError, ResolvedUpdate]

// Failure companion (server)
private val LoggedEntryLimit: Int = 20
private[register] def boundedLogLine(prefix: String, entries: Seq[String]): String
```

**Ceiling-check fixes, approved 2026-11-20.** The complex review of the
correction commits found the count check running after work the request's size
drives. The user ruled Option A: the service runs the ceiling check before it
mints, with the same pattern at every endpoint where it applies.

1. `RiskTreeServiceLive.create` runs the check before it mints the tree
   identifier and the identifier pool. `update` runs it after the stored tree
   is read, so a missing tree still answers 404, and before the pool is minted.
2. `WorkspaceLifecycleController.bootstrapWorkspace` runs the check before
   `workspaceStore.create`, so an oversized bootstrap leaves no workspace record.
   This changes behaviour: before, the record was written and the tree refused.
3. A submitted result-stage pipeline is refused by its step count alone, before
   any step is refined. This changes behaviour: before, every step was refined
   and an over-long pipeline also reported its steps' own refusals.
4. `ResolvedScopes.logFailures` names the failed mitigations in identifier
   order, as `toWire` lists them, so the 20 it names are the same on every run.

ADR-001 §2 and ADR-017 §6 state the service step and the pipeline-step ceiling.
The analysis requests count in their decoder, and query, scenario and revert
submit no collection, so no other endpoint needed the check.

```scala
// RiskTreeDefinitionRequest companion; resolve now runs it, then refine
def requireWithinCeilings(req: RiskTreeDefinitionRequest): Validation[ValidationError, Unit]

// RiskTreeUpdateRequest companion; resolve now runs it, then refine
def requireWithinCeilings(req: RiskTreeUpdateRequest): Validation[ValidationError, Unit]

// MitigationSpec.ResultStage companion; create now runs it
def requirePipelineStepCount(count: NonNegativeInt, location: ErrorLocation): Validation[ValidationError, Unit]
```

`docs/dev/TODO.md` item 46 records the corrected premise of the Lever 2
deferral, and its review is the first work after this plan closes.

**Origin.** §8.4-3's reach ruling of 2026-11-17 moves every inspection of a
targeting formula behind an engine API. The engine's plan for that API, in the
`vague-quantifier-logic` repository at
`docs/archive/plans/DONE_PLAN-targeting-formula-inspection.md`, is implemented
and released as vql-engine 0.23.0. Its §10, "What register must do, named
once", lists the four steps this slice takes. The slice is part of M4, so the
plan closes only after it lands.

**What 0.23.0 changes, in plain terms.** The engine's `CHANGELOG.md` lists:

- "`Fragment.Targeting` takes a second parameter, `forbiddenPredicates:
  Set[SymbolName]`. An atom whose predicate name equals a forbidden name, after
  both are lower-cased, is refused."
- "`FragmentViolation` has a new case, `PredicateNotAllowed(predicate:
  SymbolText)`."
- "`FragmentCheck.violations(formula, fragment)`: every violation, in
  pre-order, left-to-right traversal, one per occurrence. It walks below a
  quantifier and into a refused application's arguments."
- "`FragmentCheck.literalArguments(formula, function)`: the literal argument of
  every application of `function` whose only argument is a literal, as
  `LiteralText`, left to right with repeats kept."
- "`FragmentCheck.check` returns the first element of `violations`."

**What reaches register.** `TargetingPredicate.scala` holds five functions that
walk `Formula` by hand: `atomPredicates`, `appliedFunctions`, `termFunctions`,
`namedNodeLiterals` and `termNodeLiterals`. All five are deleted, along with
`reservedPredicates`, `requireNoMitigationPredicate` and `requireNoNodeName`.
`checkFragment` keeps its name and now returns every fragment refusal. Each
check the deleted functions made is now one case of a fragment violation:

| Formula | Engine violation | Register refusal, unchanged |
|---|---|---|
| `forall y . leaf(y)` | `QuantifierNotAllowed` | `TargetingQuantifierNotAllowed` |
| `p95(x, "inherent") < 5` | `FunctionApplicationNotAllowed("p95")` | `TargetingFunctionNotAllowed` |
| `eq(x, node_named("Web"))` | `FunctionApplicationNotAllowed("node_named")` | `TargetingNodeNameReferenced` |
| `Mitigated(x)` | `PredicateNotAllowed("Mitigated")` | `TargetingMitigationStateReferenced` |

`node_named` produces the third row because the admitted functions no longer
include it.

##### The widened refusal — design

**What widens.** Today a formula is checked by four separate functions, and the
fragment function, `checkFragment`, calls `FragmentCheck.check`, which stops at
the first fragment violation. After this slice one call to
`FragmentCheck.violations` returns every violation, and all of them are
reported. §7.6.15 asked for this: "a predicate breaking two rules reports
both".

**Today and after, on one formula.**

```
leaf(x) /\ forall y . p95(y, "inherent") < 5
today:  TargetingQuantifierNotAllowed                  // check stops at the quantifier
after:  TargetingQuantifierNotAllowed, TargetingFunctionNotAllowed
```

A formula whose violations fall into two of today's four checks is already
refused with both today. For `forall x . mitigated(y)` the fragment check and
the mitigation-state check each report one. What widens is the case of two
violations inside the fragment check.

**The steps, in order.**

1. `FragmentCheck.violations(formula, targetingFragment)` returns one
   `FragmentViolation` per occurrence, in pre-order, left to right. It walks
   below a quantifier and into the arguments of a refused application.
2. `fragmentProblem` maps each violation to register's `FieldProblem`, by the
   table above.
3. `.distinct` keeps the first occurrence of each `FieldProblem`. Two
   quantifiers give one `TargetingQuantifierNotAllowed`.
4. Each remaining problem becomes a `ValidationError` at the mitigation's
   `TargetingSource` field. `Validation.validateAll` accumulates them, so none
   is dropped.
5. `Validation.validateWith` joins that result with the free-variable check,
   which is independent. Its refusal comes after the fragment refusals.

**Why the list is made distinct, and why that bounds the response.** A source
is at most 2048 characters (`TargetingSource`). Without step 3, one source
could carry several hundred refused applications. `p95(p95(p95(…)))` gives
one violation per `p95`, and the refusal would repeat the same entry several
hundred times. After step 3 a refusal holds at most one entry per
`FieldProblem` case the mapping produces: the four in the table above.
`QuantifierDepthExceeded` arises only under `Fragment.Screening`, so it never
reaches here. The free-variable check adds at most one more. So one
mitigation's target is refused with at most five entries. The bound is chosen
here, and it is what keeps the response size independent of the source's
length (code-quality-review, API4:2023).

**The order.** The refusals follow the formula, then the free-variable check.
For `eq(x, node_named("A")) /\ mitigated(x)`:

```
today:  TargetingMitigationStateReferenced, TargetingNodeNameReferenced   // check order
after:  TargetingNodeNameReferenced, TargetingMitigationStateReferenced   // formula order
```

The set of refusals is the same in both orders.

**Where the refusals go.** `TargetingPredicate.create` has two callers. Neither
needs a change.

- **The tree write.** `RiskTreeRequests.refineTargetField` calls `create` for
  each submitted mitigation. Its refusals join the request's accumulated
  `ValidationError`s, and the response lists them. The wire shape is unchanged:
  each entry has the same location, the same `CONSTRAINT_VIOLATION` code, and
  this service's own sentence. Only the number of entries can grow, within the
  bound above. The HTTP status is unchanged.
- **The stored-mitigation decoder.** `Mitigation`'s codec re-runs `create` and
  joins the refusals' sentences with "; ". A stored predicate passed `create`
  when it was written, so this path refuses only if the stored text has
  changed. Then the store's answer is refused. The joined text is at most five
  of this service's own fixed sentences, by the bound above, so its length does
  not depend on the stored source.

The browser compiles `create` as well. No form in the interface authors a
targeting predicate, so no interface code reads these refusals.

**No caller text in a refusal.** `PredicateNotAllowed` and
`FunctionApplicationNotAllowed` carry the name the formula wrote. The mapping
reads that name only to recognise `node_named`, and the four `FieldProblem`
cases carry no text. So no word of the caller's formula reaches a refusal
(ADR-035 §5).

**`build.sbt`:** `vqlEngineVersion` goes from `"0.22.0"` to `"0.23.0"`. A
first-party artifact is exempt from the cooldown (ADR-020 §10). The engine's
`README.md` names 0.23.0 as the published version.

**`modules/common/src/main/scala/com/risquanter/register/common/FolSymbols.scala`**,
in `enum QueryPredicate`:

```scala
    /** Whether a targeting predicate may name this predicate. A mitigation
      * must not target by the state it changes, so the three mitigation-state
      * predicates are refused. Every case is listed, so a new predicate is
      * classified where it is declared. */
    def admittedInTarget: Boolean = this match
      case Mitigate | Mitigated | Unmitigated => false
      case Leaf | Portfolio | ChildOf | DescendantOf | LeafDescendantOf | GtLoss | GtProb | Eq |
           MitigationNamed | MitigationIdOf => true
```

In `object Signatures`, `targetingFunctions` changes and one value is added:

```scala
    /** The functions a targeting predicate admits: those returning a node,
      * except `node_named`, so a rename cannot move a scope onto another node.
      *
      * {{{
      * targetingFunctions  // Set(SymbolName("node_id"))
      * }}}
      */
    val targetingFunctions: Set[SymbolName] =
      catalog.domainReturningFunctions - NodeFunction.ByName.symbolName

    /** The predicates a targeting predicate may not name.
      *
      * {{{
      * targetingForbiddenPredicates  // Set(SymbolName("mitigate"), SymbolName("mitigated"), SymbolName("unmitigated"))
      * }}}
      */
    val targetingForbiddenPredicates: Set[SymbolName] =
      QueryPredicate.values.filterNot(_.admittedInTarget).map(_.symbolName).toSet
```

Family search. `admittedInTarget` joins the methods on `FolSymbols`'s enums.
The quoted member is `QuerySort.typeId` (`FolSymbols.scala`, `def typeId:
TypeId = TypeId(symbol)`). No existing method or set says which predicates a
target may use. The one existing statement of it is `reservedPredicates` in
`TargetingPredicate.scala`, which this slice deletes. `targetingForbiddenPredicates`
joins the targeting sets in `Signatures`, whose one member is
`targetingFunctions`. It is typed `Set[SymbolName]` because that is the type
`Fragment.Targeting` takes. A raw `String` set is what it replaces.

**`modules/common/src/main/scala/com/risquanter/register/domain/data/TargetingPredicate.scala`.**
In `create`, the four accumulated checks become two:

```scala
      Validation.validateWith(
        checkFragment(formula, location),
        checked(requireSingleFreeVariable(formula))
      )((_, _) => new TargetingPredicate(refined))
```

```scala
  /** Every targeting-fragment refusal of the formula, once each, in the order
    * the formula holds them. */
  private def checkFragment(formula: Formula[FOL], location: ErrorLocation): Validation[ValidationError, Unit] =
    Validation.validateAll(
      FragmentCheck.violations(formula, targetingFragment)
        .map(fragmentProblem)
        .distinct
        .map(problem => Validation.fail(ValidationError(location, problem)))
    ).as(())

  /** The fragment a targeting predicate belongs to. */
  private val targetingFragment: Fragment =
    Fragment.Targeting(Signatures.targetingFunctions, Signatures.targetingForbiddenPredicates)

  private def fragmentProblem(v: FragmentViolation): FieldProblem = v match
    case FragmentViolation.QuantifierNotAllowed => FieldProblem.TargetingQuantifierNotAllowed
    case FragmentViolation.FunctionApplicationNotAllowed(function) if function.value == NodeFunction.ByName.symbol =>
      FieldProblem.TargetingNodeNameReferenced
    case FragmentViolation.FunctionApplicationNotAllowed(_) => FieldProblem.TargetingFunctionNotAllowed
    case FragmentViolation.PredicateNotAllowed(_)           => FieldProblem.TargetingMitigationStateReferenced
    case FragmentViolation.QuantifierDepthExceeded(limit, found) =>
      FieldProblem.TargetingQuantifierDepthExceeded(NonNegativeInt.count(found), NonNegativeInt.count(limit))
```

`referencedNodes` keeps its signature (§7.6.17) and its order and repeats:

```scala
  def referencedNodes(predicate: TargetingPredicate): List[NodeId] =
    FOLParser.parse(predicate.source).fold(_ => Nil, FragmentCheck.literalArguments(_, NodeFunction.ById.symbolName))
      .flatMap(literal => NodeId.fromString(literal.value).toOption)
```

`NodeFunction` and `QueryPredicate` each gain the method `QuerySort` has as
`typeId` (user-approved, 2026-11-18):

```scala
    /** The name the engine's catalog declares for this symbol. */
    def symbolName: SymbolName = SymbolName(symbol)
```

`targetingFunctions`, `targetingForbiddenPredicates`, the function map and the
predicate map in `Signatures` read it. `RiskTreeKnowledgeBase.scala` is not in
this slice and keeps its spellings.

`.value` is called on `LiteralText` to hand the text to `NodeId.fromString`,
which refines it back into the domain. `Term` leaves the imports.
`QueryPredicate` stays, because `nodeSource` reads `QueryPredicate.Eq`. The
scaladoc of `create`
lists two formula checks, where it now lists four.

**Superseded here.** The signatures of `requireNoNodeName` and
`appliedFunctions` in §7.6.15 are marked superseded by this section where they
sit.

**Tests.**

- `TargetingPredicateSpec`. Its present cases stay as written, and they pin the
  four refusals and `referencedNodes`' order. It gains:
  - "a quantifier and a function that is not admitted report both", over
    `leaf(x) /\ forall y . p95(y, "inherent") < 5`;
  - "a refusal that occurs twice is reported once", over
    `forall y . forall z . leaf(x)`, which gives one
    `TargetingQuantifierNotAllowed`;
  - "the refusals follow the formula's order", over
    `eq(x, node_named("A")) /\ mitigated(x)`, which gives
    `List(TargetingNodeNameReferenced, TargetingMitigationStateReferenced)`;
  - "a node function nested in a value function reports both", over
    `leaf(x) /\ p95(node_named("A"), "inherent") < 5`.
- `RiskTreeKnowledgeBaseSpec`. "A targeting predicate admits exactly the two
  node-returning functions" becomes "a targeting predicate admits `node_id`
  alone", asserting `Set(SymbolName("node_id"))`. The assertion changes because
  this plan changes the set it pins. It gains "a targeting predicate may not
  name the three mitigation-state predicates", asserting
  `targetingForbiddenPredicates` against the three symbols.
- The four tiers that need no image rebuild, then BATS suites C and A, because
  the slice ends a phase.

**ADR alignment.**

- ADR-020 §10: compliant, under the first-party exemption.
- ADR-029 §3: compliant. The `TargetingPredicate.create` row states the same
  restrictions, and the formula is still never re-serialised.
- ADR-035 §5: compliant. The fragment refusals are `FieldProblem` cases that
  carry no caller text. The engine's `SymbolText` payload stays in the
  mapping.
- ADR-037: compliant. The forbidden set is derived from `QueryPredicate`'s
  cases, and the one string compared, `node_named`, is `NodeFunction.ByName`'s
  declared symbol.
- ADR-001 and ADR-010: compliant. `create` remains the one validation
  boundary, and independent refusals still accumulate.

**Open decisions.** None. The engine's §10 settles each step, and the widened
behaviour is the one §7.6.15 asked for.

**Terminology impact.** None. TERMINOLOGY.md 3.8 says a targeting predicate "may
use only the tree's structure". That stays true, because what is refused is
unchanged.

##### File inventory

Every path is on `PLAN-RISKTRANSFORM-INVENTORY.md`: `build.sbt`,
`FolSymbols.scala`, `TargetingPredicate.scala`, `TargetingPredicateSpec.scala`
and `RiskTreeKnowledgeBaseSpec.scala`.

### 7.7 M5 — Mitigation-aware change visibility (problem space only)

Ruled on OD-4 (2026-08-08): this is the plan's **last deliverable**, to be
designed only after M1–M4 have landed. No design is locked here and no
preference is stated — this section records the problem space so the work is
explicitly part of the plan.

**Problem.** The system has two equality relations (ADR-032). Mitigations
deliberately live outside the domain relation: a mitigation edit changes every
affected node's simulation results while every node's domain content hash — and
therefore the semantic diff (`ChangedNodesService`), the compare view's
changed-nodes markers, and any domain-hash-driven "what changed" surface —
reports no change. Merge *safety* is unaffected (the byte-level pre-check
covers the `mitigations/{id}` paths), but a user comparing two branches that
differ only in mitigation content sees "no changes" while the curves differ.
Adjacent surfaces with the same blindness: branch-compare overlays, history
scrubbing annotations, and any future "changed since" indicator.

**Follow-up instruction (verbatim scope for the M5 planning session):** once
M1–M4 are landed, plan how mitigation-level changes become visible across the
diff/compare/history surfaces — as a §7.8 implementation-grade continuation of
this document, presented for approval before any source edit.

**The lognormal severity sub-unit pre-check is part of this frontend scope**
(routed here from `docs/archive/plans/DONE-PLAN-LOGNORMAL-BOUND-POSITIVITY.md`, LBP-D-3). The
mitigation-authoring/selection UI should warn, before submit, when a
`ScaleSeverity` factor would drive a targeted leaf's lognormal lower bound below
the smallest representable unit — using the pure `common` functions
`RiskLeafTransform.scaleSeverityBounds` / `lowerBoundRepresentable` /
`minRepresentableFactor` (no JVM libraries; Scala.js-safe) and offering the
suggested minimum factor `1 / min`. It has no host until this UI exists; until then
the server-side `INVALID_LOGNORMAL_PARAMS` error that the lognormal-bound plan ships
is the only signal. It belongs past M4 because it attaches to the
mitigation-authoring surface M4 introduces.

**The browser change-notification consumer is part of that scope** (Decision 1).
The server publishes node invalidations and, after M4, mitigation-driven ones
too; nothing in the single-page app listens, so every publish reaches zero
subscribers. The consumer belongs here rather than in M4 because its core
operation is deciding which cached curves to discard for a given set of affected
nodes, and the shape of that client-side state is fixed by M4's response and
Compare-slot decisions. Building it before those land would target a layout about
to change. It is the same question as the three surfaces above, asked of a
fourth, and it takes the same input.

### ADR alignment

Reviewed the complete corpus in `docs/dev/` (all files in force per the
adr-constraints skill). Per-ADR outcome for this plan:

| ADR | Bearing | Alignment |
|---|---|---|
| 001 (Iron/smart constructors) | All new types | Compliant: every entity via `create`/refined params; no raw primitives in signatures |
| 002 (logging/telemetry) | Resolver wiring | Compliant: span attributes extended; no new log sinks |
| 003 (provenance) | D-4 layer | Compliant: `NodeProvenance` untouched; mitigation records are a separate layer beside it (DD-19 identity-free preserved) |
| 004a (+appendix) (persistence) | Storage mapping | Compliant: per-mitigation path mirrors per-node convention; single writer; DD-7 atomic whole-subtree write extended |
| 004b | — | No bearing (unadopted WebSocket variant) |
| 005 | Cache | Historical (superseded by ContentCache); no bearing beyond ADR-014/15 notes below |
| 006 | — | No bearing (collaboration unbuilt) |
| 007 (+appendix) (branching/merge) | Mitigation merges | Compliant: path-level merge gives disjoint-edit auto-merge; conflicts surface via existing `MergeConflict` |
| 008 | — | No bearing (conceptual error/resilience patterns; ADR-010/031 govern) |
| 009 (aggregation monoid) | Result-stage application | Compliant: transforms act on operands/finished aggregates, never in `combine`; law tests added |
| 010 (errors) | All validation | Compliant: `Validation` accumulation; typed channels; no exceptions |
| 011 (imports) | All code | Compliant by convention |
| 012 (mesh) | — | No app-level resilience/auth added |
| 014 (+appendices) (caching) | Cache keys | Compliant: outcomes cached, not curves; no transform params in keys (D3); effective-content keying reuses DD-16 unchanged |
| 015 (resolver) | Resolver edge | Compliant: `ensureCached` stays the single simulation entry point; mitigation is edge logic around it |
| 016 (config) | — | No new config in M1/M2 |
| 017 (+NOTES) (tree API) | M4 DTO buckets | Reviewed at §7.6.10: the tree PUT gains two mitigation buckets and the record is amended in M4 slice 5 (§7.6.9) |
| 018 (nominal wrappers) | `MitigationId` | Compliant: case-class wrapper over `SafeId`, `NodeId` pattern |
| 019 (frontend) | M4 | Reviewed at §7.6.10 for slices 1 to 5: compliant, each browser change touches one state class and no component gains state. The interface itself is M4 slice 6, reviewed at §7.6.17: parent-owned state, stateless components, and Pattern 6 for the popup, owned by the Design view (decision 21) |
| 020 (supply chain) + skill | M3 engine bump | Compliant: exact pin; first-party sibling → cooldown n/a (documented at pin site) |
| 021 (capability URLs) | — | Endpoints stay under `/w/{key}`; no new auth surface |
| 022 (secrets) | — | No credentials involved; mitigation data is ordinary domain content |
| 023 | — | No bearing (TLS/local trust) |
| 024 (PEP) | — | No authorization writes; PEP untouched |
| 025/027 (SPA routing/nginx) | — | No new routes outside existing prefixes |
| 026 (images) | — | Engine bump triggers the documented graalvm-builder rebuild (register-dev skill); no Dockerfile changes |
| 028 (+appendix) (query pane) | M3 KB | **Amendment required in M3**: Decision 5 "model built per-query" superseded by tree-version memoization; KB schema additions follow the existing catalog/dispatcher patterns |
| 029 (injection) | M3 predicate | **Table row required in M3**: targeting predicate is a new parser boundary (parsed once at the boundary by the formula parser; never interpolated) |
| 030 (authz orchestration) | M4 endpoints | Reviewed at §7.6.10: compliant. Each changed or new service method declares `(using Checked[Authority])`, and each controller binds `given Checked[Permission]` before the call |
| 031 (startup readiness) | — | No bearing |
| 032 (equality relations) | Diff/merge | Compliant: mitigation blobs join the storage relation automatically; domain relation deliberately blind to mitigations (OD-4 covers the compare-view consequence) |
| 033 (exception boundaries) | New code | Compliant: throw-free; no new catches |
| 034 (mitigation valuation model) | The whole plan | Compliant: `raw` is the cached mitigation-free fold, `mitigated` is derived at the read edge and never stored; the Option F portfolio arm is implemented in `CachedResultResolverLive` |
| 035 (error leakage prevention) | M4 endpoints | Reviewed at §7.6.10, where §5 gains one sentence in M4 slice 5. A predicate that does not bind is a drift signal: it is logged, it makes that one mitigation a no-op, and the structure read reports it as typed `BindProblem` values (§7.6.2 Decision 12). No refusal carries a sentence |
| 036 (confidential internal identifiers) | M4 request/response shapes | Reviewed at §7.6.10: compliant. `WorkspaceId` and `BranchRef` must not cross the client boundary in either direction. `CommitHash` is **not** in this category — it is already client input (`?at=`, `revertTree`) and already returned in `TreeHistoryEntry`, so returning it from a service read introduces no new exposure |
| INFRA-006 | — | No bearing (DB credentials) |

## File inventory

The file inventory lives in its own document, `PLAN-RISKTRANSFORM-INVENTORY.md`,
which the approval hook reads and only the user writes.

---

## 8. Targeting re-plan (continuation, 2026-08-10): predicate-first

**Ruling context.** The user rejected explicit-set general targeting
(2026-08-10): the targeting predicate was always the designed mechanism, an
explicit id set contributes nothing a predicate cannot express, and it is
exactly the surface the security review flagged as unbounded client-supplied
input (finding F4). This section re-plans targeting under the assumption
that the vql-engine work lands **as described in the sibling plan**
`../vague-quantifier-logic/docs/PLAN-range-formula-and-satisfying-set.md`
(implements the AC-1…AC-10 contract of `PROMPT-VQL-RANGE-AND-TARGETING.md`;
one authorized deviation: AC-9 superseded — untyped backend retired). It
supersedes §7.1's `MitigationTarget.Nodes` design and absorbs most of the
former M3 targeting scope.

**Delivered contract (vql-engine 0.13.1 — see §8.6 for the exact surface and
the single 0.10.2 → 0.13.1 pin bump; the 0.11.0 baseline below is retained as
the design-time assumption):**

- Typed path only; cross-compiled (JVM + Scala.js) — the parser and
  free-variable utilities are available in `common`/browser.
- Formula ranges: `ParsedQuery.range: Formula[FOL]` (breaking construction
  change), `BoundQuery.range: BoundFormula`, closed-world negation over the
  active domain, denominator = compound population.
- `satisfyingSet` entry point: exact, deterministic, type-checked,
  `Either[QueryError, Set[Value]]`, no sampling; validates
  free-variables-exactly-x and sort quantifiability (its input shape awaits
  the sibling plan's Ruling 1 — recommendation on record there: pre-parsed
  `Formula[FOL]` plus an `Either`-returning parse entry in the vague layer).

### 8.1 Design

**Targeting is a stored predicate.** The mitigation carries the predicate
source text; scope is a server-side resolution against the tree, never a
client-supplied node enumeration.

```scala
// common — new file domain/data/TargetingPredicate.scala
/** Restricted targeting sublanguage over one free node variable.
  * Boundary validation (cross-compiled, runs in browser and server):
  *  - parses via the engine's Either-returning parse entry
  *  - exactly one free variable (the target variable)
  *  - no answer variables; no quantifiers and no function terms (targeting
  *    fragment membership, §8.4-3)
  *  - predicate whitelist: structural/attribute predicates only — the
  *    mitigation-state predicates (`mitigate`, `mitigated`, `unmitigated`)
  *    are rejected case-insensitively (self-reference/fixpoint exclusion, §6).
  *    At M3 the KB is the authority — it marks its own predicates
  *    non-targetable, superseding this hardcoded set.
  * Wire format: the source string. The parsed formula is derived state,
  * never serialized. */
final case class TargetingPredicate private (source: TargetingSource)
object TargetingPredicate {
  def create(source: String): Validation[ValidationError, TargetingPredicate]
  given JsonCodec[TargetingPredicate]   // decode = create (boundary validation)
}
// iron/OpaqueTypes.scala: type TargetingSource = String :| (MinLength[1] & MaxLength[256])
// 256 (user ruling 2026-08-10): realistic predicates are tens of characters
// (a ~200-char string already holds a full multi-clause sentence); 256 is a
// convenient power-of-two ceiling and bounds parser work on stored text.

// common — Mitigation.scala rework
sealed trait MitigationTarget
object MitigationTarget {
  final case class Predicate(predicate: TargetingPredicate) extends MitigationTarget
  // Single-variant (RULED §8.4-1 = C, user 2026-08-10): the override anchor is
  // not a target variant — it is `overrideAnchor: NodeId` on
  // MitigationSpec.LeafStage, colocated with overrideBaseStamp (required iff
  // an Override component is present). Nodes(Set[NodeId]) is REMOVED.
}
```

**Resolution is a server component riding the memoized KB** (the ADR-028
memoization obligation moves here from the former M3):

```scala
// server — services/MitigationScopeResolver.scala
trait MitigationScopeResolver {
  /** Resolve every mitigation's predicate to a node-id set against the tree,
    * via the engine's satisfyingSet over the tree's typed model. Memoized per
    * tree version together with the KB itself; the context names WHICH tree
    * version (cache identity — see the memoization passage). */
  def resolve(context: ScopeResolutionContext, tree: RiskTree): IO[AppError, ResolvedScopes]
}
// ScopeResolutionContext: workspaceId + treeId + branch + Irmin revision —
// the full authority identity of the tree version (exact shape at M2
// elevation). ResolvedScopes: the per-mitigation outcome map — resolved
// Set[NodeId] or a per-mitigation resolution failure (F3 fix below); exact
// shape at M2 elevation.
```

**Storage is a trust boundary (predicate = stored source text).** The
predicate is necessarily persisted as its source string: the typed IL
(`BoundFormula`) has no serialization format, and binding is relative to a
specific tree version's type catalog — a stored bound form would go stale;
the source text re-parsed at the boundary is the only durable
representation. Every Irmin→register read therefore crosses the same
validation boundary as client input, which is already how tree reads work
today: `RiskTreeRepositoryIrmin.decodeNode`/`decodeMeta` decode through the
validating zio-json codecs (smart constructors, ADR-001) and reassemble via
`RiskTree.fromNodes` — tree-level invariants re-run on every read. The
mitigation collection (M2 storage) follows the identical pattern: decode =
`TargetingPredicate.create` = parse + sublanguage validation, so a
tampered or corrupted stored predicate fails the read with a typed
`RepositoryFailure`, never reaching the engine; parser cost on stored text
is bounded by the 256-char cap, and parse failures are `Either`-returned
(no exceptions) per the engine contract.

**The application algebra takes resolved scopes as input** — it no longer
reads ids off the mitigation (`common` stays engine-agnostic and the action
`Mits × Tree → Tree` is unchanged as algebra; only scope acquisition moves):

```scala
// common — MitigationApplication.scala rework (signature deltas only)
def scoped(tree: RiskTree, selection: MitigationSelection,
           resolvedScopes: Map[MitigationId, Set[NodeId]]): Map[NodeId, List[Mitigation]]
def effectiveTree(tree: RiskTree, selection: MitigationSelection,
                  resolvedScopes: Map[MitigationId, Set[NodeId]]): Validation[ValidationError, RiskTree]
def resultTransformFor(nodeId: NodeId, scoped: Map[NodeId, List[Mitigation]]): RiskResultTransform  // unchanged
```

In plain terms: the function that decides which mitigations apply to which
nodes used to read the answer directly off each mitigation record (its
stored id set). With predicates, that answer requires the engine and the
tree's typed model — which exist only on the server — while the application
algebra stays a pure function in `common`. So the server computes the
answer once (`MitigationScopeResolver`) and hands it to the same pure
functions as a lookup table. Example: Firewall stores the predicate
`leaf(x) /\ descendant_of(x, "Servers")`; the resolver evaluates it against the
current tree and produces `{firewall → {srv-web, srv-db}}`; `effectiveTree` then
transforms exactly those two leaves. This is a new consequence of the
predicate-first ruling (2026-08-10), not a previously discussed design —
its layering follows the OD-6 precedent (pure algebra in `common`,
environment-dependent computation server-side).

**Memoization — what changed vs. the earlier model (nothing structural,
two things moved).** The earlier model (recorded pre-§8): the query
knowledge base is rebuilt from scratch on every analytics query today; the
planned fix was ONE cache keyed on the tree version (the Irmin revision) —
same tree version, same KB — with mitigation scope resolution and the
precomputed `mitigated(x)` riding that cached KB. That model is unchanged.
What moved: (1) **when it lands** — it was an M3 (analytics) work item;
it is now an M2 obligation, because with predicate targeting every
*simulation* request needs scope resolution, so KB construction sits on the
hot path much earlier than analytics; (2) **what is cached** — the cache
entry now holds the KB *plus* the resolved scope map
(`Map[MitigationId, Set[NodeId]]`), since the scopes are a pure function of
the same tree version and would otherwise be recomputed per request. The
invalidation rule is identical: a new tree version (any tree edit) drops
the entry; nothing else does.

**Cache identity (security-review F1 fix, user-approved 2026-08-10).** The
cache must know *whose* tree version it holds, not merely which content:
one resolver-cache instance **per workspace** (the `ContentCache` DD-17
precedent — cross-workspace contamination becomes structurally
impossible), keyed inside the instance by (`TreeId`, branch, Irmin
revision), all passed explicitly via `ScopeResolutionContext`. Two
non-options, ruled out with reasons: keying on `TreeId` alone serves one
branch another branch's scope map; keying on the DD-16 **domain** hash is
wrong because that projection deliberately excludes node *names* while
predicates reference names — a rename changes resolution but not the
domain hash (the two-hash-relations distinction: byte-level identity, not
domain identity, is the correct key material). The KB built for scope
resolution is **results-free** (no simulation results — the targeting
sublanguage admits no simulation-backed symbols, §8.4-3), which is what
makes the cached entry a true pure function of the tree version. Eviction
of historic-revision entries: a capacity-2 slot per (tree, branch), ruled
(§8.4-5).

**Stage-domain scope restriction (ruled 2026-08-10).** A mitigation's
applied scope is **defined** as the predicate's satisfying set intersected
with its stage's domain: `scope(m) = satisfying(m.predicate) ∩
domain(m.spec)`, where `domain(LeafStage)` = the tree's leaves and
`domain(ResultStage)` = all nodes. This is a definition applied at every
resolution, not a validation check — a portfolio matched by a LeafStage
predicate (authored so, or drifted into the satisfying set by a rename or
merge) is simply outside the mitigation's scope, with no error and no
drift signal; the M1 write-time rule "LeafStage targets are leaves"
(§7.1.4) is superseded by this definition, which unlike the write check
holds on every stored tree state, including merge results no PUT ever
validated. The type level already makes the wrong application
unrepresentable (`LeafStageSpec.applyTo` accepts only `LeafParams`, which holds a
leaf's probability and shape and nothing else;
`effectiveTree` transforms leaf positions of the sealed `RiskNode` ADT),
so the definition and the types agree — the resolver computes what the
algebra could apply anyway. Consequences: an Override whose anchor node
is no longer a leaf applies nowhere (empty applied scope, surfaced
through the per-mitigation outcome, F3 pattern); `resolvedScope` in the
D-4 provenance record is the **applied** (post-restriction) scope.

**Validation split.** `common` (`RiskTree.validateMitigations`) keeps unique
ids/names and predicate parse-level validation; everything needing
resolution moves server-side to tree-write validation. An absolute
statement's target is derived from its anchor and carries no predicate of
its own (§7.6.12 decision 22, superseding §8.4-1's resolution check).
Unresolvable predicates (valid syntax, empty scope) are a no-op, not an
error — consistent with the dynamic-scope worked example (§7.4.1).
Provenance continues to record the resolved scope set per LEC (D-4 layer;
applied scope per the stage-domain definition above).

**Per-mitigation error isolation (security-review F3 fix, ruled
2026-08-10).** Resolution errors are isolated per mitigation and
accumulated, never short-circuited — ZIO's error-accumulation combinators
(`ZIO.partition`-style: resolve each predicate individually, collect all
failures alongside all successes), not `flatMap` sequencing. A predicate
that fails to *bind* against the tree version (its quoted node name was
renamed/deleted → `UnknownConstantOrLiteralError`) yields, for that
mitigation only, an empty scope plus a per-mitigation resolution-failure
signal in `ResolvedScopes`;
the request as a whole never fails because one stored predicate went
stale. A target derived from its anchor cannot diverge from it, so no
divergent override exists to read (§7.6.12 decision 22, superseding §8.4-4).

**Size bounds (F4 residue, absorbed here).** With enumeration gone, the
remaining wire bounds are small and land with the rework:
`TargetingSource` MaxLength 256; `RiskTree.mitigations` max 1000;
`TransformPipeline.steps` max 10 (revised from 100, user 2026-08-14: a
realistic pipeline stacks at most one of each of the five op types, so 10 is
a guard-rail ceiling with headroom, not a modeling maximum) — values ruled
2026-08-10, §8.4-2; count bounds enforced in validators per M1R-D1. `ScopeRestriction.NodesOnly` (selection,
request-scoped display state, M4) gets its bound in the M4 elevation.

### 8.2 Phase rework map

- **M1R (domain rework; replaces §7.1's targeting + absorbs former M3
  domain scope):** `TargetingPredicate`, `MitigationTarget` rework, algebra
  signature deltas above, bounds, test rework (MitigationEntitySpec /
  MitigationApplicationSpec re-targeted to predicates; parse-validation
  spec). Blocked on vql-engine **0.11.0 on Maven Central** and its Ruling 1
  outcome; elevation to implementation-grade happens then (OD-1 pattern).
  The as-built M1 `Nodes` code stays until M1R lands (pre-prod, nothing
  persisted, no migration).
- **M2 (persistence + resolver):** unchanged in storage shape
  (`mitigations/{id}` paths store the mitigation with its predicate
  source); `RiskResultResolver` consumes `MitigationScopeResolver` output;
  `MitigationStaleness.staleOverrides` unchanged (OD-6). KB + scope
  memoization per tree version lands here (was M3's perf item).
- **M3 (shrinks):** what remains after M1R absorbs targeting: the KB
  `Mitigation` sort + `mitigate`/`mitigated` analytics predicates with the
  precomputed `mitigated(x)` (§6), ADR-028 amendment + ADR-029 parser-
  boundary table row (the targeting predicate is a new parser boundary —
  the boundary lands with M1R, the ADR-029 row records it), vql 0.11.0
  adoption sweep (breaking `ParsedQuery` construction — register call sites
  in QueryServiceLive / app query state adapted at the pin bump).
- **M4/M5:** unchanged.

### 8.3 ADR alignment (delta)

ADR-028 (typed path only — strengthened by the engine's untyped
retirement); ADR-029 (new parser boundary: targeting predicate — table row
obligation); ADR-001 (predicate validated at the boundary via smart
constructor; server receives validated types); ADR-030 (resolution in
handlers/services, server-side). No new deviations.

### 8.4 Open decisions

All five items are **RULED** (2026-08-10) — no open decisions remain in
this section; the entries are kept as the decision record. Plan-wide, D4
and D5 (§4) remain open by design (decided at first mitigation wiring /
M4 elevation respectively).

1. **Override target anchoring.** The 4-layer staleness stack (stamp /
   edit popup / stale badge) and the stamp's meaning
   (ContentHash of the target leaf's DD-16 projection at authoring time —
   renames excluded by construction) are DECIDED and not reopened here.
   The only new question predicate-first targeting introduces is how the
   override *points at* its one leaf. (A) Predicate-only: the predicate
   must resolve to exactly one node, checked server-side at tree write. A
   rename can silently re-point the predicate at a *different* leaf; the
   stamp then mismatches, but the signal reads as "content changed" when
   the truth is "target changed" — two distinct drifts, one indicator.
   Worked example: override authored on the leaf named `primary-db` via
   the name predicate `named(x, "primary-db")` (§8.12); `primary-db` is renamed
   `db-main`, so the predicate resolves to the empty set and the override
   silently applies to nothing; worse, if another leaf is later renamed
   `primary-db`, the predicate re-points at *that* leaf and the override
   applies to the wrong node with only a stamp-mismatch badge as the clue. (B)
   `SingleNode(NodeId)` variant reserved for Override: node ids are
   rename-stable, so the override follows its leaf through renames with no
   false staleness (stamp fires only on genuine content edits — exactly
   the designed semantics); create-time checkable in `common`; costs one
   special case in the target ADT. (C — user-proposed 2026-08-10, best of
   both) Targeting stays **single-variant** (`Predicate` only, uniform
   storage and UX); the override's anchor is a `NodeId` field colocated
   with the stamp in `MitigationSpec.LeafStage`
   (`overrideAnchor: NodeId`, required iff an Override component is
   present — same cross-field rule family as `overrideBaseStamp`).
   Server-side write validation: the predicate's resolution must equal
   `{overrideAnchor}`. Divergence is a **distinct scope-drift staleness
   signal**, separate from the stamp's content-drift signal — the
   conflation that motivated B disappears, without forking the target ADT.
   Default authoring path: the UI emits a stable-id predicate for
   the picked leaf — `has_id(x, "<nodeId>")` (§8.12; was `x = "<nodeId>"`
   before `=` was retired), a node-reference atom over the id-literal sort
   (founded in the targeting fragment) — which (ids being rename-stable)
   never diverges from the anchor unless the node is deleted; a hand-written
   name-based predicate (`named(x, "<name>")`) is allowed and its drift is
   flagged precisely as scope drift.

   **UI authoring mechanism (user-elaborated 2026-08-10):** the user never
   types or pastes a node id — a node picker fills a fixed client-side
   template (concrete syntax fixed at elevation against the vql 0.11.0
   grammar) with the selected node's id, and the filled result travels as
   an ordinary predicate string; there is no separate wire shape for
   picked-vs-typed targeting. Security treatment of the template: the
   server grants it no trust — the filled string is untrusted input like
   every predicate (from the server's perspective the UI is just another
   HTTP client) and goes through the same parse (256-char bound, typed
   parse, `mitigate`/`mitigated` whitelist exclusion) plus the
   resolution-equals-`{overrideAnchor}` check. Two layers apply to the
   interpolation itself: `NodeId`'s refinement
   (`^[0-9A-HJKMNP-TV-Z]{26}$`) admits no quotes, spaces, or operator
   characters, so a conforming id cannot alter the template's parse shape
   (defence-in-depth relying on the constraint, per ADR-029's
   string-built-query rule); the controlling check is server-side — a
   forged or tampered predicate either fails parse/validation or resolves
   to something other than `{overrideAnchor}` and the write is rejected.
   A conceptual security review of this surface (predicates from
   untrusted actors generally) was commissioned 2026-08-10.

   **RULED: C (user, 2026-08-10)** — uniform predicate targeting, stable
   stamp anchor, and the two drift kinds become two distinguishable
   signals instead of one ambiguous badge. The deep security review
   (2026-08-10) confirmed the write-time anchor check is sound: no
   storable predicate can make an override touch a node other than its
   anchor at the moment of writing.

   > **Superseded by §7.6.12 decision 22 (2026-11-16):** an absolute statement's
   > target is derived from its anchor as `eq(x, node_id("<anchor>"))`, and a
   > request carries none. No hand-written predicate, no resolution check and no
   > scope-drift signal remain. The anchor field and the stamp stand as ruled
   > here.
2. **Bounds numbers** (§8.1). **RULED (user, 2026-08-10): values
   confirmed (`RiskTree.mitigations` max 1000, `TransformPipeline.steps`
   max 10 — revised from 100, user 2026-08-14), enforced as Iron literals** — the codebase's uniform vehicle
   for persisted-content and wire validity bounds (every `MaxLength`
   refinement in `iron/OpaqueTypes.scala`; the 256-char `TargetingSource`
   bound is already Iron by the same ruling). Runtime configuration (the
   `application.conf` nTrials pattern) was considered and rejected: that
   pattern serves per-request execution parameters that are never part of
   stored content, whereas these bounds govern persisted tree content
   validated at materialization — a lowerable configured bound would
   invalidate already-stored trees on re-read, and the grandfathering
   alternative (a server write-path-only check) splits validation across
   layers against ADR-001 and splits the bounding mechanism against the
   F5 single-mechanism requirement. Changing a bound is a one-line
   refinement edit shipped as a PATCH.
3. **Targeting sublanguage enforcement mechanics (security-review F4).**
   Settled part (no decision): simulation-backed symbols (`p95`, `p99`,
   `lec`) are excluded from targeting — admitting them would put
   whole-tree simulation on the tree-write path, make resolved scopes
   seed-dependent, and make targeting circular. Open part (since ruled
   below): the *mechanism*. User direction (2026-08-10): enforce by parsing targeting
   predicates against a restricted **FOL sub-grammar** (no vague
   quantifiers; term rule admits no function application, which excludes
   the simulation functions grammatically rather than by symbol
   whitelist), delegating as much as possible to the parser.

   > **Amended by §7.6.12 decision 15 (2026-11-13):** node-returning functions
   > are to be admitted to the targeting fragment, by an engine release that is
   > not yet planned. The simulation functions stay excluded. Until that release
   > is adopted, this paragraph describes the code.

   **Enforcement locus RULED (user, 2026-08-10): engine-side
   fragment-membership API.** The engine gains a function (beside the
   `fol.typed` layer; name and fragment-spec shape at elevation) that
   walks a parsed `Formula` and reports whether it lies in a declared
   fragment — for targeting: no quantifier nodes, no function terms; for
   screening: quantifier depth ≤ k (one implementation, two fragment
   specs — satisfies the F5 single-mechanism requirement for the cost
   bound). Register calls parse + membership check as one boundary step
   and keeps treating `Formula` as opaque. Rationale: the engine's
   Harrison-port parser core is preserved verbatim under its ADR-007
   (quantifier arms and the term-precedence tower are hardcoded there),
   so a restricted parser entry point would fork or reshape that
   protected core for no gain — a membership test on the parse tree
   accepts exactly the same string set, and parse output is inert data,
   so rejection before typed bind preserves the reject-at-the-language
   security property in full. Ships as a small engine release after
   0.11.0 (0.11.x); sibling-repo work, see §8.5.

   **Reach RULED (user, 2026-11-17): every inspection of a targeting
   formula.** The rule above covers the three walks register writes over
   `Formula` in `TargetingPredicate.scala`: `atomPredicates`,
   `appliedFunctions` and `namedNodeLiterals`. They move behind an engine
   API, and §7.6.15's and §7.6.17's signatures for them are superseded when
   register adopts it. The forbidden predicates are named by the
   `QueryPredicate` cases that are not allowed in a target, as §8.6.4's ruling
   of 2026-08-14 asks. A formula's predicate name "is compared to the
   forbidden names after lower-casing". The engine side is
   `docs/PLAN-targeting-formula-inspection.md` in the `vague-quantifier-logic`
   repository, and its open decisions are elevated there.

   **Quantifier exclusion RULED (user, 2026-08-10): excluded from the
   targeting fragment spec.** Targeting ranges over the node sort only and
   mitigation-state predicates are permanently barred (§6), so there is no
   sort to quantify over — the exclusion costs no expressiveness. A future
   asset-graph sort that were both quantifiable and legal in targeting would
   reopen this — asset-graph-epic scope (TODO §45), not M3. No open
   sub-questions remain.
4. **Read-time semantics of a divergent override (security-review F2).**
   Merges (byte-level, domain-blind per ADR-032) and post-write renames
   can produce stored trees where an override's predicate no longer
   resolves to `{overrideAnchor}`; the write-time check never sees these
   states. Options considered: suspend (no-op + scope-drift signal),
   apply at the anchor (the `NodeId` field wins; predicate becomes
   authoring convenience + drift detector), fail the read (rejected:
   availability cost, and the only option incompatible with the F3
   per-mitigation outcome pattern). **RULED (user, 2026-08-10):
   apply-at-anchor** — the rename-stable anchor keeps the override on
   the leaf the expert assessed; the divergence is reported as the
   scope-drift signal in the per-mitigation outcome. The
   companion question (LeafStage scope member that is not a leaf) is
   dissolved, not ruled: the stage-domain scope definition (§8.1) makes
   non-leaf matches fall outside a LeafStage mitigation's scope by
   construction — no suspend semantics needed.

   > **Superseded by §7.6.12 decision 22 (2026-11-16):** a target derived from
   > the anchor cannot diverge from it, so there is no divergent override to
   > read and no scope-drift signal.
5. **Resolver-cache eviction for historic revisions (security-review
   F6).** Compare slots and history scrubbing resolve historic revisions;
   memoizing those without bound accretes a heavyweight KB entry
   (descendants index, ~n·depth set entries) per visited revision.
   **RULED (user, 2026-08-10): head-only** — one entry per live
   workspace/tree/branch, replaced on head advance; historic reads
   resolve uncached. **Amended (user, 2026-09-13): capacity 2.** The slot
   holds at most two revisions and evicts the least recently used, so a
   pinned historic read takes the second position and the head entry
   survives. This keeps the bound structural — twice a constant rather
   than a constant — while removing the one cost head-only carried: a
   caller alternating between the head and a pinned revision missed on
   every call and gained nothing from the memo. The amendment preserves
   the reasoning below unchanged; only the claim that a single slot was
   the sole bounded option was too strong. Cost analysis behind the ruling: at realistic tree
   shapes (hundreds of nodes, depth < 10) a KB rebuild plus
   quantifier-free resolution is single-digit milliseconds **per predicate**
   (`satisfyingSet` scans the node domain once per predicate; total resolution
   is O(mitigations × nodes) cheap evaluations, memoized per tree version — the
   override subset barely contributes, since overrides resolve by their stored
   `overrideAnchor`, not a re-scan) — below the
   uncached portfolio re-aggregation a scrub step performs anyway, and
   orders of magnitude below fresh simulation (leaves × nTrials,
   default 10k) — while a retained entry is large; cheap-to-rebuild +
   expensive-to-retain is the head-only profile. Structurally the memo
   is a revision-checked, capacity-2 slot per (tree, branch), not an
   evicting map — no EvictionStrategy, no generic-cache extraction from
   ContentCache (design + `CacheStats` reuse only). The adaptive
   alternative — the composite key `(TreeId, BranchRef, CommitHash)` plus
   an eviction policy, which carries that extraction with it — remains
   recorded as TODO 49 with its trigger criteria, and the project's
   general preference for bounds by construction over eviction policies
   is TODO 52.

### 8.5 Sequencing note

The engine plan is the critical path: registers M1R elevation waits for the
sibling plan's rulings + phases 0–5 + a 0.11.0 Central release (supply-chain
skill applies to the bump; first-party waiver per ADR-020 §10). No register
mitigation code is written against an unreleased engine snapshot — the
Central-binary flow (DONE-PLAN-DEPENDENCY-REPUBLISH) is the only consumption
path. The fragment-membership API (§8.4-3, ruled engine-side) is a second
sibling deliverable: a small engine release after 0.11.0 (0.11.x), needed
by the register write-path validation at M2/M3 — not on the M1R critical
path, but its engine-plan slot should be scheduled alongside the 0.11.0
work. **DELIVERED — see §8.6:** the fragment API shipped in vql 0.12.0 as
`vql.fragment.FragmentCheck`; M1R uses it in `TargetingPredicate.create`.

### 8.6 M1R implementation-grade elevation (2026-08-13)

**Engine delivered — supersedes the "0.11.0 assumed" header above.**
vql-engine **0.13.1** is on Maven Central (first-party; cooldown-exempt,
ADR-020 §10). One release now carries the whole accumulated delta: formula
ranges + `satisfyingSet` (0.11.0), the fragment-membership API (0.12.0), and
the `fol.* → vql.*` package rename (0.13.0). Register adopts it in a **single
pin bump 0.10.2 → 0.13.1** (Decision 1 "absorb"; Decision 2 "target the
`vql.*` layout" — both ruled by the user 2026-08-13, so M1R is written against
the final package names, no intermediate `fol.*` pin). The engine surface M1R
consumes:

- Foundation (unchanged by the rename — top-level packages, cross-compiled to
  JS): `parser.FOLParser.parse(s: String): Either[parser.ParseError,
  Formula[FOL]]`; `logic.{Formula, FOL, Term}`;
  `logic.FOLUtil.fvFOL(fm: Formula[FOL]): List[String]`.
- Vague layer (now under `vql.*`): `vql.fragment.{Fragment, FragmentCheck,
  FragmentViolation}` with `FragmentCheck.check(formula: Formula[FOL],
  fragment: Fragment): Either[FragmentViolation, Unit]`;
  `vql.semantics.VagueSemantics.satisfyingSet` (M2 resolver, not M1R);
  `vql.error.QueryError`; `vql.typed.*`; `vql.parser.VagueQueryParser`;
  `vql.logic.ParsedQuery`.

**M1R lands as two green steps.** Each closes with the full suite green
(commonJVM + server + app + serverIt + BATS C); Step A is green before Step B
begins.

#### Step A — Engine adoption (pin bump + migration; no behaviour change)

- `build.sbt`: `vqlEngineVersion` `"0.10.2"` → `"0.13.1"`; project version
  PATCH bump; first-party cooldown-waiver comment at the pin site (ADR-020 §10,
  `vql-engine`, user-approved 2026-08-09). `APP_VERSION` mirrored to `.env` and
  `.env.irmin`.
- `import fol.* → import vql.*` across the 11-file foladapter surface (map
  below). Foundation imports (`parser`, `logic`) are untouched.
- `AppError.fromQueryError`: change `import fol.error.QueryError as QE` →
  `import vql.error.QueryError as QE`, and delete the four arms for variants
  removed in 0.11.0 — `RelationNotFoundError`, `SchemaError`, `DataStoreError`,
  `PositionOutOfBoundsError`. The remaining 18 arms are unchanged and the match
  stays exhaustive (verified against `vql.error.QueryError` at 0.13.1).
- `FolQueryFailureFromQueryErrorSpec`: drop `import fol.datastore.RelationName`
  (package deleted in 0.11.0), remove the cases constructing the four deleted
  variants, rewrite remaining imports to `vql.*`.

| File | Rewrite |
|---|---|
| `modules/app/src/main/scala/app/state/AnalyzeQueryState.scala` | fol.error→vql.error; fol.parser→vql.parser |
| `modules/common/src/main/scala/com/risquanter/register/http/requests/QueryRequest.scala` | fol.parser→vql.parser; fol.logic→vql.logic; fol.error→vql.error |
| `modules/common/src/main/scala/com/risquanter/register/domain/errors/AppError.scala` | fol.error→vql.error (+ prune 4 arms) |
| `modules/server/src/main/scala/com/risquanter/register/foladapter/QueryResponseBuilder.scala` | fol.result→vql.result; fol.typed→vql.typed |
| `modules/server/src/main/scala/com/risquanter/register/foladapter/RiskTreeKnowledgeBase.scala` | fol.typed→vql.typed |
| `modules/server/src/main/scala/com/risquanter/register/services/QueryService.scala` | fol.logic→vql.logic |
| `modules/server/src/main/scala/com/risquanter/register/services/QueryServiceLive.scala` | fol.logic/semantics/sampling/typed→vql.* |
| `modules/server/src/test/scala/com/risquanter/register/domain/errors/FolQueryFailureFromQueryErrorSpec.scala` | prune + vql.*; drop fol.datastore |
| `modules/server/src/test/scala/com/risquanter/register/foladapter/BinderIntegrationSpec.scala` | fol.parser/semantics/sampling/typed→vql.* |
| `modules/server/src/test/scala/com/risquanter/register/foladapter/QueryResponseBuilderSpec.scala` | fol.result/typed/quantifier/sampling→vql.* |
| `modules/server/src/test/scala/com/risquanter/register/foladapter/RiskTreeKnowledgeBaseSpec.scala` | fol.typed→vql.typed |

**Engine follow-on — 0.13.1 → 0.14.0 (published 2026-08-14, user-directed).**
0.14.0 prunes 10 more dead `QueryError` variants (`LexicalError`,
`UninterpretedSymbolError`, `ScopeEvaluationError`, `TypeMismatchError`,
`TimeoutError`, `QuantifierError`, `QueryStructureError`, `ResourceError`,
`ConnectionError`, `ConfigError`). Register adaptation: `build.sbt` pin
`"0.13.1"` → `"0.14.0"`; `AppError.fromQueryError` drops those 10 arms, leaving
8 surviving mappings (`ParseError`, `UnknownConstantOrLiteralError`,
`BindError`, `DomainNotFoundError`, `ModelValidationError`, `EvaluationError`,
`ValidationError`, `UnboundVariableError`) — match stays exhaustive;
`FolQueryFailureFromQueryErrorSpec` drops the 10 matching cases. Landed in the
same 0.10.18 PATCH as Step B. `FolUnknownSymbol` was later retired entirely
(Option D, PLAN-ERROR-REFACTORING §13): with no producer it was dead
end-to-end, so the type and its `UNKNOWN_SYMBOL` wire code were removed.

#### Step B — Predicate-targeting domain rework (§8.1 signatures made exact)

`iron/OpaqueTypes.scala` — new refined type:
```scala
type TargetingSource = String :| (MinLength[1] & MaxLength[256])
```

`domain/data/TargetingPredicate.scala` (NEW):
```scala
final case class TargetingPredicate private (source: TargetingSource)
object TargetingPredicate:
  /** Boundary validation (cross-compiled — runs in browser and server), two
    * phases (M1R-D2 RULED user 2026-08-14: gate short-circuits, formula checks
    * accumulate):
    *  - GATE (short-circuit, each step needs the prior's output):
    *    1. length-refine `source` into `TargetingSource` (also bounds the parser input);
    *    2. `parser.FOLParser.parse(source)` (Either-returning) — parse failure → ValidationError;
    *  - FORMULA CHECKS (accumulate via `Validation.validateWith`, independent walks over the parsed formula):
    *    3. `FragmentCheck.check(formula, Fragment.Targeting)` — no quantifiers, no function terms;
    *    4. `logic.FOLUtil.fvFOL(formula)` — exactly one free variable;
    *    5. no `mitigate` / `mitigated` atom predicate (self-reference exclusion, §6).
    * The parsed `Formula` is derived state; only `source` is stored/serialized. */
  def create(source: String): Validation[ValidationError, TargetingPredicate]
  given JsonCodec[TargetingPredicate]   // decode = create (boundary validation)
  given Schema[TargetingPredicate]
```

`domain/data/Mitigation.scala` — `MitigationTarget` rework and the override anchor:
```scala
sealed trait MitigationTarget
object MitigationTarget:
  final case class Predicate(predicate: TargetingPredicate) extends MitigationTarget
  // Nodes(Set[NodeId]) REMOVED (§8.4-1 = C)

final case class LeafStage(               // in object MitigationSpec
  transform: RiskLeafTransform,
  overrideBaseStamp: Option[ContentHash],
  overrideAnchor: Option[NodeId]          // required iff `transform` has an Override component
) extends MitigationSpec
```
**The `LeafStage` case above is superseded and has landed in a different shape**
(`docs/archive/plans/DONE-PLAN-LOSS-SHAPE-ALGEBRA.md`; see the note at §7.1.3). What ships is
`LeafAbsolute(replacement: AbsoluteReplacement, anchor: NodeId, baseStamp: ContentHash)`
beside `LeafRelative(likelihood, severity)`. Both fields are non-optional and sit
only on the absolute case, so the two cross-field rules stated next are enforced by
the type: a relative statement has nowhere to put an anchor or a stamp, and an
absolute one cannot be constructed without both. The anchor is named `anchor` and
the stamp `baseStamp`. The anchor is the leaf the stamp is computed from, and
the leaf the derived target names (§7.6.12 decision 22).

`Mitigation.create` (signature unchanged) cross-field rules become:
LeafStage + Override component ⇒ `overrideBaseStamp` AND `overrideAnchor` both
defined; LeafStage without an Override ⇒ both empty. The former "target
non-empty" and "Override ⇒ single-node target" rules are deleted (targeting is
a predicate; the single leaf is `overrideAnchor`).

`domain/data/MitigationApplication.scala` — the algebra takes resolved scopes
as a lookup table instead of reading ids off the mitigation:
```scala
def scoped(tree: RiskTree, selection: MitigationSelection,
           resolvedScopes: Map[MitigationId, Set[NodeId]]): Map[NodeId, List[Mitigation]]
def effectiveTree(tree: RiskTree, selection: MitigationSelection,
                  resolvedScopes: Map[MitigationId, Set[NodeId]]): Validation[ValidationError, RiskTree]
def resultTransformFor(nodeId: NodeId, scoped: Map[NodeId, List[Mitigation]]): RiskResultTransform  // unchanged
def applicationRecords(tree: RiskTree, selection: MitigationSelection,
                       resolvedScopes: Map[MitigationId, Set[NodeId]]): List[MitigationApplicationRecord]
```
`scoped` reads each enabled mitigation's node set from
`resolvedScopes.getOrElse(m.id, Set.empty)` (was `m.target match { Nodes(ids) => ids }`);
the `ScopeRestriction.NodesOnly` intersect is unchanged.

`domain/data/RiskTree.scala` — `validateMitigations` drops the
target-resolves-in-index and LeafStage-targets-leaves checks (resolution is
server-side now; the §8.1 stage-domain definition supersedes the write-time
leaf rule); keeps unique ids/names; predicate parse-level validity is already
enforced by `TargetingPredicate.create` at decode. Collection-count bound: see
M1R-D1.

**8.6.1 ADR alignment (M1R delta).**
- ADR-020 — pin exact; first-party cooldown waiver comment at the pin site.
  Engine bump triggers the graalvm-builder rebuild + BATS revalidation
  (ADR-026); "done" includes green BATS C.
- ADR-029 — the targeting predicate is a new parser boundary; **its table row
  lands in this pass** (parsed once by `FOLParser`, never interpolated;
  fragment-membership + single-free-var + `mitigate`/`mitigated` exclusion
  enforced at the boundary).
- ADR-001/010 — `TargetingPredicate.create` validates at the boundary
  (decode = create), errors accumulated; server receives validated types;
  storage re-parse on read is the same boundary (§8.1).
- ADR-033 — parse + fragment check are `Either`-returning; no new catches.
- ADR-018 — `MitigationId` wrapper unchanged; `TargetingSource` is an Iron
  opaque refinement (ADR-001). No new deviations.

**8.6.2 Decisions (M1R) — all ruled.**
- **M1R-D1 — vehicle for the collection-count bounds** (`RiskTree.mitigations`
  ≤ 1000, `TransformPipeline.steps` ≤ 10). **RULED (2026-08-13): validator.**
  The mitigations bound is enforced in `RiskTree.validateMitigations` (already
  the materialization boundary, re-run on every read). The steps bound is
  enforced in `Mitigation.create` (user ruling 2026-08-14: keep the current
  design), the sole materialization boundary for a result-stage pipeline — a
  `ResultStage` exists only inside a `Mitigation`, so every persisted/wire
  pipeline passes through `create`. `create` enforces both ends of the count:
  besides the `MaxPipelineSteps` ceiling it rejects an empty pipeline
  (`MinPipelineSteps = 1`, user ruling 2026-08-29) — an empty ResultStage
  pipeline is a structurally-lossy no-op, so it is rejected at construction.
  It is NOT in a `TransformPipeline` smart
  constructor: `TransformPipeline` is a monoid whose `combine` (`l.steps ++
  r.steps`) must stay total, so a validating constructor there would need an
  unsafe internal path that partly negates the guarantee. The fields stay plain
  `Seq`/`List`. Reifying the bound as
  an Iron `MaxLength` field type is **deferred to §9 Lever 2**, where it is
  applied uniformly across all tree collections (never mitigations-only). The
  "unbypassable" property §8.4-2 cares about is delivered by §9 Lever 1
  (private aggregate constructor), not by the field type — reifying before the
  constructor is closed buys little, and a mitigations-only refinement would be
  a half-refined domain.
- **M1R-D2 — error-reporting shape of `TargetingPredicate.create`.** **RULED
  (user, 2026-08-14): gate short-circuits, formula checks accumulate.** Length
  and parse form a short-circuit gate (each needs the prior's output, and the
  length refine bounds the string the parser sees); once parsed, the three
  independent formula checks (fragment membership, single free variable, no
  mitigation-state predicate) accumulate via `Validation.validateWith`, so an
  authoring form surfaces every formula-level problem in one round. Conforms to
  ADR-010 (accumulate independent, sequence dependent). The earlier plan
  wording "errors accumulated" was imprecise about the gate; this ruling is the
  precise form.

No other open decisions in M1R; plan-wide D4/D5 remain open by design.

**8.6.3 Verification plan (M1R).** Full suite green (the commands under
"Verification plan" above) at the end of BOTH Step A and Step B. New/changed
tests:
- `TargetingPredicateSpec` (NEW): accept a well-formed predicate; reject blank
  and > 256 chars; reject a quantifier; reject a function term; reject > 1 free
  variable; reject `mitigate` / `mitigated`.
- `MitigationEntitySpec`: retargeted from `Nodes` to `Predicate` +
  `overrideAnchor` cross-field rules.
- `MitigationApplicationSpec`: `scoped` / `effectiveTree` driven by a
  `resolvedScopes` lookup table.
- `FolQueryFailureFromQueryErrorSpec`: covers only the surviving `QueryError`
  variants (8 after the 0.14.0 prune — see the engine follow-on note below);
  green under `vql.error`.
- BATS C after the engine bump.

**8.6.4 Review findings & dispositions (routine + scoped complex review, 2026-08-14).**
Both review tiers ran on the M1R diff. Dispositions:
- **Done in M1R:**
  - *Finding 6 (free-var message):* the "more than one free variable" rejection
    now hints that unquoted words are variables and literal values must be
    quoted. Test added.
  - *Finding 1 + Finding 4 (`unmitigated` gap, case-sensitivity) — user ruling
    2026-08-14:* `reservedPredicates` now includes `unmitigated`, matched
    case-insensitively, so `unmitigated(x)` / `Mitigated(x)` are rejected at
    authoring alongside `mitigate`/`mitigated`. This completes the correctness
    of M1R's own reserved-name check (it was arbitrary while `mitigated` was
    reserved but its complement was not). The general mechanism lives at M3:
    the KB marks its own predicates non-targetable and supersedes this
    hardcoded set. Tests added.
- **Resolved by deletion (user ruling 2026-08-14):** Findings 2 and 5 both
  concerned the worsening-override diagnostic; it is deleted in full (code,
  tests, plan/doc references). `overrideAnchor` is retained for M2 staleness.
- **Deferred to M2/M4 — REQUIRED, not optional (user ruling 2026-08-14):**
  - *Finding 3 → M2/M4:* `MitigationApplicationRecord`'s derived codec
    re-validates nothing, so a tampered record (e.g. an 11-step pipeline)
    decodes cleanly. Latent today — nothing decodes these records from an
    untrusted source; they are display/provenance only. **Required deliverable
    of whichever phase first gives the record an inbound decode path (client
    resubmit or persist-and-reload):** a validating decoder (`mapOrFail`
    re-running the two spec rules — step limit and Override stamp/anchor).
    Landing that decode path without this re-check is a defect, not a choice.
- **No change (ruled design) — user ruling 2026-08-14, D1 = Option A:** the
  targeting boundary stays structural; typeless atoms (`eq(x, x)` select-all,
  `x > 5`, `named(x, "Ransomware")`) are accepted at authoring, and sort errors are
  caught by the typed bind at M3 resolution — which reuses the existing
  `satisfyingSet` + KB path, no new checker (§8.4-3 enforcement-locus ruling;
  typed bind's predicate-argument sort check). Early authoring-time feedback, if wanted, is an M3
  server-side validate round-trip (the form asks the server), never a
  client-side duplicate of the KB. Confirmed by the scoped review: the fragment
  grammar already excludes every function/arithmetic term.

### 8.7 Carried-forward rulings and cleanups (2026-08-14)

Rulings made in session 2026-08-14 that bind later phases of this plan; each
is incorporated at the named elevation and must not be re-derived or reopened
there.

1. **KB identity carrier — binds the M2 elevation.** RULED (user,
   2026-08-14): the §6 stable-id reconciliation carries the node id through
   the engine as the **typed `NodeId`** — domain elements become
   `Value(Asset, nodeId)` and register provides `given Extract[NodeId]` —
   not as the raw ULID String. Not in tension with engine ADR-015's
   rejection of typed carriers: that rejection fixed the ENGINE's container
   (`Value.raw` stays `Any`); this ruling decides only which JVM object
   register stores in that field, via the consumer extension mechanism
   ADR-015 itself defines. Engine ADR-016 (Carrier witness) is unimplemented
   in vql 0.13.1 and is NOT a prerequisite. (Confirmed settled — no timing
   decision — as §8.8 M2-D3a.)
2. **`QueryResponseBuilder` payload projection — folds into the same M2
   rework.** The current projection matches `v.raw` against `String` and
   duplicates the `Asset` sort declaration held by `RiskTreeKnowledgeBase`.
   The id reconciliation supersedes both: project by sort filter +
   `extract[NodeId]`, with one shared sort declaration. No standalone fix
   before M2.
3. **`Mitigation` sort identity carrier — binds the M3 elevation.** The M3
   KB schema's `Mitigation` sort follows the item-1 pattern by convention:
   typed `MitigationId` payload + register-provided
   `given Extract[MitigationId]`. Convention application, not a new
   decision.
4. **Probability-type naming — boyscout scope of the first phase whose file
   inventory covers `iron/OpaqueTypes.scala`, `iron/ValidationUtil.scala`,
   `RiskNode.scala` (the §9 hardening phase is the natural host).** RULED
   (user): the open-interval type, which metalog anchors and the preview grid
   use, is **`OpenProbability`**, refined by
   `ValidationUtil.refineOpenProbability`. The closed-interval type, which a
   leaf's likelihood and every probability read off the trials use, is
   **`Probability`**, refined by `ValidationUtil.refineProbability`.
   `probOfExceedance` returns `Probability`. The `RiskNode` scaladoc documents
   the leaf field as `Probability` [0,1], and `Probability`'s comment describes
   the interval difference. Explicitly ruled OUT (do not reopen): a general
   `EventProbability` rename and nominal occurrence-vs-exceedance separation —
   occurrence and exceedance probability are the same semantic type; roles
   live in field/method names.

### 8.8 M2 resolver-edge rulings (2026-08-15)

Decisions from the M2 scope-resolution session. Labelled `M2-D*` to avoid
collision with §4's `D*` and §8.6's `M1R-D*`. They bind the pending M2
implementation-grade elevation; exact signatures are written there, not here.

- **M2-D1 — scope-resolution placement. RULED (user, 2026-08-15): Option 1 —
  the service resolves scope.** A new `MitigationScopeResolver` turns each
  mitigation's targeting predicate into a `Set[NodeId]` via the engine's
  `satisfyingSet` over a **results-free KB** (targeting references structure
  and identity only, never simulation output, so resolution runs before any
  simulation). Resolution is selection-independent, so it is memoized on tree
  version identity `(WorkspaceId, TreeId, BranchRef, CommitHash)` — held in a
  capacity-2 slot per (tree, branch), per §8.4-5. The resolved `Map[MitigationId, Set[NodeId]]` is consumed at the
  resolver edge (§8.2) and is exactly what `MitigationApplication.scoped` /
  `effectiveTree` already take as of §8.6.

- **M2-D2 — resolver output shape. RULED (user, 2026-08-15): a `ScopeOutcome`
  coproduct; `toEither` + wrapper projections only (no `map`/`flatMap`).**
  Per-mitigation success/failure isolation (security-review F3): one
  mitigation's unresolvable predicate does not fail the whole resolution. The
  service partitions the outcome into resolved scopes before calling the §8.6
  algebra, so `MitigationApplication`'s signatures do not change.

- **M2-D3a — Asset identity carrier. SETTLED (not a decision): id-based.** The
  KB carries the typed `NodeId` (`Value(Asset, nodeId)` + `given
  Extract[NodeId]`), per §6's stable-id requirement and §8.7 item 1 — both
  already ruled id-based, so there was never a name-vs-id choice. Predicates
  reference node ids by construction, so name-based scope drift is not a
  representable state. There is no timing choice: the plan ships as one
  delivery, so "carrier at M2 vs later" is not a ruling — the carrier is built
  wherever it fits best for testability, naturally alongside the resolver
  (its first consumer).

- **M2-D3b — duplicate-node-name merge guard. RULED (user, 2026-08-15): A + B**
  (built with §9 Lever 1 — see below). Byte-level Irmin merge is per storage path and cannot see
  a cross-path invariant like global node-name uniqueness, so two branches can
  each add a differently-pathed node with the same name and the merge succeeds
  silently. The guard lives register-side (Irmin cannot host it): **A** — a
  pre-merge scan over the already-fetched branch blobs rejects with a
  descriptive `MergeConflict` when the union would duplicate a name; **B** — a
  post-merge validate-and-revert that runs the merged tree through
  `RiskTree.fromNodes` and reverts on failure. B is the general net for any
  cross-path invariant `fromNodes` enforces, so its completeness tracks
  `fromNodes`' invariant set — which is why node-name uniqueness must be
  *added* to `fromNodes`, and why B rides **§9 Lever 1** (fromNodes as the sole
  construction gate). A is the fast, specific early reject.

- **M2-D4 — resolver rename. RULED (user, 2026-08-15): `RiskResultResolver` →
  `CachedResultResolver`**, a separate mechanical change. `Simulator` is the
  Monte-Carlo engine that produces `RiskResult`; this type is the
  content-addressed cache + tree recursion + portfolio aggregation layer over
  it, and the new name says so. §7.2.2's use of the old name is stale pending
  the rename.

- **M2-D5 — engine carrier mechanism for the node sort. RECORDED (2026-08-15):
  the concrete registration, so the M2 elevation builds it rather than
  re-deriving it.** The KB carries each node as `Value(nodeSort, nodeId)` — the
  engine's `raw: Any` field holds the register `NodeId` object (M2-D3a / §8.7
  item 1), never a bare string. Three register-supplied pieces make it work,
  all reusing existing engine hooks (no engine change):
  1. **Domain.** `model.domains(nodeSort) =
     tree.index.nodes.keys.map(id => Value(nodeSort, id)).toSet` — one
     `NodeId`-carrying element per node.
  2. **Constant/literal path (superseded by §8.12 — the single id-then-name
     "guessing" validator described below is retired; the `Node` sort now has a
     name-only validator, and node-by-id / node-by-name are the explicit
     `has_id` / `named` predicates over dedicated value sorts. The claims that
     still hold: node references bind through `LiteralRef` to
     `Value(nodeSort, nodeId)` — a `NodeId`, not a string — via literal
     validators, never as registered constants; an unresolvable token fails at
     BIND → 400, never a silent empty scope).** Register a
     node-sort literal validator
     `nodeSort -> (s => NodeId.fromString(s).toOption.orElse(nameToId.get(s)))`
     in the `TypeCatalog`
     (`literalValidators: Map[TypeId, String => Option[Any]]` — the same hook
     that turns `"1000000"` into a typed `Loss`). Both a quoted id
     (`x = "<ulid>"`) and a quoted node name (`descendant_of(x, "Servers")`)
     bind through `LiteralRef` to `Value(nodeSort, nodeId)` — a `NodeId`, not a
     string: the validator parses the token as a ULID first, then falls back to
     a name lookup (so a name that is itself ULID-shaped reads as an id — a
     non-issue for human names). The name lookup is deterministic because node
     names are unique (M2-D3b adds that invariant to `RiskTree.fromNodes`), so a
     name resolves to exactly one id. A token that is neither a valid id nor a
     known node name fails at BIND (`TypeCheckError.UnparseableConstant` → 400),
     not silently as an empty scope. Neither ids nor names are registered as
     `catalog.constants` (that path yields a string-carried `ConstRef`); the
     validator is the sole node-constant path.
  3. **Node-identity predicate (renamed `=` → `eq` by §8.12).** Register the
     node-identity relation — `SymbolName("eq") -> PredicateSig(List(nodeSort,
     nodeSort))` with dispatcher impl
     `for { a <- args(0).extract[NodeId]; b <- args(1).extract[NodeId] } yield a == b`,
     backed by a register-provided `given Extract[NodeId]` (ADR-015 §2 consumer
     extension). (§8.12 replaces the infix `=` symbol with the prefix `eq` and
     adds `named` / `has_id` for node-by-name / node-by-id references; see §8.12
     for the current catalog.) Ordering operators (`< <= > >=`) are NOT
     registered on the node sort — nodes have identity, not order; ordering stays
     on the scalar sorts (`gt_loss`/`gt_prob` already cover it). `eq` is the only new operator
     targeting needs.

  **Structural predicates re-key id-native (simplification).** The
  `leaf`/`child_of`/`descendant_of`/`leaf_descendant_of` dispatchers currently
  back their predicates with name-keyed sets built by translating the id-keyed
  `TreeIndex` down to names (`leafNames`, `childrenByName`, `descendantsByName`).
  With the id carrier they key on `NodeId` directly — which `TreeIndex` already
  holds natively (`leafIds`, `children`, `descendants`) — so this rework DELETES
  the name-translation layer rather than adding one. Node-constant arguments
  (`descendant_of(x, "…")`) arrive as `NodeId` via the point-2 validator, so the
  comparison is id-to-id.

  **Open-world consistency (no engine type knowledge added).** The engine never
  holds a register type: `Value.raw` is `Any`, the literal validator returns
  `Any`, and all interpretation (`=` implementation, `Extract[NodeId]`) is
  injected by register. Engine-internal domain-set dedup relies only on `NodeId`'s
  universal `equals`/`hashCode`, never on knowing the type. So "storing NodeId in
  the engine" is the intended use of ADR-015's carrier/extract mechanism, not a
  breach of the open-world design — it adds nothing to the engine's own type
  vocabulary.

  **Sort rename `Asset` → `Node` (user-approved 2026-08-15).** Internal-only label
  (no wire/DTO/user surface): the sort holds risk nodes — leaves AND portfolios —
  and §6 reserves "asset" for the future asset-graph concept, so the current label
  is a borrowed misnomer. Applied in the same KB rework; the plan's
  `Value(Asset, …)` wording (§8.7 item 1, M2-D3a) reads `Value(Node, …)` after it.

  **Name-constant reconciliation (RESOLVED — required for screening, not only
  targeting).** The id carrier is not targeting-only: §8.7 item 2 flips the
  screening output builder (`QueryResponseBuilder`) to `extract[NodeId]`, so the
  screening KB's domain is id-carried too, and screening's existing "quoted
  node-name literal" feature (`child_of(x, "IT Risk")`) would break unless names
  resolve to ids. The id-or-name validator in point 2 above closes this for both
  paths uniformly; M2-D3b's node-name uniqueness is therefore load-bearing for
  the screening query path, not only for merge safety. Screening users type names
  (there is no picker), so this reconciliation is mandatory, not optional.

**Merge-control finding (2026-08-15) — context for M2-D3b and §8.4-4.** Register
does not define Irmin's merge resolution: the patched backend
(`irmin-graphql-3.11.0-merge-conflict.patch`) only *surfaces* a conflict as a
typed error; the 3-way merge itself is per-path server-side OCaml. A conflict
Irmin reports (both branches touched one path) is refused fail-closed with the
target head untouched — safe even for an unanticipated conflict. A cross-path
invariant violation (duplicate names) is the opposite: Irmin reports success,
so register must detect it (M2-D3b A/B). Defining a custom Irmin merge function
is possible but still per-value, so it cannot enforce a whole-tree invariant;
it is not pursued. The richer interactive conflict-resolution UI (one-click
keep-main/keep-scenario, parameter-average) is a deferred convenience item of
the **milestone-2b** merge workstream (DONE-PLAN-UI-MILESTONE-2B §8 / its scratch
tracker), not of this plan, and does not bear on M2.

### 8.9 M2 KB id-carrier elevation (Asset → Node) — implementation-grade (2026-08-15)

> **Amended by §8.12 (2026-08-25):** this section's `=` predicate and the
> id-or-name "guessing" node-sort literal validator are superseded — `=` is
> retired for prefix `eq`, node-by-name and node-by-id become the explicit
> `named` / `has_id` predicates, and the `Node` validator is narrowed to
> name-only. The id-carrier / `Asset → Node` rename and the response-builder
> projection below are unchanged. Read §8.12 for the current catalog shape.

First buildable, testable slice of M2: turn the `RiskTreeKnowledgeBase` sort
that currently carries node **names as `String`** into one that carries the
typed **`NodeId`**, rename the sort `Asset` → `Node`, register `=` on it, and
flip the screening output projection to the id carrier. This makes the exact
code for §8.7 items 1–2 and §8.8 M2-D3a / M2-D5. No new decisions — every shape
here is already ruled; this section only writes it verbatim so it is G1-covered.
Remaining M2 (resolver `MitigationScopeResolver`, `ScopeOutcome`, storage,
staleness, `CachedResultResolver` rename, M2-D3b `fromNodes` guard) is elevated
in a later continuation; it is not in this slice's scope.

**Files (all already in the M2 File inventory — no inventory change):**
`RiskTreeKnowledgeBase.scala`, `QueryResponseBuilder.scala`, `QueryServiceLive.scala`
(main); `RiskTreeKnowledgeBaseSpec.scala`, `QueryResponseBuilderSpec.scala`,
`BinderIntegrationSpec.scala` (test). `QueryService.scala` is unchanged (its
`evaluate` signature does not move).

**Companion object (new) — carrier + shared sort declaration.** Home for the
one `given Extract[NodeId]` and the single `NodeSort` declaration both the KB
and `QueryResponseBuilder` reference (removes the duplicate sort literal §8.7
item 2 flagged). Imports add `vql.typed.Extract`.

```scala
object RiskTreeKnowledgeBase:

  /** Canonical sort id for tree nodes (leaves and portfolios). Shared with
    * `QueryResponseBuilder` so the id projection uses one declaration. */
  val NodeSort: TypeId = TypeId("Node")

  /** Consumer carrier for the node sort (ADR-015 §2): the engine holds the
    * register `NodeId` opaquely in `Value.raw`; this lifts it back out. */
  given Extract[NodeId] with
    def apply(v: Value): Either[String, NodeId] = v.raw match
      case id: NodeId => Right(id)
      case other      =>
        Left(s"Extract[NodeId]: expected NodeId carrier for sort '${v.sort.value}', got $other")
```

**Class members — replacements.** `import RiskTreeKnowledgeBase.given` at the
top of the class body. `assetSort` becomes `nodeSort` sourced from the companion:

```scala
  val nodeSort: TypeId        = RiskTreeKnowledgeBase.NodeSort
  val lossSort: TypeId        = TypeId("Loss")
  val probabilitySort: TypeId = TypeId("Probability")
  val boolSort: TypeId        = TypeId("Bool")
```

`nameToNodeId` (public, unfiltered, name→id) is **removed** — its only consumer
was the old `QueryResponseBuilder` reverse lookup. It is replaced by `nameToId`,
the reserved-filtered map the node-sort literal validator's name branch uses.
This preserves today's behaviour: reserved-symbol names stay unbindable as node
constants, and `nameCollisions` still reports them. Placed after
`reservedFolNames` / `nameCollisions` (which are unchanged), so its use of
`reservedFolNames` is initialised first.

```scala
  /** Node name → NodeId for the node-sort literal validator's name branch.
    * Excludes reserved-symbol names (see `nameCollisions`). The map is
    * unambiguous: `RiskTree.fromNodes` rejects duplicate node names, so no two
    * entries can contend for one key. */
  val nameToId: Map[String, NodeId] =
    tree.index.nodes.iterator.collect {
      case (id, node) if !reservedFolNames.contains(node.name.value) => node.name.value -> id
    }.toMap
```

`nameToResult` (name-keyed result map) and `nodeNameConstants` (the
`Map[String, TypeId]` constants) are **removed**: results dispatch by `NodeId`
directly (the `results` param is already `Map[NodeId, LossDistribution]`), and
node constants now bind through the literal validator, not `catalog.constants`.

**Catalog.** `constants` empties; every `assetSort` becomes `nodeSort`; `=` is
added on the node sort; the node-sort literal validator is added (id first, then
name fallback — a name that is itself ULID-shaped reads as an id, a non-issue for
human names; a token that is neither fails at bind → 400, not a silent empty
scope).

```scala
  val catalog: TypeCatalog = TypeCatalog.unsafe(
    types = Set(
      TypeDecl.DomainType(nodeSort),
      TypeDecl.ValueType(lossSort),
      TypeDecl.ValueType(probabilitySort),
      TypeDecl.ValueType(boolSort)
    ),
    constants = Map.empty,
    functions = Map(
      SymbolName("p95") -> FunctionSig(List(nodeSort), lossSort),
      SymbolName("p99") -> FunctionSig(List(nodeSort), lossSort),
      SymbolName("lec") -> FunctionSig(List(nodeSort, lossSort), probabilitySort)
    ),
    predicates = Map(
      SymbolName("leaf")               -> PredicateSig(List(nodeSort)),
      SymbolName("portfolio")          -> PredicateSig(List(nodeSort)),
      SymbolName("child_of")           -> PredicateSig(List(nodeSort, nodeSort)),
      SymbolName("descendant_of")      -> PredicateSig(List(nodeSort, nodeSort)),
      SymbolName("leaf_descendant_of") -> PredicateSig(List(nodeSort, nodeSort)),
      SymbolName("gt_loss")            -> PredicateSig(List(lossSort, lossSort)),
      SymbolName("gt_prob")            -> PredicateSig(List(probabilitySort, probabilitySort)),
      SymbolName("=")                  -> PredicateSig(List(nodeSort, nodeSort))
    ),
    literalValidators = Map(
      nodeSort        -> ((s: String) => NodeId.fromString(s).toOption.orElse(nameToId.get(s))),
      lossSort        -> ((s: String) => s.toLongOption.filter(_ >= 0L)),
      probabilitySort -> ((s: String) => s.toDoubleOption.filter(d => d >= 0.0 && d <= 1.0))
    )
  )
```

Covariance widens each `Option[NodeId]` / `Option[Long]` / `Option[Double]` to
the declared `String => Option[Any]`; if inference balks on the mixed map, the
node lambda is annotated `: Option[Any]` (fallback only).

**Dispatcher — id-native.** The name-keyed sets (`leafNames`, `portfolioNames`,
`childrenByName`, `descendantsByName`) are **deleted**; predicates key on `NodeId`
via `TreeIndex`'s native `leafIds` / `children` / `descendants`. `lookupResult`
keys on `NodeId`:

```scala
  private val leafIdSet: Set[NodeId] = index.leafIds
  private val portfolioIds: Set[NodeId] =
    index.nodes.collect { case (id, _: RiskPortfolio) => id }.toSet

  private def lookupResult(id: NodeId, ctx: String): Either[String, LossDistribution] =
    results.get(id).toRight(s"$ctx: no simulation result for node '${id.value}'")

  val dispatcher: MapDispatcher = MapDispatcher(
    functions = Map(
      SymbolName("p95") -> { args =>
        for id <- args(0).extract[NodeId]; result <- lookupResult(id, "p95")
        yield percentile(result, 0.95)
      },
      SymbolName("p99") -> { args =>
        for id <- args(0).extract[NodeId]; result <- lookupResult(id, "p99")
        yield percentile(result, 0.99)
      },
      SymbolName("lec") -> { args =>
        for
          id        <- args(0).extract[NodeId]
          threshold <- args(1).extract[Long]
          result    <- lookupResult(id, "lec")
        yield result.probOfExceedance(threshold)
      }
    ),
    predicates = Map(
      SymbolName("leaf")      -> { args => args(0).extract[NodeId].map(leafIdSet.contains) },
      SymbolName("portfolio") -> { args => args(0).extract[NodeId].map(portfolioIds.contains) },
      SymbolName("child_of") -> { args =>
        for child <- args(0).extract[NodeId]; parent <- args(1).extract[NodeId]
        yield index.children.getOrElse(parent, Nil).contains(child)
      },
      SymbolName("descendant_of") -> { args =>
        for desc <- args(0).extract[NodeId]; ancestor <- args(1).extract[NodeId]
        yield (index.descendants(ancestor) - ancestor).contains(desc)
      },
      SymbolName("leaf_descendant_of") -> { args =>
        for desc <- args(0).extract[NodeId]; ancestor <- args(1).extract[NodeId]
        yield
          val descs = index.descendants(ancestor) - ancestor
          descs.contains(desc) && leafIdSet.contains(desc)
      },
      SymbolName("gt_loss") -> { args =>
        for a <- args(0).extract[Long]; b <- args(1).extract[Long] yield a > b
      },
      SymbolName("gt_prob") -> { args =>
        for a <- args(0).extract[Double]; b <- args(1).extract[Double] yield a > b
      },
      SymbolName("=") -> { args =>
        for a <- args(0).extract[NodeId]; b <- args(1).extract[NodeId] yield a == b
      }
    )
  )
```

**Model.** Domain elements carry `NodeId`:

```scala
  private val nodeDomain: Set[Value] =
    tree.index.nodes.keys.map(id => Value(nodeSort, id)).toSet

  val model: RuntimeModel = RuntimeModel(
    domains = Map(nodeSort -> nodeDomain),
    dispatcher = dispatcher
  )
```

**`QueryResponseBuilder`.** The `nodeIdLookup` parameter is removed; node values
are projected by sort filter + `extract[NodeId]`. Imports drop the now-unused
local `TypeId`/`assetSort` and add `vql.typed.extract`.

```scala
object QueryResponseBuilder:
  import RiskTreeKnowledgeBase.given

  def from(output: EvaluationOutput[Value], queryEcho: String): QueryResponse =
    val matchingIds = output.satisfyingElements.toList
      .filter(_.sort == RiskTreeKnowledgeBase.NodeSort)
      .flatMap(_.extract[NodeId].toOption)
    QueryResponse(
      satisfied         = output.satisfied,
      proportion        = output.proportion,
      rangeSize         = output.rangeElements.size,
      sampleSize        = output.rangeElements.size,
      satisfyingCount   = output.satisfyingElements.size,
      satisfyingNodeIds = matchingIds,
      queryEcho         = queryEcho
    )
```

**`QueryServiceLive`.** One call-site change; the `kb.nameToNodeId` argument is
gone:

```scala
        response = QueryResponseBuilder.from(output, queryText)
```

The `nameCollisions` diagnostic block (lines ~68–74) is unchanged.

**Doc/comment sweep (in the same edit):** the KB class scaladoc sort table
(`Asset | String` → `Node | NodeId`, "node identity (leaves and portfolios)"),
the function/predicate signature tables (`Asset` → `Node`, add a `= | (Node,
Node) | NodeId equality` row), the `reservedFolNames` scaladoc (it now filters
`nameToId`, not `catalog.constants`), the `nameCollisions` scaladoc ("building
`nameToId`" not "building `catalog.constants`"), and the `QueryResponseBuilder`
scaladoc ("Node-sorted values projected to `NodeId` via `extract[NodeId]`").

**ADR alignment.** ADR-015 §2 — compliant (consumer `given Extract[NodeId]`, no
engine change). ADR-018 — compliant (carrier is the nominal `NodeId`). ADR-001 —
improved: `=` and structural predicates compare typed `NodeId`, the only raw
`String` is the literal-validator parse input (the sanctioned boundary). ADR-010
— unchanged (`Extract` returns `Either`). ADR-029 — improved: node constants are
whitelist-constrained to real ids / known names at bind. No deviations.

**Reserved-name sync (`=`).** `reservedFolNames` is defined as the union of the
catalog's function and predicate symbol names (`FolSymbols.reservedNames`, the
single source of truth also used by the DTO gate `requireNoReservedNames`); the
C4 test asserts that equality. Registering `=` adds it to `catalog.predicates`,
so `=` is added to `FolSymbols.reservedNames` too — keeping the two sets equal
and C4 passing untouched. Consequence: a node literally named `=` is excluded
from `nameToId` / rejected by the DTO gate, same as any other symbol name (no
real node carries that name). `FolSymbols.scala` is in the File inventory for
this slice.

**Decision-trigger check.** #4/#5 (the `QueryResponseBuilder.from` signature and
the KB behaviour rework) are covered verbatim by §8.7 items 1–2 and §8.8
M2-D3a/M2-D5 — plan execution, not an unplanned trigger. #8: the three specs are
rewritten to assert on `NodeId` instead of `String`; same behaviours, no
assertion weakened or removed. No open decisions.

**Determinism note.** The name→id branch is deterministic.
`RiskTree.requireDistinctNodeNames` rejects duplicate node names inside
`fromNodes`, so every construction path — write, merge, store-load,
programmatic — yields a tree in which one name maps to one node.

**Verification plan.**

```bash
sbt server/compile
sbt server/test                 # RiskTreeKnowledgeBaseSpec, QueryResponseBuilderSpec,
                                # BinderIntegrationSpec green
sbt 'commonJVM/test; server/test'
sbt serverIt/test               # unaffected by this slice; must stay green
run_bats tests/bats/suite-c-in-memory.bats   # fast gate after code change
```

New/updated test cases: `=` node equality binds and evaluates
(`x = "<ulid>"` true for that node, false for others); a quoted node-name
literal resolves to its id (`child_of(x, "IT Risk")`); a reserved name stays
unbindable (`nameCollisions` non-empty, bind fails); structural predicates
(`leaf`/`child_of`/`descendant_of`/`leaf_descendant_of`) return the same sets as
before over the id carrier; `p95`/`p99`/`lec` dispatch by id; the response
builder projects node values to `NodeId` and drops non-node sorts.

### 8.10 M2 slice status & pickup map (2026-08-15)

M2 ships as one delivery; the slices below are internal testability sequencing,
not separate releases. This is the resume list for a cold session: what is
elevated to exact signatures, what is only ruled, and where each lives. Update
the status column as slices land.

| # | Slice | Status | Elevation / ruling anchor |
|---|-------|--------|---------------------------|
| 1 | **KB id-carrier (Asset → Node)** — sort rename, `NodeId` carrier, `given Extract[NodeId]`, node-reference predicates (`eq` / `named` / `has_id`, §8.12; `=` and the id-or-name guessing validator retired), name-only `Node` literal validator, id-native structural dispatchers, `QueryResponseBuilder`/`QueryServiceLive` flip | **Landed — §8.11 (0.10.19) + §8.12 (0.10.21)** | §8.9 + §8.12 (exact code); §8.7 items 1–2; §8.8 M2-D3a, M2-D5 |
| 2 | **`MitigationScopeResolver` + `ScopeOutcome`** — results-free KB; `satisfyingSet` turns each targeting predicate into `Set[NodeId]`; per-mitigation success/failure isolation; memoized on `(WorkspaceId, TreeId, BranchRef, CommitHash)`; output `Map[MitigationId, Set[NodeId]]` | **Landed — §8.13 (0.10.22)** | §8.8 M2-D1, M2-D2; §8.2 resolver edge; §8.13 |
| 3 | **`RiskResultResolver` → `CachedResultResolver` rename + resolver-edge wiring** — edge takes `resolvedScopes: Map[MitigationId, Set[NodeId]]` (not `MitigationSelection`); result-stage transforms applied at the edge, never cached (D3) | **Landed — §8.14** (§7.2.2 stale box reconciled here) | §8.8 M2-D4; §7.2.2; §8.6 algebra |
| 4 | **Storage — one Irmin path per mitigation** — `WorkspaceStoragePaths.treeMitigations`; `RiskTreeRepositoryIrmin` read/write; whole-subtree replacement (DD-7); byte-level conflict pre-check (ADR-032) | **Landed — `1c835d7`** | §7.2.1 |
| 5 | **`MitigationStaleness.staleOverrides`** — diagnostic-only override-staleness set (frozen-opinion semantics; resolution ignores it); stamp writing on the tree-PUT path | **Landed — §8.15, `1c835d7`** | §7.2.2a (OD-6) |
| 6 | **M2-D3b duplicate-node-name merge guard (A + B)** — pre-merge scan (A) + post-merge `fromNodes` validate-and-undo (B) | **Partly landed; A and B both elevated.** The `fromNodes` node-name invariant landed with §9 Lever 1 (`requireDistinctNodeNames`, 0.10.29). A and B carry exact signatures in §8.19, together with the revert repair path B depends on; M2-D7 ruled A into the same slice, so §8.19 closes M2-D3b | §8.19 (exact code); §8.8 M2-D3b; §9 Lever 1; §8.4-4 |

The cross-slice dependency this table used to carry is discharged: slice 1's
name→id map is already deterministic, because the `fromNodes` uniqueness
invariant landed ahead of it.

What slice 6 still owes is the merge guard itself: no merge-path caller runs the
merged tree through `fromNodes`. Two mechanisms narrow the exposure, and they
stand in different relations to the ruling.

Already in place when A + B were ruled: the conflict scan covers
`risk-trees/{treeId}/meta`, and every `writeTree` rewrites `meta` with a fresh
`updatedAt`, so a tree edited on both branches conflicts there before any node
path is reached. The duplicate-name case survives the scan only when both sides
produce byte-identical metadata, which needs the same millisecond and no
divergence in `seedVarHighWater`.

Arrived after the ruling: node-name uniqueness joined `fromNodes`, and
`rebuildTree` routes every load through it, so a merged tree that does violate
the invariant now fails to load with `RepositoryFailure` instead of being served.
That is what changed the failure from the silent acceptance M2-D3b describes into
a loud one.

A and B therefore convert a narrow race that makes one tree unreadable until it
is reverted into a refused merge with a message naming the duplicate, and make
the guarantee the whole `fromNodes` invariant set rather than whatever `meta`'s
timestamp happens to catch.

Files for slices 3–6 are already in the M2 File inventory (they edit or rename
existing files). Slice 2 is the exception: its resolver, per-workspace registry,
and spec are genuinely new files, added to the inventory by §8.13. Each pending
slice gets its own §8.x implementation-grade elevation (exact signatures, per the
Plan Quality Gate) presented before its first source edit, exactly as §8.9 was.

### 8.11 M2 bind-error → UNKNOWN_REFERENCE classification + vql 0.16.0 re-pin — implementation-grade (2026-08-19)

Elevates the last piece of the M2 KB id-carrier workstream: collapse the
two-tier bind-error handling into the single `fromQueryError` mapper now that
vql-engine 0.16.0 exposes each bind error's sort name. An unknown quoted node
name maps to HTTP 400 `UNKNOWN_REFERENCE` (was `BIND_FAILED`), which turns the
serverIt `QueryEndpointSpec` H3 test green. **Option A (ruled 2026-08-18):** the
widened `FolUnknownReference` carries the engine's rendered messages and
round-trips through the existing `ErrorDetail` **message** slot, mirroring
`FolBindFailure` — no wire-contract redesign (PLAN-ERROR-REFACTORING §5 A/B/C is
NOT adopted). The cleanup this creates is recorded in PLAN-ERROR-REFACTORING §11.

**Engine facts (vql 0.16.0, `vql/error/QueryError.scala`):**
`QueryError.BindError(details: List[BindErrorDetail])`, with
`messages: List[String] = details.map(_.rendered)`. `BindErrorDetail` is an enum
in `vql.error` (primitives only — the error layer must not depend on `vql.typed`):
`UnparseableConstant(name, sortName, sourceText, rendered)` and `Other(rendered)`.
An unresolved quoted node name binds to
`UnparseableConstant(name, sortName = "Node", …)`. `TypeCheckError.UnparseableConstant`
(the typed layer) is unchanged at 3 fields, so `BinderIntegrationSpec` B2 is untouched.

#### Exact signatures

```scala
// build.sbt
val vqlEngineVersion = "0.16.0"        // was "0.14.0" (line 39)
// ThisBuild / version := "0.10.19"    // PATCH on landing (bug fix + step)

// modules/common/.../domain/errors/AppError.scala  — object FolQueryFailure

/** Node-sort discriminator: the TypeId.value the engine crosses in
  * BindErrorDetail.UnparseableConstant.sortName when a quoted token failed the
  * node-sort literal validator. The catalog declares TypeId(NodeSortName)
  * indirectly via RiskTreeKnowledgeBase.NodeSort = TypeId("Node"); a drift-guard
  * assertion in RiskTreeKnowledgeBaseSpec binds the two, matching the
  * FolSymbols mirror-plus-drift convention. */
val NodeSortName: String = "Node"

/** Widened from a single name to the engine's rendered messages, one per
  * unresolved node reference. Mirrors FolBindFailure so decode round-trips
  * losslessly through the ErrorDetail message slot. */
final case class FolUnknownReference(messages: List[String])
  extends FolQueryFailure:
  override def getMessage: String =
    s"Unknown reference(s): ${messages.mkString("; ")}"

// fromQueryError — new import + two changed arms
import vql.error.BindErrorDetail

case e: QE.UnknownConstantOrLiteralError =>            // unreachable for register, kept correct
  FolUnknownReference(List(e.message))

case e: QE.BindError =>
  val allNodeUnresolved =
    e.details.nonEmpty && e.details.forall {
      case BindErrorDetail.UnparseableConstant(_, sortName, _, _) => sortName == NodeSortName
      case _                                                      => false
    }
  if allNodeUnresolved then FolUnknownReference(e.messages)
  else                      FolBindFailure(e.messages)   // e.errors accessor is gone at 0.16.0

// modules/common/.../domain/errors/ErrorResponse.scala

// encode dispatch (was: case FolUnknownReference(name) => makeFolUnknownReferenceResponse(name))
case FolUnknownReference(messages) => makeFolUnknownReferenceResponse(messages)

// decode UNKNOWN_REFERENCE arm (was: FolUnknownReference(firstField) — the "query" bug)
case ValidationErrorCode.UNKNOWN_REFERENCE =>
  FolUnknownReference(details.map(_.message))

// builder — now one detail per message, mirroring makeFolBindFailureResponse
def makeFolUnknownReferenceResponse(
  messages: List[String], domain: String = "query", requestId: Option[String] = None
): (StatusCode, ErrorResponse) =
  val details = messages.map(m => ErrorDetail(domain, "query", ValidationErrorCode.UNKNOWN_REFERENCE, m, requestId))
  val message = s"Unknown reference(s): ${messages.mkString("; ")}"
  (StatusCode.BadRequest, ErrorResponse(JsonHttpError(StatusCode.BadRequest.code, message, details)))
```

#### Test changes

```scala
// FolQueryFailureFromQueryErrorSpec (server test) — bindSuite rewritten for the
// 0.16.0 BindError(details) shape (the List[String] constructor is gone) and
// extended with classification cases:
import vql.error.BindErrorDetail
//  (a) all node-unresolved            → FolUnknownReference(messages)
//  (b) node-unresolved + Other(...)   → FolBindFailure (genuine type error dominates)
//  (c) homogeneous non-node (sort "Loss") UnparseableConstant → FolBindFailure
//  existing message-preservation tests re-expressed over details/messages

// ErrorResponseSpec (common test) — add the missing arm, mirroring FolBindFailure:
test("FolUnknownReference roundtrip preserves list losslessly") {
  val messages = List("Unknown reference: 'Foo'", "Unknown reference: 'Bar'")
  val original = FolQueryFailure.FolUnknownReference(messages)
  ErrorResponse.decode(ErrorResponse.encode(original)) match
    case f: FolQueryFailure.FolUnknownReference => assertTrue(f.messages == messages)
    case other => assertTrue(other.isInstanceOf[FolQueryFailure.FolUnknownReference])
}

// RiskTreeKnowledgeBaseSpec (server test) — drift guard for the discriminator:
test("NodeSort.value matches the classifier's NodeSortName") {
  assertTrue(RiskTreeKnowledgeBase.NodeSort.value == FolQueryFailure.NodeSortName)
}
```

#### File inventory (delta)

Already listed in `## File inventory`: `build.sbt`, `AppError.scala`,
`FolQueryFailureFromQueryErrorSpec.scala`, `RiskTreeKnowledgeBaseSpec.scala`.
Added by §8.11: `ErrorResponse.scala`, `ErrorResponseSpec.scala` (both under the
inventory heading above). `AnalyzeQueryState.scala` matches `FolUnknownReference`
by type only — **not** touched. `QueryEndpointSpec.scala` (serverIt H3) asserts
the wire code and goes green unmodified — **not** touched.

#### ADR alignment

- **ADR-028** (VQL query evaluation): classification lives in the single
  `fromQueryError` mapper; no `QueryBinder.bind` bypass. Compliant.
- **ADR-020 §10** (supply chain): 0.16.0 re-pin under the first-party cooldown
  waiver already naming `vql-engine` (user-approved 2026-08-09); exact pin. Compliant.
- **ADR-001 / ADR-010** (validate at the boundary, typed errors): error mapping
  stays at the HTTP edge; unchanged. Compliant.
- **Trigger #4** (case-class field change): `FolUnknownReference` `name: String`
  → `messages: List[String]` — specified verbatim here; approval of this section
  is its echo. **Trigger #8** (test assertions): the `bindSuite` rewrite is forced
  by the 0.16.0 `BindError` shape change and specified verbatim; the roundtrip and
  drift-guard tests are additive. Both covered by this plan — no separate halt.

#### Open decisions

One design note (not a user decision): `NodeSortName` lives in the
`FolQueryFailure` object (common), the catalog keeps `TypeId("Node")`, and a
drift-guard test binds them — matching the existing `FolSymbols` mirror-plus-drift
convention rather than coupling the catalog to the errors package.

Two blockers surfaced at implementation and were ruled 2026-08-21:

- **D1 — Scala.js toolchain mismatch.** vql-engine 0.16.0's Scala.js artifact is
  built with Scala.js 1.22 (`scalajs-library 1.22.0`, IR 1.22); register's linker
  was `sbt-scalajs 1.20.0` (IR up to 1.20), so the `app` module could not link.
  ✅ RULED **Option B**: bump register's `sbt-scalajs` to `1.22.0` in
  `project/plugins.sbt`. Supply chain: 1.22.0 is the latest (`org.scala-js`,
  established publisher), published 2026-06-20 — past the 14-day cooldown; exact
  pin. `sbt-scalajs-crossproject` stays at `1.3.2` unless the link fails.
- **D2 — Maven Central availability.** 0.16.0 was published to Maven Central
  2026-08-21 (both `vql-engine_3` and `vql-engine_sjs1_3`), so the GraalVM/frontend
  Docker builds and CI resolve it. The earlier note that 0.16.0 was already on
  Central was premature; corrected here.

#### Verification plan

```
sbt 'commonJVM/test; server/test'                 # classification + roundtrip + drift guard
sbt app/test                                       # frontend unaffected (type-only match)
sbt "serverIt/testOnly *QueryEndpointSpec"         # H3 → 400 UNKNOWN_REFERENCE
sbt "serverIt/test"                                # full IT tier
run_bats tests/bats/suite-c-in-memory.bats         # smoke
```
Then: version bump PATCH (`0.10.18` → `0.10.19`), mirror `APP_VERSION` into
`.env` and `.env.irmin`; doc-consistency sweep (the `FolUnknownReference` /
`FolBindFailure` doc-comments in `AppError.scala`; PLAN-ERROR-REFACTORING §11).

#### Outcome (2026-08-31) — spun-off cleanup completed; vql pin advanced to 0.17.0

The cleanup §8.11 deferred to PLAN-ERROR-REFACTORING §11 has landed, and that
plan is closed (archived at `docs/archive/plans/DONE-PLAN-ERROR-REFACTORING.md`).
Verified against the code at register `0.10.28`:

- **Sibling `decode` arms brought onto the message slot (that plan §13,
  Option D).** `FolUnknownSymbol` is retired entirely — no producer, no type,
  no `UNKNOWN_SYMBOL` wire code remain (zero source references). It was dead
  end-to-end once vql-engine 0.14.0 pruned its producing variant.
  `FolDomainNotQuantifiable` is folded from `(typeName, availableTypes)` to a
  single `message: String` rendered at the `fromQueryError` boundary in
  `AppError.scala`. Every FOL `decode` arm now reads the per-detail message
  slot; the §5 `Diagnostic` wire redesign was **not** adopted.
- **`encode`/`classify` exhaustiveness compile-enforced (that plan §12).**
  `ErrorResponse.encode` dispatches through `encodeAppError` and
  `GlobalError.fromThrowable` through `fromAppError`, both matching on the
  sealed `AppError`, so a missing sub-trait is a compile error rather than a
  silent fall-through. The guarantee still holds and both mechanisms have since
  been replaced: `docs/archive/plans/DONE-PLAN-ERROR-WIRE-BOUNDARY.md` deletes `ErrorResponse` for a
  one-way projection onto `WireError`, and `GlobalError.from` replaces
  `fromThrowable`. The match is now on 31 leaf types rather than four
  sub-traits, so the enforcement is stronger than this outcome recorded.
- **vql-engine pin `0.16.0` → `0.17.0` (that plan §14).** `build.sbt`
  `vqlEngineVersion` is `0.17.0`. 0.17.0 reshapes `BindErrorDetail` into an
  eleven-case `enum` with **no `Other`** — superseding the two-case
  `UnparseableConstant(name, sortName, sourceText, rendered)` + `Other(rendered)`
  shape recorded in the "Engine facts" note above. `UnparseableConstant` keeps
  its four fields and `BindError.messages` is still `details.map(_.rendered)`,
  so the reshape required **no change** to the §8.11 bind-error classifier: it
  still matches `UnparseableConstant` and folds every other detail through
  `case _ => false`. Only `FolQueryFailureFromQueryErrorSpec` fixture
  constructors that had built `BindErrorDetail.Other` moved to real variants
  (`ArityMismatch`, `UnknownPredicate`, `UnknownFunction`); no assertion
  changed. 0.17.0 is `publishLocal`-only, so the four sbt tiers resolve and
  pass against it, but the Docker/GraalVM image and BATS builds cannot resolve
  it until it reaches Maven Central — a vql-engine coordination dependency, not
  a register code gap.

### 8.12 Retire node-`=`; add `eq` / `named` / `has_id` with specialized node-reference sorts — implementation-grade (2026-08-25)

**Summary.** Three changes to the `RiskTreeKnowledgeBase` catalog, all
register-only (zero vql-engine change): (1) retire the infix `=` predicate and
replace it with the prefix `eq: (Node, Node)` — same relation (node identity
between two variables), renamed to obey the "every predicate is a written-out
prefix symbol" discipline; (2) add two explicit node-reference predicates,
`named(x, "IT Risk")` and `has_id(x, "01BX…")`, each backed by its own value
sort with a dedicated literal validator, so a node can be pinned by name or by
id unambiguously in both the screening and targeting sublanguages; (3) narrow
the `Node`-sort literal validator to **name-only** — a quoted literal in a
structural-predicate node slot (`child_of(x, "IT Risk")`) resolves as a node
name; an id in such a slot no longer binds and must be written `has_id`.

Because `named`'s literal lives in its own `NodeNameLiteral` value sort, the
§8.11 bind-error classifier is extended (Option B, ruled 2026-08-25) so a
nonexistent node named through `named` still reports as HTTP 400
`UNKNOWN_REFERENCE`, not `BIND_FAILED` — the same category `child_of(x,
"Nonexistent")` already returns for the identical user mistake.

This supersedes §8.9's two catalog decisions (registering `=`, and the
id-or-name "guessing" node validator) and the §8.10 slice-1 row's `=` / literal
mention; both are amended here. The engine-side rationale (a literal carries no
sort of its own; its sort is decided by the argument slot at bind time; the
engine deliberately withholds a `String` `LiteralParser`, so a String-backed
sort is an explicit per-sort consumer choice — engine T-012) was settled in the
2026-08-23/25 design discussion. No new engine capability is required: `named` /
`has_id` are ordinary registered predicates whose second argument is a
consumer-declared value sort.

**Why three identical dispatcher bodies are correct.** `eq`, `named`, and
`has_id` all reduce at eval time to `NodeId` equality, because by the time an
argument reaches the dispatcher the bind-time literal validator has already
resolved the quoted string to a `NodeId` carrier. The three predicates differ
**only** at bind time, in which validator accepts the literal and how: `eq` and
`named` accept a known node name (`nameToId.get`), `has_id` accepts a
well-formed id (`NodeId.fromString`). An unresolvable literal fails the bind
(`UnparseableConstant` → HTTP 400), never a silent empty result. This is the
"specialized per-slot validator" design: the predicate's meaning lives in the
argument sort and its validator, not in a runtime branch.

**Consequence recorded (not a defect).** Under the name-only `Node` validator,
`named`'s value sort validator (`nameToId.get`) is identical to the `Node`
sort's own literal validator, so `named(x, "IT Risk")` and `eq(x, "IT Risk")`
are equivalent in the screening language. Both are kept deliberately: `named` /
`has_id` are the canonical, explicit node-pinning predicates the targeting
sublanguage and the UI node-picker emit; `eq` is node-to-node identity between
two variables (its sole non-redundant use — e.g. "two distinct leaves under a
portfolio": `leaf_descendant_of(a,p) /\ leaf_descendant_of(b,p) /\ not eq(a,b)`).

> **Amended by §7.6.12 decision 15 (2026-11-13):** once a node can be written as
> a function term, the node-pinning predicates and the bare quoted name in `eq`
> are removed, and `eq` over a variable and a function term replaces them. Until
> the engine release that brings the function form is adopted, this section
> describes the code.

#### Exact signatures

**Companion object — two new value-sort declarations** (beside `NodeSort`):

```scala
object RiskTreeKnowledgeBase:

  val NodeSort: TypeId = TypeId("Node")

  /** Value sort for a node reference written as a quoted node NAME literal
    * (`named(x, "IT Risk")`). Carrier: NodeId — the name is resolved to the
    * node's id at bind time by the literal validator (`nameToId.get`). A
    * ValueType (ADR-014): it flows through an argument slot and is never
    * quantified over. */
  val NodeNameLiteralSort: TypeId = TypeId("NodeNameLiteral")

  /** Value sort for a node reference written as a quoted node ID literal
    * (`has_id(x, "01BX…")`). Carrier: NodeId — the id string is parsed by
    * `NodeId.fromString` at bind time. */
  val NodeIdLiteralSort: TypeId = TypeId("NodeIdLiteral")

  given Extract[NodeId] with            // unchanged — carrier is NodeId for all three sorts
    def apply(v: Value): Either[String, NodeId] = v.raw match
      case id: NodeId => Right(id)
      case other      =>
        Left(s"Extract[NodeId]: expected NodeId carrier for sort '${v.sort.value}', got $other")
```

**Class members — sort declarations** (`boolSort` removed — OD-A, ruled remove):

```scala
  val nodeSort: TypeId            = RiskTreeKnowledgeBase.NodeSort
  val lossSort: TypeId            = TypeId("Loss")
  val probabilitySort: TypeId     = TypeId("Probability")
  val nodeNameLiteralSort: TypeId = RiskTreeKnowledgeBase.NodeNameLiteralSort
  val nodeIdLiteralSort: TypeId   = RiskTreeKnowledgeBase.NodeIdLiteralSort
```

`nameToId` is unchanged (reserved-filtered name → `NodeId`).

**Catalog** — `=` gone; `eq` / `named` / `has_id` added; `Node` validator
name-only; two value sorts with their validators:

```scala
  val catalog: TypeCatalog = TypeCatalog.unsafe(
    types = Set(
      TypeDecl.DomainType(nodeSort),
      TypeDecl.ValueType(lossSort),
      TypeDecl.ValueType(probabilitySort),
      TypeDecl.ValueType(nodeNameLiteralSort),
      TypeDecl.ValueType(nodeIdLiteralSort)
    ),
    constants = Map.empty,
    functions = Map(
      SymbolName("p95") -> FunctionSig(List(nodeSort), lossSort),
      SymbolName("p99") -> FunctionSig(List(nodeSort), lossSort),
      SymbolName("lec") -> FunctionSig(List(nodeSort, lossSort), probabilitySort)
    ),
    predicates = Map(
      SymbolName("leaf")               -> PredicateSig(List(nodeSort)),
      SymbolName("portfolio")          -> PredicateSig(List(nodeSort)),
      SymbolName("child_of")           -> PredicateSig(List(nodeSort, nodeSort)),
      SymbolName("descendant_of")      -> PredicateSig(List(nodeSort, nodeSort)),
      SymbolName("leaf_descendant_of") -> PredicateSig(List(nodeSort, nodeSort)),
      SymbolName("gt_loss")            -> PredicateSig(List(lossSort, lossSort)),
      SymbolName("gt_prob")            -> PredicateSig(List(probabilitySort, probabilitySort)),
      SymbolName("eq")                 -> PredicateSig(List(nodeSort, nodeSort)),
      SymbolName("named")              -> PredicateSig(List(nodeSort, nodeNameLiteralSort)),
      SymbolName("has_id")             -> PredicateSig(List(nodeSort, nodeIdLiteralSort))
    ),
    literalValidators = Map(
      nodeSort            -> ((s: String) => nameToId.get(s)),                 // name-only (Option B)
      nodeNameLiteralSort -> ((s: String) => nameToId.get(s)),                // named's 2nd arg
      nodeIdLiteralSort   -> ((s: String) => NodeId.fromString(s).toOption),   // has_id's 2nd arg
      lossSort          -> ((s: String) => s.toLongOption.filter(_ >= 0L)),
      probabilitySort   -> ((s: String) => s.toDoubleOption.filter(d => d >= 0.0 && d <= 1.0))
    )
  )
```

**Dispatcher** — the single `=` lambda is replaced by one shared node-identity
lambda mapped under all three symbols (no duplication):

```scala
    // shared: all three reduce to NodeId identity; differentiation is bind-time
    val nodeIdentity: List[Value] => Either[String, Boolean] = args =>
      for a <- args(0).extract[NodeId]; b <- args(1).extract[NodeId] yield a == b
    // …
    predicates = Map(
      // leaf, portfolio, child_of, descendant_of, leaf_descendant_of, gt_loss, gt_prob — unchanged
      SymbolName("eq")     -> nodeIdentity,
      SymbolName("named")  -> nodeIdentity,
      SymbolName("has_id") -> nodeIdentity
    )
```

**Bind-time behaviour table** (the observable contract):

| Query fragment | Binds to | Result |
|---|---|---|
| `eq(a, b)` (two vars) | node identity | true iff same node |
| `named(x, "IT Risk")` | `nameToId.get("IT Risk")` | pins that node |
| `named(x, "01BX…ulid")` | `nameToId.get(ulid)` = None | 400 `UnparseableConstant` (unless a node is literally so named) |
| `has_id(x, "01BX…ulid")` | `NodeId.fromString` | pins that node |
| `has_id(x, "IT Risk")` | `NodeId.fromString("IT Risk")` = None | 400 `UnparseableConstant` |
| `child_of(x, "IT Risk")` | `Node` validator = name | pins by name (unchanged from today) |
| `child_of(x, "01BX…ulid")` | `Node` validator (name-only) = None | 400 (was: bound by id under §8.9) — use `has_id` + `eq`/structural bind |

The 400 category differs by sort: a failed `Node` or `NodeNameLiteral` literal
is a nonexistent node → `UNKNOWN_REFERENCE`; a failed `NodeIdLiteral` literal is
malformed id syntax → `BIND_FAILED` (next subsection).

#### Error classification — extend the §8.11 `named`-unresolved mapping (Option B, ruled 2026-08-25)

Introducing `named` over its own `NodeNameLiteral` value sort changes what
`FolQueryFailure.fromQueryError` ([AppError.scala](../../modules/common/src/main/scala/com/risquanter/register/domain/errors/AppError.scala))
sees for a nonexistent node named through `named`. §8.11 classifies a bind
failure as HTTP 400 `UNKNOWN_REFERENCE` (rather than `BIND_FAILED`) only when
**every** failed literal carries sort `"Node"`. A failed `named(x,
"Nonexistent")` now carries sort `"NodeNameLiteral"`, so without this amendment
it would fall through to `BIND_FAILED` — a different, misleading category for
the same user mistake ("that node does not exist") that `child_of(x,
"Nonexistent")` already reports as `UNKNOWN_REFERENCE`.

Fix: the node-reference discriminator becomes a **set** of both name-resolving
sorts. `NodeIdLiteral` is deliberately excluded — a failed id literal is
malformed id syntax (a genuine parse/bind error, `"cannot parse '…' as
NodeIdLiteral"`), and a well-formed-but-absent id parses and simply evaluates
false, so `has_id` has no unresolved-reference failure mode.

```scala
// modules/common/.../domain/errors/AppError.scala — object FolQueryFailure
// (amends the §8.11 single-name discriminator)

val NodeSortName: String = "Node"

/** The name-literal value sort (`named(x, "…")`). A failed name literal here is
  * the same user error as a failed Node-slot name — a nonexistent node — so it
  * classifies as UNKNOWN_REFERENCE too. NodeIdLiteral is excluded: a failed id
  * literal is malformed syntax, and a well-formed-but-absent id evaluates false. */
val NodeNameLiteralSortName: String = "NodeNameLiteral"

/** Sorts whose failed literal means "no such node" → UNKNOWN_REFERENCE. */
val NodeReferenceSortNames: Set[String] = Set(NodeSortName, NodeNameLiteralSortName)

case e: QE.BindError =>
  val allNodeUnresolved =
    e.details.nonEmpty && e.details.forall {
      case BindErrorDetail.UnparseableConstant(_, sortName, _, _) =>
        NodeReferenceSortNames.contains(sortName)
      case _ => false
    }
  if allNodeUnresolved then FolUnknownReference(e.messages)
  else                      FolBindFailure(e.messages)
```

Drift guard (`RiskTreeKnowledgeBaseSpec`) — bind both discriminator strings to
their catalog sorts, extending §8.11's single-sort guard:

```scala
test("node-reference sort discriminators match the classifier's names") {
  assertTrue(
    RiskTreeKnowledgeBase.NodeSort.value            == FolQueryFailure.NodeSortName,
    RiskTreeKnowledgeBase.NodeNameLiteralSort.value == FolQueryFailure.NodeNameLiteralSortName
  )
}
```

Classifier test (`FolQueryFailureFromQueryErrorSpec`) — add one case to the
§8.11 `bindSuite`:

```scala
//  (d) homogeneous NodeNameLiteral UnparseableConstant → FolUnknownReference
//      (named(x, <nonexistent>) is a nonexistent-node error, like child_of)
```

#### `MitigationTarget` emission amendment (§8.4-1, authorized 2026-08-25)

§8.4-1 (RULED C) is unchanged in substance — single-variant `MitigationTarget`,
`overrideAnchor: NodeId`, server-side resolution-equals-`{overrideAnchor}`. Only
the concrete predicate the UI node-picker emits changes, from the retired `=`
form to `has_id`:

- Default authoring emission: `x = "<nodeId>"` → **`has_id(x, "<nodeId>")`**.
- The §8.4-1 item-1 worked example's hand-written name predicate
  `x = "primary-db"` → **`named(x, "primary-db")`** (illustrates name-based
  drift; unchanged meaning).

Both edits are made to §8.4-1 in this document as part of this section (the user
authorized the emission wording 2026-08-25). The injection-safety argument is
unchanged: `NodeId`'s refinement (`^[0-9A-HJKMNP-TV-Z]{26}$`) admits no quotes,
spaces, or operator characters, and the controlling check remains server-side
(`has_id`'s `NodeId.fromString` validator rejects any non-conforming token at
bind).

#### Test changes (`RiskTreeKnowledgeBaseSpec`)

```scala
// catalog structure suite
//   "catalog declares four sorts" → "five sorts"; add typeIds.size == 5
//   predicateSymbols.size == 8 → == 10

// "= (node identity)" suite → "eq (node identity)"; SymbolName("=") → SymbolName("eq") (both cases)

// C1 validator suite — Node validator is now name-only; add the two new validators:
val nodeV = kb.catalog.literalValidators(nodeSort)
val nameV = kb.catalog.literalValidators(nodeNameLiteralSort)
val idV   = kb.catalog.literalValidators(nodeIdLiteralSort)
assertTrue(
  nodeV("Cyber")        == Some(cyberId),   // name → id (unchanged)
  nodeV(cyberId.value)  == None,            // WAS Some(cyberId): id no longer binds in a Node slot
  nameV("Cyber")        == Some(cyberId),   // named: name → id
  nameV(cyberId.value)  == None,            // named rejects an id
  idV(cyberId.value)    == Some(cyberId),   // has_id: id → id
  idV("Cyber")          == None             // has_id rejects a name
)

// C4 drift-guard baseline gains "eq", "named", "has_id"; the `==` assertion holds
//   once FolSymbols.reservedNames is synced (below).

// New query-level cases (via QueryBinder + evaluate over the 4-node fixture):
//   named(x, "IT Risk")  binds and its satisfying set is that node
//   has_id(x, "<cyberId>") binds and pins Cyber
//   has_id(x, "IT Risk") → BindError/UnparseableConstant (sort "NodeIdLiteral")
//   named(x, "<cyberId>") → BindError/UnparseableConstant (sort "NodeNameLiteral")
```

`BinderIntegrationSpec` B1/B2/B4 use `leaf_descendant_of(x, "IT Risk")` /
`"Nonexistent"` — name literals in a structural node slot, resolved by the
retained name branch — so they stay green **unmodified** and are not touched.

#### `FolSymbols.reservedNames` sync

Drop `"="`; add `"eq"`, `"named"`, `"has_id"`. The set stays equal to the
catalog's function ∪ predicate symbol union, so the C4 drift-guard passes:

```scala
  val reservedNames: Set[String] = Set(
    // predicates
    "leaf", "portfolio", "child_of", "descendant_of", "leaf_descendant_of",
    "gt_loss", "gt_prob", "eq", "named", "has_id",
    // functions
    "p95", "p99", "lec"
  )
```

A node literally named `eq` / `named` / `has_id` is excluded from `nameToId`
and rejected by the DTO gate `requireNoReservedNames`, exactly as for any
symbol name — no real node carries these names.

#### File inventory (delta)

All files this section edits are **already in `## File inventory`** — no
inventory change:

- `modules/server/src/main/scala/com/risquanter/register/foladapter/RiskTreeKnowledgeBase.scala` (M1R list)
- `modules/common/src/main/scala/com/risquanter/register/common/FolSymbols.scala` (M1R list)
- `modules/common/src/main/scala/com/risquanter/register/domain/errors/AppError.scala` (§8.11 list — Option B classifier extension)
- `modules/server/src/test/scala/com/risquanter/register/domain/errors/FolQueryFailureFromQueryErrorSpec.scala` (§8.11 list — classifier case)
- `modules/server/src/test/scala/com/risquanter/register/foladapter/RiskTreeKnowledgeBaseSpec.scala` (M1R list)
- `build.sbt` (version PATCH)

Not touched: `QueryResponseBuilder.scala` (projects by `NodeSort` filter +
`extract[NodeId]`, unaffected), `QueryServiceLive.scala`, `BinderIntegrationSpec.scala`,
`ErrorResponse.scala` (the `UNKNOWN_REFERENCE` wire arm from §8.11 already
carries the widened message list — no shape change).

#### ADR alignment

- **ADR-014** (DomainType vs ValueType): `NodeNameLiteral` / `NodeIdLiteral` are
  `ValueType`s — scalar, flow through argument slots, never quantified over.
  Compliant.
- **ADR-015 §2** (consumer carrier): unchanged single `given Extract[NodeId]`;
  all three node-reference sorts carry `NodeId`. No engine change. Compliant.
- **ADR-018** (nominal id wrapper): the carrier is the nominal `NodeId`
  throughout; the only raw `String` is each validator's parse input (the
  sanctioned boundary). Compliant.
- **ADR-001 / ADR-010** (validate at boundary, typed errors): improved —
  node-by-name and node-by-id are now two disjoint, whitelist-constrained
  validators; an unresolvable literal is a typed bind error, not a silent
  empty set.
- **ADR-028 §4** (query validation before evaluation): the `named`-unresolved
  classification stays inside the single `fromQueryError` mapper (no
  `QueryBinder.bind` bypass); the discriminator widens from one sort name to a
  set. **Trigger #5** (behaviour change): the HTTP category for a failed
  `named` literal changes from `BIND_FAILED` to `UNKNOWN_REFERENCE` — specified
  verbatim in the classifier subsection above; approval of this section is its
  echo. **Trigger #8** (test assertions): the added classifier case and the
  extended drift guard are additive; the existing §8.11 cases are unchanged.
- **ADR-029** (input-injection defence): improved. Two ADR-029 edits land
  **with this slice's implementation** (doc sweep, below), because §8.12 is the
  first change to rewrite exactly the mechanism ADR-029 §3 describes:
  - §3 row "FOL `VagueQueryParser.parse`" currently reads "node names enter
    via `catalog.constants` lookup (`Map.get`)". This has been **stale since
    §8.9** (`constants = Map.empty`); correct it to: "node references resolve
    at bind time through per-sort literal validators — `nameToId.get` for a
    name (`Node` / `NodeNameLiteral` sorts), `NodeId.fromString` for an id
    (`NodeIdLiteral`) — whitelist-constrained, never interpolated."
  - §5 injection-inventory row for the KB dispatcher stays correct
    (`Map.get` / `Set.contains`; no interpolation).
- **ADR-028 / ADR-028-appendix** (query-pane predicate vocabulary): the
  relational-predicate tables list `leaf` / `child_of` / `descendant_of` /
  `leaf_descendant_of` but not the node-reference predicates (they also never
  listed `=`). Add `eq(x, y)`, `named(x, "name")`, `has_id(x, "id")` rows with
  the doc sweep when this slice lands (behaviour-descriptive tables kept
  current). No decision content in ADR-028 changes.
- **ADR-028 (main)**: the `code-quality-review` / query-pane autocomplete
  vocabulary, if it enumerates predicate names, gains `eq` / `named` /
  `has_id` and drops `=` in the same sweep.

No ADR decision is reversed; the edits are descriptive-currency only and land in
the same commit as the code.

#### Open decisions

Both resolved (user, 2026-08-25):

- **OD-A — remove the vestigial `Bool` sort. RULED: remove.** `boolSort =
  TypeId("Bool")` was declared as a `ValueType` but referenced by no signature
  and had no validator (predicates return `Boolean` natively through the
  `MapDispatcher`, `List[Value] => Either[String, Boolean]`); verified no
  consumer anywhere in `modules/` (only its own two lines). The exact signatures
  above omit it.
- **OD-B — TypeId names for the two value sorts. RULED: `NodeNameLiteral` /
  `NodeIdLiteral`.** Both are `…Literal`-suffixed value sorts, symmetric. The
  sort string is not part of query input — the sort is inferred from the
  argument slot, so a user writes `named(x, "…")` / `has_id(x, "…")`, never a
  sort name — but it does surface in a failed-literal bind message (`"cannot
  parse '…' as NodeIdLiteral"`) and is the string the classifier branches on
  (classifier subsection above), so both names are chosen to read correctly in
  that message and to avoid colliding with the Scala carrier type `NodeId`.

No other open decisions: the substance (`eq` rename, `named` / `has_id`,
Option B name-only `Node` validator, `has_id` emission, and the classifier
extension for `named`-unresolved) is ruled (user, 2026-08-23/25).

#### Verification plan

```bash
sbt server/compile
sbt server/test                 # RiskTreeKnowledgeBaseSpec (catalog, eq, C1/C4, new named/has_id cases)
sbt 'commonJVM/test; server/test'
sbt app/test                    # unaffected — must stay green
sbt serverIt/test               # unaffected — must stay green
run_bats tests/bats/suite-c-in-memory.bats   # fast gate after code change
```

Then: PATCH bump `0.10.20` → `0.10.21`, mirror `APP_VERSION` into `.env` and
`.env.irmin`; doc sweep — the KB class scaladoc (sort table: drop `Bool`, add
`NodeNameLiteral` / `NodeIdLiteral` carrying `NodeId`; predicate table: `=` row
→ `eq`, add `named` / `has_id` rows), the `AppError.scala` classifier
doc-comments (`NodeNameLiteralSortName` / `NodeReferenceSortNames`), the two
ADR-029 §3 edits above, and the ADR-028 predicate-vocabulary rows.

### 8.13 M2 slice 2 — `MitigationScopeResolver` + `ScopeOutcome` — implementation-grade (2026-08-28)

Second buildable slice of M2. Turns each mitigation's stored targeting predicate
into the set of node ids it scopes, against a specific tree version, with
per-mitigation failure isolation and per-tree-version memoization. Server-only
(the engine is a `server` dependency, ADR-028 §1); **no `common` DTO or wire
change** — the resolver's output projects to the `Map[MitigationId, Set[NodeId]]`
the already-landed `MitigationApplication.scoped` / `effectiveTree` take (§8.6).
Every decision is ruled: §8.8 M2-D1 (service resolves scope), M2-D2 (`ScopeOutcome`
coproduct, `toEither` + wrapper projections only); §8.1 (stage-domain restriction,
per-workspace memoization on the byte-level revision, F3 per-mitigation isolation);
and 2026-08-28 (`NonEmptyChunk` failure collection, granular `ScopeResolutionFailure`).
This section writes the exact signatures so they are G1-covered.

**Engine surface used (vql-engine 0.16.0, verified in the sources jar).** The
resolver calls the binder and the satisfying-set evaluator directly, not the
screening `VagueSemantics` path, so it receives the full typed error list:

```scala
QueryBinder.bindSatisfyingFormula(
  formula: Formula[FOL], variable: String, catalog: TypeCatalog
): Either[List[TypeCheckError], (BoundFormula, BoundVar)]

TypedSemantics.satisfyingSet(
  formula: BoundFormula, variable: BoundVar, model: RuntimeModel
): Either[QueryError, Set[Value]]
```

`List[TypeCheckError]` (11 typed variants, each carrying the real `TypeId` of the
offending sort) is the fidelity that makes the granular failure classification
below possible without routing through the lossy `BindErrorDetail` the HTTP
classifier flattens to.

#### Contract — `MitigationScopeResolver.scala`

```scala
package com.risquanter.register.services.cache

import zio.{UIO, NonEmptyChunk}
import com.risquanter.register.domain.data.RiskTree
import com.risquanter.register.domain.data.iron.{NodeId, TreeId, BranchRef, CommitHash, MitigationId}

/** Names the tree version whose scopes are resolved. The owning workspace is NOT
  * a field: one resolver instance exists per workspace (`MitigationScopeResolverRegistry`, the
  * DD-17 `ContentCacheRegistry` precedent), so the workspace IS the instance and the memo
  * key inside it is exactly (treeId, branch, revision). `revision` is the
  * byte-level Irmin commit hash, never the DD-16 domain hash — predicates
  * reference node names, which the domain hash omits, so a rename changes
  * resolution but not the domain hash (§8.1 cache-identity ruling). */
final case class ScopeResolutionContext(treeId: TreeId, branch: BranchRef, revision: CommitHash)

/** Why one mitigation's predicate did not resolve against this tree version.
  * Granularity preserved (ruled 2026-08-28): the user-actionable distinctions —
  * a renamed/deleted node, a malformed id, a type error — stay separate; the
  * structural and internal faults a create-validated predicate should never
  * reach are collapsed, because they carry no end-user action. */
enum ScopeResolutionFailure:
  case UnknownNode(reference: String)      // a `named`/`Node`-slot node name no longer resolves
  case MalformedNodeId(reference: String)  // a `has_id` literal is not a well-formed node id
  case TypeError(detail: String)           // a symbol used at an incompatible / conflicting sort
  case MalformedPredicate(detail: String)  // structural mismatch vs the current catalog vocabulary
  case InternalError(detail: String)       // re-parse or eval fault a bound predicate should never reach

/** Per-mitigation resolution outcome (M2-D2: a coproduct with `toEither` and
  * wrapper projections only — no `map`/`flatMap`; it is a result, not a pipeline).
  * `Failed` still contributes an empty applied scope (§8.1 F3: a stale predicate
  * is a no-op for that mitigation, never a whole-request failure), so
  * `scopeOrEmpty` is what the application algebra consumes and `failures` is the
  * per-mitigation drift signal. */
enum ScopeOutcome:
  case Resolved(scope: Set[NodeId])
  case Failed(errors: NonEmptyChunk[ScopeResolutionFailure])   // field `errors`; the `failures` projection below is the Option view

  def toEither: Either[NonEmptyChunk[ScopeResolutionFailure], Set[NodeId]] = this match
    case Resolved(scope) => Right(scope)
    case Failed(errs)    => Left(errs)

  def scopeOrEmpty: Set[NodeId] = this match
    case Resolved(scope) => scope
    case Failed(_)       => Set.empty

  def failures: Option[NonEmptyChunk[ScopeResolutionFailure]] = this match
    case Resolved(_)  => None
    case Failed(errs) => Some(errs)

/** The per-mitigation outcome map for one tree version. Total over
  * `tree.mitigations`: every mitigation has an entry (its `MitigationTarget` is
  * always a `Predicate`, §8.4-1 = C). */
final case class ResolvedScopes(outcomes: Map[MitigationId, ScopeOutcome]):
  /** Success projection consumed by `MitigationApplication.scoped` /
    * `effectiveTree` (§8.6): each mitigation's applied scope, empty for a failed
    * one. This is the `Map[MitigationId, Set[NodeId]]` the resolver edge (slice 3)
    * passes into the pure algebra. */
  def appliedScopes: Map[MitigationId, Set[NodeId]] =
    outcomes.view.mapValues(_.scopeOrEmpty).toMap
  def failures: Map[MitigationId, NonEmptyChunk[ScopeResolutionFailure]] =
    outcomes.collect { case (id, ScopeOutcome.Failed(errs)) => id -> errs }

trait MitigationScopeResolver:
  /** Resolve every mitigation's predicate to its applied node-id scope against
    * `tree`, memoized per tree version. `tree` must be the tree at
    * `context.revision`; the context names which version for cache identity.
    * No error channel (`UIO`): every per-mitigation failure is isolated into the
    * outcome map (F3), and the results-free KB build plus the in-memory memo
    * cannot fault — see the signature-review note on the error channel. */
  def resolve(context: ScopeResolutionContext, tree: RiskTree): UIO[ResolvedScopes]
```

#### Implementation — `MitigationScopeResolverLive.scala`

```scala
package com.risquanter.register.services.cache

import zio.*
import com.risquanter.register.domain.data.{RiskTree, Mitigation, MitigationTarget, MitigationSpec, TargetingPredicate}
import com.risquanter.register.domain.data.iron.{NodeId, TreeId, BranchRef, CommitHash}
import com.risquanter.register.domain.errors.FolQueryFailure   // NodeReferenceSortNames (single source of truth, §8.12)
import com.risquanter.register.foladapter.RiskTreeKnowledgeBase
import com.risquanter.register.foladapter.RiskTreeKnowledgeBase.given   // Extract[NodeId]
import vql.typed.{QueryBinder, TypedSemantics, TypeCheckError, Value}
import vql.error.QueryError
import parser.FOLParser
import logic.{Formula, FOL, FOLUtil}

/** Memoizes the resolved scopes of one tree version. One entry per
  * (treeId, branch) holds at most two revisions and their scopes, evicting the
  * least recently used, so revisions never accumulate and a pinned historic read
  * cannot displace the head. The memo read and write are not atomic
  * (last-writer-wins) — see "Memo write policy". In-memory `Ref` → `UIO`. One
  * instance per workspace (`MitigationScopeResolverRegistry`).
  *
  * The bound is structural rather than a policy. An eviction strategy could have
  * served here, and one already exists for `ContentCache`; reusing it would mean
  * extracting a generic bounded cache, a refactoring whose cost outweighed the
  * return at two entries per slot. Open to reconsideration if a caller ever
  * alternates across more than two revisions. */
final case class MitigationScopeResolverLive(
  memo: Ref[Map[(TreeId, BranchRef), (CommitHash, ResolvedScopes)]]
) extends MitigationScopeResolver:

  override def resolve(context: ScopeResolutionContext, tree: RiskTree): UIO[ResolvedScopes] =
    val slot = (context.treeId, context.branch)
    memo.get.map(_.get(slot)).flatMap {
      case Some((rev, cached)) if rev == context.revision => ZIO.succeed(cached)
      case _ =>
        val resolved = computeAll(tree)
        memo.update(_ + (slot -> (context.revision, resolved))).as(resolved)
    }

  /** Results-free KB (§8.1): the targeting sublanguage admits no simulation
    * symbol, so an empty result map is correct and makes the resolved scopes a
    * pure function of the tree version. */
  private def computeAll(tree: RiskTree): ResolvedScopes =
    val kb = RiskTreeKnowledgeBase(tree, Map.empty)
    ResolvedScopes(tree.mitigations.map(m => m.id -> resolveOne(m, tree, kb)).toMap)

  private def resolveOne(m: Mitigation, tree: RiskTree, kb: RiskTreeKnowledgeBase): ScopeOutcome =
    val predicate = m.target match { case MitigationTarget.Predicate(p) => p }
    val domain: Set[NodeId] = m.spec match          // §8.1 stage-domain restriction
      case _: MitigationSpec.LeafStage   => tree.index.leafIds
      case _: MitigationSpec.ResultStage => tree.index.nodes.keySet
    satisfyingIds(predicate, kb) match
      case Right(ids)     => ScopeOutcome.Resolved(ids intersect domain)
      case Left(failures) => ScopeOutcome.Failed(failures)

  /** Re-parse (source is the only stored form) → bind against this tree version's
    * catalog → evaluate to the exact satisfying set → lift each `Value` to its
    * `NodeId`. Bind is the tree-version-relative check that fails when a quoted
    * node was renamed/deleted (F3); parse and extract cannot fail for a
    * create-validated predicate over the node sort, so their failure arms are
    * `InternalError`. */
  private def satisfyingIds(
    predicate: TargetingPredicate, kb: RiskTreeKnowledgeBase
  ): Either[NonEmptyChunk[ScopeResolutionFailure], Set[NodeId]] =
    FOLParser.parse(predicate.source) match
      case Left(pe) =>
        Left(NonEmptyChunk(ScopeResolutionFailure.InternalError(s"re-parse failed: ${pe.message}")))
      case Right(formula) =>
        FOLUtil.fvFOL(formula).distinct match
          case variable :: Nil =>
            QueryBinder.bindSatisfyingFormula(formula, variable, kb.catalog) match
              case Left(errs) =>
                Left(
                  NonEmptyChunk
                    .fromIterableOption(errs.map(fromTypeCheckError))
                    .getOrElse(NonEmptyChunk(ScopeResolutionFailure.InternalError("empty bind-error list")))
                )
              case Right((bound, boundVar)) =>
                TypedSemantics.satisfyingSet(bound, boundVar, kb.model) match
                  case Left(qe)      => Left(NonEmptyChunk(fromQueryError(qe)))
                  case Right(values) => Right(values.flatMap(_.extract[NodeId].toOption))
          case _ =>
            // create guarantees exactly one free variable — unreachable
            Left(NonEmptyChunk(ScopeResolutionFailure.InternalError(
              "targeting predicate free-variable invariant violated")))

  /** Engine bind error → register failure. The three user-actionable variants
    * stay distinct; every structural fault a create-validated predicate cannot
    * legitimately reach collapses to `MalformedPredicate`. */
  private def fromTypeCheckError(e: TypeCheckError): ScopeResolutionFailure = e match
    case TypeCheckError.UnparseableConstant(name, sort, _) =>
      sort.value match
        case s if s == RiskTreeKnowledgeBase.NodeIdLiteralSort.value  => ScopeResolutionFailure.MalformedNodeId(name)
        case s if FolQueryFailure.NodeReferenceSortNames.contains(s)  => ScopeResolutionFailure.UnknownNode(name)
        case s                                                        => ScopeResolutionFailure.MalformedPredicate(s"unparseable literal '$name' for sort '$s'")
    case TypeCheckError.TypeMismatch(expected, actual, ctx)           => ScopeResolutionFailure.TypeError(s"$ctx: expected ${expected.value}, got ${actual.value}")
    case TypeCheckError.ConflictingTypes(name, l, r)                  => ScopeResolutionFailure.TypeError(s"variable '$name' used at ${l.value} and ${r.value}")
    case TypeCheckError.UnknownPredicate(name)                        => ScopeResolutionFailure.MalformedPredicate(s"unknown predicate '$name'")
    case TypeCheckError.UnknownFunction(name)                         => ScopeResolutionFailure.MalformedPredicate(s"unknown function '$name'")
    case TypeCheckError.ArityMismatch(sym, exp, act)                  => ScopeResolutionFailure.MalformedPredicate(s"arity mismatch for '$sym': expected $exp, got $act")
    case TypeCheckError.UnknownConstantOrLiteral(name)                => ScopeResolutionFailure.MalformedPredicate(s"unknown constant or literal '$name'")
    case TypeCheckError.UnconstrainedVar(name)                        => ScopeResolutionFailure.MalformedPredicate(s"unconstrained variable '$name'")
    case TypeCheckError.UnexpectedFreeVar(name)                       => ScopeResolutionFailure.MalformedPredicate(s"unexpected free variable '$name'")
    case TypeCheckError.TypeNotQuantifiable(name)                     => ScopeResolutionFailure.MalformedPredicate(s"non-quantifiable target sort '$name'")
    case TypeCheckError.UnboundAnswerVar(name)                        => ScopeResolutionFailure.MalformedPredicate(s"unbound answer variable '$name'")

  /** Evaluation-phase `QueryError` is an internal wiring fault for a bound
    * targeting predicate (no domain gap, no unbound var possible once bound), so
    * it is `InternalError`, not a user-facing drift reason. */
  private def fromQueryError(e: QueryError): ScopeResolutionFailure =
    ScopeResolutionFailure.InternalError(e.formatted)
```

Full `TypeCheckError` → `ScopeResolutionFailure` mapping (the observable contract
for the granularity ruling):

| Engine `TypeCheckError` | → `ScopeResolutionFailure` | User meaning |
|---|---|---|
| `UnparseableConstant`, sort `Node` / `NodeNameLiteral` | `UnknownNode(name)` | the node this predicate names was renamed or deleted |
| `UnparseableConstant`, sort `NodeIdLiteral` | `MalformedNodeId(name)` | a `has_id("…")` literal is not a valid id |
| `UnparseableConstant`, other sort | `MalformedPredicate` | a non-node literal (e.g. loss/probability) is malformed |
| `TypeMismatch`, `ConflictingTypes` | `TypeError(detail)` | a symbol used at the wrong / two conflicting sorts |
| `UnknownPredicate`, `UnknownFunction`, `ArityMismatch`, `UnknownConstantOrLiteral`, `UnconstrainedVar`, `UnexpectedFreeVar`, `TypeNotQuantifiable`, `UnboundAnswerVar` | `MalformedPredicate(detail)` | structural — the predicate does not fit the current catalog (only reachable if the catalog vocabulary changed under a stored predicate) |
| any evaluation-phase `QueryError` | `InternalError(detail)` | a wiring fault; should not occur for a bound predicate |

#### Per-workspace registry — `MitigationScopeResolverRegistry.scala` (mirrors `ContentCacheRegistry`)

```scala
package com.risquanter.register.services.cache

import zio.*
import com.risquanter.register.domain.data.iron.{WorkspaceId, TreeId, BranchRef, CommitHash}

/** Per-workspace `MitigationScopeResolver` resolution (§8.1 cache-identity, the
  * DD-17 `ContentCacheRegistry` precedent). One resolver instance per workspace makes
  * cross-workspace scope contamination structurally impossible; the memo key
  * inside each instance is (treeId, branch, revision). */
trait MitigationScopeResolverRegistry:
  def forWorkspace(workspaceId: WorkspaceId): UIO[MitigationScopeResolver]

object MitigationScopeResolverRegistry:
  val layer: ZLayer[Any, Nothing, MitigationScopeResolverRegistry] =
    ZLayer.fromZIO(
      Ref.make(Map.empty[WorkspaceId, MitigationScopeResolver]).map(MitigationScopeResolverRegistryLive(_))
    )

  def forWorkspace(workspaceId: WorkspaceId): URIO[MitigationScopeResolverRegistry, MitigationScopeResolver] =
    ZIO.serviceWithZIO[MitigationScopeResolverRegistry](_.forWorkspace(workspaceId))

final case class MitigationScopeResolverRegistryLive(
  resolvers: Ref[Map[WorkspaceId, MitigationScopeResolver]]
) extends MitigationScopeResolverRegistry:
  override def forWorkspace(workspaceId: WorkspaceId): UIO[MitigationScopeResolver] =
    resolvers.get.map(_.get(workspaceId)).flatMap {
      case Some(r) => ZIO.succeed(r)
      case None =>
        for
          memo     <- Ref.make(Map.empty[(TreeId, BranchRef), (CommitHash, ResolvedScopes)])
          candidate = MitigationScopeResolverLive(memo)
          // modify picks the winner atomically if two fibers race on first access
          resolver <- resolvers.modify { m =>
                        m.get(workspaceId) match
                          case Some(existing) => (existing, m)
                          case None           => (candidate, m + (workspaceId -> candidate))
                      }
        yield resolver
    }
```

#### Signature-review points (call out; these set what §8.1 deferred to "exact shape at M2 elevation")

1. **`resolve` returns `UIO[ResolvedScopes]`, not `IO[AppError, ResolvedScopes]`
   (§8.1 sketch).** F3 isolation puts every per-mitigation failure into the
   outcome map, and the results-free KB build (total) plus the in-memory memo
   (`Ref`) cannot fault, so there is no whole-request error to raise. The §8.1
   text explicitly deferred the shape here; this is that decision, not a silent
   deviation.
2. **The memo caches `ResolvedScopes` only, not the KB.** §8.1 says the cache
   entry "holds the KB plus the resolved scope map." The stated purpose — not
   recomputing scopes per request — is met by caching the resolved scopes alone;
   the KB is transient (rebuilt once per tree-version miss). Retaining the KB
   itself is an M3 analytics concern (KB reuse across analytic queries), out of
   slice-2 scope. Flagged rather than swept because it narrows the §8.1 wording.
3. **Per-workspace partition key is `WorkspaceId`, not `SeedEntityId`.**
   `ContentCacheRegistry` keys by `SeedEntityId` because simulation figures depend on the
   HDR entity axis; scope resolution has no seed relationship, so `WorkspaceId`
   is the honest authority identity. Structurally identical isolation.
4. **`ScopeResolutionContext` carries `(treeId, branch, revision)`, not the
   workspace.** The workspace is the instance (exactly as `ContentCache.get`'s
   key omits `seedEntityId`), matching §8.1's "keyed inside the instance by
   (TreeId, branch, revision)."

#### Memo write policy — last-writer-wins (accepted trade-off, complex review 2026-08-28)

`resolve` reads the memo slot and, on a miss or revision change, computes and
writes it as two separate `Ref` operations (`memo.get` then `memo.update`), not
one atomic step. This is deliberate.

- **Verified constructible.** Head revA is edited to head revB; request R1 read
  the tree at revA, R2 at revB; both enter `resolve` on the same (treeId, branch)
  slot concurrently. R2 misses, computes, writes (revB, scopesB) — slot at head.
  R1, whose `get` already returned a miss, then writes (revA, scopesA)
  unconditionally — the slot now holds the older revA. Two resolves at the same
  revision likewise both compute and both write the identical value.
- **Why it is not a correctness problem.** A hit requires `rev == context.revision`
  (exact equality on a content-addressed commit hash), so a displaced older entry
  is never returned for a newer request — it only makes the next head request miss
  and recompute, which rewrites the head. No wrong scope is ever served; the slot
  self-heals on the next head request. The sole cost is bounded redundant
  computation (a parse + bind over a ≤256-char predicate) under concurrency.
- **Why not the heavy fix.** `CommitHash` is a content hash with no ordering, so
  "keep only the newer revision" is not definable — last-writer-wins is the
  correct-by-necessity policy, and a single `memo.modify` would not help because
  `computeAll` runs before any atomic section. Removing the redundant compute
  needs per-slot single-flight (a `Promise` stored in the memo, plus
  revision-change replacement and interrupted-producer handling) —
  disproportionate to a cheap, self-healing miss. Revisit only if slice-3
  profiling shows the KB build is hot on the simulation path.

Decision: **accept last-writer-wins as-is; record the trade-off in the class
scaladoc.** (Option A of the complex-review decision, 2026-08-28.)

#### ADR alignment

- **ADR-028 §1** — compliant: engine stays a `server` dependency; the resolver
  and all its types are server-side; no engine change.
- **ADR-015 §2** — compliant: node ids recovered via the consumer `Extract[NodeId]`
  (reused from `RiskTreeKnowledgeBase.given`), no engine carrier change.
- **ADR-001 / decode == create** — compliant: the predicate re-parses and
  re-binds at resolution against the current tree version; a stored predicate
  that went stale fails to bind and becomes a per-mitigation `Failed`, never an
  exception or a silent wrong scope.
- **ADR-010** — compliant: errors are values (`Either` from the engine, the
  `ScopeOutcome` coproduct out of the resolver); no exceptions for domain
  conditions.
- **ADR-006 / M2-D2** — compliant: `ScopeOutcome` and `ScopeResolutionFailure`
  are `enum`s; `ScopeOutcome` exposes `toEither` + wrapper projections only, no
  `map`/`flatMap` (it is a result, not a transform pipeline).
- **ADR-018** — compliant: `NodeId`, `TreeId`, `WorkspaceId`, `MitigationId`,
  `BranchRef`, `CommitHash` are the existing nominal wrappers; no raw primitive
  carries a domain value across any signature.
- **Concurrency** — the per-workspace registry resolves a first-access race to
  one winner via atomic `Ref.modify` (the `ContentCacheRegistry` pattern). The per-instance
  memo write is a non-atomic get-then-update with last-writer-wins semantics — a
  reviewed, accepted trade-off that never serves a wrong scope; see "Memo write
  policy" above.

No deviations beyond the four signature-review points above.

#### Open decisions

None. The one substantive shape (failure-arm collection and granularity) is
ruled (2026-08-28); the four points above are exact-signature settlements of what
§8.1 deferred, presented for the accepted signal, not open questions.

#### Verification plan

New spec `MitigationScopeResolverSpec` (server, `zio-test`), cases:

- **resolve — happy path:** a predicate `leaf(x) /\ descendant_of(x, "Servers")`
  resolves to exactly the matching leaf ids; `ScopeOutcome.Resolved`.
- **stage-domain restriction:** a `ResultStage` predicate matching a portfolio
  keeps it (domain = all nodes); the same predicate on a `LeafStage` mitigation
  drops the portfolio (domain = leaves) — applied scope is the intersection.
- **F3 isolation + granularity:** a tree with one stale predicate (quoted node
  renamed) and one valid predicate → the stale one is `Failed(UnknownNode(...))`
  with an empty applied scope, the valid one `Resolved(...)`; `resolve` succeeds.
- **malformed id vs unknown name:** `has_id("not-an-id")` → `MalformedNodeId`;
  `named("Gone")` / `child_of(x, "Gone")` → `UnknownNode`.
- **memoization:** two `resolve` calls at the same `(treeId, branch, revision)`
  build the KB once (assert via a resolve count / instrumented tree); a call at a
  second `revision` recomputes and **both** entries are then live, so alternating
  between the two hits every time; a call at a third `revision` evicts the least
  recently used, leaving the slot at two.
- **per-workspace isolation:** `MitigationScopeResolverRegistry.forWorkspace` returns the same
  instance for one `WorkspaceId` and distinct instances for different ones.
- **projection:** `ResolvedScopes.appliedScopes` equals the `Map[MitigationId,
  Set[NodeId]]` `MitigationApplication.scoped` consumes; `Failed` maps to `∅`.

```bash
sbt server/compile              # zero new warnings
sbt server/test                 # MitigationScopeResolverSpec + existing green
sbt 'commonJVM/test; server/test'
sbt app/test                    # unaffected — must stay green
sbt serverIt/test               # unaffected — must stay green
run_bats tests/bats/suite-c-in-memory.bats   # fast gate after code change
```

Then: PATCH bump `0.10.21` → `0.10.22`, mirror `APP_VERSION` into `.env` and
`.env.irmin`; doc sweep — the §8.10 slice-2 status row (done above) and any KB
scaladoc that now also describes the resolver consumer. No `common` / wire / ADR
doc changes (server-internal slice).

### 8.14 M2 slice 3 — `CachedResultResolver` rename + resolver-edge mitigation wiring — implementation-grade (2026-08-28)

Third buildable slice of M2. Consumes slice 2's `Map[MitigationId, Set[NodeId]]`
at the resolver edge: param-stage transforms change the cache-key content;
result-stage transforms are applied at the edge and never cached (D3). This
section reconciles the stale §7.2.2 signature box against the §8.6 algebra.

Two parts of very unequal weight:

- **Rename (mechanical).** `RiskResultResolver` → `CachedResultResolver` (M2-D4).
  A pure symbol rename the compiler proves; no signature ceremony — only the
  ripple-site list below, because several ripple files are not yet in the
  File inventory and the hook would deny them.
- **Edge wiring (the substance).** Two provenance-determined pieces (edge
  signature; leaf-path + cache-key wiring) plus one genuine open decision
  (portfolio-level result-stage transform).

#### Rename — ripple sites (mechanical)

`trait RiskResultResolver` + its accessor `object` + `RiskResultResolverLive`
become `CachedResultResolver` / `CachedResultResolverLive`. Every reference
updates; the compiler enforces completeness. Sites (verified by grep
2026-08-28):

- **main:** `RiskResultResolver.scala`, `RiskResultResolverLive.scala`,
  `Application.scala` (layer reference), `QueryServiceLive.scala` (env type),
  `RiskTreeServiceLive.scala` (env type + call sites), `RiskTreeService.scala`
  (doc comment). `RiskTreeKnowledgeBase.scala` already names
  `CachedResultResolver` in a scaladoc line — no edit needed.
- **test:** `RiskResultResolverSpec.scala`, `CacheTransparencySpec.scala`,
  `AggregateFreshnessAfterLeafMoveSpec.scala`, `SeedStabilitySpec.scala`, `ProvenanceSpec.scala`,
  `RiskTreeServiceLiveSpec.scala`, `RiskTreeControllerSpec.scala`,
  `RouteSecurityRegressionSpec.scala`, `WorkspaceLifecycleControllerSpec.scala`
  (the last four update `RiskResultResolverLive.layer` in ZLayer wiring);
  serverIt `SeedReproducibilityItSpec.scala`, `HttpTestHarness.scala`,
  `support/StubHttpTestHarness.scala`.

Files are renamed to match the type (`CachedResultResolver.scala`,
`CachedResultResolverLive.scala`, `CachedResultResolverSpec.scala`) — see the
minor sub-decision below.

#### Edge signature (determined — provenance: §8.6 algebra + M2-D1)

The §7.2.2 box (`mitigations: MitigationSelection = None`) predates the §8.6
algebra split. `MitigationApplication.scoped` / `effectiveTree` take **both**
`selection: MitigationSelection` and `resolvedScopes: Map[MitigationId,
Set[NodeId]]`, so the §8.10 row's "resolvedScopes, not `MitigationSelection`" is
a compression: the edge threads both, with no-op defaults so every existing
caller compiles unchanged.

```scala
trait CachedResultResolver:
  def ensureCached(
    tree: RiskTree, nodeId: NodeId, seedEntityId: SeedEntityId.SeedEntityId,
    includeProvenance: Boolean = false,
    selection: MitigationSelection = MitigationSelection.None,
    resolvedScopes: Map[MitigationId, Set[NodeId]] = Map.empty
  ): Task[LossDistribution]

  def ensureCachedAll(
    tree: RiskTree, nodeIds: Set[NodeId], seedEntityId: SeedEntityId.SeedEntityId,
    includeProvenance: Boolean = false,
    selection: MitigationSelection = MitigationSelection.None,
    resolvedScopes: Map[MitigationId, Set[NodeId]] = Map.empty
  ): Task[Map[NodeId, LossDistribution]]
```

Accessor `object` methods mirror the added parameters. `selection = None` makes
`scoped` return the empty map, so the whole mitigation path is identity — the
existing callers (`QueryServiceLive`, `RiskTreeServiceLive`) are
behaviour-unchanged.

#### Internal wiring — determined parts (`CachedResultResolverLive`)

1. **Effective tree drives the cache keys.** Once per resolution, before
   hashing, and the recursion runs over the effective tree so leaf content
   matches its key:

   ```scala
   effective <- ZIO.fromEither(
     MitigationApplication.effectiveTree(tree, selection, resolvedScopes).toEither
   ).mapError(errs => ValidationFailed(errs.toList))
   hashes = ContentHashIndex.build(effective)
   // distributionForId(effective, hashes, …); node ids are stable across
   // effectiveTree, so the requested nodeId still resolves.
   ```

   For `selection = None`, `effectiveTree` returns the input nodes revalidated
   through `RiskTree.fromNodes` — identical leaf content, identical hashes — so
   raw leaf simulations are shared with the un-mitigated path (§7.2.2 "cheap by
   design"). ADR-010: a validation failure becomes typed `ValidationFailed`, no
   exception crosses the edge.

2. **Scoped map computed once, threaded through `distributionOf`:**

   ```scala
   scoped = MitigationApplication.scoped(tree, selection, resolvedScopes)  // Map[NodeId, List[Mitigation]]
   ```

3. **Result-stage transform at each node's return — leaf arm (determined):**

   ```scala
   MitigationApplication.resultTransformFor(leaf.id, scoped) match {   // None when unscoped
     case None    => raw
     case Some(t) => RiskResult.fromTrialOutcomes(leaf.id, t.run(raw.trials), raw.provenances)
   }
   ```

   `resultTransformFor` is `None` when nothing result-stage scopes the leaf, so
   the raw cached value passes through unchanged on the un-mitigated path. ADR-009:
   the transform acts on the finished leaf operand before it enters any parent
   combine.

#### Portfolio-level result-stage transform — RULED: F (2026-08-28)

The valuation model is **ADR-034 (Mitigation Valuation Model)**; this section is
its result-resolver-edge realization. A `ResultStage` mitigation may scope a
portfolio, and `domain(ResultStage) = all nodes` (2026-08-10) is **preserved** —
F keeps portfolios in scope, so slice-2's `MitigationScopeResolverLive.resolveOne`
(`ResultStage → tree.index.nodes.keySet`) and its spec are unchanged.

**The ruling.** A portfolio's result transform is a compositional decorated
fold: `mitigated(P) = f_P(⊕ mitigated(children))` (ADR-034 Decisions 1–3). It
folds into ancestors — a parent aggregates its children's *mitigated* values.
The raw commutative fold `raw(P) = ⊕ raw(children)` is untouched and stays the
cached, content-addressed value (ADR-034 Decision 3); `RiskResultGroup` keeps its
private constructor with **no** sanctioned exception. Withdrawn: Option A
(mutating the canonical aggregate — it would have needed that exception), Option E
(terminal projection that does not fold), and the old A/B/C framing built on the
retired "aggregate ≠ sum(children)" premise.

**Why the raw aggregate cannot carry it (provenance for the edge-fold).**
Result-stage transforms are never cached (D3), so a portfolio's cached aggregate
is `⊕ raw(children)`, *not* `⊕ mitigated(children)`. Applying `f_P` to the cached
raw aggregate would give `f_P(⊕ raw(children))`, which differs from F whenever a
child carries its own result transform. So the mitigated value is a **separate
fold computed at the edge** (ADR-034 Decision 1): at each node, combine the
children's mitigated values, then apply that node's `resultTransformFor`. The leaf
arm above is the base case of exactly this fold (`resultTransformFor(leaf.id,
scoped)` applied to the raw leaf outcomes); the portfolio arm applies
`resultTransformFor(portfolio.id, scoped)` to the combined mitigated children.
`resultTransformFor` is `None` off-scope, so an un-mitigated subtree's mitigated
fold equals its raw fold and the two coincide.

**The deferred return shape — RULED 2026-09-14, see §8.16.** This paragraph
originally left "the exact `CachedResultResolverLive` return shape that carries
the mitigated aggregate alongside the cached raw value" to the code step's
Signature Echo. That question is now ruled: the mitigated fold returns a
`ValuationResult` at every node it visits. §8.16 records the ruling and its
consequences, and
[`docs/scratch/MITIGATION-VALUATION-EXPLAINED.md`](../../scratch/MITIGATION-VALUATION-EXPLAINED.md)
carries the derivation behind it. Read that document before re-opening any part
of this ruling. What remains a code-step choice is only whether the edge runs the
mitigated fold as a second traversal or threads a pair through the existing one —
an internal recursion question that changes no `common` wire type.

**Resolver file renames — RULED: rename to match the type.**
`CachedResultResolver.scala`, `CachedResultResolverLive.scala`,
`CachedResultResolverSpec.scala` (`git mv` + internal rename). The name is swept
consistent across every reference — scaladoc and the ADR/plan corpus
(ADR-002/003/005/009/014/015, ARCHITECTURE.md, IMPLEMENTATION-PLAN.md,
PLAN-PROVENANCE-ENDPOINT.md, PLAN-MONOID, SENSITIVITY-ANALYSIS-PLAN.md, TODO.md)
— in the same pass as the code rename, as that change's doc-consistency sweep,
not a separate decision.

#### ADR alignment

- **ADR-034** (mitigation valuation model): this slice is the result-resolver-edge
  realization of F — the separate mitigated fold, raw kept pristine. Compliant.
- **ADR-009** (associativity): each node's transform acts on its finished
  (combined) operand before it enters the parent combine. Compliant.
- **ADR-010**: `effectiveTree` failure → typed `ValidationFailed`. Compliant.
- **ADR-015** (cache-aside): unchanged; keys are effective-content, misses
  simulate. Compliant.
- **D3**: result-stage transforms applied post-cache at the edge, never stored.
  Compliant.
- **Correct-by-construction / §9 aggregate-privacy**: F needs no exception —
  `RiskResultGroup` stays private (ADR-034 Decision 3). No `common` domain-type
  API change.

#### Open decisions

None. Both ruled 2026-08-28: portfolio-level result-stage transform → **F**
(ADR-034); resolver file renames → **rename to match the type**. The only item
remaining is the `CachedResultResolverLive` edge-fold return shape, which is a
provenance-determined signature presented at the code step's Signature Echo, not
an open design choice.

#### Verification plan

- **Rename:** the whole suite compiles and is green — `sbt 'commonJVM/test;
  server/test'`, `sbt app/test`, `sbt serverIt/test`. Green *is* the proof for a
  rename.
- **New/added resolver cases (`CachedResultResolverSpec`):**
  - un-mitigated (`selection = None`) resolution returns byte-identical results
    to today — the regression guard for the no-op defaults.
  - a `LeafStage` mitigation scoping a leaf changes that leaf's cache key and
    figures; a content-identical unmitigated leaf still shares the cache.
  - a `ResultStage` mitigation scoping a leaf transforms that leaf's outcomes
    (identity elsewhere).
  - a `ResultStage` mitigation scoping a portfolio: the **raw** aggregate still
    equals `⊕ raw(children)` (cache invariant preserved), while the **mitigated**
    aggregate equals `f_P(⊕ mitigated(children))` and differs from the raw one at
    a binding cap.
  - compositional fold (ADR-034 Decision 2): a `ResultStage` on a child *and* on
    its ancestor compose by tree position — the ancestor's transform sees the
    child's already-mitigated total — and the result is independent of the order
    the two mitigations were authored.
- **Bump:** PATCH on landing; mirror `APP_VERSION` into `.env` and `.env.irmin`.

#### File inventory (delta)

Rename ripple — **add** (not currently listed; hook would otherwise deny):

- `modules/server/src/main/scala/com/risquanter/register/Application.scala`
- `modules/server/src/main/scala/com/risquanter/register/services/RiskTreeServiceLive.scala`
- `modules/server/src/main/scala/com/risquanter/register/services/RiskTreeService.scala`
- `modules/server/src/test/scala/com/risquanter/register/services/AggregateFreshnessAfterLeafMoveSpec.scala`
- `modules/server/src/test/scala/com/risquanter/register/services/SeedStabilitySpec.scala`
- `modules/server/src/test/scala/com/risquanter/register/domain/data/ProvenanceSpec.scala`
- `modules/server/src/test/scala/com/risquanter/register/services/RiskTreeServiceLiveSpec.scala`
- `modules/server/src/test/scala/com/risquanter/register/http/controllers/RiskTreeControllerSpec.scala`
- `modules/server/src/test/scala/com/risquanter/register/http/controllers/RouteSecurityRegressionSpec.scala`
- `modules/server/src/test/scala/com/risquanter/register/http/controllers/WorkspaceLifecycleControllerSpec.scala`
- `modules/server-it/src/test/scala/com/risquanter/register/http/SeedReproducibilityItSpec.scala`
- `modules/server-it/src/test/scala/com/risquanter/register/http/HttpTestHarness.scala`
- `modules/server-it/src/test/scala/com/risquanter/register/http/support/StubHttpTestHarness.scala`

Renamed paths (`git mv` of the three old files; the new paths carry the internal
type rename and the edge-fold wiring, so they must be inventoried for the hook):

- `modules/server/src/main/scala/com/risquanter/register/services/cache/CachedResultResolver.scala`
- `modules/server/src/main/scala/com/risquanter/register/services/cache/CachedResultResolverLive.scala`
- `modules/server/src/test/scala/com/risquanter/register/services/cache/CachedResultResolverSpec.scala`

F carries no `common` domain-type change — no `LossDistribution.scala` /
`LossDistributionSpec.scala` entry (that was conditional on the withdrawn Option
A).

Already in the inventory and unchanged in listing: `MitigationApplication.scala`,
`QueryServiceLive.scala`, `CacheTransparencySpec.scala`,
`RiskTreeKnowledgeBase.scala`.

### 8.15 M2 slice 4 — override staleness detection + mitigation persistence verification — implementation-grade (2026-08-29)

Fourth and closing slice of M2. Two parts of unequal weight, both closing
open M2 scope (§7.2.2a, §7.2.3):

- **Override staleness detection (the substance, new production code).** The
  server-side diagnostic predicate `MitigationStaleness.staleOverrides` — OD-6,
  already ruled (placement + signature) at `## File inventory` → Open decisions.
- **Mitigation persistence — production + tests (Option A, ruled 2026-08-29).**
  The original premise that mitigations already round-trip through Irmin was
  **false**. `RiskTreeRepositoryIrmin.writeTree` persisted only `meta` +
  `nodes/{id}`, and `rebuildTree` reconstructed the tree without mitigations, so
  every override and its base stamp was silently dropped on reload — the whole
  staleness feature was inert in production. The merge conflict scan
  (`ScenarioMergeService.pathsOn`) likewise never enumerated a `mitigations/`
  subtree, so the same mitigation edited on two branches would last-writer-win
  on merge instead of conflicting. This slice now implements the §7.2.1 storage
  mapping (mitigations as per-id blobs beside nodes), extends the byte-level
  merge scan over them, and proves both against real Irmin with serverIt tests.
  This realizes §7.2.1/§7.2.3 scope that was designed but never built; the
  "verification surfaced a real gap" halt (G2/G7) fired and was escalated as
  this decision, not silently grown into the slice.

Stamp *writing* stays out of this slice: `overrideBaseStamp = ContentHashIndex.
hashOf(targetLeaf)` is computed on the tree-PUT path, which M4 wires. M2 delivers
the read-side predicate and its tests only (§7.2.2a).

#### Part 1 — what staleness means, from first principles

A `LeafAbsolute` mitigation (`AbsoluteReplacement.Likelihood`, `.Severity` or
`.Both`) asserts a fixed probability/distribution
against a *specific base state* of one leaf. `Mitigation.create` already enforces
that such a mitigation carries both `overrideBaseStamp` (the `ContentHash` of that
leaf's `LeafSimContent` at authoring time — the DD-16 simulation-relevant
projection) and `overrideAnchor` (the `NodeId` of the leaf it asserts against).

An override is **stale** when the anchor leaf's *current* `LeafSimContent` hash no
longer equals the stored stamp — the base the frozen assertion was written against
has moved. Because the stamp is a hash of `LeafSimContent` (probability, loss
distribution parameters — **not** `name` or `parentId`), a rename or reparent
leaves the hash unchanged and therefore does **not** make an override stale
(DD-16 projection); only a change to a simulation-relevant field does. Staleness
is purely diagnostic: resolution ignores it (frozen expert opinion is the ruled
semantics, OD-6 reason 3), and the predicate participates in no monoid-action law
— it is a total function `RiskTree → Set[MitigationId]`.

#### Contract — `MitigationStaleness.scala` (determined; OD-6 ruled)

> **Amended by §7.6.2 decision 9 (re-ruled 2026-11-14):** the last arm below,
> which reports a missing or no-longer-leaf anchor stale, is replaced in M4
> slice 3 by an arm returning `false`. This contract stays as written, as the
> record of the reporting design.

```scala
// server — services/cache/MitigationStaleness.scala
package com.risquanter.register.services.cache

import com.risquanter.register.domain.data.{RiskTree, RiskLeaf, Mitigation, MitigationSpec}
import com.risquanter.register.domain.data.iron.{MitigationId, NodeId, ContentHash}

/** Staleness layer 1: overrides whose stored base stamp no longer matches the
  * anchor leaf's current LeafSimContent hash. Fires on any edit path (form,
  * merge, API PUT, time-travel revert) that changes a simulation-relevant leaf
  * field; renames/reparents do not fire (DD-16 projection — the stamp hashes
  * LeafSimContent, which excludes name and parentId). Diagnostic only:
  * resolution ignores staleness (frozen expert opinion is the ruled semantics).
  * The sole consumers are HTTP handlers that put `staleMitigationIds` into
  * read/update response payloads (M4); the client renders, never computes. */
object MitigationStaleness:

  def staleOverrides(tree: RiskTree): Set[MitigationId] =
    tree.mitigations.iterator.collect {
      case m @ Mitigation(_, _, _, MitigationSpec.LeafStage(_, Some(stamp), Some(anchor)), _)
          if isStale(tree, anchor, stamp) =>
        m.id
    }.toSet

  private def isStale(tree: RiskTree, anchor: NodeId, stamp: ContentHash): Boolean =
    tree.index.nodes.get(anchor) match
      case Some(leaf: RiskLeaf) => ContentHashIndex.hashOf(leaf) != stamp
      case _                    => true   // anchor gone / no longer a leaf → stale (OD-8 Option A)
```

Why the pattern selects exactly the right mitigations, with no separate filter:
`Mitigation.create`'s cross-field rule makes `overrideBaseStamp` present **iff**
the leaf transform has an Override component, so `LeafStage(_, Some(stamp),
Some(anchor))` matches every Override leaf-stage mitigation and nothing else — a
non-Override `LeafStage` carries `None` and fails the match; a `ResultStage`
carries no stamp and fails the match. The predicate reuses `ContentHashIndex.
hashOf` (the same JVM SHA-256 over `LeafSimContent.from(leaf).toJson` that keys
the cache) as the single hash code path — OD-6 reason 1's single-producer
invariant is preserved: this adds a *reader* of that hash, not a second producer.

`staleOverrides` needs only the tree, not resolved scopes: the leaf an override
asserts against is the stored `overrideAnchor`, not the mitigation's resolved
targeting scope, so no `MitigationScopeResolver` output is required.

#### Part 2 — mitigation persistence (production) + verification

Mitigations are stored as one Irmin blob per mitigation under
`.../mitigations/{mitigationId}`, mirroring the per-node convention (§7.2.1).
DD-7 whole-subtree replacement keeps holding: an omitted mitigation is deleted
by the `set_tree` that omits it, exactly as for nodes. Storage is
byte-for-byte the existing `Mitigation` JSON codec (the same one
`MitigationEntitySpec` round-trips), so disjoint mitigation edits auto-merge and
same-mitigation edits fall under the existing byte-level pre-check (ADR-032) —
no new merge machinery.

**Storage path helper — `WorkspaceStoragePaths.scala`:**

```scala
def treeMitigations(wsId: WorkspaceId, treeId: TreeId): String =
  s"${treeRoot(wsId, treeId)}/mitigations"
```

**Write + read — `RiskTreeRepositoryIrmin.scala`.** `writeTree` gains a
`mitigations` operand and emits one entry per mitigation beside meta + nodes;
`create` / `update` / `revert` pass `riskTree.mitigations` /
`updatedTree.mitigations` / `existing.tree.mitigations`. The read path reads the
`mitigations/*` prefix at the pinned commit and passes the decoded list into
`RiskTree.fromNodes`, so every tree invariant (duplicate-id, name-uniqueness,
count bound) is re-checked on load. Exact signatures:

```scala
private def writeTree(base: IrminPath, meta: TreeMetadata, nodes: Seq[RiskNode],
                      mitigations: Seq[Mitigation], message: String, branch: BranchRef): Task[Unit] =
  val entries =
    IrminTreeEntry(IrminPath.unsafeFrom("meta"), meta.toJson) ::
      nodes.toList.map(node => IrminTreeEntry(IrminPath.unsafeFrom(s"nodes/${node.id.value}"), nodeJson(node))) :::
      mitigations.toList.map(m => IrminTreeEntry(IrminPath.unsafeFrom(s"mitigations/${m.id.value}"), m.toJson))
  handleIrmin(irmin.setTree(base, entries, message, branch)).unit

private def readMitigationsAt(prefix: IrminPath, at: CommitHash): Task[Seq[Mitigation]] =
  for
    childNames <- handleIrmin(irmin.listAtCommit(at, prefix))
    mits       <- ZIO.foreach(childNames) { child =>
                    val fullPath = IrminPath.unsafeFrom(s"${prefix.value}/${child.value}")
                    handleIrmin(irmin.getAtCommit(at, fullPath)).flatMap {
                      case Some(json) => decodeMitigation(child, json)
                      case None       => ZIO.fail(RepositoryFailure(s"Missing mitigation value at ${fullPath.value}"))
                    }
                  }
  yield mits

private def decodeMitigation(child: IrminPath, json: String): Task[Mitigation] =
  ZIO.fromEither(json.fromJson[Mitigation].left.map(err => RepositoryFailure(s"Decode mitigation ${child.value}: $err")))

private def rebuildTree(meta: TreeMetadata, nodes: Seq[RiskNode], mitigations: Seq[Mitigation]): Task[RiskTree] =
  // unchanged empty-nodes guard, then:
  //   RiskTree.fromNodes(meta.id, meta.name, nodes, meta.rootId, Some(meta.seedVarHighWater), mitigations.toList)
```

In `loadTreeAt`, alongside `nodePrefix`, read
`val mitPrefix = IrminPath.unsafeFrom(WorkspaceStoragePaths.treeMitigations(wsId, id))`
and thread `readMitigationsAt(mitPrefix, at)` into `rebuildTree`. Mitigations
may legitimately be empty (a tree with no mitigations), so — unlike nodes —
there is no non-empty guard on them.

**Merge scan — `ScenarioMergeService.scala`.** `pathsOn` enumerates the
`mitigations/` subtree in the same pass as `nodes/`, so a mitigation that
changed on both branches enters the byte-level `findConflicts` comparison;
`MergeConflictPath.fromRelativePath` gains a case for the mitigation path shape:

```scala
// pathsOn: per tree, zipPar the nodes and mitigations listings
irmin.list(IrminPath.unsafeFrom(s"$base/nodes"), branch)
  .zipPar(irmin.list(IrminPath.unsafeFrom(s"$base/mitigations"), branch))
  .map { case (nodes, mits) =>
    s"risk-trees/${treeId.value}/meta" ::
      nodes.map(n => s"risk-trees/${treeId.value}/nodes/${n.value}") :::
      mits.map(m => s"risk-trees/${treeId.value}/mitigations/${m.value}")
  }

// MergeConflictPath.fromRelativePath: new case (OD-9 Option A — no wire field)
case "risk-trees" :: treeId :: "mitigations" :: _ :: Nil =>
  MergeConflictPath(rel, TreeId.fromString(treeId).toOption, None)
```

Enumerating `mitigations/` in the scan is unconditional — it is the correctness
fix (without it, same-mitigation merges silently last-writer-win). How a
mitigation conflict is *structured for the UI* is OD-9 below.

**Verification (serverIt).** Round-trip cases go in the new
`MitigationPersistenceItSpec`; merge cases extend `ScenarioMergeServiceItSpec`
(reusing its branch/scenario harness, mirroring its node-conflict tests):

- round-trip: a tree created with an override reads back with the override and
  its `overrideBaseStamp` intact (this is the assertion that fails against
  today's code).
- update: replacing the mitigation list persists; a tree written without a
  previously-stored mitigation reads back without it (omitted = deleted).
- merge, disjoint: two branches editing *different* mitigations preview `Clean`
  and merge folds both.
- merge, conflicting: two branches editing the *same* mitigation preview
  `Conflicts` naming that mitigation's path, and `merge` refuses with
  `MergeConflict` (byte-level pre-check, ADR-032), main untouched.

#### ADR alignment

- **OD-6** (staleness placement, ruled 2026-08-09): server-side
  `MitigationStaleness`, original signature unchanged. Compliant — this slice
  realizes exactly that ruling.
- **ADR-010** (errors are values): `staleOverrides` is total — a pure `RiskTree
  → Set[MitigationId]` with no failure channel and no exception (it never
  constructs a hash from unvalidated input; `hashOf` operates on an
  already-validated `RiskLeaf`). Compliant; no typed error added.
- **DD-14 / DD-16**: reuses `ContentHashIndex.hashOf` (JVM SHA-256 over the
  `LeafSimContent` projection); rename/reparent invariance is inherited, not
  re-implemented. Compliant.
- **ADR-030** (orchestration boundary): the only caller is a server HTTP handler
  (M4); the domain/`common` layer gains nothing. Compliant.
- **ADR-004a** (workspace storage layout): the mitigation path
  `.../mitigations/{mitigationId}` extends the existing per-node mapping through
  the single owner `WorkspaceStoragePaths`. Compliant — one new helper, no other
  construction site of the path.
- **DD-7** (one commit per user action): mitigations ride the same `set_tree`
  as meta + nodes, so create/update/revert stay exactly one commit; omitted
  mitigation = deleted by subtree replacement, identical to node semantics.
  Compliant.
- **ADR-032** (typed merge conflict): Part 2 brings mitigation paths into the
  byte-level pre-check (`pathsOn`) so same-mitigation edits conflict instead of
  last-writer-winning; the comparison and typed-conflict machinery are unchanged.
  Behaviour change to the scan's candidate set, ruled in (Option A) and tested.
- **Correct-by-construction**: the read path routes loaded mitigations through
  `RiskTree.fromNodes`, so tree-level mitigation invariants (duplicate-id,
  name-uniqueness, count bound) are re-validated on load; no raw primitive
  crosses a service/repository boundary (`staleOverrides` input is an
  already-validated `RiskTree`; output is domain `MitigationId`s).

#### Open decisions

**OD-8 — anchor no longer resolves to a leaf. ✅ RULED (2026-08-29, Option A).**

> **Amended by §7.6.2 decision 9 (re-ruled 2026-11-14):** Option B's behaviour
> now holds. A missing or no-longer-leaf anchor is not reported, and no separate
> "orphaned" diagnostic is added, because such an override is a no-op like any
> mitigation with nothing to apply to.

The anchor `NodeId` is stable
across rename and reparent (a node's id does not change), so in normal editing it
still names its original leaf. It stops resolving to a `RiskLeaf` only if that
leaf is **deleted** (the id assignment is server-side and effectively
non-reusable, so "the id now names a portfolio" is a defensive-only branch). The
question: does `staleOverrides` report a mitigation whose anchor leaf is gone?

- **Option A — report as stale (fold "orphaned" into "stale"):** `isStale`
  returns `true` for a missing/non-leaf anchor (the code above). One diagnostic
  set in the payload; an override whose base leaf was deleted is surfaced for the
  user's review alongside one whose base changed. Con: conflates "base changed"
  with "base gone" — but the payload is a review flag, and both mean "this
  override needs your attention."
  - *Concrete case:* you author an override on leaf "cyber", later delete
    "cyber"; the mitigation still lists in the tree but targets nothing. Its id
    appears in `staleMitigationIds`, so the UI flags it for review.
- **Option B — report only a genuine hash mismatch of an existing leaf:**
  `isStale` returns `false` (or skips) when the anchor is absent; staleness means
  strictly "the stamp no longer matches an existing leaf." A deleted anchor is a
  *different* diagnostic ("orphaned") that a later slice/handler adds separately.
  Con: an override pointing at a deleted leaf is silently absent from this
  function's output for M2.
  - *Concrete case:* same deletion of "cyber" → the mitigation's id does **not**
    appear in `staleMitigationIds`; the UI shows nothing until an orphaned-override
    diagnostic is added later.

**My recommendation: Option A.** The function answers "which overrides need the
user's attention"; an override whose base leaf is gone needs attention as much as
one whose base moved, and folding it in avoids shipping a second near-identical
id-set in the M2 payload. A dedicated "orphaned" classification can split out
later if M4/M5 shows the UI needs to distinguish the two states. The one-line
`case _ => true` above encodes A; choosing B changes it to match `Some(leaf:
RiskLeaf)` only. Part 1 is implemented on Option A and green.

**OD-9 — how a mitigation merge conflict is structured for the client. ✅ RULED
(2026-08-29, Option A).** The
merge-preview response carries, per conflicting path, a `MergeConflictEntry(path,
treeId, nodeId)` (wire form of the internal `MergeConflictPath`). A node conflict
fills `treeId` + `nodeId`; a `meta` conflict fills `treeId` only. A mitigation
conflict is a new path shape. Enumerating `mitigations/` in the scan is settled
(correctness, above); the open point is only the *structured coordinate*:

- **Option A — no wire change (recommended):** parse the mitigation path to
  `MergeConflictPath(rel, Some(treeId), None)`; the raw `path` string
  (`.../mitigations/{id}`) is what distinguishes it from a `meta` conflict. No
  change to `MergeConflictEntry`, `MergePreviewResponse`, or the controller
  mapping — no Decision Trigger #1 wire change. The M2 correctness fix lands
  without touching the response DTO.
  - *Concrete case:* the preview for a same-mitigation conflict returns
    `{"path":"risk-trees/t1/mitigations/m1","treeId":"t1","nodeId":null}`; the
    client reads the `mitigations` segment from `path` to label it.
- **Option B — typed field now (Decision Trigger #1):** add
  `mitigationId: Option[MitigationId]` to `MergeConflictPath` and
  `mitigationId: Option[String]` to the wire `MergeConflictEntry`, and populate
  it in `toPreviewResponse`. The client gets a typed coordinate without parsing
  the path. Cost: a response-DTO field added before any consumer renders it
  (the UI is M4), and it pulls `ScenarioMergeResponse.scala` +
  `ScenarioController.scala` into this slice's inventory.
  - *Concrete case:* the same conflict returns an extra
    `"mitigationId":"m1"` field the M2 client does not yet read.

**My recommendation: Option A.** No consumer exists until M4 renders the
conflict list, so adding a wire field now has no standalone benefit (phase
routing) and speculatively widens a response contract; the `path` string already
carries the mitigation id unambiguously. If M4's UI turns out to want a typed
coordinate, it adds the field in the same slice that renders it. Either way the
correctness fix (scan covers `mitigations/`) is unconditional and identical.

#### Verification plan

- **`MitigationStalenessSpec`** (`server/test`, pure — no Docker):
  - an Override whose anchor leaf's probability (or loss distribution) changed →
    reported stale.
  - the same Override after the leaf is renamed or reparented (no
    simulation-relevant field changed) → **not** reported (DD-16).
  - re-stamping to the current hash clears the report.
  - a non-Override `LeafStage` mitigation and a `ResultStage` mitigation → never
    reported.
  - anchor-leaf deletion → reported (OD-8 Option A; flips with the ruling).
  - resolution output (`effectiveTree` / `resultTransformFor`) is identical with
    and without stale overrides present — staleness never feeds resolution.
- **`MitigationPersistenceItSpec`** (`serverIt/test`, needs
  `local/irmin-prod:3.11-p1`; clear leaked `register_it_` networks first): the
  round-trip cases in Part 2 (create→read with override + stamp intact; update
  replaces the mitigation list; omitted mitigation deleted).
- **`ScenarioMergeServiceItSpec`** (`serverIt/test`, same prerequisites): the two
  merge cases in Part 2 (disjoint mitigation edits → `Clean` + merge folds both;
  same mitigation edited on both sides → `Conflicts` naming the mitigation path +
  `merge` refuses, main untouched), mirroring its existing node-conflict tests.
- **Whole suite green** closes the slice: `sbt 'commonJVM/test; server/test'`,
  `sbt app/test`, `sbt serverIt/test`; BATS suite-C fast gate after the code
  change.
- **Bump:** PATCH on landing (phase step, not plan close) — `0.10.25 → 0.10.26`;
  mirror `APP_VERSION` into `.env` and `.env.irmin`.

#### File inventory (delta)

Part 1's files and Part 2's `MitigationPersistenceItSpec` were already listed;
Option A (2026-08-29) adds the two production/test files the merge-scan change
needs. Files this slice writes:

Already in `## File inventory` (no add):
- `modules/server/src/main/scala/com/risquanter/register/services/cache/MitigationStaleness.scala` (Part 1 production)
- `modules/server/src/test/scala/com/risquanter/register/services/cache/MitigationStalenessSpec.scala` (Part 1 spec)
- `modules/server/src/main/scala/com/risquanter/register/infra/irmin/WorkspaceStoragePaths.scala` (Part 2 — `treeMitigations`)
- `modules/server/src/main/scala/com/risquanter/register/repositories/RiskTreeRepositoryIrmin.scala` (Part 2 — write/read mitigations)
- `modules/server-it/src/test/scala/com/risquanter/register/services/MitigationPersistenceItSpec.scala` (Part 2 — round-trip)
- `build.sbt` (PATCH bump 0.10.25 → 0.10.26)

Added to `## File inventory` by this slice (Option A):
- `modules/server/src/main/scala/com/risquanter/register/services/ScenarioMergeService.scala` (Part 2 — `pathsOn` + `fromRelativePath` mitigation shape)
- `modules/server-it/src/test/scala/com/risquanter/register/services/ScenarioMergeServiceItSpec.scala` (Part 2 — merge cases)

`RiskTreeRepositoryInMemory` stores whole `RiskTree` values and needs no change;
it is already in the inventory (§7.2.1) in case compilation surfaces one. OD-9
Option B would additionally add `ScenarioMergeResponse.scala` and
`ScenarioController.scala`; those are **not** in the inventory under the
recommended Option A and would be added only if B is ruled. The token stays
pointed at this plan; the user re-points it after approving this amendment so
the two new production/test paths are covered.

### 8.16 The mitigated value's type — `ValuationResult` (RULED 2026-09-14; point 1 superseded by §8.17)

> **Point 1 of the ruling below — that the mitigated value is a third case named
> `ValuationResult` in the sealed `LossDistribution` hierarchy — was superseded
> on 2026-09-25 by [§8.17](#817-the-mitigated-values-type--option-fb-ruled-2026-09-25).
> Points 2 to 6 stand unchanged. Read this section for the fold, the uniform
> wrapping, the identity case and the `flatten` removal; read §8.17 for the
> types the code is written against.**

**Reasoning source.** Every claim in this section is derived in
[`docs/scratch/MITIGATION-VALUATION-EXPLAINED.md`](../../scratch/MITIGATION-VALUATION-EXPLAINED.md),
which builds the vocabulary, the raw fold, the obstruction, the Option F ruling
and each consequence in dependency order. Where any section of this plan is
ambiguous about the mitigated value's type, the two folds, the identity case or
`flatten`, that document settles it. Do not re-decide any of it from this summary
alone.

#### What was missing

§8.14 ruled the fold — `mitigated(P) = f_P(⊕ mitigated(children))` — and left the
return shape to the code step. The code step chose a flat `RiskResult` at a
transformed portfolio, which is correct arithmetic, and the test suite pins it.
But the returned type said three true things and omitted three others: it did not
say which valuation the caller was holding, it did not say which mitigations had
been applied to produce it, and it did not carry the value the transform was
applied to. A caller holding the result could not tell a mitigated reading from a
raw one without remembering what it had passed in.

#### The ruling

**1. The mitigated fold returns a decorator named `ValuationResult`.** It records
the node, the value the transform layer was applied to, which mitigation
applications produced the layer, and the resulting outcomes:

```scala
final case class ValuationResult private (
  override val nodeId: NodeId,
  source: LossDistribution,
  applied: List[MitigationApplicationRecord],
  override val trials: TrialOutcomes
) extends LossDistribution(nodeId, trials)
```

`source` is the value this node's own transform layer was applied to. At a
portfolio that is the combine of the children's **mitigated** values, built as a
true `RiskResultGroup` whose aggregate really is the combine of exactly those
children, so the children remain reachable through it and ADR-009's drill-down
structure is preserved rather than discarded. At a leaf it is the cached raw
`RiskResult`.

`source` is **not** the raw value at that node. The two differ at every node that
has a transformed descendant: in the reasoning document's worked example the node
`Servers` has a raw figure of 23 and a `source` of 20, the 3 being a leaf cap
below it. The difference between this node's `trials` and
`source.trials` is therefore exactly this node's own layer and nothing
else, which is the property the decorator exists to provide.

**2. Wrapping is uniform: every node the mitigated fold visits is wrapped.** The
empty `applied` list is the identity, so a node with no mitigation in scope is
wrapped with an empty list rather than left bare.

Uniform means uniform in both directions, and the second one is easy to miss.
Wrapping does not depend on whether a transform binds at the node, **and it does
not depend on which `MitigationSelection` the caller passed.** There is one fold
at the read edge; a raw reading is that fold run with `Inherent`, which feeds the
identity transform everywhere. So every value the resolver returns is a
`ValuationResult`, for every selection, including the mitigation-free one. There
is no undecorated return path.

What stays undecorated is everything *inside*: `source` is a plain `RiskResult`
at a leaf and a plain `RiskResultGroup` at a portfolio, and the cache below it
stores identity-free leaf content that the decorator never reaches. This was ruled in preference to
wrapping only where a transform binds. The reason is that a no-op mitigation is
authorable today — `ScaleLosses(1.0)`, `ApplyDeductible(0)` and
`FilterBelowThreshold(0)` are all valid single-step pipelines — so a rule of
"wrap only when something changed" would make the return type depend on the
numeric value of a parameter rather than on the shape of the request.

**3. One method, not two.** `ensureCached` keeps its single form and its
`selection` parameter. A two-method form — a separate `resolveRaw` beside a
`resolveMitigated` — was proposed and withdrawn: the ADR-034 passage cited for it
is about what is *stored*, and Form 3 satisfies that passage identically.

A raw reading is the identity instance of the same fold: the same method called
with `MitigationSelection.Inherent`, which feeds the identity transform at every
node, so every `applied` list comes back empty and every `trials` equals
its `source`. It is **not** read off a mitigated result's `source`, because
`source` carries the combine of the mitigated children and equals the raw
aggregate only where no descendant transforms.

**One method does not mean one call.** A read that must show both valuations
resolves twice — once with `Inherent` and once with the caller's selection — and
feeds both into one curve generation so the two series share a tick domain. That
is what §7.6.5's two `ensureCachedAll` calls are, and the reasoning document's
Part 9 states it in those terms. The second resolution re-reads the same leaf
cache entries wherever no parameter-stage transform changed that leaf's content
hash, so its cost is the portfolio combines plus only the leaves whose simulation
inputs the selection actually rewrote. Whether the two resolutions could instead
be one traversal carrying a pair is the open question in §7.6.12 decision 3.

**4. The empty case must be physically the identity.** Applying an empty pipeline
must return the *same* `TrialOutcomes` reference it was given, not a structurally
equal rebuild. A rebuild would duplicate the outcome map of every untransformed
node on every read, which on a large tree is the dominant allocation.

**5. `MitigationApplicationRecord` becomes the `applied` field.** The type exists,
is tested, and today has no production caller. This ruling gives it its only home.

The existing `MitigationApplication.applicationRecords` is **not** the producer of
that field and cannot be reused unchanged. It answers a whole-tree question: it
groups by mitigation across the entire resolution and emits one record per
mitigation carrying the union of every node that mitigation touched, and it does
not filter by mitigation stage. `applied` answers a per-node question: the records
for the **result-stage** mitigations scoping *this* node, in precedence order.
Parameter-stage transforms are folded into the effective tree before the content
hash is computed, so they are not part of the layer this node applied and must not
appear in its `applied` list. A new per-node function is therefore needed beside
the existing one; the precedence ordering — by `(precedence.key, mitigationId.value)`
— is the one part that carries over unchanged. `applicationRecords` keeps its
current shape and its current tests.

This ruling closes the open
question of where the provenance layer lives and removes the contradiction
between §7.4's prose and the ruled response shape in §7.6.3 — the records live on
the server-side valuation, and the wire response continues to carry only
`withMitigations: List[MitigationId]`.

**6. `LossDistribution.flatten` is removed.** The abstract member and both
overrides go, together with the two `LossDistributionSpec` sites that exercise
them. It has no production caller and cannot acquire one: the expand-and-collapse
tree in the interface walks the persisted structure through `childIds`, the chart
receives a map from node id to curve, and the browser never holds a
`LossDistribution`. Keeping it would tax every future subtype — including
`ValuationResult` — with an override that nothing calls. A replacement shape was
considered and deliberately **not** ruled; it is recorded in §12.4 of the
reasoning document along with the three changes that would bring the need back.

#### Decision Trigger #8 — the test assertion this changes

`CachedResultResolverSpec` asserts that an un-mitigated portfolio read is a
`RiskResultGroup` and that a mitigated one is a flat `RiskResult`. Under uniform
wrapping both readings are `ValuationResult`s, so the assertions are rewritten to
test the property they were protecting rather than the type name: that the raw
structure is reachable and unchanged, and that the mitigated outcomes differ from
their source exactly where a transform binds. Rewriting them was approved under
Decision Trigger #8. This is the one place where the ruling changes a shipped
assertion; no other test in the suite asserts on these type names.

#### Constructing a `ValuationResult`

The primary constructor is private, so the companion object is the only place a
value can be built. That companion lives in `LossDistribution.scala` in the
`common` module, while the fold that builds the values runs in
`CachedResultResolverLive` in the `server` module, so a factory on the companion
is not optional — without one the type cannot be constructed at all from the
module that needs it.

The construction itself is otherwise mechanical. It is one function applied at
every node, with the node's children already resolved:

```
recordsFor(node)        = the MitigationApplicationRecords for the result-stage
                          mitigations scoping this node, in precedence order
run(records, outcomes)  = the composed transform applied to outcomes;
                          run(Nil, outcomes) returns outcomes itself

decorate(id, source, records) =
    ValuationResult.create(id, source, records, run(records, source.trials))

m(leaf)         = decorate(leaf.id, cachedSimulation(effectiveLeaf), recordsFor(leaf))
m(portfolio P)  = decorate(P.id, RiskResultGroup.create(P.id, P.children.map(m)*),
                           recordsFor(P))
```

Two constraints on that sketch, both already ruled above. `run(Nil, outcomes)`
must return the same `TrialOutcomes` reference it was given (ruling 4). And the
group at a portfolio is built from the **mitigated** children, so its aggregate
claim stays true and `RiskResultGroup`'s private constructor needs no exception.

**The factory returns `Validation`, and one real failure reaches it.** This
mirrors `RiskResultGroup.create`, which exists because `TrialOutcomes.combine`
sums with `Math.addExact` and throws `ArithmeticException` on overflow, converted
there into a `ValidationError` (ADR-033 §3).

The transform path has one arithmetic hazard of its own, and today it does not
fail — it reports a wrong number. `RiskResultTransform.scaleLosses` computes
`(loss * factor).toLong`. Narrowing a `Double` that exceeds the `Long` range does
not throw; it saturates at `Long.MaxValue`. A scaling factor large enough to push
a loss past that range therefore produces `9223372036854775807` and presents it as
a real figure. The other three transforms are safe: `applyDeductible` subtracts
two non-negative values and floors at zero, `capLosses` takes a minimum, and
`insurancePolicy` composes those two.

**RULED (user, 2026-09-15): detect it and route it through `Validation`.** This
lands inside this sub-slice rather than being scheduled, because the conversion
site it needs is the factory this sub-slice introduces.

- `RiskResultTransform.scaleLosses` guards the narrowing and throws
  `ArithmeticException` when the scaled value is not representable as a `Long`,
  matching what `TrialOutcomes.combine` already does for addition. The guard is
  written so that a non-finite product fails the same way rather than silently
  becoming zero.
- `ValuationResult.create` catches `ArithmeticException` and returns
  `Validation.fail(ValidationError(...))` with
  `ValidationErrorCode.CONSTRAINT_VIOLATION`, exactly as `RiskResultGroup.create`
  does for the aggregation overflow.
- `RiskResultTransform` keeps its total shape, so `Identity[RiskResultTransform]`,
  `TransformPipeline.toTransform` and `MitigationApplication.resultTransformFor`
  are untouched. The failure is converted once, at the single public boundary.
- **Ordering constraint.** The `scaleLosses` guard must not land before
  `ValuationResult.create` exists. Until the factory is there, no caller catches
  the exception and it would escape the resolver as a defect.
- **Verification, required deliverable.** A test pins the new behaviour directly:
  a scaling factor large enough to push a loss past the `Long` range produces a
  `ValidationError`, not `Long.MaxValue`. A second test pins that an in-range
  scaling is unchanged, so the guard cannot be satisfied by rejecting everything.
  Both go in
  `modules/common/src/test/scala/com/risquanter/register/domain/data/RiskResultTransformSpec.scala`,
  which the inventory already lists.

#### The sealed hierarchy gains a third case

`LossDistribution` is sealed, which means the compiler knows its complete list of
subtypes and can check that a `match` over it covers every one. `build.sbt` sets
`-Wconf:msg=match may not be exhaustive:error`, so a `match` that misses a case is
a build failure rather than a warning. Adding `ValuationResult` therefore breaks
every exhaustive match over the hierarchy until each is extended.

There is exactly one such match in production code, the resolver's provenance
walk at `CachedResultResolverLive.scala:201`:

```scala
private def descendantProvenances(dist: LossDistribution): List[NodeProvenance] =
  dist match {
    case r: RiskResult      => r.provenances
    case g: RiskResultGroup => g.children.flatMap(descendantProvenances)
  }
```

The branch to add is:

```scala
    case v: ValuationResult => descendantProvenances(v.source)
```

**The elevation must state why that branch is correct, not merely that it
compiles.** The argument it has to make, and which the implementation must be
checked against, is this. ADR-003 Decision 4 requires that a portfolio's provenance be
"the union of all leaf provenances in its subtree, in child order". Under uniform
wrapping every value the mitigated fold returns is a `ValuationResult`, so a
portfolio's children are all wrappers and the existing `RiskResultGroup` branch
would recurse into values that match neither existing case. Descending through
`source` restores the walk exactly: a wrapper over a leaf has the cached
`RiskResult` as its `source`, which carries that leaf's records; a wrapper over a
portfolio has a `RiskResultGroup` as its `source`, whose children are the wrapped
children, so the recursion continues one level down per node and terminates at the
leaves. Child order is preserved because `RiskResultGroup` retains its children in
the order the fold produced them, which `ZIO.foreachPar` already fixes to
`childIds` order. Descending through `source` rather than skipping the wrapper is
what keeps the result a union over leaves; returning `Nil` for a wrapper would
silently empty the provenance of every mitigated portfolio, and that failure would
be invisible because no test asserts on a mitigated portfolio's provenance today.

The elevation must also record the two consequences that follow from this branch
existing:

- The collapsed-transformed-portfolio case disappears. Today a portfolio whose
  transform binds returns a flat `RiskResult` carrying
  `descendantProvenances(combined)` computed eagerly. Under uniform wrapping the
  wrapper keeps `source` instead, so the walk is performed on demand and the
  eager call at the portfolio arm goes away. The scaladoc above
  `descendantProvenances` describes that collapsed case and is rewritten in the
  same pass.
- `ProvenanceSpec.scala:336-337` uses
  `g.children.collect { case r: RiskResult => r.nodeId -> r.provenances }`. A
  `collect` is not exhaustiveness-checked, so it will compile and silently return
  an empty list once the children are wrappers. It must be updated with the
  production branch, not left to pass vacuously.

#### Cache interaction: none

`ValuationResult` is built strictly above the cache boundary. Only leaf content is
cached, keyed by a content hash of identity-free content; param-stage transforms
are folded in before the hash, and result-stage transforms are applied after the
cache read and never stored. The decorator is constructed from values the cache
has already returned, so no cache key, no cached value and no hash input changes.

#### Status: superseded in part; elevated in §8.18

This section records rulings, not a specification, and confers no G3 coverage of
its own. Point 1 — the mitigated value being a third case named
`ValuationResult` — is superseded by §8.17. The remaining five points stand and
are carried into the specification.

Two subsections below describe the superseded type and are kept only for the
reasoning they contain: "Constructing a `ValuationResult`" and "The sealed
hierarchy gains a third case". Neither is built. Their replacement is §8.18,
which is the implementation-grade specification for the whole sub-slice — exact
signatures, test changes, documentation sweep, ADR alignment, file inventory,
verification plan, and the two decisions that remain open.

Decision Trigger #8 below still governs the `CachedResultResolverSpec`
assertions; §8.18 writes out what replaces them.

### 8.17 The mitigated value's type — Option FB (RULED 2026-09-25)

> **Superseded as a specification by
> [`DONE-PLAN-FBF-VALUATION-TRANSPLANT.md`](../../archive/plans/DONE-PLAN-FBF-VALUATION-TRANSPLANT.md),
> which is the specification for the four valuation types.** This section is
> retained as informative material: how the work sits in the M4 epic, and the
> side effects identified while it was being specified. The shape it writes out
> — a public value holding an internal case through an `origin` field — is not
> what ships. The shipped value carries figures only and names no internal type.

**What this replaces, precisely.** §8.16 ruled six things. Five stand unchanged:
uniform wrapping in both directions (point 2), one method rather than two
(point 3), the empty case being physically the identity (point 4),
`MitigationApplicationRecord` finding its home in the `applied` field (point 5),
and the removal of `LossDistribution.flatten` (point 6). **Only point 1 is
superseded** — the mitigated value is not a third case named `ValuationResult`
inside the sealed `LossDistribution` hierarchy.

`flatten`'s removal moves from a consequence to a **precondition**: it is the
base class's sole abstract member, so the external type below cannot be concrete
until it is gone.

#### The two types

Quoting the ruling in full, because two readings of it have already been drafted
wrongly:

> LossDistribution keeps its name and its API — probOfExceedance, maxLoss,
> minLoss, the histogram, nodeId, trials — and stops being a hierarchy.
> It becomes the single concrete type every consumer takes. A new internal
> parent takes over the role it vacates: that one is sealed, it has RiskResult
> and RiskResultGroup as its cases. BUT LossDistribution becomas the type for
> the mitigated value.

Three things are settled by those words and are not to be re-derived.
`trials` keeps its name — it is named in the API `LossDistribution`
keeps. The internal parent is sealed with `RiskResult` and `RiskResultGroup` as
its cases, and takes over exactly the role `LossDistribution` vacates, which is
being their base class. And `LossDistribution` is the mitigated value, so the
three value fields live on it.

**`LossDistribution` holds a reference to the internal case, not the reverse.**
The public type is the value; the internal case says only where that value came
from and carries the one extra thing each origin has — provenance at a leaf,
children at a portfolio. No field appears twice.

```scala
// modules/server/.../simulation/LossDistribution.scala
final case class LossDistribution private (
  nodeId: NodeId,
  trials: TrialOutcomes,               // after this node's layer
  source: TrialOutcomes,                      // what that layer was applied to
  applied: List[MitigationApplicationRecord], // the layer, in precedence order
  private val origin: NodeValuation           // leaf or aggregation, plus its payload
) extends LECCurve:
  // Curve members unchanged: outcomes, nTrials, outcomeCount, maxLoss, minLoss,
  // probOfExceedance, outcomeOf, trialIds — all in terms of trials.

// same file — sealed, so the cases must share it; nothing outside names it
private[simulation] sealed trait NodeValuation

private[simulation] final case class RiskResult(
  provenances: List[NodeProvenance]
) extends NodeValuation

private[simulation] final case class RiskResultGroup(
  children: List[LossDistribution]
) extends NodeValuation
```

The value tree now recurses through `LossDistribution` itself, so the resolver
returns the public type with nothing to unwrap and no `.value` projection
anywhere.

**Why `private[simulation]` and not `private[cache]`.** A class in package
`simulation` cannot name a type private to `services.cache` — the type is not in
scope there at all. Since `LossDistribution` holds the parent, the two share a
file, and the strongest visibility available is private to the package they share.
The resolver never names the parent: it calls the two factories below.

`source` is **not** the inherent value. At a leaf it is the cached figure after
parameter-stage transforms; at a portfolio it is the combine of the children's
mitigated values. In the §8.16 worked example `Servers` has an inherent figure of
23 and a `source` of 20. The difference between a node's `trials` and its
`source` is exactly that node's own layer, which is the property the field exists
to provide; the inherent figure is recovered only by a second reading under
`Inherent`.

#### The factories derive the value; neither accepts one

```scala
object LossDistribution:

  /** A leaf's value. `source` is the cached simulation for the effective leaf,
    * so a parameter-stage mitigation is already inside it and is not in
    * `applied`. */
  def leaf(
    nodeId: NodeId,
    source: TrialOutcomes,
    provenances: List[NodeProvenance],
    applied: List[MitigationApplicationRecord],
    run: TrialOutcomes => TrialOutcomes
  ): Validation[ValidationError, LossDistribution]

  /** A portfolio's value. `source` is derived as the combine of exactly these
    * children's `trials`, so no caller can claim an aggregate its
    * children do not support. */
  def group(
    nodeId: NodeId,
    children: List[LossDistribution],
    applied: List[MitigationApplicationRecord],
    run: TrialOutcomes => TrialOutcomes
  )(using cfg: SimulationConfig): Validation[ValidationError, LossDistribution]
```

Three failure sites, separated by origin (ADR-010):

1. **Mismatched trial counts across children** — a programming error, since the
   resolver builds every child under one `SimulationConfig`. Stays a `require`
   and propagates as a defect, as today.
2. **Combine overflow** — `TrialOutcomes.combine` uses `Math.addExact` and is
   reachable from validated user data through extreme distribution parameters.
   Converted to a `ValidationError`, as today.
3. **Layer overflow** — new. Running the node's own layer can overflow
   independently of the combine, including through `scaleLosses`, which
   saturates silently today. Same conversion.

The invariant `source == combine(children.map(_.trials))` holds by
derivation: `group` computes it, so no caller can supply a different one.

#### The wire type

Nothing in either hierarchy is serialisable — no `JsonCodec`, `JsonDecoder` or
Tapir `Schema` exists for `LossDistribution` or its cases, and no DTO in
`http/responses/` references them. The boundary is structural, so `applied`
carrying full records costs the wire nothing.

**Corrected 2026-09-25 — see §8.18.** The paragraphs below originally introduced
a response record named `NodeReading` and derived its `withMitigations` from
`applied`. Both were wrong. §7.6.5 already specifies that record as
`LECNodeSeries`, with the same two fields; there is no second wire type.
`withMitigations` is not a projection of `applied` — it unions descendants and
covers both mitigation stages, while `applied` is one node's own result-stage
layer. §8.18 states the correction in full. What stands from this subsection is
the finding it rests on: nothing in either hierarchy is serialisable, so the
boundary is structural and `applied` never reaches the wire.

```scala
// modules/common/.../http/responses/AnalysisResponses.scala — as §7.6.5 writes it
final case class LECNodeSeries(
  curve: LECNodeCurve,
  withMitigations: List[MitigationId]   // empty == the inherent reading
)
object LECNodeSeries:
  given codec: JsonCodec[LECNodeSeries] = DeriveJsonCodec.gen[LECNodeSeries]
  given schema: Schema[LECNodeSeries]   = Schema.derived[LECNodeSeries]
```

The curve endpoint answers `Map[NodeId, List[LECNodeSeries]]` — no enclosing
object, no staleness or revision field (§7.6.3). The exceedance endpoint answers
one `ExceedanceSeries` per node rather than a list: a single probability has no
axis to share. `withMitigations` on both comes from `withMitigationsFor(tree,
scoped, nodeId)`, computed from resolved scopes.

#### What this settles in §7.6.12

- **Decision 2** (narrow the resolver's return type) is met differently and is
  satisfied: the return type stays `LossDistribution`, but that type now denotes
  a node's value under one selection rather than a base class with two cases.
- **Decision 9** (whether `RiskResult` and `RiskResultGroup` stop being
  consumer-facing) is **moot**. They are internal by construction:
  `private[simulation]`, reachable only through a private field of the public
  value, with no consumer anywhere.
- **Decision 10** (whether the new type belongs in the hierarchy, and its name)
  is **moot**. There is no new type. `LossDistribution` stops being a hierarchy
  and becomes the mitigated value itself.

The origin stays a two-case hierarchy permanently: a value is produced either by
simulating a leaf or by aggregating children, and the mitigated value is neither
a third origin nor a case of anything.

#### Test changes

Tests follow their subject's package, which is the convention already in force;
no test helper is introduced. A helper exposing back-door constructors would be
a hole in the guarantee above.

**The list of affected specs is in §8.18, not here.** A five-row table drafted
at this point named the specs that reference the two internal cases by type.
Enumerating the code afterwards found thirteen test files, most of them
reaching for `RiskResult` only because it was the concrete leaf case and needing
nothing but a swapped constructor call. §8.18's table is the complete one and
supersedes the draft, which is not reproduced here so there is only one list.

`domain/tree/TreeIndexSpec.scala` is unaffected — its `.children` is
`TreeIndex.children`, the persisted tree's child map, not a result group's.

#### Open decision — where `LossDistribution.merge` lives

**Restated as decision 1 of §8.18**, alongside a second decision that writing the
specification raised. §8.18's "Open decisions" is the one place the outstanding
set is listed; the statement below is kept because it is where the question was
first put.

**Goal.** `LossDistribution.merge(distributions: LossDistribution*): Map[TrialId, Loss]`
is a companion helper that reduces over `_.trials` and is called by
`RiskResultGroup`'s private constructor. Under this ruling the things being
merged are children's mitigated outcomes held on `NodeValuation`, so the
helper's signature no longer matches its only caller. It has to move or go.

**Option A — move it to the internal side**, retyped over `NodeValuation`. Keeps
one named operation for "combine these children", so the aggregation site reads
the same as it does now.
*Cost:* a second combining entry point exists alongside `TrialOutcomes.combine`,
and the file's own reasoning says the algebra belongs on `TrialOutcomes` because
node identity does not participate in combination.

**Option B — delete it** and fold directly over `TrialOutcomes.combine` at the
one call site. One combining operation in the codebase, at the layer the algebra
already lives on.
*Cost:* the aggregation site gains an explicit `reduceOption` rather than a named
call, and any test asserting on `merge` is rewritten.

**My recommendation: Option B.** The helper predates the monoid being stated on
`TrialOutcomes`, and with one caller it earns no name. Option A preserves a
reading convenience at the price of two ways to combine.

---

### 8.18 Option FB — implementation-grade elevation (2026-09-25)

> **Superseded as a specification by
> [`DONE-PLAN-FBF-VALUATION-TRANSPLANT.md`](../../archive/plans/DONE-PLAN-FBF-VALUATION-TRANSPLANT.md).**
> Retained as informative material for what it identified along the way and
> carried forward: the `recordsByNode` / `run` split, the scale-overflow fix,
> the documentation sweep list and the test blast radius. Its two open decisions
> are decisions 4 and 5 of that plan's §10 and are both ruled.

§8.17 rules the design. This section is the specification that rule authorizes
code from: exact signatures, file inventory, ADR alignment, open decisions and a
verification plan, per the Plan Quality Gate. It supersedes §8.16's
"Constructing a `ValuationResult`" and "The sealed hierarchy gains a third case"
subsections, which describe a type this ruling does not build.

**Two corrections to §8.17, found while writing this.**

1. **There is no new wire type.** §8.17 names a response record `NodeReading`.
   §7.6.5 already specifies that exact record as `LECNodeSeries` in
   `modules/common/src/main/scala/com/risquanter/register/http/responses/AnalysisResponses.scala`,
   with the same two fields and the same meaning, and §7.6.3, §7.6.5, §7.6.11
   and the browser call site all name it. `NodeReading` is a second name for it
   and is withdrawn; `LECNodeSeries` and `ExceedanceSeries` stand unchanged.
   The inventory bullet
   `modules/common/src/main/scala/com/risquanter/register/http/responses/NodeReading.scala`
   therefore names a file this plan does not create. An extra bullet grants
   scope that is never exercised rather than causing a denial, so nothing is
   blocked by it; it is recorded here so it is not mistaken later for a file
   somebody forgot to write.

2. **`withMitigations` is not a projection of `applied`.** §8.17 writes
   `withMitigations = value.applied.map(_.mitigationId)`. That contradicts
   §8.16 point 5 and §7.6.5, and it is wrong twice over. `applied` is one node's
   own layer, so the projection would drop every mitigation applied at a
   descendant, while the ruled reading of `withMitigations` unions descendants.
   `applied` also holds result-stage records only, so the projection would drop
   every parameter-stage mitigation, which shapes a leaf's figure through the
   effective tree and belongs in the answer. `withMitigations` continues to come
   from `withMitigationsFor(tree, scoped, nodeId)` exactly as §7.6.5 writes it,
   computed from resolved scopes and independent of this ruling. `applied` never
   reaches the wire.

3. **The second field is `source`, the name §8.16 gave it.** Drafts of §8.17 and
   §8.18 spelled it `preLayerOutcomes`. That was an unauthorized rename of a
   field that already had a name, and it is reverted throughout. The quantity is
   unchanged: in the worked example `Servers` has an inherent figure of 23, a
   `source` of 20 and a `trials` of 18. What FB changes is the field's
   *type*, not its name — §8.16 held a whole `LossDistribution` there, FB holds
   a `TrialOutcomes`.

**Names this section introduces, listed rather than slipped in.** Every one is
open to review. `MitigationApplication.resultTransformFor(nodeId, scoped)`
becomes `run(applied, outcomes)` — not a pure rename, since the parameters change
from a node plus the whole scope map to that node's records, which is what
removes the possibility of the records and the transform disagreeing. The new
functions are `MitigationApplication.recordsByNode`, `LossDistribution.leaf` and
`LossDistribution.group`. None of these is a coinage: `run(records, outcomes)`
and `recordsFor(node)` are the reasoning document's own construction algorithm
(§8.3), and "layer" is its word for what `applied` holds ("the 2 removed at that
step is Servers' own policy doing its work, and it is called the **layer** at
Servers", §4.2).

**Preconditions, in order.** Neither is part of this change and both are green
before it starts.

1. `LossDistribution.flatten` is deleted (§7.6.12 decision 4): the abstract
   member, the two overrides, and the two sites in
   `modules/server/src/test/scala/com/risquanter/register/simulation/LossDistributionSpec.scala`
   (lines 169 and 210). It is the base class's only abstract member, so the
   external type cannot become concrete until it is gone.
2. The move of the hierarchy to `server` (§7.6.12 decision 8) has landed. The
   file is
   `modules/server/src/main/scala/com/risquanter/register/simulation/LossDistribution.scala`;
   the inventory's `modules/common/.../domain/data/LossDistribution.scala`
   bullet is the pre-move path and grants nothing.

#### Exact signatures

**`modules/server/src/main/scala/com/risquanter/register/simulation/LossDistribution.scala`.**
`TrialOutcomes`, its companion and the `LECCurve` trait are untouched. The
`sealed abstract class` and its two subclasses are replaced by one concrete
type. Members that were `final` on the base class lose the modifier, which a
`final case class` makes redundant; their bodies are unchanged.

```scala
/** One node's loss distribution under one mitigation selection.
  *
  * `trials` is the figure after this node's own layer of result-stage
  * mitigations. `source` is the figure that layer was applied to: at
  * a leaf the cached simulation output, which already carries any
  * parameter-stage mitigation because those are folded into the tree before its
  * content hash is computed; at a portfolio the combine of the children's
  * mitigated values.
  *
  * `source` is not the inherent figure. A node with a mitigated
  * descendant and no layer of its own carries `trials eq
  * source`, and neither equals what the same node carries under
  * `MitigationSelection.Inherent`. The inherent figure is a second reading,
  * never a field.
  *
  * `applied` is this node's own layer in precedence order, and is empty exactly
  * when the layer is. It does not cross the wire: a response names the
  * mitigations that shaped each reading, and the client already holds each
  * mitigation's spec and resolved scope from the tree read.
  */
final case class LossDistribution private (
  nodeId: NodeId,
  trials: TrialOutcomes,
  source: TrialOutcomes,
  applied: List[MitigationApplicationRecord],
  private val origin: NodeValuation
) extends LECCurve {

  /** Sparse trial→loss map (delegates to the embedded TrialOutcomes) */
  def outcomes: Map[TrialId, Loss] = trials.outcomes

  override def nTrials: Int = trials.nTrials

  /** Frequency distribution of loss amounts (histogram view) */
  lazy val outcomeCount: TreeMap[Loss, Int] =
    TreeMap.from(outcomes.values.groupMapReduce(x => x)(_ => 1)(_ + _))(using Ord[Loss].toScala)

  override lazy val maxLoss: Loss =
    if (outcomeCount.isEmpty) 0L else outcomeCount.keys.max(using Ord[Loss].toScala)

  override lazy val minLoss: Loss =
    if (outcomeCount.isEmpty) 0L else outcomeCount.keys.min(using Ord[Loss].toScala)

  override def probOfExceedance(threshold: Loss): Double = {
    val exceedingCount = outcomeCount.rangeFrom(threshold).values.sum
    exceedingCount.toDouble / nTrials.toDouble
  }

  /** Get outcome for specific trial (0 if not present) */
  def outcomeOf(trial: TrialId): Loss = trials.outcomeOf(trial)

  /** All trial IDs with non-zero outcomes */
  def trialIds(): Set[TrialId] = trials.trialIds
}
```

The internal parent, in the same file because the trait is sealed:

```scala
/** Where a value came from, and the one thing that origin carries beyond the
  * value itself. Sealed, so the cases live in this file; package-private, so
  * nothing outside `simulation` names it. `LossDistribution` is the value —
  * this hierarchy never repeats a field of it.
  */
private[simulation] sealed trait NodeValuation

private[simulation] final case class RiskResult(
  provenances: List[NodeProvenance]
) extends NodeValuation

private[simulation] final case class RiskResultGroup(
  children: List[LossDistribution]
) extends NodeValuation
```

The companion. The primary constructor is private, so these are the only ways a
value comes to exist, and each derives what it stores.

```scala
object LossDistribution {

  /** A leaf's value.
    *
    * `source` is the cached simulation output for the effective leaf, so any
    * parameter-stage mitigation is already inside it and is not part of
    * `applied`. */
  def leaf(
    nodeId: NodeId,
    source: TrialOutcomes,
    provenances: List[NodeProvenance],
    applied: List[MitigationApplicationRecord],
    run: TrialOutcomes => TrialOutcomes
  ): Validation[ValidationError, LossDistribution] =
    build(nodeId, source, applied, run, RiskResult(provenances))

  /** A portfolio's value.
    *
    * `source` is derived here as the combine of exactly these children's
    * `trials`, so no caller can claim an aggregate its children do not
    * support. Children at differing trial counts is a programming error — the
    * resolver builds them all under one `SimulationConfig` — and propagates as
    * a defect. */
  def group(
    nodeId: NodeId,
    children: List[LossDistribution],
    applied: List[MitigationApplicationRecord],
    run: TrialOutcomes => TrialOutcomes
  )(using cfg: SimulationConfig): Validation[ValidationError, LossDistribution] = {
    require(
      children.isEmpty || children.map(_.nTrials).distinct.sizeIs == 1,
      s"Cannot aggregate distributions with different trial counts: ${children.map(_.nTrials).mkString(", ")}"
    )
    try {
      val source = children.map(_.trials)
        .reduceOption(TrialOutcomes.combine)
        .getOrElse(TrialOutcomes.empty)
      build(nodeId, source, applied, run, RiskResultGroup(children))
    } catch { case _: ArithmeticException => Validation.fail(overflow(nodeId)) }
  }

  /** The value at one node: `applied` run over `source`.
    *
    * `run` is the layer's composed transform. It arrives as a function rather
    * than being derived here because interpreting a `MitigationSpec` belongs to
    * the mitigation package and this file does not depend on it; both callers
    * above take it from the same `applied` they pass.
    *
    * An empty layer short-circuits, which is what makes "the identity returns
    * the same reference" a fact rather than a rule `run` has to honour.
    *
    * Two arithmetic failures are converted here and neither escapes as an
    * exception (ADR-010, ADR-033 §3): a scale factor that takes a loss past
    * `Long.MaxValue`, and a deductible-and-cap pipeline that overflows. */
  private def build(
    nodeId: NodeId,
    source: TrialOutcomes,
    applied: List[MitigationApplicationRecord],
    run: TrialOutcomes => TrialOutcomes,
    origin: NodeValuation
  ): Validation[ValidationError, LossDistribution] =
    if (applied.isEmpty) Validation.succeed(LossDistribution(nodeId, source, source, Nil, origin))
    else
      try Validation.succeed(LossDistribution(nodeId, run(source), source, applied, origin))
      catch { case _: ArithmeticException => Validation.fail(overflow(nodeId)) }

  private def overflow(nodeId: NodeId): ValidationError =
    ValidationError(
      field   = s"mitigatedResult.${nodeId.value}",
      code    = ValidationErrorCode.CONSTRAINT_VIOLATION,
      message = ValidationMessages.aggregatedLossOverflow
    )

  /** Value equality over the reading: the node, its figure, and — subject to
    * the second open decision below — the layer that produced it. `source` and
    * `origin` are excluded as derivable context rather than the value. */
  given Equal[LossDistribution] = ???

  /** Human-readable representation */
  given Debug[LossDistribution] = Debug.make { d =>
    s"LossDistribution(${d.nodeId}, ${d.outcomes.size} outcomes, ${d.nTrials} trials, " +
    s"max=${d.maxLoss}, ${d.applied.size} applied)"
  }
}
```

Tests and the mitigation-free path build a value with `leaf(id, outcomes, Nil,
Nil, identity)`; the short-circuit makes the `run` argument unreachable in that
case, so the identity function is not a claim about anything.

`LossDistribution.merge` is absent from the listing above; its fate is the first
open decision at the end of this section.

**`modules/server/src/main/scala/com/risquanter/register/mitigation/RiskResultTransform.scala` — the C1 fix.**
`scaleLosses` narrows `loss * factor` with `.toLong`, and a `Double` out of
`Long`'s range saturates at `Long.MaxValue` instead of throwing, so an
over-scaled loss is presented as a real figure. Ruled 2026-09-15 to be fixed
inside this sub-slice, with a test pinning it as a required deliverable
(`docs/scratch/ADR-REVIEW-2026-09-15.md` C1). The other three transforms are
safe: `applyDeductible` subtracts non-negative values and floors at zero,
`capLosses` takes a minimum, `insurancePolicy` composes those two.

```scala
  def scaleLosses(factor: NonNegativeDouble): RiskResultTransform = RiskResultTransform { to =>
    val scaled = to.outcomes.map { case (trial, loss) =>
      val product = loss * factor
      // Double→Long narrowing saturates silently at Long.MaxValue. Throw the way
      // TrialOutcomes.combine does; LossDistribution converts it (ADR-033 §3).
      if (product.isNaN || product >= Long.MaxValue.toDouble)
        throw new ArithmeticException(s"scaled loss overflow: $loss * $factor")
      trial -> product.toLong
    }.filter(_._2 > 0)

    to.copy(outcomes = scaled)
  }
```

The bound is conservative: doubles lose integer precision near 2^63, so `>=`
rejects a narrow band that would in fact have narrowed correctly rather than
admitting one that would not. `RiskResultTransform` keeps its total shape; the
conversion boundary is `LossDistribution`, exactly as `RiskResultGroup.create`
is the boundary for `TrialOutcomes.combine` today.

**One deliberate behaviour change inside `LossDistribution.group`** (Decision
Trigger #5, recorded here rather than escalated separately because it is this
section's own subject). The present code writes the aggregate as
`TrialOutcomes(cfg.defaultNTrials, LossDistribution.merge(results*))`, which
stamps the configured trial count onto the aggregate regardless of what the
children carry. The replacement reduces with `TrialOutcomes.combine`, which
carries the children's own trial count through. The two agree whenever the
`require` above holds and the children were built under the same config, which
is every production path. They disagree in a test that builds children at one
trial count under a config naming another: today the group reports the config's
count over the children's data, and after this change it reports the children's.
The new behaviour is the correct one — `nTrials` is the denominator of
`probOfExceedance`, so reporting a count the data does not have makes every
probability from that value wrong — and no production path reaches the
difference.

**`modules/server/src/main/scala/com/risquanter/register/mitigation/MitigationApplication.scala`.**
Two functions change. `resultTransformFor(nodeId, scoped)` loses its only
production caller and is replaced by a function over a layer, so that the
records and the transform are always read off the same list.

```scala
  /** One record per **result-stage** mitigation scoping each node, in
    * precedence order — the layer that node's own valuation applies.
    *
    * This is the per-node counterpart of `applicationRecords`, which answers a
    * whole-tree question and does not filter by stage. Parameter-stage
    * transforms are folded into the effective tree before the content hash is
    * computed, so they shape the figure the layer is applied to and are never
    * part of the layer. Each record's `resolvedScope` is that mitigation's
    * whole node set under this tree version and selection, which is what makes
    * one reading explainable without a second lookup.
    */
  def recordsByNode(
    scoped: Map[NodeId, List[Mitigation]]
  ): Map[NodeId, List[MitigationApplicationRecord]] = {
    val perNode: Map[NodeId, List[Mitigation]] =
      scoped.view
        .mapValues(_.collect { case m @ Mitigation(_, _, _, _: MitigationSpec.ResultStage, _) => m })
        .filter(_._2.nonEmpty)
        .toMap

    val scopeOf: Map[MitigationId, Set[NodeId]] =
      perNode.toList
        .flatMap { case (nodeId, ms) => ms.map(_.id -> nodeId) }
        .groupMap(_._1)(_._2)
        .view.mapValues(_.toSet).toMap

    perNode.view.mapValues(_.map(m =>
      MitigationApplicationRecord(m.id, m.spec, scopeOf.getOrElse(m.id, Set.empty), m.precedence)
    )).toMap
  }

  /** The composed transform of one node's layer, applied. Every record a layer
    * holds is result-stage by construction, so an empty layer composes to
    * nothing and this returns the same reference it was given — the identity
    * must not rebuild the outcome map, or every untransformed node allocates a
    * second copy of it. */
  def run(applied: List[MitigationApplicationRecord], outcomes: TrialOutcomes): TrialOutcomes =
    applied
      .collect { case MitigationApplicationRecord(_, MitigationSpec.ResultStage(pipeline), _, _) => pipeline }
      .map(ResultTransformInterpreter.toTransform)
      .reduceOption(_.andThen(_))
      .fold(outcomes)(_.run(outcomes))
```

Both names are the reasoning document's own, from its construction algorithm in
§8.3: `recordsFor(node)` and `run(records, outcomes)`. `recordsByNode` is that
`recordsFor` computed once for the whole tree rather than per node, because the
`resolvedScope` on each record needs the tree-wide inversion.

`scoped` already returns each node's mitigations in precedence order, so
`recordsByNode` preserves that order by filtering rather than re-sorting.
`applicationRecords` keeps its current shape, its current caller and its current
tests.

**`modules/server/src/main/scala/com/risquanter/register/services/cache/CachedResultResolverLive.scala`.**
The recursion keeps returning `LossDistribution` and loses both transform
branches and the collapse. `ensureCached` and `ensureCachedAll` keep their
signatures and return the fold's answer directly — there is nothing to unwrap.

Both compute `records` where they compute `scoped` today:

```scala
        records    = MitigationApplication.recordsByNode(
                       MitigationApplication.scoped(tree, selection, resolvedScopes))
```

```scala
  private def distributionForId(
    tree: RiskTree,
    hashes: Map[NodeId, ContentHash],
    cache: ContentCache,
    nodeId: NodeId,
    seedEntityId: SeedEntityId.SeedEntityId,
    records: Map[NodeId, List[MitigationApplicationRecord]]
  ): Task[LossDistribution]

  private def distributionOf(
    tree: RiskTree,
    hashes: Map[NodeId, ContentHash],
    cache: ContentCache,
    node: RiskNode,
    seedEntityId: SeedEntityId.SeedEntityId,
    records: Map[NodeId, List[MitigationApplicationRecord]]
  ): Task[LossDistribution] =
    node match {
      case leaf: RiskLeaf =>
        for {
          raw     <- rawLeafResult(hashes, cache, leaf, seedEntityId)
          applied  = records.getOrElse(leaf.id, Nil)
          result  <- fromValidation(LossDistribution.leaf(
                       leaf.id, raw._1, List(raw._2), applied, MitigationApplication.run(applied, _)))
        } yield result

      case portfolio: RiskPortfolio =>
        for {
          childResults <- ZIO.foreachPar(portfolio.childIds.toList) { childId => /* unchanged */ }
          _            <- ZIO.when(childResults.isEmpty) { /* unchanged EMPTY_COLLECTION failure */ }
          applied       = records.getOrElse(portfolio.id, Nil)
          group        <- fromValidation(LossDistribution.group(
                            portfolio.id, childResults, applied, MitigationApplication.run(applied, _)))
        } yield group
    }

  private def fromValidation[A](v: Validation[ValidationError, A]): Task[A] =
    ZIO.fromEither(v.toEither).mapError(errs => ValidationFailed(errs.toList))

  private def rawLeafResult(
    hashes: Map[NodeId, ContentHash],
    cache: ContentCache,
    leaf: RiskLeaf,
    seedEntityId: SeedEntityId.SeedEntityId
  ): Task[(TrialOutcomes, NodeProvenance)]

  private def simulateLeaf(
    cache: ContentCache,
    key: ContentHash,
    leaf: RiskLeaf,
    seedEntityId: SeedEntityId.SeedEntityId
  ): Task[(TrialOutcomes, NodeProvenance)]
```

`rawLeafResult` and `simulateLeaf` stop attaching node identity, because
`LossDistribution.leaf` now does it; their bodies lose the
`RiskResult.fromTrialOutcomes` wrappers at the three sites and return the pair
the cache already holds. `RiskResult.fromTrialOutcomes` goes with them. Inside
`simulateLeaf` the local `trials` holds a `Map[TrialId, Loss]` and is renamed
`losses`, so that `trials` is not two things one line apart:

```scala
        losses <- Simulator.performTrials(sampler, nTrials, parallelism)
        trials  = TrialOutcomes(nTrials, losses)
        _      <- cache.put(key, LeafSimResult(trials, provenance))
```

**The portfolio collapse disappears, and that is a behaviour improvement worth
naming.** Today a result-stage mitigation binding at a portfolio cannot be
expressed as a group, because the group's constructor pins its aggregate to the
combine of its children; the code therefore rebuilds the node as a flat
`RiskResult` and discards the child structure. Under this ruling the aggregate
claim sits on `source`, which the transform does not touch, so a transformed
portfolio keeps a `RiskResultGroup` origin with its children intact.

`descendantProvenances` was called only from the collapse branch and is deleted
with it. Provenance now lives behind `origin`, which is private, so nothing
reads it — nothing in production does today either.
[`PLAN-PROVENANCE-ENDPOINT.md`](PLAN-PROVENANCE-ENDPOINT.md) will need a public
accessor on `LossDistribution` when it is built; that is a one-line addition to
this file and a note belongs in that plan when it is next opened.

**Production files that do not change, and why.** `LECGenerator`,
`RiskTreeKnowledgeBase`, `QueryServiceLive` and `RiskTreeServiceLive` all read
their `LossDistribution` values through members that were `final` on the base
class and are ordinary members of the case class now — `outcomeCount`,
`nTrials`, `probOfExceedance`, `maxLoss`, `minLoss`, `outcomes`. None of them
names a subtype. The resolver trait's two signatures are unchanged, which is
§7.6.12 decision 2 satisfied by the type rather than by a signature edit. §7.6.5
was written against `Task[LossDistribution]` and
`Task[Map[NodeId, LossDistribution]]`; those are still the signatures, so every
line of slice 1 stands as written, and the caveat in its "Reasoning source"
paragraph — that its signatures predate the ruling and hold only because
`ValuationResult` would have been a `LossDistribution` — is retired.

#### Test changes

Thirteen test files name one of these types. The blast radius is wide and
shallow: most of them want a value with given outcomes and reach for
`RiskResult` only because it was the concrete leaf case, so they swap one
constructor call. Because the whole hierarchy stays in `simulation`, **only
`ProvenanceSpec` moves**, and it was misfiled before this change.

No test helper with back-door constructors is introduced. One would be a hole in
the guarantee that an aggregate cannot be claimed without its children.

| File | Change |
|---|---|
| `modules/server/src/test/scala/com/risquanter/register/simulation/LossDistributionSpec.scala` | Stays where it is — the whole hierarchy is in `simulation`, so nothing has to move. Every `RiskResult(id, outcomes, Nil)` becomes `LossDistribution.leaf(id, outcomes, Nil, Nil, identity)` and every `RiskResultGroup` site becomes `LossDistribution.group(...)`; `RiskResult.empty(id)` becomes `leaf(id, Map.empty, Nil, Nil, identity)`. The `Equal` cases follow the second decision below, the `merge` suite the first. Gains the new guarantees listed under this table. |
| `modules/server/src/test/scala/com/risquanter/register/simulation/PreludeOrdUsageSpec.scala` | Stays. Both suites swap their constructors the same way; neither moves. |
| `modules/server/src/test/scala/com/risquanter/register/domain/data/ProvenanceSpec.scala` | Its two structural sites — `case r: RiskResult` at line 45 and `case g: RiskResultGroup` at line 336 — walk a hierarchy that no longer exists and cannot be named from `domain.data`. Both are rewritten against the public value, and the spec relocates to `modules/server/src/test/scala/com/risquanter/register/simulation/ProvenanceSpec.scala` with the type it exercises. It is misfiled today independently of this ruling: its subject is provenance capture through `CachedResultResolver`, its imports are the resolver and the hierarchy, and its package is `domain.data`. **Provenance is behind `private val origin` after this change**, so whatever these two sites need becomes the first caller of the public accessor `PLAN-PROVENANCE-ENDPOINT.md` will add; if the accessor is not written here, the spec's provenance-by-node assertions have nothing to read and the two sites are deleted rather than rewritten. Which of the two is decision 2 below. |
| `modules/server/src/test/scala/com/risquanter/register/services/cache/CachedResultResolverSpec.scala` | No move. Its three type-name assertions are rewritten under §8.16's Decision Trigger #8, and one of them inverts: the assertion at line 462 that a mitigated portfolio read is a flat `RiskResult` becomes the assertion that it is still a group. The rewritten properties are listed below this table. |
| `modules/server/src/test/scala/com/risquanter/register/simulation/LECGeneratorSpec.scala` | Swap `RiskResult(id, outcomes, Nil)` for `LossDistribution.leaf(id, outcomes, Nil, Nil, identity)` throughout; `Map.empty[String, RiskResult]` becomes `Map.empty[String, LossDistribution]`. |
| `modules/server/src/test/scala/com/risquanter/register/testutil/RiskResultTestSupport.scala` | `identityFor` returns `LossDistribution`. Nothing here builds a group, so the file neither splits nor moves. Its name no longer describes its contents; renaming it is a separate hygiene change and is not folded in. |
| `modules/server/src/test/scala/com/risquanter/register/services/helper/SimulatorSpec.scala` | Two local helpers swap the constructor. |
| `modules/server/src/test/scala/com/risquanter/register/services/QueryServiceLiveSpec.scala` | `flat` returns `LossDistribution`; the `widen` helper is deleted, because the map no longer needs widening to a base type. |
| `modules/server/src/test/scala/com/risquanter/register/foladapter/BinderIntegrationSpec.scala` | Swap the constructor; the `(v: LossDistribution)` ascriptions are deleted for the same reason. |
| `modules/server/src/test/scala/com/risquanter/register/foladapter/RiskTreeKnowledgeBaseSpec.scala` | Same. |
| `modules/server/src/test/scala/com/risquanter/register/services/pipeline/InvalidationHandlerSpec.scala` | Remove the unused `RiskResult` import. It is dead today. |
| `modules/server/src/test/scala/com/risquanter/register/mitigation/MitigationApplicationSpec.scala` | The `resultTransformFor` suite is rewritten against `run`, and a `recordsByNode` suite is added: a parameter-stage mitigation produces no record; a node with two result-stage mitigations gets both in precedence order; each record's `resolvedScope` holds every node that mitigation reaches, not only the one whose layer it is on; `run(Nil, outcomes)` returns the same reference. The `applicationRecords` suite is untouched. |
| `modules/server/src/test/scala/com/risquanter/register/mitigation/RiskResultTransformSpec.scala` | Gains the C1 test, a required deliverable of that ruling: a scale factor that takes a loss past `Long.MaxValue` raises `ArithmeticException` instead of saturating, and the same case reaches a caller as a `CONSTRAINT_VIOLATION` through `LossDistribution`. |

What `LossDistributionSpec` gains, because the derived factories newly guarantee
it: `source` equals the combine of the children's `trials`; an empty
`applied` yields `trials eq source`; a non-empty one leaves `source` at
the combine while `trials` differs; a combine that overflows and a layer
that overflows each fail with `CONSTRAINT_VIOLATION` rather than throwing;
children at different trial counts still throw.

The rewritten `CachedResultResolverSpec` assertions, which are the only shipped
assertions this change alters:

- An un-mitigated portfolio read carries an empty `applied` and
  `trials eq source`, replacing "is a `RiskResultGroup`".
- A portfolio read under a selection that binds a transform at the root carries
  that mitigation's record in `applied`, and its `trials` differs from
  its `source`, replacing "is a flat `RiskResult`".
- A portfolio read under a selection that binds only below the root carries an
  empty `applied` at the root, `trials eq source` there, and a
  root figure that differs from the un-mitigated one. This is the case the old
  type-name assertions could not express at all, and it is the property that
  makes `source` distinct from the inherent figure.

#### Documentation sweep

Comments naming the two subtypes as though they were the consumer-facing shape
are updated in the same pass:

- `modules/common/src/main/scala/com/risquanter/register/domain/data/Provenance.scala` — the header at lines 17 and 29–30 describes provenance as read off `RiskResult.provenances` and by walking `RiskResultGroup.children`. Both are internal to `services.cache` after this change.
- `modules/common/src/main/scala/com/risquanter/register/domain/data/LEC.scala` — lines 34 and 37 name `RiskResult`.
- `modules/common/src/main/scala/com/risquanter/register/domain/data/Mitigation.scala` — `MitigationApplicationRecord`'s header says it "sits on the valuation the mitigated fold produces"; the type it sits on now has a name.
- `modules/server/src/main/scala/com/risquanter/register/simulation/LECGenerator.scala` — lines 275 and 336 name `RiskResult`.
- `modules/server/src/main/scala/com/risquanter/register/services/cache/CachedResultResolver.scala` — line 10, and the pipeline description at lines 28–35, which describes the leaf transform edge and the portfolio collapse this change removes.
- `modules/server/src/main/scala/com/risquanter/register/services/helper/Simulator.scala` — line 126.
- `modules/app/src/main/scala/app/components/LECSpecBuilder.scala` — line 404.

`docs/dev/decision-records/ADR-009` enumerates the two subtypes and gives their
file paths. It is already slated for amendment in slice 5 (§7.6.9) for the
path change; this section adds the subtype enumeration to what that amendment
covers.

#### ADR alignment

- **ADR-001 (validate once at the boundary; smart constructors).** Compliant and strengthened. Every construction path returns `Validation`, the primary constructor is private, and no function here takes a raw primitive carrying a domain value. This is also the answer to `ADR-REVIEW-2026-09-15` C2, which found the §8.16 type had no construction gate at all. `LECNodeSeries` stays the boundary type; nothing here gains a codec or a schema.
- **ADR-003 (seed identity and provenance).** Amended in slice 5, and this change adds to what that amendment covers. §3 publishes `group.children.collect { case r: RiskResult => r.nodeId -> r.provenances }` as the provenance derivation. After this change `RiskResult` is `private[simulation]` and carries no `nodeId`, so the snippet does not compile anywhere outside one package — an ADR publishing uncompilable code, which upgrades `ADR-REVIEW-2026-09-15` D4 from cosmetic to required. The Implementation table's `includeProvenance` row is separately false (D3).
- **ADR-009 (result hierarchy and drill-down).** Compliant, and the transformed-portfolio collapse that discarded child structure is removed. §2 enumerates exactly two subtypes and the Implementation table names them with file paths; both are stale after this change and are amended in slice 5. ADR-009 §5 carries the same uncompilable snippet as ADR-003 §3.
- **ADR-010 (errors are values; failures separated by origin).** Compliant. Three failure sites, two converted to `ValidationError` and one left to propagate as a defect, each with its reason stated at the site.
- **ADR-015 (cache-aside, content-addressed).** No change. Only leaf content is cached, keyed by a hash of identity-free content; nothing here reaches a cache key, a cached value, or a hash input.
- **ADR-018 (nominal ID wrappers).** No change; `NodeId` is carried as before.
- **ADR-033 (narrowest sound catch).** Compliant. Both catches name `ArithmeticException`, the exception `Math.addExact` is documented to raise.
- **ADR-034 (what is stored versus what is applied).** Compliant. Result-stage transforms are still applied at the read edge and never stored; the layer records travel on the in-memory value and never on the wire.
- **ADR-035 (exhaustiveness).** The sealed hierarchy moves rather than disappearing: `NodeValuation` is sealed in the same file as its cases, so a third origin would still be a compile error wherever it is matched. `LossDistribution` stops being sealed because it stops having cases; `ADR-REVIEW-2026-09-15` A1, which asked for a third branch in `descendantProvenances`, is moot — there is no third case and that function is deleted.

#### File inventory

**One amendment is required**, for the transform file the C1 fix touches.
Everything else this section edits is already a bullet in
[`PLAN-RISKTRANSFORM-INVENTORY.md`](PLAN-RISKTRANSFORM-INVENTORY.md).

Production: `simulation/LossDistribution.scala` (the internal parent lives in
this file, so no new production file is created),
`mitigation/MitigationApplication.scala`,
`mitigation/RiskResultTransform.scala` — **not a bullet today**,
`services/cache/CachedResultResolverLive.scala`, and — comment changes only —
`services/cache/CachedResultResolver.scala`, `simulation/LECGenerator.scala`,
`services/helper/Simulator.scala`, `domain/data/Provenance.scala`,
`domain/data/LEC.scala`, `domain/data/Mitigation.scala`,
`app/components/LECSpecBuilder.scala`.

Tests: the files in the table above. The hook authorises a module's test tree
whenever the plan lists any file under that module's `src/main`, which this plan
does many times over for `server`, so no test path needs a bullet of its own.

Three inventory bullets are stale and grant nothing; none of them blocks this
change.
`modules/common/src/main/scala/com/risquanter/register/domain/data/LossDistribution.scala`
and
`modules/common/src/test/scala/com/risquanter/register/domain/PreludeOrdUsageSpec.scala`
are pre-move paths, superseded by the `server` locations used throughout this
section. Two bullets from the last amendment name files this plan no longer
creates: `.../http/responses/NodeReading.scala` (the wire type is
`LECNodeSeries`, per the correction at the top of this section) and
`.../services/cache/NodeValuation.scala` (the internal parent lives beside
`LossDistribution`, not in the cache package).

#### Verification plan

The complete run, all four tiers, green before this is reported done:

```
sbt 'commonJVM/test; server/test'
sbt app/test
docker ps -a --filter name=register_it_ --format '{{.ID}}' | xargs -r docker rm -f; docker network ls --filter name=register_it_ --format '{{.ID}}' | xargs -r docker network rm
sbt 'serverIt/test'
```

The leaked-network cleanup is a mandatory pre-step for the integration tier, not
crash recovery. This change alters server behaviour in one observable way — a
transformed portfolio keeps its children — so the BATS fast gate
(`run_bats tests/bats/suite-c-in-memory.bats`, invoked as the register-dev skill
defines it) runs as well. It lands with a PATCH bump in `build.sbt`, mirrored
into `.env` and `.env.irmin`.

Two properties are checked by hand once, because no test states them directly:
that `sbt compile` reports zero warnings, and that an unmitigated read still
allocates one outcome map per node rather than two, which
the empty-layer short-circuit in `build` passing one reference twice is what
guarantees.

#### Open decisions

**1. Where `LossDistribution.merge` lives.** Carried unchanged from §8.17 and
restated here so the set sits in one place.

`merge(distributions: LossDistribution*): Map[TrialId, Loss]` is a companion
helper that reduces over `_.trials`. Its only caller is
`RiskResultGroup`'s private constructor, and under this ruling the things being
combined are children's mitigated outcomes held on `NodeValuation`, so the
helper's signature no longer matches its call site. It has to move or go.

*Option A — move it to the internal side*, retyped over `NodeValuation`. Keeps
one named operation for "combine these children", so the aggregation site reads
as it does now. Cost: a second combining entry point exists beside
`TrialOutcomes.combine`, and `LossDistribution.scala`'s own header says the
algebra belongs on `TrialOutcomes` because node identity does not participate in
combination.

*Option B — delete it* and fold over `TrialOutcomes.combine` at the one call
site, which is what `RiskResultGroup.create` above is written to do. One
combining operation in the codebase, at the layer the algebra already lives on.
Cost: the aggregation site reads `reduceOption(TrialOutcomes.combine)` rather
than a named call, and the `LossDistributionSpec` sites that exercise `merge`
are rewritten against `TrialOutcomes.combine` — the same laws, one level down.

**My recommendation: Option B.** The helper predates the monoid being stated on
`TrialOutcomes`, and with one caller it earns no name. Option A preserves a
reading convenience at the price of two ways to combine. The signatures above
are written for B; A changes `RiskResultGroup.create`'s body and nothing else.

**2. Whether `LossDistribution` exposes its origin.** Opened by this direction:
provenance and children now sit behind `private val origin`, so nothing outside
the file can read either.

Nothing in production reads them today, and the collapse that used
`descendantProvenances` is gone, so the private field is sufficient for
everything this plan ships. But `ProvenanceSpec` reads provenance by node, and
[`PLAN-PROVENANCE-ENDPOINT.md`](PLAN-PROVENANCE-ENDPOINT.md) will need it.

*Option A — keep `origin` fully private.* Smallest surface. `ProvenanceSpec`'s
two structural assertions are deleted rather than rewritten, and the provenance
endpoint adds the accessor when it is built.

*Option B — add `def provenances: List[NodeProvenance]` and
`def children: List[LossDistribution]` now*, each reading `origin` and returning
empty for the other case. `ProvenanceSpec` keeps its coverage, the provenance
endpoint has what it needs, and the reasoning document's §8.4 property — that a
descendant's cap is "visible inside `source`'s children" — survives, which it
does not under A.

**My recommendation: Option B.** Deleting test coverage to keep a field private
trades something real for something notional, and the accessors are two lines
that expose only what the fold already computed.

**3. What `Equal[LossDistribution]` compares.** New, and it has to be answered
because the instance exists today and its subject is changing.

The present `Equal[RiskResult]` compares `outcomes`, `nTrials` and `nodeId`, and
its header says provenance is excluded because it is an audit trail rather than
part of the value. Under this ruling provenance is not a field of this type at
all, so that exclusion is automatic — but two new fields arrive, and the
question is whether the layer is part of what makes two readings the same value.

The case that decides it is a mitigation that changes nothing. `ScaleLosses(1.0)`,
`ApplyDeductible(0)` and `FilterBelowThreshold(0)` are all authorable today, and
§8.16 point 2 rules that wrapping does not depend on whether a transform moved
the numbers. So one node can carry identical outcomes under two different
readings: one inherent, one mitigated by a no-op.

*Option A — keep the present law:* `nodeId`, `outcomes` and `nTrials`. The
relation continues to mean "the same computed figure for the same node", which
is what the existing assertions use it for — determinism of the simulation and
of the cache. The no-op-mitigated reading and the inherent reading compare equal.
Cost: the type now denotes a reading rather than a figure, and under this law
two different readings are the same value.

*Option B — add the layer:* `nodeId`, `outcomes`, `nTrials` and
`applied.map(_.mitigationId)`. Two readings are the same value only when the
same mitigations produced them, so the no-op case separates. Cost: the relation
stops being usable as a plain "did the simulation produce the same numbers"
check, which is exactly what the four existing assertions in
`LossDistributionSpec` use it for; each would compare `outcomes` directly
instead.

**My recommendation: Option B.** The type's meaning changed under this ruling —
it is a node's value under one selection, and the selection is half of what it
says. An equality that ignores the half the type was reshaped to carry will read
as a defect the first time someone compares an inherent reading with a mitigated
one. The four assertions it costs are one line each. Option A is defensible if
`Equal` is understood as a statement about the simulation rather than about the
reading, which is what it was before this change; that reading is why this is a
decision rather than a determination.

---

### 8.19 M2 slice 6 — the merge invariant guards and the revert repair path — implementation-grade (2026-10-03, decisions ruled 2026-10-04)

**Scope.** Six changes, shipped together. The first three are the whole of
M2-D3b plus the repair path mechanism B depends on; the rest follow from
rulings and a direction this elevation produced.

1. **The pre-merge name scan.** This is mechanism A of M2-D3b: before the merge
   runs, compute the node set the merge would produce from the blobs the
   conflict scan already fetched, and refuse with the duplicated names when two
   nodes of one tree would share a name.
2. **The post-merge invariant guard.** This is mechanism B of M2-D3b, in the
   shape ruled on 2026-10-02: after a merge commit lands on main, read every
   tree in the workspace at the new head through `RiskTree.fromNodes`. If any
   read fails, move main's pointer back to the pre-merge head by
   compare-and-set, and refuse the merge with a message carrying the invariant
   violation.
3. **The revert repair path.** `revertTree`'s pre-revert read stops aborting
   the revert when it fails, and the change notification falls back to the
   restored tree's full node list in that case.
4. **The merge preview reports the name scan's finding.** `MergePreviewResult`
   and `MergePreviewResponse` gain a fourth outcome, so the merge modal cannot
   report a clean merge that mechanism A will refuse.
5. **Wire-facing errors stop carrying an Irmin branch reference.**
   `MergeConflict` and `ScenarioHeadStale` carry a `ScenarioName`, so no error
   response contains a workspace identifier (ADR-036).
6. **`BranchChoice` gains the inverse of `BranchRef.scenario`**, as a smart
   constructor on its companion; the private server-side method that duplicated
   it is removed, and the one other site that decided a branch by equality
   against `BranchRef.Main` becomes a match.

Three rulings fix this scope. M2-D7 (2026-10-04) put A in this slice rather
than in a later increment. M2-D8 (2026-10-04) chose extending both preview
shapes for item 4. M2-D6 (2026-10-04) chose a `ScenarioName` for item 5.
Item 6 was directed on 2026-10-04 independently of any ruling.

#### 8.19.1 What this slice closes, and why the pieces travel together

Irmin's three-way merge is per storage path and byte-level. It can decide
whether two sides agree about one path. It cannot decide anything about a
property of the whole set of paths, because no single path's merge sees the
others. Global node-name uniqueness is such a property, and so are most of the
invariants `RiskTree.fromNodes` enforces: seed-variable identifier
distinctness, the high-water mark covering every seed identifier, mitigation
identifier and name uniqueness, and the mitigation count bound. Two branches
can each write a valid node, and the merged set can break any of them.

The merge is therefore the one write path in the system that does not pass
through `fromNodes`, because the store performs it rather than the
application. Everything else — create, update, delete, revert, and every read
— routes through `fromNodes` by way of `rebuildTree`.

That gives the guard its shape. It cannot prevent the commit, because the
commit is what Irmin produces; it can only inspect the result and undo it. The
undo is a pointer move rather than a new commit: moving main's pointer back to
the pre-merge head leaves the merge commit reachable by hash but no longer on
the branch. The move is guarded by compare-and-set so that a write which
landed on main between the merge and the undo is never discarded.

The two mechanisms are layered rather than redundant. B's completeness tracks
whatever `RiskTree.fromNodes` enforces, so it covers every one of those
invariants and will cover any invariant added later; it pays for that generality
by writing a commit and taking it back off the branch. A covers one invariant
and covers it before anything is written, so the ordinary failure never produces
a commit at all and the message names the duplicated name rather than quoting a
validation failure. A also cannot be complete on its own: it reads a snapshot
taken before the merge, so a write landing between the scan and the merge
defeats it. That is precisely what B catches.

The revert fix travels with the guard because the undo has a failure mode. When
the compare-and-set is rejected, main keeps the invalid state, and a tree in
that state cannot be read, updated or deleted — every one of those operations
begins by reading the head through `fromNodes`. Revert is the only operation
whose storage half never reads the head: `RiskTreeRepositoryIrmin.revert` reads
at the target commit and writes forward. Its own scaladoc records this as
deliberate. But `RiskTreeServiceLive.revertTree` reads the head first anyway,
for the change notification alone, so that read's failure aborts the revert and
leaves the tree unrepairable through the API. Shipping the guard without this
fix would add a failure mode with no recovery.

#### 8.19.2 Exact signatures — mechanism A, the pre-merge name scan

M2-D3b specifies A as "a pre-merge scan over the **already-fetched branch
blobs**". `ScenarioMergeServiceLive.findConflicts` already fetches, for every
candidate path, the value on main, the value on the scenario branch, and the
value at the merge base — and then discards all three, keeping only whether
they conflicted. A keeps them and derives the merged node set from the same
three values, so it adds no reads.

**`MergeConflictRule` gains the complement of `isConflict`.** The same three
values that decide whether a path conflicts also decide what the merge produces
when it does not, and both are the storage relation of ADR-032:

```scala
  /** The value Irmin's three-way merge produces for one path that does not
    * conflict: the two sides agree, or exactly one side moved away from the
    * base and that side wins. `None` means the path is absent in the result.
    *
    * Defined only where `isConflict` is false. The two functions partition the
    * same three inputs, so a caller decides conflict first and asks for the
    * merged value second.
    */
  def merged(base: Option[String], onMain: Option[String], onScenario: Option[String]): Option[String] =
    (onMain, onScenario) match
      case (m, s) if m == s    => m
      case (m, _) if m == base => onScenario
      case (m, _)              => m
```

**The stored-node encoding gets one reader.** `writeTree` stores a node as the
concrete type's own JSON through `nodeJson`, not as the discriminated form
`RiskNode`'s derived codec produces, so reading one means trying both concrete
decoders. `RiskTreeRepositoryIrmin.decodeNode` does that privately today, and A
needs the same thing. Rather than duplicate it, it moves to the companion of
the class that writes the encoding:

```scala
object RiskTreeRepositoryIrmin:
  val layer: ZLayer[IrminClient, Nothing, RiskTreeRepository] =
    ZLayer.fromFunction(new RiskTreeRepositoryIrmin(_))

  /** Decode one stored node blob.
    *
    * A node is stored as its concrete type's own JSON — `RiskLeaf` or
    * `RiskPortfolio` — so the two concrete decoders are tried in turn; the
    * derived `JsonCodec[RiskNode]` expects a discriminated wrapper and does
    * not read this encoding. Exposed because `ScenarioMergeServiceLive` reads
    * the same blobs to predict a merge's node set, and the encoding is read in
    * exactly one place.
    */
  def decodeStoredNode(json: String): Either[String, RiskNode] =
    json.fromJson[RiskLeaf].map(node => node: RiskNode)
      .orElse(json.fromJson[RiskPortfolio].map(node => node: RiskNode))
```

The private method becomes a thin wrapper that adds the path to the message:

```scala
  private def decodeNode(child: IrminPath, json: String): Task[RiskNode] =
    ZIO.fromEither(
      RiskTreeRepositoryIrmin.decodeStoredNode(json)
        .left.map(err => RepositoryFailure(s"Decode node ${child.value}: $err"))
    )
```

**The scan keeps the fetched values and answers two questions.** The private
carrier and the scan result change shape:

```scala
  /** One candidate path with the three values the merge decides between. */
  private final case class PathComparison(
    rel: String,
    atBase: Option[String],
    onMain: Option[String],
    onScenario: Option[String]
  )

  private final case class MergeScan(
    conflicts: List[MergeConflictPath],
    duplicateNames: Map[TreeId, List[String]]
  )
```

`findConflicts` becomes `comparePaths`, returning the comparisons rather than
the verdict. Its body is today's, with the `Option.when(...)` mapping removed so
the three fetched values survive:

```scala
  private def comparePaths(wsId: WorkspaceId, branch: BranchRef, base: CommitHash): Task[List[PathComparison]] =
    for
      paths       <- candidatePaths(wsId, branch)
      comparisons <- ZIO.withParallelism(8) {
                       ZIO.foreachPar(paths.toList.sorted) { rel =>
                         val abs = IrminPath.unsafeFrom(s"${WorkspaceStoragePaths.workspaceRoot(wsId)}/$rel")
                         irmin.get(abs, BranchRef.Main)
                           .zipPar(irmin.get(abs, branch))
                           .zipPar(irmin.getAtCommit(base, abs))
                           .map { case (onMain, onScenario, atBase) =>
                             PathComparison(rel, atBase, onMain, onScenario)
                           }
                       }
                     }
    yield comparisons
```

The name check reads the merged value of each node path and groups by tree:

```scala
  /** Node names the merged result would repeat within one tree, computed from
    * the same fetched values the conflict list uses.
    *
    * Only `nodes/{nodeId}` paths participate, because a tree's name uniqueness
    * is a property of its node set. A conflicting path is skipped: the merge
    * will not happen at all. A merged value of `None` was deleted on the
    * winning side and contributes no name. A path whose node id segment does
    * not refine is skipped here and caught by the post-merge guard, which reads
    * through `fromNodes`.
    */
  private def duplicateNodeNames(comparisons: List[PathComparison]): Task[Map[TreeId, List[String]]] =
    val nodeValues = comparisons.flatMap { c =>
      Option.unless(MergeConflictRule.isConflict(c.atBase, c.onMain, c.onScenario)) {
        (MergeConflictPath.fromRelativePath(c.rel), MergeConflictRule.merged(c.atBase, c.onMain, c.onScenario))
      }.collect {
        case (MergeConflictPath(rel, Some(treeId), Some(_)), Some(json)) => (rel, treeId, json)
      }
    }
    ZIO.foreach(nodeValues) { case (rel, treeId, json) =>
      ZIO.fromEither(RiskTreeRepositoryIrmin.decodeStoredNode(json))
        .mapBoth(
          err  => RepositoryFailure(s"Decode node at $rel: $err"),
          node => treeId -> node.name.value
        )
    }.map { pairs =>
      pairs
        .groupMap(_._1)(_._2)
        .view
        .mapValues(names => names.groupBy(identity).collect { case (n, ns) if ns.sizeIs > 1 => n }.toList.sorted)
        .filter(_._2.nonEmpty)
        .toMap
    }
```

`scan` composes the two over one set of comparisons:

```scala
  private def scan(wsId: WorkspaceId, branch: BranchRef, scenarioHead: CommitHash): Task[MergeScan] =
    irmin.mainBranch.map(_.flatMap(_.head)).flatMap {
      case None => ZIO.succeed(MergeScan(Nil, Map.empty))
      case Some(mainCommit) =>
        for
          mainHead    <- ScenarioBranchOps.refineCommitHash(mainCommit.hash)
          lcas        <- irmin.lca(BranchRef.Main, scenarioHead)
          base        <- lcas.headOption match
                           case Some(c) => ScenarioBranchOps.refineCommitHash(c.hash)
                           case None =>
                             ZIO.die(new IllegalStateException(
                               s"no common ancestor between main and ${branch.toBranchRef} — " +
                               "violates DD-5 (scenarios always fork from an existing commit)"
                             ))
          comparisons <- if base == scenarioHead || base == mainHead then ZIO.succeed(Nil)
                         else comparePaths(wsId, branch, base)
          conflicts    = comparisons.flatMap(c =>
                           Option.when(MergeConflictRule.isConflict(c.atBase, c.onMain, c.onScenario))(
                             MergeConflictPath.fromRelativePath(c.rel)))
          duplicates  <- duplicateNodeNames(comparisons)
        yield MergeScan(conflicts, duplicates)
    }
```

`merge` gains the rejection, after the byte-level one and before the merge:

```scala
      _            <- ZIO.when(result.duplicateNames.nonEmpty)(ZIO.fail(MergeConflict(
                        name,
                        duplicateNameDetails(result.duplicateNames)
                      )))
```

The message is shared with the preview, which reports the same finding
(§8.19.2d), so it is one function rather than two format strings:

```scala
  /** One line naming the duplicated names per tree, used by both the merge
    * refusal and the preview response.
    */
  private def duplicateNameDetails(duplicates: Map[TreeId, List[String]]): String =
    duplicates.toList.sortBy(_._1.value)
      .map { case (treeId, names) => s"tree ${treeId.value}: ${names.mkString(", ")}" }
      .mkString("merging would duplicate node name(s) — ", "; ", "")
```

#### 8.19.2a Exact signatures — mechanism B and the revert path

**`IrminClient` gains a compare-and-set branch-pointer move.** Both existing
branch operations already go through `test_and_set_branch`:
`createBranchAt` passes `test: null`, and `deleteBranch` passes
`set: null`. The undo needs both sides present, which
`IrminQueries.testAndSetBranch` already supports, so no query changes.

In the trait:

```scala
  /**
    * Move a branch's pointer to `to`, but only while its head is still
    * `expectedHead` (Irmin `test_and_set_branch` with both sides present).
    *
    * The compare-and-set is what makes this usable as an undo: a write that
    * landed on the branch since `expectedHead` was observed makes the move
    * fail rather than discard that write. Commits left off the branch stay
    * reachable by hash.
    *
    * @param branch Branch whose pointer to move
    * @param expectedHead The head the caller last observed
    * @param to Commit the branch should point at
    * @see BranchHeadStale — the compare-and-set was rejected because the
    *      branch's head is no longer `expectedHead`; nothing was moved and
    *      nothing was discarded.
    */
  def resetBranchTo(branch: BranchRef, expectedHead: CommitHash, to: CommitHash): IO[IrminError, Unit]
```

In the `IrminClient` companion, beside the other accessors:

```scala
  def resetBranchTo(branch: BranchRef, expectedHead: CommitHash, to: CommitHash): ZIO[IrminClient, IrminError, Unit] =
    ZIO.serviceWithZIO[IrminClient](_.resetBranchTo(branch, expectedHead, to))
```

In `IrminClientLive`, mirroring `deleteBranch`:

```scala
  override def resetBranchTo(branch: BranchRef, expectedHead: CommitHash, to: CommitHash): IO[IrminError, Unit] =
    for
      _        <- ZIO.logInfo(s"Irmin RESET BRANCH: ${branch.toBranchRef} ${expectedHead.value.take(12)} -> ${to.value.take(12)}")
      query     = IrminQueries.testAndSetBranch(branch, test = Some(expectedHead), set = Some(to))
      response <- executeQuery[TestAndSetBranchResponse](query)
      applied  <- extractCasResult(response)
      _        <- if applied then ZIO.unit else ZIO.fail(BranchHeadStale(branch, expectedHead))
      _        <- ZIO.logInfo(s"Irmin RESET BRANCH ${branch.toBranchRef}: applied")
    yield ()
```

**A new domain error for the merge that could not be undone.** The refused-and-
undone case reuses `MergeConflict`, which already maps to 409 and already
carries a details string. The un-undone case is a different situation and must
not be reported as a conflict: a conflict says retry, and retrying cannot clear
an invalid state that is live on the branch. In `AppError.scala`, beside
`MergeConflict`:

```scala
/** A merge that committed, failed the post-merge invariant check, and could
  * not be undone: the compare-and-set that would have moved main's pointer
  * back was rejected because main had moved again. The invalid state is live
  * on main, and `restoreTo` is the commit the undo would have restored, so it
  * is the commit to revert each affected tree to. Repeating the merge cannot
  * clear it.
  */
case class MergeUndoFailed(restoreTo: CommitHash, details: String) extends SimError {
  override def getMessage: String =
    s"The merge into main left an invalid state that could not be undone; " +
    s"restore by reverting to ${restoreTo.value}: $details"
}
```

The type carries no branch at all. The guard runs only on main, so a branch
field would hold the same value at every construction site, and omitting it
keeps one more `BranchRef` away from the wire (ADR-036, and M2-D6 below for the
two types that do need a branch).

A new code in `ValidationErrorCode.scala`, in the conflict group beside
`MERGE_CONFLICT`:

```scala
  case MERGE_UNDO_FAILED extends ValidationErrorCode("MERGE_UNDO_FAILED", "A merge left an invalid state that could not be undone")
```

`ErrorResponse.encode`'s match on `SimError` is exhaustive with no wildcard, so
adding the type is a compile error until it is handled. In `ErrorResponse.scala`,
one new case in that match and the helper it names:

```scala
    case MergeUndoFailed(restoreTo, details)       => makeMergeUndoFailedResponse(restoreTo, details)
```

```scala
  /** 409 rather than 500: the server did not malfunction, and the caller needs
    * the restore commit in order to act on it.
    */
  def makeMergeUndoFailedResponse(restoreTo: CommitHash, details: String, domain: String = "scenarios", requestId: Option[String] = None): (StatusCode, ErrorResponse) =
    val message = s"The merge into main left an invalid state that could not be undone; " +
      s"restore by reverting to ${restoreTo.value}: $details"
    val errors = List(
      ErrorDetail(domain, "merge", ValidationErrorCode.MERGE_UNDO_FAILED, details, requestId),
      ErrorDetail(domain, "restoreTo", ValidationErrorCode.MERGE_UNDO_FAILED, restoreTo.value, requestId)
    )
    (StatusCode.Conflict, ErrorResponse(JsonHttpError(StatusCode.Conflict.code, message, errors)))
```

`ErrorResponse.decode`'s 409 branch reconstructs `MergeConflict` from a branch
detail and otherwise degrades to `DataConflict`. The new code joins that branch
so the type round-trips:

```scala
        case ValidationErrorCode.MERGE_UNDO_FAILED =>
          val restoreTo = details.collectFirst { case d if d.field == "restoreTo" => d.message }
            .flatMap(s => CommitHash.fromString(s).toOption)
          val undoDetails = details.collectFirst { case d if d.field == "merge" => d.message }
            .getOrElse(message)
          restoreTo.fold[Throwable](DataConflict(message))(c => MergeUndoFailed(c, undoDetails))
```

The SPA needs no change: `GlobalError.fromAppError` ends with
`case _: SimError => ServerError(msg(e))`, so a new subtype is routed without a
new case.

**`ScenarioMergeServiceLive` gains the repository and the guard.** The service
currently takes only an `IrminClient`. The validation read is
`RiskTreeRepository.getAllForWorkspace`, which already does exactly what the
guard needs: it resolves one commit for the whole listing, routes every tree
through `loadTreeAt` and so through `fromNodes`, and returns one `Either` per
tree. No new reading code.

```scala
final class ScenarioMergeServiceLive(irmin: IrminClient, repo: RiskTreeRepository) extends ScenarioMergeService:
```

```scala
object ScenarioMergeServiceLive:
  val layer: ZLayer[IrminClient & RiskTreeRepository, Nothing, ScenarioMergeService] =
    ZLayer.fromFunction(new ScenarioMergeServiceLive(_, _))
```

`merge` keeps its signature. Its body gains the pre-merge head capture and the
guard:

```scala
  override def merge(wsId: WorkspaceId, name: ScenarioName.ScenarioName)
    (using Checked[Permission]): Task[CommitHash] =
    for
      branch       <- ScenarioBranchOps.scenarioBranch(wsId, name)
      maybeHead    <- irmin.getBranch(branch).map(_.flatMap(_.head))
      scenarioHead <- maybeHead match
                        case Some(commit) => ScenarioBranchOps.refineCommitHash(commit.hash)
                        case None =>
                          ZIO.fail(ValidationFailed(List(ValidationError(
                            field = "scenario",
                            code = ValidationErrorCode.NOT_FOUND,
                            message = s"Scenario '${name.value}' not found in workspace ${wsId.value}"
                          ))))
      result       <- scan(wsId, branch, scenarioHead)
      _            <- ZIO.when(result.conflicts.nonEmpty)(ZIO.fail(MergeConflict(
                        name,
                        s"${result.conflicts.size} conflicting path(s): ${result.conflicts.map(_.path).mkString(", ")}"
                      )))
      _            <- ZIO.when(result.duplicateNames.nonEmpty)(ZIO.fail(MergeConflict(
                        name,
                        duplicateNameDetails(result.duplicateNames)
                      )))
      // Captured before the merge so the guard has a commit to move back to.
      // None means main has no head yet, in which case the merge creates it and
      // there is no earlier state to restore.
      mainBefore   <- irmin.mainBranch.map(_.flatMap(_.head))
                        .flatMap(ZIO.foreach(_)(c => ScenarioBranchOps.refineCommitHash(c.hash)))
      commit       <- irmin.mergeBranch(branch, BranchRef.Main, mergeMessage(wsId, name))
                        .catchSome { case IrminMergeConflict(_) =>
                          ZIO.fail(MergeConflict(
                            name,
                            "merge was refused — main changed concurrently and now conflicts; re-run the preview and retry"
                          ))
                        }
      newHead      <- ScenarioBranchOps.refineCommitHash(commit.hash)
      _            <- guardMergedState(wsId, name, mainBefore, newHead)
    yield newHead
```

The guard itself, private to the live implementation:

```scala
  /** Read every tree in the workspace at `newHead` through `RiskTree.fromNodes`
    * and undo the merge if any read fails.
    *
    * Irmin merges one storage path at a time and byte-for-byte, so it cannot
    * see an invariant that is a property of the whole node set — global name
    * uniqueness, seed-variable distinctness, the mitigation bounds. The merge
    * is the one write path the application does not perform itself, so this is
    * where those invariants are checked instead of at construction.
    *
    * The undo moves main's pointer back under compare-and-set, which refuses
    * rather than discarding a write that landed in between. A refused undo
    * leaves the invalid state live, which `MergeUndoFailed` reports with the
    * commit to revert to.
    */
  private def guardMergedState(
    wsId: WorkspaceId,
    scenario: ScenarioName.ScenarioName,
    mainBefore: Option[CommitHash],
    newHead: CommitHash
  ): Task[Unit] =
    repo.getAllForWorkspace(wsId, Revision.At(newHead)).flatMap { loaded =>
      loaded.collect { case Left(failure) => failure.reason } match
        case Nil      => ZIO.unit
        case failures => (mainBefore, failures.mkString("; ")) match
          case (None, details) =>
            ZIO.fail(MergeUndoFailed(newHead,
              s"main had no earlier commit to restore: $details"))
          case (Some(restoreTo), details) =>
            irmin.resetBranchTo(BranchRef.Main, expectedHead = newHead, to = restoreTo)
              .foldZIO(
                {
                  case BranchHeadStale(_, _) =>
                    ZIO.fail(MergeUndoFailed(restoreTo, details))
                  case other =>
                    ZIO.fail(MergeUndoFailed(restoreTo,
                      s"$details (undo also failed: ${other.getMessage})"))
                },
                _ => ZIO.fail(MergeConflict(scenario,
                  s"the merged state breaks a tree invariant, so the merge was undone: $details"))
              )
      }
```

Two consequences of this shape, both accepted.

`getAllForWorkspace` returns a `Left` for a transport failure as well as for an
invariant violation, because `RiskTreeRepositoryIrmin.handleIrmin` maps every
`IrminError` to `RepositoryFailure`. The guard therefore cannot tell them
apart, and a transport failure during the check undoes a merge that was in fact
valid. That costs a retry and nothing else: the undo is compare-and-set
guarded, the merge commit stays reachable by hash, and the refusal message
tells the caller to retry. Separating the two would mean changing what
`handleIrmin` collapses, which is a deliberate design elsewhere and is not in
this slice.

The guard validates every tree in the workspace, not only the trees the merge
touched. A merge can affect any tree in the workspace, so validating all of
them is the correct set. The count is bounded by
`REGISTER_WORKSPACE_MAX_TREES`, which is what keeps the read bounded.

**`InvalidationHandler` gains a whole-tree notification.** The trait has one
implementation, `InvalidationHandlerLive`, and every spec wires that one, so a
third method touches the trait, the companion accessors and the live class and
nothing else.

In the trait:

```scala
  /**
    * Publish a single event naming every node in `tree`, for a change whose
    * precise extent cannot be computed.
    *
    * `handleMutation` needs both the before and after states to name the nodes
    * whose figures moved. When the before state is unavailable — it was never
    * stored, or it cannot be read — this is the honest alternative: every node
    * is named, so a subscriber re-fetches the whole tree and converges, at the
    * cost of fetching more than changed. A node that existed before and does
    * not exist now cannot be named, because it is not in `tree`.
    *
    * @param tree The tree as it now stands
    * @param branch Client-facing branch name the change landed on
    * @return Notification result containing every node id and subscriber count
    */
  def handleWholeTreeChange(tree: RiskTree, branch: BranchChoice): UIO[InvalidationResult]
```

In the companion, beside the other accessors:

```scala
  def handleWholeTreeChange(tree: RiskTree, branch: BranchChoice): URIO[InvalidationHandler, InvalidationResult] =
    ZIO.serviceWithZIO[InvalidationHandler](_.handleWholeTreeChange(tree, branch))
```

In `InvalidationHandlerLive`, reusing the shared publish:

```scala
  override def handleWholeTreeChange(tree: RiskTree, branch: BranchChoice): UIO[InvalidationResult] =
    publishInvalidation(tree.id, tree.index.nodes.keys.toList, branch, "Whole-tree change notification")
```

**`RiskTreeServiceLive.revertTree` tolerates the failed read.** The signature
does not change. The two edits are the read and the `None` branch:

```scala
  override def revertTree(wsId: WorkspaceId, id: TreeId, toCommit: CommitHash, branch: BranchRef)(using com.risquanter.register.auth.Checked[com.risquanter.register.auth.Permission]): Task[RiskTree] = {
    val operation = for {
      // The head state feeds the change notification and nothing else, so a
      // failure to read it must not stop the revert. A stored tree that breaks
      // a tree invariant fails every read, and revert is the only operation
      // that can repair it, because its storage half reads at the target
      // commit and never at the head.
      oldTree  <- repo.getById(wsId, id, Revision.Head(branch))
                    .catchAll(error =>
                      ZIO.logWarning(
                        s"revert of tree ${id.value}: head read failed, notifying the whole tree instead: " +
                        s"${error.getMessage}"
                      ).as(None))
      reverted <- repo.revert(wsId, id, toCommit, branch)
      tag      <- clientBranch(wsId, branch)
      // None covers two situations: the tree was deleted at head, and the head
      // state could not be read. Both leave no before-state to diff against.
      _        <- oldTree match
                    case Some((prev, _)) => invalidationHandler.handleMutation(prev, reverted, tag)
                    case None            => invalidationHandler.handleWholeTreeChange(reverted, tag)
    } yield reverted

    operation.tapBoth(
      error => logIfUnexpected("revert")(error) *> recordOperation("revert", success = false, Some(extractErrorContext(error))),
      _ => recordOperation("revert", success = true)
    )
  }
```

The catch absorbs a transport failure on that read as well as an invariant
failure, for the same reason the guard cannot separate them: the repository
collapses both into `RepositoryFailure`. The log line is the only thing that
tells them apart afterwards, which is why the read catches and logs rather than
discarding the error with `.option`. The consequence is bounded — a transport
problem that defeats the head read also defeats `repo.revert`'s own reads a
moment later, so the operation still fails; the error then names the write
rather than the read.

**`Application.scala` — the merge service layer gains the repository.** The
layer already has an `IrminClient` in scope, and
`RiskTreeRepositoryIrmin.layer` is `ZLayer[IrminClient, Nothing, RiskTreeRepository]`:

```scala
  private val irminScenarioMergeServiceLayer: ZLayer[Any, Throwable, ScenarioMergeService] =
    ZLayer.make[ScenarioMergeService](
      IrminConfig.layer,
      IrminClientLive.layer >>> irminHealthCheck,
      RiskTreeRepositoryIrmin.layer,
      ScenarioMergeServiceLive.layer
    )
```

`ScenarioMergeServiceNotSupported` is unaffected: the `ScenarioMergeService`
trait's methods do not change.

#### 8.19.2b Exact signatures — the scenario name in wire-facing errors (M2-D6)

ADR-036 requires that no value crossing to a client contains a `WorkspaceId`,
and `BranchRef.scenario` composes a scenario branch as
`scenarios.<workspaceId-lowercased>.<slug>`, so a `BranchRef` in an error that
reaches the wire carries one. Two error types do:
`ScenarioMergeServiceLive` constructs `MergeConflict` with the scenario branch,
`ScenarioServiceLive` constructs `ScenarioHeadStale` with it,
`ScenarioController` passes both straight to the Tapir error output, and the
encoder writes the branch into the response message and a detail field.

Both take a `ScenarioName`. Neither error can concern main — a merge always
targets a scenario, and a stale head is always a scenario's — so the precise
type is the scenario's own name, which is also the type the client used to name
the resource in the request: `ScenarioName.ScenarioName` is the Tapir path
parameter on `merge-preview`, `merge` and `delete`.

```scala
/** Branch merge conflict — requires user intervention. Names the scenario,
  * never the Irmin `BranchRef`, which embeds the `WorkspaceId` (ADR-036).
  */
case class MergeConflict(scenario: ScenarioName.ScenarioName, details: String) extends SimError {
  override def getMessage: String = s"Merge conflict on scenario ${scenario.value}: $details"
}
```

```scala
/** Scenario delete/duplicate rejected — the branch's head no longer matches
  * what the caller last observed (concurrent modification). Domain-level
  * translation of `BranchHeadStale`. Names the scenario for the same reason as
  * `MergeConflict` (ADR-036). `actual` is `None` when the scenario no longer
  * exists at all.
  */
case class ScenarioHeadStale(scenario: ScenarioName.ScenarioName, expected: CommitHash, actual: Option[CommitHash]) extends SimError {
  override def getMessage: String =
    s"Scenario ${scenario.value} head is not ${expected.value}" +
    actual.fold(" (scenario no longer exists)")(a => s" (currently ${a.value})")
}
```

**Why `ScenarioName` and not `BranchChoice`.** `BranchChoice` is the system's
client-facing branch type, so it was the other candidate. The codebase already
settled this question for an adjacent type, and that decision binds here.
`ScenarioSource` — what a new scenario forks from — is a separate enum with
`Main`, `ForkOf(ScenarioName)` and `AtCommit(CommitHash)` cases, and its
scaladoc records why it is not `BranchChoice`:

> Deliberately NOT `BranchChoice`, despite the identical structure:
> `BranchChoice` answers "which branch does this request operate on", this
> answers "what does a new scenario fork from". Reusing one type for two
> distinct meanings would be the reverse of the ADR-018 principle
> (semantically distinct concepts sharing an encoding get distinct nominal
> types).

These errors answer a third question — which scenario failed — so the same
principle applies and `BranchChoice` would be the reuse it rules out. The
precedent in the other direction is `ScenarioSummary(name: ScenarioName, head:
CommitHash)`, which carries a bare `ScenarioName` because a scenario summary
can never be main. These errors are in that position, so they take the same
type.

The construction sites, all five in production. The scenario name is already a
parameter at each, so none of them derives anything:

```scala
// ScenarioMergeServiceLive — four sites, shown in §8.19.2 and §8.19.2a
MergeConflict(name, …)

// ScenarioServiceLive, replacing `ZIO.fail(ScenarioHeadStale(branch, expected, actual))`
ZIO.fail(ScenarioHeadStale(name, expected, actual))
```

The encoder writes the scenario name and keeps the detail field, renamed from
`branchName` to `scenario` because it no longer carries a branch reference of
any kind:

```scala
  def makeMergeConflictResponse(scenario: ScenarioName.ScenarioName, details: String, domain: String = "scenarios", requestId: Option[String] = None): (StatusCode, ErrorResponse) =
    val message = s"Merge conflict on scenario ${scenario.value}: $details"
    val errors = List(
      ErrorDetail(domain, "conflict", ValidationErrorCode.MERGE_CONFLICT, details, requestId),
      ErrorDetail(domain, "scenario", ValidationErrorCode.MERGE_CONFLICT, scenario.value, requestId)
    )
    (StatusCode.Conflict, ErrorResponse(JsonHttpError(StatusCode.Conflict.code, message, errors)))
```

```scala
  def makeScenarioHeadStaleResponse(scenario: ScenarioName.ScenarioName, expectedHead: CommitHash, actual: Option[CommitHash], domain: String = "scenarios", requestId: Option[String] = None): (StatusCode, ErrorResponse) =
    val message = s"Scenario ${scenario.value} head is not ${expectedHead.value}" +
      actual.fold(" (scenario no longer exists)")(a => s" (currently ${a.value})")
    response(StatusCode.Conflict, "scenario", ValidationErrorCode.VERSION_CONFLICT, message, domain, requestId)
```

The 409 reconstruction in `decode` reads the renamed field through
`ScenarioName.fromString` instead of `BranchRef.fromString`, keeping the
existing degrade-to-`DataConflict` fallback for a wire value that does not
refine:

```scala
          val scenario = details.collectFirst { case d if d.field == "scenario" => d.message }
            .flatMap(s => ScenarioName.fromString(s).toOption)
          val conflictDetails = details.collectFirst { case d if d.field == "conflict" => d.message }
            .getOrElse(message)
          scenario.fold[Throwable](DataConflict(message))(s => MergeConflict(s, conflictDetails))
```

**ADR-036 needs no amendment for this ruling.** `ScenarioName` is what its text
and its `// GOOD` example already prescribe, and that example —
`ZIO.fail(MergeConflict(name, s"${conflicts.size} conflicting path(s)"))` —
compiles against the new declaration where it did not against the old one. The
ADR is nonetheless edited in this slice for a separate reason, recorded in
§8.19.3.

#### 8.19.2c Exact signatures — the inverse of `BranchRef.scenario` (directed 2026-10-04)

`BranchRef.scenario(wsId, name)` composes a scenario branch name in
`OpaqueTypes.scala`. Its inverse exists as `clientBranchName`, a private method
of `RiskTreeServiceLive` in the `server` module, which strips the prefix the
composition built. Three defects follow from that placement, and the direction
to fix them is independent of M2-D6.

The composition and the decomposition must agree character for character, and
they sit in different modules where nothing makes a divergence visible. They
move into one file, with the prefix defined once and used by both:

```scala
object BranchRef:
  val Main: BranchRef = BranchRef("main")

  /** The prefix every scenario branch name carries, derived from the workspace
    * (DD-5 naming: `scenarios.<workspaceId-lowercased-ulid>.<name-slug>`).
    * Defined once because `scenario` composes with it and
    * `BranchChoice.fromBranchRef` decomposes with it — a divergence between
    * the two would be silent.
    */
  private[iron] def scenarioPrefix(wsId: WorkspaceId): String =
    s"scenarios.${wsId.value.toLowerCase}."

  def scenario(wsId: WorkspaceId, name: ScenarioName.ScenarioName): Either[List[ValidationError], BranchRef] =
    fromString(s"${scenarioPrefix(wsId)}${name.value}")
```

The inverse becomes a smart constructor on `BranchChoice`'s companion,
returning the same `Either[List[ValidationError], _]` that `BranchRef.scenario`,
`BranchRef.fromString` and `ScenarioName.fromString` all return. It is the
shape ADR-001 and ADR-010 prescribe — a construction that can fail is a value
on an error channel, never a thrown exception — and it replaces an
`IllegalStateException` thrown from a pure method:

```scala
  /** The client-facing branch for an Irmin branch reference: the inverse of
    * `BranchRef.scenario`, so it strips the prefix that composed the name.
    *
    * Fails when the remainder is not a valid `ScenarioName`, which means the
    * branch does not belong to `wsId` or was not composed by `scenario`. The
    * caller decides what that means; this returns it rather than asserting it
    * cannot happen.
    */
  def fromBranchRef(wsId: WorkspaceId, branch: BranchRef): Either[List[ValidationError], BranchChoice] =
    branch match
      case BranchRef.Main => Right(Main)
      case _              =>
        ScenarioName
          .fromString(branch.toBranchRef.stripPrefix(BranchRef.scenarioPrefix(wsId)))
          .map(Scenario(_))
```

`ScenarioName.fromString` takes the raw string only — it has no field-path
parameter, unlike `BranchRef.fromString` — so the errors it returns carry its
own `"name"` field. Two failure shapes land here and both are correct: a branch
belonging to a different workspace keeps its whole `scenarios.<other>.<slug>`
text after the strip, whose dots fail the scenario-name refinement; and the
reserved name `"main"` is refused by that constructor, so nothing can
round-trip into a `Scenario` case holding it.

The branching is one `match` on the two cases, not an equality test producing a
boolean, and the `Either` is threaded with `map` rather than a second `match` on
its variants. The old method did both of the things that replaces.

`RiskTreeServiceLive` loses `clientBranchName` and calls the constructor. Its
three call sites — in `update`, `delete` and `revertTree` — pass the result into
`InvalidationHandler`, which cannot fail, so each needs a decision for the error
case. The branch always belongs to the
workspace at these sites — the service composed it from that same workspace
moments earlier — so the error is unreachable, and the right treatment for an
unreachable case on an effect channel is `ZIO.die`, matching what
`ActiveBranch.resolve` already does for the composition in the other direction.

That is a code precedent, not an ADR rule. ADR-033 §5 licenses a thrown
assertion where the enclosing code has no error channel — a private constructor
behind a smart constructor, an external-library precondition — and does not
govern the choice here. What governs it is that the method returns an effect:
the codebase puts an unreachable-invariant failure in whatever channel the
enclosing signature already has, and throws only where there is none
(`RiskTree.fromNodesUnsafe`, `QuillMappings`, `ContentHashIndex`). The defect
this change removes is that `clientBranchName` was pure, so it had no channel
and had to throw; giving it one is the fix, and `ZIO.die` is then simply the
in-channel spelling.

```scala
  private def clientBranch(wsId: WorkspaceId, branch: BranchRef): UIO[BranchChoice] =
    BranchChoice.fromBranchRef(wsId, branch) match
      case Right(choice) => ZIO.succeed(choice)
      case Left(errors)  => ZIO.die(new IllegalStateException(
        s"branch ${branch.toBranchRef} is not a branch of workspace ${wsId.value}: " +
        errors.map(_.message).mkString("; ")))
```

That keeps the throw out of the pure constructor, where it was wrong, and puts
the unreachability claim on the effect channel at the one place that can state
it. The three sites become `clientBranch(wsId, branch).flatMap(...)` instead of
a bare call.

Mechanism B's guard and the three `MergeConflict` sites in the merge service do
not use any of this: M2-D6 gives them the `ScenarioName` directly, and they
never hold a `BranchRef` they need to invert.

**One more site with the same shape, folded in (directed 2026-10-04, shape
ruled 2026-10-04).** `RiskTreeRepositoryInMemory.requireMain` decides its
branch with `if branch == BranchRef.Main` and reports the answer by succeeding
with `Unit` or failing, which its five call sites then decode with
`requireMain(branch) *> body`. That is one decision expressed twice: the
encoding `Main → Success`, `non-Main → Failure` is total, so the sequencing
operator's analysis of success-or-failure carries exactly the information the
first analysis already had, in a weaker type. Both helpers take the guarded
effect by name instead, so the match on `BranchRef` produces the continuation
directly and no round trip through the error channel happens:

```scala
  /** Runs `effect` for the main branch. This backend has no branches, so any
    * other branch fails with a typed RepositoryFailure and `effect` is never
    * evaluated.
    */
  private def requireMain[A](branch: BranchRef)(effect: => Task[A]): Task[A] =
    branch match
      case BranchRef.Main => effect
      case _              => ZIO.fail(RepositoryFailure(
        s"In-memory repository has no branches: requested '${branch.toBranchRef}' (use the Irmin backend for scenario branches)"
      ))

  /** Runs `effect` for the main branch at its head. A commit pin fails with a
    * typed ValidationFailed rather than being silently served from main:
    * point-in-time reads require the Irmin backend.
    */
  private def requireMainRevision[A](rev: Revision)(effect: => Task[A]): Task[A] =
    rev match
      case Revision.Head(branch) => requireMain(branch)(effect)
      case Revision.At(_) =>
        ZIO.fail(ValidationFailed(List(ValidationError(
          field = "at",
          code = ValidationErrorCode.NOT_SUPPORTED,
          message = "point-in-time reads require the Irmin backend"
        ))))
```

Each of the five call sites changes from `guard(x) *> body` to `guard(x) {
body }` with no change inside any body: `create`, `update` and `delete` wrap
their `ZIO.attempt` block, `getById` and `getAllForWorkspace` their
`ZIO.succeed`.

The parameter shape is the one `ResultTransformSpec.requireOp` already uses in
production across five call sites. Its condition is a string comparison, so it
is correctly an `if`; these two analyse a type's cases, so they match.

Behaviour is unchanged, and the reason is laziness: under `*>` the
`ZIO.attempt` value was constructed on the non-main path and discarded unrun,
and under a by-name parameter it is not constructed at all. The failure values
and messages are identical. `RiskTreeRepositoryInMemoryBranchSpec` covers both
outcomes already ("main head is served", "a non-main branch request fails with
a typed `RepositoryFailure`") and needs no change.

`BranchRef` is a `case class` with `val Main`, not a sealed type, so its match
is a stable-identifier pattern compiling to the same `==` and gains no
exhaustiveness check; `Revision` is an `enum`, so `requireMainRevision`'s match
does gain one. The substantive change at both sites is the removed error-channel
round trip, not the match.

The two other effect-typed guards in the server — `ensureRootPresent` in
`RiskTreeRepositoryIrmin` and `ensureUniqueTree` in `RiskTreeServiceLive` —
keep the `Task[Unit]` shape and are out of scope. Neither analyses a type's
cases: the first tests `nodes.exists(_.id == rootId)` and the second
`errors.nonEmpty` after an effectful lookup, so both are predicates computed
over data, and the second could not produce a continuation in any case.

#### 8.19.2d Exact signatures — the preview reports the name scan (M2-D8)

`preview` runs the same `scan` as `merge`, so it already computes the duplicate
names; it just discards them. Reporting them keeps the preview's promise, which
is that the user learns a merge is blocked before attempting it. Without this,
`MergeModal` renders "No conflicts — merging applies this scenario's changes to
main." with the merge button enabled, and the merge is then refused.

The service-side outcome gains a case:

```scala
enum MergePreviewResult:
  case Clean
  case Conflicts(paths: List[MergeConflictPath])
  case DuplicateNames(details: String)
  case ScenarioMissing
```

`preview` reports the byte-level conflicts first, matching `merge`'s order, so
the two never disagree about which refusal applies:

```scala
                       ScenarioBranchOps.refineCommitHash(commit.hash)
                         .flatMap(scan(wsId, branch, _))
                         .map(s =>
                           if s.conflicts.nonEmpty then MergePreviewResult.Conflicts(s.conflicts)
                           else if s.duplicateNames.nonEmpty then MergePreviewResult.DuplicateNames(duplicateNameDetails(s.duplicateNames))
                           else MergePreviewResult.Clean)
```

The wire response gains one optional field rather than a second list, because
the detail is already one rendered line and both the merge refusal and the
preview use the same text:

```scala
/** Response DTO for `GET /w/{key}/scenarios/{name}/merge-preview`.
  *
  * `status` is `"clean"` (the merge would apply), `"conflicts"` (`conflicts`
  * populated — paths changed on both branches), `"duplicate-names"`
  * (`duplicateNames` populated — the merged node set would repeat a name
  * within a tree), or `"missing-scenario"` (the scenario does not exist, a
  * non-error outcome of a read-only preview).
  */
final case class MergePreviewResponse(
  status: String,
  conflicts: List[MergeConflictEntry],
  duplicateNames: Option[String] = None
)
```

The default keeps every existing construction site compiling and keeps the
field absent from the two statuses that do not use it.

`ScenarioController.toPreviewResponse` maps the new case:

```scala
  private def toPreviewResponse(result: MergePreviewResult): MergePreviewResponse = result match
    case MergePreviewResult.Clean => MergePreviewResponse("clean", Nil)
    case MergePreviewResult.Conflicts(paths) =>
      MergePreviewResponse(
        "conflicts",
        paths.map(p => MergeConflictEntry(p.path, p.treeId.map(_.value), p.nodeId.map(_.value)))
      )
    case MergePreviewResult.DuplicateNames(details) =>
      MergePreviewResponse("duplicate-names", Nil, Some(details))
    case MergePreviewResult.ScenarioMissing => MergePreviewResponse("missing-scenario", Nil)
```

`MergeModal` gains one branch. The merge button needs no change: `mergeEnabled`
already tests `preview.status == "clean"`, so an unrecognised status disables
it, which is why a new status is safe to add here:

```scala
          case "duplicate-names" =>
            div(
              div(
                cls := "merge-modal-error",
                "Merging would give two risks in one tree the same name:"
              ),
              div(cls := "merge-modal-conflicts", result.duplicateNames.getOrElse("")),
              div(
                cls := "merge-modal-hint",
                "Rename one of them on either branch, then re-check."
              ),
              recheckButton(state)
            )
```

#### 8.19.3 ADR alignment

| ADR | Bearing | Verdict |
|---|---|---|
| ADR-001 (validate at the boundary) | Both mechanisms are construction gates for the one write path the application does not perform. | Compliant for the guard — it routes through `RiskTree.fromNodes`, the same smart constructor every other path uses, rather than re-deriving the invariants. A does re-derive one invariant, because it has to answer before the tree exists: there is no constructed `RiskTree` to validate until the merge has produced one. That is why A is a specific early reject and the guard is the general gate, and why A is never the only check. |
| ADR-004a (persistence, scenarios as branches, one commit per action) | The undo moves a branch pointer instead of writing a commit. | Compliant — a refused merge produces no user-visible history entry, which matches one commit per user action better than a compensating commit would. |
| ADR-010 (typed error channels) | Three new failure outcomes and one new preview outcome. | Compliant — `MergeConflict` for a name-scan rejection and for the refused-and-undone case, the new `MergeUndoFailed` for the un-undone case, all typed; the preview's fourth case stays a plain enum case, because a missing or blocked preview is a non-error outcome of a read-only call, as `MergePreviewResult` already treats a missing scenario. |
| ADR-032 (two equality relations) | A predicts a merge outcome; the guard is a domain-level check running after the merge. | Compliant — `MergeConflictRule.merged` compares full persisted values exactly as `isConflict` does, so A stays entirely in the storage relation and never consults a domain content hash, which ADR-032's Code Smells name as the way to get merge prediction wrong. The guard asks a domain question and uses the domain constructor to ask it. The two relations are used for the two different questions and are not mixed. |
| ADR-033 (narrowest sound catch) | `catchSome` on `BranchHeadStale`, `foldZIO` on the reset. | Compliant — named typed errors on a ZIO channel, no `catch`, no `NonFatal`. |
| ADR-035 / ADR-036 (error content, confidential identifiers) | Every wire-facing value this slice touches. | Compliant, and it closes a pre-existing violation. `MergeConflict` and `ScenarioHeadStale` stop carrying a `BranchRef`, which embedded the `WorkspaceId` in its scenario branch name and reached the client in both the message and a detail field; they carry a `ScenarioName` (M2-D6), which is what ADR-036's own text prescribes. `MergeUndoFailed` carries no branch at all. The new preview field carries node names and tree ids, neither confidential. |
| ADR-018 (nominal wrappers for distinct concepts) | Which type names the scenario in these two errors. | Compliant — `ScenarioName` rather than `BranchChoice`, following the decision already recorded on `ScenarioSource` that `BranchChoice` answers one specific question and reusing it for another is the reverse of this ADR. |
| ADR-001 / ADR-010 (validate at the boundary, typed error channels) | `BranchChoice.fromBranchRef`, the new smart constructor. | Compliant — it returns `Either[List[ValidationError], BranchChoice]`, the shape `BranchRef.scenario`, `BranchRef.fromString` and `ScenarioName.fromString` all return, and it replaces a pure method that threw `IllegalStateException`. The unreachability claim moves to the call site as `ZIO.die` on an effect channel (ADR-033 §5), where `ActiveBranch.resolve` already states the same claim for the composition in the other direction. |
| ADR-034 (mitigation valuation) | The guard reads trees, including their mitigations. | No interaction — the read is the ordinary load path and computes no valuation. |

**ADR-036 is amended, and the amendment reaches the constraints distillation in
the same pass** (Plan Quality Gate item 3). The amendment is not about M2-D6's
choice — the ADR already prescribes `ScenarioName` — but about two things it
does not currently say.

First, **two substitutes are accepted and the ADR names only one.** A bare
`ScenarioName` is correct where main cannot occur, which is the case for these
two errors and for `ScenarioSummary`. `BranchChoice` is correct where main is a
genuine value, which is the case for the `X-Branch` header, the changed-nodes
comparison parameters, the scenario-source body, the change-notification event
tag, and the whole of the client's branch state. The ADR gains that test, so
the next occurrence is not re-derived or decided by whichever substitute the
reader saw first.

Second, **masking versus removal.** Redacting the identifier in `toString`
(ADR-022's technique for credentials) would address exposure through a log,
which §3 names as one of the routes by which an identifier reaches a client —
"an audit log surfaced to a client". Masking is recorded as available and
insufficient: §3 also accepts the identifier in server logs outright, so
masking addresses only that one route, while removal from the wire closes the
whole boundary in both directions. Removal stays the prescription; masking is
noted so a future reader does not propose it as an equivalent.

Two places in the `adr-constraints` skill then need the same update:

- The ADR-036 negative constraint, whose fix text says to confine a value that
  embeds a confidential identifier. It gains the concrete instruction: a
  wire-facing error names the scenario, never the `BranchRef`, and the
  main-is-possible case takes `BranchChoice`.
- The `ADR-036 × ADR-004a` interaction row, which reads that such an error
  "stays branch-typed internally and is translated by its service-layer caller
  before the boundary". After this slice nothing is translated at the boundary
  on these two paths, because the error is constructed over the client-facing
  type in the first place. The row is rewritten to state the trap as it then
  stands: the branch name is the carrier of the workspace identifier, the
  branch types exist to separate the storage name from the client name, and
  reaching for `BranchRef` in anything a caller can observe is the mistake.

The skill is mirrored. `.github/skills/adr-constraints/SKILL.md` is the
canonical copy and `.claude/skills/adr-constraints/SKILL.md` must stay
byte-identical to it, so both files are edited and compared.

Mechanisms A and B themselves add no constraint and create no new interaction
between ADRs: A is a check in the storage relation ADR-032 already describes,
and B routes through the smart constructor ADR-001 already names as the
construction gate.

#### 8.19.4 Test changes

`modules/server/src/test/.../MergeConflictRuleSpec.scala` — `merged` is a pure
function over three `Option[String]`s and joins the spec that already covers
`isConflict`. Cases: both sides equal; main at base so the scenario
wins; the scenario at base so main wins; a side absent, which is a delete that
the winner's absence carries through. The spec also asserts the partition — for
every input triple, exactly one of `isConflict` and a defined `merged` applies.

`modules/server/src/test/.../ScenarioMergeServiceSpec.scala` — mechanism A's
cases go here, because its fake Irmin can return chosen blobs per path and
branch: two branches each adding a node with the same name under different node
ids refuses with both names in the message and never calls `mergeBranch`; the
same names within one tree but on a conflicting path refuses on the byte-level
conflict instead, because that check runs first; a node deleted on the winning
side contributes no name, so a rename-plus-delete pair that would look like a
duplicate in a naive union merges cleanly; two nodes with the same name in
**different** trees merge cleanly, because uniqueness is per tree.

The same spec covers mechanism B. It
constructs `ScenarioMergeServiceLive(FakeMergeIrmin(...))` and gains the
repository argument. Its fake Irmin gains `resetBranchTo`. New cases: a merged
state that loads cleanly leaves main at the merge commit and succeeds; a merged
state with one unloadable tree calls `resetBranchTo` with the pre-merge head as
`to` and fails `MergeConflict`; the same with `resetBranchTo` failing
`BranchHeadStale` fails `MergeUndoFailed` carrying the pre-merge commit; a merge
onto a main with no prior head and an unloadable result fails `MergeUndoFailed`
naming the merge commit.

The same spec also covers the preview's new outcome: a scan that finds
duplicated names and no byte-level conflict previews as
`MergePreviewResult.DuplicateNames` with the same text the refusal uses, and a
scan that finds both previews as `Conflicts`, matching `merge`'s order.

`modules/common/src/test/.../ErrorResponseSpec.scala` — one new case for
`MergeUndoFailed`: it encodes to 409 with the restore commit in a detail, and
decodes back to the same type with the same commit. Its two existing
`MergeConflict` cases are untouched, because the type does not change in this
scope.

M2-D6 adds to the same spec: no encoded response for either affected type
contains the workspace identifier, asserted by building each error for a
scenario in a known workspace and checking that the workspace id appears in
neither the message nor any detail value; and the 409 round-trip reconstructs
`MergeConflict` with the scenario name it was encoded from. Its two existing
`MergeConflict` cases change from a `BranchRef` to a `ScenarioName`. It also
changes four `ScenarioHeadStale` construction sites in
`modules/server/src/test/.../ScenarioServiceLiveSpec.scala` and
`ScenarioServiceCascadeSpec.scala`, whose assertions ignore that field and are
otherwise unchanged.

`modules/server/src/test/.../BranchChoiceWireSpec.scala` — this spec already
covers `BranchChoice`'s wire behaviour and the `"main"` reservation, so
`fromBranchRef` joins it: `BranchRef.Main`
yields `Main`; a branch composed by `BranchRef.scenario(wsId, name)` round-trips
back to `Scenario(name)` for every scenario name the refinement admits; a branch
composed for a **different** workspace yields a `Left` rather than a wrong
`Scenario`; and the prefix is the one `scenario` composed with, asserted by
composing and decomposing rather than by restating the literal.

No SPA spec changes. `ScenarioMergeState` and `MergeModal` have no specs today
— `modules/app/src/test/scala/app/state/` covers ten other state classes and
neither of these — so the new status adds no case to an existing suite. The
merge button needs no test either way, because `mergeEnabled` tests
`preview.status == "clean"` and any other status disables it; that is also what
makes adding a status safe rather than fail-open. The `app` module still has to
compile and its suite still has to be green, because `MergePreviewResponse` is
a `common` type the SPA consumes.

`modules/server/src/test/.../RiskTreeServiceLiveSpec.scala` — the stub
repository's `revert` is currently `ZIO.die`; it gains a real implementation,
and the stub gains a mode whose `getById` on `Revision.Head` fails with
`RepositoryFailure`. New cases: revert with a readable head succeeds and the
before-state reaches `handleMutation`; revert with a failing head read still
succeeds and the whole-tree notification fires instead. Pinning which
notification fired needs a recording `InvalidationHandler` stub, since the spec
currently wires the real one; the trait has three methods after this change.

`modules/server-it/src/test/.../ScenarioMergeServiceItSpec.scala` — the shared
test layer gains `RiskTreeRepositoryIrmin.layer`.

**Its existing fixtures must also become real stored trees (found at
implementation time, 2026-10-05).** Every case in this spec wrote opaque
four-byte blobs such as `"a0"` at `risk-trees/{treeId}/nodes/{nodeId}` through
`IrminClient.set`, with no `meta` and no real node JSON. That was sound while
nothing read those paths back as a tree. Mechanism B reads every tree in the
workspace through `RiskTree.fromNodes`, so a workspace of opaque blobs is a
workspace whose trees cannot be read, and the guard rejects it — correctly. The
observed failure is `Metadata missing for tree ... but nodes exist`, and it
broke five previously-passing cases. There is no code change that preserves both
the guard and those fixtures, because rejecting exactly this state is what the
guard is for. So each fixture seeds one real tree through
`RiskTreeRepository.create` (root portfolio plus two leaves, with mitigations
where the case needs them) and then writes **valid node and mitigation JSON** at
individual paths to create byte-level divergence. A leaf's `probability` and a
mitigation's override likelihood are the byte-level levers: two writes of one id
differing only there are byte-different while both staying valid. Every original
assertion keeps its intent; only the values it looks for change.

Two new cases against real Irmin, and they have to break **different**
invariants, because A runs first and would otherwise catch both. Both add a node
on each side, so both must also write the **same** root-portfolio blob listing
every new node id on both branches — `fromNodes` checks that each parent link
has a matching child link, and writing identical root bytes on both sides keeps
that path out of the conflict set:

- Mechanism A: two branches whose union gives one tree two nodes with the same
  name, with `meta` left byte-identical so the byte-level scan does not reject
  first. Assert the call failed `MergeConflict` naming the duplicated name, and
  that main's head is unchanged — no commit was written.
- Mechanism B: two branches that break an invariant A does not look at.
  Seed-variable identifier distinctness is the natural one, since each branch
  draws `highWater + 1` independently and the two leaves then collide. Assert
  the call failed `MergeConflict`, and that main's head is back at the
  pre-merge commit — a commit was written and the pointer was moved off it.

The second case is also the one that shows the two mechanisms are layered
rather than duplicated: A cannot catch it, and B does.

`modules/server-it/src/test/.../TreeRevertItSpec.scala` — one new case: write a
tree whose stored state breaks a `fromNodes` invariant, confirm `getById` at
head fails, then revert through the service and confirm the tree loads again.
Its layer gains the whole notification stack, because the case goes through
`RiskTreeService.revertTree` rather than the repository.

The broken state cannot be built with `RiskTree.fromNodesUnsafe`, which
validates and throws (`RiskTree invariant violated: duplicate node name(s)`,
observed 2026-10-05). It is written one blob at a time instead —
`IrminClient.set` of a valid leaf carrying a sibling's name at its own node
path — which is both the only way to reach the state and the faithful one,
since writing one path at a time is exactly what the merge does.

#### 8.19.5 Verification plan

```bash
sbt 'commonJVM/test; server/test'
sbt app/test
# clear leaked per-run Docker state first (register-dev skill, Mechanism 1)
docker ps -a --filter name=register_it_ -q | xargs -r docker rm -f; docker network ls --filter name=register_it_ -q | xargs -r docker network rm; docker volume ls --filter name=register_it_ -q | xargs -r docker volume rm
sbt 'serverIt/test'
```

Each must report success. The integration tier needs the
`local/irmin-prod:3.11-p1` image, which is present; the guard depends on the
same patched image the merge path already requires, because an unpatched Irmin
silently swallows a conflicting merge.

#### 8.19.6 Decisions raised when the slice was written — all three ruled

The complex review of this slice's code added two more rulings and one open
decision; they are in §8.19.8. M2-D9 is open, so this slice does not currently
confer implementation coverage for the merge-undo path.

- **M2-D6 — the branch value in wire-facing errors. RULED (user, 2026-10-04):
  a `ScenarioName`.** `MergeConflict` and `ScenarioHeadStale` were declared
  over `BranchRef`, which embeds the `WorkspaceId` in a scenario branch name.
  `ScenarioController` passes both failures to the Tapir error output
  untranslated, so the encoder wrote that identifier into the response message
  and a detail field on every merge conflict and every stale-head scenario
  delete. ADR-036 forbids it and names this exact code as its bad example.

  `BranchChoice` was the other candidate, and the decision against it is the
  one already recorded on `ScenarioSource`: `BranchChoice` answers "which
  branch does this request operate on", and reusing it for a different question
  is the reverse of ADR-018. These errors answer "which scenario failed", where
  main cannot occur, so they take the same bare `ScenarioName` that
  `ScenarioSummary` carries for the same reason. Exact signatures: §8.19.2b.

  A sweep of every production `BranchChoice` site was run before this was
  implemented and found none that should change: each one is a place where main
  is a genuine value, on the server and in the client alike. The sweep's result
  is recorded in §8.19.2b's reasoning and in the ADR-036 amendment, which gains
  the test for choosing between the two accepted substitutes.

- **M2-D7 — whether mechanism A joins this slice. RULED (user, 2026-10-04):
  A ships in this slice.** M2-D3b ruled A and B together, so the slice closes
  M2-D3b rather than leaving half of it ruled and unbuilt. A's exact signatures
  are §8.19.2.

- **M2-D8 — what the merge preview reports. RULED (user, 2026-10-04): extend
  both shapes.** Without this, mechanism A creates a case where the preview
  reports a clean merge and the merge is then refused, and the SPA surfaces
  that preview — `ScenarioMergeState` loads it and `MergeModal` renders "No
  conflicts — merging applies this scenario's changes to main." with the merge
  button enabled. `MergePreviewResult` gains a `DuplicateNames` case and
  `MergePreviewResponse` gains an optional `duplicateNames` field carrying the
  same rendered line the merge refusal uses. The rejected alternative was
  reporting the names through the existing conflict list: it needs no new
  field, but it puts a node name in a slot every consumer treats as a storage
  path, including a modal heading that says so. Exact signatures: §8.19.2d.

#### 8.19.7 File inventory (delta)

Most of what this slice edits is already on the inventory:
`AppError.scala`, `ErrorResponse.scala`, `OpaqueTypes.scala`, `RiskNode.scala`,
`ScenarioMergeService.scala`, `RiskTreeServiceLive.scala`,
`RiskTreeRepositoryIrmin.scala`, `InvalidationHandler.scala`,
`Application.scala`, `ErrorResponseSpec.scala`,
`ScenarioMergeServiceItSpec.scala` and `TreeRevertItSpec.scala` all appear
there already, so mechanism A needs no inventory change of its own. Seven paths
are new, three of which are already amended in:

Mechanism B:

- `modules/common/src/main/scala/com/risquanter/register/domain/errors/ValidationErrorCode.scala`
- `modules/server/src/main/scala/com/risquanter/register/infra/irmin/IrminClient.scala`
- `modules/server/src/main/scala/com/risquanter/register/infra/irmin/IrminClientLive.scala`

M2-D8, the preview's fourth outcome:

- `modules/common/src/main/scala/com/risquanter/register/http/responses/ScenarioMergeResponse.scala`
- `modules/server/src/main/scala/com/risquanter/register/http/controllers/ScenarioController.scala`
- `modules/app/src/main/scala/app/components/MergeModal.scala`

M2-D6, the scenario name in wire-facing errors:

- `modules/server/src/main/scala/com/risquanter/register/services/ScenarioServiceLive.scala`

The inverse constructor and the `requireMain` cleanup (§8.19.2c) add nothing:
`OpaqueTypes.scala`, `RiskTreeServiceLive.scala` and
`RiskTreeRepositoryInMemory.scala` are all already listed.

Two files that might be expected here and are not needed.
`ScenarioEndpoints.scala` keeps its declared output type — `MergePreviewResponse`
gains a field, it is not replaced — and `ScenarioMergeState.scala` holds that
same type, so neither changes.

Every `IrminClient` implementation the new trait method reaches is either
`IrminClientLive` or a stub under `modules/server/src/test` —
`ScenarioControllerSpec`, `RiskTreeReadConsistencySpec`,
`ScenarioMergeServiceSpec` and `ScenarioServiceLiveSpec`. Those four,
`ScenarioServiceCascadeSpec`, and the `common` unit specs are covered by the
same-module test authorization, because the inventory lists files under
`modules/server/src/main` and `modules/common/src/main`. `modules/server-it` has
no `src/main`, so its specs need explicit entries, and both of the ones this
slice touches already have them. No `app` test changes, so the `app` module's
test authorization is not needed.

The paths the hook matches live in
`docs/dev/plans/PLAN-RISKTRANSFORM-INVENTORY.md`, which only the user writes.

Three files outside `modules/` are edited and need no inventory entry, because
the hook gates only `modules/**` and `build.sbt`:
`docs/dev/decision-records/ADR-036-confidential-internal-identifiers.md`, and
the two mirrored copies of the constraints distillation,
`.github/skills/adr-constraints/SKILL.md` and
`.claude/skills/adr-constraints/SKILL.md`. The hook refuses agent writes to
`.claude/protocol/`, `.claude/hooks/`, `.claude/bin/` and
`.claude/settings.json`, none of which this touches.

#### 8.19.8 Complex-review rulings (2026-10-07)

A complex design-and-correctness review of this slice's uncommitted code
produced seven findings. Two are ruled here. One is this slice's first open
decision since §8.19.6 was written, because the ruled direction turns out to
need a shape the review did not describe.

- **M2-D9 — the undo can restore main to a baseline that predates another
  request's commit. RULED (user, 2026-10-07): close the race at its source
  rather than detect it afterwards.** `ScenarioMergeServiceLive.merge` reads
  main's head into `mainBefore` in one round trip and merges in another.
  `IrminClient.mergeBranch` carries no expected head, so Irmin merges against
  main's actual head at the moment the mutation runs. A commit that lands in
  that gap becomes a parent of the merge commit. The guard's undo then resets
  main to `mainBefore`, which discards that commit. The compare-and-set on
  `resetBranchTo` does not catch it, because nothing moved after the merge
  commit, so the undo succeeds and nothing is reported.

  **The ruled direction cannot be implemented as an added parameter.** Irmin's
  mutation is `merge_with_branch(branch:, from:, info:)`, built by
  `IrminQueries.mergeWithBranch`. It accepts no expected-head argument. The
  project compiles Irmin from source only to carry an existing patch, so
  adding a resolver argument would mean extending that patch. The atomic
  primitive that does exist is `test_and_set_branch(branch:, test:, set:)`,
  already used by `createBranchAt`, `deleteBranch` and `resetBranchTo`.

  Two shapes implement the ruling with the primitives that exist today, and
  they differ in what else they change. That is the open decision below.

- **M2-D10 — one definition of node-name uniqueness. RULED (user,
  2026-10-07): the cross-checks use the same uniqueness semantics the domain
  validation enforces.** The rule "which names in this collection occur more
  than once" is written three times. `RiskTree.requireDistinctNodeNames`
  groups on `node.name.value`. `RiskTreeRequests.requireUniqueNames` groups on
  the refined name. `ScenarioMergeService.duplicateNodeNames` groups on the
  refined name per tree. All three agree today, and `SafeName`'s whitelist
  admits no non-ASCII character, so no normalisation difference can arise
  between them. What is missing is a single definition, which
  `SeedVarId.requireDistinct` already provides for the sibling rule — its
  scaladoc states the split: "The rule itself is defined once on the SeedVarId
  companion; this boundary layer contributes only the request-scoped field
  path."

  The detection moves to the `SafeName` companion in
  `modules/common/src/main/scala/com/risquanter/register/domain/data/iron/OpaqueTypes.scala`:

```scala
  /** The names occurring more than once in `names`, ascending. One definition
    * of node-name uniqueness: the request boundary, `RiskTree.fromNodes` and
    * the merge name scan all read it, so the three cannot drift apart.
    */
  def duplicates(names: Seq[SafeName]): List[SafeName] =
    names.groupBy(identity).collect { case (n, group) if group.sizeIs > 1 => n }
      .toList.sortBy(_.value)
```

  The three callers keep their own field path, error code and message, because
  each reports against a different locator and each message is asserted by an
  existing test. Only the detection is shared:

```scala
  // RiskTree.requireDistinctNodeNames
  private def requireDistinctNodeNames(nodes: Seq[RiskNode]): Validation[ValidationError, Unit] =
    SafeName.duplicates(nodes.map(_.name)) match
      case Nil  => Validation.succeed(())
      case dups => Validation.fail(ValidationError(
        field = "nodes.name",
        code = ValidationErrorCode.AMBIGUOUS_REFERENCE,
        message = s"duplicate node name(s): ${dups.map(_.value).mkString(", ")}"
      ))
```

```scala
  // RiskTreeRequests.requireUniqueNames
  private[requests] def requireUniqueNames(allNames: Seq[SafeName.SafeName]): Validation[ValidationError, Set[SafeName.SafeName]] =
    SafeName.duplicates(allNames) match
      case Nil  => Validation.succeed(allNames.toSet)
      case dups => Validation.fail(ValidationError(
        "request.names",
        ValidationErrorCode.AMBIGUOUS_REFERENCE,
        s"Duplicate names: ${dups.map(_.value).mkString(", ")}"
      ))
```

```scala
  // ScenarioMergeService.duplicateNodeNames — the per-tree grouping stays and
  // the inner duplicate detection becomes the shared one.
      pairs
        .groupMap(_._1)(_._2)
        .view
        .mapValues(SafeName.duplicates)
        .filter(_._2.nonEmpty)
        .toMap
```

  `requireDistinctNodeNames` grouped on the unrefined `String` and sorted the
  raw values. It now groups on the refined name and renders at the message.
  The rendered text is unchanged for every input, because the value
  `SafeName.duplicates` sorts by is the same string the old code sorted.

  **What this ruling does not change.** The names `"Server Outage"` and
  `"Server  Outage"` stay distinct, because `SafeName` permits a space and
  applies no whitespace normalisation. Hypertext collapses repeated
  whitespace, so those two can render identically in the interface. That
  property belongs to `SafeName`'s own refinement rather than to any of the
  three callers, and this ruling makes all three inherit it from one place
  instead of three. Changing the refinement is a separate question about
  display names and is not part of this slice.

##### M2-D9 — RULED (user, 2026-10-07): Shape 1

The two shapes are described below for the record. Shape 1 is ruled, and its
exact signatures are §8.19.9. Two elements of it were not visible when the
shapes were written, and both widen its scope:

- **`BranchRefConstraint` has to admit a third branch form.** The constraint is
  `Match["^(main|scenarios\\.[a-z0-9][a-z0-9_-]{0,63}\\.[a-z0-9][a-z0-9_-]{0,63})$"]`,
  so a staging branch name cannot be refined today. Widening it changes a type
  whose whole purpose is to prove a branch reference is either main or a
  workspace-scoped scenario, so `BranchChoice.fromBranchRef` has to refuse the
  new form explicitly rather than rely on refinement failing.
- **`MergeUndoFailed` loses its only producer and becomes dead.** Shape 1 never
  publishes an unvalidated merge, so there is no undo and nothing for the type
  to report. It is removed from `AppError.scala`, from `ErrorResponse.encode`,
  from the `decode` reconstruction at `ErrorResponse.scala:88`, from
  `GlobalError.scala`, and from its tests.

##### The two shapes as presented

**Shape 1 — merge off to the side, publish with a compare-and-set.** Create a
scratch branch at `mainBefore`, merge the scenario into the scratch branch,
run the guard against the scratch head, then move main with
`test_and_set_branch(main, test = mainBefore, set = scratchHead)`. Delete the
scratch branch at the end.

This closes M2-D9 and also removes the interruption window the review reported
as a separate finding: nothing reaches main until the guard has passed, so
there is no state to undo, `MergeUndoFailed` loses its only producer, and an
interruption at any point leaves main exactly as it was. It needs a
workspace-scoped scratch branch name on `BranchRef`, which embeds the
`WorkspaceId` like every other `BranchRef` and so never reaches a client
(ADR-036). One user action still produces one commit, because the branch moves
are pointer writes and create no commits (ADR-004a).

**What Shape 1 costs in the store.** A branch in Irmin is a mutable name
pointing at a commit, not stored content. `createBranchAt` issues
`test_and_set_branch(branch, test: null, set: <existing hash>)` and
`deleteBranch` issues `test_and_set_branch(branch, test: <head>, set: null)`;
neither creates a commit. The merge commit itself is created in both shapes,
because the guard can only read a merged state that exists. A rejected merge
therefore leaves an unreachable commit under both shapes, which is already the
case today — `resetBranchTo`'s scaladoc states it: "Commits left off the branch
stay reachable by hash." Shape 1's whole extra cost over Shape 2 is two
branch-name writes per merge, one to create the scratch name and one to remove
it. `ScenarioServiceLive` already creates and deletes branches this way for
every scenario.

**Shape 2 — keep the merge on main and refuse an unsafe undo.** Leave the
merge where it is. Before resetting, read the merge commit's parents —
`IrminCommit.parents: List[String]`, already selected by
`IrminQueries.mergeWithBranch` — and require that `mainBefore` is among them.
When it is not, another commit entered the merge, so refuse the automatic undo
and fail with `MergeUndoFailed`.

**That check is wrong as stated, because of the fast-forward case.**
`mergeBranch`'s scaladoc says it returns "The merge commit (fast-forwarded head
when `into` had not moved since the fork)". When main has not moved, there is no
two-parent commit: main simply advances to the scenario's head, whose parent is
the scenario's previous commit. A scenario carrying two or more commits
therefore returns a head whose parents do not include `mainBefore`, and the
check would refuse a perfectly safe undo. The case where main *has* moved is the
one the existing integration test pins —
`IrminMergeSemanticsSpec.scala:77` asserts
`mergeCommit.parents.toSet == Set(branchHead.hash, mainHead.hash)` after a write
to main since the fork — so the two-parent shape is established and the
fast-forward shape is not.

The repair is to branch on the parent count: two or more parents means a real
merge, and then `mainBefore` must be among them; fewer means a fast-forward,
which is only possible when main's head was an ancestor of the scenario head,
which cannot hold if a commit had landed on main. That last step is an inference
about Irmin's merge semantics rather than something this repository states or
tests, so Shape 2 additionally requires an integration test establishing the
fast-forward commit's parent shape before the check can be trusted.

Shape 2 honours the ruling's intent, in that no commit is discarded. It leaves
main holding an invalid tree whenever the check refuses, and it leaves the
interruption window to be closed as its own separate change.

**Why this is asked rather than chosen.** Shape 1 subsumes a decision that was
presented separately, and it deletes the undo path §8.19.2a specifies. It also
deletes the only producer of `MergeUndoFailed`, whose typed form
`docs/archive/plans/DONE-PLAN-TYPED-ERROR-STRUCTURE.md` §3.2 specifies, so that plan's
Phase 1 has different content depending on this ruling and should not start
first. All three are changes to approved plan text, so they are the user's to
rule rather than a detail of implementing M2-D9.

#### 8.19.9 Exact signatures — M2-D9 Shape 1 — LANDED 2026-10-07

Implemented and green across `commonJVM`, `server`, `app` and `serverIt`. Two
things differ from the signatures as first written, both named in place below:
`getBranch` is a fourth method accepting either branch kind, and
`MergeStagingRef.forScenario` keeps its prefix private to its own companion
rather than exposing a `stagingPrefix` on `BranchRef`, because
`BranchChoice.fromBranchRef` no longer needs to refuse by it.

**The staging branch is its own type, and `BranchRefConstraint` is untouched.**
A branch someone owns and a branch that exists for the duration of one merge
are different concepts with different valid-value sets, so the refinement is
what distinguishes them. The three low-level operations both kinds share are
named by a sealed supertype, following `OpaqueTypes.scala`'s own existing
`sealed trait UserId`. All of it is in
`modules/common/src/main/scala/com/risquanter/register/domain/data/iron/OpaqueTypes.scala`,
because a sealed trait's cases must share its file.

```scala
/** A branch name the store can be told to create, merge into, or delete.
  *
  * Two cases, and they are not interchangeable. `BranchRef` is a branch with a
  * lineage someone owns — main, or a scenario — so it can be read, written,
  * listed, and converted to its client-facing `BranchChoice`.
  * `MergeStagingRef` exists for the duration of one merge: it is created,
  * merged into, published from, and deleted. Nothing reads it and it has no
  * client-facing form.
  */
sealed trait StoreBranch:
  def name: String
```

```scala
case class BranchRef(toBranchRef: BranchRefStr) extends StoreBranch:
  def name: String = toBranchRef
```

```scala
type MergeStagingRefConstraint =
  Not[Blank] & MaxLength[160] &
  Match["^merge-staging\\.[a-z0-9][a-z0-9_-]{0,63}\\.[a-z0-9][a-z0-9_-]{0,63}$"]

type MergeStagingRefStr = String :| MergeStagingRefConstraint

/** The branch a scenario's merge is assembled on before it is published to
  * main. Embeds the `WorkspaceId`, so it is confined exactly as `BranchRef` is
  * and never crosses the client boundary (ADR-036) — and unlike `BranchRef` it
  * has no client-facing form to convert to. The constraint is narrower than
  * `BranchRefConstraint`: it admits no `main` alternative, because a staging
  * branch is never main.
  */
case class MergeStagingRef(toBranchRef: MergeStagingRefStr) extends StoreBranch:
  def name: String = toBranchRef

object MergeStagingRef:
  private def prefix(wsId: WorkspaceId): String =
    s"merge-staging.${wsId.value.toLowerCase}."

  /** Named from the scenario rather than randomly, so a second merge of the
    * same scenario while one is in flight is refused by `createBranchAt`
    * rather than interleaved with it. */
  def forScenario(wsId: WorkspaceId, name: ScenarioName.ScenarioName): Either[List[ValidationError], MergeStagingRef] =
    s"${prefix(wsId)}${name.value}"
      .refineEither[MergeStagingRefConstraint]
      .left.map(err => List(ValidationError(
        field = "branch",
        code = ValidationErrorCode.INVALID_FORMAT,
        message = s"Merge staging branch is invalid: $err"
      )))
      .map(MergeStagingRef(_))
```

`BranchChoice.fromBranchRef` is **unchanged**. It takes a `BranchRef`, and a
`MergeStagingRef` is not one, so the case it would otherwise have to reject
cannot be constructed. No runtime refusal arm is added anywhere.

**Four signatures accept either kind**, in `IrminClient.scala`'s trait and its
accessor object. The remaining nine branch-taking client methods, the four
repository methods, the history service and the merge scan all keep
`BranchRef`:

```scala
  def createBranchAt(branch: StoreBranch, at: CommitHash): IO[IrminError, Unit]
  def deleteBranch(branch: StoreBranch, currentHead: CommitHash): IO[IrminError, Unit]
  def mergeBranch(from: BranchRef, into: StoreBranch, message: String): IO[IrminError, IrminCommit]
  def getBranch(branch: StoreBranch): IO[IrminError, Option[IrminBranch]]
```

`from` stays `BranchRef`: only a branch someone owns is ever merged.

`getBranch` is the fourth, and it was not in this section when the signatures
were first written. The staging branch's cleanup deletes it, and
`deleteBranch`'s compare-and-set needs the head it is deleting, so the cleanup
reads the branch. The alternative was to carry the last known staging head in a
`Ref` and delete with that, which avoids the read but is wrong exactly when it
matters: if the head is not what the flow assumed, the delete fails and the
staging branch survives to block the next merge of that scenario. Reading the
store is the robust form.

`IrminQueries.scala`'s `mergeWithBranch`'s `into` parameter, `testAndSetBranch`'s
`branch` parameter, and the private `branchSelector` and `branchArg` helpers
take `StoreBranch` and read `.name`.

**The two compare-and-set failures carry either kind**, because
`IrminClientLive` builds them from the branch it was handed. In
`modules/common/src/main/scala/com/risquanter/register/domain/errors/AppError.scala`:

```scala
case class BranchAlreadyExists(branch: StoreBranch) extends IrminError
case class BranchHeadStale(branch: StoreBranch, expectedHead: CommitHash) extends IrminError
```

**A staging failure is a different situation from a scenario failure, and the
type says so.** `BranchAlreadyExists` in `IrminClient`'s vocabulary means "the
precondition did not hold"; it does not say which precondition, and a reader of
the error cannot tell a taken scenario name from a merge already running. Two
domain errors name the two situations, each carrying only the scenario, so
neither can hold a workspace identifier by construction:

```scala
/** A merge of this scenario is already running. The staging branch its merge
  * assembles on is named from the scenario, so a second concurrent merge of
  * the same scenario is refused here rather than interleaved with the first.
  * Retriable once the first finishes. */
case class MergeAlreadyRunning(scenario: ScenarioName.ScenarioName) extends SimError {
  override def getMessage: String =
    s"A merge of scenario ${scenario.value} is already running"
}

/** Main changed while this merge was being assembled, so the merge was not
  * published. Nothing was written to main. Re-run the preview and retry. */
case class MergeTargetMoved(scenario: ScenarioName.ScenarioName) extends SimError {
  override def getMessage: String =
    s"Main changed while merging scenario ${scenario.value}; re-run the preview and retry"
}
```

The staging flow translates at the call site, which is the pattern
`ScenarioServiceLive` already uses for `BranchAlreadyExists`:

```scala
      _ <- irmin.createBranchAt(staging, mainBefore)
             .catchSome { case BranchAlreadyExists(_) => ZIO.fail(MergeAlreadyRunning(name)) }
      …
      _ <- irmin.moveBranchTo(BranchRef.Main, expectedHead = mainBefore, to = staged)
             .catchSome { case BranchHeadStale(_, _) => ZIO.fail(MergeTargetMoved(name)) }
```

So `BranchAlreadyExists` and `BranchHeadStale` never leave the staging flow
untranslated, and the two safety-net encoders stay unreachable from it.

Two error codes are added to
`modules/common/src/main/scala/com/risquanter/register/domain/errors/ValidationErrorCode.scala`,
because no existing code distinguishes these from an ordinary version conflict:

```scala
  case MERGE_ALREADY_RUNNING extends ValidationErrorCode("MERGE_ALREADY_RUNNING", "A merge of this scenario is already running")
  case MERGE_TARGET_MOVED extends ValidationErrorCode("MERGE_TARGET_MOVED", "The merge target changed before the merge was published")
```

Both errors encode to 409 with the scenario in a detail row, and
`GlobalError.scala` classifies both as the conflict banner alongside the other
merge outcomes. `DONE-PLAN-TYPED-ERROR-STRUCTURE.md` §3.1 folds `MergeTargetMoved`
into `MergeRefusal.ConcurrentChange`, which is the same information in that
plan's shape.

**The guarded branch move is renamed**, because after this change its only use
moves a branch forward and the name `resetBranchTo` would say the opposite. In
`modules/server/src/main/scala/com/risquanter/register/infra/irmin/IrminClient.scala`,
both the trait method and the accessor:

```scala
  /** Point `branch` at `to`, but only while its head is still `expectedHead`
    * (Irmin `test_and_set_branch` with both sides present).
    *
    * The compare-and-set is what makes the move safe in either direction: a
    * write that landed on the branch since `expectedHead` was observed makes
    * the move fail rather than discard that write. Commits left off the branch
    * stay reachable by hash.
    *
    * @see BranchHeadStale — the compare-and-set was rejected because the
    *      branch's head is no longer `expectedHead`; nothing was moved and
    *      nothing was discarded.
    */
  def moveBranchTo(branch: BranchRef, expectedHead: CommitHash, to: CommitHash): IO[IrminError, Unit]
```

Four test doubles override it and are renamed with it:
`RiskTreeReadConsistencySpec.scala:148`, `ScenarioServiceLiveSpec.scala:55`,
`ScenarioMergeServiceSpec.scala:128` and `ScenarioControllerSpec.scala:71`.

**The merge assembles on the staging branch and publishes once.** In
`modules/server/src/main/scala/com/risquanter/register/services/ScenarioMergeService.scala`:

```scala
  /** Assemble the merge on a staging branch, validate it there, and publish it
    * to main with one compare-and-set against the head observed before the
    * merge began.
    *
    * Main is never pointed at an unvalidated commit. A guard failure discards
    * the staging branch and leaves main untouched, so there is no undo. A
    * commit landing on main while the merge runs makes the publish fail rather
    * than be absorbed and later discarded, and the caller retries. An
    * interruption at any point leaves main as it was.
    *
    * The staging branch is removed on every exit path. Its name is derived
    * from the scenario, so a concurrent merge of the same scenario is refused
    * by `BranchAlreadyExists` rather than interleaved.
    */
  private def mergeOnStaging(
    wsId: WorkspaceId,
    name: ScenarioName.ScenarioName,
    scenarioBranch: BranchRef,
    mainBefore: CommitHash
  ): Task[CommitHash]
```

```scala
  /** Fails when any tree in the workspace would not load at `staged`.
    *
    * Nothing has been published to main at this point, so a failure needs no
    * repair: the caller discards the staging branch. The repository's own
    * failure text goes to the log and nowhere else.
    */
  private def guardStagedState(
    wsId: WorkspaceId,
    scenario: ScenarioName.ScenarioName,
    staged: CommitHash
  ): Task[Unit]
```

The publish failure is a refusal the caller can act on, not a server fault. It
fails `MergeTargetMoved`, which carries only the scenario name, so nothing
internal reaches the client:

```scala
      _ <- irmin.moveBranchTo(BranchRef.Main, expectedHead = mainBefore, to = staged)
             .catchSome { case BranchHeadStale(_, _) => ZIO.fail(MergeTargetMoved(name)) }
```

**`mainBefore` becomes required rather than optional.** The current signature
threads `Option[CommitHash]` and dies on `None`. Shape 1 cannot proceed without
it at all, so the read happens once and fails the effect. The refinement of the
hash stays a separate step, because `ScenarioBranchOps.refineCommitHash` returns
an effect:

```scala
      mainBefore <- irmin.mainBranch.map(_.flatMap(_.head))
                      .flatMap {
                        case Some(c) => ScenarioBranchOps.refineCommitHash(c.hash)
                        case None    => ZIO.fail(RepositoryFailure("main has no head"))
                      }
```

**`MergeUndoFailed` is removed.** It has one producer, which this change
deletes. The removals are `AppError.scala:193`, the `encode` case at
`ErrorResponse.scala:189`, `makeMergeUndoFailedResponse` at
`ErrorResponse.scala:335`, the `decode` reconstruction at
`ErrorResponse.scala:88`, the classification at `GlobalError.scala:96`, and the
four assertions in `ErrorResponseSpec.scala` at `:200`, `:295`, `:298` and
`:301`–`:303`. `DONE-PLAN-TYPED-ERROR-STRUCTURE.md` §3.2 drops the type from its own
specification in consequence.

**Tests.** `ScenarioMergeServiceSpec.scala`'s `FakeMergeIrmin` gains the branch
operations the staging flow uses and models merging against the target branch's
current head rather than returning a canned commit, which is what lets a test
move main between the staging merge and the publish. The replaced case at
`:418`, "a refused undo fails MergeUndoFailed carrying the pre-merge commit",
becomes "a commit landing on main during the merge makes the publish fail and
leaves that commit in place". `ScenarioMergeServiceItSpec.scala` gains the same
scenario against real Irmin, plus one case asserting the staging branch is gone
after both a successful and a refused merge.

#### 8.19.10 Exact signatures — TES-D-4's wire status, as it affects this slice

`MergePreviewResponse.status` becomes a closed type. The type cannot be the
server's `MergePreviewResult`: that enum lives in `ScenarioMergeService.scala`
under `modules/server`, which is not cross-compiled, so the Scala.js client
cannot see it. `ChangedNodesResponse.scala` records the same constraint for its
own sibling — "`modules/server`, service-layer only — not cross-compiled, hence
the `String` status here rather than sharing the domain enum directly".

No closed type in `modules/common` carries these four outcomes, so one is added,
co-located with the response it belongs to in
`modules/common/src/main/scala/com/risquanter/register/http/responses/ScenarioMergeResponse.scala`
and following `ValidationErrorCode`'s shape — a value-carrying enum with string
codecs whose decoder fails on an unrecognised value:

```scala
/** The outcome of a merge preview as the wire carries it: the shared, closed
  * restatement of the server's `MergePreviewResult`, which is not
  * cross-compiled. The client matches on it exhaustively.
  */
enum MergePreviewStatus(val wire: String):
  case Clean           extends MergePreviewStatus("clean")
  case Conflicts       extends MergePreviewStatus("conflicts")
  case DuplicateNames  extends MergePreviewStatus("duplicate-names")
  case ScenarioMissing extends MergePreviewStatus("missing-scenario")

object MergePreviewStatus:
  given JsonEncoder[MergePreviewStatus] = JsonEncoder[String].contramap(_.wire)
  given JsonDecoder[MergePreviewStatus] = JsonDecoder[String].mapOrFail { s =>
    MergePreviewStatus.values.find(_.wire == s)
      .toRight(s"Unknown merge preview status: $s")
  }
```

```scala
final case class MergePreviewResponse(
  status: MergePreviewStatus,
  conflicts: List[MergeConflictEntry],
  duplicateNames: Option[String] = None
)
```

The four wire strings are unchanged, so no deployed response body changes shape.
The Tapir schema follows `BranchChoice`'s, in
`modules/common/src/main/scala/com/risquanter/register/http/codecs/IronTapirCodecs.scala`:

```scala
  given Schema[MergePreviewStatus] = Schema.string.map[MergePreviewStatus](
    (s: String) => MergePreviewStatus.values.find(_.wire == s)
  )(_.wire)
```

`MergeModal.renderPreview`'s `case _ =>` arm is replaced by the four named
cases. The project compiles an inexhaustive match as an error, so a fifth
outcome added later cannot reach the client unhandled.

---

## 9. Domain-invariant hardening (immediate follow-up to M1R)

**Status:** elevated to the implementation-grade plan
[DONE-PLAN-DOMAIN-INVARIANT-HARDENING.md](../../archive/plans/DONE-PLAN-DOMAIN-INVARIANT-HARDENING.md), which
supersedes this design-stage sketch — it carries the exact signatures, file
inventory, hook token, and resolved decisions. The text below is retained as the
originating design record.

**Motivation (surfaced by M1R's bounds work, 2026-08-13).** Two gaps, both
pre-existing, neither introduced by M1R:
1. `RiskTree` and `TreeIndex` are the **only two aggregate types with public
   constructors** — `RiskLeaf`, `RiskPortfolio`, `Mitigation`,
   `ResultTransformSpec`, `LossDistribution` all use
   `private` + a smart constructor. So every invariant `RiskTree.fromNodes` /
   `TreeIndex.fromNodes` validates (unique ids, root-exists, and the new
   mitigation/step counts) is **bypassable** via `apply` / `.copy`.
2. **The HTTP request body-size limit is implicit and wrong-sized.** zio-http's
   `Server.Config.default` sets `requestStreaming = Disabled(102400)` — a 100 KiB
   cap the server inherits unchanged, so it is undocumented, unconfigurable, and
   (if it binds through the tapir interpreter) rejects valid large trees. The
   original "none found" reading missed the zio-http default; the elevated plan
   replaces the implicit cap with an explicit, configurable 8 MiB limit so an
   oversized payload is rejected before the decoder allocates it.

Three levers, in descending value. This is a **new phase with its own
implementation-grade elevation, file inventory, and hook token** — it does NOT
ride M1R's approval. Sequenced immediately after M1R.

**Lever 1 — Close the aggregate constructors (highest value).** Make
`RiskTree` and `TreeIndex` `final case class … private`, matching the rest of
the domain. `fromNodes` / `fromNodesUnsafe` become the sole gates, so ALL their
invariants — including the M1R count bounds sitting in `validateMitigations` —
become unbypassable at every construction site (`apply`, `.copy`, internal
builders, merges). Route the direct `RiskTree(...)` / `TreeIndex(...)`
construction sites (the ~7 in tests) through the smart constructors /
`fromNodesUnsafe`. **Compile-verification gate:** confirm the tapir `Schema`
auto-derivation (`generic.auto.*`) + zio-json codec still compile with a private
primary constructor; if they do not, switch `RiskTree`/`TreeIndex` to an
explicit `Schema` (`Schema.any` or hand-derived) — the pattern `Mitigation`
already uses. Verify green before committing the lever (convention-vs-hygiene
rule).

**Lever 2 — Reify tree-level collection bounds as Iron `MaxLength` types
(defense-in-depth; uniform or not at all).** Introduce `MaxLength`-refined
collection types for EVERY tree-level collection in one pass — `RiskTree.nodes`
and the `TreeIndex` maps, `RiskTree.mitigations`, `TransformPipeline.steps`,
`RiskPortfolio.children`, `RiskLeaf.percentiles`/`quantiles` — never a subset
(a half-refined domain is worse than a uniformly validated one). With Lever 1
in, the marginal value is defense through `fromNodesUnsafe` and internal
builders. Empty defaults become named safe-empty constants. First collection
refinement in the codebase — verify Iron collection `MaxLength` + zio-json +
Scala.js compile. Lowest-value lever; adopt only if the type-advertised bound is
judged worth the friction over Levers 1+3.

**Lever 3 — Bound the pre-allocation DoS at the transport boundary (the real
attacker-facing control).** Configure an HTTP request body-size limit in the
zio-http / tapir server so an oversized payload is rejected before the decoder
allocates it. This is the ONLY lever that addresses the decode-time allocation
vector, and it is independent of the type/validator layer. Locate the server
options (appears unset — verify) and set a limit.

**Open sub-decisions (resolve at elevation):**
- Max values per collection: `nodes`, `children`, `percentiles`/`quantiles`
  array length, body-size limit (bytes). (`mitigations` = 1000, `steps` = 10
  already set by §8.4-2, `steps` revised 2026-08-14.)
- Whether Lever 2 is adopted at all, or Levers 1 + 3 suffice.
- Whether to codify "aggregate types have private constructors" as an ADR
  (correct-by-construction rule), and add the body-size row to ADR-029. ADR-034
  Decision 4 already fixes this for `RiskResultGroup` (stays private, no
  exception); a dedicated ADR would generalize that to `RiskTree` / `TreeIndex`.

**ADR bearing:** strengthens ADR-001 / ADR-010 correct-by-construction; ADR-029
(input/DoS defence) gains the body-size-limit control. A dedicated
aggregate-constructor-privacy ADR is a candidate — it would lift ADR-034
Decision 4's `RiskResultGroup` rule to the remaining public-constructor
aggregates (`RiskTree`, `TreeIndex`).

## Task — user-documentation stub: targeting semantics under node renames

Create the user-facing documentation stub for mitigation targeting, and include
in it a **required, explicit note on how a mitigation's targeting behaves when a
node is renamed or deleted.** This is a mandatory user-facing note, not optional
background: targeting behaviour under renaming is non-obvious and differs by which
predicate the author used.

> **Amended by §7.6.12 decision 16 (2026-11-13):** a stored predicate holds
> identifiers only, because the browser rewrites every name and the server
> refuses a name. The note
> below describes predicates stored with names, which is what the code does
> until that rewrite is built. When it is built, the note states instead that a
> rename changes no mitigation's scope, and that a predicate cannot follow a
> name onto a different node. For a deleted node it states that the node leaves
> the target set, the rest of the predicate still applies, and nothing is
> reported (§7.6.12 decision 14).

The note must state, in user terms:

- **Name-based targeting re-scopes dynamically.** A targeting predicate written
  with `named_risk(x, "…")` (or a bare quoted node name in a node slot) is resolved
  by *name against the current tree* every time the mitigation's scope is computed.
  A node newly matching that name is auto-included; a node whose name no longer
  matches — because it was renamed or deleted — silently drops out of scope. When
  a referenced name resolves to nothing, the mitigation's scope has **drifted**;
  this is surfaced as a per-mitigation drift signal (the mitigation applies to
  nothing until the predicate resolves again), not an error.
- **Id-based targeting is rename-stable.** A predicate written with
  `risk_id(x, "…")` references the node's stable id, which does not change on
  rename, so its scope is unaffected by renames.
- **Guidance for the author.** Use `named_risk(…)` when the scope should track a
  *name* (and pick up any future node given that name). If stability across renames
  is wanted — the scope should stay pinned to *this specific node* regardless of
  what it is later called — phrase the targeting explicitly with `risk_id(…)`.

**Authoring constraint:** every example in this note MUST be written and verified
against the code as it stands at the time the doc is written (re-run the behaviour;
do not copy examples forward from this plan). The mechanism recorded here reflects
`TargetingPredicate` (source-text storage + per-version re-resolution),
`MitigationScopeResolverLive.satisfyingIds` (bind against the current catalog),
and the `named_risk`/`eq` → `nameToId.get` vs `risk_id` → `NodeId.fromString`
literal split in `RiskTreeKnowledgeBase` — verified 2026-09-10, but re-verify at
doc time.

This composes with the existing user-doc TODO (§7.4.1); it does not replace it.

---

## Task (last step) — route the "how to say a loss is dampened" material into user documentation

**Status: done, 2026-11-20.** The user ruled on 2026-11-20 that the material goes
into the user-documentation stub as a new section. That stub is §4 "Mitigations"
of `docs/user/API-TUTORIAL.md`, which discharged the targeting-note task. The
authoring menu, the two conflation warnings, the σ formula, the absolute-statement
construction and the percentile pivot are its sections "Choosing what a mitigation
says" and "Narrowing a leaf's range". Every figure there was recomputed from
`LognormalDistribution.fromConfidenceInterval` and `scaleSeverityBounds`, and
matches the tables below. The open question on a ceiling transform is not built and
not decided. It is `docs/dev/TODO.md` item 71. Of the two binding constraints,
"no transform may assert a risk has ceased to exist" is ADR-034 §6 already. "A
measurement is not a mitigation" stays user guidance, because no check in the model
can tell a measurement from a control.

**The deliverable of this step is a decision about where this material lives, and
then writing it there.** The material itself is settled and recorded below so that
nothing has to be re-derived; what is open is which document carries which part of
it. Do this last, because the answer depends on which user-facing documents exist
by then.

### The insight to be written up

"This mitigation dampens the losses" is not one statement. It is at least four
different claims about the world, each with a different mechanism, a different
stage, and different evidence behind it. Authors conflate them, and the system
offers no guidance at the point of authoring.

| What the author means | Mechanism | Stage |
|---|---|---|
| every loss is proportionally smaller | `ScaleSeverity(f)` | parameter |
| the bad case is much better, the typical case less so | `AbsoluteReplacement.Severity` with a new shape | parameter |
| there is now a hard maximum | `capLosses(c)` | result |
| it happens less often | `RelativeLikelihood.Scale(f)` | parameter |
| the entity bears a fraction; the rest is transferred | `ScaleLosses(f)` | result |
| the entity retains the first amount and transfers above it | `applyDeductible(d)`, `insurancePolicy(d, c)` | result |
| smaller and hard-capped together | `ScaleSeverity(f)` with `capLosses(c)` | both |
| the loss is better understood, not smaller | re-estimate the leaf's bounds | not a mitigation |
| the risk no longer exists | remove the node from the tree | not a mitigation |

Two rows of that table are the ones authors get wrong, and both need stating
explicitly in user terms.

**A measurement is not a mitigation.** Instrumenting a system or running an
assessment reduces how much the estimator does not know. It does not change how
variable the outcome is. Recording it as a mitigation credits a control for a
reduction that came from learning. The deciding question for an author is one
sentence: *after this control, if the event happens, is the loss smaller?* If the
honest answer is "no, but we are more confident about it", the right action is to
revise the leaf's bounds, which the tree's version history records as a revised
estimate.

**A hard maximum and a revised upper bound are different claims.** An `Override`
that lowers `maxLoss` says the 95th percentile is now lower, so larger losses are
unlikely. A `capLosses` cap says losses above the cap cannot reach the entity at
all, so the probability mass accumulates exactly at the cap. Both reduce the
figures; only one of them is usually true.

### The formula that replaces the deleted spread contraction

`DistributionTransform.Narrow` contracted a lognormal's spread toward its geometric
mean. It is deleted by `docs/archive/plans/DONE-PLAN-LOGNORMAL-BOUND-POSITIVITY.md` (LBP-D-9), on the
grounds that it raised the distribution's low quantiles — it made small losses less
possible — while leaving the median unchanged.

Nothing is lost, and the user documentation should say why, because an author who
wants a narrower range needs to know the supported way to ask for one.

The fit sets the spread parameter σ (sigma, the standard deviation of the
underlying normal in logarithmic space) from the two bounds:

```
σ = (ln maxLoss − ln minLoss) / 3.29
```

The 3.29 is fixed by the method, not chosen here: it is the distance in standard
deviations between the 5th and 95th percentiles of a standard normal, which is
2 × 1.645. Because the expression depends only on `ln(maxLoss / minLoss)`, **σ is a
function of the ratio of the bounds and nothing else.** A contraction that squeezed
both ends inward was one way to shrink that ratio. Lowering the ceiling alone is
another, and it reaches every value the contraction could.

For any contraction fraction, this `Override` produces the identical σ with the
floor left where it was:

```
minLoss' = minLoss
maxLoss' = minLoss × (maxLoss / minLoss) ^ (1 − fraction)
```

Worked on a leaf whose bounds are 1 000 and 50 000 — figures chosen here as an
illustration, not drawn from any fixture:

| | bounds | σ | median | mean |
|---|---|---|---|---|
| baseline | 1 000 .. 50 000 | 1.1891 | 7 071 | 14 339 |
| contraction at 0.5 | 2 659 .. 18 803 | 0.5945 | 7 071 | 8 438 |
| `Override(1 000, 7 071)` | 1 000 .. 7 071 | 0.5945 | 2 659 | 3 173 |

The σ values match exactly, at fractions 0.25, 0.5 and 0.75 alike. The `Override`
keeps the floor at 1 000 rather than raising it to 2 659, lowers the median rather
than leaving it untouched, and reduces the expected loss by 78% rather than 41%.

That last row is also the plainest statement of why the contraction was the wrong
instrument: its median is bit-identical to the baseline, so it never reduced the
loss at all. It reduced only the uncertainty, and raised the floor.

The author-facing form of the formula is simpler than the algebra, and the
documentation should lead with it: **state the post-control range you believe.** An
author who writes the bounds directly is making a calibrated estimate. An author
who applies a dimensionless contraction factor cannot see what it did to the floor.

### The insight behind the formula, stated on its own

**σ is a function of the ratio of the two bounds and of nothing else.** Every way of
reducing the spread of a lognormal leaf is therefore some way of reducing that
ratio, and there are exactly three: raise the floor, lower the ceiling, or both.
The deleted contraction did both at once, in fixed proportion. Lowering the ceiling
alone reaches every value the contraction could, which is why the capability
survives its deletion.

A consequence that the documentation must state, because it is counter-intuitive
and it bounds what any mitigation can claim: **no refit that reduces σ is a
reduction at every loss level.** The fit pins the 5th percentile at `minLoss` and
the 95th at `maxLoss`, so holding `minLoss` fixed and lowering `maxLoss` pivots the
whole distribution about the 5th percentile. Quantiles above that point fall;
quantiles below it rise. On the worked leaf, with the ceiling cut to 7 071:

| percentile | baseline | after |
|---|---|---|
| 0.1th | 179 | 423 |
| 1st | 445 | 667 |
| 5th | 1 000 | 1 000 |
| 50th | 7 071 | 2 659 |
| 95th | 49 991 | 7 070 |

The 5th percentile is unchanged by construction, the extreme lower tail rises, and
everything from the 10th percentile upward falls. That is unavoidable for any
reparameterisation: the only way to reduce a spread without raising anything is to
clip the sampled values rather than refit the distribution, which is what
`capLosses` does at the result stage.

The practical difference from the deleted contraction is which number moves. The
contraction raised the author's own declared 5th percentile, from 1 000 to 2 659,
and left the median untouched. Lowering the ceiling leaves the declared 5th
percentile exactly where the author put it and halves the median. One moves a
figure the author stated; the other moves only the region below it, where losses
are smallest in absolute terms.

### Open question — should the ceiling reduction be its own transform?

**This question is open and belongs to this step.** It is recorded here rather than
answered because the answer depends on whether a mitigation-authoring interface
exists by the time this step runs.

`Override` can express the ceiling reduction, but only one leaf at a time, because
it carries absolute numbers. `ScaleSeverity` is documented as broadcasting across a
heterogeneous target set: one mitigation scoping fifty leaves with fifty different
bound pairs applies the same factor to each of them. An `Override` cannot do that —
it would force all fifty leaves to identical bounds. So for the usual case, a
control that tightens the worst case across many different risks, `Override` is not
a substitute; it is fifty manual edits.

That is the argument for a parameterised transform. Against it: the vocabulary grows
by another case that must be designed, validated, serialised, tested and documented;
and the absolute form has a methodological advantage, because an author who writes
the bounds is making a calibrated estimate while an author who applies a
dimensionless factor cannot see what it did to the lower tail.

If the transform is added, its parameterisation is a second question, and the two
candidates have identical reach but very different intelligibility:

```
a ceiling factor      maxLoss' = maxLoss × f,                      minLoss unchanged
a log-range fraction  maxLoss' = minLoss × (maxLoss / minLoss)^k,  minLoss unchanged
```

The first reads as "the worst case is now 60% of what it was". The second reads as
"retain 50% of the logarithmic range", which no author will reason about correctly.
Both reach every attainable σ. The recommendation carried into this step is the
ceiling factor, and it is a recommendation, not a ruling.

Whichever way this is decided, the user documentation differs: with the transform,
it documents an operation; without it, it documents the formula and the manual
`Override`. So this question is settled before the documents are written, not
after.

### What this step has to decide

Where each part of the material above belongs. The parts divide, and they do not
all belong in the same place:

- **The authoring menu and the two conflation warnings** are guidance for whoever
  writes a mitigation. Candidate homes: a new mitigation-authoring guide; a section
  of the user-facing mitigation documentation that the §7.4.1 TODO covers; or a
  sibling section of the targeting-semantics note in the preceding task, since both
  are "what the author needs to know before writing a mitigation".
- **The σ formula and the `Override` construction** are reference material. They
  may belong with the menu, or in a distributions reference alongside the existing
  explanation of how a lognormal leaf is fitted from its bounds.
- **"A measurement is not a mitigation" and "no transform may assert a risk has
  ceased to exist"** are not guidance. They are binding constraints on what the
  model permits, so their home is an architecture decision record — ADR-034 governs
  mitigation valuation and is the candidate — with the user documentation stating
  the rule and pointing at it.

Deciding that split is the step; writing the documents is the rest of it. Present
the split for approval before writing, since it determines how many documents this
creates.

**Authoring constraint:** every figure in the written documentation must be
recomputed against the code as it stands at the time of writing, not copied from
the table above. The figures here were computed from
`LognormalHelper.fromLognormal90CI` and the lognormal mean identity
`exp(μ + σ² / 2)`; the construction assumes the parameter-stage transform still
reaches the bounds. It now reaches them through `RiskLeafTransform.scaleSeverity`,
which matches on `DistributionShape.Lognormal(bounds)` and scales
`bounds.min`/`bounds.max`; `distributionFields` no longer exists. Re-verify both
at documentation time. The documents follow the project's user-documentation style
rules, which differ from this plan's.

---

## 10. The loss borne under a deductible and an insurance policy (continuation, 2026-11-15)

**Status:** implementation-grade continuation, written 2026-11-15. It authorizes
the edits below once approved. Its files are bullets in
`docs/dev/plans/PLAN-RISKTRANSFORM-INVENTORY.md`, apart from the one forced
extension in §10.6.

### 10.1 The defect

A result-stage mitigation's figure is the loss the entity still bears. The
glossary states it in `docs/user/TERMINOLOGY.md` 3.3: a node's figure "is never
what a counterparty pays". Glossary 3.5 gives the arithmetic for a loss `L`, a
deductible `d` and a limit `c`:

```
you bear        =  min(L, d)  +  max(0, L − d − c)
the policy pays =  min( max(0, L − d), c )
```

The shipped code computes the second line. `RiskResultTransform.applyDeductible`
maps a loss to `max(0, L − d)`, and `ResultTransformInterpreter` runs an
`InsurancePolicy` as that deductible followed by `capLosses(c)`, which is
`min(max(0, L − d), c)`.

The glossary's example, with a 5 million deductible and a 50 million limit:

| Loss | Borne, glossary 3.5 | Returned by the code today |
|---|---|---|
| 3 million | 3 million | 0 |
| 30 million | 5 million | 25 million |
| 100 million | 50 million | 50 million |

`docs/dev/plans/PLAN-CONTROL-GROUPING.md` §5 records the defect as known and its
fix as separate work. No plan or backlog item held that work. This section is it.

### 10.2 Decision

**`RISKTRANSFORM-D-7` — the policy's second figure is named `limit`.** Ruled by
the user on 2026-11-15 (option A). The field is `cap` in the domain type, the
request type and the stored spelling. The glossary calls it the limit and states
that "A cap is not a policy with a very large limit". The rename is part of this
section's wire change. A stored tree holding an `InsurancePolicy` written with
`cap` no longer decodes. The labels `D1` to `D6` above are this plan's earlier
scheme, so this one is numbered 7.

There are no open decisions in this section.

### 10.3 What changes, and why each change follows

- **A standalone deductible keeps the first `d` of each loss:**
  `L ↦ min(L, d)`.
- **A policy is one operation with three bands:**
  `L ↦ min(L, d) + max(0, L − d − c)`. A deductible followed by a cap cannot
  produce the third band, so the policy stops being their composition.
- **The policy's cross-field rule is deleted.** `cap > deductible` exists because
  "the policy would zero out every loss it covers", which is false under the new
  arithmetic. `InsurancePolicy.create`, `FieldProblem.CapMustExceedDeductible` and
  its message and code arm go with it. A request refused today with
  `INVALID_COMBINATION` is accepted.
- **A standalone deductible must be positive.** A deductible of zero leaves the
  entity bearing nothing. ADR-034 §3 refuses that state by type for a cap: "a cap
  of zero would leave it bearing nothing, which states that the transfer cannot
  fail". The same reason applies, so the deductible becomes `PositiveLong`.
  Applying that rule to the deductible is this plan's derivation.
- **A policy's deductible stays non-negative.** Glossary 3.5: "A deductible of
  zero is first-unit coverage." A policy's limit stays positive, as the cap's
  bound was.
- **`applyDeductible(d)` and `capLosses(d)` compute the same function.** Glossary
  3.4 says the deductible "is the cap read from the other end". Both stay,
  because the glossary names five operations.

### 10.4 Signatures

`modules/common/src/main/scala/com/risquanter/register/domain/data/ResultTransformSpec.scala`:

```scala
/** The entity bears the first `deductible` of each loss and nothing beyond it.
  * Strictly positive — a deductible of zero would leave it bearing nothing,
  * which states that the transfer cannot fail. */
final case class ApplyDeductible(deductible: PositiveLong) extends ResultTransformSpec

object ApplyDeductible {
  def refine(deductible: Long, subject: ErrorSubject): Validation[ValidationError, ApplyDeductible]
}

/** The entity bears the first `deductible`, the policy covers the next `limit`,
  * and the loss above both is the entity's again. A deductible of zero is
  * first-unit coverage. */
final case class InsurancePolicy(deductible: NonNegativeLong, limit: PositiveLong) extends ResultTransformSpec

object InsurancePolicy {
  def refine(deductible: Long, limit: Long, subject: ErrorSubject): Validation[ValidationError, InsurancePolicy]
}
```

`InsurancePolicy`'s constructor becomes public, because no rule across its fields
remains to gate. `InsurancePolicy.create` is deleted. `refine` accumulates the two
field refusals with `Validation.validateWith` and has no second step.

`modules/server/src/main/scala/com/risquanter/register/mitigation/RiskResultTransform.scala`:

```scala
def applyDeductible(deductible: PositiveLong): RiskResultTransform
def insurancePolicy(deductible: NonNegativeLong, limit: PositiveLong): RiskResultTransform
```

`insurancePolicy` no longer returns a `Validation`.

`modules/server/src/main/scala/com/risquanter/register/mitigation/ResultTransformInterpreter.scala`:

```scala
case InsurancePolicy(d, l) => RiskResultTransform.insurancePolicy(d, l)
```

`modules/common/src/main/scala/com/risquanter/register/http/requests/MitigationRequests.scala`:

```scala
final case class InsurancePolicy(deductible: Long, limit: Long) extends ResultTransformSpecRequest
```

The request types carry `Long` like every other case in
`ResultTransformSpecRequest`. The request type is the raw half that `toStep`
refines, and the refined types appear on the domain side.

`modules/common/src/main/scala/com/risquanter/register/domain/data/iron/ValidationUtil.scala`:

```scala
def refineDeductible(value: Long, location: ErrorLocation): Either[List[ValidationError], PositiveLong]
```

`modules/common/src/main/scala/com/risquanter/register/domain/errors/ErrorLocation.scala`:

```scala
enum FieldName:
  case Deductible, Limit, Threshold, Anchor   // Limit added to the mitigation group

enum ValueRange:
  case PositiveLoss, LossCap, Deductible, MetalogTerms, RetentionFactor, ResidualProbability   // Deductible added

enum FieldProblem:
  // case CapMustExceedDeductible   — deleted, with its arm in the code mapping
```

`modules/common/src/main/scala/com/risquanter/register/domain/data/iron/ValidationMessages.scala`:

```scala
case ValueRange.Deductible =>
  "Deductible must be greater than 0 — a deductible of zero would leave the entity bearing nothing, which states that the transfer cannot fail"
// case FieldProblem.CapMustExceedDeductible — deleted
case FieldProblem.MitigationEliminatesRisk =>
  "This mitigation removes every loss from the risk, leaving a residual of exactly zero — a mitigation reduces exposure and cannot assert that a risk has ceased to exist. Raise the cap, the scale factor or the policy's deductible, lower the policy's limit, or lower the threshold; a risk that genuinely no longer exists is removed from the tree instead."
```

`modules/app/src/main/scala/app/state/RiskLeafFormState.scala` and
`modules/app/src/main/scala/app/state/PortfolioFormState.scala`: `FieldName.Limit`
joins the arm that returns `noTarget`, beside `FieldName.Cap`. The match is
exhaustive, so the compiler requires it.

**Family search.** Each new member joins an existing family:

- `FieldName.Limit` joins the enum `FieldName` in `ErrorLocation.scala`, whose
  existing member `FieldName.Cap` names the same kind of figure.
- `ValueRange.Deductible` joins the enum `ValueRange` in the same file. Its
  existing member `ValueRange.LossCap` is the same rule stated for a cap.
- `ValidationUtil.refineDeductible` joins the refinement functions in
  `ValidationUtil.scala`. Its existing member `refineLossCap` has the same body
  shape with `ValueRange.LossCap`.

No existing member denotes a policy's limit or the positive deductible.

### 10.5 What the change does to stored and sent data

- A stored or sent `InsurancePolicy` is written `{"op":"InsurancePolicy","deductible":…,"limit":…}`.
  One written with `cap` is refused on decode.
- A stored or sent `ApplyDeductible` with a deductible of 0 is refused on decode.
- A stored `ApplyDeductible` with a positive deductible keeps decoding, and its
  figures change from the part above the deductible to the part up to it. This
  is the arithmetic correction itself, and no decode failure signals it.
- A refusal can name `FieldName.Limit` at its location, and no refusal names
  `CapMustExceedDeductible`.

### 10.6 Inventory

Every file in §10.4 and §10.7 is a bullet in `PLAN-RISKTRANSFORM-INVENTORY.md`,
except one. `modules/app/src/test/scala/app/views/FormErrorRoutingSpec.scala`
holds a list documented as "Every `FieldName` case", and `FieldName.Limit` joins
it. That file is a forced extension of this section.

The decision record and the plan document are outside the gated region:
`docs/dev/decision-records/ADR-034-mitigation-valuation-model.md` and this file.

### 10.7 Tests

Each expected figure below follows from the formulas in §10.1.

`modules/server/src/test/scala/com/risquanter/register/mitigation/RiskResultTransformSpec.scala`:

- The deductible's generator draws positive figures: `genCap.map(RiskResultTransform.applyDeductible)`.
- "applyDeductible reduces losses by deductible amount" becomes "applyDeductible
  keeps the first `d` of each loss". Losses 50000, 10000 and 5000 under `d = 10000`
  give 10000, 10000 and 5000.
- "deductible removes trials below threshold (sparse)" is replaced by
  "applyDeductible equals capLosses at the same figure", a property over
  `genTrialOutcomes` and `genCap`.
- "zero deductible is identity" is deleted, because the value is unconstructible.
  The test that a zero deductible is refused is in `ResultTransformSpecSpec`.
- "insurancePolicy applies deductible then cap" becomes "insurancePolicy leaves
  the three bands of glossary 3.5". Losses 3, 30 and 100 under `d = 5` and
  `c = 50` give 3, 5 and 50.
- A new test, "a zero-deductible policy is first-unit coverage": loss 30 under
  `d = 0` and `c = 20` gives 10, and loss 15 gives nothing borne, so the trial is
  absent from the sparse map.
- "insurancePolicy fails when cap <= deductible" and "insurancePolicy succeeds
  when cap > deductible" are deleted with the rule they test.
- The three composition tests keep their structure and their point: order
  matters. On a loss of 100000 with `d = 10000` and a scale of 0.5, deductible
  then scale gives 5000, and scale then deductible gives 10000. The comments
  state the new arithmetic.

`modules/server/src/test/scala/com/risquanter/register/mitigation/ResultTransformInterpreterSpec.scala`:

- "InsurancePolicy interprets as deductible then cap" becomes "InsurancePolicy
  interprets as insurancePolicy", comparing against
  `RiskResultTransform.insurancePolicy(10000L, 1000000L)`.
- The pipeline-order test on a loss of 100000 expects 5000 for deductible then
  scale and 10000 for scale then deductible.

`modules/common/src/test/scala/com/risquanter/register/domain/data/ResultTransformSpecSpec.scala`:

- Fixtures build `InsurancePolicy(10000L, 1000000L)` directly.
- "InsurancePolicy.create rejects cap <= deductible" is deleted with the rule.
- "InsurancePolicy.refine accumulates both field refusals" expects locations
  `FieldName.Deductible` and `FieldName.Limit`.
- The decode test of `{"op":"InsurancePolicy","deductible":0,"cap":0}` is
  rewritten with `limit` and still expects a refusal, for the zero limit.
- A new test: `{"op":"InsurancePolicy","deductible":1,"cap":10}` is refused,
  because the field is `limit`.
- A new test: `{"op":"ApplyDeductible","deductible":0}` is refused, with
  `ValueRange.Deductible`.

`modules/server/src/test/scala/com/risquanter/register/mitigation/MitigationApplicationSpec.scala`:

- `resultDeductible` refines with `ValidationUtil.refineDeductible`.
- "a node's layer composes its pipelines in precedence order" expects 5000:
  `min(100000, 10000) × 0.5`, where it expected 45000.

`modules/server/src/test/scala/com/risquanter/register/simulation/LossDistributionSpec.scala`:

- `deductibleRecord` refines with `ValidationUtil.refineDeductible`. A
  `policyRecord(label, deductible, limit)` helper is added beside it.
- "a deductible at or above every loss is refused" becomes "a zero-deductible
  policy whose limit covers every loss is refused". It uses losses 1000 and 2000
  under `d = 0` and `c = 5000`, and expects `MitigationEliminatesRisk` at
  `FieldName.MitigatedResult`.
- A new test: a standalone deductible against the same losses is accepted and
  leaves them unchanged, so the two losses stay at 1000 and 2000.
- "a layer that leaves one loss standing is accepted" uses the policy: losses
  1000 and 9000 under `d = 0` and `c = 5000` leave `Map(2 -> 4000L)`.

`modules/app/src/test/scala/app/views/FormErrorRoutingSpec.scala`: `everyField`
gains `FieldName.Limit`, and no target map gains an entry, so it routes to no
field.

### 10.8 Documents

`docs/dev/decision-records/ADR-034-mitigation-valuation-model.md`, two passages:

- The no-op list "`ScaleLosses(1.0)`, `ApplyDeductible(0)`, `FilterBelowThreshold(0)`"
  becomes "`ScaleLosses(1.0)`, `FilterBelowThreshold(0)`".
- "a deductible at or above every loss, a threshold above every loss, and a scale
  factor small enough that every loss rounds to zero" becomes "an insurance policy
  with a zero deductible whose limit is at or above every loss, a threshold above
  every loss, and a scale factor small enough that every loss rounds to zero". The
  next sentence's example, "The same deductible is ordinary for a node whose
  losses run in the millions and annihilating for one whose losses run in the
  thousands", names the policy's limit instead of the deductible.

`docs/dev/plans/PLAN-CONTROL-GROUPING.md` §5: the paragraph that assumes the fix
"is already done" states that this section made it.

`docs/user/TERMINOLOGY.md` needs no change. It already states the arithmetic this
section implements.

### 10.9 ADR alignment

- **ADR-034.** The two passages in §10.8 are stale, because they describe the
  subtracting arithmetic. The no-elimination rule itself holds, and the layer
  check still closes the one case no type can close.
- **ADR-001.** Validation stays in the codecs and smart constructors.
  `InsurancePolicy` loses its cross-field layer because no rule across its fields
  remains.
- **ADR-010 and ADR-035.** A refusal still carries a typed `FieldProblem` and a
  typed location. Deleting a `FieldProblem` case is checked exhaustively wherever
  it is matched.
- **ADR-037.** The new field name and value range are enum cases. The message is
  a named template.
- **ADR-038 and ADR-039.** The stored shape is read through the same refining
  decoder as the request, so the store-read path refuses `cap` and a zero
  standalone deductible as the request path does.

### 10.10 Terminology impact

None. The glossary's 3.3 to 3.5 already state what this section implements.

### 10.11 Verification

The cleanup is run before the integration tier, as the register-dev skill
requires:

```bash
sbt 'commonJVM/test; server/test'   # green
sbt app/test                        # green
sbt serverIt/test                   # green
```

The BATS suites are due at the end of this section, because it changes a wire
shape. The report carries their command block.

## 11. Security review of M4: the length bounds, the trailing-tokens refusal and the log cuts (continuation, 2026-11-16)

### 11.1 The defects

1. **A targeting source crashes the native server.** The security review of M4
   measured the server's native image at 0.22.0 with vql-engine 0.20.0. A
   targeting source `p(x,x,…)` of 1 536 arguments parses. One of 1 792
   arguments, which is 3 586 characters, throws `StackOverflowError` in the
   engine's `parseList` and ends the process. `POST /workspaces` needs no key,
   so anyone who reaches the server can send it. The engine's nesting bound does
   not count the arguments of a list.
2. **A screening query has no length bound.** `QueryRequest.query` is a
   `String`, bounded only by the 8 MiB body cap (`REGISTER_MAX_REQUEST_BYTES`).
   The project's API4 criterion in `.claude/skills/code-quality-review/SKILL.md`
   says a size bound is "an Iron refinement carrying the maximum, so the bound
   is enforced by the decoder before a handler runs".
3. **A trailing-tokens refusal carries every remaining token.** The text
   `p ,,,,…` of 2 048 characters answers with 2 046 tokens of about 43 bytes
   each, roughly 88 KB for one targeting source. ADR-035 §5 says a refusal
   "never carries the caller's whole input".
4. **Two log lines are unbounded.** `Failure.logged` cuts only
   `FieldProblem.Query` to 300 characters, and ADR-029 §3 and ADR-035 §5 state
   the cut for `TargetingPredicateUnparseable` too.
   `ResolvedScopes.logFailures` writes every failed mitigation's sentences, up
   to 1 000 of them, on every read.

### 11.2 Rulings

- **Decision 20 re-ruled (user, 2026-11-16): 2048** for the targeting source
  and for a screening query's text. The bound stays at 2 048 after the engine
  bounds an argument list, which is vql-engine's T-015 in its `docs/TODOS.md`,
  so that each bound alone stops the overflow. 2 048 characters hold at most
  1 023 arguments, under the 1 536 measured to parse on the native image. They
  hold 42 nodes picked by identifier.
- **Query bound (user, 2026-11-16):** server-side, by OWASP's input-validation
  guidance and the project's API4 criterion, which places it in the decoder.
- **Trailing tokens (user, 2026-11-16): option A**, cap `rest` and carry the
  count of tokens left out.
- **Finding 7** (the ADR-029 §3 row for `TargetingPredicate.ofNode`) is
  documentation only and was written on 2026-11-16 ahead of this section.

### 11.3 Signatures

**The targeting source bound.** `OpaqueTypes.scala`:

```scala
// Targeting predicate source text: a bare single-free-variable FOL formula.
// The 2048 ceiling bounds the argument list the engine's parser can be handed
// below the depth that overflows the native image's stack, and holds about 42
// nodes picked by identifier. Full validity is enforced by
// TargetingPredicate.create.
type TargetingSourceConstraint = MinLength[1] & MaxLength[2048]
type TargetingSource = String :| TargetingSourceConstraint
```

`TargetingPredicate.scala`: `MaxSourceLength: NonNegativeInt = 2048`, and
`create` refines with `source.refineEither[TargetingSourceConstraint]`, so the
literal is written in the type once and mirrored in the refusal's value once.

Family: Iron refinement aliases in `OpaqueTypes.scala`. The member followed is
`type QueryLiteralConstraint = Match["^[A-Za-z0-9 /_.+\\-]*$"]` with
`type QueryLiteralStr = String :| QueryLiteralConstraint`: a named constraint
beside the alias that uses it. No existing constraint holds this bound.

**The query text.** `OpaqueTypes.scala`, beside `QueryLiteral`:

```scala
// A screening query's text. The 2048 ceiling is the targeting source's, for
// the same reason: it bounds what the engine's parser is handed. No minimum:
// the parser refuses an empty text with its own refusal.
type QueryTextConstraint = MaxLength[2048]
type QueryTextStr = String :| QueryTextConstraint

object QueryText:
  opaque type QueryText = QueryTextStr

  /** The bound as the value a refusal carries. It mirrors the type's
    * `MaxLength` literal, which cannot be read back at runtime. */
  val MaxLength: NonNegativeInt = 2048

  extension (t: QueryText)
    def value: QueryTextStr = t

  /** The query text a string is, or the reason it is not one. */
  def fromString(s: String): Either[String, QueryText]

  given JsonEncoder[QueryText] = JsonEncoder[String].contramap(_.value)
  given JsonDecoder[QueryText] = JsonDecoder[String].mapOrFail(fromString)
```

Family: opaque types over a query-language string in `OpaqueTypes.scala`. The
member followed is `object QueryLiteral` with `opaque type QueryLiteral =
QueryLiteralStr`, `fromString: Either[String, QueryLiteral]` and its two JSON
givens. `TargetingSource` is not reused: it names a stored predicate and has a
minimum of 1.

`IronTapirCodecs.scala`, beside the `QueryLiteral` schema:

```scala
/** Schema for QueryText.QueryText, the body of a screening query. */
given Schema[QueryText.QueryText] = Schema.string.map[QueryText.QueryText](
  (s: String) => QueryText.fromString(s).toOption
)(_.value)
```

`QueryRequest.scala`: the field changes type, and the codec stays derived, as
`CreateScenarioRequest`'s does for its refined `name`:

```scala
final case class QueryRequest(query: QueryText.QueryText)

def resolve(req: QueryRequest): Either[QueryProblem, ParsedQuery]   // unchanged; parses req.query.value
```

A body whose `query` exceeds 2 048 characters fails the JSON decoder, so
`WireDecodeFailureHandler` answers 400 with `FieldProblem.Unreadable` at the
body before the handler runs, as it does for every refused body.

`AnalyzeQueryState.scala`: the browser refines before it parses, and holds the
refusal as a `FieldProblem`, which `ValidationMessages.render` turns into one
sentence. `FieldProblem.Query(problem)` renders `QueryProblem.describe(problem)`,
the sentence shown today.

```scala
val parseResult: Var[Option[Either[FieldProblem, ParsedQuery]]]

/** The request a text makes, and its parse, or why the text is refused. */
private def checked(text: String): Either[FieldProblem, (QueryRequest, ParsedQuery)]
// QueryText.fromString(text): Left → FieldProblem.TooLong(QueryText.MaxLength);
// Right(t) → QueryRequest.resolve(QueryRequest(t)), its Left as FieldProblem.Query

private enum Trigger:
  case Reset
  case Run(key: WorkspaceKeySecret, treeId: TreeId, request: QueryRequest, branch: BranchChoice)
```

`parseError` renders with `ValidationMessages.render`. `queryServerError` keeps
`ErrorMessages.query`.

**The trailing-tokens refusal.** `QueryProblem.scala`:

```scala
case TrailingTokens(first: QueryToken, rest: List[QueryToken], omitted: NonNegativeInt)

object ParseProblem:
  /** Tokens a trailing-tokens refusal keeps after the first. Chosen by this
    * project, equal to the engine's own cut of a refused quantifier prefix. */
  private val TrailingTokensKept: Int = 7
```

`trailing(first, rest)` keeps `rest.take(TrailingTokensKept)` and sets `omitted`
to the count left out. The sentence appends ` and <omitted> more` when
`omitted` is above zero:

```
leaf(x) extra stuff   →  The text continues after its end: 'extra' 'stuff'
p ,,,,… (2 046 commas) →  The text continues after its end: ',' ',' ',' ',' ',' ',' ',' ',' and 2038 more
```

`omitted` reuses `NonNegativeInt`, as `FractionOutOfRange(numerator:
NonNegativeInt, …)` does.

**The log cuts.** `Failure.scala`:

```scala
private def logged(problem: FieldProblem): String = problem match
  case FieldProblem.Query(_) | FieldProblem.TargetingPredicateUnparseable(_) => boundedForLog(ValidationMessages.render(problem))
  case other                                                                 => ValidationMessages.render(other)

/** A sentence of the caller's words for a log line, cut to `LoggedMessageLimit`. */
private[register] def boundedForLog(message: String): String   // was private def bounded
```

`MitigationScopeResolver.scala`: `ResolvedScopes.logFailures` passes its whole
message through `Failure.boundedForLog`. The message begins with the count of
failed mitigations, so the cut keeps the count and the first entries.

**Superseded by §7.6.19:** `logged` and `boundedForLog` are deleted. Every
refusal's log line and `ResolvedScopes.logFailures` call
`Failure.boundedLogLine`, which names at most 20 entries, each cut to 300
characters. Do not implement the two signatures above.

### 11.4 What the change does to stored and sent data

- A stored targeting source of 2 049 to 4 096 characters no longer refines
  when its tree is read. Whether any store holds one is a fact only the user
  holds, asked in §11.9.
- The query request body's schema states `query` as a string and publishes no
  `maxLength`, as no other refined string's schema in `IronTapirCodecs` does.
  The decoder enforces the bound.
- `TrailingTokens` on the wire gains the field `omitted`. The browser and the
  server compile the same codec.

### 11.5 Inventory

Every file is on `PLAN-RISKTRANSFORM-INVENTORY.md` except three, which this
section needs and the user adds:

- `modules/server/src/main/scala/com/risquanter/register/domain/errors/Failure.scala`
- `modules/server/src/test/scala/com/risquanter/register/domain/errors/FailureSpec.scala`
- `modules/common/src/test/scala/com/risquanter/register/http/errors/ParseProblemSpec.scala`

Already listed: `OpaqueTypes.scala`, `TargetingPredicate.scala`,
`TargetingPredicateSpec.scala`, `IronTapirCodecs.scala`, `QueryRequest.scala`,
`QueryRequestSpec.scala`, `QueryProblem.scala`, `AnalyzeQueryState.scala`,
`MitigationScopeResolver.scala`, `MitigationScopeResolverSpec.scala`,
`QueryEndpointSpec.scala`, `HttpApiIntegrationSpec.scala`,
`DemoSpecSupport.scala`.

### 11.6 Tests

- `TargetingPredicateSpec`: `MaxSourceLength` becomes 2048. A source of 2 048
  characters is accepted and one of 2 049 is refused with
  `LengthOutOfRange(1, 2048)`. `p(x,x,…)` of 1 023 arguments, which is 2 047
  characters, parses on the JVM.
- `QueryRequestSpec`: a request body of 2 048 characters decodes, one of 2 049
  is refused by the decoder, and a body of 50 000 commas is refused without
  throwing. The existing cases build their request through a local helper,
  `query(text)`, which refines through `QueryText.fromString`.
- `ParseProblemSpec`: a trailing list of 1 token keeps it with `omitted` 0. A
  list of 20 keeps 7 with `omitted` 13, and the sentence ends "and 13 more". The
  existing cases gain `omitted` 0.
- `FailureSpec`: a `TargetingPredicateUnparseable` sentence over 300 characters
  is cut in the log line, as the `Query` case already is.
- `MitigationScopeResolverSpec`: `logFailures` over 50 failed mitigations
  writes one line of at most the cut length plus its marker.
- `QueryEndpointSpec`: a 2 049-character query answers 400 before the
  handler, and the existing cases use the helper.
- `HttpApiIntegrationSpec` and `DemoSpecSupport`: the helper replaces the
  `String` constructor.

### 11.7 Documents

- ADR-029 §3: the `TargetingPredicate.create` row says 1–2048, and the
  `VagueQueryParser.parse` row states the 2 048 bound on query text, refined
  in the decoder.
- ADR-035 §5: a trailing-tokens refusal keeps the first token, at most 7 more
  and the count left out. The log line cuts a query refusal's and a targeting
  refusal's sentence to 300 characters. The reason "because a word has no
  length bound" becomes "because a word may run to the text's 2 048
  characters".
- `docs/dev/TODO.md` items 41 and 65: the query length bound is ruled at
  2 048 and lands here.
- `docs/user/API-TUTORIAL.md`: states the 2 048-character bound on a query and
  a target, where it describes each.

### 11.8 ADR alignment

- **ADR-001:** compliant. The query bound is in the decoder, and the
  targeting bound in `create`, which is the decoder.
- **ADR-017:** compliant. A request bound is an Iron literal.
- **ADR-029:** amended in §11.7, and compliant after it.
- **ADR-035 §5:** amended in §11.7. Its own text requires the amendment: "A
  change to the literal alphabet or to a refusal's fields is a change to both
  records."
- **ADR-037:** compliant. `TrailingTokensKept`, `QueryText.MaxLength` and
  `MaxSourceLength` are named, each with its origin.
- **ADR-038:** compliant. The refusal's codec stays derived.
- **ADR-039:** a stored source over 2 048 characters is refused on read,
  which is the rule working. §11.9 asks whether one exists.

### 11.9 Open decisions

None. The user stated on 2026-11-17 that there are no production stores and
every store is throwaway, so no stored targeting source needs shortening.

### 11.10 Terminology impact

None. No glossary term names a length bound or a refusal's fields.

### 11.11 Verification

```bash
sbt 'commonJVM/test; server/test'   # green
sbt app/test                        # green
sbt serverIt/test                   # green, after the register_it_ cleanup
```

The BATS suites are due at the end of this section, because it changes a wire
shape. The report carries their command block.

### 11.12 A pinned commit must lie in the named branch's history (presented 2026-11-17)

**The defect.** A read pinned with `at=<commit>` and a revert to `toCommit`
read the commit as given. `RiskTreeServiceLive.revisionOf` drops the branch,
and `RiskTreeRepositoryIrmin.resolveRevision` answers `Revision.At(commit)`
with the commit unchecked. So with scenario A forked to B at `gggg`, and
`hhhh` committed on A afterwards, `X-Branch: B` with `at=hhhh` answers A's
tree, and a revert on B to `hhhh` writes A's tree onto B. Another workspace's
content is not reachable, because every path read carries the caller's
workspace prefix.

**The rule (user, 2026-11-17, option B).** A commit the client names is read
only when it lies in the named branch's history: it is the branch head or one
of its ancestors, following every parent, so a merged branch's commits count.
Otherwise the answer is the one a hash that was never issued gets: 404
`TreeNotAtCommit` at `at`. A fork from a commit names no branch, so its check
stays "on `main` or on one of this workspace's own scenarios".

**Signatures.** `OpaqueTypes.scala`:

```scala
enum Revision:
  case Head(branch: BranchRef)
  /** A commit this service chose itself, read as given: a merge's staged commit. */
  case At(commit: CommitHash)
  /** A commit the client named, read only when it lies in `branch`'s history. */
  case Pinned(branch: BranchRef, commit: CommitHash)
```

A client pin and an internal read are then two types, so no route can read a
client's commit without the check. Family: `Revision`'s own cases; no other
type pairs a branch with a commit.

`IrminClient.scala`, in the companion, so no client stub changes:

```scala
extension (irmin: IrminClient)
  /** Whether `commit` is `branch`'s head or one of its ancestors: the lowest
    * common ancestor of the two is the commit itself exactly then. */
  def isAncestor(branch: BranchRef, commit: CommitHash): IO[Failure, Boolean]
```

It is `ScenarioServiceLive.isAncestorOf` moved, with its
`.orElseSucceed(false)`, and the fork check calls it.

- `RiskTreeRepositoryIrmin.resolveRevision`: `Pinned(branch, commit)` resolves to
  `Some(commit)` when `irmin.isAncestor(branch, commit)`, and to `None`
  otherwise. `None` is already the path to `treeAbsent`.
- `RiskTreeRepositoryIrmin.revert` checks `irmin.isAncestor(branch, toCommit)`
  before `loadTreeAt`, and refuses as a hash that holds no tree: 404
  `TreeNotAtCommit` at `toCommit`, the field the request named the commit in.
- `RiskTreeRepositoryInMemory`: `Pinned` answers `pinnedReadsUnavailable`, as
  `At` does.
- `RiskTreeRepository.treeAbsent`: `Pinned` answers as `At`.
- `Diagnostic.revisionText`: `Pinned(branch, commit)` is
  `"<commit> on <branch>"`.
- `RiskTreeServiceLive.revisionOf` and the changed-nodes route in
  `WorkspaceTreeController` build `Revision.Pinned(branch, commit)` from a
  client's `at`.

**Inventory.** One file is not listed:
`modules/server/src/main/scala/com/risquanter/register/domain/errors/Diagnostic.scala`.

**Tests.**
- `PinnedReadAuthorizationItSpec`: with A forked to B at `gggg` and `hhhh` on A
  afterwards, `B at gggg` reads, and `B at hhhh` answers 404 `TreeNotAtCommit`
  at `at`. That is the answer a never-issued hash gets.
- `RiskTreeRepositoryIrminSpec`: a revert on B to `hhhh` is refused, and one to
  `gggg` succeeds.
- The test stubs that match on `Revision` gain the `Pinned` case.

**Unverified premise.** What Irmin's `lca` answers for a hash it does not
hold. `.orElseSucceed(false)` turns that answer into "not in the history", and
it also turns a store that does not answer into 404 rather than an outage. The
integration test above settles the first. The second is today's behaviour of
the fork check and is kept.

**Ruled and landed (user, 2026-11-17).** Option B, with the revert checked the
same way and the fork keeping its check through the shared
`IrminClient.isAncestor`. The unverified premise is settled: a pinned read of
a hash the store does not hold answers as not in the history
(`PinnedReadAuthorizationItSpec`). The test went into that spec rather than
`RiskTreeRepositoryIrminSpec`, because the spec already reads the repository
against Irmin.
