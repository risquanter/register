# PLAN-QTOL-QUANTIFIER-TOLERANCE

Plan code `QTOL`. Decisions in this document are labelled `QTOL-D-<n>`.

**Status.** Written 2026-12-02 at version 0.28.5 as a stub for an
investigation, and reduced on 2026-12-04 to the register's side. It is not
implementation-grade: it holds no signature, no decision in it is ruled, and
there is no inventory document. It authorizes nothing. It is elevated when the
user rules the decisions in §6, and the user then creates
`docs/dev/plans/PLAN-QTOL-QUANTIFIER-TOLERANCE-INVENTORY.md`.

**Engine plan.** In the repository `vague-quantifier-logic`,
`docs/PLAN-default-tolerance.md`, plan code `DT`. It holds how the engine
applies the default tolerance, why a parsed query does not record whether its
text stated one, and the options for letting a consumer choose. This document
does not repeat it.

## 1. What this plan is for

A screening query that asks "at least half" is answered "satisfied" when four
members in ten match. A reader who counts four in ten expects "not satisfied".
This plan decides what Risquanter Register does about that: which default it
wants, what its answer says, and how its documentation and its query pane word
the question.

## 2. The behaviour

A screening query has the form `Q[op]^{k/n} x (R(x), φ(x))`. `R` is the range,
the formula that picks the members to count over. `φ` is the scope, the
condition counted. The quantifier `Q[op]^{k/n}` compares the proportion of
members that satisfy `φ` with the fraction `k/n`.

Every quantifier carries a **tolerance**, a margin on the side that favours
the query. A query states its own in a bracket, as in `Q[>=]^{1/2}[0]`. With
no bracket the engine applies 0.1, a value the engine chooses.

A tree has ten leaves. Four have a 95th-percentile loss above 2 million. The
query asks whether at least half of the leaves do, and states no tolerance.

```
proportion          = 4 / 10       = 0.4
threshold           = 1 / 2        = 0.5
tolerance (default)                = 0.1
rule                : 0.4 ≥ 0.5 − 0.1   →   satisfied
```

With `[0]` the rule is `0.4 ≥ 0.5`, and the answer is "not satisfied".

The margin has two jobs in the engine: allowing for a proportion estimated
from a sample, and giving a vague word its width. The register evaluates every
member (`samplingParams = SamplingParams.exact` in `QueryServiceLive`), so only
the second job is left here.

## 3. How the register words it today

`docs/user/VQL-QUERY-EXAMPLES.md` states the behaviour and words the operator
without it. It glosses the operator as "`>=` (at least)", and every narrative
reads "Do at least half of …". It says in its syntax section:

> Every quantifier also carries a tolerance, which is 0.1 unless the query
> states another. `Q[>=]^{1/2}` is therefore satisfied from a proportion of 0.4
> up, and not only from 0.5.

Its section "The tolerance" gives the reason the margin has in the register:

> Register evaluates every node of the range, so the proportion it reports is
> exact, and the tolerance is only the margin the query grants.

That section holds one example whose outcome depends on the default: "at least
three quarters of the portfolios" is satisfied at 2 of 3, "because 0.667 is at
least 0.65", and not satisfied with tolerance 0. It then says "Every other
verdict in this document is given under the default tolerance."

The query pane shows a badge reading `SATISFIED` or `NOT SATISFIED`
(`modules/app/src/main/scala/app/views/QueryResultCard.scala`), beside the
proportion and the count. It names no tolerance.

The answer carries the figures. `QueryResponse` holds `satisfied`,
`proportion`, `rangeSize`, `sampleSize`, `satisfyingCount`, `matches` and
`queryEcho`. So 0.4 is visible, and the outcome word is what misleads.

## 4. The requirement on the engine

If `QTOL-D-1` chooses B, the register needs the engine to let it give an
unbracketed `>=` or `<=` query a tolerance of 0, while a query that states
`[0.1]` keeps 0.1. Today the two parse to the same value, so the register
cannot tell them apart. The engine plan's `DT-D-1` holds the options. Its
options B and C meet this requirement. Its option D meets it by changing the
default for every consumer.

`QTOL-D-3` needs nothing from the engine. The register can compare the
proportion with the bare fraction itself, because the parsed quantifier holds
`k`, `n` and the tolerance.

## 5. What the investigation has to establish

1. Which examples of `docs/user/VQL-QUERY-EXAMPLES.md`, which tests and which
   saved queries change outcome if the default for `>=` and `<=` becomes 0.
2. Whether a targeting predicate is affected. The glossary (3.8) restricts it
   to the tree's structure, and a quantifier is refused there, so the expected
   answer is no.
3. How a free-text translator would map the words "at least", "about" and
   "roughly" to operators and tolerances.
   `docs/scratch/FREE-TEXT-QUERY-TRANSLATOR.md` records that idea, and its
   mapping depends on what is ruled here.

## 6. Open decisions

None is ruled. `QTOL-D-4` can be combined with any option of the other three.

### QTOL-D-1 — the default tolerance of `>=` and `<=` in the register — OPEN

- **A) Keep 0.1.** No behaviour changes. The outcome keeps the paper's reading,
  "at least about".
- **B) 0 under exact evaluation.** "At least half" then means at least half. A
  query that wants the margin states it, as in `Q[>=]^{1/2}[0.1]`. Existing
  queries that relied on the margin change outcome. This waits on the engine
  plan's `DT-D-1`.

### QTOL-D-2 — the default tolerance of `~` — OPEN

- **A) Keep 0.1.** "About half" needs a width under any evaluation.
- **B) Require the query to state it.** A `~` query with no bracket is refused.

### QTOL-D-3 — a third outcome — OPEN

- **A) Two outcomes, as today.** Satisfied or not satisfied.
- **B) Three outcomes.** "Satisfied only within tolerance" is reported apart
  from "satisfied" when the proportion misses the bare fraction and falls
  inside the margin. This changes the response's shape and the pane.

### QTOL-D-4 — the wording — OPEN

- **A) Leave the wording.** The documentation goes on reading `>=` as "at
  least" and explaining the margin in its own section, as §3 quotes. The pane
  goes on showing the badge with no mention of a tolerance.
- **B) Reword to the paper's reading.** Every narrative for a `>=` or `<=`
  query with a tolerance above 0 reads "at least about half", or "roughly at
  least half". No behaviour changes. The ten-leaf query of §2 is then worded
  "do roughly at least half of the leaves exceed 2 million?", and "satisfied"
  at 0.4 agrees with the question.

## 7. ADR alignment

Read when the plan is elevated. The records known to bear on it: ADR-028
(query evaluation), ADR-038 (the response shape, if `QTOL-D-3` chooses B),
ADR-040 (the analysis read contract, which covers a screening query), ADR-035
(what a refusal may repeat, if `QTOL-D-2` chooses B) and ADR-020 (the pin bump,
if `QTOL-D-1` chooses B).

## 8. Terminology impact

`docs/user/TERMINOLOGY.md` has no entry for a quantifier or a tolerance. No
entry is made stale. Whether the glossary gains one is decided when the plan is
elevated.

## 9. File inventory

Not yet written.

## 10. Verification plan

Not yet written. It will pin the outcome of the ten-leaf case of §2 under the
ruled default, with the tolerance stated and with it absent.
