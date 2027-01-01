# PLAN-QAV-QUERY-ANSWER-VARIABLES

Plan code `QAV`. Decisions in this document are labelled `QAV-D-<n>`.

**Status.** Written 2026-11-09 at version 0.17.2, and reduced on 2026-12-04 to
the register's side. It is not implementation-grade: no signature in it is
final, no decision is ruled, and there is no inventory document. It authorizes
nothing. It is elevated to an implementation-grade plan when the user asks for
the feature, and the user then creates
`docs/dev/plans/PLAN-QAV-QUERY-ANSWER-VARIABLES-INVENTORY.md`.

**Origin.** `docs/archive/plans/DONE-PLAN-UES-UNIFIED-ERROR-SHAPE.md`, decision `UES-D-17`, ruled
2026-11-09. That plan made a query naming an answer variable a typed 422 and
recorded here what serving such a query would take.

**Engine plan.** In the repository `vague-quantifier-logic`,
`docs/PLAN-answer-set-enumeration.md`, plan code `ASE`. It holds what the
engine does with an answer variable today, and the design of an entry point
that returns the answer set. This document does not repeat it.

## 1. What this plan is for

Risquanter's query pane evaluates Boolean queries over one tree: a
sentence that is satisfied or not. The query language also has answer
variables, which ask which values make the sentence true. ADR-028's appendix
promises that use:

> ### Sub-portfolio analysis (unary — returns node IDs)
> ```
> Q[>=]^{2/3} x (leaf_descendant_of(x, y), gt_loss(p95(x, "inherent"), 5000000))(y)
> ```
> "Which portfolios have at least ⅔ of their leaf descendants with P95
> above 5M?" Answer variable `y` projects matching portfolio IDs.

Nothing in the register or in the engine produces that answer set. This plan is
where the register's side of the feature is designed when it is wanted.

## 2. The requirement

A user writes a query ending in `(y)`. The register answers with the values of
`y` for which the quantified sentence is satisfied. For the example above the
answer is a list of portfolios.

Three properties are required:

- the answer holds exactly the satisfying values, and a Boolean query's answer
  is unchanged;
- no simulation is run that the tree's cached results already cover. Results
  are keyed by content hash (ADR-014), so going through the values of `y`
  re-evaluates the formula and simulates nothing further;
- the work is bounded. The candidates of `y` are the nodes of its sort in the
  tree, and ADR-017 bounds the tree.

## 3. What the register does today

`QueryRequest.resolve`
(`modules/common/src/main/scala/com/risquanter/register/http/requests/QueryRequest.scala`)
refuses a query whose `parsed.answerVars` is not empty, with
`QueryProblem.AnswerVariablesNotSupported`, a 422. `QueryServiceLive` evaluates
every other query with an empty tuple:

```scala
// modules/server/src/main/scala/com/risquanter/register/services/QueryServiceLive.scala
VagueSemantics.evaluateTyped(
  query = parsed,
  folModel = folModel,
  answerTuple = Map.empty,
  samplingParams = SamplingParams.exact,
  hdrConfig = HDRConfig.default
)
```

The engine evaluates one tuple per call and returns no answer set. The engine
plan, §2.2, has the detail.

## 4. How the engine feature would be used

If the engine gains the entry point of `ASE-D-1`, `QueryServiceLive` calls it
once for a query with an answer variable, in place of `evaluateTyped`, and maps
the returned values to node identifiers. The register bumps its `vql-engine`
pin to the release that carries it.

If it does not, the register calls `evaluateTyped` once per candidate node with
`answerTuple = Map(y -> node)` and collects the satisfying ones. `QAV-D-1`
chooses between the two.

## 5. What the register builds either way

1. **The request boundary.** `QueryRequest.resolve` stops refusing a non-empty
   `answerVars`, and `QueryProblem.AnswerVariablesNotSupported` is removed from
   the wire with its `ErrorMessages` arm.
2. **A response that carries the answers.** Today's response lists the matched
   nodes of the quantified variable. The answer to a unary query is a list of
   values of `y`. Its shape is `QAV-D-2`, and ADR-038 decides where it is
   declared.
3. **The pane.** The analyze pane renders the answer list, under ADR-019.
4. **ADR-028.** The appendix sentence saying the service does not yet serve
   answer variables is removed.

## 6. Open decisions

None is ruled.

### QAV-D-1 — where the candidates are gone through — OPEN

- **A) In the register.** `QueryServiceLive` loops over the candidate nodes.
  No engine release is needed. The loop is the register's code to bound and
  test.
- **B) In the engine.** The engine plan `ASE` is elevated and released, and the
  register calls its entry point once. First-party artifacts are exempt from
  the cooldown of ADR-020 §10.

### QAV-D-2 — the response shape — OPEN

- **A)** The existing query response gains an optional list of answer node
  identifiers, present for a unary query and absent for a Boolean one.
- **B)** A second response shape for unary queries, chosen by the endpoint on
  the query's arity.

### QAV-D-3 — arity — OPEN

- **A)** One answer variable, matching the engine's "unary query" and the
  ADR-028 example.
- **B)** Any number, with the answer as tuples.

Under `QAV-D-1` B this follows the engine's `ASE-D-1`.

## 7. Prerequisites

- `docs/archive/plans/DONE-PLAN-UES-UNIFIED-ERROR-SHAPE.md` Phase 5 landed, so `QueryRequest.resolve`
  and `QueryProblem.AnswerVariablesNotSupported` exist in the form this plan
  changes.
- For `QAV-D-1` Option B: a `vql-engine` release carrying the engine plan.

## 8. Related notes

`docs/scratch/QUERY-ANSWER-KINDS.md` lists three further kinds of answer the
language does not give, and asks for each whether it is folded into this plan
or gets its own.

## 9. ADR alignment

Read when the plan is elevated. The records known to bear on it: ADR-028 and
its appendix, ADR-029 (query text is user input reaching a parser; no new
parser is added), ADR-017 (tree size bounds the work), ADR-038 (the response
shape), ADR-040 (the analysis read contract), ADR-019 (the pane), ADR-014 (no
simulation is re-run), ADR-020 (if `QAV-D-1` chooses the engine).

## 10. Terminology impact

`docs/user/TERMINOLOGY.md` has no entry for a range variable or an answer
variable. No entry is made stale. Whether the glossary gains entries is decided
when the plan is elevated.

## 11. File inventory

Not yet written. The files the sketch touches:
`modules/common/src/main/scala/com/risquanter/register/http/requests/QueryRequest.scala`,
`modules/common/src/main/scala/com/risquanter/register/http/errors/QueryProblem.scala`,
`modules/common/src/main/scala/com/risquanter/register/http/responses/` (the
query response, per `QAV-D-2`),
`modules/server/src/main/scala/com/risquanter/register/services/QueryServiceLive.scala`,
`modules/app/src/main/scala/app/views/ErrorMessages.scala`, the analyze pane
under `modules/app/src/main/scala/app/`, and
`docs/dev/decision-records/ADR-028-appendix-technical-design.md`.

## 12. Verification plan

Not yet written. It will pin: a unary query answers the satisfying node
identifiers and nothing else; a Boolean query's response is unchanged; a query
with more answer variables than `QAV-D-3` allows is refused with a typed 422;
answering runs no simulation on a tree whose results are cached.
