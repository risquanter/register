# PLAN — Reading a CycloneDX threat model into Risquanter Register

**Plan code `TMI`.** Decisions in this document are labelled `TMI-D-1` upward.
`TMI-D-1` is ruled in §7, `TMI-D-2` and `TMI-D-3` in §9, and `TMI-D-6` to
`TMI-D-9` in §11. `TMI-D-4` and `TMI-D-5` are open in §9.

## Status — NOT PLANNED, NOT RESEARCHED, SEVEN DECISIONS RULED

This document is a placeholder written on 2026-12-12. It is **not**
implementation-grade and confers no implementation coverage: it carries no exact
signatures, no verification plan and no file inventory, so it fails items 1, 2
and 5 of the plan quality gate in [`CLAUDE.md`](../../../CLAUDE.md) on purpose.
Nothing in it authorizes an edit.

Its job is to hold the first thoughts on the subject, so they are not rebuilt
when the plan is elevated. §7, §9 and §11 hold the rulings. Every other
statement in §3 and §4 is a proposal.

The user creates `PLAN-TMI-THREAT-MODEL-INGESTION-INVENTORY.md` if and when this
plan is elevated and approved.

---

## 1. What this would be

CycloneDX is an OWASP standard for bills of materials. A software bill of
materials (SBOM) lists the components of a piece of software. Version 2.0 of the
standard adds a threat model to the same format: threats, threat scenarios,
controls and risks. This repository holds one such document,
[`COMPOSE-PERSISTENT-TM.cdx.json`](../threat-models/COMPOSE-PERSISTENT-TM.cdx.json),
written against the schema at
[`cyclonedx-2.0-bundled.schema.json`](../threat-models/schema/cyclonedx-2.0-bundled.schema.json).

This plan would let Risquanter Register read such a document and build one
subtree of a risk tree from it. §9 says where that subtree sits.

## 2. The goal

Two things a user can do:

- **Post a threat model to an API.** The server offers an endpoint that accepts
  a CycloneDX threat model document.
- **Load a file in the web UI.** The single-page application has a button that
  opens a file from the user's file system and sends it to that endpoint.

## 3. First thoughts on the approach

**The problem.** The format allows several layouts for the same content. A
format that allows several layouts gives a document no single meaning. The
meaning comes from a second set of rules that says where each fact is written.
§4 shows three such sets, and each is valid CycloneDX.

**What follows.** Risquanter Register should not read CycloneDX fields directly.
It should read a fixed set of facts with one meaning each, and a mapping per
convention should produce them.

1. **Define the facts the register needs.** §6 of
   [`COMPOSE-PERSISTENT-TM.md`](../threat-models/COMPOSE-PERSISTENT-TM.md)
   already lists them for a leaf: name, likelihood, loss distribution and
   originating threat. The relations between objects are added: a scenario
   realises a threat, a scenario affects an element, a risk follows from a
   scenario, a control acts on a risk with a status, a control applies to an
   element.
2. **Write one mapping per convention.** The convention of this repository
   reads "a control acts on a risk" from `responses[].controls`. A document in
   another convention needs the same fact derived from the threat's
   `mitigations`. Each mapping is small and testable.
3. **Refuse what a mapping cannot place.** A document that fits no known
   convention is rejected, and the rejection names the field. Guessing would
   put a wrong fact into the risk tree without notice.
4. **Build both consumers from the facts.** The risk tree takes leaves,
   portfolios and mitigations. The knowledge base of the query language takes
   the same relations as its facts.

[`TmCheck.scala`](../threat-models/tools/TmCheck.scala) checks rules of this
repository's convention that the schema does not check. It is the nearest
existing thing to the mapping of step 2.

## 4. Three layouts of threat, scenario and risk

A **threat** in the format is the abstract thing that can go wrong. A **threat
scenario** is one concrete way it happens. A **risk** carries the likelihood,
the loss and the responses. A **response** names the controls that act on the
risk, with a status.

Precogly is a third-party threat modelling tool. Its column is read from search
summaries of its documentation on 2026-12-12 and not from the documentation
itself.

| | Precogly | Ours today | Recommended |
|---|---|---|---|
| Scenarios per threat | one or more | exactly one | one, or one per element where status or figures differ |
| Risk points at | the threat | the scenario | the scenario |
| Status per element | not shown | split controls, as C50 | the response of each scenario's risk |

"Ours today" is the layout of `COMPOSE-PERSISTENT-TM.cdx.json`. C50 is the
control in that document that repeats a hardening setting for two of the five
services, because a control carries one status. "Recommended" is the layout
ruled in §7.

## 5. Facts established about the schema

Each was read from `cyclonedx-2.0-bundled.schema.json`.

- A threat's `mitigations` is a list of control ids. A list item has no fields.
- A risk's response has `controls`, `status` and `effectiveness`.
- A reference between a threat, a risk and a control stays inside one document.
  The type `refLinkType` rejects a link into another document.
- The top-level `profiles` key holds characterizations of how a subject
  behaves. It is not a field in which a document states its convention.

## 6. What has to be researched or ruled before this is a plan

- The shape of the endpoint: its path, the credential it checks, the size limit
  on the body and the errors it returns.
- Whether the endpoint writes the subtree of `TMI-D-2` at once, or returns a
  proposal the user confirms.
- How the request names the portfolio of `TMI-D-2`.
- The list of facts of §3 step 1, written as types.
- How the facts enter the knowledge base of the query language. The knowledge
  base's types in the `vague-quantifier-logic` repository were not read for
  this document.
- The figures a threat model does not carry. §6 of `COMPOSE-PERSISTENT-TM.md`
  lists what a person must still supply, the effect of each control among them.
- Which conventions are supported at first. This repository's own is the
  minimum.
- What ingestion does with a `residualRisk` in a document from elsewhere.
  `TMI-D-8` rules that it is not an input. Two behaviours remain: ignore it, or
  compute the figure with every response applied and report where the two
  differ. A document that states a `residualRisk` and no `effectiveness` is the
  case to examine: the difference is then the whole effect of its controls,
  which a person must still supply.
- The threat this feature adds: a file from outside is parsed by the server.
- Which decision records bear on it. None was reviewed for this document.

## 7. `TMI-D-1` — the layout this repository's threat models use

Ruled on 2026-12-13. The threat models of this repository are written in the
"Recommended" layout of §4, with refinements 1 and 2 below. The ruling fixes the
target format. It changes no document. The rewrites are the follow-up work of
§8.

**The layout.**

- One threat for each abstract thing that can go wrong.
- One threat scenario per threat, or one per element where the status of a
  control or the figures differ between elements.
- One risk per threat scenario. The risk names its scenario in `relatedThreats`.
- The risk's `responses` name the controls that act on that risk. Each response
  carries its own `status`, so one control can be implemented for one element
  and planned for another.

**Refinement 1 — a loss is stated once, on a damage scenario.** A damage
scenario is the format's object for what is lost. A risk names its damage
scenario in `relatedDamageScenarios` and states no loss range of its own.
Several risks that lead to the same loss name the same damage scenario.

**Refinement 2 — a control enters one way per risk.** A control that defines a
trust boundary is named in `controlsAtBoundary` of that boundary's
`trustBoundary` object. A control that reduces a risk is named in that risk's
`responses[].controls`. A control is not named both ways for the same risk,
because ingestion would then count it twice: once in the structure of the tree
and once as a mitigation.

**Refinement 3 — a concern noted, not a rule of the layout.** One scenario per
element becomes one leaf per element, and Risquanter Register simulates leaves
independently. The user's position is that this is correct where the elements
run different software: each is attacked separately, so the chances add up.
Three facts are not expressed by independent leaves and are to be represented
in the structure of the tree instead:

- a cause several leaves share, such as one kernel under every container;
- a control inside one element that the others lack;
- an element that cannot be reached directly.

The property `register:prerequisite` on a threat scenario is where the model
states these facts today, as sentences. How they enter a risk tree is open. Two
scratch notes bear on it and were not read for this section:
[`LIFE-TABLE-LEAVES-AND-REACHABILITY.md`](../../scratch/LIFE-TABLE-LEAVES-AND-REACHABILITY.md)
and [`Argumentation-Engine.md`](../../scratch/Argumentation-Engine.md).
[`SHARED-EVENTS-AND-INGESTION-SOURCES.md`](../../scratch/SHARED-EVENTS-AND-INGESTION-SOURCES.md)
reads a prerequisite as an event several leaves share.

## 8. Follow-up work

Recorded on 2026-12-13. None of it is started.

1. **Find the earlier discussion of rewriting the application model.** The
   session history holds a discussion of rewriting
   [`APPLICATION-TM.md`](../threat-models/APPLICATION-TM.md) in two respects:
   into the layout of §7, and with its scope narrowed to the Scala service,
   including the flow of input through its internal layers. That discussion is
   looked up before the rewrite is planned.
2. **Rewrite the compose model.**
   [`COMPOSE-PERSISTENT-TM.cdx.json`](../threat-models/COMPOSE-PERSISTENT-TM.cdx.json)
   and [`COMPOSE-PERSISTENT-TM.md`](../threat-models/COMPOSE-PERSISTENT-TM.md)
   are rewritten in two respects: into the layout of §7, and with each threat
   and control placed in the model of the party responsible for it, the
   environment or the application.
3. **Settle how a prerequisite enters a risk tree.** This is the open point of
   refinement 3.

## 9. Where an ingested threat model meets a hand-built tree

Recorded on 2026-12-13. Every design decision of this plan is checked against
this section.

### 9.1 The insight

**The goal is one tree that holds risks from two directions.** Some risks are
stated from the top down: a person names a business event, such as a labour
strike, and gives its figures. Others arrive from the bottom up: a threat model
or a bill of materials lists many small events, and their figures are added
up.

**The tree needs nothing new for this.** A leaf is one event with a likelihood
and a loss. A portfolio is the sum of its children. Both are risks, one stated
directly and one aggregated, and that holds at every depth. A leaf a person
wrote and a leaf read from a file are the same kind of node. They differ only
in where their figures come from.

```
Operational risk                    portfolio, built by a person
  Labour strike                     leaf, figures from a person
  IT risk                           portfolio, built by a person
    Compose deployment              portfolio, filled by ingestion
      Container breakout            portfolio, from a threat
        from the PostgreSQL container   leaf, from a risk in the file
        from the collector container    leaf, from a risk in the file
```

**The mismatch of words is at the import boundary only.** The CycloneDX word
"risk" names an event with a likelihood and a loss, which is a leaf. The format
has no object for an aggregated risk, so nothing in it corresponds to a
portfolio above a threat. The question for this plan is which object of the file
becomes which node. The tree is not in question.

**A regrouping never changes the root.** A portfolio adds its children trial by
trial, and a sum is the same in every grouping. The grouping decides which
subtotals exist and where a mitigation can be placed, because a targeting
predicate may use only the tree's structure
([`TERMINOLOGY.md`](../../user/TERMINOLOGY.md) §3.8).

**A node has one parent.** A leaf under its threat cannot also sit under its
element or its loss. One grouping is built into the tree, and every other
grouping is a query.

### 9.2 Ruled

**`TMI-D-2` — ingestion fills one portfolio that a person names. Ruled on
2026-12-13.** The levels above that portfolio are built by a person. The file is
never asked to supply them, because the format has no object for them. One
ingestion therefore takes two inputs: the document, and the portfolio its result
is placed under.

**`TMI-D-3` — which object becomes which node. Ruled on 2026-12-13.** It
follows from `TMI-D-1`.

| In the file | In the tree |
|---|---|
| a risk, with its threat scenario and its damage scenario | a leaf |
| a threat with several threat scenarios | a portfolio over those leaves |
| a control named in a risk's `responses` | what acts on that leaf |
| a control named in `controlsAtBoundary` | no node and no mitigation |

### 9.3 Open

**`TMI-D-4` — a threat with one threat scenario.**

- A leaf placed directly under the named portfolio. The tree has no node that
  adds nothing. When the threat later gains a second scenario, the leaf's place
  is taken by a portfolio, and a mitigation that named the leaf's parent now
  selects differently.
- A portfolio with one child. Every threat is a portfolio, so a second scenario
  changes no existing node. The tree carries one node per such threat whose
  figure equals its child's.

**`TMI-D-5` — a second ingestion into a portfolio that already holds a result.**
A person may have edited the subtree since.

- Replace the subtree. The file is the only source, and edits made in the tree
  are lost.
- Merge by the identifiers of the file's objects. Edits survive, and a rule is
  needed for an object that was edited on both sides.
- Refuse while the portfolio is not empty. Nothing is lost, and the person
  removes the old subtree first.

### 9.4 A fact that is not a decision

**The same event stated from both directions is added twice.** A person writes
"data breach" as a leaf under one portfolio. A threat model produces breach
leaves under another. The root adds both. The tree holds no fact that would
show the two are one event, so ingestion cannot detect it. Stating each event
once is the person's task. The user-facing description of this feature says so.

## 10. The closing step — the terminology document

When this plan is implemented, its last step proposes entries for
[`TERMINOLOGY.md`](../../user/TERMINOLOGY.md). Each entry is presented to the
user with its wording and is written on approval. The glossary states the
current understanding and carries no reference to this plan.

The entries to propose, as far as they are known on 2026-12-13:

- **Threat model**, **threat**, **threat scenario**, **damage scenario**,
  **control** and **prerequisite**, each with the node or the record it becomes
  under `TMI-D-3`. The glossary has no entry for any of them. An entry for
  control is owned by
  [`PLAN-CONTROL-GROUPING.md`](PLAN-CONTROL-GROUPING.md) if that plan lands
  first.
- **The act of reading a threat model into a tree.** This document calls it
  ingestion. The glossary has no term for it.
- **Where a leaf's figures come from**: a person, or a file. The glossary has no
  term for this distinction, and §9.1 depends on it.
- **§1.1 of the glossary**, which maps risk, likelihood and consequence to the
  ISO standards, gains the CycloneDX objects of `TMI-D-3` beside them.
- **The statement of §9.4** that an event stated twice is added twice. Its
  place in the glossary is chosen when the entry is proposed.

## 11. How a response becomes a mitigation

Recorded on 2026-12-13. A **response** is the format's object on a risk that
names the controls acting on it. A **mitigation** in Risquanter Register is a
target together with an effect
([`TERMINOLOGY.md`](../../user/TERMINOLOGY.md) §3.1). This section says which
effect a response states.

### 11.1 The effects a mitigation can have

Read from `Mitigation.scala`, `RiskLeafTransform.scala` and
`ResultTransformSpec.scala` in
`modules/common/src/main/scala/com/risquanter/register/domain/data/`.

| Form in the code | What it states |
|---|---|
| `RelativeLikelihood.Scale(factor)` | the likelihood is multiplied by `factor` |
| `RelativeSeverity.ScaleSeverity(factor)` | every loss is multiplied by `factor`, because the loss got smaller |
| `AbsoluteReplacement.Likelihood`, `Severity`, `Both` | the likelihood, the loss distribution or both, as they are with the control in place |
| `ResultTransformSpec.ScaleLosses(factor)` | every loss is multiplied by `factor`, because another party bears the rest |
| `CapLosses`, `ApplyDeductible`, `FilterBelowThreshold`, `InsurancePolicy` | which part of a loss another party bears |

A `factor` is a `RetentionFactor`: the fraction of the figure that remains,
above 0 and at most 1.

### 11.2 Ruled

**`TMI-D-6` — a relative effect is stated as the share removed. Ruled on
2026-12-13.**

- **Likelihood.** The format's own field `effectiveness.percentage`, a number
  from 0 to 1, is the share of the likelihood the control removes. It becomes
  `RelativeLikelihood.Scale(1 − percentage)`.
- **Loss.** The property `risquanter:mitigation:loss-reduction` holds a number
  that is at least 0 and below 1. It is the share of every loss that is
  removed. The format has no field for it.
- **Where either is written.** On a risk's response it holds for that risk. On
  a control it holds for every risk the control answers.
- **Both on one response.** They become one mitigation. A response with
  `effectiveness` `0.9` and a loss reduction of `0.4` becomes
  `LeafRelative(Scale(0.1), ScaleSeverity(0.6))`.
- **The response's `strategy` decides how the loss reduction is read.** The
  schema describes `reduce` as "Lower the likelihood or impact of the risk
  through controls" and `share` as "Share the risk with another party, for
  example through insurance, contract, or outsourcing". On a `reduce` response
  the property becomes `ScaleSeverity`. On a `share` response it becomes
  `ScaleLosses`.
- **What stays out.** `CapLosses`, `ApplyDeductible`, `FilterBelowThreshold` and
  `InsurancePolicy` have no form in a threat model until a case appears.
- **A share of exactly 1 is refused.** The factor would be 0, which
  `RetentionFactor` does not admit. `TmCheck.scala` refuses it in the document.
  Item 77 of [`TODO.md`](../TODO.md) re-examines the rule behind the type.

**`TMI-D-7` — this project's properties are named `risquanter:`. Ruled on
2026-12-13.** A threat model may be read by other software, and the lowercase
word "register" does not name the product to it. The five properties of
`COMPOSE-PERSISTENT-TM.cdx.json` are renamed when that document is rewritten
(§8 item 2): `register:admits`, `register:ingress-point`,
`register:security-property`, `register:prerequisite` and
`register:control-acts`. The rename covers the JSON, `TmCheck.scala` and the
table in `COMPOSE-PERSISTENT-TM.md`. [`CLAUDE.md`](../../../CLAUDE.md) lists
"the `register:` property prefix" among the identifiers that keep their
spelling, and that clause goes with the rename.

**`TMI-D-8` — a threat model of this repository writes no `residualRisk`.
Ruled on 2026-12-14.** The format describes the field as "The assessed risk
remaining after responses are applied." It is one rating per risk, for every
response together. Risquanter Register stores the figures with no control and
the effect of each mitigation, and it computes the mitigated figures for every
combination of mitigations (ADR-034 §5). A risk with two controls has four such
combinations, and the field can hold one. The field is therefore a result and
never an input.

- The document states the figures with no control, in `inherentRisk` and on
  the damage scenario, and the effect of each response under `TMI-D-6`.
- Ingestion never reads a `residualRisk` as an input, in a document of this
  repository or of any other origin. Whether ingestion compares a
  `residualRisk` it finds with the figure it computes is listed in §6.
- The `residualRisk` of risk `T5.S1.R` in `COMPOSE-PERSISTENT-TM.cdx.json` is
  removed when that document is rewritten (§8 item 2).
- Refinement 1 of §7 stands as written.

**`TMI-D-9` — a threat model states relative effects only. Ruled on
2026-12-14.** An absolute effect is the likelihood or the loss with one control
in place, written as a figure and not as a share. Risquanter Register holds it
as an `AbsoluteReplacement`. No property is defined for it, and the format has
no field for it: a response and a control carry `effectiveness` only, which
holds a `percentage` and a qualitative `rating`.

The reason is the one behind `TMI-D-8`. A written figure is true for one
combination of controls. A leaf has likelihood 0.86. Control A lets half of the
attempts through, so with A alone the likelihood is `1 − (1 − 0.86)^0.5 = 0.63`.
Control B removes half of the likelihood. With both in place the correct figure
is `1 − (1 − 0.43)^0.5 = 0.25`. A written 0.63 followed by B gives 0.31. A share
is multiplied in, and a product is the same for every order and every subset,
so one share per control fixes every combination.

A person who needs an absolute effect enters it in Risquanter Register, which
reports the statement as stale when the leaf is re-estimated
([`TERMINOLOGY.md`](../../user/TERMINOLOGY.md) §3.6).
