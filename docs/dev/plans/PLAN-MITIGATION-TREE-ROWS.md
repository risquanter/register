# Plan: the tree card is a grid of mitigations and nodes against selections

**Status:** Implemented. `commonJVM/test`, `server/test`, `app/test` and
`serverIt/test` are green. BATS suites C and A and the browser check of Part
B's verification plan are the user's and close the plan.
**Plan code:** MTR. **Inventory:** `docs/dev/plans/PLAN-MITIGATION-TREE-ROWS-INVENTORY.md`,
which the user writes.

The plan has three parts. The first sections cover the rows of a tree card and
the order of its selects, in the `app` module (Scala.js frontend) alone. Part
A changes the body and the answer of both analysis endpoints, in the `common`,
`server` and `app` modules. Part B makes the card's body a grid, in the `app`
module.

---

## Objective

On the Analyze view a tree card lists, under each node a mitigation is scoped
at, one row per mitigation. A mitigation row is drawn with the same component
and the same styles as a node row:

- It is built by `TreeNodeRow`, one level further in than its node, with an
  empty expand-arrow slot, so its icon lines up with a leaf's.
- It has the hover background of a node row.
- Hovering it highlights its node's curves on the chart, as hovering the node
  does.
- It has no left border, because a mitigation has no curve of its own.
- A click on it does nothing. A click on a node row selects the node for its
  detail, and a mitigation has no detail.

Two further things belong to this part:

- In both kinds of tree card, the tree select comes before the branch select.
- `computeSeed` in `AnalyzeView.scala` branches with a `match`.

What a mitigation row's boxes do is Part B's.

---

## ADR alignment

- **ADR-019** (frontend component architecture). Compliant. `TreeNodeRow`
  is stateless.
- **ADR-011** (imports). Compliant. No import is local.
- **ADR-037** (constants and closed sets). Compliant. The row kinds are the
  closed set `TreeNodeRow.NodeKind`. No string literal is introduced except
  the icon's path data, whose origin is stated.

---

## Exact signatures

### `TreeDetailView` — one border rule, one row decoration

The border rule takes the colour, so it reads no map.

```scala
/** The left border of a node row: solid in the curve colour, wider while
  * hovered; dotted for a query match with no curve; none otherwise. */
private def borderStyleFor(
  colour:       Option[HexColor],
  queryMatched: Boolean,
  isHovered:    Boolean
): String
```

The decoration every row on the card carries, which both row kinds call:

```scala
/** A grid row's name content: the border from `border`, and hovering
  * highlights the curves of `curveNode`. */
private def decorateRow(
  row:       HtmlElement,
  border:    Signal[String],
  curveNode: NodeId,
  view:      NodeView
): HtmlElement
```

The leaf-row spacer, which a mitigation row uses so its icon lines up with a
leaf's:

```scala
/** The empty expand-arrow slot of a row with no children. */
private def toggleSpacer(): HtmlElement
```

A mitigation row is a `TreeNodeRow` at its node's depth plus one, with
`NodeKind.Mitigation`, the mitigation's name as label, `toggleSpacer()` as
prefix, and the stale badge as suffix. It is decorated with no border and with
its node as `curveNode`. Part B gives its signature, `mitigationRow`.

### `TreeNodeRow.NodeKind` — the row kinds

Family search: `NodeKind` in
`modules/app/src/main/scala/app/components/TreeNodeRow.scala`, whose members
include `Portfolio` and `Leaf`. `Mitigation` is a case of it. A mitigation is
not a risk node, but the enum chooses the row's icon, which is what a
mitigation row needs.

```scala
enum NodeKind:
  case Portfolio, Leaf, Mitigation
```

The icon `match` in `TreeNodeRow.apply` holds
`case NodeKind.Mitigation => Icons.mitigation("node-icon")`.

### `Icons.mitigation`

Family search: `Icons` in `modules/app/src/main/scala/app/components/Icons.scala`,
for example `def leaf(cls: String = "node-icon"): SvgElement`. The path data is
Lucide's `shield` icon (ISC licence, the set the file already draws from).

```scala
/** Lucide `shield` — mitigation row. */
def mitigation(cls: String = "node-icon"): SvgElement =
  icon24(
    svg.cls := cls,
    svg.path(svg.d := "M20 13c0 5-3.5 7.5-7.66 8.95a1 1 0 0 1-.67-.01C7.5 20.5 4 18 4 13V6a1 1 0 0 1 1-1c2 0 4.5-1.2 6.24-2.72a1.17 1.17 0 0 1 1.52 0C14.51 3.81 17 5 19 5a1 1 0 0 1 1 1z")
  )
```

### `AnalyzeView.computeSeed` — the same rule as a `match`

The body is a match on whether the baseline holds a node other than the active
root, in the form `MitigationReadout.badgeAt` uses. A baseline holding only the
active root falls back as an empty one does, and the root is not checked again:

```scala
NonEmptyChunk.fromIterableOption(baseline -- activeRoot) match
  case Some(_) => (None, baseline.toList.filter(compareTreeNodeIds.contains).sortBy(_.value).take(cap))
  case None    => (activeRoot.filterNot(baseline.contains), activeRoot.filter(compareTreeNodeIds.contains).orElse(compareRoot).toList)
```

`AnalyzeView.scala` imports `zio.NonEmptyChunk`.

### The select order

In `TreeListView.apply`, both layouts place the tree select before
`leadingControl`. In `AnalyzeView.renderBranchPicker`, the
`compare-tree-select` comes before the `compare-branch-select` inside
`slot-select-pair`. No signature changes. The stylesheet rules for both pairs
give each select `flex: 1` and depend on no order.

### Stylesheet

A mitigation row uses `.tree-node-row`, `.tree-detail-inline` and
`.tree-node-row:hover` in `modules/app/styles/app.css`, as a node row does. It
has no rule of its own.

---

## Open decisions

None.

---

## Terminology impact

None. `docs/user/TERMINOLOGY.md` defines a selection as "the set of mitigations
a valuation applies". The interface edits a selection and does not change what
a selection is.

---

## Verification plan

Tests in `modules/app/src/test/scala/`:

- `app/components/TreeNodeRowSpec.scala`: the enum has exactly three values,
  and the three cases are distinct.
- `app/views/AnalyzeViewSeedSpec.scala` pins `computeSeed`.

The commands and the browser check are in Part B's verification plan, which
covers the whole card.

---

## A curve request states valuations, and the card is a grid

### What the two parts deliver

A caller can ask for one node's inherent curve beside another node's mitigated
curve, and for one node under several selections, in one request whose curves
share one loss axis. In the browser, one card compares several selections at
one node.

### Rulings

Labels MTR-D-1 to MTR-D-5 are not in use.

- **MTR-D-6.** A curve request is a list of valuations.
  Each valuation states one selection and the nodes whose curves are wanted
  under it. The answer has one entry per valuation, in request order, and each
  entry repeats its selection. Nothing is added to what was asked and nothing
  asked for is left out.
- **MTR-D-7.** A selection on the wire is one of three alternatives: inherent,
  residual, or a map from mitigation to how far it reaches. The reach is the
  mitigation's whole resolved scope or a list of nodes.
- **MTR-D-8.** The tree card is a grid. Rows are nodes and columns are
  selections. A checked box in a cell draws that node's curve under that column's
  selection. Part B holds the design.
- A node list naming a node outside a mitigation's resolved scope has no
  effect there and is not an error. A mitigation the tree does not hold fails
  the request.
- **MTR-D-9** and **MTR-D-10** are stated in Part B.
- **MTR-D-11.** A mirrored card follows the baseline's columns, selections and
  checked boxes. It takes the baseline's hidden marks once, when Mirror is turned on,
  and keeps its own from then on. Part B holds the design.

### How the parts relate

The grid's state is built from the request types of Part A: a column is a
selection, and a checked box is one node of one valuation.

---

### Part A — the curve request states valuations

#### The request and the answer

The curve read is `lec-multi`, with the `X-Branch` header and the query
parameters `at`, `omitAbsent` and `includeProvenance`. Its body and its answer
are below. Every tag is the case name of its alternative, which is how this project spells
a tagged value (ADR-037 §1).

```json
{ "valuations": [
    { "selection": { "kind": "Inherent" }, "nodeIds": ["<Enterprise>"] },
    { "selection": { "kind": "Residual" }, "nodeIds": ["<Cyber>"] },
    { "selection": { "kind": "Selected",
                     "mitigations": { "<MFA>": { "scope": "NodesOnly", "nodes": ["<Ransomware>"] },
                                      "<Insurance>": { "scope": "FullScope" } } },
      "nodeIds": ["<Cyber>", "<Ransomware>"] } ] }
```

```json
{ "valuations": [
    { "selection": { "kind": "Inherent" },
      "curves": { "<Enterprise>": { "curve": {}, "withMitigations": [] } } },
    { "selection": { "kind": "Residual" },
      "curves": { "<Cyber>": { "curve": {}, "withMitigations": ["<Insurance>", "<MFA>"] } } },
    { "selection": { "kind": "Selected", "mitigations": {} },
      "curves": { "<Cyber>": { "curve": {}, "withMitigations": ["<Insurance>", "<MFA>"] },
                  "<Ransomware>": { "curve": {}, "withMitigations": ["<MFA>"] } } } ] }
```

The exceedance read answers one figure. Its body is
`{ "selection": <selection> }` with the same three alternatives.

#### Rules

1. `selection` is required in a valuation and in the exceedance body. An absent
   `selection` is refused. One meaning has one spelling.
2. `"scope": "NodesOnly"` with an empty `nodes` list is refused.
3. `"kind": "Selected"` with an empty `mitigations` map is the inherent
   selection. The encoder never writes it.
4. A request states between 1 and 16 valuations. The bound is
   `LECCurvesMultiRequest.MaxValuations`, chosen by this project: each
   valuation whose selection is not inherent costs one mitigated fold of the
   tree.
5. Two valuations with equal selections are refused. Their nodes belong in one
   valuation.
6. Each valuation names at most `RiskTree.MaxNodes` nodes, and an empty
   `nodeIds` is refused.
7. A selection names at most `RiskTree.MaxMitigations` mitigations, and one
   node list holds at most `RiskTree.MaxNodes` nodes.
8. Every curve of one answer, across all its valuations, is sampled at the same
   loss values.
9. Every requested node present at the revision gets one curve per valuation
   that names it. A node the valuation's selection does not reach gets its
   curve with an empty `withMitigations`.
10. `withMitigations` is decided by scope: it names every mitigation
    the valuation's selection applies whose resolved scope covers the node or a
    node below it.
11. With `omitAbsent`, a node absent at the revision is left out of each
    valuation's `curves`. Without it, every absent node of every valuation is
    refused together.
12. Every selected mitigation the tree does not hold, across all valuations, is
    refused together, in identifier order.

Rules 1 to 7 are checked by the decoders, so a refused body answers as any
unreadable body does (ADR-001 §2, ADR-040 §5). Rules 11 and 12 and the empty
`nodeIds` refusal are checked by the service, where the tree is loaded.

#### Exact signatures

**`ScopeRestriction`**, in
`modules/common/src/main/scala/com/risquanter/register/domain/data/MitigationSelection.scala`.
Family search: the type's members are `FullScope` and `NodesOnly`, and no
other type denotes a restriction. `NodesOnly` has its own smart constructor,
after the pattern of `RiskTree.requireNodeCount(count, location)`, which takes
the location of its refusal from the caller.

```scala
sealed trait ScopeRestriction

object ScopeRestriction:
  /** The key naming which case a restriction states. */
  final val ScopeField = "scope"

  case object FullScope extends ScopeRestriction

  /** Built only by `nodesOnly`, which bounds the set and never builds an empty one. */
  final case class NodesOnly private[ScopeRestriction] (ids: Set[NodeId]) extends ScopeRestriction

  /** The restriction to `ids`. An empty set is refused with
    * `FieldProblem.NodeIdsEmpty`, and a set above `RiskTree.MaxNodes` with
    * `FieldProblem.TooMany`, both at `location`. */
  def nodesOnly(ids: Set[NodeId], location: ErrorLocation): Validation[ValidationError, ScopeRestriction]

  given Equal[ScopeRestriction] = Equal.default
```

**`MitigationSelection`**, same file. Its cases are `Inherent`, `Residual` and
`Selected`, with `Enumerated` and `single` beside them. One `create` builds a
selection from a map, and the codec and schema are those of
`MitigationSelection` alone.

```scala
object MitigationSelection:
  /** The key naming which case a selection states. */
  final val TagField = "kind"

  /** The selection `entries` states. An empty map is `Inherent`. More entries
    * than `RiskTree.MaxMitigations` are refused at
    * `ErrorLocation.requestField(FieldName.Mitigations)`. */
  def create(entries: Map[MitigationId, ScopeRestriction]): Validation[ValidationError, Enumerated]

  @jsonDiscriminator(ScopeRestriction.ScopeField)
  private enum RawScope:
    case FullScope
    case NodesOnly(nodes: List[NodeId])

  @jsonDiscriminator(TagField)
  private enum Raw:
    case Inherent
    case Residual
    case Selected(mitigations: Map[MitigationId, RawScope])

  private def fromRaw(raw: Raw): Validation[ValidationError, MitigationSelection]
  private def toRaw(selection: MitigationSelection): Raw

  given codec: JsonCodec[MitigationSelection]
  given schema: Schema[MitigationSelection]
```

`fromRaw` builds each `NodesOnly` through `ScopeRestriction.nodesOnly`, located
at `ErrorLocation.Field(ErrorSubject.Mitigation(id), FieldName.Nodes)`, then
calls `create`, and accumulates every refusal. `toRaw` is total over the three
cases and writes mitigations and nodes in identifier order. The codec decodes
through `fromRaw`, and the schema is derived from `Raw` and mapped through it
(ADR-038 §1). `Enumerated` is a selection stated by naming its mitigations,
which is what the interface edits.

A compile-level premise, settled by the first compile of `commonJVM`: zio-json
and Tapir derive a codec and a schema for a private `enum` nested in an object.
The existing private `Raw` case classes in the same position derive.

**`IronTapirCodecs`**, in
`modules/common/src/main/scala/com/risquanter/register/http/codecs/IronTapirCodecs.scala`.
Family search: `given nodeIdKeyedMapSchema[V: Schema]: Schema[Map[NodeId, V]]`.
The new member follows it.

```scala
given mitigationIdKeyedMapSchema[V: Schema]: Schema[Map[MitigationId, V]] =
  Schema.schemaForMap[MitigationId, V](_.value)
```

**Three enum cases**, in
`modules/common/src/main/scala/com/risquanter/register/domain/errors/ErrorLocation.scala`.
Family search: `enum BoundedCollection` with `case Nodes, Mitigations, Children,
PipelineSteps`; `enum FieldName` with `case Mitigations`; `enum FieldProblem`
with `case DuplicateMitigationId(id: MitigationId, occurrences: NonNegativeInt)`.
No existing case denotes a valuation or a repeated selection.

```scala
enum BoundedCollection:
  case Nodes, Mitigations, Children, PipelineSteps, Valuations

enum FieldName:
  // Analysis reads
  case Valuations

enum FieldProblem:
  case DuplicateSelection(occurrences: NonNegativeInt)
```

`FieldProblem.code` maps `DuplicateSelection` to
`ValidationErrorCode.DUPLICATE_VALUE`, as it maps `DuplicateMitigationId`.
`ValidationMessages` holds `"valuations"` for the collection and, for the
problem, the sentence
`s"duplicate selection — stated by $occurrences valuations; state it once and list every node under it."`,
in the form of the `DuplicateMitigationId` sentence.

**The requests**, in
`modules/common/src/main/scala/com/risquanter/register/http/requests/AnalysisRequests.scala`.
Family search: wire request types with a private constructor, a `create`, a
private `Raw` and a codec that runs `create`; the existing member is
`LECCurvesMultiRequest`. `CurveValuationRequest` joins it.

```scala
/** One valuation of a curve request: a selection, and the nodes whose curves
  * are wanted under it. */
final case class CurveValuationRequest private (selection: MitigationSelection, nodeIds: List[NodeId])

object CurveValuationRequest:
  /** A valuation names at most as many nodes as a tree can hold. */
  def create(selection: MitigationSelection, nodeIds: List[NodeId]): Validation[ValidationError, CurveValuationRequest]

  private case class Raw(selection: MitigationSelection, nodeIds: List[NodeId])
  given codec: JsonCodec[CurveValuationRequest]
  given schema: Schema[CurveValuationRequest]

/** Body of the multi-node curve read: the valuations to answer. */
final case class LECCurvesMultiRequest private (valuations: List[CurveValuationRequest])

object LECCurvesMultiRequest:
  /** The most valuations one request states. Chosen by this project: each
    * valuation whose selection is not inherent costs one mitigated fold. */
  val MaxValuations: NonNegativeInt = 16

  /** At least one valuation, at most `MaxValuations`, and no two with equal
    * selections. Every breach is reported together. */
  def create(valuations: List[CurveValuationRequest]): Validation[ValidationError, LECCurvesMultiRequest]

  private case class Raw(valuations: List[CurveValuationRequest])
  given codec: JsonCodec[LECCurvesMultiRequest]
  given schema: Schema[LECCurvesMultiRequest]

/** Body of the exceedance-probability read: the selection the figure is
  * computed under. */
final case class ProbOfExceedanceRequest(selection: MitigationSelection)

object ProbOfExceedanceRequest:
  given codec: JsonCodec[ProbOfExceedanceRequest] = DeriveJsonCodec.gen[ProbOfExceedanceRequest]
  given schema: Schema[ProbOfExceedanceRequest]   = Schema.derived[ProbOfExceedanceRequest]
```

`LECCurvesMultiRequest.create` refuses an empty list with
`FieldProblem.Required`, a list above the bound with `FieldProblem.TooMany`
naming `BoundedCollection.Valuations`, and a repeated selection with
`FieldProblem.DuplicateSelection`, all at
`ErrorLocation.requestField(FieldName.Valuations)`.

**The answer**, in
`modules/common/src/main/scala/com/risquanter/register/http/responses/LECCurvesResponse.scala`.
Family search: an entry type inside a list answer carries the `Response`
suffix, as `TreeSummaryResponse` does inside `TreeListResponse`.
A curve is a `LECNodeSeries`.

```scala
/** One valuation's answer: its selection, and the curve of each requested node
  * present at the revision read. */
final case class CurveValuationResponse(selection: MitigationSelection, curves: Map[NodeId, LECNodeSeries])

/** The valuations lec-multi answers, in request order. Every curve of every
  * valuation is sampled at the same loss ticks, so the set draws on one axis. */
final case class LECCurvesResponse(valuations: List[CurveValuationResponse])
```

Both derive their codec and schema.

**The service**, in
`modules/server/src/main/scala/com/risquanter/register/services/RiskTreeService.scala`
and `RiskTreeServiceLive.scala`. `probOfExceedance` takes one selection.

```scala
def getLECCurvesMulti(
  wsId: WorkspaceId,
  treeId: TreeId,
  valuations: List[CurveValuationRequest],
  seedEntityId: SeedEntityId.SeedEntityId,
  includeProvenance: Boolean,
  branch: BranchRef,
  at: Option[CommitHash],
  omitAbsent: Boolean = false
)(using Checked[Authority]): IO[Failure, List[CurveValuationResponse]]
```

Inside `RiskTreeServiceLive`:

```scala
/** Key of one curve in the shared tick-domain computation. A request holds no
  * two equal selections, so the selection identifies its valuation. */
private case class SeriesKey(selection: MitigationSelection, nodeId: NodeId)

/** Refuse every selected mitigation this tree version does not hold, across
  * all `selections`, together and in identifier order. */
private def requireKnownMitigations(tree: RiskTree, selections: List[MitigationSelection]): IO[Failure, Unit]

/** The results of `nodeIds` under `selection`. The inherent selection reads
  * the raw valuation, and any other runs the mitigated fold with the
  * resolved scopes. */
private def resultsUnder(
  tree: RiskTree,
  nodeIds: Set[NodeId],
  seedEntityId: SeedEntityId.SeedEntityId,
  includeProvenance: Boolean,
  selection: MitigationSelection,
  applied: Map[MitigationId, Set[NodeId]]
): IO[Failure, Map[NodeId, LossDistribution]]
```

The method loads the tree once and applies rules 11 and 12 and the empty
`nodeIds` refusal. It resolves the mitigation scopes once when at least one
valuation is not inherent. It computes each valuation's results for its present
nodes through `resultsUnder`, evaluates every curve in one
`LECGenerator.generateCurvePointsMulti` call, and answers in request order.

**The controller and the endpoint.** `WorkspaceAnalysisController.getLECCurvesMulti`
passes `body.valuations` and answers `LECCurvesResponse(valuations)`. The two
endpoint descriptions in `WorkspaceAnalysisEndpoints` say "under the selection
the body states" for the exceedance read and "for the valuations the body
states" for the curve read.

#### The app's side of the request

The browser builds a request and holds its answer in `LECChartState`, whose
functions are in Part B.

`SelectionEdit`'s private `build` calls `MitigationSelection.create(entries)`.
A node set is built by `ScopeRestriction.nodesOnly`, located at
`ErrorLocation.Field(ErrorSubject.Mitigation(id), FieldName.Nodes)`.

#### ADR alignment

Every record below was read in full.

- **ADR-040** (analysis read contract). Amended by this part; the amended text
  is in the next section.
- **ADR-038** (response shapes). Compliant. The selection declares its wire
  shape privately and decodes through its constructors (§1). The answer stays
  an object, and its map is keyed by `NodeId` (§3). The selection is a domain
  value with invariants and not an operation outcome, so §1 governs it and not
  §2; its private wire shape is a derived tagged enum.
- **ADR-037** (constants and closed sets). Compliant. Both tag keys are named
  constants read by the annotation. Every tag is its case name (§1), so no
  spelling is declared. `MaxValuations` is owned by the request type and states
  its origin (§3).
- **ADR-017** (tree API). Compliant. The bound is a named value in the
  companion of its owner and is refused through `ValidationUtil.requireAtMost`
  (§6). The two rows of its HTTP surface table are reworded.
- **ADR-001** (validation). Compliant. Each rule is checked at the first point
  that holds what it reads: the bounds and the shape in the decoder, the
  tree-dependent rules at the service's entry step (§2). Independent refusals
  accumulate.
- **ADR-039** (ingress). Compliant. The browser decodes the answer through the
  same constructors, so a decoded selection holds its bounds there too (§1).
- **ADR-010** (errors). Compliant. Every refusal is a `ValidationError` with a
  location and a problem of a closed set. Its §4 example of
  `getLECCurvesMulti` is brought to the new signature.
- **ADR-035** (error leakage). Compliant. The new problem carries a count and
  nothing of the caller's text.
- **ADR-036** (confidential identifiers). Compliant. The new shapes carry
  `NodeId` and `MitigationId`, which §4 states are client-facing, and no
  workspace identifier.
- **ADR-018** (nominal wrappers), **ADR-029** (injection). Compliant. No
  identifier type and no string-backed field is added; map keys are the
  refined `MitigationId`.
- **ADR-030** (authorization boundary). Compliant. The service method keeps
  `using Checked[Authority]`, and the controller's check is unchanged.
- **ADR-033** (exception boundaries). Compliant. No catch is added.
- **ADR-019** (frontend architecture). Compliant. Part A changes no component.
  Part B's alignment covers the state that builds the request.
- **ADR-011** (imports). Compliant. Every new import is top-level and grouped
  by origin.

#### What ADR-040 states

`docs/dev/decision-records/ADR-040-analysis-read-contract.md` carries this
part's contract.

- **Context.** A selection is a tagged value with bounds, and a curve request
  states several. An answer holding several valuations of one node must say,
  per curve, which mitigations shaped it.
- **§2, "Both Endpoints Are POST With a JSON Body Stating Selections".**
  A selection is one of `Inherent`, `Residual` and `Selected`, tagged by
  `kind`. `Selected` maps each mitigation to `FullScope` or `NodesOnly` with
  its nodes, tagged by `scope`. A selection is required. The curve body is a
  list of valuations, each a selection and its nodes, and no two valuations
  hold equal selections. The decoder runs `MitigationSelection.create` and
  `ScopeRestriction.nodesOnly`.
- **§4, "One Curve Per Valuation and Node, One Meaning of
  `withMitigations`".** The curve endpoint answers one entry per valuation, in
  request order, each repeating its selection and mapping each requested node
  to one curve. Every curve of the answer shares one set of loss ticks. The
  exceedance endpoint answers one figure. `withMitigations` has one meaning,
  rule 10 of this part.
- **§5.** Holds the valuation bound, `LECCurvesMultiRequest.MaxValuations`.
- **Code smells.** Adding a curve the request did not state is one.
- **Implementation table.** Names `CurveValuationRequest`,
  `CurveValuationResponse` and `ScopeRestriction.nodesOnly`.

#### Terminology impact

Two entries of `docs/user/TERMINOLOGY.md` are affected, both approved by the
user.

- Term: 4.4, "Inherent risk and residual risk". Paired with MTR-D-6 and rule 1
  of this part: a curve read and an exceedance read state their selection in
  every request, so neither returns anything by default. The entry reads "A
  curve read or an exceedance read returns it when the request states the
  inherent selection."
- Term: 3.9, "Resolved scope". Paired with rule 10 of this part, which decides
  `withMitigations` by a mitigation's scope at a node or below it. The entry
  names the two cases: a mitigation is **direct** at a node its resolved scope
  holds, and **transitive** at a node when its resolved scope holds a node
  below that node.

The types `CurveValuationRequest` and `CurveValuationResponse` use the
glossary's word "valuation". Parts 2, 4.2 and 4.5 of the glossary were checked
against them. A valuation on the wire is one fold under one selection, which is
the glossary's meaning, so no wording there is stale.

#### Documents that describe the request and the answer

Each describes the request and the answer of this part.

- `docs/dev/decision-records/ADR-040-analysis-read-contract.md`, as above.
- `docs/dev/decision-records/ADR-017-tree-api-design.md`, the two analysis rows
  of the HTTP surface table.
- `docs/dev/decision-records/ADR-010.md`, the `getLECCurvesMulti` line of §4.
- `.claude/skills/adr-constraints/SKILL.md`, the Layer 2 row of ADR-040.
- `docs/dev/ARCHITECTURE.md`, the paragraph on `lec-multi`.
- `docs/user/API-TUTORIAL.md`, the section on selections.
- `docs/user/MITIGATION-WALKTHROUGH.md`, the `figures` and `chance` helpers and
  steps 8 and 11.
- `examples/demo-mitigations-curl.sh` and `examples/demo-mitigations-httpie.sh`.
- `tests/perf/measure-simulation.sh`, the body of its curve request.
- `docs/dev/plans/PLAN-RISKTRANSFORM.md`, Decision 11, "one selection per
  request", carries a marker at its ruling that MTR-D-6 rules otherwise.

#### Verification plan

Tests changed or added:

- `modules/common/src/test/scala/com/risquanter/register/domain/data/MitigationSelectionSpec.scala`:
  `create` over an empty map, one entry, and one entry above the bound;
  `nodesOnly` over an empty set and a set above the bound; the exact JSON of
  each of the three alternatives and of both restrictions; a body with an
  absent `kind` is refused; the law `decode(encode(s)) == s` for the three
  alternatives.
- `modules/common/src/test/scala/com/risquanter/register/http/requests/AnalysisRequestsSpec.scala`:
  an empty valuation list, 17 valuations, two equal selections and a node list
  above the bound are each refused; a valuation with no `selection` is refused;
  the exceedance body requires `selection` and accepts `Residual`.
- `modules/server/src/test/scala/com/risquanter/register/services/RiskTreeServiceLiveSpec.scala`
  and `.../http/controllers/WorkspaceAnalysisControllerSpec.scala`: an answer
  holds exactly the requested curves; an unreached node has its curve and an
  empty `withMitigations`; `Residual` equals the selection of every mitigation
  at `FullScope`; curves of different valuations share their loss ticks; absent
  mitigations of two valuations are refused together; `omitAbsent` drops an
  absent node from each valuation; the answer keeps request order.
- `.../mitigation/MitigationApplicationSpec.scala` and
  `.../services/CascadeTestStubs.scala`: built through the new constructors,
  with every assertion kept.
- `modules/server-it/src/test/scala/com/risquanter/register/http/HttpApiIntegrationSpec.scala`,
  `.../http/SeedReproducibilityItSpec.scala` and
  `.../services/MitigationPersistenceItSpec.scala`: sent and read in the new
  shapes, with every assertion kept.
- `modules/app/src/test/scala/app/state/SelectionEditSpec.scala`: built through
  the new constructors, with every assertion kept.
- `modules/app/src/test/scala/app/state/LECChartStateSpec.scala` pins the
  browser's request and answer. Part B's verification plan lists its tests.

Commands, each green:

```bash
sbt 'commonJVM/test; server/test'
sbt app/test
sbt serverIt/test
```

The register-dev skill's leaked-state cleanup runs before `serverIt/test`.
Part A ends a phase, so BATS suites C and A run then, and are the user's to
run:

```bash
tests/bats/run-suites.sh C A
```

The check in the browser is Part B's.

Version: MINOR on landing, because the external API changes while the version
is below 1.0.0.

---

### Part B — the grid

A card holds one tree at one scenario and one point in history. Its body is one
table.

```
Regional Bank Risk Register
                               Inherent  Residual    A     B    [+]
v Mitigations
    MFA                                    [x]      [x]   [ ]
    Cyber insurance                        [x]      [ ]   [x]
v Tree structure
    Enterprise                   [ ]       [ ]      [ ]   [ ]
      Cyber                      [x]       [x]      [x]   [x]
        - Cyber insurance                  [x]      [ ]   [x]
        Ransomware               [ ]       [ ]      [ ]   [ ]
          - MFA                            [x]      [x]   [ ]
```

- **Columns.** Inherent applies nothing and has no mitigation boxes. Residual
  applies everything, and its boxes are checked and fixed. A user adds further
  columns and edits their boxes.
- **A node row's cell** draws that node's curve under the column's selection.
- **A mitigation line in the Mitigations section** switches the mitigation on
  across its whole scope in that column. A half-filled box shows it is on at
  some nodes only.
- **A mitigation row under a node** switches the mitigation on at that node in
  that column. It changes the selection and draws nothing.
- **The request.** Each column with at least one checked node cell is one
  valuation.
- **The chart.** Colour stays the node's. The marker shape is the column's and
  is shown in the column header. Clicking a column title hides or shows that
  column's curves.
- **No other way to chart.** The card has no display-mode control, and no
  click on a row draws or removes a curve.
- **Also part of a card.** Tree, scenario and history selection; compare cards
  and the mirror; the two sections, each shown or hidden by its title; the
  limit of 13, which counts nodes with at least one checked box; the query pane, which
  checks the Inherent boxes of the leaves it matches.
- **Built from** an HTML table, sticky header and name column, native
  checkboxes tinted by `accent-color`, the checkbox `indeterminate` state, and
  row and column hover. No JavaScript dependency is added.

#### The decisions of this part

- **MTR-D-9 — a card holds at most eight columns.** Inherent, Residual and six
  the user adds. A column is told apart on the chart by its marker shape. Vega,
  the chart library, draws eight filled symbol shapes: `circle`, `square`,
  `cross`, `diamond`, `triangle-up`, `triangle-down`, `triangle-right` and
  `triangle-left`. All eight names are in the installed
  `modules/app/node_modules/vega-scenegraph`. Inherent has `circle` and
  Residual has `triangle-up`. Eight is below
  `LECCurvesMultiRequest.MaxValuations`, which is 16.
- **MTR-D-10 — a compare card's identity is its place.** A place is a branch,
  an effective tree and a point in history. A grid holds several selections in
  one card, so a selection is no part of `SlotCoordinate`. Two cards at one
  place show the same tree version, and the later one stays out of the chart
  until its place differs.
- **MTR-D-11 — a mirrored card follows the baseline's columns and checked boxes, and
  owns its hidden marks.** While Mirror is on, the card's columns, their
  selections and its checked boxes are the baseline's, with the query's matches checked
  under Inherent, and its checked boxes kept to the nodes its own tree holds. Its
  hidden marks are the baseline's at the moment Mirror is turned on. From then
  on a click on a column title of either card hides or shows that column on
  that card alone. A hidden mark of a column the baseline no longer holds is
  dropped.

  Worked example. The baseline holds Inherent and `A`, with `A` hidden, and
  `Cyber` checked under both.

  | Step | Baseline | Mirrored card |
  |---|---|---|
  | Mirror is turned on | `A` hidden | columns Inherent, `A`; `Cyber` checked under both; `A` hidden |
  | click `A`'s title on the baseline | `A` shown | `A` hidden |
  | click `A`'s title on the mirrored card | `A` shown | `A` shown |
  | check `Ransomware` under Inherent on the baseline | unchanged marks | `Ransomware` checked under Inherent; marks unchanged |
  | remove `A` on the baseline, then add a column | new `A`, shown | new `A`, shown |

Two properties of the card follow from its being one table.

- **The two sections open and close without sliding.** The Mitigations rows
  and the Tree structure rows share their columns, so they are rows of one
  table, and a row group of a table cannot animate its height. A click on a
  section title shows or hides the section's rows at once.
- **A mirrored card shows no notice on a click.** Its boxes, its add button
  and its remove buttons are disabled, and a disabled control takes no click.
  Each box carries the mirror sentence as its tooltip, and the header shows the
  `mirroring baseline` hint. Its column titles stay enabled (MTR-D-11).

#### What a card's state is

A card's grid is one value, `CurveGrid`, held by the card's `LECChartState`. It
is the whole of what the card charts: its columns with their selections, its
checked boxes and its hidden marks.

Worked example, on the walkthrough's tree. The user adds column A, checks MFA
on its Mitigations line, and checks `Cyber` under Inherent and under A.

| Step | Grid after it | Request | Chart |
|---|---|---|---|
| add column A | columns Inherent, Residual, A; A applies nothing | none: no node is checked | empty |
| check MFA on A's Mitigations line | A applies MFA at `FullScope` | none | empty |
| check `Cyber` under Inherent | Inherent holds `Cyber` | one valuation: Inherent, `[Cyber]` | `Cyber`, circles |
| check `Cyber` under A | A holds `Cyber` | two valuations: Inherent and A's selection, each `[Cyber]` | `Cyber` twice, one colour, circles and squares |
| click A's title | A is hidden | unchanged | `Cyber`, circles |

Rules the pure functions below implement:

1. The query pane's matches count as checked boxes in the Inherent column. Such a cell
   is shown checked and cannot be unchecked while the query matches it. They do
   not count toward the limit of 13. The limit binds the boxes a user checks. A
   mirrored card and a copy take the baseline's query matches as checked boxes of
   their own, so such a card may hold more than 13 checked nodes, and it draws
   every one of them. A further check on it is refused until fewer than 13 are
   held.
2. A request holds one valuation per distinct selection among the columns that
   hold a checked box. Two columns whose selections are equal share one valuation,
   which names the union of their nodes, because the server refuses a selection
   stated twice (Part A, rule 5). A column that applies nothing shares the
   Inherent valuation.
3. A user column's selection is sent without the mitigations the loaded tree
   does not hold. While the tree is not loaded and a checked column names a
   mitigation, nothing is fetched, and the curves are read once the tree has
   loaded.
4. A hidden column is still requested. Hiding changes what is drawn and
   nothing else, as the card's eye does.
5. A tree switch and clearing a card's tree empty the grid. A branch switch, a
   refresh and a rewind keep the columns and their selections. The first two
   clear the checked boxes, and a rewind keeps them.
6. While no tree is loaded, the curves drawn are derived with the mitigations
   of the tree last loaded, so the chart does not change while a reload is in
   flight. A tree read that fails settles the card's curves as that failure.
   The chart area then shows the failure in the app's failure box, where it
   shows a failed curve read, and draws no curve.
7. A new user column takes the first unused letter, and applies nothing.
   Removing a column removes its selection, its checked boxes and its hidden mark.
8. Every grid edit applies to the grid as it is when its write runs. Two edits
   made in one transaction therefore both take effect, in the order they were
   made. A tree switch makes two, and the grid ends empty.

#### Exact signatures

**`UserColumn` and `GridColumn`**, in
`modules/app/src/main/scala/app/chart/LECSpecBuilder.scala`. Family search:
they are the one type for "which valuation a drawn curve is", and no other
type in the app denotes it. The marker shape is a contract with Vega, so it is
declared. The label of a user column is its case name.

```scala
/** A column a user adds to a card's grid. `markerShape` is the Vega symbol
  * name, a contract with Vega. `glyph` is that shape as text, for the column
  * header. */
enum UserColumn(val markerShape: String, val glyph: String):
  case A extends UserColumn("square", "■")
  case B extends UserColumn("cross", "✚")
  case C extends UserColumn("triangle-down", "▼")
  case D extends UserColumn("triangle-right", "▶")
  case E extends UserColumn("triangle-left", "◀")
  case F extends UserColumn("diamond", "◆")

/** A column of a card's grid, and so the selection a drawn curve is under. */
enum GridColumn:
  case Inherent
  case Residual
  case User(column: UserColumn)

object GridColumn:
  /** Every column a grid can hold, in display order. */
  val all: List[GridColumn]
  def label(column: GridColumn): String        // "Inherent", "Residual", "A" … "F"
  def markerShape(column: GridColumn): String  // "circle", "triangle-up", then the user column's
  def glyph(column: GridColumn): String        // "●", "▲", then the user column's
```

`ChartSeries` holds `column: GridColumn`.
`LECSpecBuilder.build` takes `curves: Vector[(LECNodeCurve, GridColumn, HexColor)]`.
`seriesIdOf(node: NodeId, column: GridColumn): String` gives the bare node id
for Inherent and the node id followed by `~` and the column's label otherwise.
`labelOf(curve: LECNodeCurve, column: GridColumn): String` gives the node's
name for Inherent and the name followed by the label in brackets otherwise, as
in `Cyber (A)` and `Cyber (Residual)`. The shape scale lists the columns of the
series drawn, in `GridColumn.all` order, under the legend title `Selection`.
`ColorAssigner.pairWithColors` and `CompareColorAssigner.OverlaySide.curves`
carry each curve's `GridColumn`.

**`CurveGrid`**, in `modules/app/src/main/scala/app/state/CurveGrid.scala`.
Family search: the app's pure state values with their edits beside them, as
`object SelectionEdit` in `modules/app/src/main/scala/app/state/SelectionEdit.scala`
holds the edits of a selection. No existing type holds columns and checked boxes.

```scala
/** One card's grid: the columns the user added with the selection each
  * states, the nodes checked in each column, and the columns hidden from the
  * chart. Built from `empty` by the edits below, so a checked box or a hidden mark
  * never names a user column the grid does not hold. */
final case class CurveGrid private (
  userColumns: Map[UserColumn, MitigationSelection.Enumerated],
  checked:     Map[GridColumn, Set[NodeId]],
  hidden:      Set[GridColumn]
):
  /** Inherent, Residual, then the user columns held, in letter order. */
  def columns: List[GridColumn]

  /** The selection a user column states. A column not held applies nothing. */
  def userSelection(column: UserColumn): MitigationSelection.Enumerated

  def isChecked(column: GridColumn, node: NodeId): Boolean
  def isHidden(column: GridColumn): Boolean

  /** Every node checked in at least one column. The limit counts these. */
  def checkedNodes: Set[NodeId]

  /** The grid with the first unused letter added, applying nothing. `None`
    * when all six are held. */
  def addColumn: Option[CurveGrid]

  def removeColumn(column: UserColumn): CurveGrid

  /** The grid with `edit` applied to a held column's selection. A column not
    * held is left as it is. */
  def editSelection(
    column: UserColumn,
    edit:   MitigationSelection.Enumerated => Validation[ValidationError, MitigationSelection.Enumerated]
  ): Validation[ValidationError, CurveGrid]

  /** The grid with `node`'s box checked in `column`. `None` when `node` has
    * no checked box yet and `cap` nodes already have one. A column not held
    * takes no checked box. */
  def check(column: GridColumn, node: NodeId, cap: Int): Option[CurveGrid]

  def uncheck(column: GridColumn, node: NodeId): CurveGrid
  def toggleHidden(column: GridColumn): CurveGrid

  /** The columns and their selections, with no node checked. */
  def withNoneChecked: CurveGrid

  /** The checked boxes kept to `nodes`. */
  def restrictedTo(nodes: Set[NodeId]): CurveGrid

  /** `nodes` added to the Inherent column's checked boxes, uncapped. */
  def withInherentChecked(nodes: Set[NodeId]): CurveGrid

  /** `source`'s columns, selections and checked boxes, with this grid's hidden marks
    * kept for the columns `source` holds (MTR-D-11). */
  def following(source: CurveGrid): CurveGrid

  /** What the card asks for: each column holding a checked box, with its selection
    * and its nodes. `query` counts as checked boxes in the Inherent column. */
  def requested(query: Set[NodeId]): Map[GridColumn, (MitigationSelection, Set[NodeId])]

object CurveGrid:
  /** Inherent and Residual, nothing checked, nothing hidden. */
  val empty: CurveGrid
```

**`LECChartState`**, in `modules/app/src/main/scala/app/state/LECChartState.scala`.
It owns the grid, builds the curve request from it, and holds the answer.

```scala
final class LECChartState(
  keySignal: StrictSignal[Option[WorkspaceKeySecret]],
  selectedTreeId: StrictSignal[Option[TreeId]],
  selectedTree: StrictSignal[LoadState[RiskTree]],
  userIdAccessor: () => Option[UserId.Authenticated],
  branchAccessor: () => BranchChoice,
  atAccessor: () => Option[CommitHash],
  userPalette: Signal[Vector[HexColor]],
  origin: Signal[Option[String]]
)

/** The card's grid. Changed only through the edits below. */
val grid: StrictSignal[CurveGrid]

/** Each requested selection's curves, by node, from the `lec-multi` answer. */
val curveCache: Var[LoadState[Map[MitigationSelection, Map[NodeId, LECNodeSeries]]]]

/** What the next curve request states, emitted only when it changes. */
val requested: Signal[Map[GridColumn, (MitigationSelection, Set[NodeId])]]

/** The curves the card draws, per node, each with its column. */
val drawnCurves: Signal[LoadState[Map[NodeId, List[(GridColumn, LECNodeCurve)]]]]

/** Check or uncheck one cell's box. A checked box the limit refuses leaves the grid as it
  * is and emits on `selectionCapReached`. */
def setChecked(column: GridColumn, node: NodeId, on: Boolean): Unit
def addColumn(): Unit
def removeColumn(column: UserColumn): Unit
def editSelection(
  column: UserColumn,
  edit:   MitigationSelection.Enumerated => Validation[ValidationError, MitigationSelection.Enumerated]
): Unit
def toggleHidden(column: GridColumn): Unit

/** Replace the grid whole, for turning the mirror on and a copy's seed. */
def setGrid(grid: CurveGrid): Unit

/** Take `source`'s columns, selections and checked boxes, keeping this grid's own
  * hidden marks. For a card that mirrors another. */
def follow(source: CurveGrid): Unit

/** Empty the grid, for a tree switch. */
def clearGrid(): Unit

/** Settle the curves as failed with `failure`, superseding an in-flight
  * fetch. For a tree read that failed. */
def failCurves(failure: ViewFailure): Unit

/** Apply `next` to the grid as it is when the write runs. Every edit above
  * goes through it. */
private def change(next: CurveGrid => CurveGrid): Unit

/** The mitigations of the tree last loaded. Kept while no tree is loaded. */
private val lastHeld: Signal[Set[MitigationId]]

/** What the grid and the query ask for now. */
private[state] def currentRequest: Map[GridColumn, (MitigationSelection, Set[NodeId])]
```

`drawnCurves` is derived from `curveCache`, `requested`, the grid's hidden
marks and `lastHeld`. `visibleCurves` is `grid.checkedNodes` with the query's
matches. `reset` clears the checked boxes and keeps the columns. `reloadCurrentCurves`
builds its request from `currentRequest` and the loaded tree's mitigations, and
clears the cache when nothing is requested. `satisfyingNodeIds`,
`droppedSelections`, `nodeColorMap`, `explicitColors`, `specSignal`,
`selectionCapReached`, the colour actions and `clearCurves` are the state's
other members.

```scala
object LECChartState:
  /** The most nodes a card may hold a checked box for, chosen by this project. */
  val MaxCheckedNodes: Int = 13

  /** Whether a column of `requested` states a selection that names a
    * mitigation, so that the request needs the tree's mitigations. */
  private[state] def namesMitigation(requested: Map[GridColumn, (MitigationSelection, Set[NodeId])]): Boolean

  /** `selection` without the mitigations not in `held`. `Inherent` and
    * `Residual` name none and pass unchanged. */
  def sentSelection(selection: MitigationSelection, held: Set[MitigationId]): Validation[ValidationError, MitigationSelection]

  /** The curve request for `requested`: one valuation per distinct sent
    * selection, naming the union of its columns' nodes in identifier order.
    * `None` when a requested selection names a mitigation and `held` is not
    * known. `Left` when a constructor refuses it. `requested` is not empty. */
  def requestFor(
    requested: Map[GridColumn, (MitigationSelection, Set[NodeId])],
    held:      Option[Set[MitigationId]]
  ): Option[Either[LocalProblem, LECCurvesMultiRequest]]

  /** The answer's valuations, keyed by the selection each repeats. */
  def curvesBySelection(response: LECCurvesResponse): Map[MitigationSelection, Map[NodeId, LECNodeSeries]]

  /** The curves to draw: for each column of `requested` not in `hidden`, the
    * curve of each of its nodes under its sent selection, where the answer
    * holds one. */
  def drawn(
    requested: Map[GridColumn, (MitigationSelection, Set[NodeId])],
    hidden:    Set[GridColumn],
    held:      Set[MitigationId],
    curves:    Map[MitigationSelection, Map[NodeId, LECNodeSeries]]
  ): Map[NodeId, List[(GridColumn, LECNodeCurve)]]

  def deriveDropped(
    selected: Set[NodeId],
    cache:    LoadState[Map[MitigationSelection, Map[NodeId, LECNodeSeries]]]
  ): Set[NodeId]
```

**`TreeViewState`**, in `modules/app/src/main/scala/app/state/TreeViewState.scala`.
Its constructor takes no selection and no display mode, and `Main.scala`
passes neither at its three call sites. `userPalette` is a `val`, which the
card reads to tint its boxes.

```scala
val userPalette: Signal[Vector[HexColor]]
```

`absentSelected` names the mitigations of every user column the loaded tree
does not hold. A loaded structure and a rewind reload the curves when
`LECChartState.namesMitigation(chartState.currentRequest)` holds.
`deselectTree` clears the tree, the chart state and the whole grid.

**`CompareState.scala`**, in `modules/app/src/main/scala/app/state/CompareState.scala`.
A coordinate is a place, and neither it nor a slot holds a selection or a
display mode.

```scala
final case class SlotCoordinate(branch: BranchChoice, treeOverride: Option[TreeId], at: Option[CommitHash]):
  def effectiveTree(activeTree: Option[TreeId]): Option[TreeId]
  def samePlaceAs(other: SlotCoordinate, activeTree: Option[TreeId]): Boolean
  def collidesWith(activeBranch: BranchChoice, activeTree: Option[TreeId], activeAt: Option[CommitHash]): Boolean

object SlotCoordinate:
  def activeTab(branch: BranchChoice, at: Option[CommitHash]): SlotCoordinate

/** A side's complete state as copy-for-compare duplicates it. */
final case class SideSnapshot(coordinate: SlotCoordinate, grid: CurveGrid)

// in CompareSlotState
/** The grid a copy carries until its tree loads. */
val pendingSeed: Var[Option[CurveGrid]]
```

`copyToNextFree` claims the lowest free slot with the source's coordinate and
its grid as the pending seed. `removeRow` resets the slot's target, hidden
flag, mirror, palette and pending seed.

**`AnalyzeView`**, in `modules/app/src/main/scala/app/views/AnalyzeView.scala`.
A tree switch calls `clearGrid` on the baseline and on each slot following the
active tree. Each chart reads its side's `drawnCurves`, and
`SlotOverlayInput.curves` has that type. Each card's curve fetch is one
subscription on `requested`, debounced by `FetchDebounceMillis`, calling
`reloadCurrentCurves`. A branch pick on a compare card keeps its columns.

```scala
/** How long a card waits after its last change before it fetches, in
  * milliseconds. Chosen by this project. */
private val FetchDebounceMillis: Int = 100

private[views] def engagedSlots(
  targets:      Vector[CompareTarget],
  activeBranch: BranchChoice,
  activeTreeId: Option[TreeId],
  activeAt:     Option[CommitHash]
): Vector[(Int, BranchChoice)]

/** The grid a copied slot takes: the source's, with its checked boxes kept to the
  * nodes the slot's tree holds. */
private[views] def copySeed(pending: CurveGrid, compareTreeNodeIds: Set[NodeId]): CurveGrid
```

`computeSeed`'s nodes are checked in the Inherent column, through `setChecked`. The
copy button's snapshot is the source's grid with the query's matches added to
its Inherent column.

The mirror is two subscriptions per slot (MTR-D-11). Both use the mirror
source: the baseline's grid with the query's matches added to its Inherent
column, kept by `copySeed` to the nodes of the slot's tree, or the baseline's
grid without checked boxes while the slot's tree is not loaded.

- When Mirror is turned on, the slot's grid is set to the mirror source,
  hidden marks included.
- While Mirror is on, a change of the baseline's grid, of the query's matches
  or of the slot's tree calls the slot's `follow(mirrorSource)`.

Turning Mirror off leaves the slot's grid as it is.

**`TreeDetailView`**, in `modules/app/src/main/scala/app/views/TreeDetailView.scala`.
The card's body is one table. A click on a node row selects the node, and a
row with a checked box has its border in the node's curve colour. While
`selectionLocked` holds, every box, the add button and the remove buttons are
disabled, and the column titles stay enabled (MTR-D-11).

```scala
def apply(
  state: TreeViewState,
  queryMatchedNodes: Signal[Set[NodeId]] = Signal.fromValue(Set.empty),
  hoverBridge: ChartHoverBridge = new ChartHoverBridge(),
  changedNodeIds: Signal[Set[NodeId]] = Signal.fromValue(Set.empty),
  selectionLocked: Signal[Boolean] = Val(false),
  pinnedAt: Signal[Option[TreeHistoryEntry]] = Val(None),
  structure: Signal[LoadState[TreeStructureResponse]],
  staleAction: MitigationPanel.StaleBadgeAction
): HtmlElement

/** The loaded card: one table whose columns are the grid's. */
private def renderGrid(response: TreeStructureResponse, view: NodeView, mitigationsOpen: Var[Boolean], structureOpen: Var[Boolean]): HtmlElement

/** The header row: the tree's name, one title per column, and the add button. */
private def headerRow(treeName: String, view: NodeView): HtmlElement

/** One column's title: its marker and label, a click on which hides or shows
  * its curves, and a remove button on a user column. */
private def columnHeader(column: GridColumn, view: NodeView): HtmlElement

/** A section's title row. A click shows or hides the section's rows. */
private def sectionRow(heading: String, open: Var[Boolean], view: NodeView): HtmlElement

/** One mitigation's line in the Mitigations section. */
private def mitigationLineRow(mitigation: Mitigation, view: NodeView, shown: Signal[Boolean]): HtmlElement

/** A node's row, the rows of the mitigations scoped at it, and its children's. */
private def nodeRows(
  node: RiskNode, childrenOf: Map[Option[NodeId], Seq[RiskNode]], view: NodeView,
  depth: Int, ancestors: List[NodeId], sectionOpen: Signal[Boolean]
): List[HtmlElement]

/** One mitigation scoped at `node`, as a row under it. */
private def mitigationRow(node: NodeId, mitigation: Mitigation, view: NodeView, depth: Int, shown: Signal[Boolean]): HtmlElement

/** A node row's cell: the box that draws `node`'s curve under `column`. */
private def checkCell(column: GridColumn, node: NodeId, view: NodeView): HtmlElement

/** A Mitigations line's cell: empty under Inherent, checked and fixed under
  * Residual, and a three-state box under a user column. */
private def wholeScopeCell(column: GridColumn, id: MitigationId, view: NodeView): HtmlElement

/** A mitigation row's cell: empty under Inherent, checked and fixed under
  * Residual, and a box applying the mitigation at `node` under a user column. */
private def atNodeCell(column: GridColumn, id: MitigationId, node: NodeId, scope: Set[NodeId], view: NodeView): HtmlElement
```

A row is shown while its section is open and every ancestor of its node is
expanded. The view holds the hovered column in a local `Var`, for the column
hover, and sets `--grid-accent` on the table from `state.userPalette`. A user
column's boxes edit through `SelectionEdit.toggleWhole` and
`SelectionEdit.toggleAt`.

**`MitigationPanel`**, in `modules/app/src/main/scala/app/components/MitigationPanel.scala`.
It holds `StaleBadgeAction`, `staleBadge` and the name cell. A line's box is
`TreeDetailView.wholeScopeCell`.

```scala
/** A mitigation's name, stage, binding warning and stale badge, with its
  * predicate as tooltip: the name cell of its line in a card's grid. */
def nameCell(response: TreeStructureResponse, mitigation: Mitigation, staleAction: StaleBadgeAction): HtmlElement
```

**`SelectionEdit`** holds `toggleAt`, `toggleWhole`, `toggleOf`, `appliesAt`
and `present`.

**Sentences.** In `modules/app/src/main/scala/app/views/BlockedMessages.scala`,
`selectionCapReached(cap)` gives
`s"At most $cap nodes can have a checked box. Uncheck a box before checking another."`,
and `def columnsFull(columns: Int): String` gives
`s"A card holds at most $columns columns."`. In
`modules/app/src/main/scala/app/views/NoticeMessages.scala`, `SelectionMirrored`
is `"Checked boxes mirror the baseline — turn Mirror off to edit them."`, and
`val MatchedByQuery: String = "Matched by the query."` is the tooltip of a
cell rule 1 fixes.

**Stylesheet.** `modules/app/styles/app.css` holds the rules for `.tree-grid`:
a table whose header row and name column are sticky, whose boxes take the
card's palette colour through `accent-color` from `--grid-accent`, and whose
hovered row and hovered column are tinted.

#### ADR alignment

- **ADR-019** (frontend component architecture), read in full. Compliant. The grid is state with no phases, so it is a value changed by pure
  edits and not a state machine (§6). `LECChartState` owns it and exposes it as
  a signal, and the view changes it only through that owner's methods (§2).
  What is drawn and what is requested are derived signals, and no second copy
  of either is stored (§4). `MitigationPanel.nameCell` and the cell builders
  create no `Var` (§5).
- **ADR-001** (validation). Compliant. A column's selection is built only by
  `SelectionEdit`, through `MitigationSelection.create`, and a request only by
  the constructors of Part A.
- **ADR-037** (constants and closed sets). Compliant. The columns are two
  enums, declared beside the chart type that uses them. A marker shape is
  declared because it is Vega's name. A user column's label is its case name.
  `MaxCheckedNodes` keeps its stated origin, and the column bound is the size of
  the enum and is written nowhere else.
- **ADR-040** (analysis read contract). Compliant. One valuation per distinct
  selection satisfies §2, and the card reads each curve from the valuation
  that repeats its selection (§4).
- **ADR-038** (response shapes). Compliant. The card holds the decoded answer
  re-keyed by selection and relies only on what ADR-040 §4 states.
- **ADR-011** (imports). Compliant. Every new import is top-level.
- **ADR-033** (exception boundaries). Compliant. No catch is added.

#### Open decisions

None.

#### Terminology impact

None. `docs/user/TERMINOLOGY.md` 4.5 defines a selection as "the set of
mitigations a valuation applies". A column states one selection, and the
glossary describes no interface.

#### Documents that describe the card

Each describes the grid.

- `docs/user/MITIGATION-WALKTHROUGH.md`, step 11.
- `README.md`, the paragraphs on the tree card in the Analyze view.
- `examples/stage-history-slider-curl.sh`,
  `examples/stage-history-slider-httpie.sh` and
  `examples/stage-compare-slots.sh`, in their printed browser steps.
- `docs/test/TEST-PLAN-QUERY-RESULT-VISUALIZATION.md`, whose steps chart a node
  by checking a box. Its tests T-F1.11 and T-F1.12 test the fixed Inherent box
  of a query-matched node and a checked box under a second column.
- `docs/dev/plans/PLAN-RISKTRANSFORM-INVENTORY.md`, the OD-3 entry, is the
  user's to bring to the grid.

#### Verification plan

Tests in `modules/app/src/test/scala/app/`:

- `state/CurveGridSpec.scala`: `empty` holds Inherent and Residual;
  `addColumn` takes the first unused letter and gives `None` at six;
  `removeColumn` drops the column's selection, checked boxes and hidden mark; `check`
  is refused for a fourteenth node and accepted for a second column of a
  checked node; a checked box in a column not held changes nothing; `withNoneChecked`
  keeps the columns; `restrictedTo` keeps only the given nodes; `requested`
  adds the query's matches to Inherent and leaves out a column with no checked box;
  `following` takes the source's columns, selections and checked boxes, keeps this
  grid's hidden marks, and drops the mark of a column the source does not
  hold.
- `state/LECChartStateSpec.scala`: a checked box past the limit is refused and
  emits the notice; `requestFor` states one valuation per distinct sent
  selection, joins two columns with equal selections, joins a column applying
  nothing with Inherent, drops a mitigation not held, waits while the held set
  is unknown and a column names a mitigation, and reports a refused request as
  a failed form; `drawn` gives each node its curve per shown column and leaves
  out a hidden column; `curvesBySelection` keys the answer by selection.
- `state/CompareStateSpec.scala`: a coordinate is a place; `collidesWith`
  reads branch, tree and pin; a copy carries the source's grid as its pending
  seed.
- `state/SelectionEditSpec.scala`: `toggleWhole`, `toggleAt`, `toggleOf`,
  `appliesAt` and `present`.
- `views/AnalyzeViewSeedSpec.scala`: `computeSeed`, `engagedSlots` over
  places, `copySeed` over a grid, and the two exclusion functions.
- `chart/CompareColorAssignerSpec.scala`: built with `GridColumn`.
- `state/TreeHistoryStateSpec.scala`: `deriveDropped` over the cache keyed by
  selection.

Commands, each green:

```bash
sbt 'commonJVM/test; server/test'
sbt app/test
sbt serverIt/test
```

The register-dev skill's leaked-state cleanup runs before `serverIt/test`.
Part B ends the plan, so BATS suites C and A run then, and are the user's to
run:

```bash
tests/bats/run-suites.sh C A
```

A check in the browser, which the user carries out on the walkthrough's data:
every row of the two worked examples of this part gives the stated result; a
ninth column cannot be added; a fourteenth node cannot be checked; the header
row and the name column stay in view while the table scrolls; a mirrored card's
boxes are disabled and its column titles are not; a copied card shows the
source's columns and checked boxes; a mitigation row starts to the right of its node
and shows the hover background.

Version: PATCH on landing, because shipped frontend code changes and no
external API does.
