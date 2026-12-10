package com.risquanter.register.domain.data.iron

import io.github.iltotore.iron.*
import io.github.iltotore.iron.constraint.all.*
import io.github.iltotore.iron.constraint.collection.{MaxLength, MinLength}
import io.github.iltotore.iron.constraint.string.Match
import com.risquanter.register.domain.errors.{ErrorLocation, FieldName, FieldProblem, ValidationError, ValueFormat}
import zio.json.{JsonEncoder, JsonDecoder, JsonFieldEncoder, JsonFieldDecoder}

// Base refined type alias used for most short strings:
type SafeShortStr = String :| (Not[Blank] & MaxLength[50])

// Extra short strings (e.g., for tags, codes)
type SafeExtraShortStr = String :| (Not[Blank] & MaxLength[20])

// Targeting predicate source text: a bare single-free-variable FOL formula.
// The 2048 ceiling keeps the argument list the engine's parser can be handed
// below the depth that overflows the native image's stack, and holds about 42
// nodes picked by identifier. Full validity (parse, targeting-fragment
// membership, exactly one free variable, no mitigation-state predicate, no node
// name) is enforced by TargetingPredicate.create.
type TargetingSourceConstraint = MinLength[1] & MaxLength[2048]
type TargetingSource = String :| TargetingSourceConstraint

// Email with format validation (whitelist regex: local-part, @, domain with TLD)
type ValidEmail = String :| (Not[Blank] & MaxLength[50] & Match["^[A-Za-z0-9._%+\\-]+@[A-Za-z0-9.\\-]+\\.[A-Za-z]{2,}$"])

// URL constraints for service/internal calls (http/https with hostname, IPv4, or IPv6, optional port/path)
type UrlConstraint = Not[Blank] & MaxLength[200] & Match["^(?i)https?://(?:\\[[0-9a-fA-F:]+\\]|[^/:#?\\s]+)(?::\\d+)?(?:/[^\\s]*)?$"]

// HTTPS-only URL constraint — narrows UrlConstraint to TLS-only endpoints.
// Prevents silent plaintext downgrade for external services that receive credentials in headers.
// Use for any config-loaded service URL where a credential is transmitted (SpiceDB, Keycloak, etc.).
// See ADR-001-appendix.md, "External-System Output Boundary Constraints".
type SecureUrlConstraint = Not[Blank] & MaxLength[200] &
  Match["^https://(?:\\[[0-9a-fA-F:]+\\]|[^/:#?\\s]+)(?::\\d+)?(?:/[^\\s]*)?$"]

// Printable ASCII constraint — safe for outbound HTTP header values and config-loaded credentials.
// Blocks CRLF injection (\r\n), null bytes (\x00), and all ASCII control characters (\x01-\x1F, \x7F).
// Range: 0x21 (!) through 0x7E (~) — visible US-ASCII only; no space, no non-ASCII bytes.
// Use: any string sent verbatim as an HTTP header field value or as an external service credential.
// See ADR-001-appendix.md, "External-System Output Boundary Constraints", for the full application rule.
type PrintableAscii = Match["^[\\x21-\\x7E]+$"]

// External service token string — config-loaded opaque credential sent verbatim as an HTTP header.
// PrintableAscii eliminates CRLF injection and non-ASCII byte injection at the type level.
// MaxLength[2048] accommodates JWTs (base64url header.payload.signature) and pre-shared keys.
// Compose with a final class credential wrapper (ADR-022 R1–R8) for full credential hygiene.
// Named ExternalTokenStr (not service-specific) so it can be reused for any external API credential.
type ExternalTokenStr = String :| (Not[Blank] & MaxLength[2048] & PrintableAscii)

// Separator is `.` — pinned to Irmin's branch-name charset: `/` and `~` are
// rejected with HTTP 500; `.`, `_`, `-` and alphanumerics are accepted. Segments allow
// only [a-z0-9_-], never `.`, so the two-segment split is unambiguous. The
// ref is never a URL path segment — it travels in a header or the session — so
// Irmin validity is the only wire contract. There are TWO segments after the
// prefix, `scenarios.<workspaceId-lowercased-ulid>.<name-slug>`; the name
// segment is produced by ScenarioName
// (below), which shares this exact segment shape by construction.
type BranchRefConstraint =
  Not[Blank] & MaxLength[160] & Match["^(main|scenarios\\.[a-z0-9][a-z0-9_-]{0,63}\\.[a-z0-9][a-z0-9_-]{0,63})$"]

type BranchRefStr = String :| BranchRefConstraint

// Merge staging branch reference — `merge-staging.<workspaceId-lowercased-ulid>
// .<name-slug>`, the same two-segment shape as a scenario reference under a
// different prefix. Narrower than BranchRefConstraint: no `main` alternative,
// because a staging branch is never main.
type MergeStagingRefConstraint =
  Not[Blank] & MaxLength[160] & Match["^merge-staging\\.[a-z0-9][a-z0-9_-]{0,63}\\.[a-z0-9][a-z0-9_-]{0,63}$"]

type MergeStagingRefStr = String :| MergeStagingRefConstraint

// Validated URL string — base alias underlying object Url
type ValidUrl = String :| UrlConstraint

// HTTPS-validated URL string — base alias underlying object SecureUrl
type SecureUrlStr = String :| SecureUrlConstraint

// Non-negative long values (IDs, counts, amounts)
type NonNegativeLong = Long :| GreaterEqual[0L]

object NonNegativeLong:
  /** A value known to be non-negative — a count, a seed identifier the
    * assigner is about to issue, a loss — as a refined value. The fold states
    * that the refinement holds rather than asserting it, and answers zero to a
    * value that is not non-negative. */
  def count(n: Long): NonNegativeLong =
    n.refineEither[GreaterEqual[0L]].getOrElse(IronConstants.ZeroL)

// JSON codecs for NonNegativeLong, PositiveLong and PositiveDouble. Each crosses
// the wire as a value a `FieldProblem` case carries, so the derived codec for
// that enum needs an instance for it. The refinement is re-checked on decode:
// the bound is the contract, and a decoded value is as trustworthy as a
// constructed one (ADR-038).
given JsonEncoder[NonNegativeLong] = JsonEncoder[Long].contramap(identity)
given JsonDecoder[NonNegativeLong] = JsonDecoder[Long].mapOrFail(_.refineEither[GreaterEqual[0L]])

// Positive integers (must be > 0)
type PositiveInt = Int :| Greater[0]

// The metalog fit's term count. Both bounds are the fitter's own precondition:
// Metalog.validateInputs throws IllegalArgumentException outside [2, MAX_TERMS],
// and MAX_TERMS is 20. A fit with fewer than two terms has no curve to describe.
// The constraint is named so the decoder below refines against the same bounds
// the type is declared with rather than restating them.
type MetalogTermCountConstraint = GreaterEqual[2] & LessEqual[20]

type MetalogTermCount = Int :| MetalogTermCountConstraint

// The term count crosses the wire inside the distribution preview's fit, so the
// derived codec of that response needs an instance here. The bounds are
// re-checked on decode: a decoded count is as trustworthy as a constructed one
// (ADR-038).
given JsonEncoder[MetalogTermCount] = JsonEncoder[Int].contramap(identity)
given JsonDecoder[MetalogTermCount] =
  JsonDecoder[Int].mapOrFail(_.refineEither[MetalogTermCountConstraint])

// Positive long values (must be > 0) — e.g. lognormal CI bounds, which feed a logarithm
type PositiveLong = Long :| Greater[0L]

given JsonEncoder[PositiveLong] = JsonEncoder[Long].contramap(identity)
given JsonDecoder[PositiveLong] = JsonDecoder[Long].mapOrFail(_.refineEither[Greater[0L]])

// Non-negative integers (>= 0)
type NonNegativeInt = Int :| GreaterEqual[0]

object NonNegativeInt:
  /** A count — a collection's size, a depth, a limit — as a refined value. A
    * count is never negative, so the refinement holds; the fold states that
    * rather than asserting it, and answers zero to a value that is not one. */
  def count(n: Int): NonNegativeInt =
    n.refineEither[GreaterEqual[0]].getOrElse(IronConstants.Zero)

// JSON codecs for NonNegativeInt. It crosses the wire inside `FieldName`,
// naming which element of a submitted collection failed, and inside the
// `FieldProblem` cases that carry a count, so the derived codecs for those enums
// need an instance for this type. The refinement is re-checked on decode: the
// bound is the contract, and a decoded value is as trustworthy as a constructed
// one (ADR-038).
given JsonEncoder[NonNegativeInt] = JsonEncoder[Int].contramap(identity)
given JsonDecoder[NonNegativeInt] = JsonDecoder[Int].mapOrFail(_.refineEither[GreaterEqual[0]])

// Non-negative doubles (>= 0.0, e.g. scale factors)
// LessEqual[1.7976931348623157e308] is Double.MaxValue as a literal type
// (Iron's compile-time literal refinement needs a literal, not a reference
// to the `Double.MaxValue` val) and excludes +Infinity: unlike OpenProbability/
// Probability, this type has no upper bound to reject +Infinity as
// a side effect, and downstream arithmetic (e.g. the server's
// RiskResultTransform.scaleLosses'
// `.toLong`) silently converts an unchecked Infinity/NaN into
// Long.MaxValue/0L instead of failing. (-Infinity and NaN already fail
// GreaterEqual[0.0], since IEEE 754 comparisons against them are always
// false.) Not[Infinity] is semantically clearer but isn't compile-time
// foldable for literal autoRefine in this Iron version.
type NonNegativeDouble = Double :| (GreaterEqual[0.0] & LessEqual[1.7976931348623157e308])

// A loss figure in millions: strictly positive and finite. The upper bound is
// Double.MaxValue spelled out, which is what excludes positive infinity —
// Greater[0.0] alone admits it. Losses feed a logarithm in the distribution
// fit, so zero is as unusable as a negative figure.
type PositiveDoubleConstraint = Greater[0.0] & LessEqual[1.7976931348623157e308]

type PositiveDouble = Double :| PositiveDoubleConstraint

given JsonEncoder[PositiveDouble] = JsonEncoder[Double].contramap(identity)
given JsonDecoder[PositiveDouble] =
  JsonDecoder[Double].mapOrFail(_.refineEither[PositiveDoubleConstraint])

// A fraction in (0, 1]: strictly above 0 and at most 1. NaN fails the lower
// constraint by IEEE 754 comparison. Two domain concepts refine to this
// predicate, and they are distinguished by the wrappers below rather than by
// it, because one predicate cannot tell a factor from a probability.
//
// The predicate is named so that every decoder and every refining function
// refines against the same one the type is declared with, rather than restating
// it.
type UnitFractionConstraint = Greater[0.0] & LessEqual[1.0]

type UnitFraction = Double :| UnitFractionConstraint

// Fraction of a figure a mitigation keeps. A scale operation reduces and can
// never eliminate — a residual risk of exactly zero is not a defensible
// estimate, because it removes control failure from the analysis. A figure that
// increases is stated absolutely through an AbsoluteReplacement, never as a
// factor (ADR-034).
final case class RetentionFactor(toFraction: UnitFraction)

// Probability a mitigation may assert for a risk that remains in the tree. A
// mitigation reduces the chance of an occurrence and can never remove the
// possibility, because a residual of exactly zero asserts the control cannot
// fail. Distinct from Probability, whose closed interval is correct
// for a leaf's own declared probability: an author may state that an event
// never occurs, a mitigation may not state that it has been prevented.
final case class ResidualProbability(toFraction: UnitFraction)

// JSON codecs, one pair per wrapper, because a wrapper is what crosses the wire
// and the two are distinct types. A mitigation's relative and absolute
// components each carry one, so the derived codecs for those cases need these
// instances. The refinement is re-checked on decode: the bound is the contract,
// and a decoded value is as trustworthy as a constructed one (ADR-038).
given JsonEncoder[RetentionFactor] = JsonEncoder[Double].contramap(_.toFraction)
given JsonDecoder[RetentionFactor] =
  JsonDecoder[Double].mapOrFail(
    _.refineEither[UnitFractionConstraint].map(RetentionFactor(_)))

given JsonEncoder[ResidualProbability] = JsonEncoder[Double].contramap(_.toFraction)
given JsonDecoder[ResidualProbability] =
  JsonDecoder[Double].mapOrFail(
    _.refineEither[UnitFractionConstraint].map(ResidualProbability(_)))

/**
 * Common constant values for Iron refined types.
 * 
 * Use these instead of `1.refineUnsafe[Greater[0]]` scattered throughout the codebase.
 * Import with: `import com.risquanter.register.domain.data.iron.IronConstants.*`
 * 
 * These are compile-time safe since Iron validates literal values at compile time.
 */
object IronConstants:
  // PositiveInt constants (Int > 0)
  val One: PositiveInt = 1
  val Two: PositiveInt = 2
  val Four: PositiveInt = 4
  val Ten: PositiveInt = 10
  val Hundred: PositiveInt = 100
  val Thousand: PositiveInt = 1000
  val TenThousand: PositiveInt = 10000
  
  // NonNegativeInt constants (Int >= 0)
  val Zero: NonNegativeInt = 0
  val NNOne: NonNegativeInt = 1   // "NN" prefix = NonNegative (avoids clash with One)
  val NNFive: NonNegativeInt = 5
  val NNTen: NonNegativeInt = 10
  
  // NonNegativeLong constants (Long >= 0)
  val ZeroL: NonNegativeLong = 0L
  val OneL: NonNegativeLong = 1L

  // The mode as a display label, which the browser's tree preview and node rows
  // show beside a leaf. Not a serialised tag: a shape's tag is derived from its
  // case name, and both spellings here are those case names.
  // Compile-time safe: Iron validates the literals against the Match constraint.
  val Metalog:   DistributionType = "Metalog"
  val Lognormal: DistributionType = "Lognormal"

// Opaque type for Metalog/HDR PRNG counters (zero-cost abstraction)
// Used for the 4-5 Long counter parameters in HDR.generate(counter, entityId, varId, seed3, seed4)
// This signals that these Longs are semantically distinct from regular numeric values—
// they're stream identifiers for deterministic random number generation, not quantities or IDs.
// No validation needed; any Long is valid, but the type prevents accidental mixing.
object PRNGCounter:
  opaque type PRNGCounter = Long
  
  object PRNGCounter:
    /** Create counter from any Long value */
    def apply(value: Long): PRNGCounter = value
    def unapply(counter: PRNGCounter): Option[Long] = Some(counter)
    
  extension (counter: PRNGCounter)
    /** Extract underlying Long value */
    def value: Long = counter

// ============================================================================
// Seed Identity Types
// ============================================================================
// Stochastic identity, deliberately separate from app identity (ULID):
// assigned at the creation boundary, stored on the owning aggregate, immutable
// once assigned. Ranges enforce the HDR paper's 8-decimal-digit ID budget
// (Hubbard WSC 2019) — values at or above 10^8 break the generator's
// modulus-precision guarantees. Deliberately no arithmetic operations:
// stream derivation lives in exactly one place (server-side).

// SeedEntityId: workspace-level HDR Entity axis.
// 0 is the paper's reserved shared default and is excluded from assignment.
type SeedEntityIdLong = Long :| (GreaterEqual[1L] & Less[100000000L])

object SeedEntityId:
  opaque type SeedEntityId = SeedEntityIdLong

  object SeedEntityId:
    def apply(v: SeedEntityIdLong): SeedEntityId = v
    def unapply(id: SeedEntityId): Option[SeedEntityIdLong] = Some(id)

  extension (id: SeedEntityId)
    def value: Long = id

  /** Convenience constructor from plain Long (range-validated). */
  def fromLong(v: Long): Either[List[ValidationError], SeedEntityId] =
    ValidationUtil.refineSeedEntityId(v, ErrorLocation.requestField(FieldName.SeedEntityId))

  // JSON codecs (companion object placement ensures implicit scope).
  // Wire format is a JSON number (ADR-001: primitives on the wire).
  given JsonEncoder[SeedEntityId] = JsonEncoder[Long].contramap(_.value)
  given JsonDecoder[SeedEntityId] = JsonDecoder[Long].mapOrFail(v =>
    fromLong(v).left.map(_.map(ValidationError.describe).mkString(", ")))

// SeedVarId: leaf-level HDR Var axis. Streams derive by even/odd doubling
// (occurrence = 2k, loss = 2k+1), so the ID must stay below 5*10^7 to keep
// 2k+1 inside the 10^8 budget.
type SeedVarIdLong = Long :| (GreaterEqual[1L] & Less[50000000L])

object SeedVarId:
  opaque type SeedVarId = SeedVarIdLong

  object SeedVarId:
    def apply(v: SeedVarIdLong): SeedVarId = v
    def unapply(id: SeedVarId): Option[SeedVarIdLong] = Some(id)

  extension (id: SeedVarId)
    def value: Long = id

  /** Convenience constructor from plain Long (range-validated). */
  def fromLong(v: Long): Either[List[ValidationError], SeedVarId] =
    ValidationUtil.refineSeedVarId(v, ErrorLocation.requestField(FieldName.SeedVarId))

  /** The per-tree distinctness rule, defined once.
    *
    * Both enforcement layers delegate here — the request boundary and the
    * `RiskTree` smart constructor, which covers programmatic and store-loaded
    * trees. One error per duplicated identifier, each naming every holder, so
    * no caller can report a subset.
    *
    * A repeated seed identifier does not identify anything on its own, which is
    * why each error carries the names of the leaves holding it.
    *
    * {{{
    * // leaves Fire and Flood both declaring 42, Storm declaring 7
    * requireDistinct(Seq(fire -> 42, flood -> 42, storm -> 7), loc)
    * // one error: seedVarId 42 is used by multiple nodes: Fire, Flood
    * }}}
    */
  def requireDistinct(
    holders: Seq[(SafeName.SafeName, SeedVarId)],
    location: ErrorLocation
  ): zio.prelude.Validation[ValidationError, Unit] =
    ValidationUtil.requireDistinctBy(
      holders,
      { case (_, id) => id },
      (id, group) =>
        ValidationError(
          location,
          FieldProblem.SeedVarIdInUse(id, group.map(_._1).sortBy(_.value).toList)
        )
    )(using Ordering.by(_.value))

  // JSON codecs (companion object placement ensures implicit scope).
  // Wire format is a JSON number (ADR-001: primitives on the wire).
  given JsonEncoder[SeedVarId] = JsonEncoder[Long].contramap(_.value)
  given JsonDecoder[SeedVarId] = JsonDecoder[Long].mapOrFail(v =>
    fromLong(v).left.map(_.map(ValidationError.describe).mkString(", ")))

// A probability on the open interval (0, 1), excluding both ends.
// Exclusive bounds are required for numerical stability in metalog-distribution's
// inverse CDF calculations where 0.0 and 1.0 would cause division by zero or infinity.
// Used for metalog anchor percentiles and for the probability grid a preview
// curve is sampled at, both of which need the open interval. The constraint is
// named so the decoder below refines against the same bounds the type is
// declared with rather than restating them.
type OpenProbabilityConstraint = Greater[0.0] & Less[1.0]

type OpenProbability = Double :| OpenProbabilityConstraint

// An open probability crosses the wire as a preview point's `cdf`, so the derived
// codec of that point needs an instance here. The open interval is re-checked
// on decode: a decoded probability is as trustworthy as a constructed one
// (ADR-038).
given JsonEncoder[OpenProbability] = JsonEncoder[Double].contramap(identity)
given JsonDecoder[OpenProbability] =
  JsonDecoder[Double].mapOrFail(_.refineEither[OpenProbabilityConstraint])

// A probability on the closed interval [0, 1]: a risk leaf's likelihood, which
// may be 0 (never) or 1 (always), and every probability read off the trials,
// such as the share of trials exceeding a loss or recording none. Distinct from
// OpenProbability, whose open interval the metalog fit needs. The constraint is
// named so the decoder below refines against the same bounds the type is
// declared with rather than restating them.
type ProbabilityConstraint = GreaterEqual[0.0] & LessEqual[1.0]

type Probability = Double :| ProbabilityConstraint

// A probability crosses the wire on its own as the
// probability-of-exceedance answer and inside a curve's points, so the derived
// codecs need an instance here. The closed interval is re-checked on decode: a
// decoded probability is as trustworthy as a constructed one (ADR-038).
given JsonEncoder[Probability] = JsonEncoder[Double].contramap(identity)
given JsonDecoder[Probability] =
  JsonDecoder[Double].mapOrFail(_.refineEither[ProbabilityConstraint])

// The two mode spellings, named once so the decoder below refines against the
// same pattern the type is declared with rather than restating it. Both are
// case names of `DistributionShape`.
type DistributionTypeConstraint = Match["^(Metalog|Lognormal)$"]

// Distribution type string (must be "Metalog" or "Lognormal")
type DistributionType = String :| DistributionTypeConstraint

// JSON codecs for DistributionType. The refinement is re-checked on decode: the
// two modes are the contract, and a decoded value is as trustworthy as a
// constructed one (ADR-038).
given JsonEncoder[DistributionType] = JsonEncoder[String].contramap(identity)
given JsonDecoder[DistributionType] =
  JsonDecoder[String].mapOrFail(_.refineEither[DistributionTypeConstraint])

// SafeName character whitelist: letters, digits, space, hyphen, forward-slash.
// Excludes HTML/script/FOL-grammar chars. Deliberately narrow — add only when
// a concrete use case requires the character and no injection risk exists.
type SafeNameConstraint = Not[Blank] & MaxLength[50] & Match["^[A-Za-z0-9 /\\-]+$"]
type SafeNameStr = String :| SafeNameConstraint

// Opaque type for names - prevents mixing with other string types
object SafeName:
  opaque type SafeName = SafeNameStr
  
  object SafeName:
    def apply(s: SafeNameStr): SafeName = s
    // Extractor for pattern matching:
    def unapply(sn: SafeName): Option[SafeNameStr] = Some(sn)
    
  extension (sn: SafeName) 
    def value: SafeNameStr = sn
  
  // Convenience constructor from plain String
  def fromString(s: String): Either[List[ValidationError], SafeName] =
    ValidationUtil.refineName(s, ErrorLocation.requestField(FieldName.Name))

  /** Node names are unique within one tree. One error per repeated name,
    * carrying how many nodes carry it.
    *
    * A repeated name identifies its own holders, because the name is what the
    * holders are called, so the error needs no holder list — unlike the
    * sibling rule on `SeedVarId`.
    *
    * Equality is the refined value's own, which is exact: `SafeName` admits no
    * character outside `A-Za-z0-9 /-`, so no Unicode normalisation can apply,
    * and a space is significant.
    *
    * A name is a reference — a child names its parent by name — so a repeated
    * one makes that reference ambiguous rather than merely duplicated.
    *
    * {{{
    * // four nodes named Fire, Flood, Fire, Fire
    * requireDistinct(names, loc)
    * // one error: duplicate node name: Fire — used by 3 nodes; …
    * }}}
    */
  def requireDistinct(
    names: Seq[SafeName],
    location: ErrorLocation
  ): zio.prelude.Validation[ValidationError, Unit] =
    ValidationUtil.requireDistinctBy(
      names,
      _.value,
      (name, group) =>
        ValidationError(
          location,
          FieldProblem.DuplicateNodeName(SafeName(name), NonNegativeInt.count(group.size))
        )
    )

  // JSON codecs (companion object placement ensures implicit scope). A name
  // crosses the wire inside a tree and inside the `FieldProblem` cases that
  // name a node, and is refined again on decode (ADR-038).
  given JsonEncoder[SafeName] = JsonEncoder[String].contramap(_.value)
  given JsonDecoder[SafeName] = JsonDecoder[String].mapOrFail(s =>
    fromString(s).left.map(_.map(ValidationError.describe).mkString(", ")))

// QueryVariable: a variable name in query-language text. The query engine's
// lexer emits a word from the ASCII letters, digits, '_' and "'", and its
// parser accepts a word as a variable when it starts with a letter and holds
// only letters, digits and '_'. This is that rule. A word holds at most 64
// characters, the engine's `TokenText.MaxLength`.
type QueryVariableConstraint = Match["^[A-Za-z][A-Za-z0-9_]*$"] & MaxLength[64]
type QueryVariableStr = String :| QueryVariableConstraint

object QueryVariable:
  opaque type QueryVariable = QueryVariableStr

  extension (v: QueryVariable)
    def value: QueryVariableStr = v

  /** The variable a name is, or the reason it is not one. */
  def fromString(s: String): Either[String, QueryVariable] =
    s.refineEither[QueryVariableConstraint]

  // JSON codecs (companion object placement ensures implicit scope). A
  // variable crosses the wire inside a refused query's payload, and is
  // refined again on decode (ADR-038).
  given JsonEncoder[QueryVariable] = JsonEncoder[String].contramap(_.value)
  given JsonDecoder[QueryVariable] = JsonDecoder[String].mapOrFail(fromString)

// QueryWord: a word the query engine's lexer emits, one or more of the ASCII
// letters, digits, '_' and "'". A predicate, function or variable name in a
// formula is one. QueryVariable is the narrower rule the parser applies to a
// quantified or answer variable. A word holds at most 64 characters, the
// engine's `TokenText.MaxLength`.
type QueryWordConstraint = Match["^[A-Za-z0-9_']+$"] & MaxLength[64]
type QueryWordStr = String :| QueryWordConstraint

object QueryWord:
  opaque type QueryWord = QueryWordStr

  extension (w: QueryWord)
    def value: QueryWordStr = w

  /** The word a text is, or the reason it is not one. */
  def fromString(s: String): Either[String, QueryWord] =
    s.refineEither[QueryWordConstraint]

  // A word crosses the wire inside a refused query's payload, and is refined
  // again on decode (ADR-038).
  given JsonEncoder[QueryWord] = JsonEncoder[String].contramap(_.value)
  given JsonDecoder[QueryWord] = JsonDecoder[String].mapOrFail(fromString)

// QueryDecimal: a decimal number in query text, digits, '.', digits. The
// engine's parser merges it from two digit words around a '.', so it holds at
// most 129 characters, the engine's `TokenText.MaxDecimalLength`.
type QueryDecimalConstraint = Match["^[0-9]+\\.[0-9]+$"] & MaxLength[129]
type QueryDecimalStr = String :| QueryDecimalConstraint

object QueryDecimal:
  opaque type QueryDecimal = QueryDecimalStr

  extension (d: QueryDecimal)
    def value: QueryDecimalStr = d

  /** The decimal a text is, or the reason it is not one. */
  def fromString(s: String): Either[String, QueryDecimal] =
    s.refineEither[QueryDecimalConstraint]

  given JsonEncoder[QueryDecimal] = JsonEncoder[String].contramap(_.value)
  given JsonDecoder[QueryDecimal] = JsonDecoder[String].mapOrFail(fromString)

// QueryLiteral: the text of a literal in query text, a quoted literal's
// content or a numeral. The engine's lexer refuses any other character in a
// literal, so the alphabet is the ASCII letters, digits, space, '/', '_', '.',
// '+' and '-'. It excludes '<', '>', '&', '"', "'", '`' and every control
// character. It may be empty. It holds at most 129 characters, the engine's
// `TokenText.MaxDecimalLength`, which is the longest numeral.
type QueryLiteralConstraint = Match["^[A-Za-z0-9 /_.+\\-]*$"] & MaxLength[129]
type QueryLiteralStr = String :| QueryLiteralConstraint

object QueryLiteral:
  opaque type QueryLiteral = QueryLiteralStr

  extension (l: QueryLiteral)
    def value: QueryLiteralStr = l

  /** The literal content a text is, or the reason it is not one. */
  def fromString(s: String): Either[String, QueryLiteral] =
    s.refineEither[QueryLiteralConstraint]

  given JsonEncoder[QueryLiteral] = JsonEncoder[String].contramap(_.value)
  given JsonDecoder[QueryLiteral] = JsonDecoder[String].mapOrFail(fromString)

// QueryText: a screening query's text. The 2048 ceiling is the targeting
// source's, for the same reason: it bounds what the engine's parser is handed.
// No minimum: the parser refuses an empty text with its own refusal.
type QueryTextConstraint = MaxLength[2048]
type QueryTextStr = String :| QueryTextConstraint

object QueryText:
  opaque type QueryText = QueryTextStr

  /** The bound as the value a refusal carries. It mirrors the type's
    * `MaxLength` literal, which cannot be read back at runtime. */
  val MaxLength: NonNegativeInt = 2048

  extension (t: QueryText)
    def value: QueryTextStr = t

  /** The query text a string is, or the reason it is not one. */
  def fromString(s: String): Either[String, QueryText] =
    s.refineEither[QueryTextConstraint]

  // The body of a screening query, refined on decode so a text over the bound
  // is refused before a handler runs.
  given JsonEncoder[QueryText] = JsonEncoder[String].contramap(_.value)
  given JsonDecoder[QueryText] = JsonDecoder[String].mapOrFail(fromString)

// Opaque type for emails
object Email:
  opaque type Email = ValidEmail
  
  object Email:
    def apply(s: ValidEmail): Email = s
    def unapply(e: Email): Option[ValidEmail] = Some(e)
    
  extension (e: Email)
    def value: ValidEmail = e
  
  // Convenience constructor from plain String
  def fromString(s: String): Either[List[ValidationError], Email] = 
    ValidationUtil.refineEmail(s, ErrorLocation.requestField(FieldName.Email))

// Opaque type for URLs (service endpoints, config, and domain URL fields)
object Url:
  opaque type Url = ValidUrl

  object Url:
    def apply(s: ValidUrl): Url = s
    def unapply(u: Url): Option[ValidUrl] = Some(u)

  extension (u: Url)
    def value: ValidUrl = u

  given JsonEncoder[Url] = JsonEncoder[String].contramap(_.value.toString)
  given JsonDecoder[Url] = JsonDecoder[String].mapOrFail(s =>
    fromString(s).left.map(_.map(ValidationError.describe).mkString(", ")))

  // Convenience constructor from plain String
  def fromString(s: String, location: ErrorLocation = ErrorLocation.requestField(FieldName.Url)): Either[List[ValidationError], Url] =
    ValidationUtil.refineUrl(s, location)

// SecureUrl: HTTPS-only service endpoint URL (TLS enforced at the type level).
// Use for any config-loaded external service URL where credentials are transmitted.
// Companion to object Url — identical API, narrower constraint.
object SecureUrl:
  opaque type SecureUrl = SecureUrlStr

  object SecureUrl:
    def apply(s: SecureUrlStr): SecureUrl = s
    def unapply(u: SecureUrl): Option[SecureUrlStr] = Some(u)

  extension (u: SecureUrl)
    def value: SecureUrlStr = u

  given JsonEncoder[SecureUrl] = JsonEncoder[String].contramap(_.value.toString)
  given JsonDecoder[SecureUrl] = JsonDecoder[String].mapOrFail(s =>
    fromString(s).left.map(_.map(ValidationError.describe).mkString(", ")))

  def fromString(s: String, location: ErrorLocation = ErrorLocation.requestField(FieldName.Url)): Either[List[ValidationError], SecureUrl] =
    ValidationUtil.refineSecureUrl(s, location)

// MeshServiceUrl: URL for service-to-service calls within a service mesh (Istio ambient mode or sidecar mTLS).
//
// Accepts both http:// and https:// — transport security is the mesh's responsibility.
// The Istio control plane provides mutual TLS between all mesh-enrolled pods transparently;
// adding application-layer TLS on top would be redundant and would complicate cert rotation
// (Istio rotates workload certs approximately every 24 hours by default).
//
// Use this type for any internal service URL where:
//   (1) the target service is deployed inside the same mesh (Istio ambient mode / sidecar)
//   (2) Istio PeerAuthentication STRICT is active on the target port
//
// Do NOT use for:
//   - Public or internet-facing endpoints (use SecureUrl)
//   - Services outside the mesh that transmit credentials over the wire
//
// Companion to object SecureUrl — identical API surface, accepts http://.
// See ADR-012 (service mesh), ADR-022 (credential hygiene).
object MeshServiceUrl:
  opaque type MeshServiceUrl = ValidUrl

  object MeshServiceUrl:
    def apply(s: ValidUrl): MeshServiceUrl = s
    def unapply(u: MeshServiceUrl): Option[ValidUrl] = Some(u)

  extension (u: MeshServiceUrl)
    def value: ValidUrl = u

  def fromString(s: String, location: ErrorLocation = ErrorLocation.requestField(FieldName.Url)): Either[List[ValidationError], MeshServiceUrl] =
    Url.fromString(s, location).map(_.value)

/** A branch name the store can be told to create, merge into, or delete.
  *
  * Two cases, and they are not interchangeable. `BranchRef` is a branch with a
  * lineage someone owns — main, or a scenario — so it can be read, written,
  * listed, and converted to its client-facing `BranchChoice`.
  * `MergeStagingRef` exists for the duration of one merge: it is created,
  * merged into, published from, and deleted. Nothing reads it and it has no
  * client-facing form.
  *
  * Only the four branch primitives that both kinds share are declared over
  * this type. Everything that reads or writes tree data stays declared over
  * `BranchRef`, so a staging branch cannot reach it.
  */
sealed trait StoreBranch:
  def name: String

object StoreBranch:
  /** A branch name read back from the store, refined to the kind of branch it
    * spells: a merge's staging branch where it carries that prefix, otherwise
    * a branch reference. Every branch in the store was named by this service,
    * so a name that is neither is refused as a branch name.
    * {{{
    * fromString("main", Whole)                                   // Right(BranchRef.Main)
    * fromString("merge-staging.01arz…g5fav.draft-a", Whole)     // Right(MergeStagingRef(…))
    * fromString("feature/x", Whole)                              // Left(List(ValidationError(Whole, WrongFormat(BranchName))))
    * }}}
    */
  def fromString(s: String, location: ErrorLocation): Either[List[ValidationError], StoreBranch] =
    s.refineEither[MergeStagingRefConstraint] match
      case Right(staging) => Right(MergeStagingRef(staging))
      case Left(_)        => BranchRef.fromString(s, location)

case class BranchRef(toBranchRef: BranchRefStr) extends StoreBranch:
  def name: String = toBranchRef

object BranchRef:
  val Main: BranchRef = BranchRef("main")

  /** The prefix every scenario branch reference carries, derived from the
    * workspace (naming: `scenarios.<workspaceId-lowercased-ulid>.<name-slug>`).
    * Defined once because `scenario` composes with it and
    * `BranchChoice.fromBranchRef` decomposes with it — a divergence between the
    * two would be silent.
    */
  private[iron] def scenarioPrefix(wsId: WorkspaceId): String =
    s"scenarios.${wsId.value.toLowerCase}."

  /** Compose a scenario branch reference from an already-validated `WorkspaceId`
    * and `ScenarioName`. Both inputs are Iron-refined at their own boundaries
    * (validate once, at the boundary), so this composition can never fail
    * refinement in practice — callers treat a `Left` here as an unreachable
    * invariant violation, not a domain error. The client never supplies a
    * `WorkspaceId`, so a branch composed this way always belongs to the caller's
    * own workspace by construction — there is no separate ownership check to
    * perform. `BranchChoice.fromBranchRef` is the inverse.
    */
  def scenario(wsId: WorkspaceId, name: ScenarioName.ScenarioName): Either[List[ValidationError], BranchRef] =
    fromString(s"${scenarioPrefix(wsId)}${name.value}")

  def fromString(s: String, location: ErrorLocation = ErrorLocation.requestField(FieldName.Branch)): Either[List[ValidationError], BranchRef] =
    val sanitized = if s == null then "" else s.trim
    sanitized
      .refineEither[BranchRefConstraint]
      .left
      .map(_ => List(ValidationError(location, FieldProblem.WrongFormat(ValueFormat.BranchName))))
      .map(BranchRef(_))

  // JSON codecs (companion object placement ensures implicit scope)
  given JsonEncoder[BranchRef] = JsonEncoder[String].contramap(_.toBranchRef)
  given JsonDecoder[BranchRef] = JsonDecoder[String].mapOrFail(s =>
    BranchRef.fromString(s).left.map(_.map(ValidationError.describe).mkString(", ")))

/** The branch a scenario's merge is assembled on before it is published to
  * main.
  *
  * Embeds the `WorkspaceId`, so it is confined exactly as `BranchRef` is and
  * never crosses the client boundary (ADR-036) — and unlike `BranchRef` it has
  * no client-facing form to convert to, so there is nothing to confine at a
  * codec. It carries no JSON codec for the same reason.
  */
case class MergeStagingRef(toBranchRef: MergeStagingRefStr) extends StoreBranch:
  def name: String = toBranchRef

object MergeStagingRef:
  private def prefix(wsId: WorkspaceId): String =
    s"merge-staging.${wsId.value.toLowerCase}."

  /** The staging branch for one scenario's merge.
    *
    * Named from the scenario rather than randomly, so a second merge of the
    * same scenario while one is in flight collides on the branch name and is
    * refused by `createBranchAt` instead of running alongside the first.
    *
    * The composition satisfies the constraint by construction. The prefix is
    * fixed, a `WorkspaceId` lowercased is 26 characters of `[0-9a-z]`, and a
    * `ScenarioName` is already a valid segment of at most 64 characters, so
    * the result has both segments in shape and at most 105 characters against
    * the limit of 160.
    */
  def forScenario(wsId: WorkspaceId, name: ScenarioName.ScenarioName): MergeStagingRef =
    MergeStagingRef(s"${prefix(wsId)}${name.value}".assume[MergeStagingRefConstraint])

/** Which branch a request or view targets — the single internal spelling of
  * "main vs. a named scenario" on both sides of the wire, so internally main
  * has exactly one representation.
  *
  * The wire encoding is the `X-Active-Branch` header, where an absent header
  * means main: `fromWire`/`toWire` convert exactly once at the Tapir boundary (see
  * `ActiveBranchHeader`), so no state past the boundary carries a bare
  * `Option` whose `None` could mean either "main" or "nothing chosen".
  *
  * Deliberately carries no workspace identity: composing the Irmin branch
  * reference (`BranchRef`, which embeds the `WorkspaceId` and therefore never
  * crosses the client boundary) requires the server-resolved workspace — see
  * `ActiveBranch.resolve` on the server.
  */
enum BranchChoice:
  case Main
  case Scenario(name: ScenarioName.ScenarioName)

  /** Wire shape: an absent value means main. Use only at wire/codec boundaries. */
  def toWire: Option[ScenarioName.ScenarioName] = this match
    case Main           => None
    case Scenario(name) => Some(name)

object BranchChoice:
  /** Wire shape: an absent value means main. Use only at wire/codec boundaries. */
  def fromWire(wire: Option[ScenarioName.ScenarioName]): BranchChoice =
    wire.fold(Main)(Scenario(_))

  /** The client-facing branch for an Irmin branch reference: the inverse of
    * `BranchRef.scenario`, so it strips the prefix that composed the name.
    *
    * Fails when the remainder is not a valid `ScenarioName`, which means the
    * branch does not belong to `wsId` or was not composed by `scenario`. The
    * caller decides what that means; this returns it rather than asserting it
    * cannot happen.
    */
  def fromBranchRef(wsId: WorkspaceId, branch: BranchRef): Either[List[ValidationError], BranchChoice] =
    branch match
      case BranchRef.Main => Right(Main)
      case _              =>
        ScenarioName
          .fromString(branch.toBranchRef.stripPrefix(BranchRef.scenarioPrefix(wsId)))
          .map(Scenario(_))

  /** Explicit string wire shape: "main" or a scenario slug — no
    * absent-means-main state. Used by the required `X-Branch` header codec,
    * the changed-nodes branch query codec, and the scenario-source DTO body.
    */
  given JsonEncoder[BranchChoice] = JsonEncoder[String].contramap {
    case Main           => "main"
    case Scenario(name) => name.value
  }
  given JsonDecoder[BranchChoice] = JsonDecoder[String].mapOrFail {
    case "main" => Right(BranchChoice.Main)
    case s      => ScenarioName.fromString(s).map(BranchChoice.Scenario(_)).left.map(_.map(ValidationError.describe).mkString(", "))
  }

// ScenarioName: user-supplied scenario name. Two
// stages: an input whitelist (letters/digits/space/hyphen/underscore only —
// anything else is a 400 at the boundary, never silently stripped: "no lossy
// slugification") folded to the exact shape of one BranchRef segment (letters
// -> lowercase, space -> '-'). MaxLength[64] on the input mirrors the segment
// length so a validated ScenarioName always composes into BranchRef
// (scenarios.<workspaceId>.<name-slug>) without a second failure point.
type ScenarioNameInputConstraint = Not[Blank] & MaxLength[64] & Match["^[a-zA-Z0-9 _-]+$"]
type ScenarioNameInputStr = String :| ScenarioNameInputConstraint

// Final slug shape — identical to a BranchRefConstraint segment.
type ScenarioNameConstraint = Match["^[a-z0-9][a-z0-9_-]{0,63}$"]
type ScenarioNameStr = String :| ScenarioNameConstraint

// Opaque type for scenario names - prevents mixing with other string types
object ScenarioName:
  opaque type ScenarioName = ScenarioNameStr

  object ScenarioName:
    def apply(s: ScenarioNameStr): ScenarioName = s
    // Extractor for pattern matching:
    def unapply(sn: ScenarioName): Option[ScenarioNameStr] = Some(sn)

  extension (sn: ScenarioName)
    def value: ScenarioNameStr = sn

  // Convenience constructor from plain String. "main" is reserved as the
  // branch-vs-scenario vocabulary rule: main is a branch, never a scenario, so
  // a scenario named "main" (in any case — the slug lowercases) is rejected at
  // the boundary before it could collide with the main branch reference.
  def fromString(s: String): Either[List[ValidationError], ScenarioName] =
    ValidationUtil.refineScenarioName(s, ErrorLocation.requestField(FieldName.Name)).flatMap { name =>
      if name.value == "main" then
        Left(List(ValidationError(ErrorLocation.requestField(FieldName.Name), FieldProblem.ScenarioNameReserved)))
      else Right(name)
    }

  // JSON codecs (companion object placement ensures implicit scope)
  given JsonEncoder[ScenarioName] = JsonEncoder[String].contramap(_.value)
  given JsonDecoder[ScenarioName] = JsonDecoder[String].mapOrFail(s =>
    fromString(s).left.map(_.map(ValidationError.describe).mkString(", ")))

// ContentHash: SHA-256 hex digest computed by the JVM.
// Keys the content-addressed ContentCache: leaf keys hash the LeafSimContent
// projection, portfolio index hashes are Merkle over sorted child
// hashes. SHA-256 only ⇒ uniform 64 lowercase hex chars, pinned exactly.
type ContentHashConstraint = Match["^[a-f0-9]{64}$"]
type ContentHashStr = String :| ContentHashConstraint

case class ContentHash(toContentHash: ContentHashStr):
  def value: String = toContentHash

object ContentHash:
  def fromString(s: String, location: ErrorLocation = ErrorLocation.requestField(FieldName.ContentHash)): Either[List[ValidationError], ContentHash] =
    s.refineEither[ContentHashConstraint]
      .left
      .map(_ => List(ValidationError(location, FieldProblem.WrongFormat(ValueFormat.ContentHash))))
      .map(ContentHash(_))

  // A mitigation's absolute spec stores the anchor leaf's hash at authoring
  // time, so the hash crosses the wire and is read back from the store. The
  // format is re-checked on decode (ADR-039 §1).
  given JsonEncoder[ContentHash] = JsonEncoder[String].contramap(_.value)
  given JsonDecoder[ContentHash] = JsonDecoder[String].mapOrFail(s =>
    fromString(s).left.map(_.map(ValidationError.describe).mkString(", ")))

// CommitHash: an Irmin commit/store hash. Pinned to Irmin's format: every
// GraphQL Hash scalar (commit head, set result, contents_hash) is a SHA-1
// digest rendered as 40 lowercase hex chars, identical on main and branches.
// Distinct from ContentHash (our SHA-256, 64 hex) by construction — the
// refinements cannot accept each other's values.
type CommitHashConstraint = Match["^[a-f0-9]{40}$"]
type CommitHashStr = String :| CommitHashConstraint

case class CommitHash(toCommitHash: CommitHashStr):
  def value: String = toCommitHash

object CommitHash:
  def fromString(s: String, location: ErrorLocation = ErrorLocation.requestField(FieldName.CommitHash)): Either[List[ValidationError], CommitHash] =
    s.refineEither[CommitHashConstraint]
      .left
      .map(_ => List(ValidationError(location, FieldProblem.WrongFormat(ValueFormat.CommitHash))))
      .map(CommitHash(_))

  // JSON codecs (companion object placement ensures implicit scope)
  given JsonEncoder[CommitHash] = JsonEncoder[String].contramap(_.value)
  given JsonDecoder[CommitHash] = JsonDecoder[String].mapOrFail(s =>
    CommitHash.fromString(s).left.map(_.map(ValidationError.describe).mkString(", ")))

// Revision: the read coordinate for a tree. `Head` names a branch, resolved to
// its head commit exactly once inside the Irmin repository. `At` is a commit
// this service chose itself, such as a merge's staged commit, read as given.
// `Pinned` is a commit the client named, read only when it is the branch's
// head or one of its ancestors. Co-located with BranchRef/CommitHash — the two
// coordinates it composes.
enum Revision:
  case Head(branch: BranchRef)
  case At(commit: CommitHash)
  case Pinned(branch: BranchRef, commit: CommitHash)

object Revision:
  /** The head of `branch` when `at` is absent, else `at` pinned to `branch`. */
  def of(branch: BranchRef, at: Option[CommitHash]): Revision =
    at.fold[Revision](Revision.Head(branch))(Revision.Pinned(branch, _))

// SafeId: Canonical ULID (Crockford base32, 26 chars, uppercase)
// Accepts input case-insensitively, normalizes to uppercase canonical string.
type SafeIdStr = String :| Match["^[0-9A-HJKMNP-TV-Z]{26}$"]

// Opaque type for risk/portfolio IDs (ULID)
object SafeId:
  opaque type SafeId = SafeIdStr
  
  object SafeId:
    def apply(s: SafeIdStr): SafeId = s
    def unapply(id: SafeId): Option[SafeIdStr] = Some(id)
    
  extension (id: SafeId)
    def value: SafeIdStr = id
  
  // Convenience constructor from plain String (case-insensitive)
  def fromString(s: String): Either[List[ValidationError], SafeId] =
    ValidationUtil.refineId(s, ErrorLocation.requestField(FieldName.Id))

// TreeId: Nominal case class wrapper over SafeId for tree identity (ADR-018).
// Compiler-distinct from NodeId and raw SafeId. All validation delegates to SafeId.
case class TreeId(toSafeId: SafeId.SafeId):
  /** Extract the canonical ULID string. */
  def value: String = toSafeId.value.toString

object TreeId:
  /** Smart constructor: delegates validation to SafeId.fromString, wraps result. */
  def fromString(s: String): Either[List[ValidationError], TreeId] =
    SafeId.fromString(s).map(TreeId(_))

  // JSON codecs (companion object placement ensures implicit scope)
  given JsonEncoder[TreeId] = JsonEncoder[String].contramap(_.value)
  given JsonDecoder[TreeId] = JsonDecoder[String].mapOrFail(s =>
    TreeId.fromString(s).left.map(_.map(ValidationError.describe).mkString(", ")))

  // JSON map-key codecs — required for Map[TreeId, V] serialization, as for NodeId
  given JsonFieldEncoder[TreeId] = JsonFieldEncoder.string.contramap(_.value)
  given JsonFieldDecoder[TreeId] = JsonFieldDecoder.string.mapOrFail(s =>
    TreeId.fromString(s).left.map(_.map(ValidationError.describe).mkString(", ")))

// NodeId: Nominal case class wrapper over SafeId for node identity (ADR-018).
// Compiler-distinct from TreeId and raw SafeId. All validation delegates to SafeId.
case class NodeId(toSafeId: SafeId.SafeId):
  /** Extract the canonical ULID string. */
  def value: String = toSafeId.value.toString

object NodeId:
  /** Smart constructor: delegates validation to SafeId.fromString, wraps result. */
  def fromString(s: String): Either[List[ValidationError], NodeId] =
    SafeId.fromString(s).map(NodeId(_))

  // JSON codecs (companion object placement ensures implicit scope)
  given JsonEncoder[NodeId] = JsonEncoder[String].contramap(_.value)
  given JsonDecoder[NodeId] = JsonDecoder[String].mapOrFail(s =>
    NodeId.fromString(s).left.map(_.map(ValidationError.describe).mkString(", ")))

  // JSON map-key codecs — required for Map[NodeId, V] serialization (ADR-001 §3)
  given JsonFieldEncoder[NodeId] = JsonFieldEncoder.string.contramap(_.value)
  given JsonFieldDecoder[NodeId] = JsonFieldDecoder.string.mapOrFail(s =>
    NodeId.fromString(s).left.map(_.map(ValidationError.describe).mkString(", ")))

  /** Identifier order: the ULID's text, which sorts by creation time. Two
    * distinct identifiers never compare equal. */
  given ordering: scala.math.Ordering[NodeId] = scala.math.Ordering.by(_.value)

// MitigationId: Nominal case class wrapper over SafeId for mitigation identity (ADR-018).
// Compiler-distinct from TreeId/NodeId and raw SafeId. All validation delegates to SafeId.
case class MitigationId(toSafeId: SafeId.SafeId):
  /** Extract the canonical ULID string. */
  def value: String = toSafeId.value.toString

object MitigationId:
  /** Smart constructor: delegates validation to SafeId.fromString, wraps result. */
  def fromString(s: String): Either[List[ValidationError], MitigationId] =
    SafeId.fromString(s).map(MitigationId(_))

  // JSON codecs (companion object placement ensures implicit scope)
  given JsonEncoder[MitigationId] = JsonEncoder[String].contramap(_.value)
  given JsonDecoder[MitigationId] = JsonDecoder[String].mapOrFail(s =>
    MitigationId.fromString(s).left.map(_.map(ValidationError.describe).mkString(", ")))

  // JSON map-key codecs — required for Map[MitigationId, V] serialization (ADR-001 §3)
  given JsonFieldEncoder[MitigationId] = JsonFieldEncoder.string.contramap(_.value)
  given JsonFieldDecoder[MitigationId] = JsonFieldDecoder.string.mapOrFail(s =>
    MitigationId.fromString(s).left.map(_.map(ValidationError.describe).mkString(", ")))

  /** Identifier order: the ULID's text, which sorts by creation time. Two
    * distinct identifiers never compare equal. */
  given ordering: scala.math.Ordering[MitigationId] = scala.math.Ordering.by(_.value)

// WorkspaceKeySecret: 128-bit workspace capability key, base64url encoded (22 chars, no padding).
// Used as capability URL token for workspace access. Standalone type — NOT a ULID wrapper.
// Different charset (base64url vs Crockford base32) and length (22 vs 26) from SafeId.
// Minted by WorkspaceKeyCrypto.generate (server) — generation is JVM-only and lives off the
// cross-compiled type so this module carries no java.security reference.
//
// ADR-022: final class — no compiler-generated unapply, copy, or product serialisation.
// Raw value accessible only via explicit `reveal` call; toString is redacted.
type WorkspaceKeyStr = String :| Match["^[A-Za-z0-9_-]{22}$"]

final class WorkspaceKeySecret private (private val raw: WorkspaceKeyStr):
  /** Explicitly extract the raw credential string. Call sites must opt in. */
  def reveal: String = raw
  override def toString: String = "WorkspaceKeySecret(***)"
  override def hashCode: Int = raw.hashCode
  override def equals(that: Any): Boolean = that match
    case wk: WorkspaceKeySecret => raw == wk.raw
    case _                => false

object WorkspaceKeySecret:
  /** Construct from an already-validated WorkspaceKeyStr (Iron proof required). */
  def apply(value: WorkspaceKeyStr): WorkspaceKeySecret = new WorkspaceKeySecret(value)

  /** Smart constructor: validates base64url format, 22 chars. */
  def fromString(s: String): Either[List[ValidationError], WorkspaceKeySecret] =
    ValidationUtil.refineWorkspaceKeySecret(s, ErrorLocation.requestField(FieldName.WorkspaceKey))

  // JSON codecs (companion object placement ensures implicit scope)
  given JsonEncoder[WorkspaceKeySecret] = JsonEncoder[String].contramap(_.reveal)
  given JsonDecoder[WorkspaceKeySecret] = JsonDecoder[String].mapOrFail(s =>
    WorkspaceKeySecret.fromString(s).left.map(_.map(ValidationError.describe).mkString(", ")))

// WorkspaceKeyHash: lookup digest of a workspace capability key (64-char lowercase hex).
// Internal-only durable identifier for workspace-key lookup.
// Redacted toString avoids accidental correlation/log leakage.
// Computed by WorkspaceKeyCrypto.hash (server) — SHA-256 is JVM-only and lives off the
// cross-compiled type so this module carries no java.security reference.
type WorkspaceKeyHashStr = String :| Match["^[0-9a-f]{64}$"]

final class WorkspaceKeyHash private (private val raw: WorkspaceKeyHashStr):
  /** Explicitly extract the digest string. Intended for persistence only. */
  def value: String = raw
  override def toString: String = "WorkspaceKeyHash(***)"
  override def hashCode: Int = raw.hashCode
  override def equals(that: Any): Boolean = that match
    case wh: WorkspaceKeyHash => raw == wh.raw
    case _                    => false

object WorkspaceKeyHash:
  def apply(value: WorkspaceKeyHashStr): WorkspaceKeyHash = new WorkspaceKeyHash(value)

  def fromString(s: String): Either[List[ValidationError], WorkspaceKeyHash] =
    ValidationUtil.refineWorkspaceKeyHash(s, ErrorLocation.requestField(FieldName.WorkspaceKeyHash))

// ============================================================================
// Auth Identity Types (ADR-012, ADR-024)
// ============================================================================

// UUID v4 constraint (RFC 4122 variant 1 — lowercase hex, 8-4-4-4-12 hyphens).
// Defined as a named constraint alias (mirrors UrlConstraint) so ValidationUtil can call
// .refineEither[UuidConstraint] without duplicating the regex string.
// External constraint: Keycloak issues `sub` claims in exactly this format.
type UuidConstraint = Match["^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$"]

// UUID v4 string — the full refined type used for UserId.raw.
type UuidStr = String :| UuidConstraint

// UserId: final class wrapping a validated UUID string (JWT sub claim from Keycloak via Istio x-user-id header).
// PII (pseudonymous, links to natural person via Keycloak), NOT a secret credential.
// toString is redacted to prevent accidental PII in log interpolations (same mechanism as WorkspaceKeySecret).
// Extraction is `.value` (not `.reveal`) — signals "not a secret, but explicit extraction required".
//
// @see ADR-012: Claim Header Injection — mesh-injected; app contains zero JWT code.
sealed trait UserId:
  override def toString: String = "UserId(***)"

object UserId:
  // makes "val forged = Authenticated("not-validated".refineUnsafe[UuidConstraint])" impossible
  final class Authenticated private[UserId] (private val raw: UuidStr) extends UserId:
    def value: String = raw
    override def hashCode: Int = raw.hashCode
    override def equals(that: Any): Boolean = that match
      case u: Authenticated => raw == u.raw
      case _                => false

  case object Anonymous extends UserId:
    override def toString: String = "UserId.Anonymous"

  def fromString(s: String): Either[List[ValidationError], Authenticated] =
    ValidationUtil.refineUserId(s, ErrorLocation.requestField(FieldName.UserId)).map(new Authenticated(_))

  // JSON codecs — Authenticated only; Anonymous is never serialised to JSON.
  given JsonEncoder[Authenticated] = JsonEncoder[String].contramap(_.value)
  given JsonDecoder[Authenticated] = JsonDecoder[String].mapOrFail(s =>
    fromString(s).left.map(_.map(ValidationError.describe).mkString(", ")))

// WorkspaceId: Nominal case class wrapper over SafeId (ULID) for workspace identity.
// Compiler-distinct from TreeId, NodeId, and raw SafeId.
// Stable, non-secret identifier for SpiceDB resource references.
//
// Why not WorkspaceKeySecret? The key is a mutable credential (rotatable), PII-adjacent,
// and must never appear in SpiceDB audit logs. WorkspaceId is a stable, non-secret ULID
// generated once at workspace creation and never changed (survives key rotation).
case class WorkspaceId(toSafeId: SafeId.SafeId):
  /** Extract the canonical ULID string. */
  def value: String = toSafeId.value.toString

object WorkspaceId:
  /** Smart constructor: delegates validation to SafeId.fromString, wraps result. */
  def fromString(s: String): Either[List[ValidationError], WorkspaceId] =
    SafeId.fromString(s).map(WorkspaceId(_))

  // No JSON codec, and no Tapir Schema: a confidential internal identifier is
  // not serialisable, so a wire-facing type that names one fails to compile
  // rather than relying on review to catch the field (ADR-036).

// ============================================================================
// Telemetry Correlation Identifiers (ADR-002, ADR-018)
// ============================================================================

// The W3C Trace Context trace identifier: 32 lowercase hexadecimal characters.
// The length and the alphabet are fixed by that specification, not chosen here,
// and they are what an OpenTelemetry exporter emits.
type TraceIdConstraint = Match["^[0-9a-f]{32}$"]
type TraceIdStr = String :| TraceIdConstraint

// TraceId: the trace a request's work ran under. A nominal wrapper rather than a
// bare refined string, so it cannot be passed where another identifier of the
// same encoding is wanted (ADR-018).
case class TraceId(toTraceIdStr: TraceIdStr):
  def value: String = toTraceIdStr

object TraceId:
  def fromString(s: String, location: ErrorLocation = ErrorLocation.requestField(FieldName.TraceId)): Either[List[ValidationError], TraceId] =
    s.refineEither[TraceIdConstraint]
      .left
      .map(_ => List(ValidationError(location, FieldProblem.WrongFormat(ValueFormat.TraceId))))
      .map(TraceId(_))

  // JSON codecs (companion object placement ensures implicit scope)
  given JsonEncoder[TraceId] = JsonEncoder[String].contramap(_.value)
  given JsonDecoder[TraceId] = JsonDecoder[String].mapOrFail(s =>
    TraceId.fromString(s).left.map(_.map(ValidationError.describe).mkString(", ")))

/** The trace identifier of work that ran under no span.
  *
  * Lives here rather than in the server module because `WireError` carries a
  * trace and is in the shared module.
  */
object TelemetryPlaceholders:
  /** All zeros is the W3C Trace Context "invalid" trace identifier, so it is the
    * one value a collector will never issue.
    *
    * It is also what OpenTelemetry's own invalid span context reports, so
    * reading the trace outside any span yields this value without a branch
    * written to produce it. A request always has a span, so this marks work that
    * belongs to no request: a startup task, the workspace reaper's sweep.
    */
  val UnlinkedTrace: TraceId = TraceId("00000000000000000000000000000000")

// CSS hex colour (#RRGGBB). Used by PaletteData and ColorAssigner in the app
// module for Vega-Lite chart curve colour assignment. Never serialized to the
// wire — .value extraction happens only at the Vega-Lite JSON edge.
// Single concept, no second hex-colour kind to distinguish → bare opaque per ADR-018.
type HexColorStr = String :| Match["^#[0-9a-fA-F]{6}$"]

object HexColor:
  opaque type HexColor = HexColorStr

  object HexColor:
    /** Construct from an already-refined HexColorStr (Iron proof required). */
    def apply(s: HexColorStr): HexColor = s

  extension (c: HexColor)
    /** Extract the refined `#rrggbb` string — only at the Vega-Lite JSON edge. */
    def value: HexColorStr = c
