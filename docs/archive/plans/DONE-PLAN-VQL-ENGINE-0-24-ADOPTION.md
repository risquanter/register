# Plan: adopting vql-engine 0.24.0

**Status:** Written 2026-12-09 at version 0.28.15, approved 2026-12-09, and in
implementation beside `docs/archive/plans/DONE-PLAN-MITIGATION-TREE-ROWS.md` (plan code MTR), whose code
is committed (§10). Implementation stopped at `server`, because ZIO 2.1.24's
trace macro does not compile under Scala 3.10.1. The user's ruling of
2026-12-09 adds §11: every external dependency moves to its newest
cooled-down version. §11 was approved on 2026-12-09, with the decision-record
amendments of §11.8. §11 updates versions without changing how they are
protected (VEA-D-7, §11.6), so it no longer waits on a hash plugin. The OCaml
and Irmin tooling is left as it is (VEA-D-8).
Implemented 2026-12-11. §3–§9 and the version updates of §11 are in, and the
decision-record amendments of §11.8 are approved and edited. The threat-model
assumptions AS7–AS11 hold against the new images. The images build, and
`commonJVM/test`, `server/test`, `app/test`, `serverIt/test` and BATS suites C
and A pass. The plans that wait on this one can now be picked up.
**Plan code:** VEA, the initials of the filename slug `vql-engine-adoption`.
Decisions are `VEA-D-<n>`.
**Inventory:** `docs/archive/plans/DONE-PLAN-VQL-ENGINE-0-24-ADOPTION-INVENTORY.md`.
**Engine version read:** vql-engine 0.24.0, in the repository
`vague-quantifier-logic`: its `CHANGELOG.md`, section "0.24.0", and the sources
under `core/src/main/scala/`.
**Origin:** the user's go of 2026-12-09 for this plan. The continuation of
`docs/dev/plans/PLAN-MITIGATION-DESIGN-VIEW.md` (§12) needs 0.24.0, and this
plan is the adoption it waits for.

---

## 0. Summary

Risquanter Register pins vql-engine 0.23.0 and Scala 3.8.4. vql-engine 0.24.0
needs Scala 3.10, changes the types of a literal validator, a variable name and
a catalog constant, and adds five refusals. This plan moves the build to Scala
3.10.1 and vql-engine 0.24.0. It adapts every call site, translates every new
refusal into `QueryProblem` and `BindProblem`, and echoes a query's own text in
the answer. One behaviour changes for a caller: a number written between quotes
where a loss or a probability is expected is refused. One defect is fixed: a
scope with a free variable other than the quantified one was a server fault,
and it becomes a refusal the caller can act on.

---

## 1. What the release changes, and where it reaches Risquanter Register

Each item quotes the engine's changelog, then names the register code it
reaches.

**1.1 The compiler.** "The library is built with Scala 3.10.1, and its TASTy
files have format 28.10, which a Scala 3.8 compiler cannot read." TASTy is the
type information a Scala 3 library ships, which a compiler reads to compile
against it. `build.sbt` line 2 sets `ThisBuild / scalaVersion := "3.8.4"`.
"The Scala.js artifact is built with Scala.js 1.23.0 and carries IR version
1.22, which a Scala.js linker of 1.22 or later reads." IR, intermediate
representation, is the form Scala.js compiles to and its linker turns into
JavaScript. `project/plugins.sbt`
pins `sbt-scalajs` 1.22.0, so the linker needs no change.

**1.2 A number and text are two kinds of literal.** "`42` is the number 42 and
`"42"` is the text "42"." "**`TypeCatalog.literalValidators` is
`Map[TypeId, LiteralValidator]`.** `LiteralValidator(kind: LiteralKind, parse:
String => Option[Any])` declares whether its sort takes numerals or text." "**A
literal of the other kind no longer binds.** It is refused with the new
`TypeCheckError.LiteralKindMismatch(sort, expected, sourceText)`." This reaches
`RiskTreeKnowledgeBase.schemaFor`, which builds
`Map[TypeId, String => Option[Any]]` (`RiskTreeKnowledgeBase.scala` line 380),
and `BindProblem.fromTypeCheckError`, which matches `TypeCheckError`
exhaustively.

**1.3 A constant's name.** "`TypeCatalog.constants` is
`Map[LiteralText, TypeId]`, … and so does `BoundTerm.ConstRef.name`." This
reaches `FolSymbols.Signatures.constants` (`Map[String, TypeId]`),
`FolSymbols.reservedNames`, and `MitigationSelectionScan.fromSlot` in
`QueryServiceLive.scala`, which matches `ConstRef(ValuationBasis.Inherent.symbol, _)`
against a `String`.

**1.4 A variable's name.** "**A variable's name is a `lexer.VariableText` above
the parsed tree.**" It covers `ParsedQuery.answerVars`,
`QueryBinder.bindSatisfyingFormula`'s `variable` and `BoundVar.name`. This
reaches `QueryRequest.answerVariable` and `MitigationScopeResolver.satisfyingIds`.

**1.5 Evaluation.** "`VagueSemantics.evaluateTyped` and
`TypedSemantics.evaluate` take `answerTuple`, `mode` and `hdrConfig`, and none
has a default." "`EvaluationMode.Exact` … replaces `samplingParams =
SamplingParams.exact`." "A result lists its elements in the domain's order",
as a `Vector` where it was a `Set`. This reaches `QueryServiceLive.evaluate`
and `MitigationScopeResolver.satisfyingIds`.

**1.6 New and changed refusals.** The engine adds
`LexFailure.TokenTooLong(limit)`, `NestingFailure.TooManyCommas(limit)`,
`ValidationProblem.TooManyAnswerVariables(limit)`,
`ValidationProblem.ScopeVariablesNotAnswered(scopeVariables, omitted,
answerVariables)` and `TypeCheckError.LiteralKindMismatch`. It changes
`ParseRefusal.TrailingTokens` to `(first, rest, omitted)`,
`ParseError.Trailing` to `(first, rest, omitted, position)`,
`QuantifiedVariableNotInRange` to `(variable, rangeVariables, omitted)`,
`RangeVariablesNotAnswered` to `(rangeVariables, omitted, answerVariables)`
with `rangeVariables` a `List` in name order, and `UnparseableConstant` to
`(sort, sourceText)`. This reaches `ParseProblem`, `LexProblem`,
`NestingProblem` and `BindProblem` in `common`.

**1.7 The printed query.** "`ParsedQuery.toString` and `BoundVar.toString`
print a name as `Word(x)` where they printed `x`." `QueryServiceLive.evaluate`
sets `queryText = parsed.toString` (line 121), and `QueryResponseBuilder.from`
puts it in `QueryResponse.queryEcho`. `QueryResultCard` shows that field under
a result. `QueryResponse`'s scaladoc states the field as "the original query
text, echoed for display and logging". `ParsedQuery` is a case class with no
printer of its own, so the echo is already the case class's debugging form, and
0.24.0 adds `Word(…)` around every variable in it.

**1.8 Token lengths.** "**A word or a quoted literal holds at most 64
characters.** `TokenText.MaxLength` is 64, and `TokenText.MaxDecimalLength` is
129 for a decimal joined from two words." The refusal field types
`QueryWord`, `QueryDecimal`, `QueryLiteral` and `QueryVariable` in
`OpaqueTypes.scala` state no length, and the comment above `QueryVariable`
says "No maximum length is stated: the query text it comes from has none."

**1.9 What does not reach Risquanter Register.** `RuntimeModel.validateAgainst`,
`VagueQueryResult.isSignificant`, a bare `nil`, `FOLSemantics.satisfiable`,
`vql.quantifier.VagueQuantifier`, `parseFromString` and `SampleSizeCalculator`
have no caller in `modules/` outside the tests named in §8. No stored data
exists, so the changelog's note on stored query text needs no migration. A
stored targeting predicate that stops binding applies to no node
(`ScopeOutcome.Failed`), as today.

---

## 2. Design

**2.1 The build.** `scalaVersion` becomes 3.10.1, the version vql-engine 0.24.0
is built with. `vqlEngineVersion` becomes 0.24.0. The engine is first-party,
so its 14-day cooldown does not apply (ADR-020 §10). Scala is third-party, so
the cooldown applies. The engine repository's commit `ce45ce8`, "Update
scala3-library, ... to 3.10.1 (#33)", was merged on 2026-12-08, and that
repository's Scala Steward proposes no version younger than 14 days (its
commit `b2005c6`). So 3.10.1 was published on or before 2026-11-24. That is an
inference from the bot's policy and not the publication date itself, and §8.3
checks the date on Maven Central before the pin is written.

**2.2 The literal kind of a sort.** `QuerySort` gains `literalKind`, the one
place that states which sorts take numbers and which take text.
`RiskTreeKnowledgeBase` builds each validator's kind from it, and
`BindProblem.describe` writes a literal in the form its sort takes. A
`LiteralKindMismatch` crosses the wire as the literal and its sort, because
the engine's `expected` is the sort's kind, and `fromTypeCheckError` treats a
disagreement as a defect.

```
gt_loss(p95(x, "inherent"), "5000000")
  → TypeCheckError.LiteralKindMismatch(TypeId("Loss"), LiteralKind.Numeral, LiteralText("5000000"))
  → BindProblem.LiteralKindMismatch(QueryLiteral("5000000"), QuerySort.Loss)
  → "A loss is written as a number without quotes, and the query writes "5000000""
```

**2.3 The constants.** `ValuationBasis` gains `literal`, its symbol as the
engine's `LiteralText`. The catalog's constants are keyed by it, and the scan
matches `ConstRef` on it. `symbol` stays a `String`, because "The runtime model
still receives the name as a `String`", and `RiskTreeKnowledgeBase.selectionOf`
matches the runtime value on it.

**2.4 The refusals.** Each new engine case gets one register case with the
same fields, refined. The two validation refusals take the engine's ordered,
cut list and its count. `ParseProblem`'s own cut of trailing tokens goes,
because the engine now cuts to the same seven and counts the rest.

```
Q[>=]^{1/2} x (leaf(x), gt_loss(p95(y, "inherent"), 5))
  0.23.0: parses, then evaluation fails with UnboundVariableError, which
          QueryProblem.fromQueryError treats as a defect: the caller gets 500
  0.24.0: ValidationProblem.ScopeVariablesNotAnswered(List(y), 0, Nil)
          → 422 Unparseable(ScopeVariablesNotAnswered(List(Word(y)), 0, Nil))
          → "The scope formula uses 'y', and a scope may use only the
             quantified variable and the answer variables"
```

**2.5 The echo.** `QueryService.evaluate` takes the request's `QueryText` and
`QueryResponse.queryEcho` is that text, typed `QueryText.QueryText`. The
tracing attribute `query.text` reads the same value. The open plan
`PLAN-QTS-QUERY-TEXT-SPAN.md` removes that attribute, and this plan leaves it
in place.

**2.6 Token lengths.** The four refusal field types gain the engine's length
bounds, so each states the values the engine emits.

---

## 3. Exact signatures

Each new member carries its family-search outcome
(`~/.claude/skills/family-search/SKILL.md`, families in
`.claude/rules/scala-algebraic-design.md`), and each new or changed operation
its structure outcome (`~/.claude/skills/algebraic-structure/SKILL.md`).

### 3.1 `build.sbt`

```scala
ThisBuild / scalaVersion := "3.10.1"
val vqlEngineVersion  = "0.24.0"  // com.risquanter:vql-engine (cross-compiled)
```

### 3.2 `common`

**`FolSymbols.scala`, `QuerySort`, one new member.**

```scala
/** How a literal of this sort is written: a number without quotes, or text
  * between quotes. `None` for a sort no literal stands in, which a variable or
  * a function fills.
  *
  * {{{
  * QuerySort.Loss.literalKind           // Some(LiteralKind.Numeral)
  * QuerySort.NodeIdLiteral.literalKind  // Some(LiteralKind.Text)
  * QuerySort.Node.literalKind           // None
  * }}}
  */
def literalKind: Option[LiteralKind] = this match
  case NodeNameLiteral | NodeIdLiteral | MitigationNameLiteral | MitigationIdLiteral => Some(LiteralKind.Text)
  case Loss | Probability                                                         => Some(LiteralKind.Numeral)
  case Node | Mitigation                                                          => None
```

No action (keep): no existing member states which sorts take numbers. No
action (none): a lookup over a closed set.

**`FolSymbols.scala`, `Signatures` and `reservedNames`, two changed values.**

```scala
val constants: Map[LiteralText, TypeId] = ValuationBasis.values.map(_.literal -> mitigation).toMap

val reservedNames: Set[String] =
  Signatures.functions.keySet.map(_.value) ++ Signatures.predicates.keySet.map(_.value) ++
    Signatures.constants.keySet.map(_.value)
```

`reservedNames` stays `Set[String]`, because it is compared with a mitigation's
and a node's name, which are `SafeName`s read as text. No action (none) for
both.

**`ValuationBasis.scala`, one new member.**

```scala
/** The basis's name as the engine's catalog declares a constant. */
val literal: LiteralText = LiteralText(symbol)
```

No action (keep): `symbol` is the name the runtime model receives, a `String`,
and `literal` is the catalog's key. The engine distinguishes the two types,
and one is computed from the other. No action (none).

**`OpaqueTypes.scala`, four changed constraints.** The bounds are vql-engine's
`TokenText.MaxLength` (64), for a word, and `TokenText.MaxDecimalLength` (129),
for a decimal and for a literal, whose text may be a numeral.

```scala
type QueryVariableConstraint = Match["^[A-Za-z][A-Za-z0-9_]*$"] & MaxLength[64]
type QueryWordConstraint     = Match["^[A-Za-z0-9_']+$"] & MaxLength[64]
type QueryDecimalConstraint  = Match["^[0-9]+\\.[0-9]+$"] & MaxLength[129]
type QueryLiteralConstraint  = Match["^[A-Za-z0-9 /_.+\\-]*$"] & MaxLength[129]
```

No action (keep) for each: the alias exists, and only its constraint narrows.

**`QueryProblem.scala`, `LexProblem`, one new case.**

```scala
enum LexProblem:
  case UnterminatedLiteral, NewlineInLiteral, RefusedLiteralCharacter

  /** A word or a quoted literal holds more than `limit` characters, the
    * engine's constant. */
  case TokenTooLong(limit: NonNegativeInt)
```

No action (keep): the case mirrors `LexFailure.TokenTooLong`, as the others
mirror theirs.

**`QueryProblem.scala`, `NestingProblem`, one new case.**

```scala
/** The text holds more than `limit` commas, the engine's constant. */
case TooManyCommas(limit: NonNegativeInt)
```

No action (keep): it mirrors `NestingFailure.TooManyCommas`.

**`QueryProblem.scala`, `ParseProblem`, two changed and two new cases.**

```scala
/** `rangeVariables` holds at most eight of the range's free variables, in
  * name order, and `omitted` counts the rest. */
case QuantifiedVariableNotInRange(variable: QueryVariableName, rangeVariables: List[QueryVariableName], omitted: NonNegativeInt)

/** `rangeVariables` holds at most eight of the range's free variables other
  * than the quantified one, in name order, and `omitted` counts the rest. */
case RangeVariablesNotAnswered(rangeVariables: List[QueryVariableName], omitted: NonNegativeInt, answerVariables: List[QueryVariableName])

/** The scope has a free variable that is neither the quantified variable nor
  * an answer variable. `scopeVariables` holds at most eight of them, in name
  * order, and `omitted` counts the rest. */
case ScopeVariablesNotAnswered(scopeVariables: List[QueryVariableName], omitted: NonNegativeInt, answerVariables: List[QueryVariableName])

/** The query names more than `limit` answer variables, the engine's constant. */
case TooManyAnswerVariables(limit: NonNegativeInt)
```

No action (keep) for the two new cases: each mirrors its engine case. The two
changed cases take the engine's order and cut.

**`QueryProblem.scala`, `ParseProblem`, private members.**

```scala
private def lex(failure: LexFailure): Either[String, LexProblem]
private def trailing(first: TokenKind, rest: List[TokenKind], omitted: Int): Either[String, ParseProblem]
```

Action (reuse): delete `TrailingTokensKept` and the `splitAt` in `trailing`.
The engine's `ParseError.keepTrailing` already cuts `rest` to
`ParseError.TrailingKept`, seven, and states the count, so `trailing` refines
`first`, each of `rest`, and `omitted`. No action (holds, traversal):
`trailing` refines each token in order, and the first token that does not
refine is the defect reported. `lex` becomes an `Either`, because
`TokenTooLong`'s limit is refined. No action (none): a mapping between two
closed sets.

`fromRefusal`, `fromValidation` and `fromFormulaError` keep their signatures.
Their new arms:

```scala
case ParseRefusal.TrailingTokens(first, rest, omitted) => trailing(first, rest, omitted)
case ParseRefusal.Lexical(failure)                     => lex(failure).map(Lexical(_))

case QueryError.ValidationProblem.QuantifiedVariableNotInRange(variable, rangeVariables, omitted) =>
  for
    variable       <- QueryVariableName.fromEngine(variable)
    rangeVariables <- traverse(rangeVariables)(QueryVariableName.fromEngine)
    omitted        <- count(omitted, "QuantifiedVariableNotInRange")
  yield QuantifiedVariableNotInRange(variable, rangeVariables, omitted)
case QueryError.ValidationProblem.RangeVariablesNotAnswered(rangeVariables, omitted, answerVariables) =>
  for
    rangeVariables  <- traverse(rangeVariables)(QueryVariableName.fromEngine)
    omitted         <- count(omitted, "RangeVariablesNotAnswered")
    answerVariables <- traverse(answerVariables)(QueryVariableName.fromEngine)
  yield RangeVariablesNotAnswered(rangeVariables, omitted, answerVariables)
case QueryError.ValidationProblem.ScopeVariablesNotAnswered(scopeVariables, omitted, answerVariables) =>
  for
    scopeVariables  <- traverse(scopeVariables)(QueryVariableName.fromEngine)
    omitted         <- count(omitted, "ScopeVariablesNotAnswered")
    answerVariables <- traverse(answerVariables)(QueryVariableName.fromEngine)
  yield ScopeVariablesNotAnswered(scopeVariables, omitted, answerVariables)
case QueryError.ValidationProblem.TooManyAnswerVariables(limit) =>
  count(limit, "TooManyAnswerVariables").map(TooManyAnswerVariables(_))

case FormulaParseError.Trailing(first, rest, omitted, position) =>
  for
    position <- QueryPosition.fromSource(position)
    problem  <- trailing(first, rest, omitted)
  yield Positioned(position, problem)
case FormulaParseError.Lex(failure, position) =>
  for
    position <- QueryPosition.fromSource(position)
    failure  <- lex(failure)
  yield Positioned(position, Lexical(failure))
```

No action (holds, sequencing) for each arm: the result is a defect reason or a
refusal, a defect needs one reason, and the first value that does not refine
is that reason. Each list is refined by `traverse`, in its order.

The sentences of the new cases:

```
TokenTooLong(64)                  "A word or a quoted literal is longer than 64 characters"
TooManyCommas(42)                 "The text holds more than 42 commas"
ScopeVariablesNotAnswered([y],0,[]) "The scope formula uses 'y', and a scope may use only the quantified variable and the answer variables"
TooManyAnswerVariables(4)         "A query names at most 4 answer variables"
```

`RangeVariablesNotAnswered` and `ScopeVariablesNotAnswered` end their list of
names with `omittedClause(omitted)`, " and 3 more", as `TrailingTokens` does.

**`BindProblem.scala`, `BindProblem`, one new case.**

```scala
/** A literal of the other kind from the one its sort takes: a number between
  * quotes where a loss is expected, or a bare number where a node id is
  * expected. The kind expected is `sort.literalKind`. */
case LiteralKindMismatch(text: QueryLiteral.QueryLiteral, sort: QuerySort)
```

No action (keep): `UnreadableLiteral` is a literal of the right kind that its
sort's validator refused, and this one never reaches the validator.

```scala
case TypeCheckError.UnparseableConstant(sortId, sourceText) =>
  for
    text <- literal(sourceText)
    sort <- sort(sortId, "UnparseableConstant")
  yield UnreadableLiteral(text, sort)
case TypeCheckError.LiteralKindMismatch(sortId, expected, sourceText) =>
  for
    text <- literal(sourceText)
    sort <- sort(sortId, "LiteralKindMismatch")
    _    <- Either.cond(sort.literalKind.contains(expected), (), "LiteralKindMismatch states a kind its sort does not take")
  yield LiteralKindMismatch(text, sort)
```

No action (holds, sequencing): a defect is reported with one reason, so the
first failing step ends the translation. `namesAbsentNode` answers `false` for
the new case.

**`BindProblem.scala`, the sentences.**

```scala
/** The literal as the query writes it: bare for a sort that takes numbers,
  * between double quotes otherwise.
  *
  * {{{
  * literalWords(QueryLiteral("0.5"), QuerySort.Loss)         // 0.5
  * literalWords(QueryLiteral("IT Risk"), QuerySort.NodeIdLiteral) // "IT Risk"
  * }}}
  */
private def literalWords(text: QueryLiteral.QueryLiteral, sort: QuerySort): String
```

```
LiteralKindMismatch("5000000", Loss)      "A loss is written as a number without quotes, and the query writes "5000000""
LiteralKindMismatch("42", NodeIdLiteral)  "A node id is written as text between quotes, and the query writes 42"
UnreadableLiteral("0.5", Loss)            "0.5 cannot be read as a loss"
```

A `LiteralKindMismatch` whose sort takes no literal is decodable from the wire
and never built by `fromTypeCheckError`. Its sentence is "42 cannot stand
where a node is expected", with the literal written as `literalWords` writes
it. No action (keep) for `literalWords`: `doubleQuoted` writes every literal
between quotes, and the numeral sorts need it bare. No action (none).

**`QueryRequest.scala`, one changed private member.**

```scala
private def answerVariable(name: VariableText): QueryVariable.QueryVariable
```

It refines `name.value`. No action (none).

**`QueryResponse.scala`, one changed field.**

```scala
/** @param queryEcho the query's text as the request sent it */
queryEcho: QueryText.QueryText
```

No action (reuse): `QueryText` is the request's own type, so the echo has the
same bound and refines on decode.

### 3.3 `server`

**`RiskTreeKnowledgeBase.scala`, `schemaFor`, the validators.**

```scala
/** The validator for a sort that takes a literal, its kind read from the sort. */
private def validator(sort: QuerySort, parse: String => Option[Any]): Option[(TypeId, LiteralValidator)] =
  sort.literalKind.map(kind => sort.typeId -> LiteralValidator(kind, parse))

val literalValidators: Map[TypeId, LiteralValidator] = List(
  validator(QuerySort.NodeNameLiteral,       s => riskNameToId.get(s)),
  validator(QuerySort.NodeIdLiteral,         s => NodeId.fromString(s).toOption),
  validator(QuerySort.Loss,                  s => s.toLongOption.filter(_ >= 0L)),
  validator(QuerySort.Probability,           s => s.toDoubleOption.filter(d => d >= 0.0 && d <= 1.0)),
  validator(QuerySort.MitigationNameLiteral, s => mitigationNameToId.get(s)),
  validator(QuerySort.MitigationIdLiteral,   s => MitigationId.fromString(s).toOption)
).flatten.toMap
```

No action (keep) for `validator`: the engine's `LiteralParser[Long]` and
`LiteralParser[Double]` read every value of their type, and a loss is
non-negative and a probability lies in [0, 1]. No action (none). Every sort the
list names takes a literal, so `flatten` drops nothing, and
`RiskTreeKnowledgeBaseSpec` pins the six entries.

**`QueryServiceLive.scala`, `MitigationSelectionScan.fromSlot`, two arms.**

```scala
case BoundTerm.ConstRef(ValuationBasis.Inherent.literal, _) => Set(MitigationSelection.Inherent)
case BoundTerm.ConstRef(ValuationBasis.Residual.literal, _) => Set(MitigationSelection.Residual)
```

No action (none): the arms compare the catalog's key.

**`QueryService.scala` and `QueryServiceLive.scala`, `evaluate`, one new
parameter.**

```scala
def evaluate(
  wsId: WorkspaceId, treeId: TreeId, text: QueryText.QueryText, parsed: ParsedQuery,
  seedEntityId: SeedEntityId.SeedEntityId, branch: BranchRef, at: Option[CommitHash]
)(using Checked[Authority]): IO[Failure, QueryResponse]
```

The accessor in `object QueryService` takes the same parameters. The body
evaluates with:

```scala
VagueSemantics.evaluateTyped(
  query       = parsed,
  folModel    = folModel,
  answerTuple = Map.empty,
  mode        = EvaluationMode.Exact,
  hdrConfig   = HDRConfig.default
)
```

and reads `text` for `queryText`. No action (keep) for `text`: `ParsedQuery`
holds no printer of the source, and the request's text is what the echo
states. No action (none).

**`QueryController.scala`.** The call becomes
`queryService.evaluate(ws.id, treeId, req.query, parsed, ws.seedEntityId, branch, at)`.

**`QueryResponseBuilder.scala`, `from`, one changed parameter.**

```scala
def from(output: EvaluationOutput[Value], queryEcho: QueryText.QueryText, matches: List[QueryMatch]): QueryResponse
```

No action (none).

**`MitigationScopeResolver.scala`, `satisfyingIds`, three changed lines.**

```scala
QueryBinder.bindSatisfyingFormula(formula, VariableText.of(variable), kb.catalog)
Right(values.flatMap(_.extract[NodeId].toOption).toSet)
MismatchSite.Variable(boundVar.name)
```

`FOLUtil.fvFOL` returns the parsed tree's `String` names, and `VariableText.of`
builds the engine's name from one. No action (none) for each.

### 3.4 `app`

**`QueryResultCard.scala`.** The echo span reads `r.queryEcho.value`.

---

## 4. ADR alignment

### 4.1 Compliance

- **ADR-001** (validation). Compliant. Query text is still refined by the
  decoder and parsed in `QueryRequest.resolve`.
- **ADR-010** (errors). Compliant. Each new refusal is a typed case, and no
  engine sentence crosses the wire.
- **ADR-011** (imports). Compliant.
- **ADR-018** (nominal identifiers). Compliant. No identifier type changes.
- **ADR-019** (frontend). Compliant. One view reads a field's `.value`.
- **ADR-020** (supply chain). Compliant. vql-engine is first-party and exempt
  from the cooldown (§10). Scala 3.10.1 is pinned exactly, and its age is
  checked before the pin (§8.3).
- **ADR-028** (query evaluation). Its §2 sketch and its §4 list describe the
  0.23.0 catalog and refusals. §5.2 carries the amendment.
- **ADR-029** (injection). Its §3 rows for `VagueQueryParser.parse` and for a
  query refusal describe the 0.23.0 lexer and refusal fields. §5.2 carries the
  amendment.
- **ADR-033** (exceptions). Compliant. A refusal that does not translate is
  still a defect and throws.
- **ADR-035** (error leakage). Its §5 table and its paragraph on sizes describe
  unbounded words and a cut made in this service. §5.2 carries the amendment.
- **ADR-036** (confidential identifiers). Compliant. No workspace identifier is
  read or written.
- **ADR-037** (constants and closed sets). Compliant. The two new limits are
  the engine's constants, carried as values. The literal kind is the engine's
  enum.
- **ADR-038** (response shapes). Compliant. `queryEcho` takes a refined type
  where a raw `String` stood.
- **ADR-039** (ingress). Compliant. A stored targeting predicate still binds on
  read, and one that no longer binds applies to no node.
- **ADR-040** (analysis reads). Compliant. A query run reads the version it
  names, as before.

### 4.2 The adr-constraints skill

The amendments create no record and no new interaction. The Layer 3 row
"ADR-035 × ADR-029" states "The literal alphabet is stated in both records, so
widening it in the engine changes what ADR-035 §5 permits", and it stays true.
The Layer 2 check runs after the amendments and prints nothing.

---

## 5. Decision records

### 5.1 The engine's records

vql-engine's ADR-026, "Literal Kinds", is the record behind §1.2. It binds the
engine. Risquanter Register follows it by declaring each sort's kind.

### 5.2 Passages to amend, awaiting the user's go

**ADR-028 §2, the sketch.** Current text:

> ```scala
>   constants = ValuationBasis.values.map(_.symbol -> mitigationSort).toMap,
> ```
> ```scala
>   literalValidators = Map(
>     nodeSort -> ((s: String) => riskNameToId.get(s)),
>     lossSort -> ((s: String) => s.toLongOption.filter(_ >= 0L)) /* … */)
> ```

Proposed:

> ```scala
>   constants = ValuationBasis.values.map(_.literal -> mitigationSort).toMap,
> ```
> ```scala
>   literalValidators = Map(
>     nodeNameSort -> LiteralValidator(LiteralKind.Text, s => riskNameToId.get(s)),
>     lossSort     -> LiteralValidator(LiteralKind.Numeral, s => s.toLongOption.filter(_ >= 0L)) /* … */)
> ```

and after "one literal validator per sort." in the numbered list:

> Each validator states whether its sort takes a number written without quotes
> or text between quotes, and `QuerySort.literalKind` is that statement. A
> literal of the other kind is refused before the validator runs.

**ADR-028 §4.** After "A quoted node reference no validator accepts is refused
as an unknown reference.":

> A number written between quotes where a loss or a probability is expected,
> and a bare number where a name or an identifier is expected, is refused as a
> literal of the wrong kind.

**ADR-029 §3, the row for `VagueQueryParser.parse`.** After "and refuses any
other character as its own parse refusal.":

> A word or a quoted literal holds at most 64 characters, and the text at most
> 42 commas. A number is written bare and text between quotes, and each sort
> takes one kind.

**ADR-029 §3, the row for a query refusal.** After "a refusal of trailing text
carries its first token, at most seven more and the count of the rest,":

> a refusal of a query's variables lists at most eight names and the count of
> the rest,

**ADR-035 §5, the table.** The word row's content becomes "`[A-Za-z0-9_']`, at
most 64 characters", and the literal row's "`[A-Za-z0-9 /_.+-]`, at most 129
characters, the alphabet a name, an identifier or a number can hold".

**ADR-035 §5, sizes.** Current text: "The one refusal that lists tokens of the
text, the text continuing after the formula's end, keeps the first token, at
most seven more, and the count of the rest." Proposed: "Two refusals list
pieces of the text. The text continuing after the formula's end keeps the first
token, at most seven more, and the count of the rest. A refusal of a query's
variables keeps at most eight names and the count of the rest. The engine makes
both cuts." Current text: "because one word may run to the text's whole 2 048
characters". Proposed: "because one refusal of a whole tree may hold thousands
of entries", with the sentence's first reason removed, since a word holds at
most 64 characters.

---

## 6. Decisions

No decision is open. VEA-D-1 to VEA-D-4 are in §11.6. Two choices follow from
rules, and each is reversible:

- **Scala 3.10.1, not a later 3.10 release.** It is the version vql-engine
  0.24.0 is built with, and the only 3.10 release this plan has evidence of age
  for (§2.1).
- **This plan lands before the MDV plan's main phases.** The MDV plan's §4
  then names the 0.24.0 members, which this pass writes into it, and its code
  is written once.

---

## 7. Terminology impact

No entry in `docs/user/TERMINOLOGY.md` is stale. §4.5 writes a selection as
`p95(x, "residual")`, quoted text, which a constant still is. §3.8 writes a
target with `node_id("…")`, quoted text, which a node identifier still is.

---

## 8. Verification

### 8.1 Tests

Changed, because an engine shape changed. Each keeps what it asserts:

- `ParseProblemSpec`: the trailing cases receive the engine's cut list and
  count. The two validation cases take a `List` and a count.
- `QueryProblemFromQueryErrorSpec`: `UnparseableConstant` takes two arguments,
  and the validation cases take a `List` and a count.
- `BinderIntegrationSpec` and `RiskTreeKnowledgeBaseSpec`: `evaluateTyped`
  takes its three settings. The `UnparseableConstant` matches take two
  arguments. The literal-validator assertions read `parse`.
- `QueryServiceLiveSpec`: `evaluateTyped` takes its three settings, and
  `evaluate` takes the text.
- `QueryResponseBuilderSpec`: results are built with
  `ProportionEstimator.estimateFromCount` and `VagueQueryResult.fromEstimate`,
  and the echo is a `QueryText`.
- `AnalyzeQueryStateSpec`: the `QueryResponse` it builds has a `QueryText` echo.

New:

- `ParseProblemSpec`: `TokenTooLong`, `TooManyCommas`,
  `ScopeVariablesNotAnswered` and `TooManyAnswerVariables` translate, each
  sentence is the one in §3.2, and a list with an `omitted` count ends with
  " and 3 more".
- `BindProblemSpec`: `LiteralKindMismatch` translates for a numeral sort and a
  text sort. An engine `expected` that differs from the sort's kind is a
  `Left`. The three sentences of §3.2, and `UnreadableLiteral` writing a loss
  bare.
- `QueryProblemSpec`: each new case round-trips through the JSON codec.
- `OpaqueTypesSpec`: each of the four types refuses one character past its
  bound and accepts one at it.
- `FolSymbolsSpec`, new file: `literalKind` for every `QuerySort` case, and
  `Signatures.constants` keyed by each `ValuationBasis.literal`.
- `RiskTreeKnowledgeBaseSpec`: the six validators carry the kind
  `literalKind` gives. `gt_loss(p95(x, "inherent"), "5000000")` is refused
  with `LiteralKindMismatch` at `Loss`, and `eq(x, node_id(42))` at
  `NodeIdLiteral`.
- `QueryServiceLiveSpec`: the answer's `queryEcho` is the request's text.
- `QueryRequestSpec`: a query with five answer variables is refused with
  `TooManyAnswerVariables(4)`. The query of §2.4 is refused by
  `QueryRequest.resolve` as `Unparseable(ScopeVariablesNotAnswered(List(y), 0, Nil))`,
  and no defect is raised. The engine raises that refusal in
  `ParsedQuery.mk`, while the parser builds the query, so it never reaches
  `QueryService.evaluate`, which takes a parsed query.
- `MitigationScopeResolverSpec`: a stored `eq(x, node_id(42))` resolves to
  `ScopeOutcome.Failed` with `LiteralKindMismatch`, and a stored predicate's
  matches are the same set as before.

### 8.2 The exhaustive-match check

`build.sbt` escalates "match may not be exhaustive" to an error by matching the
warning's text. A Scala 3.10 compiler that words the warning differently would
let an unhandled case compile. The first compile after the pins change runs
before any other edit, and it must fail at `BindProblem.fromTypeCheckError` for
`LiteralKindMismatch`. If it compiles, the escalation has stopped working, and
work stops for the user.

### 8.3 Commands

The user checks Scala 3.10.1's publication date on central.sonatype.com before
the pin is written. It must be on or before 2026-11-25, 14 days before this
plan.

```bash
sbt 'commonJVM/clean; commonJS/clean; server/clean; app/clean'
sbt compile                        # expected: fails at BindProblem.fromTypeCheckError (§8.2), before the arms are written
sbt compile                        # expected: success, after every change
sbt 'commonJVM/test; server/test'  # expected: pass
sbt app/test                       # expected: pass
docker ps -a --filter name=register_it_ -q | xargs -r docker rm -f; docker network ls --filter name=register_it_ -q | xargs -r docker network rm; docker volume ls --filter name=register_it_ -q | xargs -r docker volume rm; echo "--- remaining register_it_ containers/networks/volumes ---"; for k in "ps -a" "network ls" "volume ls"; do docker $k --filter name=register_it_ -q | wc -l; done
sbt "serverIt/test"                # expected: pass
```

The images are rebuilt by the version bump, and the user runs BATS suites C
and A at the end of the phase:

```bash
tests/bats/run-suites.sh C A
```

---

## 9. Documents the work makes stale

Each is corrected in the same pass as the change that makes it stale:

- `CLAUDE.md`, the heading "Modules (sbt, Scala 3.8.4)".
- `.claude/skills/register-dev/SKILL.md`, the paragraph on the empty
  `scala3-library_3-3.8.4.jar`, which names 3.8.4 jars. The fact is checked
  against 3.10.1's jar before it is rewritten.
- `docs/dev/VERSION-UPGRADE-PROTOCOL.md`, the example path
  `modules/app/target/scala-3.7.4/`.
- `docs/dev/plans/PLAN-MITIGATION-DESIGN-VIEW.md`, §4.1 and §12, swept in this
  pass (the MDV plan is the plan in work, and this plan's go is the ruling).

---

## 10. Order of work and inventory

MTR's inventory names `QueryServiceLive.scala`, `QueryResponseBuilder.scala`,
`MitigationScopeResolver.scala`, `RiskTreeKnowledgeBase.scala`,
`QueryService.scala`, `QueryResponse.scala`, `QueryController.scala` and
`OpaqueTypes.scala`. `PLAN-RBC-REQUEST-BODY-REFUSAL.md`'s names `OpaqueTypes.scala`.
The approval token holds several plans, and the gate authorizes the union of
their inventories. This plan is worked beside MTR, whose code is committed, so
its edits build on MTR's. It edits `OpaqueTypes.scala` while RBC has no
working-tree change to it.

The MDV plan's main phases follow this plan, then the MDV plan's §12.

One phase. It closes the plan, so the version bump is MINOR.

---

## 11. Continuation: every external dependency at its newest cooled-down version

**Origin.** Under Scala 3.10.1, ZIO 2.1.24's trace macro `Tracer.autoTrace`
fails at five sites in `server`: `Application.scala:65`, `MinimalTapir.scala`
lines 7 and 9, and two sites in `WorkspaceStorePostgres.scala`. The error reads
"No given instance of type zio.internal.stacktracer.Tracer.instance.Type & Any
was found". On 2026-12-09 the user ruled VEA-D-1 (§11.6): ZIO moves forward,
and so does every external dependency. Each moves to its newest version
published on or before 2026-11-25, 14 days before the ruling. Each is pinned by
hash, and every transitive dependency is locked to one version. A dependency
may stay older where compatibility requires it. VEA-D-7 suspends the hash pin
and the transitive lock for sbt alone. sbt keeps exact versions for what
`build.sbt` and `project/plugins.sbt` name.

ADR-020 §10 already sets the same cooldown ("publicly available for **14
days**"), so the ruling overrides nothing in it. The first-party artifacts stay
at their pins: vql-engine 0.24.0, metalog-distribution 0.10.1, hdr-rng 0.1.0.

The move to sbt 2 and to sttp client4 is not part of this section. It is
`docs/dev/plans/PLAN-SBT2-CLIENT4.md` (plan code SC4), which starts once this
section has landed.

### 11.1 Target versions

Each date is the publish date. It was read from the `Last-Modified` header of
the artifact's `.pom` on Maven Central, from `npm view <pkg> time`, from the
Docker Hub, GitHub Container Registry or Google Container Registry tag API, or
from the GitHub release.

`build.sbt`:

| Pin | Now | Target (published) |
|---|---|---|
| `zioVersion` (zio, zio-test, zio-test-sbt, zio-test-magnolia) | 2.1.24 | 2.1.27 (2026-10-13) |
| `tapirVersion` | 1.13.4 | 1.14.1 (2026-10-26) |
| `sttpVersion` (sttp client3) | 3.10.1 | 3.11.0 (2025-04-09) |
| zio-json, both platforms | 0.8.0 | 1.1.3 (2026-11-18) |
| zio-prelude, both platforms | 1.0.0-RC44 | 1.0.0-RC49 (2026-11-18) |
| `zioConfigVersion` | 4.0.2 | 4.1.2 (2026-11-09) |
| `zioLoggingVersion` | 2.5.2 | 2.5.5 (2026-11-20) |
| `zioTelemetryVersion` | 3.1.13 | 3.1.21 (2026-10-22) |
| `openTelemetryVersion` | 1.57.0 | 1.68.0 (2026-11-06) |
| opentelemetry-semconv | 1.27.0-alpha | 1.45.0 (2026-11-02) |
| logback-classic | 1.5.23 | 1.6.8 (2026-11-19) |
| `ironVersion` | 3.2.2 | 3.4.1 (2026-10-19) |
| scala-parallel-collections | 1.0.4 | 1.3.0 (2026-10-22) |
| postgresql (JDBC driver) | 42.7.7 | 42.7.15 (2026-11-23) |
| flyway-core, flyway-database-postgresql | 11.5.0 | 13.13.0 (2026-11-19) |
| scala-java-time, both sites | 2.5.0 | 2.11.0 (2026-11-15) |
| laminar | 17.2.0 | 17.2.1 (2025-03-26) |

Scala stays at 3.10.1 (2026-11-10), the newest release. zio-ulid 1.3.1 has no
newer release.

Quill moves from `"io.getquill" %% "quill-jdbc-zio" % "4.8.6"` to
`"dev.zio" %% "quill-jdbc-zio" % "4.9.0"` (2026-10-27). Its release notes say:
"Artifacts are published under `dev.zio`, not `io.getquill`." The first survey
looked only under `io.getquill` and missed it. 4.9.0 is needed, not only newer.
Quill 4.8.6 does not compile under Scala 3.10, because `->` became an inline
method and Quill's macro no longer reads `update(_.field -> value)` as an
assignment. 4.9.0 carries the fix, "adapt to changes in Scala 3.9/3.10"
(zio/zio-protoquill #809). Checked on 2026-12-10:
- the OSV database lists no vulnerability or malicious-package entry for
  `dev.zio:quill-jdbc-zio_3`, `quill-sql_3` or `quill-engine_3` at 4.9.0;
- the release's POM names `https://github.com/zio/zio-protoquill` as its
  source, the repository that announces the move;
- the publisher is the ZIO organisation, already trusted under ADR-020 §11.

The Scala package stays `io.getquill`, so no import changes.

`project/plugins.sbt` and `project/build.properties`:

| Pin | Now | Target (published) |
|---|---|---|
| `sbt.version`, and `ARG SBT_VERSION` in `Dockerfile.graalvm-builder` and `Dockerfile.frontend-prod` | 1.12.0-RC1 | 1.13.1 (2026-10-28) |
| `ARG SBT_SHA256`, both Dockerfiles | `16a47628…` | `4a20e36c1642b6d5be34ef641d2ed6c8c0d464e6145283730d5566716e4083be`, from the release's `sbt-1.13.1.tgz.sha256` |
| sbt-bloop | 2.0.18 | 2.1.3 (2026-10-28) |
| sbt-scalajs | 1.22.0 | 1.23.0 (2026-11-15) |
| sbt-scalajs-crossproject | 1.3.2 | 1.4.0 (2026-08-12) |
| sbt-buildinfo | 0.12.0 | 0.14.0 (2026-11-18) |
| sbt-native-image | 0.3.4 | 0.7.0 (2026-11-21) |
| sbt-assembly | 2.1.5 | 2.5.0 (2026-08-27) |

`docs/dev/threat-models/tools/TmCheck.scala`, the threat model's reference
check, run by scala-cli. Its `//> using` lines move to the versions `build.sbt`
takes above:

| Pin | Now | Target (published) |
|---|---|---|
| `//> using scala` | 3.6.4 | 3.10.1 (2026-11-10) |
| `//> using dep dev.zio::zio-json` | 0.8.0 | 1.1.3 (2026-11-18) |
| `//> using dep dev.zio::zio` | 2.1.24 | 2.1.27 (2026-10-13) |

`modules/app/package.json`:

| Pin | Now | Target (published) |
|---|---|---|
| vite | 6.4.3 | 7.3.8 (2026-11-09) |
| @scala-js/vite-plugin-scalajs | 1.1.0 | 1.1.0 (2025-08-04), the newest release |
| geist | 1.7.0 | 1.9.2 (2026-11-06) |
| vega | 6.2.0 | 6.4.0 (2026-08-14) |
| vega-embed | 7.1.0 | 7.4.0 (2026-11-20) |
| vega-lite | 6.4.2 | 6.5.0 (2026-10-08) |
| override postcss | 8.5.23 | 8.5.33 (2026-11-13) |
| override nanoid | 3.3.17 | 3.3.20 (2026-10-05) |

Images. Every reference carries its tag and its digest:

| Site | Now | Target |
|---|---|---|
| `Dockerfile.bats-runner` | `alpine:3.24.2` | `alpine:3.24.4@sha256:f59abe656b692d901e184be3445e084786602108599d2a51d229c0f5a48c71bf` (2026-11-08) |
| `Dockerfile.frontend-prod`, builder stage | `node:22.23.3-alpine3.24` | `node:26.13.1-alpine3.24@sha256:6bd9ab43c0ec0190ca7b2d193906cb8b7edf6e7f4afa43ddeccd6452710bffb5` (2026-11-11) |
| `Dockerfile.frontend-prod`, runtime stage | `nginx:1.27.5-alpine-slim` | `nginx:1.31.10-alpine-slim@sha256:c293b28729906d97fa5302fce3bd79bd27a3ea9a5d9604e21c6ff0ebf14549fc` (2026-11-24) |
| `Dockerfile.graalvm-builder` | `ghcr.io/graalvm/native-image-community:21.0.2-muslib` | `ghcr.io/graalvm/native-image-community:25i6-25.0.5.1-muslib-ol9-20261124@sha256:94e570aa559a607cddf700a8d4708d4f0dad6e70833e838daf767e8287adb4da` (2026-11-24) |
| `Dockerfile.register-prod`, runtime stage | `gcr.io/distroless/static-debian12:nonroot` | `gcr.io/distroless/static-debian13:nonroot-130048d94000cec18d16cc44cc561e1e81052304@sha256:8ce6dd87e9823c5b48dcfb2c8604714ccb351ce59607327bcc4957448da279b5` (2026-11-22) |
| `docker-compose.yml`, `postgres` | `postgres:17-alpine`, no digest | `postgres:18.6-alpine3.24@sha256:9ba53c7d41ea093baf5c1ba635ba5434c4f979880527d49bb7d9237d3193085b` (2026-11-11, VEA-D-3) |
| `docker-compose.yml`, `otel-collector` | `otel/opentelemetry-collector-contrib:0.95.0`, no digest | `otel/opentelemetry-collector-contrib:0.166.0@sha256:3e18fe04181de50bdd72e23ad4a4d6214b54351e63d496f1c58127cc4541ad7f` (2026-11-25) |
| `docker-compose.server-it.yml`, `spicedb` | `authzed/spicedb:latest`, no digest | `authzed/spicedb:v1.57.1@sha256:9ea6df2d3cca23ed63aa7205639cf6babaaf1dc9a264ffb1f50c6455658fd6ba` (2026-11-10) |

Fetched archives:

| Pin | Now | Target |
|---|---|---|
| `ARG BATS_VERSION`, `ARG BATS_SHA256` in `Dockerfile.bats-runner` | 1.11.1, `5c57ed96…` | 1.14.0 (2026-07-21), `bb537b70b15b732f6d8827dd6578e3d8ce166636ce1f18ea9a074184fcce9177`. bats-core publishes no checksum file, so the hash is the SHA-256 of the release archive, downloaded on 2026-12-09 |

OS packages. The packages each Dockerfile already names keep their exact
pins, moved to the revision the new base image serves. No package is added to
a pin list. The revisions are read inside the new base images with
`apk policy <package>` and `microdnf repoquery <package>`. The frontend
builder's JDK moves from `openjdk21-jdk` to the newest JDK package the Alpine
3.24 branch serves.

**OCaml and Irmin are left as they are (VEA-D-8).** `Dockerfile.irmin-builder`
and `Dockerfile.irmin-prod` do not change: OCaml 5.2, the opam repository as it
stands at build time, Irmin 3.11.0 with its local patch, the Alpine 3.24.2 base
of `irmin-prod` and its package pins. Their update and a review of their
security approach are `docs/dev/TODO.md` item 76. This plan names that item and
places no requirement on it.

### 11.2 Held back for compatibility

- **sbt stays on 1.x in this section.** The sbt 2 move is phase 1 of the SC4
  plan.
- **Vite stays on 7.x.** `@scala-js/vite-plugin-scalajs` 1.1.0, the newest
  release, declares `"vite": "4.1.4 - 7"`. Vite 8.3.8 is outside that range.
- **nanoid stays on 3.x.** It is an override of a transitive dependency. The
  lockfile shows its dependent asks for `"nanoid": "^3.3.16"`, and nanoid
  6.0.2 is outside that range.
- **sttp stays on client3 in this section.** The client4 move is phase 2 of
  the SC4 plan.
- **Unverified until a build runs:** GraalVM 21 to 25, and the major moves of zio-json, Flyway, Iron, OpenTelemetry
  semconv and the frontend's JDK. If a target does not build, it steps back to
  the newest version that does, and §11.6 records each step back.

### 11.3 Hash pins and locked transitive dependencies

Each ecosystem keeps the protection it has today and gains none (VEA-D-7). A
digest or checksum that already exists is written where its version is pinned.

| Ecosystem | Hash pin | Transitive lock |
|---|---|---|
| sbt (libraries, plugins) | none for now (VEA-D-7, §11.4). Coursier checks the `.sha1` the repository serves beside each jar, which proves integrity in transit only | none for now. The versions `build.sbt` and `project/plugins.sbt` name are exact, and coursier resolves the rest |
| npm | `package-lock.json` integrity hashes, enforced by `npm ci` | the lockfile holds every transitive package at one version. The overrides stay exact |
| Docker images | `@sha256:` digest on every external reference, the compose files included | not applicable |
| Fetched archives | `ARG …_SHA256` checked with `sha256sum -c` | not applicable |
| opam | unchanged (VEA-D-8, `docs/dev/TODO.md` item 76) | unchanged: the three named packages are pinned, and the solver resolves the rest |
| apk, microdnf | none exists. ADR-020 §1: "No package manager here exposes a per-package hash argument" | unchanged: the packages each Dockerfile names are pinned to exact revisions, and their dependencies follow the branch |

### 11.4 The sbt hash pin: suspended (VEA-D-7)

This section adds no sbt hash check. sbt stays on exact versions for what
`build.sbt` and `project/plugins.sbt` name, as before §11.

The work on an sbt hash check moved to the supply-chain strategy plan,
`docs/dev/plans/PLAN-SUPPLY-CHAIN-STRATEGY.md` (plan code SCS). That plan
builds a threat model of the project's supply chain and a strategy document
from it. The strategy decides which mechanism locks sbt's artifacts. It may be
the plugin of `PLAN-SBT-DEPENDENCY-HASHES.md` (plan code SDH, in the sibling
directory `/home/danago/projects/sbt-dependency-hashes/`), or a check that runs
outside sbt before sbt starts. VEA-D-2, VEA-D-5 and VEA-D-6 record what this
plan found, and SCS reads them as input.

### 11.5 Changes that follow from the targets

- **Postgres 18 data path.** The official image moved its volume. Its
  Dockerfile says: "in 18+, PGDATA has changed … and the VOLUME has moved from
  /var/lib/postgresql/data to /var/lib/postgresql". So `docker-compose.yml`
  mounts `pg-data` at `/var/lib/postgresql`. The user removes the old volume
  once, before the first `up`, with `docker volume rm register_pg-data`
  (VEA-D-3). No data needs keeping.
- **Builder tags.** `local/graalvm-builder:21` becomes
  `local/graalvm-builder:25`, because the tag names the JDK major version. This
  touches `Dockerfile.graalvm-builder` (its build comment),
  `Dockerfile.register-prod`, `README.md` and
  `docs/user/IMAGE-BUILD-REFERENCE.md`. `local/bats-runner:1.11` becomes
  `local/bats-runner:1.14`. This touches `tests/bats/run-suites.sh` and
  `docs/test/TESTING.md`. `local/irmin-builder:3.11-p2` and
  `local/irmin-prod:3.11-p2` are not rebuilt (VEA-D-8).
- **The ZIO trace macro.** Whether ZIO 2.1.27 compiles the five sites under
  Scala 3.10.1 is unverified until `server` compiles. If it does not, work
  stops for the user. The options are the ones VEA-D-1 put: an explicit trace
  at each site, or holding the plan.

### 11.6 Decisions

- **VEA-D-1, ruled by the user 2026-12-09.** ZIO moves to a release that
  compiles under Scala 3.10.1. This extends to every external dependency at its
  newest version published on or before 2026-11-25, pinned by hash, with every
  transitive dependency locked. An older version is allowed where compatibility
  requires it.
- **VEA-D-2, ruled by the user 2026-12-09.** sbt dependencies are hash-pinned
  by a SHA-256 check of the project's own (§11.4), not by the third-party
  `sbt-dependency-lock` plugin, which records SHA-1.
- **VEA-D-3, ruled by the user 2026-12-09.** Postgres moves to 18. No data in
  the local `pg-data` volume needs keeping.
- **VEA-D-4, accepted by the user 2026-12-09, suspended with VEA-D-8.**
  `ocaml/opam` publishes only rolling tags, which it rebuilds every week, so
  every digest it offers is younger than 14 days. The pin would be an OCaml
  release older than 14 days, OCaml 5.5.0 (released 2026-06-19), at the newest
  digest of its tag. OCaml 5.6.0 has no release. `docs/dev/TODO.md` item 76
  carries this finding.
- **VEA-D-5, ruled by the user 2026-12-09.** The SHA-256 check is its own sbt
  plugin, in its own repository, under its own plan (SDH), and not code in
  `project/`. A first attempt in `project/project/` was removed. Its check on
  the meta-build ran while sbt started and stopped sbt from starting when no
  hash file existed, so the plugin carries a write mode (§11.4).
- **VEA-D-6, ruled by the user 2026-12-09.** How the plugin's own jar is
  verified. The plugin checks every other jar, and nothing checks it. A check
  inside the sbt build cannot close this, because sbt loads a plugin and
  applies its settings before any setting of the build that loads it is
  evaluated. So the plugin's code has run before such a check could. The
  answer is cosign, run outside sbt before sbt starts. The plugin is released
  through the same flow as hdr-rng, so its jar on Maven Central carries a
  `.sigstore.json` bundle signed by
  `https://github.com/risquanter/sbt-dependency-hashes/.github/workflows/ci-build.yml@refs/heads/main`.
  The verify script that `docs/dev/plans/PLAN-SIGSTORE-VERIFICATION.md` §3.2
  designs checks it with `cosign verify-blob` against that pinned identity. The
  trust root then rests on the pinned identity, Sigstore's transparency log and
  the cosign binary, which is pinned by version and SHA-256. One gap remains:
  on a developer machine, a plain `sbt` with an empty cache loads the plugin
  before any check. Carried into SCS with VEA-D-7.
- **VEA-D-7, ruled by the user 2026-12-09.** §11 updates versions and does
  not change how they are protected. No existing protection is softened, and
  none is added. sbt stays on exact versions for what `build.sbt` and
  `project/plugins.sbt` name, with no hash pin and no transitive lock. The
  npm lockfile's integrity hashes, the image digests and the SHA-256 of fetched
  archives stay, moved to the new versions. A digest or checksum that already
  exists may be written at a pin site, which covers the three compose images.
  The OS packages keep the exact pins they have, and no package is added to a
  pin list. The goal is reframed as a reliable defence against supply-chain
  attacks, which SCS works. VEA-D-2, VEA-D-5 and VEA-D-6 are its input.
- **VEA-D-8, ruled by the user 2026-12-09.** The OCaml and Irmin tooling stays
  as it is: its images, its opam setup and its security approach.
  `docs/dev/TODO.md` item 76 covers its update and a review of its security
  approach. Neither this plan nor SCS depends on that item.
- **VEA-D-9, ruled by the user 2026-12-10.** The host's Node.js moves from the
  Debian package, 20.19.2, to Node.js 22.23.5. vega-lite 6.5.0 declares
  `"node":">=22"`, and `.npmrc` sets `engine-strict=true`, so npm refused to
  resolve the lockfile on Node 20. 22.23.5 is the newest Node 22 release
  published before the cut-off (2026-11-11), and it bundles npm 10.9.9. The
  user installed it from the nodejs.org tarball on 2026-12-11. The clearsigned
  `SHASUMS256.txt.asc` verified as signed by releaser key
  `5BE8A3F6C8A5C01D106C0AD820B1A390B168D356`, and the tarball matched its
  signed checksum. The `engines` field in `modules/app/package.json` moves from
  the ranges `"npm": ">=10.9.8", "node": ">=20.5.0"` to the exact pins
  `"npm": "10.9.9", "node": "22.23.5"` (ADR-020 §1).
  `docs/user/DEVELOPMENT-SETUP.md` records the install, upgrade and cleanup.
  It, `docs/user/DOCKER-DEVELOPMENT.md`, ADR-020 §9 and the register-dev skill
  state the two versions as the host requirement.
  **Amended by the user's ruling of 2026-12-11 (option B).** The frontend image
  build failed with `EBADENGINE`. Its builder base `node:26.13.1-alpine3.24`
  runs Node 26.13.1 with npm 11.20.0, and an exact pin admits one version. The
  host therefore moves to Node.js 26.13.1, an LTS release of 2026-11-10 that
  bundles npm 11.20.0, and `engines` becomes
  `"npm": "11.20.0", "node": "26.13.1"` in `package.json` and in the root entry
  of `package-lock.json`. Its `SHASUMS256.txt.asc` verified as signed by the
  same releaser key, `5BE8A3F6C8A5C01D106C0AD820B1A390B168D356`. The
  documents named above state the new pair.

Step backs found during implementation are recorded here as they occur. None so
far. ZIO 2.1.27 compiles the five trace-macro sites under Scala 3.10.1, and
Quill 4.9.0 compiles the workspace store (§11.1).

### 11.7 Verification

The tiers that need no image run after each change:

```bash
sbt 'commonJVM/clean; commonJS/clean; server/clean; app/clean'
sbt compile                               # expected: success
sbt 'commonJVM/test; server/test'         # expected: pass
sbt app/test                              # expected: pass
docker ps -a --filter name=register_it_ -q | xargs -r docker rm -f; docker network ls --filter name=register_it_ -q | xargs -r docker network rm; docker volume ls --filter name=register_it_ -q | xargs -r docker volume rm; echo "--- remaining register_it_ containers/networks/volumes ---"; for k in "ps -a" "network ls" "volume ls"; do docker $k --filter name=register_it_ -q | wc -l; done
sbt "serverIt/test"                       # expected: pass
```

npm, run by the user, because npm is ask-first (ADR-020 §8), in
`modules/app`:

```bash
npm install --package-lock-only   # resolves the new pins into the lockfile
npm audit                         # expected: 0 vulnerabilities
npm ci
npm audit                         # expected: 0 vulnerabilities
npm audit signatures              # expected: no failures
```

The threat model's reference check, run by the user, because scala-cli fetches
the script's new dependencies. It passed with Scala CLI 1.18.0, which SDKMAN's
`scala 3.10.1` candidate carries. `--server=false` compiles without the Bloop
compile server, because the server scala-cli starts on the development host,
Bloop 2.0.19, fails on Scala 3.10.1 with a `NoClassDefFoundError`:

```bash
scala run --server=false docs/dev/threat-models/tools/TmCheck.scala -- docs/dev/threat-models/COMPOSE-PERSISTENT-TM.cdx.json
# expected: the last line is "decoded, references resolve"
```

Images, built by the user. The builders first, then the production images:

```bash
docker build -f containers/builders/Dockerfile.graalvm-builder -t local/graalvm-builder:25 containers/builders/
docker build -f containers/dev/Dockerfile.bats-runner -t local/bats-runner:1.14 containers/dev/
docker volume rm register_pg-data
tests/bats/run-suites.sh C A
```

Expected: every image builds, and suites C and A pass. Suite B is not due,
because the Irmin image does not change (VEA-D-8).

### 11.8 Documents the continuation makes stale

Corrected in the same pass:

- `.claude/skills/register-dev/SKILL.md`: the image tags `graalvm-builder:21`
  and `bats-runner:1.11`, and the sbt version. The test-tier table's
  `postgres:17-alpine` and `authzed/spicedb:latest` become the pinned
  `postgres:18.6-alpine3.24` and `authzed/spicedb:v1.57.1`. The `engines`
  paragraph names the exact pins of VEA-D-9 and points to the host install.
- `docs/user/IMAGE-BUILD-REFERENCE.md`, `docs/test/TESTING.md`, `README.md`,
  `docs/user/DOCKER-DEVELOPMENT.md`: the image tags. `TESTING.md`'s container
  tests used `register-server:latest`, a tag no build produces. They now use
  `local/register-server:$APP_VERSION`, read from `.env`.
- `README.md`, `docs/user/DOCKER-DEVELOPMENT.md`,
  `docs/user/DEVELOPMENT-SETUP.md`: the host prerequisites name exact versions
  in place of ranges: Docker 29.2.1, Docker Compose 5.0.2, JDK 21.0.5, and
  Node.js 26.13.1 with npm 11.20.0 (VEA-D-9). `DEVELOPMENT-SETUP.md` records
  the Node install, upgrade and cleanup.
- `CLAUDE.md`: the `serverIt` comment's image name is unchanged, so nothing.

Decision record corrected on the user's ruling of 2026-12-11: ADR-020 §9 named
`engines` ranges while stating the tools were pinned exactly, and described the
host as Node 20.19.2 with a global npm 10.9.8. It now names the exact pins of
VEA-D-9.

Decision records, approved by the user 2026-12-11 and edited. Each was presented for the user's go and not edited unasked:

- **ADR-020.** Only what the version updates make out of date, and no change
  to the controls (VEA-D-7). §1 and §2, sbt: the examples
  `sbt.version=1.12.0-RC1` and `ARG SBT_VERSION=1.12.0-RC1` with its
  `SBT_SHA256` move to 1.13.1. §1, Docker: the image examples
  `alpine:3.24.2` and `node:22.23.3-alpine3.24` move to the new tags and
  digests, and the example `nginx:1.27.5-alpine-slim` moves to 1.31.10. §1,
  opam, OS packages and §12 stay as they are.
- **ADR-026.** §1 and §2: `local/graalvm-builder:21` and
  `local/bats-runner:1.11` move to the new tags. §3: `static-debian12` becomes
  `static-debian13`, and `nginx:1.27.5-alpine-slim` becomes
  `nginx:1.31.10-alpine-slim`. §4: `node:22.23.3-alpine3.24` moves to the new
  tag.
- **ADR-027.** The stage table's `node:22-alpine` + OpenJDK 21 and
  `nginx:1.27.5-alpine-slim` move to the new image and JDK.

### 11.9 Inventory and order

The continuation adds these paths to the inventory. Gated paths are
`build.sbt` and those under `modules/`. The rest are listed because the plan
gate asks for every file the plan touches.

- `modules/app/package.json`, `modules/app/package-lock.json`
- `project/plugins.sbt`, `project/build.properties`
- four Dockerfiles: `containers/builders/Dockerfile.graalvm-builder`,
  `containers/dev/Dockerfile.bats-runner`,
  `containers/prod/Dockerfile.frontend-prod`,
  `containers/prod/Dockerfile.register-prod`. The two Irmin Dockerfiles stay
  in the inventory document and are not edited (VEA-D-8)
- `docker-compose.yml`, `docker-compose.server-it.yml`
- `tests/bats/run-suites.sh`
- the documents of §11.8

`.claude/skills/register-dev/SKILL.md` is not in the inventory document,
because `approve-inventory` refuses every path under `.claude/`. The hook does
not gate it, so §11.8 still corrects it.

A library move that breaks code in a file not listed here is a forced
extension. It is presented with the paths it needs, and work waits.

Order: §3 to §9 first, since they are already written up to the `server`
compile. Then this section. The whole plan closes as one MINOR bump.
