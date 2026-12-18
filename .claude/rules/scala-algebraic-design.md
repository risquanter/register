---
paths:
  - "**/*.scala"
---

# Algebraic Design Vocabulary

Algebraic design is a modelling language, not a compliance rule.
Consult this file at three points:
- When introducing a new field or parameter (Layer A₀)
- When introducing a new type (Layer A)
- Before writing a specific function (Layer B)

---

## Before the signature — three things stated out loud

All three are done before a signature is written, and all three are written
into the echo that precedes the edit. The echo itself, the halt, and what counts as a
deviation from an approved plan are in `CLAUDE.md`; what follows is the design
content that echo carries.

### Name the structure the operation participates in

The check, the laws of each structure and the four outcomes it states (holds,
none, recast, repair) are in the global skill `algebraic-structure`. This
section holds register's instances for it: the type that carries each
structure here. Layers A and B below are the recognition questions for the
same structures.

Say which of the fourteen structures it is before writing the signature,
because the structure decides the signature rather than the reverse. The
register's own instance of each is in "Register's instances" below.

| If the operation is | then the signature is already constrained |
|---|---|
| aggregation | the type needs its `Identity` instance first (Layer A), and `empty` exists before any caller folds |
| validation over independent fields | `Validation[E, A]`, accumulating — never `.flatMap`, which stops at the first error |
| transformation of a wrapped value | `map` on the type, not a hand-written match threading the other cases |
| an effect over a collection | `ZIO.foreach` or `foreachPar`, not a manual accumulator |
| a step that needs the previous result | `flatMap`; if the steps are independent, the sequencing is an accidental constraint |

Naming it is what stops a signature being written that the structure then has to
be bent around. A function whose name says "combine" but whose type is not a
Monoid's is the common failure, and it is visible at this point and cheap to
correct.

### Register's instances

The paths are where each instance lived when this was written. The code is the
authority.

| Structure | Instance | Where the reasoning is |
|---|---|---|
| Aggregation | `TrialOutcomes`, with `Commutative` and a configuration-scoped `Identity`. The commutative law licenses `ZIO.foreachPar` over a portfolio's children. | ADR-009 |
| Validation | a smart constructor built with `Validation.validateWith` | ADR-001 |
| Transformation | `LoadState.map`, written as one arm for each case | `scala-style.md` |
| Sequencing | a ZIO `for` whose step reads the step before | |
| Traversal | `ZIO.foreachPar` over a portfolio's children | ADR-009 |
| Totality | the loss shape as one case for each mode; an inexhaustive match is a compile error | `build.sbt` |
| Tree fold | the raw valuation and the mitigated valuation | ADR-034, TERMINOLOGY 1.9 |
| Homomorphism, kept | `ResultTransformInterpreter.toTransform`: joining two pipelines and interpreting equals interpreting each and composing | its law test |
| Homomorphism, known to fail | every result-stage transform against `(+)`. A cap of 10 on two losses of 8 gives 10 on the total and 16 on the parts. This is why two valuations exist. | ADR-034, TERMINOLOGY 1.10 and 4.1 |
| Monoid of transforms | `Identity[RiskResultTransform]` and `Identity[TransformPipeline]`. The order of mitigations comes from `MitigationPrecedence`. | TERMINOLOGY Part 5 |
| Absorbing element | an absolute replacement in `RiskLeafTransform` | TERMINOLOGY 3.6 |
| Kleisli composition | the parameter-stage steps, each `A => Validation[ValidationError, A]` | TERMINOLOGY Part 5 |
| Representable against meaningful | relative against absolute statements, and the two loss distribution modes, as alternatives | TERMINOLOGY Part 6 |
| Value with its account | `LossDistribution`, with `source`, `applied` and `trials` | ADR-034 |
| Equality and canonical form | a stored zero and an absent trial are one value; the `Equal` instances; the leaf's fingerprint | ADR-034, ADR-032 |
| Inverse pair | none recorded. Name the first one met here. | |

### The word "validation" in the register

Three things here hold the word and none of them is the structure.
`Validation[E, A]` is the ZIO Prelude type that carries the structure when its
steps are combined with `validateWith` or `zipPar`, and carries sequencing when
they are chained with `flatMap`. `ValidationError` and `ValidationErrorCode`
name a refusal of a caller's input. The structure is read from how the steps
are combined, never from these names.

### Audit the types the signature names

List every domain wrapper it references — opaque type, Iron refinement, nominal
wrapper — and confirm two separate things for each.

**That it exists.** The smart constructor and the refinement are where the
validation lives, so a signature naming a type that does not have them yet is a
signature that will take raw primitives in practice.

**That it is reachable from the module being edited.** `commonJVM` and `commonJS`
compile the same sources for two platforms, and `server` and `app` each see only
their own side, so a type that exists is not necessarily a type in scope. State
the import path for each one. A signature naming a type the module cannot see
produces a compile error that reads like a design problem and is not one.

### Find the family the type belongs to

The search, its directions, the four outcomes (reuse, generalise, replace,
keep) and the form of an outcome line are in the global skill `family-search`.
What follows is what register adds to it.

#### Register's families

The answers come from the repository, never from this table. Each command is
run from the repository root.

| Family | File or directory | One member | Naming pattern | Search |
|---|---|---|---|---|
| Iron refinement alias | `modules/common/src/main/scala/com/risquanter/register/domain/data/iron/OpaqueTypes.scala` | `type SafeShortStr = String :\| (Not[Blank] & MaxLength[50])` | a purpose name, no `Type` suffix, the constraint inside the alias | `grep -rnE "^\s*type [A-Za-z]+ = .*:\|" modules/common/src/main/scala` |
| Opaque type | the same file | `opaque type SeedEntityId = SeedEntityIdLong` | the concept's name | `grep -rn "opaque type" modules/*/src/main/scala` |
| Nominal wrapper (ADR-018) | the same file | `final case class RetentionFactor(toFraction: UnitFraction)` | the concept's name; the field is `to<Inner>` | `grep -rnE "case class [A-Za-z]+\((to[A-Z][A-Za-z]*\|value): " modules/common/src/main/scala` |
| Smart constructor | the companion of its type | `def create(source: String, subject: ErrorSubject): Validation[ValidationError, TargetingPredicate]` | `create`, returning `Validation[ValidationError, T]` | `grep -rnE "def (create\|fromString\|from)\(.*\): (Validation\|Either)\[" modules/*/src/main/scala` |
| Closed set | the companion of the type that owns it (ADR-037) | `enum PreviewFit:` | the concept's name; cases are nouns | `grep -rnE "^\s*enum [A-Z]" modules/*/src/main/scala` |
| Error, failure, problem or refusal set | `common/domain/errors`, `common/http/errors`, `server/domain/errors`, `app/core`, `app/state` | `enum MergeRefusal:` | `<Subject>Error`, `<Subject>Failure`, `<Subject>Problem`, `<Subject>Refusal` or `<Subject>Kind` | `grep -rnE "enum [A-Za-z]*(Error\|Failure\|Problem\|Refusal\|Kind)\b" modules/*/src/main/scala` |
| Algebraic instance | `modules/common/src/main/scala/com/risquanter/register/domain/PreludeInstances.scala`, or the companion | `given lossIdentity: Identity[Loss]` | `<type><Class>` | `grep -rnE "given .*(Identity\|Associative\|Commutative\|Equal\|Ord)\[" modules/*/src/main/scala` |
| Wire request or response type, codec | `modules/common/src/main/scala/com/risquanter/register/http` | `final case class RevertTreeRequest(toCommit: CommitHash)` | `<Subject>Request`, `<Subject>Response` | `grep -rnE "case class [A-Za-z]+(Request\|Response)\(" modules/common/src/main/scala` |

**By job**, what a member can touch here: the endpoints, `Var`s, signals and
domain types it reads or writes, and the calls it would make.

A worked example, for a new refinement holding a non-blank label of at most 50
characters. The declaration search:

```bash
grep -rn "^type .* = .*:|" modules/common/src/main/scala/
```

returns, in
`modules/common/src/main/scala/com/risquanter/register/domain/data/iron/OpaqueTypes.scala`
line 11:

```scala
type SafeShortStr = String :| (Not[Blank] & MaxLength[50])
```

That alias admits exactly the values the label admits. The outcome is **Reuse**:
the field is typed `SafeShortStr`, and no alias is written. Had the label
allowed 80 characters, the outcome would be **Keep**, with the difference "the
bound is 80, not 50", and the new alias would go into `OpaqueTypes.scala` under
the family's pattern: a purpose name, no `Type` suffix, the constraint written
inside the alias.

---

## Layer A₀ — Domain primitive recognition

*Asked when introducing any new field, parameter, or case class member.*

### The core question: what are the valid values?

If the answer is a strict subset of what `String`, `Int`, `Long`, or `Double`
allows, a raw JVM type is wrong. Every consumer must then defend itself
independently; the compiler enforces nothing. Iron refinements move that defence
to the entry point, once, permanently.

### Length and size bounds

Does the field have a maximum length (DB column, UI limit, protocol limit)?
→ `MaxLength[N]`. Ask what the column width is before writing the type.

Does the field have a minimum length (non-empty, minimum content)?
→ `MinLength[N]`.

**Signal words:** `name`, `label`, `description`, `title`, `slug` — all have
implicit length bounds. If you cannot state the max length, find out before writing.

### Character set restrictions

Will the value be rendered in HTML?
→ Disallow `<>"'&` at minimum. A named Iron predicate makes the intent legible.

Will the value appear in a file path or URL segment?
→ Disallow `/\..%` and control characters.

**Signal words:** `name`, `path`, `slug`, `query`, `label` — all have implicit
character restrictions. Ask what the valid characters are before writing the type.

Character-set refinements are your primary domain-level defence against injection.
They are not a replacement for context-specific escaping (HTML encoding,
parameterised queries) but reduce the attack surface before any processing runs.

### Numeric ranges

Is the value a probability or percentage?
→ `Interval.Closed[0.0, 1.0]` or `Interval.Closed[0, 100]`.

Is the value a count that cannot be negative?
→ `NonNegative` or `Positive`.

**Signal words:** `count`, `size`, `probability`, `weight`, `rate`, `score` — each
has a natural valid range. State it in the type.

### Format constraints

Is the value a ULID?
→ Iron predicate (26-char Crockford base32).

Is the value an email, URL, ISO date, or other structured format?
→ Iron regex or named predicate.

**Signal words:** `id`, `identifier`, `email`, `url`, `date`, `timestamp`.

### Type confusion (semantic identity)

Could this field be confused with another field of the same raw underlying type?
`userId: String` and `treeId: String` are both strings — passing one where the
other is expected compiles silently and fails at runtime or never.

→ Iron opaque type + nominal `case class` wrapper per ADR-018. Each domain ID
concept gets its own type even if the underlying encoding is the same ULID format.

### Provenance

Value from user input (HTTP body, query param, header)?
→ **Always refine.** The attacker controls the raw value.

Value from a DB column with a constraint?
→ The refinement documents the constraint. `VARCHAR(100) NOT NULL` →
`MinLength[1] & MaxLength[100]`. Divergence is a schema mismatch bug.

Value from internal computation?
→ Consider whether cross-type confusion is possible. Refinement may still apply.

### Within-domain adhesion

Layer A₀ fires when introducing any new **field, parameter, or case class member** —
not only at the HTTP boundary. The questions below apply equally when writing a new
helper function, private method, or local `val`.

Once a value enters the domain as `SafeName`, every subsequent function that
conceptually operates on "the name of a node" should accept and return `SafeName`,
not `String`. Iron types are adhesive — they should propagate through all domain
operations, not only survive the boundary crossing.

**`.value` is a widening signal.** The only valid reasons to call `.value` on an
Iron-refined type are:

1. Passing to a third-party library that has no knowledge of Iron types.
2. Serialisation at an output boundary (JSON encoder, Tapir codec).
3. Writing to the database in a repository method.

Every other `.value` call is a within-domain widening. Apply the Layer A₀
questions to the receiving parameter before proceeding:

```scala
// ❌ WIDENING — concept is SafeName, parameter is String
def formatDisplayName(name: String): String = ???

// ✅ ADHESION — refined type propagates
def formatDisplayName(name: SafeName): SafeName = ???

// ❌ WIDENING — raw intermediate, adhesion breaks here
val nameStr: String = node.name.value
someHelper(nameStr)

// ✅ ADHESION — pass the refined type directly
someHelper(node.name)
```

If the function you are calling takes `String` and you own that function, fix its
signature first. If you do not own it (third-party library), re-refine the output
before returning it into the domain:

```scala
// Third-party call: must re-enter the domain through the smart constructor
val rawResult: String = thirdPartyLib.transform(name.value)
SafeName.from(rawResult) // back through the boundary
```

**Detection heuristic:** search for `.value` in any file you are editing.
For each call: is it in a codec, a repository, or a third-party bridge? If not,
the type that value flows into may need to be the refined type instead.

### Example

Introducing `SafeName` for a tree node:
1. Valid values: `VARCHAR(200)`, rendered in HTML → max 200 chars, no control
   chars, no `<>"'&`.
2. Distinct from other IDs? Yes — no confusion risk.
3. From user input? Yes → must refine.

```scala
type SafeName = String :| (MinLength[1] & MaxLength[200] & SafeText)
// where SafeText is a named Iron predicate filtering <>"'& and control chars
```

Define the type, then the smart constructor, then the field.
Once in place, Layer contract enforcement handles the rest — codec validates, service trusts.

---

## Layer A — Aggregate type-design recognition

*Asked when introducing any new type. Answer before defining methods or fields.*

### Monoid / Semigroup recognition

1. Will two instances of this type ever be combined into one? → Semigroup candidate.
2. Is there a meaningful "empty", "identity", or "nothing happened" state? → Monoid
   (not just Semigroup). Define `empty` before writing any aggregation caller.
3. Does the combination produce the same result regardless of order? → Commutative
   Monoid. Document this — it enables safe parallelism.
4. Will instances be folded over a collection that may be empty? → Must be Monoid;
   Semigroup alone requires a non-empty guarantee the caller may not provide.
5. Does the type represent a result, summary, accumulation, or aggregate? → Monoid
   signal. Check whether a zero element exists.

*Example — `TrialOutcomes`:* "outcomes combined when aggregating portfolios" →
Q1 yes; "zero trials / no losses" → Q2 yes; "portfolio order irrelevant" → Q3
yes. Conclusion: the `Identity` and `Commutative` instances exist before any
aggregation method is written. The instance is the contract; methods are
consumers of it.

### Functor recognition

1. Is the type parameterized by a payload type `A` (`Wrapper[A]`)? → Functor.
   Define `map[B](f: A => B): Wrapper[B]` before writing any specialized transform.
2. Does the type have a "success" case with data and one or more structural cases
   (Idle, Loading, Failed) that should pass through unchanged? → Functor on the
   success case. Without `map`, every caller repeats the structural threading.

### Totality and inverse-pair recognition

1. Does a function need an answer for a value of its input type that has no
   correct answer? → The input type is too wide. Narrow it to the values the
   function is defined on, and connect the narrow type to the wide one by an
   injection or a coproduct case. A partial function, an unreachable branch or
   a placeholder answer is the signal.
2. Do two functions build a value and take it apart again — render and parse,
   compose and decompose, encode and decode? → The pair is a prism. The build
   is total, the parse is partial, and `parse(build(x)) == Some(x)` is its law.
   Both directions have one owner and share each spelling, and a law test pins
   the pair. A parse that only undoes the module's own build, with no reachable
   failure, means a typed value was discarded: keep that value instead.

### Applicative / Validation recognition

1. Multiple fields, each of which can fail independently, all failures surfacing
   together? → `Validation[E, A]` (Applicative). Do not use `.flatMap`.
2. Does the type represent a "checked" or "validated" thing wrapping its proof? →
   Iron refinement + smart constructor returning `Validation`.

### Traversable recognition

1. Will you apply an effectful operation to each element of a collection and need
   all results? → `ZIO.foreach` (sequential) or `ZIO.foreachPar` (parallel).
   Do not write a manual accumulator loop.
2. Is processing order semantically significant? → Sequential; if not → parallel.

### Monad recognition

1. Does computing the next value require the result of the previous? → Monad /
   `flatMap` / `for`-comprehension.
2. Are computations independent? → Prefer Applicative over Monad; Applicative
   permits parallel execution. `flatMap` implies sequencing even when unnecessary.

---

## Layer B — Operation lookup

*Asked before writing a specific function.*

| Domain operation | Structure | ZIO Prelude / Scala type | When |
|---|---|---|---|
| Combine two results of same type | Monoid / Identity | `Identity[A]`, `Semigroup[A]` | Aggregating nodes, merging partials |
| Accumulate all validation errors | Applicative | `Validation[E, A]` | Any multi-field input validation |
| Transform a wrapped value | Functor | `.map` on ADT or ZIO effect | Change the data, preserve the structure |
| Chain dependent effects | Monad | ZIO `flatMap`, `for` | Step B needs the result of step A |
| Apply effects to a collection | Traversable | `ZIO.foreach`, `ZIO.foreachPar` | Simulate all children, validate a list |
| Fold a tree bottom-up | Catamorphism | Explicit recursion on `TreeIndex` | Aggregate subtrees, compute depth |
| Apply a function to a combined value | Homomorphism | a law test of `f(a <> b) == f(a) <> f(b)` | Before deciding whether a function may be applied to the parts or only to the total |
| Compose steps of one type | Monoid of transforms | `Identity[A => A]`-shaped instance, as `Identity[TransformPipeline]` | Mitigation pipelines, any list of steps that may be empty |
| Compose steps that can refuse | Kleisli composition | `A => Validation[E, A]` folded with `flatMap` | Parameter-stage transforms |
| Compare, hash or key a value | Equality and canonical form | `Equal[A]`, and one normalising function applied before the hash | Cache keys, fingerprints, content equality |

### Additional rules

**Before writing an aggregation function:** confirm the type is a Monoid (Layer A).
If it is not yet — add the instance first, then write the aggregation.
Do not write `reduce` with a hard-coded zero inline.

**Before writing a pipeline of transforms:** verify associativity.
If `(f andThen g) andThen h ≢ f andThen (g andThen h)` for any input, the
abstraction is unsound. Surface the tension before shipping.

**Type class instances must satisfy laws.** An `Identity` that is not truly
identity, or a `combine` that is not associative, is a latent bug that law tests
would catch. Write law tests for every new instance. See ADR-009 for the pattern.
