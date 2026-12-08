# What a screening query can answer, and four answers it cannot give yet

**Status: exploratory scratch. Not a plan, not a decision record, not a
decision.** It records four kinds of answer the query language does not give
today, what each would look like, and what to investigate for each. The
function and predicate names in the examples that do not exist today are marked
as invented.

The glossary, `docs/user/TERMINOLOGY.md`, calls a query over a tree a screening
query (4.5). It has no entry for a range, a scope, an answer variable or a
sort. Each is defined where it first appears.

---

## 1. What a query answers today

A screening query has the form `Q[op]^{k/n} x (R(x), φ(x))`. The **range** `R`
picks the members to count over. The **scope** `φ` is the condition counted.
The answer is satisfied or not, the proportion, the counts, and the list of
members that matched. The query pane marks those members on the chart.

So today a query answers "is it true that", and lists nodes.

## 2. The four gaps

### 2.1 Matches of other kinds — especially important

**The question.** "Which controls lower Enterprise's 95th-percentile loss?" The
answer is a list of mitigations. Today a query lists nodes only.

**Why this one matters most.** A decision about security spending is a choice
among controls. A list of nodes says where the loss is. A list of controls
says what to do about it.

**What exists already.** The engine is the first-party library `vql-engine`,
read from its sibling checkout `/home/danago/projects/vague-quantifier-logic`.
Its `core/src/main/scala/vql/semantics/VagueSemantics.scala` has an entry point
that returns every value of one variable that makes a formula true:

```scala
def satisfyingSet(
  formula: Formula[FOL],
  variable: VariableText,
  folModel: FolModel,
): Either[QueryError, Set[Value]]
```

Its documentation says the variable's "inferred sort must be a domain type". A
**sort** is a kind of thing a variable can range over. The register's knowledge
base has a mitigation sort: the glossary (4.5) writes `p95(x, m)` under
`∃m : mitigation`. The register calls `satisfyingSet` today for targeting
predicates, over nodes.

So the question above may already be within the engine's reach, as the
satisfying set of a formula with `m` free, in the shape
`lt_loss(p95(node_id("…"), m), p95(node_id("…"), "inherent"))`. `lt_loss` is
an invented name for a comparison that may exist under another spelling.

**To investigate.**

- Whether `satisfyingSet` accepts a variable of the mitigation sort against
  the register's knowledge base as built today.
- Whether a quantified query can already count over mitigations, as in "at
  least half of the controls lower Enterprise's loss", and what its match list
  holds then.
- The simulations it needs. One valuation of the tree per mitigation.
  `docs/scratch/MITIGATION-ROI.md` section 10 calls a query whose needed
  simulations are known before evaluation "Regime 1", and this one is: the
  selections are the tree's mitigations, known beforehand.
- The request and the response. A formula with one free variable is not the
  quantified form the query endpoint takes. The response lists nodes by type:
  `QueryResponse.matches` is a `List[QueryMatch]`, and
  `QueryMatch(nodeId: NodeId, cappedMeanLoss: NonNegativeLong)` holds a node
  identifier and a loss figure
  (`modules/common/src/main/scala/com/risquanter/register/http/responses/QueryResponse.scala`).
  A list of controls needs another shape. ADR-038 and ADR-040 bear on it.
- What the pane shows for a list of controls. The chart draws nodes.

### 2.2 Answer variables

**The question.** "Which portfolios have two thirds of their leaves above 5
million?" The answer is a list of portfolios. Today the query must name one
portfolio and ask yes or no.

**What exists already.** The language has this, and the paper the engine
implements defines it. The engine's `docs/VagueQuantifiers.md`:

> - **Unary query**: One answer variable → returns satisfying tuples
>   - `Q[~]^{1/2} x (capital(x, y), large(x))(y)`

The trailing `(y)` is the **answer variable**: the query is evaluated for each
value of `y`, and the values that satisfy it are the answer.

The engine parses and validates the `(y)`. It evaluates one given value of
`y`, the answer tuple. It does not go through the candidate values:
`VagueSemantics.evaluateTyped` takes `answerTuple: Map[VariableText, Value]`
as an input, and no entry point returns a set of tuples. The register passes
`answerTuple = Map.empty` and refuses a query that names an answer variable
with `QueryProblem.AnswerVariablesNotSupported`.

So the gap is the loop over candidate values. The language and the paper's
semantics need no change. `docs/dev/plans/PLAN-QAV-QUERY-ANSWER-VARIABLES.md`
holds the design and its three open decisions, `QAV-D-1` to `QAV-D-3`.

**To investigate.** Nothing beyond that plan. Its `QAV-D-1`, where the loop
runs, is close to 2.1: a loop in the register over a sort's values is the
same work whether the values are portfolios or mitigations.

This is the gap where a language of its own costs most. SQL returns "which"
through `GROUP BY … HAVING`, and the engine designs candidates, a listing call
and limits itself. `docs/PLAN-answer-set-enumeration.md` §3.5 in the
`vague-quantifier-logic` repository holds the task of comparing that design
with how SQL databases evaluate `GROUP BY`.
`docs/scratch/FREE-TEXT-QUERY-TRANSLATOR.md` §2.2 records the verdict.

### 2.3 Arithmetic on figures

**The question.** "Which leaves does the insurance improve by at least 1
million?" This needs a difference of two figures:

```
gt_loss(minus(p95(x, "inherent"), p95(x, m)), 1000000)
```

`minus` is an invented name. Today a query can compare one figure with a
constant.

**What exists already.** The engine's term grammar has infix arithmetic. Its
`docs/PLAN-printer-round-trip.md` §1 quotes the six levels of `TermParser`:
`::`, `+`, `-`, `*`, `/` and `^`. Its `docs/PLAN-parse-depth-bound.md` §4.2
names "An infix relation atom such as `x < y`". So
`p95(x, "inherent") - p95(x, m)` may already parse, as an application of a
function named `-`. What is then missing is in the register: a function of
that name in the knowledge base's catalog, with its types, and a dispatcher
entry that computes it.

The engine's name types allow such a function. `lexer/TokenText.scala` says of
`admitsFunction`: "Whether `name` is a word, a decimal, or one of `+`, `-`,
`*`, `/`, `^`, `::`." The catalog keys a function by `SymbolName`, which
requires only a non-empty string (`vql/id/Identifiers.scala`). The same file
of token texts lists the predicate operators, among them equality, less-than
and less-or-equal, so two figures may already be comparable with `<`. Neither
was run against the register's catalog.

**To investigate.**

- Whether the infix forms above parse and bind against the register's
  catalog, so that no grammar change is needed.
- Which operations. A difference and a ratio cover "improves by at least" and
  "cuts by half".
- The types. A difference of two losses is a loss only when it is not
  negative. A ratio of two losses is a plain number.
- Whether two figures can be compared with each other today, without
  arithmetic. If not, that is the smaller first step.
- The regime. `docs/scratch/MITIGATION-ROI.md` section 10 gives as its third
  fact that "the language has no symbol that turns a loss back into a node
  identity or a mitigation selection". Arithmetic from losses to losses keeps
  that true.

### 2.4 A sum or a mean over the matches

**The question.** "What is the total average annual loss of the leaves no
mitigation reaches?" The answer is a number, such as 1.4 million, in place of
yes or no.

**To investigate.**

- Which figures may be summed. The glossary, Part 7: "You combine losses, not
  curves." A mean loss adds across independent leaves. A percentile does not:
  the 95th percentile of a portfolio is not the sum of its leaves' 95th
  percentiles. A sum of percentiles would return a number with no meaning.
- Whether the right answer is a valuation in place of a sum. The correct total
  for a set of leaves is their losses combined trial by trial, read as one
  figure. That is what a portfolio already is.
- The response. A number is a third shape of answer beside yes-or-no and a
  list.

## 3. How much each gap matters for security decisions

This is the review's judgement, recorded as given.

For CISO decision work, the last two of the review's list are real gaps: answer
variables (2.2) and matches of other kinds (2.1). A CISO asks "which", and the
language answers "is it true that". Arithmetic (2.3) is a moderate gap, because
"cuts the risk by half" is a common criterion.

Sums (2.4) are mostly a comparison with general-purpose languages. The tree
already aggregates correctly, and a sum of percentiles is not meaningful
(TERMINOLOGY.md Part 7: "You combine losses, not curves").

## 4. A related figure a query cannot return

The return on a set of controls is a computed number.
`docs/scratch/KNOWLEDGE-BASE-FOR-ASSURANCE-QUERIES.md`, under "Question 2",
serves it in two steps: a formula picks the set, and the valuation computes the
figure. Its last paragraph notes that a function `rosi(x, m)` in the catalog
would make selecting by return a query. That function is a case of 2.3, and
picking the set of controls is a case of 2.1.

A fifth limit sits beside these four. A figure's second argument names one
selection: `inherent`, `residual`, or one mitigation. No term names a chosen
set of several mitigations, as in "the loss of `x` under `a` and `b`
together". Three prompt files in the engine's `docs/` folder ask for
feasibility studies on this ground: `PROMPT-SET-VALUED-ARGUMENT-TERM.md`,
`PROMPT-SORT-POLYMORPHIC-IDENTITY-AND-LIST-SELECTION.md` and
`PROMPT-EFFECTFUL-EVALUATION-DISPATCH.md`. Each was written at engine version
0.17.0. Whether any was carried out is not established here.

## 5. Where each gap is planned

One pair of plans exists for this ground, and it covers 2.2 only.
`docs/dev/plans/PLAN-QAV-QUERY-ANSWER-VARIABLES.md` holds the register's side.
`docs/PLAN-answer-set-enumeration.md` in the `vague-quantifier-logic`
repository holds the engine's side. The pair rests on the engine's statement,
in its `docs/VagueQuantifiers.md`, that a unary query "returns satisfying
tuples", and on the finding that the engine evaluates one tuple and returns no
set.

Part of the investigation is to decide, for each of the other three gaps,
whether it is folded into that plan or gets a plan of its own. What bears on
each:

- **2.1, matches of other kinds.** It shares the loop over a sort's values
  with 2.2, and the response shape with `QAV-D-2`. Both argue for one plan. It
  differs in the entry point (`satisfyingSet` in place of a quantified query)
  and in what the pane shows.
- **2.3, arithmetic.** It adds functions to the knowledge base's catalog and
  changes no response. It shares nothing with the answer-variable loop.
- **2.4, a sum or a mean.** It adds a third response shape, and it is not yet
  settled that it is wanted (question 5 below).

## 6. Open questions

1. For each of 2.1, 2.3 and 2.4: folded into
   `PLAN-QAV-QUERY-ANSWER-VARIABLES.md`, or a plan of its own?
2. Is 2.1 served by `satisfyingSet` as it stands, or does the knowledge base
   need a change?
3. Are 2.1 and 2.2 one feature, a list of values of any sort, or two?
4. Which arithmetic, and with which types?
5. Is 2.4 wanted at all, or is "value this set of nodes together" the feature?
6. What does the pane show for an answer that is not a list of nodes?
