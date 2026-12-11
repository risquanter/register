# Plan: a supply-chain threat model, a defence strategy, and the plans that follow from them

**Status:** Written 2026-12-09 at version 0.28.15, awaiting approval. Business
features come first, so this plan starts when the user schedules it.
**Plan code:** SCS, the initials of the filename slug `supply-chain-strategy`.
Decisions are `SCS-D-<n>`.
**Inventory:** `docs/dev/plans/PLAN-SUPPLY-CHAIN-STRATEGY-INVENTORY.md`, which
does not exist yet. The user creates it with `.claude/bin/approve-inventory`.
**Origin:** the user's ruling of 2026-12-09. Work on hash-pinning sbt
dependencies, in §11 of `docs/archive/plans/DONE-PLAN-VQL-ENGINE-0-24-ADOPTION.md` (plan
code VEA), showed that the pin was a low-cost measure standing in for a goal
nobody had written down. The user stated that goal, and kept the project's
protection as it is until a strategy exists (VEA-D-7).

---

## 0. Goal

Risquanter Register gets a reliable defence against supply-chain attacks. A
supply-chain attack reaches the system through something it is built from or
built with, instead of through the running service. The routes in scope:

1. **A taken-over account.** An attacker controls a maintainer's account, or
   one of ours, and publishes a poisoned version under a trusted name.
2. **Dependency confusion.** An attacker publishes a package under a name the
   build resolves, in a place it reads from, so the build takes the attacker's
   package.
3. **A name that looks right.** A misspelled name, or a name an AI assistant
   invented, is added to the build, and an attacker has registered it.
4. **Code that runs while building.** npm install scripts, sbt plugins, Scala
   macros, which run inside the compiler, and the `RUN` steps of a Dockerfile
   execute with the developer's or the build host's rights, not the
   application's.
5. **Stolen credentials that spread.** A malicious package reads the tokens on
   a developer machine or in CI, and publishes poisoned versions of the
   packages those tokens can publish, which includes our own libraries.
   ADR-020 names the Shai-Hulud worm of 2025 as one such case.
6. **A compromised build pipeline.** A third-party CI step referenced by a
   movable tag, or a signing identity used from a pipeline run nobody
   reviewed, as in the first-party libraries' publishing workflows.
7. **Tampering on the way.** A registry, a mirror or a connection serves
   different bytes, or a publisher moves a tag to a different image.
8. **The toolchain itself.** The JDK and GraalVM, the Scala compiler, the sbt
   launcher and Node build everything else, so a poisoned toolchain poisons
   every output.
9. **The developer environment.** Editor extensions, and AI coding agents with
   their tool servers, run with the developer's access and can be steered by
   text they read, such as a package's documentation.
10. **Known-vulnerable or abandoned dependencies.** A dependency that is not
    malicious but carries a published vulnerability, or whose maintainer's
    domain has expired so that the account can be recovered by someone else.
11. **Our own source repository.** A commit or a tag that did not come from
    us, on a branch that accepts it.

Routes 1 and 2 were the starting examples, and the threat model of step 1
checks this list for routes it misses.

The plan produces three things, in order:

1. a threat model of the project's own supply chain, built with the
   `threat-modelling` skill;
2. a strategy document that answers that model's threats as one integrated
   defence;
3. the breakdown of the strategy into plans: existing plans updated or
   replaced, and new plans where needed.

The plan writes no code. Each plan that comes out of step 3 goes through the
project's gates on its own.

---

## 1. What this plan starts from

These findings were made in VEA §11, and the strategy builds on them:

- **What each control proves.** A hash pin proves *which bytes* the build gets.
  A signature checked against a pinned identity proves *who built* them. A
  cooldown gives the ecosystem time to discover a bad release. A signature
  does not stop a hijacked account, because the hijacked account signs
  validly. A hash pin and a cooldown do stop it. VEA-D-6 states the full
  argument.
- **Most third-party Maven artifacts carry no Sigstore signature.**
  `docs/dev/plans/PLAN-SIGSTORE-VERIFICATION.md` §2 says: "most third-party
  artifacts (zio, tapir, …) ship at best PGP signatures that sbt never
  checks."
- **A check inside sbt runs after sbt has loaded the plugins.** A check on the
  meta-build stopped sbt from starting (VEA-D-5). Nothing inside sbt can check
  the checking plugin's own jar (VEA-D-6).
- **A check outside sbt can.** cosign can verify a first-party jar before sbt
  starts (VEA-D-6). A lock file can be checked with `sha256sum -c` before an
  offline sbt run. That second idea rests on an unverified premise: that sbt
  resolves offline from a pre-filled coursier cache without fetching again.
- **The first-party libraries sign every push to `main`.** hdr-rng,
  metalog-distribution and vague-quantifier-logic run `cosign sign-blob` in
  `ci-build.yml` on each push to `main`. So their Sigstore identity proves "built
  by CI from `main`", not "released through the hardware-key gate".
- **Risquanter Register verifies no signature today.**
  `PLAN-SIGSTORE-VERIFICATION.md` designs the consumer side and is a draft.
  hdr-rng's `release.yml` describes its identity check as "the
  binary-authenticity control that register also enforces". That sentence is
  not true of Risquanter Register at version 0.28.15.
- **Tools exist for each job.** Renovate's `minimumReleaseAge` and npm's
  `before` setting apply a cooldown mechanically. OSV-Scanner with the OpenSSF
  Malicious Packages data detects known-bad versions, and reads no sbt build
  but does read a custom `osv-scanner.json`. Scorecard rates upstream
  repositories.

---

## 2. Step 1: the supply-chain threat model

**Files.** `docs/dev/threat-models/SUPPLY-CHAIN-TM.md` and
`docs/dev/threat-models/SUPPLY-CHAIN-TM-NOTE.md`, both new. They follow the
`threat-modelling` skill and `docs/dev/threat-models/TM-METHODOLOGY-CONCEPTS.md`.
The skill's stage 1 already says that development tooling "belongs in a
supply-chain model". The two existing models, `APPLICATION-TM.md` and
`COMPOSE-PERSISTENT-TM.md`, describe the running system, and this model
describes how it is built.

**Scope.** The path from upstream source to a running image:

- the build tools: sbt and its launcher, coursier, the sbt plugins, npm and
  Vite, the Docker builder images, opam, apk and microdnf;
- the sources they fetch from: Maven Central, the npm registry, Docker Hub,
  the GitHub and Google container registries, `ocaml/opam-repository`, the
  Alpine and Oracle Linux repositories, and GitHub release downloads;
- the first-party libraries' publishing pipelines, as external actors. Their
  controls are owned by the sibling repositories;
- the developer machine, the image build host and the accounts that can
  change any of the above: GitHub, the Central Portal and the org secrets;
- the outputs: the jars on the classpath, the images and the committed lock
  files.

**Stages.** Stages 1 to 7 of the skill: inventory, structure, admission,
diagram, completeness check, the STRIDE pass by one background agent, and
triage with a ruling per open threat. Each stage halts for the user's go.

Stage 8, remediation, is not run inside this plan. The rulings of stage 7 go
through the strategy (step 2) and become plans (step 3). Each of those plans
runs stage 8 for the threats it carries, in the skill's order: the threat
documented as open, the fix with its test, then the model updated. The
`decision` field of each open threat names the plan that carries it.

---

## 3. Step 2: the strategy document

**File.** `docs/dev/SUPPLY-CHAIN-STRATEGY.md`, new. It is a standalone strategic
document. It is not a plan, and it holds no implementation detail.

**What it holds.**

1. **The jobs a defence has to do.** Each job is stated as the question it
   answers:
   - which bytes may be used (a lock);
   - when a new version may be taken (a delay);
   - who built it (provenance);
   - is it known to be bad (detection);
   - which upstreams are trusted at all (selection);
   - where the build may fetch from (source restriction);
   - can someone act in the maintainer's name (account protection);
   - how updates arrive (update flow).
2. **The tool for each job, per ecosystem.** The ecosystems are sbt, npm,
   container images, fetched archives, opam and the OS packages. Each pairing
   gives its coverage and its gap. A job is not assigned to a tool that cannot
   do it: a signature is not used as a lock.
3. **The lock scope.** For each ecosystem: what is locked (direct
   dependencies, transitive dependencies, build plugins, the tools
   themselves), where the check runs (inside the build, before the build, in
   CI, in the image build), and what the trust root is.
4. **The map from threats to controls.** Each open threat of the model, with
   the job and the control that answer it, or its accepted status.
5. **The order of adoption**, by threat closed per unit of effort.

**How the model and the strategy check each other.** The model informs the
strategy: every control in the strategy answers at least one threat of the
model. The model validates the strategy: every open threat ruled `reduce`,
`share` or `avoid` has a control, an owner or a removal in the strategy. A
control with no threat, or a threat with no answer, fails the check.

---

## 4. Step 3: the breakdown into plans

Once the strategy is accepted, each affected plan is updated, replaced or
withdrawn. The candidates known now:

| Document | Expected handling |
|---|---|
| `docs/dev/plans/PLAN-SIGSTORE-VERIFICATION.md` | updated to the strategy's provenance job and lock scope. It may be split, for example into signature verification and the CI pipeline of its §7 |
| `PLAN-SBT-DEPENDENCY-HASHES.md`, sibling directory `/home/danago/projects/sbt-dependency-hashes/` | built, changed or withdrawn, depending on where the strategy places the sbt lock |
| VEA §11.4, the suspended sbt hash pin | lifted by the plan that implements the sbt lock |
| `docs/dev/decision-records/ADR-020-supply-chain-security.md` | amended to the strategy: §1, §10, §11, §12 and the Implementation Reference |
| `docs/dev/TODO.md` item 39 | pointed at the resulting plans |
| hdr-rng's `PLAN-SIGSTORE-EXPECTATIONS.md` and the three libraries' `release.yml` | the release signature under the human-gated identity, and the corrected comment, if the strategy adopts them. This is sibling-repository work. It is written into those repositories' own task lists, not into this repository's plans |

Each resulting plan is announced before it is written, and goes through the
plan gate on its own.

---

## 5. Decisions

- **SCS-D-1, ruled by the user 2026-12-09.** Until the strategy is accepted, the
  project's protection stays as it is: nothing is softened and nothing is added
  (VEA-D-7). The strategy is aligned with `PLAN-SIGSTORE-VERIFICATION.md`, and
  the two stay separate documents.
- **SCS-D-2, ruled by the user 2026-12-09.** The OCaml and Irmin tooling and its
  security approach are `docs/dev/TODO.md` item 76. The threat model describes
  that tooling as built, because a model covers the system as it is. The
  strategy and the plans of step 3 assign it no work, and this plan does not
  depend on item 76.
- **Open: none.** The model's stage 7 produces the rulings, and the strategy
  produces the decisions that follow from them.

---

## 6. Terminology impact

None. `docs/user/TERMINOLOGY.md` holds the domain's concepts, and this plan
touches none of them. The threat model uses TERMINOLOGY.md §8's classes for its
assets.

---

## 7. Verification

- Each threat-model stage passes its gate in the `threat-modelling` skill, and
  the model's `**Assessed:**` line names stage 7.
- The strategy's map from threats to controls passes the two-way check of §3.
- Every document in §4 carries a status that names the plan that now governs
  it.

No test suite runs, because the plan changes no executable code.

---

## 8. Files

- `docs/dev/plans/PLAN-SUPPLY-CHAIN-STRATEGY.md` (this file)
- `docs/dev/threat-models/SUPPLY-CHAIN-TM.md` (new)
- `docs/dev/threat-models/SUPPLY-CHAIN-TM-NOTE.md` (new)
- `docs/dev/SUPPLY-CHAIN-STRATEGY.md` (new)

The documents of §4 are changed by the plans step 3 produces, and not by this
plan.
