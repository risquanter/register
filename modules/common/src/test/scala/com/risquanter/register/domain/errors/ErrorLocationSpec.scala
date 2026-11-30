package com.risquanter.register.domain.errors

import zio.test.*

import com.risquanter.register.testutil.TestHelpers.{mitigationId, nodeId}

/** The two texts a location is written as: `describe` names the identifiers and
  * indices it holds, and `describeKind` leaves every one of them out, so its
  * values come only from closed sets. */
object ErrorLocationSpec extends ZIOSpecDefault:

  def spec = suite("ErrorLocation")(
    suite("describeKind")(
      test("leaves out a mitigation's identifier, so two identifiers give one text") {
        val a      = mitigationId("mitigation-a")
        val first  = ErrorLocation.Field(ErrorSubject.Mitigation(a), FieldName.Id)
        val second = ErrorLocation.Field(ErrorSubject.Mitigation(mitigationId("mitigation-b")), FieldName.Id)
        assertTrue(
          ErrorLocation.describeKind(first) == "mitigation.Id",
          ErrorLocation.describeKind(second) == "mitigation.Id",
          ErrorLocation.describe(first) == s"mitigation ${a.value}.Id"
        )
      },
      test("leaves out both identifiers of a mitigation at a node") {
        val location = ErrorLocation.Field(
          ErrorSubject.MitigationAtNode(mitigationId("mitigation-a"), nodeId("node-a")), FieldName.Factor)
        assertTrue(ErrorLocation.describeKind(location) == "mitigation at node.Factor")
      },
      test("leaves out the subject's position and the field's index") {
        val location = ErrorLocation.Field(
          ErrorSubject.nodeAtIndex(SubmittedCollection.Leaves, 3), FieldName.percentileAt(2))
        assertTrue(
          ErrorLocation.describeKind(location) == "submitted Leaves.PercentileAt",
          ErrorLocation.describe(location) == "submitted Leaves[3].PercentileAt(2)"
        )
      },
      test("writes a field case with no parameters as its name") {
        assertTrue(ErrorLocation.describeKind(ErrorLocation.requestField(FieldName.Name)) == "request.Name")
      },
      test("writes a header and a query parameter as their wire names, and the whole request as request") {
        assertTrue(
          ErrorLocation.describeKind(ErrorLocation.Header(RequestHeaderName.Branch)) == "X-Branch",
          ErrorLocation.describeKind(ErrorLocation.QueryParameter(RequestQueryParam.Threshold)) == "threshold",
          ErrorLocation.describeKind(ErrorLocation.Whole) == "request"
        )
      }
    )
  )
