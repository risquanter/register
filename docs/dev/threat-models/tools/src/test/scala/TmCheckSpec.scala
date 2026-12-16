import java.nio.charset.StandardCharsets
import java.util.UUID

import zio.*
import zio.json.*
import zio.json.ast.Json
import zio.test.*

/** The rules of the check, each on one small document that follows them and on one that breaks them. */
object TmCheckSpec extends ZIOSpecDefault:

  private val ApplicationSerial = "11111111-1111-4111-8111-111111111111"
  private val DeploymentSerial  = "22222222-2222-4222-8222-222222222222"

  /** A document that breaks no rule. It stands for an application model in the link tests. */
  private val application: String =
    s"""{
       | "specFormat":"CycloneDX","specVersion":"2.0",
       | "serialNumber":"urn:uuid:$ApplicationSerial","version":3,
       | "blueprints":[{"name":"b","modelTypes":["data-flow"],
       |   "assets":[{"refId":"SRV","name":"server","type":"service","zone":"Z1"},
       |             {"refId":"WEB","name":"web","type":"service","zone":"Z1"}],
       |   "dataStores":[],"dataSets":[],
       |   "zones":[{"refId":"Z1","name":"zone","type":"trust"}],
       |   "boundaries":[{"refId":"Z1.edge","zones":["Z1"],"properties":[{"name":"risquanter:admits","value":"anyone"}]}],
       |   "flows":[{"refId":"DF1","name":"f","type":"data","source":"WEB","destination":"SRV",
       |             "properties":[{"name":"risquanter:ingress-point","value":"codec"}]}],
       |   "actors":[],"assumptions":[],"visualizations":[]}],
       | "threats":{"methodologies":["STRIDE"],
       |   "threats":[{"refId":"T1","name":"threat one","categories":[{"taxonomy":"STRIDE","category":"tampering"}],
       |               "affects":["SRV","WEB"],"properties":[{"name":"risquanter:security-property","value":"p"}]}],
       |   "threatScenarios":[
       |     {"refId":"T1.S1","name":"s1","threats":["T1"],"affects":["SRV"],"damageScenarios":["DS1"],
       |      "properties":[{"name":"risquanter:prerequisite","value":"q"}]},
       |     {"refId":"T1.S2","name":"s2","threats":["T1"],"affects":["WEB"],"damageScenarios":["DS1"]}],
       |   "attackPaths":[],
       |   "trustBoundaries":[{"refId":"TB1","boundary":"Z1.edge","controlsAtBoundary":["C3"]}]},
       | "controls":[
       |   {"refId":"C1","name":"control one","externalReferences":[
       |       {"type":"documentation","url":"docs/adr.md","comment":"§1: \\"never in logs\\""},
       |       {"type":"vcs","url":"src/impl.conf"},
       |       {"type":"test-report","url":"tests/suite.bats","comment":"Test A08"}],
       |    "properties":[{"name":"risquanter:control-acts","value":"per attempt"}]},
       |   {"refId":"C2","name":"control two"},
       |   {"refId":"C3","name":"control three","status":"implemented",
       |    "externalReferences":[{"type":"vcs","url":"src/impl.conf"}]}],
       | "risks":{"risks":[
       |   {"refId":"T1.S1.R","name":"r1","statement":"statement one","relatedThreats":["T1.S1"],
       |    "relatedDamageScenarios":["DS1"],
       |    "inherentRisk":{"likelihood":{"level":"medium","probability":0.1,"timeframe":"P1Y"}},
       |    "responses":[{"refId":"T1.S1.R.1","strategy":"reduce","controls":["C1"],"status":"verified",
       |                  "effectiveness":{"percentage":0.5}}]},
       |   {"refId":"T1.S2.R","name":"r2","statement":"statement two","relatedThreats":["T1.S2"],
       |    "relatedDamageScenarios":["DS1"],
       |    "inherentRisk":{"likelihood":{"level":"low","probability":0.05,"timeframe":"P1Y"}},
       |    "responses":[{"refId":"T1.S2.R.1","strategy":"reduce","controls":["C2"],"status":"recommended",
       |                  "properties":[{"name":"risquanter:mitigation:loss-reduction","value":"0.2"}]},
       |                 {"refId":"T1.S2.R.2","strategy":"accept","description":"in development"}]}],
       |  "damageScenarios":[{"refId":"DS1","name":"d","impacts":[{"level":"moderate",
       |    "quantification":{"currency":"EUR","financialLossRange":{"minimum":1000,"maximum":50000}}}]}]}
       |}""".stripMargin

  /** The files the application document cites. */
  private val files: Map[String, String] = Map(
    "docs/adr.md"      -> "Secrets are\n   never in logs anywhere.",
    "src/impl.conf"    -> "setting = on",
    "tests/suite.bats" -> "@test \"A08: the key is masked\" {\n}"
  )

  /** The application document with one part of its text replaced. */
  private def changed(from: String, to: String): String =
    application.replace(from, to)

  private def loaded(path: String, text: String): IO[String, Loaded] =
    ZIO.fromEither(load(path, text.getBytes(StandardCharsets.UTF_8)))

  /** The rules one document breaks, by every check that reads one document. */
  private def rulesBroken(text: String, cited: Map[String, String]): IO[String, Set[Rule]] =
    loaded("model.json", text).map: model =>
      val document = model.document
      (duplicateRefIds(document) ++ unresolvedRefs(document) ++ layoutDefects(document) ++
        evidenceDefects(document, cited.get)).map(_.rule).toSet

  private def breaks(label: String, rule: Rule, text: String, cited: Map[String, String]) =
    test(label):
      rulesBroken(text, cited).map(broken => assertTrue(broken.contains(rule)))

  /** A link reference as it is written in a document. */
  private def reference(url: String, comment: Option[String], hash: Sha256): String =
    val commentPart = comment.fold("")(text => s""""comment":"$text",""")
    s"""{"type":"threat-model","url":"$url",$commentPart"hashes":[{"alg":"SHA-256","content":"${hash.hex}"}]}"""

  /** A deployment document with one link to the application document and one to an object of it. */
  private def deployment(documentLink: String, objectLink: String, control: String, statement: String): String =
    s"""{
       | "specFormat":"CycloneDX","specVersion":"2.0",
       | "serialNumber":"urn:uuid:$DeploymentSerial","version":1,
       | "blueprints":[{"name":"d","modelTypes":["data-flow"],
       |   "assets":[{"refId":"SRV","name":"server","type":"service","externalReferences":[$documentLink]}],
       |   "dataStores":[],"dataSets":[],"zones":[],"boundaries":[],"flows":[],
       |   "actors":[],"assumptions":[],"visualizations":[]}],
       | "threats":{"methodologies":[],
       |   "threats":[{"refId":"T9","name":"threat nine","categories":[],"affects":["SRV"]}],
       |   "threatScenarios":[{"refId":"T9.S1","name":"s","threats":["T9"],"affects":["SRV"]}],
       |   "attackPaths":[],"trustBoundaries":[]},
       | "controls":[{"refId":"$control","name":"deployment control"}],
       | "risks":{"risks":[
       |   {"refId":"T9.S1.R","name":"r","statement":"$statement","relatedThreats":["T9.S1"],
       |    "relatedDamageScenarios":["DS9"],
       |    "inherentRisk":{"likelihood":{"level":"low","probability":0.1,"timeframe":"P1Y"}},
       |    "responses":[{"refId":"T9.S1.R.1","strategy":"reduce","controls":["$control"],"status":"recommended",
       |                  "effectiveness":{"percentage":0.4},"externalReferences":[$objectLink]}]}],
       |  "damageScenarios":[{"refId":"DS9","name":"d","impacts":[{"level":"low",
       |    "quantification":{"currency":"EUR","financialLossRange":{"minimum":1,"maximum":2}}}]}]}
       |}""".stripMargin

  private val ApplicationUrl = s"urn:cdx:$ApplicationSerial/3"
  private val WrongHash      = Sha256("0" * Sha256.HexDigits)

  /** The rules broken between an application document and a deployment document built from it. */
  private def linkRulesBroken(
    applicationText: String,
    build: (Sha256, Sha256) => String
  ): IO[String, Set[Rule]] =
    for
      target     <- loaded("application.json", applicationText)
      objectHash <- ZIO.fromOption(hashedObject(target, RefId("C1"))).orElseFail("C1 is not in the application document")
      source     <- loaded("deployment.json", build(Sha256.of(target.bytes), hashOfJson(objectHash)))
    yield linkDefects(List(target, source)).map(_.rule).toSet

  private def hashOfJson(json: Json): Sha256 = Sha256.of(canonical(json).getBytes(StandardCharsets.UTF_8))

  /** The deployment document whose two links are correct for the application document. */
  private def linked(documentHash: Sha256, objectHash: Sha256): String =
    deployment(
      reference(ApplicationUrl, None, documentHash),
      reference(s"$ApplicationUrl#C1", Some("C1 control one"), objectHash),
      "D1", "statement of the deployment"
    )

  def spec = suite("TmCheck")(
    suite("the values the decoder refuses")(
      test("a serial number is the prefix and a UUID in lower case"):
        assertTrue(
          SerialNumber.parse(s"urn:uuid:$ApplicationSerial") == Right(SerialNumber(UUID.fromString(ApplicationSerial))),
          SerialNumber.parse(ApplicationSerial).isLeft,
          SerialNumber.parse("urn:uuid:aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa").isRight,
          SerialNumber.parse("urn:uuid:AAAAAAAA-AAAA-4AAA-8AAA-AAAAAAAAAAAA").isLeft,
          SerialNumber.parse("urn:uuid:1-1-1-1-1").isLeft
        )
      ,
      test("a document version is 1 or above"):
        assertTrue(DocumentVersion.parse(1) == Right(DocumentVersion(1)), DocumentVersion.parse(0).isLeft)
      ,
      test("a SHA-256 hash is 64 lower-case hexadecimal digits"):
        assertTrue(
          Sha256.parse("a" * 64) == Right(Sha256("a" * 64)),
          Sha256.parse("a" * 63).isLeft,
          Sha256.parse("A" * 64).isLeft,
          Sha256.parse("g" * 64).isLeft
        )
      ,
      test("the hash of the empty input is the published SHA-256 value"):
        assertTrue(
          Sha256.of(Array.emptyByteArray) ==
            Sha256("e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855")
        )
      ,
      test("a share is at least 0 and below 1"):
        assertTrue(
          Share.parse(0.0) == Right(Share(0.0)),
          Share.parse(0.99).isRight,
          Share.parse(1.0).isLeft,
          Share.parse(-0.1).isLeft,
          Share.parse(Double.NaN).isLeft
        )
      ,
      test("a BOM-Link is read back from its rendering, with and without an object"):
        val serial     = SerialNumber(UUID.fromString(ApplicationSerial))
        val toDocument = BomLink(serial, DocumentVersion(3), None)
        val toObject   = BomLink(serial, DocumentVersion(12), Some(RefId("T1.S1.R")))
        assertTrue(
          BomLink.render(toObject) == s"urn:cdx:$ApplicationSerial/12#T1.S1.R",
          BomLink.parse(BomLink.render(toDocument)) == Right(toDocument),
          BomLink.parse(BomLink.render(toObject)) == Right(toObject)
        )
      ,
      test("a BOM-Link with no version, a version below 1, a padded version or an empty object is refused"):
        assertTrue(
          BomLink.parse(s"urn:cdx:$ApplicationSerial").isLeft,
          BomLink.parse(s"urn:cdx:$ApplicationSerial/0").isLeft,
          BomLink.parse(s"urn:cdx:$ApplicationSerial/03").isLeft,
          BomLink.parse(s"urn:cdx:$ApplicationSerial/3#").isLeft,
          BomLink.parse(s"urn:uuid:$ApplicationSerial/3").isLeft
        )
      ,
      test("a document with an effectiveness of 1 is not decoded"):
        assertTrue(decode(changed("\"percentage\":0.5", "\"percentage\":1.0")).isLeft)
      ,
      test("a document with a residual rating is not decoded"):
        assertTrue(decode(changed("\"responses\":[{\"refId\":\"T1.S1.R.1\"", "\"residualRisk\":{\"likelihood\":{\"level\":\"low\",\"probability\":0.1,\"timeframe\":\"P1Y\"}},\"responses\":[{\"refId\":\"T1.S1.R.1\"")).isLeft)
      ,
      test("a document whose threat lists mitigations is not decoded"):
        assertTrue(decode(changed("\"affects\":[\"SRV\",\"WEB\"],", "\"affects\":[\"SRV\",\"WEB\"],\"mitigations\":[\"C1\"],")).isLeft)
      ,
      test("a document whose rating states an impact is not decoded"):
        assertTrue(decode(changed("\"timeframe\":\"P1Y\"}}", "\"timeframe\":\"P1Y\"},\"impacts\":[]}")).isLeft)
      ,
      test("a document with no serial number is not decoded"):
        assertTrue(decode(changed(s"\"serialNumber\":\"urn:uuid:$ApplicationSerial\",", "")).isLeft)
    ),
    suite("the rules over one document")(
      test("the document that follows every rule breaks none"):
        rulesBroken(application, files).map(broken => assertTrue(broken.isEmpty))
      ,
      breaks("an identifier declared twice", Rule.DuplicateRefId,
        changed("\"refId\":\"C2\",\"name\":\"control two\"", "\"refId\":\"C1\",\"name\":\"control two\""), files),
      breaks("a reference to no object", Rule.UnresolvedRef,
        changed("\"controls\":[\"C2\"]", "\"controls\":[\"C9\"]"), files),
      breaks("a property that is not ruled", Rule.UnruledProperty,
        changed("risquanter:admits", "register:admits"), files),
      breaks("a ruled property on an object it is not ruled for", Rule.UnruledProperty,
        changed("risquanter:ingress-point", "risquanter:admits"), files),
      breaks("a loss reduction that is not a share", Rule.UnruledProperty,
        changed("\"value\":\"0.2\"", "\"value\":\"1.5\""), files),
      breaks("two risks on one scenario and none on another", Rule.RiskPerScenario,
        changed("\"relatedThreats\":[\"T1.S2\"]", "\"relatedThreats\":[\"T1.S1\"]"), files),
      breaks("two scenarios of one threat on one element", Rule.ScenarioPerElement,
        changed("\"name\":\"s2\",\"threats\":[\"T1\"],\"affects\":[\"WEB\"]", "\"name\":\"s2\",\"threats\":[\"T1\"],\"affects\":[\"SRV\"]"), files),
      breaks("a threat that affects less than its scenarios", Rule.ThreatAffects,
        changed("\"affects\":[\"SRV\",\"WEB\"]", "\"affects\":[\"SRV\"]"), files),
      breaks("a damage scenario whose loss has no currency", Rule.LossPerRisk,
        changed("\"currency\":\"EUR\",", ""), files),
      breaks("a risk that names two damage scenarios", Rule.LossPerRisk,
        changed("\"statement\":\"statement one\",\"relatedThreats\":[\"T1.S1\"],\n    \"relatedDamageScenarios\":[\"DS1\"]", "\"statement\":\"statement one\",\"relatedThreats\":[\"T1.S1\"],\n    \"relatedDamageScenarios\":[\"DS1\",\"DS1\"]"), files),
      breaks("an accept response that names a control", Rule.ResponseComplete,
        changed("\"strategy\":\"accept\",", "\"strategy\":\"accept\",\"controls\":[\"C2\"],"), files),
      breaks("a reduce response that states no effect", Rule.ResponseComplete,
        changed(",\n                  \"effectiveness\":{\"percentage\":0.5}", ""), files),
      breaks("an effect stated by a response and by its control", Rule.EffectStatedOnce,
        changed("\"refId\":\"C1\",\"name\":\"control one\",", "\"refId\":\"C1\",\"name\":\"control one\",\"effectiveness\":{\"percentage\":0.3},"), files),
      breaks("a boundary control named in a response", Rule.BoundaryOrResponse,
        changed("\"controlsAtBoundary\":[\"C3\"]", "\"controlsAtBoundary\":[\"C3\",\"C1\"]"), files),
      breaks("a control nothing names", Rule.UnusedControl,
        changed("{\"refId\":\"C2\",\"name\":\"control two\"}", "{\"refId\":\"C2\",\"name\":\"control two\"},{\"refId\":\"C4\",\"name\":\"control four\"}"), files),
      test("a control nothing names gives no warning"):
        loaded("model.json", changed("{\"refId\":\"C2\",\"name\":\"control two\"}", "{\"refId\":\"C2\",\"name\":\"control two\"},{\"refId\":\"C4\",\"name\":\"control four\"}"))
          .map(model => assertTrue(layoutWarnings(model.document).isEmpty))
      ,
      test("the document that follows every rule gives no warning"):
        loaded("model.json", application).map(model => assertTrue(layoutWarnings(model.document).isEmpty))
      ,
      test("a control that only a link to another document puts to use gives a warning and breaks no rule"):
        val riskLink = s"$ApplicationUrl#T1.S1.R"
        val text = linked(WrongHash, WrongHash).replace(
          "{\"refId\":\"D1\",\"name\":\"deployment control\"}",
          s"""{"refId":"D1","name":"deployment control"},{"refId":"D2","name":"linked control","externalReferences":[${reference(riskLink, None, WrongHash)}]}"""
        )
        loaded("deployment.json", text).map: model =>
          assertTrue(
            layoutWarnings(model.document) ==
              List(Warning("D2", s"is named by no response and no trust boundary, and links to $riskLink")),
            !layoutDefects(model.document).exists(_.rule == Rule.UnusedControl)
          )
      ,
      breaks("a cited file that does not exist", Rule.PathExists, application, files - "src/impl.conf"),
      breaks("a cited path that steps out of the repository", Rule.PathExists,
        changed("src/impl.conf", "../impl.conf"), files + ("../impl.conf" -> "setting = on")),
      breaks("an absolute cited path", Rule.PathExists,
        changed("src/impl.conf", "/etc/hostname"), files + ("/etc/hostname" -> "host")),
      breaks("a quote the cited file no longer holds", Rule.QuotePresent,
        application, files + ("docs/adr.md" -> "Secrets are sometimes in logs.")),
      breaks("a test the cited file no longer holds", Rule.TestPresent,
        application, files + ("tests/suite.bats" -> "@test \"A080: another test\" {\n}")),
      breaks("a verified response whose control cites no test", Rule.StatusFollowsEvidence,
        changed("\"status\":\"recommended\"", "\"status\":\"verified\""), files),
      breaks("a recommended response whose control cites a file", Rule.StatusFollowsEvidence,
        changed("\"controls\":[\"C1\"],\"status\":\"verified\"", "\"controls\":[\"C1\"],\"status\":\"recommended\""), files),
      breaks("an implemented boundary control that cites no file", Rule.StatusFollowsEvidence,
        changed(",\n    \"externalReferences\":[{\"type\":\"vcs\",\"url\":\"src/impl.conf\"}]}],", "}],"), files),
      test("a quote is found across a line break in the cited file"):
        rulesBroken(application, files).map(broken => assertTrue(!broken.contains(Rule.QuotePresent)))
    ),
    suite("the hashed form")(
      test("two key orders of one object give one text"):
        val forms = List("""{"b": 1, "a": [true, "x y"]}""", """{ "a":[ true ,"x y" ], "b":1 }""").map(_.fromJson[Json])
        assertTrue(forms.map(_.map(canonical)).distinct == List(Right("""{"a":[true,"x y"],"b":1}""")))
      ,
      test("a control's hash covers the responses that name it"):
        for
          before <- loaded("a.json", application)
          after  <- loaded("a.json", changed("\"controls\":[\"C1\"],\"status\":\"verified\"", "\"controls\":[\"C1\"],\"status\":\"implemented\""))
        yield assertTrue(
          hashedObject(before, RefId("C1")).map(canonical) != hashedObject(after, RefId("C1")).map(canonical),
          hashedObject(before, RefId("C2")).map(canonical) == hashedObject(after, RefId("C2")).map(canonical),
          hashedObject(before, RefId("C9")).isEmpty
        )
      ,
      test("an object that is no control is hashed as written"):
        loaded("a.json", application).map: model =>
          assertTrue(hashedObject(model, RefId("Z1")) == objectOf(model.json, RefId("Z1")), objectOf(model.json, RefId("Z1")).isDefined)
    ),
    suite("the rules between two documents")(
      test("two documents with correct links break no rule"):
        linkRulesBroken(application, (documentHash, objectHash) => linked(documentHash, objectHash))
          .map(broken => assertTrue(broken.isEmpty))
      ,
      test("the deployment document of these tests breaks no rule of its own"):
        rulesBroken(linked(WrongHash, WrongHash), Map.empty).map(broken => assertTrue(broken.isEmpty))
      ,
      test("a link to a document that is not loaded"):
        linkRulesBroken(application, (documentHash, objectHash) =>
          linked(documentHash, objectHash).replace(s"$ApplicationUrl\"", "urn:cdx:33333333-3333-4333-8333-333333333333/3\"")
        ).map(broken => assertTrue(broken.contains(Rule.LinkResolves)))
      ,
      test("a link to an object the document does not hold"):
        linkRulesBroken(application, (documentHash, objectHash) =>
          linked(documentHash, objectHash).replace(s"$ApplicationUrl#C1", s"$ApplicationUrl#C9")
        ).map(broken => assertTrue(broken.contains(Rule.LinkResolves)))
      ,
      test("a link that names an older version"):
        linkRulesBroken(application, (documentHash, objectHash) =>
          linked(documentHash, objectHash).replace(s"$ApplicationSerial/3", s"$ApplicationSerial/2")
        ).map(broken => assertTrue(broken.contains(Rule.LinkVersion)))
      ,
      test("a document link whose hash is not the file's"):
        linkRulesBroken(application, (_, objectHash) => linked(WrongHash, objectHash))
          .map(broken => assertTrue(broken == Set(Rule.DocumentHash)))
      ,
      test("an object link whose hash is not the object's"):
        linkRulesBroken(application, (documentHash, _) => linked(documentHash, WrongHash))
          .map(broken => assertTrue(broken == Set(Rule.ObjectHash)))
      ,
      test("an object link whose comment is not the object's identifier and name"):
        linkRulesBroken(application, (documentHash, objectHash) =>
          linked(documentHash, objectHash).replace("C1 control one", "C1 another name")
        ).map(broken => assertTrue(broken == Set(Rule.LinkComment)))
      ,
      test("a document that is linked to and links back"):
        val back = reference(s"urn:cdx:$DeploymentSerial/1", None, WrongHash)
        linkRulesBroken(
          changed("\"refId\":\"C2\",\"name\":\"control two\"", s"\"refId\":\"C2\",\"name\":\"control two\",\"externalReferences\":[$back]"),
          (documentHash, objectHash) => linked(documentHash, objectHash)
        ).map(broken => assertTrue(broken.contains(Rule.LinksOneWay)))
      ,
      test("a control identifier used in both documents"):
        linkRulesBroken(application, (documentHash, objectHash) =>
          linked(documentHash, objectHash).replace("\"D1\"", "\"C2\"")
        ).map(broken => assertTrue(broken == Set(Rule.IdentifierReused)))
      ,
      test("a threat identifier used in both documents under two names"):
        linkRulesBroken(application, (documentHash, objectHash) =>
          linked(documentHash, objectHash).replace("\"T9\"", "\"T1\"").replace("T9.S1", "TX.S1")
        ).map(broken => assertTrue(broken == Set(Rule.IdentifierReused)))
      ,
      test("a risk statement written in both documents"):
        linkRulesBroken(application, (documentHash, objectHash) =>
          linked(documentHash, objectHash).replace("statement of the deployment", "statement one")
        ).map(broken => assertTrue(broken == Set(Rule.StatementTwice)))
      ,
      test("the report names the link whose object changed and prints its text with the new version and hash"):
        for
          old        <- loaded("application.json", application)
          oldHash    <- ZIO.fromOption(hashedObject(old, RefId("C1"))).mapBoth(_ => "C1 is missing", hashOfJson)
          target     <- loaded("application.json", changed("\"version\":3", "\"version\":4").replace("\"name\":\"control one\"", "\"name\":\"control one, reworded\""))
          newHash    <- ZIO.fromOption(hashedObject(target, RefId("C1"))).mapBoth(_ => "C1 is missing", hashOfJson)
          source     <- loaded("deployment.json", linked(Sha256.of(old.bytes), oldHash))
          report      = linkReport(List(target, source), target)
        yield assertTrue(
          report.contains("  changed:   deployment.json T9.S1.R.1 -> C1"),
          report.exists(line => line.contains(s"urn:cdx:$ApplicationSerial/4#C1") && line.contains(newHash.hex) && line.contains("C1 control one, reworded"))
        )
    )
  )
