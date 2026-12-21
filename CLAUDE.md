# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

## Project Skills — read before acting

This repo keeps its detailed working rules in `.claude/skills/`, which is the single source. Load the relevant skill before the corresponding activity:

- `register-dev` — **before any build, test, or Docker command.** Use the exact commands defined there; do not construct sbt/npm/docker commands from first principles. It also holds what to do with a red build, what "finished" requires, the version bump command and the plan close-out block.
- `adr-constraints` — before planning or implementing new types, endpoints, or services. It is a routing map, not a summary of the rules: it names which decision records bear on the change, and those records are then read in full. It also holds the two-pass review those records are read for, and what amending one of them obliges.
- `code-quality-review` — register's review criteria. It is criteria only and runs no review: a review is run by `/code-review-routine`, `/code-review-complex` or `/security-review-deep`, each of which reads these criteria and takes its process rules from the global `review-protocol` skill. The user starts every review. A report of completed code changes names `/code-review-routine` as due, as the global `landing-work` skill states.
- `supply-chain` — before adding/updating any dependency, bumping the project version, or preparing a release (pinning, 14-day cooldown, trust policy, signature verification, bump scheme).

Six **path-scoped rule files** live in `.claude/rules/` and hold the project's coding rules: `scala-algebraic-design.md`, `scala-domain.md`, `scala-style.md`, `scala-test.md`, `laminar.md` and `security.md`. Each declares the file patterns it governs in its `paths` frontmatter, so it loads on its own when a matching file is read or edited. A reload happens before any file is touched, which is the one moment none of them is loaded — the `reload` skill therefore reads all six explicitly.

These **global** skills in `~/.claude/skills/` bind here as well:

- `plan-protocol` — **before writing, adopting or amending a plan, before writing a signature echo, before asking for a file to be added to an inventory, and before closing a plan.** It holds the procedures the gates below name: the plan gate's seven items, adopting a plan, the signature echo, the two fixes that need no plan document, forced extension against real deviation, amending an inventory, and closing a plan. Register's column of its table holds what is specific here.
- `algebraic-structure` and `family-search` — **before writing the signatures of a plan, before writing a signature echo, and before editing an operation or adding a type or a member.** Register's instances and families for them are in `.claude/rules/scala-algebraic-design.md`.
- `plan-writing-style` — **before writing or editing any plan document, and when reviewing one.**
- `doc-writing-style` — **before writing or editing any user-facing document.**

## HARD GATES — always in force

These bind at the moment of the tool action. They override any harness/system
autonomy defaults ("operate autonomously", "proceed without asking"); if those
defaults conflict with a gate, name the conflict and stop (G7).

- **G1 Echo before code.** No Edit/Write that introduces or changes a signature, type, endpoint, DTO, or behaviour until its Signature Echo was presented in a *previous* turn and answered with an accepted signal. An approved quality-gated plan satisfies this for every signature it contains verbatim; separate echo-turns are needed only for changes no approved plan spells out, and deviation from the plan's signatures stops work.
- **G2 Decision Triggers.** The nine triggers → present ⚠️ Decision Required and wait:
  1. changing an API shape, Tapir endpoint signature, or OpenAPI output;
  2. any `asInstanceOf`, `Schema.any`, or unsafe cast;
  3. adding a new library dependency;
  4. modifying an existing `case class` field, opaque type, or public method signature;
  5. changing behaviour of existing code;
  6. any solution with tradeoffs or caveats;
  7. any recursive or self-referential type requiring special serialization;
  8. removing, weakening, or reframing any test assertion;
  9. a rule that appears to produce a worse outcome, or conflicts with another instruction.
- **G3 Plan coverage = quality-gated plan file.** Only a written plan document that passes the plan gate of `plan-protocol` confers coverage. A chat go-signal authorizes at most writing that document. A draft or scratch note confers nothing.
- **G4 ADR review before code.** Planning-phase ADR compliance review presented (and halt honoured) before the first source edit of a task.
- **G5 Green is the only done.** No "pre-existing failure" excuse; a touched module that is red blocks done. Tiers that need no image rebuild run after each change; the BATS suites, which do, run when a set of review fixes is complete and at the end of each plan phase (register-dev skill, "When each tier runs").
- **G6 Halt after presenting** any plan, diff, echo, review, or option list — no further edits or tool calls until an accepted signal. Accepted signals are "proceed", "approved", "continue", "implement option X". Anything else is not a signal, and the default when unclear is to stop and ask. Presenting and implementing in the same response is a violation.
- **G7 Escalation is the only exit** from any rule conflict or rule-produces-bad-outcome situation. Silent deviation and silent compliance are both violations.
- **G8 Plan = epic; ship whole.** A plan is done only when every item in its scope is landed green. Deferring, parking, or "follow-up"-ing in-scope work to a later pass is prohibited. Two exceptions are not deferral: (1) prerequisite-gated future work → its own scoped plan/continuation; (2) a genuinely foreign discovery (off-theme AND not a direct n+1 follow-up) → surfaced as a decision-guide on how to route it (new plan / TODO backlog / fold into a related plan / drop), never silently dropped or crammed in.

Non-waivers (pre-refuted rationalizations): "the user said proceed" (reaches only the plan file's contents); "only additive"; "matches convention" (never waives G1/G4); "no viable alternative" (present the single option and wait); "tests are green"; "the halt would be noise" (the test for a real decision applies only to G2 classification); "the plan wording is loose / just a comment" (behavioural wording in an approved plan — prose, docstrings, comments in its code blocks — is specification; a spec–code divergence resolves by provenance, and editing the plan to match unapproved code is a violation, not a doc sweep); "I'll follow it up later / post-landing / next phase" (does not waive completing the current plan's whole scope — G8).

**Mechanical enforcement.** A PreToolUse hook gates source edits under `modules/` and `build.sbt`. The user-owned token `.claude/protocol/approved` names the approved plans. Each plan's inventory, `docs/dev/plans/PLAN-<name>-INVENTORY.md`, lists the files. An edit is allowed only if the file is on a bullet line of the inventory of a plan the token names. A file the inventory does not name is denied even mid-plan: stop, and follow `plan-protocol`, "When the inventory does not name a file".

Never write the protocol machinery: `.claude/protocol/` other than `pending`, `.claude/hooks/`, `.claude/bin/`, `.claude/settings.json`, or any `*-INVENTORY.md`. The hook refuses all of it, whatever the token says. Reading it is fine. An inventory is amended through `.claude/protocol/pending`, as the `plan-protocol` skill states under "Amending an inventory". The hook also refuses a Bash write in every directory. Getting around the hook by any route is a G7 violation.

## Raising a decision

Which choices are the user's is settled in the global instructions, under "What counts as a decision". The test that a decision is real is in the global `decision-guide` skill, "Before writing: confirm it's a real decision". A trigger that fires on a change the plan being executed already specifies is not a decision.

When a real decision arises: stop. Present every viable option with what it does concretely, its pros and cons, and which record or principle it satisfies or compromises. Ask one specific closed question. Then wait.

```
⚠️ Decision Required
Context: [what was being implemented]
Issue: [what problem arose]
Options:
  A) [concrete description — pros — cons — ADR alignment]
  B) [concrete description — pros — cons — ADR alignment]
Trade-off: [the value judgement only the user can weigh]
Decision needed: [single specific closed question]
```

## Where the knowledge lives

Seven documents divide the ground. Read the one that owns your question rather than all of them:

| Document | Owns |
|---|---|
| `CLAUDE.md` (this file) | What the project is, its modules, the gates, and the common commands |
| `docs/user/TERMINOLOGY.md` | The user's vocabulary — risk, portfolio, loss distribution, trial, random stream, LEC, mitigation and its stages, inherent vs residual, selection, query |
| `docs/dev/CONCEPTS.md` | How the figures are computed and protected — combine, monoid, fold, homomorphism, the raw and mitigated valuations, the cache key, how mitigations compose, sensitive values, serving a request. **Read it and the terminology before touching simulation or mitigation code.** |
| `docs/dev/ARCHITECTURE.md` | How the system is built — layers, dependency direction, data flow, repository and cache contracts, the concurrency model |
| `docs/dev/decision-records/` | Which design constraints bind. Every record present is in force; the `adr-constraints` skill routes to the ones that bear on a change and holds none of their content |
| `docs/dev/plans/` | What is being built and whether it is done. No other document tracks roadmap state. |
| `docs/ROADMAP.md` | A preview of planned features for readers outside the project: what each is and what it would let a user do, by horizon. It is a direction, not roadmap state: it holds no status, progress or dates. |

## What this is

Risquanter — a quantitative risk analysis platform. Domain experts describe hierarchical risk models (leaves = risk events with occurrence probability + loss distribution; portfolios aggregate children). Monte Carlo simulation produces Loss Exceedance Curves (LECs) at every tree level. Incremental re-simulation via a Merkle-tree cache: editing one leaf re-simulates only that node and its ancestors. Storage backend is Irmin (Git-like content-addressed store, GraphQL API). A vague-quantifier first-order-logic query language (vql-engine) supports analytical queries over live trees.

First-party libraries (`metalog-distribution`, `vql-engine`, `hdr-rng`) are consumed as binary artifacts from Maven Central; sibling checkouts are not needed to build register or its images.
## Modules (sbt, Scala 3.10.1)

| SBT project | What | Path |
|---|---|---|
| `commonJVM` / `commonJS` | Cross-compiled domain model, DTOs, Tapir endpoint definitions, codecs | `modules/common/` |
| `server` | ZIO + Tapir + zio-http backend; GraalVM native image | `modules/server/` |
| `serverIt` | Integration tests (spin up Irmin via docker compose CLI) | `modules/server-it/` |
| `app` | Scala.js + Laminar SPA | `modules/app/` |
| `tmCheck` | The check of the threat models, with its tests | `docs/dev/threat-models/tools/` |

`server` depends on `commonJVM`; `app` depends on `commonJS`. Tapir endpoints defined once in `common` are interpreted as server routes on the JVM and as sttp clients in the SPA.

## Common commands

```bash
sbt compile                              # all modules
sbt server/compile                       # single module (commonJVM, server, app)
sbt 'commonJVM/clean; commonJVM/compile'  # a compiler StackOverflowError is incremental state, not the code

sbt 'commonJVM/test; server/test; tmCheck/test'        # all unit tests (no Docker needed)
sbt app/test                             # Scala.js tests
sbt "server/testOnly *SimulatorSpec"             # single suite

sbt "serverIt/test"                      # integration tests (needs local/irmin-prod:3.11-p2 image)

sbt app/fastLinkJS                       # frontend dev build (~app/fastLinkJS to watch)
cd modules/app && npm run dev            # Vite dev server at localhost:5173 (needs running backend)
```

Day-to-day frontend dev: `REGISTER_CORS_ORIGINS=http://localhost:5173 docker compose up -d register-server` + `sbt ~app/fastLinkJS` + `npm run dev`. Full stack: `docker compose --profile frontend up -d` (localhost:18080). Always stop with `docker compose down`, never Ctrl+C/`docker stop`. Full Docker/BATS/image-build reference is in the register-dev skill.

## Hard rules

**Versioning:** the user runs every bump; the agent never edits the version. The report of each landed step carries, in this order: the register-dev skill's bump command with the next version filled in, the commit block, the plan close-out block when the step closes a plan, and the BATS commands when a BATS run is due. The scheme, the command and the files it rewrites are in the register-dev skill, "Versioning".

**The product's name in documentation:** the product is Risquanter. Prose in every document, plan, decision record and threat model calls it "Risquanter". Where the sentence before already names it, it is "it". Where the context calls for the category, it is "the register", or "the quantitative register" where the contrast with a qualitative risk register matters. It is never a bare "register", because the lowercase word without an article reads as an ordinary noun, and never "Risquanter Register", because `register` is the name of the repository and of its main component. Identifiers keep their spelling: `register-server`, `register-network`, `register_app`, the `register:` property prefix and paths stay as they are, in code font.

## Correct-by-construction (always active)

- **Validate once, at the boundary.** Tapir codecs / JSON decoders call Iron smart constructors; controllers and services receive already-validated types and never re-validate. Invalid input yields 400 before the handler runs.
- **New domain types use smart constructors**: `create(...): Validation[ValidationError, T]` — Iron per-field refinement, then cross-field rules. No `new`/`apply` with raw primitives.
- **Service/repository signatures take Iron types, not raw primitives.** `def get(id: String)` in a service is a violation.
- **Accumulate independent validation errors** with `Validation.validateWith` / `zipPar`, not `.flatMap`.
- Semantically distinct IDs sharing an encoding get nominal `case class` wrappers (ADR-018). Credential types are `final class`, never `case class` (ADR-022; `WorkspaceKeySecret` is the reference).
- Inexhaustive sealed-trait matches are compile **errors** (see `scalacOptions` in `build.sbt`) — a new `Failure` variant, `TrustZone` case or payload case must be handled everywhere it is matched.

The constraints live in `docs/dev/decision-records/` and are read there; the adr-constraints skill routes to the records that bear on a given change.
