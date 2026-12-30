# Plan: the tree card is a grid of mitigations and nodes against selections

**Status:** The tree rows and Parts A to H are implemented, and
`commonJVM/test`, `server/test`, `app/test` and `serverIt/test` are green for
them. The user reported every test tier green on 2026-12-19. The browser checks
are the user's. The plan closes when every check in the section "Browser
checks" passes, the two demo specs run the scripts' queries, as the section
"The demo specs follow the scripts" states, no code reads a loss as millions,
as the section "A loss has no unit" states, and MTR-D-42 to MTR-D-46 in the
section "What the browser checks found" are implemented. The three fixes that
section lists first are landed. MTR-D-42 to MTR-D-46 are implemented, with
every test tier but BATS green on 2026-12-25, and their browser checks are
outstanding. MTR-D-52 to MTR-D-57 are implemented, with every test tier but
BATS green on 2026-12-26, and their browser checks are outstanding. The
changes to MTR-D-45 and MTR-D-57 that the user ruled on 2026-12-27, and
MTR-D-58, are implemented, with every test tier but BATS green on
2026-12-27, and their browser checks are outstanding. The change to MTR-D-57
that the user ruled on 2026-12-29, and MTR-D-59, are implemented, with every
test tier but BATS green on 2026-12-29, and their browser checks are
outstanding. MTR-D-60 and MTR-D-61, in the section "The query answer has no
`sampleSize`, and no text says "BCG"", are implemented, with every test tier
but BATS green on 2026-12-30, and their browser check is outstanding.
**Plan code:** MTR. **Inventory:** `docs/dev/plans/PLAN-MITIGATION-TREE-ROWS-INVENTORY.md`,
which `.claude/bin/approve-inventory` writes from the agent's block in
`.claude/protocol/pending`.

The plan has ten parts. The first sections cover the rows of a tree card and
the order of its selects, in the `app` module (Scala.js frontend) alone. Part
A changes the body and the answer of both analysis endpoints, in the `common`,
`server` and `app` modules. Part B makes the card's body a grid, in the `app`
module. Part B2 lets every chosen comparison card take part in the
comparison, in the `app` module. Part C lets a query run set a card's checked
boxes, in all three modules. Part D makes a card's requests sample their
inputs, in the `app` module. Part E removes duplicates a review found. Part F
gives each curve its own colour, makes a node row's cell a line sample, and
draws the chart's text for the hovered curve, in the `app` module. Part G
gives every curve its card's colour, highlights a query's matches on demand
and makes the settings switches, in the `app` module. Part H gives a card a
colour family per column, makes every cell control the line sample, puts the
choice of scenario before the choice of tree, and starts the chart's switches
off, in the `app` module. The parts after B were implemented in the order B2,
C, D, E, F, G, H, each with all test tiers green and its own commit before the
next started.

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

MTR-D-39 in Part H replaces this section: the scenario control comes before
the tree select.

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

None for the tree rows, Part A and Part B. Parts B2, C and D state their own.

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

### What the parts deliver

A caller can ask for one node's inherent curve beside another node's mitigated
curve, and for one node under several selections, in one request whose curves
share one loss axis. In the browser, one card compares several selections at
one node. Parts A and B deliver that. Part B2 lets every chosen comparison
card take part in the comparison. Part C lets a query run set a card's
checked boxes. Part D makes each card's requests sample their inputs.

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
selection, and a checked box is one node of one valuation. Part C writes a
query run's matches into that grid. Part D changes how the requests of Parts
B and C take their inputs, and is implemented after Part C.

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

/** The results of `nodeIds` under `selection`, with the resolved scopes. The
  * inherent selection applies no mitigation through the same valuation. */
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

**The exceedance threshold and the stated selection.** Presented as an echo and
approved on 2026-11-24, after this part landed. A threshold is a
`NonNegativeLong`, so zero is the only special value. Every resolver call
states its selection and its scopes, so the resolver's two methods carry no
default for either. The exceedance request applies the selection it is given,
as the curve request does. Part E item 5 later removes `resultsUnder`, and its
caller calls `resolver.ensureCachedAll`.

```scala
// LossDistribution.scala
trait LECCurve {
  def probOfExceedance(threshold: NonNegativeLong): Probability
}

// CachedResultResolver.scala
def ensureCached(
  tree: RiskTree,
  nodeId: NodeId,
  seedEntityId: SeedEntityId.SeedEntityId,
  includeProvenance: Boolean = false,
  selection: MitigationSelection,
  resolvedScopes: Map[MitigationId, Set[NodeId]]
): IO[Failure, LossDistribution]

def ensureCachedAll(
  tree: RiskTree,
  nodeIds: Set[NodeId],
  seedEntityId: SeedEntityId.SeedEntityId,
  includeProvenance: Boolean = false,
  selection: MitigationSelection,
  resolvedScopes: Map[MitigationId, Set[NodeId]]
): IO[Failure, Map[NodeId, LossDistribution]]

// RiskTreeService.scala
def probOfExceedance(
  wsId: WorkspaceId,
  treeId: TreeId,
  nodeId: NodeId,
  threshold: NonNegativeLong,
  seedEntityId: SeedEntityId.SeedEntityId,
  includeProvenance: Boolean,
  branch: BranchRef,
  at: Option[CommitHash],
  selection: MitigationSelection = MitigationSelection.Inherent
)(using Checked[Authority]): IO[Failure, ExceedanceSeries]
```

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

- Term: 3.1, "Inherent risk and residual risk". Paired with MTR-D-6 and rule 1
  of this part: a curve read and an exceedance read state their selection in
  every request, so neither returns anything by default. The entry reads "A
  curve read or an exceedance read returns it when the request states the
  inherent selection."
- Term: 2.9, "Resolved scope". Paired with rule 10 of this part, which decides
  `withMitigations` by a mitigation's scope at a node or below it. The entry
  names the two cases: a mitigation is **direct** at a node its resolved scope
  holds, and **transitive** at a node when its resolved scope holds a node
  below that node.

The types `CurveValuationRequest` and `CurveValuationResponse` use the
glossary's word "valuation". `docs/dev/CONCEPTS.md` Part 2 and 3.2, and glossary 3.2, were checked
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
- `docs/user/API-GUIDE.md`, the section on selections.
- `docs/user/GUIDED-TOUR.md`, the `figures` and `chance` helpers and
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
  columns and edits their boxes. MTR-D-36 in Part H replaces the Residual
  boxes with empty cells, and every box with the line-sample control.
- **A node row's cell** draws that node's curve under the column's selection.
- **A mitigation line in the Mitigations section** switches the mitigation on
  across its whole scope in that column. A half-filled box shows it is on at
  some nodes only.
- **A mitigation row under a node** switches the mitigation on at that node in
  that column. It changes the selection and draws nothing.
- **The request.** Each column with at least one checked node cell is one
  valuation.
- **The chart.** Each curve has its own colour (MTR-D-26, in Part F). The
  marker shape is the column's and is shown in the column header. Clicking a column title hides or shows that
  column's curves.
- **No other way to chart.** The card has no display-mode control, and no
  click on a row draws or removes a curve.
- **Also part of a card.** Tree, scenario and history selection; compare cards
  and the mirror; the two sections, each shown or hidden by its title; the
  limit of 13, which counts nodes with at least one checked box; the query pane, which
  checks the Inherent boxes of the leaves it matches.
- **Built from** an HTML table, sticky header and name column, a line sample
  button in a node row's cell (MTR-D-27, in Part F), native checkboxes tinted
  by `accent-color` in the mitigation rows, the checkbox `indeterminate` state, and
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

1. A query run checks its matches as ordinary boxes in the Inherent column,
   largest figure first, until 13 nodes hold a box (MTR-D-12 and MTR-D-13, in
   Part C). The limit binds the run's boxes and the user's alike. A mirrored
   card holds the baseline's hand-checked boxes beside its own run's boxes,
   so it may hold more than 13 checked nodes, and it draws every one of them.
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
   refresh and a rewind keep the columns and their selections. A branch switch
   clears the checked boxes. A rewind keeps them, and runs the card's last
   query again at the commit shown (MTR-D-15, in Part C). A refresh keeps those
   on nodes the reloaded tree holds (MTR-D-23, in Part C).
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
`LECSpecBuilder.series` takes `curves: Vector[(LECNodeCurve, GridColumn, HexColor)]`.
`seriesIdOf(node: NodeId, column: GridColumn): String` gives the bare node id
for Inherent and the node id followed by `~` and the column's label otherwise.
`labelOf(curve: LECNodeCurve, column: GridColumn): String` gives the node's
name followed by the column's label in brackets, as in `Cyber (Inherent)`,
`Cyber (A)` and `Cyber (Residual)`. The shape scale lists the columns of the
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

  /** `source`'s columns, selections and checked boxes, with this grid's hidden marks
    * kept for the columns `source` holds (MTR-D-11). */
  def following(source: CurveGrid): CurveGrid

  /** What the card asks for: each column holding a checked box, with its selection
    * and its nodes. Part C removed its `query` parameter, and `withInherentChecked`
    * with it. */
  def requested: Map[GridColumn, (MitigationSelection, Set[NodeId])]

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

object SlotCoordinate:
  def activeTab(branch: BranchChoice, at: Option[CommitHash]): SlotCoordinate

/** A side's complete state as copy-for-compare duplicates it. */
final case class SideSnapshot(coordinate: SlotCoordinate, grid: CurveGrid)

// in CompareSlotState
/** What the slot's card is owed when its tree next arrives. */
val pendingSeed: Var[CardSeed]
```

`CardSeed` is Part C's. `copyToNextFree` claims the lowest free slot with the
source's coordinate, and leaves its card owed the source's grid. `removeRow`
resets the slot's target, hidden flag, mirror and palette, and leaves its card
owed nothing.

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

private[views] def engagedSlots(targets: Vector[CompareTarget]): Vector[(Int, BranchChoice)]

/** The grid a copied slot takes: the source's, with its checked boxes kept to the
  * nodes the slot's tree holds. */
private[views] def copySeed(pending: CurveGrid, compareTreeNodeIds: Set[NodeId]): CurveGrid
```

`computeSeed`'s nodes are checked in the Inherent column, through `setChecked`. The
copy button's snapshot is the source's grid as it is.

The mirror is two subscriptions per slot (MTR-D-11). Both use the mirror
source, which Part C states: the baseline's hand-checked boxes, kept by
`copySeed` to the nodes of the slot's tree, plus the slot's own run boxes, or
the baseline's grid without checked boxes while the slot's tree is not loaded.

- When Mirror is turned on, the slot's grid is set to the mirror source,
  hidden marks included.
- While Mirror is on, a change of the baseline's grid or of the slot's tree
  calls the slot's `follow(mirrorSource)`.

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

None. `docs/user/TERMINOLOGY.md` 3.2 defines a selection as "the set of
mitigations a valuation applies". A column states one selection, and the
glossary describes no interface.

#### Documents that describe the card

Each describes the grid.

- `docs/user/GUIDED-TOUR.md`, step 11.
- `docs/user/UI-GUIDE.md`, the paragraphs on the tree card in the Analyze view.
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
  leaves out a column with no checked box;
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
- `state/CompareStateSpec.scala`: a coordinate is a place; a copy carries the
  source's grid as its pending seed.
- `state/SelectionEditSpec.scala`: `toggleWhole`, `toggleAt`, `toggleOf`,
  `appliesAt` and `present`.
- `views/AnalyzeViewSeedSpec.scala`: `computeSeed`, `engagedSlots` over
  chosen targets, and `copySeed` over a grid.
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

---

### Part B2 — every chosen comparison card takes part in the comparison

Implemented before Part C, as one change with its own commit. Part C rewrites
card seeding, and with this part done first that code has no case for a card
on the baseline's own place.

#### What this part delivers

A comparison card is drawn and filled like any other, whatever it shows. Part
B kept a card out of the chart while it showed the same branch, tree and
version as the baseline or as an earlier card, and its pickers refused a
choice that would produce such a card. Both rules go.

#### Ruling

- **MTR-D-24 — a comparison card with a chosen target always takes part.** A
  card on the same branch, tree and version as the baseline, or as another
  card, has its curves drawn, is offered in every picker and is filled when
  its tree arrives. In the Overlay layout its curves lie on the other card's
  curves, each in its own card's colour, and the legend lists both. Ruled
  2026-11-25. It replaces the rule Part B's `engagedSlots` stated: "A
  duplicate is inert (earlier slot wins), exactly like a tab collision".

#### Rules derived from the ruling

Each is reversible.

1. **A card's branch select and tree select offer every option.** None is
   disabled for producing a card that another card already shows.
2. **Switching the baseline's branch onto a card's place leaves the card's
   target as it is.** The observer that cleared it existed because the
   disabled option could no longer display the card's choice.
3. **The changed-nodes comparison is unchanged.** Two sides on the same
   branch and version have no difference to show, so no request is sent for
   them, as today.
4. **A copy draws from the moment its tree arrives.**

#### Exact signatures

All in `modules/app/src/main/scala/app/views/AnalyzeView.scala` unless a file
is named. No type and no method is added, so there is no family search. Two
functions keep their names and lose the parameters the removed rule read.

```scala
/** The comparison cards holding a chosen target, as (slot index, branch) in
  * slot order. */
private[views] def engagedSlots(targets: Vector[CompareTarget]): Vector[(Int, BranchChoice)]

// inside `apply`
def engagedPoolSlots(rowTs: Vector[(Int, CompareTarget)]): Vector[(Int, BranchChoice)]

private def renderComparandHead(
  scenarioState: ScenarioState,
  slot: CompareSlot,
  poolIdx: Int,
  compareState: CompareState,
  activeTreeId: Signal[Option[TreeId]]
): HtmlElement

private def renderBranchPicker(scenarioState: ScenarioState, slot: CompareSlot): HtmlElement
```

Removed, each with the reason nothing reads it any more:

- `excludedBranchValues` and `excludedTreeOverrideValues`, and the two signals
  built from them, `disabledBranchValues` and `excludedTreeOverrides`. The
  branch select calls `FormInputs.splitOptions(optionEntries)`. The tree
  select's options lose their `disabled` attribute.
- The `disabledValues` parameter of `FormInputs.splitOptions`, in
  `modules/app/src/main/scala/app/components/FormInputs.scala`, which no
  caller sets once the branch select stops passing it. The signature is
  `def splitOptions(options: Signal[List[(String, String)]]): Modifier[HtmlElement]`.
  Approved 2026-11-25.
- The observer of `scenarioState.activeBranch.signal.changes` that sets a
  colliding slot's target to `NotChosen` (rule 2). The observer beside it,
  which clears a slot whose scenario was deleted, stays.
- `activeTabSignal`, which three chart signals read to pass the baseline's
  place to `engagedPoolSlots`. The Overlay signal also takes the active branch
  from it, for the baseline's legend line, and reads
  `scenarioState.activeBranch.signal` in its place.
- The condition `!coord.collidesWith(...)` in `seedCompareCard`, and the three
  `SeedInput` fields only it read: `activeBranch`, `activeTreeId` and
  `baselineAt`. `seedInput` then takes `(treeViewState: TreeViewState, slot:
  CompareSlot)`. Approved 2026-11-25.
- `SlotCoordinate.samePlaceAs` and `SlotCoordinate.collidesWith`, in
  `modules/app/src/main/scala/app/state/CompareState.scala`.
  `SlotCoordinate.activeTab` stays, because the baseline's copy button builds
  its snapshot with it.

The chart needs no change. A series is named by its curve and its card:
`CompareColorAssigner.scala` builds
`s"${LECSpecBuilder.seriesIdOf(nid, column)}@${s.slotLabel}"`, and each card
has its own `slotLabel`, so two cards on one place give two series.

#### ADR alignment

- **ADR-019**: compliant. The removed observer was one of its
  "Self-Correcting Reactive Var" cases, and no observer replaces it.
- No endpoint, DTO or serialized shape changes, and no other record bears on
  the change.

#### Open decisions

None.

#### Terminology impact

None. `docs/user/TERMINOLOGY.md` has no entry for a comparison card or its
place.

#### Documents that describe this

- This plan's Part B: the `SlotCoordinate` signatures, the `engagedSlots`
  signature and the two test lines that named `collidesWith` and the exclusion
  functions state what this part left.
- `docs/dev/plans/PLAN-RISKTRANSFORM.md` names `samePlaceAs`, `collidesWith`,
  `engagedSlots` and the two exclusion functions, and states under "What
  stays inert" the rule this part removes. That plan is the user's to bring
  forward.

#### Verification plan

Tests removed with the functions they pin, and nothing else:

- `modules/app/src/test/scala/app/views/AnalyzeViewSeedSpec.scala`: the two
  `excludedBranchValues` tests and the five `excludedTreeOverrideValues`
  tests.
- `modules/app/src/test/scala/app/state/CompareStateSpec.scala`: the
  `samePlaceAs` test and the `collidesWith` test.

Tests changed, in `AnalyzeViewSeedSpec.scala`. The four `engagedSlots` tests
become two: every chosen target is returned in slot order, two targets on one
place included, and a slot with no chosen target is left out.

Commands, each green:

```bash
sbt app/test
sbt 'commonJVM/test; server/test'
sbt serverIt/test
```

A check in the browser: add a comparison card on the baseline's own branch and
tree. It is filled with the baseline's boxes, and Overlay lists both cards in
the legend. Both selects on a second card offer the first card's branch and
tree. Switching the baseline's branch to a card's branch leaves that card's
selects as they were.

Version: PATCH on landing, because shipped code changes and no endpoint does.

---

### Part C — a query run sets a card's checked boxes

#### What this part delivers

A query's matches become ordinary checked boxes under Inherent, which the user
can uncheck. A mark on the Inherent cell shows where the last run matched. The
query answer orders its matches by size, and a run checks at most 13 of them.
Every card's query runs at the version of the tree the card shows. A card can
hold its boxes against further runs, and a mirrored comparison card runs the
baseline's query against its own tree. A comparison card is filled once, and
a refresh keeps every card's boxes on the nodes the reloaded tree holds. The
baseline's branch and tree pickers are blocked while it shows an earlier
commit.

The design of this part was approved on 2026-11-25, with MTR-D-12 to
MTR-D-23. Part D follows it.

#### Rulings

The user ruled these on 2026-11-24 and 2026-11-25.

- **MTR-D-12 — a run writes its matches into the grid.** A run checks its
  matches as boxes under Inherent. A new run unchecks the boxes the previous
  run checked and leaves the boxes the user checked alone. A box the run
  checked is an ordinary box: the user may uncheck it. A mark on a node's
  Inherent cell shows that the last run matched the node. The mark moves with
  each run and stays otherwise.
- **MTR-D-13 — the answer lists every match, largest first.** Each match
  carries the figure of MTR-D-14. Equal figures are ordered by node identifier.
  A run checks matches in that order until 13 nodes hold a box. A match past
  the limit carries the mark with its box unchecked, and the limit notice is
  shown.
- **MTR-D-14 — the figure is the mean loss with each trial's loss capped at
  the node's own P99.5**, under the inherent valuation, rounded down to a whole
  loss unit. With every trial capped at a loss `c`, the mean is the area under
  the node's exceedance curve from 0 to `c`. P99.5 is where the chart trims a
  curve's tail (`docs/dev/LEC-TAIL-TRIMMING.md`, the 0.5% exceedance
  threshold), so the figure is the area of the part of the curve the user
  sees. The inherent valuation is used because a run checks its boxes under
  Inherent.
- **MTR-D-15 — the query request names a version.** It takes the optional
  `at` commit the curve request takes. Every card's query runs at the version
  the card shows. Moving a card's history slider runs the last query again,
  which replaces the boxes the previous run checked.
- **MTR-D-16 — a card's "Pin curves" box.** While it is checked, a run changes
  no box on that card, and the card's marks still move. Clearing a card's
  checked boxes clears this box too: a branch switch and a tree switch. A
  rewind and a refresh keep the boxes, so they keep this box.
- **MTR-D-17 — Mirror carries the query.** While a comparison card's Mirror is
  on, the card's boxes follow the baseline's hand-checked boxes, and the card
  runs the baseline's last query against its own place, by the rules of this
  part. A mirrored card can therefore hold run boxes the baseline does not
  hold. There is no separate switch for the query. The Run button runs the
  query against the baseline. Ruled 2026-11-25, replacing a "Mirror query"
  switch beside Mirror.
- **MTR-D-18 — the Load Trees band sits above the query panel**, and Run is
  blocked until a tree is selected, through `FormInputs.blockable`, as every
  blocked button in the Design view is.
- **MTR-D-19 — a reload's refusal of the query text is a failure of the
  result.** A refresh, a branch switch and a rewind send the last run's query
  again. If the server refuses its text, the result card shows the failure. The
  sentence under the input box is kept for a run of the text the box holds.
- **MTR-D-20 — Pin curves is blocked while Mirror is on.** Its hover box says
  to turn Mirror off. Each card then has one owner of its boxes. Ruled
  2026-11-25.
- **MTR-D-21 — the baseline's branch and tree pickers are blocked while the
  baseline is pinned to an earlier commit.** Their hover box says to return
  the history slider to the latest version first. The refresh button stays
  enabled. This closes finding 1 of the 2026-11-24 complex review: a pinned
  baseline could send a commit to a branch or a tree that does not hold it,
  and the answer cleared the tree selection with no way to move the pin.
  Ruled 2026-11-25.
- **MTR-D-22 — a request takes its inputs by sampling them with the event
  that causes it.** A snapshot read stays only in the handler of a user's
  action. This closes finding 4 of the 2026-11-24 complex review. This part
  applies it to `AnalyzeQueryState`. Part D applies it to `LECChartState`,
  `TreeViewState` and the `AnalyzeView` observers that start a card's
  requests. Ruled 2026-11-25.
- **MTR-D-23 — a comparison card is filled once, and a refresh only
  reloads.** A card with Mirror off gets the baseline's counterparts when it
  comes to show a tree or a branch it did not show before, and at no other
  time. A refresh reloads each card's tree and keeps the card's checked boxes
  on the nodes the reloaded tree holds. A card that runs a query then gets its
  run boxes from the new run. A card the user emptied stays empty. This closes
  finding 2 of the 2026-11-24 complex review: after a refresh a card was
  filled again from the baseline, with a result that depended on whether the
  query's answer or the trees arrived first. Ruled 2026-11-25.

#### Rules derived from the rulings

These follow from the rulings and are stated so the code can be checked
against them. Each is reversible.

1. **Turning Mirror on unchecks Pin curves.** Mirror takes over the card's
   boxes, and MTR-D-20 then blocks the box.
2. **A mirrored card keeps its own run boxes when the baseline's hand-checked
   boxes change.** The card's grid is the baseline's hand-checked boxes kept to
   the card's tree, plus the boxes the card's own last run checked.
3. **What seeding copies.** A mirrored card is not seeded, as today. A card
   with Mirror off seeds from every checked box the baseline holds, the
   baseline's run boxes included, at the first moment both its own tree and
   the baseline's tree are loaded. A run of the baseline that settles later
   does not reach that card. MTR-D-23 states when a card is seeded.
4. **A copy carries the source's grid, including which boxes its run checked,
   kept to the copy's tree.** Its Mirror is off, as today.
5. **A curve's colour is its card's** (MTR-D-29, in Part G). Who checked a
   box does not affect a colour. This rule stated three palettes, by who
   checked the box, until Part G replaced it.
6. **A node row has no left border** (rule 6 of Part F). The Inherent cell's
   mark shows a match, and each cell shows its curve's colour.
7. **Turning Mirror off keeps the card's boxes, as today, and clears its
   marks.** A reset of a card's query sends no matches, so the boxes its last
   run checked stay checked.
8. **Plan rule 1 of Part B is replaced** by MTR-D-12 and MTR-D-13. Plan rule 5
   of Part B gains the rewind's re-run of MTR-D-15, and already states the
   refresh of MTR-D-23. Part B's `pendingSeed: Var[Option[CurveGrid]]` becomes
   the `CardSeed` of this part. All are swept in this document when this part
   lands.
9. **A change of the baseline's branch that no picker made returns the pin to
   the head.** `ScenarioState` sets the active branch to main when the active
   scenario is deleted, in this view or another. MTR-D-21 blocks the pickers
   and cannot block that write.
10. **A baseline whose tree selection is cleared has no pin.** With no tree
    selected the slider has no stops, so a pin kept there could not be moved,
    and under MTR-D-21 it would block both pickers for good.
11. **A card is owed boxes when its branch or the tree it shows changes.**
    Moving its history slider and a refresh do not make it owed. A copy is
    owed the grid it carries.
12. **A refresh also keeps the expanded rows and the selected row** that the
    reloaded tree holds, and the card's colour choices.

#### Worked example

The baseline holds `Company` with leaves `Cyber`, `Fraud` and `Outage`. Query A
matches `Fraud` (figure 900 000) and `Cyber` (figure 400 000). Query B matches
`Outage` alone.

| Step | Checked under Inherent | Marked | Drawn |
|---|---|---|---|
| run A | `Fraud`, `Cyber` by the run | `Fraud`, `Cyber` | both |
| uncheck `Cyber` | `Fraud` by the run | `Fraud`, `Cyber` | `Fraud` |
| check `Outage` | `Fraud` by the run, `Outage` by the user | `Fraud`, `Cyber` | `Fraud`, `Outage` |
| run B | `Outage` by the user | `Outage` | `Outage` |
| check Pin curves, run A | unchanged | `Fraud`, `Cyber` | `Outage` |
| uncheck Pin curves, run B | `Outage` by the user | `Outage` | `Outage` |

Every curve drawn is a shade of the card's palette (MTR-D-29).

#### Exact signatures

**`QueryMatch` and `QueryResponse`**, in
`modules/common/src/main/scala/com/risquanter/register/http/responses/QueryResponse.scala`.
Family search: the answer entries beside their answers, quoted member
`final case class ExceedanceSeries(probability: Probability, withMitigations: List[MitigationId])`
in `AnalysisResponses.scala`. Pattern: a case class named for what one entry
is, with a derived codec. Job search: the job is "one matched node with the
figure the matches are ordered by". `LECNodeCurve` (`LEC.scala`) carries
`averageAnnualLoss` beside a whole curve. It differs: a match needs one figure
and no curve, so it is not reused. `cappedMeanLoss` is a `NonNegativeLong`,
the type of a loss threshold, because the figure is a loss amount.

```scala
/** One node the query matched, with the figure the matches are ordered by:
  * the node's mean inherent loss with each trial's loss capped at its P99.5. */
final case class QueryMatch(nodeId: NodeId, cappedMeanLoss: NonNegativeLong)

object QueryMatch:
  given JsonCodec[QueryMatch] = DeriveJsonCodec.gen

final case class QueryResponse(
  satisfied: Boolean,
  proportion: Double,
  rangeSize: Int,
  sampleSize: Int,
  satisfyingCount: Int,
  matches: List[QueryMatch],
  queryEcho: String
)
```

`satisfyingNodeIds: List[NodeId]` is removed. The other fields are unchanged.

**`Revision.of`**, in
`modules/common/src/main/scala/com/risquanter/register/domain/data/iron/OpaqueTypes.scala`.
It generalises `RiskTreeServiceLive.revisionOf`, which is removed, and both
services call it.

```scala
object Revision:
  /** The head of `branch` when `at` is absent, else `at` pinned to `branch`. */
  def of(branch: BranchRef, at: Option[CommitHash]): Revision =
    at.fold[Revision](Revision.Head(branch))(Revision.Pinned(branch, _))
```

**The query endpoint**, in
`modules/common/src/main/scala/com/risquanter/register/http/endpoints/WorkspaceQueryEndpoints.scala`.
The `at` input is the curve request's, copied verbatim from
`WorkspaceAnalysisEndpoints.scala`.

```scala
val queryWorkspaceTreeEndpoint =
  authedBaseEndpoint
    .tag("workspaces")
    .name("queryWorkspaceTree")
    .description("Evaluate a vague quantifier query against a risk tree")
    .in(treeRoute / "query")
    .post
    .in(jsonBody[QueryRequest])
    .in(branchHeader)
    .in(query[Option[CommitHash]]("at").description("Commit pin for point-in-time read — absent = branch head."))
    .out(jsonBody[QueryResponse])
```

**`QueryService.evaluate`**, in `QueryService.scala` and `QueryServiceLive.scala`
under `modules/server/src/main/scala/com/risquanter/register/services/`. The
controller passes `at` through. `QueryServiceLive` loads
`Revision.of(branch, at)` in place of `Revision.Head(branch)`. After the
evaluation it computes the inherent results of the matched nodes with
`resolver.ensureCachedAll(tree, matched.toSet, seedEntityId, selection = MitigationSelection.Inherent, resolvedScopes = resolved.appliedScopes)`
and ranks them.

```scala
def evaluate(
  wsId: WorkspaceId, treeId: TreeId, parsed: ParsedQuery, seedEntityId: SeedEntityId.SeedEntityId,
  branch: BranchRef, at: Option[CommitHash]
)(using Checked[Authority]): IO[Failure, QueryResponse]
```

**`QueryResponseBuilder`**, in
`modules/server/src/main/scala/com/risquanter/register/foladapter/QueryResponseBuilder.scala`.

```scala
/** The matched nodes, in the engine's order. */
def matchedNodeIds(output: EvaluationOutput[Value]): List[NodeId]

/** `matched` with each node's figure, largest first, equal figures by node id. */
def ranked(matched: List[NodeId], inherent: Map[NodeId, LossDistribution]): List[QueryMatch]

def from(output: EvaluationOutput[Value], queryEcho: String, matches: List[QueryMatch]): QueryResponse
```

**`LECGenerator.cappedMeanLoss`**, in
`modules/server/src/main/scala/com/risquanter/register/simulation/LECGenerator.scala`,
beside `averageAnnualLoss`, whose summation it shares.

```scala
/** The mean loss with each trial's loss capped at the loss at `level`, rounded
  * down: the area under the exceedance curve from zero to that loss. Zero when
  * no trial recorded an outcome. */
def cappedMeanLoss(result: LossDistribution, level: QuantileLevel): NonNegativeLong
```

**`CurveGrid`**, in `modules/app/src/main/scala/app/state/CurveGrid.scala`.
Family search: the grid's own edits. The new field joins the grid's state, and
`MatchesApplied` is the first result type of a grid edit.

```scala
final case class CurveGrid private (
  userColumns:  Map[UserColumn, MitigationSelection.Enumerated],
  checked:      Map[GridColumn, Set[NodeId]],
  hidden:       Set[GridColumn],
  checkedByRun: Set[NodeId]
)

/** The nodes with a checked box the user checked: every node holding a box
  * other than an Inherent box the last run checked. */
def handChecked: Set[NodeId]

/** The previous run's Inherent boxes unchecked, then `matches` checked under
  * Inherent in order until `cap` nodes hold a box. A match the user already
  * checked stays the user's. A match the limit refuses is left unchecked and
  * reported, and the matches after it are still tried, because a node holding
  * a box in another column takes its Inherent box at any count. */
def withMatches(matches: List[NodeId], cap: Int): MatchesApplied

/** What the card asks for: each column holding a checked box, with its
  * selection and its nodes. */
def requested: Map[GridColumn, (MitigationSelection, Set[NodeId])]

/** This grid with every Inherent box the last run checked unchecked: the
  * boxes the user checked, only. */
def handOnly: CurveGrid

/** `nodes` checked under Inherent as boxes a run checked. A node already
  * checked under Inherent stays the user's. For a mirrored card, whose run
  * boxes were capped when its run applied them. */
def withRunBoxes(nodes: Set[NodeId]): CurveGrid

final case class MatchesApplied(grid: CurveGrid, pastLimit: Boolean)
```

Job search for the two mirror operations: `withMatches` also writes run boxes.
It differs, because it replaces the previous run's boxes and applies the limit
in the answer's order. `withRunBoxes` restores a set the card already holds, so
it neither replaces nor limits. `handOnly` reuses the rule `handChecked`
states, as a grid rather than a node set.

Part D removes `handChecked`. Its one caller, `nodeColorMap`, reads
`grid.handOnly.checkedNodes` instead (Part D, "Duplicates removed in this part").

`uncheck(GridColumn.Inherent, node)` removes `node` from `checkedByRun`.
`withNoneChecked` empties it. `restrictedTo` keeps it to the given nodes.
`following` takes the source's. `withInherentChecked` is removed, because
nothing calls it.

**`LECChartState`**, in `modules/app/src/main/scala/app/state/LECChartState.scala`.
`satisfyingNodeIds` keeps its name and now holds only the last run's matches,
for the marks and the colours. `visibleCurves` is the checked nodes, and
`requested` is `grid.map(_.requested)`. `nodeColorMap` calls
`ColorAssigner.assign(queryNodes = (matches ∩ grid.checkedNodes) ∪ grid.checkedByRun, userNodes = grid.handChecked, …)`.
The second set is what rule 5 requires once the matches have moved while the
boxes held, under Pin curves, after a reset and after Mirror is turned off: a
box the run checked is then on a node the last run did not match, and without
it the node would have no colour and its curve would not be drawn. This text
first stated `matches ∩ grid.checkedNodes` alone, and was corrected to rule 5
when the part was implemented.
`reset()` and `clearGrid()` uncheck Pin curves.

```scala
/** Whether the card's boxes hold against a run. */
val curvesPinned: StrictSignal[Boolean]

def setCurvesPinned(on: Boolean): Unit

/** Apply a run's matches, in the answer's order, unless curves are pinned.
  * `before` is the grid sampled with the answer, and decides the limit
  * notice. */
def applyMatches(matches: List[NodeId], before: CurveGrid): Unit
```

Part D gives `applyMatches` a third parameter, the sampled Pin curves. Its
signature is in Part D's signatures.

**`AnalyzeQueryState`**, in `modules/app/src/main/scala/app/state/AnalyzeQueryState.scala`.
Its branch and its version are sampled with the trigger (MTR-D-22), so a run
takes both from one instant. `Main.scala` passes
`analyzeScenarioState.activeBranch.signal`. `executeQuery` handles the Run
click and keeps its snapshot of the key and the tree.

```scala
final class AnalyzeQueryState(
  keySignal:      StrictSignal[Option[WorkspaceKeySecret]],
  selectedTreeId: StrictSignal[Option[TreeId]],
  branchSignal:   StrictSignal[BranchChoice],
  atSignal:       StrictSignal[Option[CommitHash]],
  sendQuery:      (WorkspaceKeySecret, TreeId, QueryRequest, BranchChoice, Option[CommitHash])
                    => EventStream[Either[RequestFailure, QueryResponse]]
)

private enum RunOrigin:
  case Typed
  case Reload

private enum Trigger:
  case Reset
  case Run(key: WorkspaceKeySecret, treeId: TreeId, request: QueryRequest,
           branch: BranchChoice, at: Option[CommitHash], origin: RunOrigin)

/** The request of the last run, until a reset clears it. */
val lastRun: Signal[Option[QueryRequest]]

/** Each run's matches when its answer arrives. A reset sends nothing. */
val runSettled: EventStream[List[QueryMatch]]

/** Run `request` against this state's tree, branch and version, or reset when
  * `None`. For a card that follows the baseline's query. */
def follow(request: Option[QueryRequest]): Unit
```

`satisfyingNodeIds` becomes the node ids of `runSettled`, held, so the marks do
not clear while a run is in flight. A reset empties it, which clears the marks. The pipeline's response type becomes
`(RunOrigin, Either[RequestFailure, QueryResponse])`. A refusal of a `Typed` run
settles as today's `DomainError`, and of a `Reload` run as `Failed`
(MTR-D-19). `overHttp` passes `at`. `follow` is called from observers, so its
run samples the key, the tree, the branch and the version with its trigger,
as a reload does, and its origin is `Reload`.

**`CompareSlot`**, in
`modules/app/src/main/scala/app/state/CompareState.scala`. `CompareSlotState`
gains no field for the query: its `mirror` flag now also carries the query
(MTR-D-17), and `removeRow` already resets it. Its `pendingSeed` changes type,
as `CardSeed` below states.

```scala
final class CompareSlot(
  val state:         CompareSlotState,
  val treeViewState: TreeViewState,
  val diffState:     ChangedNodesState,
  val historyState:  TreeHistoryState,
  val queryState:    AnalyzeQueryState
)
```

`Main.scala` builds each slot's `AnalyzeQueryState` over the slot's tree id,
branch and version, and the baseline's over `analyzeCompareState.baselineAt.signal`.

**`AnalyzeView`**, in `modules/app/src/main/scala/app/views/AnalyzeView.scala`.

- The panel order is the Load Trees band, the query panel, the result card,
  the chart.
- Run's blocked reasons gain `BlockedMessages.QueryNoTree` while no tree is
  selected.
- Per card, `queryState.runSettled.withCurrentValueOf(chart.grid)` calls
  `chart.applyMatches`. The baseline's history pin changing calls
  `queryState.reloadResult()`.
- Per slot, the baseline's `lastRun` changing, the slot's `mirror` changing,
  and the slot's tree loading call `slot.queryState.follow(request)` with the
  request when Mirror is on, and `None` when it is off.
- Turning a slot's Mirror on calls `setCurvesPinned(false)` and sets the grid
  to `mirrorSource(baselineGrid, Set.empty, slotTree)`. While Mirror is on, a
  change of the baseline's grid or of the slot's tree samples the slot's grid
  and calls `follow(mirrorSource(baselineGrid, slotGrid.checkedByRun, slotTree))`.
- `mirrorSource` becomes:

  ```scala
  /** The grid a mirroring slot follows: the baseline's hand-checked boxes kept
    * to the nodes the slot's tree holds, plus the slot's own run boxes. While
    * the slot's tree is not loaded it is the baseline's grid without checked
    * boxes. */
  private def mirrorSource(baseline: CurveGrid, runBoxes: Set[NodeId], slotTree: LoadState[RiskTree]): CurveGrid
  ```

- `SeedInput` drops `query`, and `slotGrid`, which nothing reads once seeding
  acts on `CardSeed`. The baseline seeding reads is
  `baselineGrid.checkedNodes`. The copy snapshot takes the grid as it is.
- Each card's action row gains a "Pin curves" checkbox, styled as
  `.form-preview-toggle`, the labelled checkbox of the Design view. On a
  comparison card it is wrapped in `FormInputs.blockable`, blocked while
  Mirror is on with `BlockedMessages.PinWhileMirrored`.
- The Mirror toggle's hover sentences become
  `MirrorOffTooltip = "Mirror the baseline's checked boxes and its query"` and
  `MirrorOnTooltip = "Stop mirroring the baseline's checked boxes and its query"`.
- A comparison card's `TreeDetailView` takes
  `slot.queryState.satisfyingNodeIds` as its matched nodes.
- Seeding acts on the slot's `CardSeed` (MTR-D-23) and no longer on whether
  the card is empty. `SeedInput.pendingSeed` is a `CardSeed`.
  `seedCompareCard` matches on it:
  - `NotOwed`: nothing.
  - `Copied(grid)`: the card takes `copySeed(grid, compareIds)`, or nothing
    while Mirror is on. The slot becomes `NotOwed`.
  - `FromBaseline` with Mirror on: the slot becomes `NotOwed`.
  - `FromBaseline` with Mirror off and the baseline's tree loaded:
    `computeSeed` as today, and the slot becomes `NotOwed`.
  - `FromBaseline` with Mirror off while the baseline's tree is not loaded:
    the slot stays owed, and the baseline's own load seeds it.

  Under MTR-D-24 a card is seeded whatever place it shows, so a card is owed
  boxes only from its target being chosen until both trees are loaded.

  Two observers per slot make it owed, by rule 11. The observer that points
  the slot's tree view at its effective tree calls
  `slot.state.pendingSeed.update(_.afterSwitch)` beside its `selectTree(tid)`.
  A second one does the same on `slot.state.branchSignal.changes`.
  Part D chooses the slot's tree through `treeChoices`, so the first observer
  calls `afterSwitch` on `slot.treeViewState.selectedTreeId.signal.changes`.
- The baseline's pickers are blocked while it is pinned (MTR-D-21). One signal
  carries the reason:

  ```scala
  /** Why the baseline's branch and tree pickers are blocked: the baseline is
    * pinned to an earlier commit. Empty at the head. */
  private val pickersBlockedBy: Signal[List[String]] =
    compareState.baselineAt.signal.map(_.fold(List.empty[String])(_ => List(BlockedMessages.SwitchWhilePinned)))
  ```

  The branch picker is passed as
  `FormInputs.blockable(BranchBar.picker(...), pickersBlockedBy)`, and the
  tree picker takes the same signal through `TreeListView`'s new parameter.
- Rules 9 and 10 are two observers. Each samples the pin in the graph and
  writes only when a pin is held, so an unpinned baseline sends no extra tree
  request:

  ```scala
  scenarioState.activeBranch.signal.changes
    .withCurrentValueOf(compareState.baselineAt.signal)
    .collect { case (_, Some(_)) => None } --> compareState.baselineAt.writer,
  ```

  The existing observer of `LoadState.TreeAbsent`, which clears the tree
  selection, also sets `compareState.baselineAt` to `None`. The tree request
  the pin's reset sends supersedes the one the branch change sent, because
  `TreeViewState` runs its requests through one `flatMapSwitch`.

**`TreeListView`**, in `modules/app/src/main/scala/app/views/TreeListView.scala`.
`apply` gains one required parameter, and `renderSelector` wraps the tree
`<select>` in `FormInputs.blockable` with it. The refresh button is not
wrapped. `DesignView.scala` passes `Signal.fromValue(Nil)`. The refresh button
is drawn only in the boxed list of the Design view. The Analyze cards are
refreshed together by the button in the Load Trees panel's title row, which
reloads every card's tree list, tree and curves and runs the last query again.

```scala
def apply(
  state: TreeViewState,
  onNewTree: Option[() => Unit],
  leadingControl: Option[HtmlElement],
  selectBlockedBy: Signal[List[String]],
  bare: Boolean = false
): HtmlElement
```

**`CardSeed`**, in `modules/app/src/main/scala/app/state/CompareState.scala`,
beside `CompareTarget`. It replaces `Option[CurveGrid]` as the type of
`CompareSlotState.pendingSeed`, whose `None` could not tell a card that is
owed the baseline's counterparts from one that is owed nothing. The family is
the slot's state enums in that file, whose member `CompareTarget` has the
cases `NotChosen` and `Target`. No existing type states what a card is owed.
The job is to say whether a card's next tree load fills it. Two sites do that
job today, and this type replaces both: `pendingSeed: Var[Option[CurveGrid]]`,
and the test `in.slotGrid.checkedNodes.isEmpty` in `seedCompareCard`.
`copyToNextFree` writes `Copied(source.grid)` and `removeRow` writes `NotOwed`.

```scala
/** What a comparison card is owed when its tree next arrives. */
enum CardSeed:
  /** Nothing: the card's boxes are its own. */
  case NotOwed
  /** The baseline's counterparts on the card's tree. */
  case FromBaseline
  /** The grid a copy carries, kept to the card's tree. */
  case Copied(grid: CurveGrid)

  /** What the card is owed once it shows another branch or tree. A copy
    * still waiting for its tree keeps its grid. */
  def afterSwitch: CardSeed = this match
    case Copied(grid)           => Copied(grid)
    case FromBaseline | NotOwed => FromBaseline

// CompareSlotState
val pendingSeed: Var[CardSeed] = Var(CardSeed.NotOwed)
```

**`TreeViewState`**, in `modules/app/src/main/scala/app/state/TreeViewState.scala`.
`refreshSelectedTree` keeps the grid (MTR-D-23). It sends the tree request
and the curve request as `rewindReload` does. The observers of a branch
change and of a key appearing call `loadTreeStructure` for the selected tree,
which clears the boxes as today. A tree request carries where it came from, and the answer carries it
back, so a request that is superseded takes its origin with it. The family is
the private enums of the state classes, whose member `RunOrigin` in
`AnalyzeQueryState.scala` has the cases `Typed` and `Reload`. It states where
a query run came from, and no existing type states where a tree request came
from. One site does a neighbouring job with another interface:
`TreeLoadDecision` in `modules/app/src/main/scala/app/state/TreeLoadPolicy.scala`
tells a reload of the same tree from a switch, for the Design view's builder.
It decides when the tree arrives, by comparing the tree and branch loaded
before with the new ones. That comparison cannot serve here, because a rewind
and a refresh both reload the same tree on the same branch, and because a
switch clears the boxes when the request is sent, before any answer. The word
"origin" in `chartOrigin`, in the same file, names the legend's line and is
unrelated.

Keeping `expandedNodes` and `selectedNodeId` to a tree's nodes has no existing
site. The Design view shows no tree card, so a refresh there changes nothing
it displays.

```scala
/** What started a tree request. */
private enum LoadOrigin:
  /** A tree switch, a branch switch, a key appearing: the boxes were cleared. */
  case Switch
  /** A move of the history slider: the grid is kept as it is. */
  case Rewind
  /** The refresh button: the grid is kept to the nodes the answer holds. */
  case Refresh

private val treeTrigger =
  new EventBus[Option[() => EventStream[Either[RequestFailure, (LoadOrigin, TreeStructureResponse)]]]]

private def emitStructureFetch(id: TreeId, origin: LoadOrigin): Unit

/** Reload the selected tree and its curves, keeping the card's grid on the
  * nodes the reloaded tree holds. No-op when no tree is selected. */
def refreshSelectedTree(): Unit
```

Part D replaces `treeTrigger`, `emitStructureFetch` and `loadTreeStructure`
with one stream per cause of a tree request. Their signatures are in Part D's
signatures.

When a `Refresh` answer loads, the pipeline's observer calls
`chartState.keepTo(ids)` and keeps `expandedNodes` and `selectedNodeId` to
`ids`, the node ids of the answer's tree, before it writes the tree.

**`LECChartState`** gains the edit that call uses. `CurveGrid.restrictedTo`
is the rule, and `follow`, `setGrid` and `clearGrid` are the edits beside it.
Two sites do a neighbouring job. `copySeed` in `AnalyzeView.scala` applies
`restrictedTo` to a grid a card is about to take, and `keepTo` applies it to
the grid a card holds. `droppedSelections` hides the curve of a node absent
at a pin and leaves its box, which is the rewind's rule and stays.

```scala
/** Keep the checked boxes on `nodes` only, for a refresh. */
def keepTo(nodes: Set[NodeId]): Unit =
  change(_.restrictedTo(nodes))
```

**`TreeDetailView`**, in `modules/app/src/main/scala/app/views/TreeDetailView.scala`.
A matched node's Inherent box is no longer disabled. Its cell carries
`cls("tree-grid-cell--matched") <-- matched`, and its title is
`NoticeMessages.MatchedByQuery`. `borderStyleFor` drops its `queryMatched`
parameter.

**Sentences.** `BlockedMessages.QueryNoTree = "Select a tree first."`,
`BlockedMessages.PinWhileMirrored = "Turn Mirror off to pin this card's curves."`,
`BlockedMessages.SwitchWhilePinned = "Return the history slider to the latest version first."`
and `NoticeMessages.CurvesPinned = "Further query runs leave this card's checked boxes as they are."`.
The family is `BlockedMessages`, in
`modules/app/src/main/scala/app/views/BlockedMessages.scala`, whose Analyze
members include `QueryBlank`. No existing member states this reason.

**Stylesheet.** `.tree-grid-cell--matched` tints the matched Inherent cell
with `var(--match-surface)`, the theme's yellow 500 at 18% opacity (ruled
2026-12-05: a tinted cell, in place of a dotted outline that was hard to see).
The 18% is chosen here, beside the 8% and 10% of the theme's other surface
tints, so the tint reads from across the card. In the baseline's picker row, a `.blockable` wrapper takes the width
its `<select>` took, and the `<select>` fills the wrapper.

#### ADR alignment

- **ADR-040**, the analysis read contract: compliant after amendment. Its
  version rule names the curve and exceedance requests. This part amends it to
  name the query request too, with the same `at` parameter.
- **ADR-028** and its appendix: compliant after amendment. The appendix's API
  contract lists `satisfyingNodeIds`. It is amended to `matches`, and to the
  `at` parameter.
- **ADR-038**, response shapes: compliant. The answer stays an outcome of an
  operation, declared in its companion with a derived codec. No raw primitive
  stands where a refined type exists: the figure is a `NonNegativeLong` and
  the node a `NodeId`.
- **ADR-029** and **ADR-035**: unchanged. The query text's path is unchanged.
- **ADR-019**: compliant. Each card owns its state, and the slot's query state
  is a parent-owned object passed down. The observers of rules 9 and 10 write
  the pin from a change of the branch and of the tree, never from the pin's
  own change, and sample the pin with that trigger, which is the form its
  "Self-Correcting Reactive Var" passage gives as correct.
- **ADR-001**: compliant. `at` is decoded as a `CommitHash` in the codec.
- **ADR-030**: unchanged. The controller's authorization check runs before the
  service, as today.

#### Open decisions

None is open. Each item below was open and is now a stated rule.

1. **When a comparison card is seeded** is ruled by MTR-D-23.
2. **Shared files with `PLAN-RBC-REQUEST-BODY-REFUSAL.md`.** `OpaqueTypes.scala`
   (for `Revision.of`) and
   `modules/server-it/src/test/scala/com/risquanter/register/http/QueryEndpointSpec.scala`
   (which decodes `QueryResponse`) are on both plans' inventories. The two plans
   change different parts of each file: that plan converts the `JsonDecoder`
   givens of `NodeId` and `MitigationId` and adds a `TooLong` assertion, and
   this part adds `Revision.of` and the `matches` decoding. This part edits
   either file only while no change to it from that plan is in the working
   tree. That is the rule that plan's §5 states for the files it shares with
   this one.
3. **The branch is sampled**, by MTR-D-22.

#### Terminology impact

None. No glossary heading names a query's match, a mark or a pinned box.
`docs/user/TERMINOLOGY.md` 3.2 states that in a query a selection is
a figure's second argument, which is unchanged.

#### Documents that describe this

Brought to current state in the same pass:

- `docs/user/GUIDED-TOUR.md`, step 11: "Those boxes cannot be
  unchecked while the query matches."
- `docs/test/TEST-PLAN-QUERY-RESULT-VISUALIZATION.md`, T-F1.11, the fixed box.
- `docs/user/API-GUIDE.md`, the example answer's `satisfyingNodeIds`.
- `docs/user/VQL-REFERENCE.md`, the sentence naming `satisfyingNodeIds`.
- `docs/dev/decision-records/ADR-040-analysis-read-contract.md` and
  `docs/dev/decision-records/ADR-028-appendix-technical-design.md`, as above.
- This plan's Part B rules 1 and 5.

`docs/dev/plans/PLAN-RISKTRANSFORM.md` names `satisfyingNodeIds` and is the
user's to bring forward.

#### Verification plan

Tests:

- `modules/server/src/test/scala/com/risquanter/register/simulation/LECGeneratorSpec.scala`:
  `cappedMeanLoss` caps a trial above P99.5, equals the plain mean when no
  trial is above it, and is zero with no outcome.
- `modules/server/src/test/scala/com/risquanter/register/foladapter/QueryResponseBuilderSpec.scala`:
  `ranked` orders by figure, then node id.
- `modules/server/src/test/scala/com/risquanter/register/services/QueryServiceLiveSpec.scala`:
  a query at an earlier commit sees that commit's tree; a commit outside the
  branch is refused as for the curve request; the matches come ordered.
- `modules/server-it/src/test/scala/com/risquanter/register/http/QueryEndpointSpec.scala`:
  the `at` parameter over HTTP.
- `modules/app/src/test/scala/app/state/CurveGridSpec.scala`: `withMatches`
  replaces the previous run's boxes, keeps the user's, stops at the limit and
  reports it; `uncheck` of a run box makes it no run box; `handChecked`;
  `handOnly` drops the run boxes; `withRunBoxes` keeps a user's box the user's;
  `requested` with no query parameter.
- `modules/app/src/test/scala/app/state/LECChartStateSpec.scala`:
  `applyMatches` with Pin curves on changes nothing; `reset` unchecks Pin
  curves; the colour groups of rule 5; `keepTo` drops a box on a node outside
  the set and keeps the columns.
- `modules/app/src/test/scala/app/state/AnalyzeQueryStateSpec.scala`: a run
  sends the version; `follow` runs and resets; a reset sends no matches; a
  reload's refusal settles as a failure and a typed run's under the input.
- `modules/app/src/test/scala/app/views/AnalyzeViewSeedSpec.scala`: seeding
  reads every checked box of the baseline, its run boxes included.
- `modules/app/src/test/scala/app/state/CompareStateSpec.scala`:
  `afterSwitch` on each case; `copyToNextFree` leaves `Copied`; `removeRow`
  leaves `NotOwed`.

Commands, each green, with the register-dev skill's cleanup before
`serverIt/test`:

```bash
sbt 'commonJVM/test; server/test'
sbt app/test
sbt serverIt/test
```

BATS suites C and A, the user's to run at the end of this part:

```bash
tests/bats/run-suites.sh C A
```

A check in the browser, on the data `examples/demo-mitigations-curl.sh`
leaves: each row of the worked example above; Run blocked before a tree is
selected; moving the baseline's slider runs the query again at that commit; a
mirrored comparison card on `with-controls` shows its own matches and keeps
them when a box is checked by hand on the baseline; Pin curves is blocked on a
mirrored card; turning Mirror off keeps the card's boxes and clears its marks.

MTR-D-23 in the browser, with a comparison card on `with-controls` and Mirror
off: a refresh leaves both cards' boxes as they were; a node deleted in the
Design view loses its box on the next refresh; a card emptied by hand stays
empty after a refresh and after a move of the baseline's slider; picking
another branch on the card fills it from the baseline.

MTR-D-21 and rules 9 and 10 are checked in the browser only, because
`TreeViewState` sends through the endpoint directly and no spec can stand in
for it. With a tree on a scenario and the baseline's slider on an earlier
stop: both pickers are disabled and the hover box shows the sentence; the
refresh button works; the latest stop enables both pickers; deleting the
active scenario from the Design view, with the baseline pinned, leaves the
baseline on main at the head with its tree picker usable.

Version: MINOR on landing, because the query endpoint's answer and inputs
change while the version is below 1.0.0.

---

### Part D — a card's requests sample their inputs

Implemented after Part C has landed, because Part C rewrites the observers
this part converts. Its exact signatures were written against the code Part C
left, presented as an echo, and approved on 2026-11-25. The echo moved the
curve request's debounce into `LECChartState`, added `treeChoices` as the cause
of a comparison card's tree switch, gave `applyMatches` the sampled Pin curves,
and added `checkAll` for seeding, which shares one fold over `check` with
`withMatches` through `CurveGrid.withChecked`.

#### What this part delivers

Each tree request and each curve request of a card takes every input from the
instant of the event that caused it. Today `TreeViewState.emitStructureFetch`
and `LECChartState.reloadCurrentCurves` read the key, the tree and the grid
when they are called, and the branch and the pin inside the stored request,
which `requestPipeline` runs in a later transaction when the call came from an
observer.

#### Scope, by MTR-D-22

- `modules/app/src/main/scala/app/state/LECChartState.scala`: the constructor
  takes the branch and the pin as signals. The curve request is a stream that
  samples the grid, the key, the tree id, the tree, the branch and the pin
  with its trigger. The query's matches do not enter a curve request.
- `modules/app/src/main/scala/app/state/TreeViewState.scala`: the tree request
  is derived from the events that cause it, which are a branch change, a key
  appearing and a pin change. A method called from a click and from an
  observer is split: the click path keeps its snapshot, and the observer path
  is sampled. A comparison card's tree switch is a fourth cause, `treeChoices`,
  which `CompareSlotState.treeChoices` derives from the tab's tree and the
  slot's target. A tree selected through `selectTree` is a fifth cause, by
  MTR-D-25.
- `modules/app/src/main/scala/app/views/AnalyzeView.scala`: the observers that
  start a card's requests move onto those streams.
- A request is derived from its causing event directly. A trigger pushed onto
  a bus from inside an observer is queued, which would make the sampled values
  depend on what was queued before it.
- Both classes take their send functions as constructor parameters, as
  `AnalyzeQueryState` takes `sendQuery`, so that specs can drive them.
- Every remaining `.now()` in the two files carries the clause saying why the
  snapshot is the value wanted, or is replaced.

#### Ruling made in this part

- **MTR-D-25 — `selectTree` samples the key, the branch and the pin with its
  own emission.** A snapshot read stays only in a user-action handler that
  needs the state as it was at that action. A handler that writes state
  before it reads it does not qualify. `Main.openOverride` writes the Design
  view's branch and then calls `selectTree`. A snapshot read in `selectTree`
  therefore returned the branch from before the write, and the stale badge
  opened the tree as it is on the old branch. This closes finding 1 of the
  2026-11-26 complex review. Ruled 2026-11-26.

#### Signatures

Written from the code as it landed. `TreeViewState`'s last two members are
MTR-D-25's.

```scala
// LECChartState, modules/app/src/main/scala/app/state/LECChartState.scala
final class LECChartState(
  keySignal:      StrictSignal[Option[WorkspaceKeySecret]],
  selectedTreeId: StrictSignal[Option[TreeId]],
  selectedTree:   StrictSignal[LoadState[RiskTree]],
  branchSignal:   StrictSignal[BranchChoice],
  atSignal:       StrictSignal[Option[CommitHash]],
  userPalette:    Signal[Vector[HexColor]],
  origin:         Signal[Option[String]],
  sendCurves:     (WorkspaceKeySecret, TreeId, LECCurvesMultiRequest, BranchChoice, Option[CommitHash])
                    => EventStream[Either[RequestFailure, LECCurvesResponse]]
)

private def requestWith(
  asked:  Map[GridColumn, (MitigationSelection, Set[NodeId])],
  key:    Option[WorkspaceKeySecret],
  treeId: Option[TreeId],
  tree:   LoadState[RiskTree],
  branch: BranchChoice,
  at:     Option[CommitHash]
): Option[LECChartState.CurvesTrigger]

/** A change of what the grid asks for, once it has held for `FetchDebounceMillis`. */
private val askedChanged: EventStream[LECChartState.CurvesTrigger]
/** A tree read settling. A read that failed fails the curves with it. */
private val treeSettled: EventStream[LECChartState.CurvesTrigger]
/** A move of the pin, which keeps the grid. */
private val pinMoved: EventStream[LECChartState.CurvesTrigger]
/** The requests the refresh button and the resets send. */
private val clickRequests: EventBus[LECChartState.CurvesTrigger]

def applyMatches(matches: List[NodeId], before: CurveGrid, pinned: Boolean): Unit
def checkAll(column: GridColumn, nodes: List[NodeId], before: CurveGrid): Unit
/** The grid, the key, the tree, the branch and the pin are read as they are at the click. */
def refreshCurves(): Unit

object LECChartState:
  /** In milliseconds. Chosen by this project. */
  val FetchDebounceMillis: Int = 100
  private type CurvesTrigger =
    RequestTrigger[Either[ViewFailure, Map[MitigationSelection, Map[NodeId, LECNodeSeries]]]]
  def overHttp(
    userIdAccessor: () => Option[UserId.Authenticated]
  ): (WorkspaceKeySecret, TreeId, LECCurvesMultiRequest, BranchChoice, Option[CommitHash])
       => EventStream[Either[RequestFailure, LECCurvesResponse]]

// CurveGrid, modules/app/src/main/scala/app/state/CurveGrid.scala
/** `nodes` checked under `column` in order, each refused once `cap` nodes hold a box. */
def withChecked(column: GridColumn, nodes: List[NodeId], cap: Int): MatchesApplied

// CompareSlotState, modules/app/src/main/scala/app/state/CompareState.scala
def treeChoices(activeTree: Signal[Option[TreeId]]): EventStream[Option[TreeId]]

// TreeViewState, modules/app/src/main/scala/app/state/TreeViewState.scala
final class TreeViewState(
  keySignal:          StrictSignal[Option[WorkspaceKeySecret]],
  treeListState:      TreeListState,
  activeBranchSignal: StrictSignal[BranchChoice],
  atSignal:           StrictSignal[Option[CommitHash]],
  treeChoices:        EventStream[Option[TreeId]],
  val userPalette:    Signal[Vector[HexColor]],
  branchDisplay:      Option[BranchChoice => String],
  sendStructure:      (WorkspaceKeySecret, TreeId, BranchChoice, Option[CommitHash])
                        => EventStream[Either[RequestFailure, TreeStructureResponse]],
  sendCurves:         (WorkspaceKeySecret, TreeId, LECCurvesMultiRequest, BranchChoice, Option[CommitHash])
                        => EventStream[Either[RequestFailure, LECCurvesResponse]]
)

private type TreeTrigger =
  RequestTrigger[Either[RequestFailure, (LoadOrigin, TreeStructureResponse)]]
private def readWith(
  key:    Option[WorkspaceKeySecret],
  tree:   TreeId,
  branch: BranchChoice,
  at:     Option[CommitHash],
  origin: LoadOrigin
): Option[TreeTrigger]

/** The requests the refresh sends. */
private val clickRequests: EventBus[TreeTrigger]
private val branchChanged: EventStream[Option[TreeTrigger]]
private val keyAppeared:   EventStream[Option[TreeTrigger]]
private val pinMoved:      EventStream[Option[TreeTrigger]]
private val treeChosen:    EventStream[Option[TreeTrigger]]

/** The tree, the key, the branch and the pin are read as they are at the click. */
def refreshSelectedTree(): Unit

object TreeViewState:
  def overHttp(
    userIdAccessor: () => Option[UserId.Authenticated]
  ): (WorkspaceKeySecret, TreeId, BranchChoice, Option[CommitHash])
       => EventStream[Either[RequestFailure, TreeStructureResponse]]

// MTR-D-25
/** The trees selected through `selectTree`. */
private val treeSelections: EventBus[TreeId]
/** A selected tree read with the key, the branch and the pin as they are
  * when the selection is emitted. */
private val treeSelected: EventStream[Option[TreeTrigger]]
/** The key, the branch and the pin are sampled when the selection is emitted. */
def selectTree(id: TreeId): Unit
```

#### Verification

New specs for both classes pin, for each causing event, the values the request
carries. `TreeViewStateSpec` pins that a selection made after a branch switch
in the same handler reads on the branch switched to (MTR-D-25).
`LECChartStateSpec` pins that a curve request carries the sampled branch. All
tiers green, then a complex review of the part.

#### Duplicates removed in this part

Part D edits the files that hold two duplicates this plan added, so it
removes them.

- `CurveGrid.handChecked` is `handOnly.checkedNodes`. Its one caller,
  `LECChartState.nodeColorMap`, reads `grid.handOnly.checkedNodes`, and
  `handChecked` goes.
- The nodes a tree holds are written as `tree.nodes.map(_.id).toSet` at three
  sites in the app: in `AnalyzeView`'s `mirrorSource` and `seedCompareCard`,
  and in `TreeViewState`'s refresh answer. Each reads `tree.index.nodes.keySet`,
  the member the server already reads.

### Part E — duplicates found by review, removed after Part D

Each one restates an existing rule under another name, and removing it changes
no behaviour. Ruled 2026-11-25: every straightforward item is made as soon as
Part D has landed. Item 6 is checked first, because it rests on an unchecked
premise.

1. **The mitigations a selection names.** Four sites match on
   `MitigationSelection`'s cases for it: `SelectionEdit.entries`,
   `RiskTreeServiceLive.requireKnownMitigations`,
   `LECChartState.namesMitigation` and the `Selected` arm of
   `MitigationApplication.scoped`. One function on the companion replaces the
   first three, and `namesMitigation` becomes `entries(...).nonEmpty`:
   `def entries(selection: MitigationSelection): Map[MitigationId, ScopeRestriction]`.
   `Residual` gives an empty map. `scoped` keeps its own `Residual` arm.
2. **`AnalyzeView.copySeed(pending, ids)` is `pending.restrictedTo(ids)`.** Its
   callers call `restrictedTo`. Its two tests in `AnalyzeViewSeedSpec` go with
   it, because `CurveGridSpec` already pins both cases: "restrictedTo keeps
   only the checked boxes of the given nodes" keeps the columns, and
   "withNoneChecked and restrictedTo keep the run's boxes in step with the
   checked boxes" keeps the run's boxes.
3. **`SelectionEdit.build(entries)` is `MitigationSelection.create(entries)`.**
   Its callers call `create`.
4. **The mitigations a tree holds.** `tree.mitigations.map(_.id)` is written at
   `RiskTreeServiceLive.scala:78`, `RiskTreeKnowledgeBase.scala:303`,
   `LECChartState.scala:414` and `TreeViewState.scala:206`. A member on
   `RiskTree` replaces the three that build a set:
   `def mitigationIds: Set[MitigationId]`. `RiskTreeKnowledgeBase` keeps its
   own expression, because `OrderedDomain.of` takes the identifiers in the
   tree's order and a set has none.
5. **`RiskTreeServiceLive.resultsUnder` forwards to `resolver.ensureCachedAll`
   with its arguments unchanged.** Its one caller calls the resolver.
6. **The map-key schema is written three times** in `IronTapirCodecs.scala`:
   `nodeIdKeyedMapSchema`, `treeIdKeyedMapSchema` and
   `mitigationIdKeyedMapSchema`, each `Schema.schemaForMap[K, V](_.value)`. One
   generic given would replace the three if a single way to read the key's
   string exists for all three identifier types. That is checked by compiling
   one, and the item is kept as it is if none exists. Each companion declares
   a `JsonFieldEncoder`, and a given bounded to the three types compiles on
   both platforms:
   `given idKeyedMapSchema[K <: (NodeId | TreeId | MitigationId): JsonFieldEncoder, V: Schema]: Schema[Map[K, V]] = Schema.schemaForMap[K, V](JsonFieldEncoder[K].unsafeEncodeField)`.
7. **The type of a request a pipeline runs is written out eight times.**
   `Option[() => EventStream[A]]` is the element type of `requestPipeline`'s
   and `loadStatePipeline`'s triggers in `ZJS.scala`. It is written out again
   at `LECChartState.CurvesTrigger`, `TreeViewState.TreeTrigger`, and the buses
   in `ScenarioListState`, `ChangedNodesState`, `TreeListState` (twice) and
   `TreeHistoryState`. One alias in `ZJS` replaces them:
   `type RequestTrigger[A] = Option[() => EventStream[A]]`. The two pipelines
   take `EventStream[RequestTrigger[A]]`, and each site names
   `RequestTrigger[...]` with its own answer type.

Items 1, 4 and 7 add a member, to a `common` type or to `ZJS`, so their
signatures are echoed before the edit. The others change private code only.
Items 1, 4, 6 and 7 were echoed and approved on 2026-11-26. All seven items
have landed.

### Part F — a colour for each curve, a line sample in the cell, and labels for the hovered curve

The browser checks of Parts B and C found three things, and the rulings below
answer them on 2026-12-04. A node's curves under several columns shared one
colour, so checking a Residual box turned the node's Inherent curve from the
query's green to purple. A cell did not show which curve it drew. The text on
the chart was too small to read, and the texts of several curves were drawn
over each other.

This part is in the `app` module alone. It changes no endpoint and no wire
shape.

#### Rulings

- **MTR-D-26 — a colour belongs to a curve.** A curve is one node under one
  column. Each curve has its own colour and its own colour picker. This
  replaces "Colour stays the node's" in Part B and rule 6 of Part C.
- **MTR-D-27 — a node row's cell is a line sample.** While its box is
  checked, the cell shows a short line with the column's marker, in the
  curve's colour. It does so also while its column is hidden, so the cell
  shows which curves return when the column is shown again (ruled
  2026-12-05). Otherwise it shows an empty outline with the marker faint. A click draws or
  removes the curve. The control is written so that a native checkbox with a
  marker beside it can replace it: it is one file, one stylesheet block and one
  method of the view. The section "How the cell's control is swapped" names
  them.
- **MTR-D-28 — the chart's text is shown for the hovered curve.** The chart's
  control panel gains a **Labels** box, checked at the start. While it is
  checked, the percentile labels, the average annual loss label and the
  no-loss text of a curve are drawn only while that curve is hovered. While it
  is unchecked, none of that text is drawn. The text is larger. MTR-D-40 in
  Part H replaces "checked at the start": the switch starts off.

#### The rules

1. **A curve's automatic colour** is a shade of its card's palette (MTR-D-29,
   rule 1 of Part G). This rule gave a curve one of three palettes, by who
   checked its box and whether the query matched its node, until Part G
   replaced it.

2. **The shade within a palette** is the node's shade moved on by the column's
   position among the eight columns. A palette has eight shades and a card
   has at most eight columns (MTR-D-9), so a node's curves in one palette
   never share a shade. The Inherent column is at position 0, so an Inherent
   curve keeps the shade its node had before this part.
3. **A picked colour is held for one curve.** It wins over the automatic
   colour, in a card's own chart and in the Overlay chart. Removing a column
   forgets the colours picked for its curves.
4. **The picker opens from the cell.** A cell whose box is checked shows a
   swatch while the pointer is over the cell. A click on the swatch opens the
   picker for that curve.
5. **Hover names curves.** The pointer over a drawn cell emphasises that
   curve in the chart. The pointer over a row's name emphasises every curve
   the row's node has drawn. The pointer over a curve in the chart marks its
   cell. Vega tests a datum against every entry of a selection store and
   takes the union (`vega-selections`, `selectionTest`: "One of 'intersect'
   or 'union' (default)"), so several curves are pushed as several entries.
6. **A node row has no left border.** A row can hold several colours, and the
   cells show them.
7. **The vertical lines keep their rule.** Each is hidden by its own box,
   full for the hovered curve or while nothing is hovered, and faint
   otherwise. Only the text follows MTR-D-28. The no-loss text is drawn in
   one place at the top left, because at most one curve's text is drawn.
8. **Sizes**, in pixels, chosen by this project by eye and each one named
   constant: the text on the chart 16 (was 13), axis and legend labels 14
   (was 12), axis, legend and chart titles 15 (was 13). The distribution
   preview reads the same theme, so its axis text grows with it. Its own
   annotation text stays at 11.

#### Signatures

`modules/app/src/main/scala/app/chart/LECSpecBuilder.scala`:

```scala
/** One curve of a card: `node`'s curve under `column`. */
final case class CurveKey(node: NodeId, column: GridColumn)

object GridColumn:
  /** The column's place among `all`, from 0. */
  def position(column: GridColumn): Int

object LECSpecBuilder:
  /** The series id of `curve`. The Inherent column's is the bare node id. */
  def seriesIdOf(curve: CurveKey): String

  /** The curve a series id names. None for text `seriesIdOf` does not give,
    * which includes an Overlay series id. `curveKeyOf(seriesIdOf(c)) == Some(c)`. */
  def curveKeyOf(seriesId: String): Option[CurveKey]
```

`seriesIdOf(node, column)` goes, and its callers pass a `CurveKey`. The two
`String`s are Vega data keys, which Vega holds as text. `noLossLayer` loses
its `fontSize` parameter and its `row` field.

`modules/app/src/main/scala/app/chart/VegaSpecShared.scala`:

```scala
/** How a spec's annotations follow its hover selection: the selection's
  * name, and the toggle whose signal shows their text. */
final case class HoverLink(selection: String, labels: LecAnnotation)

/** The opacity of text drawn for the hovered series only: none where
  * `hiddenTest` holds or the labels toggle is off, full for the hovered
  * series, none otherwise. */
def hoveredOnlyOpacity(hiddenTest: String, link: HoverLink): js.Dynamic

def verticalRuleLayers(
    data: Vector[VerticalRuleDatum],
    fontSize: Int = LabelFontSize,
    textDx: Int = 4,
    textDy: Int = 4,
    baseline: String = "top",
    hover: Option[HoverLink]
): Seq[js.Dynamic]

val LabelFontSize: Int      = 16
val AxisLabelFontSize: Int  = 14
val TitleFontSize: Int      = 15
```

`hover` replaces `hoverParam: Option[String] = None`, and has no default. The
distribution preview passes `None`. `selection` is a Vega selection name, a
contract with the spec that declares it. `hiddenTest` is a Vega expression.
The rule layer keeps `hoverOpacityConditions`. The text layer takes
`hoveredOnlyOpacity`.

`modules/app/src/main/scala/app/chart/LecChartParams.scala`:

```scala
enum LecAnnotation(val signalName: String, val label: String, val defaultOn: Boolean):
  // the six existing cases, then
  case Labels extends LecAnnotation("showLabels", "Labels", true)
```

`modules/app/src/main/scala/app/chart/ColorAssigner.scala`:

```scala
def shade(palette: Vector[HexColor], curve: CurveKey): HexColor

/** @param checked    Every curve the card holds a checked box for
  * @param queryNodes The nodes the query colours
  * @param runBoxes   The nodes whose Inherent box a run checked
  * @param overrides  Picked colours, applied over the automatic ones */
def assign(
  checked:       Set[CurveKey],
  queryNodes:    Set[NodeId],
  runBoxes:      Set[NodeId],
  overrides:     Map[CurveKey, HexColor],
  greenPalette:  Vector[HexColor] = PaletteData.Green,
  aquaPalette:   Vector[HexColor] = PaletteData.Aqua,
  purplePalette: Vector[HexColor] = PaletteData.Purple
): Map[CurveKey, HexColor]

def pairWithColors(
  curves:   Map[NodeId, List[(GridColumn, LECNodeCurve)]],
  visible:  Set[NodeId],
  colorMap: Map[CurveKey, HexColor]
): Vector[(LECNodeCurve, GridColumn, HexColor)]
```

`modules/app/src/main/scala/app/chart/CompareColorAssigner.scala`:
`OverlaySide.overrides` becomes `Map[CurveKey, HexColor]`.

`modules/app/src/main/scala/app/state/CurveGrid.scala`:

```scala
/** Every checked box, as the curve it draws. */
def checkedCurves: Set[CurveKey]

/** The checked boxes of the columns not hidden. */
def shownCurves: Set[CurveKey]
```

`modules/app/src/main/scala/app/state/LECChartState.scala`, with the same
four accessors on `TreeViewState`:

```scala
private val colorOverrides: Var[Map[CurveKey, HexColor]]
private val previewOverride: Var[Option[(CurveKey, HexColor)]]
val explicitColors: Signal[Map[CurveKey, HexColor]]
val curveColorMap: Signal[Map[CurveKey, HexColor]]   // replaces nodeColorMap
def setColorOverride(curve: CurveKey, hex: HexColor): Unit
def clearColorOverride(curve: CurveKey): Unit
def setPreview(curve: CurveKey, hex: HexColor): Unit
```

`removeColumn` also drops that column's entries of `colorOverrides`.

`modules/app/src/main/scala/app/state/ChartHoverBridge.scala`:

```scala
val hoveredCurves: Var[Set[CurveKey]] = Var(Set.empty)   // replaces hoveredCurveId
def pushToView(view: js.Dynamic, curves: Set[CurveKey]): Unit
object ChartHoverBridge:
  def parseSelectionStore(store: js.Dynamic): Set[CurveKey]   // named for its inverse (ruled 2026-12-06)
  def buildSelectionStore(curves: Set[CurveKey]): js.Array[js.Any]
```

`modules/app/src/main/scala/app/views/AnalyzeView.scala`:
`SlotOverlayInput.explicitColors` and the colour map of `slotPanelInputs`
become `Map[CurveKey, HexColor]`.

`modules/app/src/main/scala/app/components/CurveSampleToggle.scala`, new:

```scala
/** A node row's cell control: a button showing a short line with `column`'s
  * marker in `colour` while `on`, and an empty outline otherwise. A click
  * reports the state wanted. Owns no state. */
object CurveSampleToggle:
  def apply(
    column:   GridColumn,
    on:       Signal[Boolean],
    colour:   Signal[Option[HexColor]],
    disabled: Signal[Boolean],
    tooltip:  Signal[String],
    onSet:    Boolean => Unit
  ): HtmlElement
```

The marker is `GridColumn.glyph(column)`, the text the column header already
shows. The line is drawn by the stylesheet. The click samples `on` in the
graph and reports its opposite. `tooltip` is a sentence of `NoticeMessages`,
and no type holds a sentence.

`modules/app/src/main/scala/app/views/TreeDetailView.scala`:

```scala
// in apply, and in NodeView
val pickerOpenFor: Var[Option[CurveKey]]

/** The control of a node row's cell. */
private def curveControl(
  curve:   CurveKey,
  on:      Signal[Boolean],
  colour:  Signal[Option[HexColor]],
  tooltip: Signal[String],
  view:    NodeView
): HtmlElement

private def decorateRow(row: HtmlElement, curveNode: NodeId, view: NodeView): HtmlElement
private def renderSwatchTrigger(curve: CurveKey, pickerOpenFor: Var[Option[CurveKey]], colour: HexColor): HtmlElement
private def renderPickerPopover(curve: CurveKey, state: TreeViewState, pickerOpenFor: Var[Option[CurveKey]], colour: HexColor): HtmlElement
```

`borderStyleFor`, `CurveBorder`, `HoveredCurveBorder` and `NoBorder` go.
`checkCell` keeps its signature. It builds the cell from `curveControl`, the
swatch trigger and the picker popover, and marks the cell while its curve is
hovered.

#### How the cell's control is swapped

Three places hold the line sample, and nothing else reads it:

- `CurveSampleToggle.scala`, the whole file.
- The stylesheet block in `modules/app/styles/app.css` between the comments
  `Curve sample toggle` and `end of curve sample toggle`.
- The body of `TreeDetailView.curveControl`, which is one call of
  `CurveSampleToggle`.

To put a native checkbox with a marker beside it in its place: rewrite the
body of `curveControl` to return the checkbox and the marker, make the marker
the picker's trigger and remove the `renderSwatchTrigger` call from
`checkCell`, then delete the file and the stylesheet block. The parameters of
`curveControl` are what both controls need, so its callers do not change.

#### Family search

- `CurveKey`: keep. No existing member pairs a node with a column. The
  nearest are the tuple `(GridColumn, LECNodeCurve)`, which holds a curve's
  points, and `seriesIdOf`, which renders the pair as text.
- `curveKeyOf`: keep. It is the inverse of `seriesIdOf`, with the same owner
  and the same separator, and a law test pins the pair. It replaces the
  `NodeId.fromString` call in `parseSelectionStore`, which reads an Inherent
  series id only.
- `GridColumn.position`: keep. `GridColumn.all` holds the order and no member
  gives a column's place in it.
- `checkedCurves` and `shownCurves`: keep. `checkedNodes` gives the nodes
  without their columns, and `requested` adds each column's selection.
- `LecAnnotation.Labels`: generalise. The enum already gives each case a
  signal, a default and a box in the control panel, and `ChartParams` holds
  the set. Its description becomes "a show or hide box of the LEC chart".
- `HoverLink` and `hoveredOnlyOpacity`: keep. `hoverOpacityConditions` shows
  everything while nothing is hovered, which the text must not.
- `CurveSampleToggle`: keep. `FormInputs` holds labelled form inputs, and no
  component draws a toggle button.
- `curveColorMap` replaces `nodeColorMap`, and `hoveredCurves` replaces
  `hoveredCurveId`. Each is the same member with a wider key.

#### ADR alignment

- **ADR-019** (frontend component architecture): compliant.
  `CurveSampleToggle` is an `object` method that owns no `Var`, takes signals
  and reports through a callback (§1, §2, §5). The colour map, the hovered
  cell mark and the picker's open state are derived signals (§4).
- **ADR-037** (constants and closed sets): compliant. The Labels box is a
  case of the existing enum (§1). The three sizes are named constants that
  state their origin (§3). `hover` is an `Option` with no default (§4).
- **ADR-001** and **ADR-018** (refined and nominal types): compliant.
  `CurveKey` holds a `NodeId` and a `GridColumn`, and no signature takes a
  node id as text.
- **ADR-033** (exception boundaries): compliant. `parseSelectionStore` keeps
  its one `JsBoundary.orElse`.
- **ADR-011** (imports): compliant.

#### Terminology impact

None. `docs/user/TERMINOLOGY.md` has no entry on a curve's colour, the card's
cells or the chart's text.

#### Open decisions

None. Four choices in this part are the plan's own and each is reversed by a
small edit: the shade rule (rule 2), a row's name emphasising all of its
node's curves (rule 5), the left border going (rule 6), and the vertical
lines keeping their rule (rule 7).

#### Verification

Tests in `modules/app/src/test/scala/`:

- `app/chart/CurveKeySpec.scala`, new: `curveKeyOf(seriesIdOf(c)) == Some(c)`
  for every column; an Overlay series id and text that is no id give `None`.
- `app/chart/ColorAssignerSpec.scala`, new: the four steps of rule 1's table;
  a node checked under all eight columns takes eight distinct shades of one
  palette; an Inherent curve's shade is its node's; a picked colour wins; a
  picked colour of a curve with no checked box colours nothing.
- `app/chart/VegaSpecSharedSpec.scala`, new: `hoveredOnlyOpacity` gives 0 as
  its last value, and its hidden test reads the Labels signal.
- `app/chart/LecChartParamsSpec.scala`: the defaults gain `Labels`. The
  assertion changes because the set gained a member.
- `app/chart/CompareColorAssignerSpec.scala`: overrides and shades by curve.
- `app/state/CurveGridSpec.scala`: `checkedCurves` and `shownCurves`.
- `app/state/LECChartStateSpec.scala`: the existing colour test, keyed by
  curve with the same palettes expected; a Residual box on a node whose box
  the run checked is purple while its Inherent curve stays green; removing a
  column forgets its picked colours.
- `app/state/ChartHoverBridgeSpec.scala`: the store of several curves, and
  its round trip through `parseSelectionStore`.

Commands, each of which must pass:

```bash
sbt 'commonJVM/test; server/test'
sbt app/test
sbt "serverIt/test"
```

The leaked-state cleanup of the `register-dev` skill runs before
`serverIt/test`. BATS suites C and A run when the part has landed. The
browser checks are in "Part F" of the section below.

### Part G — a curve takes its card's colour, a query's matches are highlighted on demand, and settings are switches

**Status:** approved and implemented on 2026-12-07. Browser checks 40 to 45
are the user's.

Part F's browser checks showed that the three palettes of rule 1 of Part F
could not be read without an explanation. A curve changed colour when its box
was unchecked and checked again, although neither the risk nor the query had
changed. The rulings below answer that on 2026-12-07.

This part is in the `app` module alone. It changes no endpoint and no wire
shape.

#### Rulings

- **MTR-D-29 — a curve's automatic colour is its card's.** Every curve of a
  card takes a shade of the card's palette, whoever checked its box and
  whatever the query matched. This replaces rule 5 of Part C and rule 1 of
  Part F. MTR-D-26 stays: a colour belongs to a curve, and each curve has its
  own colour picker. MTR-D-33 in Part H replaces "a shade of the card's
  palette": a card's palette names a family for each column.
- **MTR-D-30 — the first card starts orange.** The baseline card's palette at
  the start is `PaletteData.Orange`, chosen by the user as a warm family. The
  Design view's tree takes the same family. Aqua takes Orange's place among
  the comparison cards' starting palettes. MTR-D-33 in Part H replaces the
  comparison cards' starting palettes.
- **MTR-D-31 — a query's matches are highlighted on demand.** The chart's
  control panel gains a **Highlight query matches** switch, off at the start.
  While it is on, each chart draws at full strength the curves of the nodes
  its card's last query run matched, and fades the others.
- **MTR-D-32 — a setting that takes effect at once is a switch.** Every
  checkbox that changes a setting immediately becomes an on/off switch. NN/g's
  toggle-switch guidelines give that job to a switch and keep the checkbox for
  a choice a Save or Submit applies. The boxes of the grid stay checkboxes,
  because they select what a column applies and what is drawn. MTR-D-36 in
  Part H replaces this last sentence: the grid holds no checkbox.

#### The rules

1. **A curve's automatic colour** is `ColorAssigner.shade(palette, curve)`,
   where `palette` is the card's. The shade rule is rule 2 of Part F,
   unchanged. A picked colour wins, as rule 3 of Part F states.

   | Step | `Fraud` under Inherent | `Fraud` under Residual |
   |---|---|---|
   | The run matches `Fraud` and checks its Inherent box | orange | no curve |
   | The user checks `Fraud` under Residual | orange | orange, another shade |
   | The user unchecks `Fraud` under Inherent | no curve | the same shade |
   | The user checks `Fraud` under Inherent again | the same shade as in step 1 | the same shade |

2. **The Overlay chart is unchanged.** It already colours a side's curves by
   `shade` of that side's palette. Under rule 1 a card's own chart and its
   side of the Overlay chart give a curve the same colour.
3. **What the highlight fades.** While the switch is on and nothing is
   hovered, a curve whose node is not among its card's matched nodes is drawn
   at `VegaSpecShared.DimmedOpacity`, with its markers and its vertical
   lines. A curve of a matched node is drawn in full, under every column.
4. **Hover wins.** While a curve or a cell is hovered, rule 5 of Part F
   decides what is faded, as it does today.
5. **A chart with no matched curve fades nothing.** Otherwise the switch
   would fade every curve of a card whose query matched nothing drawn.
6. **The switch is disabled while no card draws a matched node's curve.** Its
   hover text then says so.
7. **The switch sets a signal on the live chart** through
   `ChartParams.applyTo`, as the annotation boxes do, so the chart is not
   rebuilt. Which series are matched is part of the spec. A change of a
   card's matched and drawn nodes therefore rebuilds that card's spec, as a
   change of a colour does today.
8. **The yellow Inherent cell is unchanged.** It marks a match whether or not
   its box is checked.
9. **The switches of MTR-D-32** are these, and no other control changes:

   | Control | Where |
   |---|---|
   | The seven annotation boxes, and the new switch | `LecChartControls` |
   | **Pin curves**, on every card | `AnalyzeView.renderPinCurves` |
   | The instant-validation box of the query pane | `AnalyzeView` |
   | **Show preview** on the leaf form | `RiskLeafFormView` |

   A switch is a native checkbox with `role="switch"`, so the keyboard and a
   screen reader treat it as one. The stylesheet draws the track and the
   thumb.
10. **`checkedByRun` keeps its job.** A run still unchecks the boxes the
    previous run checked. It no longer affects a colour.

The plan's own choice, reversed by a small edit: the shade rule stays a
function of the node and the column. A shade given by the order of checking
was considered and not taken, because a curve's colour would then depend on
the order of clicks and differ between a card and its mirror.

#### Signatures

`modules/app/src/main/scala/app/chart/PaletteData.scala`:

```scala
/** The family a card starts with where nothing else assigns one: the first
  * card of the Analyze view, and the Design view's tree. Chosen by this
  * project. */
val Default: Vector[HexColor] = Orange
```

The header comment's three roles for Green, Aqua and Purple go.

`modules/app/src/main/scala/app/chart/ColorAssigner.scala`:

```scala
/** @param checked   Every curve the card holds a checked box for
  * @param palette   The card's palette
  * @param overrides Picked colours, applied over the automatic ones
  * @return Map from curve to HexColor for every curve in `checked` */
def assign(
  checked:   Set[CurveKey],
  palette:   Vector[HexColor],
  overrides: Map[CurveKey, HexColor]
): Map[CurveKey, HexColor]
```

`paletteOf` goes. `shade` and `pairWithColors` keep their signatures.

`modules/app/src/main/scala/app/chart/LecChartParams.scala`:

```scala
enum LecAnnotation(val signalName: String, val label: String, val defaultOn: Boolean):
  // the seven existing cases, then
  case Matches extends LecAnnotation("highlightMatches", "Highlight query matches", false)
```

`signalName` is a Vega signal name, a contract with the spec that declares
it. `label` is the text beside the switch. The enum's description becomes "an
on/off control of the LEC chart".

`modules/app/src/main/scala/app/chart/VegaSpecShared.scala`:

```scala
/** The param holding the ids of the series the matches highlight keeps at
  * full strength. A name of this project's, shared by the spec that declares
  * the param and the expressions that read it. */
val MatchedSeriesParam: String = "matchedSeries"

/** Expr: the matches highlight fades this row. It is on, the chart draws a
  * matched series, and this row's series is not one. */
val fadedByHighlightTest: String

/** Expr: nothing is hovered, and the matches highlight does not fade this
  * row. */
def restingTest(hoverParam: String): String
```

`hoverOpacityConditions` keeps its signature. Its last condition reads
`restingTest` in place of `hoverStoreEmptyTest`. Its two callers are the LEC
chart's marker layer and `verticalRuleLayers` with a `HoverLink`, and both
are in a spec that declares the two names. `indexof` and `length` are
functions of Vega's expression language. The three `String`s are Vega
expressions and a Vega param name, which Vega holds as text.

`modules/app/src/main/scala/app/chart/LECSpecBuilder.scala`:

```scala
final case class ChartSeries(
  curve: LECNodeCurve, column: GridColumn, colour: HexColor,
  seriesId: String, label: String, origin: Option[String],
  matched: Boolean
)

def build(
  curves: Vector[(LECNodeCurve, GridColumn, HexColor)],
  matched: Set[NodeId],
  origin: Option[String],
  width: Int = VegaSpecShared.DefaultChartWidth,
  height: Int = DefaultHeight,
  pinned: Option[PinnedAxes],
  responsive: Boolean = false,
  zoomable: Boolean = false
): js.Dynamic
```

`matched` holds the nodes whose curves the highlight keeps in full.
`buildSpec` declares `MatchedSeriesParam` with the ids of the series whose
`matched` is true, and the line layer's opacity reads `restingTest`. The
series ids are values of the param, and no id is written into an expression.

`modules/app/src/main/scala/app/chart/CompareColorAssigner.scala`:
`OverlaySide` gains `matched: Set[NodeId]` after `visible`, and
`pairForOverlay` sets each series' `matched` from it.

`modules/app/src/main/scala/app/state/LECChartState.scala`:

```scala
/** The nodes the card's last query run matched that hold a checked box. */
val matchedDrawn: Signal[Set[NodeId]]
```

`curveColorMap` reads the grid, the picked colours, the preview and the
card's palette, and no longer the matches. `chartInputs` passes `matchedDrawn`
to `LECSpecBuilder.series`. `queryColoured` goes.

`modules/app/src/main/scala/app/state/CompareState.scala`:

```scala
val slotDefaultPalettes: Vector[Vector[HexColor]] = Vector(
  PaletteData.Purple, PaletteData.Aqua, PaletteData.Green,
  PaletteData.Yellow, PaletteData.Red, PaletteData.Pink, PaletteData.Emerald
)
val baselinePalette: Var[Vector[HexColor]] = Var(PaletteData.Default)
```

`modules/app/src/main/scala/app/Main.scala`: the Design view's tree takes
`userPalette = Val(PaletteData.Default)`.

`modules/app/src/main/scala/app/components/Switch.scala`, new:

```scala
/** An on/off setting that takes effect at once: a native checkbox with the
  * switch role, drawn as a track and a thumb, with `text` beside it. A click
  * reports the state wanted. Owns no state. */
object Switch:
  def apply(
    text:     String,
    on:       Signal[Boolean],
    disabled: Signal[Boolean],
    tooltip:  Signal[String],
    onSet:    Boolean => Unit
  ): HtmlElement
```

`text` is a label of the view that calls it, and `tooltip` is a sentence of
`NoticeMessages`. No type holds a sentence.

`modules/app/src/main/scala/app/components/LecChartControls.scala`:

```scala
def apply(
  params: Signal[ChartParams],
  matchesDrawn: Signal[Boolean],
  onSetInterpolation: Interpolation => Unit,
  onToggle: LecAnnotation => Unit
): HtmlElement
```

Each case of `LecAnnotation` is drawn with `Switch`. The `Matches` switch is
disabled while `matchesDrawn` is false.

`modules/app/src/main/scala/app/views/NoticeMessages.scala`:

```scala
/** The Highlight query matches switch while no card draws a matched node's curve. */
val NoMatchesDrawn: String = "No drawn curve belongs to a node the last query run matched."
```

`modules/app/src/main/scala/app/views/AnalyzeView.scala`: `SlotOverlayInput`
gains `matched: Set[NodeId]` after `visible`, the tuple of `slotPanelInputs`
gains the same set, and `panelSpec` gains `matched: Set[NodeId]`. The view
derives `matchesDrawn` from every card's `matchedDrawn` and passes it to
`LecChartControls`. `renderPinCurves` and the instant-validation box are
built with `Switch`. The reset of the baseline's palette sets
`PaletteData.Default`.

`modules/app/src/main/scala/app/views/RiskLeafFormView.scala`: **Show
preview** is built with `Switch`.

`modules/app/styles/app.css`: one block between the comments `Switch` and
`end of switch`. The checkbox rules of `.form-preview-toggle` go, and the
class keeps its layout rules.

#### Family search

- `LecAnnotation.Matches`: generalise. The enum already gives each case a
  signal, a default and a control in the panel, and `ChartParams` holds the
  set, so the switch needs no state of its own.
- `PaletteData.Default`: replace. Three sites write `PaletteData.Aqua` as a
  starting family: `CompareState.baselinePalette`, the palette reset in
  `AnalyzeView`, and the Design view's tree in `Main`.
- `Switch`: keep. `CurveSampleToggle` is a button that draws a line sample,
  `FormInputs` holds labelled form inputs, and `renderSlidingToggle` chooses
  among the cases of an enum. No component draws an on/off control.
- `matchedDrawn`: keep. It takes the place of `queryColoured`, which also
  held the boxes a run checked.
- `ChartSeries.matched`, `OverlaySide.matched` and
  `SlotOverlayInput.matched`: keep. No member says whether a series' node is
  matched.
- `MatchedSeriesParam`, `fadedByHighlightTest` and `restingTest`: keep.
  `hoverStoreEmptyTest` is the nearest, and it knows nothing of the matches.
- `NoticeMessages.NoMatchesDrawn`: keep. No sentence says this.

#### ADR alignment

- **ADR-019** (frontend component architecture): compliant. `Switch` and
  `LecChartControls` are `object` methods that own no `Var`, take signals and
  report through callbacks (§1, §2, §5). `matchedDrawn` and `matchesDrawn`
  are derived signals (§4).
- **ADR-037** (constants and closed sets): compliant. The switch is a case of
  the existing enum (§1). `PaletteData.Default` and `MatchedSeriesParam` are
  named constants that state their origin (§3). The hover text is a named
  sentence (§5). No signature gains a default (§4).
- **ADR-033** (exception boundaries): compliant. The new signal is set by the
  loop in `ChartParams.applyTo`, inside its existing `JsBoundary.orElse`.
- **ADR-029** (injection defence): compliant. No text a user typed enters a
  Vega expression. The matched series ids are values of a param.
- **ADR-001** and **ADR-018**: compliant. The matched nodes are `NodeId`s up
  to the spec builder.
- **ADR-011** (imports): compliant.

#### Terminology impact

None. `docs/user/TERMINOLOGY.md` has no entry on a curve's colour or on the
chart's controls.

#### Documents that describe this

- `docs/user/UI-GUIDE.md` states MTR-D-29 to MTR-D-31. It gains the
  switch's name and place, and "switch" for the controls of MTR-D-32.
- `docs/user/GUIDED-TOUR.md`, step 11: the **Labels** box and
  **Pin curves** are switches.
- This plan: rule 5 and the worked example of Part C, rule 1 of Part F, and
  browser checks 33 and 34 state the three palettes. They are swept when this
  part lands.

#### Open decisions

None.

#### Verification

Tests in `modules/app/src/test/scala/`:

- `app/chart/ColorAssignerSpec.scala`: the four steps of rule 1's table give
  shades of the card's palette, and the Residual shade is the same in steps
  2 to 4. The four tests of the green and purple palettes go with the rule
  they pinned. The shade and picked-colour tests stay.
- `app/chart/VegaSpecSharedSpec.scala`: `fadedByHighlightTest` reads the
  `Matches` signal and `MatchedSeriesParam`; the last condition of
  `hoverOpacityConditions` is `restingTest`.
- `app/chart/LECSpecBuilderSpec.scala`, new: a spec built with one matched
  node declares `MatchedSeriesParam` holding that node's series ids under
  every column drawn, and declares the `Matches` signal as false; a spec
  built with no matched node declares the param empty.
- `app/chart/LecChartParamsSpec.scala`: `Matches` is not among the defaults,
  and `applyTo` sets its signal.
- `app/chart/CompareColorAssignerSpec.scala`: a side's matched nodes mark its
  series and no other side's.
- `app/state/LECChartStateSpec.scala`: the colour map does not change when
  the matches change; `matchedDrawn` holds a match only while its box is
  checked. The two colour tests that expect green and purple change to the
  card's palette, because the rule they pinned is replaced.
- `app/state/CompareStateSpec.scala`: the baseline starts with
  `PaletteData.Default`, and no comparison card starts with it.

`Switch` holds no logic of its own and has no test. Browser checks 40 to 45
cover it.

Commands, each of which must pass:

```bash
sbt 'commonJVM/test; server/test'
sbt app/test
sbt "serverIt/test"
```

The leaked-state cleanup of the `register-dev` skill runs before
`serverIt/test`. BATS suites C and A run when the part has landed. The
browser checks are in "Part G" of the section below.

---

### Part H — a card has a colour family per column, every cell control is the line sample, the scenario is chosen before the tree, and the chart's switches start off

**Status:** approved and implemented on 2026-12-08. Browser checks 46 to 55
are the user's.

The user looked at Part G in the browser on 2026-12-08 and ruled the changes
below, on a comparison page that showed each one. This part is in the `app`
module alone. It changes no endpoint and no wire shape.

#### Rulings

- **MTR-D-33 — a card has a colour family for each column, and the view holds
  three cards.** A card's palette names eight families, one for each column
  it can hold. No family is used twice on one card. Across cards, no family
  is used twice among Inherent, Residual, A and B, and the families of C to F
  may repeat another card's:

  | Card | Inherent | Residual | A | B | C | D | E | F |
  |---|---|---|---|---|---|---|---|---|
  | First | Orange | Aqua | Lime | Red | Purple | Green | Blue | Pink |
  | Second | Tangerine | Emerald | Blue | Lemon | Purple | Pink | Lime | Aqua |
  | Third | Purple | Pink | Green | Yellow | Aqua | Tangerine | Blue | Red |

  This replaces MTR-D-29's "a shade of the card's palette" and the comparison
  cards' starting palettes of MTR-D-30. The first card still starts orange.
  The view held up to eight cards, and now holds three.
- **MTR-D-34 — a curve takes one of a family's four lightest shades.** The
  four darkest are not used for an automatic colour, because they read as
  brown or black on the dark theme.
- **MTR-D-35 — four families are added: Lime, Tangerine, Blue and Lemon.**
  Twelve families are needed and the app had eight. The hex values are in
  the signatures. They were chosen on the comparison page to run light to
  dark in the steps the other families use. Green and Yellow stay, and stand
  on the third card, away from Emerald and Orange.
- **MTR-D-36 — every control in a card's table is the line-sample control.**
  A mitigation row's cell under a column the user added holds the control a
  node row's cell holds. A mitigation row's cells under Inherent and Residual
  are empty. The grid holds no checkbox. This replaces the last sentence of
  MTR-D-32, and Part B's "Residual applies everything, and its boxes are
  checked and fixed". MTR-D-48 replaces this ruling for mitigation rows,
  which hold a checkbox.
- **MTR-D-37 — a node cell's swatch is shown at all times.** While the
  cell's curve is not drawn the swatch is an empty square with an unchecked
  control's frame, and a click on it does nothing. While the curve is drawn
  the square is filled with the curve's colour and opens the colour picker.
  The control and the swatch are one unit, 12 pixels apart, and the unit's
  middle stands under the middle of the column's title.
- **MTR-D-38 — a control's hover text says what a click does.** The texts
  are in the signatures of `NoticeMessages`.
- **MTR-D-39 — the scenario is chosen before the tree, with one control in
  both views.** A scenario is a branch of the whole workspace (ADR-007), and
  a tree list is the list of one branch, so the scenario comes first. Every
  Analyze card shows the scenario control and then the tree select. The
  scenario control is the Design view's dropdown, without its management
  actions. A comparison card's tree select is disabled until its scenario is
  chosen. This replaces the section "The select order" at the top of this
  plan.
- **MTR-D-40 — the chart's switches start off.** All eight. This replaces
  "checked at the start" in MTR-D-28.
- **MTR-D-41 — the hovered curve's name is drawn above it.**

#### The rules

1. **A curve's automatic colour.** The family is the one the card's palette
   names for the curve's column. The node's hash picks one of the family's
   four lightest shades. A picked colour wins, as before.
2. **A node's curves never share a colour.** Each column of a card has its
   own family, so the column's position no longer moves the shade on.
3. **A card's swatch** in its header, and in the title of its Side by side
   panel, is the Inherent family's mid shade. The palette picker shows each
   palette as two swatches in one framed box, its Inherent and its Residual
   family, with the palette's name. The card's own box stands at the right
   end of its picker row.
4. **A mitigation row's control** is drawn in the mid shade of its column's
   family while the mitigation applies. A Mitigations line whose mitigation
   applies at only some of its nodes shows the control at half strength with
   a dashed frame, and a click applies the mitigation everywhere, as
   `SelectionEdit.toggleWhole` does today. MTR-D-48 replaces this rule: the
   control is a checkbox with no colour from the palette, and the
   Mitigations line shows the checkbox's mixed state.
5. **A mitigation row holds the swatch's place and shows nothing in it.** No
   curve is drawn for a mitigation row, so no colour appears there. The
   place is held so that its control stands under the node rows' controls.
6. **A comparison card's scenario cannot be set back to "not chosen".** The
   card's remove button removes the card. The select it replaces offered an
   empty option.
7. **The scenario menu is positioned in the viewport**, as the palette
   picker's popover is, because a card clips what overflows it.
8. **The name of the hovered curve** is the series label the legend shows.
   It is drawn in the curve's colour, to the right of and above an anchor
   on the curve. The anchor lies in one of two bands of the probability
   axis, measured from its foot: from 55% to 80%, or at most 20%. The
   quantile and AAL labels fill the band from about a third to a half of the
   axis, and the no-loss rows its top tenth. So a name in either band clears
   them, whichever labels are shown. A curve starting at or above 55% of the
   axis is anchored where it falls to 80%, and a lower curve where it falls
   to 20%. A curve already below its band's top is anchored at its first
   point, and one that never falls to it at its last point. The 55%, 80% and
   20% are chosen by this project, and were checked by rendering a 250-pixel
   chart with every label shown.
9. **The probability axis's top is computed in one place.**
   `PinnedAxes.probabilityCeiling` gives it, both for the pinned extents of
   the side-by-side panels and for an unpinned chart.

The plan's own choices, each reversed by a small edit:

- **The name does not follow the Labels switch.** That switch now starts
  off, and the name would otherwise not appear.

#### Signatures

`modules/app/src/main/scala/app/chart/PaletteData.scala`. `Default` goes.
`namedFamilies` gains `"lime"`, `"tangerine"`, `"blue"` and `"lemon"` after
its eight entries, so the colour picker's grid gains four rows.

```scala
/** A yellow-green. Chosen by this project. */
val Lime: Vector[HexColor] = Vector(
  "#d9f99d", "#bef264", "#a3e635", "#84cc16",
  "#65a30d", "#4d7c0f", "#3f6212", "#2c4a0e"
).map(hex)

/** A red-orange. Chosen by this project. */
val Tangerine: Vector[HexColor] = Vector(
  "#fed7aa", "#fdba74", "#fb923c", "#f97316",
  "#ea580c", "#c2410c", "#9a3412", "#7c2d12"
).map(hex)

/** Chosen by this project. */
val Blue: Vector[HexColor] = Vector(
  "#bfdbfe", "#93c5fd", "#60a5fa", "#3b82f6",
  "#2563eb", "#1d4ed8", "#1e3a8a", "#172554"
).map(hex)

/** A green-yellow. Chosen by this project. */
val Lemon: Vector[HexColor] = Vector(
  "#fdfd96", "#f9f871", "#f4f142", "#e9e100",
  "#c9c200", "#a39d00", "#6f6b0a", "#4d4a0b"
).map(hex)

/** How many of a family's shades, from the lightest, a curve can take.
  * Chosen by this project: the darker four are hard to see on the dark theme. */
val CurveShadeCount: Int = 4

/** The shades of `family` a curve can take. */
def curveShades(family: Vector[HexColor]): Vector[HexColor]

/** A card's colours: the family of its Inherent curves, the family of its
  * Residual curves, and the families of the columns the user adds, in the
  * order of `UserColumn`. `label` is the hover text of the palette's picker
  * cell. */
enum CardPalette(
  val label:    String,
  val inherent: Vector[HexColor],
  val residual: Vector[HexColor],
  val user:     Vector[Vector[HexColor]]
):
  case OrangeAqua extends CardPalette(
    "Orange and Aqua", PaletteData.Orange, PaletteData.Aqua,
    Vector(PaletteData.Lime, PaletteData.Red, PaletteData.Purple, PaletteData.Green, PaletteData.Blue, PaletteData.Pink))
  case TangerineEmerald extends CardPalette(
    "Tangerine and Emerald", PaletteData.Tangerine, PaletteData.Emerald,
    Vector(PaletteData.Blue, PaletteData.Lemon, PaletteData.Purple, PaletteData.Pink, PaletteData.Lime, PaletteData.Aqua))
  case PurplePink extends CardPalette(
    "Purple and Pink", PaletteData.Purple, PaletteData.Pink,
    Vector(PaletteData.Green, PaletteData.Yellow, PaletteData.Aqua, PaletteData.Tangerine, PaletteData.Blue, PaletteData.Red))

object CardPalette:
  /** The palette of the first Analyze card and of the Design view's tree. */
  val Default: CardPalette = OrangeAqua

  /** The family `column`'s curves take. */
  def familyOf(palette: CardPalette, column: GridColumn): Vector[HexColor]

  /** The colour that stands for the card where one colour is needed. */
  def swatch(palette: CardPalette): HexColor

  /** The colour of a mitigation row's control under `column`. */
  def columnAccent(palette: CardPalette, column: GridColumn): HexColor
```

`label` is a `String` because it is display text set as a DOM `title`.

`modules/app/src/main/scala/app/chart/ColorAssigner.scala`:

```scala
def shade(palette: CardPalette, curve: CurveKey): HexColor

def assign(
  checked:   Set[CurveKey],
  palette:   CardPalette,
  overrides: Map[CurveKey, HexColor]
): Map[CurveKey, HexColor]
```

The palette's type changes from `Vector[HexColor]` to `CardPalette` in each
of these, and nothing else in them changes:

- `CompareColorAssigner.OverlaySide.palette`
- `LECChartState`'s and `TreeViewState`'s `userPalette: Signal[CardPalette]`
- `CompareSlotState(val defaultPalette: CardPalette)` and its
  `palette: Var[CardPalette]`
- `CompareState.baselinePalette: Var[CardPalette]`, starting with
  `CardPalette.Default`
- `AnalyzeView`'s `SlotInput.palette` and `activePalette`
- `Main.scala`, which passes `Val(CardPalette.Default)` for the Design view

`modules/app/src/main/scala/app/state/CompareState.scala`:

```scala
/** Cards on screen at most: one per palette. */
val MaxBranches: Int = CardPalette.values.length

/** The starting palette of each comparison card, in pool order. */
val slotDefaultPalettes: Vector[CardPalette] =
  Vector(CardPalette.TangerineEmerald, CardPalette.PurplePink)
```

`modules/app/src/main/scala/app/components/SlotPalettePicker.scala`:

```scala
def apply(
  current:  Signal[CardPalette],
  onSelect: CardPalette => Unit,
  onReset:  () => Unit
): HtmlElement

/** The CSS background of a pair's cell: its two swatches as two halves. */
private[components] def pairBackground(palette: CardPalette): String
```

`modules/app/src/main/scala/app/components/Popover.scala`, new. It holds the
positioning and the closing that `SlotPalettePicker` writes out today, and
the scenario menu uses the same.

```scala
object Popover:
  /** Viewport coordinates for a popover opened under `trigger`: its left edge,
    * kept on screen for a popover `widthPx` wide, and its top. */
  def anchorBelow(trigger: dom.Element, widthPx: Double): (Double, Double)

  /** Closes `open` on a click anywhere in the document and on any scroll. The
    * flag is sampled with the event, so an unchanged flag is not written. */
  def dismissal(open: Var[Boolean]): List[Modifier[HtmlElement]]
```

`widthPx` is a `Double` because it enters arithmetic with the DOM's own
`Double` coordinates, and the app has no type for a pixel length.

`modules/app/src/main/scala/app/components/BranchBar.scala`. `toolbar` keeps
its signature and builds its button and menu through `dropdown`.

```scala
/** The text of the scenario button while no scenario is chosen. */
val ChooseScenario: String = "Choose a scenario"

/** The scenario button's text: the chosen branch, or `ChooseScenario`. */
def triggerText(current: Option[BranchChoice]): String

/** The scenario dropdown of both views: a button showing `text`, and under
  * it `menu` while `open`. The menu is positioned in the viewport. */
def dropdown(text: Signal[String], open: Var[Boolean], menu: Signal[HtmlElement]): HtmlElement

/** A menu of main and every scenario, with no management action. */
def pickMenu(
  scenarios: Signal[List[ScenarioSummaryResponse]],
  current:   Signal[Option[BranchChoice]],
  onPick:    BranchChoice => Unit
): Signal[HtmlElement]

/** A card's scenario control: `dropdown` over `pickMenu`. It refreshes the
  * scenario list when mounted. */
def picker(
  scenarioState: ScenarioState,
  current:       Signal[Option[BranchChoice]],
  open:          Var[Boolean],
  onPick:        BranchChoice => Unit
): HtmlElement
```

The `<select>` form of `picker`, `branchOptionEntries`, `branchOptionValue`,
`parseBranchOptionValue` and `mainSentinel` have no call site after this
part and go. `text` is a `String` because it is a DOM text node.

`modules/app/src/main/scala/app/views/AnalyzeView.scala`. The baseline head
passes `BranchBar.picker(scenarioState, activeBranch.map(Some(_)), open,
scenarioState.switchTo)`. `renderBranchPicker` places
`BranchBar.picker(scenarioState, <the slot's branch>, open, <set the slot's
target>)` before the `compare-tree-select`. Each head owns its `open` flag.
`parseBranch`, `NothingChosen` as a branch value, `NoBranchOption` and
`optionEntries` go.

`modules/app/src/main/scala/app/views/TreeListView.scala`: both layouts place
`leadingControl` before the tree select.

`modules/app/src/main/scala/app/components/CurveSampleToggle.scala`:

```scala
def apply(
  column:   GridColumn,
  on:       Signal[Boolean],
  partial:  Signal[Boolean],
  colour:   Signal[Option[HexColor]],
  disabled: Signal[Boolean],
  tooltip:  Signal[String],
  onSet:    Boolean => Unit
): HtmlElement
```

`partial` adds the class `curve-sample--partial` and sets `aria-pressed` to
`mixed`.

`modules/app/src/main/scala/app/views/NoticeMessages.scala`:

```scala
val ShowInherent: String = "Show the risk without mitigations"
val ShowResidual: String = "Show the total mitigation effect"
val AppliedAtSome: String = "Applied at some of its nodes. Click to apply it everywhere."

def showSelected(node: SafeName.SafeName): String =
  s"Show the combined effect of ${node.value}'s selected mitigations"
def applyEverywhere(mitigation: SafeName.SafeName): String =
  s"Apply ${mitigation.value} wherever it is scoped, in this column"
def applyAt(mitigation: SafeName.SafeName, node: SafeName.SafeName): String =
  s"Apply ${mitigation.value} at ${node.value}, in this column"
```

`modules/app/src/main/scala/app/views/TreeDetailView.scala`. `fixedBox`,
`editBox`, `ResidualTooltip`, `residualNote` and the `--grid-accent` style
go.

```scala
/** A node cell's hover text. */
private[views] def nodeCellNote(
  column: GridColumn, node: SafeName.SafeName, matched: Boolean, reached: Boolean
): String

/** A mitigation row's control under a user column. */
private def mitigationControl(
  column: GridColumn, toggle: Signal[MitigationToggle], tooltip: Signal[String],
  onToggle: () => Unit, view: NodeView
): HtmlElement

private def checkCell(column: GridColumn, node: RiskNode, view: NodeView): HtmlElement
private def wholeScopeCell(column: GridColumn, mitigation: Mitigation, view: NodeView): HtmlElement
private def atNodeCell(
  column: GridColumn, mitigation: Mitigation, node: RiskNode, scope: Set[NodeId], view: NodeView
): HtmlElement
private def mitigationRow(
  node: RiskNode, mitigation: Mitigation, view: NodeView, depth: Int, shown: Signal[Boolean]
): HtmlElement
```

`nodeCellNote` gives, by column: under Inherent, `MatchedByQuery` where
`matched` and `ShowInherent` otherwise; under Residual,
`ResidualEqualsInherent` where not `reached` and `ShowResidual` otherwise;
under a user column, `showSelected(node)`. `reached` is whether
`MitigationReadout.badgeAt` gives the node a badge.

`modules/app/src/main/scala/app/chart/LecChartParams.scala`:

```scala
enum LecAnnotation(val signalName: String, val label: String):
```

`defaultOn` and `LecAnnotation.defaults` go. `ChartParams.default` holds
`Set.empty`, and `LECSpecBuilder` declares every switch signal as `false`.

`modules/app/src/main/scala/app/chart/VegaSpecShared.scala`:

```scala
/** The opacity of a mark drawn for the hovered series only, whatever the
  * switches say: full for the hovered series, none otherwise. */
def hoveredSeriesOpacity(selection: String): js.Dynamic
```

`modules/app/src/main/scala/app/chart/LECSpecBuilder.scala`:

```scala
/** The two heights a curve's name is placed between, as shares of the
  * probability axis from its foot, and the top of the band below them. */
private val NameUpperBandTop: Double    = 0.8
private val NameUpperBandBottom: Double = 0.55
private val NameLowerBandTop: Double    = 0.2

/** How far right of and above its point a curve's name is drawn, in pixels.
  * Chosen by this project. */
private val NameOffset: Int = 6

/** The point of `points` a curve's name is drawn at, as (loss, exceedance),
  * on a probability axis reaching `ceiling`, by rule 8. `None` for a curve
  * with no point. */
private[chart] def nameAnchor(points: Vector[LECPoint], ceiling: Double): Option[(Double, Double)]

/** One text mark per series, at its curve's `nameAnchor`, drawn while the
  * series is hovered. */
private def nameLayer(series: Vector[ChartSeries], ceiling: Double): js.Dynamic

// in object PinnedAxes:
/** The top of the probability axis over `curves`: `Headroom` above the
  * largest starting exceedance, capped at 1.0, and 1.0 with no point. */
def probabilityCeiling(curves: Iterable[LECNodeCurve]): Double
```

`PinnedAxes.fromCurves` reads its probability top from
`probabilityCeiling`, and `buildSpec` takes
`pinned.fold(PinnedAxes.probabilityCeiling(ordered.map(_.curve)))(_.probabilityMax)`.
The anchor is a pair of `Double`s because it is a position on the chart's
two continuous axes: an interpolated loss is not a whole number of
millions, so `LECPoint`, whose loss is a `Long`, cannot hold it.

`modules/app/styles/app.css`: `.tree-grid-box`, `--grid-accent` and
`.tree-grid-cell:hover .node-swatch-trigger` go. `.node-swatch-trigger` is
a framed box 28 pixels square holding a 20 pixel square, 4 pixels from the
control, and visible. `.curve-sample` is a framed box 28 pixels high.
The grid's sticky header row, name column and section rows take offsets of
0. While `.tree-detail-view` holds the grid (`:has(> .tree-grid)`), it has
no top or left padding. The header cells carry 16 pixels of top padding,
and the name cells and section rows carry 24 pixels of left padding, which
was the box's padding on those sides. A sticky offset is measured inside the
scrolling box's padding. With that padding kept, offsets of 0 showed the
scrolled rows in the strip above the header and left of the names. Offsets
of minus the padding hid them, but the header then moved 16 pixels before it
stuck. With the space moved into the cells, the header and the name column
start at the box's edge and never move. The history banner takes that space
as its own margin while the grid is shown.
`.node-swatch-trigger--idle` and `.curve-sample--partial` are new. The
scenario menu takes `position: fixed`. `--lt-control-h` moves to `:root`, and
`.scenario-dropdown-trigger` reads it.

#### Family search

- `CardPalette`: keep. No existing member holds two families. The nearest is
  `namedFamilies: Vector[(String, Vector[HexColor])]`, which names one.
- `CardPalette.familyOf`, `swatch`, `columnAccent`, `curveShades`,
  `CurveShadeCount`: keep. No existing member does these jobs. `swatch` and
  `columnAccent` call the existing `PaletteData.familySwatch`.
- `Lime`, `Tangerine`, `Blue`, `Lemon`: keep. They join the family vectors
  of `PaletteData` under its pattern.
- `Popover.anchorBelow`, `Popover.dismissal`: replace. `SlotPalettePicker`
  writes both out inline today, and it moves to them. `BranchBar.dropdown`
  is the second caller.
- `BranchBar.dropdown`: replace. `toolbar` writes the button and the menu
  inline today, and it moves to `dropdown`.
- `BranchBar.pickMenu`: keep. `renderMenuBody` lists the same branches with
  the management actions between them. Both build their items with the
  existing `menuItem`.
- `BranchBar.triggerText`: generalise. `branchLabel(choice)` gives the text
  for a chosen branch, and `triggerText` calls it for `Some`.
- `CurveSampleToggle`'s `partial`: keep. It carries the third state
  `editBox(on, partial, …)` carried, which this part removes.
- `mitigationControl`: keep. It replaces `editBox`, and calls
  `CurveSampleToggle`.
- `nodeCellNote`: replace. `checkCell` computes the note inline today, with
  `residualNote` for one column.
- The `NoticeMessages` members: keep. No existing sentence says these.
- `hoveredSeriesOpacity`: keep. The nearest is `hoveredOnlyOpacity`, which
  also follows the Labels switch.
- `nameLayer`, `NameOffset`: keep. No layer draws a series' name.
- `nameAnchor`, `NameUpperBandTop`, `NameUpperBandBottom`,
  `NameLowerBandTop`: keep. No existing member finds where a curve falls to
  a level.
- `probabilityCeiling`: replace. `PinnedAxes.fromCurves` and
  `LECSpecBuilder.buildSpec` each wrote the axis-top rule out, and both
  call it.

#### Structure check

- No action (none): `nameAnchor` is a lookup with one interpolation step. It
  is total: an empty curve gives `None`, and a curve that never falls to its
  level gives its last point.
- No action (none): `nameLayer` builds zero or one row per series.
- No action (holds, aggregation): `probabilityCeiling` takes the largest
  starting exceedance, and the largest does not depend on order or grouping.
  The empty input has a stated answer, 1.0. Tested with the empty input and
  with equal starts.

#### ADR alignment

- ADR-019 (frontend components): compliant. `Popover`, `BranchBar.dropdown`
  and `picker` own no state and take their `open` flag from the caller.
  Each new value read for rendering is a signal.
- ADR-037 (constants and closed sets): compliant. The four pairs are an
  `enum`. Each new constant is named and says where its value comes from.
- ADR-001 and ADR-018: compliant. The sentence templates take
  `SafeName.SafeName`, and no identifier is unwrapped outside a DOM write.
- ADR-011: compliant.
- ADR-007 (scenarios): compliant. MTR-D-39 follows its definition of a
  scenario as a branch of the workspace.
- ADR-033: not touched. No catch is added.

#### Terminology impact

None. `docs/user/TERMINOLOGY.md` has no entry for a palette, a scenario
control or a switch, and no entry's meaning changes.

#### Documents that describe this

- `docs/user/UI-GUIDE.md`: "Curve colours" states the pair, the four
  pairs and the swatch. "Switches" names every setting that is a switch.
  The highlight example's colours follow.
- `docs/user/GUIDED-TOUR.md`, step 11: the boxes of the mitigation
  rows are controls, and the scenario is picked before the tree.
- This plan: MTR-D-28, MTR-D-29, MTR-D-30, MTR-D-32, Part B's column rule
  and "The select order" each gain a line naming the ruling of this part
  that replaces them.

#### Open decisions

None.

#### Verification

Tests in `modules/app/src/test/scala/`:

- `app/chart/ColorAssignerSpec.scala`: a curve takes a shade of the family
  its column has, for every column; every shade is among the family's four
  lightest; no palette names a family twice, and no family appears twice
  among the palettes' Inherent, Residual, A and B; a picked colour wins. The tests of
  the eight-shade rule go with the rule they pinned.
- `app/chart/CompareColorAssignerSpec.scala`: each side's curves take its
  own palette.
- `app/state/CompareStateSpec.scala`: `MaxBranches` is three; the baseline
  starts with `CardPalette.Default`; the two comparison cards start with the
  other two palettes, in order.
- `app/state/LECChartStateSpec.scala`: the colour map follows the palette.
- `app/chart/LecChartParamsSpec.scala`: the default holds no switch.
- `app/chart/LECSpecBuilderSpec.scala`: every switch signal is declared
  `false`; the spec holds one name row per series, at its anchor;
  `nameAnchor`, one test per case of rule 8, a test that the bands are
  shares of the axis, and a test that an empty curve has no anchor; a series
  with no point has no row among the others; `probabilityCeiling` with
  unequal starts, equal starts and no point; the unpinned spec's axis top
  equals the pinned extents' top.
- `app/chart/VegaSpecSharedSpec.scala`: `hoveredSeriesOpacity` names the
  selection and no switch signal.
- `app/components/BranchBarSpec.scala`: `triggerText` gives
  `ChooseScenario` for no branch, and the branch's label otherwise.
- `app/views/TreeDetailViewSpec.scala`: `nodeCellNote`, one test per case of
  its rule. The tests of `residualNote` move to it.

Commands, each of which must pass:

```bash
sbt 'commonJVM/test; server/test'
sbt app/test
sbt "serverIt/test"
```

The leaked-state cleanup of the `register-dev` skill runs before
`serverIt/test`. BATS suites C and A run when the part has landed. The
browser checks are in "Part H" of the section below.

Version: PATCH on landing.

---

## The demo specs follow the scripts

Two integration specs run the queries of the two demo scripts against a live
server. `DemoSimpleScriptSpec` follows `examples/demo-simple-curl.sh`, and
`DemoEnterpriseScriptSpec` follows `examples/demo-enterprise-curl.sh`. The
scripts changed and the specs did not, so each spec now runs a set of queries
that differs from its script's. The specs are brought to the scripts' set.

`DemoSimpleScriptSpec` loses the two queries the script no longer runs:

```
Q[>=]^{2/3} x (portfolio(x), exists y . (child_of(y, x) /\ gt_loss(p95(y, "inherent"), 1000000)))
Q[>=]^{1/2} x (portfolio(x), forall y . (child_of(y, x) ==> gt_loss(p95(y, "inherent"), 1000000)))
```

and gains the four queries the script runs and the spec does not:

```
Q[>=]^{2/3} x (portfolio(x), exists y . (child_of(y, x) /\ gt_loss(p95(y, "inherent"), 500000)))
Q[>=]^{1/2} x (portfolio(x), forall y . (child_of(y, x) ==> gt_loss(p95(y, "inherent"), 500000)))
Q[>=]^{3/4} x (portfolio(x), gt_loss(p95(x, "inherent"), 2000000))
Q[>=]^{3/4}[0] x (portfolio(x), gt_loss(p95(x, "inherent"), 2000000))
```

`DemoEnterpriseScriptSpec` loses the six queries the script no longer runs:

```
Q[>=]^{3/4} x (leaf(x), gt_loss(p95(x, "inherent"), 1000000))
Q[~]^{1/2} x (leaf(x), gt_loss(p95(x, "inherent"), 5000000))
Q[~]^{1/5} x (leaf(x), gt_loss(p95(x, "inherent"), 5000000))
Q[>=]^{9/10} x (portfolio(x), exists y . (child_of(y, x) /\ gt_loss(p95(y, "inherent"), 5000000)))
Q[~]^{3/4} x (portfolio(x), exists y . (child_of(y, x) /\ gt_loss(p95(y, "inherent"), 5000000)))
Q[>=]^{2/3} x (leaf_descendant_of(x, node_named("Technology and Cyber")), gt_loss(p95(x, "inherent"), 5000000))
```

and gains the ten queries the script runs and the spec does not. The last one
names the leaf Counterparty Default by its identifier, which the spec reads from
the tree it created:

```
Q[>=]^{1/2} x (leaf(x), gt_loss(p95(x, "inherent"), 1000000))
Q[~]^{1/2} x (leaf(x), gt_loss(p95(x, "inherent"), 8000000))
Q[~]^{1/10} x (leaf(x), gt_loss(p95(x, "inherent"), 8000000))
Q[>=]^{9/10} x (portfolio(x), exists y . (child_of(y, x) /\ gt_loss(p95(y, "inherent"), 8000000)))
Q[~]^{1/2} x (portfolio(x), exists y . (child_of(y, x) /\ gt_loss(p95(y, "inherent"), 8000000)))
Q[>=]^{2/3} x (leaf_descendant_of(x, node_named("Technology and Cyber")), gt_loss(p95(x, "inherent"), 8000000))
Q[>=]^{1/1} x (eq(x, node_named("Ransomware Attack")), gt_loss(p99(x, "inherent"), 10000000))
Q[>=]^{1/2} x (eq(x, node_named("Ransomware Attack")) \/ eq(x, node_named("Data Breach - PII")), gt_loss(p99(x, "inherent"), 5000000))
Q[>=]^{1/2} x (leaf(x) /\ ~eq(x, node_named("Internal Fraud")), gt_loss(p99(x, "inherent"), 1000000))
Q[>=]^{1/1} x (eq(x, node_id("<Counterparty Default's id>")), gt_prob(lec(x, 10000000, "inherent"), 0.01))
```

Each added query asserts the answer the script prints for it: whether it is
satisfied, the proportion, and the range size. The figures are read from a run
of the spec.

The two files are
`modules/server-it/src/test/scala/com/risquanter/register/http/DemoSimpleScriptSpec.scala`
and
`modules/server-it/src/test/scala/com/risquanter/register/http/DemoEnterpriseScriptSpec.scala`.
The inventory names both.

Verification:

```bash
sbt "serverIt/testOnly *DemoSimpleScriptSpec *DemoEnterpriseScriptSpec"
```

Expected: both suites pass.

```bash
tests/bats/check-example-variants.sh
```

Expected: `curl and httpie variants match: simple enterprise mitigations`.

---

## A loss has no unit

`docs/user/TERMINOLOGY.md` 1.3 states that a loss is an amount of money in the
unit its author used, and that the register applies none. Nothing in the
simulation scales a loss. The examples enter whole dollars. The charts and five
comments still read every loss as millions, so a loss of 5 000 000 is drawn on
the axis as `5,000,000M`. This section removes every reading of a loss as
millions.

### The charts

One rule formats a loss everywhere it is drawn: the axis of the curve chart, the
axis of the distribution preview, and the annotation labels of the curve chart.
It abbreviates by magnitude and adds no currency sign.

| Loss | Drawn as |
|---|---|
| 950 | `950` |
| 12 400 | `12K` |
| 2 500 000 | `2.5M` |
| 1 200 000 000 | `1.2B` |

`modules/app/src/main/scala/app/chart/VegaSpecShared.scala`, the axis rule:

```scala
  /** X-axis `labelExpr` shared by all loss axes, so annotation labels and axes
    * never disagree across chart surfaces. A loss carries no unit, so the label
    * abbreviates by magnitude and adds no currency sign. */
  val lossAxisLabelExpr: String =
    "if(datum.value >= 1e9, format(datum.value / 1e9, ',.1~f') + 'B', " +
      "if(datum.value >= 1e6, format(datum.value / 1e6, ',.1~f') + 'M', " +
      "if(datum.value >= 1e3, format(datum.value / 1e3, ',.0f') + 'K', " +
      "format(datum.value, ',.0f'))))"
```

`modules/app/src/main/scala/app/chart/LECSpecBuilder.scala`, the annotation
rule:

```scala
  /** Format a loss value for a static annotation label, with the thresholds and
    * suffixes of `VegaSpecShared.lossAxisLabelExpr`, so the label and the axis
    * never disagree. A loss carries no unit, so no currency sign is added.
    * {{{
    * formatLossValue(2500000.0)   // "2.5M"
    * }}}
    */
  private def formatLossValue(value: Double): String =
    if value >= 1e9 then trimmed(f"${value / 1e9}%,.1f") + "B"
    else if value >= 1e6 then trimmed(f"${value / 1e6}%,.1f") + "M"
    else if value >= 1e3 then f"${value / 1e3}%,.0f" + "K"
    else f"$value%,.0f"

  /** Drops a trailing ".0", as the axis's `~` format does. */
  private def trimmed(formatted: String): String =
    formatted.stripSuffix(".0")
```

Structure: none. `formatLossValue` is a plain function of one number, and the
four arms are range checks, so they stay `if` under the `boyscout` rule.
Family search: keep. The nearest member is `lossAxisLabelExpr`, which is a Vega
expression evaluated in the browser's chart library and cannot be called from
Scala.

### The form

`modules/app/src/main/scala/app/state/FormState.scala`, in `label`:

```scala
    case Quantiles   => "Quantiles (loss)"
```

and in `placeholder`, whose example read each figure as millions:

```scala
    case Quantiles   => "e.g., 50000, 200000, 1000000"
```

### The comments

Each of these comments says a loss is in millions. Each loses that clause and
keeps the rest.

- `modules/server/src/main/scala/com/risquanter/register/simulation/LECGenerator.scala`,
  the object's scaladoc: "Loss values are in millions, so 1L = $1M." is
  deleted.
- `modules/common/src/main/scala/com/risquanter/register/domain/data/iron/OpaqueTypes.scala`:
  "A loss figure in millions: strictly positive and finite." becomes "A loss
  figure: strictly positive and finite."
- `modules/common/src/main/scala/com/risquanter/register/domain/data/iron/ValidationUtil.scala`:
  "a loss figure in millions." becomes "a loss figure."
- `modules/server/src/main/scala/com/risquanter/register/simulation/LognormalHelper.scala`:
  the two `@param` lines lose "in millions".
- `modules/app/src/main/scala/app/chart/LECSpecBuilder.scala`: the scaladoc of
  `formatLossValue` is replaced as above.

### Files

`VegaSpecShared.scala`, `LECSpecBuilder.scala`, `LECGenerator.scala` and
`OpaqueTypes.scala` are on the inventory. `FormState.scala`,
`ValidationUtil.scala` and `LognormalHelper.scala` are added to it.

### Verification

```bash
sbt 'commonJVM/test; server/test; app/test'
```

Expected: all three pass.

In the browser, on the enterprise workspace: the loss axis of the curve chart
reads `1M`, `10M` and so on, never a figure followed by `M` with six more
digits. An annotation label agrees with the axis. The leaf form's quantile field
is labelled "Quantiles (loss)".

---

## What the browser checks found

The user reported these findings on 2026-12-24 and 2026-12-25, while carrying
out checks 10 to 13, and ruled on them on 2026-12-25. Each is in the `app`
module.

### Landed before this section was written

The user approved three fixes in chat on 2026-12-25, and they are in the
working tree with `app/test` green.

- A card's header kept its height. `.history-slider` in
  `modules/app/styles/app.css` has `min-height: 16px`. The stops are 12px tall
  and the row has 2px of padding above and below, so an empty row keeps the
  height of a full one while the history reloads.
- The reason box wraps its text. `.blockable-reason` sets `white-space:
  normal`, because a box inside a grid header cell inherited `nowrap`.
- A user column's `×` shows why it is disabled. It is wrapped in
  `FormInputs.blockable` with `NoticeMessages.SelectionMirrored` while the card
  mirrors the baseline. Every reason box in the grid's header opens below its
  button, through the rule `.tree-grid thead .blockable-reason`. MTR-D-54
  replaces this sentence: a header reason box opens above its button.

### MTR-D-42 — the curve legend carries the column's marker

The chart has a second legend, titled "Selection", that lists the marker shape
of each column drawn. The user ruled that it goes, and that each entry of the
curve legend shows the marker of its column, in the curve's colour, in front
of the curve's name.

In `LECSpecBuilder`'s chart, the marker layer's `shape` encoding takes the colour
encoding's field, title and legend, so that Vega-Lite draws the two channels as
one legend:

```scala
        "shape" -> js.Dynamic.literal(
          "field"  -> VegaSpecShared.SeriesIdField,
          "type"   -> "nominal",
          "title"  -> ColourLegendTitle,
          "scale"  -> js.Dynamic.literal("domain" -> seriesDomain, "range" -> seriesShapes),
          "legend" -> colourLegend
        ),
```

`seriesDomain` is the series ids in display order, the domain the colour
encoding already builds. `seriesShapes` is `GridColumn.markerShape(s.column)`
for each series in the same order. `colourLegend` is the colour encoding's
`legend` object, built once and used by both channels. `ShapeLegendTitle` and
the column domain built from `drawnColumns` are deleted.

**Premise not verified.** Vega-Lite merges the legends of two channels that
encode the same field with the same title and legend properties. That is
stated here from memory of its documentation, which was not re-read. The
browser check below settles it. If the chart still draws two legends, the work
stops and the finding is reported.

Family search. No action (keep): the shape scale stays on the marker layer.
The nearest member is the colour encoding, which maps a series id to a colour,
and no member maps a series id to a shape.

`LECSpecBuilderSpec` gains a test that the marker layer's shape encoding has
the colour encoding's field, title and legend label expression, and that no
encoding of the spec carries the title "Selection".

### MTR-D-43 — a click on a node's name expands it

A click on a node's icon or name in a card's grid calls `selectNode`, which
only moves the row's highlight. No key combination is bound to it. The user
ruled that the click on a node with children also expands or collapses it, as
the chevron does. A leaf's click is unchanged.

In `TreeDetailView.nodeRows`:

```scala
      // A click selects the node and, on a node with children, expands or
      // collapses it as the chevron does.
      onNodeClick   = Some(_ =>
        state.selectNode(nodeId)
        hasChildren match
          case true  => state.toggleExpanded(nodeId)
          case false => ()
      ),
```

The app's tests run without a DOM, so a rendered row cannot be clicked in a
test. The click's effect is therefore a named function, approved by the user
in a signature echo on 2026-12-25, and `onNodeClick` calls it:

```scala
  /** What a click on a node's icon or name does: it selects the node and, on a
    * node with children, expands or collapses it as the chevron does. */
  private[views] def clickNode(state: TreeViewState, nodeId: NodeId, hasChildren: Boolean): Unit =
    state.selectNode(nodeId)
    hasChildren match
      case true  => state.toggleExpanded(nodeId)
      case false => ()
```

`TreeDetailViewSpec` gains a test that two calls on a portfolio expand it and
then collapse it, and that a call on a leaf expands no row. Both select the
node.

### MTR-D-44 — a comparison card shows the nodes it receives

A comparison card that is filled, copied or set to Mirror receives checked
boxes, and its tree stays collapsed. A checked node inside a collapsed row
cannot be seen. The user ruled that a comparison card expands the rows above
every node that becomes checked on it, as a query run already does on the
baseline through `TreeViewState.expandToRevealNodes`.

In `AnalyzeView`, one subscription for each comparison card:

```scala
      // Per slot: the rows above every node that becomes checked on the card
      // are expanded, so a box the card receives can be seen.
      compareSlots.map { slot =>
        slot.treeViewState.chartState.grid.map(_.checkedNodes).distinct
          .changes.scanLeft(NodesChecked.none)(NodesChecked.next)
          .changes
          .withCurrentValueOf(slot.treeViewState.selectedTree) --> {
            case (step, LoadState.Loaded(tree)) => slot.treeViewState.expandToRevealNodes(tree, step.added)
            case _                              => ()
          }
      },
```

A node is revealed when it becomes checked, and never again until it is
unchecked and checked anew. A row the user collapses afterwards stays
collapsed.

The step from one set of checked nodes to the next is a private value in
`AnalyzeView`'s companion:

```scala
  /** The nodes checked on a card, and those among them that the last change
    * added. */
  private[views] final case class NodesChecked(held: Set[NodeId], added: Set[NodeId])

  private[views] object NodesChecked:
    val none: NodesChecked = NodesChecked(Set.empty, Set.empty)

    /** The step to `now` from `before`.
      * {{{
      * next(NodesChecked(Set(a), Set(a)), Set(a, b))   // NodesChecked(Set(a, b), Set(b))
      * }}}
      */
    def next(before: NodesChecked, now: Set[NodeId]): NodesChecked =
      NodesChecked(now, now -- before.held)
```

Structure: none. `next` is a transition of view state and combines nothing.
Family search. No action (keep): `NodesChecked` stays a new type. The nearest
member is `CurveGrid.checkedNodes`, which gives the set at one moment and not
the difference between two. `grep -rn "scanLeft" modules/app/src/main/scala`
returns two folds. `AnalyzeQueryState` folds query requests, and
`LECChartState` folds the nodes a tree holds across tree loads. Neither folds
successive sets of checked nodes.

`AnalyzeViewSeedSpec` gains tests for `next`: a node added is in `added`, a
node removed is in neither set, and the same set twice gives an empty `added`.

### MTR-D-45 — a chart stays on screen until the next one is drawn

Every new specification removes the chart and puts an empty container in its
place. `vegaEmbed` draws into the container only when its asynchronous call
resolves, so the area is white until then. `LECChartView` and
`DistributionChartView` both do this, each with its own copy of the embed and
release code. The user ruled that a chart stays on screen until the next one
has finished drawing, that the design follows good practice, and that the
change is reviewed.

The frames of one chart are held by a new state class,
`modules/app/src/main/scala/app/state/ChartFrames.scala`:

```scala
/** One specification of a chart, numbered in the order it arrived, and
  * whether Vega has finished drawing it. */
final case class ChartFrame(seq: Long, spec: js.Dynamic, drawn: Boolean)

/** The frames of one chart: at most one drawn frame, which is on screen, and
  * at most one frame being drawn over it. The state that owns the chart's
  * specification creates it, the chart view passes each specification in and
  * reports each frame Vega has drawn. */
final class ChartFrames:
  private val framesVar: Var[List[ChartFrame]] = Var(Nil)

  /** The frames, the drawn one first. */
  val frames: Signal[List[ChartFrame]] = framesVar.signal

  /** Take the chart's next specification state. */
  def receive(spec: LoadState[js.Dynamic]): Unit = framesVar.update(ChartFrames.receive(_, spec))

  /** Vega has drawn the frame numbered `seq`. */
  def drawn(seq: Long): Unit = framesVar.update(ChartFrames.settle(_, seq))

object ChartFrames:
  /** The frames after `spec`: a loaded specification becomes a frame being
    * drawn over the drawn one, and a frame still being drawn is dropped. A
    * load in flight keeps the frames. Idle and a failure clear them.
    * {{{
    * receive(List(ChartFrame(0, a, true)), Loaded(b))   // List(ChartFrame(0, a, true), ChartFrame(1, b, false))
    * receive(List(ChartFrame(0, a, true)), Loading)     // List(ChartFrame(0, a, true))
    * receive(List(ChartFrame(0, a, true)), Idle)        // Nil
    * }}}
    */
  def receive(frames: List[ChartFrame], spec: LoadState[js.Dynamic]): List[ChartFrame] =
    spec match
      case LoadState.Loaded(next)                 => frames.filter(_.drawn) :+ ChartFrame(nextSeq(frames), next, drawn = false)
      case LoadState.Loading                      => frames
      case LoadState.Idle | LoadState.Failed(_)   => Nil

  /** The frames once `seq` is drawn: that frame, marked drawn, and every
    * frame numbered after it. A number no frame holds, from a frame already
    * dropped, changes nothing.
    * {{{
    * settle(List(ChartFrame(0, a, true), ChartFrame(1, b, false)), 1)   // List(ChartFrame(1, b, true))
    * settle(List(ChartFrame(0, a, true), ChartFrame(1, b, false)), 0)   // List(ChartFrame(0, a, true), ChartFrame(1, b, false))
    * settle(List(ChartFrame(0, a, true)), 1)                            // List(ChartFrame(0, a, true))
    * }}}
    */
  def settle(frames: List[ChartFrame], seq: Long): List[ChartFrame] =
    frames.find(_.seq == seq) match
      case Some(frame) => frame.copy(drawn = true) :: frames.filter(_.seq > seq)
      case None        => frames

  /** One more than the highest number held, or 0. */
  private def nextSeq(frames: List[ChartFrame]): Long =
    frames.map(_.seq).maxOption.fold(0L)(_ + 1)
```

A drawn frame can report itself drawn a second time. `AnalyzeView` builds a
new chart element when the layout or the set of visible comparison cards
changes, and gives it the same `ChartFrames`. The new element has no picture,
so it draws the drawn frame again and reports it when that drawing resolves. A
newer frame can be in the list by then. The user ruled on 2026-12-27 that
`settle` keeps every frame numbered after the one reported, so a report about
an older frame never drops a newer one, and a repeated report changes nothing.
`ChartFramesSpec` pins both: reporting frame 0 on a drawn frame 0 and a frame
1 being drawn keeps both, and reporting a frame twice gives the same frames as
reporting it once. The test titled "settle, a number a frame holds: that frame
alone, marked drawn" keeps its assertion and is titled "settle, the newest
frame: that frame alone, marked drawn".

The user also ruled on 2026-12-27 that the Overlay chart's element is not
built again when the set of visible comparison cards changes. `AnalyzeView`
builds the chart area from a key, and the key holds the visible cards only
while the Side by side grid is shown. In every other case it is one fixed
value, so the single chart's element is built again only when the display
changes between the single chart and the grid. A click on a card's eye in
Overlay then draws the chart once.

A number can be given again after Idle has cleared the frames. That is safe,
because a frame dropped from the list unmounts its container, and an embed
that resolves into an unmounted container releases its view without calling
`drawn`, as both views already do.

The views render the frames with `children <-- frames.split(_.seq)`, so a
drawn frame keeps its element while the next frame mounts. The frames stack in
one grid cell. A frame being drawn has the class `--pending`, which sets
`visibility: hidden`. It keeps its size, so Vega lays the chart out at the
right width. When the list is empty, the view shows its message for the
specification state, as it does now: the hint, the loading text or the
failure. A failure Vega reports while drawing goes through the existing
`renderError$` path.

`LECChartView.apply` takes the frames, and its default parameter goes:

```scala
  def apply(
      specSignal:  Signal[LoadState[js.Dynamic]],
      frames:      ChartFrames,
      hoverBridge: ChartHoverBridge,
      paramStore:  ChartParamStore
  ): HtmlElement
```

The view binds `specSignal --> frames.receive`. The view's hover bridge and
control panel act on the view of the drawn frame. Each call site passes its
own `ChartFrames` and its own `ChartParamStore`. `AnalyzeView` creates one for
the overlay chart and one for each side-by-side panel. `DistributionChartState`
holds one for the preview, and `DistributionChartView` takes it the same way.

The frame renderer is a new view, approved by the user in a signature echo on
2026-12-25, in `modules/app/src/main/scala/app/views/ChartFramesView.scala`:

```scala
object ChartFramesView:
  def apply(
    frames:     ChartFrames,
    frameCls:   String,
    options:    () => js.Dynamic,
    onDrawn:    EmbedResult => Unit,
    onReleased: EmbedResult => Unit,
    onError:    String => Unit
  ): HtmlElement
```

A frame's container embeds its specification when it mounts. When the embed
resolves into a mounted container, `onDrawn` receives the view and then
`frames.drawn` is called. A frame that unmounts passes its view to
`onReleased` and finalizes it. An embed that resolves into an unmounted
container is finalized at once. A rejected embed in a mounted container calls
`onError` with the "Vega render failed" sentence. A rejected embed in an
unmounted container reports nothing, because its frame was dropped and the
chart shows a later one. In `LECChartView`, `onDrawn` detaches the view
that was current before it attaches the new one, because `ChartHoverBridge`
holds one view's listener. `onReleased` detaches a view only while it is
current. `DistributionChartState` holds `val frames: ChartFrames`, and
`DistributionChartView.apply(chartState)` reads it from the state it already
takes, so its signature is unchanged.

Structure: none. `receive` and `settle` are transitions of view state and
combine nothing, and `ChartFramesView` is a view. Family search. Action
(replace): the embed, release and render-on-each-specification code that
`LECChartView.renderChart` and `DistributionChartView.renderChart` each write
moves to `ChartFramesView`, which both views call. No action (keep):
`ChartFrame` and `ChartFrames` stay new types. The nearest member is
`LoadState[js.Dynamic]`, which holds one specification, and no member holds a
drawn frame together with the one being drawn.

`ChartFramesSpec` tests `receive` for each case of `LoadState`, `settle` for a
held and an unheld number, and that a frame still being drawn is dropped when
the next specification arrives.

A `/code-review-routine` of this change is due when it lands. The user asked
for it on 2026-12-25.

### MTR-D-46 — a reason a grid control is disabled shows in the blue box

The cells and the mitigation controls of a mirrored card give their reason in
the browser's native hover text, which is grey and cannot be styled. The `+`,
the `×` and Pin curves give theirs in the reason box, `.blockable-reason`, in
the information colour `--info`. The user ruled that every reason a grid
control is disabled shows in the reason box. A hover text that describes what
a control does stays native.

In `TreeDetailView`, `curveControl` and `mitigationControl` wrap their
`CurveSampleToggle` in `FormInputs.blockable`, with
`NoticeMessages.SelectionMirrored` while `view.selectionLocked` is true.
`FormInputs.blockable` sets the control's `disabled`, so the toggle's own
`disabled` argument is `Val(false)`. The native hover text is the cell's note
while the card is not locked and is empty while it is, so the two never show
together. `boxTooltip` becomes:

```scala
  /** A control's native hover text: the cell's note, or nothing while the
    * card is locked, when the reason box gives the reason. */
  private def boxTooltip(note: String, locked: Boolean): String =
    locked match
      case true  => NoTooltip
      case false => note
```

A disabled control takes no pointer, so a hover over it reaches the cell. A
node cell's own `title` therefore passes through `boxTooltip` as well.
`NoTooltip` is a named empty string in `TreeDetailView`'s constants. The reason
box of a cell opens above the cell, which is inside the scrolling box, so it
needs no rule of its own.

### MTR-D-47 — the next plan sets the app's sizes and its hover texts

Two findings concern every screen of the app, and the user ruled that they are
the next plan after this one closes.

- **One size scale.** The user chose one base size, with every text and icon
  sized in proportion to it, and icons in `em` of the text beside them. The
  user asked whether the base can be a parameter of the frontend container.
  The container takes parameters through `docker-compose.yml`. Its entrypoint
  writes them into `/config.json`, and `AppConfigState` reads that file once at
  start-up, as it does for `REGISTER_DEBUG_UI`. Whether the base is such a
  parameter, or follows the browser's own font size setting, is that plan's
  first decision.
- **One hover component.** Every native hover text in the app becomes the
  app's own box, in the information colour, with keyboard and screen-reader
  support.

### MTR-D-48 — a mitigation row's control is a checkbox with no palette colour

A node row's control draws or hides one curve. A mitigation row's control
adds the mitigation to the column's selection or takes it out, and draws
nothing. Under MTR-D-36 both were the line-sample control, so a mitigation
row looked as if it drew a curve. Under rule 4 of Part H every mitigation
control of a column took the mid shade of the column's family, which is the
colour of no curve. The user ruled that a mitigation row's control looks
different from a curve control, and that it takes no single colour for the
column.

- A mitigation row's control, on the Mitigations line and in the rows under
  each risk, is a native checkbox. It is checked while the mitigation is On.
  The Mitigations line alone can be Partial, which the checkbox shows as its
  mixed state through its `indeterminate` property. A row under a risk has
  two states, because `atNodeCell` maps `SelectionEdit.appliesAt` to On or
  Off.
- The checkbox sets no `accent-color`, so it keeps the browser's checkbox
  colour. A mitigation row draws no curve, so it has no curve colour.
- `mitigationControl` keeps its wrapping in `FormInputs.blockable`
  (MTR-D-46). A click calls `onToggle()`. The empty swatch place stays, so
  the checkbox stands under the node rows' controls. The checkbox reads no
  column, so the function loses its `column` parameter:

```scala
  private def mitigationControl(
    toggle: Signal[MitigationToggle], tooltip: Signal[String], onToggle: () => Unit, view: NodeView
  ): HtmlElement
```
- `CurveSampleToggle.apply` loses its `partial` parameter, together with
  `aria-pressed="mixed"`, the class `curve-sample--partial` and its rules.
  Its only caller is `curveControl`, which passed `Val(false)`:

```scala
  def apply(
    column:   GridColumn,
    on:       Signal[Boolean],
    colour:   Signal[Option[HexColor]],
    disabled: Signal[Boolean],
    tooltip:  Signal[String],
    onSet:    Boolean => Unit
  ): HtmlElement
```

- `CardPalette.columnAccent` goes, because it has no caller. The test of
  `ColorAssignerSpec` that pinned it keeps its assertion on
  `CardPalette.swatch` only.
- `app.css` gets the block "Mitigation checkbox": a 16 pixel box, the size
  of the app's other checkboxes.

This replaces MTR-D-36 for mitigation rows, rule 4 of Part H, the
`columnAccent` and `partial` signatures of Part H, and browser checks 50 and
51 as first written. MTR-D-53 replaces its last bullet and the browser's
checkbox colour, and MTR-D-55 puts a colour square in a mitigation row under a
leaf.

Family search. No action (keep): the checkbox is written in
`mitigationControl` and nowhere else. The nearest existing member is
`Switch`, which has two states, a text label and the switch role, and a
mitigation's control needs a third state. No action (keep):
`CurveSampleToggle` stays, now with two states, for node rows.

Structure check: none. Both functions render and hold no operation.

### MTR-D-49 — a curve's colour stays the column's

The user asked whether a curve that a mitigation changes should show it
through the Residual family, and compared four ways on a page: colour by
column (MTR-D-33, unchanged), colour by whether the curve is mitigated, a
thinner line for a curve equal to its Inherent curve, and palettes recut so
that every column but Inherent is cool. The user ruled that a curve's colour
stays as MTR-D-33 and rule 1 of Part H state: the column picks the family and
the node's hash picks the shade. The Residual family colours the Residual
column's curves and the picker's second swatch, and nothing else. MTR-D-55
replaces this ruling for leaf curves in user columns while a mitigation is on
at the leaf.

### MTR-D-50 — Pin curves leads a card's action row

The user ruled that the switch comes first in a card's action row. The
baseline card's row is Pin curves, copy, eye. A comparison card's row is Pin
curves, copy, Mirror, eye, remove. `renderBaselineHead` and
`renderComparandHead` in `AnalyzeView` place `renderPinCurves` before
`renderCopyButton`, and the layout sketch at the top of the file and the
three comments that list the row follow the same order.

### MTR-D-51 — a reason box in the grid's header is drawn over the header

The reason box of the `×` beside a column's title opens below the button.
Its top border was hidden where it crossed the header cell to its left. A
header cell is sticky with a z-index, so it is a stacking context of its own,
and the box's z-index ranks it only inside that cell. The corner cell, with
z-index 3, was drawn over it. While a button in a header cell is hovered,
the cell takes z-index 4:

```css
.tree-grid thead th:has(.blockable:hover) {
  z-index: 4;
}
```

### MTR-D-52 — the "not present" notice reads the tree at the pin

The notice `NoticeMessages.droppedSelections` flashed above the chart after
each checked box. `droppedSelections` compared the checked nodes with the
nodes of the loaded curve answer. After a click the checked nodes change at
once, and the answer stays the old one until the new request returns, so the
newly checked node counted as absent for that moment. The notice reports
checked nodes the tree at the pinned commit does not hold, and `selectedTree`
is that tree, read with the pin. So the signal reads the tree:

```scala
  /** Checked nodes the tree at the pinned commit does not hold. Drives the
    * "not present at this point in time" notice; the chart omits them. */
  val droppedSelections: Signal[Set[NodeId]] =
    checkedNodes
      .combineWith(selectedTree)
      .map(LECChartState.deriveDropped)
      .distinct

  /** The checked nodes `tree` does not hold. A tree not loaded holds no
    * answer, so nothing is dropped. */
  def deriveDropped(selected: Set[NodeId], tree: LoadState[RiskTree]): Set[NodeId] =
    tree.toOption.fold(Set.empty[NodeId])(t => selected -- t.nodeIds)
```

`LoadState.toOption` and `RiskTree.nodeIds` are MTR-D-56.

The three `deriveDropped` tests move from `TreeHistoryStateSpec` to
`LECChartStateSpec`, which has the tree `treeHoldingM`. Each keeps its
assertion with a tree in place of the curve answer: a checked node the tree
lacks is dropped; a checked node the tree holds is not; a tree Idle, Loading
or Failed drops nothing. `inherentCurves` and the imports only it uses leave
`TreeHistoryStateSpec`.

Structure check. No action (none): `deriveDropped` is a set difference.

### MTR-D-53 — the mitigation checkbox has the frame of the curve control

The user ruled that the checkbox is not the browser's 16 pixel box and is as
wide as the curve control above it. The "Mitigation checkbox" block in
`app.css` turns the browser's drawing off and gives the box the frame of
`.curve-sample`, 2.75rem by 28 pixels. `::after` draws the mark in the text
colour: a check mark while checked, a dash in the mixed state.

```css
/* ── Mitigation checkbox ──
   A mitigation row's control in a card's table, which adds the mitigation to
   the column's selection or takes it out. It has the frame and the size of the
   curve sample toggle, so a column's controls line up. Its mark is in the text
   colour. The browser's own drawing is turned off and ::after draws the mark:
   a check mark while checked, a dash in the mixed state. */
.mitigation-check {
  appearance: none;
  position: relative;
  display: inline-flex;
  width: 2.75rem;
  height: 28px;
  box-sizing: border-box;
  margin: 0;
  border: 1px solid var(--border);
  border-radius: var(--radius-md);
  background: var(--surface-overlay);
  cursor: pointer;
  vertical-align: middle;
  transition: background-color 0.15s;
}
.mitigation-check:hover:not(:disabled) {
  background: var(--surface-overlay-hover);
}
.mitigation-check:checked,
.mitigation-check:indeterminate {
  border-color: var(--foreground-muted);
}
.mitigation-check:checked::after {
  content: "";
  position: absolute;
  left: 50%;
  top: 50%;
  width: 5px;
  height: 10px;
  margin: -7px 0 0 -3px;
  border: solid var(--foreground);
  border-width: 0 2px 2px 0;
  transform: rotate(45deg);
}
.mitigation-check:indeterminate::after {
  content: "";
  position: absolute;
  left: 50%;
  top: 50%;
  width: 10px;
  height: 2px;
  margin: -1px 0 0 -5px;
  background: var(--foreground);
}
.mitigation-check:focus-visible {
  outline: 2px solid var(--accent);
  outline-offset: 2px;
}
.mitigation-check:disabled {
  cursor: not-allowed;
  opacity: 0.5;
}
/* end of mitigation checkbox */
```

This replaces the last bullet of MTR-D-48 and its second bullet's "keeps the
browser's checkbox colour".

### MTR-D-54 — a reason box in the grid's header opens above its button

Every other reason box opens above its button and runs right from the
button's left edge. The user ruled that a header reason box does the same.
The table scrolls inside `.tree-detail-view--in-card`, whose `overflow: auto`
cuts off a box positioned inside it, and the header row sits at that box's top
edge. A header reason box is therefore drawn in the viewport with `position:
fixed`, as `Popover` draws the scenario menu. It takes its place when the
pointer enters the button, and again on every scroll in the document while the
button is hovered. The scroll listener is capture-phase, because a scroll event
does not bubble, as in `Popover.dismissal`.

`Popover` gets a function beside `anchorBelow`, sharing its gap of 4 pixels
and its rule for keeping a box on screen:

```scala
  /** Viewport coordinates for a box opened above `trigger`: its left edge,
    * kept on screen for a box `widthPx` wide, and the line its lower edge
    * stands on. CSS lifts the box by its own height. */
  def anchorAbove(trigger: dom.Element, widthPx: Double): (Double, Double)

  /** A box's left edge at `box`'s left, kept on screen for a box `widthPx`
    * wide. `anchorBelow` and `anchorAbove` both read it. */
  private def leftEdge(box: dom.DOMRect, widthPx: Double): Double

  /** Every scroll in the document, inner containers included. The listener
    * is capture-phase, because a scroll event does not bubble. `dismissal`
    * and `FormInputs.blockableInViewport` both read it. */
  val documentScrolls: EventStream[dom.Event]
```

`FormInputs` gets a function, and one private `reasonBox` holds the binding
that `blockable` and `lockable` each wrote, `children <-- … { case Nil => Nil;
case reasons => List(div(cls := "blockable-reason", reasons.map(div(_)))) }`.
It has the shape of `errorLines` in the same file:

```scala
  /** The reason box under a control: one line per reason, and no box while
    * there is none. */
  private def reasonBox(reasons: Signal[List[String]]): Modifier[HtmlElement]
```

The new function:

```scala
  /** `button` with its reason box drawn in the viewport, above the button and
    * running right from its left edge. A button inside a scrolling box needs
    * it, because that box cuts off a reason box positioned inside it. The box
    * is placed, measured at its own width, when the pointer enters the button,
    * when it moves over the button, and on every scroll while the button is
    * hovered. A reason that appears while the pointer rests on the button is
    * so placed at the pointer's next move. */
  def blockableInViewport(button: HtmlElement, blockedBy: Signal[List[String]]): HtmlElement
```

Its body is `blockable(button, blockedBy)` amended with the placement. It
holds no `Var`: the box's coordinates are a stream of `anchorAbove`, taken
when the pointer enters, on each pointer move over the button, and on each
`Popover.documentScrolls` event until it leaves, and bound through
`Popover.fixedAt` of MTR-D-56.

In `TreeDetailView` the add button and the `×` of a user column call
`blockableInViewport`. In `app.css` the rule `.tree-grid thead
.blockable-reason` goes, and these rules come in. `Popover.fixedAt` binds the
coordinates on the wrapper, because the reason box is created and removed as
its reasons change. The wrapper is not positioned, so the coordinates move
nothing but the box, which takes them over:

```css
/* A reason box drawn in the viewport (FormInputs.blockableInViewport). The
   wrapper is not positioned, so the left and top bound on it while the
   button is hovered move nothing but the box, which takes them over. They
   name the line the box's lower edge stands on, so the box is lifted by its
   own height. */
.blockable--viewport {
  position: static;
}

.blockable--viewport > .blockable-reason {
  position: fixed;
  left: inherit;
  top: inherit;
  bottom: auto;
  transform: translateY(-100%);
}
```

The MTR-D-51 rule stays: a fixed box still stacks inside its header cell. This
replaces the sentence of "Landed before this section was written" that says
every reason box in the grid's header opens below its button.

Family search. No action (keep): `anchorAbove`; the nearest member is
`anchorBelow`, which opens under the trigger. No action (keep):
`blockableInViewport`; the nearest member is `blockable`, which positions its
box in the page, and the body reuses `blockable`. Action (replace): `reasonBox`
takes the binding from `blockable` and `lockable`. Action (replace): `leftEdge`
takes the expression from `anchorBelow`, and `documentScrolls` the stream from
`dismissal`.

Structure check. No action (none): `anchorAbove` computes two numbers, and
`blockableInViewport` renders.

### MTR-D-55 — a leaf's curve in a user column takes a mitigated colour while a mitigation is on there

The user ruled that checking a mitigation at a leaf shows on that leaf's curve.
This replaces MTR-D-49 for leaf curves in user columns. Inherent, Residual and
portfolio curves keep their column's colour, and the Residual family stays on
the Residual column and the picker's second swatch.

The rules the user stated:

- A curve that is not drawn has no colour, and both its colour squares are
  disabled.
- A drawn leaf curve under a user column is **mitigated** while at least one
  mitigation scoped at the leaf is on at the leaf in that column, which is
  `SelectionEdit.appliesAt` holding. It is then drawn in its mitigated colour.
  Otherwise it is drawn in its own colour.
- The node cell's square is enabled while the curve is drawn, as now. It shows
  and edits the curve's own colour, also while the mitigated colour is drawn.
- A mitigation row under a leaf, in a user column, has a square in the place
  MTR-D-48 left empty. It is enabled while the curve is drawn and that row's
  checkbox is checked, and it shows and edits the curve's mitigated colour.
  The mitigated colour is one value per curve, so every checked mitigation row
  of the leaf in that column shows and edits the same colour. A mitigation row
  under a portfolio keeps the empty place.
- The Mitigations line has no square. The user considered a square there that
  would colour every curve in the mitigation's scope while the line is checked,
  and ruled against it: it would be a third colour source over one curve, and a
  leaf's colour would depend on other leaves' checkboxes.
- The picked colours are kept while their state does not show them. A
  mitigated pick shows again when a mitigation is next checked at the leaf.
- With nothing picked, a mitigated curve takes a shade of the cool family its
  card's palette leaves unused: Emerald for Orange and Aqua, Green for Tangerine
  and Emerald, Emerald for Purple and Pink. The node's hash picks the shade as
  for every curve, moved on by the user column's position, so A to D give one
  node four colours. A and E share one, as do B and F, because a curve takes 4
  shades of a family. No cool family is unused on all three palettes, so in
  Overlay a mitigated curve can take another card's column colour: Emerald is
  the first card's mitigated family and the second card's Residual family.

#### The palette

`CardPalette` gets a field, `mitigated: Vector[HexColor]`, after `residual`:

```scala
enum CardPalette(
  val label:     String,
  val inherent:  Vector[HexColor],
  val residual:  Vector[HexColor],
  val mitigated: Vector[HexColor],
  val user:      Vector[Vector[HexColor]]
):
  case OrangeAqua extends CardPalette(
    "Orange and Aqua", PaletteData.Orange, PaletteData.Aqua, PaletteData.Emerald,
    Vector(PaletteData.Lime, PaletteData.Red, PaletteData.Purple, PaletteData.Green, PaletteData.Blue, PaletteData.Pink))
  case TangerineEmerald extends CardPalette(
    "Tangerine and Emerald", PaletteData.Tangerine, PaletteData.Emerald, PaletteData.Green,
    Vector(PaletteData.Blue, PaletteData.Lemon, PaletteData.Purple, PaletteData.Pink, PaletteData.Lime, PaletteData.Aqua))
  case PurplePink extends CardPalette(
    "Purple and Pink", PaletteData.Purple, PaletteData.Pink, PaletteData.Emerald,
    Vector(PaletteData.Green, PaletteData.Yellow, PaletteData.Aqua, PaletteData.Tangerine, PaletteData.Blue, PaletteData.Red))
```

The scaladoc adds: "`mitigated` is the family of a user column's leaf curve
while a mitigation is on at its leaf: the cool family none of the palette's
eight columns uses, chosen by this project."

#### The colour of a curve

`ColorAssigner` gets the closed set of a curve's two colours, the key of one of
them, and `assign` takes the mitigated leaves and the picks of both:

```scala
  /** Which of a drawn curve's two colours: its own, or the one it takes while
    * a mitigation is on at its leaf in its column. */
  enum CurveColorKind:
    case Own, Mitigated

  /** One of a curve's two colours: the key a pick and a preview are held
    * under. */
  final case class CurveColorKey(curve: CurveKey, kind: CurveColorKind)

  /** Each checked curve's colour: for a mitigated curve its mitigated pick,
    * else the shade of the palette's mitigated family; for any other curve its
    * own pick, else its column's shade. A pick of the kind a curve does not
    * show colours nothing.
    *
    * {{{
    * // Ransomware under A, mitigated, with an own pick of red only
    * assign(Set(a), Set((ransomware, UserColumn.A)), OrangeAqua,
    *   Map(CurveColorKey(a, Own) -> red))                     // Map(a -> an Emerald shade)
    * }}}
    */
  def assign(
    checked:   Set[CurveKey],
    mitigated: Set[(NodeId, UserColumn)],
    palette:   CardPalette,
    picks:     Map[CurveColorKey, HexColor]
  ): Map[CurveKey, HexColor]

  /** A mitigated curve's automatic colour: a shade of the palette's mitigated
    * family. The node's hash picks the shade as in `shade`, moved on by the
    * column's position, so columns A to D give one node four colours. */
  private def mitigatedShade(palette: CardPalette, node: NodeId, column: UserColumn): HexColor
```

`shade` and `mitigatedShade` share a private `shadeIndex(node: NodeId): Int`,
the node's hash made non-negative. `mitigatedShade` reduces that index before
it adds the column's position, `(shadeIndex(node) % size + position) % size`,
so the sum cannot overflow to a negative index. Inside `assign`, a curve's
kind is a match on `curve.column`: Inherent and Residual are `Own`, and the
`User(u)` arm is `Mitigated` while `mitigated` holds `(curve.node, u)`.
`mitigated` holds user columns only, so no arm answers a case it cannot
reach.

#### The chart state

`LECChartState` takes the structure read, to know each mitigation's resolved
scope. The parameter follows `selectedTree`, and `TreeViewState` passes its
`structure`:

```scala
  structure: Signal[LoadState[TreeStructureResponse]],
```

The picks and the preview are keyed by kind:

```scala
  private val colorOverrides: Var[Map[ColorAssigner.CurveColorKey, HexColor]] = Var(Map.empty)
  private val previewOverride: Var[Option[(ColorAssigner.CurveColorKey, HexColor)]] = Var(None)
```

The structure read is `Loading` while a refresh or a pin move reloads the
tree, and the curves drawn stay on screen meanwhile. So the state keeps the
structure last loaded, as `lastHeld` keeps the mitigations, and a mitigated
curve keeps its colour through a reload:

```scala
  /** The structure read last loaded. Kept while a reload is in flight,
    * because the curves drawn stay on screen. */
  private val lastStructure: Signal[Option[TreeStructureResponse]] =
    structure.scanLeft(_.toOption)((previous, read) => read.toOption.orElse(previous))
```

The derived signals:

```scala
  /** The checked leaves under a user column that have a mitigation on in
    * that column. */
  val mitigatedCurves: Signal[Set[(NodeId, UserColumn)]] =
    grid.combineWith(lastStructure)
      .map((g, s) => s.fold(Set.empty[(NodeId, UserColumn)])(LECChartState.mitigatedCurves(g, _)))
      .distinct

  /** Each drawn curve's colour in the chart and in its cell's control: its
    * mitigated colour while mitigated, its own colour otherwise. */
  val curveColorMap: Signal[Map[CurveKey, HexColor]]

  /** Each drawn curve's own colour, which its node cell's square shows and
    * edits whether or not the curve is mitigated. */
  val ownColorMap: Signal[Map[CurveKey, HexColor]]
```

Both maps are `ColorAssigner.assign` over the checked curves, the palette and
the picks with the preview laid over them. `curveColorMap` passes
`mitigatedCurves`, and `ownColorMap` passes the empty set.

The edits take the kind:

```scala
  def setColorOverride(key: ColorAssigner.CurveColorKey, hex: HexColor): Unit
  def clearColorOverride(key: ColorAssigner.CurveColorKey): Unit
  def setPreview(key: ColorAssigner.CurveColorKey, hex: HexColor): Unit
```

`removeColumn` drops both kinds of the column's picks, and `reset` clears all
of them, as now. The companion gets the rule:

```scala
  /** The checked leaves under a user column at which a mitigation scoped
    * there is on in that column. */
  def mitigatedCurves(grid: CurveGrid, structure: TreeStructureResponse): Set[(NodeId, UserColumn)]
```

It reads the leaf's mitigations through `MitigationReadout.scopingAt` and
decides each through `SelectionEdit.appliesAt(grid.userSelection(user), m.id,
node)`. `explicitColors` goes, because its readers move to `curveColorMap`.

`TreeViewState`'s forwarders `curveColorMap`, `setColorOverride`,
`clearColorOverride`, `setPreview` and `clearPreview` go. Each passes the call
to `chartState` and adds nothing. Their callers in `TreeDetailView` and
`AnalyzeView` call `state.chartState`, as `TreeDetailView` already does for
`setChecked`, and `ownColorMap` is read there too. The comment above them,
"views should never .set() chart state directly", goes with them: the grid
already changes through `chartState`'s edits.

#### The overlay chart

`CompareColorAssigner.pairForOverlay` worked out each side's colours again
from the side's palette and picks, which `curveColorMap` already does for the
same card. `OverlaySide` loses `palette` and `overrides` and takes the side's
colours, and a series takes its curve's colour from that map:

```scala
  final case class OverlaySide(
    curves:       Map[NodeId, List[(GridColumn, LECNodeCurve)]],
    visible:      Set[NodeId],
    matched:      Set[NodeId],
    colors:       Map[CurveKey, HexColor],
    slotLabel:    String,
    displayLabel: String
  )
```

`pairForOverlay` calls `ColorAssigner.pairWithColors(s.curves, s.visible,
s.colors)` for each side and maps each triple to a `ChartSeries`. That
function holds the sort by node and the rule that a curve missing from the
colours contributes nothing. In `AnalyzeView`, `SlotOverlayInput` loses
`palette` and `explicitColors` and takes `colors`, fed by each card's
`chartState.curveColorMap`:

```scala
  private final case class SlotOverlayInput(
    curves:  LoadState[DrawnCurves],
    visible: Set[NodeId],
    matched: Set[NodeId],
    target:  CompareTarget,
    origin:  Option[String],
    colors:  Map[CurveKey, HexColor]
  )
```

The baseline side takes `treeViewState.chartState.curveColorMap` in place of
`activePalette` and `explicitColors`.

#### The squares

`TreeDetailView` names which square a picker belongs to:

```scala
  /** A colour square of one curve: its node cell's, or a mitigation row's
    * under its leaf. The kind of colour it edits follows from where it is. */
  private[views] enum SwatchAt:
    case Node(curve: CurveKey)
    case Mitigation(curve: CurveKey, mitigation: MitigationId)

    def curve: CurveKey
    def kind: ColorAssigner.CurveColorKind = this match
      case Node(_)          => ColorAssigner.CurveColorKind.Own
      case Mitigation(_, _) => ColorAssigner.CurveColorKind.Mitigated
    def key: ColorAssigner.CurveColorKey = ColorAssigner.CurveColorKey(curve, kind)
```

Each case's parameter `curve` implements `def curve`. `NodeView.pickerOpenFor`
becomes `Var[Option[SwatchAt]]`, so one curve's squares open their pickers one
at a time. The two picker functions take a `SwatchAt` in place of the
`CurveKey`, and the picker's edits pass its `key`:

```scala
  private def renderSwatchTrigger(
    swatch:        SwatchAt,
    pickerOpenFor: Var[Option[SwatchAt]],
    colour:        HexColor
  ): HtmlElement

  private def renderPickerPopover(
    swatch:        SwatchAt,
    state:         TreeViewState,
    pickerOpenFor: Var[Option[SwatchAt]],
    colour:        HexColor
  ): HtmlElement
```

In `checkCell` the control keeps
`curveColorMap` and the square takes `ownColorMap`. In `atNodeCell`, a row
under a leaf in a user column shows a square while the curve is drawn and
the row's checkbox is checked, with the curve's `curveColorMap` colour, which
is then its mitigated colour. Otherwise the cell keeps the empty idle square.

#### Tests

The calls in `ColorAssignerSpec` take `Set.empty` for the mitigated leaves and
key their picks by `CurveColorKey(_, Own)`, with every assertion as it is. New tests in
`ColorAssignerSpec`:

- a mitigated curve takes a shade of the palette's mitigated family, among its
  four lightest;
- columns A and B give one mitigated node two colours;
- every user column gives a mitigated curve a shade of the palette's mitigated
  family;
- a mitigated curve takes its mitigated pick and not its own pick, and an
  unmitigated curve the reverse;
- a palette's mitigated family is none of its eight column families.

New tests in `LECChartStateSpec`, on `treeHoldingM` and its mitigation `M`
scoped at its leaf:

- the leaf's curve under A is mitigated while A holds `M` at full scope, and
  while A holds `M` at the leaf only;
- it is not mitigated while A holds `M` at other nodes only, nor under
  Inherent or Residual, and the root portfolio's curve under A never is;
- a structure not loaded mitigates nothing;
- unchecking `M` returns the curve to its own colour, and checking it again
  shows the mitigated pick made before;
- while the structure read is `Loading` after a loaded one, the leaf stays
  mitigated.

In `CompareColorAssignerSpec` the helper `side` takes `colors` in place of
`palette` and `overrides`. Five tests asserted the palette shade and the pick
over it: "each side's shade comes from that side's own palette family", "three
sides yield one entry per side…", "an explicit colour pick wins over the side's
family shade", "a node's curves under two columns on one side…" and "a
non-overridden node on the same side keeps its family shade". The resolution
they asserted moves to `assign`, whose tests "another card's palette gives the
same curve that palette's shade" and "a picked colour wins…" assert it. These
five now assert that each series takes the colour its side's map gives for its
curve, and the series ids, columns and labels they assert stay. One test is
added: a curve absent from its side's colours contributes no series. This
reframes test assertions, and the user's approval of this section is the ruling
on it.

Family search. No action (keep): `CurveColorKind`; the nearest closed set is
`MitigationToggle`, which states a mitigation's state in a selection, not a
curve's colour. Action (replace): `CurveColorKey` replaces the pair of a curve
and a kind in the picks, the two `Var`s, the three edits and `SwatchAt`. No
action (keep): `SwatchAt`; the nearest member is `CurveKey`, which cannot tell
a node cell's square from a mitigation row's. No action (keep):
`mitigatedCurves`; the nearest member is `TreeViewState.absentSelected`, which
reads the grid and the tree for mitigations a column names that the tree
lacks. Action (reuse): `SelectionEdit.appliesAt` and
`MitigationReadout.scopingAt` decide a mitigation at a leaf. Action (reuse):
`ownColorMap` is `assign` with no mitigated leaf, read from `chartState` with
no forwarder. Action (reuse): `pairForOverlay` calls
`ColorAssigner.pairWithColors` with each side's `curveColorMap`. Action
(reuse): `lastStructure` keeps the last loaded read as `lastHeld` does. No
action (keep): `CardPalette.mitigated`; the nearest member is `residual`, a
column's family.

Structure check. No action (none): `mitigatedCurves` is a filter of the
checked leaves; tested with a selection holding `M` at other nodes only, which
gives the empty set. No action (holds, totality): `assign` maps each curve to
one colour, and `mitigated` holds user columns only, so every arm of its match
has an answer; tested with a curve holding picks of both kinds, which shows
the pick of the kind its state gives. No action (holds, totality):
`mitigatedShade` reduces before it adds; tested by "every user column gives a
mitigated curve a shade of the palette's mitigated family", which runs columns
A to F and gives a shade of the family for each. A test cannot choose a node
identifier's hash, so the order of the two operations is what keeps the sum
below the family's size.

### MTR-D-56 — three duplicates the signature review found are removed

The signature review found three jobs written out at several sites. The user
ruled that they are removed in this plan.

`LoadState` gets the loaded value as an `Option`, one arm for each case:

```scala
  /** The loaded value, or `None` in every other case. */
  def toOption: Option[A] = this match
    case Loaded(a) => Some(a)
    case Idle      => None
    case Loading   => None
    case Failed(_) => None
```

The sites that wrote `case LoadState.Loaded(x) => …; case _ => default` call
it: `LECChartState` (`heldBy` and `deriveDropped`), `TreeViewState`'s chart
title and its absent selections, `TreeHistoryState`'s entries,
`ScenarioListState`'s list, `BranchBar`'s branch names, and four sites in
`AnalyzeView`. `LoadStateSpec` tests each case.

`RiskTree` gets its node identifiers beside `mitigationIds`:

```scala
  /** The identifiers of the nodes the tree holds. */
  def nodeIds: Set[NodeId] = index.nodes.keySet
```

The sites that wrote `tree.index.nodes.keySet` call it: `deriveDropped`,
`TreeViewState`'s refresh, two sites in `AnalyzeView`, `QueryServiceLive`,
`MitigationScopeResolver`, four sites in `InvalidationHandler`, and
`RiskTreeKnowledgeBase`'s node domain.

`Popover` gets the binding of a fixed box's coordinates:

```scala
  /** Binds a fixed-position box's left and top to `anchor`. */
  def fixedAt(anchor: Source[(Double, Double)]): Modifier[HtmlElement]
```

`BranchBar.dropdown`, `SlotPalettePicker.apply` and
`FormInputs.blockableInViewport` bind their box through it.

Family search. Action (generalise): `toOption` covers the eleven sites.
Action (replace): `nodeIds` covers the eleven sites, as `mitigationIds` does
for mitigations. Action (replace): `fixedAt` covers the three boxes.

Structure check. No action (none): `toOption` is a projection, `nodeIds` a
lookup, and `fixedAt` renders. Tested with `toOption` on `Failed`, which gives
`None`.

### MTR-D-57 — the curves are Loading until the answer holds every shown column's selection

The user reported on 2026-12-26 that, with the baseline card alone, checking
`MFA and awareness training` under `Ransomware` under column A removes the
whole chart, axes included, and leaves the grey chart background until the new
chart is drawn. With a comparison card shown, the chart stays. The user
approved the fix below on 2026-12-26.

The cause is in `LECChartState.drawn`. The curve cache holds the last answer,
keyed by the selection each valuation repeats. Checking the mitigation changes
column A's selection at once. The request for the new selection is sent after
`FetchDebounceMillis` and answered later. Until then the cache holds no
valuation for the new selection, so `drawn` gives no curve for column A. With
`Ransomware` under A the only curve, the drawn map is empty, its state is
`Loaded`, and the chart is built from no curves. `ChartFrames` draws that
specification as the next chart, which is the grey background. In Overlay with
a comparison card, `combinedSpecSignal` builds the chart from every side's
curves, so the specification is not empty.

The rule: a shown column whose selection the answer does not hold has no
answer yet, so the card's curves are `Loading`. `ChartFrames` keeps the drawn
chart on `Loading`, as MTR-D-45 states.

`modules/app/src/main/scala/app/state/LECChartState.scala`:

```scala
  /** The curves to draw: for each column of `requested` not in `hidden`, the
    * curve of each of its nodes under its sent selection. `None` while a shown
    * column's sent selection has no valuation in `curves`, because the answer
    * to the request naming it has not arrived. A column whose selection cannot
    * be sent is left out. A node's curves are in column order.
    */
  def drawn(
    requested: Map[GridColumn, (MitigationSelection, Set[NodeId])],
    hidden:    Set[GridColumn],
    held:      Set[MitigationId],
    curves:    Map[MitigationSelection, Map[NodeId, LECNodeSeries]]
  ): Option[Map[NodeId, List[(GridColumn, LECNodeCurve)]]]
```

`drawnCurves` composes it with the cache through `LoadState.flatMap`, with
`None` read as `Loading`:

```scala
      .map { (cacheState, asked, hidden, held) =>
        cacheState.flatMap(curves => LECChartState.drawn(asked, hidden, held, curves).map(LoadState.Loaded(_)).getOrElse(LoadState.Loading))
      }
```

This covers the single chart, which reads `drawnCurves`.

In Overlay, `combinedSpecSignal` in
`modules/app/src/main/scala/app/views/AnalyzeView.scala` combines the visible
sides. A side is one visible card's `drawnCurves` with its checked nodes. The
user ruled on 2026-12-27 that the combination decides from each side's state,
through a named function in the `AnalyzeView` object:

```scala
  /** Whether the Overlay chart can be built: `Loaded` when every side holding
    * a checked box has its answer, `Loading` while one has not, `Failed` with
    * the first failure in side order, `Idle` when no side holds a checked box.
    * {{{
    * arrival(Vector((Loaded(curves), Set(n1)), (Idle, Set(n2))))   // Loading: the second side's request is due
    * arrival(Vector((Loaded(empty), Set(n1))))                     // Loaded(()): every checked column is hidden
    * arrival(Vector((Failed(f), Set.empty)))                       // Idle: the side holds no checked box
    * }}}
    */
  private[views] def arrival(sides: Vector[(LoadState[DrawnCurves], Set[NodeId])]): LoadState[Unit]
```

A side with no checked node takes no part. A side with a checked node has not
arrived while its curves are `Loading`, and while they are `Idle`, because its
request is sent `FetchDebounceMillis` after its grid changed.
`combinedSpecSignal` is `arrival(sides).map(_ => LECSpecBuilder.buildFromSeries(...))`.
Three cases follow. A newly added comparison card keeps the drawn overlay
until its curves arrive, and the overlay is drawn once. With every side's
answer held and every checked column hidden, the chart is built from no curve,
as MTR-D-58 states, where the combination was `Loading` with no request in
flight. A card with nothing checked whose tree read failed no longer fails the
chart.

In Side by side, `sideBySideSpecs` gives every shown panel whose card holds a
checked box `Loading` while one such panel has not arrived. A panel has not
arrived while its curves are `Loading` or `Idle`, as for a side of `arrival`.
Otherwise a panel whose curves are `Loading` leaves the shared axes, and every
other panel is drawn again on other axes until its answer arrives. The user
ruled on 2026-12-29 that a failed panel does not end the wait: the panels that
have their answers stay `Loading` until every loading panel arrives. The
failed panel is `Failed` at once, and it adds no curve to the axes. A shown
panel whose card holds no checked box draws no chart, so it stays on its hint
throughout. The function `panelCharts` in the `AnalyzeView` object holds this
rule, visible to the `views` package with its types `PanelInput` and
`PanelCharts`, and
`modules/app/src/test/scala/app/views/AnalyzeViewPanelChartsSpec.scala` tests
it.

Structure check. No action (none): `panelCharts` is a plain function of the
panels' inputs. Its wait is a predicate over the shown panels, and it does not
read `arrival`, whose order puts `Failed` after `Loading`. Tested with a
loaded, a failed and a loading panel, which give `Loading`, `Failed` and
`Loading`.

Structure check. No action (holds, aggregation): each side maps to one state,
and the states combine by the highest in the order `Idle`, `Loaded`,
`Loading`, `Failed`. `Idle` is the neutral element. Tested with no side, which
gives `Idle`, and with a `Loaded`, a `Loading` and a `Failed` side grouped two
ways, which give `Failed` both ways. The order of the sides decides only which
failure is reported: the first, with the baseline before the comparison cards.

Family search. No action (keep): `arrival` replaces the two matches of
`combinedSpecSignal`.
`grep -rnE "collectFirst \{ case LoadState.Failed|contains\(LoadState.Loading\)" modules/app/src/main/scala`
returned those lines alone.

Structure check. No action (holds): `drawn` is a partial function from the
answer to the drawn curves, and `LoadState.flatMap` composes it with the
cache's state. `Loaded(c).flatMap(f)` is `f(c)`, and `Idle`, `Loading` and
`Failed` pass unchanged. Tested with a `Loaded` cache holding the Inherent
valuation alone while column A asks for the selection holding a mitigation:
the result is `Loading`, where it was an empty `Loaded`.

Family search. No action (reuse): `LoadState.flatMap` does the composition. No
action (keep): `drawn` stays the one function that turns an answer into the
drawn curves, and only its result type changes. No type is added.

`LECChartStateSpec`: the four `drawn` tests expect the same maps in `Some`. Two
tests are added: a shown column whose selection the answer does not hold gives
`None`, and a hidden column whose selection the answer does not hold leaves the
shown columns drawn. A selection `sentSelection` refuses cannot be built,
because `Selected` is bounded when it is built, so that branch has no test.
A new spec, `modules/app/src/test/scala/app/views/AnalyzeViewArrivalSpec.scala`,
holds the tests of `arrival`: the three cases above and the two inputs of the
structure check.

### MTR-D-58 — a chart with checked boxes and no curve keeps its axes and its legend's width

The user ruled on 2026-12-27 that two states of the chart area are different.
With no box checked, nothing was asked, and the area shows the hint. With
boxes checked and no curve left to draw, something was asked and the answer is
no curves. The chart then shows its axes and no curve. Two routes reach that
state: every column holding a checked box is hidden, or the card is pinned to
a commit whose tree holds none of the checked nodes. Until now the state drew
the text "No data available" with no axes.

The axes are those of the last chart that had a curve, so hiding the last
column moves no axis. Vega rounds the end of the loss axis up to a round
number, and it rounds both charts alike. The chart with curves sets
`domainMin` and takes its end from the data, and the chart with fixed axes
sets `domain` to the value `PinnedAxes.fromCurves` computes from the same
data. The other layers of both charts give the loss scale the `nice` rule,
which does the rounding. A headless render of both charts on 2026-12-27, with
a largest loss of 4 730 000, gave the axis 0 to 5 000 000 in both.

The legend sits right of the plot and takes its width from its label texts, so
a chart with no legend has a wider plot. The empty chart therefore keeps the
legend entries of the last chart that had a curve, and draws their symbols,
labels and title with opacity 0. The empty chart is built by the same code as
the chart with curves, from the kept series with their points removed, so its
layers, its scales and its legend are the same. The same render verified the
two premises about Vega: a legend is drawn from a scale's stated domain when
the chart has no data, and a legend takes opacity 0 for its symbols, labels
and title and keeps its width. Both charts were 802.5 pixels wide.

One case differs by 4 pixels. Where the largest loss is itself the round
number the axis ends at, the curve's line reaches the plot's right edge, and
Vega places the legend 4 pixels further right for it. The empty chart has no
line there, so its plot is 4 pixels wider in a chart that fills its box.

`modules/app/src/main/scala/app/chart/LECSpecBuilder.scala`:

```scala
/** The last chart that had a curve: its axes, and its series, whose legend
  * entries a chart with no curve keeps. */
final case class KeptChart(axes: PinnedAxes, series: Vector[ChartSeries])

object KeptChart:
  /** What a chart keeps after `series`: their axes and themselves when a
    * series has a point, else `previous`. `None` when no box is checked.
    * {{{
    * next(Some(kept), anyChecked = true,  Vector.empty)   // Some(kept)
    * next(Some(kept), anyChecked = false, Vector.empty)   // None
    * }}}
    */
  def next(previous: Option[KeptChart], anyChecked: Boolean, series: Vector[ChartSeries]): Option[KeptChart]
```

`LECSpecBuilder.buildFromSeries` takes one more parameter after `pinned`, with
no default:

```scala
    kept: Option[KeptChart],
```

`LECSpecBuilder.series` gives the series of one card's curves. A caller hands
them to `buildFromSeries` and to the scan that keeps the chart:

```scala
  /** The series of one card's `curves`, each with the series id and the
    * label its node and column give. */
  def series(curves: Vector[(LECNodeCurve, GridColumn, HexColor)], matched: Set[NodeId], origin: Option[String]): Vector[ChartSeries]
```

`buildFromSeries` has three cases where it had two. With a point on some
series, it builds the chart as now. With no series, it draws the axes
`pinned` gives, or else those of `kept`, with the legend entries of `kept`
invisible, and with neither it draws "No data available". With series that
hold no point, it draws "No data available".

Each chart keeps its own value through a signal scan. The step of every scan
is `KeptChart.after` of MTR-D-59, which is `KeptChart.next` over series that
may not have loaded. `LECChartState` keeps the single chart's. `AnalyzeView`
keeps the Overlay chart's, and one for each Side by side panel. A Side by side
panel with no curve takes the axes the panels share through `pinned`. Where no
panel has a curve, `pinned` is the shared axes last computed, kept the same
way. The Overlay chart keeps nothing while the baseline card's own chart is
shown, which keeps its own. The scans carry these types: `ChartInputs` of
MTR-D-59, in the `app.chart` package, and `PanelInput`, `PanelCharts` and
`PanelsKept` in the `AnalyzeView` object, visible to the `views` package for
their tests. The scan steps
`overlayKeptAfter` and `panelsKeptAfter` in the `AnalyzeView` object are
visible to that package too. Each scan is observed for as long as its owner
lives, so a kept chart follows the card's state whichever chart is on screen.

The leaf form's preview in the Design view is not changed. It shows "Enter
distribution parameters to see a preview" while no parameter is entered, which
is the state in which nothing was asked.

Structure check. No action (none): `KeptChart.next` is a plain function, the
step of a scan. Tested with no box checked, which gives `None`, with no
series, which gives `previous`, and with a series holding a point, which gives
its axes and the series.

Family search. No action (reuse): `ChartSeries` carries the legend entry's
series id and its two text lines, so no entry type is added. No action (keep):
`KeptChart` stays a new type. The nearest members are `lastStructure` and
`lastHeld` in `LECChartState`, which keep the last loaded value, and neither
computes axes or resets when no box is checked. No action (keep): `kept` stays
a parameter beside `pinned`, because the kept axes passed as `pinned` would
fix the axes of a chart with curves.

Structure check, for the members the scans add. No action (none):
`overlayKeptAfter` and `panelsKeptAfter` are steps of a scan, plain functions.
`panelsKeptAfter` was tested with panels that draw a curve and then draw none,
which keeps the axes and both charts, and with no checked box on any shown
panel, which gives nothing kept. `overlayKeptAfter` was tested with the
baseline card's own chart shown, which gives `None`. No action (holds,
aggregation): `lastLoaded` in the `LECChartState` object folds the states of a
signal under "the last loaded value wins", with `None` as the neutral element.
For a `Loading` state after a `Loaded` one, its step
`read.toOption.orElse(previous)` gives the loaded value. It is private and has
no test of its own. No action (none): `withoutPoints` and the third case of
`buildFromSeries` are plain functions.

Family search, for the same members. Action (generalise), taken by MTR-D-59:
one type, `ChartInputs`, holds what each of the three charts is drawn from. No
action (keep): `PanelInput`, `PanelCharts` and `PanelsKept` each hold what one
step of the panel scan reads or writes, and
`grep -rnE "case class [A-Za-z]+\(axes: Option\[PinnedAxes\]" modules/app/src/main/scala`
returned those two alone. No action (keep): `LegendOpacity` is a closed set of
two cases, and
`grep -rn "enum .*Opacity" modules/app/src/main/scala` returned it alone.
Action (replace), taken: `lastLoaded` replaces the two scans `lastStructure`
and `lastHeld` wrote out.

Tests. `LECSpecBuilderSpec` gains the three cases of `buildFromSeries` and the
three inputs of `KeptChart.next`, and its two calls of the builder pass
`kept = None`. `AnalyzeViewPanelChartsSpec` tests `panelsKeptAfter` and
`overlayKeptAfter`.

### MTR-D-59 — five duplicates the routine reviews found are removed

The first routine review of 2026-12-29 found four jobs written at more than
one site. The second found a fifth: three types held what a chart is drawn
from. The user approved each removal on 2026-12-29.

`modules/app/src/main/scala/app/chart/VegaSpecShared.scala` gets a chart's
size, which `emptyMessageSpec` and `LECSpecBuilder`'s chart both wrote:

```scala
  /** A chart dimension: the Vega value that fills the chart's box when
    * `responsive`, else `pixels`. */
  def sizeField(responsive: Boolean, pixels: Int): js.Any
```

`modules/app/src/main/scala/app/chart/LECSpecBuilder.scala` gets one type for
what a chart is drawn from, and the `KeptChart` companion gets the step that
three scans wrote:

```scala
/** What a chart is drawn from: whether a card it draws holds a checked box,
  * and its series in the state of their curves. */
final case class ChartInputs(anyChecked: Boolean, series: LoadState[Vector[ChartSeries]])

object KeptChart:
  /** What a chart keeps after `inputs`: `next` over their series once
    * loaded. Series that have not loaded leave the chart kept as it is, or
    * drop it when no box is checked. */
  def after(previous: Option[KeptChart], inputs: ChartInputs): Option[KeptChart]
```

`LECChartState.keptAfter` and `AnalyzeView.panelKeptAfter` are deleted.
`ChartInputs` replaces three types: the private `ChartInputs` of the
`LECChartState` object, and `OverlayChart` and `PanelChart` of the
`AnalyzeView` object. Each site builds its series once, where it builds its
`ChartInputs`, and the three charts call `LECSpecBuilder.buildFromSeries` on
them. `LECSpecBuilder.build` is deleted, because no site calls it. These
signatures in the `AnalyzeView` object change with the type:

```scala
  private[views] final case class PanelCharts(axes: Option[PinnedAxes], baseline: ChartInputs, slots: Vector[ChartInputs])
  private[views] def overlayKeptAfter(previous: Option[KeptChart], chart: Either[LoadState[js.Dynamic], ChartInputs]): Option[KeptChart]
```

`panelCharts` sets `anyChecked` to "the panel is shown and its card holds a
checked box". No behaviour changes.

`modules/app/src/main/scala/app/core/ZJS.scala` gets the write that five sites
wrote, in `ScenarioListState` twice, `TreeHistoryState`, `LECChartState` and
`ChangedNodesState`:

```scala
  extension [A](events: EventStream[A])
    /** Writes each event into `target`, except an event equal to the value
      * `target` holds, which would notify its observers for no change. The
      * held value is sampled in the graph when the event arrives. */
    def writeChangedInto(target: Var[A])(using Owner): Unit
```

`modules/app/src/main/scala/app/components/BranchBar.scala` has one constant,
`Hidden`, for the CSS `display` value `"none"`, where `HiddenMenu` and
`HiddenToolbar` both held it.

Structure check. No action (none): `sizeField` is a plain function. No action
(none): `after` is the step of a scan. Tested with `Loading` series and a box
checked, which gives `previous`. No action (holds, representable against
meaningful): `ChartInputs` holds two times four value shapes. With
`anyChecked` false the chart draws nothing and keeps nothing, whatever the
state of the series. With it true, each of the four states has its own
meaning. No action (none): `writeChangedInto`
subscribes and writes. Tested with the events 1, 1, 2, 2, 1 into a `Var`
holding 0, which writes 1, 2, 1.

Family search. Action (generalise), taken: `sizeField` covers the two lines of
`emptyMessageSpec` and the local function of `LECSpecBuilder`.
`grep -rn '"container"' modules/app/src/main/scala` returned those sites
alone. Action (replace), taken: `after` replaces the bodies of `keptAfter`,
`panelKeptAfter` and one arm of `overlayKeptAfter`. Action (generalise),
taken: `OverlayChart`, which held a checked flag and series in their state,
becomes `ChartInputs` and covers the single chart and the panels. Action
(replace), taken: `writeChangedInto` replaces the five copies. No action (keep): the two writes
in `TreeViewState`'s refresh stay, because one event there writes two `Var`s.

Tests. `VegaSpecSharedSpec` tests `sizeField`, `LECSpecBuilderSpec` tests
`after`, and a new spec, `modules/app/src/test/scala/app/core/ZJSSpec.scala`,
tests `writeChangedInto`. The panel tests of `AnalyzeViewPanelChartsSpec`
compare each panel's series, where they compared its curves paired with
colours, and one test states `anyChecked` for a panel in each state.

### Files

Every file below is on the inventory.

- `modules/app/src/main/scala/app/components/CurveSampleToggle.scala`
- `modules/app/src/main/scala/app/chart/PaletteData.scala` and
  `modules/app/src/test/scala/app/chart/ColorAssignerSpec.scala`
- `modules/app/src/main/scala/app/chart/LECSpecBuilder.scala` and its spec
- `modules/app/src/main/scala/app/views/TreeDetailView.scala` and its spec
- `modules/app/src/main/scala/app/views/AnalyzeView.scala` and
  `modules/app/src/test/scala/app/views/AnalyzeViewSeedSpec.scala`
- `modules/app/src/main/scala/app/views/LECChartView.scala`
- `modules/app/src/main/scala/app/views/DistributionChartView.scala`
- `modules/app/src/main/scala/app/state/DistributionChartState.scala`
- `modules/app/src/main/scala/app/state/ChartFrames.scala` and its spec
- `modules/app/src/main/scala/app/views/ChartFramesView.scala`
- `modules/app/styles/app.css`
- `modules/app/src/main/scala/app/state/LECChartState.scala`,
  `modules/app/src/test/scala/app/state/LECChartStateSpec.scala` and
  `modules/app/src/test/scala/app/state/TreeHistoryStateSpec.scala`
  (MTR-D-52, MTR-D-55, MTR-D-57)
- `modules/app/src/main/scala/app/components/Popover.scala` and
  `modules/app/src/main/scala/app/components/FormInputs.scala` (MTR-D-54)
- `modules/app/src/main/scala/app/chart/ColorAssigner.scala`,
  `modules/app/src/main/scala/app/chart/CompareColorAssigner.scala`,
  `modules/app/src/test/scala/app/chart/CompareColorAssignerSpec.scala` and
  `modules/app/src/main/scala/app/state/TreeViewState.scala` (MTR-D-55)
- `modules/app/src/main/scala/app/state/LoadState.scala`,
  `modules/app/src/test/scala/app/state/LoadStateSpec.scala`,
  `modules/app/src/main/scala/app/state/TreeHistoryState.scala`,
  `modules/app/src/main/scala/app/state/ScenarioListState.scala`,
  `modules/app/src/main/scala/app/components/BranchBar.scala`,
  `modules/app/src/main/scala/app/components/SlotPalettePicker.scala`,
  `modules/common/src/main/scala/com/risquanter/register/domain/data/RiskTree.scala`,
  `modules/server/src/main/scala/com/risquanter/register/services/QueryServiceLive.scala`,
  `modules/server/src/main/scala/com/risquanter/register/services/cache/MitigationScopeResolver.scala`,
  `modules/server/src/main/scala/com/risquanter/register/services/pipeline/InvalidationHandler.scala`
  and
  `modules/server/src/main/scala/com/risquanter/register/foladapter/RiskTreeKnowledgeBase.scala`
  (MTR-D-56)
- `modules/app/src/test/scala/app/views/AnalyzeViewArrivalSpec.scala` and
  `modules/app/src/test/scala/app/views/AnalyzeViewPanelChartsSpec.scala`
  (MTR-D-57, MTR-D-58)
- `modules/app/src/main/scala/app/chart/VegaSpecShared.scala`,
  `modules/app/src/test/scala/app/chart/VegaSpecSharedSpec.scala`,
  `modules/app/src/main/scala/app/core/ZJS.scala`,
  `modules/app/src/test/scala/app/core/ZJSSpec.scala` and
  `modules/app/src/main/scala/app/state/ChangedNodesState.scala` (MTR-D-59)

### Verification

`sbt app/test` is green. The browser checks below this section are carried
out again from check 10. Check 11 passed in the earlier run and is skipped:
check 10 sets up the mirrored card, and check 12 follows it. These are added:

- The chart has one legend. Each entry shows its column's marker, in the
  curve's colour, before the curve's name. No legend is titled "Selection".
- A click on `Cyber`'s name shows its three leaves, and a second click hides
  them. A click on `Ransomware`'s name changes no row.
- A comparison card set to Mirror, with `Cyber` checked on the baseline, shows
  `Cyber` without a click: `Enterprise` is expanded on the card.
- Choosing another tree or scenario on a card leaves the chart on screen until
  the new one appears. No white area shows. The same holds for the leaf form's
  preview in the Design view.
- On a mirrored card, a cell, a mitigation control, `+` and `×` each show the
  mirror sentence in the blue box, and no grey box.
- Checks 50 and 51 as now worded: a mitigation row holds a checkbox, and a
  Mitigations line applied at some nodes shows the checkbox's mixed state.
- Every card's action row starts with Pin curves, followed by the copy
  button.
- On a mirrored comparison card, the reason box of the `×` beside column A
  opens above the button and runs right from its left edge, like every other
  reason box. It shows its whole border. Scrolling the table sideways while
  the pointer rests on the button keeps the box above the button.
- A mitigation row's checkbox has the frame and the width of the curve control
  above it. It shows a check mark while checked, and the Mitigations line shows
  a dash where the mitigation applies at some of its nodes.
- With `Cyber` checked under Residual, checking `Ransomware` shows no text
  above the chart's title at any moment.
- Under column A with `Ransomware` drawn, checking `MFA and awareness training`
  in its row under `Ransomware` turns the curve and its cell's control to an
  Emerald shade. The row's square opens a picker, and a pick there colours the
  curve. The node cell's square still shows the curve's own colour, and a pick
  there shows once the mitigation is unchecked. With the curve not drawn, both
  squares are disabled. The Mitigations line has no square.
- In Overlay, a comparison card's mitigated curve shows the colour its card
  shows.
- With the baseline card alone, column A added and `Ransomware` drawn under A,
  checking and unchecking `MFA and awareness training` under `Ransomware`
  keeps the axes and percentages on screen until the new curve replaces the
  old one. The same holds with `Ransomware` also under Inherent, and with a
  comparison card added (MTR-D-57).
- In Overlay, with one comparison card drawing a curve, a click on that card's
  eye removes its curve from the chart (MTR-D-45).
- In Overlay, with `Cyber` checked under Inherent on the baseline and on one
  comparison card, hiding Inherent on both cards leaves the axes and no curve.
  The copy button then adds a card, and the chart is drawn once, when the new
  card's curves arrive (MTR-D-57).
- Hiding the last column that draws a curve keeps the last label and the end
  of the loss axis, the top label of the probability axis, and the size of the
  plot area. No legend entry is visible (MTR-D-58).
- With no box checked, the chart area shows the hint and no axes (MTR-D-58).
- On the baseline card, check `Cyber` under Inherent. Add a comparison card
  and choose Side by side. Uncheck `Cyber`, check `Fraud` under Inherent, and
  hide the Inherent column. Click the comparison card's eye. The single chart
  shows axes and no curve, and its loss axis ends where `Fraud`'s curve ended,
  not where `Cyber`'s did (MTR-D-58).

The browser checks 1 to 13 passed in the earlier runs, and so did the four
additions on the legend, the click on a name, the mirrored card's nodes and the
action row, and the addition on the text above the chart's title. The checks of the 13-node limit, 14 and 15, are carried out in the
enterprise workspace: the walkthrough's tree holds 11 nodes. Checks 16 onward
are outstanding.

---

## The query answer has no `sampleSize`, and no text says "BCG"

A review of the user documentation on 2026-12-29 found two things in the code
that a reader cannot interpret. The user ruled both the same day.

- **MTR-D-60.** `QueryResponse` loses its field `sampleSize`.
- **MTR-D-61.** The expression "BCG" goes from the form's label, from every
  comment and from every test title. The form's lognormal option reads
  "Lognormal (90% range)".

### `sampleSize`

`QueryResponse` is the answer of `POST /w/{key}/risk-trees/{treeId}/query`.
`QueryResponseBuilder.from` fills two of its fields from one value:

```scala
      rangeSize       = output.rangeElements.size,
      sampleSize      = output.rangeElements.size,
```

vql-engine, the query engine, can evaluate a query on a sample of its range,
under `EvaluationMode.Sampled`. `sampleSize` was the place for that sample's
size. `QueryServiceLive` passes `EvaluationMode.Exact`, so the two fields are
equal in every answer. The browser reads `rangeSize` and never `sampleSize`. A
field for sampled evaluation is added when sampled evaluation is.

`modules/common/src/main/scala/com/risquanter/register/http/responses/QueryResponse.scala`.
This replaces the `QueryResponse` block of Part C:

```scala
/** Result of evaluating a proportional query over a risk tree.
  *
  * A query such as "at least 2/3 of leaves have P95 above 5M" produces
  * a boolean verdict together with the actual proportion and the specific
  * nodes that matched, so the frontend can highlight them in the tree.
  *
  * @param satisfied       true when the actual proportion meets the quantifier threshold
  * @param proportion      fraction of in-scope nodes that satisfy the condition (0.0–1.0)
  * @param rangeSize       total number of nodes the quantifier ranges over
  * @param satisfyingCount how many of those nodes satisfy the scope condition
  * @param matches         the nodes that satisfied the condition, largest figure
  *                        first, equal figures by node id
  * @param queryEcho       the query's text as the request sent it
  */
final case class QueryResponse(
  satisfied: Boolean,
  proportion: Double,
  rangeSize: Int,
  satisfyingCount: Int,
  matches: List[QueryMatch],
  queryEcho: QueryText.QueryText
)
```

`modules/server/src/main/scala/com/risquanter/register/foladapter/QueryResponseBuilder.scala`.
The signature of `from` is unchanged, and its body loses one line:

```scala
  def from(output: EvaluationOutput[Value], queryEcho: QueryText.QueryText, matches: List[QueryMatch]): QueryResponse =
    QueryResponse(
      satisfied       = output.satisfied,
      proportion      = output.proportion,
      rangeSize       = output.rangeElements.size,
      satisfyingCount = output.satisfyingElements.size,
      matches         = matches,
      queryEcho       = queryEcho
    )
```

Structure: none. A field is removed, and `from` stays a plain function of its
three arguments. Family search: no member is added.

The tests:

- `modules/server/src/test/scala/com/risquanter/register/foladapter/QueryResponseBuilderSpec.scala`:
  the test "sampleSize equals rangeSize in exact mode" is deleted. Its one
  assertion compares the removed field with `rangeSize`, so nothing is left for
  it to state.
- `modules/app/src/test/scala/app/state/AnalyzeQueryStateSpec.scala`: the two
  constructions lose their fourth argument.

```scala
    QueryResponse(satisfied, 1.0, 1, 0, Nil, echo)
```

```scala
    QueryResponse(true, 1.0, 1, 1, List(QueryMatch(matched, 5L)), echo)
```

On the wire, the answer loses the key `sampleSize`. No script under `examples/`
and no suite under `tests/` reads it.

### "BCG"

"BCG" abbreviates business-case-generator, an earlier project the lognormal fit
was taken from. The name states nothing about the fit.
`docs/user/TERMINOLOGY.md` 1.4 states what the fit is: two loss bounds are read
as the 5th and the 95th percentile, which is a 90% confidence interval, and a
lognormal curve is fitted through them.

`modules/app/src/main/scala/app/state/DistributionMode.scala`, in `label`:

```scala
    case Lognormal => "Lognormal (90% range)"
```

Each of these comments and test titles loses the expression and keeps its
statement.

- `modules/common/src/main/scala/com/risquanter/register/domain/data/DistributionShape.scala`:
  - "Lognormal: the BCG method fitted to a 90% confidence interval." becomes
    "Lognormal: a lognormal curve fitted through the two bounds of a 90%
    confidence interval."
  - "Fixed by the BCG method rather than configurable." becomes "Fixed by the
    fitting method rather than configurable."
  - In the scaladoc of `resolve`, "the BCG confidence level for a lognormal"
    becomes "`LognormalConfidenceInterval` for a lognormal".
- `modules/common/src/main/scala/com/risquanter/register/domain/data/Provenance.scala`:
  - "lognormal (BCG 90% CI)" becomes "lognormal (the two bounds of a 90%
    confidence interval)".
  - "Lognormal distribution parameters using the BCG 90% CI approach." becomes
    "Lognormal distribution parameters: the two bounds and the confidence level
    they are read at."
- `modules/server/src/main/scala/com/risquanter/register/simulation/LognormalDistribution.scala`:
  - The two lines "BCG Implementation Reference:" and "BCG uses the formula for
    90% CI (5th to 95th percentile):" become "The parameters are fitted to a
    90% CI (5th to 95th percentile):".
  - "Matches BCG's implementation using 90% CI (5th to 95th percentile)."
    becomes "Reads the bounds as a 90% CI (5th to 95th percentile)."
- `modules/server/src/main/scala/com/risquanter/register/simulation/LognormalHelper.scala`:
  - The line "BCG Implementation Note:" is deleted.
  - "Returns LognormalDistribution directly (BCG approach), not Metalog
    approximation." becomes "Returns a `LognormalDistribution` directly, not a
    metalog approximation."
  - "Matches BCG's implementation using 90% CI (5th to 95th percentile)."
    becomes "Reads the bounds as a 90% CI (5th to 95th percentile)."
- `modules/server/src/main/scala/com/risquanter/register/configs/Configs.scala`:
  "Configuration layer factory utilities following BCG pattern." becomes
  "Configuration layer factory utilities."
- `modules/common/src/test/scala/com/risquanter/register/domain/data/DistributionShapeSpec.scala`:
  the title "a lognormal resolves to its two bounds and the BCG confidence
  level" becomes "a lognormal resolves to its two bounds and the 90% confidence
  level".
- `modules/server/src/test/scala/com/risquanter/register/simulation/DistributionMathSpec.scala`:
  the titles "BCG formula - P05 matches lower bound" and "BCG formula - P95
  matches upper bound" become "lognormal fit - P05 matches lower bound" and
  "lognormal fit - P95 matches upper bound".

### Documents

- `docs/user/API-GUIDE.md`: the example answer loses `"sampleSize": 4,`, and the
  two sentences on `sampleSize` go.
- `docs/user/UI-GUIDE.md`: the option is named "Lognormal (90% range)", and the
  sentence on "BCG" goes.
- `docs/dev/decision-records/ADR-028-appendix-technical-design.md`, the
  response example: the line `"sampleSize": 25,` goes.
- `docs/dev/decision-records/ADR-037-in-code-constants.md`: its code sample
  quotes the comment on `LognormalConfidenceInterval`, and takes the new
  wording.
- `docs/dev/plans/PLAN-QTOL-QUANTIFIER-TOLERANCE.md`: its list of the answer's
  fields loses `sampleSize`.

The span attribute `query.sample_size` in the appendix's section 9 is not this
section's. The service emits no such attribute, and
`docs/dev/plans/PLAN-OBS-TELEMETRY-NAMING.md` owns that section.
`docs/user/TERMINOLOGY.md` and `docs/dev/CONCEPTS.md` name neither `sampleSize`
nor "BCG", so neither changes.

### ADR alignment

- **ADR-038** (response shapes). Compliant. The answer stays an object, and the
  removal adds no field. Its §3, "No Raw Primitive Where a Refined Type
  Exists", already bears on the fields that stay: `proportion`, `rangeSize` and
  `satisfyingCount`.
- **ADR-028** (query evaluation) and its appendix. Compliant. The record names
  `QueryResponse` as the "Shared response type (JVM + JS)" and states no field.
  The appendix's example is corrected, as listed above.
- **ADR-040** (analysis read contract). Compliant. Its §1 states that a query's
  "request body and its answer are ruled by ADR-028".
- **ADR-017** (tree API). Compliant. Its HTTP surface table lists the route and
  its request, and no answer shape.
- **ADR-037** (constants and closed sets). Compliant. The label stays the one
  spelling in `DistributionMode.label`, in the companion of the type that owns
  it.
- **ADR-036**, **ADR-035**, **ADR-010**, **ADR-001** (confidential identifiers,
  error leakage, errors, validation). Compliant. The change removes one `Int`
  from an answer and adds no identifier, error, input or type.

### Open decisions

None.

### Files

`QueryResponse.scala`, `QueryResponseBuilder.scala` and `LognormalHelper.scala`
are on the inventory. `DistributionMode.scala`, `DistributionShape.scala`,
`Provenance.scala`, `LognormalDistribution.scala` and `Configs.scala` are added
to it. The four test files are reached through their modules' source files on
the inventory.

### Verification

```bash
sbt 'commonJVM/test; server/test; tmCheck/test'
sbt app/test
sbt "serverIt/test"
```

Expected: all pass. `serverIt/test` is in the list because its specs decode
`QueryResponse`.

```bash
grep -rnI "BCG\|sampleSize" modules/*/src docs/user docs/dev/decision-records
```

Expected: no line.

In the browser: the leaf form's distribution options read "Metalog (expert
estimate)" and "Lognormal (90% range)".

---

## Browser checks

These are the checks in the browser that Parts B, B2, C and F name, in one
order. The user carries them out. The plan closes when every one passes.

### The data

Two workspaces hold the data.

- **The walkthrough's workspace.** `examples/demo-mitigations-curl.sh` builds
  it. Its tree, Regional Bank Risk Register, holds 11 nodes: 4 portfolios and
  7 leaves. `main` holds 3 commits and no mitigation. The scenario
  `with-controls` holds 7 commits and 4 mitigations. Every check below runs
  on it, except the two named under "The 13-node limit".
- **The enterprise workspace.** `examples/demo-enterprise-curl.sh` builds it.
  Its tree, on `main` only, holds 32 nodes: 11 portfolios and 21 leaves. The
  walkthrough's tree has fewer than 14 nodes and fewer than 14 leaves, so it
  cannot reach the limit of 13. That limit is `LECChartState.MaxCheckedNodes`.

Two checks change their tree: deleting a node and deleting the active
scenario. They run on a scenario `scratch`, forked from `with-controls` in
the browser, so `with-controls` stays as the walkthrough describes it.

Two queries were written for these checks and run against the walkthrough's
tree:

- **Query A** matches the three leaves under Operations: Cloud Outage,
  Payment Fraud and Key Supplier Failure.

  ```
  Q[>=]^{1/4} x (leaf(x), child_of(x, node_named("Operations")))
  ```

- **Query B** matches Regulatory Fine alone.

  ```
  Q[>=]^{1/10} x (leaf(x), child_of(x, node_named("Compliance")))
  ```

### Setup

1. Start the persistent stack and build both workspaces:

   ```bash
   docker compose --profile persistence --profile frontend --env-file .env.irmin up -d --wait
   ./examples/demo-mitigations-curl.sh
   ./examples/demo-enterprise-curl.sh
   ```

   Each script ends with an `Open in app` line, and that line holds the
   workspace's address.
2. Open the walkthrough's address and choose **Analyze**.
3. **Run is blocked before a tree is chosen** (MTR-D-18). Before choosing a
   tree, **Run** is disabled, and its hover box says why. The **Load Trees**
   band is above the query panel.
4. On the baseline card choose `with-controls` and then Regional Bank Risk
   Register.

### Part B — the grid

5. **Rows.** Each mitigation row under a node starts one level to the right of
   its node. A row shows the hover background under the pointer. `Cyber` has a
   `Cyber insurance` row. `Ransomware`, `Data Breach` and `Phishing` each have
   a `MFA and awareness training` row.
6. **The second worked example of Part B**, "What a card's state is". Each
   step gives the stated result:
   1. Add column A. Nothing is drawn.
   2. Click the control of `MFA and awareness training` on A's Mitigations
      line. Nothing is drawn.
   3. Check `Cyber` under Inherent. `Cyber` is drawn with circles.
   4. Check `Cyber` under A. `Cyber` is drawn twice, in orange with circles
      and in lime with squares (MTR-D-33).
   5. Click A's title. Only the circles stay.
   6. Click A's title again, so A is shown again.
7. **At most eight columns** (MTR-D-9). Add columns until F exists. The `+`
   button is then disabled.
8. **The sticky header.** Choose **Side by side** in the Load Trees title row,
   then scroll the table both ways. The header row and the name column stay in
   view.
9. Remove columns B to F with their `×`. Keep A.

### Part B — mirror and copy

10. Click **+ Compare tree**. On the new card choose `main` and then the same
    tree. Turn its Mirror on.
11. **The first worked example of Part B** (MTR-D-11). Before it, check
    `Cyber` under Inherent and under A on the baseline, and click A's title
    there so A is hidden. Then:
    1. Turn the card's Mirror off and on again. The card shows Inherent and A,
       `Cyber` checked under both, and A hidden.
    2. Click A's title on the baseline. A is shown on the baseline and stays
       hidden on the card.
    3. Click A's title on the card. A is shown on both.
    4. Check `Ransomware` under Inherent on the baseline. The card checks
       `Ransomware` under Inherent, and neither card's hidden marks change.
    5. Remove A on the baseline, then add a column. Both cards show a new A,
       not hidden.
12. **A mirrored card's controls.** The card's boxes, `+` and `×` are
    disabled, and each box's hover box carries the mirror sentence. Its column
    titles still hide and show.
13. **A copy.** Click the baseline's copy button. The new card shows the
    baseline's columns and checked boxes, and its Mirror is off. Remove both
    comparison cards.

### The 13-node limit

14. Open the enterprise workspace's address, choose **Analyze**, and choose
    its tree on the baseline card. Check 13 nodes under Inherent. Checking a
    14th is refused, and the limit notice shows.
15. Uncheck every box. Run a query that matches all 21 leaves:

    ```
    Q[>=]^{1/2} x (leaf(x), gt_prob(lec(x, 1, "inherent"), 0.01))
    ```

    13 leaves are checked and 21 are marked, and the limit notice shows
    (MTR-D-13). Return to the walkthrough's workspace with the baseline on
    `with-controls`.

### Part B2 — every chosen comparison card takes part

16. Add a comparison card on `with-controls` and Regional Bank Risk Register,
    the baseline's own place. It fills with the baseline's boxes, and with
    **Overlay** chosen the legend lists both cards.
17. Add a second comparison card. Its two selects offer the first card's branch
    and tree.
18. Set the first card to `main`. Switch the baseline's branch to `main`. The
    first card's selects stay as they were. Switch the baseline back to
    `with-controls`, and remove both comparison cards.

### Part C — the worked example on the walkthrough's tree

19. Uncheck every box on the baseline. Each step gives the stated result.
    Every curve drawn is under Inherent, so it is a shade of orange, the
    first card's Inherent family (MTR-D-33).

    | Step | Checked under Inherent | Marked | Drawn |
    |---|---|---|---|
    | run Query A | Cloud Outage, Payment Fraud, Key Supplier Failure, by the run | the same three | three curves |
    | uncheck Payment Fraud | Cloud Outage, Key Supplier Failure, by the run | the same three as before | two curves |
    | check Regulatory Fine | as before, and Regulatory Fine by the user | the same three as before | three curves |
    | run Query B | Regulatory Fine by the user | Regulatory Fine | Regulatory Fine |
    | switch Pin curves on, run Query A | unchanged | the three Operations leaves | Regulatory Fine |
    | switch Pin curves off, run Query B | Regulatory Fine by the user | Regulatory Fine | Regulatory Fine |

20. **A rewind runs the query again** (MTR-D-15). Run the walkthrough's
    residual query from step 9:

    ```
    Q[>=]^{2/3} x (leaf(x), gt_prob(lec(x, 500000, "residual"), 0.05))
    ```

    At the latest stop it marks three leaves. Click the third stop, which is
    before the mitigations. The query runs again, and it marks the six leaves
    the inherent query marks. Click the rightmost stop.

### Part C — Mirror carries the query

21. Switch the baseline to `main`. Add a comparison card on `with-controls`
    and Regional Bank Risk Register, and turn its Mirror on. Run the residual
    query. The baseline marks six leaves, because `main` holds no mitigation.
    The card marks three, its own matches (MTR-D-17).
22. Check `Enterprise` under Inherent on the baseline. The card checks
    `Enterprise` and keeps its three run boxes.
23. **Pin curves is blocked on the mirrored card** (MTR-D-20). Its hover box
    says to turn Mirror off.
24. Turn Mirror off. The card keeps its boxes, and its marks are cleared.

### Part C — a comparison card is filled once (MTR-D-23)

25. With the card from step 24 (Mirror off, on `with-controls`), click the
    refresh button in the Load Trees title row. Both cards keep their boxes.
26. Uncheck every box on the card. Click refresh. The card stays empty. Move
    the baseline's slider to its first stop. The card stays empty. Move the
    slider back to the rightmost stop.
27. Set the card's branch to `main`. It fills from the baseline's boxes.
28. Choose **Design**. In the **Scenarios:** toolbar switch to
    `with-controls`, and choose **⧉ Create from current…** with the name
    `scratch`. Back in **Analyze**, set the card's branch to `scratch`. It fills
    from the baseline. Check `Phishing` on the card if it is not checked.
29. In **Design**, on `scratch`, delete `Phishing` and click **Update Risk
    Tree**. Back in **Analyze**, click refresh. The card's `Phishing` box is
    gone. Remove the card.

### Part C — the pinned baseline (MTR-D-21, rules 9 and 10)

30. Set the baseline to `with-controls` and click an earlier stop. The branch
    picker and the tree picker are disabled, and their hover box says to
    return the slider to the latest version. The Load Trees refresh button
    works.
31. Click the rightmost stop. Both pickers are enabled.
32. Set the baseline to `scratch` and click an earlier stop. In **Design**,
    delete the scenario `scratch`. Back in **Analyze**, the baseline is on
    `main` at the latest stop, and its tree picker can be used.

### Part F — colours, the cell and the chart's text

33. Set the baseline to `with-controls` on the walkthrough's tree and click
    **Run**. Each matched leaf's Inherent cell shows a line with a circle, in
    a shade of orange. Every other cell shows an empty outline.
34. **A colour for each curve** (MTR-D-26, MTR-D-33). Click the Residual cell
    of one matched leaf. Its Residual cell shows a line with a triangle, in a
    shade of aqua. Its Inherent cell and its Inherent curve keep their shade.
35. The square beside that Residual cell's control is filled with the curve's
    colour (MTR-D-37). Click it and pick a colour. The Residual curve and its
    cell take the colour. The Inherent curve keeps its own.
36. **Hover** (rule 5). With the pointer over the Residual cell, only the
    Residual curve is emphasised. With the pointer over the leaf's name, both
    of its curves are. With the pointer over a curve in the chart, its cell is
    marked.
37. **The keyboard.** Tab to a cell and press Space. The curve is drawn or
    removed. The focused cell shows a focus ring.
38. Turn Mirror on for a comparison card. Its cells are disabled, and their
    hover text says the boxes mirror the baseline.
39. **The chart's text** (MTR-D-28). With no curve hovered, the chart shows
    its vertical lines and no text. With the pointer over a curve or a cell,
    that curve's labels and its no-loss text are shown, and can be read.
    Switch **Labels** off in the chart's control panel. No text is shown
    under the pointer either. Switch it on again.

### Part G — the card's colour, the highlight and the switches

These checks apply once Part G has landed.

40. **The card's colour** (MTR-D-29, MTR-D-30). Open the walkthrough's tree on
    `with-controls`. Check `Enterprise` under Inherent and under Residual.
    The Inherent curve is a shade of orange and the Residual curve a shade of
    aqua (MTR-D-33). Click **Run**. The matched leaves'
    curves are shades of orange too. Uncheck and check one matched leaf's
    Inherent cell. Its curve returns in the same shade.
41. **The match cell.** Each matched leaf's Inherent cell is yellow. Its
    orange line sample can be told from the yellow, for the lightest and for
    the darkest orange shade drawn.
42. **The highlight** (MTR-D-31). Before a run, **Highlight query matches** is
    disabled, and its hover text says why. After the run it is enabled and
    off. Switch it on. The matched leaves' curves stay in full, and both
    `Enterprise` curves fade with their markers and vertical lines. Move the
    pointer over an `Enterprise` cell. That curve is in full and the others
    fade. Move the pointer away. The highlight returns. Switch it off. Every
    curve is in full.
43. **The highlight with two cards.** Add a comparison card on `main` and run
    a query on it. With the switch on, the Overlay chart keeps each card's
    matched curves in full. In Side by side, each panel does.
44. **The comparison cards' colours.** The first comparison card is purple
    and the second is aqua. The palette reset on the baseline card returns it
    to orange.
45. **The switches** (MTR-D-32). The chart's eight controls, **Pin curves**
    on each card, the instant-validation control of the query pane and
    **Show preview** on the Design view's leaf form are switches. Each takes
    effect at the click. Tab to one and press Space. It flips, and it shows a
    focus ring.

### Part H — the pairs, the controls, the scenario control and the chart

Part H replaces checks 39, 41 and 44, and the checkbox steps of the Part B
checks: where one of those says to check a mitigation's box, click its
control.

46. **The first card's colours.** Add columns A and B, and draw `Cyber`
    under all four columns. The curves are orange, aqua, lime and red. None
    is dark.
47. **The later cards.** Add two comparison cards and do the same. The
    second card's curves are tangerine, emerald, blue and lemon. The third's
    are purple, pink, green and yellow. The **+ Compare tree** button is
    disabled at three cards.
48. **The palette picker.** Each card's palette box stands at the right end
    of its picker row, at the same position on every card. Click it. Each
    line shows a palette as two swatches in a framed box, with its name and
    no other squares. Picking one recolours the card's curves. **↺ Auto**
    returns the card's own palette.
49. **The cell.** With nothing drawn, every node cell shows an unchecked
    control and an empty square, lined up in each column under the middle of
    its title. Check one. The square fills with the curve's colour. Click
    it. The colour picker opens.
50. **Mitigation rows.** Their Inherent and Residual cells are empty. Add
    column A. Each mitigation row holds a checkbox under A, lined up with the
    node rows' controls, with the frame and the width of the line-sample
    control above it. Node rows hold the line-sample control.
51. **A mitigation applied at some nodes.** Under A, check
    `MFA and awareness training` on the Mitigations line, then uncheck its row
    under `Ransomware`. The Mitigations line shows the checkbox's mixed state,
    a dash. Click it. The mitigation applies at every node of its scope, and
    each of its checkboxes under A is checked.
52. **Hover texts.** Each control's hover text is the sentence
    `NoticeMessages` gives it.
53. **Scenario, then tree.** The baseline card shows the scenario control
    and then the tree select. A new comparison card's button reads "Choose a
    scenario", and its tree select is disabled. Pick a scenario. The tree
    select is enabled and lists that scenario's trees. The menu is not
    clipped by the card.
54. **The Design view.** Its scenario button and menu look and behave as
    before this part, with the management actions.
55. **The chart.** Every switch of the chart's panel is off at the start.
    Move the pointer over a curve. Its name is drawn above it in its colour.
    Move the pointer over the curve's cell. The same name is drawn.

### Teardown

```bash
docker compose --profile persistence --profile frontend down
```

The volume keeps both workspaces. `down -v` deletes them.
