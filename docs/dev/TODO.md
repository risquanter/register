# TODO

Open issues, observations, and investigation notes.
Items are descriptive — they document symptoms and current understanding,
not prescribed solutions.

---

## Plan landing order — approved plans, in the order they must be implemented

Eight plans were ruled. Two have landed and one was archived, and those three are struck through below; five remain.
Each plan repeats its own constraint in a Sequencing section, and this is the
single list.

| # | Plan | Why here |
|---|---|---|
| ~~1~~ | ~~`docs/dev/plans/PLAN-NGINX-WORKSPACE-ROUTING.md`~~ | **Archived 2026-11-20** (`docs/archive/plans/ARCHIVE-PLAN-NGINX-WORKSPACE-ROUTING.md`). The masked access log landed in commit `2ba561cc`. The routing half was not built and is superseded by `register-infra`'s PLAN-EGC, rule EGC-D-9 and §3.11 |
| 2 | `docs/archive/plans/DONE-PLAN-CACHE-REGISTRY-RENAME.md` | must precede 3, 5 and 7 |
| 3 | `docs/dev/plans/PLAN-WORKSPACE-CACHE-RELEASE.md` | must follow 2: it adds a method to both registries, which 2 renames. Writing it first means writing it twice |
| ~~4~~ | ~~`docs/dev/plans/PLAN-TELEMETRY-EXPORT.md`~~ | **Landed in 0.10.37** (`docs/archive/plans/DONE-PLAN-TELEMETRY-EXPORT.md`). Metrics and traces now reach the collector by default, so 5's prerequisite is met |
| 5 | `docs/dev/plans/PLAN-SIMULATION-CONCURRENCY-BOUNDS.md` | depends on 2 (both change `CachedResultResolverLive.scala`). Its other dependency, 4, has landed: the saturation gauge it publishes can now be read |
| ~~6~~ | ~~`docs/dev/plans/PLAN-LOSSDISTRIBUTION-TO-SERVER.md`~~ | **Landed in 0.10.36** (`docs/archive/plans/DONE-PLAN-LOSSDISTRIBUTION-TO-SERVER.md`). It moved the `LossDistribution` file and `RiskResultTransformSpec.scala` into `server`, which the valuation transplant then rewrote |
| 7 | `docs/dev/plans/PLAN-RISKTRANSFORM.md` (M4) | must follow 2. The two share fifteen files, including all three scope-resolver sources. M4 adds a `MitigationScopeResolverRegistry` field to `RiskTreeServiceLive` and rewrites the resolver's memo, both of which reach the type through the `MitigationScopeResolverRegistry.forWorkspace` name that 2 introduces. Landing M4 first would grow 2's ripple list by everything M4 adds |
| — | `docs/dev/plans/PLAN-IRMIN-RECURSIVE-READ.md` | fully independent; shares no file with any of the above and may land at any point |
| after 7 | item 46 below, the review of collection bounds as types | first work once 7 closes: the M4 slice 10 security review corrected its premise, and the review settles whether Lever 2 stays deferred |

Steps 3 and 5 both touch `Application.scala`, on different lines — a
released-cache layer and a limiter layer — so the order between them is a matter
of diff size, not correctness. Step 4 touched the same file and has landed. Step
7 is the largest plan by far and is ordered only against step 2, step 6 having
landed; it is independent of 3 and 5.

---

## Loss unit is an uninterpreted `Long` — docs say `1L = $1M`, data enters dollars verbatim

**Symptom.** Scaladoc and user docs state the `Loss` unit is millions (`1L = $1M`:
`docs/user/TERMINOLOGY.md`, `LECGenerator.scala`, `RiskNode.scala` "lower bound in
millions"), but no code scales by `1e6` — `Loss` is a raw `Long` and the lognormal
fit takes `log` of the raw value. The example/test data contradicts the convention:
it enters full dollar figures (`minLoss: 1000000` in
`examples/demo-enterprise-tree.json` and `DemoEnterpriseScriptSpec.scala`), which
under `1L = $1M` would mean $1 trillion.

**Consequence.** The unit is effectively "whatever the user typed", interpreted as
dollars in practice. The `1L = $1M` label is misleading and inconsistent across the
scaladoc, the LEC axis/tooltip labels, the API tutorial, and the form hint
("Quantiles (loss in $M)"). It also sets how coarse the integer grid is relative to
real inputs, which is what makes the lognormal sub-unit mitigation case
(`docs/dev/plans/PLAN-LOGNORMAL-BOUND-POSITIVITY.md`) rare rather than frequent.

**Not yet scoped.** Decide the canonical convention (dollars verbatim vs a declared
unit with real scaling), then reconcile scaladoc, `TERMINOLOGY.md`, LEC axis/tooltip
labels, the API tutorial, and the form hints. Surfaced 2026-10-01 while reviewing
the lognormal bound positivity plan.

---

## ✅ 1. "Will retry" banner text has no backing implementation — RESOLVED 2026-07-09

**Resolution:** `retryable: Boolean` removed from `GlobalError.NetworkError`
(ADR-012 §4 + ADR-031 — request-path retries are owned by Istio, not the SPA).
`ErrorBanner` pattern updated. Dead `isFetchNetworkError` guard, `IOException`
arm, and private method removed — without `retryable` they were functionally
identical to the catch-all. `DependencyError` doc updated to name the mesh as
the retry owner. Catch-all comment names browser Fetch errors as the primary
non-domain case.

~~**Observed:** When a network error occurs (e.g. `TypeError: NetworkError when
attempting to fetch resource.`), the global error banner appends " — will retry"
to the message. No retry ever happens — the message is misleading.~~

---

## 2. Dual error display with inconsistent formatting on the same exception

**Observed:** When a query (or any `loadInto`-based API call) fails, the same
exception surfaces in two places simultaneously:

1. **Global error banner** (top of page) — via `ErrorObserver.onError` in
   `forkProvided` → `GlobalError.fromThrowable` → `ErrorBanner`. The message
   has browser prefixes stripped (`"TypeError: "`, `"Error: "`) and, for
   retryable errors, `" — will retry"` appended.

2. **Per-view inline error** (e.g. `QueryResultCard`, `LECChartView`) — via
   `LoadState.Failed(e.safeMessage)` set in `loadInto`'s `tapError`. The
   message is the raw `safeMessage` with no stripping or hints.

This produces two visually different error messages for the same failure.

**Current understanding:** The duplication is structural — `loadInto` sets the
per-view `LoadState.Failed` in its `tapError`, and then `forkProvided` fires
the global `ErrorObserver` as a separate concern. Both channels process the
same `Throwable` independently with different formatting pipelines
(`safeMessage` vs `GlobalError.fromThrowable` → `msg()` + hint).

This may be a hint at latent code / functionality duplication between the
per-view error path and the global error path. The two formatting pipelines
(`safeMessage` in `ZJS.loadInto` vs `GlobalError.msg()` in `fromThrowable`)
diverge silently — the global path strips prefixes and adds context; the
per-view path does not. Whether these should converge, or whether one channel
should suppress when the other is active, is an open design question.

---

## 3. [DEFERRED] Reference-class anchoring for distribution preview

**Description:** When a user is fitting a distribution to a risk leaf, show a
reference band drawn from anonymised distributions of "similar" leaves across
other workspaces (or a curated reference library). This grounds the user's
expert estimate in empirical base rates, directly countering planning-fallacy
and inside-view bias (Kahneman / Flyvbjerg reference-class forecasting).

**Design sketch:**
- Requires a reference-distribution store (aggregated, anonymised percentile
  statistics per risk category or industry label).
- The distribution preview endpoint could accept an optional `referenceClass`
  parameter. The server fetches the reference band (p10/p50/p90 envelope) from
  the store and includes it in the `DistributionPreviewResponse`.
- In the Vega-Lite PDF/CDF spec, the reference band appears as a shaded region
  behind the user's fitted curve.

**Prerequisites:** The distribution preview panel (PLAN-DISTRIBUTION-PREVIEW.md)
must be live first. A reference-distribution data store (schema + seed data)
must be designed. User consent / opt-in mechanism for anonymised contribution.

**Related IMPLEMENTATION-PLAN.md items:** Not yet planned. This is Phase 3+
functionality (post-Tier 2). Nearest anchor is Phase 7 (Scenario Branching,
§2403) for the aggregation/comparison infrastructure, but reference-class
anchoring is a distinct feature requiring a separate data pipeline.

---

## 4. [DEFERRED] Sensitivity labelling (tornado chart) for risk leaves

**Description:** Once a tree is simulated, show which leaf nodes contribute the
most variance to the aggregate LEC. Varying each leaf ±1σ while holding others
at their mean produces a ranked bar chart (tornado) of sensitivity. This tells
the user where to invest modelling effort and where to invest risk controls.

**Design sketch:**
- Compute by perturbing each leaf's distribution (shift quantiles or scale
  parameters) and re-running a partial simulation (or analytically via variance
  decomposition if the independence assumption holds).
- Display as a horizontal ranked bar chart in a dedicated "Sensitivity" panel
  (separate from the distribution preview, tree-level not leaf-level).
- Per-leaf sensitivity could also be shown as a colour-coded heatmap overlay on
  the tree structure.

**Prerequisites:** The scenario comparison infrastructure (IMPLEMENTATION-PLAN.md
Phase 7: Scenario Branching, §2403) is directly related — the `ScenarioComparator`
planned there already diffs LECs between tree variants. Sensitivity analysis is
essentially automated scenario comparison with systematic single-leaf
perturbations.

**Related IMPLEMENTATION-PLAN.md items:**
- Phase 7: Scenario Branching (§2403) — `ScenarioComparator.compare(a, b)` diffs
  LECs at p50/p90/p95/p99; this infrastructure is reusable for sensitivity.
- IMPLEMENTATION-PLAN.md §2523 (post-Tier 3 items): "sensitivity analysis becomes
  higher-value once content-addressed caching and scenario branching are in place."

---

## 5. PostgreSQL workspace TTL/idle interval handling uses a DB-specific text round-trip

**Observed:** The PostgreSQL workspace store currently writes `ttl` and
`idle_timeout` via a Quill `infix` insert that casts lifted string parameters
to `::interval`, and reads them back by parsing PostgreSQL's textual interval
representation.

**Current understanding:** This is implemented in
`WorkspaceStorePostgres.create()` and `WorkspaceStorePostgres.DurationString`
under `modules/server/src/main/scala/com/risquanter/register/services/workspace/`.
The approach is secure because values are still parameterized with `lift(...)`,
but it is PostgreSQL-specific and less idiomatic than a first-class Quill/JDBC
mapping. This was introduced because Quill did not provide a working
encoder/decoder for `PGInterval` in the current setup.

Follow-up review should determine whether to replace this with a more idiomatic
representation, for example:
- a custom Quill/JDBC encoder-decoder for a dedicated interval type,
- or a schema change to store durations as numeric milliseconds/seconds,
- or another typed persistence representation that avoids textual interval parsing.

---

## ✅ 5b. SNAPSHOT dependency resolution strategy in Docker builds — RESOLVED 2026-08-09

All three first-party libraries are published on Maven Central
(`metalog-distribution:0.9.0`, `vql-engine:0.10.2`, `hdr-rng:0.1.0`) and the
migration plan below was executed (DONE-PLAN-DEPENDENCY-REPUBLISH.md): the
`COPY + sbt publishLocal` blocks and both per-Dockerfile `.dockerignore`
files are gone, the frontend build context is `.`, and the graalvm-builder
context is `containers/builders/`. The record below is historical.

**Decision (historical):** Inline `COPY + sbt publishLocal` per Dockerfile (Option 1).

Each Dockerfile that needs `hdr-rng` or `fol-engine` and cannot inherit a
pre-warmed base image copies the sibling source trees into a temporary directory,
runs `sbt publishLocal`, then deletes the source. The compiled `.jar` artifacts
remain in the image's Ivy cache (`~/.ivy2/local/`) for the duration of the build.

Current state:
- `containers/builders/Dockerfile.graalvm-builder` — publishLocal inline; context `..`
- `containers/prod/Dockerfile.frontend-prod` — publishLocal inline; context `..`
- `containers/prod/Dockerfile.register-prod` — no publishLocal; inherits the JVM
  artifacts from `FROM local/graalvm-builder:21`

**Rebuild rule:** if `hdr-rng` or `vague-quantifier-logic` source changes, rebuild
`local/graalvm-builder:21` and `local/frontend:<version>` before rebuilding dependent images.

**Note on Docker context and sibling paths:**  
Docker's `COPY` instruction cannot reference paths outside the build context —
there is no `COPY ../sibling/` syntax. The `..` passed as the context *argument*
to `docker build` is the only valid mechanism when sibling source trees are
needed. Context `.` with sibling paths is not possible in a Dockerfile.

**Migration work required when `hdr-rng` and `fol-engine` are published:**

The following changes must be made atomically once both artifacts are available
from a Maven registry (GitHub Packages or Maven Central):

1. **`containers/builders/Dockerfile.graalvm-builder`**
   - Delete the two `COPY` + `RUN sbt publishLocal` blocks for `hdr-rng` and
     `vague-quantifier-logic`.
   - Update the build comment at the top: remove "Build context must be the
     parent of the register project" and change the example command to use `.`.

2. **`containers/prod/Dockerfile.frontend-prod`**
   - Delete the two `COPY` + `RUN sbt publishLocal` blocks for `hdr-rng` and
     `vague-quantifier-logic`.
   - Change all `COPY register/...` paths back to unprefixed `COPY ...` paths
     (i.e. revert to context `.`).
   - Update the build comment at the top: remove the `..` context note.

3. **`containers/builders/Dockerfile.graalvm-builder.dockerignore`**
   - Delete the file entirely (the new `.` context uses `register/.dockerignore`
     which already has the correct allow-list).

4. **`containers/prod/Dockerfile.frontend-prod.dockerignore`**
   - Delete the file entirely (same reason as above).

5. **`docs/DOCKER-DEVELOPMENT.md`** — update every occurrence of:
   - The graalvm-builder build command: `.. ` → `.`
   - The frontend-prod build command: `..` → `.`
   - The build context explanatory notes in the graalvm-builder and frontend
     sections.
   - The Quick Reference table entries for both images.

6. **`build.sbt`**
   - Add a `resolvers +=` entry if publishing to GitHub Packages (not needed
     for Maven Central which is already on the default resolver chain).
   - For GitHub Packages: pass registry credentials via
     `--secret id=MAVEN_TOKEN,...` in the `docker build` command and write
     `~/.sbt/1.0/credentials` in the Dockerfile builder stage.
   - The `libraryDependencies` coordinates (`com.risquanter %% "hdr-rng"`,
     `com.risquanter %%% "fol-engine"`) remain unchanged.

7. **`docker-compose.yml`**
   - Change `context: ..` back to `context: .` for the `frontend` service
     (widened to `..` solely because the Dockerfile needed sibling source trees;
     once those `COPY` blocks are removed, the context can be narrowed back).
   - Change `dockerfile: register/containers/prod/Dockerfile.frontend-prod` back
     to `dockerfile: containers/prod/Dockerfile.frontend-prod` (the `register/`
     prefix was added because the context root is `..`).
   - `register-server` and `irmin` both already use `context: .` and are unaffected.

---

## 5a. [LOW PRIO / EXTERNAL] `metalog-distribution` — add monotonicity validation to metalog constructor

**Context assessment:**
`MetalogDistribution.fromPercentilesUnsafe` accepts non-monotone quantile arrays
and silently returns `Right(_)`. The metalog is not a general curve-fitter;
its mathematical foundation is that the quantile function $Q(p)$ **is** the
distribution. You supply $\{(p_i, q_i)\}$ pairs, solve the linear system
$\mathbf{q} = \mathbf{M}\mathbf{a}$ for coefficients $\mathbf{a}$, and the result
is a valid probability distribution if and only if $Q'(p) > 0$ for all
$p \in (0, 1)$. Non-monotone input quantile values (e.g. $q_{0.25} > q_{0.50}$)
violate the precondition of the function — the linear system can still be solved,
but the result has a negative PDF on some interval and is not a probability
distribution. Accepting such input and returning `Right(_)` is a contract error,
not a design feature.

**Correct action in `metalog-distribution`:**
Add a `fromPercentiles` constructor that validates strict monotonicity of the
supplied quantile values before fitting and returns
`Either[MonotoneViolation, MetalogDistribution]`. The existing
`fromPercentilesUnsafe` can delegate to it (strip the `Right` branch) or be
documented to explicitly require monotone input as a precondition — whichever
is more consistent with the library's internal conventions.

The validation is a simple linear scan: for each adjacent pair
$(q_i, q_{i+1})$, assert $q_i < q_{i+1}$. The error value should carry the
violating pair and its indices so the caller can surface a meaningful message.

**Consequence for this repo (`register`): none left.**
Register no longer depends on the library validating its own preconditions.
`QuantileAnchors.create` refuses a sequence that does not strictly increase, in
percentile and in loss, and it is the only way an anchor set comes into
existence. Every path into a shape routes through it — the leaf's decoder on the
store-read and request paths, and the browser's form parse — so non-monotone
values cannot reach the fitter from this repo at all.

That is wider than the check it replaced, which sat on the preview request
alone and covered the quantiles only. Register's side is therefore
defence-in-depth already, and it needs no change when the library gains its own
guard.

**Follow-up steps:**

1. **`metalog-distribution`**
   - Add `MonotoneViolation` error type (or reuse an existing validation error
     type if one exists) carrying the violating indices and values.
   - Implement `fromPercentiles(...): Either[MonotoneViolation, MetalogDistribution]`
     with the linear scan guard before the fitting call.
   - Add a unit test: `fromPercentiles` with non-monotone input returns `Left(_)`;
     `fromPercentiles` with strictly increasing input returns `Right(_)` and
     agrees with `fromPercentilesUnsafe` on a known fixture.
   - Update `fromPercentilesUnsafe` scaladoc to state the monotonicity precondition
     explicitly.

2. **`register`** — nothing. The two `fromPercentilesUnsafe` call sites
   (`Simulator` and `DistributionPreviewService`) are both reached only through
   `QuantileAnchors`, so swapping them to a validating constructor would add a
   second check behind one that already holds. Reconsider only if the library
   makes `fromPercentilesUnsafe` unavailable.

**Status:** root cause confirmed, fix not yet started. Blocked on
`metalog-distribution` work.



---

## ✅ 8. vql-engine typed vs. untyped pipeline mismatch — equality predicate not reachable — RESOLVED 2026-08-28

**Resolution:** register's typed dispatcher now registers node-reference
predicates directly — `eq(x, y)` (node identity between two variables),
`named(x, "name")` (node by name), `has_id(x, "id")` (node by id) — retiring the
infix `=` symbol (`PLAN-RISKTRANSFORM.md` §8.12, 0.10.21; the companion
bind-error → HTTP 400 `UNKNOWN_REFERENCE` classifier is §8.11, 0.10.19). The
single-leaf-identity query below is now `named(x, "Cyber Breach")`. The four
investigation questions are answered: the untyped `fol.bridge` / `FOLSemantics`
`=` path was an earlier OCaml-faithful port, never wired into register, and is
being retired library-side (`vague-quantifier-logic` T-006 — typed path is
canonical); equality lands as sort-specific register-side node-reference
predicates (the original option (a)), not polymorphic `=`. Original
investigation note below.

**Observed (2026-05-01).** A motivating query for the post-fix demo
set of `PLAN-QUERY-NODE-NAME-LITERALS.md` is single-leaf identity:

```
Q[>=]^{1} x (eq(x, "Cyber Breach"), gt_loss(p95(x), 5000000))
# "Does the Cyber Breach leaf have P95 loss above $5M?"
```

This cannot be expressed today even after the F1 + F2 + F3 fixes from
that plan land. Reason: no `eq` (or generic `=`) predicate is
registered in the typed FOL dispatcher used by `register`
([RiskTreeKnowledgeBase.scala:100](modules/server/src/main/scala/com/risquanter/register/foladapter/RiskTreeKnowledgeBase.scala#L100)
lists only `leaf`, `portfolio`, `child_of`, `descendant_of`,
`leaf_descendant_of`, `gt_loss`, `gt_prob`).

**The puzzling part.** The sibling `vql-engine` repo *does* implement
equality, but only on a different code path:

- `fol.bridge.ComparisonAugmenter` (untyped) registers `"="` for any
  `Ordering` instance: `"=" -> { case List(a, b) => ord.equiv(a, b) }`.
- `semantics.FOLSemantics:399` likewise registers `"="` in the untyped
  semantics map.

Neither is wired into `register`. `QueryServiceLive`
([QueryServiceLive.scala:18](modules/server/src/main/scala/com/risquanter/register/services/QueryServiceLive.scala#L18))
imports only `fol.typed.FolModel`, and the dispatcher imports only
`fol.typed.{TypeCatalog, … RuntimeDispatcher, …}`. So `register` runs
entirely on the typed pipeline, where equality is absent.

**What needs investigating.**

1. **Why two pipelines exist at all.** Is `fol.bridge` /
   `semantics.FOLSemantics` an earlier OCaml-faithful port that
   `fol.typed` was meant to subsume? An intentional escape hatch for
   ad-hoc usage? A research sandbox? Get a code-archaeology answer
   from the vql-engine ADRs (especially ADR-007 "Preserve OCaml-Ported
   Parser Combinator Core") and any author commentary.
2. **Why typed pipeline has no equality.** Is sort-polymorphic equality
   a known omission, an explicit decision (e.g. equality is meaningful
   only for some sorts and the textbook treats it specially), or a
   simple oversight?
3. **Where equality should land.** Three plausible homes:
   - (a) **Sort-monomorphic register-side predicates** — register adds
     `eq_asset: Asset × Asset → Bool` (and any other sort-specific
     equalities it needs) to its own `RiskTreeKnowledgeBase` catalog.
     Tiny, ADR-compliant, follows the existing per-predicate pattern
     exactly. Doesn't address the broader question.
   - (b) **Generic equality in `fol.typed`** — vql-engine adds
     polymorphic `=` to the typed type-checker / dispatcher. Bigger
     change; needs the typed type-checker to admit a polymorphic
     predicate or to special-case `=`.
   - (c) **Promote / merge the untyped path** — clarify whether the
     two pipelines should converge, then implement.
4. **Long-term posture on the untyped path.** Should `fol.bridge` /
   the untyped semantics layer be deprecated, kept as a separate
   public API, or merged?

**Why this deserves its own investigation step rather than a quick fix.**
Adding `eq_asset` (option a) in 5 minutes would unblock the demo query
but bake in a divergence between two equality stories (sort-specific
predicates here, polymorphic `=` over there) without anyone
understanding why both exist. A short investigation answers the
"why" first; the implementation choice then follows.

**Outcome wanted.** Brief written answer to questions 1–4, then a
follow-up plan (or PR if trivial) that lands equality in the typed
pipeline so Q-E becomes executable. The eq query above is the concrete
test case.

---

## ✅ 9. Design view tree dropdown does not load existing tree structure — RESOLVED (verified 2026-07-23)

**Resolution:** fixed as part of the tree-builder rework (edit-in-place /
FormMode sessions, 2026-07-2x). `DesignView.scala` wires the dropdown
selection to `TreeBuilderState.loadFromTree(tree)`, which populates the
editable working copy (name, portfolios, leaves) and takes the dirty-tracking
snapshot — Design and Analyze dropdowns now both load existing structure, and
Design keeps edit-existing-tree capability. Original report kept below.

**Observed:** With the cluster running under
`docker compose --profile persistence --profile frontend up -d` and a
workspace pre-populated by one of the `examples/demo-*.sh` scripts:

- Loading the SPA at the workspace's capability URL on the **Design view**
  shows the tree's name in the tree-selection dropdown, but selecting it
  from the dropdown does **not** render the pre-populated structure in the
  editor. The dropdown lists the tree; the canvas/structure pane stays
  empty (or in its initial "no tree loaded" state).
- Loading the same workspace URL on the **Analyze view** and selecting the
  same tree from its dropdown **does** load and display the tree structure
  correctly.

So the two views' tree-selection dropdowns behave inconsistently for the
same workspace + tree.

**What needs investigating.**

1. Identify the source of the divergence between the Design-view and
   Analyze-view dropdown handlers — likely candidates: a missing
   "load selected tree into editor state" wiring on the Design side,
   a guard that only populates the editor on freshly-created trees,
   or a separate `Var`/`Signal` for "selected tree" vs "loaded tree
   into editor".
2. Confirm whether the issue reproduces under the in-memory profile
   (i.e. without `--profile persistence`) — if it does, the bug is
   purely client-side; if not, persistence-layer rehydration is
   implicated.
3. Decide the correct fix so that both dropdowns behave identically
   from the user's perspective: selecting an existing tree loads its
   full structure into the view.

**Expected behaviour.** Both Design and Analyze tree dropdowns load and
display the structure of an existing tree on selection. On the Design
view, this must additionally **preserve the ability to pick up editing
of an existing tree** (i.e. the loaded structure becomes the editable
working copy, not a read-only snapshot).

**Outcome wanted.** A short root-cause write-up identifying the
divergent code path, followed by a fix (or follow-up plan if the fix is
non-trivial) that aligns Design-view dropdown behaviour with
Analyze-view behaviour while keeping Design's edit-existing-tree
capability intact.

---

## 10. ✅ `--profile persistence` was a no-op for the server — RESOLVED 2026-07-12 (env-file)

**Was:** `docker compose --profile persistence --profile frontend up -d` started
the postgres and irmin containers but `register-server` connected to neither —
`REGISTER_REPOSITORY_TYPE` and `REGISTER_WORKSPACE_STORE_BACKEND` defaulted to
`in-memory`, and `REGISTER_WORKSPACE_TTL` / `REGISTER_WORKSPACE_IDLE_TIMEOUT`
were absent from the compose env block. A Compose profile only decides which
containers *start* — it cannot change another service's environment — so the
profile flag could never switch the server's backends.

**Resolution:** completed the existing `--env-file .env.irmin` mechanism rather
than adding a second one. An earlier note proposed a `docker-compose.persistence.yml`
override file; that was dropped because `.env.irmin` (already documented in
`PERSISTENT-SETUP.md`) achieves the same result with no new invocation pattern,
and the override file's only unique capability — compose-level `depends_on`
ordering — is already covered by the app's Irmin readiness gate (ADR-031) and,
for Postgres, by Flyway retrying at boot.

Changes made:
- `docker-compose.yml` — added `REGISTER_WORKSPACE_TTL` and
  `REGISTER_WORKSPACE_IDLE_TIMEOUT` to the `register-server` `environment:` block
  with `${VAR:-72h}` / `${VAR:-1h}` defaults (matching `application.conf`, so the
  base in-memory stack is unchanged). Without this an `--env-file` cannot reach
  them: `--env-file` only feeds `${VAR}` interpolation, which requires the var to
  appear in the `environment:` block. `REGISTER_REPOSITORY_TYPE`,
  `REGISTER_WORKSPACE_STORE_BACKEND` and `REGISTER_DB_*` were already plumbed.
- `.env.irmin.example` — extended from 2 vars to the full persistent tier:
  `REGISTER_REPOSITORY_TYPE=irmin` + `IRMIN_URL`,
  `REGISTER_WORKSPACE_STORE_BACKEND=postgres`, and `REGISTER_WORKSPACE_TTL` /
  `REGISTER_WORKSPACE_IDLE_TIMEOUT=120h`. Postgres credentials/Flyway use the
  `REGISTER_DB_*` compose defaults, which already point at the `postgres` service.
- Docs reconciled: `PERSISTENT-SETUP.md`, `DOCKER-DEVELOPMENT.md` (use case C),
  `DEVELOPMENT-SETUP.md` — all now use `cp .env.irmin.example .env.irmin` +
  `--env-file .env.irmin --profile persistence`, and explain why the profile
  alone is insufficient. Removed the stale manual `export
  REGISTER_WORKSPACE_STORE_BACKEND=postgres` step.

One-stop command for a fully persistent stack:

```bash
docker compose --profile persistence --profile frontend --env-file .env.irmin up -d
```

**Verified:** `docker compose --env-file .env.irmin.example config` resolves all
four vars into the container (`irmin` / `postgres` / `120h` / `120h`); the base
`docker compose config` still resolves `in-memory` / `in-memory` / `72h` / `1h`.
Not run: a live restart-persistence smoke test (would require bringing the
running stack down); the app-side `WorkspaceStorePostgres` is separately covered
by its own tests.

**Note (Kubernetes):** this fix is docker-compose only. The K3D/ArgoCD deployment
has the same workspace-store gap — the Helm chart wires Irmin but leaves the
workspace store in-memory. Tracked in `register-infra/docs/TODO.md` ("Deferred —
Blocked on App-Side Changes" → register-db / workspace-store-postgres wiring).

## 11. `WorkspaceReaperSpec` — cascade-deletion across multiple expired workspaces flakes under `TestClock`

**Observed:** The test
`"reaper cascade-deletes trees across multiple expired workspaces"` in
`modules/server/src/test/scala/.../WorkspaceReaperSpec.scala` fails
intermittently. The failure is a pre-existing `TestClock` race,
unrelated to the FOL query-predicate work that touched only
`RiskTreeKnowledgeBase`, `QueryServiceLive` and one new spec.

**Current understanding:**
- The reaper is a ZIO scheduled fiber that fires on a `Schedule` driven
  by the live (or test) `Clock`.
- The spec uses `TestClock.adjust` to advance time past the workspace TTL
  and then asserts that all child trees of every expired workspace have
  been removed.
- Symptom is a count mismatch (some trees still present) rather than an
  exception, which is the classic shape of a `TestClock` race: the
  reaper fiber has not yet observed the clock advance and run the
  cascade before the assertion is taken.

**Reproduction / trigger:**
- Run `sbt 'server/testOnly *WorkspaceReaperSpec'` repeatedly (or as
  part of a full `server/test`); the failure is non-deterministic but
  reliably appears within a small number of runs.
- Likely triggers: ordering of fiber scheduling versus
  `TestClock.adjust`, missing `TestClock.adjust(...).fork` /
  `awaitAllDescendants`, or asserting before yielding to the reaper
  fiber.

**Suspected fixes to investigate (in order):**
1. After every `TestClock.adjust`, insert
   `TestClock.adjust(0.seconds)` or an explicit
   `ZIO.yieldNow` / `awaitAllDescendants` to let the reaper fiber run.
2. Switch the reaper handle the spec uses to one whose schedule is
   driven via an injected `Clock` and use
   `Live.live(...) *> TestClock.adjust(...)` to make the relationship
   between the test clock and the fiber explicit.
3. If neither helps, confirm the reaper itself reads the current time
   from the same `Clock` service the test is adjusting (not a captured
   `Instant.now()`).

**Status:** flagged, untouched. Not blocking any current plan.

---

## 12. Simulation outcomes are not reproducible across re-creations of the same tree — DONE (2026-07-16)

**Observed (2026-05-03).**
`DemoEnterpriseScriptSpec` produces different P95/P99 figures — and
different `satisfied` verdicts on boundary queries — depending on
whether `DemoSimpleScriptSpec` runs first in the same JVM process.
The effect is fully deterministic (same execution order → identical
values), but cannot be reproduced without knowing which ULID block the
tree's nodes will land in.

Affected queries in the demo suite (tolerance-boundary cases): Q1
(`AtLeast(1/4,0.1)` proportion swings 3/21 ↔ 4/21), Q7b
(`About(2/3,0.1)` proportion swings 6/11 ↔ 7/11), Q-D
(`AtMost(1/3,0.1)` proportion swings 9/21 ↔ 11/21). All three straddle
their quantifier's acceptance threshold when the seed shifts.

**Root cause:**
`Simulator.createSamplerFromLeaf`
([modules/server/src/main/scala/com/risquanter/register/services/helper/Simulator.scala](modules/server/src/main/scala/com/risquanter/register/services/helper/Simulator.scala))
derives the HDR entity seed from the leaf's ULID:

```scala
entitySeed = leaf.id.value.hashCode.toLong
```

ULIDs are monotonically time-ordered. When two trees are created
milliseconds apart in the same test run the second tree's nodes receive
ULIDs in a numerically higher time bucket, so `hashCode()` differs from
the first run → different `entitySeed` → different HDR sample stream →
different Monte Carlo outcomes for the same declared parameters
(`probability`, `distributionType`, `minLoss/maxLoss`, `percentiles/quantiles`).

The same instability occurs for any two real-world users who create
"the same" risk tree at different wall-clock times, or any single user
who deletes and recreates their tree. `defaultSeed3=0, defaultSeed4=0`
in `SimulationConfig` were intended to anchor reproducibility, but they
are overridden by the per-leaf `entitySeed` derived from the ULID
timestamp.

There is already a `// TODO: review seed generation (hashcode) to ensure
good distribution and avoid collisions` comment at that site, so the
provisionality was known.

**Consequence for end users:**
- Two runs with identical leaf parameters produce different P50/P90/P95/P99
  figures and potentially different query verdicts.
- Quoting P95 figures from a saved report and comparing them against a
  freshly-simulated tree is meaningless without also recording the
  `entitySeed` (i.e. the ULID).
- The `NodeProvenance.entityId` field in `RiskResult` does record the
  seed that was used, which means reproduction is possible _if_ the
  provenance is preserved — but this requires callers to explicitly
  replay from provenance rather than re-simulating from parameters.

**DECIDED (2026-07-15, final after two same-day revisions):
boundary-assigned seed identities, stored on the node.**

Every leaf carries a **`seedVarId`** (server-assigned at the creation
boundary in sorted-name order, or optionally caller-provided; immutable
once assigned; unique **per tree**; never auto-reused after deletion via
a persisted high-water mark). Every workspace carries a
**`seedEntityId`** (global counter, or optionally provided; workspace =
organizational boundary = the HDR paper's Entity axis). Streams:
`occurrence = 2·seedVarId`, `loss = 2·seedVarId+1`, entity = the
workspace's, derived in exactly one place and shared with provenance.
Portfolios carry **no** seed ID (no stochastic behaviour — retracted).
**No hashing anywhere.** App identity (ULID) and stochastic identity are
deliberately separate types with separate lifecycles.

Implementation plan (full rationale, HDR paper findings, verified
arithmetic, decision log): [DONE-PLAN-SEED-IDENTITY.md](../archive/plans/DONE-PLAN-SEED-IDENTITY.md).
**Implemented in full — see the completion record below.**

**Decision history (do not re-litigate):**
1. *Name-only + 64-bit truncated SHA-256* (locked earlier 2026-07-15) —
   killed by the HDR paper's magnitude budget: IDs are 8 **decimal**
   digits (< 10⁸); 64-bit values are ~3.5×10¹⁰ over the dividend limit
   and silently wrap `Long`, voiding the Dieharder validation.
2. *8-digit name hash + boundary collision rejection* — killed by
   unrecoverable UX ("rename until it stops colliding" is not
   validation) and birthday risk (2% @ 1,000 leaves).
3. *Assigned IDs* (this decision) — the paper's own "chart of accounts"
   model; collision-free by construction; content-determined because the
   ID is stored **in** the node content.

**Findings that stand regardless (details in the plan):**
- **The current code violates HDR's magnitude budget today** —
  `String.hashCode` values are 21× the 10⁸ ID budget; lane dividends 8×
  over the 10¹⁵ limit; HDR's statistical guarantees do not currently
  apply. Fixed as a side effect.
- **Provenance var-IDs are wrong for ~half of all leaves**
  (`Simulator.scala:209-210` records `entitySeed.hashCode + 1000/2000`;
  [RiskSampler.scala:93](../../modules/server/src/main/scala/com/risquanter/register/simulation/RiskSampler.scala#L93)
  uses `riskHash + 1000/2000`; `Long.hashCode ≠` the value outside Int
  range). Provenance-based replay — this item's stated escape hatch —
  is broken today. No test covers it; the plan adds one. Fixed by
  construction (single derivation site).
- The seed derivation was duplicated at two sites
  (`Simulator.scala:194`, `RiskSampler.scala:93`); fixing only the one
  this item originally named would have left results flaky.

**Semantics locked with the decision:**
- Name uniqueness (`RiskTreeRequests.requireUniqueNames`, both write
  paths) remains enforced but now serves **reference semantics only** —
  the name influences no figure. Renames preserve figures *and* cache.
- Reproducibility scope **narrowed by user decision**: within-workspace
  recreation is reproducible; same spec in two workspaces differs **by
  design** (org isolation); cross-workspace/deployment reproduction goes
  via explicit seed-ID provision (export/import round-trip).
- `seedVarId` uniqueness is per-tree, **not** workspace-wide: scenario
  branches must share seed IDs so unedited nodes produce identical draws
  (common random numbers across scenarios — milestone 2b's premise).
- Content addressing (DD-15): seed IDs **in** the node content hash;
  name and ULID **out**; `seedEntityId` as cache scope.
- **API change acknowledged (trigger #1):** optional `seedVarId` /
  `seedEntityId` on requests; both included in responses and exports.

**Status: DONE (2026-07-16).** Plan locked 2026-07-15 (approved in full,
no open decisions); all twelve §10 work-breakdown steps implemented
2026-07-15, plan-§11 test pyramid completed 2026-07-16. Migration
resolved as moot (no data survives; wipe and recreate demo data).
Version bump: MINOR — `0.4.0` (user-decided, executed).

**Completion record (2026-07-16):**
- Domain types, single derivation site (`SeedDerivation.streams`),
  boundary assignment (`SeedVarIdAssigner`), per-tree uniqueness,
  high-water mark, workspace `seedEntityId` (query param on bootstrap),
  optional provided IDs on create / new-leaf update, §5.3 immutability
  rejection with actionable message — all live.
- Test plan §11 delivered at every layer: Layer 0–3 (Iron ranges, exact
  derivation + HDR magnitude budget in `SeedDerivationSpec`, assignment
  properties in `SeedVarIdAssignerSpec`, boundary/API rejections in the
  request specs), **Layer 4 `SeedStabilitySpec`** (recreate → byte-identical
  figures; CRN edit locality; rename changes nothing; entity isolation;
  export → import round trip), **Layer 5 `SeedStatisticalSanitySpec`**
  (Pearson adjacency on dense consecutive IDs, occurrence frequency,
  KS uniformity smoke — deterministic constants), and system level
  **`SeedReproducibilityItSpec`** (Irmin persist → fresh-stack reload →
  identical figures; export → import across servers with pinned entity;
  demo-simple/demo-enterprise **order-independence** — the original
  symptom, asserted directly).
- Demo suite re-baselined with explicit margin assertions; the Q-D
  knife-edge was resolved by moving the quantifier to `AtMost(1/4,0.1)`
  (spec + both demo scripts). BATS suites C and A green; demo data
  recreated; cross-environment reproduction verified live (native
  binary figures == JVM spec figures).

---

## 13. DELETED ITEM, placeholder kept for consistent numbering only

(The content — "[POST USER-DOCS] Document threshold-pie normalisation behaviour
in user documentation" — was removed in commit `413e042` together with item 14
but did not receive this marker at the time. Recoverable via
`git show 8d94ce8:docs/dev/TODO.md` if the doc task should be revived.)

---

## 14. DELETED ITEM, placeholder kept for consistent numbering only 

---

## 15. Authorization domain: compiler-enforced `check()` proof tokens

**Context:** The current `AuthorizationService` is structurally correct (fail-closed
`IO[AuthError, Unit]`, no `grant()`/`revoke()`, ADR-024 compliant). However, the
primary authorization failure mode — forgetting to call `check()` before a handler
executes — is invisible to the type system. A controller can call the business logic
directly without calling `authorizationService.check()`, and the compiler will not
object.

**Analysis:** The same "validate once at the boundary, carry the proof" principle that
Iron applies to input types (ADR-001) can be applied to authorization. The pattern:

```scala
// Opaque — only AuthorizationService can produce this; no external constructor
opaque type Checked[+P <: Permission] = Unit

trait AuthorizationService:
  def check[P <: Permission](
    user:       UserId,
    permission: P,
    resource:   ResourceRef
  ): IO[AuthError, Checked[P]]   // returns the proof, not Unit

// Handler MUST receive the proof; cannot be called without it
def createTree(req: CreateTreeRequest, auth: Checked[Permission.DesignWrite.type]): IO[AppError, Response]
```

`AuthorizationServiceNoOp` would still produce `Checked[P]` (all modes still compile);
the difference is that skipping `check()` is now a compile error rather than a runtime
gap. Every call site where auth was accidentally omitted becomes visible immediately.

**Two compiler invariants that would be added:**

1. **`Checked[P]` proof token** — proves `check()` was called and succeeded with the
   specific `Permission` before the handler body runs. Analogous to Iron's
   `String :| SafeNameConstraint` — the type carries the proof, cannot be forged.

2. **`Authorized[R <: ResourceType]` phantom on fetched resources** — proves the
   resource was fetched *after* authorization, not before. Guards against the
   TOCTOU pattern where a resource is loaded first and then the auth check happens
   against stale data.

**Relationship to the authorization plan:**
This is an implementation refinement to Wave 1 of AUTHORIZATION-PLAN.md's rollout,
not a new architectural concern. The `AuthorizationService` trait signature changes
from `IO[AuthError, Unit]` to `IO[AuthError, Checked[P]]`; all call sites gain a
`Checked[P]` parameter. `AuthorizationServiceNoOp` and `AuthorizationServiceStub`
return `ZIO.succeed(())` cast to `Checked[P]` — intentional bypass, explicitly
documented in type, not accidental omission.

**Why not implement immediately:** The rollout waves in the authorization plan have
not yet landed (Wave 0 infrastructure is the current baseline). The `Checked[P]`
pattern is cleanest to introduce alongside Wave 1 when all `serverLogic` signatures
are being updated anyway. Retrofitting after all waves are wired would require
touching every controller twice.

**Action:** Revisit at Wave 1 implementation time. Evaluate whether introducing
`Checked[P]` from the start is worth the signature surface change, or whether the
`RouteSecurityRegressionSpec` invariants (Wave 6, Invariant 3: "authz.check() called
exactly once per protected request") provide sufficient runtime coverage.

**Status:** design identified, not yet prioritised. Depends on authorization plan Wave 0+.

---

## 16. Authorization plan — compiler and infrastructure security recommendations

**Context:** Analysis of `AUTHORIZATION-PLAN.md` against the "types as proofs" principle
(Iron, ADR-001, ADR-029) and infrastructure hardening identified eight areas where the
current design may benefit from tighter enforcement. These are candidate improvements
worth investigating before or during rollout — not pre-approved tasks.

---

### 16a. `seed()` on `AuthorizationService` may violate ADR-024 at the interface level

Wave 6 proposes adding `seed(userId, workspaceId)` to `AuthorizationService` to write
the bootstrap ownership tuple to SpiceDB. The plan describes this as "the only justified
exception" to the PEP-only constraint. However, placing a write operation on the shared
service trait means all implementations must carry it, and nothing in the type system
prevents it from being called outside the bootstrap handler.

**Recommendation to investigate:** separate `seed()` onto a distinct `BootstrapProvisioner`
service whose ZIO environment type is available only to the bootstrap handler. If the
compiler can express "only this one handler has this service in scope," calling `seed()`
from any other site becomes a compile error rather than a convention. `AuthorizationService`
would remain a pure read interface, fully honouring ADR-024 at the type level. Worth
validating whether ZIO's environment model makes this straightforward or impractical.

---

### 16b. Anonymous sentinel `UserId` may bypass the type-level guarantee

**Status: Design decision taken — Wave 0B pending implementation (DONE-AUTHORIZATION-IMPLEMENTATION-PLAN.md §B)**

`UserContextExtractor.noOp` returns the sentinel `UserId("00000000-...")`. If the mode
selection logic in `AppLayer` has a bug and NoOp is wired in a production environment,
this value could reach a SpiceDB `check()` call. SpiceDB would deny it (no relationships),
but it would appear in audit logs as a real-looking UUID, and no compiler error would
surface the mistake.

**Wave 0B (pending):** `UserId` becomes a sum type with `Anonymous` and `Authenticated(raw: UuidStr)`
variants. `AuthorizationService.check()` accepts only `Authenticated`. Passing the sentinel
to `check()` is then a compile error. The `UserContextExtractor.scala` code comment has been
updated with the two-layer mitigation model. Full migration scope listed in
`DONE-AUTHORIZATION-IMPLEMENTATION-PLAN.md §B` — 14 files across `common`, auth, HTTP controllers,
Tapir codec, and tests.

**Wave 3 (still required after Wave 0B):** The SpiceDB CEL caveat / schema-level subject
constraint that rejects `user:00000000-...` remains necessary as an independent infrastructure
layer — it guards against bypasses that skip the application layer (direct SpiceDB API calls,
misconfigured service accounts, operator error). Must be in place before `fine-grained` mode
is activated in any non-development namespace.

---

### 16c. `AuthConfig.mode` string matching fails open on misconfiguration

The AppLayer ZLayer selection uses:
```scala
case AuthConfig("fine-grained", spicedb) => ...
case AuthConfig("identity", _)           => ...
case _ =>                                    // falls through to capability-only
```

A typo (e.g. `"fine_grained"` with underscore) silently activates `capability-only`
mode — the least restrictive option. This is a misconfiguration that fails open rather
than failing hard.

**Recommendation to investigate:** make `auth.mode` a validated sealed enum or an
Iron-constrained string (`Match["^(capability-only|identity|fine-grained)$"]`) whose
parsing fails the service at startup on an unknown value. The `case _ =>` fallback
should arguably be an error, not a default. Worth checking how the ZIO Config library
handles enum-typed config values to see if this is straightforward.

---

### 16d. `timeoutSeconds: Int` in `SpiceDbConfig` is unvalidated

A raw `Int` allows 0 or negative values, which would produce undefined HTTP client
behaviour. The Iron constraint precedent (`PositiveInt`, `NonNegativeInt`) already
exists in the codebase.

**Recommendation to investigate:** change `timeoutSeconds: Int` to `PositiveInt`. This
is a small, low-risk change that follows established patterns. The only question is
whether the ZIO Config integration handles refined types cleanly for this field.

---

### 16e. ~~`SafeUrl` for SpiceDB endpoint permits `http://`~~ — **Resolved 2026-07-04**

Resolved by introducing `MeshServiceUrl` opaque type in `OpaqueTypes.scala` and using it
for `SpiceDbConfig.url`. Transport security is the mesh's responsibility (Istio mTLS);
application-layer TLS would be redundant and would complicate cert rotation.
See `SpiceDbConfig.scala` and `OpaqueTypes.scala` `MeshServiceUrl` block.

---

### 16f. `Checked[P]` proof token — see TODO §15

Already captured in §15. Restated here for completeness as a companion to the auth
plan rollout.

---

### 16g. Header spoofing test is absent from Phase K.5 exit criteria

The entire Layer 1/2 identity model depends on the Istio waypoint stripping external
`x-user-*` headers before injecting claim headers derived from the validated JWT. If a
request bypassing the waypoint carries a spoofed `x-user-id` header, it presents as an
arbitrary authenticated identity with no JWT required.

The plan references ADR-012 for this requirement but does not include a test that
verifies the behaviour in a deployed cluster.

**Recommendation to investigate:** add a mandatory smoke test to the K.5 exit criteria
that sends a request carrying a forged `x-user-id` header directly to the backend and
verifies it is rejected (403) or that the header is overwritten by mesh injection. The
test must be run against a real Istio deployment — an in-process test cannot exercise
this. Consider whether this test should be part of the K.6 CI pipeline as a post-deploy
check on every deploy.

---

### 16h. SpiceDB provisioning job drift detection scope may be incomplete

The plan says the K.6 CI job should "fail pipeline on drift/validation errors." As written,
this likely catches write errors but may not catch relationships that exist in SpiceDB
but are absent from the config source (orphaned tuples from manual `zed` CLI operations
or earlier CI runs).

**Recommendation to investigate:** scope "drift detection" explicitly to mean a full
reconcile: the CI job should compare the *intended state* (config file) against the
*live SpiceDB relationship graph* and fail if they diverge in either direction —
missing tuples OR extra tuples not in config. Extra tuples represent privilege creep.
Worth reviewing whether the SpiceDB API surface (LookupResources, ReadRelationships)
makes this full-reconcile pattern feasible at reasonable cost.

---

**Status:** analysis only, no decisions made. All eight items are candidates for
investigation; none are committed work. Items 16a–16e concern the Scala implementation
and should be revisited at or before Wave 0. Items 16g–16h concern the K3s rollout
and should be reviewed at Phase K.5 / K.6 planning.

---

## 19. Verify persistence end-to-end with a live restart test (follow-up to item 10) — DONE (2026-07-19)

**Resolved 2026-07-19 — the live test found and fixed a real boot defect, then
passed end-to-end.** First live boot of the native image with
`REGISTER_WORKSPACE_STORE_BACKEND=postgres` crash-looped: Flyway's
`ClassicConfiguration` reflectively copies every registered
`ConfigurationExtension` through a Jackson round trip
(`ConfigurationExtension.copy`), and the GraalVM reflection metadata for those
classes was missing — `MissingReflectionRegistrationError` on
`CleanModeConfigurationExtension.getNamespace()`. Invisible until now because
`WorkspaceStorePostgres`/Flyway only ever ran on the JVM; exactly the gap this
item predicted. Fix (in `modules/server/src/main/resources/META-INF/native-image/`):
`reflect-config.json` regenerated from the official GraalVM
reachability-metadata for flyway-core 11.x (converted to the old per-file
format with explicit `queryAll*` flags — the new combined format implies
query access that the old format must spell out; Jackson needs it to resolve
`@JsonIgnore` on `ConfigurationExtension.getNamespace()`, which lives on the
*interface* method), plus hand-written entries for
`PostgreSQLConfigurationExtension`/`TransactionalModel` (flyway-database-postgresql
has no official metadata) and `org.postgresql.Driver`; `resource-config.json`
gained `db/migration/*.sql` (migrations were not baked into the image at all)
and Flyway's service/version resources. The fix was validated in isolation
with a 12-second probe build inside `local/graalvm-builder:21` (same GraalVM,
`--static --libc=musl`) before the full server rebuild — use that loop for any
future native-reflection issue instead of 5-minute full rebuilds.

Live test then passed in full (disposable workspace, volumes untouched):
persistent stack up via `--env-file .env --env-file .env.irmin` (both files —
`.env.irmin` alone drops `APP_VERSION` and mis-tags the image `dev`); startup
logs confirmed Irmin repository + PostgreSQL workspace store + "Flyway
migrations complete"; workspace + tree created via API; `docker compose
restart register-server` → workspace and tree still resolve (the exact item-10
failure); full `down` (no `-v`) + `up` → still resolve. Test workspace deleted
(204) and probe DB dropped afterwards; stack restored to the in-memory dev
default. The BATS promotion idea below stays open — suite A does not cover the
postgres workspace store; a restart-survival case would have caught the
Flyway-metadata defect in CI.

<details><summary>Original item text (for the promoted-test follow-up)</summary>

Item 10 (`--profile persistence` no-op) was fixed on 2026-07-12 by completing
the `.env.irmin` env-file path. The fix was verified **statically only** —
`docker compose --env-file .env.irmin.example config` resolves all four vars
into the container (`irmin` / `postgres` / `120h` / `120h`) and the base
config still resolves the in-memory defaults. A **live restart-persistence
test was not run** (it would have required bringing the running dev stack
down), and `WorkspaceStorePostgres` correctness is only covered by its own
unit/integration tests, not by an end-to-end compose check.

**What to verify (needs a disposable/fresh stack, not the working dev one):**

1. Bring up the full persistent stack:
   ```bash
   cp .env.irmin.example .env.irmin
   docker compose --profile persistence --profile frontend --env-file .env.irmin up -d
   ```
2. Confirm the server actually selected the persistent backends — check startup
   logs for the Irmin repository + Postgres workspace store being wired and
   Flyway running its migration (not the in-memory fallbacks).
3. Create a workspace + a risk tree via the API (or the SPA at
   `http://localhost:18080`); note the workspace key / capability URL.
4. Restart **only the server**: `docker compose restart register-server`
   (leave postgres + irmin running). Confirm the workspace and its tree still
   resolve after restart — this is the exact failure item 10 was about
   (in-memory workspace store loses everything on restart even when trees
   persist to Irmin).
5. Optionally also confirm risk-tree data survives a full
   `docker compose --profile persistence --profile frontend down` (without
   `-v`) followed by `up` — Irmin/Postgres volumes should retain state.
6. Tear down with `down` (add `-v` only to discard the persistent volumes).

**Consider promoting to a test:** if this passes, a BATS case under `tests/`
that boots the persistent profile, restarts the server, and asserts workspace
survival would guard against a regression in the compose wiring or the
`WorkspaceStorePostgres` boot path. See also the K8s twin in
`register-infra/docs/TODO.md` ("Deferred — Blocked on App-Side Changes"),
which has an analogous pod-restart survival check as its step 5.

</details>

---

## 20. `docs/test/TESTING.md` targeted the retired `/api/risk-trees` surface — DONE (2026-07-14)

**Resolved 2026-07-14 by purge (not reconciliation).** `TESTING.md` had driven
the whole pre-workspace unscoped API — `POST/GET/PUT /api/risk-trees`,
`PATCH .../nodes/{ulid}/distribution`, `.../nodes/{ulid}` (rename),
`DELETE .../nodes/{ulid}` — all of which 404 on the live workspace-scoped
surface (only `GET /health` still resolved), and three of those endpoints no
longer exist at all (node PATCH-distribution / rename / delete; edits now go
through full-tree PUT). Per Daniel: don't re-author to the new surface — the
manual curl walkthrough is already covered by `docs/user/API-TUTORIAL.md`,
`examples/demo-*.sh`, and the `server-it` specs. Removed: API-testing cases
2–12, the `/api/` Protocol Cheatsheet + Payload-Fixtures blurb, the two `/api/`
LEC response-time benchmarks, and the entire outdated "Automated Test Script"
section (plus its TOC entry). Also dropped the dated "Expected Counts (as of
2026-03-09)" table (stale + counts, against the pass/fail-only rule) and all
"New API/DTO" framing. Kept: health check, SBT/Container/BATS/Irmin/Performance
sections. No `/api/` or historical framing remains.

## 21. Automated guard for user input crossing the validation boundary (SAST-equivalent) — OPEN

**Origin (2026-07-19):** the DD-7 security review hand-verified that every
interpolation slot in the new `set_tree` query builder is either constant,
server-minted, or Iron-refined-then-escaped. That verification is manual and
repeats on every change to a query/command builder. Question: can it be
automated so that stringly-typed code introduced by convention-unaware
contributors fails CI instead of relying on review?

**Status: undecided.** Everything below is an assumption to investigate, not a
decision. No tooling has been added; no dependency approved.

### Assumptions to validate before deciding

- **A1 — Market gap (assumed, spot-checked only):** no mature taint-tracking
  SAST for Scala 3. CodeQL: no Scala. Semgrep: parses Scala, but cross-function
  taint analysis assumed too weak to rely on. SonarQube: taint engine excludes
  Scala. Fortify: legacy Scala plugin, Scala 3 support assumed dead. Each of
  these is a point-in-time claim — re-verify current state before ruling
  commercial/OSS SAST out.
- **A2 — Type system as taint tracker (assumed sound):** Iron already encodes
  taint labels (raw primitive = tainted, refined = sanitized, smart constructor
  = sanitizer), so "does user input cross unvalidated" reduces to two finite
  checks: (1) no raw-primitive signatures/fields past the boundary, (2) audit
  of the enumerable escape hatches (`refineUnsafe`, `unsafeFrom`, `assume`,
  `asInstanceOf`). Validate that this reduction has no fourth escape channel
  (e.g. pattern-match extraction, `.value` widening chains, macro-generated
  code).
- **A3 — Default-deny is the ignorance-proof shape (assumed):** package-scoped
  allowlist rules ("no raw String in these packages") fail against contributors
  who put new code in unlisted packages. The rule must be project-wide ban +
  explicit allowlist, so violations fail loudly and the allowlist diff line is
  itself review bait. Validate noise level: how many legitimate allowlist
  entries would the current codebase need?
- **A4 — Highest-leverage single rule (assumed):** "no raw primitives in any
  Tapir endpoint input type" — taint is only born at decode, so closing the
  decode surface contains stringly code downstream even when it exists.
  Validate against current `common` endpoint DTOs.
- **A5 — Tooling candidates (none chosen):** Scalafix semantic rules
  (SemanticDB, Scala 3-capable) for A3/A4 + escape-hatch zoning; Semgrep for
  syntactic seam policies (e.g. "interpolation inside `IrminQueries` must pass
  through `escapeGraphQLString`"); WartRemover as lighter-weight alternative to
  Scalafix. Each adds a build dependency — decision trigger, user-owned.
- **A6 — Known residual gaps (assumed irreducible by tooling):** semantic
  stringlyness stays with human review regardless of tooling — String-where-ADT
  -belongs, missing nominal distinctness between same-typed fields (ADR-018),
  vacuous refinements. The code-quality-review skill's Layer A₀ questions
  remain the guard for these.

### Exit criteria

Decide: adopt (which tool(s), which rules, allowlist policy), or reject with
reasoning recorded here. If adopted: rules live in the build, run in CI, and
the DD-7-style slot-by-slot injection audit becomes automated for every new
query/command builder.

---

## ✅ 22. `Option[BranchRef]` lets "main" be spelled two different ways — RESOLVED 2026-07-23 (BranchChoice consolidation)

**Resolution:** implemented in full, both halves, as the opening task of
Phase C (user decision 2026-07-23, "Option A"):

- New shared selector `BranchChoice { Main; Scenario(name) }` in
  `OpaqueTypes.scala` (cross-compiled; carries no workspace identity, so it
  is legal on the client — unlike `BranchRef`, which embeds `WorkspaceId`).
- The wire keeps DD-8's encoding (`X-Active-Branch` absent = main), decoded
  exactly once by the shared `activeBranchHeader` / `compareBranchQuery`
  inputs in `BaseEndpoint` — every endpoint tuple now carries `BranchChoice`,
  and the ten per-endpoint header definitions collapsed into one.
- `ActiveBranch.resolve` is total: `BranchChoice` in, definite `BranchRef`
  out. `RiskTreeRepository`, `IrminClient`, `RiskTreeService`,
  `QueryService`, `ScenarioDiffService` all take a definite
  `branch: BranchRef` — `Some(BranchRef.Main)`-vs-`None` is no longer
  expressible; `requireMain` is a single equality. `IrminClientLive` still
  omits the GraphQL branch argument for main at the lowest boundary (one
  place), preserving the previous wire behavior against Irmin.
- Frontend: `ScenarioState.activeBranch`, all `branchAccessor` chains,
  `TreeLoadPolicy`, and `BranchBar`'s helpers use `BranchChoice`;
  `CompareTarget` rebased to `{ NotChosen; Target(BranchChoice) }`. The one
  deliberately remaining internal `Option[ScenarioName]` is the scenario
  `forkOf` request field, where `None` = "fork main's head" is genuine (main
  is not a scenario, DD-11 — the case this item's origin already called fine).

Verified: commonJVM + server + app unit suites and the Irmin integration
suite all pass. Original investigation kept below for the record.

*(As originally written:)*

**Origin (2026-07-20):** surfaced while reviewing the signature chosen for the
new `ScenarioService.create`'s source parameter (`Option[ScenarioName]`,
milestone-2b Phase B). That specific parameter turned out fine — `ScenarioName`
has no value that means "main" (main is not a scenario, DD-11), so `None` is
the only way to say it. But the review found that the existing, unrelated
`Option[BranchRef]` parameter used across `IrminClient` and
`RiskTreeRepository` (`get`, `set`, `setTree`, `remove`, `getHistory`, `list`,
`create`, `update`, `delete`, `getById`, `getAllForWorkspace` — roughly 70 call
sites) does not have that property, and the gap is not hypothetical.

**Observed:** `BranchRef.Main` (`OpaqueTypes.scala:352`) is a constructible
value equal in meaning to `None` wherever `Option[BranchRef]` is used to mean
"target branch, default main." `RiskTreeRepositoryInMemory.requireMain`
(`RiskTreeRepositoryInMemory.scala:21-23`) already has to handle both:

```scala
branch match
  case None | Some(BranchRef.Main) => ZIO.unit
  case Some(other) => ZIO.fail(...)
```

Any future consumer of the same `Option[BranchRef]` parameter that branches on
"is this main?" and checks only `None` (forgetting `Some(BranchRef.Main)`, or
vice versa) would silently misclassify a main-targeted call — the "branch
switching silently returns wrong results" failure class the milestone-2b cache
doc's problem statement opens with. `IrminClientLive` currently avoids this
only because it forwards the raw `Option[BranchRef]` to Irmin's GraphQL query
without ever branching on it (`branch.map(_.toBranchRef)`,
`IrminClientLive.scala:36`), and "no branch argument" happens to behave the
same as "branch=main" on Irmin's side — a property of Irmin's API, not a
guarantee the Scala types provide.

**What needs investigating:** whether a dedicated two-case type — e.g. a
selector distinguishing "main" from "a named branch" — should replace
`Option[BranchRef]` at the layers where it represents a real business choice
(`IrminClient`, `RiskTreeRepository` and implementations). Under such a type,
"main" would have exactly one representable value; `Some(BranchRef.Main)` as
an alternate spelling of the default would become structurally impossible
rather than something each new consumer has to remember to normalize — the
same "not just documented against, actually unrepresentable" property the
project's correct-by-construction principle asks for elsewhere (Iron
refinements, `Checked[P]` proof tokens in item 15).

**Where `Option` stays correct and should not change:** the `X-Active-Branch`
HTTP header (DD-8, closed 2026-07-18, not yet implemented — TODO app item 4).
A header is genuinely either present or absent on the wire; `Option[BranchRef]`
there reflects that real optionality, not a business classification standing
in for it. The investigation is about what the value becomes *after* decoding,
not the decode step itself — i.e. whether the decoded `None` (header absent)
should be normalized into the dedicated type's `Main` case immediately at the
Tapir boundary, so nothing past that point ever carries a bare `Option` that
could be confused with wire-level absence again.

**Also relevant to scope:** `IrminConfig.scala:27` (`branch: BranchRef =
BranchRef.Main`) is a plain, required `BranchRef` field, not an `Option` — a
context where `BranchRef.Main` is the correct tool and must keep working
whatever the outcome here. A clean design keeps that usage valid while closing
the duplicate-spelling hole in the optional-parameter contexts.

**Why not implement immediately:** this changes public method signatures
across `IrminClient` and `RiskTreeRepository` (and both implementations,
`IrminClientLive` and `RiskTreeRepositoryInMemory`/`RiskTreeRepositoryIrmin`),
which is a hard Decision Trigger under the project's working protocol, and is
unrelated in scope to the `ScenarioService` work in progress when this was
found. Also worth deciding whether `ScenarioService`'s own use of `BranchRef`
(item 3/4, milestone-2b Phase B) should be designed against the new type from
the start or added as a plain consumer now and migrated later.

---

## 23. No periodic reconciliation for orphaned Irmin resources (trees, scenario branches) — verify need before designing

**Origin (2026-07-21):** surfaced during milestone-2b Phase B work extending
`WorkspaceReaper`'s cascade-delete to scenario branches, and while auditing
`WorkspaceLifecycleController.evictExpired`/`deleteWorkspace` for the same
cascade coverage. All cascade-delete paths in the codebase — the reaper's
TTL loop, the explicit `DELETE /w/{key}` endpoint, and the admin
`POST /admin/workspaces/expired` sweep — are purely reactive: each cleans up
a resource only when *that resource's own workspace* hits a specific
lifecycle event (expiry or explicit delete). None of them ever list actual
storage (Irmin branches under `scenarios.*`, tree paths under
`workspaces/*/risk-trees/*`) and reconcile it against live `WorkspaceStore`
records independent of any particular workspace's own lifecycle firing.

**Observed:** the only two "orphan" mentions in `IMPLEMENTATION-PLAN.md`
("Worst case (crash mid-delete): orphaned trees — reaper cascade-deletes on
next cycle"; "Reaper cascade-deletes trees from evicted workspaces (orphan
bug fix)") both describe the *reactive* mechanism catching a crash mid-delete
because the workspace record itself survives to be reaped normally later —
not an independent scan. If a workspace record is ever lost or removed
without its resources being fully cascaded first (a bug, a crash at exactly
the wrong instant, direct DB/Irmin intervention), nothing today would ever
find or clean up whatever it left behind. The only genuine periodic-sweep
concept anywhere in the codebase, `EvictionStrategy.sweep`
(`services/cache/EvictionStrategy.scala`), is unrelated: it targets the
ephemeral in-memory `ContentCache` (simulation results), not Irmin-persisted
trees or branches, and is currently wired only to `NoOpEvictionStrategy`
(always returns empty — no sweep actually runs).

**Concrete failure mode identified (2026-07-21):** `ScenarioService.cascadeDeleteScenarios`
treats a failed `list` call as best-effort (`.ignore`) — and in both
`WorkspaceLifecycleController.deleteWorkspace` and `.evictExpired`, the
workspace *record* is removed regardless of whether that cascade succeeded.
If Irmin is transiently unreachable at the exact moment cascade runs during
a workspace delete/eviction, that workspace's scenario branches are left
behind, and — because the workspace record is now gone — nothing will ever
retry cleaning them up; there is no future lifecycle event left to trigger
it. This is exactly the failure mode TODO item 23 exists to check for via
property-based testing, not a new problem.

**Step 1 — verify the behaviour is actually needed (user direction,
2026-07-21):** before designing anything, determine whether the reactive-only
design leaves real orphans in practice. Proposed approach: randomized,
property-based testing that simulates a long usage cycle — many workspaces
created / expired / explicitly deleted, scenarios created / deleted,
interleaved with simulated crashes and restarts at random points in the
sequence — then asserts an invariant such as "every Irmin branch or tree path
whose embedded workspace ID has no live `WorkspaceStore` record has already
been cleaned up (or is in-flight) — none are permanently unreachable." A
property test capable of generating long random operation sequences and
checking this invariant would give a concrete, evidence-based answer on
whether leftovers accumulate, and under exactly which conditions, rather than
reasoning about it from worst-case scenarios in the abstract.

**Step 2 — only if step 1 finds real leftovers:** design the reconciliation
solution from first principles, scoped to whatever failure modes the
property tests actually demonstrate (e.g., a specific crash window, a
specific operation ordering) — not a speculative general "scan everything,
delete anything unmatched" sweep built ahead of evidence that it's needed.

**Why not implement immediately:** this would be a new architectural
capability (a background reconciliation job scanning live storage), not a
bug fix to the existing reactive cascade paths — those are being brought to
full, consistent coverage (trees + scenarios, across all three call sites)
as a separate, already-scoped fix. Whether this item is needed at all, and
what shape it should take, depends entirely on step 1's findings.

**Status:** investigation only, no decision made, no code changed.

## 24. Examine browser automation options for testing and development

**Origin (2026-07-21):** surfaced while implementing BranchBar (milestone-2b
Phase B). The working agent had no way to interactively exercise the new
Laminar UI (open the scenario dropdown, click switch/create/delete, confirm
visual state) — verification stopped at compile, unit tests, and direct
`curl` round-trips against the live backend, which confirm the wire format
but not the actual click-through UX. The frontend has no automated
end-to-end coverage of interactive behaviour at all today (`sbt app/test`
only exercises pure state/logic classes, e.g. `TreeBuilderStateSpec`,
`TreePreviewSpec` — nothing renders and clicks through real DOM).

**To examine:** what browser automation is available or worth adding —
a Playwright/Puppeteer-based E2E suite runnable in CI and locally, an MCP
server exposing browser control to the assistant during development
sessions, or both (the two solve different problems: repeatable CI
regression coverage vs. an agent's ability to visually verify a change
before reporting it done). Questions to resolve before choosing:
- Does the assistant's own tool environment support adding an MCP browser
  tool, and what would setup/maintenance cost look like?
- For CI: Playwright vs. Puppeteer vs. something lighter — matched against
  what's already used for BATS smoke tests (Suite C could plausibly gain a
  browser-driven check alongside the existing curl-based ones).
- Where would UI test specs live (`modules/app/src/test`? a new top-level
  `tests/e2e/`?) and what's the minimum useful first spec — likely the
  create-switch-edit-switch-back scenario flow (TODO item, milestone-2b
  Phase B), once its blocking gap (branch-aware tree listing) is closed.

**Status:** investigation only, no tooling chosen, no code changed.

## 25. Scala.js test harness for network-stubbed frontend specs — deprioritized, prior attempt failed

**Origin (2026-07-21):** surfaced as one of three options for covering
milestone-2b Phase B's "create scenario, switch, edit, switch back"
end-to-end item (the other two: item 24's browser automation, or a live
manual round-trip — see `docs/archive/plans/milestone-2b-cache-and-decisions.md`,
Phase Outline, Phase B). Every current `app/test` spec is a pure state/logic
test (`TreeBuilderStateSpec`, `TreePreviewSpec`, etc.) — none exercise
`ScenarioState`/`TreeViewState` against a fake backend. The server module has
a working pattern for this (`SttpBackendStub` + `TapirStubInterpreter`, used
throughout `modules/server/src/test`), but nothing equivalent exists for the
Scala.js/sttp client side.

**Status: deprioritized.** A prior attempt at this failed (per the user,
2026-07-21) — no further detail captured here. Not worth re-investing in
right now. Revisit only if a concrete need for automated frontend network-flow
coverage comes up again; if picked up, check what actually failed last time
before repeating the same approach.

## ✅ 26. Compare branch picker (`AnalyzeView.renderBranchPicker`) — `<select>` desync between DOM and `compareState.compareBranch` — RESOLVED 2026-07-22

**Origin (2026-07-16 session, confirmed by user 2026-07-22):** the Compare
branch `<select>` (`AnalyzeView.scala`, `renderBranchPicker`) rebuilds its
`<option>` list via `children <-- scenarioState.scenarios.signal.combineWith(...)`,
constructing brand-new `option(...)` element instances on every emission.
`controlled(value <-- compareState.compareBranch.signal, onInput.mapToValue --> ...)`
only re-asserts the DOM's selected value when `compareBranch` itself changes —
not when the option list is rebuilt. Removing and recreating the currently
selected `<option>` node resets the browser's `<select>` selection state
(back to the first/blank option) independently of the `compareBranch` Var,
which still holds the user's actual choice — a visible desync between what
the picker displays and what the app believes is selected.

**User confirmed reproducing this 2026-07-22; needs fixing.** Decision
presented (see conversation, decision-guide format): (1) a corrective
re-assert subscription mirroring the existing corrective subscription already in
`FormInputs.parentSelect` (`selectionAndOptions --> {...}`), vs. (2) keyed
reconciliation of the `<option>` list (Airstream's `Signal[Seq[A]].split` by
scenario name) so `<option>` DOM nodes are reused instead of torn down and
recreated, removing the root cause rather than re-syncing after the fact.

**Decided (2026-07-22): Option 2.** Implemented in
`AnalyzeView.renderBranchPicker`, and the same mechanism was confirmed
present (traced, not separately reproduced) in `FormInputs.parentSelect`'s
"Parent Portfolio" dropdown (used on both the Portfolio and Leaf forms in
Design) — its own Option-1-style corrective subscription (`selectionAndOptions --> {...}`)
only corrects an *invalid* selection, not a still-valid one whose `<option>`
DOM node was torn down and recreated for an unrelated reason (e.g. another
portfolio being added while this form's parent field is already set).

Extracted the fix into a shared `FormInputs.splitOptions(options: Signal[List[(String, String)]])`
helper (keyed `.split` rendering of the `<option>` list) instead of
copy-pasting the `.split` call at both sites — both `renderBranchPicker` and
`parentSelect` now call it.

**Status:** fixed, both call sites.

## ✅ 27. `AnalyzeQueryState` stale-result reset — imperative patch in place, more robust alternative available — RESOLVED 2026-07-22

**Origin:** milestone-2b Phase C Comparison-view review (2026-07-16 session).
A stale query result from the previously-selected tree could leak into the
newly-selected tree's chart/Compare curve fetch. Fixed with
`AnalyzeQueryState.resetResult()`, called from an explicit subscription on
`treeViewState.selectedTreeId.signal.changes` in `AnalyzeView.scala`. This
works today, but depends on every future tree-switch path remembering to
call `resetResult()` — the same category of fragility as item 26 and the
dirty-tracking races fixed this session (state kept correct by convention at
each call site, not by construction).

~~**More robust alternative (not yet built):** tag each query result with the
`TreeId` it was computed for, and derive the "current" result as a pure
filter against `selectedTreeId` (stale results for a different tree simply
never display) instead of relying on an imperative reset call wired into one
particular transition path.~~

~~**Decided (2026-07-22):** tentatively Option B (tagged/derived approach).
**Scheduled after milestone-2b's implementation is complete** — the current
imperative fix is live and correct, so this is a deferred re-engineering
pass, not a live bug.~~

**Resolution (2026-07-22):** built sooner than scheduled above, using a
different mechanism than the tagged/derived approach originally sketched —
Airstream's own `flatMapSwitch` combinator, which is the framework's
established tool for "supersede whatever the previous trigger's in-flight
work was still doing," rather than a hand-rolled staleness guard or a
tag-and-filter scheme. `executeQuery()`/`resetResult()` now emit onto a
private `EventBus[Trigger]`; `triggerBus.events.flatMapSwitch(outcomeStream)`
drives `queryResult`/`queryServerError` as the one and only writer. A new
trigger makes Airstream drop the subscription to the previous trigger's
request stream outright, so a stale response can never land after a newer
query has started — not merely "arrive but get filtered," an actual
unsubscribe. Same mechanism applied to `ScenarioDiffState.loadDiff` /
`loadCompareCurves` (item 28's sibling races; `loadCompareCurves` itself was
removed 2026-07-23 in the Phase C branch-cards slice — the compare card's own
`TreeViewState`/`LECChartState` instance fetches its branch's curves now, and
`loadDiff` keeps the pipeline). New `ZJS.toOutcomeEventStream`
(additive, `toEventStream` itself unchanged) supports this by also emitting
on failure, which plain `toEventStream` doesn't.

**Known gap, tracked separately:** `flatMapSwitch` stops *observing* a
superseded request, it does not cancel the underlying ZIO fiber —
`forkProvided` (`ZJS.scala`) discards the fiber handle it gets back from
`Runtime.default.unsafe.fork`, so the abandoned network call still runs to
completion server-side. See item 29.

**Status:** resolved — `AnalyzeQueryState.scala`, `ScenarioDiffState.scala`,
`ZJS.scala`.

## 28. VQL queries spanning multiple trees / multiple scenarios — investigation only

**Origin (2026-07-22):** surfaced while discussing the Analyze Overlay
comparison view (milestone-2b Phase C). Today's vql-engine queries
(`AnalyzeQueryState.executeQuery`) run against exactly one tree on exactly
one branch — the tab's own selected tree and active branch. There is no
mechanism, and no design yet, for a query expression to draw nodes from more
than one tree, or from the same tree across more than one scenario branch
(e.g. "find leaves whose loss changed by more than X between main and
scenario Y").

**Scope:** this is a whole investigation/design task on its own, separate
from the Overlay comparison view's node-selection mechanism (which stays
scoped to one node id shared across exactly two branches). Not started —
no query-language grammar changes, no backend service changes, no UI
changes proposed yet.

**Status:** investigation only, no design started, no code changed.

## 29. `flatMapSwitch` supersedes stale UI state, not the underlying ZIO fiber — investigate whether that gap is worth closing

**Origin (2026-07-22):** surfaced while resolving item 27 with
`flatMapSwitch` (`AnalyzeQueryState`/`ScenarioDiffState`). `flatMapSwitch`
correctly stops a stale request's result from ever being displayed — it
unsubscribes from the previous trigger's inner stream the moment a new
trigger fires. It does **not** cancel the ZIO fiber running the actual
network call: `ZJS.forkProvided` calls `Runtime.default.unsafe.fork(...)`
and discards the returned `Fiber` handle, so a superseded request's HTTP
call still runs to completion server-side (and the response, once it
arrives, is simply never observed) — wasted backend work, not a correctness
problem.

**Scope of the investigation:** whether this is worth closing at all (how
often does a user actually re-trigger fast enough for it to matter?), and if
so, what closing it would take — `forkProvided` would need to retain the
`Fiber` handle per in-flight request and interrupt it when Airstream drops
the corresponding subscription (e.g. wiring `Fiber#interrupt` into an
`onStop` hook of a custom `EventStream`, rather than the current bare
`emitTo`/`toEventStream`/`toOutcomeEventStream` helpers). Not started — no
design proposed, no `ZJS.scala` changes.

**Status:** investigation only, no code changed.

## ✅ 30. LEC chart: per-curve percentile lines (P05/P50/P95) + toggle — RESOLVED 2026-07-22

**Origin (2026-07-22):** two related, previously-planned chart items.

1. **Percentile lines: dotted, toggle, per-curve colour, plus P05 — DONE.**
   Clarified with the user: "per-branch, not per-risk" did **not** mean the
   existing `ColorAssigner`/`CompareColorAssigner` node-colour scheme (left
   untouched, as instructed — including the sequential palette-reuse and the
   manual colour-picker override). It meant: when multiple curves are shown
   together (Compare/Overlay's two branches, or several nodes picked from one
   tree), each curve's own P05/P50/P95 vertical marker lines should be
   coloured to match *that curve's own already-assigned line colour*, not one
   shared colour taken from a single curve as before.
   - `LECGenerator.calculateQuantiles` (server) now also computes `"p05"`
     (`unconditionalQuantile(result, 0.05)`), alongside the existing p50/p90/
     p95/p99 — additive, `Map[String, Double]` needs no schema change, flows
     through `LECNodeCurve.quantiles` automatically.
   - `LECSpecBuilder.buildSpec` (frontend) now builds P05/P50/P95 annotation
     layers **per curve** (was: only the first curve's P50/P95, one shared
     colour) — each layer's `color` is that curve's own `HexColor`.
   - The lines were already dashed (`strokeDash: [4,4]`, pre-existing). Added
     a `showPercentiles` checkbox param (same mechanism the existing
     interpolation dropdown already uses — a top-level Vega-Lite param
     referenced via `expr` in the annotation marks' `opacity`) — no new Scala
     state needed.
   - Test coverage: `LECGeneratorSpec` extended to assert `p05` is present
     and `p05 <= p50` alongside the existing monotonicity checks.

2. **"P50" naming — checked, NOT a mistake, no rename.** The LEC chart's
   "P50"/"P95" come from `LECGenerator.scala` (`unconditionalQuantile(result,
   0.50)` / `0.95`) — a genuine, deliberately-computed median and 95th
   percentile of the *simulated loss-exceedance output*. The leaf-creation
   preview's "P05" (`DistributionSpecBuilder.scala`, `LognormalHelper.scala`)
   is the 5th percentile *input* bound (`minLoss`) used to parameterize the
   lognormal distribution before simulation — a completely different
   statistic from a completely different (pre- vs. post-simulation) dataset.
   The resemblance between the two labels was coincidental; renaming P50→P05
   in the LEC chart would have mislabeled a true median as a 5th percentile.
   No rename made — instead, P05 was *added* to the LEC chart as its own,
   correctly-computed line (see item 1).

**Status:** both items done, full test run green.

**Addendum (2026-07-23) — design superseded by the locked chart UI.** The
resolution text above describes the first implementation (P05/P50/P95 lines
behind one shared `showPercentiles` checkbox). The chart has since moved to
its final form (commits 53a575f, ca82acc, 8e03e00):

- The annotation lines are the **tail quantiles P90 / P95 / P99 / P99.5**
  plus **AAL** — P05/P50 are no longer drawn on the LEC chart.
- Each line has its **own independent toggle** (`showP90`/`showP95`/`showP99`/
  `showP995`/`showAAL`); the shared `showPercentiles` switch is gone. Default:
  only **P95** (and AAL) start checked.
- Labels render as **two stacked lines** ("P95" over the formatted value) to
  reduce collisions when several quantile rules sit close together.
- Server side (`LECGenerator`): curves now always include the x=0 tick with
  the strict y-intercept `1 − P(no loss)`, and `getTicks` clamps its step to
  ≥ 1 so narrow loss ranges (span < nEntries) no longer collapse to a
  single-point (invisible) curve.

---

## 31. Ephemeral Irmin mode — full branch/history features without persistence — OPEN

**Origin (2026-07-25, Phase E planning):** the in-memory repository
(`RiskTreeRepositoryInMemory`) serves only the main branch, so DD-9 disables
the entire scenario/history UI in in-memory mode. Demos and manual testing of
branch features therefore require the persistence profile and accumulate a
permanent irmin-pack store. An "ephemeral Irmin" mode runs the **unchanged**
`local/irmin-prod:3.11-p2` image with throwaway storage: `/data` on a tmpfs
mount (or an anonymous volume discarded on teardown). Exact prod code path —
irmin-pack, GraphQL, the 3.11-p2 merge patch — but all state dies with the
container. This does NOT replace the in-memory repository: Docker-free unit
tests (`sbt server/test`) and BATS suite C keep using the TrieMap backend.

**Scope:**

1. **Implementation** — a compose variant (override file or profile) that
   starts the `irmin` service with tmpfs-backed `/data` instead of the
   `irmin-data` named volume, with `REGISTER_REPOSITORY_TYPE=irmin`. No image
   or Scala changes.
2. **Documentation** — new use case in `docs/user/DOCKER-DEVELOPMENT.md` and
   the register-dev skill's compose section (when to use ephemeral vs.
   persistent vs. in-memory); note the DD-9 consequence (branch/history UI
   available without a permanent store).
3. **Testing** — BATS smoke coverage for the ephemeral variant (start, CRUD +
   scenario fork round-trip, teardown, restart, verify state is empty);
   confirm suites A/C are unaffected.
4. **register-infra** — mirror the option in the sibling repo's Irmin helm
   chart (`../register-infra/infra/helm/irmin/`): a values switch for
   `emptyDir` in place of the StatefulSet's PVC, validated on the local
   k3d/k3s setup per that repo's `docs/K8S-TESTING.md`.

**Open point to verify during implementation:** whether the compose `tmpfs`
form or an anonymous volume interacts correctly with the container's non-root
user (UID 65532) writing `/data`.

---

## 32. Phase F — multi-tree queries

**Origin (2026-07-26):** the Analyze compare redesign (DONE-PLAN-COMPARE-UI-REDESIGN.md)
made loading several trees the norm — a baseline row plus comparand rows — but
the VQL query pane still runs only against the baseline's (branch, tree). Phase F
is to plan how the query pane extends beyond the baseline: per-row query
targeting (run the same expression against a chosen row) or cross-tree
predicates (an expression that draws nodes from more than one loaded tree, e.g.
comparing a leaf's figures across the baseline and a comparand).

**Scope:** design task only — no grammar, backend, or UI changes proposed yet.
Related to item 28 (VQL across trees/scenarios), which frames the query-language
question; this item is the compare-view's driver for it.

**Status:** recorded per user instruction; no design started.

## 33. Tree-history ordering under concurrent writers — informative research only

**Origin (2026-07-27):** Phase E history-slider work established, and pinned with
property tests in `RiskTreeRepositoryIrminSpec`, that `getHistory` returns a
tree's commits oldest-first in commit-DAG (ancestry) order — verified for both
normal writes and a rapid same-second burst. Those tests fire writes
sequentially, so they do not exercise genuinely concurrent writers to one tree.

**Idea:** a test that fires concurrent `set_tree` from multiple fibers at the
same tree on the same branch, then asserts the returned history is still a valid
ancestry chain. Ancestry order is a DAG property and is expected to hold
regardless of writer count; such a test would also likely surface the
lost-update behaviour noted in item 34.

**Status:** informative research only — not scheduled, not a Phase E dependency.
Ordering is already test-pinned for the serialized write stream the app produces
today.

## 34. Tree writes use unconditional `set_tree` (no optimistic concurrency) — informative research only

**Origin (2026-07-27):** `IrminQueries.setTree` writes a tree unconditionally —
no compare-and-set on the branch head. The CAS primitive `test_and_set_branch`
exists but is used only for scenario branch create/delete, not for tree writes.
So two concurrent updates to the same tree on the same branch are
last-write-wins: a lost update is possible.

**Relevance:** independent of history ordering (a separate, DAG-based property
— item 33). It matters only if concurrent editing of a single tree becomes a
real workflow — a multi-writer future the architecture does not currently commit
to either way. Closable by routing tree writes through `test_and_set_branch`
with a read-modify-write retry, mirroring how scenario branch ops already CAS.

**Status:** informative research only — independent of Phase E; no work
scheduled.

## 35. Replace Vega-Lite bound toggles with native Laminar chart controls — polish

**Origin (2026-07-28):** the Analyze LEC chart's toggles (interpolation select +
the P90/P95/P99/P995/AAL/no-loss checkboxes) are Vega-Lite `bind` inputs, so they
carry Vega's default look and are laid out by Vega. The chart-UX change (D1,
Option A) moves them to a left column via CSS and makes the chart width
responsive, but keeps them as Vega-styled inputs.

**Idea (Option C, deferred from D1):** drop the `bind` from the spec and render
native Laminar controls (checkboxes/select) that write straight into the Vega
view signals (`view.signal(name, value)` — `ChartParamStore` already does exactly
this on capture/restore). Gives app-consistent styling and full layout control,
at the cost of a two-way-wired control panel per signal.

**Status:** DONE (0.10.5) — implemented as Option C in DONE-PLAN-ANALYZE-CHART-UX.md:
Vega `bind` inputs dropped; native `LecChartControls` (Laminar) drive the view
signals via `ChartParams`. `Interpolation`/`LecAnnotation` enums are the single
source of truth for the toggle signals.

## 36. Repo-wide ADR template conformance sweep

**Origin:** the error-handling ADR work (boundary-exception reconciliation) brought
the touched ADR(s) into conformance with the `ADR-00X.md` meta-template, but only
the touched ones. Several ADRs predate or exceed the template (e.g. ADR-010 runs
~300 lines vs the 100–200-line target; some lack the exact Context/Decision/Code
Smells/Implementation shape).

**Task:** audit every `docs/dev/decision-records/ADR-*.md` against `ADR-00X.md` (structure, sizing,
timeless-context phrasing, code-first style) and bring each into conformance, or
split oversized ones per the template's guidance. Keep each ADR's number.

**ADR-001 conformance — DONE.** Carried out under
`docs/archive/plans/DONE-PLAN-ADR-001-CONFORMANCE.md` and its inventory sidecar,
both archived. The rest of this item — the other 39 decision records — is not
started. What that pass covered is recorded below.

**Decisions (2026-09-03) — ADR-001 full template conformance rides this item (Option C).**
ADR-001 ("Validation Strategy with Iron Types and Smart Constructors") is
~485 lines against the template's 100–200 target, with ~10 Decision patterns
against the 3–5 ceiling, a broken Decision numbering sequence
(`1,2,3,4,5,7,5,6,7,8` — duplicate 5 and 7), and two sections the template does
not define. The full conformance pass is done here (not folded into the
domain-invariant-hardening plan), because every step of it breaks source
`§`-anchored citations and so needs its own hook token and file inventory. The
specific ADR-001 work:

- **Renumber** the Decision section into a single sequential sequence (fixes the
  duplicate `§5` / `§7`).
- **Extract to `docs/dev/decision-records/ADR-001-appendix.md`** the two
  non-template sections ("Executable Validation Checklist", "Red Flags") and the
  ~80-line §8 "External-System Output Boundary Constraints"
  (`PrintableAscii` / `SecureUrlConstraint` / `ExternalTokenStr` + the credential
  token class). Appendix files are an existing pattern (ADR-004a/007/014
  appendices).
- **Consolidate** the repeated boundary→codec→service→repository code examples
  into one to three worked examples, and collapse the three "validation in X"
  Code Smells into one. Every distinct rule must survive the consolidation.
- Target 100–200 lines in the main ADR.

**Citation sweep (part of this item's scope).** Renumbering and the §8
extraction move the `§`-anchors that source and docs cite by number. Every
citation below must be re-pointed to the new section number or the appendix
anchor in the same change:

- ADR-001 §1 — `modules/common/src/main/scala/com/risquanter/register/http/requests/QueryRequest.scala:20`
- ADR-001 §4 — `modules/server/src/main/scala/com/risquanter/register/services/QueryService.scala:16`; `modules/common/.../domain/data/iron/OpaqueTypes.scala:604,625`; `modules/app/src/main/scala/app/state/LECChartState.scala:65`
- ADR-001 §7 — `modules/app/src/main/scala/app/state/TreeViewState.scala:130`
- ADR-001 §8 — `modules/server/.../configs/SpiceDbConfig.scala:19,76`; `modules/common/.../domain/data/iron/OpaqueTypes.scala:34,42`; `modules/common/.../domain/data/iron/ValidationUtil.scala:112,129`
- ADR-001 named anchor "JSON Bodies with Iron Types" — `modules/common/.../http/codecs/IronTapirCodecs.scala:80`

Several of these are under `modules/**` (hook-gated), so the pass carried its own
inventory document and hook token rather than running as a docs-only change. All
of the citations above are applied.

**Sequencing with the domain-invariant-hardening plan.** This item runs FIRST;
then a consistency sweep; then the domain-invariant-hardening plan
(`docs/archive/plans/DONE-PLAN-DOMAIN-INVARIANT-HARDENING.md`, PLAN-RISKTRANSFORM §9)
adds its new "Aggregate Constructors Are Private" Decision pattern onto the
already-conformant ADR-001. That plan's implementation section is gated on a
consistency sweep of this item's output.

**Status:** in progress. ADR-001 (Option C) conformance is complete — ADR-001
restructured to four sequential Decision patterns (fixing the broken
`1,2,3,4,5,7,5,6,7,8` sequence), `ADR-001-appendix.md` created (External-System
Output Boundary Constraints + Executable Validation Checklist + Red Flags),
examples/Code Smells consolidated, main ADR down to 170 lines. The `§`-anchored
source citations in the mapping above are applied and verified (only §1/§2/§3
remain in `modules/**`; six `ADR-001-appendix.md` references in place). All unit
tiers plus `serverIt` are green. The remaining ADRs in this repo-wide sweep are
not started; ADR-001 completion unblocks the consistency sweep that gates
`docs/archive/plans/DONE-PLAN-DOMAIN-INVARIANT-HARDENING.md`.

## 37. LECGenerator single-pass statistics — efficiency

**Origin (2026-07-23 code review; queued as own item 2026-08-07):** the per-node
LEC statistics in `modules/server/src/main/scala/com/risquanter/register/simulation/LECGenerator.scala`
are computed by independent walks over the same sparse `outcomeCount` map on
every curve request: `calculateQuantiles` runs `unconditionalQuantile`'s
cumulative scan four times (p90/p95/p99/p99.5), `clippedMaxLoss` runs a fifth
for the axis clip, and `averageAnnualLoss` / `probabilityOfNoLoss` each make
their own pass (plus repeated `outcomeCount.values.sum` totals inside them) —
roughly eight traversals per node per request.

**Task:** one cumulative walk over `outcomeCount` computes all of them: running
count crosses the four percentile targets, running loss-weighted sum yields AAL,
and the implicit/explicit zero totals yield the no-loss probability. Keep the
existing public signatures where practical; property tests must assert
byte-identical outputs to the current per-statistic implementations before the
old paths are removed.

**Status:** OPEN. Pure server-side efficiency, no API or output change; payoff
grows with tree size, trial count, and curve count.

## 38. Compare-mode hover: slot-scoped routing fix + mirror toggle (Option B, ruled 2026-08-07)

**Origin (2026-07-23 review, branch-cards slice; retargeted 2026-07-25 to
slot-scoped ids; direction ruled 2026-08-07):** two halves, one routing point.

1. **Bug:** hovering a curve on a compare chart highlights nothing in the tree —
   compare series ids are slot-scoped (`"<nodeId>@<slotLabel>"`, see
   `CompareColorAssigner`), but `ChartHoverBridge.parseHoverSignal` /
   `buildSelectionStore` only handle bare `NodeId` strings.
2. **Accidental behaviour to make deliberate:** the shared hover bridge mirrors
   tree-side hover into every surface indiscriminately; slot-scoped surfaces
   are disconnected from it.

**Task (ruled: Option B):** parse the slot-scoped id into (node, slot) and
route through a fan-out policy with a user toggle in the compare bar:
- **mirror ON (default):** hover highlights the node in every slot whose tree
  contains it — cross-branch tracing, the deliberate version of today's
  accident;
- **mirror OFF:** hover stays in the origin slot only (for heavily divergent
  branches where mirroring is noise).
Toggle state is one boolean in `CompareState`. Do NOT implement against the
old branch-suffixed ids.

**Status:** direction ruled; implementation needs its own plan continuation
(DONE-PLAN-ANALYZE-CHART-UX workstream) before any code.

---

## 39. CoSign signature verification for the image pipeline + GitHub Actions migration

Commissioned 2026-08-09 (DONE-PLAN-DEPENDENCY-REPUBLISH ruling (c)). Think through:

1. **CoSign in the current two-stage build workflow.** First-party libraries
   now arrive as binary artifacts from Maven Central, and sbt performs no
   signature verification (ADR-020 §12 gap). Evaluate signing the artifacts
   at release time (the library repos' GitHub Actions release workflows) and
   verifying with `cosign verify-blob`/Sigstore in the builder and app image
   builds, plus signing the built images themselves (`local/graalvm-builder`,
   `local/register-server`, `local/frontend`, `local/irmin-prod`).
2. **Holistic migration of image creation to GitHub Actions.** All images are
   currently built on developer machines. Design a pipeline that builds,
   signs, attests (SLSA provenance), and pushes them from CI — including how
   the local dev loop (`docker compose` with `pull_policy: build`) coexists
   with registry-published, signed images.

**Status:** open — design-level plan drafted (`PLAN-SIGSTORE-VERIFICATION.md`,
2026-08-10) and awaiting review. **Scope widened 2026-08-10 (user):** the plan
now covers the repository's full CI pipeline (no CI exists today) — build+test
stages, static analysis (SAST + style; assessed tool baseline in the plan's
§7.3), dependency/secrets/container scanning, image publishing to
`ghcr.io`, and the original signing/verification stages. Implementation
requires elevation to implementation-grade (file inventory, scripts, workflow
YAML), plan approval, and a mandatory `/security-review-deep` before landing.
The release authorization gate is ruled (plan §7.5, 2026-08-12: TOTP +
protected environment + signed release tag). Open decisions ride in the
plan's §5 (admission controller; Rekor monitoring) and §7.6 (custom-rule
mechanism; compiler-flag hardening; trigger granularity).

3. **Container and base-image scanning is a prerequisite, not a nice-to-have.**
   Every external base image is pinned by digest and every OS package by exact
   version (ADR-020 §1). Pinning removes silent drift, and in exchange it removes
   automatic security patching: a digest-pinned base keeps shipping a
   known-vulnerable layer until a person bumps it. The pins are only safe while
   something watches them. The scanning stage this item already lists must
   therefore produce a bump trigger, not just a report — a scheduled scan of the
   built images and of the pinned bases, failing or raising an issue when a fixed
   version exists upstream. Design it together with the pin-bump procedure in
   `VERSION-UPGRADE-PROTOCOL.md` so scanner output names the pin site to edit.

---

## 40. ~~Bound the multi-LEC endpoint's node-id list~~ — **Resolved 2026-11-14**

`getWorkspaceLECCurvesMultiEndpoint` accepts `jsonBody[List[NodeId]]` with no
maximum size — a workspace-key holder can request thousands of curves in one
call. Add a max-size refinement at the type boundary, consistent with the other
request bounds: the 10 000-node tree ceiling and the 8 MiB body cap. Candidate to share the
bounded-input mechanism with the screening-query length cap (TODO 41) — one
limiting mechanism, not per-endpoint re-implementations.

**Status: DONE (2026-11-14).** `PLAN-RISKTRANSFORM` M4 slice 1 landed the bound:
`LECCurvesMultiRequest` refines the requested node list against the 10 000-node
tree ceiling, `RiskTree.MaxNodes`, alongside the two selection bounds, and refuses
a longer list in its decoder with `TooMany` naming `Nodes`. (Moved here from the
code-quality-review skill's known-gap note, 2026-08-10; originally flagged in a
security review.)

---

## 41. Screening-query input bounds

`QueryRequest.query` is an unbounded raw `String` (no Iron refinement) and
the query language currently allows unrestricted quantifier nesting —
evaluation cost is O(n^k) in nesting depth k. Two parts: (a) an Iron
`MaxLength` refinement (~1024; analytics queries are legitimately longer
than the 256-char targeting predicates) — fold into the vql-engine 0.11.0
adoption sweep (PLAN-RISKTRANSFORM §8.2 M3), which touches these call sites
anyway; (b) an evaluation-cost/quantifier-depth bound — placement RULED
engine-side (PLAN-RISKTRANSFORM §8.4-3, 2026-08-10): a fragment-membership
API beside the engine's `fol.typed` layer, one walker driven by two fragment
specs (targeting: no quantifiers/functions; screening: quantifier depth ≤ k),
so targeting predicates and screening queries share one implementation (the
F5 single-mechanism requirement). Ships as engine 0.11.x after 0.11.0.

**Status:** part (a) resolved — `QueryRequest.query` is `QueryText`, at most
2 048 characters, refined by the decoder (PLAN-RISKTRANSFORM §11). Part (b)
open — its mechanism is ruled (§8.4-3), built as the sibling engine's fragment-membership
API and consumed at register's write-path validation (M2/M3).

---

## 42. Scenario creation has no per-workspace rate limit

Branch and scenario creation is unmetered per workspace. A key holder can
create unbounded branches, each with storage and bookkeeping cost.

Two different limits are in question, and each belongs where its caller is
known. ADR-021 §4 separates them.

- **A limit per client address**, for callers who hold no key, such as
  `POST /workspaces`. Only the component that holds the client's connection
  knows the address, so the limit belongs there and not in the application. In
  compose that is the frontend's nginx. Host port 8090 reaches register-server
  without passing nginx, so a limit in nginx covers only port 18080. In k3d it is
  the Envoy Gateway, as a rate-limit policy in `register-infra`. Neither limit
  exists (threat model `docs/dev/threat-models/APPLICATION-TM.md`, T8).
- **A limit per workspace**, which this item is about. ADR-021 §4: "A
  per-credential limit is a different question and would legitimately sit in
  the application, because the workspace key is a value the application holds
  and the edge cannot see." It counts creations per resolved workspace, so it
  needs no client address.

**Status:** open (moved here from the code-quality-review skill's known-gap
note, 2026-08-10).

---

## 43. Design-view history — slider, read-only pinned mode, fork-from-history, revert (needs deeper design)

Moved here from Phase E (`DONE-PLAN-PHASE-E-HISTORY.md`, "Slice E-B") on
2026-08-11: Phase E is closed with this slice carried out for its own design
pass rather than built as-specced. The rest of Phase E (backend history/revert,
the Analyze slider, per-branch tree uniqueness) landed.

**Feature.** Bring the history/time-travel affordances to the Design view, plus
the write actions that belong there. `HistorySlider` is currently wired only
into `AnalyzeView`; `DesignView` has no slider, no read-only pinned mode, and
no fork/revert UI.

**Reusable pieces already landed (Slice E-A).** `HistorySlider` component,
`TreeHistoryState` (history endpoint + `LoadState`, per (tree, branch)), and
`SlotCoordinate.at: Option[CommitHash]` (`None` = live head, `Some(hash)` =
rewound) exist and work in Analyze. The backend is complete: `getHistory`
(oldest-first ancestry, pinned by `RiskTreeRepositoryIrminSpec`), pinned reads
via the `at` revision, revert, and scenario create with `source = Commit(hash)`.

**What Slice E-B originally specified (context, not a locked design):**
- Design gains the same slider under its tree selection. Rewinding pins
  `DesignView` read-only: tree detail + forms show the pinned state, all edit
  affordances disabled, a pinned banner names timestamp + short commit hash.
  Reuses the existing `selectionLocked`/read-only mechanism.
- A selected node absent at the pinned commit is dropped with a transient
  "not present at this point in time" notice (no greyed placeholder).
- **Fork button** in Design next to the slider — greyed at head, active when
  rewound; prompts for a `ScenarioName`, creates with `source = Commit(hash)`,
  switches the tab's branch to the new scenario, leaves the user editing in
  Design at the inspected state. (This supersedes the earlier "fork lives in
  Analyze" placement, which only existed to avoid building a read-only Design
  mode — that mode now has independent value for inspection.)
- **Revert** stays in Design: BranchBar scenario-menu item "↩ Revert this
  branch…"; NEW `TreeRevertState` + NEW `RevertModal` (destructive confirm
  naming branch + target commit, MergeModal pattern).

**Files it would touch (from the plan's inventory):**
`modules/app/src/main/scala/app/views/DesignView.scala`, plus new
`TreeRevertState` and `RevertModal` under `app/state` / `app/components`, and
the BranchBar scenario menu.

**Why "deeper design," not just build.** The read-only-pinned Design
interaction, the fork-from-rewind placement, and the revert-confirm flow are UI
decisions worth revisiting before implementation rather than lifting the plan's
provisional spec verbatim. Redo the interaction design, then plan the slice.

**Status:** open — design first.

---

## 44. `descendant_of` / `leaf_descendant_of` predicates walk the subtree instead of the ancestor chain — efficiency

**Observed.** The `descendant_of(desc, ancestor)` predicate in
`RiskTreeKnowledgeBase` is a boolean membership test but is implemented by
building the ancestor's entire descendant set and checking membership:
`(index.descendants(ancestor) - ancestor).contains(desc)`. Cost is O(size of the
ancestor's subtree) per call. `leaf_descendant_of` does the same plus a leaf
check. The set is not cached, so nothing is amortized across calls.

**Cheaper primitive already exists.** `TreeIndex.isAncestor` /
`ancestorPath` walk the single-parent chain upward — O(depth). Since
`descendant_of(desc, ancestor)` is logically `isAncestor(ancestor, desc)`, the
predicate could be `desc != ancestor && index.isAncestor(ancestor, desc)`
(`leaf_descendant_of` adds `leafIdSet.contains(desc)`). Depth is bounded by
subtree size and usually far smaller, so the upward check wins or ties for a
membership test and never loses. The gap is largest under quantification:
`forall x. descendant_of(x, root)` is O(n²) with the current subtree build vs
O(n · depth) walking up.

**Scope.** Behaviour-preserving — same results, better complexity. The `desc !=
ancestor` guard preserves the current strict/irreflexive semantics
(`isAncestor` is reflexive; `descendant_of` is not). `TreeIndex.descendants`
itself stays — it is the right tool when the whole set is genuinely needed (e.g.
change fan-out); this is only about the two boolean predicates using a
set-builder where a path-check suffices.

**Files it would touch.**
`modules/server/src/main/scala/com/risquanter/register/foladapter/RiskTreeKnowledgeBase.scala`
(two predicate bodies). No signature, DTO, or wire change.

**Status:** done (0.10.20) — both predicates now walk the parent chain via
`TreeIndex.isAncestor` (strict, `desc != ancestor` guard); behaviour-preserving,
existing suites green. Plan: `docs/dev/PLAN-PREDICATE-EFFICIENCY.md`.

## 45. Asset knowledge graph — future epic (placeholder; collects two parked threads)

**Not scheduled. Not designed.** A future, separate epic gated on a prerequisite
that does not exist yet: an asset/knowledge-graph domain where assets carry risks
and risks carry mitigations (`has_risk`, `has_mitigation`), beyond today's
single-node-sort risk tree. This item exists only so the two threads already
parked for it are not orphaned; it is deliberately a pointer, not a spec.

**Threads to pick up when this epic is drafted:**

- **Dependence-concept applicability.** `docs/scratch/DEPENDENCE.md` (b) explicit
  dependence modelling and (c) alternative comparison metrics are marked "needs
  further consideration" precisely because dependence is premature until the
  asset graph exists. Revisit their applicability and approach then. (Today the
  tool models no cross-risk dependence; with-vs-without portfolio comparison is
  the sensible influence-tracking.)
- **Asset-scope mitigation targeting.** `docs/archive/plans/MITIGATION-PRE-PLANNING.md`
  "Follow-ups (future / asset-scope)": the precomputed unary predicate
  `has_unmitigated_risk(x) ≝ ∃r. (has_risk(x, r) ∧ ¬∃m. has_mitigation(r, m))`
  and D5 (client-facing mitigation API, own ADR). These need the auxiliary sorts
  (`RiskType`, `Mitigation`) the asset graph introduces.
- **Bounded-quantifier targeting.** If the asset graph introduces a sort that
  is both quantifiable and legal in a targeting predicate, whether targeting
  should admit bounded quantifiers over it (and where the sort-aware check
  would run) becomes a design question then. Moot until such a sort exists —
  today the node sort is the only targeting sort, and mitigation-state
  predicates are permanently barred (self-reference/fixpoint).

**Status:** open — future epic, prerequisite-gated (no asset-graph domain yet).

---

## 46. Reify tree-level collection bounds as Iron `MaxLength` refined types (Lever 2) — deferred

Reference: `docs/dev/plans/PLAN-RISKTRANSFORM.md` §9, "Lever 2".

**What it is.** Replace the plain collection fields on the domain aggregates —
`RiskTree.nodes`, `RiskTree.mitigations`, `TransformPipeline.steps`,
`RiskPortfolio.childIds`, `QuantileAnchors.values` — with
Iron `MaxLength[N]`-refined collection types, so the count ceiling is carried in
the type and enforced by the compiler at every construction site. This would be
the codebase's first collection-level Iron refinement (all current Iron uses
refine a scalar), and §9 scopes it all-or-nothing.

**Finding — no marginal security benefit over a boundary validator.** The
attacker-facing control against oversized-payload resource exhaustion is the
runtime rejection at the request boundary: the count validators in
`RiskTree.fromNodes` (landing in §9) plus the zio-http request body-size limit.
Both are runtime checks at the point untrusted input enters. An Iron
`MaxLength` type enforces the same bound at construction, so at the boundary it
is functionally equivalent to a validator — it rejects the same inputs at the
same place. Iron's extra guarantee is compile-time: no *internal* code path can
build an over-limit collection and pass it downstream. That is defence-in-depth
against a future internal bug, not a new attacker-facing control, because an
attacker only reaches the domain through the already-guarded boundary.
Consequently, deferring Lever 2 does not weaken the system's resistance to
malicious oversized input: §9's `fromNodes` count validators have landed via
`PLAN-DOMAIN-INVARIANT-HARDENING.md` (node count ≤ 10 000, childIds ≤ 1 000,
expert points 2 … 20, mitigations ≤ 1 000), alongside the explicit 8 MiB
request body cap.

**Why deferred.** First cross-platform (Scala.js + zio-json + tapir `Schema`)
collection refinement; the churn and round-trip-verification risk are
disproportionate to a correctness-only (not security) marginal benefit once the
`fromNodes` validators exist. Revisit as its own scoped change.

**One of the five is now bounded by construction without an Iron type.**
`QuantileAnchors` is a private-constructor type whose only entry point refuses a
count outside 2 … 20 and a sequence that does not strictly increase, so no
value of it exists that breaks either rule. That is what Lever 2 wants for this
collection, reached through a smart constructor rather than through the type
parameter. It does not deliver the compile-time half — a caller still writes a
`Vector` and learns at runtime — but it narrows what the deferral is costing to
four collections rather than five.

**Status:** deferred — the runtime bounds have landed
(`PLAN-DOMAIN-INVARIANT-HARDENING.md`: `RiskTree.fromNodes` node-count +
node-name-uniqueness, `RiskPortfolio.create` childIds cap, plus the 8 MiB
request body cap), and the expert-point range is enforced in
`QuantileAnchors.create`. Iron `MaxLength` collection typing remains as a later
compile-time hardening.

**Correction from the M4 slice 10 security review, 2026-11-19.** The finding
above names the `RiskTree.fromNodes` count validators as the attacker-facing
control. That was inaccurate about where the control ran. `fromNodes` runs only
after `resolve` has refined every submitted entry, so the validators bounded the
stored tree and not the work or the refusal. A tree write of about 73 000
mitigations inside the 8 MiB body was refined in full, with a refinement loop
that grew with the square of the count. It was then refused with every entry's
refusals, in a response several times the request's size and one unbounded log
line. The fix ruled for `PLAN-RISKTRANSFORM.md` §7.6.19 makes the premise
accurate. `resolve` refuses a submission by its node and mitigation counts
before refining any entry, and a refusal's log line has a fixed upper size.

**The conclusion survives the correction.** Once the counts are checked first in
`resolve`, an attacker still reaches the domain only through that check. A
ceiling carried in the type would still add only the compile-time guarantee
against an internal construction path, so the deferral's reasoning stands.

**Next step: the first work after `PLAN-RISKTRANSFORM.md` closes.** Re-read this
item against the code as it then stands. Confirm that the seven count checks,
over four ceilings, share one rule (`ValidationUtil.requireAtMost`) and that `resolve` checks the
tree's two ceilings before refinement. Then decide whether Lever 2 stays
deferred, is scoped as its own plan, or is dropped.

---

## 47. `Simulator.performTrials` cuts the loss phase into exactly `parallelism` chunks — investigate a finer partition

**What the code does today.** `performTrials` splits the successful trials into
`batchSize = successfulTrials.size / parallelism` pieces and then runs them under
`.withParallelism(parallelism)`. The number of chunks and the number of fibers
allowed to run are therefore the same number, so every fiber receives exactly one
chunk and has nothing to pick up when it finishes.

**Why that can waste time.** `sampleLoss` is an inverse-CDF evaluation whose cost
is not constant per trial — a metalog solve takes a variable number of iterations
depending on where the trial's draw lands. One chunk that happens to collect
expensive draws holds the whole leaf open while the other fibers sit idle. With
8 chunks of 625 trials where one chunk costs twice the others, the leaf finishes
in 1250 time units against 703 units of perfectly-spread work: the machine runs
one-eighth busy for the second half.

**The change to evaluate.** Keep the cap at `parallelism`, cut into several times
as many chunks (four times as many, say). Fibers that finish early take the next
unclaimed chunk, so an expensive region is absorbed rather than serialised.

**Provenance and confidence.** This was found by reading `Simulator.scala`, not
by profiling. Nothing here has been measured, and the reasoning rests on two
unverified assumptions. Both must be settled before any code changes — the
change is not merely unproven without them, it can be actively harmful (see
Assumption 1).

### Assumptions to validate before deciding

**Assumption 1 — ZIO's bounded `foreachPar` is a worker pool, not a throttle.**
The whole benefit depends on `ZIO.foreachPar` under `withParallelism(n)` running
n worker fibers that pull chunks from a shared queue. If instead it forks one
fiber per chunk and throttles how many run at once, a finer partition buys
nothing and costs extra forks — it makes things slightly worse, not neutral. So
this assumption does not merely gate the benefit; getting it wrong inverts the
sign of the change.

*How to check:* read the `foreachPar` / `Parallelism` FiberRef implementation in
the ZIO 2.1.24 source (zio-core, `ZIO.scala` and `ZIOCompanionVersionSpecific`).
Confirm by experiment as well: a list of chunks with one deliberately slow
element, timed under a fine partition against a coarse one, distinguishes the two
implementations directly.

**Assumption 2 — per-trial `sampleLoss` cost varies enough to produce
stragglers.** If every trial costs roughly the same, an even static partition is
already optimal and there is nothing to rebalance. The premise is that a metalog
inverse-CDF solve takes a variable number of iterations depending on where the
draw lands, and that tail draws cost materially more than central ones.

*How to check:* measure the per-trial time distribution for a fitted metalog and
separately for the lognormal path. The number that matters is the spread (the
ratio of the slowest decile to the median), not the mean.

**If both hold, then measure.** A before/after on a realistic leaf — a 10 000-trial
leaf at a middling occurrence probability — is what decides it. The change is
worth nothing without that number.

**Status:** open, investigation only. Ruled 2026-09-11 to leave the current
partition in place until both assumptions above are settled and the before/after
is measured.

**Not the same issue as the resolver's unbounded fan-out.** This item is about
how one leaf's trials are divided. How many leaves run at once is a separate
problem with its own plan — PLAN-REF(SIMULATION-CONCURRENCY-BOUNDS),
`docs/dev/plans/PLAN-SIMULATION-CONCURRENCY-BOUNDS.md` (see item 48).

---

## 48. The resolver's fan-out across risk nodes is unbounded — plan written, awaiting approval

**Observed:** `CachedResultResolverLive` resolves a portfolio's children with
`ZIO.foreachPar` and recurses, with nothing limiting the fan-out. One request
forks one fiber per risk node in the subtree and starts one Monte Carlo
simulation per uncached leaf simultaneously. A 500-leaf tree runs 500
simulations at once, each holding a partially built trial map. The only ceiling
is the ZIO runtime thread pool, which caps CPU use but not fiber count or
memory.

`SimulationConfig.maxConcurrentSimulations` was meant to be that limit and is
read by no production code, so the value an operator sets controls nothing.
`ZIO.withParallelism` cannot supply the limit either: it sets an inherited
fiber-local value, so a recursive traversal applies it per portfolio and admits
`n^depth` leaves per request rather than `n`.

**Status:** design approved in direction and every decision ruled;
implementation deliberately deferred.
PLAN-REF(SIMULATION-CONCURRENCY-BOUNDS),
`docs/dev/plans/PLAN-SIMULATION-CONCURRENCY-BOUNDS.md` carries the mechanism, a
worked example with timings, the deadlock argument for acquiring permits only at
leaves, and the exact signatures. One plan still lands before it,
`DONE-PLAN-CACHE-REGISTRY-RENAME.md`, because both change
`CachedResultResolverLive.scala`. Its other prerequisite,
`PLAN-TELEMETRY-EXPORT.md`, landed in 0.10.37, so the ruled saturation gauge can
now be read. Nothing is implemented until that plan is approved.

---

## 49. Mitigation scope memo holds one revision per slot; two is ruled and not yet built — an adaptive revision cache if that ever binds

**Observed:** `MitigationScopeResolverLive` memoizes resolved mitigation scopes
in a `Ref`-held map keyed by `(TreeId, BranchRef)`. The commit hash is a validity
stamp inside the value, not part of the key, so revisions never accumulate and
memory stays bounded by the number of live tree-and-branch pairs.

**Ruled 2026-09-13: the slot holds two revisions, evicting the least recently
used.** The code today still holds one; the capacity-2 change is specified in
`docs/dev/plans/PLAN-RISKTRANSFORM.md` §7.6.8 and lands with that plan. The
ruling closes the cost this item was originally written about — a single slot
means a historic read overwrites the head entry, so a caller alternating between
a pin and the head recomputes on every call and the memo contributes nothing. At
capacity two the head survives any amount of scrubbing, because the scrubbing
revisions all contend for the second position.

What remains open is the *adaptive* version, for a caller that alternates across
more than two revisions. Nothing in the product does that today.

**Why this is not scheduled:** the upgrade is an adaptive bounded cache over
revisions — the composite key `(TreeId, BranchRef, CommitHash)` plus an eviction
policy to cap the entry count. A composite key is only unbounded without such a
policy; with one it is a legitimate design, and the only thing separating it from
the ruled capacity-2 slot is that a global policy adapts (one hot tree may hold
many revisions) while a per-slot capacity guarantees (the head can never be
evicted by activity elsewhere). It is only worth building once something actually
alternates across more than two revisions, and nothing in the product does that
today. It is not tied to any milestone: the circumstances that would justify it
can arise at any point, before or after the mitigation work completes.

**Trigger criteria — any one of these is the signal to build it:**

1. **A feature lands that alternates revisions within one user interaction.**
   This is the trigger that can be checked without production traffic, by
   reading the design rather than measuring. The design-view history slider
   (item 43) is the concrete candidate: dragging it steps through revisions, and
   every step would recompute the full scope resolution for every mitigation.
   Scenario compare mode is the second candidate if it ever resolves scopes at
   two revisions in one request.
2. **Resolution time becomes visible in the simulation telemetry.** Metrics now
   reach the collector and are readable in Prometheus format on port 8889, so a
   resolution duration that is no longer small against the surrounding request
   is a measurable signal. What is still missing is the instrument itself,
   `risk_result.scope.resolution_duration_ms`; adding it is part of this item,
   not a prerequisite held elsewhere.
3. **A tree in real use exceeds roughly two thousand nodes.** Resolution is
   O(mitigations x nodes) cheap evaluations; the ruling that made head-only
   correct assumed hundreds of nodes and depth under ten. An order of magnitude
   past that invalidates the assumption the ruling rests on, so the ruling
   should be re-derived rather than re-applied.

**What it would carry with it:** the eviction policy belongs with
`ContentCache`'s `EvictionStrategy` rather than duplicated, so building this
means extracting a generic bounded cache that both use. That extraction is part
of this item's cost, not a separate task, and it is the cost that made the
capacity-2 slot the better trade at two entries.

**Not a memory concern.** The capacity-2 slot is bounded by construction. This
item is about wasted recomputation, never about growth.

**Revisit this item whenever the eviction-strategy topic is opened** — item 52
says why, and this item is one of the cases that survey must weigh.

---

## 50. No decision record governs metric instrument naming

**Observed:** the project has full OpenTelemetry instrumentation —
`MetricsLive` provides a `Meter`, and `CachedResultResolverLive`,
`RiskTreeServiceLive` and `AuthorizationServiceSpiceDB` each create instruments
from it. A consistent convention is visible across them: dotted lowercase
`subsystem.area.measurement` names with the unit as a suffix where it
disambiguates (`risk_result.simulation.duration_ms`), a unit and description
always supplied (`"1"` for dimensionless counts), instruments created once at
layer construction and passed into the constructor rather than created per call,
and attributes attached per recording rather than baked into the instrument.

None of that is written down. ADR-002 is the logging strategy and covers
`ZIO.logInfo` and the Logback bridge, not metric instruments; no other decision
record mentions them. The convention holds only because each new instrument was
written next to an existing one.

**Why it matters:** a fourth subsystem adding metrics has nothing to conform to,
and a divergent naming scheme is not something review would reliably catch.
Dashboard and alert queries are written against name prefixes, so an
inconsistent name is a silently broken query rather than a visible error.

**Shape:** a short decision record stating the four conventions above, with the
existing instruments as the reference examples. Not urgent; worth doing before
the next subsystem adds instruments.

---

## 51. A reaped workspace's caches are never released — owned by a plan

**Observed:** `ContentCacheRegistry` and `MitigationScopeResolverRegistry` both
create an entry per workspace on first access and never remove one. The
workspace teardown path — `CascadeDelete.workspace`, reached from the explicit
delete endpoint, the admin eviction sweep and the background reaper — deletes
the workspace's trees and scenario branches and touches neither registry. So an
expired workspace's simulation results and resolved mitigation scopes stay in
memory, reachable by nothing, until the process restarts. The server container
is limited to 256 MB.

`ContentCacheRegistry`'s scaladoc states the intent and concedes the gap in one sentence:
*"Cache lifecycle = workspace lifecycle; a deleted workspace's cache lingers
until restart (NoOp eviction)."*

**Status:** owned by `docs/dev/plans/PLAN-WORKSPACE-CACHE-RELEASE.md`, which
carries the exact signatures, the three call sites, the release-after-cascade
ordering, the in-flight race it deliberately does not close, and the test plan
built on `ContentCache.stats` so the proof is that the memory is gone rather
than that a method was called. It lands after the registry rename, which renames
both types. Nothing is implemented until that plan is approved.

**Deliberately not in that plan:** eviction *within* a live workspace's cache.
That is a different problem — it trades away cache hits and needs a policy and a
bound, where releasing a dead workspace trades away nothing because the memory is
provably unreachable. It stays as described under "Eviction Strategy" in
`docs/dev/plans/IMPLEMENTATION-PLAN.md`, and item 49 is its counterpart for the
mitigation scope memo. Which of the three shapes — a bound by construction, an
eviction policy, or reclaiming the provably unreachable — belongs in which
situation is item 52.

---

## 52. Evaluate the bounded-by-construction preference, then codify eviction strategy in an ADR

**The preference.** Register prefers **bounds by construction** over eviction
policies. A construction bound is a property of the data structure, provable by
reading it, and no access pattern can defeat it. An eviction policy is a
heuristic whose worst case depends on traffic, and the project has no real
traffic to tune one against — so a policy chosen now would be tuned against
guesses.

**Why this is an item and not just a habit.** The preference has been applied
case by case, and case-by-case application is what it exists to prevent. Three
shapes already coexist and no document says which belongs where:

| Shape | Where |
|---|---|
| Bound by construction | the mitigation scope memo's capacity-2 slot (item 49) |
| Eviction policy | `ContentCache`'s `EvictionStrategy`, with `LeafSimResult.approxSizeBytes` for its accounting |
| Reclaim the provably unreachable | dead-workspace cache release (item 51, `PLAN-WORKSPACE-CACHE-RELEASE.md`) |

**What to do, in order, the next time the eviction-strategy topic is opened for
any reason:**

1. **Ask first whether the preference has paid off.** Name where a construction
   bound held cleanly and where it forced a worse design. This question comes
   before any new policy choice; a preference that has not paid off should be
   revised rather than reapplied.
2. If it has paid off, **survey every eviction strategy and construction bound in
   the codebase together** — the three shapes above and anything added since.
3. **Decide which shape applies to which situation, and why.** The output is a
   rule someone can apply to a cache that does not exist yet, not a list of what
   the existing caches happen to do.
4. **Codify it in an ADR.** Until that ADR exists, no eviction policy is chosen
   case by case: a new cache takes a construction bound, or the choice is
   escalated as a decision.

**Entry points that must lead here:** item 49, item 51, and the "Eviction
Strategy" note in `docs/dev/plans/IMPLEMENTATION-PLAN.md`.

---

## 53. The trial count is not in the simulation cache key — unexamined

A cached `LeafSimResult` carries the trial count it was computed at, inside its
`TrialOutcomes`. Whether that count belongs in the content-hash key was never
examined, because today a cache instance cannot outlive the `SimulationConfig`
that fixed the count, and simulation results are not persisted.

The question becomes real if either of those changes: a persistent result
store, or a trial count settable per request rather than fixed per process.

`docs/scratch/CACHE-TRIAL-COUNT-KEYING.md` holds what was said. **It is hastily
constructed argumentation, it did not read the keying implementation, and it
records no preferred option on purpose.** Re-derive it against the code, the
ADRs and the design documents before using any of it. Deciding needs three
things that note does not have: how seeding is handled and why it is not in the
key, what `ContentHashIndex` actually puts in a key and why, and what the right
behaviour is when a stored result is read under a different trial count than
the runtime's.

Adjacent to item 52 and possibly belongs inside it.

---

## 54. `ErrorDetail.field` is used as a type discriminator, not as a field path — decide the name and the intention, then fix the deviations

`ErrorDetail` is the per-item record inside every HTTP error body. Its own
scaladoc defines `field` as "JSON path to the problematic field (e.g. `name`,
`root.children[0].minLoss`)", and ADR-010 §2 defines the same meaning for the
sibling domain type it is the wire form of:

```scala
case class ValidationError(
  field: String,              // JSON path: "root.children[0].minLoss"
  code: ValidationErrorCode,  // Machine-readable: INVALID_RANGE
  message: String             // Human-readable: "minLoss must be < maxLoss"
)
```

The scenario errors use `field` for something else: as a tag naming what kind of
row this is, so that `ErrorResponse.decode` can rebuild a typed error from the
body. `makeMergeConflictResponse` emits one row with `field = "conflict"`
carrying the conflict text and one with `field = "scenario"` carrying the
scenario name, and `decode` matches on those two literals. `"conflict"` is not a
path to anything in a request.

Two things are therefore true at once: `field` means a request path for
validation errors, and a row discriminator for the scenario errors. A reader
cannot tell which from the type.

**The deviation is two lines, both in `ErrorResponse.decode`.** The sweep is
done, and the result is smaller than it looks:

```scala
47:  val scenario        = details.collectFirst { case d if d.field == "scenario" => d.message }
82:  val conflictDetails = details.collectFirst { case d if d.field == "conflict" => d.message }
```

Nothing else reads `field` as a tag. The one other place `decode` touches it is
the documented use — each detail's `field` becomes the `field` of a
`ValidationError`, unchanged. Two coarser dispatches exist on
`details.headOption.map(_.field)` (choosing between `VersionConflict` and
`DataConflict`, and between repository and simulation failures) and have the
same character, so they belong in the same pass.

Of the two, `"scenario"` is arguably not a deviation at all: the scenario is
named by a path parameter of the merge request, so a row pointing at it does
point at an input field. `"conflict"` names nothing in any request.

**Why the deviation exists, and the straightforward fix.** The tags are there
for one purpose: so `decode` can rebuild a typed error with its payload, rather
than parsing the human-readable message. If `decode` stops reconstructing
payloads it has no reader for, the tags have no job. The only consumer of a
reconstructed `MergeConflict` is `app/state/GlobalError.scala`, which renders
`e.safeMessage` and never reads a field; and `decode` already falls back to
`DataConflict(message)`, which that file maps to the same banner. So the fix
that respects the original specification, with no new member and no new
concept, is:

- `field` goes back to meaning a JSON path to an offending input, which for a
  merge failure is `"scenario"` and nothing else.
- `code` carries the machine-readable reason, one distinct `ValidationErrorCode`
  per refusal kind, which is what that member is already for.
- `message` carries the human-readable text.
- `decode` reconstructs from `code` alone, and returns `DataConflict(message)`
  where it cannot do better.

The cost is that the round trip stops being non-lossy for `MergeConflict`, and
the assertion in
`modules/common/src/test/scala/com/risquanter/register/domain/errors/ErrorResponseSpec.scala`
that pins non-lossiness is replaced by one that pins the message surviving.

**Also assess the Google Cloud API error shape as the target.** The envelope
today is three nested types:

```json
{
  "error": {
    "code": 409,
    "message": "one sentence covering the whole failure",
    "errors": [
      { "domain": "scenarios", "field": "conflict",
        "code": "MERGE_CONFLICT", "message": "detail text for this one item",
        "requestId": "optional" }
    ]
  }
}
```

`ErrorResponse` wraps `JsonHttpError(code, message, errors)`, which wraps
`List[ErrorDetail(domain, field, code, message, requestId)]`. The enum `code`
serialises as its bare string and its decoder **fails on an unknown code**, so
adding a code is a breaking change for an older client.

Google Cloud's error body is understood to be
`{"error": {"code", "message", "status", "details": [...]}}`, where `status` is
a canonical string such as `ABORTED` or `NOT_FOUND`, and `details` is a
heterogeneous list discriminated by an `@type` member with distinct shapes for
distinct purposes (field violations, machine-readable reason-and-metadata,
precondition failures). **That description is from recollection and has not been
checked against Google's published specification; checking it is the first step
of this item.** The three shapes to weigh:

1. Keep the current single fixed record and give the discriminator its own name.
2. Adopt a canonical `status` string alongside the numeric code, and let each
   detail row stay one fixed shape.
3. Adopt a typed detail union, which is what would let a row carry structured
   data — a tree id and a list of names, say — instead of rendered prose.

Shape 3 is what the merge errors actually want: `decode` is lossy today
precisely because a structured payload has to be flattened into one `message`
string and cannot be parsed back without inventing a separator convention.

**Not codified anywhere.** No ADR defines `ErrorResponse`, `JsonHttpError` or
`ErrorDetail`. ADR-010 defines the `AppError` hierarchy, `ValidationError`, and
that the HTTP boundary maps typed errors to status codes without string
matching. ADR-035 defines that `ErrorResponse` is the only type reaching the
wire and that `encode` is an exhaustive typed match. The envelope's own members
are specified only by their scaladoc. Whatever this item decides belongs in an
ADR, because the shape is a published contract and three documents already
describe parts of it.

## 55. The Irmin service layers close their resource scope and then keep using the service

`Application.scala` builds each Irmin-backed service inside `ZIO.scoped(...)`,
extracts the service value, and lets the scope close — then uses that value for
the rest of the process. It works today only because `sttp`'s backend is built
with `closeClient = false`, a third-party detail this code neither asserts nor
tests. Investigation notes, the four affected call sites and three candidate
shapes: `docs/scratch/LAYER-SCOPE-IMMEDIATE-RELEASE.md`.

## 56. No ADR carries a verified implementation status — the "Status:" field is not evidence

Forty ADR documents are in force. Their `Status:` fields read Accepted, Accepted
(awaiting implementation), Accepted (implemented), Active, Amended and Proposed,
and none of those labels has been checked against the code. So the field cannot
be used to decide whether a constraint is already upheld, whether an ADR describes
built behaviour or intended behaviour, or whether a "Proposed" document binds.

The consequence that bites today: coverage rules cannot filter by status. The
`adr-constraints` distillation must therefore carry every present ADR including
the three marked Proposed, and its own status section says so.

The work is a per-ADR pass asking one question — is each of this document's
numbered decisions implemented, partly implemented, or not built — and recording
the answer in the document. It is the user's to perform.

The three documents marked Proposed are `ADR-007-proposal.md`,
`ADR-016-config-management.md` and `ADR-025-spa-routing-strategy.md`. They are also
the only three ADRs the distillation does not cite anywhere, which is not a
coincidence: the distillation was filtered by status, so the label decided coverage
even though the label is unverified.

## 57. The integration harness builds its server with no interceptors, so no integration test has ever checked a security header

`HttpTestHarness.startServer` interpreted its endpoints with a bare
`ZioHttpInterpreter()` and no `ZioHttpServerOptions` at all. Production builds
its options in `Application.startServer` and prepends
`SecurityHeadersInterceptor.interceptor` there. The harness never did, so the
integration tier has run every request through a server that omits the whole
interceptor stack.

**What this means concretely.** `SecurityHeadersInterceptor` adds
`X-Frame-Options`, `X-XSS-Protection` and `Content-Security-Policy` to every
response, and adds `Referrer-Policy`, `Cache-Control: no-store`,
`X-Content-Type-Options` and `Strict-Transport-Security` to `/w/…` and
`/workspaces` paths specifically to stop workspace-key leakage. Its own unit
spec, `SecurityHeadersInterceptorSpec`, tests the header sets and the path
predicate directly. Nothing tests that the headers actually reach a response
from a running server, because the only tier with a running server does not
install the interceptor.

So the gap is not that the interceptor is wrong. It is that the wiring between
the interceptor and the server is unverified, and a future change to
`Application.startServer`'s options could drop it without any test failing.

**What was already fixed, and why it is not the same thing.** The request-span
interceptor is now installed in the harness, because the span is what a wire
error's trace identifier is read from and an absent span made that identifier
the unlinked placeholder in every integration response. That change added
`Tracing` to `applicationLayer`'s output set. The security-headers interceptor
was deliberately left out of that change: adding it alters the response headers
every existing integration assertion observes, which is a wider blast radius
than the span fix and belongs in its own pass.

**The work.** Install `SecurityHeadersInterceptor.interceptor` in the harness's
`serverOptions` beside the span interceptor, matching production's prepend order
— the security-headers one is prepended first in `Application.startServer` so it
processes the response last. Then run the integration tier and resolve whatever
breaks: any test asserting an exact header list, and any test asserting a
`Cache-Control` value, will see new headers. Then add one integration test that a
`/w/{key}/…` response carries the workspace header set and a non-workspace
response does not, which is the assertion that currently exists nowhere.

**The defect catch-all is missing too.** The harness does not append
`DefectCatchAllInterceptor`, so a defect in the integration tier is answered by
zio-http's own fold, a 500 whose plain-text body is the exception's message.
That was observed on 2026-11-12: a run on a stale classpath answered 500 with
the body `com/risquanter/metalog/MetalogInfeasibleException`. Production
appends the interceptor, so a client there sees the opaque internal fault. No
integration test checks that a defect answers the declared `InternalFault`
shape. The work below installs it as well, appended as in
`Application.startServer`, and adds that test.

**Where the production order is stated.** `Application.startServer` carries a
comment explaining that each `prependInterceptor` goes to the front, so the span
interceptor ends up outermost and the security-headers interceptor stays the last
one to modify headers. The harness must reproduce that relationship, not just the
presence of both.

---

## 58. The anonymous sentinel is built with a partial call, so a refinement change would fail at class-load time

`UserContextExtractor.sentinelAuthenticated` is built as
`UserId.fromString(AnonymousSentinelUuid).toOption.get`. The `.get` is a partial
call on an `Option` in production code, and it runs during object
initialisation rather than inside an effect.

**Why it is safe today.** `AnonymousSentinelUuid` is declared as `UuidStr`, so
Iron has already refined the literal at compile time, and `UserId.fromString`
applies the same UUID refinement. The two agree, so the `Option` is always
`Some`. A comment at the site says exactly this.

**What makes it worth removing anyway.** The safety rests on two refinements
agreeing, and nothing enforces that they do. If `UserId`'s refinement is ever
narrowed — a version constraint on the UUID, a non-nil requirement, a rejection
of the all-zeros value specifically — the `.get` throws. It throws during
object initialisation, so the failure is a `NoClassDefFoundError` or an
`ExceptionInInitializerError` at the first touch of `UserContextExtractor`,
not a typed failure at a request boundary. The all-zeros UUID is a plausible
thing for a future refinement to reject, because it is a reserved sentinel.

**The work.** Give the sentinel a construction path that cannot throw. The
options are a smart constructor on `UserId` that takes the already-refined
`UuidStr` without re-refining, which removes the second refinement rather than
trusting it to agree; or keeping `fromString` and folding the failure into a
startup check, so a disagreement fails the application with a message naming
both refinements instead of a class-initialisation error. The first is the
smaller surface and the one to evaluate first.

**Scope note.** This is auth-boundary code (ADR-012 §7 T4 — the sentinel must
never hold a SpiceDB permission), so the change is a Decision Required rather
than a mechanical fix: whichever route is taken alters how the one value that
represents "no identity" is constructed.

---

## 59. Log lines reach only standard output, and nothing ships them anywhere

A kick-off entry, not a design. It records what is true today so the question
can be examined rather than re-derived.

**What exists.** `TelemetryLive` builds an `SdkTracerProvider` and an
`SdkMeterProvider`, so spans and metrics are exported over the OpenTelemetry
Protocol. There is no `SdkLoggerProvider`, no logback OpenTelemetry appender, and
`opentelemetry-sdk-logs` is not a dependency. Log lines travel zio-logging →
slf4j2 → logback → a `ConsoleAppender` on standard output. `logback.xml` declares
that one appender, synchronous, with no `AsyncAppender` in front of it.

**What this means in practice.** A log write happens inline on the fibre's
carrier thread rather than on the blocking pool, so log volume consumes carrier
threads rather than queue space. The collector configuration in
`otel-collector-config.yaml` declares `traces` and `metrics` pipelines and no
`logs` pipeline, so even in the development stack there is nothing a log line
could be sent to.

**Why it surfaces now.** The error-wire-boundary work made request-failure
logging exhaustive: every failure that becomes a response writes one line at the
projection boundary, and every rejected request writes one at the decode-failure
handler. That is a deliberate increase in volume, accepted when it was ruled. The
one unbounded line was a parser message carrying the whole remainder of a
submitted query, and that is bounded now. What is left is a question about the
sink rather than about any one line.

**The question to examine, stated without a preferred answer.** Whether log lines
should leave the process at all, and if so by what route. Options that exist
include leaving standard output as the only sink and letting the platform collect
it; putting a bounded `AsyncAppender` in front of the console appender so the
write leaves the carrier thread; adding the OpenTelemetry log SDK and an appender
so logs travel the same path as spans and metrics; or some combination. Each has
a different cost and a different dependency, and none is obviously right.

**The infrastructure half.** Whether a collector exists in a cluster, what a log
pipeline would send to, and what is retained are `register-infra`'s concerns, and
that repository carries the matching entry. The settled boundary note in
`register-infra/docs/TODO.md` states that this repository owns only its own
instrumentation and carries no requirement for cluster observability, so this
entry is about what the application emits and not about what a cluster collects.

---

## 60. The tree's structural rules are implemented twice, and nothing holds the two in step

**What exists.** Two implementations of the same rules, both in `modules/common`
and therefore both cross-compiled to each platform. The browser's is
`TreeBuilderLogic.preValidateTopology` and
`TreeBuilderLogic.fullValidateTopology` in
`modules/common/src/main/scala/com/risquanter/register/frontend/TreeBuilderLogic.scala`.
The server's is `RiskTreeRequests.validateTopologyCreate` and
`RiskTreeRequests.validateTopologyUpdate` in
`modules/common/src/main/scala/com/risquanter/register/http/requests/RiskTreeRequests.scala`.
Each decides whether a submitted node set has exactly one root, no cycle, and no
childless portfolio.

**What is not duplicated, for contrast.** Every field-level rule has one
definition that both sides call. A leaf's occurrence probability is refined by
`ValidationUtil.refineProbability`, which carries the single
`GreaterEqual[0.0] & LessEqual[1.0]` constraint in the codebase, so that rule
cannot drift between the two sides. The duplication is confined to the rules over
the assembled node set.

**Why it matters.** A structural rule tightened on one side and not the other
produces no failure. The browser accepts a tree the server then refuses, or
refuses one the server would have accepted, and nothing reports the
disagreement — not a compile, not a test. The browser's refusals are informative
rather than authoritative, so a divergence is not a security defect. It is a
defect in what the person using the application is told.

**The duplication is a choice rather than a constraint.** Both files compile for
both platforms, so the browser can call the server's validators. What stands
between them today is their input types: the server's take the
`SubmittedPortfolio` and `SubmittedLeaf` values built from the request types, and
`TreeBuilderState.toUpdateRequest` already assembles those at submit time before
running the browser's own check.

**What the task is.** Align the rules along the whole path: the form's
incremental check during editing, the submit-time check over the assembled tree,
and the server's resolution of the request. The incremental check is a genuine
subset of the other two, because a tree under construction has not reached one
root yet, so alignment does not mean one function serving all three points.

**Options, with no preferred answer recorded.** One shared implementation both
sides call at submit time, with the incremental check declared as a named subset
of it. Two implementations kept, with a property test that feeds one generated
node set to both and asserts the same error set. Two implementations kept, with a
test asserting only that the browser's refusals are a subset of the server's,
which is the weaker claim matching what the browser is for.

**Status.** Deliberately not routed to a plan. This entry records the facts so
the work can be scoped when it is taken up.

## 61. Author-stated support bounds for an expert fit, and what a metalog's outermost anchors actually mean

**The feature.** An author states a confidence interval and the ends the loss
cannot pass: "90% confident the loss is between 20 and 30, and 10 and 40 are the
impossible ends." The metalog fit supports it — `QPFitter` takes a lower and an
upper bound — and the fit is then over the support `[10, 40]` with the stated
anchors inside it.

**Where it would go, and why it is not an adapter parameter.** The bounds are
author input, so they belong on `DistributionShape`'s expert case as a support
range with its own construction gate, carrying two rules no field type holds: the
lower end below the upper, and every anchor loss strictly inside the pair.
`DistributionShape.resolve` then carries the range into
`ExpertDistributionParams`, and `MetalogDistribution.fromParams` reads it from
there. The adapter's signature does not change, because it already takes the
resolved parameters.

**What it replaces.** The zero floor currently applied inside `fromParams`, with
the reason that a loss cannot be negative. That stays correct as the default and
stops being the only possibility: an author stating an impossible lower end
states a floor above zero.

**The open question, and it is the reason this entry exists.** The outermost
anchors are not strict bounds. They are interpolation constraints — they force
the fitted curve through those points and say nothing about where the curve may
go beyond them. So "the smallest stated quantile" and "the lowest possible loss"
are two different concepts, and a fit given only anchors has a support the author
never stated. How a metalog behaves outside its outermost anchors, and what an
author is therefore asserting when they state anchors without bounds, needs
examining before this feature is designed.

**Probably the library's work rather than this repository's.** The question is
about what the fit means, not about how this application calls it. The
examination belongs with `metalog-distribution`, alongside the findings already
recorded in `FINDING-basis-function-indexing.md` at that repository's root.

**Status.** Deliberately not routed to a plan. This entry records the facts so
the work can be scoped when it is taken up.

## 62. A leaf-stage mitigation whose contribution is discarded is still reported as applied

**What happens.** Two parameter-stage mitigations cover one leaf. One of them
states a figure absolutely and is ordered last, so on the component it names it
replaces whatever the other produced. The earlier mitigation then contributed
nothing to the answer, and nothing in the output says so.

**Worked case.** A leaf sits at probability 0.40. One mitigation scales the
probability by 0.5 at `MitigationPrecedence.default`. A second states the
probability absolutely as 0.02 at `MitigationPrecedence.overrideFinal`.
`MitigationApplication.effectiveTree` folds them in precedence order, so the
scale runs first and the absolute statement discards it: the leaf resolves at
0.02, exactly as it would with the scale absent. Both mitigations appear in
`MitigationApplication.applicationRecords`, because that function records every
mitigation whose scope resolved to a node and holds no figures to compare.

**Why the result stage does not have this.** A result-stage layer carries both
sets of figures on the value it produces — `LossDistribution.source` is what the
layer was applied to and `trials` is what came out — so what that node's layer
removed is a subtraction on one value. The leaf stage keeps no equivalent:
`effectiveTree` folds the leaf's parameters and rebuilds the leaf from the final
pair, so every intermediate figure is discarded.

**Where it is visible today.** In the loss exceedance curve comparison. Turning
the earlier mitigation off and seeing no curve move is the signal that it
contributed nothing. That is a comparison the reader performs, not a statement
the system makes.

**Status.** Recorded to keep the knowledge, not routed to a plan and not a
follow-up. The curve comparison covers it well enough that no reporting field is
wanted; this entry exists so the reasoning does not have to be rebuilt if the
question returns.

## 63. One Irmin store per workspace, instead of one store with a path prefix per workspace

Today there is one Irmin repository for every workspace. `irmin graphql` serves
one store, named by `--root`, and the container's entrypoint in
`containers/prod/Dockerfile.irmin-prod` is
`["/usr/local/bin/irmin", "graphql"]` with
`["--port", "8080", "--address", "0.0.0.0", "--root", "/data"]`. No GraphQL
query carries a repository argument, which is why `IrminClient.mainBranch` takes
no workspace parameter: `main` is shared by every workspace, and what separates
them is the path prefix `workspaces/{wsId}` from `WorkspaceStoragePaths`.

**What follows from that.** A commit is a snapshot of the whole store, so it
spans every workspace at once. A branch pointed at a commit therefore holds
every workspace's data as it stood at that commit, and a whole-tree merge of
that branch carries whatever it holds. `ScenarioServiceLive.reachableFromOwnHistory`
is the check that closes the one path which reached that: a scenario may be
forked only at a commit already in the workspace's own history.

**What a store per workspace would change.** The tenant boundary would be the
store boundary, so a commit would span one workspace and the path prefix and the
workspace identifier inside `BranchRef` would both become redundant. The check
named above would have nothing to defend against.

**What it would cost.** Irmin's unit of isolation is the process, so a store per
workspace is a process per workspace — in one container with a supervisor and a
port each, or in a container each. Workspaces are minted on demand by the
bootstrap endpoint and expire after 72 hours or an hour idle, so the set is
dynamic: a process, a port and a volume would be created and reaped on that
schedule, and the server would need to resolve a workspace to an address where
it now reads one operator-set `IRMIN_URL`.

**Status.** Open for investigation, with no preference recorded on whether to do
it and none on which hosting shape to use. `ADR-004a-proposal.md` assumes one
repository without stating why, so there is no ruling to overturn — the single
store is an unexamined default rather than a decision. The deployment half
belongs to `register-infra`.

## 64. The tree list says "Waiting to load…" when no workspace exists

**What the user sees.** On a first visit there is no workspace, and the Saved
Trees box reads "Waiting to load…". Nothing is going to load, so the text
misleads.

**What the code does.** `TreeListView` renders "Waiting to load…" for
`LoadState.Idle`. `TreeListState.refresh` does nothing when `keySignal.now()` is
`None`, so with no workspace the list never leaves `Idle`. With a workspace, the
key subscription in `TreeListState` refreshes main at once. `Idle` is then only
the moment before the request starts, and the list moves on to "Loading trees…"
and then to the list or to "No saved trees yet.".

**The discriminator.** A workspace is created by the first tree submit:
`TreeBuilderView` calls `wsState.bootstrap` when `wsState.currentKey` is `None`.
So no key means no workspace and no trees. `Idle` with no key can take its own
text, for example "No trees yet. Create a tree to start a workspace.", and
`Idle` with a key keeps today's behaviour. `TreeViewState` already holds a
`keySignal`. Whether the view can read it without a new parameter on
`TreeListView.apply` is checked when the change is planned.

**Status.** Researched, no code changed.

## 65. Query text and query variables carry no maximum length — research what a bound would imply

**What exists.** `QueryRequest.query` is a raw `String`. The only limit on it is
the request body cap, `maxRequestBytes` in `application.conf`, 8 MiB by default
and sized for the largest tree payload rather than for a query. The engine sets
no length on a variable either: `VagueQueryParser.isIdentifier` requires a
non-empty name that starts with a letter and holds only letters, digits and `_`.
`QueryVariable`, which carries the answer variables a refused query names,
encodes that character rule and no maximum. A variable cannot be longer than
the query it was read from, so a bound on the query text bounds the variables
too.

**What to research before choosing a number.**

- How long real screening queries are, from the ADR-028 appendix's examples and
  from what the query pane lets a user type.
- Where the text is echoed back. A refusal carries the variable names, and the
  engine's own messages in `QueryProblem`'s other cases quote parts of the
  query, so the bound decides the largest refusal body and the largest
  sentence the pane renders.
- What the log already does: `Failure` cuts a logged message to 300 characters
  (`LoggedMessageLimit`), and the wire carries the whole text.
- What parsing and binding cost as the text grows, so the bound is set where
  the cost is still small.
- Where the bound belongs: an Iron `MaxLength` on a refined query-text type, so
  the codec refuses an over-long query with 422 before the handler runs,
  checked first for whether `QueryVariable` then needs a bound of its own.

**Status.** Resolved by PLAN-RISKTRANSFORM §11. The query text is `QueryText`,
at most 2 048 characters, the targeting source's bound, refined by the decoder
so an over-long query is refused with 400 before the handler runs. A variable
is bounded by the text it is read from and needs no bound of its own. The
largest refusal is bounded by the text and by the cut of a trailing-tokens
refusal to its first eight tokens and a count.

## 66. The server does not exit on the stop signal, so every `docker compose down` waits ten seconds and then kills it — investigate

**What was observed.** During the timing runs of 2026-11-13 and 2026-11-14
(`tests/perf/measure-simulation.sh`), Docker's recorded events for the
`register-server` container showed the same sequence at every
`docker compose down`: a `kill` event, a second `kill` event ten seconds later,
and a `die` event with exit code 137. Ten seconds is Docker's default grace
period between the stop signal, SIGTERM, and the forced kill, SIGKILL. Exit
code 137 is 128 plus 9, the number of SIGKILL. So the server process was still
running when the grace period ended.

**What is not known.** Whether the process never receives SIGTERM, receives it
and ignores it, or starts shutting down and does not finish within ten seconds.
The server runs as a GraalVM native image as the container's first process, on
a distroless image with no init process in front of it. Nothing in this entry
has been checked against `Application.scala` or
`containers/prod/Dockerfile.register-prod`.

**Practical effect today.** None observed beyond the ten seconds each `down`
takes. With the in-memory repository there is nothing to flush. Whether a write
to Irmin or to the workspace records can be cut off mid-request has not been
looked at.

**What to check.**

- Whether the image's entrypoint runs the binary directly, so that it is
  process 1 and receives the signal.
- Whether the native image installs a SIGTERM handler, and whether ZIO's
  shutdown hooks run under it.
- Whether a shutdown that does start is waiting on something: open server-sent
  event streams, the telemetry exporter's final flush, or the HTTP server's own
  drain period.

**Status.** Open. Recorded for investigation; no practical implication known.

## ✅ 67. vql-engine 0.19.0 admits node-returning functions — what register changes on the pin bump — RESOLVED 2026-11-15

**What the release changes.** vql-engine 0.19.0 lets a catalog function return a
domain sort, and `Fragment.Targeting` takes the functions it admits. It
implements the engine side of `PLAN-RISKTRANSFORM.md` §7.6.12 decision 15, which
holds the design. The engine plan is `docs/PLAN-node-returning-functions.md` in
the repository `vague-quantifier-logic`. Five surface changes reach register:

- `Fragment.Targeting` is `Targeting(admittedFunctions: Set[SymbolName])`.
  `Targeting(Set.empty)` is the rule the nullary case stated.
- `TypeCatalog.domainReturningFunctions` returns the functions whose declared
  return sort is a `DomainType`.
- `FragmentViolation.FunctionApplicationNotAllowed.function` is a `SymbolText`.
- `TypeCatalogError.FunctionReturnIsDomainType` is removed, and `UnknownType`
  and `NameCollision` hold a `TypeId`, a `DeclarationSite` and a `SymbolName`.
  register references no `TypeCatalogError` case.
- The engine does not check that a domain-returning function's result is an
  element of the registered domain.

**What register changes.**

- `build.sbt` line 45: `vqlEngineVersion` to `"0.19.0"`.
- `TargetingPredicate.scala` line 92 calls
  `FragmentCheck.check(formula, Fragment.Targeting)`. It passes
  `Fragment.Targeting(<set>)`, where the set is `domainReturningFunctions` of a
  catalog holding register's function signatures. Those signatures live in
  `RiskTreeKnowledgeBase` in `server` and do not read the tree, so they can be
  declared where `common` reaches them.
- `RiskTreeKnowledgeBase` declares `node_id: (NodeIdLiteral) -> Node` and
  `node_named: (NodeNameLiteral) -> Node`, each returning the `NodeId` its
  validator produced. The dispatcher's `functionSymbols` names them.
- `TargetingPredicate.scala` line 97 matches
  `FunctionApplicationNotAllowed(_)` and compiles unchanged.
- ADR-029 §3, row `TargetingPredicate.create`, says "no function terms". That
  wording gives way, as decision 15 ruled on 2026-11-13.

**Status.** Resolved by `PLAN-RISKTRANSFORM.md` §7.6.15, slice 7.

## 68. vql-engine 0.20.0 refuses deeply nested input before parsing — what register changes on the pin bump

**What changed in the engine.** `FOLParser.parse` and `VagueQueryParser.parse`
run a check on the token list before parsing. They refuse a list whose
parentheses nest deeper than 64, or that holds more than 256 operator tokens
and quantified variables. The engine's lexer is stack-safe. Within the limits,
every input parses as before. A realistic targeting predicate of 85 hand-picked
nodes counts 84 operators and nests two parentheses deep. The engine record is
vql-engine's `docs/ADR-024.md`.

- `parser.ParseError` gains `Nesting(failure: NestingFailure, position: SourcePosition)`.
  The position is always `Unknown`.
- `vql.error.ParseRefusal` gains `Nesting(failure: NestingFailure)`.
- `parser.NestingFailure` is `ParenthesesTooDeep(limit: Int)` or
  `TooManyOperators(limit: Int)`. Neither holds caller text.

**What register changes.**

- `build.sbt` line 40: `vqlEngineVersion` to `"0.20.0"`.
- `modules/common/.../http/errors/QueryProblem.scala`. Two matches are
  exhaustive and stop compiling until each gains an arm:
  - the `ParseRefusal` match, beside line 278, gains `ParseRefusal.Nesting(failure)`;
  - the `FormulaParseError` match, beside line 313, gains
    `FormulaParseError.Nesting(failure, position)`.

  Each maps to a `ParseProblem` case register adds for the two
  `NestingFailure` cases and their limits.
- `PLAN-RISKTRANSFORM.md` §7.6.12 decision 20 waits on this release. Slice 2
  may land once the pin is 0.20.0.

**Status.** Waits on the 0.20.0 release.

## 69. vql-engine 0.21.0 orders each domain and treats a dispatcher refusal as unknown — what register changes on the pin bump

**What changed in the engine.** The engine record is vql-engine's
`docs/ADR-025.md`.

- `RuntimeModel.domains` is `Map[TypeId, OrderedDomain]`. A domain is built
  with `OrderedDomain.of(carriers)(using Ordering[A])`, which sorts the
  carriers once. Evaluation and sampling walk that order, so a result no
  longer depends on a `Set`'s iteration order. An ordering that ranks two
  distinct carriers equal throws `IllegalArgumentException`.
- A dispatcher refusal is an unknown truth value under Kleene's strong
  three-valued logic. A formula fails only when the refusal could change its
  result, and `p ∧ q` and `q ∧ p` give the same outcome.
- Every sampling entry takes `IndexedSeq`. Register calls none of them.

**What register changes.**

- `build.sbt` line 40: `vqlEngineVersion` to `"0.21.0"`.
- `modules/server/.../foladapter/RiskTreeKnowledgeBase.scala`, `nodeDomain` and
  `mitigationDomain` (around line 291): each becomes an `OrderedDomain`, for
  example `OrderedDomain.of(tree.index.nodes.keys)(using Ordering.by(_.value))`
  and `OrderedDomain.of(tree.mitigations.map(_.id))(using Ordering.by(_.value))`.
  `NodeId.value` and `MitigationId.value` are the ULID strings.
- Behaviour: a query whose scope or range meets a refusal that cannot change
  its result now returns that result. The dispatcher's refusals, such as
  `lookupResult`'s "no simulation result for node", reach the user only when
  they decide the answer.
- Records: `docs/dev/decision-records/ADR-028-appendix-technical-design.md`
  line 19 states the domain as `RuntimeModel.domains(sort): Set[Value]`, and
  `ADR-028-vague-quantifier-query-pane.md` line 54 says the class builds "one
  domain of `Value`s per" sort. Both become wrong under 0.21.0.

**Status.** Waits on the 0.21.0 release.

## 70. register-infra removes Istio — ADR-012 names a mesh that will no longer exist

**What changes in register-infra.** `register-infra`'s
`docs/plans/PLAN-EGC-ENVOY-GATEWAY-CLUSTER.md` replaces Istio ambient mode with
Envoy Gateway at the edge and Cilium between pods. Its record is
`register-infra`'s `docs/adr/ADR-INFRA-018.md`.

- The Envoy Gateway proxy terminates TLS, removes client-sent `x-user-id`,
  `x-user-email` and `x-user-roles`, validates the JWT, writes the three headers
  from its claims, and calls OPA. Only requests over the ingress pass it.
- No waypoint, no ztunnel and no `RequestAuthentication`, `AuthorizationPolicy`
  or `EnvoyFilter` remain. The ingress manifest moves from
  `infra/k8s/istio/ingress-gateway.yaml` to `infra/k8s/gateway/`.
- Between pods, Cilium admits each flow on its container port. Cilium WireGuard
  encrypts between nodes. Two pods on one node exchange plaintext until
  `register-infra`'s PLAN-TLS adds TLS per connection.
- The identity contract is unchanged: the same three headers, removed before
  injection, with `x-user-roles` a JSON array (to be confirmed on the first run).

**What in register names the mesh.** `docs/dev/decision-records/ADR-012.md`:

- §1 chooses Istio ambient mode (ztunnel, waypoint).
- §3 places OPA at "the mesh layer (Istio `ext_authz`)".
- §4 makes retries, circuit breaking, timeouts and rate limiting "the mesh's
  concern" and names `infra/k8s/istio/ingress-gateway.yaml`. After the change,
  no proxy sits between register and Irmin or PostgreSQL. The edge proxy sits
  in front of the frontend and the register server, and `register-infra`'s
  PLAN-TLS puts one in front of SpiceDB.
- §5 and §6 name `outputClaimToHeaders`, the waypoint and `EnvoyFilter`.
- §7's invariants T1–T3 name the Istio waypoint. T1 links `./THREAT-CATALOG.md`,
  which does not exist in `docs/dev/decision-records/`.

**EGC-D-4.** `register-infra` retired ADR-INFRA-015's SpiceDB write gate, which
was keyed on mesh identity. Each caller keeps its own key, and Cilium admits
SpiceDB only from the register pod and the runner. Accepted residual: a
compromised register server may write any relation type. Nothing in register
needs rewording for this: the L2.0 exit criteria in
`docs/dev/plans/AUTHORIZATION-PLAN.md` do not claim scoping by credential.

**The edge routes API calls straight to the register server (EGC-D-9).** In the
cluster, the edge proxy sends `/w/…` without `text/html` in `Accept`,
`/workspaces`, `/distribution`, `/health` and `/docs` to register on 8090, and
everything else to the frontend. Cilium admits register's 8090 from the edge
proxy pods only, so the frontend cannot reach register in the cluster. The
frontend image runs unchanged. Its proxy rules serve Docker Compose, which has
no edge proxy. The list of API paths therefore exists twice: in
`containers/prod/Dockerfile.frontend-prod` and in `register-infra`'s routes. A
path added to nginx alone fails in the cluster with an error from nginx, and
`register-infra`'s `tests/bats/edge-routing.bats` reports the difference. A new
API path is told to `register-infra`.

**The SpiceDB calls register makes are listed in register-infra.** A proxy in
each SpiceDB pod (`register-infra`'s PLAN-TLS §4.6) admits register to
`POST /v1/permissions/check` and `POST /v1/relationships/write` only, the two
calls at `AuthorizationServiceSpiceDB.scala:121` and
`BootstrapProvisionerSpiceDB.scala:56`. A new SpiceDB call is refused with 403
until it is added there, and register reads that as a denied permission.

**The cluster stores workspace records in PostgreSQL (EGC-D-8).** The cluster
sets `REGISTER_WORKSPACE_STORE_BACKEND=postgres` with the `REGISTER_DB_*` and
`REGISTER_FLYWAY_URL` variables, as `.env.irmin.example` does for Compose. The
database is `register` and its owner is `register_app`, so Flyway's migrations
run as the owner at start.

**Status.** Open. The amendment of ADR-012 is register's to rule.

## 71. A relative transform that lowers a leaf's upper bound across many leaves — undecided

Reference: `docs/dev/plans/PLAN-RISKTRANSFORM.md`, "Task (last step) — route the
'how to say a loss is dampened' material into user documentation", under "Open
question — should the ceiling reduction be its own transform?".

**What it would add.** A third `RelativeSeverity` case that lowers a lognormal
leaf's `maxLoss` by a factor and keeps its `minLoss`. That narrows the leaf's
spread. One mitigation could then narrow every leaf it targets, each from its own
bounds.

**What exists instead.** A `LeafAbsolute` statement replacing `Severity` narrows
one leaf, the one it names. `docs/user/API-TUTORIAL.md`, "Narrowing a leaf's
range", documents that route. Narrowing fifty leaves takes fifty statements.

**Why it is not built.** The case it serves has a workaround, and the application
has no screen for writing a relative mitigation, so it is reached only through the
API. Against building it: one more transform case to design, validate, serialise,
test and document, and a factor hides from the author what it did to the losses
below the lower bound, which a stated range shows.

**If it is built.** The plan's section names the parameterisation it recommends, a
ceiling factor, `maxLoss' = maxLoss × f` with `minLoss` unchanged, and states that
this is a recommendation rather than a ruling. The new case changes the request's
wire shape, so it needs its own plan.

**Status.** Open, and undecided. Reconsider it when a screen for relative
mitigations is designed.

## 72. vql-engine 0.24.0 keeps a number and a quoted literal apart, and prints formulas that parse back — what register changes on the pin bump

**What changed in the engine.** A number is written bare and text is written
between quotes. `42` is the number 42, and `"42"` is the text "42". The parse
tree keeps the difference, each literal sort declares which kind it takes, and
the binder refuses a literal of the other kind. `FOLPrinter.print` writes a
formula that `FOLParser.parse` reads back as the same formula. The engine
record is vql-engine's `docs/ADR-026.md`, and the plan is its
`docs/PLAN-printer-round-trip.md`.

- `logic.Term` gains `Numeral(text)`. `Term.Const` holds quoted text only. A
  bare `nil` is `Fn("nil", [])`.
- `TypeCatalog.literalValidators` is `Map[TypeId, LiteralValidator]`, where
  `LiteralValidator(kind: LiteralKind, parse: String => Option[Any])`.
  `LiteralParser.asValidator` returns one, with kind `Numeral` for `Long` and
  `Double`.
- `vql.error.TypeCheckError` gains
  `LiteralKindMismatch(sort: TypeId, expected: LiteralKind, sourceText: LiteralText)`.
- `FOLParser.parse` reads a bare decimal such as `0.05`.
- A named constant's name is a `lexer.LiteralText`. `TypeCatalog.constants` is
  `Map[LiteralText, TypeId]`, and `BoundTerm.ConstRef.name` and
  `DeclarationSite.Constant.name` are `LiteralText`. The dispatcher still
  receives the name as a `String`.
- `ParseRefusal.TrailingTokens` is `(first, rest, omitted: Int)` and
  `parser.ParseError.Trailing` is `(first, rest, omitted, position)`. The
  engine keeps the first leftover token, at most `ParseError.TrailingKept`
  more, which is 7, and the count of the rest.
- `LiteralParser[Double]` refuses a numeral beyond the range of `Double`,
  which read as an infinity.

**What register changes.**

- `build.sbt` line 40: `vqlEngineVersion` to `"0.24.0"`.
- `modules/server/.../foladapter/RiskTreeKnowledgeBase.scala` line 382: each of
  the six entries becomes a `LiteralValidator`. `LossSort` and
  `ProbabilitySort` take `LiteralKind.Numeral`. `NodeNameLiteralSort`,
  `NodeIdLiteralSort`, `MitigationNameLiteralSort` and
  `MitigationIdLiteralSort` take `LiteralKind.Text`.
- `modules/common/.../http/errors/BindProblem.scala`: the `TypeCheckError` match
  beside line 120 is exhaustive and stops compiling until it gains
  `LiteralKindMismatch`. `namesAbsentNode`, line 161, decides
  `UNKNOWN_REFERENCE`. `node_named(42)` gave `UnparseableConstant` with a
  node-name sort, and now gives `LiteralKindMismatch`, so its refusal code is
  register's to decide.
- `modules/common/.../common/FolSymbols.scala` line 237 builds `constants` as
  `Map[String, TypeId]`, and line 287 reads its key set as strings. Both take
  `LiteralText` keys.
- `modules/server/.../services/QueryServiceLive.scala` lines 183–184 match
  `BoundTerm.ConstRef(ValuationBasis.Inherent.symbol, _)` and its residual
  twin. The patterns stop compiling until they compare the `LiteralText` name.
- `RiskTreeKnowledgeBaseSpec` lines 645, 683 and 880 compare the constants'
  keys with strings.
- `RiskTreeKnowledgeBaseSpec` lines 642–650 and 859–865 read a
  `literalValidators` entry and call it as a function. Each entry is a
  `LiteralValidator`, so each call becomes `.parse(…)`.
- `TypeCheckError.UnparseableConstant` is `(sort, sourceText)`. Its `name`
  field always held the same text as `sourceText` and is removed.
  `BindProblem.scala`'s arm `UnparseableConstant(_, sortId, sourceText)` drops
  its first argument. The patterns at `BinderIntegrationSpec.scala:130` and
  `RiskTreeKnowledgeBaseSpec.scala:785,797` read the text as their first
  argument, and read it as the second.
- `modules/common/.../http/errors/QueryProblem.scala` line 299: the arm
  `ParseRefusal.TrailingTokens(first, rest)` reads three fields. The engine
  now cuts at the same 7 that `TrailingTokensKept`, line 268, names, so
  `trailing`, lines 469–475, maps the three fields across and its own cut has
  nothing left to cut. `ParseProblemSpec.scala` lines 49–99 and
  `TargetingPredicateSpec.scala` lines 97 and 103 change with it.
- Saved queries and targeting predicates that write a number between quotes,
  such as `"5000000"` at a loss position, no longer bind. Check the stored
  data before the bump.
- ADR-028 §2's sample writes `literalValidators = Map(nodeSort -> ((s: String) => …))`,
  which no longer compiles. The appendix's "Literal Resolution" and its §5
  refusal table gain the kind rule. ADR-029 §3, row "FOL
  `VagueQueryParser.parse`", gains the kind check on resolution.
- `PLAN-MITIGATION-DESIGN-VIEW.md` §12 waits on this release.

**What else changed in the engine, from the reviews of the release.** The
plan section is §11 of vql-engine's `docs/PLAN-printer-round-trip.md`.

- `vql.sampling.EvaluationMode` is `Exact` or `Sampled(params)`, and
  `SamplingParams.exact` is removed.
- `VagueSemantics.evaluateTyped` and `TypedSemantics.evaluate` take
  `answerTuple`, `mode` and `hdrConfig`, and none has a default.
- `EvaluationOutput.rangeElements` and `satisfyingElements`, and the result of
  `VagueSemantics.satisfyingSet`, are each a `Vector[Value]` in the domain's
  order. Each holds every element once.
- `VagueQueryResult.quantifier` is a `vql.quantifier.Quantifier`, and
  `vql.quantifier.VagueQuantifier` is removed.
- A word or a quoted literal holds at most 64 characters. A longer one is
  refused with the new `LexFailure.TokenTooLong(limit)`.
- A sampled result's `sampleSize` is smaller than its `domainSize`.

**What register changes for these.**

- `QueryServiceLive.scala` passes `mode = EvaluationMode.Exact` where it passes
  `samplingParams = SamplingParams.exact`.
- The four calls `VagueSemantics.evaluateTyped(parsed, folModel)` in
  `QueryServiceLiveSpec.scala`, `BinderIntegrationSpec.scala` and
  `RiskTreeKnowledgeBaseSpec.scala` pass `Map.empty`, `EvaluationMode.Exact`
  and `HDRConfig.default`.
- `QueryProblem.scala`'s match over `LexFailure` gains `TokenTooLong`, and
  `LexProblem` gains the case it maps to, holding the limit as
  `NestingProblem`'s cases do.
- ADR-035 §5 lists the new lexer refusal.
- `QueryResponseBuilder.scala` reports `sampleSize` from the result and not
  from the range's size.
- ADR-028 §1–§2 names the `evaluateTyped` parameter.
- `MitigationScopeResolver.scala` receives a `Vector[Value]` from
  `satisfyingSet`, and adds `.toSet` where it needs a set of node identifiers.
- `QueryResponseBuilderSpec.scala` builds `rangeElements` and
  `satisfyingElements` as a `Vector`, and builds the result's quantifier with
  `Quantifier.mkAtLeast` where it writes `AtLeast(0.5)`.
- The four specs that compare `satisfyingElements.flatMap(…)` with a `Set`
  add `.toSet`.
- `PLAN-TARGETING-SET-EVALUATION.md` quotes `satisfyingSet` with a `Set`
  result, and ADR-028's appendix states the result types.

**What the engine bounds beside these.** The plan section is §12 of
vql-engine's `docs/PLAN-printer-round-trip.md`.

- A text holds at most 42 commas. A longer one is refused before parsing with
  the new `NestingFailure.TooManyCommas(limit)`. In a query the comma between
  range and scope and the commas between answer variables count.
- A query holds at most 4 answer variables. More are refused with the new
  `QueryError.ValidationProblem.TooManyAnswerVariables(limit)`.
- `ValidationProblem.QuantifiedVariableNotInRange` is
  `(variable, rangeVariables: List[VariableText], omitted: Int)` and
  `RangeVariablesNotAnswered` is
  `(rangeVariables: List[VariableText], omitted: Int, answerVariables)`. Each
  lists at most 8 names in name order.

**What register changes for these.**

- `QueryProblem.scala`'s `nesting`, lines 465–467, gains `TooManyCommas`, and
  `NestingProblem` gains the case it maps to.
- `QueryProblem.scala`'s match over `ValidationProblem`, lines 309–318, gains
  `TooManyAnswerVariables`, and its two range arms read a `List` and an
  `omitted` count where they read a `Set`. The cases at lines 262–263 change
  with them.
- `ParseProblemSpec.scala` and `QueryProblemFromQueryErrorSpec.scala` build
  the reshaped cases.
- ADR-035 §5 lists the two new refusals and the reshaped fields.
- The bound of 2 048 characters on a targeting source and a query text stays.

**Status.** Waits on the 0.24.0 release.

## 73. vql-engine 0.24.0 also types a variable's name — what register changes on the pin bump

**What changed in the engine.** A variable's name is a `lexer.VariableText`
everywhere above the parsed tree, where it was a `String`. A caller builds one
with `VariableText.of("x")`, which throws `IllegalArgumentException` for a name
no query text can produce. The parsed tree, `Term.Var`, `Formula.Forall` and
`Formula.Exists`, keeps `String`. The plan is vql-engine's
`docs/PLAN-typed-variable-names.md`.

- `ParsedQuery.variable` is a `VariableText`, and `ParsedQuery.answerVars` a
  `List[VariableText]`. `rangeVars` and `scopeVars` return `Set[VariableText]`.
- `BoundVar.name` is a `VariableText`.
- `QueryBinder.bindSatisfyingFormula` and `VagueSemantics.satisfyingSet` take
  `variable: VariableText`.
- `VagueSemantics.evaluateTyped` and `TypedSemantics.evaluate` take
  `answerTuple: Map[VariableText, Value]`.
- `QueryError.UnboundVariableError.boundVariables` is a `Set[VariableText]`.
- `ParsedQuery.toString` and `BoundVar.toString` print a name as `Word(x)`.

**What register changes.**

- `build.sbt` line 40: `vqlEngineVersion` to `"0.24.0"`. This is the same bump
  as §72, and the two entries are done together.
- `modules/common/.../http/requests/QueryRequest.scala` line 48:
  `parsed.answerVars` holds `VariableText` values, and `answerVariable` takes a
  `String`.
- `modules/server/.../services/cache/MitigationScopeResolver.scala` line 117
  passes a `String` from `FOLUtil.fvFOL` to `bindSatisfyingFormula`, which
  takes a `VariableText`. Line 130 wraps `boundVar.name` in `VariableText.of`,
  which no longer compiles.
- `modules/server/.../services/QueryServiceLive.scala` line 121 writes
  `parsed.toString` into the trace attribute `query.text`. The variable prints
  as `Word(x)`.
- `QueryProblemFromQueryErrorSpec` lines 156 and 189 build
  `UnboundVariableError` with a `Set[String]`. `"<caller text>"` on line 156 is
  not a name `VariableText.of` admits.
- ADR-035 §5 says of a defect's reason: "It never names
  `UnboundVariableError`'s bound variables, which hold caller text of any
  kind." They now hold `VariableText` values. The comment beside
  `QueryProblem.scala` line 561 repeats the sentence.

**Status.** Waits on the 0.24.0 release, together with §72.

## 74. A loss estimate read from a CycloneDX threat model needs defaults the system can set

**The convention.** A CycloneDX 2.0 risk states a financial loss as an
`estimateRange` with three optional numbers: `minimum`, `mostLikely` and
`maximum`. The schema gives them no percentile. `PLAN-TM-CYCLONEDX.md` rules
how register reads them (`TM-D-37`):

- `minimum` and `maximum` alone are a lognormal statement. They are the two
  loss bounds, read as the 5th and the 95th percentile like every lognormal
  statement.
- `minimum`, `mostLikely` and `maximum` together are a metalog statement with
  three anchors, at the 10th, 50th and 90th percentile. The number of terms is
  the number of anchors, three.

**What is to be done.** The percentiles the three numbers are read at, and the
term count, are fixed in the convention's text today. Make sure the system can
set them as defaults, so that a reader of a threat model gets sensible values
without stating them and an operator can change them.

**What to examine first.** `minimum` and `maximum` are read at different
percentiles in the two cases, 5 and 95 against 10 and 90. `mostLikely` is the
schema's word for the most probable value, and the convention reads it as the
median. Both are accepted for now as a documented convention.

**Status.** Not routed to a plan. It belongs with the tool that creates a risk
tree from a threat model, which `PLAN-TM-CYCLONEDX.md` leaves out of scope.

## 75. Tree data that outlives its workspace — is it a retention problem, and what would close it

**The claim to test.** A review of the storage design stated: "data meant to be
deleted on expiry can survive, which is a retention concern more than a
correctness one." That was a judgement. Neither half has been checked.

**Why it can happen.** Workspace records are in Postgres and trees are in Irmin.
No transaction spans the two. Two sequences were named in the review:

- Creating a workspace writes the workspace record, then the tree, then the
  tree's registration (`WorkspaceLifecycleController`). A crash after the second
  step leaves a tree no record names.
- Deleting a workspace removes its trees first and its record second. The tree
  removal is best-effort. `RiskTreeService.scala` documents it as "Best-effort
  cascade deletion — deletes each tree, swallowing individual failures", and
  `ScenarioService.scala` documents the scenario cascade the same way. A
  failure is logged and the record is removed anyway.

Item 23 records the same mechanism for scenario branches and proposes a
property test to find out whether leftovers accumulate in practice. This item
adds the question item 23 does not ask: what the leftover means.

**What to investigate.**

1. **Is "more than a correctness one" true?** Confirm that no read path can
   reach a tree without a workspace record, so a leftover tree changes no
   figure and is served to nobody. The glossary's Part 9 says every request
   resolves a key to a workspace first.
2. **Is "a retention concern" true?** A workspace expires after 72 hours or an
   hour of no use, both this project's defaults (glossary 8.2). Establish what
   that expiry promises a user about their data, where the promise is written,
   and whether a leftover tree breaks it.
3. **Does deletion remove the data at all?** Irmin keeps history. Establish
   whether removing a tree's paths leaves its past versions readable in earlier
   commits, for the successful case as well as the failed one. If it does, the
   retention question is wider than the two sequences above.
4. **How large is the exposure?** Item 23's step 1 answers how often a leftover
   occurs.

**Possible solutions, none assessed.**

- Reorder the writes so that a crash leaves a record with no tree, which the
  reaper already finds, in place of a tree with no record.
- Remove the workspace record only after the tree removal succeeded, and retry
  on the next reaper cycle otherwise.
- A reconciliation pass that lists stored trees and removes those no record
  names, which is item 23's step 2.
- One store per workspace (item 63), so that deleting a workspace drops its
  store.
- Trees and workspace records in one database, sharing a transaction, as
  `docs/scratch/STORE-IN-SCALA.md` §5.3 considers.

**Status.** Investigation only. Related: items 23 and 63.
