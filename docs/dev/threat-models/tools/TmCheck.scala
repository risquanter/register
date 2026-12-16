// Decodes CycloneDX 2.0 threat-model documents into typed values and checks them: the
// references inside one document, the layout the models follow, the files a control cites
// as evidence, and the links between two documents. It prints the zones each flow crosses,
// and one warning for each control that only a link to another document puts to use.
//
// The classes are transcribed from the CycloneDX 2.0 schema, branch 2.0-dev of
// CycloneDX/specification, at commit 2da6fa4a32a2 of 2026-11-16. Each class refuses a field
// it does not declare, and each enum lists only the values the models use.

import java.io.IOException
import java.nio.charset.StandardCharsets
import java.nio.file.{Files, Path}
import java.security.MessageDigest
import java.util.UUID
import java.util.regex.Pattern

import zio.Chunk
import zio.json.*
import zio.json.ast.Json

/** The identifier of a referable object. The schema reserves the prefix for links between documents. */
final case class RefId(value: String)
object RefId:
  val BomLinkPrefix = "urn:cdx:" // fixed by the schema's refIdType pattern
  val Field         = "refId"    // the key the schema declares an identifier under
  def parse(text: String): Either[String, RefId] =
    Either.cond(text.nonEmpty && !text.startsWith(BomLinkPrefix), RefId(text), s"not a refId: '$text'")
  given JsonDecoder[RefId] = JsonDecoder[String].mapOrFail(parse)

/** A reference to an object of the same document by its [[RefId]]. */
final case class Ref(value: String)
object Ref:
  given JsonDecoder[Ref] = JsonDecoder[RefId].map(id => Ref(id.value))

/** The serial number of a document: the schema's "urn:uuid:" followed by a UUID. */
final case class SerialNumber(uuid: UUID)
object SerialNumber:
  val Prefix = "urn:uuid:" // fixed by the schema's serialNumber pattern

  /** The UUID a text spells in the lower-case form with hyphens, and no other form.
    * {{{ "3e671687-395b-41f5-a30f-a58921a69b79" is read, "3E671687-…" and "1-1-1-1-1" are not }}}
    */
  def uuidOf(digits: String): Option[UUID] =
    try Some(UUID.fromString(digits)).filter(_.toString == digits)
    catch case _: IllegalArgumentException => None

  def parse(text: String): Either[String, SerialNumber] =
    Some(text).filter(_.startsWith(Prefix)).flatMap(found => uuidOf(found.drop(Prefix.length)))
      .map(SerialNumber(_)).toRight(s"not a serial number: '$text'")
  given JsonDecoder[SerialNumber] = JsonDecoder[String].mapOrFail(parse)

/** The version of a document, which the schema bounds to 1 and above. */
final case class DocumentVersion(value: Int)
object DocumentVersion:
  val First = 1 // the schema's minimum for `version`
  def parse(value: Int): Either[String, DocumentVersion] =
    Either.cond(value >= First, DocumentVersion(value), s"not a document version of $First or above: $value")
  given JsonDecoder[DocumentVersion] = JsonDecoder[Int].mapOrFail(parse)

/** A link into another document: the document, its version, and one object of it or none.
  * {{{ urn:cdx:3e671687-395b-41f5-a30f-a58921a69b79/3#C26  names object C26 of version 3 }}}
  */
final case class BomLink(serial: SerialNumber, version: DocumentVersion, element: Option[RefId])
object BomLink:
  val VersionSeparator = '/' // fixed by the BOM-Link form, between the serial number and the version
  val ElementSeparator = '#' // fixed by the BOM-Link form, before the object's identifier

  def render(link: BomLink): String =
    s"${RefId.BomLinkPrefix}${link.serial.uuid}$VersionSeparator${link.version.value}" +
      link.element.fold("")(id => s"$ElementSeparator${id.value}")

  def parse(text: String): Either[String, BomLink] =
    val refusal                   = s"not a BOM-Link: '$text'"
    val (document, fragment)      = text.drop(RefId.BomLinkPrefix.length).span(_ != ElementSeparator)
    val (serialText, versionText) = document.span(_ != VersionSeparator)
    val versionDigits             = versionText.drop(1)
    for
      _       <- Either.cond(text.startsWith(RefId.BomLinkPrefix), (), refusal)
      serial  <- SerialNumber.uuidOf(serialText).map(SerialNumber(_)).toRight(refusal)
      number  <- versionDigits.toIntOption.filter(_.toString == versionDigits).toRight(refusal)
      version <- DocumentVersion.parse(number).left.map(_ => refusal)
      element <- Some(fragment.drop(1)).filter(_ => fragment.nonEmpty) match
                   case Some(identifier) => RefId.parse(identifier).map(Some(_)).left.map(_ => refusal)
                   case None             => Right(None)
    yield BomLink(serial, version, element)

enum HashAlgorithm:
  case Sha256
object HashAlgorithm:
  /** The schema's spelling in its hashAlgorithm enum, which is also the Java runtime's name. */
  val Sha256Spelling = "SHA-256"
  given JsonDecoder[HashAlgorithm] = JsonDecoder[String].mapOrFail: text =>
    Either.cond(text == Sha256Spelling, HashAlgorithm.Sha256, s"'$text' is not $Sha256Spelling")

/** A SHA-256 hash as 64 lower-case hexadecimal digits. */
final case class Sha256(hex: String)
object Sha256:
  val HexDigits = 64 // 256 bits at four bits a digit
  private def isLowerHex(digit: Char): Boolean = ('0' to '9').contains(digit) || ('a' to 'f').contains(digit)
  def parse(text: String): Either[String, Sha256] =
    Either.cond(text.length == HexDigits && text.forall(isLowerHex), Sha256(text), s"not a SHA-256 hash: '$text'")
  def of(bytes: Array[Byte]): Sha256 =
    Sha256(MessageDigest.getInstance(HashAlgorithm.Sha256Spelling).digest(bytes).map(byte => f"$byte%02x").mkString)
  given JsonDecoder[Sha256] = JsonDecoder[String].mapOrFail(parse)

@jsonNoExtraFields final case class Hash(alg: HashAlgorithm, content: Sha256) derives JsonDecoder

/** Decodes an enum whose schema spelling is its case name in lower case with hyphens.
  * {{{ InformationDisclosure  is read from  "information-disclosure" }}}
  */
def schemaEnumDecoder[E](cases: Array[E]): JsonDecoder[E] =
  def spelling(value: E): String =
    value.toString.replaceAll("([a-z])([A-Z])", "$1-$2").toLowerCase
  JsonDecoder[String].mapOrFail: text =>
    cases.find(spelling(_) == text).toRight(s"'$text' is not one of ${cases.map(spelling).mkString(", ")}")

enum AssetType:
  case Process, Service, Resource, Infrastructure, Container, Gateway
object AssetType:
  given JsonDecoder[AssetType] = schemaEnumDecoder(values)

enum ZoneType:
  case Trust, Network, Process
object ZoneType:
  given JsonDecoder[ZoneType] = schemaEnumDecoder(values)

enum FlowType:
  case Data, Control, Event
object FlowType:
  given JsonDecoder[FlowType] = schemaEnumDecoder(values)

enum ControlStatus:
  case Recommended, Implemented, Verified
object ControlStatus:
  given JsonDecoder[ControlStatus] = schemaEnumDecoder(values)

enum StrideCategory:
  case Spoofing, Tampering, Repudiation, InformationDisclosure, DenialOfService, ElevationOfPrivilege
object StrideCategory:
  given JsonDecoder[StrideCategory] = schemaEnumDecoder(values)

enum Validity:
  case Invalid, Unknown, Unverified, Verified
object Validity:
  given JsonDecoder[Validity] = schemaEnumDecoder(values)

enum AccessLevel:
  case None, External, Internal, Privileged, Physical
object AccessLevel:
  given JsonDecoder[AccessLevel] = schemaEnumDecoder(values)

enum Intent:
  case Accidental, Opportunistic, Targeted, Persistent
object Intent:
  given JsonDecoder[Intent] = schemaEnumDecoder(values)

enum ReferenceType:
  case Documentation, Vcs, TestReport, ThreatModel
object ReferenceType:
  given JsonDecoder[ReferenceType] = schemaEnumDecoder(values)

enum ResponseStrategy:
  case Reduce, Accept, Share, Avoid
object ResponseStrategy:
  given JsonDecoder[ResponseStrategy] = schemaEnumDecoder(values)

enum LikelihoodLevel:
  case VeryLow, Low, Medium, High, VeryHigh, Certain
object LikelihoodLevel:
  given JsonDecoder[LikelihoodLevel] = schemaEnumDecoder(values)

enum ImpactLevel:
  case Negligible, Low, Moderate, Major, Catastrophic
object ImpactLevel:
  given JsonDecoder[ImpactLevel] = schemaEnumDecoder(values)

/** What an external reference names: a file of this repository, or an object of another document. */
enum ReferenceTarget:
  case RepositoryPath(path: String) // a path, compared with the file system and refined no further
  case Link(link: BomLink)
object ReferenceTarget:
  given JsonDecoder[ReferenceTarget] = JsonDecoder[String].mapOrFail: text =>
    if text.startsWith(RefId.BomLinkPrefix) then BomLink.parse(text).map(Link(_)) else Right(RepositoryPath(text))

@jsonNoExtraFields final case class Property(name: String, value: String) derives JsonDecoder
@jsonNoExtraFields final case class ExternalReference(
  `type`: ReferenceType,
  @jsonField("url") target: ReferenceTarget,
  comment: Option[String], // free text of the schema
  hashes: Option[List[Hash]]
) derives JsonDecoder

/** A share that a control removes: at least 0 and below 1. */
final case class Share(value: Double)
object Share:
  val Least = 0.0 // a control that removes nothing
  val Bound = 1.0 // a control that removed everything would be one that cannot fail (ADR-034)
  def parse(value: Double): Either[String, Share] =
    Either.cond(value >= Least && value < Bound, Share(value), s"not a share of at least $Least and below $Bound: $value")
  given JsonDecoder[Share] = JsonDecoder[Double].mapOrFail(parse)

@jsonNoExtraFields final case class Effectiveness(percentage: Share) derives JsonDecoder

/** The kinds of object that carry properties. */
enum PropertyOwner:
  case Boundary, Flow, Threat, ThreatScenario, Control, Response

/** The properties this project writes, each with its name in the document. */
enum RuledProperty(val spelling: String):
  case Admits           extends RuledProperty("risquanter:admits")
  case IngressPoint     extends RuledProperty("risquanter:ingress-point")
  case SecurityProperty extends RuledProperty("risquanter:security-property")
  case Prerequisite     extends RuledProperty("risquanter:prerequisite")
  case ControlActs      extends RuledProperty("risquanter:control-acts")
  case LossReduction    extends RuledProperty("risquanter:mitigation:loss-reduction")
object RuledProperty:
  /** The kinds of object a property may be written on. */
  def owners(property: RuledProperty): Set[PropertyOwner] = property match
    case Admits           => Set(PropertyOwner.Boundary)
    case IngressPoint     => Set(PropertyOwner.Flow)
    case SecurityProperty => Set(PropertyOwner.Threat)
    case Prerequisite     => Set(PropertyOwner.ThreatScenario)
    case ControlActs      => Set(PropertyOwner.Control)
    case LossReduction    => Set(PropertyOwner.Control, PropertyOwner.Response)

@jsonNoExtraFields final case class Interface(
  name: String, `type`: String, description: Option[String], protocol: Option[String],
  authentication: Option[List[String]], operations: Option[List[String]]
) derives JsonDecoder
@jsonNoExtraFields final case class Asset(
  refId: RefId, name: String, `type`: AssetType, description: Option[String],
  zone: Option[Ref], interfaces: Option[List[Interface]],
  externalReferences: Option[List[ExternalReference]]
) derives JsonDecoder
@jsonNoExtraFields final case class DataStore(
  refId: RefId, name: String, `type`: String, description: Option[String],
  zone: Option[Ref], dataSets: Option[List[Ref]]
) derives JsonDecoder
@jsonNoExtraFields final case class Placement(dataStore: Ref, encrypted: Option[Boolean]) derives JsonDecoder
@jsonNoExtraFields final case class DataSet(
  refId: RefId, name: String, description: String, placements: Option[List[Placement]]
) derives JsonDecoder
@jsonNoExtraFields final case class Zone(
  refId: RefId, name: String, `type`: ZoneType, description: Option[String], parent: Option[Ref]
) derives JsonDecoder
@jsonNoExtraFields final case class CrossingRequirements(
  authentication: Option[List[String]], authorization: Option[List[String]],
  dataValidation: Option[Boolean], logging: Option[Boolean],
  rateLimit: Option[String], protocols: Option[List[String]]
) derives JsonDecoder
@jsonNoExtraFields final case class Boundary(
  refId: RefId, name: Option[String], `type`: Option[String], zones: List[Ref],
  crossingRequirements: Option[CrossingRequirements], properties: Option[List[Property]]
) derives JsonDecoder
@jsonNoExtraFields final case class Flow(
  refId: RefId, name: String, `type`: FlowType, description: Option[String],
  source: Ref, destination: Ref, encrypted: Option[Boolean],
  protocols: Option[List[String]], authentication: Option[List[String]],
  properties: Option[List[Property]]
) derives JsonDecoder
/** `party` is kept as undecoded JSON: nothing here reads a field of it. */
@jsonNoExtraFields final case class Actor(
  refId: RefId, party: Json, description: Option[String], zone: Option[Ref]
) derives JsonDecoder
@jsonNoExtraFields final case class Assumption(
  refId: Option[RefId], description: String, relatedAssets: Option[List[Ref]],
  validity: Option[Validity], validationMethod: Option[String]
) derives JsonDecoder
/** The kind of diagram, which the schema wraps in an object: `{ "type": "data-flow" }`. */
@jsonNoExtraFields final case class VisualizationType(`type`: String) derives JsonDecoder
@jsonNoExtraFields final case class Visualization(
  refId: Option[RefId], name: String, `type`: VisualizationType, url: Option[String],
  elements: Option[List[Ref]]
) derives JsonDecoder
@jsonNoExtraFields final case class Blueprint(
  refId: Option[RefId], name: String, description: Option[String],
  modelTypes: List[String],
  assets: List[Asset], dataStores: List[DataStore], dataSets: List[DataSet],
  zones: List[Zone], boundaries: List[Boundary], flows: List[Flow],
  actors: List[Actor], assumptions: List[Assumption], visualizations: List[Visualization]
) derives JsonDecoder

@jsonNoExtraFields final case class ThreatCategory(taxonomy: String, category: StrideCategory) derives JsonDecoder
/** A threat names no control: a control answers it through a response or defines a boundary. */
@jsonNoExtraFields final case class Threat(
  refId: RefId, name: String, description: Option[String],
  categories: List[ThreatCategory], affects: List[Ref],
  externalReferences: Option[List[ExternalReference]], properties: Option[List[Property]]
) derives JsonDecoder
@jsonNoExtraFields final case class ThreatScenario(
  refId: RefId, name: String, description: Option[String], threats: List[Ref],
  actor: Option[Ref], intent: Option[Intent], accessLevel: Option[AccessLevel],
  affects: Option[List[Ref]], damageScenarios: Option[List[Ref]],
  properties: Option[List[Property]]
) derives JsonDecoder
@jsonNoExtraFields final case class AttackPathStep(
  description: String, source: Option[Ref], destination: Option[Ref],
  boundaryCrossed: Option[Ref], mitigations: Option[List[Ref]]
) derives JsonDecoder
@jsonNoExtraFields final case class AttackPath(
  refId: RefId, name: String, description: Option[String], actor: Option[Ref],
  steps: List[AttackPathStep], realizes: Option[List[Ref]]
) derives JsonDecoder
/** The controls that define one boundary of the blueprint. */
@jsonNoExtraFields final case class TrustBoundary(refId: RefId, boundary: Ref, controlsAtBoundary: List[Ref])
    derives JsonDecoder
@jsonNoExtraFields final case class Threats(
  methodologies: List[String], threats: List[Threat],
  threatScenarios: List[ThreatScenario], attackPaths: List[AttackPath],
  trustBoundaries: List[TrustBoundary]
) derives JsonDecoder

@jsonNoExtraFields final case class Control(
  refId: RefId, name: String, description: Option[String],
  status: Option[ControlStatus], appliesTo: Option[List[Ref]],
  effectiveness: Option[Effectiveness],
  externalReferences: Option[List[ExternalReference]], properties: Option[List[Property]]
) derives JsonDecoder

@jsonNoExtraFields final case class EstimateRange(
  minimum: Option[Double], mostLikely: Option[Double], maximum: Option[Double]
) derives JsonDecoder
/** `currency` is an ISO 4217 code. */
@jsonNoExtraFields final case class ImpactQuantification(
  currency: Option[String], financialLossRange: Option[EstimateRange]
) derives JsonDecoder
@jsonNoExtraFields final case class Impact(
  level: ImpactLevel, quantification: Option[ImpactQuantification], description: Option[String]
) derives JsonDecoder
/** The schema bounds `probability` to 0 to 1, and takes `timeframe` as an ISO 8601 duration such as "P1Y". */
@jsonNoExtraFields final case class Likelihood(
  level: LikelihoodLevel, probability: Double, timeframe: String, rationale: Option[String]
) derives JsonDecoder
/** A rating states a likelihood and no loss: the loss is on the damage scenario. */
@jsonNoExtraFields final case class Rating(likelihood: Likelihood, rationale: Option[String]) derives JsonDecoder
@jsonNoExtraFields final case class RiskResponse(
  refId: RefId, strategy: ResponseStrategy, description: Option[String],
  controls: Option[List[Ref]], status: Option[ControlStatus],
  effectiveness: Option[Effectiveness],
  externalReferences: Option[List[ExternalReference]], properties: Option[List[Property]]
) derives JsonDecoder
/** A risk states its rating before any control, and none after one. */
@jsonNoExtraFields final case class Risk(
  refId: RefId, name: String, statement: String, description: Option[String],
  relatedThreats: List[Ref], relatedDamageScenarios: List[Ref],
  inherentRisk: Rating, responses: Option[List[RiskResponse]]
) derives JsonDecoder
@jsonNoExtraFields final case class DamageScenario(
  refId: RefId, name: String, description: Option[String],
  affects: Option[List[Ref]], impacts: List[Impact]
) derives JsonDecoder
@jsonNoExtraFields final case class Risks(risks: List[Risk], damageScenarios: List[DamageScenario])
    derives JsonDecoder

/** `specFormat` is fixed by the schema to "CycloneDX". */
@jsonNoExtraFields final case class Document(
  specFormat: String, specVersion: String,
  serialNumber: SerialNumber, version: DocumentVersion,
  blueprints: List[Blueprint], threats: Threats, controls: List[Control], risks: Risks
) derives JsonDecoder

/** The rules a model is checked against, one case per rule. */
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
object Warning:
  val Label = "warning" // the word a warning line carries where a defect line carries its rule

/** A document as read from disk: its path, its bytes, its JSON and its decoded form. */
final case class Loaded(path: String, bytes: Array[Byte], json: Json, document: Document)

def decode(text: String): Either[String, Document] = text.fromJson[Document]

def load(path: String, bytes: Array[Byte]): Either[String, Loaded] =
  val text = String(bytes, StandardCharsets.UTF_8)
  for
    json     <- text.fromJson[Json]
    document <- decode(text)
  yield Loaded(path, bytes, json, document)

/** Every response of the document. */
private def responsesOf(document: Document): List[RiskResponse] =
  document.risks.risks.flatMap(_.responses.toList.flatten)

/** Every `refId` the document declares, each with the path of the object that declares it. */
private def declaredRefIds(document: Document): List[(String, RefId)] =
  val inBlueprints = document.blueprints.zipWithIndex.flatMap: (blueprint, index) =>
    val at = s"blueprints[$index]"
    blueprint.refId.map(at -> _).toList ++
      blueprint.assets.map(x => s"$at.assets" -> x.refId) ++
      blueprint.dataStores.map(x => s"$at.dataStores" -> x.refId) ++
      blueprint.dataSets.map(x => s"$at.dataSets" -> x.refId) ++
      blueprint.zones.map(x => s"$at.zones" -> x.refId) ++
      blueprint.boundaries.map(x => s"$at.boundaries" -> x.refId) ++
      blueprint.flows.map(x => s"$at.flows" -> x.refId) ++
      blueprint.actors.map(x => s"$at.actors" -> x.refId) ++
      blueprint.assumptions.flatMap(_.refId).map(s"$at.assumptions" -> _) ++
      blueprint.visualizations.flatMap(_.refId).map(s"$at.visualizations" -> _)
  inBlueprints ++
    document.threats.threats.map(x => "threats.threats" -> x.refId) ++
    document.threats.threatScenarios.map(x => "threats.threatScenarios" -> x.refId) ++
    document.threats.attackPaths.map(x => "threats.attackPaths" -> x.refId) ++
    document.threats.trustBoundaries.map(x => "threats.trustBoundaries" -> x.refId) ++
    document.controls.map(x => "controls" -> x.refId) ++
    document.risks.risks.map(x => "risks.risks" -> x.refId) ++
    responsesOf(document).map(x => "risks.risks.responses" -> x.refId) ++
    document.risks.damageScenarios.map(x => "risks.damageScenarios" -> x.refId)

def duplicateRefIds(document: Document): List[Defect] =
  declaredRefIds(document).groupMap(_._2)(_._1).toList.sortBy(_._1.value).collect:
    case (id, paths) if paths.size > 1 =>
      Defect(Rule.DuplicateRefId, id.value, s"declared ${paths.size} times: ${paths.mkString(", ")}")

/** Every reference the document makes, each with the path of the field that makes it. */
private def madeRefs(document: Document): List[(String, Ref)] =
  def all(path: String, refs: Option[List[Ref]]): List[(String, Ref)] = refs.toList.flatten.map(path -> _)
  def one(path: String, ref: Option[Ref]): List[(String, Ref)] = ref.toList.map(path -> _)
  val inBlueprints = document.blueprints.flatMap: blueprint =>
    blueprint.assets.flatMap(x => one(s"${x.refId.value}.zone", x.zone)) ++
      blueprint.dataStores.flatMap(x =>
        one(s"${x.refId.value}.zone", x.zone) ++ all(s"${x.refId.value}.dataSets", x.dataSets)
      ) ++
      blueprint.dataSets.flatMap(x =>
        x.placements.toList.flatten.map(p => s"${x.refId.value}.placements.dataStore" -> p.dataStore)
      ) ++
      blueprint.zones.flatMap(x => one(s"${x.refId.value}.parent", x.parent)) ++
      blueprint.boundaries.flatMap(x => x.zones.map(s"${x.refId.value}.zones" -> _)) ++
      blueprint.flows.flatMap(x =>
        List(s"${x.refId.value}.source" -> x.source, s"${x.refId.value}.destination" -> x.destination)
      ) ++
      blueprint.actors.flatMap(x => one(s"${x.refId.value}.zone", x.zone)) ++
      blueprint.assumptions.flatMap(x => all("assumptions.relatedAssets", x.relatedAssets)) ++
      blueprint.visualizations.flatMap(x => all(s"${x.name}.elements", x.elements))
  val inThreats =
    document.threats.threats.flatMap(x => x.affects.map(s"${x.refId.value}.affects" -> _)) ++
      document.threats.threatScenarios.flatMap(x =>
        x.threats.map(s"${x.refId.value}.threats" -> _) ++
          one(s"${x.refId.value}.actor", x.actor) ++
          all(s"${x.refId.value}.affects", x.affects) ++
          all(s"${x.refId.value}.damageScenarios", x.damageScenarios)
      ) ++
      document.threats.attackPaths.flatMap(x =>
        one(s"${x.refId.value}.actor", x.actor) ++
          all(s"${x.refId.value}.realizes", x.realizes) ++
          x.steps.flatMap(step =>
            one(s"${x.refId.value}.steps.source", step.source) ++
              one(s"${x.refId.value}.steps.destination", step.destination) ++
              one(s"${x.refId.value}.steps.boundaryCrossed", step.boundaryCrossed) ++
              all(s"${x.refId.value}.steps.mitigations", step.mitigations)
          )
      ) ++
      document.threats.trustBoundaries.flatMap(x =>
        (s"${x.refId.value}.boundary" -> x.boundary) ::
          x.controlsAtBoundary.map(s"${x.refId.value}.controlsAtBoundary" -> _)
      )
  val inControls = document.controls.flatMap(x => all(s"${x.refId.value}.appliesTo", x.appliesTo))
  val inRisks =
    document.risks.risks.flatMap(x =>
      x.relatedThreats.map(s"${x.refId.value}.relatedThreats" -> _) ++
        x.relatedDamageScenarios.map(s"${x.refId.value}.relatedDamageScenarios" -> _) ++
        x.responses.toList.flatten.flatMap(r => all(s"${r.refId.value}.controls", r.controls))
    ) ++ document.risks.damageScenarios.flatMap(x => all(s"${x.refId.value}.affects", x.affects))
  inBlueprints ++ inThreats ++ inControls ++ inRisks

def unresolvedRefs(document: Document): List[Defect] =
  val declared = declaredRefIds(document).map(_._2.value).toSet
  madeRefs(document).collect:
    case (path, ref) if !declared(ref.value) => Defect(Rule.UnresolvedRef, path, s"names no object: ${ref.value}")

/** The two parts of a risk a control can reduce. */
private enum EffectKind:
  case Likelihood, Loss

/** The effects an object states itself: a likelihood share in `effectiveness`, a loss share in a property. */
private def effectsOf(effectiveness: Option[Effectiveness], properties: Option[List[Property]]): Set[EffectKind] =
  effectiveness.map(_ => EffectKind.Likelihood).toSet ++
    properties.toList.flatten.find(_.name == RuledProperty.LossReduction.spelling).map(_ => EffectKind.Loss)

/** Only ruled properties: each name is ruled, sits on an object its rule allows, and a loss share is a share. */
private def unruledProperties(document: Document): List[Defect] =
  def of(at: RefId, owner: PropertyOwner, properties: Option[List[Property]]) =
    properties.toList.flatten.map(property => (at.value, owner, property))
  val written =
    document.blueprints.flatMap(blueprint =>
      blueprint.boundaries.flatMap(x => of(x.refId, PropertyOwner.Boundary, x.properties)) ++
        blueprint.flows.flatMap(x => of(x.refId, PropertyOwner.Flow, x.properties))
    ) ++
      document.threats.threats.flatMap(x => of(x.refId, PropertyOwner.Threat, x.properties)) ++
      document.threats.threatScenarios.flatMap(x => of(x.refId, PropertyOwner.ThreatScenario, x.properties)) ++
      document.controls.flatMap(x => of(x.refId, PropertyOwner.Control, x.properties)) ++
      responsesOf(document).flatMap(x => of(x.refId, PropertyOwner.Response, x.properties))
  written.flatMap: (at, owner, property) =>
    def defect(detail: String) = Defect(Rule.UnruledProperty, at, s"'${property.name}' $detail")
    RuledProperty.values.find(_.spelling == property.name) match
      case None                                                 => Some(defect("is not a ruled property"))
      case Some(ruled) if !RuledProperty.owners(ruled)(owner)   => Some(defect(s"is not written on a $owner"))
      case Some(RuledProperty.LossReduction)
          if property.value.toDoubleOption.flatMap(Share.parse(_).toOption).isEmpty =>
        Some(defect(s"holds '${property.value}', which is not a share"))
      case Some(_)                                              => None

/** One risk per scenario: a risk names one threat scenario, and a scenario is named by one risk. */
private def riskPerScenario(document: Document): List[Defect] =
  val scenarios = document.threats.threatScenarios.map(_.refId.value)
  val risks     = document.risks.risks
  val perRisk = risks.flatMap: risk =>
    risk.relatedThreats.map(_.value) match
      case List(one) if scenarios.contains(one) => None
      case List(one) => Some(Defect(Rule.RiskPerScenario, risk.refId.value, s"names $one, which is no threat scenario"))
      case other     => Some(Defect(Rule.RiskPerScenario, risk.refId.value, s"names ${other.size} scenarios"))
  val perScenario = scenarios.flatMap: scenario =>
    val naming = risks.count(_.relatedThreats.exists(_.value == scenario))
    Option.when(naming != 1)(Defect(Rule.RiskPerScenario, scenario, s"is named by $naming risks"))
  perRisk ++ perScenario

/** The scenarios of each threat, by the threat's identifier. */
private def scenariosByThreat(document: Document): List[(String, List[ThreatScenario])] =
  document.threats.threats.map: threat =>
    threat.refId.value -> document.threats.threatScenarios.filter(_.threats.exists(_.value == threat.refId.value))

/** One scenario per element: two scenarios of one threat share no element. */
private def scenarioPerElement(document: Document): List[Defect] =
  scenariosByThreat(document).flatMap: (threat, scenarios) =>
    val uses = scenarios.flatMap(scenario => scenario.affects.toList.flatten.map(_.value).distinct.map(_ -> scenario.refId.value))
    uses.groupMap(_._1)(_._2).toList.sortBy(_._1).collect:
      case (element, sharing) if sharing.size > 1 =>
        Defect(Rule.ScenarioPerElement, threat, s"scenarios ${sharing.mkString(", ")} share the element $element")

/** A threat's elements follow its scenarios: its `affects` is the union of theirs. */
private def threatAffects(document: Document): List[Defect] =
  val affectsOf = document.threats.threats.map(threat => threat.refId.value -> threat.affects.map(_.value).toSet).toMap
  scenariosByThreat(document).flatMap: (threat, scenarios) =>
    val own       = affectsOf(threat)
    val scenarios_ = scenarios.flatMap(_.affects.toList.flatten.map(_.value)).toSet
    Option.when(own != scenarios_):
      Defect(
        Rule.ThreatAffects, threat,
        s"affects ${own.toList.sorted.mkString(", ")}, and its scenarios affect ${scenarios_.toList.sorted.mkString(", ")}"
      )

/** One loss per risk: a risk names one damage scenario, which holds one impact with a loss range and a currency. */
private def lossPerRisk(document: Document): List[Defect] =
  def statesLoss(impact: Impact): Boolean = impact.quantification.exists: quantification =>
    quantification.currency.isDefined &&
      quantification.financialLossRange.exists(range => range.minimum.isDefined && range.maximum.isDefined)
  document.risks.risks.flatMap: risk =>
    def defect(detail: String) = Defect(Rule.LossPerRisk, risk.refId.value, detail)
    risk.relatedDamageScenarios match
      case List(named) =>
        // A name that resolves to no damage scenario is reported by the reference check.
        document.risks.damageScenarios.find(_.refId.value == named.value).flatMap: scenario =>
          scenario.impacts match
            case List(impact) if statesLoss(impact) => None
            case List(_) => Some(defect(s"the impact of ${named.value} states no loss range with a currency"))
            case impacts => Some(defect(s"${named.value} holds ${impacts.size} impacts"))
      case other => Some(defect(s"names ${other.size} damage scenarios"))

/** The controls of the document by identifier. */
private def controlsById(document: Document): Map[String, Control] =
  document.controls.map(control => control.refId.value -> control).toMap

/** A response is complete: `reduce` and `share` name a control and state an effect, `accept` does neither. */
private def responseComplete(document: Document): List[Defect] =
  val controls = controlsById(document)
  responsesOf(document).flatMap: response =>
    def defect(detail: String) = Defect(Rule.ResponseComplete, response.refId.value, detail)
    val named  = response.controls.toList.flatten
    val stated = effectsOf(response.effectiveness, response.properties) ++
      named.flatMap(ref => controls.get(ref.value)).flatMap(control => effectsOf(control.effectiveness, control.properties))
    response.strategy match
      case ResponseStrategy.Reduce | ResponseStrategy.Share =>
        Option.when(named.isEmpty)(defect(s"is a ${response.strategy} response and names no control")).toList ++
          Option.when(stated.isEmpty)(defect(s"is a ${response.strategy} response and states no effect"))
      case ResponseStrategy.Accept =>
        Option.when(named.nonEmpty)(defect("is an Accept response and names a control")).toList ++
          Option.when(stated.nonEmpty)(defect("is an Accept response and states an effect"))
      case ResponseStrategy.Avoid => Nil

/** An effect is stated once: a response states no kind of effect that one of its controls states itself. */
private def effectStatedOnce(document: Document): List[Defect] =
  val controls = controlsById(document)
  for
    response <- responsesOf(document)
    own       = effectsOf(response.effectiveness, response.properties)
    ref      <- response.controls.toList.flatten
    control  <- controls.get(ref.value).toList
    kind     <- effectsOf(control.effectiveness, control.properties).intersect(own).toList
  yield Defect(
    Rule.EffectStatedOnce, response.refId.value,
    s"states a $kind effect, and its control ${control.refId.value} states one of its own"
  )

/** The controls that define a boundary. */
private def boundaryControls(document: Document): Set[String] =
  document.threats.trustBoundaries.flatMap(_.controlsAtBoundary.map(_.value)).toSet

/** Boundary or response: a control that defines a boundary is in no response. */
private def boundaryOrResponse(document: Document): List[Defect] =
  val atBoundary = boundaryControls(document)
  for
    response <- responsesOf(document)
    ref      <- response.controls.toList.flatten
    if atBoundary(ref.value)
  yield Defect(Rule.BoundaryOrResponse, response.refId.value, s"names ${ref.value}, which defines a trust boundary")

/** The link of a reference, where it names an object of another document or the document itself. */
private def linkOf(reference: ExternalReference): Option[BomLink] = reference.target match
  case ReferenceTarget.Link(link)        => Some(link)
  case ReferenceTarget.RepositoryPath(_) => None

/** The controls that a response or a trust boundary of the document names. */
private def namedControls(document: Document): Set[String] =
  responsesOf(document).flatMap(_.controls.toList.flatten.map(_.value)).toSet ++ boundaryControls(document)

/** The links of a control to an object of another document. */
private def objectLinks(control: Control): List[BomLink] =
  control.externalReferences.toList.flatten.flatMap(linkOf).filter(_.element.isDefined)

/** No unused control: a response or a trust boundary names it, or it links to a risk of another document. */
private def unusedControls(document: Document): List[Defect] =
  val named = namedControls(document)
  document.controls.collect:
    case control if !named(control.refId.value) && objectLinks(control).isEmpty =>
      Defect(Rule.UnusedControl, control.refId.value, "is named by no response and no trust boundary, and links to no risk")

def layoutDefects(document: Document): List[Defect] =
  unruledProperties(document) ++ riskPerScenario(document) ++ scenarioPerElement(document) ++
    threatAffects(document) ++ lossPerRisk(document) ++ responseComplete(document) ++
    effectStatedOnce(document) ++ boundaryOrResponse(document) ++ unusedControls(document)

/** The controls that no response and no trust boundary names, and that link to a risk of another document. */
def layoutWarnings(document: Document): List[Warning] =
  val named = namedControls(document)
  for
    control <- document.controls
    if !named(control.refId.value)
    links = objectLinks(control)
    if links.nonEmpty
  yield Warning(
    control.refId.value,
    s"is named by no response and no trust boundary, and links to ${links.map(BomLink.render).mkString(", ")}"
  )

/** Every external reference of the document, each with the identifier of the object that holds it. */
private def references(document: Document): List[(String, ExternalReference)] =
  def of(at: RefId, held: Option[List[ExternalReference]]) = held.toList.flatten.map(at.value -> _)
  document.blueprints.flatMap(_.assets.flatMap(x => of(x.refId, x.externalReferences))) ++
    document.threats.threats.flatMap(x => of(x.refId, x.externalReferences)) ++
    document.controls.flatMap(x => of(x.refId, x.externalReferences)) ++
    responsesOf(document).flatMap(x => of(x.refId, x.externalReferences))

/** A text with each run of white space as one space, so a quote matches across a line break. */
private def spaced(text: String): String = text.replaceAll("\\s+", " ")

private val QuotedPart = "\"([^\"]+)\"".r // a part of a comment in double quotes, the form a citation is written in
private val TestComment = "Test (\\S+)".r // the form a `test-report` comment names a test in

/** The start of a test's declaration in a BATS file, whose title begins with the test's identifier.
  * {{{ identifier A08 matches the line  @test "A08: workspace keys are masked" { }}}
  */
private def testDeclaration(identifier: String): Pattern =
  Pattern.compile("@test\\s+\"" + Pattern.quote(identifier) + "(?![A-Za-z0-9])")

/** Whether a path can name a file outside the repository: it is absolute, or it steps up a directory. */
private def leavesRepository(path: String): Boolean = path.startsWith("/") || path.split('/').contains("..")

/** The path, quote and test rules for one reference to a file. */
private def fileDefects(at: String, reference: ExternalReference, path: String, fileText: String => Option[String]): List[Defect] =
  Some(path).filterNot(leavesRepository).map(fileText) match
    case None => List(Defect(Rule.PathExists, at, s"$path can name a file outside the repository"))
    case Some(None) => List(Defect(Rule.PathExists, at, s"$path names no file"))
    case Some(Some(text)) =>
      val comment = reference.comment.getOrElse("")
      val quotes = QuotedPart.findAllMatchIn(comment).map(_.group(1)).toList.collect:
        case quote if !spaced(text).contains(spaced(quote)) =>
          Defect(Rule.QuotePresent, at, s"$path does not hold the quote \"$quote\"")
      val test = (reference.`type`, comment) match
        case (ReferenceType.TestReport, TestComment(identifier)) if !testDeclaration(identifier).matcher(text).find() =>
          List(Defect(Rule.TestPresent, at, s"$path holds no test whose title begins with $identifier"))
        case _ => Nil
      quotes ++ test

/** Status follows evidence: `verified` needs a test on each control, `implemented` a file, `recommended` neither. */
private def statusFollowsEvidence(document: Document): List[Defect] =
  val controls = controlsById(document)
  def cites(control: Control, kind: ReferenceType): Boolean =
    control.externalReferences.toList.flatten.exists(_.`type` == kind)
  def check(at: String, status: ControlStatus, answering: List[Control]): List[Defect] =
    def defect(control: Control, detail: String) =
      Defect(Rule.StatusFollowsEvidence, at, s"is ${status.toString.toLowerCase}, and control ${control.refId.value} $detail")
    status match
      case ControlStatus.Verified =>
        answering.filterNot(cites(_, ReferenceType.TestReport)).map(defect(_, "cites no test-report"))
      case ControlStatus.Implemented =>
        answering.filterNot(cites(_, ReferenceType.Vcs)).map(defect(_, "cites no vcs file"))
      case ControlStatus.Recommended =>
        answering.filter(c => cites(c, ReferenceType.Vcs) || cites(c, ReferenceType.TestReport))
          .map(defect(_, "cites a file or a test"))
  val ofResponses = for
    response <- responsesOf(document)
    status   <- response.status.toList
    defect   <- check(response.refId.value, status, response.controls.toList.flatten.flatMap(ref => controls.get(ref.value)))
  yield defect
  val ofControls = for
    control <- document.controls
    status  <- control.status.toList
    defect  <- check(control.refId.value, status, List(control))
  yield defect
  ofResponses ++ ofControls

def evidenceDefects(document: Document, fileText: String => Option[String]): List[Defect] =
  val ofFiles = references(document).flatMap: (at, reference) =>
    reference.target match
      case ReferenceTarget.RepositoryPath(path) => fileDefects(at, reference, path, fileText)
      case ReferenceTarget.Link(_)              => Nil
  ofFiles ++ statusFollowsEvidence(document)

/** Strings by their Unicode code points, the order the hashed form puts an object's keys in. */
private val codePointOrder: Ordering[String] =
  Ordering.by((key: String) => key.codePoints().toArray.toSeq)(using Ordering.Implicits.seqOrdering[Seq, Int])

/** The JSON text that is hashed: object keys in code-point order, no white space outside strings.
  * {{{ {"b": 1, "a": [true, "x y"]}  becomes  {"a":[true,"x y"],"b":1} }}}
  */
def canonical(json: Json): String = json match
  case Json.Obj(fields) =>
    fields.toList.sortBy(_._1)(using codePointOrder)
      .map((key, value) => s"${(Json.Str(key): Json).toJson}:${canonical(value)}").mkString("{", ",", "}")
  case Json.Arr(elements) => elements.map(canonical).mkString("[", ",", "]")
  case leaf               => leaf.toJson

/** The object of a document that declares this `refId`, as written. */
def objectOf(json: Json, id: RefId): Option[Json] =
  def within(values: Iterable[Json]): Option[Json] = values.iterator.flatMap(objectOf(_, id)).nextOption()
  json match
    case found @ Json.Obj(fields) if fields.contains(RefId.Field -> Json.Str(id.value)) => Some(found)
    case Json.Obj(fields)                                                               => within(fields.map(_._2))
    case Json.Arr(elements)                                                             => within(elements)
    case _                                                                              => None

/** What an object link's hash covers: the object, and for a control the responses that name it. */
def hashedObject(model: Loaded, id: RefId): Option[Json] =
  objectOf(model.json, id).map: found =>
    model.document.controls.find(_.refId == id) match
      case Some(_) =>
        val naming = responsesOf(model.document).filter(_.controls.toList.flatten.exists(_.value == id.value))
        Json.Arr(Chunk.single(found) ++ Chunk.fromIterable(naming.sortBy(_.refId.value).flatMap(r => objectOf(model.json, r.refId))))
      case None => found

private def hashOf(json: Json): Sha256 = Sha256.of(canonical(json).getBytes(StandardCharsets.UTF_8))

/** The hash a link into `target` must carry today, or none where the link names no object of it. */
private def currentHash(target: Loaded, link: BomLink): Option[Sha256] = link.element match
  case Some(id) => hashedObject(target, id).map(hashOf)
  case None     => Some(Sha256.of(target.bytes))

private def carries(reference: ExternalReference, hash: Sha256): Boolean =
  reference.hashes.toList.flatten.contains(Hash(HashAlgorithm.Sha256, hash))

private val NameField = "name" // the key the schema holds an object's name under

/** The comment an object link carries: the object's identifier, a space, and its name. */
private def linkComment(target: Loaded, id: RefId): Option[String] =
  objectOf(target.json, id).collect:
    case Json.Obj(fields) => fields.collectFirst { case (NameField, Json.Str(name)) => s"${id.value} $name" }
  .flatten

/** One link of one model: the model, where the link is written, the reference and the link itself. */
private final case class Outgoing(source: Loaded, at: String, reference: ExternalReference, link: BomLink)

private def outgoing(models: List[Loaded]): List[Outgoing] =
  for
    model           <- models
    (at, reference) <- references(model.document)
    link            <- linkOf(reference).toList
  yield Outgoing(model, at, reference, link)

/** The model a link points into. */
private def targetOf(models: List[Loaded], link: BomLink): Option[Loaded] =
  models.find(_.document.serialNumber == link.serial)

/** The link rules that read one link and its target. */
private def perLink(models: List[Loaded]): List[Defect] =
  outgoing(models).flatMap: out =>
    val at = s"${out.source.path} ${out.at}"
    val rendered = BomLink.render(out.link)
    targetOf(models, out.link) match
      case None => List(Defect(Rule.LinkResolves, at, s"$rendered names no loaded document"))
      case Some(target) =>
        val version = Option.when(out.link.version != target.document.version):
          Defect(Rule.LinkVersion, at, s"$rendered says version ${out.link.version.value}, and ${target.path} is at ${target.document.version.value}")
        val hashRule = out.link.element.fold(Rule.DocumentHash)(_ => Rule.ObjectHash)
        val resolved = currentHash(target, out.link) match
          case None => List(Defect(Rule.LinkResolves, at, s"$rendered names no object of ${target.path}"))
          case Some(hash) =>
            Option.when(!carries(out.reference, hash))(Defect(hashRule, at, s"$rendered does not carry the hash ${hash.hex}")).toList
        val comment = for
          id       <- out.link.element.toList
          expected <- linkComment(target, id).toList
          if !out.reference.comment.contains(expected)
        yield Defect(Rule.LinkComment, at, s"the comment of $rendered is not \"$expected\"")
        version.toList ++ resolved ++ comment

/** Links run one way: a document that is linked to holds no link back. */
private def linksOneWay(models: List[Loaded]): List[Defect] =
  val pairs = outgoing(models).flatMap(out => targetOf(models, out.link).map(out.source.path -> _.path)).distinct
  pairs.collect:
    case (source, target) if pairs.contains(target -> source) =>
      Defect(Rule.LinksOneWay, source, s"links to $target, which links back")

/** Identifiers are not reused: a control's in one document only, a threat's with one name. */
private def identifierReused(models: List[Loaded]): List[Defect] =
  val controls = models.flatMap(model => model.document.controls.map(_.refId.value -> model.path))
    .groupMap(_._1)(_._2).toList.sortBy(_._1).collect:
      case (id, paths) if paths.distinct.size > 1 =>
        Defect(Rule.IdentifierReused, id, s"is a control of ${paths.distinct.mkString(" and ")}")
  val threats = models.flatMap(_.document.threats.threats.map(threat => threat.refId.value -> threat.name))
    .groupMap(_._1)(_._2).toList.sortBy(_._1).collect:
      case (id, names) if names.distinct.size > 1 =>
        Defect(Rule.IdentifierReused, id, s"is a threat with the names ${names.distinct.map(n => s"\"$n\"").mkString(" and ")}")
  controls ++ threats

/** Nothing is stated twice: no risk statement occurs in two documents. */
private def statementTwice(models: List[Loaded]): List[Defect] =
  models.flatMap(model => model.document.risks.risks.map(risk => risk.statement -> (model.path, risk.refId.value)))
    .groupMap(_._1)(_._2).toList.collect:
      case (_, uses) if uses.map(_._1).distinct.size > 1 =>
        Defect(Rule.StatementTwice, uses.map((path, risk) => s"$path $risk").mkString(", "), "state the same risk")
    .sortBy(_.at)

def linkDefects(models: List[Loaded]): List[Defect] =
  perLink(models) ++ linksOneWay(models) ++ identifierReused(models) ++ statementTwice(models)

/** The text of a link as it is written in a document, with today's version, comment and hash of its target. */
private def linkText(target: Loaded, link: BomLink, hash: Sha256): String =
  def quoted(text: String): String = (Json.Str(text): Json).toJson
  val current = link.copy(version = target.document.version)
  val comment = link.element.flatMap(linkComment(target, _)).fold("")(text => s""""comment": ${quoted(text)}, """)
  s"""{ "type": "threat-model", "url": ${quoted(BomLink.render(current))}, $comment"hashes": [ { "alg": "${HashAlgorithm.Sha256Spelling}", "content": "${hash.hex}" } ] }"""

/** For one target document: the links into it whose hash still matches, the links whose object changed,
  * and each link's text with today's version and hash, ready to paste.
  */
def linkReport(models: List[Loaded], target: Loaded): List[String] =
  val incoming = outgoing(models).filter(_.link.serial == target.document.serialNumber)
  val judged = incoming.flatMap(out => currentHash(target, out.link).map(hash => (out, hash, carries(out.reference, hash))))
  def named(out: Outgoing): String = s"${out.source.path} ${out.at} -> ${out.link.element.fold("the document")(_.value)}"
  val (unchanged, changed) = judged.partition(_._3)
  List(s"links into ${target.path}, now at version ${target.document.version.value}:") ++
    unchanged.map((out, _, _) => s"  unchanged: ${named(out)}") ++
    changed.map((out, _, _) => s"  changed:   ${named(out)}") ++
    List("link texts to paste:") ++
    judged.map((out, hash, _) => s"  ${named(out)}: ${linkText(target, out.link, hash)}")

/** The models some link into them no longer matches, by version or by hash. */
private def staleTargets(models: List[Loaded]): List[Loaded] =
  models.filter: target =>
    outgoing(models).exists: out =>
      out.link.serial == target.document.serialNumber &&
        (out.link.version != target.document.version || !currentHash(target, out.link).exists(carries(out.reference, _)))

/** Checks the named documents together. `repositoryRoot` is the directory the documents and the files
  * they cite are read under.
  */
@main def tmCheck(repositoryRoot: String, documentPaths: String*): Unit =
  val root = Path.of(repositoryRoot)
  def bytesOf(path: String): Option[Array[Byte]] =
    try Some(Files.readAllBytes(root.resolve(path)))
    catch case _: IOException => None
  def textOf(path: String): Option[String] = bytesOf(path).map(String(_, StandardCharsets.UTF_8))
  val (refusals, models) = documentPaths.toList.partitionMap: path =>
    bytesOf(path).toRight(s"$path: not readable").flatMap(load(path, _).left.map(refusal => s"$path: not decoded: $refusal"))
  (documentPaths.toList, refusals) match
    case (Nil, _) =>
      println("no document named")
      sys.exit(1)
    case (_, Nil) =>
      for
        model         <- models
        (flow, zones) <- crossings(model.document)
      do println(s"${flow.value} crosses ${zones.map(_.value).mkString(", ")}")
      val perDocument = for
        model  <- models
        defect <- duplicateRefIds(model.document) ++ unresolvedRefs(model.document) ++
                    layoutDefects(model.document) ++ evidenceDefects(model.document, textOf)
      yield s"${model.path}: ${defect.rule}: ${defect.at}: ${defect.detail}"
      val betweenDocuments = linkDefects(models).map(defect => s"${defect.rule}: ${defect.at}: ${defect.detail}")
      for
        model   <- models
        warning <- layoutWarnings(model.document)
      do println(s"${model.path}: ${Warning.Label}: ${warning.at}: ${warning.detail}")
      perDocument ++ betweenDocuments match
        case Nil => println("decoded, no defect")
        case defects =>
          defects.foreach(println)
          staleTargets(models).flatMap(linkReport(models, _)).foreach(println)
          sys.exit(1)
    case (_, _) =>
      refusals.foreach(println)
      sys.exit(1)

/** The zones that enclose an element, from the outermost inwards. An element with no zone has none. */
def enclosingZones(document: Document, element: Ref): List[RefId] =
  val blueprints = document.blueprints
  val zoneOf: Map[String, Ref] = blueprints.flatMap: blueprint =>
    blueprint.assets.flatMap(x => x.zone.map(x.refId.value -> _)) ++
      blueprint.dataStores.flatMap(x => x.zone.map(x.refId.value -> _)) ++
      blueprint.actors.flatMap(x => x.zone.map(x.refId.value -> _))
  .toMap
  val parentOf: Map[String, Ref] =
    blueprints.flatMap(_.zones).flatMap(zone => zone.parent.map(zone.refId.value -> _)).toMap
  // A zone already on the chain ends it, so a parent cycle in the document cannot loop.
  def outwards(zone: Ref, seen: List[RefId]): List[RefId] =
    val here = RefId(zone.value)
    parentOf.get(zone.value).filterNot(_ => seen.contains(here)) match
      case Some(parent) => outwards(parent, here :: seen)
      case None         => here :: seen
  zoneOf.get(element.value).map(outwards(_, Nil)).getOrElse(Nil)

/** Per flow, the zones that enclose one of its ends and not the other. */
def crossings(document: Document): List[(RefId, List[RefId])] =
  document.blueprints.flatMap(_.flows).map: flow =>
    val atSource      = enclosingZones(document, flow.source)
    val atDestination = enclosingZones(document, flow.destination)
    flow.refId -> (atSource.filterNot(atDestination.contains) ++ atDestination.filterNot(atSource.contains))
