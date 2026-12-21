# PLAN — Splitting the threat models into an application model and a deployment model

**Plan code `TMS`.** Decisions in this document are labelled `TMS-D-1` upward.
`TMS-D-1` to `TMS-D-4` are ruled in §9.1. No decision is open. §9.3 lists what
the author derived, which is confirmed with the approval of this plan.

**Status.** Written 2026-12-14. Approved on 2026-12-15: the token names the
plan. Phase A is implemented. Phases B to E are not started.

The inventory is `docs/dev/plans/PLAN-TMS-THREAT-MODEL-SPLIT-INVENTORY.md`
(§12).

---

## 1. What this plan is for

A threat model here is a document set that describes one system as built and
lists what can go wrong with it. Risquanter has two today, and they
overlap.

This plan replaces them with two models that do not overlap:

- **The application model** covers the code this repository builds: the server
  and the single-page application (SPA), which is the browser front end.
- **The deployment model** covers one environment the code runs in: Docker
  Compose with persistence. It names the application model and points into it.

Both are written in CycloneDX 2.0. CycloneDX is a standard format of OWASP (the
Open Worldwide Application Security Project) for bills of materials, and its
version 2.0 adds objects for threat models. The format is JSON (JavaScript
Object Notation).

The plan also extends the tool that checks a model, so that the rules of the
new layout are enforced by a program and do not depend on a reader's memory.

**In scope.**

- The checking tool `TmCheck.scala` learns the layout, the links between two
  models and the evidence a control cites (§4).
- A new application model, three files (§6).
- The deployment model rewritten against it (§7).
- The old application model archived, and the methodology document brought to
  the new format (§8).

**Not in scope.** Reading a model into a risk tree, which
[`PLAN-TMI-THREAT-MODEL-INGESTION.md`](PLAN-TMI-THREAT-MODEL-INGESTION.md)
holds. Models for the in-memory Compose variant and the two k3d deployments.
A model of the build and its sources.

---

## 2. What exists today

| File in `docs/dev/threat-models/` | Holds |
|---|---|
| `APPLICATION-TM.md`, `APPLICATION-TM-NOTE.md` | one model for four deployments, in Markdown with one YAML block per threat (YAML Ain't Markup Language, a text format for structured data) |
| `COMPOSE-PERSISTENT-TM.cdx.json`, `COMPOSE-PERSISTENT-TM.md`, `COMPOSE-PERSISTENT-TM-NOTE.md` | the model of one deployment in CycloneDX 2.0, written as a proof of the format |
| `tools/TmCheck.scala` | a Scala script that decodes one CycloneDX document, checks that its references resolve and prints the zones each flow crosses |
| `TM-METHODOLOGY-CONCEPTS.md` | how a model is built. Its §2 still describes the Markdown and YAML format |
| `schema/cyclonedx-2.0-bundled.schema.json` | the CycloneDX 2.0 schema at commit `2da6fa4a32a2` of 2026-11-16, kept for reference |

The deployment model repeats twenty threats of the application model, T5 to
T24. A change to one threat is made in both today.

The deployment model holds 20 threats, 20 threat scenarios, 20 risks, 51
controls and 14 damage scenarios. Each threat has one scenario. Each risk
writes its own loss range. Three risks carry a `residualRisk`.

---

## 3. The layout both models follow

Each rule below is already ruled. This section states it in place, with the
decision that ruled it.

### 3.1 Objects

Ruled as `TMI-D-1` in `PLAN-TMI-THREAT-MODEL-INGESTION.md` §7.

- A **threat** is one abstract thing that can go wrong.
- A **threat scenario** is one concrete way it happens. A threat has one
  scenario, or one per element where a control's status or the figures differ.
- A **risk** carries the likelihood and the responses. Each scenario has one
  risk.
- A **damage scenario** is what is lost. The loss range is stated once, on the
  damage scenario. A risk names its damage scenario and states no loss.
- A **response** names the controls that act on one risk. It carries its own
  `status`.
- A **trust boundary** object names the controls that define a boundary, in
  `controlsAtBoundary`. A control is named in a response or at a boundary,
  never both for one risk.

### 3.2 What a response states

Ruled as `TMI-D-6` to `TMI-D-9` in `PLAN-TMI-THREAT-MODEL-INGESTION.md` §11.

- `effectiveness.percentage` is the share of the likelihood the controls
  remove. It is at least 0 and below 1.
- The property `risquanter:mitigation:loss-reduction` is the share of every
  loss that is removed, with the same bounds.
- Either is written on a response, where it holds for that risk, or on a
  control, where it holds for every risk the control answers.
- No `residualRisk` is written. No figure with a control in place is written.
- Every property of this project is named with the prefix `risquanter:`.

### 3.3 Figures

Ruled as `TM-D-37` and `TM-D-39` in
[`DONE-PLAN-TM-CYCLONEDX.md`](../../archive/plans/DONE-PLAN-TM-CYCLONEDX.md).

Every risk carries a likelihood per year, and every damage scenario a loss
range in EUR. A range of `minimum` and `maximum` is the 5th and the 95th
percentile of a lognormal loss. With `mostLikely` the three numbers are the
10th, 50th and 90th percentile of a metalog loss. Every figure is marked as
illustrative.

---

## 4. The check

### 4.1 What it does

`TmCheck.scala` gains three groups of rules. A rule is enforced at the earliest
of three levels that can hold it:

1. **The class refuses the shape.** A field the layout forbids is absent from
   the case class, and the decoder rejects a document that carries it.
2. **A rule over one document.** A function reads the decoded document and
   returns the objects that break the rule.
3. **A rule over several documents or over the repository.** The check loads
   the other model, or reads a file the document cites.

**Layout rules.**

| Rule | Level | Check |
|---|---|---|
| No residual rating | 1 | `residualRisk` leaves `Risk` |
| The loss is on the damage scenario | 1 | `impacts` leaves `Rating`, and `DamageScenario` gains a required `impacts` |
| A control enters through a response or a boundary | 1 | `mitigations` leaves `Threat` (§9.3 item 1) |
| Only ruled properties | 2 | every property name is a case of `RuledProperty`, on an object that case allows |
| One risk per scenario | 2 | each risk names one scenario, and each scenario is named by one risk |
| One scenario per element | 2 | two scenarios of one threat share no element |
| A threat's elements follow its scenarios | 2 | a threat's `affects` equals the union of its scenarios' `affects` |
| One loss per risk | 2 | each risk names one damage scenario, and that scenario has one impact with a loss range and a currency |
| A response is complete | 2 | `reduce` and `share` name a control and state an effect. `accept` names no control and states none |
| An effect is stated once | 2 | a control with an effect of its own is named by no response that states the same kind of effect |
| Boundary or response | 2 | a control in `controlsAtBoundary` is in no response |
| No unused control | 2 | every control is named by a response or a trust boundary, or links to a risk of another document (§5.2). A control that only such a link puts to use is printed as a warning for review, and the check still passes |
| A share is below 1 | 1 | `Share` refuses a value outside 0 to below 1 |

**Evidence rules.** A control cites files as external references. Control C1
today:

```json
{ "type": "documentation", "url": "docs/dev/decision-records/ADR-022-secret-handling.md",
  "comment": "\"Secrets must never appear in logs or error messages\"" },
{ "type": "vcs", "url": "containers/prod/Dockerfile.frontend-prod" },
{ "type": "test-report", "url": "tests/bats/suite-a-full-prod.bats", "comment": "Test A08" }
```

Nothing reads these today.

| Rule | Check |
|---|---|
| The path exists | every reference that is a path names a file in the repository. An absolute path, and a path with a `..` segment, breaks the rule without being read, because it can name a file outside the repository |
| The quote is still there | a `comment` in double quotes occurs in the cited file, with runs of white space compared as one space |
| The test is still there | a `test-report` comment `Test <id>` names a test whose title in the cited file begins with `<id>` |
| Status follows evidence | `verified` needs a `test-report` reference on each control of the response. `implemented` needs a `vcs` reference. `recommended` has neither |

**Link rules.** These read the links of §5 and need both documents.

| Rule | Check |
|---|---|
| A link resolves | the serial number names a loaded document, and the object exists in it |
| The version matches | the version in every link equals the target document's `version` |
| The document has not changed | the hash on the document link equals the hash of the target file |
| The object has not changed | the hash on an object link equals the hash of the object today |
| The comment names the object | an object link's `comment` is the target's `refId`, a space, and its `name` |
| Links run one way | a document that is linked to holds no link back |
| Identifiers are not reused | no control `refId` occurs in two documents. A threat `refId` in two documents has the same `name` in both |
| Nothing is stated twice | no risk `statement` occurs in two documents |

**The report.** When a hash or a version does not match, the check prints one
line per link into that document, in two groups: objects whose hash still
matches, and objects that changed. It then prints the link text with the new
version and the new hashes, ready to paste. Pasting them is the reviewer's
statement that the changed objects were read again.

**What no program checks.** Whether a scenario on `register-server` concerns
the container or the code inside it is a judgement. §5.3 records it once per
threat.

### 4.2 Signatures

The file keeps its existing declarations except where shown. Family search for
every type below: keep. No type in `TmCheck.scala` or under `modules/` names a
document link, a hash, a rule of a threat model or a defect of one. The types
under `modules/` are not reachable from the tool, which shares no code with the
build's modules.

A field stays `String` where the schema says `string` with no narrower
contract, as the file's approved design states. Each `String` below carries its
reason.

```scala
/** The serial number of a document: the schema's "urn:uuid:" followed by a UUID. */
final case class SerialNumber(uuid: UUID) // java.util.UUID, imported at the top of the file (ADR-011 §3)
object SerialNumber:
  val Prefix = "urn:uuid:" // fixed by the schema's serialNumber pattern
  def parse(text: String): Either[String, SerialNumber]

/** The version of a document, which the schema bounds to 1 and above. */
final case class DocumentVersion(value: Int)
object DocumentVersion:
  def parse(value: Int): Either[String, DocumentVersion]

/** A link into another document: the document, its version, and one object of it or none. */
final case class BomLink(serial: SerialNumber, version: DocumentVersion, element: Option[RefId])
object BomLink:
  def parse(text: String): Either[String, BomLink]
  def render(link: BomLink): String

/** A SHA-256 hash as 64 lower-case hexadecimal digits. */
final case class Sha256(hex: String)
object Sha256:
  def parse(text: String): Either[String, Sha256]
  def of(bytes: Array[Byte]): Sha256

enum HashAlgorithm:
  case Sha256 // spelled "SHA-256" in the schema's hashAlgorithm enum
final case class Hash(alg: HashAlgorithm, content: Sha256)

/** What an external reference names: a file of this repository, or an object of another document. */
enum ReferenceTarget:
  case RepositoryPath(path: String) // a path, compared with the file system and refined no further
  case Link(link: BomLink)

enum ReferenceType:
  case Documentation, Vcs, TestReport, ThreatModel

final case class ExternalReference(
  `type`: ReferenceType,
  @jsonField("url") target: ReferenceTarget,
  comment: Option[String], // free text of the schema
  hashes: Option[List[Hash]]
)

/** A share that a control removes: at least 0 and below 1. */
final case class Share(value: Double)
object Share:
  def parse(value: Double): Either[String, Share]

final case class Effectiveness(percentage: Share)

/** The properties this project writes, each with its name in the document. */
enum RuledProperty(val spelling: String):
  case Admits           extends RuledProperty("risquanter:admits")
  case IngressPoint     extends RuledProperty("risquanter:ingress-point")
  case SecurityProperty extends RuledProperty("risquanter:security-property")
  case Prerequisite     extends RuledProperty("risquanter:prerequisite")
  case ControlActs      extends RuledProperty("risquanter:control-acts")
  case LossReduction    extends RuledProperty("risquanter:mitigation:loss-reduction")

final case class Control(
  refId: RefId, name: String, description: Option[String],
  status: Option[ControlStatus], appliesTo: Option[List[Ref]],
  effectiveness: Option[Effectiveness],
  externalReferences: Option[List[ExternalReference]], properties: Option[List[Property]]
)
final case class RiskResponse(
  refId: RefId, strategy: ResponseStrategy, description: Option[String],
  controls: Option[List[Ref]], status: Option[ControlStatus],
  effectiveness: Option[Effectiveness],
  externalReferences: Option[List[ExternalReference]], properties: Option[List[Property]]
)
final case class Likelihood(
  level: LikelihoodLevel, probability: Double, timeframe: String, rationale: Option[String]
)
final case class Rating(likelihood: Likelihood, rationale: Option[String])
final case class Risk(
  refId: RefId, name: String, statement: String, description: Option[String],
  relatedThreats: List[Ref], relatedDamageScenarios: List[Ref],
  inherentRisk: Rating, responses: Option[List[RiskResponse]]
)
final case class DamageScenario(
  refId: RefId, name: String, description: Option[String],
  affects: Option[List[Ref]], impacts: List[Impact]
)
final case class Threat(
  refId: RefId, name: String, description: Option[String],
  categories: List[ThreatCategory], affects: List[Ref],
  externalReferences: Option[List[ExternalReference]], properties: Option[List[Property]]
)
final case class TrustBoundary(refId: RefId, boundary: Ref, controlsAtBoundary: List[Ref])
final case class Threats(
  methodologies: List[String], threats: List[Threat],
  threatScenarios: List[ThreatScenario], attackPaths: List[AttackPath],
  trustBoundaries: List[TrustBoundary]
)
final case class Document(
  specFormat: String, specVersion: String,
  serialNumber: SerialNumber, version: DocumentVersion,
  blueprints: List[Blueprint], threats: Threats, controls: List[Control], risks: Risks
)

/** The rules of §4.1, one case per row. */
enum Rule:
  case DuplicateRefId, UnresolvedRef, UnruledProperty, RiskPerScenario, ScenarioPerElement,
    ThreatAffects, LossPerRisk, ResponseComplete, EffectStatedOnce, BoundaryOrResponse,
    UnusedControl, PathExists, QuotePresent, TestPresent, StatusFollowsEvidence,
    LinkResolves, LinkVersion, DocumentHash, ObjectHash, LinkComment, LinksOneWay,
    IdentifierReused, StatementTwice

/** One breach of one rule. `at` is the path of the object, built by the tool for display. */
final case class Defect(rule: Rule, at: String, detail: String)

/** A finding for the user's review. It does not fail the check. */
final case class Warning(at: String, detail: String)

/** A document as read from disk: its path, its bytes, its JSON and its decoded form. */
final case class Loaded(path: String, bytes: Array[Byte], json: Json, document: Document)

def load(path: String, bytes: Array[Byte]): Either[String, Loaded]

def layoutDefects(document: Document): List[Defect]
/** The controls that no response and no trust boundary names, and that link to a risk of another document. */
def layoutWarnings(document: Document): List[Warning]
def evidenceDefects(document: Document, fileText: String => Option[String]): List[Defect]
def linkDefects(models: List[Loaded]): List[Defect]

/** The JSON text that is hashed: object keys in code-point order, no white space outside strings. */
def canonical(json: Json): String
/** The object of a document that declares this `refId`, as written. */
def objectOf(json: Json, id: RefId): Option[Json]
/** What an object link's hash covers: the object, and for a control the responses that name it. */
def hashedObject(model: Loaded, id: RefId): Option[Json]
/** The lines of §4.1's report for one target document. */
def linkReport(models: List[Loaded], target: Loaded): List[String]

@main def tmCheck(repositoryRoot: String, documentPaths: String*): Unit
```

`duplicateRefIds` and `unresolvedRefs` change their result to `List[Defect]`.
`decode`, `enclosingZones` and `crossings` are unchanged.

`Warning` and `layoutWarnings` were ruled by the user on 2026-12-15: a control
is removed from a model only with the user's approval, so a control that only
a link puts to use is listed for review. Family search for `Warning`: keep.
`Defect` carries a `Rule` and fails the check, and a warning does neither.

**Structure outcomes**, in the words of the `algebraic-structure` skill.

- `layoutDefects`, `evidenceDefects`, `linkDefects`: aggregation. Each is the
  concatenation of one function per rule, and `List[Defect]` with `Nil` is the
  monoid. Holds.
- `BomLink.parse` and `BomLink.render`: an inverse pair. `render` is total,
  `parse` is partial, and `parse(render(x)) == Right(x)` is the law a test
  pins. Holds.
- `SerialNumber.parse`, `DocumentVersion.parse`, `Sha256.parse`, `Share.parse`:
  validation of one value each. None.
- `canonical`: a transformation of a JSON tree, a fold over it. Its law is that
  two texts of the same JSON value give the same result. Holds.
- `objectOf`, `hashedObject`, `linkReport`, `load`, `layoutWarnings`: none.

`evidenceDefects` takes the file reader as a function, so the rules are tested
without a file system. `tmCheck` supplies a reader over `repositoryRoot`.

### 4.3 Tests

The tool has no test today. Each rule of §4.1 gets one case that passes and one
that fails, built from one small valid document held in the test. Further
cases: the law of `BomLink`, `canonical` on two key orders of one object, and
each `parse` on a value it refuses. A last spec loads the real documents of
`docs/dev/threat-models/` and expects no defect. It is added in Phase D, when
both documents follow the layout.

The tests run in the sbt project `tmCheck` (`TMS-D-4`), whose base directory is
`docs/dev/threat-models/tools`. sbt compiles a source in a project's base
directory as a main source, so `TmCheck.scala` stays where it is. The tests go
to the project's default test directory:

| File in `docs/dev/threat-models/tools/src/test/scala/` | Holds | Phase |
|---|---|---|
| `TmCheckSpec.scala` | the rule cases, the law of `BomLink`, `canonical`, and each `parse` | A |
| `ModelDocumentsSpec.scala` | the spec over the real documents | D |

`TmCheck.scala` loses its three `//> using` lines. They state the Scala version
and two library versions for the Scala runner, and `build.sbt` now states
them.

---

## 5. How the two models relate

### 5.1 Which model lists what (`TMS-D-1`)

A component that has a threat model of its own is the element of that model.
The enclosing model holds the component as one box.

A model lists every scenario on its own elements, and every scenario that one
of its controls answers. Four cases follow, with the application as the
component and the deployment as the enclosing model:

| The scenario's element | The control | Written as |
|---|---|---|
| deployment's | deployment's | a risk and a response in the deployment model |
| deployment's | application's | a risk in the deployment model, whose response links to the application's control |
| application's | deployment's | a risk in the application model. The deployment's control links to that risk |
| application's | application's | a risk and a response in the application model. The deployment model does not show it |

Every link runs from the deployment model into the application model. The
application model names no deployment.

### 5.2 The link (`TMS-D-2`, `TMS-D-3`)

A reference field of the schema accepts only an object of the same document.
Its type is described as "an element identified by the attribute `refId` in the
same BOM document". A link into another document is a BOM-Link, the format's
own form, and the schema accepts it in `externalReferences`.

Both documents gain a `serialNumber`, a random identifier, and a `version`, a
whole number raised by 1 with every change.

**The document link.** The asset `SRV` of the deployment model names the
application model once:

```json
{ "type": "threat-model",
  "url": "urn:cdx:<serial of the application model>/3",
  "hashes": [ { "alg": "SHA-256", "content": "<hash of the application file's bytes>" } ] }
```

**An object link.** The response of the deployment risk on threat T12 names the
application's control C26:

```json
{ "type": "threat-model",
  "url": "urn:cdx:<serial of the application model>/3#C26",
  "comment": "C26 Only the SHA-256 hash of a workspace key is stored",
  "hashes": [ { "alg": "SHA-256", "content": "<hash of C26 as §5.2 defines it>" } ] }
```

A control of the deployment model that answers an application risk carries the
same kind of link in its own `externalReferences`, with the risk as the object.
Its `effectiveness` then holds for that risk.

**What an object's hash covers.** The object is taken as written in the file,
and turned into text in one fixed form: the keys of every JSON object in
code-point order, no white space outside strings, and strings and numbers as
`zio-json` writes them. The hash is SHA-256 of that text in UTF-8. For a
control the hashed value is a list: the control, then every response of its
document that names it, in the order of their `refId`. A control's status is
on its responses, so a change of status changes the hash.

A tool other than `TmCheck.scala` can follow these links. It cannot be relied
on to reproduce an object's hash, because the number format is that of one
library.

### 5.3 Where each threat goes

This table is a proposal. Phase B checks each row against the control's
description and the code, and the user reviews the result before a file is
written.

| Threat | Model | Links |
|---|---|---|
| T4 sentinel identifier and SpiceDB | application | none in this plan. SpiceDB runs in no deployment modelled here |
| T5 key in the frontend's logs | deployment | none |
| T6 no transport encryption | deployment | none |
| T7 admin eviction route answers any caller | application | deployment controls C13 and C14 link to the risk |
| T8 no limit on one caller's request rate | application | deployment control C17 links to the risk. C15 and C16 move |
| T9 seed-entity counter exhausted | application | none. C18 moves |
| T10 nothing bounds the simulations in flight | application | deployment control C20 links to the risk. C19 and C21 move |
| T11 Irmin serves any caller | deployment | none |
| T12 PostgreSQL's public password | deployment | the response links to application control C26, which moves |
| T13 the collector accepts any caller | deployment | none |
| T14 query text in span attributes | application | deployment control C31 links to the risk. C29 and C30 move |
| T15 no Content-Security-Policy on the SPA document | application | deployment control C32 links to the risk. C33 moves |
| T16 an event stream outlives its key | application | none. C34 and C35 move |
| T17 no record ties an action to a caller | application | deployment control C37 links to the risk. C36 and C38 move |
| T18 to T24 | deployment | none |

C2 to C10 define boundaries of the deployment and move to
`controlsAtBoundary`.

`APPLICATION-TM.md` also records, per threat, its status in the in-memory
Compose variant and in the two k3d deployments. That content stays in the
archived file until those models are written.

---

## 6. The application model

Three new files in `docs/dev/threat-models/`:

| File | Holds |
|---|---|
| `SCALA-APPLICATION-TM.cdx.json` | the CycloneDX document |
| `SCALA-APPLICATION-TM.md` | preamble, header lines, the admits table, the diagram, the record of the STRIDE pass, and per threat how far its evidence reaches |
| `SCALA-APPLICATION-TM-NOTE.md` | assumptions and observations per component |

STRIDE names six classes of threat: spoofing, tampering, repudiation,
information disclosure, denial of service and elevation of privilege.

This is a new assessment and not a move of text. The old model draws
`register-server` as one box. The new one draws its inside:

- **Elements.** The server's layers that input passes through, from the HTTP
  routes to the services, the query engine and the repositories. The SPA. The
  SQL migrations.
- **Zones.** The trust zones of
  [`CONCEPTS.md`](../CONCEPTS.md) §6.1.
- **Flows.** One per ingress point that ADR-039 names, each followed from the
  point where a value enters to the point where it is refined. ADR is short for
  architecture decision record.
- **External elements.** Irmin, PostgreSQL, the collector and the browser are
  drawn as boxes outside the model's boundary. Their own threats belong to a
  deployment model.

The model is built by stages 1 to 7 of the `threat-modelling` skill. Stage 6,
the STRIDE pass, is handed to one background agent, as the skill prescribes.
The threats of §5.3 marked "application" enter with their identifiers
unchanged. New threats continue the numbering after T24.

A control's `status` in this model is `verified` when a test of the sbt tiers
proves it (§9.3 item 5).

---

## 7. The deployment model rewritten

`COMPOSE-PERSISTENT-TM.cdx.json`, `COMPOSE-PERSISTENT-TM.md` and
`COMPOSE-PERSISTENT-TM-NOTE.md` change as follows.

1. **What moved leaves.** The threats, risks and controls of §5.3 marked
   "application" are removed.
2. **Links.** `serialNumber` and `version` are added. The asset `SRV` gains the
   document link. The responses and controls of §5.3 gain their object links.
3. **Scenarios per element.** T24, a process leaving its container, gets one
   scenario and one risk per service. The hardening settings become one
   control, and each risk's response states its status for that service.
   Control C50 exists today only because a control carries one status, and it
   is merged.
4. **Boundary controls.** A `trustBoundaries` list is added, and C2 to C10 are
   named in `controlsAtBoundary`.
5. **Responses.** Each threat's `mitigations` list is replaced by responses on
   its risks. An existing control gets a `reduce` response with its status and
   an illustrative `effectiveness`. A control that does not exist gets a
   `reduce` response with status `recommended`. The `accept` response of an
   open threat stays beside them.
6. **Losses.** Each loss range moves from the risk to its damage scenario. A
   damage scenario whose risks state different ranges today is split.
7. **Residual ratings.** The three `residualRisk` objects are removed.
8. **Properties.** The five `register:` names become `risquanter:` names, in
   the JSON and in the table of `COMPOSE-PERSISTENT-TM.md` §1.
9. **Evidence.** Every control's references are brought to the evidence rules.
   The descriptions of C4 and C9 are corrected: both containers are hardened
   since commit `efaf273b`.
10. **The Markdown.** §1, §5 and §6 of `COMPOSE-PERSISTENT-TM.md` follow the
    JSON. The run command of the check is replaced by the one of §11.

---

## 8. Closing work

- **Headers.** Both models get `**Assessed:**` lines for the commit they were
  checked against, by stage 9 of the `threat-modelling` skill.
- **Archive.** The user moves `APPLICATION-TM.md` and `APPLICATION-TM-NOTE.md`
  to `docs/archive/threat-models/`, a directory this plan adds.
- **Methodology.** `TM-METHODOLOGY-CONCEPTS.md` §2 is rewritten for the
  CycloneDX format. It gains the layout of §3, the two kinds of model and the
  listing rule of §5.1, the link and the hashed form of §5.2, and the evidence
  rules. Its paragraph on checks planned with conftest is removed, because
  `TmCheck.scala` does that job.
- **The unit-test command.** `CLAUDE.md` and
  `.claude/skills/register-dev/SKILL.md` state the unit-test command as
  `sbt 'commonJVM/test; server/test'`. It becomes
  `sbt 'commonJVM/test; server/test; tmCheck/test'`, and the module table of
  each gains a row for `tmCheck`. Both files are Claude configuration, which
  the user alone writes. Phase A presents the edits as the file, the line
  before, the line after and the text to paste.
- **The skill.** `~/.claude/skills/threat-modelling/SKILL.md` is brought to
  the CycloneDX format: the documents of a model, the layout of §3, the link
  and the hashed form of §5.2, and the command of the check. The file is
  Claude configuration, which the user alone writes. Phase E presents the edit
  as the file, the line before, the line after and the text to paste.
- **`CLAUDE.md`.** Its sentence on identifiers that keep their spelling loses
  the words "the `register:` property prefix". Phase E presents this edit in
  the same form.
- **Other documents that name the old files.** `docs/dev/TODO.md` is corrected.
  `PLAN-QTS-QUERY-TEXT-SPAN.md` and `PLAN-SUPPLY-CHAIN-STRATEGY.md` are plans
  not yet implemented, so their mentions are presented to the user in Phase E
  and changed on the user's word.

---

## 9. Decisions

### 9.1 Ruled

**`TMS-D-1` — the application is a scope of its own. Ruled on 2026-12-13.** A
component with a threat model of its own is the element of that model. A model
lists every scenario on its own elements and every scenario one of its
controls answers. This replaces the sentence of `TM-D-20` in
`DONE-PLAN-TM-CYCLONEDX.md`, "A reader needs no other threat-model file except
the methodology document": a deployment's set is complete for its own scope.

**`TMS-D-2` — a link between two models is a BOM-Link with hashes. Ruled on
2026-12-13.** The link is written in `externalReferences`, which is a field of
the format, so no property is added for it. The hashes are in the reference's
own `hashes` field. §5.2 holds the forms.

**`TMS-D-3` — the hashed form of an object. Ruled on 2026-12-13.** Keys in
order and no white space, as §5.2 states. The methodology document describes
it.

**`TMS-D-4` — an sbt project runs the check. Ruled on 2026-12-15.** A rule in
`TmCheck.scala` stops nothing until something runs the tool. `build.sbt` gains
a project `tmCheck` at `docs/dev/threat-models/tools`, and the root project
aggregates it. `sbt tmCheck/test` runs the rule tests and the spec over the
real documents, and joins the unit-test command (§8). An edit to a model that
breaks a rule then turns the test tier red. `build.sbt` is an input of both
image builds, so the change makes one BATS run due, at the end of Phase A (BATS
is the Bash Automated Testing System, which runs this repository's smoke tests
against built images). The option not taken was to keep the tool a script run
by hand with `scala run`.

The project, added to `build.sbt` before the root project:

```scala
lazy val tmCheck = (project in file("docs/dev/threat-models/tools"))
  .settings(
    name := "tm-check",
    libraryDependencies ++= Seq(
      "dev.zio" %% "zio-json"     % zioJsonVersion,
      "dev.zio" %% "zio-test"     % zioVersion % Test,
      "dev.zio" %% "zio-test-sbt" % zioVersion % Test
    ),
    testFrameworks += new TestFramework("zio.test.sbt.ZTestFramework"),
    Test / fork          := true,
    Test / baseDirectory := (ThisBuild / baseDirectory).value
  )
```

The root project's aggregate becomes
`.aggregate(common.jvm, server, serverIt, app, tmCheck)`.

`zioJsonVersion` and `zioVersion` are the values `build.sbt` already defines
for the modules, `1.1.3` and `2.1.27`. `Test / fork` with the build root as
`Test / baseDirectory` lets the spec over the real documents cite them by
their repository-relative paths.

Two premises, and their state:

- *An image build still loads the build.* Verified by reading. The image
  builds copy `build.sbt` and only `modules/common/src/main/` with one further
  module, so `serverIt` and `app` are already projects whose directories are
  absent in the server image's build.
- *The block compiles and sbt takes a source in the project's base directory.*
  Verified on 2026-12-14 in a scratch build outside the repository, with sbt
  1.13.1, Scala 3.10.1 and the block above. A source in the base directory
  that carries a scala-cli header was compiled. `TmCheck.scala` as it stands
  compiled beside it. A `zio-test` spec ran in the forked test with the build
  root as its working directory. `tmCheck/run` decoded today's deployment
  model.

### 9.2 Open

None.

### 9.3 Derived by the author, confirmed with this plan

1. A threat's `mitigations` list is not written. Controls enter through a
   response or a trust boundary, and a third place would state them twice.
2. A risk names exactly one damage scenario. A leaf of a risk tree has one loss
   distribution.
3. A response's `status` says whether its controls exist for that risk. A
   control's own `status` is written only for a control named at a trust
   boundary. A control with no `status` is one the repository holds no evidence
   for, such as the host's accounts.
4. An object link's hash for a control covers the responses that name it,
   because those hold its status.
5. In the application model, `verified` means a test of the sbt tiers proves
   the control. In a deployment model it keeps its meaning: a test in that
   deployment proves it.
6. The five existing properties keep their names after the new prefix, as in
   `risquanter:admits`.
7. A control `refId` is used in one model only. A threat with scenarios in two
   models has the same `refId` and name in both.
8. The SPA belongs to the application model.
9. The application model's files are named `SCALA-APPLICATION-TM`.
10. The tool's types stay as they are designed today: `zio-json` decoders with
    `parse` functions that return `Either[String, T]`, and no Iron refinement.
    The tool shares no code with the modules.

---

## 10. Phases

The plan ships whole. Each phase ends green and halts.

- **Phase A — the check.** Add the project `tmCheck` to `build.sbt`. Write the
  types, the rules and the tests of §4. Run the tool on today's deployment
  model. It reports defects, which is expected, and the list is the work list
  of Phase D. Present the edits to the unit-test command (§8). A BATS run of
  suites A and C is due at the end of this phase.
- **Phase B — the sorting.** Check each row of §5.3 against the control's
  description and the code. Present the table. The user reviews it.
- **Phase C — the application model.** Write the three files of §6 by stages 1
  to 7 of the `threat-modelling` skill. The check passes on the document
  alone.
- **Phase D — the deployment model.** Apply §7. Add the spec over the real
  documents. The check passes on both documents together.
- **Phase E — closing.** Apply §8.

---

## 11. Verification plan

From the repository root:

```bash
sbt tmCheck/test
sbt "tmCheck/run . docs/dev/threat-models/SCALA-APPLICATION-TM.cdx.json docs/dev/threat-models/COMPOSE-PERSISTENT-TM.cdx.json"
```

Expected output of the run: one line per flow with the zones it crosses, then
one line `<path>: warning: <control>: <detail>` for each control that only a
link puts to use, then `decoded, no defect`. A warning does not change the exit
status. A failure prints one line per defect, then the report of
§4.1 where a link is stale, and the command exits with status 1.

Until Phase C writes the application model, the run names the deployment
model alone.

**No loss.** Every threat, control and assumption of today's two models is
located in one of the new models or named as dropped with its reason. The
comparison is reported per threat as a pass or a finding.

**The diagrams.** Each is rendered in a light and a dark theme by the method
of the skill's stage 4.

**The project's suite.** `sbt 'commonJVM/test; server/test; tmCheck/test'`,
`sbt app/test` and `sbt "serverIt/test"` run after each phase. Phase A changes
`build.sbt`, so a BATS run of suites A and C is due at its end. The user runs
it:

```bash
tests/bats/run-suites.sh C A
```

---

## 12. File inventory

The inventory document is
`docs/dev/plans/PLAN-TMS-THREAT-MODEL-SPLIT-INVENTORY.md`, which does not exist
yet and which the user creates by running `.claude/bin/approve-inventory` on
the proposal in `.claude/protocol/pending`.

No file under `modules/` is touched. `CLAUDE.md` and the two skill files of §8
are not on it, because the user edits them. Neither are the two files the user
moves to the archive.

---

## 13. ADR alignment

The full review of the records is presented when this plan is adopted, before
the first edit. The alignment as far as it is known:

- **ADR-020, supply chain.** Compliant. No tool or library is added.
  `zio-json` and `zio-test` are pinned in `build.sbt` already.
- **ADR-034, mitigation valuation.** Compliant. Its §5 says "Mitigated values
  are re-derived on demand", which is why no residual rating is written. Its
  §6 refuses a scale factor of zero, which is why `Share` refuses 1.
- **ADR-039, trust-boundary ingress.** The application model draws its ingress
  points. The plan changes none.
- **ADR-037, constants and closed sets.** Compliant. Each closed set of the
  tool is an enum, and each literal is named with its origin.
- **ADR-001, ADR-018 and ADR-010, validation, wrappers and the failure type.**
  A flagged point, §9.3 item 10. The tool's types are not domain types of the
  product, and its approved design keeps them free of Iron. ADR-010 makes
  `Failure` the one failure type of the server. `Failure` is declared in the
  `server` module, which the tool does not depend on, so the tool reports with
  `Either[String, T]` and `List[Defect]`. Confirmed by the user on 2026-12-15.
- **ADR-011, imports.** Compliant. Every type in a signature is written by its
  short name.
- **ADR-026, container images.** Compliant. Both image builds run sbt commands
  that name their projects, so neither resolves or compiles `tmCheck`.
- **ADR-029, injection defence.** Compliant. The tool builds no text for a
  parser.
- **ADR-033, exception boundaries.** Compliant. `UUID.fromString` is caught as
  `IllegalArgumentException` in `SerialNumber.parse`, and a file read as
  `IOException` where `tmCheck` reads it. The SHA-256 lookup is not caught,
  because every Java runtime provides that algorithm.
- **ADR-022 and ADR-036, secrets and confidential identifiers.** The models are
  public documents. They name no secret and no workspace identifier.

---

## 14. Terminology impact

No term of `docs/user/TERMINOLOGY.md` or `docs/dev/CONCEPTS.md` is made stale.
CONCEPTS §6.1 gives the threat
models' meaning of "trust boundary", which holds. The entries for threat,
threat scenario, damage scenario and control are proposed by the closing step
of `PLAN-TMI-THREAT-MODEL-INGESTION.md`.
