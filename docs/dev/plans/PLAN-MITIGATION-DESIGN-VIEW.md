# Plan: the Mitigation design view

**Status:** Written 2026-11-26. `MDV-D-1`, `MDV-D-2` and `MDV-D-3` are ruled,
and no decision is open (§7). The three decision-record passages of §6.2 are
amended. The plan is not yet presented for approval.
Implementation starts after `docs/archive/plans/DONE-PLAN-MITIGATION-TREE-ROWS.md` (plan code MTR) has
closed, because the two inventories share files (§5.1), and after
`docs/archive/plans/DONE-PLAN-VQL-ENGINE-0-24-ADOPTION.md` (plan code VEA) has closed, because §4 calls
the vql-engine 0.24.0 members that plan adopts. The continuation (§12) follows
the main phases.
**Plan code:** MDV. **Inventory:** `docs/dev/plans/PLAN-MITIGATION-DESIGN-VIEW-INVENTORY.md`,
which does not exist yet. `.claude/bin/approve-inventory` writes it from the
agent's block in `.claude/protocol/pending`.

The plan adds a third section to the app, "Mitigation design", where a tree's
mitigations are listed, written, changed and deleted. The section beside it,
today called "Design", is renamed "Risk hierarchy design". Both design
sections edit one draft of one tree and save it with one request. The work is
in the `common`, `server` and `app` modules, in three phases (§5).

---

## 1. Objective

### 1.1 The six authoring features

These were approved by the user before this plan was written, and are stated
here as the plan's scope.

1. **One mitigation list.** It holds every mitigation of the tree, of all three
   kinds, in precedence order. Each row shows the name, the stage, one line
   saying what the mitigation does, the size of its resolved scope, the stale
   badge, and a mark when it is unsaved. The list has Add, Edit and Delete. It
   replaces `AbsoluteStatementList`, which lists absolute statements only.
2. **A mitigation form.** Name, precedence and kind are common to all three
   kinds. A relative mitigation has two rows, likelihood and severity, each
   "keep" or "scale to N%". An absolute statement picks a saved leaf and states
   a likelihood, a loss distribution, or both. A result-stage mitigation edits
   a pipeline of 1 to 10 steps.
3. **A target field.** It holds the targeting predicate. It shows the
   predicate's refusals as the author types, and the resolved scope as a count
   plus at most five node names. The five comes from the approved feature text.
4. **Delete by omission.** Deleting a mitigation removes it from the draft, and
   the save leaves it out, which deletes it.
5. **Save through the existing tree update request.** No new endpoint and no new
   request type.
6. **Checks before sending.** Each form runs every check the server runs on a
   mitigation, and marks its own inputs.

### 1.2 Rulings this plan applies

- **Placement.** The features live in a separate view, "Mitigation design",
  beside "Risk hierarchy design" and Analyze. Ruled by the user.
- **Shared logic.** The user's words: "since the two views share logic and the
  third one will too there should be a clean design abstractgin away shared
  responsibilities." §3.2 states what is shared and where it lives.
- **The jump from Analyze.** A click on a mitigation's name cell in an Analyze
  grid opens that mitigation's form in the Mitigation design view, on the
  card's branch and tree. The name cell is the left column of the grid, on the
  mitigation's line in the Mitigations section and on its row under a node.
  The checkbox cells keep their behaviour. The jump follows the stale badge's
  conditions: it is offered on the baseline card at the head of its branch, it
  is blocked while the design views hold unsaved work, and the name is styled
  as a link. Ruled by the user.
- **Targeting is checked in the browser.** The signatures the user accepted for
  this are in §4.1, with one change, stated there.
- **Server refusals in the design views.** A refusal the server returns is a
  line in the save's summary list, with a label naming the node or mitigation
  it is about. It is not delivered into a form. This follows the ruling for node
  forms in `docs/archive/plans/DONE-PLAN-ERROR-WIRE-BOUNDARY.md`, and the user
  confirmed that it applies to mitigation forms.
- **What a target may name.** A target names only saved nodes. A node gets its
  identifier at its first save. This is the condition the user accepted with
  `docs/archive/plans/DONE-PLAN-RISKTRANSFORM.md` decision 16: "It holds if
  authors seldom target a node in the same save that creates it."
- **A mitigation that applies to no node is a valid outcome.** The user's
  words: "apply the approach what a join not matching in SQL does: return empty
  set a eligt outcom … all is a decision support case not a failure." The view
  shows a warning with the reason a control can match nothing, in the marks and
  the notice line that exist (§3.15). Ruled as `MDV-D-3`.
- **The printer is fixed in the engine.** The user's words: "my preference
  yould be to be printing output that can be parsed back directly." Ruled as
  `MDV-D-2`. The engine plan is `docs/archive/plans/DONE_PLAN-printer-round-trip.md`
  in the repository `vague-quantifier-logic`, released as vql-engine 0.24.0,
  and the rewrite is this plan's continuation (§12).

### 1.3 What the plan derived

Each of these follows from the rulings above, and each can be reversed with one
sentence from the user.

- The comparison pane shows the saved tree only. An unsaved mitigation appears
  in it after the save.
- The stale badge in Analyze opens the mitigation's form in the Mitigation
  design view, because the list it opened before is replaced.
- The override popup (`OverridePopup`) is removed. The absolute statement form
  in the Mitigation design view does what it did.
- `MitigationPanel.nameCell` becomes the row piece shared by the grid and the
  list, and it gains a form that takes an unsaved draft (§3.5).

---

## 2. What exists today

**Navigation.** `NavigationState.scala` holds the sections:

```scala
enum Section(val label: String):
  case Design  extends Section("Design")
  case Analyze extends Section("Analyze")
```

`AppShell` shows one view per section, and every view stays mounted while
hidden (`display <-- navState.isActive(section)...`).

**The draft.** `TreeBuilderState` holds the tree being edited. For
mitigations it holds the loaded list and the statements re-affirmed in the
popup, and nothing else. Its own comment says "the builder authors none of its
own". `toUpdateRequest` sends every loaded mitigation back and
`newMitigations = Nil`.

**The Design view.** `DesignView.scala` lays out the builder forms on the left
(40%) and, on the right, the tree picker, the preview, the absolute statement
list (60% of the height), and the distribution chart. It also holds what a
tree switch does to the draft: the `TreeLoadPolicy` subscription, its confirm
dialogs, and the branch revert.

**The save.** `TreeBuilderView.scala` owns the save: a local
`Var[SubmitState[TreeSummaryResponse]]`, `handleSubmit`, the success handling,
and the summary list with the failed request's lines.

**The one jump between views.** `Main.openOverride` moves the Design view onto
a branch and a tree, asks the popup to open once that tree loads, and switches
section:

```scala
def openOverride(branch: BranchChoice, tree: TreeId, id: MitigationId): Unit =
  overrideEditState.dispatch(OverrideEditEvent.Requested(tree, id), Set.empty)
  designScenarioState.switchTo(branch)
  designTreeViewState.selectTree(tree)
  navState.navigate(Section.Design)
```

**The grid.** In `TreeDetailView.scala` a mitigation's line renders
`MitigationPanel.nameCell(view.response, mitigation, view.staleAction)`, and
its row under a node is a `TreeNodeRow` with `onNodeClick = None`.

**Targeting.** `TargetingPredicate.create` refines the length, parses, checks
the targeting fragment and requires one free variable. It accepts
`gt_loss(x, x)` and `mitigation_named(x, "A")`, because
`QueryPredicate.admittedInTarget` refuses only the three mitigation-state
predicates. Such a predicate fails later, when the server resolves scopes in
`MitigationScopeResolver.satisfyingIds`. The resolver builds its knowledge base
with two empty maps:

```scala
// MitigationScopeResolver.scala:85
val kb = RiskTreeKnowledgeBase(RiskTreeKnowledgeBase.schemaFor(tree), Map.empty, Map.empty)
```

**The save checks on a mitigation.** They are in `common`, in
`RiskTreeRequests.scala`: `refineMitigationFields` (name, reserved name,
target or its absence, spec), `requireStoredMitigations`, and
`requireStoredAnchors`. `RiskTree.validateMitigations` adds distinct names and
the count ceiling. All but the last two are `private[requests]`.

---

## 3. Design

### 3.1 Three sections

`Section` gets three cases. The Design case is renamed, so every match on it
names the new case:

| Case | Label | View |
|---|---|---|
| `HierarchyDesign` | Risk hierarchy design | `DesignView`, today's Design view |
| `MitigationDesign` | Mitigation design | `MitigationDesignView`, new |
| `Analyze` | Analyze | `AnalyzeView` |

The sidebar shows the three in that order. `Sidebar.navItem` takes the label
from `section.label` instead of a second literal. The Mitigation design item
uses `Icons.mitigation`, the icon MTR added for a mitigation row.

### 3.2 The design session: what the two design views share

The two design views edit one draft of one tree. Four responsibilities follow
from that, and each is built once.

1. **The branch and the tree.** Both views read and write one choice. Main
   already builds one `ScenarioState` and one `TreeViewState` for the Design
   view, and both views use those same two instances.
2. **What loading another tree does to the draft.** Today this is in
   `DesignView`'s body. It moves to `DesignSession`, a state class created once
   in `Main`, so a tree switch made in either view goes through one policy.
3. **The save.** Today it is local to `TreeBuilderView`. It moves to
   `TreeSaveState`, a state class both views render a Save button and a summary
   list from. A failed save shows in both views, because it is one save.
4. **Which mitigation form is open.** `OverrideEditState` becomes
   `MitigationEditState`, the one place a jump from Analyze, a list's Edit
   button and a click in the comparison pane all write to.

`DesignSession` groups the four with the draft. `DesignView`,
`TreeBuilderView` and `MitigationDesignView` take it as a parameter, and no
view holds any of the four itself.

The confirm dialogs the load policy shows are passed in as
`confirm: String => Boolean`, so a test can answer them. `Main` passes
`dom.window.confirm`.

The load policy reads the draft's state inside an observer of the tree read.
The moved code samples those values with `withCurrentValueOf`, because the
`.now()` reads `DesignView` makes today are inside an observer of another
signal (global code-style rule on `.now()`).

### 3.3 Mitigation drafts in the builder

The builder holds every mitigation of the draft as a `MitigationDraft`: the
refined values one save entry needs. A draft loaded from the tree carries its
identifier. A draft added in this session carries none, as a `LeafDraft` added
in this session carries none.

The spec is a `RiskTreeRequests.ResolvedSpec`, the type the server's own
refinement produces:

- `Complete(spec)` is a relative or result-stage spec, or an absolute
  statement kept unchanged with its stored stamp.
- `Unstamped(replacement, anchor)` is an absolute statement written or
  re-affirmed in this session. The save asks the server to stamp it now.

So re-affirming a stale statement is editing its figures in the form and
applying them, as it is in the popup today. The separate `affirmedVar` goes.

The builder names drafts by their name, as it names node drafts. Names are
unique within a tree (`Mitigation.requireDistinctNames`), so a name is a key.
Adding or changing a draft runs the two checks that span drafts, distinct
names and the count ceiling of `RiskTree.MaxMitigations` (1 000, chosen by
this project, ADR-017 §6). Each refusal is located at the form that asked, so
the form shows it.

The save sends each draft with an identifier as a `MitigationUpdateRequest` and
each draft without one as a `MitigationDefinitionRequest`. A create request
still sends `newMitigations = Nil`, because a tree that has never been saved
has no node a target could name.

The dirty check compares the drafts with the drafts loaded, so an unsaved
mitigation marks the builder dirty, and every guard that reads
`hasUnsavedWork` covers it.

### 3.4 Which form is open

`MitigationEdit` replaces `OverrideEdit`. It is closed, pending a tree load
after a jump, editing one draft by name, or adding a new one. Its one
transition function keeps the popup's rules: a jump waits for the named tree to
load and is dropped if another tree loads, and a new or cleared tree closes the
form. Editing a second draft while one form has unsaved input asks first, as
the node forms do through `TreePreview`'s confirm.

### 3.5 The mitigation list

One row per draft, in application order (`Mitigation.applicationOrder`: the
precedence key, then the identifier; a draft with no identifier sorts after
saved ones of the same key, by name). A row shows:

- the name, with the stage after it, through the shared row piece
  `MitigationPanel.nameCell`;
- what the mitigation does, in one line:
  - relative: `likelihood scaled to 30%, severity kept`;
  - absolute: `likelihood 2% on Servers`, using today's
    `AbsoluteStatementList.figuresText`, moved here;
  - result stage: the steps in order, `deductible 5000000 → cap 50000000`;
- the resolved scope's size, computed in the browser (§3.7) for saved and
  unsaved drafts alike, so the list and the target field never disagree;
- the stale badge, for an absolute statement kept unchanged whose identifier
  the structure read lists as stale;
- the warning mark, for a draft whose resolved scope holds no node (§3.15);
- the unsaved mark, for a new draft and for one that differs from the draft
  loaded under its identifier;
- Edit and Delete buttons. Delete removes the draft, and the save then omits
  it.

The list is locked while the save runs.

`nameCell` is the piece the grid in Analyze and this list share. Today it
takes a structure read and a saved mitigation. It takes a `MitigationLine`
instead: the name, the stage, the tooltip, and the stale flag. `MitigationLine`
has one constructor for a saved mitigation and one for a draft.

### 3.6 The mitigation form

The form has a name input, a precedence input, and a kind switch with three
cases. The precedence input takes an integer and offers the three named values
of `MitigationPrecedence` (−1000, 0, 1000, chosen by this project) as buttons
that set it.

**Relative.** Two rows, likelihood and severity. Each row is "keep" or "scale
to N%". N is entered on 0–100 and divided by 100, as the leaf form's
probability is. The row refines it with the request's own refinement, so a
refusal reads the same as the server's. The range sentence is worded on the
entered scale, through a new `ValueRange.RetentionPercent`, as
`ValueRange.ResidualPercent` does for a probability.

**Absolute.** A select of the saved tree's leaves, a choice of which parts the
statement replaces (likelihood, loss distribution, or both), and the figure
inputs of `AbsoluteFiguresFormState`. That state today keeps the parts of the
statement it was opened on. It gains the choice, so a new statement can be
written.

**Result stage.** A list of steps. Each step is one of the five operations,
with its one or two figures. Steps can be added, removed, moved up and moved
down. The list holds 1 to 10 steps (`MitigationSpec.ResultStage`, chosen by
this project), and the add button is blocked at ten.

**Why the rows keep their own refusals.** The server locates a likelihood
factor and a severity factor at the same field, `FieldName.Factor`, and a step's
figure at its field without the step's position. A single store could not tell
two rows apart. So each relative row and each step is its own `SubmitRefusals`
state, and runs its own part of the shared refinement. The form composes them.

**Apply.** Apply runs every check (§3.8). On success it adds or replaces the
draft in the builder and closes the form. On a refusal each refusal shows under
the input it names.

### 3.7 The target field

**The input.** The text area of Analyze's query panel, with its blur check, its
debounced keystroke check and its error lines, becomes one component,
`FormulaInput`. Analyze's query panel and the target field both use it. The
target field always checks as the author types. The query panel keeps its
"Instant validation" box and passes the box's value.

The debounce is today's `QueryValidateDebounceMillis`, 300 ms, chosen by this
project. It moves from `AnalyzeView` to `FormulaInput`.

**The check.** After each debounced keystroke the form runs
`TargetingPredicate.create` on the text, then `TargetingPredicate.requireBindable`
on the result (§4.1). Their refusals show under the input.

**The resolved scope.** When the text passes, the form evaluates it with
`StructuralKnowledgeBase` (§4.1) over the saved tree. The line under the input
reads, for a parameter-stage mitigation:

> Matches 2 leaves: DiskFailure, PowerLoss

and for more than five nodes:

> Matches 12 nodes: Cyber, Fraud, IT, Ops, Servers and 7 more

The five names are the first five in tree order. The knowledge base is built
once per loaded tree and evaluated once per checked text.

**Cost at the tree ceiling.** Evaluating a predicate visits each node of the
domain once, and each structural predicate reads at most the node's ancestor
path. At the 10 000-node ceiling (`RiskTree.MaxNodes`, ADR-017 §6) one check
is at most 10 000 visits times the tree's depth. This is computed from the
dispatcher code and was not measured. The check runs 300 ms after the last
keystroke and never on each one.

**Unsaved nodes.** The scope is the saved tree's. When the draft holds node
changes, a line under the field says that a target and an anchor can name only
saved nodes, and that saving first makes the new ones available.

### 3.8 Checks before sending

The form runs, for its own mitigation, the same functions the server's
`refineMitigationFields`, `requireStoredAnchors` and `requireBindableTargets`
run. Three of them are `private[requests]` today, and become public with their
signatures unchanged (§4.1). The builder runs distinct names and the count
ceiling (§3.3).

A predicate is bound against the structural catalog when it is written, and not
when it is read back from the store. `requireStoredAnchors` already works this
way for an anchor: a kept statement whose leaf was deleted reads, and applies to
no node. A target that a request sends unchanged from the stored mitigation of
the same identifier is kept, so it is not bound again. A later release that
narrows the vocabulary therefore never stops a tree from being read or saved.

`app/test` gains an agreement test. For each refusal the server can return on
one mitigation, it builds the same values as form input and as an update
request, and asserts that the form refuses with the same problem.

### 3.9 The save

`TreeSaveState` owns what `TreeBuilderView` owns today: the submit state, the
request, the success handling, and the clearing of a failed state on the next
draft edit. Both design views show its button and its summary. A save while a
node form or the mitigation form holds unapplied input asks first, as the node
forms' guard does today, and the sentence names both kinds.

A failed save's lines carry a label naming what each refusal is about (§3.12).

### 3.10 The comparison pane

The Mitigation design view shows the grid and the loss exceedance curve chart
for the tree it edits. Both read the `TreeViewState` the two design views
share. That state already holds a chart state, which no view renders today.
The pane reads the head of the branch, as the Design view does
(`atSignal = Val(None)`).

The pane is `TreeDetailView` and `LECChartView`, as in Analyze. No new
`TreeViewState` or `LECChartState` is constructed, so no signature MTR Part D
changes is called from this plan.

In the pane, a click on a mitigation's name opens its form in place.

### 3.11 The jump from Analyze

`MitigationPanel.StaleBadgeAction` becomes `MitigationLink`, and it decides what
both the name and the stale badge offer:

| Case | Where | Name | Stale badge |
|---|---|---|---|
| `OpensForm(open, blockedBy)` | Analyze baseline card at the head | link to the form in Mitigation design | the same link |
| `ReadOnly` | Analyze compare card, rewound baseline | plain text | plain, tooltip says where to review it |
| `EditInPlace(edit)` | Mitigation design pane | opens the form in place | the same |

`TreeNodeRow` gains one slot, `labelModifiers`, applied to the label span. A
mitigation's row under a node passes the link there, so the row is still drawn
by `TreeNodeRow`, as MTR requires. A blocked link carries the reason as its
tooltip and ignores the click. The click reads the blocked state from the
event stream with `withCurrentValueOf`, so no `.now()` is added.

`Main.openOverride` becomes `DesignSession.openMitigation`, and `Main` adds the
switch to `Section.MitigationDesign`. `BlockedMessages.DesignUnsavedWork` says
the design views:

> Save the open work in the design views first. This link then opens the mitigation there, on this branch.

### 3.12 Labels on a failed save's lines

`ErrorMessages.viewFailedLines` takes a function from a refusal's subject to a
label. A refusal about a node or a mitigation the user can name reads:

> Mitigation 'MFA': this id is not a mitigation of this tree

The label is built from the tree the session loaded and the request it sent.
The quoting follows the existing sentences, such as "Cycle detected at node
'X'". `ErrorLocation.describe` is not used, because its comment says "Not
user-facing text" and it prints identifiers.

Each caller of `viewFailedLines`, and of `FailureNotice`, which calls it:

| Caller | Subjects its failure can name | Labels |
|---|---|---|
| `TreeSaveState` (today `TreeBuilderView`) | nodes and mitigations of the request | yes |
| `LECChartView` | `NodeNotFound` at a node and `MitigationNotFound` at a mitigation (`RiskTreeServiceLive.scala:59`, `:65`) | yes, from the card's tree |
| `BranchBar` (two sites) | the scenario name, under its own input | no |
| `TreeDetailView` | a tree read, answered as a fault | no |
| `TreeListView` | a list read | no |
| `QueryResultCard` | a query refusal, which is not a field refusal | no |
| `DistributionChartView` | a preview of the shape being edited, at the request | no |
| `AnalyzeView` (slot failures) | tree and history reads | no |
| `MergeModal` (two sites) | merge refusals, which are not field refusals | no |

A caller with no labels passes `ErrorMessages.Unnamed`.

### 3.13 The name-to-identifier rewrite

`DONE-PLAN-RISKTRANSFORM.md` decision 16 ruled that "The browser replaces every
name with its identifier and shows the result", and that "The browser's rewrite
works on the parsed formula and prints it back to text". It flagged its own
premise: "One premise is not verified: that `FOLPrinter.print` followed by a
parse returns the same formula."

The premise is false in vql-engine 0.23.0, the version `build.sbt` pins. The
parser keeps a string literal's content and drops its quotes:

```scala
// vague-quantifier-logic/core/src/main/scala/parser/TermParser.scala:86
(Term.mkConst(content), rest)
```

The printer writes a constant without quotes:

```scala
// vague-quantifier-logic/core/src/main/scala/printer/FOLPrinter.scala:55
case Term.Const(c)    => c.toString
```

So `eq(x, node_id("01HQ8ZK3…"))` prints as `eq(x, node_id(01HQ8ZK3…))`, which
parses differently. The lexer keeps no position on a token, so the text cannot
be rewritten in place either.

The engine records no reason for dropping the quotes. `Term.Const` was added
for numerals, which the printer prints correctly. Commit `4348a47` of the
engine (2026-05-01) routed a quoted literal into `Term.Const` and left the
printer unchanged. The printer's own scaladoc says "Produces parseable output
(round-trip property)". `MDV-D-2` rules that the engine's printer is fixed, so
that its output parses back to the same formula. The rewrite is built on that
release, in the continuation (§12).

### 3.14 Layout

The view takes the Design view's split, as `MDV-D-1` rules. The left 40% holds
the branch toolbar and the tree picker, then the list, then the open form with
the save button and its summary. The right 60% holds the comparison pane: the
grid over the chart, at 60% and 40% of the height. These are the Design view's
proportions, chosen by this project.

### 3.15 A mitigation that applies to no node

A mitigation whose resolved scope holds no node is a valid mitigation with no
effect, as ADR-040 §3 states: "A mitigation that exists and reaches no node is
a valid request whose answer is "no effect"." That happens in two cases:

1. The predicate binds and no node meets it. The control was set up before the
   nodes it targets exist, or its nodes were removed, or a parameter-stage
   target holds only portfolios. The structure read answers
   `ScopeOutcome.Resolved` with an empty set.
2. The predicate no longer binds, after a release narrowed the vocabulary. The
   structure read answers `ScopeOutcome.Failed`, whose applied scope is empty.

The view shows both as decision support, in the forms that exist today:

- **The warning mark.** `MitigationPanel`'s `⚠` mark shows on every mitigation
  with an empty scope, wherever the name cell is drawn: the Analyze grid, the
  comparison pane and the mitigation list. Today it shows in case 2 only.
- **Its tooltip** opens with `NoticeMessages.AppliesToNoNode`. In case 2 the
  binding problems follow on their own lines, as they do now.
- **The notice line.** `NoticeMessages.mitigationsReachingNoNode(count)` shows
  in the class `dropped-selections-notice`. It appears under an Analyze card's
  chart, beside the notices there, and above the mitigation list.

The texts are notices, because `NoticeMessages` holds "The sentences a view
shows beside a control to say what it is showing", and its scaladoc says "a
notice is neither" a disabled control nor a failure.

---

## 4. Exact signatures

Each new member carries its family-search outcome
(`.claude/rules/scala-algebraic-design.md`). A member that follows its
family's naming pattern is not commented on.

### 4.1 `common`

**`FolSymbols.scala`, `QueryPredicate`, one new member.** `admittedInTarget`
is unchanged: it refuses the three mitigation-state predicates, and
`TargetingPredicate.create` reads it on both paths, because "a mitigation must
not target by the state it changes" holds in every version of the vocabulary.

```scala
/** The predicates a target may use when it is written: the six that read only
  * the tree's structure. */
def structural: Boolean = this match
  case Leaf | Portfolio | ChildOf | DescendantOf | LeafDescendantOf | Eq => true
  case GtLoss | GtProb | MitigationNamed | MitigationIdOf | Mitigate | Mitigated | Unmitigated => false
```

Keep: `admittedInTarget` admits ten predicates, and `structural` admits six.
The first is checked on every read, and the second only on a write.

**`FolSymbols.scala`, `object QueryPredicate`, new.**

```scala
/** The predicate a symbol names, compared after lower-casing, as the
  * targeting fragment compares it.
  *
  * {{{
  * fromSymbol("Mitigated") // Some(Mitigated)
  * fromSymbol("foo")       // None
  * }}}
  */
def fromSymbol(symbol: String): Option[QueryPredicate]
```

Keep: `ValueFunction.fromSymbol` and `QuerySort.fromSymbol` are the same
pattern for their own enums. The `String` is the engine's `SymbolText`
value, which carries what the formula wrote.

**`FolSymbols.scala`, `Signatures`, new.**

```scala
/** How a node-id literal is read: as text between quotes, by its format
  * alone, so reading it needs no tree. */
val nodeIdLiteral: LiteralValidator

/** The catalog a targeting predicate binds against when it is written: the
  * node sort, the node-id literal sort, `node_id`, and the predicates
  * `structural` admits. */
val targetingCatalog: TypeCatalog

/** The predicates a written target may not use: every one `structural` refuses.
  *
  * {{{
  * nonStructuralPredicates.contains(SymbolName("gt_loss"))  // true
  * nonStructuralPredicates.contains(SymbolName("leaf"))     // false
  * }}}
  */
val nonStructuralPredicates: Set[SymbolName]
```

Replace: `RiskTreeKnowledgeBase.schemaFor` writes the node-id validator as
`validator(QuerySort.NodeIdLiteral, s => NodeId.fromString(s).toOption)` and
reads `nodeIdLiteral` instead. `targetingCatalog`: keep. `Signatures.catalog` declares every symbol
and no validator, so it binds nothing. `nonStructuralPredicates`: keep. It
follows `targetingForbiddenPredicates`, which is the same set over
`admittedInTarget`.

**`ErrorLocation.scala`, `FieldProblem`, two new cases.**

```scala
case TargetingPredicateNotAllowed
case TargetingPredicateUnbindable(problem: BindProblem)
```

Their codes are `CONSTRAINT_VIOLATION` and `INVALID_FORMAT`, matching
`TargetingMitigationStateReferenced` and `TargetingPredicateUnparseable`.
Keep: no existing case refuses a predicate outside the structural set, and
`TargetingPredicateUnparseable` carries a parse problem, not a bind problem.

**`ErrorLocation.scala`, `ValueRange`, one new case.**

```scala
case RetentionPercent
```

Keep: `RetentionFactor` states the bound on 0–1, and a percentage entry needs
it on 0–100, as `ResidualPercent` states `ResidualProbability`'s.

**`ValidationMessages.scala`, `render`, three new arms.**

```scala
case FieldProblem.TargetingPredicateNotAllowed =>
  "Targeting predicates may use only leaf, portfolio, child_of, descendant_of, leaf_descendant_of and eq"
case FieldProblem.TargetingPredicateUnbindable(problem) =>
  s"Targeting predicate does not fit the tree's vocabulary: ${BindProblem.describe(problem)}"
case ValueRange.RetentionPercent =>
  "Mitigation factor must be greater than 0 and at most 100 — a mitigation reduces a figure, so it can neither increase it nor remove it entirely"
```

The first sentence lists `QueryPredicate`'s symbols from the admitted set, so
it is written as a function of `QueryPredicate.values` and cannot drift from
it.

**`TargetingPredicate.scala`, `create`.** Unchanged. It is also the decoder
(decode == create), so a stored predicate and a submitted one pass the same
four steps, as ADR-039 requires.

**`TargetingPredicate.scala`, `requireBindable`, new.** The check a predicate
passes when it is written. Its two steps are dependent: the bind runs only
when every predicate the formula uses is structural.

```scala
/** The predicate uses only the structural predicates, and binds against
  * `Signatures.targetingCatalog`. A predicate is checked when it is written and
  * not when it is read back, so a stored one that a later vocabulary no longer
  * binds still reads and applies to no node. Every refusal is at `subject`'s
  * `TargetingSource` field.
  *
  * {{{
  * requireBindable(create("gt_loss(x, x)", s), s)   // TargetingPredicateNotAllowed
  * requireBindable(create("foo(x)", s), s)          // TargetingPredicateUnbindable(UnknownPredicate(foo))
  * requireBindable(create("leaf(x)", s), s)         // succeeds
  * }}}
  */
def requireBindable(predicate: TargetingPredicate, subject: ErrorSubject): Validation[ValidationError, Unit]
// step 1: FragmentCheck.violations(formula, Fragment.Targeting(Signatures.targetingFunctions, Signatures.nonStructuralPredicates)),
//         each PredicateNotAllowed → TargetingPredicateNotAllowed, once each, in formula order
// step 2: QueryBinder.bindSatisfyingFormula(formula, VariableText.of(variable), Signatures.targetingCatalog),
//         each TypeCheckError → TargetingPredicateUnbindable(problem);
//         an error BindProblem.fromTypeCheckError does not translate is a defect and throws (ADR-033)
```

Keep: no existing member checks a predicate against a catalog. `create`'s
`checkFragment` is the same fragment walk over another forbidden set, and both
call one private `fragmentRefusals(formula, fragment, location)`, so the walk is
written once.

**`Mitigation.scala`, a new enum in `object MitigationSpec`.**

```scala
/** Where a mitigation acts: on a leaf's parameters before the simulation, or on
  * a finished figure after it. */
enum MitigationStage:
  case Parameter, Result

/** The stage of a spec. */
def stageOf(spec: MitigationSpec): MitigationStage
```

Replace: two sites match on the spec's case for this today,
`MitigationPanel.stageLabel` and the domain choice in
`MitigationScopeResolver.resolveOne`. Both read `stageOf`.

**`Mitigation.scala`, `requireDistinctNames`, generalised.**

```scala
def requireDistinctNames[A](
  items:    Seq[A],
  nameOf:   A => SafeName.SafeName,
  location: ErrorLocation
): Validation[ValidationError, Unit]
```

Generalise: the builder needs the rule over drafts. `RiskTree.validateMitigations`
passes `_.name`.

**`foladapter/StructuralKnowledgeBase.scala`, new file in `common`.**

```scala
/** The tree's structure as the query language reads it: the node domain, the
  * six structural predicates and `node_id`. It reads no simulation result and
  * no resolved scope, so it is built from the tree alone and runs in the
  * browser and on the server. */
final class StructuralKnowledgeBase(tree: RiskTree):
  /** The structural predicates and `node_id`, which `RiskTreeKnowledgeBase`
    * adds its own entries to. */
  val dispatcher: MapDispatcher

  /** The nodes `predicate` holds for, kept to the nodes `stage` acts on:
    * leaves for `Parameter`, every node for `Result`. */
  def resolvedScope(predicate: TargetingPredicate, stage: MitigationStage): ScopeOutcome

object StructuralKnowledgeBase:
  given Extract[NodeId]
```

This differs from the signature the user accepted in one place. It takes the
stage, not a spec, because the form knows the stage while the author types and
has no complete spec yet. It returns `ScopeOutcome`, as accepted.

Family search: keep. `common` holds no type for a structure-only model.
`resolvedScope` is `MitigationScopeResolver`'s private `resolveOne` and
`satisfyingIds`, moved. `given Extract[NodeId]` moves from
`RiskTreeKnowledgeBase`'s companion, and its four importers (`QueryServiceLiveSpec`,
`MitigationScopeResolver`, `RiskTreeKnowledgeBase`, `QueryResponseBuilder`)
import it from here.

**`RiskTreeRequests.scala`, three members made public, signatures unchanged
otherwise.**

```scala
def refineMitigationName(name: String, location: ErrorLocation): Validation[ValidationError, SafeName.SafeName]
def refineTargetField(raw: Option[String], subject: ErrorSubject): Validation[ValidationError, MitigationTarget]
def requireStoredAnchors(mitigations: Seq[ResolvedMitigation], stored: Map[NodeId, RiskNode]): Validation[ValidationError, Unit]
```

`refineMitigationName` is today's first line of `refineMitigationFields`,
`refineNameField(name, location).flatMap(requireUnreservedMitigationName(_, location))`,
named. `refineMitigationFields` calls it. Replace: the form and the server
then run one name rule. The raw `String` parameters are the request's own
fields, which ADR-017 §3 keeps raw so that every refusal of a tree request is
reported together.

**`RiskTreeRequests.scala`, `requireBindableTargets`, new.**

```scala
/** Every target a request writes passes `TargetingPredicate.requireBindable`.
  * A target whose source equals the stored target of the mitigation with the
  * same identifier is kept, not written, and is not checked, as
  * `requireStoredAnchors` does not check a kept statement's anchor. */
def requireBindableTargets(
  mitigations: Seq[ResolvedMitigation],
  stored:      Seq[Mitigation]
): Validation[ValidationError, Unit]
```

`RiskTreeUpdateRequest` calls it with `storedMitigations`, beside
`requireStoredAnchors`. `RiskTreeDefinitionRequest` calls it with `Nil`, so
every target of a new tree is checked. Keep: `requireStoredAnchors` checks a
statement's anchor against the stored tree, and this checks a target against
the catalog. The two share the rule that a kept value is not checked again.

`ScopeOutcome` and `TreeStructureResponse` are unchanged, so the structure
read's answer does not change.

### 4.2 `server`

**`RiskTreeKnowledgeBase.scala`.** Its constructor is unchanged. Its
dispatcher is the structural entries of a `StructuralKnowledgeBase` built from
`schema.tree`, plus its own valuation and mitigation-state entries. The two key
sets are disjoint, and a test asserts it (§8).

**`MitigationScopeResolver.scala`.**

```scala
def resolveUncached(tree: RiskTree): ResolvedScopes
// builds one StructuralKnowledgeBase(tree) and calls resolvedScope for each mitigation
```

`resolveOne` and `satisfyingIds` are removed, and the two empty maps go.
`ResolvedScopes`, `failures` and `logFailures` are unchanged.

### 4.3 `app`, state

**`NavigationState.scala`.**

```scala
enum Section(val label: String):
  case HierarchyDesign  extends Section("Risk hierarchy design")
  case MitigationDesign extends Section("Mitigation design")
  case Analyze          extends Section("Analyze")
```

`activeSection` starts at `HierarchyDesign`.

**`TreeBuilderState.scala`, new type beside `LeafDraft`.**

```scala
/** One mitigation as the builder holds it. A loaded one carries its
  * identifier, and one added in this session has none yet. */
final case class MitigationDraft(
  id:         Option[MitigationId],
  name:       SafeName.SafeName,
  target:     MitigationTarget,
  spec:       RiskTreeRequests.ResolvedSpec,
  precedence: MitigationPrecedence
)

object MitigationDraft:
  /** A stored mitigation as loaded: its spec complete, stamp included. */
  def fromMitigation(m: Mitigation): MitigationDraft

  /** The entry that adds this draft. */
  def toDefinition(d: MitigationDraft): MitigationDefinitionRequest

  /** The entry that keeps this draft under `id`. A complete absolute statement
    * asks to keep its stamp; an unstamped one asks to be stamped now. */
  def toUpdateEntry(id: MitigationId, d: MitigationDraft): MitigationUpdateRequest
```

Keep for the type: `ResolvedMitigation` requires the identifier the server
mints and the subject it reports under, and a draft added in the browser has
neither. Replace for the functions: `TreeBuilderState.submitted` and
`MitigationUpdateRequest.fromMitigation`, whose one caller is `submitted`, are
removed. An absolute draft sends no target, as both do today.

**`TreeBuilderState.scala`, members.** Removed: `AbsoluteStatementRow`,
`absoluteStatements`, `absoluteStatementIds`, `affirm`, `loadedMitigationsVar`,
`affirmedVar`, `TreeBuilderState.submitted`, `TreeBuilderState.absoluteRows`.
Added:

```scala
/** The draft's mitigations, in the order the save lists them. */
val mitigations: StrictSignal[List[MitigationDraft]]

/** Each mitigation form's dirty flag, as the node forms have theirs. */
val mitigationFormDirtyVar: Var[Boolean]

/** Adds `draft`, refused at `subject` when its name is taken or the tree
  * would hold more than `RiskTree.MaxMitigations`. */
def addMitigation(draft: MitigationDraft, subject: ErrorSubject): Validation[ValidationError, MitigationDraft]

/** Replaces the draft named `originalName` with `draft`, on the same checks. */
def updateMitigation(
  originalName: SafeName.SafeName,
  draft:        MitigationDraft,
  subject:      ErrorSubject
): Validation[ValidationError, MitigationDraft]

/** Removes the draft named `name`. The save then omits it. */
def removeMitigation(name: SafeName.SafeName): Unit
```

`isEditDirtyVar` becomes the OR of the three form flags. The loaded snapshot
holds the loaded drafts, so `isDirty` compares them. `draftEdits` fires on a
mitigation change too. `toUpdateRequest` fills `mitigations` and
`newMitigations` from the drafts.

**`MitigationEdit.scala`, replacing `OverrideEdit.scala`.**

```scala
enum MitigationEdit:
  case Closed
  case Pending(tree: TreeId, id: MitigationId)
  case Editing(name: SafeName.SafeName)
  case Adding

enum MitigationEditEvent:
  /** A list's Edit button, or a click in the comparison pane. */
  case Edit(name: SafeName.SafeName)
  case Add
  /** A jump from Analyze: open `id` once `tree` has loaded. */
  case Requested(tree: TreeId, id: MitigationId)
  /** The builder loaded `tree`, whose drafts carry these identifiers and names. */
  case TreeLoaded(tree: TreeId, held: Map[MitigationId, SafeName.SafeName])
  case TreeCleared
  /** The form was applied, cancelled, or its draft deleted. */
  case Dismissed

object MitigationEdit:
  def next(state: MitigationEdit, event: MitigationEditEvent, held: Set[SafeName.SafeName]): MitigationEdit

final class MitigationEditState:
  val edit: Var[MitigationEdit]
  def dispatch(event: MitigationEditEvent, held: Set[SafeName.SafeName]): Unit
```

Generalise: `OverrideEdit` is the same machine for one kind of mitigation.
`OverrideEditSpec` becomes `MitigationEditSpec` with its cases kept and new
ones added.

**`TreeSaveState.scala`, new.**

```scala
/** The design views' one save: the request, its state, and the lines a
  * failure shows. */
final class TreeSaveState(
  builder:  TreeBuilderState,
  treeView: TreeViewState,
  wsState:  WorkspaceState,
  scenario: ScenarioState,
  confirm:  String => Boolean
) extends WorkspaceLifecycleEndpoints with WorkspaceTreeEndpoints:
  val state: StrictSignal[SubmitState[TreeSummaryResponse]]
  /** True while a save is in flight. */
  val saving: Signal[Boolean]
  /** A failed save's lines, each labelled with what it names. */
  val failureLines: Signal[List[String]]
  /** Saves the draft: an update when a tree is loaded, a create otherwise. */
  def save(): Unit
```

Replace: the body of `TreeBuilderView.apply` that holds `submitState`,
`onSuccess`, `validationFailed`, `saving` and `handleSubmit` moves here, and
`TreeBuilderView` reads it. The clearing of a failed state on the next draft
edit becomes an app-lifetime subscription here, as `TreeBuilderState` holds
its own.

**`DesignSession.scala`, new.**

```scala
/** The one tree the two design views edit together. */
final class DesignSession(
  val builder:  TreeBuilderState,
  val treeView: TreeViewState,
  val scenario: ScenarioState,
  val merge:    ScenarioMergeState,
  val save:     TreeSaveState,
  val edit:     MitigationEditState,
  confirm:      String => Boolean
):
  /** Starts a new, empty tree, after a confirm while the draft holds unsaved work. */
  def newTree(): Unit

  /** Moves the session onto `branch` and `tree` and opens `id`'s form once that
    * tree has loaded. */
  def openMitigation(branch: BranchChoice, tree: TreeId, id: MitigationId): Unit

  /** The saved tree the session loaded, for a target's scope and an anchor's
    * leaves; none while the tree view holds a tree the builder did not load. */
  val savedTree: Signal[Option[RiskTree]]

  /** The knowledge base of `savedTree`, built once per loaded tree. */
  val structure: Signal[Option[StructuralKnowledgeBase]]
```

Replace: `DesignView`'s `loadedBranch`, `revertBranch`, `commitLoad`,
`clearForNewTree`, `onNewTree`, `handleTreeUnavailableOnBranch` and the
`selectedTree.changes` subscription move here as private members and an
app-lifetime subscription. `DesignView`'s `staleIds` and `nodeName` move here
as `savedTree` and the list's inputs. `Main.openOverride` becomes
`openMitigation`.

**`MitigationFormState.scala`, new.**

```scala
enum MitigationKind:
  case Relative, Absolute, ResultStage

object MitigationKind:
  def of(spec: RiskTreeRequests.ResolvedSpec): MitigationKind
  def stage(kind: MitigationKind): MitigationSpec.MitigationStage
  def label(kind: MitigationKind): String
  val options: List[(MitigationKind, String)]

/** Which parts an absolute statement replaces, chosen before its figures are entered. */
enum ReplacedParts:
  case Likelihood, Severity, Both

object ReplacedParts:
  def of(replacement: AbsoluteReplacement): ReplacedParts

/** A relative row's choice. */
enum RelativeChoice:
  case Keep, Scale

/** A pipeline step's operation, chosen before its figures are entered. */
enum StepOperation:
  case Deductible, Cap, Scale, Threshold, Policy

object StepOperation:
  def of(step: ResultTransformSpec): StepOperation
  def label(op: StepOperation): String

enum MitigationField:
  case Name, Precedence, Target, Anchor, Pipeline, FormLevel

object MitigationField:
  def label(field: MitigationField): String
  def inputId(field: MitigationField): String

/** What the target field shows. */
enum TargetCheck:
  case Unchecked
  case Refused(errors: NonEmptyChunk[ValidationError])
  case Matches(scope: Set[NodeId])

/** One relative row: keep, or scale to a percentage. */
final class RelativeRowState(initial: Option[RetentionFactor], subject: ErrorSubject)
    extends SubmitRefusals[RelativeRowField]:
  val choiceVar: Var[RelativeChoice]
  val percentVar: Var[String]
  def toLikelihood: Validation[ValidationError, RelativeLikelihood]
  def toSeverity: Validation[ValidationError, RelativeSeverity]

enum RelativeRowField:
  case Factor, FormLevel

/** One pipeline step. */
final class PipelineStepState(initial: Option[ResultTransformSpec], subject: ErrorSubject)
    extends SubmitRefusals[StepField]:
  val operationVar: Var[StepOperation]
  val firstVar: Var[String]
  val secondVar: Var[String]
  def toStep: Validation[ValidationError, ResultTransformSpec]

enum StepField:
  case First, Second, FormLevel

/** The form of one mitigation: a draft being edited, or a new one. */
final class MitigationFormState(
  initial:   Option[MitigationDraft],
  subject:   ErrorSubject,
  structure: Signal[Option[StructuralKnowledgeBase]]
) extends SubmitRefusals[MitigationField]:
  val nameVar: Var[String]
  val precedenceVar: Var[String]
  val kindVar: Var[MitigationKind]
  val targetVar: Var[String]
  val likelihood: RelativeRowState
  val severity: RelativeRowState
  val anchorVar: Var[Option[NodeId]]
  val figures: AbsoluteFiguresFormState
  val steps: Var[List[PipelineStepState]]
  /** True while the form's input differs from `initial`. */
  val isDirty: Signal[Boolean]
  val targetCheck: Signal[TargetCheck]
  /** Checks the target text, from the field's blur and its debounce. */
  def checkTarget(text: String): Unit
  /** Every check of §3.8, against the saved tree's nodes. */
  def toDraft(savedNodes: Map[NodeId, RiskNode]): Validation[ValidationError, MitigationDraft]
```

Family outcomes, one line each:

- `MitigationKind`: keep. `MitigationSpec`'s three cases carry their figures,
  and a form chooses the kind before any figure exists.
- `ReplacedParts`: keep, for the same difference against `AbsoluteReplacement`.
- `RelativeChoice`: keep, for the same difference against `RelativeLikelihood`
  and `RelativeSeverity`.
- `StepOperation`: keep, for the same difference against `ResultTransformSpec`.
- `MitigationField`: keep. Its cases are the form's inputs, as
  `RiskLeafField`'s are the leaf form's.
- `TargetCheck`: keep. No existing type holds a refusal or a scope.
- `RelativeRowState` and `PipelineStepState`: keep. Each holds the refusals of
  one row, which the server's locations cannot tell apart (§3.6).

`subject` is `ErrorSubject.Mitigation(id)` for a loaded draft and
`ErrorSubject.mitigationAtIndex(SubmittedMitigations.NewMitigations, n)` for a
new one, where `n` is its position among the new drafts. These are the subjects
the server reports under. No new subject case is added.

**`AbsoluteFiguresFormState.scala`.**

```scala
final class AbsoluteFiguresFormState(initial: Option[AbsoluteReplacement], subject: ErrorSubject)
    extends SubmitRefusals[AbsoluteFiguresField], ShapeFieldsForm:
  /** Which parts the statement replaces; starts from `initial`, or `Both`. */
  val partsVar: Var[ReplacedParts]
  def toReplacement: Validation[ValidationError, AbsoluteReplacement]
```

Generalise: it takes no figures for a new statement, and `toReplacement`
matches on `partsVar` where it matched on `initial`.

**`AnalyzeQueryState.scala`.**

```scala
def validateNow(text: String): Unit
```

The text comes with the event that asks for the check: a blur, a debounce
emission, or the run. Today it reads `queryInput.now()`, inside the debounce's
observer.

**`MitigationReadout.scala`, one new member.** `failuresOf` is unchanged.

```scala
/** The mitigations whose resolved scope in this tree version holds no node:
  * those `Resolved` with an empty set and those `Failed`. */
def reachingNoNode(response: TreeStructureResponse): Set[MitigationId]
```

Keep: `scopeOf` answers for one mitigation, and this collects over all of
them for the notice line's count.

### 4.4 `app`, components and views

**`MitigationPanel.scala`.**

```scala
/** What a mitigation's name and its stale badge offer where they are shown. */
enum MitigationLink:
  /** Opens the form in Mitigation design; disabled while `blockedBy` holds a reason. */
  case OpensForm(open: MitigationId => Unit, blockedBy: Signal[List[String]])
  /** A compare card or a rewound baseline: nothing to open there. */
  case ReadOnly
  /** The Mitigation design view's own pane and list: opens the form in place. */
  case EditInPlace(edit: MitigationId => Unit)

/** What one row shows of a mitigation, saved or not. */
final case class MitigationLine(
  id:      Option[MitigationId],
  name:    SafeName.SafeName,
  stage:   MitigationSpec.MitigationStage,
  tooltip: String,
  stale:   Boolean,
  outcome: ScopeOutcome
)

object MitigationLine:
  def saved(response: TreeStructureResponse, mitigation: Mitigation): MitigationLine
  def draft(draft: MitigationDraft, stale: Set[MitigationId], outcome: ScopeOutcome): MitigationLine

/** The name cell. The warning mark shows when `line.outcome`'s applied scope
  * is empty, with `NoticeMessages.AppliesToNoNode` as its tooltip, followed in
  * the `Failed` case by one line per binding problem.
  *
  * {{{
  * outcome = Resolved(Set(a))  // no mark
  * outcome = Resolved(Set())   // ⚠, tooltip: AppliesToNoNode
  * outcome = Failed(problems)  // ⚠, tooltip: AppliesToNoNode, then each problem
  * }}}
  */
def nameCell(line: MitigationLine, link: MitigationLink): HtmlElement

/** The link's modifiers on a name: class, tooltip and click. */
def nameLink(id: MitigationId, link: MitigationLink): Seq[Modifier[HtmlElement]]

def staleBadge(id: MitigationId, link: MitigationLink): HtmlElement
```

Generalise: `StaleBadgeAction` gains the name and the in-place case.
`EditInPlace` carries the action, because the pane's click opens the form.

**`TreeNodeRow.scala`.** One new parameter, applied to the label span:

```scala
labelModifiers: Seq[Modifier[HtmlElement]]
```

It joins `prefixContent` and `suffixContent` and has no default, so each
caller states it.

**`TreeDetailView.scala`.** `staleAction: MitigationPanel.StaleBadgeAction`
becomes `mitigationLink: MitigationPanel.MitigationLink`. `mitigationRow`
passes `MitigationPanel.nameLink(id, link)` as `labelModifiers`. A
mitigation's line renders `nameCell(MitigationLine.saved(...), link)`. Its
class comment's sentence that a click on a mitigation row does nothing is
brought to the new behaviour.

**`FormulaInput.scala`, new component.**

```scala
object FormulaInput:
  /** How long after the last keystroke a formula is checked, in milliseconds.
    * Chosen by this project. */
  val CheckDebounceMillis: Int = 300

  def apply(
    labelText:       String,
    inputId:         String,
    text:            Var[String],
    placeholderText: String,
    instant:         Signal[Boolean],
    onCheck:         String => Unit,
    onSubmit:        Option[() => Unit],
    messages:        Signal[List[String]],
    disabled:        Signal[Boolean]
  ): HtmlElement
```

Replace: the text area, the blur check, the debounce and the parse-error line
of `AnalyzeView.scala:664-706` render through it.

**`MitigationList.scala`, new component, replacing `AbsoluteStatementList.scala`.**

```scala
final case class MitigationListRow(
  draft:     MitigationDraft,
  line:      MitigationLine,
  effect:    String,
  scopeSize: Option[NonNegativeInt],
  unsaved:   Boolean
)

object MitigationList:
  def apply(
    rows:     Signal[List[MitigationListRow]],
    onAdd:    () => Unit,
    onEdit:   SafeName.SafeName => Unit,
    onDelete: SafeName.SafeName => Unit,
    locked:   Signal[Boolean]
  ): HtmlElement

  /** One line saying what a draft does. */
  def effectText(draft: MitigationDraft, nodeName: NodeId => Option[SafeName.SafeName]): String
```

`AbsoluteStatementList.figuresText` moves here and `effectText` calls it.
`scopeSize` is `None` while no saved tree is loaded.

**`MitigationFormView.scala`, new view.**

```scala
object MitigationFormView:
  def apply(
    form:        MitigationFormState,
    savedLeaves: Signal[List[(NodeId, SafeName.SafeName)]],
    nodeName:    Signal[NodeId => Option[SafeName.SafeName]],
    onApply:     () => Unit,
    onCancel:    () => Unit,
    locked:      Signal[Boolean]
  ): HtmlElement
```

**`MitigationDesignView.scala`, new view.**

```scala
object MitigationDesignView:
  def apply(session: DesignSession, appConfigState: AppConfigState): HtmlElement
```

Its regions are those of §3.14. The left column holds the branch toolbar, the
tree picker, the list, the open form, and the save button with its summary. The
right column holds the comparison pane.

**`DesignView.scala`.**

```scala
def apply(
  session:                DesignSession,
  wsState:                WorkspaceState,
  distributionChartState: DistributionChartState,
  appConfigState:         AppConfigState
): HtmlElement
```

The absolute statement list and the override popup leave it. The right column
holds the tree picker and the preview over the distribution chart.

**`TreeBuilderView.scala`.**

```scala
def apply(session: DesignSession, chartState: DistributionChartState, debugUi: Signal[Boolean]): HtmlElement
```

**`AppShell.scala`.** Gains `mitigationDesignView: HtmlElement` and a third
`routableView`.

**`AnalyzeView.scala`.** `openOverride` becomes
`openMitigation: (BranchChoice, TreeId, MitigationId) => Unit`. The baseline
card passes `MitigationLink.OpensForm`, and compare cards pass `ReadOnly`. The
query panel renders `FormulaInput`.

**`ErrorMessages.scala`.**

```scala
def viewFailedLines(failure: ViewFailure, nameOf: ErrorSubject => Option[String]): List[String]

/** For a caller whose failure names nothing a user can name. */
val Unnamed: ErrorSubject => Option[String]

/** The labels a failed save's lines carry, from the tree the session loaded
  * and the request it sent. */
def subjectNames(tree: Option[RiskTree], sent: Option[RiskTreeUpdateRequest]): ErrorSubject => Option[String]

def nodeLabel(name: String): String        // Node 'name'
def mitigationLabel(name: String): String  // Mitigation 'name'
```

The label is a `String` because a request entry's name is the text the user
sent, which may itself be the refused value and so has no refined type. It
reaches only the browser's own text nodes.

**`FailureNotice.scala`.**

```scala
def apply(failure: ViewFailure, retry: Option[() => Unit], nameOf: ErrorSubject => Option[String]): HtmlElement
```

**`LECChartView.scala`.** Gains `nameOf: Signal[ErrorSubject => Option[String]]`.

**`BlockedMessages.scala`.** `DesignUnsavedWork` gets the sentence in §3.11.
New: `MitigationsLocked` while a save runs, and `TreeHasUnsavedNodes` for the
target field's line.

**`NoticeMessages.scala`.** New: `scopeMatches(count: NonNegativeInt, stage:
MitigationSpec.MitigationStage, names: List[SafeName.SafeName])`, the sentence
of §3.7, and `ShownScopeNames: Int = 5`, from the approved feature text. New
for §3.15:

```scala
/** What the warning mark's tooltip opens with, on a mitigation whose resolved
  * scope holds no node. */
val AppliesToNoNode: String =
  "Applies to no node in this tree version. A control can match nothing when it is set up before the nodes it targets exist, or after they were removed."

/** The mitigations of a tree whose resolved scope holds no node. */
def mitigationsReachingNoNode(count: NonNegativeInt): String =
  s"$count mitigation(s) apply to no node in this tree version"
```

Keep: `absentMitigations` counts mitigations a column names that the tree does
not hold, and this counts mitigations the tree holds that reach no node.

**`AnalyzeView.scala`, the chart surface.** One `child.maybe` beside the two
notices there, reading `MitigationReadout.reachingNoNode` over the card's
structure read. **`MitigationList.scala`** shows the same line above its rows,
counted over the drafts' scopes.

**Removed files.** `AbsoluteStatementList.scala`, `OverridePopup.scala` and
`OverrideEdit.scala`, and `OverrideEditSpec.scala`. A Bash removal under
`modules/` is refused by the protocol hook, so the user removes them with
`git rm`, and the commands come with the implementation report.

---

## 5. Phases

### 5.1 Order against MTR

MTR is open: its Part D and Part E have not landed. Its inventory names
`AnalyzeView.scala`, `TreeDetailView.scala`, `TreeNodeRow.scala`,
`MitigationPanel.scala`, `BlockedMessages.scala`, `NoticeMessages.scala`,
`DesignView.scala`, `FormInputs.scala`, `AnalyzeQueryState.scala`,
`TreeViewState.scala`, `Main.scala`, `ValidationMessages.scala`,
`ErrorLocation.scala` and `RiskTreeKnowledgeBase.scala`, and this plan edits
each of them. The project's gate rule is that plans worked in parallel keep
disjoint inventories (`CLAUDE.md`, Mechanical enforcement). So this plan's
first edit comes after MTR has closed and its line has left the approval token.

### 5.2 The phases

1. **Phase 1, `common` and `server`.** §4.1 and §4.2: `requireBindable` and
   `requireBindableTargets`, `StructuralKnowledgeBase`, `MitigationStage`, the
   three public checks, the generalised name rule and `RetentionPercent`.
2. **Phase 2, `app`.** §4.3 and §4.4, including the empty-scope warning of
   §3.15.

The rewrite is the continuation (§12). It starts once the engine release it
depends on exists, and it ships whole as its own part of this plan.

Each phase lands with every tier green and its own commit before the next
starts. BATS suites C and A run at the end of each phase.

---

## 6. ADR alignment

### 6.1 Compliance

- **ADR-001** (validation). Compliant. The browser runs the request's own
  refinements before sending (§3.8), and the server still refines everything
  in the decoder and in `resolve`.
- **ADR-010** (errors). Compliant. The two new `FieldProblem` cases have codes,
  and no sentence crosses the wire.
- **ADR-011** (imports). Compliant.
- **ADR-017** (tree requests). Compliant. No request type changes. Three
  `private[requests]` functions become public with their signatures unchanged.
- **ADR-018** (nominal identifiers). Compliant. `MitigationDraft.id` is a
  `MitigationId`.
- **ADR-019** (frontend). Compliant. `DesignSession`, `TreeSaveState` and
  `MitigationEditState` own the state the views share. Every new component
  takes signals and callbacks and creates no `Var`, apart from local UI state
  as `TreeDetailView` keeps it.
- **ADR-025** (routing). Compliant. Sections are not routed, so no URL changes.
- **ADR-028** (query evaluation). Compliant, with §1 and §2 amended as §6.2
  states: a targeting predicate is evaluated by `StructuralKnowledgeBase` in
  `common`, on both sides.
- **ADR-029** (injection). Compliant. A target is user text reaching the
  parser, bounded and refined as today. A written target is also bound against
  the structural catalog, which its §3 row for `TargetingPredicate.create`
  states, as amended in §6.2.
- **ADR-033** (exceptions). Compliant. An untranslatable bind error is a defect
  and throws, as in the resolver today.
- **ADR-034** (mitigation valuation). Compliant. Valuation is unchanged.
- **ADR-035** (error leakage). Compliant. Its §5 paragraph on
  `ScopeOutcome.Failed` stays true, because the structure read keeps reporting a
  stored predicate that does not bind.
- **ADR-036** (confidential identifiers). Compliant. No workspace identifier is
  read or shown.
- **ADR-037** (constants and closed sets). Compliant. Each new set is an enum
  in its owner's companion, and each constant states its origin.
- **ADR-038** (response shapes). Compliant. No response changes shape.
- **ADR-039** (ingress). Compliant. A stored predicate and a submitted one pass
  the same `create`, which is "the same refinements the request path uses". The
  bind is a check of a written value against the catalog, as
  `requireStoredAnchors` checks a written anchor against the tree. Neither runs
  on a read, because what each checks against can change after the write. This
  reading of ADR-039 is this plan's, under `MDV-D-3`.
- **ADR-040** (analysis reads). Compliant. The comparison pane sends the curve
  requests Analyze sends. A mitigation that reaches no node has no effect, as
  §3 states, and the view says so (§3.15).

### 6.2 Decision-record passages this plan amends

The three additions below are written into the records.

**ADR-028 §1.** After its last sentence, which ends "too large to transfer per
query.":

> A mitigation's targeting predicate is not a query. It reads only the
> tree's structure, so `StructuralKnowledgeBase` in `common` evaluates it on
> both sides: the server resolves stored scopes with it, and the browser shows
> the scope of a predicate being written.

**ADR-028 §2.** After the numbered list under "`RiskTreeKnowledgeBase` does
both halves:":

> Its structural predicates and `node_id` are `StructuralKnowledgeBase`'s, in
> `common`, and `RiskTreeKnowledgeBase` adds the valuation and mitigation-state
> symbols to them.

**ADR-029 §3, the row for `TargetingPredicate.create`.** After "…a single free
variable, and no mitigation-state predicate and no node name.":

> A target a request writes is also checked by `TargetingPredicate.requireBindable`:
> it uses only the six structural predicates, and it binds against
> `Signatures.targetingCatalog`. A stored target is not checked again when it is
> read, and one that no longer binds applies to no node.

The adr-constraints skill's Layer 3 row "ADR-029 × ADR-028" stays true and is
not changed.

---

## 7. Decisions

No decision is open.

### MDV-D-1 — The layout of the Mitigation design view

**Ruled 2026-11-26: option A, the Design view's split.** §3.14 states the
layout. Option B, three columns at 25%, 35% and 40%, was not taken.

### MDV-D-2 — How the name-to-identifier rewrite is built

**Ruled 2026-11-26: option A, an engine release.** vql-engine's printer is
fixed so that its output parses back to the same formula. The engine plan is
`docs/archive/plans/DONE_PLAN-printer-round-trip.md` in the repository
`vague-quantifier-logic`, released as vql-engine 0.24.0.
The browser then rewrites as decision 16 ruled, in the continuation (§12).
Option B, a node picker with no rewrite, was not taken.

### MDV-D-3 — What a mitigation that applies to no node does

**Ruled 2026-11-26: an empty scope is a valid outcome, shown with a warning.**
The user's rule is the one a SQL join with no matching rows follows. A
mitigation whose scope is empty has no effect and fails nothing, whether its
predicate matches nothing or no longer binds. The view shows the warning of
§3.15. The bind runs when a predicate is written and not when it is read
(§3.8), so `create`, `ScopeOutcome` and the structure read are unchanged.
Neither option first put to the user was taken: option A bound on the request
path inside `create`, and option B refused the read.

---

## 8. Verification plan

### 8.1 Tests to add or change

**`common`:**

- `TargetingPredicateSpec`: `create`'s cases unchanged, `Mitigated(x)` still
  `TargetingMitigationStateReferenced`, and `create("gt_loss(x, x)")` and
  `create("foo(x)")` still succeed. `requireBindable`: `gt_loss`, `gt_prob`,
  `mitigation_named` and `mitigation_id` refused as
  `TargetingPredicateNotAllowed`; `foo(x)` refused as
  `TargetingPredicateUnbindable(UnknownPredicate)`; `node_id("not-an-id")`
  refused as `TargetingPredicateUnbindable(UnreadableLiteral)`;
  `leaf(x) /\ descendant_of(x, node_id("<ulid>"))` accepted; every refusal at
  `TargetingSource`.
- `RiskTreeUpdateRequestSpec`: a new target that does not bind is refused at
  its mitigation; a target sent unchanged from the stored mitigation is not
  checked; a changed target is checked. `RiskTreeDefinitionRequestSpec`: every
  target is checked.
- `TreeStructureResponseSpec` is not needed: the response is unchanged.
- `StructuralKnowledgeBaseSpec`, new: each of the six predicates and `node_id`
  over a four-node tree; the stage keeps leaves for `Parameter`; the catalog's
  symbol names equal the dispatcher's symbol names.
- `FolSymbolsSpec`, which the VEA plan creates: `admittedInTarget` and `structural` for every case;
  `nonStructuralPredicates` holds exactly the cases `structural` refuses;
  `fromSymbol` lower-cases.
- `ValidationMessagesSpec`, new: the three new arms; the admitted-predicate
  sentence names each admitted symbol.
- `MitigationSpec.stageOf`, and `requireDistinctNames` over a non-mitigation type.
- `ScopeOutcomeSpec`: unchanged, and green.

**`server`:**

- `MitigationScopeResolverSpec`: its cases kept, now through
  `StructuralKnowledgeBase`, including the `Failed` cases. A stored predicate
  using `gt_loss` reads, and resolves to `Failed` with an empty applied scope.
- `RiskTreeKnowledgeBaseSpec`: the structural and the own dispatcher key sets are
  disjoint; the full catalog's names equal the full dispatcher's.
- `QueryServiceLiveSpec`: unchanged, and green.

**`app`:**

- `TreeBuilderStateSpec`: add, update and remove drafts; a duplicate name and a
  count over the ceiling refused at the given subject; a mitigation change marks
  the builder dirty; `toUpdateRequest` sends drafts with an id as
  `mitigations` and the others as `newMitigations`; an unstamped draft asks
  for `Restamp`, a complete one for `KeepIfUnchanged`.
- `MitigationEditSpec`, from `OverrideEditSpec`: every transition.
- `AbsoluteFiguresFormStateSpec`: its cases through the new constructor, and a
  new statement for each of the three `ReplacedParts`.
- `MitigationReadoutSpec`: `failuresOf` unchanged; `reachingNoNode` holds a
  `Resolved` empty scope and a `Failed` one, and not a non-empty scope.
- `NoticeMessagesSpec`, new: `mitigationsReachingNoNode` states its count.
- `MitigationFormStateSpec`: every refusal shows under the input it names; a
  likelihood factor and a severity factor are told apart; a step's figure shows
  under its own step.
- `MitigationFormAgreementSpec`: §3.8.
- `DesignSessionSpec`: the load policy's three cases with a stubbed confirm,
  including the decline that reverts the branch.
- `ErrorMessagesSpec`: a refusal at each labelled subject carries its label;
  `Unnamed` gives the bare sentence.
- `AnalyzeQueryStateSpec`: `validateNow(text)` checks the text it is given.

**`serverIt`:** `MitigationPersistenceItSpec`: unchanged, and green.

### 8.2 Commands, all green

```bash
sbt commonJS/compile                       # the moved structural code compiles for the browser
sbt 'commonJVM/test; server/test'
sbt app/test
docker ps -a --filter name=register_it_ -q | xargs -r docker rm -f; docker network ls --filter name=register_it_ -q | xargs -r docker network rm; docker volume ls --filter name=register_it_ -q | xargs -r docker volume rm
sbt serverIt/test
tests/bats/run-suites.sh C A               # the user runs it at the end of each phase
```

The first command settles the one premise the accepted echo left open: that
the structural code compiles for Scala.js once it is in `common`. vql-engine
is cross-built (`crossProject(JVMPlatform, JSPlatform)` in its `build.sbt`), and
`StructuralKnowledgeBase` names only `common` types.

### 8.3 Browser checks, the user's

1. The sidebar shows three sections, and Mitigation design lists a tree's
   mitigations.
2. A relative mitigation with target `leaf(x)` saves, and the pane's grid
   lists it.
3. Typing `gt_loss(x, x)` shows a refusal under the target field.
4. A click on a mitigation's name in Analyze opens its form in Mitigation
   design; with unsaved node work the name is disabled and its tooltip says why.
5. A stale absolute statement, edited and applied, loses its badge after the
   save.
6. A mitigation targeting `leaf(x) /\ descendant_of(x, node_id("<a leaf>"))`
   shows the warning mark in the grid and the list, and the notice line counts
   it.

---

## 9. Terminology impact

No entry is stale. §3.9 "Resolved scope" already states `MDV-D-3`'s rule: "A
predicate that no longer fits the tree's vocabulary resolves to no nodes and is
reported, and the mitigation then changes nothing." §3.6 already states it for
an absolute statement whose leaf is deleted: it "applies to no node, like any
mitigation whose target matches nothing". §3.8 "Targeting predicate" says a
target "may use only the tree's structure", and the plan brings the write path
to that wording. No other decision changes a term.

---

## 10. Documents the work makes stale

Each is corrected in the same pass as the code that makes it stale.

- `docs/user/UI-GUIDE.md`, "The Design view" and the Analyze paragraph on the
  stale badge's link.
- `docs/user/GUIDED-TOUR.md`, the popup steps of step 11.
- `docs/operate/CONFIGURATION.md`, the `REGISTER_DEBUG_UI` row, which names the
  Design view.
- `docs/archive/plans/DONE-PLAN-MITIGATION-TREE-ROWS.md` line 36, "A click on it does
  nothing.", an implemented plan.

---

## 11. Inventory

`.claude/bin/approve-inventory` writes
`docs/dev/plans/PLAN-MITIGATION-DESIGN-VIEW-INVENTORY.md` from the proposed
paths, which go to `.claude/protocol/pending` with the plan's presentation for
approval. The continuation's files are proposed as their own amendment
when the engine release exists.

---

## 12. Continuation: the name-to-identifier rewrite

**Status:** vql-engine 0.24.0 is released. It ships the printer fix of the
engine plan `docs/archive/plans/DONE_PLAN-printer-round-trip.md`, in the
repository `vague-quantifier-logic`. `docs/archive/plans/DONE-PLAN-VQL-ENGINE-0-24-ADOPTION.md` adopts
it, and this part follows the main phases, which follow that plan. It ships
whole.

**What it does.** Decision 16 ruled: "The browser replaces every name with its
identifier and shows the result. It sends only the identifier form." An author
types `leaf(x) /\ descendant_of(x, node_named("Servers"))` in the target field.
The field shows, under the input:

> Saved as: leaf(x) /\ descendant_of(x, node_id("01HX…"))

Apply stores the identifier form in the draft. Each name resolves against the
saved tree the session holds. Node names are unique within a tree, so a name
names at most one node.

**The engine version.** The rewrite needs vql-engine 0.24.0, whose
`FOLPrinter.print` writes text that `FOLParser.parse` reads back as the same
formula. `docs/archive/plans/DONE-PLAN-VQL-ENGINE-0-24-ADOPTION.md` pins it, with Scala 3.10.1, so
this part changes no pin. The rewrite writes `node_id("…")`, whose argument is
text between quotes. A target holds no number, so the engine's split of
numbers from text (its ADR-026) changes nothing the rewrite prints.

**`app`, `TargetRewrite.scala`, new.**

```scala
object TargetRewrite:
  /** The predicate with every `node_named("…")` replaced by `node_id("…")` of
    * the node holding that name in `names`, printed with `FOLPrinter.print`
    * and passed through `TargetingPredicate.create`. A name no node holds is
    * refused at `subject`'s `TargetingSource` field.
    *
    * {{{
    * toIdentifiers("eq(x, node_named(\"Servers\"))", Map(Servers -> 01HX…), s)
    * // Success(TargetingPredicate("eq(x, node_id(\"01HX…\"))"))
    * toIdentifiers("eq(x, node_named(\"Nowhere\"))", Map(Servers -> 01HX…), s)
    * // Failure(TargetingNodeNameUnknown(Nowhere))
    * }}}
    */
  def toIdentifiers(
    source:  String,
    names:   Map[SafeName.SafeName, NodeId],
    subject: ErrorSubject
  ): Validation[ValidationError, TargetingPredicate]
```

The `String` is the author's text before it is refined, as the request field
is. No action (keep): no existing member rewrites a formula. No action (holds,
inverse pair): `FOLParser.parse` of the printed text gives back the formula
with each name replaced, which `TargetRewriteSpec` pins as a law test.

**`ErrorLocation.scala`, `FieldProblem`, one new case.**

```scala
case TargetingNodeNameUnknown(name: SafeName.SafeName)
```

Its code is `INVALID_FORMAT`. No action (keep): `TargetingNodeNameReferenced` refuses a
name the server receives, and this refuses a name the browser cannot resolve.
It is raised only in the browser and never crosses the wire.

**Tests.** `TargetRewriteSpec`: a name becomes its identifier; two names in one
formula; an unknown name is refused; a formula with no name is returned as
`create` returns it; the output parses back to the input with each name
replaced (the engine's round-trip law, observed from register).

**Its inventory amendment** names
`modules/common/src/main/scala/com/risquanter/register/domain/errors/ErrorLocation.scala`,
`modules/common/src/main/scala/com/risquanter/register/domain/data/iron/ValidationMessages.scala`,
`modules/app/src/main/scala/app/state/MitigationFormState.scala`, which the main
part creates, and the new `modules/app/src/main/scala/app/state/TargetRewrite.scala`
with `modules/app/src/test/scala/app/state/TargetRewriteSpec.scala`. It is
proposed with this part's presentation.
