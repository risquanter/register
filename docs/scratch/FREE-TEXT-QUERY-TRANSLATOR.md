# A small language model that turns a free-text question into a screening query

**Status: exploratory scratch. Not a plan, not a decision record, not a
decision.** It records an idea and the review's first assessment of it, and
lists what an investigation would have to establish. Nothing in it is ruled or
tested.

The glossary, `docs/user/TERMINOLOGY.md`, calls a query over a tree a screening
query (4.5). It has no entry for a language model or a translator. Each is
defined where it first appears.

---

## 1. The idea

A security officer types a question in ordinary words, such as "do most of our
cyber risks exceed five million in a bad year?". A **language model** is a
program trained on text to produce text. A small one, trained for this one job,
turns the question into a screening query. Risquanter Register then parses and
evaluates the query as it does any other.

The claim behind the idea: the register's query language suits this better than
SQL or Datalog would.

## 2. The first assessment

This is the review's judgement, recorded as given. The claim is sound, with one
condition.

**For.**

- **A small closed vocabulary.** About a dozen predicates, three functions and
  two constants.
- **Cheap validation.** A wrong translation is refused when the query is bound
  against the knowledge base, with a structured problem the model can use to
  repair its output.
- **No joins and no schema to learn**, unlike SQL.
- **Read-only.** A query cannot change data.
- **The quantifier maps to speech.** "Most", "at least half" and "about a
  third" are what the paper's vague quantifiers model. This is the strongest
  argument for the vague extension, and the `~` operator's tolerance fits it.

**Against.**

- **No public training data.** General models write SQL well because a large
  body of SQL exists. This language needs pairs of question and query made for
  the purpose. A small grammar makes those feasible to generate.
- **The condition.** Free-text questions are mostly "which" and "how much", so
  the translator depends on answers the language does not give yet.
  `docs/scratch/QUERY-ANSWER-KINDS.md` lists them.

## 3. What an investigation has to establish

### 3.1 The comparison with SQL and Datalog

The claim in §1 is a comparison, and it has not been tested. To test it: take
one set of questions, write the target in each language, and measure how often
a model of the same size produces a correct one. The counts in §2 (a dozen
predicates, three functions) are read from the knowledge base first.

### 3.2 Training data

- Generating queries from the grammar, then writing the question for each. The
  engine prints a formula in a form that parses back, as of `vql-engine`
  0.24.0 (`docs/dev/TODO.md` item 72), so a generated query has one written
  form.
- How the questions are written: by hand, by a larger model, or by templates.
  Each has a different cost and a different risk that the small model learns
  the template and not the language.
- How many pairs. Unknown until a first experiment.

### 3.3 Names

A query names a node by identifier or through `node_named`. A person names it
by its display name, often loosely: "the cyber portfolio". The translator needs
the tree's names as input, or a separate step that resolves a phrase to a node.
A phrase that matches two nodes needs a rule.

### 3.4 Constraining the output

A model's output can be restricted, token by token, to strings a grammar
accepts. With a grammar this small, every output would then parse. What is left
to go wrong is meaning: a query that parses, binds and asks something else.

### 3.5 The repair loop

When binding refuses a query, the refusal carries typed fields
(`QueryProblem`). To establish: whether feeding the refusal back improves the
second attempt, and how many attempts are allowed before the person is asked to
rephrase.

### 3.6 Showing the translation

A translation that parses and asks the wrong question is the failure that
matters, because nothing refuses it. Showing the query beside the answer, with
a reading of it in plain words, lets the person catch it. The engine's printer
supplies the query text. A plain-words reading of a query does not exist today.

### 3.7 Vague words and tolerance

"Most", "about" and "roughly" map to an operator and a tolerance.
`docs/dev/plans/PLAN-QTOL-QUANTIFIER-TOLERANCE.md` investigates what "at least
half" should mean when no tolerance is stated. The mapping here follows what is
ruled there.

### 3.8 Where the model runs, and what it sees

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

### 3.9 Measuring it

A fixed set of questions with known correct queries, kept apart from the
training pairs. Two figures: how often the translation is exactly right, and
how often it returns the right answer on a test tree while being written
differently.

## 4. Open questions

1. Does the comparison of 3.1 hold when measured?
2. Which answers of `QUERY-ANSWER-KINDS.md` must exist before a translator is
   useful?
3. A model trained for this, or a general model with the grammar as a
   constraint and a few examples?
4. In the server's process, beside it, or outside the deployment?
5. Who confirms a translation before its answer is trusted?
