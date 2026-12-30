# Roadmap

This page previews the features planned for Risquanter, grouped by
horizon. For each feature it says what the feature is and what it would let
you do. It does not say whether work on a feature has started. The
[plans](dev/plans/) record that. Each feature is a direction, not a commitment.
The design notes it links to are exploratory, and none of them is a settled
design.

## Short term: writing mitigations in the browser

Today a [mitigation](user/TERMINOLOGY.md#21-mitigation) is written through the
HTTP API. The browser shows what it does, and edits the figures of an absolute
statement, but creates no mitigation. A third section of the app would
list a tree's mitigations and let you write, change and delete them. A form
would state what a mitigation changes and which nodes it targets, and show how
many nodes the target holds before you save. The risks and their mitigations
would then be edited as one draft of the tree and saved together.

Design notes:
[the Mitigation design view](dev/plans/PLAN-MITIGATION-DESIGN-VIEW.md).

## Short term: risks from security data

Today every risk in a tree is entered by hand. The three features below would
derive risks and their likelihoods from data a security team already holds.

### Software bills of materials as a source of risks

A software bill of materials (SBOM) lists the components a piece of software is
built from. A component can carry known vulnerabilities. Each vulnerability is
identified by a CVE (Common Vulnerabilities and Exposures) number. Reading an
SBOM would turn the vulnerabilities of a system's components into risks in the
tree. Reading it again over time would record how long each vulnerability stayed
open. That duration is the exposure a risk's likelihood depends on.

Design notes:
[events shared between risks, and the input files that would feed them](scratch/SHARED-EVENTS-AND-INGESTION-SOURCES.md),
section 9, and
[from one vulnerability to a risk tree](scratch/LIFE-TABLE-LEAVES-AND-REACHABILITY.md),
Part 1.

### Threat models as a source of risks

CycloneDX is a bill-of-materials standard maintained by OWASP, the Open
Worldwide Application Security Project. Version 2.0 of the standard adds a
threat model to the same format: threats, threat scenarios, controls and risks.
Reading such a model would build one subtree of a risk tree. The model's
responses to its threats would become
[mitigations](user/TERMINOLOGY.md#21-mitigation). A threat model kept beside
the code would then feed the quantitative analysis.

This repository holds one such model,
[`COMPOSE-PERSISTENT-TM.cdx.json`](dev/threat-models/COMPOSE-PERSISTENT-TM.cdx.json).

Design notes:
[reading a CycloneDX threat model](dev/plans/PLAN-TMI-THREAT-MODEL-INGESTION.md).

### Likelihoods from exploitation scores

The Exploit Prediction Scoring System (EPSS) publishes a score for each CVE
every day. The score is the probability that exploitation of that
vulnerability is observed in the next 30 days. The score converts to a daily
rate. Over the days a vulnerability is reachable, that rate gives a risk's
[likelihood](user/TERMINOLOGY.md#11-risk) before any control, which is its
inherent baseline. Your own records of the attacks you have seen could later
refine that figure. The loss side still needs a person who knows what the
affected system holds.

Design notes:
[from one vulnerability to a risk tree](scratch/LIFE-TABLE-LEAVES-AND-REACHABILITY.md),
stages 2 and 17.

## Mid term: governance, cost and decisions

### Governance, risk and compliance records

A GRC (governance, risk and compliance) tool records who is accountable for
each risk and each control, which requirements apply, and what evidence shows
that a control works. Risquanter would keep that record beside its
analysis:

- a description, an owner and a review date on each risk and portfolio;
- a status and a due date on each mitigation, which together form a risk
  treatment plan;
- references to the framework requirements a control meets, and test records
  showing that it works;
- a risk appetite point on the tree, such as "a loss of 10 million at most one
  year in twenty", checked against the tree's
  [loss exceedance curve](user/TERMINOLOGY.md#17-loss-exceedance-curve);
- a control report that sets each control's owner, status and evidence beside
  what the control is worth.

The same work separates the control from the mitigation. Today one mitigation
states one effect, so a control with two effects is entered as two
mitigations. A control would become the measure a person authors. It would
hold an ordered list of mitigations, each stating one effect.

Design notes: [towards a GRC tool](scratch/GRC-QUICK-WINS.md) and
[control grouping](dev/plans/PLAN-CONTROL-GROUPING.md).

### Return on a mitigation

A control costs money and reduces loss. This feature would answer whether a
control is worth its cost, and by how much. The benefit would come from the
simulated losses and would never be entered by hand. It would be measured at
the portfolio that holds the risks the control covers. The cost would be a
yearly fee, or a setup cost plus a yearly upkeep. Where the benefit differs
from year to year, the result would show that spread as well as its average.

Design notes: [mitigation return on investment](dev/plans/PLAN-MITIGATION-ROI.md)
and its [conception note](scratch/MITIGATION-ROI.md).

### Decision support

Four features would help choose between courses of action:

- **Sensitivity analysis.** It ranks the risks by how much a change to each
  one's estimate moves a portfolio's result. The ranking is drawn as a tornado
  chart.
- **Fuller answers to questions about the hierarchy.** Today a question answers
  whether enough risks meet a condition, and which risks do. It would also name
  the values that matched, compute with figures, and sum or average over the
  matches.
- **Choosing mitigations within a budget.** Of the available mitigations, it
  finds the set whose total cost fits a budget and that most reduces a
  portfolio's losses in its worst years.
- **Questions in plain language.** A question written in ordinary words is
  translated into the query language.

Design notes: [sensitivity analysis](dev/SENSITIVITY-ANALYSIS-PLAN.md),
[what a query can answer](scratch/QUERY-ANSWER-KINDS.md),
[mitigation return on investment](scratch/MITIGATION-ROI.md), section 11, and
[a translator into the query language](scratch/FREE-TEXT-QUERY-TRANSLATOR.md).

## Long term: assets as part of the model

Today a risk stands alone. It has a likelihood and a loss, and nothing records
which system it concerns. Every risk is simulated independently of the others.
This feature would make assets, such as services, databases and jobs, part of
the model. One vulnerability could then affect several assets. An asset could be
reachable only through another asset. One event could drive several risks at
once. Each of these changes how often risks occur together, which the current
model does not express.

Design notes:
[reachability and attack chains](scratch/Argumentation-Engine.md),
[from one vulnerability to a risk tree](scratch/LIFE-TABLE-LEAVES-AND-REACHABILITY.md),
[events shared between risks](scratch/SHARED-EVENTS-AND-INGESTION-SOURCES.md),
sections 5 and 6,
[a control entered as a fact or as a mitigation](scratch/CONTROL-AS-FACT-OR-MITIGATION.md),
Parts 4 to 6, and [dependence between risks](scratch/DEPENDENCE.md).
