# Risquanter concepts

This is a teaching write-up of how Risquanter computes its figures and how it
handles the values that need protection. It builds the algebra first, then the
valuation every figure comes from, then the obstruction mitigation runs into and
how the design resolves it, then the two kinds of sensitive value the system
handles, then the jobs done on every request for a workspace's data.

It builds on the user glossary, [Terminology](../user/TERMINOLOGY.md), which
defines risk, portfolio, loss distribution, trial, random stream, loss
exceedance curve, mitigation, inherent and residual risk, selection and query.
Those terms are used here without being defined again, and a reference such as
"Terminology 1.6" names a section there.

Throughout, a node's value is shown as a single number, meaning the loss in one
trial. That is a slice through the real structure. Everything here applies
identically to every other trial, because every operation described works trial
by trial.

---

## Part 1 — The algebra

### 1.1 Combine

**Combine**, written `(+)`, is per-trial addition: for each trial, add the two
losses recorded for that trial.

If child A loses 9 in trial 1 and child B loses 14 in trial 1, then `A (+) B`
loses 23 in trial 1.

### 1.2 Monoid

A **monoid** is a set of things plus a way of combining two of them, subject to
two rules:

- **associativity** — grouping does not matter, so `(a (+) b) (+) c` equals
  `a (+) (b (+) c)`;
- **identity** — some element changes nothing, so `a (+) identity = a`. Here it
  is the all-zeros value, a simulation in which nothing ever goes wrong.

Trial outcomes under `(+)` form a monoid. They are also **commutative**: order
does not matter either, because addition does not care about order.

Why this matters in practice: associativity is what licenses computing a
portfolio's children in any order and in parallel. Without it, the order the
children happened to be evaluated in could change the answer.

Combining this way models risks that are independent of one another. Two risks
that always strike together, or never together, are not expressed by summing
their losses trial by trial.

### 1.3 Fold

A **fold** collapses a tree into a single value by giving one rule that says how
a node's value is built from its children's values. The same rule runs at every
node, from the leaves upward. Its formal name is a catamorphism; fold and
catamorphism mean the same thing here.

A fold is defined by two clauses: what to do at a leaf, and what to do at a node
with children.

### 1.4 Homomorphism

A function `f` is a **homomorphism** with respect to `(+)` when it does not care
whether you apply it before or after combining:

```
f(a (+) b)  =  f(a) (+) f(b)
```

A function with this property can be pushed inside a combine freely. A function
without it cannot. This single property is the hinge of Part 3.

---

## Part 2 — The raw valuation

The **raw valuation** is the fold the system has always computed:

```
raw(leaf)      = simulate the leaf
raw(portfolio) = (+) over raw(children)
```

Read the second line aloud: a portfolio's raw value is the combine of its
children's raw values, and nothing else.

That gives a property holding at every node in the tree:

> **Every node's value equals the combine of its children's values.**

The property is not decoration. Two things depend on it.

The first is the cache. Editing one leaf of a large tree should not re-run the
whole simulation, so each leaf's simulated figures are stored under a key
computed from the leaf's own simulation-relevant content — its likelihood, its
loss distribution and its seed — together with the seed entity id it was drawn
with. The end of this part says why both halves are needed. A portfolio is never
stored at all, because it can always be rebuilt by combining its children. That is sound
only while the property holds. If a portfolio's stored value stopped equalling
the combine of its children, rebuilding it would produce a different figure from
reading it.

The key is computed from what the leaf *is*, not from an event saying it
changed. So a leaf whose likelihood is edited has a new key and misses the cache
by itself, while a leaf that was only renamed or moved keeps its key and its
figures. A renamed risk costs nothing to re-read, and this is why.

The second is construction. An aggregated value cannot be built by handing it a
total; the only way to build one is from the children, and the total is computed
from them. So an aggregate is not merely a figure with children attached. It is
a figure carrying a claim, and the claim cannot be made falsely:

> **my total is the combine of my children.**

Building one can fail for one real reason: summing children's losses can pass
the largest figure the system can represent, and that overflow is reported as a
refusal rather than silently wrapping round to a negative loss. Children that
disagree about how many trials they were run for are a different matter — that
is a programming mistake rather than something an author can cause, and it is
not converted into a refusal.

### What a cache entry holds, and under which key

The three computations behind every figure cost very differently. Drawing ten
thousand losses for a leaf means evaluating its loss distribution's quantile
function ten thousand times, and that is the expensive step. Adding two
children's losses trial by trial is cheap, and so is counting how many trials
exceed a threshold. The expensive step has small inputs and a large output:
three authored values go in, ten thousand losses come out.

So a **cache entry** holds one leaf's trial losses, nothing more. A portfolio's
totals are not stored, because they are cheap to rebuild and a stored copy
would have to be kept equal to its children. A curve is not stored, because
several curves drawn together share one set of thresholds, which depends on the
request rather than on the node.

A leaf's losses are a fixed function of everything its two streams and its two
parts take in (Terminology 1.6): its likelihood, its loss distribution, its
seed, the seed entity id, the two deployment-wide settings and the number of
trials. A cache is correct when two reads that land on one entry would have
computed the same losses, so the key must tell apart every input that can
differ between reads. It should tell apart nothing else, so that equal work is
shared. A leaf's name, identifier, parent and branch enter no draw, so they stay
out of the key, and a renamed, moved or forked leaf keeps its entry. The
deployment-wide settings and the trial count stay out too, for a different
reason: they are read once when the server starts and cannot change while the
cache, which lives in memory, exists.

That leaves four inputs, held in two places. The leaf's **fingerprint** is a
hash of its likelihood, its loss distribution and its seed. The seed entity id
is held by the workspace. The cache is a set of separate stores, one per seed
entity id. A read picks the store by the seed entity id, then the entry by the
fingerprint. Both halves together are the key.

The fingerprint leaves out the seed entity id because it serves a second
purpose. An absolute mitigation records the fingerprint of the leaf it was
written against (Terminology 2.6), as evidence of which version of the leaf it
describes. That is a property of the leaf alone, so it must not change when the
same tree is held under another seed entity id.

What the seed entity id half prevents is easiest to see with two workspaces. A
draws with seed entity id 3 and holds "Fire" from Terminology 1.6. B draws with
seed entity id 4 and holds a leaf with the same likelihood, the same bounds and
the same seed 6. Their fingerprints are equal. Their losses are not: from
Terminology 1.6, B's leaf records a loss in trial 0 where A's records none. With
one shared store, B's first read would find A's entry under the equal
fingerprint and show A's losses. With one store per seed entity id, B's read
misses, B's leaf is simulated with 4, and B sees its own figures. Two stores
then hold two different sets of losses under one fingerprint, which is the case
a single store keyed by the fingerprint alone cannot represent.

Two consequences follow, and both are deliberate. Two seed entity ids never
share a store, because their figures differ. One seed entity id has exactly one
store, because two stores for it would compute and hold the same figures twice.
The workspace's own identifier plays no part: today each workspace holds one
seed entity id, so there is one store per workspace, as a consequence.

---

## Part 3 — Valuing a tree with and without mitigation

### 3.1 The obstruction

An aggregate cap is an ordinary requirement: an insurance policy on a division
caps that division's total. Putting it together with Part 2's property produces a
contradiction, and the contradiction is arithmetic rather than a matter of taste.

Take a portfolio whose children sum to 16, carrying a cap at 10. The cap says its
value is 10. Part 2's property says its value equals the combine of its children,
which is 16. One value cannot be both.

The reason is 1.4. A cap is not a homomorphism. Take a cap at 10 and two
children that each lose 8 in the same trial:

```
cap10(8 (+) 8)         = cap10(16)    = 10
cap10(8) (+) cap10(8)  = 8 (+) 8      = 16
```

Ten is not sixteen. This is not a shortcoming of the implementation; it is what a
cap means. A cap on a total is a statement about the total, and it is not the
same statement as a cap on each part. A deductible fails the property for the
same reason, and both are ordinary things for an author to write.

### 3.2 The resolution

So a tree is valued twice over. The raw valuation of Part 2 is untouched, and it
is what the cache holds. A second fold — the **mitigated valuation** — runs over
the same tree with one extra step in its rule: combine the children, then apply
this node's own transform.

```
mitigated(leaf)      = f_leaf( simulate the leaf )
mitigated(portfolio) = f_P( (+) over mitigated(children) )
```

`f_X` is the result-stage transform scoped to node `X`, composed from whatever
mitigations target it, and it is the do-nothing function wherever nothing is
scoped.

Here is the whole thing worked through. The figures are the loss in one trial.
An insurance policy caps Servers at 18, and a separate cap of 6 sits on
DiskFailure.

| node | raw | mitigated |
|---|---|---|
| DiskFailure | 9 | `cap6(9)` = 6 |
| PowerLoss | 14 | nothing scoped: 14 |
| Servers | `9 (+) 14` = 23 | `cap18(6 (+) 14)` = `cap18(20)` = **18** |
| Fraud | 3 | nothing scoped: 3 |
| Group | `23 (+) 3` = 26 | nothing scoped: `18 (+) 3` = **21** |

Two things to read off it. The mitigated total at the root is 21 against a raw
26, so the benefit of a policy written two levels down reaches the top of the
tree. And at Servers the mitigated value is 18 while its children's mitigated
values sum to 20: the mitigated valuation deliberately does not have Part 2's
property, and that gap of 2 is the subject of 3.3.

The children must be combined **before** the cap is applied, not after the raw
total has been capped. Capping the raw total gives a different and wrong figure,
because it cannot see a reduction already applied below it. Take a trial where
DiskFailure loses 20 and is capped to 6, and PowerLoss loses 4. Folding the
mitigated children gives `cap18(6 (+) 4)` = 10. Capping the raw total gives
`cap18(24)` = 18. Ten is the right answer, and only the fold reaches it.

Inherent risk (Terminology 3.1) is this fold run with nothing selected, so every
node's transform does nothing and every layer is empty.

### 3.3 Layer

The **layer** at a node is the difference between what that node's own
result-stage transform produced and what it was applied to. It is the amount the
control removed at that level, and it is the figure that says what a policy is
worth.

In the worked example above, the mitigated values of Servers' children sum to 20
while Servers' own value is 18, so the layer at Servers is 2.

A node with nothing scoped to it has an empty layer, and the two figures it is
read from are the same figure.

---

## Part 4 — How mitigations compose

A result-stage transform runs on finished figures and always succeeds, so
composing two of them is ordinary function composition: apply the first, then the
second. Doing nothing is its neutral element, and an empty pipeline is how that
is written down.

A parameter-stage transform can fail. Scaling a lognormal's lower bound by a
small factor can push it below the smallest loss the system can represent, and
that has to be reported rather than quietly rounded away. So a parameter-stage
transform takes a leaf's two parts — its likelihood and its loss distribution —
and returns either the changed pair or a refusal.

Two of those compose by running the first and feeding its result into the second
if it succeeded. The do-nothing arrow returns its input unchanged, and that is
what a relative statement of "keep the likelihood, keep the severity" is.

Every parameter-stage mitigation scoped to a leaf is folded through that
composition in precedence order, and the leaf is rebuilt once from the result. A
relative statement about a part it does not name passes that part through
unchanged. An absolute replacement of one part replaces that part and passes the
other through unchanged.

Two consequences follow, and both are relied on.

**A control that is relative in one part and absolute in the other is two
mitigations, and their composition is exact.** No single mitigation says "cut the
frequency to 30% of what it was, and after the policy the loss we bear is 1 to 5
million", because the first half is relative and the second is absolute, and a
mitigation is one or the other. Writing it as two mitigations on the same leaf
produces exactly that result:

```
start                          likelihood 0.40, loss 20M–120M
relative: scale 0.3            likelihood 0.12, loss 20M–120M   severity untouched
absolute: severity 1M–5M       likelihood 0.12, loss   1M–5M    likelihood untouched
```

What that costs is bookkeeping: one authored control becomes two records, so it
has two identifiers, two names and two targeting conditions. What it does not
cost is accuracy. The composed figures are the paired statement's figures rather
than an approximation of them.

**Two mitigations changing different parts of a leaf commute.** In the example
above the relative half reads and writes only the likelihood, and the absolute
half reads and writes only the loss distribution, so running them the other way
round gives the same answer and the precedence figure does not matter. Precedence
matters only where two mitigations change the *same* part: scaling a likelihood
by 0.5 and then replacing it with 0.02 gives 0.02, while replacing and then
scaling gives 0.01.

---

## Part 5 — Composing risks, and what not to compose

You combine losses, not curves. Two levels are involved and they are different
operations.

The figures combine through the monoid of 1.2, which sums losses trial by
trial. A node is then aggregated by a construction that derives the total from
exactly the children it was handed, as Part 2 describes. Once the figures are
combined, the curve is read off them by the counting procedure of
Terminology 1.7.

A portfolio's curve is **not** the sum of its children's curves. Three reasons,
and the first is enough. A curve's values are probabilities, and adding
probabilities together does not mean anything. Beyond that, a portfolio's curve
has to account for losses landing in the same trial, which only the trial-by-trial
figures record; and whether risks strike together at all is a property of the
figures rather than of the curves read from them.

So the order is fixed: combine the losses, then read the curve.

---

## Part 6 — Sensitive values

Two kinds of sensitive value travel through the system, and they are protected in
**opposite** directions. Treating them as one class is wrong about one of them,
so the vocabulary has to come before any rule about them.

A third kind is defined here as well, although it is not sensitive and is not
protected. It belongs here because nothing in the value itself distinguishes it
from the second kind: the two are the same 26-character string, produced by the
same generator. What separates them is what the server does when a caller
presents one.

### 6.1 Trust boundary

A **trust boundary** is the line a value may not cross without being checked. A
system has several, and they are not neatly nested. The boundary around what the
service itself can see is not the same as the boundary around what appears in a
log file, because a log is read by people and tools the service never talks to:
operators, a log shipper, a dashboard. That difference is what makes the two
kinds below behave differently.

The region on either side of a boundary is a **trust zone**. A value's zone is
the side it came from: the client, the deployment's environment, the mesh, a
peer this service calls, or this service itself. Every failure the service
records names the zone of the value that failed, and that zone is what decides
whether the failure is the caller's to fix.

The zones are these:

- **Client** — the caller, through its request's body, path, headers and query.
- **Environment** — the deployment: its configuration, and the capabilities of
  the storage it was set up with. A value here is the operator's, not the
  caller's.
- **Mesh header** — the service mesh, through the identity claim it forwards
  in a request header.
- **Peer** — a service this one calls and reads answers from. There are three:
  the **store**, which holds trees and their history; the **database**, which
  holds workspace records; and the **authorization service**, which answers
  whether a user holds a permission.
- **Service** — this service's own computation over values already checked.

Take a value refused because its content is wrong. If it came from the client,
it is the caller's to fix, and the answer says what was refused. If it came from
any other zone, it is content this service did not expect from a peer, or a
fault of its own. The caller is then told only that the service failed, and the
detail goes to the server's log.

In a threat model the same words name a different thing. There a **trust
boundary** encloses components, and a control separates the principals inside it
from those outside — a network that admits only certain callers, a password, a
process edge. The two meanings give the same line at the edge of a process,
where the check every incoming value must pass is that control. Elsewhere they
differ: a database's password marks a boundary in a threat model without
checking any value, and the workspace key's narrow boundary says where one value
may travel, not which component may be reached. The threat models' meaning is
set out in `docs/dev/threat-models/TM-METHODOLOGY-CONCEPTS.md` §4.

### 6.2 Secret

A **secret** is a value where holding it *is* permission. The workspace key is
the only secret that reaches a client: a 22-character token drawn from a
cryptographic random source, its length and alphabet fixed by the encoding that
source is read through. Anyone who has it can read and write that workspace until
it expires — after 72 hours, or after an hour of no use. Both limits are this
project's defaults.

The server holds two more kinds, read from configuration: the database password
and the authorization service's token. It sends each only to that service. The
infrastructure holds the rest, such as user passwords, signing keys and mesh
certificates, and the application never sees them.

The workspace key's trust boundary is the narrowest in the system, and two
consequences follow.

**It may never be written to a log.** The cause is that a log's audience is wider
than the service. The symptom, if it happens, is a key sitting in plain text in a
file or a dashboard several people and tools can read. The fix is that the value
prints as asterisks rather than its contents, and reading the real value takes an
explicit step, which makes every such place findable.

**The workspace key does cross to the client, because that is its purpose.** A
credential you bear exists to be sent. The server returns it exactly twice — when a
workspace is created, and when its key is rotated — and those are the only two
answers that carry it. The answer to a create carries it in both its body and its
`Location` header. Where it may never appear is a failure message, which would put it in a
log and in front of a caller at once, and neither needs it.

### 6.3 Confidential identifier

A **confidential identifier** is a value that names something internally but
grants nothing. The workspace identifier is the one here: the key a workspace is
stored under, and the string embedded in the names of its storage branches.

Holding it gives no access at all, because permission comes from the key alone.
So the risk it carries is not that somebody learns a password. It is that
somebody learns a reference they could aim at. That risk has two names.

An **enumeration oracle** is any answer that lets a caller discover which
identifiers exist, by answering differently for one that does and one that does
not. Given one real identifier and a differing answer, a caller can work through
the space and map what is there.

An **insecure direct object reference** is the matching attack: supplying
somebody else's identifier and being served their data, because the server used
the submitted reference instead of deriving the right one from who the caller is.

Both need the caller to see or guess an identifier, so the protection is the
mirror image of a secret's.

**It may be logged.** A reader of a server log gains nothing by seeing it, so
storage paths, commit messages and log lines may all name it.

**It may never cross to the client, in either direction.** Not in an answer, and
not accepted from a request either — the server derives it from the key instead.
Accepting one is an enumeration oracle even when it is never echoed back, because
a request that behaves differently for a valid and an invalid identifier has
answered the question by behaving differently.

### 6.4 Resource name

A **resource name** names one thing inside a scope that has already been chosen.
A tree's identifier is one. So are a node's and a mitigation's.

Reading a tree shows the two stages that make this different from the value
above. A request arrives naming a key and a tree. The server resolves the key to
a workspace first, which fixes the scope. Only then does it ask whether that
workspace contains that tree.

Suppose the caller submits a tree identifier belonging to somebody else's
workspace. It is not among the resolved workspace's trees, so the lookup finds
nothing — the same nothing returned for a tree identifier that was never issued
to anyone. No step in the process distinguishes those two cases, so there is no
difference in the answer, its shape, or its timing to tell them apart.

A resource name is returned to callers and accepted from them. That is not an
exception to the rule just stated for confidential identifiers. It falls outside
that rule, for the reason in 6.5.

### 6.5 Selector and proof

Two jobs are in play, and each of the three values above does a different subset
of them.

**Selecting** is answering which tenant's data a request touches. **Proving** is
establishing that the caller is allowed to touch it.

The workspace key does both. The server looks the key up and gets a workspace,
which is the selecting. That the caller held the key at all is the entitlement,
which is the proving.

The workspace identifier is what that lookup returns. It selects, because every
storage path and branch name is built from it. It proves nothing, because
permission comes from the key alone.

A tree identifier does neither. It names something within a scope that has
already been selected and already been proved.

So the precise statement is this: the key is selector plus proof, the workspace
identifier is selector without proof, and a tree identifier is neither. That is
the asymmetry, and it is not about which values are secret.

Nothing in the values themselves would tell you any of this. The workspace
identifier and a tree identifier are both 26-character sortable identifiers, a
format fixed by the specification they follow, and both come from an ordinary
random number generator rather than a cryptographic one — a deliberate choice,
because an identifier is not a credential. The safety of a workspace identifier
was therefore never its unguessability. Tree and node identifiers come from the
same generator and are returned to callers, so values of that shape and that
quality already cross to the client.

### 6.6 The test that decides confinement

One question decides whether an identifier has to be withheld:

> Does presenting the identifier make the server widen what it looks at?

Run it on a tree identifier. A caller presents one from another workspace. The
server checks it against the trees of the workspace the key already resolved to,
does not find it, and answers as it would for an identifier that does not exist.
The server looked at exactly the same data either way, so nothing widened.

Run it on a workspace identifier. If a request accepted one, the server would
widen as far as the submitted value said, because that value *is* the scope. The
caller would then be choosing the tenant, which is the job the credential exists
to do.

### 6.7 The three side by side

| | a server log | crossing to the client |
|---|---|---|
| **secret** — workspace key | never: the log's audience is wider than the service | yes, in the two answers that mint it; never in a failure message |
| **confidential identifier** — workspace identifier | permitted: holding it grants nothing | never, in either direction |
| **resource name** — tree, node, mitigation identifier | permitted | yes, in both directions |

The one place both sensitive kinds are forbidden is a message a caller can read.
A secret there reaches a log and a caller at once; a confidential identifier
there hands over the reference the rules above exist to withhold.

### 6.8 Why the rule holds when nothing is exploitable today

Holding a workspace identifier gains an attacker nothing at present. The
component that owns workspace records has no lookup that takes an identifier at
all: every way in takes the key. The one lookup that resolved a workspace from an
identifier alone, with no capability check, had no caller and was deleted.

So the rule is not stopping an attack that works today. It is stopping a feature
that has not been written yet, and a worked example shows how.

Somebody is asked to build a page listing the workspaces a person owns. If the
identifier were already in answers, it would be the value nearest to hand, and
the obvious route is a request that names the workspace identifier in its path.
The scope of that request now comes from the path rather than from the key. The
capability check is then absent by construction rather than by oversight, which
is the harder kind of absence to notice when reviewing.

Because nothing returns the identifier today, that author has to add the exposure
first, deliberately, in a change a reviewer can see. The control is on the design
rather than on an attacker.

A resource name cannot become the same trap. No lookup of a tree skips the
workspace, so even a request that named only a tree would still have to resolve a
workspace from somewhere, and the only thing that resolves one is the key.

The same reasoning is what makes a tree identifier free to return in a failure
message. A request that names a tree in its path and carries a query the server
refuses is answered with a message naming that tree. The caller supplied that
value in the request being answered, so the answer adds nothing to what the
caller already held.

---

## Part 7 — Serving a request for a workspace

A request for a workspace's data needs three jobs done, in a fixed order. They
are named apart here because each needs different things, and so each can be
given to a different component. Which component does which job is a property of
how the system is deployed. What each job is does not change.

### 7.1 Key resolution

**Key resolution** is finding the workspace a workspace key belongs to. The key
arrives in the request's path. It is hashed, and the hash is looked up among the
workspace records. The answer is one workspace, or nothing.

This is the selecting and the proving of 6.5 done in one step. Finding a record
selects the workspace, and the caller having held a key that matches is the
entitlement.

Key resolution needs the workspace records and nothing else. It reads no tree
and runs no simulation.

### 7.2 Routing

**Routing** is delivering the request to the process that serves the workspace
key resolution found.

Routing needs the answer of key resolution and nothing else. It reads no
workspace record itself and no tree. It decides nothing about entitlement,
because that was settled one step earlier.

### 7.3 Request handling

**Request handling** is doing what the request asks: reading or changing the
workspace's trees in the store, running the simulation, and answering.

Request handling needs the store, and it needs to know which workspace the
request is for. It is the only one of the three jobs that touches a tree.

### 7.4 Resolver and router

A **resolver** is a component whose only job is key resolution. It is asked
which workspace a key belongs to and it answers. It forwards no request.

A **router** is a component whose job is routing. It receives the request and
passes it on.

The two are different components wherever they exist separately, and the
difference matters: every request passes through a router, while a resolver is
only asked a question about it.

### 7.5 Where the three jobs are done

One server process does all three, and it does not separate them. There is no
resolver and no router as a component of their own.

Take a request to read one tree. It arrives at the server carrying a key and a
tree identifier. The server resolves the key to a workspace. Routing has nothing
to decide, because that same process serves every workspace, so the request is
already where it will be handled. The server then reads the tree from the store
and answers.

So key resolution is a step inside the server, routing is the trivial case of
one destination, and request handling is the rest of the server.

### 7.6 Creating a workspace

**Creating a workspace** is the one request that carries no key, because the
workspace it concerns does not exist yet. Key resolution therefore has nothing
to resolve.

The server that receives the request does the whole job. It writes the workspace
record, mints the key, writes the first tree to the store, and answers with the
key and the tree. This is one of the two answers that carry the key (6.2).

Creation is where routing first has something to settle: the first tree must be
written to the store that will hold this workspace's trees. With one server and
one store there is only one place it can go.
