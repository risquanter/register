# Risquanter

[![Last commit](https://img.shields.io/github/last-commit/risquanter/register)](https://github.com/risquanter/register/commits/main)
[![License: AGPL v3](https://img.shields.io/badge/License-AGPL_v3-blue.svg)](LICENSE.md)

Risquanter is a quantitative risk register. It models an organisation's risks as
a hierarchy: single risk events, and the portfolios that aggregate them. An
expert states a risk as a likelihood and a loss range, or a few percentiles.
Risquanter fits the distribution and simulates the hierarchy into the chance of
losing a given amount, at every level.

Mitigations are specified declaratively. One can be as plain as scaling a risk's
likelihood, or it can capture how an insurance policy works: a deductible, a
limit, and the loss that returns above the limit. The same risk hierarchy can be
valued before controls are applied, after all of them, or under any set you
choose, which shows what one control is worth.

Risquanter's query language admits only expressions that are sound over a
simulation. The loss that two risks exceed together once in 20 years is not the
sum of their once-in-20-years losses. So the language has no way to express
that sum, where a spreadsheet or a database adds the two figures without
complaint. The language also asks about losses under controls you have modelled
but not bought. No table holds those rows.

Every version of a risk hierarchy is kept, in persistent mode and for as long
as its workspace lives. Any historical state can be read again and compared
with today's, or with a scenario that is still under consideration.

Risquanter is work in progress. Today its risks come from experts' estimates,
which model risk top down. The next step is to derive risks bottom up from the
technical records a security team already keeps: software bills of materials,
threat models and exploitation scores. Both views would then meet in one
quantitative model. The [roadmap](docs/ROADMAP.md) describes these features.

## What it does

- Risk hierarchies of any depth. A leaf is one risk. A portfolio groups risks,
  such as a business unit, a region or a category of threat, and its loss is
  the sum of the losses below it.
- Risks stated from expert judgement. A risk is a likelihood for the year and a
  loss distribution. The expert states the loss as a 90% range, and Risquanter
  fits a lognormal distribution to it. Or the expert states quantiles drawn
  from experience: "one time in ten the loss is under $1M, half the time under
  $5M, one time in ten above $25M". Risquanter then fits a metalog distribution
  through the stated points.
- Monte Carlo simulation that returns a loss distribution at every node, not
  only a point estimate. Each trial is one possible year. The number of trials
  is configurable, and the default is ten thousand.
- A loss exceedance curve at every node: the chance of a loss of at least a
  given amount in a year. Each node also shows its average annual loss and its
  1-in-20 years and 1-in-100 years losses.
- Mitigations.
  - A mitigation changes a risk's likelihood or loss before the simulation. Or
    it changes the simulated losses of any node, a portfolio's total included,
    as a cap, a deductible, a scale, a threshold filter or an insurance policy.
  - A mitigation specifies the risks it covers by a user-defined rule, such as
    "every risk under Cyber". A risk added there later is covered.
  - A portfolio's mitigated loss is computed from its children's mitigated
    losses, so a control low in the hierarchy shows in every total above it.
- Inherent risk, residual risk, and any selection between. Mitigations are
  stored beside the risks. A curve can show the inherent risk, the effect of
  every mitigation at once, or the effect of a set you choose. These views can
  be compared on one chart.
- Queries, written in Risquanter's query language, VQL. A query answers whether
  a stated share of nodes meets a condition, and returns the nodes that do. The
  chart marks them. A share is met within a tolerance, which is 0.1 unless the
  query states another, so "every" and "at least a third" are exact only where
  the query states a tolerance of 0. For example:
  - "Which portfolios have a direct child whose 1-in-20 years loss is above
    $8M? Are they about half of all portfolios?"
  - "Which risks outside Technology and Cyber carry a 1-in-20 years loss above
    $1M?"
  - "Which risks does MFA and awareness training alone improve? Are they at
    least a third of all risks?"
  - "Is every risk under Cyber covered by MFA and awareness training?"
  - "Which risks are covered by no mitigation? Are they at most a third?"
- An audit trail on the persistent store. Every save, revert and delete of a
  tree is a new, immutable version, and nothing is overwritten. Even a revert
  is implemented as writing the old version forward as the newest state in the
  immutable history.
- Time travel. Read a tree and its figures at any earlier version, and compare
  two versions, for example to list the risks that changed between them.
- Scenarios. A scenario is a named copy of the workspace's trees, where a change
  can be tried apart from the main line and merged back when accepted.
- Comparison across scenarios and history. Up to three trees are shown side by
  side or overlaid, each at its own scenario and point in history, so you can
  see how the risk landscape changed.
- Reproducible figures. A workspace gives the same figures on every read.
  Editing one risk leaves every other risk's simulated losses unchanged.
- A browser app, and an HTTP API with an interactive reference. A mitigation is
  currently created through the API. The browser app shows mitigations, applies
  them and compares their figures.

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

A workspace expires, on either stack. By default that is 72 hours after it was
created, or one hour after its last request, whichever comes first. Its key
then no longer reaches its trees or their history. The persistent setup raises both limits to
120 hours, and setting a limit to `0` disables it, as
[Configuration](docs/operate/CONFIGURATION.md) describes.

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
