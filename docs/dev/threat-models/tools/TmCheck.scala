//> using scala 3.10.1
//> using dep dev.zio::zio-json:1.1.3
//> using dep dev.zio::zio:2.1.27

// Decodes a CycloneDX 2.0 threat-model document into typed values, checks that
// its references resolve, and prints the zones each flow crosses.
//
// The classes are transcribed from the CycloneDX 2.0 schema, branch 2.0-dev of
// CycloneDX/specification, at commit 2da6fa4a32a2 of 2026-11-16. Each class refuses a field
// it does not declare, and each enum lists only the values the model uses.

import zio.json.*
import zio.json.ast.Json
import java.nio.file.{Files, Path}

/** The identifier of a referable object. The schema reserves the prefix for links between documents. */
final case class RefId(value: String)
object RefId:
  val BomLinkPrefix = "urn:cdx:" // fixed by the schema's refIdType pattern
  def parse(text: String): Either[String, RefId] =
    Either.cond(text.nonEmpty && !text.startsWith(BomLinkPrefix), RefId(text), s"not a refId: '$text'")
  given JsonDecoder[RefId] = JsonDecoder[String].mapOrFail(parse)

/** A reference to an object of the same document by its [[RefId]]. */
final case class Ref(value: String)
object Ref:
  given JsonDecoder[Ref] = JsonDecoder[RefId].map(id => Ref(id.value))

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
  case Documentation, Vcs, TestReport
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

@jsonNoExtraFields final case class Property(name: String, value: String) derives JsonDecoder
@jsonNoExtraFields final case class ExternalReference(`type`: ReferenceType, url: String, comment: Option[String])
    derives JsonDecoder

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
@jsonNoExtraFields final case class Threat(
  refId: RefId, name: String, description: Option[String],
  categories: List[ThreatCategory], affects: List[Ref], mitigations: List[Ref],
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
@jsonNoExtraFields final case class Threats(
  methodologies: List[String], threats: List[Threat],
  threatScenarios: List[ThreatScenario], attackPaths: List[AttackPath]
) derives JsonDecoder

@jsonNoExtraFields final case class Control(
  refId: RefId, name: String, description: Option[String],
  status: Option[ControlStatus], appliesTo: Option[List[Ref]],
  externalReferences: Option[List[ExternalReference]], properties: Option[List[Property]]
) derives JsonDecoder

/** The schema bounds `percentage` to 0 to 1. */
@jsonNoExtraFields final case class Effectiveness(percentage: Option[Double]) derives JsonDecoder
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
/** The schema requires a level beside any figure, bounds `probability` to 0 to 1, and takes
  * `timeframe` as an ISO 8601 duration such as "P1Y".
  */
@jsonNoExtraFields final case class Likelihood(
  level: LikelihoodLevel, probability: Option[Double], timeframe: Option[String],
  rationale: Option[String]
) derives JsonDecoder
@jsonNoExtraFields final case class Rating(
  likelihood: Option[Likelihood], impacts: Option[List[Impact]], rationale: Option[String]
) derives JsonDecoder
@jsonNoExtraFields final case class RiskResponse(
  refId: RefId, strategy: ResponseStrategy, description: Option[String],
  controls: Option[List[Ref]], effectiveness: Option[Effectiveness]
) derives JsonDecoder
@jsonNoExtraFields final case class Risk(
  refId: RefId, name: String, statement: String, description: Option[String],
  relatedThreats: List[Ref], relatedDamageScenarios: List[Ref],
  inherentRisk: Option[Rating], residualRisk: Option[Rating],
  responses: Option[List[RiskResponse]]
) derives JsonDecoder
@jsonNoExtraFields final case class DamageScenario(
  refId: RefId, name: String, description: Option[String], affects: Option[List[Ref]]
) derives JsonDecoder
@jsonNoExtraFields final case class Risks(risks: List[Risk], damageScenarios: List[DamageScenario])
    derives JsonDecoder

/** `specFormat` is fixed by the schema to "CycloneDX". */
@jsonNoExtraFields final case class Document(
  specFormat: String, specVersion: String,
  blueprints: List[Blueprint], threats: Threats, controls: List[Control], risks: Risks
) derives JsonDecoder

def decode(text: String): Either[String, Document] = text.fromJson[Document]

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
    document.controls.map(x => "controls" -> x.refId) ++
    document.risks.risks.map(x => "risks.risks" -> x.refId) ++
    document.risks.risks.flatMap(_.responses.toList.flatten).map(x => "risks.risks.responses" -> x.refId) ++
    document.risks.damageScenarios.map(x => "risks.damageScenarios" -> x.refId)

def duplicateRefIds(document: Document): List[RefId] =
  declaredRefIds(document).map(_._2).groupBy(identity).collect { case (id, uses) if uses.size > 1 => id }.toList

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
    document.threats.threats.flatMap(x =>
      x.affects.map(s"${x.refId.value}.affects" -> _) ++ x.mitigations.map(s"${x.refId.value}.mitigations" -> _)
    ) ++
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
      )
  val inControls = document.controls.flatMap(x => all(s"${x.refId.value}.appliesTo", x.appliesTo))
  val inRisks =
    document.risks.risks.flatMap(x =>
      x.relatedThreats.map(s"${x.refId.value}.relatedThreats" -> _) ++
        x.relatedDamageScenarios.map(s"${x.refId.value}.relatedDamageScenarios" -> _) ++
        x.responses.toList.flatten.flatMap(r => all(s"${r.refId.value}.controls", r.controls))
    ) ++ document.risks.damageScenarios.flatMap(x => all(s"${x.refId.value}.affects", x.affects))
  inBlueprints ++ inThreats ++ inControls ++ inRisks

def unresolvedRefs(document: Document): List[(String, Ref)] =
  val declared = declaredRefIds(document).map(_._2.value).toSet
  madeRefs(document).filterNot((_, ref) => declared(ref.value))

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
      case scala.None   => here :: seen
  zoneOf.get(element.value).map(outwards(_, Nil)).getOrElse(Nil)

/** Per flow, the zones that enclose one of its ends and not the other. */
def crossings(document: Document): List[(RefId, List[RefId])] =
  document.blueprints.flatMap(_.flows).map: flow =>
    val atSource      = enclosingZones(document, flow.source)
    val atDestination = enclosingZones(document, flow.destination)
    flow.refId -> (atSource.filterNot(atDestination.contains) ++ atDestination.filterNot(atSource.contains))

@main def tmCheck(documentPath: String): Unit =
  decode(Files.readString(Path.of(documentPath))) match
    case Left(refusal) =>
      println(s"not decoded: $refusal")
      sys.exit(1)
    case Right(document) =>
      crossings(document).foreach((flow, zones) => println(s"${flow.value} crosses ${zones.map(_.value).mkString(", ")}"))
      val defects =
        duplicateRefIds(document).map(id => s"refId declared more than once: ${id.value}") ++
          unresolvedRefs(document).map((path, ref) => s"$path names no object: ${ref.value}")
      defects match
        case Nil => println("decoded, references resolve")
        case _ =>
          defects.foreach(println)
          sys.exit(1)
