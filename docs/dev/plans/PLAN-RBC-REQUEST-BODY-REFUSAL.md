# PLAN-RBC-REQUEST-BODY-REFUSAL

Plan code `RBC`. Decisions in this document are labelled `RBC-D-<n>`.

**Status.** Written 2026-11-22. `RBC-D-1` and `RBC-D-2` are ruled as of
2026-11-23 (§8). The planning-phase review of the decision records is in §6.
Updated 2026-11-23 against `docs/archive/plans/DONE-PLAN-MITIGATION-TREE-ROWS.md` Part A, which has
landed: Phase 2 is no longer waiting, its decoders are those of §3.2, and it
gains §3.5. `RBC-D-3` is ruled as of 2026-11-23, and no decision is open.
Brought to the build of version 0.29.2 on 2026-12-19: §2 is checked against
Tapir 1.14.1 and zio-json 1.1.3, the versions `build.sbt` pins, §7 runs
`tmCheck/test`, and §9 states that every part of
`docs/archive/plans/DONE-PLAN-MITIGATION-TREE-ROWS.md` is implemented. The plan is approved, and
nothing of it is implemented.

---

## 1. What this plan is for

A request body is the JSON text a client sends with a request. A decoder is the
code that turns that text into a typed value. Reading a body can fail in two
ways. The text is not readable: it is cut off, a key is missing, or a number
stands where text is expected. Or the text is readable and one value in it
breaks a rule of its type.

The server answers both the same way today. A client that sends a well-formed
body with one refused value is told the body could not be read.

`docs/archive/plans/DONE-PLAN-ERROR-WIRE-BOUNDARY.md` ruled the correction as
its decision `EWB-D-41` and designed it in its §5.4. That plan is closed and the
correction is not in the code: its file `RequestBodyCodec.scala` was never
created, and every endpoint declares its body with Tapir's `jsonBody`. This plan
builds the correction.

**Scope, taken from that ruling.** A value a body decoder read and then refused
is answered with the refusal's own problem. A body that is not readable is
answered as unreadable, as today. The status stays `400`. The location stays
the whole request. The submitted value never appears in the answer.

**Not in scope.** Locating a body refusal at a field. Reporting a misspelled or
missing key as anything but unreadable. Any change to the tree create and
update requests, whose values are refined in `resolve` (ADR-001 §2) and never
fail in a decoder for a refused value.

---

## 2. How a body refusal travels today

Three components carry it.

**zio-json**, the JSON library, lets a decoder that refines its value fail with
one string. `mapOrFail` takes a function returning `Either[String, B]`.

**Tapir**, the HTTP library, wraps the decoder. Its body codec calls
`decodeJson` and, on a failure, splits zio-json's rendered message at the first
`(`. The part before it is the path. The part between that `(` and the final
`)` is the message. It returns
`DecodeResult.Error(body, JsonDecodeException(List(JsonError(message, path)), cause))`.
Checked against the class files of `tapir-json-zio_3-1.14.1` and
`tapir-core_3-1.14.1`: `TapirJsonZio.zioCodec` and `parseErrorMessage` do this,
and `JsonDecodeException` and `JsonError` are public case classes.

zio-json renders a failure as its path followed by the message in parentheses.
Checked against the class file of `zio-json_3-1.1.3`: `JsonError.render` writes
`.` before a field, `[` and `]` around an index, `{` and `}` around a sum-type
case, and `(` and `)` around the message. So a path holds no parenthesis, and
Tapir's split returns the decoder's string unchanged.

**`WireDecodeFailureHandler`** turns Tapir's failure into the answer. Its
mapping has this arm:

```scala
case DecodeResult.Error(_, _) => FieldProblem.Unreadable(ExpectedInput.Declared)
```

So every body failure is `Unreadable`. The refining decoders make it worse by
writing prose. This is `ScenarioName`'s, in `OpaqueTypes.scala`:

```scala
given JsonDecoder[ScenarioName] = JsonDecoder[String].mapOrFail(s =>
  fromString(s).left.map(_.map(ValidationError.describe).mkString(", ")))
```

The refusal is a `ValidationError`, which holds a `FieldProblem`, the closed set
of things that can be wrong with a value. `describe` flattens it into a
sentence, and the typed problem is lost before it leaves the decoder.

**One example.** A client posts `{"name":"<a name of 138 characters>","source":…}`
to create a scenario. The JSON is well formed. `ScenarioName` refuses the
length. The answer is `400` with one error: location `Whole`, problem
`Unreadable`, code `TYPE_MISMATCH`. After this plan the problem is the length
refusal, code `INVALID_LENGTH`. A body cut off after `{"name":"x"` still answers
`Unreadable`.

---

## 3. The design

Two things change, whichever mechanism `RBC-D-1` selects.

1. A refining decoder reached by a request body fails with the encoded form of
   its problems, not with prose.
2. The server reads that encoded form back and answers with those problems. Text
   that does not decode as problems is zio-json's own, and answers `Unreadable`.

The test for "is this one of our refusals" is whether the string decodes. No
convention has to be remembered: a decoder that writes prose is answered as
unreadable, which is today's behaviour.

### 3.1 The encoded form — both options

`modules/common/src/main/scala/com/risquanter/register/domain/errors/AppError.scala`,
in `object ValidationError`, beside `describe`:

```scala
  /** The refusals as the text a refining JSON decoder fails with: the problems
    * in their encoded form. zio-json's `mapOrFail` offers one string, and
    * `problemsInDecoderRefusal` reads it back. The locations are dropped,
    * because a body reports at the request as a whole.
    *
    * {{{
    * decoderRefusal(List(ValidationError(ErrorLocation.Whole, FieldProblem.Required)))
    * // ["Required"]  — the JSON array of the problems
    * }}}
    */
  def decoderRefusal(errors: Iterable[ValidationError]): String

  /** The problems a decoder's failure text carries, or none when the text is
    * not one of ours: zio-json's own messages are prose and decode as nothing.
    * `problemsInDecoderRefusal(decoderRefusal(es)) == es.map(_.problem).toList`
    * is the pair's law. */
  def problemsInDecoderRefusal(text: String): List[FieldProblem]
```

Structure: a prism. `decoderRefusal` is the total build and
`problemsInDecoderRefusal` the partial parse, with the law stated above
(`.claude/rules/scala-algebraic-design.md`, "Totality and inverse-pair
recognition").

Family search. The family is the functions of `object ValidationError` in
`AppError.scala`; its existing member is
`def describe(error: ValidationError): String`. The nearest existing pair is
`IronTapirCodecs.refused` and `IronTapirCodecs.problemIn`
(`modules/common/src/main/scala/com/risquanter/register/http/codecs/IronTapirCodecs.scala`),
which carry one problem through Tapir's `customMessage` slot. It is not reused,
for two reasons. Its carrier is one Tapir validation error per problem, and a
decoder has one string for all of its problems. And a domain decoder in
`OpaqueTypes.scala` should not depend on the Tapir codec object.

Raw primitives. `decoderRefusal` returns `String` because zio-json's
`mapOrFail` takes `Either[String, B]`, a third-party signature. The `text`
parameter is `String` because it is a library's failure message, arbitrary text
whose parse is this function.

### 3.2 The decoders converted

A decoder is converted when a request body reaches it and it refines. The other
refining decoders in `common` are not touched: no request body reaches them, and
their failure text has other readers. Not converted: the configuration decoders,
`SafeName`, `Url`, `SecureUrl`, `BranchRef`, `ContentHash`, `TreeId`,
`WorkspaceKeySecret`, `Authenticated`, `TraceId`, the numeric refinements, the
query-problem word types, `RiskLeaf`, `RiskPortfolio`, `RiskTree`, `Mitigation`,
`Provenance`, `DistributionShape`, `ResultTransformSpec`, and
`IronTapirCodecs.nonEmptyDecoder`.

Phase 1, in
`modules/common/src/main/scala/com/risquanter/register/domain/data/iron/OpaqueTypes.scala`:

```scala
  given JsonDecoder[ScenarioName] = JsonDecoder[String].mapOrFail(s =>
    fromString(s).left.map(ValidationError.decoderRefusal))

  given JsonDecoder[BranchChoice] = JsonDecoder[String].mapOrFail {
    case "main" => Right(BranchChoice.Main)
    case s      => ScenarioName.fromString(s).map(BranchChoice.Scenario(_)).left.map(ValidationError.decoderRefusal)
  }

  given JsonDecoder[CommitHash] = JsonDecoder[String].mapOrFail(s =>
    CommitHash.fromString(s).left.map(ValidationError.decoderRefusal))

  given JsonDecoder[QueryText] = JsonDecoder[String].mapOrFail(s =>
    fromString(s).left.map(_ =>
      ValidationError.decoderRefusal(List(ValidationError(ErrorLocation.Whole, FieldProblem.TooLong(MaxLength))))))
```

`QueryText.fromString` returns Iron's sentence, and its constraint is
`MaxLength[2048]` alone, so its one refusal is `TooLong(QueryText.MaxLength)`.
The browser's query pane already names it so, in `AnalyzeQueryState.scala`:
`case Left(_) => Left(FieldProblem.TooLong(QueryText.MaxLength))`.

These four are reached by `CreateScenarioRequest` (`name`, and `source` through
`ScenarioSourceDto.Branch` and `ScenarioSourceDto.Commit`), `RevertTreeRequest`
(`toCommit`) and `QueryRequest` (`query`).

Phase 2, the analysis bodies `ProbOfExceedanceRequest` and
`LECCurvesMultiRequest`, as `docs/archive/plans/DONE-PLAN-MITIGATION-TREE-ROWS.md` Part A left them.
`ProbOfExceedanceRequest` derives its codec and refines nothing of its own. It
reaches the selection's decoder. `LECCurvesMultiRequest` holds a list of
`CurveValuationRequest`, and each of those holds a selection. Four refusing
decoders are reached:

- `modules/common/src/main/scala/com/risquanter/register/domain/data/MitigationSelection.scala`,
  the `codec` given of `MitigationSelection`:
  `fromRaw(raw).toEither.left.map(e => ValidationError.decoderRefusal(e.toChunk))`.
- `modules/common/src/main/scala/com/risquanter/register/http/requests/AnalysisRequests.scala`,
  the `codec` givens of `CurveValuationRequest` and `LECCurvesMultiRequest`:
  the same replacement.
- `OpaqueTypes.scala`: the `JsonDecoder` givens of `NodeId` and `MitigationId`,
  and the `JsonFieldDecoder` given of `MitigationId`:
  `.left.map(ValidationError.decoderRefusal)`.

A `JsonFieldDecoder` decodes a map key. A selection's `mitigations` map is keyed
by `MitigationId`, so a body reaches that one. No analysis body holds a map keyed
by `NodeId`, so `NodeId`'s field decoder is not converted. How zio-json renders
a refused key is not checked. Phase 2's first test settles it: a selection whose
key is not a mitigation identifier must answer that identifier's problem. If it
does not, the field decoder stays as it is and the plan says so.

The problems these decoders report, and which then reach the answer, are
`Required` and `TooMany(Valuations, …)` and `DuplicateSelection` from
`LECCurvesMultiRequest.create`, `TooMany(Nodes, …)` from
`CurveValuationRequest.create`, `TooMany(Mitigations, …)` from the selection,
and `NodeIdsEmpty` and `TooMany(Nodes, …)` from `ScopeRestriction.nodesOnly`.
Each is answered at `ErrorLocation.Whole`, so a `NodeIdsEmpty` does not say
which mitigation's list was empty. That follows from the scope in §1.

zio-json stops at the first element whose decoder refuses. A body whose second
valuation states an empty node list is answered with that valuation's problems,
and the valuations after it are not read.

**A consequence outside requests.** `ScenarioName`, `BranchChoice`,
`CommitHash`, `NodeId` and `MitigationId` are also decoded from stored values
and from responses. Any reader of their failure text then sees the encoded
problems where it saw a sentence. Phase 1's first step lists those readers with
`grep` and the report names each one. A reader that shows the text to a person
is a finding presented before the decoder is changed.

### 3.3 The mechanism — written for option B of `RBC-D-1`

`modules/server/src/main/scala/com/risquanter/register/http/WireDecodeFailureHandler.scala`:

```scala
  /** Every `ValidationError` for the rejected input: where it is and what it is.
    * A body a refining decoder refused answers one error per problem the
    * decoder reported. Every other failure answers one. */
  private[http] def toValidationErrors(
    failure: DecodeResult.Failure,
    input:   EndpointInput[?]
  ): NonEmptyChunk[ValidationError]

  private def logRejection(errors: NonEmptyChunk[ValidationError], input: EndpointInput[?], status: StatusCode): UIO[Unit]
```

`toValidationErrors` replaces `toValidationError`. It gains one arm, placed
before the existing `Error` arm:

```scala
      case DecodeResult.Error(_, DecodeResult.Error.JsonDecodeException(errors, _)) =>
        // the problems of errors.flatMap(e => ValidationError.problemsInDecoderRefusal(e.msg)),
        // or Unreadable(ExpectedInput.Declared) when there are none
```

The handler sends `WireError.RequestRejected(errors.toList, trace)`. The other
arms are unchanged, and each still yields one error. No endpoint file changes.
No `catch` is written (ADR-033 §2).

`logRejection` renders its line with `DiagnosticText.bounded`, the function a
failure's own log line uses. It keeps at most 20 entries, each cut to 300
characters, and then the count of the rest (ADR-035 §5). A body refusal can now
hold several problems, so the handler's line needs the same bound.

Answering every problem, where an Iron codec's refusal keeps the first, is this
plan's choice. A decoder such as `MitigationSelection`'s accumulates its
refusals, and `RequestRejected` holds a list.

### 3.4 The mechanism — option A of `RBC-D-1`, as `EWB-D-41` ruled it

New file
`modules/common/src/main/scala/com/risquanter/register/http/codecs/RequestBodyCodec.scala`:

```scala
object RequestBodyCodec:
  /** The body input every endpoint that takes one declares, in place of
    * `jsonBody`. */
  def jsonRequestBody[A: JsonEncoder: JsonDecoder: Schema]: EndpointIO.Body[String, A]
```

It decodes with `JsonDecoder.unsafeDecode` over a
`zio.json.internal.FastStringReader`, catches `JsonDecoder.UnsafeJson(trace)`,
and returns `DecodeResult.InvalidValue` when
`problemsInDecoderRefusal(JsonError.render(trace))` finds problems and
`DecodeResult.Error` otherwise. Nine endpoint declarations change from
`jsonBody` to `jsonRequestBody`: two in `WorkspaceLifecycleEndpoints.scala`, two
in `WorkspaceTreeEndpoints.scala`, two in `WorkspaceAnalysisEndpoints.scala`, and
one each in `ScenarioEndpoints.scala`, `WorkspaceQueryEndpoints.scala` and
`DistributionPreviewEndpoints.scala`. The handler's `InvalidValue` arm reads the
problems. §3.1 and §3.2 are the same under both options.

### 3.5 Phase 2 — the analysis decoders refuse an oversized body by its count

Today a refused analysis body answers one `Unreadable`, so the number of
problems a decoder collects never reaches the answer. After Phase 2 it does.
The answer is then bounded only if the decoders stop at a count above its
ceiling. ADR-001 §1 states that rule for a tree submission: "`resolve` refuses
the submission by its count alone, before any entry is refined, so the work and
the refusal are bounded by the ceilings and not by the request body". The
analysis decoders do not follow it, and two consequences follow.

**The work grows with the body.** `LECCurvesMultiRequest.create` computes its
three checks side by side:

```scala
    val selections = valuations.map(_.selection)
    val distinctV: Validation[ValidationError, Unit] =
      Validation.validateAll(
        selections.distinct
          .map(selection => selections.count(_ == selection))
```

`distinctV` is computed whatever the count. For each distinct selection it
counts the whole list, so the cost is the number of valuations times the number
of distinct selections. One valuation with its own one-mitigation selection is
about 100 bytes of JSON, so the 8 MiB body ceiling (ADR-017 §6,
`REGISTER_MAX_REQUEST_BYTES`) admits about 80 000 of them. Stated in pairs,
that is 40 000 distinct selections counted over 80 000 entries, about
3.2 × 10⁹ comparisons, for a request whose ceiling is 16 valuations. The figure
is computed from the code and not measured. Any caller holding a workspace key
can send it, and `POST /workspaces` hands out keys.

**The refusal grows with the body.** `MitigationSelection.fromRaw` refines every
entry of the `mitigations` map beside the count check. A map of 100 000 entries,
each with an empty node list, refuses with one `TooMany` and 100 000
`NodeIdsEmpty`. Phase 2 would answer all of them.

The correction, in the same files Phase 2 edits. No signature changes.

`LECCurvesMultiRequest.create`: a list above `MaxValuations` is refused by its
count alone. Below it, the empty-list and duplicate checks accumulate as now.

```scala
    countV.flatMap(_ => Validation.validateWith(presentV, distinctV)((_, _) => new LECCurvesMultiRequest(valuations)))
```

with `distinctV` a `def` or a local inside the `flatMap`, so it is not computed
when the count is refused.

`MitigationSelection.fromRaw`, case `Raw.Selected`: a map above
`RiskTree.MaxMitigations` is refused by its count alone. Below it, every entry
is refined and every refusal accumulates as now.

```scala
    case Raw.Selected(mitigations) =>
      countV.flatMap(_ => entriesV.map(_.toMap)).flatMap(create)
```

with `entriesV` likewise not computed when the count is refused.
`CurveValuationRequest.create` and `ScopeRestriction.nodesOnly` check one count
and refine nothing per entry, so they are unchanged.

After the correction the most problems one analysis answer carries is
`RiskTree.MaxMitigations` `NodeIdsEmpty` refusals, 1 000, because zio-json stops
at the first refused valuation. That is a bound set by a ceiling.

---

## 4. Observable wire changes

For the five request bodies named in §3.2, a value the decoder refuses answers
`400` `RequestRejected` whose errors carry the refinement's problems. Today it
carries one `Unreadable(Declared)`. The status, the location `Whole` and the
answer to an unreadable body do not change. The tree create, the tree update
and the distribution preview do not change, because their bodies hold raw
values.

One change reaches past the answer's contents. Under §3.5 an analysis body above
a count ceiling is refused with that count's `TooMany` alone, where today the
decoder also refines its entries.

---

## 5. Phases

**Phase 1.** §3.1, the four decoders of §3.2, the mechanism `RBC-D-1` selects,
and the tests of §7. Its first step is the reader search of §3.2.

**Phase 2.** The analysis decoders of §3.2 and the count correction of §3.5.
`docs/archive/plans/DONE-PLAN-MITIGATION-TREE-ROWS.md` Part A has landed, so the decoders are those it
left. That plan's token line is still open, and its inventory names
`MitigationSelection.scala`, `AnalysisRequests.scala` and their two specs, which
are also on this plan's inventory. Phase 2 edits them only while no change to
them from that plan is in the working tree. Under option B the endpoint file is
not edited by this plan at all.

---

## 6. ADR alignment

| Record | Bears on | Finding |
|---|---|---|
| ADR-001 §1 | the decoders | Compliant. Each decoder still calls its smart constructor. |
| ADR-001 §2 | the sentence "`WireDecodeFailureHandler` answers any refused body with one `Unreadable` problem at `ErrorLocation.Whole`" | Stale once this lands. `RBC-D-2` proposes the wording. The exception the sentence supports still holds: zio-json stops at the first value that fails, and the location is the whole request. |
| ADR-035 §4 and §5 | the answer | Compliant. The answer is the declared `RequestRejected`. It carries typed problems and no sentence a backend composed. zio-json's own text is read only to test whether it decodes, and is never forwarded. |
| ADR-033 | the mechanism | Option B writes no catch (§2). Option A catches the named `JsonDecoder.UnsafeJson` at a third-party call (§3). Both comply. |
| ADR-037 | constants | Compliant. No literal is added. |

| ADR-010 §2 | the decoders | Compliant, and closer than today. "The error carries no sentence": a decoder now fails with its problems and not with a sentence. No status changes. |
| ADR-017 | the tree requests | Compliant. They are not touched, and §3's relation to ADR-001 stands. |
| ADR-038 | response shapes | Compliant. `RequestRejected` keeps its shape. The aggregate decoders of §1 are not converted. |
| ADR-039 §4 | the request border | Compliant. Its smell "Flattening an accumulated validation at ingress" is what the four decoders do today and stop doing. A value decoder cannot know which field of which body it sits in, so the refusal reports at the whole request, as the Iron codecs' do. |
| ADR-002 | the rejection log line | Compliant. The line stays `INFO`, because a rejected request is caller-caused. |
| ADR-035 §5 | the rejection log line | A gap in the first draft, closed in §3.3: the line is bounded with `DiagnosticText.bounded`. |
| ADR-036 | what a problem may carry | Compliant. `WorkspaceId` has no serialiser, so no `FieldProblem` can carry one. |

| ADR-040 §2 and §4 | the analysis bodies | Compliant. The selection's alternatives, the valuations and the answer are unchanged. |
| ADR-040 §5 | the analysis bounds | Its sentence "Every breach is reported together, and an oversized body is refused before the handler runs" describes neither the code nor §3.5. zio-json stops at the first refused valuation, and under §3.5 a body above a ceiling reports that count alone. `RBC-D-3` rules the replacement wording, written in the Phase 2 pass. |

The check this section planned for Phase 2, whether the analysis decoders refuse
an oversized body by its count alone, was run against the code Part A of
`docs/archive/plans/DONE-PLAN-MITIGATION-TREE-ROWS.md` left. They do not, and §3.5 is the correction.

`.claude/skills/adr-constraints/SKILL.md`, Layer 3, row ADR-001 × ADR-017 says a
decoder "turns every located refusal into one `Unreadable` at the whole
request". It is corrected with ADR-001's sentence, in the same pass.

---

## 7. Verification plan

`modules/server/src/test/scala/com/risquanter/register/http/WireDecodeFailureHandlerSpec.scala`,
a new suite driving the real `jsonBody[CreateScenarioRequest]` codec:

1. A body that is not JSON answers `Unreadable`.
2. A well-formed body whose name is too long answers the problem
   `ScenarioName.fromString` reports, and not `Unreadable`.
3. That answer holds no part of the submitted name.
4. A body cut off after its first field answers `Unreadable`.
5. A body with a missing key answers `Unreadable`.
6. A body of 20 000 opening brackets answers `Unreadable` and the test process
   survives. The figure is `EWB-D-41`'s, chosen there to exceed any stack a
   recursive parse would need.

The existing cases that call `toValidationError` call `toValidationErrors` and
assert on its single element. No assertion is weakened.

New file
`modules/common/src/test/scala/com/risquanter/register/domain/errors/DecoderRefusalSpec.scala`:
the law of §3.1 over several problems, prose decoding to no problem, and each
Phase 1 decoder's failure text decoding to its constructor's problems.

`modules/server-it/src/test/scala/com/risquanter/register/http/QueryEndpointSpec.scala`:
the over-long query case also asserts that the answer's problem is
`TooLong(QueryText.MaxLength)`.

Phase 2 adds, in `AnalysisRequestsSpec.scala` and `MitigationSelectionSpec.scala`:

1. A refused map key decodes to `MitigationId`'s problem (§3.2).
2. A selection of 1 001 entries, each with an empty node list, is refused with
   one `TooMany(Mitigations, …)` and no `NodeIdsEmpty`.
3. A selection of two entries with empty node lists is refused with two
   `NodeIdsEmpty`, as now.
4. A request of 17 valuations, two of them equal, is refused with one
   `TooMany(Valuations, …)` and no `DuplicateSelection`.
5. A request of two equal valuations is refused with `DuplicateSelection(2)`,
   as now.
6. Each decoder's failure text decodes, through `problemsInDecoderRefusal`, to
   the problems its constructor reports.

The existing cases that assert a refusal of these decoders keep their
assertions. A case that today expects both a count refusal and an entry refusal
from one oversized body is the one assertion §3.5 changes, and none exists in
the two specs at the time of writing.

Commands, each of which must pass:

```bash
sbt 'commonJVM/test; server/test; tmCheck/test'
sbt app/test
docker ps -a --filter name=register_it_ -q | xargs -r docker rm -f; docker network ls --filter name=register_it_ -q | xargs -r docker network rm; docker volume ls --filter name=register_it_ -q | xargs -r docker volume rm
sbt "serverIt/test"
```

At the end of each phase the user runs `tests/bats/run-suites.sh C A`.

A last step searches `docs/user/` for `TYPE_MISMATCH` and "could not be read",
and reports any passage that describes a refused body value.

Documents corrected in the pass that makes them false. ADR-001 §2's sentence
(`RBC-D-2`) and the Layer 3 row of `.claude/skills/adr-constraints/SKILL.md`
with Phase 1. With Phase 2: ADR-040 §5's sentence (`RBC-D-3`), and in
`docs/archive/plans/DONE-PLAN-MITIGATION-TREE-ROWS.md`, an implemented plan, the sentence "Rules 1 to 7
are checked by the decoders, so a refused body answers as any unreadable body
does (ADR-001 §2, ADR-040 §5)", which becomes "Rules 1 to 7 are checked by the
decoders, so a refused body answers with the decoder's problems at the whole
request (ADR-001 §2, ADR-040 §5)."

---

## 8. Decisions

No decision is open.

### RBC-D-3 — ADR-040 §5's sentence on reporting breaches — RULED 2026-11-23

**Ruled: the count is checked first (§3.5), and the sentence is replaced with
the proposed wording in the Phase 2 pass that makes the current wording false.**
Bounding the work a request can cause outranks reporting every problem of an
over-limit request in one answer.

Current: "Every breach is reported together, and an oversized body is refused
before the handler runs."

Proposed: "Within one selection, and within one list of valuations, every
breach is reported together. A collection above its ceiling is refused by its
count alone, before any entry is refined, as ADR-001 §1 rules for a tree
submission. zio-json stops at the first valuation whose decoder refuses, so the
valuations after it are not read. An oversized body is refused before the
handler runs."

The option not taken kept the sentence, made the duplicate check linear and
cut the answer short. It bounded the answer but not the work, and a cut-short
answer needed a change to the wire shape to say so.

### RBC-D-1 — which component tells a refusal from unreadable text — RULED 2026-11-23

**Ruled: Option B. The handler reads Tapir's `JsonDecodeException`, and no
endpoint declaration changes.** §3.3 is the mechanism. §3.4 is kept as the
record of the option not taken.

**Option A — a body codec of this service's own (`EWB-D-41` as ruled).** §3.4.
*Pros:* it reads zio-json's typed trace and does not depend on how Tapir splits
a message. A refusal is Tapir's `InvalidValue`, the same result an Iron codec
gives. *Cons:* nine endpoint declarations change, two of them in a file another
plan is rewriting. It names `zio.json.internal`, a package with no stability
promise. It adds a `catch`. Whether `FastStringReader` compiles for Scala.js is
not checked, and `sbt commonJS/compile` settles it.

**Option B — the handler reads Tapir's `JsonDecodeException`.** §3.3. *Pros:*
one function changes on the server and no endpoint does, so every body is
covered, the ones added later included. No internal package and no `catch`.
*Cons:* it depends on Tapir's split at the first `(`, which §2 checked for
1.14.1 only, the version the build pins. A Tapir upgrade that changed it would
turn refusals back into
`Unreadable`, and test 2 of §7 would fail.

`EWB-D-41` did not weigh Option B. Its four options were a generic parse before
the typed one, no change, relabelling every failure, and the body codec.

### RBC-D-2 — ADR-001 §2's sentence — RULED 2026-11-23

**Ruled: the sentence is replaced with the proposed wording, in the same pass
as the code change that makes the current wording false.**

Current: "A zio-json decoder can fail only with a string, and
`WireDecodeFailureHandler` answers any refused body with one `Unreadable`
problem at `ErrorLocation.Whole`. Decoding those values would turn a list of
located refusals into one unlocated one."

Proposed: "A zio-json decoder stops at the first value it refuses and can fail
only with a string, and `WireDecodeFailureHandler` answers a refused body at
`ErrorLocation.Whole`. Decoding those values would turn a list of located
refusals into the first one, unlocated."

---

## 9. File inventory

`docs/dev/plans/PLAN-RBC-REQUEST-BODY-REFUSAL-INVENTORY.md`, which
`.claude/bin/approve-inventory` writes from the agent's block in
`.claude/protocol/pending`. It names the files of §3.1,
§3.2, §3.3, §3.5 and §7. Four of them are also on the inventory of
`docs/archive/plans/DONE-PLAN-MITIGATION-TREE-ROWS.md`: `MitigationSelection.scala`,
`AnalysisRequests.scala` and their two specs (§5). Its Part C added two more,
`OpaqueTypes.scala` and `QueryEndpointSpec.scala`, which Phase 1 edits. Every
part of that plan is implemented, Part E's member of `MitigationSelection`
included, and the plan stays open only until its browser checks pass. Each
phase edits a shared file only while no change to it from that plan is in the
working tree, and re-reads the file first.

## 10. Terminology impact

None. `docs/user/TERMINOLOGY.md` has no entry for a request body, a decoder or a
refused body.
