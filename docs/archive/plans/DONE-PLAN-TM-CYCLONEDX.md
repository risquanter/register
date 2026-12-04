# PLAN-TM-CYCLONEDX

Plan code `TM`. Decisions in this document are labelled `TM-D-<n>`.

**Status.** Implemented 2026-12-02. Written 2026-12-01 and reduced the same
day by `TM-D-30` to `TM-D-39`. The seven choices in §8.3 were confirmed on
approval. Every item of §7 passed: `TmCheck` decodes the document and resolves
its references, the printed crossings match §2.5, the diagram renders in the
light and the dark theme, and the four test tiers are green. The judgement
against the three goals is §6 of `COMPOSE-PERSISTENT-TM.md`.

---

## 1. What this plan is for

A threat model here is a document set that describes one system as built and
lists what can go wrong with it. Today the application model is Markdown. Its
inventory is six Markdown tables, and each threat is one block of YAML (YAML
Ain't Markup Language, a text format for structured data) under a heading. The
field names of those blocks were chosen in this project and no tool reads them.

CycloneDX is a standard for describing software systems as a bill of materials
(BOM), published as ECMA-424. Its version 2.0 is in development and adds
modules for threat models: a blueprint of the system, threats, controls and
risks. The
community name for a threat model in this form is TM-BOM (Threat Model Bill of
Materials). The format is JSON (JavaScript Object Notation).

This plan is a proof. It writes the model of one deployment,
`compose-persistent`, as a CycloneDX 2.0 document with a Markdown document
around it, and judges the result against three goals (`TM-D-33`):

1. whether CycloneDX 2.0 can express the threat model of a system of register's
   size;
2. whether the result is a threat model a person can maintain;
3. whether the document holds what a later tool needs to create a risk tree in
   register from it, apart from the values an expert supplies.

**In scope.**

- One set of three documents for `compose-persistent` (§3.2).
- One Scala file that decodes the document into typed values and checks its
  references (§3.6).
- A written check of goal 3 (§3.7).

**Not in scope, and decided after the proof is judged.** The sets for the other
three deployments. Any change to `docs/dev/threat-models/APPLICATION-TM.md`,
its notes document or `TM-METHODOLOGY-CONCEPTS.md`, which all stay as they are.
Any change to a skill. The connection of the security review to the model. A
way to start a model in a new project. The tool that creates a risk tree from
the document, and the register endpoint that would receive it.

---

## 2. The model today

`docs/dev/threat-models/APPLICATION-TM.md` holds, in order:

| Section | Form | Content |
|---|---|---|
| preamble | prose and a table | the four deployment ids and what the model covers |
| §1 Schema | a YAML comment block | the fields of a threat entry |
| §2.1 Elements | table | sixteen processes, stores and external actors |
| §2.2 Assets | table | eleven things of value, data and other |
| §2.3 Entry points | table | eight routes with the credential checked on each |
| §2.4 Trust boundaries | table | B1 to B9, each with its control, and prose on how they nest |
| §2.5 Data flows | table | DF1 to DF19, with the boundaries each crosses |
| §2.6 What each boundary admits | table | per boundary and deployment, who gets past the control |
| §3 Diagram | two header lines and a Mermaid block | the data-flow diagram |
| §4.1 Coverage | tables | per item and STRIDE class, a threat id or "none" with a reason |
| §4.2 Entries | twenty YAML blocks, each followed by prose | threats T4 to T23 |

STRIDE names six classes of threat: spoofing, tampering, repudiation,
information disclosure, denial of service and elevation of privilege.

`docs/dev/threat-models/APPLICATION-TM-NOTE.md` holds, per component,
assumptions and observations. An assumption names the one check that would
settle it. An observation cites the file it was read from.

---

## 3. The design

### 3.1 The schema and its pin

The schema is the directory `schema/2.0` on branch `2.0-dev` of the repository
`CycloneDX/specification` on GitHub. It has no release. The model names one
commit of that branch (`TM-D-16`).

The commit is the newest commit of `2.0-dev` that is at least 14 days old on the
day Phase A runs. Fourteen days is the cooldown of the `supply-chain` skill. The
head of the branch on 2026-12-01 is `af522c00`, dated 2026-11-27, which is
younger than that. The field lists in §3.3 and §3.6 were read from the branch
between 2026-11-30 and 2026-12-01. Phase A re-reads the blueprint, threat,
control, risk and common modules at the pinned commit and corrects §3.3 and
§3.6 where a field differs.

Phase A ran on 2026-12-01. The pinned commit is
`2da6fa4a32a2b10130ec0be576c8893cd44dab7d`, dated 2026-11-16. At that commit
the blueprint, threat, control and risk modules hold the same properties,
required fields and enums as the files §3.3 and §3.6 were read from. The common
module differs in three definitions this plan does not use (`base64`,
`baseObject`, `timestamp`). The re-reading found two mistakes in the
transcription of §3.6, both corrected there and in §3.3: a data set has no
`externalReferences`, and a visualization's `type` is an object holding the
kind. The
specification repository is under the Apache License 2.0, which permits the
copy, and the bundled file states that licence in its own `$comment`.

The file `schema/2.0/cyclonedx-2.0-bundled.schema.json` of that commit is copied
into this repository as
`docs/dev/threat-models/schema/cyclonedx-2.0-bundled.schema.json`, for
reference (`TM-D-35`). It holds every module in one file. No program in this
plan reads it (`TM-D-34`). It is what the case classes of §3.6 are transcribed
from, and what a reader compares them with. The user fetches it, since nothing
is downloaded by the agent. The licence of the specification repository is read
in Phase A and the copy is made only if it permits it. The pinned commit is
recorded in the preamble of `COMPOSE-PERSISTENT-TM.md` and in a comment at the
top of the Scala file.

### 3.2 The files

All three are new, in `docs/dev/threat-models/`:

| File | Holds |
|---|---|
| `COMPOSE-PERSISTENT-TM.cdx.json` | the CycloneDX document |
| `COMPOSE-PERSISTENT-TM.md` | preamble, header lines, the admits table, the Mermaid diagram, the coverage tables, and per threat one prose paragraph on how far its evidence reaches and its outstanding work |
| `COMPOSE-PERSISTENT-TM-NOTE.md` | the observations on the deployment's components |

Two further files are new: `docs/dev/threat-models/tools/TmCheck.scala` (§3.6)
and `docs/dev/threat-models/schema/cyclonedx-2.0-bundled.schema.json`, the
pinned schema kept for reference (§3.1).

`.cdx.json` is the file extension CycloneDX documents use. The Markdown name
ends in `-TM.md`, so the version bump command in the `register-dev` skill
rewrites its `**System version:**` line with the others.

**The set is self-contained (`TM-D-20`).** A reader needs no other threat-model
file except the methodology document.

**The set lists only what `compose-persistent` has (`TM-D-21`).** An element,
store, actor, zone or flow the deployment does not run is absent from the
documents and from the diagram. A threat that needs an absent element is absent
too. A threat whose status for `compose-persistent` is `not-applicable` is
absent.

The inventory tables §2.1 to §2.5 and the YAML blocks are not repeated in the
set's Markdown. Their content is in the JSON. The application model stays in
place, so nothing is lost while the proof is judged.

### 3.3 The field mapping

CycloneDX names the parts of a system differently from this project. Three of
its words need care:

- An **asset** in CycloneDX is an element of the diagram: a process, a service,
  a resource. What §2.2 calls an asset is a **data set** when it is data, and a
  CycloneDX asset of type `resource` when it is not.
- A **zone** is a region that encloses elements. A **boundary** is the line
  between zones. Each of B1 to B9 is a zone, and its edge is a boundary.
- A **threat** is abstract. A **threat scenario** is one realization of it by an
  actor. A **damage scenario** is a consequence. A **risk** joins a threat
  scenario with a damage scenario, and carries the ratings and the responses.

Objects refer to each other by a `refId`, which may be any string that does not
begin with `urn:cdx:`. A reference field accepts only a `refId` of the same
document: its type `refLinkType` is defined as "an element identified by the
attribute `refId` in the same BOM document".

**Only CycloneDX's own fields are used (`TM-D-31`).** A CycloneDX `property` is
a name with a value that the schema allows on most objects for content it has no
field for. A document that uses one stays valid against the schema. Five
properties are ruled: `register:admits` (`TM-D-3`), `register:prerequisite`
(`TM-D-8`), `register:security-property` (`TM-D-9`), and
`register:ingress-point` and `register:control-acts` (`TM-D-38`). No other
property is written. The prefix `register:` is chosen here, following the
CycloneDX convention of a namespace before a colon.

**The risk module is used (`TM-D-36`).** It holds `risk`, `riskResponse` and
`damageScenario` under a top-level `risks` key. Each threat scenario has one
risk, which names the scenario and its damage scenario. A later tool reads the
risk to create a leaf in register. How a risk's ratings and a response's
effectiveness map onto register's valuations and mitigations is worked out with
that tool.

**How a loss estimate is read (`TM-D-37`).** The schema states a financial loss
as an `estimateRange`: three optional numbers named `minimum`, `mostLikely` and
`maximum`, with no percentile attached. Register reads them by this convention:

- `minimum` and `maximum` alone are a lognormal statement. They are the two
  loss bounds, read as the 5th and the 95th percentile like every lognormal
  statement in `docs/user/TERMINOLOGY.md` §1.4.
- `minimum`, `mostLikely` and `maximum` together are a metalog statement with
  three anchors, at the 10th, 50th and 90th percentile. The number of terms is
  the number of anchors.

The percentiles are chosen here. `docs/dev/TODO.md` item 74 records that the
system must be able to set them as defaults.

#### Inventory (`blueprints[0]`)

| Today | CycloneDX |
|---|---|
| §2.1 element that is a process or service | `assets[]` with `refId`, `name`, `type`, `zone` |
| §2.1 element that stores data: log store, volumes, image store | `dataStores[]` with `zone` |
| §2.1 external actor: API client, host process | `actors[]`, each wrapping a `party` with a `persona` |
| §2.2 asset that is data | `dataSets[]` with `placements` |
| §2.2 asset that is not data: simulation capacity | `assets[]` with `type: resource` (`TM-D-5`) |
| §2.2 column "Where it is defined" | a closing sentence of the data set's `description`. The schema gives a data set no `externalReferences`. An asset of type `resource` has them and uses type `documentation` |
| §2.3 entry point | `interfaces[]` on the register-server asset, one interface per credential, the routes as `operations` (`TM-D-4`) |
| §2.4 boundary B<n> | `zones[]` with `refId: B<n>`, `type: trust`, and `parent` for nesting (`TM-D-13`) |
| §2.4 column "Control" | one `controls[]` object per control, `appliesTo: [B<n>]`, and the boundary's `crossingRequirements` |
| §2.5 data flow | `flows[]` with `source`, `destination`, `protocols`, `encrypted`; one flow per source and destination |
| §2.5 column "Crosses" | not stored. `TmCheck` prints it from the zones (§3.6) |
| §2.5 column "Ingress point" | flow property `register:ingress-point` (`TM-D-38`) |
| §2.6 admitted set, per boundary | boundary property `register:admits`; the table stays in the Markdown, with one admits column (`TM-D-3`) |
| NOTE assumption | `assumptions[]` with `validity` and `validationMethod` |
| §3 diagram | stays in Markdown; `visualizations[]` names the file by `url` and lists its `elements` |

A flow with several sources or destinations is split. Each part keeps the old
id and gains a letter in table order: DF11 becomes DF11a to DF11e. The diagram's
arrow labels change to match.

#### Threats (`threats`)

| Today | CycloneDX |
|---|---|
| `id` | `threats.threats[].refId`, unchanged: `T5` |
| `label` | `name` |
| `stride` | `categories[]` with `taxonomy: STRIDE` (`TM-D-14`) |
| `flow`, `element` | `affects[]`, the `refId`s of the flows or the asset |
| `invariant` | threat property `register:security-property` (`TM-D-9`) |
| `failure_mode`, conditions in the system | a section of the threat's `description` that begins with the line `Failure mode:` (`TM-D-10`) |
| `failure_mode`, steps an actor takes | `threats.attackPaths[]` with `realizes: [T<n>]`, each step with `source`, `destination`, `boundaryCrossed` and `mitigations` (`TM-D-10`) |
| `mitigations[].control` | a `controls[]` object, named once and referred to from the threat's `mitigations[]` |
| `mitigations[].adr` | control `externalReferences` of type `documentation` (`TM-D-12`) |
| `mitigations[].implemented_in` | control `externalReferences` of type `vcs` (`TM-D-12`) |
| `mitigations[].test` | control `externalReferences` of type `test-report` (`TM-D-12`) |
| `related_code` | threat `externalReferences` of type `vcs` |
| `todo` | a sentence in the threat's paragraph in the Markdown |
| `statement` | `risks.risks[].statement`, which the schema requires of a risk |
| `triage.attempted_by`, the source | `threatScenarios[].actor`, `accessLevel`, `intent` (`TM-D-15`) |
| `triage.attempted_by`, what it needs first | scenario property `register:prerequisite`, one per prerequisite (`TM-D-8`) |
| `triage.loss` | `risks.damageScenarios[]` with `description` and `affects`, referred to from the scenario's `damageScenarios[]` (`TM-D-15`) |
| `triage.in_the_way` | the threat's `mitigations[]`; control property `register:control-acts` with value `per-attempt` or `as-a-whole` (`TM-D-38`) |
| the pairing of a scenario with its loss | `risks.risks[]` with `relatedThreats: [T<n>.S<k>]` and `relatedDamageScenarios: [DS<n>]` (`TM-D-36`) |
| `decision` | `risks.risks[].responses[].strategy`: `reduce`, `accept`, `share`, `avoid` (`TM-D-6`), with the controls it relies on in `controls[]` |
| the reason for an acceptance | `risks.risks[].responses[].description` (`TM-D-28`), holding the sentence of `TM-D-29` |

A threat may have several scenarios, one per affected asset (`TM-D-11`).

**Every risk carries figures (`TM-D-39`).** A figure is a number an expert
states for a risk: its likelihood or its loss amounts. A risk's ratings are
`inherentRisk` and `residualRisk`. Each holds a `likelihood` and a list of
`impacts`.

| Content | CycloneDX |
|---|---|
| the likelihood | `inherentRisk.likelihood.probability`, with `timeframe: P1Y` |
| the loss amounts | `inherentRisk.impacts[0].quantification.financialLossRange`, read by `TM-D-37`, with `currency` |
| the qualitative level the schema requires beside each | `likelihood.level` and `impacts[0].level`, chosen with the estimate |
| the reasoning behind the likelihood | `likelihood.rationale`, which the schema defines as "the justification for the likelihood rating" |
| the reasoning behind the loss amounts | `impacts[0].description` |
| that the figures are illustrative | `inherentRisk.rationale`, which the schema defines as "the justification for this rating, including the method and the evidence considered". It begins with the sentence "Illustrative estimate, not an expert assessment." |

No expert has assessed these threats. Each figure is an estimate made while
writing the document. It is grounded where the repository or a public source
gives a basis, and the rationale names that basis. Where there is none, the
rationale says the figure is invented. The preamble of
`COMPOSE-PERSISTENT-TM.md` repeats that every figure is illustrative.

The timeframe of one year and the currency are chosen here (§8.3).

#### Status

A set covers one deployment, so a threat has one status.

| Today, for `compose-persistent` | CycloneDX |
|---|---|
| `mitigated-tested` | control `status: verified` |
| `mitigated-untested` | control `status: implemented` |
| `open` | risk response `strategy: accept` (`TM-D-19`). The control the entry names as intended is in `controls[]` with `status: recommended`. An entry that names no control has an empty `mitigations[]` |
| `accepted` | none of the twenty entries has this status |
| `not-applicable` | the threat is absent (`TM-D-21`) |

#### Identifiers

| Object | `refId` |
|---|---|
| threat | `T<n>`, unchanged |
| threat scenario | `T<n>.S<k>` |
| attack path | `T<n>.P<k>` |
| risk | `T<n>.S<k>.R` |
| risk response | `T<n>.S<k>.R.<m>`, numbered from 1 |
| damage scenario | `DS<n>`. One damage scenario may serve several threats |
| control | `C<n>` |
| zone | `B<n>`, unchanged |
| boundary | `B<n>.edge` |
| flow | `DF<n>` or `DF<n><letter>` |
| asset, data store, actor | the node id it has in the Mermaid diagram |
| assumption | `AS<n>` |

The schemes are chosen here.

### 3.4 Worked example: T5

The entry today, shortened:

```yaml
id: T5
label: Workspace key written to the frontend's logs
stride: [information-disclosure]
flow: DF12
invariant: No log line written by any component contains a workspace key.
mitigations:
  - control: The access log uses the `masked` format ...
    adr: ADR-022 ("Secrets must never appear in logs or error messages")
    implemented_in: containers/prod/Dockerfile.frontend-prod
    test: tests/bats/suite-a-full-prod.bats
status: { compose-persistent: mitigated-tested }
```

The same content in the document, shortened:

```json
{
  "threats": {
    "methodologies": ["STRIDE"],
    "threats": [{
      "refId": "T5",
      "name": "Workspace key written to the frontend's logs",
      "categories": [{ "taxonomy": "STRIDE", "category": "information-disclosure" }],
      "affects": ["DF12a"],
      "description": "Failure mode:\nThe SPA routes by path (ADR-025), so every workspace URL holds the key ...",
      "mitigations": ["C1"],
      "properties": [{ "name": "register:security-property",
                       "value": "No log line written by any component contains a workspace key." }]
    }],
    "threatScenarios": [{
      "refId": "T5.S1", "name": "A reader of the container logs obtains workspace keys",
      "threats": ["T5"], "actor": "HOSTP", "accessLevel": "internal",
      "affects": ["LOGS"], "damageScenarios": ["DS1"]
    }]
  },
  "controls": [{
    "refId": "C1", "name": "Masked access log and error log at crit",
    "status": "verified", "appliesTo": ["NGINX"],
    "properties": [{ "name": "register:control-acts", "value": "as-a-whole" }],
    "externalReferences": [
      { "type": "documentation", "url": "docs/dev/decision-records/ADR-022-secret-handling.md" },
      { "type": "vcs", "url": "containers/prod/Dockerfile.frontend-prod" },
      { "type": "test-report", "url": "tests/bats/suite-a-full-prod.bats" }]
  }],
  "risks": {
    "risks": [{
      "refId": "T5.S1.R", "name": "Workspace keys read from the frontend's logs",
      "statement": "A person or tool that can read the container logs, holding no workspace key, can read workspace keys from the frontend's access log and error log, which leads to ...",
      "relatedThreats": ["T5.S1"], "relatedDamageScenarios": ["DS1"]
    }],
    "damageScenarios": [{
      "refId": "DS1", "name": "A workspace's trees are read or changed by a holder of a leaked key",
      "affects": ["WSKEY"]
    }]
  }
}
```

### 3.5 The Mermaid diagram

The set has its own diagram, hand-written, showing only the elements of
`compose-persistent`. The application model's diagram separates the deployments
by line style. This diagram has one deployment and one line style. Three rules
tie it to the JSON:

1. Each `subgraph` id is the `refId` of a zone.
2. Each node id is the `refId` of an asset, a data store or an actor.
3. Each arrow label begins with the `refId` of a flow.

The three rules are checked by reading. `TmCheck` does not read the Markdown.

### 3.6 The check

`docs/dev/threat-models/tools/TmCheck.scala` is one Scala 3 file (`TM-D-32`,
`TM-D-34`). It is run by the `scala` command installed on this machine, which
is the Scala code runner 1.5.4 with Scala 3.6.4. It uses `zio-json` 0.8.0, the
version `build.sbt` pins, and `zio` 2.1.24, the `zioVersion` of `build.sbt`.

```
scala run docs/dev/threat-models/tools/TmCheck.scala -- docs/dev/threat-models/COMPOSE-PERSISTENT-TM.cdx.json
```

It does three things:

1. **Decodes** the document into the case classes below. Every class refuses a
   field it does not declare, so a misspelt or misplaced field is reported with
   its path.
2. **Checks references.** Every `refId` is unique in the document. Every field
   of type `Ref` names a `refId` that exists.
3. **Prints the crossings.** For each flow it prints the zones the flow
   crosses. Each element has the list of zones that enclose it, following
   `parent`. A flow crosses the zones that enclose one end and not the other.

**What the decoding does and does not show.** The classes are transcribed by
hand from the pinned schema. A document that decodes agrees with that
transcription. It is not thereby shown to agree with the published schema: a
mistake in the transcription passes unnoticed. Phase A's re-reading of the
modules is the one guard against that.

**The types.** Family search: no type in `modules/` names a CycloneDX object, a
zone, a flow or a threat, so each type below is kept, with the difference "no
existing member does this job". The file is outside `modules/` and is not part
of the build.

Fields are `String` where the schema says `string` with no narrower contract.
`Ref` and `RefId` are the two exceptions the schema itself narrows. The file is
a proof tool and refines nothing further. The narrower types an ingest endpoint
would need are outside this plan.

```scala
//> using scala 3.6.4
//> using dep dev.zio::zio-json:0.8.0
//> using dep dev.zio::zio:2.1.24

final case class RefId(value: String)   // decoder refuses "" and a value starting "urn:cdx:"
final case class Ref(value: String)     // a RefId of the same document

enum AssetType:                         // the cases this model uses, of the schema's 26
  case Process, Service, Resource, Infrastructure, Container, Gateway
enum ZoneType:
  case Trust, Network, Process
enum FlowType:
  case Data, Control, Event
enum ControlStatus:
  case Recommended, Implemented, Verified
enum StrideCategory:
  case Spoofing, Tampering, Repudiation, InformationDisclosure, DenialOfService, ElevationOfPrivilege
enum Validity:
  case Invalid, Unknown, Unverified, Verified
enum AccessLevel:
  case None, External, Internal, Privileged, Physical
enum Intent:
  case Accidental, Opportunistic, Targeted, Persistent
enum ReferenceType:
  case Documentation, Vcs, TestReport

final case class Property(name: String, value: String)
final case class ExternalReference(`type`: ReferenceType, url: String, comment: Option[String])

final case class Document(
  specFormat: String,                   // the schema fixes "CycloneDX"
  specVersion: String,
  blueprints: List[Blueprint],
  threats: Threats,
  controls: List[Control],
  risks: Risks
)

final case class Blueprint(
  refId: Option[RefId], name: String, description: Option[String],
  modelTypes: List[String],
  assets: List[Asset], dataStores: List[DataStore], dataSets: List[DataSet],
  zones: List[Zone], boundaries: List[Boundary], flows: List[Flow],
  actors: List[Actor], assumptions: List[Assumption], visualizations: List[Visualization]
)
final case class Asset(
  refId: RefId, name: String, `type`: AssetType, description: Option[String],
  zone: Option[Ref], interfaces: Option[List[Interface]],
  externalReferences: Option[List[ExternalReference]]
)
final case class Interface(
  name: String, `type`: String, description: Option[String], protocol: Option[String],
  authentication: Option[List[String]], operations: Option[List[String]]
)
final case class DataStore(
  refId: RefId, name: String, `type`: String, description: Option[String],
  zone: Option[Ref], dataSets: Option[List[Ref]]
)
final case class DataSet(
  refId: RefId, name: String, description: String,
  placements: Option[List[Placement]]
)
final case class Placement(dataStore: Ref, encrypted: Option[Boolean])
final case class Zone(
  refId: RefId, name: String, `type`: ZoneType, description: Option[String], parent: Option[Ref]
)
final case class Boundary(
  refId: RefId, name: Option[String], `type`: Option[String], zones: List[Ref],
  crossingRequirements: Option[CrossingRequirements], properties: Option[List[Property]]
)
final case class CrossingRequirements(
  authentication: Option[List[String]], authorization: Option[List[String]],
  dataValidation: Option[Boolean], logging: Option[Boolean],
  rateLimit: Option[String], protocols: Option[List[String]]
)
final case class Flow(
  refId: RefId, name: String, `type`: FlowType, description: Option[String],
  source: Ref, destination: Ref, encrypted: Option[Boolean],
  protocols: Option[List[String]], authentication: Option[List[String]],
  properties: Option[List[Property]]
)
final case class Actor(
  refId: RefId, party: zio.json.ast.Json, description: Option[String], zone: Option[Ref]
)
final case class Assumption(
  refId: Option[RefId], description: String, relatedAssets: Option[List[Ref]],
  validity: Option[Validity], validationMethod: Option[String]
)
final case class VisualizationType(`type`: String)   // the schema wraps the kind: { "type": "data-flow" }
final case class Visualization(
  refId: Option[RefId], name: String, `type`: VisualizationType, url: Option[String],
  elements: Option[List[Ref]]
)

final case class Threats(
  methodologies: List[String], threats: List[Threat],
  threatScenarios: List[ThreatScenario], attackPaths: List[AttackPath]
)
final case class ThreatCategory(taxonomy: String, category: StrideCategory)
final case class Threat(
  refId: RefId, name: String, description: Option[String],
  categories: List[ThreatCategory], affects: List[Ref], mitigations: List[Ref],
  externalReferences: Option[List[ExternalReference]], properties: Option[List[Property]]
)
final case class ThreatScenario(
  refId: RefId, name: String, description: Option[String], threats: List[Ref],
  actor: Option[Ref], intent: Option[Intent], accessLevel: Option[AccessLevel],
  affects: Option[List[Ref]], damageScenarios: Option[List[Ref]],
  properties: Option[List[Property]]
)
final case class AttackPath(
  refId: RefId, name: String, description: Option[String], actor: Option[Ref],
  steps: List[AttackPathStep], realizes: Option[List[Ref]]
)
final case class AttackPathStep(
  description: String, source: Option[Ref], destination: Option[Ref],
  boundaryCrossed: Option[Ref], mitigations: Option[List[Ref]]
)

final case class Control(
  refId: RefId, name: String, description: Option[String],
  status: Option[ControlStatus], appliesTo: Option[List[Ref]],
  externalReferences: Option[List[ExternalReference]], properties: Option[List[Property]]
)

enum ResponseStrategy:
  case Reduce, Accept, Share, Avoid
enum LikelihoodLevel:
  case VeryLow, Low, Medium, High, VeryHigh, Certain
enum ImpactLevel:
  case Negligible, Low, Moderate, Major, Catastrophic

final case class Risks(risks: List[Risk], damageScenarios: List[DamageScenario])
final case class Risk(
  refId: RefId, name: String, statement: String, description: Option[String],
  relatedThreats: List[Ref], relatedDamageScenarios: List[Ref],
  inherentRisk: Option[Rating], residualRisk: Option[Rating],
  responses: Option[List[RiskResponse]]
)
final case class RiskResponse(
  refId: RefId, strategy: ResponseStrategy, description: Option[String],
  controls: Option[List[Ref]], effectiveness: Option[Effectiveness]
)
final case class Effectiveness(percentage: Option[Double])   // the schema bounds it to 0 to 1
final case class Rating(
  likelihood: Option[Likelihood], impacts: Option[List[Impact]], rationale: Option[String]
)
final case class Likelihood(
  level: LikelihoodLevel,               // the schema requires a level beside any figure
  probability: Option[Double],          // the schema bounds it to 0 to 1
  timeframe: Option[String],            // an ISO 8601 duration, such as "P1Y"
  rationale: Option[String]
)
final case class Impact(
  level: ImpactLevel, quantification: Option[ImpactQuantification], description: Option[String]
)
final case class ImpactQuantification(
  currency: Option[String],             // an ISO 4217 code
  financialLossRange: Option[EstimateRange]
)
final case class EstimateRange(
  minimum: Option[Double], mostLikely: Option[Double], maximum: Option[Double]
)
final case class DamageScenario(
  refId: RefId, name: String, description: Option[String], affects: Option[List[Ref]]
)

def decode(text: String): Either[String, Document]
def duplicateRefIds(document: Document): List[RefId]
def unresolvedRefs(document: Document): List[(String, Ref)]   // the path of the field, and the reference
def enclosingZones(document: Document, element: Ref): List[RefId]   // from the outermost zone inwards
def crossings(document: Document): List[(RefId, List[RefId])]       // per flow, the zones it crosses
@main def tmCheck(documentPath: String): Unit
```

Each enum case carries the schema's spelling where it differs from the case
name, such as `information-disclosure` and `test-report`. An enum lists only the
values this model uses. A value the model later needs is added to the enum when
it is first used.

`Actor.party` is held as undecoded JSON. The schema's `party` object has a
`roles` list with predefined and custom forms, and no later reader in this plan
uses a field of it. It is the one part of the document the decoding does not
check.

### 3.7 The check of goal 3

A section "What a risk tree can be built from" closes
`COMPOSE-PERSISTENT-TM.md`. For each threat it states:

- which object would become a leaf, and which fields give the leaf its name and
  its place in a tree;
- which objects would become mitigations, and which fields say what each one
  applies to;
- which values the document does not hold and an expert supplies: the
  likelihood, the loss distribution, and each mitigation's effect.

It then states, as findings, every piece of the application model's content
that CycloneDX's own fields could not hold, and where that content went.

---

## 4. Observable changes

No code under `modules/` changes and no image changes. The version bump command
rewrites the `**System version:**` line of each `*-TM.md`. It finds two files
where it found one.

---

## 5. Phases

The plan ships whole. The phases order the work.

- **Phase A, schema.** Fix the pin. The user fetches the bundled schema at the
  pinned commit into `docs/dev/threat-models/schema/`. Re-read the five modules
  in it and correct §3.3 and §3.6. Write `TmCheck.scala`.
- **Phase B, the set.** Write the `COMPOSE-PERSISTENT` set from the application
  model: the JSON, the Markdown with its own diagram, and the notes. Split the
  flows and label the diagram's arrows to match. Run `TmCheck`.
- **Phase C, the judgement.** Write the section of §3.7. Report the proof
  against the three goals of §1.

---

## 6. ADR alignment

No decision record governs the form of a threat model.

ADR-020 governs dependencies. `TmCheck.scala` names `zio-json` 0.8.0 and `zio`
2.1.24, both already pinned in `build.sbt`, and adds no library to the project.

The decision records the model cites are cited the same way in the document, as
external references of a control.

---

## 7. Verification plan

From the repository root:

```bash
scala run docs/dev/threat-models/tools/TmCheck.scala -- docs/dev/threat-models/COMPOSE-PERSISTENT-TM.cdx.json
```

Expected output: one line per flow with the zones it crosses, then
`decoded, references resolve`. A failure prints one line per defect and the
command exits with status 1.

Whether the two libraries resolve from the local cache with nothing fetched is
not yet known. The first run in Phase A is made with the runner's `--offline`
option. If it reports a missing artifact, the user makes the first run without
that option, which fetches the artifact from Maven Central.

**The crossings.** Each printed line is compared with the `Crosses` column of
§2.5 of the application model for the flows `compose-persistent` has.

**No loss.** Every row of §2.1 to §2.6 and every field of every YAML entry of
the application model that applies to `compose-persistent` is located in the
set by the mapping of §3.3. The comparison is reported per section as a pass or
a finding. Content with no CycloneDX field is a finding for §3.7 and not a
failure.

**The figures.** Every risk has an `inherentRisk` with a probability, a loss
range, a likelihood rationale, an impact description, and a rating rationale
that begins with the illustrative sentence. The check is made by reading the
`TmCheck` output and the document, and is reported as a pass or a finding.

**The diagram.** It is rendered in a light and a dark theme by the method of
the threat-modelling skill's stage 4.

**The project's suite.** The change adds one Scala file outside the build, so
the tiers that need no image run: `sbt 'commonJVM/test; server/test'`,
`sbt app/test` and `sbt "serverIt/test"`. No file under `modules/` and no image
changes, so no BATS run is due.

---

## 8. Decisions

### 8.1 Ruled

| Label | Ruling |
|---|---|
| `TM-D-1` | The target is the CycloneDX 2.0 threat-model schema. The OWASP Threat Model Library schema is not used. |
| `TM-D-2` | Stay in Markdown: the preamble, the header lines, the admits table, the coverage tables, the Mermaid diagram, the observations. |
| `TM-D-3` | Each admitted set is also a property on its boundary. |
| `TM-D-4` | Entry points are interfaces on an asset, one per credential. |
| `TM-D-5` | An asset that is not data is a CycloneDX asset of type `resource`, `infrastructure` or `service`. |
| `TM-D-6` | The ruling on a threat is a risk response strategy: `reduce`, `accept`, `share`, `avoid`. Routing a threat to another repository is `share`. |
| `TM-D-7` | A risk carries no rating. The figures are recorded in register. Replaced by `TM-D-39`. |
| `TM-D-8` | A prerequisite of a threat source is a property on the scenario. |
| `TM-D-9` | The security property is a property on the threat. The name `invariant` is dropped. |
| `TM-D-10` | A failure mode is split by content. Steps an actor takes are an attack path. Conditions in the system are a marked section of the threat's description. Both may be filled. |
| `TM-D-11` | A threat may have several scenarios, one per affected asset. |
| `TM-D-12` | A control's decision record, implementing file and test are external references. |
| `TM-D-13` | Nested boundaries are zones with a parent. |
| `TM-D-14` | The STRIDE class is the threat's category. |
| `TM-D-15` | The field name `triage` is dropped. Its parts are the scenario's actor, the damage scenario and the mitigations. |
| `TM-D-16` | The model is written against one pinned commit of `2.0-dev`. |
| `TM-D-17` | The Python validator `jsonschema` may be installed once. Replaced by `TM-D-32` and `TM-D-34`. |
| `TM-D-18` | One document per deployment, each complete and maintained by hand, with a check that the shared part stays the same. Not applied in this plan, which writes one set (`TM-D-33`). |
| `TM-D-19` | Every threat with no existing mitigation is accepted. A threat whose status is `open` gets a risk response with `strategy: accept`. |
| `TM-D-20` | A deployment's set is self-contained. |
| `TM-D-21` | A set lists only what its deployment has. |
| `TM-D-22` to `TM-D-27` | The security review's use of the model, and a way to start a model in a new project. Not applied in this plan (`TM-D-33`). |
| `TM-D-28` | An acceptance is recorded in the model only. The risk response carries `strategy: accept` and the reason in its `description`. No decision record is written for it. |
| `TM-D-29` | Every acceptance under `TM-D-19` has the same reason. Each such response's `description` holds this sentence: "The system is in development and has no live deployment." |
| `TM-D-30` | No risk object is written. Withdrawn by `TM-D-36`. |
| `TM-D-31` | The document uses CycloneDX's own fields and terms. An extension is used only where it is explicitly ruled. The Markdown document around the JSON is such a ruling, and so are the properties of `TM-D-3`, `TM-D-8`, `TM-D-9` and `TM-D-38`. |
| `TM-D-32` | No Python file is written. A tool, where one is needed, is written in Scala. |
| `TM-D-33` | The plan is a proof on one set, `COMPOSE-PERSISTENT`, judged against the three goals of §1. The rest is decided after the proof. |
| `TM-D-34` | The check is a `zio-json` decoder into case classes. No schema validator is used. |
| `TM-D-35` | The pinned bundled schema is copied into the repository for reference. |
| `TM-D-36` | The risk module is used. Each threat scenario has a risk. A risk's ratings and a response's effectiveness are mapped onto register's valuations and mitigations later, with the tool that reads them. |
| `TM-D-37` | A loss estimate is read by convention. `minimum` and `maximum` alone are a lognormal statement. With `mostLikely` the three are a metalog statement with anchors at the 10th, 50th and 90th percentile, and the term count follows the anchors. The convention is documented, and `docs/dev/TODO.md` item 74 records that the system must be able to set its values as defaults. |
| `TM-D-38` | `register:ingress-point` and `register:control-acts` are properties. The schema allows properties, so the document stays valid against it. |

| `TM-D-39` | Every risk in the document carries figures. They may be invented and are grounded where possible. The reasoning behind each is written in the model where the schema has a field for it, and otherwise in the Markdown. The document marks the figures as illustrative. Replaces `TM-D-7`. |

### 8.2 Open

None.

### 8.3 Derived by the author, confirmed with this plan

1. Every threat scenario has a risk, including the scenario of the one
   mitigated threat. The statement sentence is stored once, as the risk's
   `statement`.
2. A rating's figures go on the risk. Every risk has an `inherentRisk`. A
   `residualRisk` is written only where a control exists as built, which in
   this set is T5. The schema also allows a likelihood on the threat scenario
   and impacts on the damage scenario. Those two fields are not used.
3. The reasoning and the illustrative marker use the schema's own fields, as
   the table in §3.3 states. No property is added for them.
4. The likelihood's timeframe is one year, `P1Y`. The currency is `EUR`.
5. Outstanding work on a threat moves to the Markdown, and the applicability
   marker is dropped.
6. `TmCheck` also checks references and prints the crossings, beside decoding.
7. `Actor.party` is not decoded.

---

## 9. File inventory

The inventory document is `docs/archive/plans/DONE-PLAN-TM-CYCLONEDX-INVENTORY.md`. It
lists more files than this reduced plan writes. The files this plan writes are
the three of §3.2 and the schema copy, which it already lists, and
`docs/dev/threat-models/tools/TmCheck.scala`, which is proposed in
`.claude/protocol/pending`. No file this plan touches is under `modules/` or is
`build.sbt`, so the approval hook gates none of them.

---

## 10. Terminology impact

No term in `docs/user/TERMINOLOGY.md` is made stale. Its §8.1 gives the threat
models' meaning of "trust boundary" as a line around components with a control.
That meaning holds: the enclosed region is recorded as a zone and the term is
unchanged.
