# Plan CL: a limit on curves, per card in the app and per request on the server

**Status:** Written for approval. No source edit is authorized by this document
until it is approved and named in the approval token. **Date:** 2027-01-01.
**Plan code:** CL. **Base commit:** `67c20dab`.
**Inventory:** `docs/dev/plans/PLAN-CL-CURVE-LIMIT-INVENTORY.md`. It does not
exist yet. The user creates it by running `.claude/bin/approve-inventory` on the
proposal in `.claude/protocol/pending`.

---

## Objective

Two limits on loss exceedance curves become settings.

1. **The card limit.** A card of the Analyze page draws at most a set number of
   curves. One checked box of the card's grid draws one curve. The app applies
   the limit. The default is 13.
2. **The request cap.** The server refuses a curve request that states more
   than a set number of curves. The default is 26.

The plan changes nothing else. A mirrored card, the requests a card sends and
the chart stay as they are.

## Background

### What the limit is today

A card's grid has one row per node and one column per selection. A selection
is the set of mitigations a valuation applies. `CurveGrid.check`, in
`modules/app/src/main/scala/app/state/CurveGrid.scala`, refuses a box only when
its node has no box yet and 13 nodes already have one:

```scala
case (true, nodes) if !nodes.contains(node) && nodes.size >= cap => None
```

The value is the constant `LECChartState.MaxCheckedNodes`. A card has up to
eight columns, so 13 nodes can draw 104 curves. The limit does not bound what a
chart draws.

### What a curve request may state today

A curve request is the body of `POST …/nodes/lec-multi`. It is a list of
valuations. A valuation is one selection and the nodes whose curves are wanted
under it. `LECCurvesMultiRequest.MaxValuations` is 16, and a valuation names at
most `RiskTree.MaxNodes`, which is 10 000, nodes. One request may state 160 000
curves.

`RiskTreeServiceLive.getLECCurvesMulti` resolves every curve and holds all
results before it samples any of them. Each result holds up to one loss per
trial, and the default is 10 000 trials. The answer holds up to 100 points per
curve. Any caller can send the request, because creating a workspace needs no
key. The threat model's entry T10, in
`docs/dev/threat-models/APPLICATION-TM.md`, is open on unbounded work and does
not record this path.

### Why the request cap is 26

Each card sends its own curve request, so the server sees one card's curves at
a time. A mirrored card is a comparison card whose boxes follow the baseline
card's. `AnalyzeView.mirrorSource` gives it the baseline's hand-checked boxes
and the boxes its own query run checked:

```scala
baseline.handOnly.restrictedTo(held).withRunBoxes(runBoxes.intersect(held))
```

Each set is limited where it is made, and nothing limits their sum. With a card
limit of 13 a mirrored card holds at most 26 checked boxes. No card states
more, so 26 is the largest request the app sends.

### How each process reads a setting

The server reads `modules/server/src/main/resources/application.conf` at
startup. The file holds each default, and an environment variable overrides it.

The app runs in the browser, which has no environment variables. The frontend
container's start script, in `containers/prod/Dockerfile.frontend-prod`, reads
its variables with a fallback and writes `/config.json`. The app fetches that
file. `AppConfigState` decodes it.

---

## Decisions — all ruled

The user ruled each of these on 2026-12-31 and 2027-01-01.

- **CL-D-1 — the card limit counts curves.** It counts every checked box of the
  card, in hidden columns too. It is configurable, and its default is 13, the
  value the project chose for the limit it replaces.
- **CL-D-2 — the server enforces a request cap.** A request over the cap is
  refused with `400`. It is never cut short, because ADR-040 §4 says the answer
  "leaves out none that was" asked for. The cap is configurable.
- **CL-D-3 — the cap defaults to 26**, twice the card limit's default, for the
  reason under "Why the request cap is 26".
- **CL-D-4 — each setting has one reader.** The server reads
  `REGISTER_MAX_CURVES_PER_REQUEST`. The frontend container reads
  `REGISTER_MAX_CURVES_PER_CARD`. The app does not learn the server's cap. Where
  a deployment sets the card limit above half the cap, a full mirrored card's
  request is refused, and the card shows the server's refusal.
- **CL-D-5 — the frontend's mechanism is unchanged.** The start script gains
  one field, in the form of its existing fields.
- **CL-D-6 — a run that the limit cuts short has its own sentence**, stating
  how many of its matches are drawn. Where the sentence is shown stays with the
  hover texts plan that MTR-D-47 of `docs/archive/plans/DONE-PLAN-MITIGATION-TREE-ROWS.md` names.
- **CL-D-7 — no other behaviour changes.** A mirrored card may still pass the
  card limit. This plan replaces rule 1 of Part B and MTR-D-13 of
  `docs/archive/plans/DONE-PLAN-MITIGATION-TREE-ROWS.md` only in what the limit counts.

Open decisions: none.

---

## Exact content

### Server: the setting

`modules/server/src/main/resources/application.conf`, in `simulation`, after
`curveTailCutoff`:

```
    # The most curves one curve request may state, over all its valuations.
    # Chosen by this project: twice the app's limit per card, which is the
    # largest request the app sends.
    maxCurvesPerRequest = 26
    maxCurvesPerRequest = ${?REGISTER_MAX_CURVES_PER_REQUEST}
```

`modules/common/src/main/scala/com/risquanter/register/configs/SimulationConfig.scala`:

```scala
  * @param maxCurvesPerRequest The most curves one curve request may state,
  *   over all its valuations
  */
final case class SimulationConfig(
  defaultNTrials: PositiveInt,
  defaultTrialParallelism: PositiveInt,
  maxConcurrentSimulations: PositiveInt,
  defaultSeed3: Long,
  defaultSeed4: Long,
  curveTickCount: PositiveInt,
  curveTailCutoff: Probability,
  maxCurvesPerRequest: PositiveInt
)
```

The existing `DeriveConfig[PositiveInt]` decodes the field, so a value of zero
or below stops the server at startup.

`docker-compose.yml`, in the environment of `register-server`:

```yaml
      REGISTER_MAX_CURVES_PER_REQUEST: "${REGISTER_MAX_CURVES_PER_REQUEST:-26}"
```

### Server: the refusal

`modules/common/src/main/scala/com/risquanter/register/domain/errors/ErrorLocation.scala`:

```scala
enum BoundedCollection:
  case Nodes, Mitigations, Children, PipelineSteps, Valuations, Curves
```

`modules/common/src/main/scala/com/risquanter/register/domain/data/iron/ValidationMessages.scala`,
in `entries`:

```scala
    case BoundedCollection.Curves        => "curves"
```

`modules/common/src/main/scala/com/risquanter/register/http/requests/AnalysisRequests.scala`,
in `object LECCurvesMultiRequest`:

```scala
  /** Refuses valuations that state more than `limit` curves together. A
    * valuation states one curve for each node it names. The limit is the
    * server's setting, so the service runs this, before it loads the tree.
    *
    * {{{
    * // limit = 26; two valuations of 13 nodes each, then a third of 1 node
    * requireCurveCount(List(v13, w13), limit)       // succeeds
    * requireCurveCount(List(v13, w13, x1), limit)   // fails: TooMany(Curves, 27, 26) at request.Valuations
    * }}}
    */
  def requireCurveCount(
    valuations: List[CurveValuationRequest],
    limit:      PositiveInt
  ): Validation[ValidationError, Unit] =
    ValidationUtil.requireAtMost(
      BoundedCollection.Curves,
      NonNegativeInt.count(valuations.map(_.nodeIds.size).sum),
      NonNegativeInt.count(limit),
      ErrorLocation.requestField(FieldName.Valuations)
    )
```

`modules/server/src/main/scala/com/risquanter/register/services/RiskTreeServiceLive.scala`,
in `getLECCurvesMulti`, as the first step after the tracing attributes:

```scala
        _ <- LECCurvesMultiRequest.requireCurveCount(valuations, simulationConfig.maxCurvesPerRequest)
               .toZIOValidation(TrustZone.Client)
```

The refusal is a `Rejected` at the `Client` zone, so it answers `400` with the
sentence "too many curves: 27 exceeds the limit of 26".

### Frontend container: the setting

`containers/prod/Dockerfile.frontend-prod`, in the start script, before the
`printf` that writes `/tmp/config.json`:

```sh
# maxCurvesPerCard — the most curves a card of the Analyze page draws. A whole
# number of one to four digits with no leading zero is passed on. Anything
# else becomes 13, so the file stays valid JSON and the SPA can decode it.
RAW_MAX_CURVES_PER_CARD=${REGISTER_MAX_CURVES_PER_CARD:-13}
case "${RAW_MAX_CURVES_PER_CARD}" in
    ''|0*|*[!0-9]*|?????*) MAX_CURVES_PER_CARD=13 ;;
    *)                     MAX_CURVES_PER_CARD=${RAW_MAX_CURVES_PER_CARD} ;;
esac
printf '{"scenariosEnabled": %s, "appVersion": "%s", "debugUi": %s, "maxCurvesPerCard": %s}' \
    "${SCENARIOS_ENABLED}" "${SAFE_APP_VERSION}" "${DEBUG_UI}" "${MAX_CURVES_PER_CARD}" > /tmp/config.json
```

The four-digit bound is chosen here. It keeps the value inside an `Int`.

`docker-compose.yml`, in the environment of `frontend`:

```yaml
      # The most curves a card of the Analyze page draws.
      REGISTER_MAX_CURVES_PER_CARD: "${REGISTER_MAX_CURVES_PER_CARD:-13}"
```

`modules/app/public/config.json`, which serves the Vite development server:

```json
{"scenariosEnabled": true, "appVersion": "dev", "debugUi": true, "maxCurvesPerCard": 13}
```

### App: reading the setting

`modules/app/src/main/scala/app/state/AppConfigState.scala`:

```scala
  private val maxCurvesPerCardVar: Var[PositiveInt] = Var(AppConfigState.DefaultMaxCurvesPerCard)

  /** The most curves a card draws. The default while the fetch is in flight,
    * if it fails, or when the field is absent. */
  val maxCurvesPerCard: StrictSignal[PositiveInt] = maxCurvesPerCardVar.signal
```

In `refresh`, in the `Right(cfg)` arm:

```scala
              cfg.maxCurvesPerCard.foreach(maxCurvesPerCardVar.set)
```

In the companion:

```scala
  /** The card limit where `/config.json` states none. Chosen by this project. */
  val DefaultMaxCurvesPerCard: PositiveInt = 13

  private final case class ConfigPayload(
    scenariosEnabled: Boolean,
    appVersion:       Option[String],
    debugUi:          Option[Boolean],
    maxCurvesPerCard: Option[PositiveInt]
  )
  private object ConfigPayload:
    /** A whole number above zero, refined as it is read (ADR-039). */
    private given JsonDecoder[PositiveInt] = JsonDecoder[Int].mapOrFail(_.refineEither[Greater[0]])
    given JsonDecoder[ConfigPayload] = DeriveJsonDecoder.gen[ConfigPayload]
```

The two `= None` defaults of `ConfigPayload` are removed. The derived decoder
still reads an absent key as `None`.

### App: the rule

`modules/app/src/main/scala/app/state/CurveGrid.scala`:

```scala
  /** The grid with `node`'s box checked in `column`. `None` when the box is
    * not checked yet and `cap` boxes already are. A box already checked
    * passes at any count. A column not held takes no checked box. */
  def check(column: GridColumn, node: NodeId, cap: PositiveInt): Option[CurveGrid] =
    (holds(column), isChecked(column, node), checkedCurves.size >= cap) match
      case (false, _, _)       => Some(this)
      case (true, false, true) => None
      case (true, _, _)        => Some(copy(checked = checkedWith(column, checkedIn(column) + node)))

  /** The previous run's Inherent boxes unchecked, then `matches` checked under
    * Inherent in order until `cap` boxes are checked. A match the user already
    * checked stays the user's. A match the limit refuses is left unchecked
    * and reported, and the matches after it are still tried, because one of
    * them may hold its box already. */
  def withMatches(matches: List[NodeId], cap: PositiveInt): MatchesApplied

  /** `nodes` checked under `column` in order, each refused once `cap` boxes
    * are checked. A refused node is left unchecked and reported, and the nodes
    * after it are still tried, because one of them may hold its box already.
    *
    * {{{
    * // cap = 2; Inherent holds n1 and n3
    * grid.withChecked(GridColumn.Inherent, List(n2, n3), cap = 2)
    * // n2 refused, n3 kept: MatchesApplied(Inherent holds n1 and n3, pastLimit = true)
    * }}}
    */
  def withChecked(column: GridColumn, nodes: List[NodeId], cap: PositiveInt): MatchesApplied
```

The bodies of `withMatches` and `withChecked` are unchanged. The comment of
`checkedNodes` loses "The limit counts these." The class comment's example
reads `cap = AppConfigState.DefaultMaxCurvesPerCard`.

### App: the card's state

`modules/app/src/main/scala/app/state/LECChartState.scala`. The class gains one
constructor parameter, as a public value, after `sendCurves`:

```scala
  * @param maxCurves      The most curves the card draws.
  …
  val maxCurves:  StrictSignal[PositiveInt]
```

The constant `MaxCheckedNodes` is removed. In the companion:

```scala
  /** Why a card left a box unchecked at its limit. */
  enum CurveLimitRefusal:
    /** A click or a seed asked for a box past `limit`. */
    case Box(limit: PositiveInt)
    /** A run matched `matched` nodes, and `drawn` of them hold an Inherent box. */
    case Run(drawn: NonNegativeInt, matched: NonNegativeInt, limit: PositiveInt)
```

In the class:

```scala
  private val limitRefusalBus: EventBus[LECChartState.CurveLimitRefusal] = new EventBus

  /** Emits when the limit leaves a box unchecked. The view that shows the
    * card's tree shows the notice. */
  val curveLimitRefusals: EventStream[LECChartState.CurveLimitRefusal] = limitRefusalBus.events

  /** Check or uncheck one cell's box. A box the limit refuses leaves the grid
    * as it is and emits on `curveLimitRefusals`. The refusal is decided on the
    * grid and the limit read now, because the notice answers the click that
    * asked. */
  def setChecked(column: GridColumn, node: NodeId, on: Boolean): Unit

  /** Apply a run's matches, in the answer's order, unless curves are pinned.
    * `before`, `pinned` and `cap` are the grid, Pin curves and the limit
    * sampled with the answer, and `before` decides the limit notice. */
  def applyMatches(matches: List[NodeId], before: CurveGrid, pinned: Boolean, cap: PositiveInt): Unit

  /** Check `nodes` under `column`, each refused past `cap`. `before` is the
    * grid sampled with the event, and decides the limit notice. */
  def checkAll(column: GridColumn, nodes: List[NodeId], before: CurveGrid, cap: PositiveInt): Unit
```

`setChecked` and `checkAll` emit `Box(cap)`. `applyMatches` emits
`Run(drawn, matched, cap)` when `before.withMatches(matches, cap).pastLimit`
holds. `matched` is the number of matches, and `drawn` is the number of them
whose Inherent box is checked in that result. `selectionCapReached` and
`capReachedBus` are removed.

`modules/app/src/main/scala/app/state/TreeViewState.scala` gains the same
constructor parameter after `sendCurves` and passes it to `LECChartState`:

```scala
  maxCurves:          StrictSignal[PositiveInt]
```

`modules/app/src/main/scala/app/Main.scala` passes
`maxCurves = appConfigState.maxCurvesPerCard` to its three `TreeViewState`
constructions.

### App: the views

`modules/app/src/main/scala/app/views/AnalyzeView.scala`:

- The run subscription samples the limit with the answer:
  `query.runSettled.withCurrentValueOf(view.chartState.grid, view.chartState.curvesPinned, view.chartState.maxCurves)`,
  and passes it to `applyMatches`.
- `SeedInput` gains `cap: PositiveInt`, and `seedInput` combines
  `treeViewState.chartState.maxCurves` into it. `computeSeed` and the two
  `checkAll` calls take `in.cap` in place of `LECChartState.MaxCheckedNodes`.
- The pure `computeSeed` takes `cap: PositiveInt`.

`modules/app/src/main/scala/app/views/BlockedMessages.scala`.
`selectionCapReached` is replaced by:

```scala
  def curveLimitRefused(refusal: LECChartState.CurveLimitRefusal): String = refusal match
    case LECChartState.CurveLimitRefusal.Box(limit) =>
      s"At most $limit curves can be drawn on a card.\nUncheck a box before checking another."
    case LECChartState.CurveLimitRefusal.Run(drawn, matched, limit) =>
      s"$drawn of $matched matches are drawn.\nA card draws at most $limit curves."
```

`modules/app/src/main/scala/app/views/TreeDetailView.scala`.
`capNoticeVisible: Var[Boolean]` becomes
`limitNotice: Var[Option[LECChartState.CurveLimitRefusal]]`. A refusal sets it,
the existing timer clears it after `TransientNoticeMillis`, and the notice shows
`BlockedMessages.curveLimitRefused` of the refusal held. Its position and class
are unchanged.

`modules/app/styles/app.css`: `.selection-cap-notice` gains
`white-space: pre-line;`, so each sentence of a notice stands on its own line,
as in the reason box.

### Outcome lines

Structure:

- No action (none): `CurveGrid.check` is a plain function with a refusal.
  Tested with a grid holding `cap` boxes: a box already checked gives the same
  grid, and a new box gives `None`.
- No action (holds, value with its account): `withChecked` folds the nodes into
  a grid and a flag. An empty list gives `MatchesApplied(this, false)`, so the
  result's shape does not depend on whether a box changed.
- No action (none): `requireCurveCount` is one check of one sum. An empty list
  gives a count of 0 and succeeds.
- Homomorphism, known to fail: a cap on each valuation's count is not a cap on
  the sum. 16 valuations of 26 nodes each pass a check per valuation and state
  416 curves. `requireCurveCount` is therefore applied to the sum.
- No action (none): `curveLimitRefused` is a total function of a closed set,
  one arm for each case.
- No action (none): the `PositiveInt` decoder of `ConfigPayload` is a
  refinement at ingress. The input 0 is refused.

Family search:

- No action (keep): `BoundedCollection.Curves` is a new case of the existing
  set. One site maps each case to a value, `ValidationMessages.entries`, and it
  gains the arm.
- No action (keep): `requireCurveCount` stays a new function. The nearest
  member is `RiskTree.requireNodeCount`, which bounds one collection by a fixed
  constant. This one bounds a sum by a configured value. It reuses
  `ValidationUtil.requireAtMost`.
- No action (keep): `SimulationConfig.maxCurvesPerRequest` stays a new field.
  The nearest member is `WorkspaceConfig.maxTreesPerWorkspace`, which bounds
  trees per workspace.
- Action (replace): `AppConfigState.DefaultMaxCurvesPerCard` and the
  `maxCurves` signal replace `LECChartState.MaxCheckedNodes`. The sites that
  move are `LECChartState.setChecked`, `applyMatches` and `checkAll`,
  `AnalyzeView.computeSeed`'s caller and `TreeDetailView`'s notice.
- No action (keep): `CurveLimitRefusal` stays a new set.
  `grep -rnE "enum [A-Za-z]*(Error|Failure|Problem|Refusal|Kind|Notice)\b" modules/app/src/main/scala`
  returns `RequestFailure`, `LocalProblem`, `NodeKind`, `CurveColorKind`,
  `FormKind` and `GlobalError`, and none states why a box stayed unchecked.
- No action (keep): the `JsonDecoder[PositiveInt]` stays private to
  `ConfigPayload`. The nearest member is the `NonNegativeInt` decoder in
  `OpaqueTypes.scala`, which admits zero.

Raw primitives: `cap: Int` becomes `cap: PositiveInt` in every signature above.
No signature this plan writes holds a raw primitive where a type exists.

---

## ADR alignment

- **ADR-016** — deviation, resolved by amendment. It rules that a setting
  lives in `application.conf`. The card limit is read by the app, which cannot
  read that file. Amendment, appended to the Decision list:

  > A setting that only the app in the browser reads is stated by the frontend
  > container. Its start script reads the environment variable with a fallback
  > and writes the value into `/config.json`, and the app decodes it into the
  > refined type the domain declares (ADR-039 §1). The fallback is the setting's
  > default, and `docs/operate/CONFIGURATION.md` lists it.

- **ADR-039** — compliant after one row. §1's table lists the server's borders
  only, and the app's decode of `/config.json` is a border it does not name.
  New row:

  > | Frontend container's `/config.json` → app | `AppConfigState`'s decoder |

- **ADR-040** — amended. §5's first paragraph gains:

  > A curve request states at most `SimulationConfig.maxCurvesPerRequest`
  > curves over all its valuations, 26 by default. The value is the server's
  > setting, so the service's entry step checks it, before the tree is loaded.

- **ADR-017 §6** — compliant. The refusal uses `ValidationUtil.requireAtMost`
  and `FieldProblem.TooMany`, as every count ceiling does.
- **ADR-001, ADR-010, ADR-035** — compliant. The refusal is a located
  `ValidationError`, a `Rejected` at the `Client` zone, and its sentence holds
  two counts and no identifier.
- **ADR-038** — compliant. `BoundedCollection` keeps its derived codec, and the
  new case adds one spelling to the wire.
- **ADR-037** — compliant. The closed set sits in its owner's companion, and
  each default is a named value or a line of a configuration file.
- **ADR-019** — compliant. `AppConfigState` owns the limit's `Var` and hands
  down a signal.
- **ADR-027, ADR-026** — compliant. The frontend image gains one line of its
  start script.

`adr-constraints` needs no new row: no record is added.

---

## Document impact

- `docs/operate/CONFIGURATION.md`: two rows, `REGISTER_MAX_CURVES_PER_REQUEST`
  (CL-D-2, CL-D-3) and `REGISTER_MAX_CURVES_PER_CARD` (CL-D-1), and the
  `/config.json` sample and text gain `maxCurvesPerCard` (CL-D-5).
- `docs/user/UI-GUIDE.md`: "A card draws curves for at most 13 nodes." (CL-D-1)
- `docs/user/GUIDED-TOUR.md`: "A card draws curves for at most 13 nodes. A node
  checked in several columns counts once." and "A run checks at most 13 nodes"
  (CL-D-1).
- `docs/archive/plans/DONE-PLAN-MITIGATION-TREE-ROWS.md`: rule 1 of Part B, MTR-D-13 and
  the second item of MTR-D-47 say "13 nodes" (CL-D-1, CL-D-7).
- `.claude/rules/scala-style.md`: its sentence on a setting names
  `application.conf` only. The agent cannot write this file. The edit is handed
  to the user with the ADR-016 amendment.
- `docs/user/TERMINOLOGY.md` and `docs/dev/CONCEPTS.md`: no passage is stale.

---

## Verification plan

Tests added or changed:

- `modules/common/src/test/scala/com/risquanter/register/http/requests/AnalysisRequestsSpec.scala`:
  `requireCurveCount` passes at the limit, refuses one above it with
  `TooMany(Curves, 27, 26)`, passes an empty list, and counts the sum over
  valuations.
- `modules/server/src/test/scala/com/risquanter/register/configs/ValidatedConfigSpec.scala`:
  the setting decodes, and zero is refused at load.
- `modules/server/src/test/scala/com/risquanter/register/services/RiskTreeServiceLiveSpec.scala`:
  a request over the cap is `Rejected` at `Client` before the repository is
  read, and a request at the cap is answered.
- `modules/server-it/src/test/scala/com/risquanter/register/http/HttpApiIntegrationSpec.scala`:
  a request over the cap answers `400`.
- `modules/app/src/test/scala/app/state/CurveGridSpec.scala`: the limit counts
  boxes over all columns, a hidden column's boxes count, a box already checked
  passes at the limit, and a run fills to the limit.
- `modules/app/src/test/scala/app/state/LECChartStateSpec.scala`: a refused
  click emits `Box(limit)`, a run cut short emits `Run` with its two counts,
  and a changed limit binds the next click.
- `modules/app/src/test/scala/app/views/TreeDetailViewSpec.scala`: the notice
  shows the sentence of the refusal it holds.
- `tests/bats/suite-c-in-memory.bats`: `/config.json` holds
  `"maxCurvesPerCard": 13`, and a curve request of 27 curves answers `400`.

The existing tests that name `MaxCheckedNodes` or build a `SimulationConfig`, a
`TreeViewState` or an `LECChartState` take the new value or argument.

Commands, each expected to pass:

```bash
sbt 'commonJVM/test; server/test; tmCheck/test'
sbt app/test
sbt 'serverIt/test'
tests/bats/run-suites.sh C A
```

`serverIt/test` runs after the Docker cleanup of the `register-dev` skill.

Browser checks, at the end:

1. On the enterprise tree, check 13 boxes across two columns. A 14th is
   refused with "At most 13 curves can be drawn on a card."
2. Uncheck every box and run the query that matches all 21 leaves. 13 boxes
   are checked, and the notice reads "13 of 21 matches are drawn."

---

## Sequencing

This plan's inventory shares files with `docs/archive/plans/DONE-PLAN-MITIGATION-TREE-ROWS.md`, so it
is implemented after that plan is closed.

At close, `/code-review-routine` is due on the diff, and `/threat-modelling`
stage 9 is due on both models: the plan changes a deployment file, ADR-040,
which the models cite, and code at a boundary. Stage 9 records the request cap
as a control of T10.
