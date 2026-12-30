# API guide

This guide shows how to use Risquanter's HTTP API: create a workspace and a
tree, read figures, run a query, and add mitigations. Every endpoint is listed
at the end. What to put in a leaf or a mitigation is explained in the
[Modelling guide](MODELLING-GUIDE.md), and the [Guided tour](GUIDED-TOUR.md)
runs history, scenarios and mitigations as one scripted sequence.

The server also serves an interactive reference of every endpoint, with its
request and response schemas, at `/docs`: http://localhost:18080/docs on the
stack the README starts.

## Before you start

The examples target the stack started with
`docker compose --profile frontend up -d --wait`. Its frontend, on
`localhost:18080`, passes every API path on to the server. The bare server,
started with `docker compose up -d register-server`, answers on `localhost:8090`
instead.

The examples use [httpie](https://httpie.io/) (`http`) or [curl](https://curl.se/)
with [jq](https://jqlang.org/). The scripts in [`examples/`](../../examples/README.md)
send every request below in both forms.

Every request about a tree names a branch in the `X-Branch` header: `main`, or
the name of a scenario. A request without it is refused with `400`.

## 1. Create a workspace and its first tree

A workspace holds trees, and its key is the credential for all of them. One
request creates the workspace and its first tree. The tree below has a root
portfolio, Operations, with two portfolios under it, IT Risk and Third Party
Risk, and two leaves under each:

```bash
http POST localhost:18080/workspaces \
  name="Operational Risk Model" \
  portfolios:='[
    {"name": "Operations", "parentName": null},
    {"name": "IT Risk", "parentName": "Operations"},
    {"name": "Third Party Risk", "parentName": "Operations"}
  ]' \
  leaves:='[
    {"name": "Cyber Breach", "parentName": "IT Risk", "probability": 0.2,
     "distributionShape": {"distributionType": "Lognormal", "minLoss": 500000, "maxLoss": 8000000}},
    {"name": "Ransomware", "parentName": "IT Risk", "probability": 0.1,
     "distributionShape": {"distributionType": "Metalog",
       "percentiles": [0.25, 0.5, 0.75, 0.95],
       "quantiles": [200000, 1000000, 4000000, 15000000], "terms": null}},
    {"name": "Supply Chain Disruption", "parentName": "Third Party Risk", "probability": 0.15,
     "distributionShape": {"distributionType": "Lognormal", "minLoss": 300000, "maxLoss": 3000000}},
    {"name": "Regulatory Fine", "parentName": "Third Party Risk", "probability": 0.08,
     "distributionShape": {"distributionType": "Lognormal", "minLoss": 100000, "maxLoss": 2000000}}
  ]' \
  newMitigations:='[]'
```

`newMitigations` lists the [mitigations](TERMINOLOGY.md#21-mitigation) the
request adds, and the empty list adds none. The key is required, so a body
without it is refused with `400`.

The server answers `201 Created`. The `Location` header is `w/{key}`, a
reference relative to `/workspaces` that resolves to the new workspace's
address. The body carries the workspace key and the new tree's id and name:

```json
{
  "workspaceKey": "aB3x7kLm2Pq9RwZvNsYt8u",
  "tree": { "id": "01J...", "name": "Operational Risk Model" },
  "expiresAt": "2026-04-22T10:00:00Z",
  "seedEntityId": 1
}
```

The workspace key is a 22-character token. Whoever holds it can read and change
the workspace, so treat it as a password. The workspace expires at `expiresAt`,
or after a period of no use; the limits are in
[Configuration](../operate/CONFIGURATION.md).

`seedEntityId` keeps this workspace's random streams apart from every other
workspace's (see [Random stream](TERMINOLOGY.md#16-random-stream)). To reproduce
another workspace's figures, create the new workspace with that workspace's
number: `POST /workspaces?seedEntityId=<n>`. Together with the leaves' own
seeds, which a tree read returns as `seedVarId`, it fixes every random number a
tree draws.

Keep both values for the later requests:

```bash
export WS_KEY=aB3x7kLm2Pq9RwZvNsYt8u
export TREE_ID=01J...
```

## 2. Read a tree

```bash
http GET "localhost:18080/w/$WS_KEY/risk-trees/$TREE_ID" "X-Branch: main"
```

This returns the tree's id and its name. `GET .../structure` returns the whole
tree: its nodes with their ids, its mitigations and the nodes each mitigation
reaches. Figures come from the two analysis reads in step 4.

A tree the workspace holds but the named branch lacks answers `404` with a body
whose `kind` is `TreeNotOnBranch`.

## 3. Run a query

A [query](TERMINOLOGY.md#33-query) asks whether enough of a tree's nodes meet a
condition. It is sent as the `query` field of a POST:

```bash
curl -s -X POST -H "X-Branch: main" -H 'Content-Type: application/json' \
  "http://localhost:18080/w/$WS_KEY/risk-trees/$TREE_ID/query" \
  -d '{"query": "Q[>=]^{1/3} x (leaf(x), gt_loss(p99(x, \"inherent\"), 5000000))"}' | jq .
```

The answer says whether the query is satisfied, the proportion found, and the
matching nodes:

```json
{
  "satisfied": true,
  "proportion": 0.5,
  "matches": [
    { "nodeId": "<Cyber Breach node id>", "cappedMeanLoss": 412000 },
    { "nodeId": "<Ransomware node id>", "cappedMeanLoss": 96000 }
  ],
  "rangeSize": 4,
  "satisfyingCount": 2,
  "queryEcho": "Q[>=]^{1/3} x (leaf(x), gt_loss(p99(x, \"inherent\"), 5000000))"
}
```

The matches are ordered by `cappedMeanLoss`, largest first. That figure is the
node's mean inherent loss with each trial's loss capped at the node's own 99.5th
percentile, and the two figures above are illustrations. `rangeSize` is the
number of nodes in the query's range, and `satisfyingCount` is how many of them
meet the condition. The query runs against the head of the branch the
`X-Branch` header names. Add `?at=<commit hash>` to run it against an earlier
commit of that branch.

The `query` field holds at most 2 048 characters, a limit chosen by this
project, and a longer one is refused with `400`. The language is described in
the [VQL reference](VQL-REFERENCE.md).

## 4. Mitigations

This section adds mitigations to the tree from step 1, reads which nodes each
one reaches, and reads a node's figures under them. Every request and answer
below was run against a server. Identifiers are shown as `<IT Risk id>` and
similar, because each workspace gets its own.

### Replacing a tree

A tree is changed by sending it whole, with `PUT /w/{key}/risk-trees/{treeId}`.
Portfolios, leaves and mitigations each come in two lists. `portfolios`,
`leaves` and `mitigations` list each stored one to keep, by its `id`.
`newPortfolios`, `newLeaves` and `newMitigations` list each one to add, with no
`id`, and the server assigns one. A stored mitigation that neither list names is
deleted. So to keep a tree's mitigations, send back every
one its structure read returned.

An absolute statement is the one exception to sending it back as read. Its
`target` is written by the server from its `anchor`, and the read shows it, but
a request that sends a `target` with an absolute statement is refused with
`422` at that entry. Send an absolute statement back without its `target`. Every
other mitigation needs its `target`, and one sent without it is refused with
`422` as required. A `target` holds at most 2 048 characters, and a longer one
is refused with `422` at that entry.

A `400` means the body could not be read at all. A `422` means the body was read
and one or more of its entries was refused. A `422` body lists every refused
entry together, each with its location in the request, so one answer reports all
of them.

### What a mitigation holds

Each entry in `newMitigations` has four fields:

| Field | What it holds |
|---|---|
| `name` | A display name, unique within the tree. |
| `target` | The [targeting predicate](TERMINOLOGY.md#28-targeting-predicate): a condition over one node, `x`, written in the query language. It names nodes by identifier only, with `node_id("…")`. |
| `spec` | What the mitigation does, with `stage` naming one of three kinds (below). |
| `precedence` | An integer fixing the order mitigations apply in at one node. Lower applies first. `-1000`, `0` and `1000` are the three values this project names. |

The `spec` is one of three kinds, named by `stage`:

- `LeafRelative` changes a leaf's figures by a fraction before it is simulated.
  `likelihood` is `{"op": "Keep"}` or `{"op": "Scale", "factor": f}`. `severity`
  is `{"op": "Keep"}` or `{"op": "ScaleSeverity", "factor": f}`. A factor is
  greater than 0 and at most 1, because a mitigation reduces a figure and cannot
  remove it.
- `ResultStage` changes the losses already simulated, at any node. `pipeline`
  lists between one and ten steps, applied in order. Each step is one of
  `{"op": "CapLosses", "cap": n}`, `{"op": "ApplyDeductible", "deductible": n}`,
  `{"op": "ScaleLosses", "factor": f}`, `{"op": "FilterBelowThreshold", "threshold": n}`
  and `{"op": "InsurancePolicy", "deductible": n, "limit": n}`. What each step
  leaves you bearing is in
  [the five result-stage operations](TERMINOLOGY.md#24-the-five-result-stage-operations).
- `LeafAbsolute` is an
  [absolute statement](TERMINOLOGY.md#26-relative-and-absolute-statements): it
  states one leaf's figures after the control. It is described under "Absolute
  statements" below.

Which kind states what you believe a control does is the subject of the
[Modelling guide](MODELLING-GUIDE.md#choosing-what-a-mitigation-says).

### Add two mitigations

Send the tree back with `PUT`, keeping every node by its `id`, and list the new
mitigations in `newMitigations`:

```json
"mitigations": [],
"newMitigations": [
  {
    "name": "Endpoint hardening",
    "target": "leaf(x) /\\ descendant_of(x, node_id(\"<IT Risk id>\"))",
    "spec": {
      "stage": "LeafRelative",
      "likelihood": { "op": "Scale", "factor": 0.5 },
      "severity": { "op": "Keep" }
    },
    "precedence": 0
  },
  {
    "name": "Cyber policy",
    "target": "eq(x, node_id(\"<IT Risk id>\"))",
    "spec": {
      "stage": "ResultStage",
      "pipeline": [ { "op": "InsurancePolicy", "deductible": 250000, "limit": 2000000 } ]
    },
    "precedence": 0
  }
]
```

"Endpoint hardening" halves the likelihood of every leaf under IT Risk. "Cyber
policy" is an insurance policy on the IT Risk portfolio's total: you bear the
first 250 thousand of a loss, the policy covers the next 2 million, and anything
beyond that is yours again.

The server answers `200` with the tree's id and name, and gives each mitigation
an `id`.

### Read which nodes each mitigation reaches

The structure read returns the stored mitigations under `tree.mitigations`, and
beside the tree it returns `mitigationScopes`:

```bash
curl -s -H "X-Branch: main" "http://localhost:18080/w/$WS_KEY/risk-trees/$TREE_ID/structure" | jq '.mitigationScopes'
```

```json
[
  {
    "mitigationId": "<Endpoint hardening id>",
    "outcome": { "kind": "Resolved", "scope": [ "<Ransomware id>", "<Cyber Breach id>" ] }
  },
  {
    "mitigationId": "<Cyber policy id>",
    "outcome": { "kind": "Resolved", "scope": [ "<IT Risk id>" ] }
  }
]
```

`scope` is the mitigation's [resolved scope](TERMINOLOGY.md#29-resolved-scope):
the nodes its predicate holds for in this version of the tree, kept to leaves
for a `LeafRelative` mitigation.

The scope is worked out again for every version. Add a leaf "Phishing" under IT
Risk in the next `PUT`, keeping both mitigations by sending each one back in
`mitigations` as the read returned it. The structure read then lists three
leaves in Endpoint hardening's scope, and nothing about the mitigation had to
change.

Two more changes show what the predicate depends on:

- Rename IT Risk. Every scope stays the same, because the predicate names the
  portfolio by its identifier, and a rename keeps the identifier.
- Delete a node a predicate names. The node leaves the scope, the rest of the
  predicate still applies, and nothing is reported. A mitigation targeting
  `leaf(x) /\ descendant_of(x, node_id("<Third Party Risk id>"))` reaches no
  node once Third Party Risk and its leaves are deleted. Its scope is `[]`, and
  it stays stored.

### Read figures under a selection

A [selection](TERMINOLOGY.md#32-selection) says which mitigations a read
applies. Both analysis reads state it in the body. It is an object whose `kind`
field names one of three cases:

| `kind` | Applies |
|---|---|
| `Inherent` | no mitigation. This is [inherent risk](TERMINOLOGY.md#31-inherent-risk-and-residual-risk). |
| `Residual` | every mitigation the tree holds, each at every node in its scope. This is residual risk. |
| `Selected` | the mitigations named in `mitigations`, an object keyed by mitigation id. |

Each entry of `mitigations` carries a `scope`. `{"scope": "FullScope"}` applies
the mitigation at every node in its scope. `{"scope": "NodesOnly", "nodes": [...]}`
applies it at the listed nodes and at no other, and the list holds at least one
node.

The exceedance read gives one node's chance of a loss at or above a threshold:

```bash
curl -s -X POST -H "X-Branch: main" -H 'Content-Type: application/json' \
  "http://localhost:18080/w/$WS_KEY/risk-trees/$TREE_ID/nodes/<IT Risk id>/prob-of-exceedance?threshold=1000000" \
  -d '{"selection": {"kind": "Residual"}}' | jq .
```

IT Risk's chance of a loss of at least 1 million under three selections, after
Phishing was added:

| `selection` | Answer |
|---|---|
| `{"kind": "Inherent"}` | `{"probability": 0.204, "withMitigations": []}` |
| `{"kind": "Residual"}` | `{"probability": 0.0354, "withMitigations": ["<Endpoint hardening id>", "<Cyber policy id>"]}` |
| `{"kind": "Selected", "mitigations": {"<Endpoint hardening id>": {"scope": "NodesOnly", "nodes": ["<Cyber Breach id>"]}}}` | `{"probability": 0.1276, "withMitigations": ["<Endpoint hardening id>"]}` |

`withMitigations` lists the selected mitigations whose scope covers this node or
a node below it. The exact probabilities depend on the workspace's
[seed entity id](TERMINOLOGY.md#16-random-stream), so another workspace gives
other figures for the same tree.

The curve read, `POST /w/{key}/risk-trees/{treeId}/nodes/lec-multi`, takes a
list named `valuations`. Each entry holds one selection and the nodes to draw
under it:

```json
{
  "valuations": [
    { "selection": { "kind": "Inherent" }, "nodeIds": ["<IT Risk id>"] },
    { "selection": { "kind": "Selected", "mitigations": { "<Cyber policy id>": { "scope": "FullScope" } } },
      "nodeIds": ["<IT Risk id>"] }
  ]
}
```

The answer mirrors the request. It holds one entry per valuation, in the
request's order, and each entry holds its selection and one curve per node:

```json
{
  "valuations": [
    { "selection": { "kind": "Inherent" },
      "curves": { "<IT Risk id>": { "curve": { "…": "…" }, "withMitigations": [] } } },
    { "selection": { "kind": "Selected", "mitigations": { "<Cyber policy id>": { "scope": "FullScope" } } },
      "curves": { "<IT Risk id>": { "curve": { "…": "…" }, "withMitigations": ["<Cyber policy id>"] } } }
  ]
}
```

Every curve in one answer is sampled at the same loss thresholds, so curves from
different valuations can be drawn on one chart. A node that no selected
mitigation reaches still has its curve under that selection, with an empty
`withMitigations`.

Three rules bound a curve request. It holds between 1 and 16 valuations, a limit
this project chose. No two valuations state the same selection: to draw more
nodes under one selection, list them all in that valuation's `nodeIds`. Every
valuation lists at least one node.

A request that breaks one of the first two rules, or that leaves out
`selection`, is answered `400`. A valuation that lists no node is answered
`422`. A `Selected` selection naming a mitigation the tree does not hold is
answered `422`, and the body names every such mitigation.

Both reads take `?at=<commit hash>` to read an earlier commit of the branch.

### Absolute statements

An absolute statement says "after this control, this leaf *is* these figures".
It is written against one stored leaf, named in `anchor`, and it carries no
`target`. The server writes the target from the anchor. A tree being created has
no stored leaf yet, so an absolute statement can be added only by a `PUT`:

```json
"newMitigations": [
  {
    "name": "Cyber Breach after the policy",
    "spec": {
      "stage": "LeafAbsolute",
      "replacement": {
        "replaces": "Severity",
        "shape": { "distributionType": "Lognormal", "minLoss": 100000, "maxLoss": 1000000 }
      },
      "anchor": "<Cyber Breach id>",
      "stamp": { "kind": "KeepIfUnchanged" }
    },
    "precedence": 1000
  }
]
```

`replacement` replaces the likelihood, the loss distribution, or both, named by
`replaces`:

- `{"replaces": "Likelihood", "probability": p}`, where `p` is greater than 0
  and at most 1;
- `{"replaces": "Severity", "shape": { … }}`, with a shape as a leaf's
  `distributionShape`;
- `{"replaces": "Both", "probability": p, "shape": { … }}`.

The structure read shows the statement with the target the server wrote,
`eq(x, node_id("<Cyber Breach id>"))`, and with a `baseStamp`. The base stamp is
the fingerprint of the leaf as it stood when the statement was written.

Now re-estimate Cyber Breach to a loss range of 2 to 30 million and save the
tree, sending the statement back unchanged. The structure read then lists the
statement's id in `staleMitigationIds`. Its figures were stated for a leaf that
no longer has those figures, and it is
[stale](TERMINOLOGY.md#26-relative-and-absolute-statements) until its author
re-affirms it.

To re-affirm it, send it back with `"stamp": {"kind": "Restamp"}`. The server
records the leaf's current fingerprint, and `staleMitigationIds` is empty again.
`KeepIfUnchanged` keeps the stored stamp while the replacement and the anchor
are unchanged, which is what a save that does not touch the statement sends.

Deleting the anchor leaf leaves the statement stored with an empty scope. It is
not reported as stale, because there is no leaf left for its figures to disagree
with.

## 5. History and scenarios

On the persistent stack every save of a tree is a commit, and a scenario is a
branch of the whole workspace. The reads in steps 2 to 4 take `?at=<commit
hash>` to read an earlier commit. The history, the list of changed nodes, a
revert, and the scenario requests are run one by one in the
[Guided tour](GUIDED-TOUR.md), steps 4 and 5. The in-memory stack keeps no
history: it refuses a read at an earlier commit, a revert, and every request on
a scenario.

## Every endpoint

`{key}` is the workspace key and `{treeId}` a tree's id. Every route under
`/w/{key}/risk-trees` takes the `X-Branch` header, except the list of changed
nodes, which names its two branches as query parameters.

| Method and path | What it does |
|---|---|
| `POST /workspaces` | Creates a workspace and its first tree. `?seedEntityId=<n>` sets the workspace's seed entity id. |
| `POST /w/{key}/rotate` | Issues a new workspace key. The old key stops working at once. |
| `DELETE /w/{key}` | Deletes the workspace and all its trees. |
| `GET /w/{key}/risk-trees` | Lists the trees on the branch. |
| `POST /w/{key}/risk-trees` | Creates a tree. |
| `GET /w/{key}/risk-trees/{treeId}` | The tree's id and name. |
| `GET /w/{key}/risk-trees/{treeId}/structure` | The whole tree, its mitigations and their scopes. Takes `?at=`. |
| `PUT /w/{key}/risk-trees/{treeId}` | Replaces the tree. |
| `DELETE /w/{key}/risk-trees/{treeId}` | Deletes the tree. |
| `GET /w/{key}/risk-trees/{treeId}/history` | The tree's commits on the branch, oldest first. `?n=` limits how many. |
| `GET /w/{key}/risk-trees/{treeId}/changed-nodes` | The nodes that differ between two versions, named by `?a=`, `?aAt=`, `?b=` and `?bAt=`. |
| `POST /w/{key}/risk-trees/{treeId}/revert` | Writes a chosen earlier commit of the tree forward as a new commit. |
| `POST /w/{key}/risk-trees/{treeId}/nodes/{nodeId}/prob-of-exceedance` | One node's chance of a loss at or above `?threshold=`, under a selection. Takes `?at=`. |
| `POST /w/{key}/risk-trees/{treeId}/nodes/lec-multi` | Curves for several nodes under several selections. Takes `?at=`. |
| `POST /w/{key}/risk-trees/{treeId}/query` | Runs a query. Takes `?at=`. |
| `POST /w/{key}/scenarios` | Creates a scenario. |
| `GET /w/{key}/scenarios` | Lists the scenarios. |
| `GET /w/{key}/scenarios/{name}/merge-preview` | What a merge of the scenario into main would change, and any conflicts. |
| `POST /w/{key}/scenarios/{name}/merge` | Merges the scenario into main. |
| `DELETE /w/{key}/scenarios/{name}` | Deletes the scenario. |
| `POST /distribution/preview` | Samples a loss distribution from a leaf's figures, for a preview. Needs no workspace. |
| `GET /health` | Reports whether the server is up. |
| `DELETE /admin/workspaces/expired` | Removes expired workspaces. An operator's endpoint. |

The request and response bodies of each are in the reference at `/docs`.

## A larger tree

[`examples/demo-enterprise-curl.sh`](../../examples/demo-enterprise-curl.sh) and
its httpie twin build a financial services tree of 21 leaves under 10 portfolios
and the root, and run queries on it. The [VQL reference](VQL-REFERENCE.md) uses
it for its larger examples.

```
Enterprise Risk  (root)
├── Operational Risk
│   ├── Technology and Cyber
│   │   ├── Ransomware Attack             metalog 15%  P25=$500K P50=$2M P75=$8M  P95=$25M
│   │   ├── Cloud Provider Outage         lognorm 30%  $200K–$4M
│   │   ├── Data Breach - PII             lognorm 10%  $1M–$15M
│   │   └── Insider Threat                lognorm  5%  $2M–$20M
│   ├── Process and People
│   │   ├── Key Person Departure          lognorm 20%  $100K–$800K
│   │   ├── Internal Fraud                metalog  8%  P25=$200K P50=$1M P75=$4M  P95=$18M
│   │   └── Process Failure               lognorm 25%  $50K–$500K
│   └── Third-Party and Supply Chain
│       ├── Critical Vendor Failure       lognorm 12%  $500K–$5M
│       ├── Outsourcing SLA Breach        lognorm 20%  $100K–$1.5M
│       └── Concentration Risk            metalog  8%  P25=$1M   P50=$4M          P95=$18M
├── Financial Risk
│   ├── Market Risk
│   │   ├── Equity Portfolio Drawdown     metalog 35%  P25=$1M P50=$4M P75=$12M  P95=$28M
│   │   └── FX Adverse Move               lognorm 40%  $500K–$8M
│   ├── Credit Risk
│   │   ├── Counterparty Default          lognorm  5%  $3M–$30M
│   │   └── Credit Downgrade Wave         metalog 15%  P25=$800K P50=$3M          P95=$20M
│   └── Liquidity Risk
│       └── Funding Squeeze               lognorm  8%  $2M–$25M
├── Compliance and Legal Risk
│   ├── Regulatory Action                 lognorm 12%  $2M–$50M
│   ├── Litigation                        metalog  8%  P25=$300K P50=$2M P75=$8M  P95=$40M
│   └── GDPR / Data Protection Fine       lognorm 15%  $500K–$10M
└── Strategic and Reputational Risk
    ├── ESG Controversy                   lognorm 10%  $1M–$12M
    ├── M and A Integration Failure       lognorm  5%  $5M–$40M
    └── Product Recall / Liability        metalog  6%  P25=$1M   P50=$5M          P95=$35M
```
