# The query language, and a small language model that translates into it

**Status: exploratory scratch. Not a plan, not a decision record, not a
decision.** It records the review's verdict on giving Risquanter Register a
query language of its own, the idea of a small language model that translates a
free-text question into that language, the review's comparison of that
language with SQL as the model's target, and what an investigation would have
to establish. Nothing in it is ruled or tested. Statements marked *(my
judgement)* are the review's inference, not something a source states.

**State read:** the register pins vql-engine 0.23.0 (`build.sbt`:
`val vqlEngineVersion  = "0.23.0"`). The engine's source is at 0.24.0, which
its `docs/STRATEGY-answer-set-queries.md` calls "vql-engine 0.24.0
(unreleased)".

The glossary, `docs/user/TERMINOLOGY.md`, calls a query over a tree a screening
query (4.5). It has no entry for a language model, a translator, an answer set
or a candidate. Each is defined where it first appears.

---

## 1. The idea

A security officer types a question in ordinary words, such as "do most of our
cyber risks exceed five million in a bad year?". A **language model** is a
program trained on text to produce text. A small one, trained for this one job,
turns the question into a screening query. Risquanter Register then parses and
evaluates the query as it does any other.

The claim behind the idea: the register's query language suits this better than
SQL or Datalog would. That claim rests on a prior one, that the register should
have a language of its own at all. Section 2 examines the prior claim and
section 3 the comparison.

The engine has adopted the idea as its direction. Its
`docs/STRATEGY-answer-set-queries.md` §4.3: "The mid-term goal is a small
language model that turns a user's sentence into a formula, and a formula or a
plan step back into a sentence."

## 2. Whether a language of its own was the right choice

### 2.1 What the engine can do

**In the register now, at 0.23.0:**

- Boolean screening queries: a range, a scope and a proportional quantifier
  (`~`, `>=` or `<=`, a ratio k/n, and a tolerance that is 0.1 unless the query
  states one).
- Typed binding against the catalog the register declares. A mismatch is a
  typed refusal.
- `satisfyingSet`: every node that satisfies a formula with one free variable
  and no quantifier. Mitigation targeting uses it.
- Answer variables, parsed and validated, and tested one tuple per call. No
  answer set is returned, and the register refuses such a query.

**Added in 0.24.0, not yet in the register:**

- A verdict is judged on the two counts in exact arithmetic
  (`Quantifier.acceptsCount`). This fixes two defects present in the register
  at 0.23.0. The engine's changelog: "at least 4/5" with tolerance 0.1 "was not
  satisfied by 7 of 10", and "at most 1/3" with tolerance 0 "was not satisfied
  by a share of exactly 1/3".
- A number and a quoted literal are different values. `42` and `"42"` no
  longer bind to the same sort.
- A printed formula parses back to the same formula, so each formula has one
  written form.
- Bounded input: at most 42 commas in a text, at most 64 characters in a token,
  at most 4 answer variables in a query, and bounded lists in a refusal.
- `EvaluationMode` is `Exact` or `Sampled`, and `evaluateTyped` has no
  defaults.

**Planned in the engine:** a dispatcher call that lists a predicate's values
(`docs/PLAN-predicate-satisfying-set.md`), queries that return an answer set
(`docs/PLAN-answer-set-enumeration.md`), the default tolerance
(`docs/PLAN-default-tolerance.md`), no default parameters, and the position a
refusal points at. An **answer set** is the set of values for which a "which"
question is satisfied.

### 2.2 The verdict

A language of its own was a reasonable choice for the register. Four points
carry it.

1. **The translator changes what the syntax is for.** The engine's strategy
   §4.3 states the design rule: "A model can repair a refusal. It cannot repair
   a wrong answer that carries no signal." Its ruling `ASE-D-6` applies it: a
   query that returns an answer set must name the kind of each answer variable
   in its range, as in `portfolio(y)`, or it is refused with a refusal naming
   the variable. The syntax is then the checked form between a sentence and an
   answer, and no longer what an analyst types.
2. **Owning the grammar lets the input be bounded exactly.** 0.24.0 fixed a
   limit for commas, token length, answer variables and the size of a refusal.
   Accepting SQL from users would need a read-only subset the register cuts and
   polices, which is a separate language in all but name. *(my judgement)*
3. **One written form per formula.** The printer's round trip lets a formula be
   shown back to the person and used as a training target.
4. **Figures are computed on demand.** `p95(x, m)` costs one valuation of the
   tree per selection. The engine's dispatcher asks the register for one atom
   at a time, so a figure is computed only when a query needs it. A relational
   engine expects facts stored as rows, so SQL would need a table function or
   figures computed in advance for every selection. *(my judgement)*

Two things weigh against it.

- **The paper's sampling is unused.** The register evaluates every node
  exactly. Of the vague semantics, the tolerance as the width of a word such as
  "about half" is the part used.
- **"Which" has to be built.** In SQL, `GROUP BY … HAVING` returns "which
  portfolios" with no further work. The engine is designing it: rules for where
  candidates come from, a listing call, a limit on candidates, and false
  answers under sampling (`ASE-D-7` to `ASE-D-9` of
  `docs/PLAN-answer-set-enumeration.md`). The strategy document's cost table
  falls from 49 dispatcher calls to 3, which is the engine working out index
  lookup for itself. This is where the cost of a separate language
  concentrates. The engine plan carries a task to compare its design with how
  SQL databases evaluate `GROUP BY` (§3.5 of that plan).

The verdict stops holding if the questions the product must answer become
mostly "how much" and grouping questions. The relational model fits those
better.

## 3. A translator's target: this language or SQL

### 3.1 The principle

A small model's error rate on a translation task rises with the number of
independent choices the output requires. It falls with how much of the target
the model met in pretraining. It falls further when the system checks the
output and says what is wrong.

### 3.2 One question in both targets

The question: "Do at least two thirds of the leaves under Cyber exceed 5
million at the 95th percentile, before mitigation?"

In the register's language:

```
Q[>=]^{2/3}[0] x (leaf_descendant_of(x, node_named("Cyber")), gt_loss(p95(x, "inherent"), 5000000))
```

The model fills nine slots: operator, ratio, tolerance, range predicate, node
reference, scope predicate, figure, selection and threshold. Each comes from a
short closed list or from a literal in the question. The whole vocabulary is in
`modules/common/src/main/scala/com/risquanter/register/common/FolSymbols.scala`:
13 predicates, 5 functions, 2 constants and 8 sorts.

In SQL, in the Postgres dialect, against a schema invented for this example.
The register has no relational schema of trees.

```sql
SELECT COUNT(*) > 0
   AND 3 * COUNT(*) FILTER (WHERE f.p95 > 5000000) >= 2 * COUNT(*)
FROM   node p
JOIN   ancestry a ON a.ancestor_id = p.id
JOIN   node l     ON l.id = a.descendant_id AND l.kind = 'leaf'
JOIN   figure f   ON f.node_id = l.id AND f.selection = 'inherent'
WHERE  p.name = 'Cyber';
```

The model also chooses tables, join keys and aliases. It rewrites the ratio as
integer arithmetic, and adds the guard against an empty range that the paper's
Definition 2 requires ("S ≠ ∅"). It also has to write the dialect.

### 3.3 The factors

- **Pretraining.** SQL wins: a model has met a great deal of it, and none of
  this language. A small grammar and grammar-constrained decoding narrow the
  gap. Constrained decoding restricts each output token to what the grammar
  allows, so every output parses in either language.
- **Size of the output space.** This language wins. The printer gives one
  canonical form per formula. SQL has many equivalent forms, which makes
  training labels noisy and exact-match scoring weak.
- **Linking words to the data.** Both must resolve names such as "Cyber". SQL
  also links words to tables and columns.
- **Feedback.** This language wins. A model that drops the kind atom from
  "which portfolios…" is refused under `ASE-D-6` with a refusal naming `y`. SQL
  returns the leaves beside the portfolios and says nothing. The engine's
  strategy §3.3 shows that case.
- **Training data.** Both would use generated pairs of question and query.
  This language is cheaper: enumerate formulas from the catalog, print them
  canonically, evaluate them on test trees for their answers, then write the
  question for each.
- **Questions out of scope.** This language cannot state a sum of percentiles,
  so the translator must refuse it. A SQL model writes `SUM(p95)`, which the
  glossary rules out (Part 7: "You combine losses, not curves").
- **Where SQL wins otherwise.** "Which" and "how much" work in SQL today.
  Free-text questions are mostly "which" and "how much", so a translator into
  this language depends on answers it does not give yet.
  `docs/scratch/QUERY-ANSWER-KINDS.md` lists them.

### 3.4 The review's judgement

For a small model trained for this job, this language is the better target. For
a general model used without training, SQL starts ahead on syntax only. *(my
judgement)* Section 4.1 is the experiment that tests it.

## 4. What an investigation has to establish

### 4.1 The comparison with SQL and Datalog

Section 3 is a comparison, and it has not been measured. To test it: take one
set of questions, write the target in each language, and measure how often a
model of the same size produces a correct one, with and without training on
pairs.

### 4.2 Training data

- Generating queries from the grammar, then writing the question for each. The
  engine prints a formula in a form that parses back, as of `vql-engine`
  0.24.0 (its `CHANGELOG.md`), so a generated query has one written
  form.
- How the questions are written: by hand, by a larger model, or by templates.
  Each has a different cost and a different risk that the small model learns
  the template and not the language.
- How many pairs. Unknown until a first experiment.

### 4.3 Names

A query names a node by identifier or through `node_named`. A person names it
by its display name, often loosely: "the cyber portfolio". The translator needs
the tree's names as input, or a separate step that resolves a phrase to a node.
A phrase that matches two nodes needs a rule.

### 4.4 Constraining the output

A model's output can be restricted, token by token, to strings a grammar
accepts. With a grammar this small, every output would then parse. What is left
to go wrong is meaning: a query that parses, binds and asks something else.

### 4.5 The repair loop

When binding refuses a query, the refusal carries typed fields
(`QueryProblem`). To establish: whether feeding the refusal back improves the
second attempt, and how many attempts are allowed before the person is asked to
rephrase.

### 4.6 Showing the translation

A translation that parses and asks the wrong question is the failure that
matters, because nothing refuses it. Showing the query beside the answer, with
a reading of it in plain words, lets the person catch it. The engine's printer
supplies the query text. A plain-words reading of a query does not exist today.
The engine's strategy §4.3 maps each part of a sentence to one part of the
formula, which is the starting point for such a reading.

### 4.7 Vague words and tolerance

"Most", "about" and "roughly" map to an operator and a tolerance.
`docs/dev/plans/PLAN-QTOL-QUANTIFIER-TOLERANCE.md` investigates what "at least
half" should mean when no tolerance is stated. The mapping here follows what is
ruled there.

### 4.8 Where the model runs, and what it sees

- The question and the tree's node names go to the model. Node names are a
  workspace's own data. A model inside the server keeps them in the process. A
  model reached over a network sends them out, and the threat models gain a
  data flow.
- The translator's output is text that reaches the query parser. ADR-029
  treats query text as user input at a parser boundary. The translated query
  is parsed and bound like a typed one, so it gains no rights a typed query
  lacks.
- Model weights are a dependency. ADR-020's rules on pinning, publisher trust
  and verification apply to them, and say nothing about weights today.
- The server is a GraalVM native image. Whether a model can run inside it, or
  needs a process of its own, is to be established.

### 4.9 Measuring it

A fixed set of questions with known correct queries, kept apart from the
training pairs. Two figures: how often the translation is exactly right, and
how often it returns the right answer on a test tree while being written
differently.

## 5. Open questions

1. Does the comparison of section 3 hold when measured?
2. Which answers of `QUERY-ANSWER-KINDS.md` must exist before a translator is
   useful?
3. A model trained for this, or a general model with the grammar as a
   constraint and a few examples?
4. In the server's process, beside it, or outside the deployment?
5. Who confirms a translation before its answer is trusted?
6. Does the engine's comparison with SQL's `GROUP BY` change what an answer set
   costs, and with it whether "which" questions stay a weakness of section 2.2?

---

## Appendix — Questions to expect after a talk

Short answers, for speaking. They describe the register at engine 0.23.0.

**Before a demonstration.** The two verdict defects of 2.1 are present at
0.23.0. Seven of ten against `Q[>=]^{4/5}` reads as not satisfied, and exactly
one third against `Q[<=]^{1/3}[0]` reads as not satisfied. Avoid both
boundaries until the register adopts 0.24.0.

**Why a query language of its own instead of SQL?**
The questions count things over a tree whose figures are computed on demand.
"Do at least two thirds of the leaves under Cyber exceed 5 million?" is one
line here and a four-way join in SQL. The language is read-only, its vocabulary
is the 13 predicates and 5 functions Risquanter Register declares, and every
query is type-checked before it runs. The price is that query evaluation is
built here. "Which" questions are the current example.

**What is a vague quantifier?**
A quantifier that states a proportion, such as "at least two thirds" or "about
half", instead of "all" or "some". It comes from Fermüller, Hofer and Ortiz,
"Querying with Vague Quantifiers Using Probabilistic Semantics". It carries a
tolerance, 0.1 unless the query states another.

**Why did four of ten count as "at least half"?**
The tolerance. `Q[>=]^{1/2}` is satisfied from 0.5 − 0.1 = 0.4. Read it as
"roughly at least half", and write `[0]` for the strict form. Whether the
default should change when every node is checked is an open engine decision.

**Is the answer fuzzy or probabilistic?**
The verdict is not: every node is checked and counted exactly. The figures it
compares come from the Monte Carlo simulation, 10,000 trials by default. The
engine also supports the paper's sampling of the range, which the register
does not use, because a check only reads figures already cached.

**Can I ask "which portfolios…"?**
Not yet. The language has answer variables and the register refuses them. The
engine has a plan for answer sets, with one rule ruled: the query states the
kind of thing wanted, such as `portfolio(y)`, or it is refused.

**Can I ask "which controls reduce our loss?"**
Not yet. `p95(x, m)` asks what one control is worth. Listing controls is the
gap ranked most important.

**Can I get totals or averages?**
No. Percentiles do not add, and the tree already combines losses trial by
trial, so a portfolio is the correct total.

**Can I ask "improves by at least a million"?**
Not today. The grammar has `+`, `−`, `*` and `/`, and Risquanter Register
declares no arithmetic function. Whether catalog work alone closes the gap is
untested.

**Is it safe to accept query text from users?**
It is input to a parser (ADR-029). It is read-only, nothing is built by
interpolation, and from 0.24.0 its size is bounded. A refusal carries typed
fields and never the engine's own text.

**Does it scale?**
A tree holds at most 10,000 nodes, and each check reads cached figures. A
question over mitigations costs one valuation of the tree per mitigation,
which is where sampling could pay off.

**Will analysts write this syntax?**
The plan is a small language model that translates a sentence into a formula
and back. The formula is shown beside the answer with a plain reading.

**Why train a small model instead of having a large one write SQL?**
Fewer choices per answer, one written form per formula, and a wrong formula is
usually refused with a reason the model can act on. SQL's advantage is
pretraining. The comparison is not measured yet.

**What if the model mistranslates?**
A formula that does not fit is refused and retried. A formula that fits but
asks something else is the real risk, so it is shown back in plain words.

**Where would the model run?**
Open. Inside the server keeps a workspace's node names in the process. Over a
network adds a data flow. Weights fall under the supply-chain rules.

**Why not Datalog or Prolog?**
The engine holds no rules. Facts come from the register, so matching a goal is
a lookup and needs no search through rules. Tree depth is a primitive written
in the host language, `descendant_of`.

**Is the engine tied to risk?**
No. A consumer supplies its catalog and dispatcher. Asset and assurance
questions are planned as catalog declarations.

**Does mitigation targeting use the same language?**
Yes, a restricted part: no quantifier, structural predicates, and nodes named
by `node_id`, so a rename cannot move a scope.
