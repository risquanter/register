package app.state

import scala.scalajs.js

import zio.test.*

import app.chart.{CurveKey, GridColumn, UserColumn}
import com.risquanter.register.domain.data.iron.NodeId

object ChartHoverBridgeSpec extends ZIOSpecDefault:

  // Use a ULID with no I/L/O characters (Crockford base32 normalizes them)
  private val validUlid = "01HX9ABCDEFGH1JK1MN0PQRST0"
  private val validNodeId = NodeId.fromString(validUlid).toOption.get

  private val inherent = CurveKey(validNodeId, GridColumn.Inherent)
  private val underA   = CurveKey(validNodeId, GridColumn.User(UserColumn.A))

  /** A selection store value naming the given series ids, one entry each. */
  private def storeOf(seriesIds: String*): js.Dynamic =
    js.Array(seriesIds.map { id =>
      js.Dynamic.literal(
        "fields" -> js.Array(js.Dynamic.literal("field" -> "curveId", "type" -> "E")),
        "values" -> js.Array(id)
      ): js.Any
    }*).asInstanceOf[js.Dynamic]

  def spec = suite("ChartHoverBridgeSpec")(
    suite("parseHoverSignal")(
      test("names the Inherent curve of a bare node id") {
        assertTrue(ChartHoverBridge.parseHoverSignal(storeOf(validUlid)) == Set(inherent))
      },
      test("names the curve of a user column's series id") {
        assertTrue(ChartHoverBridge.parseHoverSignal(storeOf(s"$validUlid~A")) == Set(underA))
      },
      test("names every curve of a store with several entries") {
        assertTrue(ChartHoverBridge.parseHoverSignal(storeOf(validUlid, s"$validUlid~A")) == Set(inherent, underA))
      },
      test("returns no curves for an empty selection store") {
        val value: js.Dynamic = js.Array().asInstanceOf[js.Dynamic]
        assertTrue(ChartHoverBridge.parseHoverSignal(value).isEmpty)
      },
      test("returns no curves for malformed input") {
        val value: js.Dynamic = js.Dynamic.literal("unexpected" -> true)
        assertTrue(ChartHoverBridge.parseHoverSignal(value).isEmpty)
      },
      test("returns no curves for null/undefined") {
        val value: js.Dynamic = js.undefined.asInstanceOf[js.Dynamic]
        assertTrue(ChartHoverBridge.parseHoverSignal(value).isEmpty)
      },
      test("returns no curves for an invalid ULID string in values") {
        assertTrue(ChartHoverBridge.parseHoverSignal(storeOf("not-a-valid-ulid")).isEmpty)
      },
      test("returns no curves for an Overlay series id") {
        assertTrue(ChartHoverBridge.parseHoverSignal(storeOf(s"$validUlid@s1")).isEmpty)
      }
    ),
    suite("buildSelectionStore")(
      test("produces one entry per curve, each naming its series id") {
        val store = ChartHoverBridge.buildSelectionStore(Set(underA))
        assertTrue(store.length == 1) &&
        assertTrue(store(0).asInstanceOf[js.Dynamic].values.asInstanceOf[js.Array[String]](0) == s"$validUlid~A")
      },
      test("produces an empty array for no curves") {
        assertTrue(ChartHoverBridge.buildSelectionStore(Set.empty).length == 0)
      },
      test("a store of several curves round-trips through parseHoverSignal") {
        val store = ChartHoverBridge.buildSelectionStore(Set(inherent, underA))
        assertTrue(ChartHoverBridge.parseHoverSignal(store.asInstanceOf[js.Dynamic]) == Set(inherent, underA))
      }
    )
  )
