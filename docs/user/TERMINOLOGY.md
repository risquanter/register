# Risquanter terminology

This glossary defines the terms a user of Risquanter meets. It builds the
vocabulary first, then mitigation, then the ways a tree's figures are read. It
assumes no prior knowledge and defines every term at the point it is first
needed.

How Risquanter computes those figures, and how it handles sensitive values, is
explained in a separate document for developers,
[Concepts](../dev/CONCEPTS.md).

Throughout, a node's value is shown as a single number, meaning the loss in one
run of the simulation — 1.5 names that run a trial. That is a slice through the
real structure. Everything here applies identically to every other trial,
because every operation described works trial by trial.

---

## Part 1 — The vocabulary, in dependency order

### 1.1 Risk

A **risk** is an uncertain event with two parts, and only these two:

- its **likelihood** — the chance the event happens in the modelling period, a
  number between 0 and 1;
- its **impact** — the loss distribution, meaning the distribution the loss is
  drawn from given that the event has happened.

A risk is recorded as a **leaf** of a tree. A leaf carries four further things:
an identifier, a display name, a link to its parent, and its seed, which selects
the random-number stream it draws from (1.6). None of those four describes the
risk. That distinction becomes load-bearing at Part 2, because a mitigation can
change the two parts above and nothing else.

**Risk, likelihood and consequence in the ISO standards.** ISO 27001, the
information security management standard, takes its risk vocabulary from ISO
31000, the general risk management standard, by way of ISO/IEC 27000. The terms
above map onto that vocabulary as follows.

ISO 31000 defines a risk as the effect of uncertainty on objectives. It says a
risk is usually described by its sources, its events, their consequences and
their likelihood. A risk here is the event-based form of that: one event, with
its likelihood and its impact. ISO/IEC 27005, the guidance on information
security risk management, accepts this event-based way of identifying risks
beside an asset-based one. ISO's risk also covers positive effects. Risquanter
models losses only, so it has none.

ISO's **likelihood** is the chance of something happening. That is the same as
likelihood here. The code names the field `probability`.

ISO's **consequence** is the outcome of an event that affects objectives. Impact
here is that consequence, stated as a loss distribution. ISO's **level of risk**
combines consequence and likelihood. A loss exceedance curve (1.7) is a level of
risk that keeps the whole distribution. A heat map reduces the same combination
to one likelihood and one consequence.

### 1.2 Portfolio

A **portfolio** is a node with children. It has no likelihood and no loss
distribution of its own. Its value comes entirely from its children: in each
trial, its loss is the sum of its children's losses.

A **tree** is one root portfolio and everything beneath it.

### 1.3 Loss

A **loss** is an amount of money. The register applies no unit: every figure in
one tree is read in the unit its author used, and the examples use whole
dollars.

### 1.4 Loss distribution

The **loss distribution** is the distribution a leaf's loss is drawn from, given
that the event happened. It is what the author states about severity.

The distribution is what the computation uses, not a single number standing in
for it. A single loss estimate — "this event costs 5 million" — keeps one figure
and discards everything else the author knew: how bad the bad case is, how often
the loss is small, how far the tail runs. The distribution keeps all of it, and
carrying it through the arithmetic is what lets a result reflect the whole range
rather than one point chosen out of it.

An author states it in one of two **modes**, and every loss distribution is
exactly one of them.

**Lognormal** is the shorter statement. The author gives two loss bounds, which
are read as the 5th and the 95th percentile — a 90% confidence interval — and a
lognormal curve is fitted through them. The 90% level is fixed by the fitting
method rather than chosen per leaf. The only rule on the pair is that the lower
bound is strictly below the upper.

Say an author states bounds of 500 thousand and 8 million. They are asserting
that if this event happens, the loss falls below 500 thousand one time in
twenty, and above 8 million one time in twenty. The fit fills in everything
between, and the tail beyond.

**Metalog** is the longer statement, and a reader who does not want the
mathematics meets it as the expert estimate. The author gives points on the
curve directly: a 10% chance the loss is under 1 million, a 50% chance under 5
million, a 90% chance under 25 million. Each such point is an **anchor** — a
percentile paired with the loss at that percentile — and a metalog quantile
function is fitted through them.

A metalog statement carries between two and twenty anchors, strictly increasing
in both percentile and loss. Those two bounds come from the fitting method's own
valid range, because a fit cannot use more terms than it has points. The author
may also state how many metalog terms to fit; stating none means one term per
anchor, which is the fit that passes through every anchor the author gave. A
lower term count smooths the curve away from the anchors and is only reachable
by asking for it.

### 1.5 Monte Carlo simulation

A **Monte Carlo simulation** answers a question about uncertainty by running the
same experiment a great many times and counting what came out. One run of the
experiment is a **trial**. How many trials is a configured setting, ten thousand
by default.

One trial visits every leaf and does two things at each, in order.

First it decides whether the event happened. That is a coin flip weighted by the
leaf's likelihood, so a leaf with likelihood 0.3 comes up "happened" in roughly
three trials in ten. A leaf whose flip says no records a loss of zero for that
trial, and nothing further is done with it.

Then, for a leaf whose flip said yes, it draws one sample from that leaf's loss
distribution. The sample is the leaf's loss for that trial.

Take a leaf with likelihood 0.3 carrying the lognormal statement above, bounded
at 500 thousand and 8 million. In trial 1 the flip says no, so the leaf records
0. In trial 2 the flip says yes and the draw returns 2.1 million, so the leaf
records 2.1 million. In trial 3 the flip says yes and the draw returns 240
thousand. Over ten thousand trials roughly seven thousand record a zero, and the
other three thousand record samples spread across the distribution the author
stated.

The losses recorded in one trial are then added together up the tree, trial by
trial. Doing that for every trial leaves ten thousand totals at each node, and
every figure the system reports is read off those totals.

That is the whole method behind aggregating losses: a loss either happens or it
does not, a sample stands in for how large it was, and the rest is ordinary
addition performed ten thousand times.

### 1.6 Random stream

The coin flip and the draw above each need a number between 0 and 1 that
behaves as if chosen at random. This section says where those numbers come
from, because two properties of every figure depend on it: that two risks are
independent of each other, and that the same tree gives the same figures every
time it is simulated.

A **pseudo-random number generator** (PRNG) computes numbers that pass
statistical tests for randomness but are fully determined by its inputs. Give it
the same inputs and it returns the same numbers. That determinism is what makes
a figure reproducible.

The system uses the **HDR generator** (Hubbard Decision Research), published by
Douglas Hubbard at the 2019 Winter Simulation Conference as "A
Multi-Dimensional, Counter-Based Pseudo Random Number Generator as a Standard
for Monte Carlo Simulations". It is **counter-based**: it keeps no state and no
running sequence. Every number is a single formula applied to five whole
numbers, so any one number can be computed on its own, in any order, on any
machine, with the same result. The five inputs are:

- the **trial number**, 0 to 9 999 for ten thousand trials;
- a **variable id**, which says which uncertain quantity the number is for;
- an **entity id**, which says which owner the quantities belong to;
- two further numbers the paper calls time and agent, which this system fixes
  for the whole deployment as reproducibility settings, 0 by default.

Each input may be up to eight decimal digits, a limit the paper sets so the
formula stays exact in a spreadsheet.

A **random stream** is what you get by fixing every input except the trial
number and walking the trial number from 0 upward: one number per trial. Two
streams that differ in any fixed input are independent of each other.

A leaf owns two streams, one for the coin flip and one for the draw. Both come
from its **seed**: a whole number assigned to the leaf when it is created, never
changed afterwards, and different from every other leaf's seed in the same tree.
The occurrence stream uses twice the seed as its variable id, and the loss
stream uses twice the seed plus one, so no two streams in a tree share a
variable id.

The **seed entity id** is the entity id. It is assigned to a workspace when the
workspace is created, every tree in the workspace simulates with it, and no two
workspaces hold the same one. The paper's entity is "an organization or some
other category of users": the owner whose variables the variable ids number.
Two workspaces both number their seeds from 1, so without an entity id a leaf
with seed 6 in one would draw exactly the numbers a leaf with seed 6 draws in
the other. The entity id is what makes them differ, and it is what a second
workspace must share with a first to reproduce the first's figures.

The generator never sees the likelihood or the loss distribution. They are
applied to its output. The coin flip compares the occurrence stream's number
for that trial with the likelihood. The draw passes the loss stream's number to
the loss distribution's quantile function, which returns the loss at that
percentile. A number of 0.37 becomes the loss the distribution places at its
37th percentile.

Here is one leaf, run through. "Fire" has likelihood 0.3, a lognormal statement
bounded at 500 thousand and 8 million, and seed 6, so its streams are variable
ids 12 and 13. Its workspace's seed entity id is 3. The first four numbers of
each stream:

```
occurrence stream, entity 3, variable 12:   0.6592  0.9340  0.5262  0.2625
loss stream,       entity 3, variable 13:   0.8920  0.9344  0.7234  0.3700
```

In trials 0, 1 and 2 the occurrence number is above 0.3, so the event did not
happen and the leaf records 0. In trial 3 it is 0.2625, below 0.3, so the event
happened. The loss number 0.3700 then gives the lognormal's 37th percentile,
about 1.5 million, a little below its median of 2 million.

Change one input and every number changes. With seed 7 the occurrence stream
is variable 14 and begins 0.9711, 0.4275, 0.8172, 0.8181. With seed 6 kept but
entity id 4, it begins 0.2414, 0.1551, 0.6886, 0.7294, so trial 0 now records a
loss where entity 3 recorded none. The likelihood and the bounds were the same
in all three cases.

This is why distinct seeds matter. Two leaves in one tree that shared a seed
would draw the same numbers every trial, so their losses would rise and fall
together, and adding them as independent risks would misstate the total.

### 1.7 Loss exceedance curve

A **loss exceedance curve**, abbreviated **LEC**, is a function from a loss
figure to a probability. Given a threshold, it answers one question: how likely
is a loss at or above this?

It is read off the trials. To find the chance of a loss at or above 5 million,
count the trials whose loss was at least 5 million and divide by the number of
trials. Three hundred such trials out of ten thousand gives 0.03.

A curve therefore also knows the largest and smallest loss any trial produced,
and how many trials it was read from. For display and transmission the curve is
sampled at a fixed number of thresholds, usually a hundred; the sample is a
picture of the function, not the function itself.

---

## Part 2 — Mitigation

### 2.1 Mitigation

A **mitigation** is a risk reduction measure, recorded once on the tree and
applied to the nodes it targets. It is held on the tree rather than baked into a
node's own figures: the node goes on describing the risk as it stands, and the
mitigation describes what reduces it.

A mitigation says three things: what it targets, how it reduces, and where it
comes in the order relative to other mitigations.

What it targets is a condition that resolves to a set of nodes, rather than a
hand-listed set. "Every leaf under the Technology portfolio" stays correct when a
leaf is added there.

Because the reduction is held apart from the node, the same tree can be valued
with mitigations applied or without them. Those two valuations are inherent risk
and residual risk, and the same tree can also be valued with any set of its
mitigations in between. Part 3 defines all three terms.

### 2.2 The two stages

How a mitigation reduces is one of two **stages**. They are different mechanisms
rather than two flavours of one thing: they apply to different kinds of node,
they meet the cache differently, and they compose differently.

A **parameter-stage** mitigation changes a leaf's simulation inputs, before the
simulation runs. It changes the two parts of the risk — the likelihood, the loss
distribution, or both — and the leaf is then simulated from the changed figures.

"Two-factor authentication cuts how often this account is compromised to a third
of what it was" is one. The likelihood is multiplied by a third, and every figure
downstream follows from re-simulating the leaf.

Two properties follow from its running before the simulation. It applies to
**leaves only**, because a portfolio has no likelihood and no loss distribution
for it to change. And it changes the
[cache key](../dev/CONCEPTS.md#what-a-cache-entry-holds-and-under-which-key),
because the key is computed from exactly the figures it rewrites, so a mitigated
leaf misses the cache by itself and no invalidation step is needed.

A **result-stage** mitigation changes a finished figure, after the simulation has
run. It leaves the risk's parameters untouched and transforms the losses the
simulation produced into the losses still borne.

It applies to **any node**, a portfolio included, and that is the point. Capping
a division's total is a statement about the total, and capping each of its leaves
instead gives a different figure.
[Concepts, 3.1](../dev/CONCEPTS.md#31-the-obstruction) shows why.

It never enters the cache. The cache holds the raw simulated figures, and a
result-stage transform is applied to them after they are read back.

### 2.3 The loss borne

Every result-stage operation answers one question, and reading any of them
against the wrong question is the mistake they are written to prevent:

> After this arrangement has paid, how much of the loss is still ours?

A node's figure is always the **loss borne** — what we are still obliged to pay.
It is never what a counterparty pays. The two are easy to confuse, because they
are computed from the same two numbers and they cross at one point.

On a loss of 30 million, against a policy carrying a 5 million deductible and a
50 million limit, the insurer pays 25 million and you bear 5 million. The figure
the system records is 5 million.

The rest of this part is read against that one sentence.

### 2.4 The five result-stage operations

Each one states what is left on your books.

A **cap** says we never bear more than this figure. Everything above it is
covered, with no ceiling on the cover.

A **deductible** says we bear the first slice of every loss and nothing beyond
it. It is the cap read from the other end: the cap keeps the top of a loss off
our books, the deductible keeps the bottom on them.

A **scale** says we bear this fraction of every loss. The rest falls elsewhere,
by transfer or by an agreed share.

A **threshold filter** says losses below this figure are not borne by us at all,
while losses at or above it are borne in full.

An **insurance policy** says we bear the first slice, a counterparty covers the
next band, and anything past the end of that band is ours again.

The first four take one figure each. The policy takes two, and it is the only
one of the five that can describe cover running out — which is why it exists
beside the cap rather than as a special case of it.

A mitigation holds an ordered **pipeline** of these, between one and ten steps.
A pipeline with no steps would have no effect, and the ceiling of ten is chosen
by this project to stop one pipeline restating the same operation over and over.
Order within a pipeline matters, because capping and then scaling is not the same
as scaling and then capping.

### 2.5 Deductible, limit, and the three bands

A policy is described by two figures, and together they divide any loss into
three bands. The first band is the one most often read backwards.

The **deductible** is the first slice of the loss, and it is **yours**. The
policy starts paying only above it.

The **limit** is the most the policy will pay in total. Past it, the policy has
run out.

So for a loss of `L`, with deductible `d` and limit `c`:

```
you bear        =  min(L, d)  +  max(0, L − d − c)
the policy pays =  min( max(0, L − d), c )
```

Read the first line left to right: the first `d` is yours, the policy covers the
next `c`, and above `d + c` it is yours again.

Take a policy with a 5 million deductible and a 50 million limit, and run three
losses through it.

A loss of 3 million falls entirely inside the deductible, so the policy pays
nothing and you bear all 3 million.

A loss of 30 million clears the deductible, so you bear the 5 million deductible
and the policy covers the other 25 million.

A loss of 100 million exhausts the policy. You bear the 5 million deductible,
the policy pays its 50 million limit, and the remaining 45 million comes back to
you — 50 million borne in all.

**A deductible of zero is first-unit coverage.** The policy pays from the very
first unit of loss up to its limit, and you bear only what is above. That is how
an arrangement with no deductible is written: a support contract or a warranty
that absorbs small incidents outright is a policy with a zero deductible and a
limit set to the amount it absorbs.

**A cap is not a policy with a very large limit.** A cap says the cover above it
never runs out, so your loss stops at the cap whatever happens. A policy's cover
does run out, and the loss comes back to you above `d + c`. The two differ
exactly in whether there is a third band.

### 2.6 Relative and absolute statements

A parameter-stage mitigation states its effect in one of two ways, and which one
it is decides what the mitigation has to record.

A **relative** statement says "whatever this leaf is, change it by this much" —
cut the likelihood to 30% of what it was, scale the loss to 60% of what it was.
It stays true when the leaf changes. A control that cuts likelihood to 30% still
means 30% after the leaf is re-estimated, so there is nothing about the leaf's
former figures to record.

An **absolute** statement says "after this control, this leaf *is* these
figures" — the likelihood is 2%, the loss we bear is 1 to 5 million. Those
figures were judged against one particular leaf as it stood when they were
written. So an absolute statement applies to that one leaf and to no other.

That difference creates a failure mode the relative kind does not have.

The **cause** is that a leaf can be re-estimated after an absolute statement was
written against it. Somebody looking at a leaf of 20 to 120 million and writing
"with the policy we bear 1 to 5 million" has made a statement about 20 to 120
million. Re-estimate the leaf to 200 million to 1.2 billion and the retained
figures are no longer 1 to 5 million.

The **symptom** is a mitigation whose figures describe a leaf that no longer
exists. It still applies, and it reports a figure nobody would now assert.

The **fix** is that an absolute statement must carry two pieces of evidence:
which leaf it was asserted against, and a fingerprint of that leaf's
simulation-relevant content when the statement was written or last re-affirmed.
Comparing the stored fingerprint against the leaf's current one says whether the
statement has gone stale. Saving the tree with the statement unchanged keeps the
stored fingerprint, so a stale statement stays stale until its author re-affirms
it. Re-affirming records the leaf's current fingerprint, which states that the
figures still hold for the leaf as it now is. If the leaf is deleted, the
statement applies to no node, like any mitigation whose target matches nothing,
and it is not reported as stale. A rename or a move does not trigger it, because
the fingerprint covers the simulation-relevant content only — the same content
the [cache key](../dev/CONCEPTS.md#what-a-cache-entry-holds-and-under-which-key)
is computed from. A relative statement carries neither piece, because it has
nothing to audit.

The two kinds are two alternatives rather than optional fields on one thing, so
an absolute statement missing its evidence cannot be written down at all.
[Concepts, Part 4](../dev/CONCEPTS.md#part-4--how-mitigations-compose) gives the
one consequence that has for what a single mitigation can say.

### 2.7 Precedence

**Precedence** is a figure on each mitigation fixing the order mitigations apply
in when more than one covers the same node. Lower applies first, and the
mitigation's identifier breaks a tie, so the order is total and stays the same
when two versions of a tree are merged.

Three values are named: −1000 applies first, 0 is the default, and 1000 applies
last. All three are chosen by this project rather than derived from anything.

Precedence only changes an answer where two mitigations interact. Two whose
target sets do not overlap commute, and so do two that cover the same node but
change different parts of it.

### 2.8 Targeting predicate

A **targeting predicate** is the condition a mitigation's target is written in:
a formula of the query language over one node, such as
`leaf(x) /\ descendant_of(x, node_id("…"))`. It may use only the tree's
structure: whether a node is a leaf or a portfolio, which node it is, and which
nodes it sits under. It names a node by identifier, so renaming a node changes
nothing it selects. An absolute statement's targeting predicate is written by
the server and names the leaf the statement was asserted against, and no other
node.

### 2.9 Resolved scope

The **resolved scope** of a mitigation is the set of nodes its targeting
predicate holds for in one version of the tree, kept to the nodes its stage
applies to: leaves only for a parameter-stage mitigation, any node for a
result-stage one. It is worked out again for every version, so a leaf added
under a targeted portfolio joins the scope. A predicate that no longer fits the
tree's vocabulary resolves to no nodes and is reported, and the mitigation then
changes nothing.

A mitigation is **direct** at a node its resolved scope holds. It is
**transitive** at a node when its resolved scope holds a node below that node.
One mitigation can be both at the same node.

---

## Part 3 — Reading a tree's figures

### 3.1 Inherent risk and residual risk

**Inherent risk** is the loss before any mitigation is applied. A curve read or
an exceedance read returns it when the request states the inherent selection.

It is not computed by separate machinery. It is the
[mitigated valuation](../dev/CONCEPTS.md#32-the-resolution) run with nothing
selected, so every node's transform does nothing.

**Residual risk** is the loss after every mitigation whose target covers that
node has been applied. The mitigations apply in their recorded order, so residual
risk is the result of running the whole applicable sequence rather than of
applying each one independently.

The two stages enter the valuation at different points. A parameter-stage
mitigation rewrites a leaf before it is simulated. A result-stage mitigation
transforms a finished figure after that node's children have been combined.

A tree with no mitigations has identical inherent and residual figures. So does a
tree whose only mitigations have no effect: a scale factor of exactly 1 is a valid
mitigation and changes no figure, and the residual valuation is then the inherent
one rather than something that resembles it.

### 3.2 Selection

A **selection** is the set of mitigations a valuation applies, and each
mitigation in it may be restricted to some of the nodes it targets rather than
all of them. One selection produces one mitigated figure per node: several
simultaneously selected mitigations covering a node compose into a single figure,
not one figure each.

Inherent risk and residual risk are the two ends of that range. Inherent risk is
the empty selection, and residual risk is the selection holding every mitigation
at its full target set. Everything between is also a selection, and it is how a
question about one control on its own is asked.

Say a tree carries three mitigations and an author wants to know what the
backups control is worth by itself. The selection holding that one mitigation,
at its full target set, values the tree with it applied and the other two not.
Comparing that figure against the inherent figure is what attributes a benefit
to that one control.

A restriction narrows a mitigation within a selection. An insurance policy
targeting every leaf under Technology can be selected for two of those leaves
only, which answers what the policy would be worth if it covered just them.

In a [query](#33-query) a selection is the second argument to a figure. The words
`inherent` and `residual` name the two ends, as in `p95(x, "residual")`. A
mitigation named directly, or bound by a quantifier, names the selection holding
that one mitigation: `p95(x, m)` under `∃m : mitigation` asks the question the
example above asks.

### 3.3 Query

A **query** is a question about the nodes of one tree, written in VQL, the
Vague Query Language. It names a range of nodes, a condition, and a share, such
as "at least half". It answers whether enough of the nodes in the range meet
the condition, and which nodes do.

`Q[>=]^{1/2} x (leaf(x), gt_loss(p95(x, "inherent"), 2000000))` asks whether at
least half of the leaves have a 95th-percentile inherent loss above 2 million.
On a tree of four leaves where one leaf passes, the share is a quarter, and the
answer is no, with that one leaf as the match.
