# VQL reference

The **Vague Query Language (VQL)** is Risquanter's query language: first-order
logic with proportional quantifiers such as "at least half", following
Fermüller, Hofer & Ortiz, *"Vague Quantifiers in Query Languages"*, FQAS 2017.
This document covers every operator, predicate and quantifier form, with
annotated pairs of queries that pass and fail.

## Before you start

| Requirement | Detail |
|---|---|
| A running stack | The examples assume the stack the [README](../../README.md#try-it) starts: `localhost:18080` serves the app and passes every API call on to the server. It keeps its data in memory, which is enough for every section but [Queries about mitigations](#queries-about-mitigations). |
| A workspace and a tree | You need a workspace key and a tree id. `./examples/demo-simple-curl.sh` prints both. [API guide](API-GUIDE.md), step 1, creates them by hand. |
| Exported variables | `export WS_KEY=<workspaceKey>` and `export TREE_ID=<treeId>`. |
| Running queries in the app | Open `http://localhost:18080/w/<workspaceKey>`, switch to the **Analyze** view, pick the tree on a card, and type queries in the query pane. |
| Running queries through the API | POST the query to the tree's query endpoint, as [API guide](API-GUIDE.md#3-run-a-query), step 3, shows. |
| Reference trees | The examples use two trees: the **simple 4-leaf operational risk tree** (Cyber Breach, Ransomware, Supply Chain Disruption, Regulatory Fine) and the **21-leaf enterprise financial services tree**. The scripts in [`examples/`](../../examples/README.md) build both, and the [API guide](API-GUIDE.md#a-larger-tree) shows the larger one. The section [Queries about mitigations](#queries-about-mitigations) uses a third tree, which carries mitigations and needs the persistent stack. |

---

## Query Structure

Every VQL query has the shape:

```
Q[op]^{p/q} x (range(x), predicate(x))
```

where:
- `op` is `>=` (at least), `<=` (at most), or `~` (approximately)
- `p/q` is the proportion threshold
- `range(x)` restricts the domain (e.g. `leaf(x)`, `portfolio(x)`, `leaf_descendant_of(x, node_named("Name"))`)
- `predicate(x)` is the condition evaluated against the simulation cache

Every quantifier also carries a tolerance, which is 0.1 unless the query states another. `Q[>=]^{1/2}` is therefore satisfied from a proportion of 0.4 up, and not only from 0.5. [The tolerance](#the-tolerance) explains it and shows how to change it.

Query syntax errors are reported at parse time with position information.

Every term of the language:

| Syntax element | Meaning |
|---|---|
| `Q[>=]^{2/3} x (range(x), pred(x))` | True when at least 2/3 of elements in `range` satisfy `pred` |
| `Q[<=]^{1/2} x (range(x), pred(x))` | True when at most 1/2 of elements in `range` satisfy `pred` |
| `Q[~]^{1/2} x (range(x), pred(x))` | True when approximately 1/2 of elements satisfy `pred` (fuzzy) |
| `Q[>=]^{2/3}[0.05] x (…)` | The bracket states the tolerance. Each of the three forms allows that margin around its fraction, and the margin is 0.1 when no bracket is written, so `Q[>=]^{2/3}` is true from a proportion of 0.567 up. `[0]` makes the comparison exact |
| `leaf(x)` | x is a leaf risk node |
| `portfolio(x)` | x is a portfolio node |
| `node_named("Name")` | the one node that has this name; stands wherever a node is expected |
| `node_id("<node id>")` | the one node that has this identifier; stands wherever a node is expected |
| `child_of(x, node_named("Parent Name"))` | x is a direct child of the named node |
| `descendant_of(x, node_named("Name"))` | x is any descendant of the named node |
| `leaf_descendant_of(x, node_named("Name"))` | x is a leaf anywhere under the named node |
| `eq(x, node_named("Name"))` | x is the one node that has this name |
| `eq(x, node_id("<node id>"))` | x is the one node that has this identifier |
| `p95(x, "inherent")`, `p99(x, "inherent")` | P95 / P99 loss value for node x (returns Loss) |
| `lec(x, 1000000, "inherent")` | Exceedance probability at \$1 M for node x (returns Probability) |
| `gt_loss(p95(x, "inherent"), 5000000)` | P95 loss exceeds \$5 M (Loss comparison) |
| `gt_prob(lec(x, 1000000, "inherent"), 0.05)` | Exceedance probability at \$1 M exceeds 5 % (Probability comparison) |
| `"inherent"`, `"residual"` | As the last argument of `p95`, `p99` or `lec`: the figure with no mitigation applied, or with every mitigation applied |
| `exists m . (…)` with `p95(x, m)` | `m` stands for one of the tree's mitigations, and the figure is the one with that mitigation alone |
| `mitigation_named(m, "Name")` | m is the one mitigation that has this name |
| `mitigation_id(m, "<mitigation id>")` | m is the one mitigation that has this identifier |
| `mitigate(x, m)` | x is in the resolved scope of mitigation m |
| `mitigated(x)`, `unmitigated(x)` | x is in the resolved scope of one mitigation or more, or of none |

In the examples below, the simple 4-leaf tree and the 21-leaf enterprise tree produce different outcomes for the same query, illustrating how the quantifier fraction controls stringency.

---

## The mitigation argument

Risquanter can value the same node in more than one way: before any risk
reduction has been applied, or after. The three value functions — `p95`, `p99`
and `lec` — therefore take an extra argument saying which valuation to read.
It is the last argument in every case:

```
p95(x, <mitigation>)
p99(x, <mitigation>)
lec(x, <loss threshold>, <mitigation>)
```

Three things can go in that position:

- `"inherent"` — the node's loss with no mitigation applied. This is the raw
  simulated figure. Inherent risk is the standard term for exposure before
  controls.
- `"residual"` — the node's loss after every mitigation whose scope covers that
  node has been applied. Residual risk is the standard term for what is left
  after controls.
- A mitigation variable introduced by `exists m` — the node's loss after that
  one mitigation alone, which is how you compare mitigations against each other.

The argument is required, not optional. Writing `p95(x)` is rejected before the
query runs, because the function's declared signature takes two arguments. Note
that for `lec` the mitigation argument comes **third**, after the loss
threshold: `lec(x, 2000000, "inherent")`.

The two reference trees carry no mitigations, so `"residual"` would return the
same figures for them, and the examples on those trees use `"inherent"`. The
other two forms are shown in [Queries about mitigations](#queries-about-mitigations),
on a tree that carries four.

---

## Running the examples

The `examples/` directory contains ready-to-run scripts that bootstrap a tree and execute a selection of the queries below, printing a pass/fail summary of results. For working through the examples manually, you will only need the workspace key and tree ID they output. Risquanter's first access layer is capability-based: the workspace key is a secret token embedded in the workspace URL. To view the tree in the application, navigate to `http://localhost:18080/w/<workspaceKey>` in a browser. After the app loads, switch to the Analyze view and select the tree from the dropdown. From there you can run VQL queries directly in the query pane.

---

## Basic leaf queries

The simplest queries check each individual risk against a single condition — for example, whether its P95 loss exceeds a threshold. The P95 is the loss a node exceeds in only one year in twenty. It is taken over every trial, including the trials in which the event did not happen and the loss is zero. So for a risk with a likelihood of 10%, the P95 is the median loss of the years in which the event happens, and not the loss exceeded in one event in twenty. The operator and fraction then ask: how many pass that check, and is that enough?

*"Do at least half of all leaves carry a loss above $2M in 1 year in 20?"* — only 1 of 4 qualifies in the simple tree, so this is **not satisfied**:

```
Q[>=]^{1/2} x (leaf(x), gt_loss(p95(x, "inherent"), 2000000))
```

Relaxing the proportion to 1/3 and targeting the more extreme 1-in-100 tail — *"Do at least a third of all leaves carry a loss above $5M in 1 year in 100?"* — is **satisfied** (2 of 4):

```
Q[>=]^{1/3} x (leaf(x), gt_loss(p99(x, "inherent"), 5000000))
```

The first query asks for a half and finds a quarter. The second asks for a third and finds a half.

---

## Upper-bound queries

The `<=` operator tests whether a proportion stays *below* a ceiling — useful for asserting that severe exposure is not too broadly concentrated.

*"Do at most half of all leaves have a greater-than-5% annual probability of generating a loss above $2M?"*:

```
Q[<=]^{1/2} x (leaf(x), gt_prob(lec(x, 2000000, "inherent"), 0.05))
```

`lec(x, threshold, "inherent")` returns the Loss Exceedance Curve probability — the unconditional annual probability that node x generates a loss at or above the threshold.

---

## Fuzzy "approximately" quantifier

The `~` operator matches proportions that are roughly equal to the stated fraction — think "about half" rather than "at least half". How close counts as roughly equal is [the tolerance](#the-tolerance).

*"Do about half of all leaves carry a loss above $8M in 1 year in 20?"* — 2 of the 21 leaves of the enterprise tree qualify, about 10%, so this is **not satisfied** even with the tolerance:

```
Q[~]^{1/2} x (leaf(x), gt_loss(p95(x, "inherent"), 8000000))
```

Restating the same question at the proportion the data actually supports — *"Do about a tenth of all leaves carry a loss above $8M in 1 year in 20?"* — is **satisfied**:

```
Q[~]^{1/10} x (leaf(x), gt_loss(p95(x, "inherent"), 8000000))
```

This pair shows the key distinction from `>=`: `~` expects the proportion to be *close to* the stated fraction, not merely at or above it.

---

## Portfolio-level aggregation

Replacing `leaf(x)` with `portfolio(x)` shifts the quantifier range to aggregated portfolio nodes, each of which already incorporates the simulation of all its descendants.

*"Do at most a third of portfolio nodes carry an aggregate loss above $50M in 1 year in 20?"*:

```
Q[<=]^{1/3} x (portfolio(x), gt_loss(p95(x, "inherent"), 50000000))
```

---

## The tolerance

A quantifier does not compare the proportion with its fraction exactly. It allows a margin, the **tolerance**, on the side that favours the query:

- `Q[>=]^{p/q}` is satisfied when the proportion is at least `p/q` minus the tolerance.
- `Q[<=]^{p/q}` is satisfied when the proportion is at most `p/q` plus the tolerance.
- `Q[~]^{p/q}` is satisfied when the proportion is within the tolerance of `p/q`, on either side.

The tolerance is 0.1 unless the query states another, a default the query engine sets. A query states its own in brackets directly after the fraction, as a number between 0 and 1. `[0]` makes the comparison exact.

The margin comes from the paper the language follows. There a proportion is estimated from a sample, and the tolerance is the precision of that estimate. Risquanter evaluates every node of the range, so the proportion it reports is exact, and the tolerance is only the margin the query grants.

The pair below uses the simple tree, and the simple scripts run it as Q-T1 and Q-T2. Two of the three portfolios, Operations and IT Risk, carry a P95 above $2M. That is a proportion of 0.667, which lies below 3/4 and above 3/4 minus 0.1.

*"Do at least three quarters of the portfolios carry a loss above $2M in 1 year in 20?"* — **satisfied** at 2 of 3, because 0.667 is at least 0.65:

```
Q[>=]^{3/4} x (portfolio(x), gt_loss(p95(x, "inherent"), 2000000))
```

*The same question with tolerance 0* — **not satisfied**, because 0.667 is below 0.75:

```
Q[>=]^{3/4}[0] x (portfolio(x), gt_loss(p95(x, "inherent"), 2000000))
```

The default matters most for a question about every node. `Q[>=]^{1/1}` with no tolerance stated is satisfied from a proportion of 0.9. On a range of three nodes that is still all three, because two of three is 0.667. On a range of ten nodes, nine are enough. Write `Q[>=]^{1/1}[0]` where "every" must mean every node.

Every other verdict in this document is given under the default tolerance.

---

## Sub-portfolio scoping with named nodes

`leaf_descendant_of(x, node_named("Name"))` and `child_of(x, node_named("Name"))` scope the quantifier range to a specific named branch. This is the primary mechanism for cross-branch comparison.

A query names a node through one of two functions, and either one may stand wherever a node is expected:

- `node_named("Name")` stands for the one node that has that name. Node names are unique within a tree.
- `node_id("<node id>")` stands for the one node that has that identifier.

A quoted name on its own, as in `child_of(x, "IT Risk")`, is rejected, because a node position takes only a variable or one of these two functions.

The following pair applies the same 1-in-20 years loss bar and the same quantifier to IT Risk (heavy-tailed) and Third Party Risk (lighter-tailed) — one satisfies, the other does not:

*"Do at least half of IT Risk's leaves carry a loss above $2M in 1 year in 20?"*
*"Do at least half of Third Party Risk's leaves carry a loss above $2M in 1 year in 20?"*

```
Q[>=]^{1/2} x (leaf_descendant_of(x, node_named("IT Risk")),          gt_loss(p95(x, "inherent"), 2000000))
Q[>=]^{1/2} x (leaf_descendant_of(x, node_named("Third Party Risk")), gt_loss(p95(x, "inherent"), 2000000))
```

`child_of` restricts to direct children only:

```
Q[>=]^{1/2} x (child_of(x, node_named("IT Risk")), gt_loss(p99(x, "inherent"), 5000000))
```

Swapping the named scope while holding the quantifier and predicate constant is a reliable technique for locating which branch drives a risk property.

---

## Existential and universal quantifiers in scope

The predicate position can contain a second quantified formula over a second variable, enabling structural questions about children of portfolio nodes.

**Existential** — *"Do at least two-thirds of portfolio nodes have at least one direct child carrying a loss above $500K in 1 year in 20?"*:

```
Q[>=]^{2/3} x (portfolio(x), exists y . (child_of(y, x) /\ gt_loss(p95(y, "inherent"), 500000)))
```

**Universal** — *"Do at least half of portfolio nodes have ALL their direct children carrying a loss above $500K in 1 year in 20?"*:

```
Q[>=]^{1/2} x (portfolio(x), forall y . (child_of(y, x) ==> gt_loss(p95(y, "inherent"), 500000)))
```

On the simple tree all three portfolios pass the first, and two of the three pass the second. Third Party Risk fails it, because Regulatory Fine stays below $500K.

The `exists` / `forall` forms are particularly useful for asserting structural properties — for example, that no portfolio is composed entirely of low-severity risks.

---

## Negation and cross-branch exclusion

The predicate can include a negation (`~`) to exclude nodes matching a named branch, enabling queries that scope to everything *outside* a named cluster.

*"Are about half of all leaves outside Technology and Cyber and carrying a loss above $1M in 1 year in 20?"*:

```
Q[~]^{1/2} x (leaf(x), ~descendant_of(x, node_named("Technology and Cyber")) /\ gt_loss(p95(x, "inherent"), 1000000))
```

The range here is `leaf(x)`, every leaf of the tree, and the exclusion is part of the condition. The proportion is therefore counted against all 21 leaves, and not against the leaves outside Technology and Cyber. To count against those leaves only, move the exclusion into the range: `Q[~]^{1/2} x (leaf(x) /\ ~descendant_of(x, node_named("Technology and Cyber")), gt_loss(p95(x, "inherent"), 1000000))`.

---

## Selecting one risk, or a set picked by hand

The scoping predicates above each select a group: the children of a node, or everything under it. The predicate `eq` selects one node instead. `eq(x, node_named("Name"))` holds for the one node that has that name, and `eq(x, node_id("<node id>"))` for the one node that has that identifier.

Used as the range, either one leaves a single node in it. The proportion is then 0 or 1, so the query is a yes/no question about that risk. The examples below use the enterprise tree, and the enterprise scripts run them as Q-E to Q-H.

*"Does Ransomware Attack carry a loss above $10M in 1 year in 100?"*:

```
Q[>=]^{1/1} x (eq(x, node_named("Ransomware Attack")), gt_loss(p99(x, "inherent"), 10000000))
```

Joining two of them with `\/` ("or") picks a set by hand. Ransomware Attack and Data Breach - PII share a parent with two other leaves, so no scoping predicate selects exactly this pair. With two nodes in the range, "at least half" means "at least one of them".

*"Does at least one of Ransomware Attack and Data Breach - PII carry a loss above $5M in 1 year in 100?"*:

```
Q[>=]^{1/2} x (eq(x, node_named("Ransomware Attack")) \/ eq(x, node_named("Data Breach - PII")), gt_loss(p99(x, "inherent"), 5000000))
```

Negating one takes a single node out of a larger range. Here the range is 20 of the 21 leaves.

*"Do at least half of all leaves other than Internal Fraud carry a loss above $1M in 1 year in 100?"*:

```
Q[>=]^{1/2} x (leaf(x) /\ ~eq(x, node_named("Internal Fraud")), gt_loss(p99(x, "inherent"), 1000000))
```

`node_id` selects by identifier. A name can be edited and an identifier cannot, so a query written with `node_id` keeps selecting the same risk after the risk is renamed. For the same reason, a mitigation's targeting predicate names a node by `node_id` only, and a predicate holding `node_named` is refused when it is saved.

*"Does this one risk have a greater-than-1% annual probability of generating a loss above $10M?"*:

```
Q[>=]^{1/1} x (eq(x, node_id("<node id>")), gt_prob(lec(x, 10000000, "inherent"), 0.01))
```

A node's identifier is read from the tree structure, `GET /w/<workspaceKey>/risk-trees/<treeId>/structure`, where each node carries its `id` beside its `name`. The `node_id` function in the enterprise scripts does this lookup. Each entry of the `matches` field of any query response holds an identifier too, as its `nodeId`.

An identifier is accepted by `node_id` only, so `node_named("<node id>")` finds no node.

---

## Queries about mitigations

The examples so far give every figure the argument `"inherent"`. This section uses the other two forms of [the mitigation argument](#the-mitigation-argument), and three predicates that ask where a mitigation applies.

The tree is the Regional Bank Risk Register on its scenario `with-controls`. It has seven leaves and four mitigations. The [Guided tour](GUIDED-TOUR.md) builds it one request at a time, and the two mitigation scripts build it and run the queries below as Q-M1 to Q-M8. Send each query with the header `X-Branch: with-controls`, because the mitigations are stored on the scenario and `main` holds none.

Two of the four mitigations are named in the queries:

- **MFA and awareness training** halves the likelihood of every leaf under Cyber. Those are Ransomware, Data Breach and Phishing.
- **Cyber insurance** is an insurance policy on the total of the Cyber portfolio.

### The same question, inherent and residual

Changing the word changes which valuation the figure comes from, and nothing else in the query.

*"Do at least two thirds of the leaves have a greater-than-5% chance of losing $500K or more, with no mitigation applied?"* — 6 of 7 do, so this is **satisfied**:

```
Q[>=]^{2/3} x (leaf(x), gt_prob(lec(x, 500000, "inherent"), 0.05))
```

*The same question with every mitigation applied* — 3 of 7 do, so this is **not satisfied**:

```
Q[>=]^{2/3} x (leaf(x), gt_prob(lec(x, 500000, "residual"), 0.05))
```

### Comparing two valuations of one node

`gt_loss` compares two losses, and the second need not be a fixed amount. It can be the same node's figure under another valuation. The query then asks where the mitigations change anything.

*"Do at least two thirds of the leaves have a lower P95 with every mitigation applied than with none?"* — 5 of 7 do, so this is **satisfied**:

```
Q[>=]^{2/3} x (leaf(x), gt_loss(p95(x, "inherent"), p95(x, "residual")))
```

The two leaves that do not are Cloud Outage and Key Supplier Failure. No mitigation reaches them, so their residual figure equals their inherent one, and a figure is not greater than itself.

### One mitigation by name

[Existential and universal quantifiers in scope](#existential-and-universal-quantifiers-in-scope) put a second variable over nodes into the predicate. A second variable can range over the tree's mitigations in the same way. The query below has three parts:

- `exists m . (…)` introduces `m`. Its uses decide that it stands for a mitigation.
- `mitigation_named(m, "MFA and awareness training")` holds for the one mitigation that has that name. Mitigation names are unique within a tree.
- `p95(x, m)` is the leaf's P95 with that one mitigation applied and no other.

*"Does MFA and awareness training alone lower the P95 of at least a third of the leaves?"* — it lowers 3 of 7, so this is **satisfied**:

```
Q[>=]^{1/3} x (leaf(x), exists m . (mitigation_named(m, "MFA and awareness training") /\ gt_loss(p95(x, "inherent"), p95(x, m))))
```

Raising the fraction — *"…of at least two thirds of the leaves?"* — is **not satisfied**, on the same 3 of 7:

```
Q[>=]^{2/3} x (leaf(x), exists m . (mitigation_named(m, "MFA and awareness training") /\ gt_loss(p95(x, "inherent"), p95(x, m))))
```

The three leaves are Ransomware, Data Breach and Phishing, the mitigation's [resolved scope](TERMINOLOGY.md#29-resolved-scope). At every other leaf `p95(x, m)` equals the inherent figure.

A name no mitigation of the tree has is refused with `422` before the query runs. The refusal's `problem.kind` is `UnreadableLiteral`, and it carries the name.

### One mitigation by identifier

`mitigation_id(m, "<mitigation id>")` holds for the one mitigation that has that identifier. A mitigation's name can be edited and its identifier cannot, so this form keeps selecting the same mitigation after a rename. The range here is one portfolio, selected with `eq` as in [Selecting one risk, or a set picked by hand](#selecting-one-risk-or-a-set-picked-by-hand).

*"Does Cyber insurance alone lower the P99 of Cyber?"* — **satisfied**:

```
Q[>=]^{1/1} x (eq(x, node_named("Cyber")), exists m . (mitigation_id(m, "<mitigation id>") /\ gt_loss(p99(x, "inherent"), p99(x, m))))
```

A mitigation's identifier is read from the tree structure, where each entry of `tree.mitigations` carries its `id` beside its `name`. The `mitigation_id` function in the mitigation scripts does this lookup.

### Where a mitigation applies

Three predicates ask about scope and use no simulated figure:

- `mitigate(x, m)` holds when node `x` is in the resolved scope of mitigation `m`.
- `mitigated(x)` holds when `x` is in the resolved scope of one mitigation or more.
- `unmitigated(x)` holds when `x` is in no mitigation's resolved scope.

*"Does MFA and awareness training reach every leaf under Cyber?"* — it reaches 3 of 3, so this is **satisfied**. The query states no tolerance, so the default applies, and [the tolerance](#the-tolerance) says what that means for "every":

```
Q[>=]^{1/1} x (leaf_descendant_of(x, node_named("Cyber")), exists m . (mitigation_named(m, "MFA and awareness training") /\ mitigate(x, m)))
```

*"Are at most a third of the leaves in no mitigation's scope?"* — 2 of 7 are, so this is **satisfied**:

```
Q[<=]^{1/3} x (leaf(x), unmitigated(x))
```

All three read the scope itself, and not the nodes above it. Enterprise sits above mitigated leaves, yet `mitigated(x)` does not hold for it, because no mitigation's resolved scope holds Enterprise. Of the four portfolios it holds for Cyber alone, which the insurance targets.

---

## Targeting predicates

A mitigation's `target` is written in this language too, as a [targeting predicate](TERMINOLOGY.md#28-targeting-predicate). It is a condition over one node, `x`, with no quantifier around it: the server finds every node it holds for, and that set is the mitigation's [resolved scope](TERMINOLOGY.md#29-resolved-scope). The [API guide](API-GUIDE.md#4-mitigations), section 4, shows where the target goes in a request.

The examples below use the simple 4-leaf tree. Each was saved as a mitigation's target, and the scope shown is the one the structure read returned. `<IT Risk id>` and the like stand for the node identifiers the structure read gives.

*"Every leaf under IT Risk"* resolves to Cyber Breach and Ransomware:

```
leaf(x) /\ descendant_of(x, node_id("<IT Risk id>"))
```

*"Every leaf of the tree outside Third Party Risk"* resolves to the same two leaves:

```
leaf_descendant_of(x, node_id("<Operations id>")) /\ ~descendant_of(x, node_id("<Third Party Risk id>"))
```

*"Cyber Breach and Regulatory Fine"*, a set picked by hand, resolves to those two leaves:

```
eq(x, node_id("<Cyber Breach id>")) \/ eq(x, node_id("<Regulatory Fine id>"))
```

*"The direct children of Operations"* resolves to IT Risk and Third Party Risk for a result-stage mitigation, such as a cap on each division's total:

```
child_of(x, node_id("<Operations id>"))
```

The same predicate on a `LeafRelative` mitigation resolves to no nodes. A scope keeps only the nodes the mitigation's stage applies to, and a `LeafRelative` mitigation changes leaves only.

A leaf added later under IT Risk joins the scope of the first predicate, because the scope is worked out again for each version of the tree. A rename changes no scope, because a predicate names nodes by identifier.

A deleted node leaves the scope, and the rest of the predicate still applies. Delete Regulatory Fine, and the hand-picked predicate above resolves to Cyber Breach alone. Nothing is reported, because a mitigation whose condition matches fewer nodes, or none, is still a valid mitigation.

A targeting predicate is more restricted than a query. Each of the following is refused with `422` when the tree is saved, and the refusal's `problem.kind` says why:

| Predicate | `problem.kind` | Why |
|---|---|---|
| `leaf(x) /\ descendant_of(x, node_named("IT Risk"))` | `TargetingNodeNameReferenced` | A name can be edited, so a renamed node would move the scope. Use `node_id`. |
| `exists y . (child_of(y, x) /\ leaf(y))` | `TargetingQuantifierNotAllowed` | A target is a condition on `x` alone. |
| `leaf(x) /\ gt_loss(p95(x, "inherent"), 1000000)` | `TargetingFunctionNotAllowed` | A target may use the tree's structure only, never a simulated figure. `node_id` is the one function it may apply. |
| `leaf(x) /\ ~mitigated(x)` | `TargetingMitigationStateReferenced` | A mitigation cannot target by the state mitigations change. |
| `leaf(x) /\ leaf(y)` | `TargetingSeveralFreeVariables` | A target has exactly one variable. |

A target holds at most 2 048 characters, a limit chosen by this project.

---

## Ready-to-run scripts

Ready-to-run scripts for both the simple and enterprise trees — including coloured output, all FAIL / PASS contrast pairs, and `jq`-extracted results — are in the [`examples/`](../../examples/README.md) directory:

| Script | Scenario |
|---|---|
| [`examples/demo-simple-httpie.sh`](../../examples/demo-simple-httpie.sh) / [`demo-simple-curl.sh`](../../examples/demo-simple-curl.sh) | Simple operational risk (4 leaves) |
| [`examples/demo-enterprise-httpie.sh`](../../examples/demo-enterprise-httpie.sh) / [`demo-enterprise-curl.sh`](../../examples/demo-enterprise-curl.sh) | Financial services enterprise risk (21 leaves, 11 portfolios) |
| [`examples/demo-mitigations-httpie.sh`](../../examples/demo-mitigations-httpie.sh) / [`demo-mitigations-curl.sh`](../../examples/demo-mitigations-curl.sh) | Regional bank risk register with four mitigations (7 leaves, 4 portfolios). Needs the persistent stack, as the [Guided tour](GUIDED-TOUR.md) describes. |
