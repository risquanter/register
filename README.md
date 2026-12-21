# Risquanter

[![Last commit](https://img.shields.io/github/last-commit/risquanter/register)](https://github.com/risquanter/register/commits/main)
[![License: AGPL v3](https://img.shields.io/badge/License-AGPL_v3-blue.svg)](LICENSE.md)

Risquanter is a quantitative risk register. It models an organisation's risks as
a hierarchy: single risk events, and the portfolios that aggregate them. It
turns experts' estimates of single risks into the chance of losing a given
amount across the whole organisation, and it shows how much each control
changes that chance.

Risquanter is work in progress. Today its risks come from experts' estimates,
which model risk top down. The next step is to derive risks bottom up from the
technical records a security team already keeps: software bills of materials,
threat models and exploitation scores. Both views would then meet in one
quantitative model. The [roadmap](docs/ROADMAP.md) describes these features.

## What it does

A risk hierarchy is a tree. A leaf is one risk: the likelihood that its event
happens in a year, and a range for the loss when it does. A portfolio groups
risks, such as a business unit, a region or a category of threat. Its loss is
the sum of the losses below it.

Risquanter simulates the tree ten thousand times, and each trial is one possible
year. From the trials it draws a loss exceedance curve at every node. The curve
answers one question: how likely is a loss of at least this amount in a year?

Mitigations model the effect of controls. A mitigation lowers a risk's
likelihood or its loss. It can also act on a portfolio's simulated losses, as a
cap, a deductible or an insurance policy does. Mitigations are stored beside the
risks and leave the risks' own figures unchanged. A node's curve can therefore
be drawn with no mitigation applied (inherent risk), with every mitigation
applied (residual risk), or with a set of mitigations you choose. The curves can
be compared on one chart, which shows what one control is worth.

Available today:

- Risk hierarchies of any depth, with portfolios for business units, regions or
  threat categories, and risks as leaves.
- Risks stated in the expert's terms: a 90% range for the loss, or several
  percentiles. Risquanter fits the distribution.
- A loss exceedance curve and summary figures at every node: the average annual
  loss, and the 1-in-20 and 1-in-100 losses.
- Mitigations that choose the risks they cover by a rule, such as "every risk
  under Cyber". A risk added under Cyber later is covered without editing the
  mitigation.
- Queries that analyse the hierarchy for business decisions, written in
  Risquanter's query language, VQL. The risks that match are drawn on the chart.
  For example:
  - "Do at least half of IT Risk's risks carry a 1-in-20 loss above $2M?"
  - "Does MFA and awareness training alone lower the 1-in-20 loss of at least a
    third of the risks?"
  - "Are at most a third of the risks covered by no mitigation?"
- An audit trail on the persistent store. Every save, revert and delete of a
  tree is a new, immutable version, and nothing is overwritten. A revert writes
  the old version forward as a new one.
- Time travel. Read a tree and its figures at any earlier version, and list the
  risks that changed between two versions.
- Scenarios. A scenario is a named copy of the workspace's trees, where a change
  can be tried apart from the main line and merged back when accepted.
- Comparison across scenarios and history. Up to three trees are shown side by
  side or overlaid, each at its own scenario and point in history, so you can
  see how the risk landscape changed.
- Reproducible figures. A workspace gives the same figures on every read.
  Editing one risk leaves every other risk's simulated losses unchanged.
- A browser app, and an HTTP API with an interactive reference.

## Try it

You need git, curl, jq, and Docker with Compose 2.20.0 or later. The compose
files use `depends_on`'s `required` attribute, which needs that version. There
are no published images: the first start builds every image from source and
takes 10 to 15 minutes.

```bash
git clone https://github.com/risquanter/register.git && cd register
docker build -f containers/builders/Dockerfile.graalvm-builder \
  -t local/graalvm-builder:25 containers/builders/
docker compose --profile frontend up -d --wait
./examples/demo-simple-curl.sh
```

The script creates a workspace with a tree of four risks, runs a set of
queries, and prints the workspace's address in the app. Open that address in a
browser. The API reference is at http://localhost:18080/docs. Stop the stack
with `docker compose --profile frontend down`.

This stack keeps its data in memory. History, scenarios and the audit trail need
the persistent stack, described in
[Persistent setup](docs/operate/PERSISTENT-SETUP.md).

## Where to go next

| You want to | Read |
|---|---|
| See every feature in one sequence | [Guided tour](docs/user/GUIDED-TOUR.md) |
| Learn how to state a risk and a mitigation | [Modelling guide](docs/user/MODELLING-GUIDE.md) |
| Call the API | [API guide](docs/user/API-GUIDE.md), and `/docs` on a running stack |
| Write queries | [VQL reference](docs/user/VQL-REFERENCE.md) |
| Use the browser app | [UI guide](docs/user/UI-GUIDE.md) |
| Look up a term | [Terminology](docs/user/TERMINOLOGY.md) |
| Run the example scripts | [examples/](examples/README.md) |
| Keep data, configure, deploy | [docs/operate/](docs/operate/) |
| Change the code | [Development setup](docs/dev/DEVELOPMENT-SETUP.md), [Architecture](docs/dev/ARCHITECTURE.md) |

## Direction

Next, Risquanter is to read software bills of materials and CycloneDX threat
models as sources of risks, and to derive a risk's baseline likelihood from EPSS
exploitation scores. After that come governance records with controls held apart
from mitigations, the return on a mitigation's cost, and decision support.
Further out, assets become part of the model. The [roadmap](docs/ROADMAP.md)
explains each.

## License

AGPL-3.0. Commercial licences: danago@risquanter.com.
