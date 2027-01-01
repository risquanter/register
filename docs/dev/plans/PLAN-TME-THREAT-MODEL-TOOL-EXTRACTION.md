# PLAN-TME — the threat-model check leaves this repository, with the skill it serves

**Status:** draft, written on 2026-12-23. It is not approved and it authorizes
no edit. It has no inventory document. It records what one working session
established, the rulings given in it, and the questions still open. The details
are worked out when the plan is taken up.

**Scheduling (`TME-D-1`, ruled 2026-12-23):** this plan is taken up after the
plans now open have closed. One of them is
`docs/dev/plans/PLAN-TMS-THREAT-MODEL-SPLIT.md`, which still changes the check
inside this repository in its Phases B to E.

**Plan code:** TME, for threat-model extraction. Decisions are labelled
`TME-D-<n>`.

---

## 1. What this plan is for

Three things exist today, and they do not form one product.

- **The skill.** A skill is a file of instructions that Claude follows for one
  kind of work. The threat-modelling skill is the file
  `/home/dev/.claude/skills/threat-modelling/SKILL.md`, outside every
  repository. It guides the writing of a threat model in nine stages, and the
  user reviews the work at the end of each stage.
- **The check.** `docs/dev/threat-models/tools/TmCheck.scala` is a program in
  this repository, built as the sbt project `tmCheck`. It proofreads a threat
  model written in CycloneDX 2.0. CycloneDX is a public standard for writing
  security documents as JSON, so that a program can read them.
- **The models.** Risquanter's threat models are in `docs/dev/threat-models/`.

The goal is one repository that holds the skill and the check, so that a
project other than Risquanter, in any programming language, can write a threat
model with the skill and have it proofread by the check. The reference case for
"another project" is a C# project.

## 2. What the session established

Each item was read from the files named. Line numbers are those of 2026-12-23.

### 2.1 The skill and the check use different formats

The skill's description says it writes "a threat model as Markdown with YAML
threat entries and a Mermaid data-flow diagram". It never names `TmCheck`. The
check decodes CycloneDX JSON only. So the check cannot read what the skill
writes. For Risquanter, PLAN-TMS bridges the two in its own text: its Phase C
writes a CycloneDX model "by stages 1 to 7 of the `threat-modelling` skill".
No other project has that bridge.

### 2.2 Which parts of the check are general

The check does four things.

| Check | What it reads | General or Risquanter's |
|---|---|---|
| References resolve | the document | general: the standard defines `refId` |
| The layout rules hold | the document | Risquanter's method (`layoutDefects`, `TmCheck.scala:635`) |
| Evidence exists | the files a control cites | general, except the test lookup |
| Linked documents agree | two documents | general: the standard defines the BOM-Link |

Four pieces of the code are Risquanter's own:

- the layout rules, which follow
  `docs/dev/threat-models/TM-METHODOLOGY-CONCEPTS.md`;
- the property names, which all begin with `risquanter:` (`RuledProperty`,
  `TmCheck.scala:209`);
- the bound on a control's share, which cites ADR-034 (`Share`,
  `TmCheck.scala:194`);
- the test lookup, which recognises only a BATS declaration
  (`testDeclaration`, `TmCheck.scala:670`). BATS is the Bash Automated Testing
  System, the tool this repository's smoke suites are written in.

Each enum of the check "lists only the values the models use"
(`TmCheck.scala:8`). A model of another project that uses another value of the
schema is refused when it is decoded.

### 2.3 What another language needs

The check never parses the modelled system's code. The evidence check opens a
cited file as text and searches it for the quoted words
(`fileDefects`, `TmCheck.scala:677`). That works for a file in any language.

The test lookup is the exception. A control with the status `verified` must
cite a test (`statusFollowsEvidence`, `TmCheck.scala:693`), and the cited test
is found only in the BATS form `@test "<id>…`. A C# test is declared as a
marker such as `[Fact]` above a method. So in a C# project a control can be
`implemented` and never `verified`.

The skill needs no change for another language. Its stage 6 records
`test: repository-relative path of the test that proves it` and accepts any
file.

### 2.4 Patterns outside the program, and Semgrep

The test declaration forms can be held in a settings file, one pattern per
kind of test file, with a placeholder for the test's identifier. The check
already searches with regular expressions, so this needs no new dependency.

A regular expression describes characters, and one piece of code can be laid
out in many ways. A pattern for `[Fact]` fails on `[Fact(Skip = "…")]`, on
`async Task`, and on a moved line break. Semgrep is a program that searches
code by its parsed structure, so layout does not matter to it. It can also
check what characters cannot show: that a cited test is not switched off, and
that it holds an assertion. A BATS file is not standard shell syntax, so its
lookup stays a regular expression.

### 2.5 Packaging

A container image can hold the check and Semgrep together. The skill cannot go
into an image, because it is read by Claude on the host and never runs. This
repository already runs a tool from an image: the BATS runner,
`local/bats-runner:1.14`. Docker answered to the agent's user on 2026-12-23 as
version 29.2.1 in rootless mode, so the agent can run such an image at a stage
gate.

### 2.6 What leaving this repository touches here

- `build.sbt`, which declares the project `tmCheck` and aggregates it.
- The unit-test command `sbt 'commonJVM/test; server/test; tmCheck/test'`, in
  `CLAUDE.md`, the `register-dev` skill, `docs/dev/TESTING.md` and
  `docs/dev/DEVELOPMENT-SETUP.md`.
- The specs under `docs/dev/threat-models/tools/src/test/scala/`. PLAN-TMS
  adds `ModelDocumentsSpec.scala` there, which reads Risquanter's own models.

### 2.7 The skill's folder is not under version control

`git rev-parse` fails in `/home/dev/.claude/skills/threat-modelling` and in its
parent. The folder belongs to the user `dev`.

## 3. Rulings

- **`TME-D-1`, scheduling.** Stated in the header.
- **`TME-D-2`, the shape of the product (ruled 2026-12-23).** One repository
  holds the skill, the check's source and the recipe for one container image.
  The image holds the check and Semgrep. Two conditions were stated with the
  ruling: the user approves Semgrep as a dependency under ADR-020, and the
  image runs without network access.
- **`TME-D-3`, two phases (ruled 2026-12-23).** The work is delivered first
  without Semgrep and then with it, after the evaluation of §4.
- **`TME-D-4`, the direction of the test check (ruled 2026-12-23).** Checking
  more than a test's name, by its structure, is worth pursuing. Patterns are
  held outside the program in either phase.

## 4. Phases

### Phase 0 — the user experience evaluation

Nothing is built before this is presented and ruled on. It compares, for a
person who does not know this repository, two ways of getting and using the
product.

- **Setup without containers.** Installing a Java runtime and sbt, for example
  with SDKMAN, then compiling the check. The README the user asked for is
  written from this path: what to install, how to compile, how to run, and how
  to use the skill from the first stage on.
- **Setup with containers.** Building or fetching one image, with Docker as the
  only requirement.
- **Use in both.** What the modeller types at a stage gate, what the agent
  runs by itself, what the output looks like, and how a defect is repaired.
- **The reference case.** The same walk-through for a C# project.

The evaluation ends in a recommendation and a ruling on which path the product
supports, or both.

### Phase 1 — the product without Semgrep

- The repository is created and the skill and the check move into it.
- The skill learns to write the CycloneDX form and to run the check at a gate.
- The layout rules become a rule set that a project chooses. Risquanter's
  method is one rule set.
- The property names and the test declaration patterns move into settings
  files.
- This repository keeps checking its own models, by the route §5 leaves open.

### Phase 2 — the product with Semgrep

- Semgrep is added to the image, pinned and verified as ADR-020 requires.
- The test lookup uses a Semgrep rule where Semgrep can parse the language,
  and a regular expression elsewhere.
- The structural checks of `TME-D-4` are added.

## 5. Open questions

None of these is ruled. Each becomes a decision when the plan is taken up.

1. **The repository.** Its name, its place on disk, and which user owns it.
   Claude Code loads a skill from `~/.claude/skills/` of the user it runs as.
   How the skill in the repository reaches that folder is open: a link, a
   copy, or the repository placed there.
2. **How this repository runs the check afterwards.** By the image, by a
   published artifact that `build.sbt` depends on, or by a sibling checkout.
   The unit tier runs with no Docker today, and the image route would end
   that.
3. **Where `ModelDocumentsSpec.scala` lives.** It tests Risquanter's models,
   so it does not belong to a general tool.
4. **The form of a rule set.** Code compiled into the check, or data the check
   reads. This is a design choice with the algebraic structure check and the
   family search still to run.
5. **The schema values the enums accept.** Whether the check accepts every
   value of the CycloneDX 2.0 schema, or each rule set names its own.
6. **The Markdown companion.** Risquanter's CycloneDX model has a Markdown
   file beside it. How the two are kept in step was not read in the session.
7. **The check's runtime in the image.** A Java runtime with the compiled
   classes, or a GraalVM native binary as `register-server` uses.
8. **Semgrep's behaviour.** Whether it fetches rules or reports usage unless
   told not to, and its licence. Both were stated from memory in the session
   and are unverified.
9. **Which test frameworks the first release covers.** xUnit, NUnit and
   MSTest were named for C#. No list is ruled.
10. **How the skill names the image.** By tag or by digest, and where a
    project overrides it.
11. **How the image is distributed.** Built locally by each user, or published
    to a registry, which brings the signing rules of ADR-020 with it.
12. **Whether the skill's stages assume anything about this repository.** The
    session read stages 6 to 8 only. The skill names Risquanter's documents as
    examples in several places.
13. **The first project to try it on.** A C# project was the reference case.
    None is named.

## 6. What is not in this draft

The plan gate of the `plan-protocol` skill asks for seven items. This draft
holds none of the exact content, no file inventory, no decision-record review
and no verification plan. They are written when the plan is taken up, after
Phase 0's ruling.
