# PLAN-QTOL-QUANTIFIER-TOLERANCE

Plan code `QTOL`. Decisions in this document are labelled `QTOL-D-<n>`.

**Status.** Written 2026-12-02 at version 0.28.5 as a stub for an
investigation. It is not implementation-grade: it holds no signature, no
decision in it is ruled, and there is no inventory document. It authorizes
nothing. It is elevated to an implementation-grade plan when the user rules the
decisions in §4, and the user then creates
`docs/dev/plans/PLAN-QTOL-QUANTIFIER-TOLERANCE-INVENTORY.md`.

## 1. What this plan is for

A screening query that asks "at least half" can be answered "satisfied" when
four members in ten match. A reader who counts four in ten expects "not
satisfied". This plan investigates what Risquanter Register should do about
that, in the engine's behaviour, in the answer it returns, and in the words the
documentation and the query pane use.

## 2. The current understanding

### 2.1 The quantifier and its tolerance

A screening query has the form `Q[op]^{k/n} x (R(x), φ(x))`. `R` is the range,
the formula that picks the members to count over. `φ` is the scope, the
condition counted. `Q[op]^{k/n}` is the quantifier. It compares the proportion
of members that satisfy `φ` with the fraction `k/n`. The operator `op` is `>=`,
`<=` or `~`.

Every quantifier carries a **tolerance**, written `ε`. It widens the comparison.
The engine is the first-party library `vql-engine`, read from its sibling
checkout `/home/danago/projects/vague-quantifier-logic`. Its
`core/src/main/scala/vql/quantifier/Quantifier.scala` states the three rules:

```scala
/** Approximately k/n (Q[~#]) - "about k/n"            Satisfied when: |prop - k/n| ≤ ε   */
/** At least about k/n (Q[≥]) - "at least about k/n"   Satisfied when: prop ≥ k/n - ε     */
/** At most about k/n (Q[≤]) - "at most about k/n"     Satisfied when: prop ≤ k/n + ε     */
```

The same file gives the default:

```scala
/** The tolerance `ε` a quantifier carries when its text states none. */
val DefaultTolerance: Double = 0.1
```

The value 0.1 is chosen by the engine. A query states its own tolerance in a
bracket after the fraction, as in `Q[>=]^{1/2}[0]`. The parser,
`core/src/main/scala/vql/parser/VagueQueryParser.scala`, applies the default to
all three operators when the bracket is absent:

```scala
// Optional tolerance [ε]
val (tolerance, afterTol) = afterBrace match
  …
    (Quantifier.DefaultTolerance, afterBrace)
```

### 2.2 The two jobs one tolerance does

The tolerance stands for two different things.

- **A margin for sampling.** The engine can check a sample of the range
  in place of every member. A proportion measured on a sample may differ from
  the true one, so the comparison allows a margin.
- **The width of a vague word.** "About half" has no meaning without a width.
  The paper the engine implements names the `>=` operator "at least about k/n",
  so it reads `>=` as vague too.

Risquanter Register never samples. From
`modules/server/src/main/scala/com/risquanter/register/services/QueryServiceLive.scala`:

```scala
VagueSemantics.evaluateTyped(
  query = parsed,
  folModel = folModel,
  answerTuple = Map.empty,
  samplingParams = SamplingParams.exact,
  hdrConfig = HDRConfig.default
)
```

So in the register the first job does not arise. The proportion in every answer
is the true one. Only the second job is left.

### 2.3 The behaviour, worked through

A tree has ten leaves. Four have a 95th-percentile loss above 2 million. The
query asks whether at least half of the leaves do, and states no tolerance.

```
proportion          = 4 / 10       = 0.4
threshold           = 1 / 2        = 0.5
tolerance (default)                = 0.1
rule                : 0.4 ≥ 0.5 − 0.1   →   satisfied
```

With `[0]` the rule is `0.4 ≥ 0.5`, and the answer is "not satisfied". The
answer already carries the proportion and the counts beside the outcome. From
`modules/common/src/main/scala/com/risquanter/register/http/responses/QueryResponse.scala`:

```scala
final case class QueryResponse(
  satisfied: Boolean,
  proportion: Double,
  rangeSize: Int,
  sampleSize: Int,
  satisfyingCount: Int,
  matches: List[QueryMatch],
  queryEcho: String
)
```

So the figure 0.4 is visible. The outcome word is what misleads.

### 2.4 A second default inside the engine

The engine has a second family of quantifier classes in
`core/src/main/scala/vql/quantifier/VagueQuantifier.scala`. There
`AtLeast(threshold: Double, tolerance: Double = 0.0)` and `AtMost` default to
0, and print "at least about" only when the tolerance is above 0. The parsed
path of §2.1 defaults to 0.1. The two defaults disagree. That belongs to the
`vague-quantifier-logic` repository and is noted here once.

### 2.5 How the documentation and the pane word it today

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

Not yet done: going through each example of that document to find which
verdicts change under each option of §4.

## 3. What the investigation has to establish

1. Which documented examples, tests and saved queries change outcome if the
   default for `>=` and `<=` becomes 0.
2. Whether the default can change in the register alone, or needs a
   `vql-engine` release. The quantifier's constructors are closed to the
   engine's package, so the register cannot rebuild a parsed quantifier with
   another tolerance without an engine entry point for it.
3. Whether a targeting predicate is affected. The glossary (3.8) restricts it
   to the tree's structure, and a quantifier is refused there, so the expected
   answer is no.
4. How a free-text translator would map the words "at least", "about" and
   "roughly" to operators and tolerances. `docs/scratch/FREE-TEXT-QUERY-TRANSLATOR.md`
   records that idea, and its mapping depends on what is ruled here.
5. What a population evaluated by sampling would need, should one ever exist.
   A default of 0 under exact evaluation must leave that case expressible.

## 4. Open decisions

None is ruled. `QTOL-D-4` can be combined with any option of the other three.

### QTOL-D-1 — the default tolerance of `>=` and `<=` — OPEN

- **A) Keep 0.1.** No behaviour changes. The outcome keeps the paper's reading,
  "at least about".
- **B) Default to 0 when evaluation is exact.** "At least half" then means at
  least half. A query that wants the margin states it, as in
  `Q[>=]^{1/2}[0.1]`. Existing queries that relied on the margin change
  outcome.

### QTOL-D-2 — the default tolerance of `~` — OPEN

- **A) Keep 0.1.** "About half" needs a width under any evaluation.
- **B) Require the query to state it.** No default width is assumed, and a `~`
  query with no bracket is refused.

### QTOL-D-3 — a third outcome — OPEN

- **A) Two outcomes, as today.** Satisfied or not satisfied.
- **B) Three outcomes.** "Satisfied only within tolerance" is reported apart
  from "satisfied" when the proportion misses the bare fraction and falls
  inside the margin. This changes the response's shape and the pane.

### QTOL-D-4 — the wording — OPEN

- **A) Leave the wording.** The documentation goes on reading `>=` as "at
  least" and explaining the margin in its own section, as §2.5 quotes. The
  pane goes on showing the badge with no mention of a tolerance.
- **B) Reword to the paper's reading.** Every narrative for a `>=` or `<=`
  query with a tolerance above 0 reads "at least about half", or "roughly at
  least half". No behaviour changes. The ten-leaf query of §2.3 is then worded
  "do roughly at least half of the leaves exceed 2 million?", and "satisfied"
  at 0.4 agrees with the question.

## 5. ADR alignment

Read when the plan is elevated. The records known to bear on it: ADR-028
(query evaluation), ADR-038 (the response shape, if `QTOL-D-3` chooses B),
ADR-040 (the analysis read contract, which covers a screening query), ADR-035
(what a refusal may repeat, if `QTOL-D-2` chooses B) and ADR-020 (if the
engine is released for `QTOL-D-1`).

## 6. Terminology impact

`docs/user/TERMINOLOGY.md` has no entry for a quantifier or a tolerance. No
entry is made stale. Whether the glossary gains one is decided when the plan is
elevated.

## 7. File inventory

Not yet written.

## 8. Verification plan

Not yet written. It will pin the outcome of the ten-leaf case of §2.3 under the
ruled default, with the tolerance stated and with it absent.
