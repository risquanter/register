package app.state

import scala.scalajs.js

import zio.test.*

import app.chart.{CurveKey, GridColumn, LECSpecBuilder, UserColumn, VegaSpecShared}
import com.risquanter.register.domain.data.iron.NodeId

object ChartHoverBridgeSpec extends ZIOSpecDefault:

  // Use a ULID with no I/L/O characters (Crockford base32 normalizes them)
  private val validUlid = "01HX9ABCDEFGH1JK1MN0PQRST0"
  private val validNodeId = NodeId.fromString(validUlid).toOption.get

  private val inherent = CurveKey(validNodeId, GridColumn.Inherent)
  private val underA   = CurveKey(validNodeId, GridColumn.User(UserColumn.A))

  private val inherentId = LECSpecBuilder.seriesIdOf(inherent)
  private val underAId   = LECSpecBuilder.seriesIdOf(underA)

  /** A selection store value naming the given series ids, one entry each. */
  private def storeOf(seriesIds: String*): js.Dynamic =
    js.Array(seriesIds.map { id =>
      js.Dynamic.literal(
        "fields" -> js.Array(js.Dynamic.literal("field" -> VegaSpecShared.SeriesIdField, "type" -> "E")),
        "values" -> js.Array(id)
      ): js.Any
    }*).asInstanceOf[js.Dynamic]

  /** A stand-in for a Vega view. It holds a hover store and a colour scale
    * whose domain is `domain`, and counts the writes to the store and to any
    * signal. With `declaresHover` false it has neither the hover signal nor a
    * colour scale, and it throws where Vega throws for an unknown name. */
  private final class FakeView(domain: Seq[String], declaresHover: Boolean):
    var store: js.Dynamic = storeOf()
    var storeWrites: Int  = 0
    var signalWrites: Int = 0
    var listener: Option[js.Function2[String, js.Dynamic, Unit]] = None

    val view: js.Dynamic = js.Dynamic.literal()

    /** Throws for `name` where the view lacks the hover selection. */
    private def requireHover(name: String): Unit =
      if !declaresHover then throw js.JavaScriptException(js.Error(s"Unrecognized name: $name"))

    private val scaleDomain: js.Function0[js.Array[String]] = () => js.Array(domain*)

    private val data: js.Function2[String, js.Dynamic, js.Dynamic] = (_, values) =>
      if js.isUndefined(values) then store
      else
        store = values
        storeWrites += 1
        view
    private val run: js.Function0[js.Dynamic] = () => view
    private val signal: js.Function2[String, js.Dynamic, js.Dynamic] = (_, _) =>
      signalWrites += 1
      view
    private val scale: js.Function1[String, js.Dynamic] = name =>
      requireHover(name)
      js.Dynamic.literal("domain" -> scaleDomain)
    private val addSignalListener: js.Function2[String, js.Function2[String, js.Dynamic, Unit], js.Dynamic] =
      (name, handler) =>
        requireHover(name)
        listener = Some(handler)
        view
    private val removeSignalListener: js.Function2[String, js.Function2[String, js.Dynamic, Unit], js.Dynamic] =
      (name, _) =>
        requireHover(name)
        listener = None
        view

    view.updateDynamic("data")(data)
    view.updateDynamic("run")(run)
    view.updateDynamic("signal")(signal)
    view.updateDynamic("scale")(scale)
    view.updateDynamic("addSignalListener")(addSignalListener)
    view.updateDynamic("removeSignalListener")(removeSignalListener)

    /** Call the listener as Vega does when the hover selection changes. */
    def fireHover(): Unit =
      listener.foreach(_(LECSpecBuilder.HoverParamName, js.undefined.asInstanceOf[js.Dynamic]))

  def spec = suite("ChartHoverBridgeSpec")(
    suite("parseSelectionStore")(
      test("names the Inherent curve of a bare node id") {
        assertTrue(ChartHoverBridge.parseSelectionStore(storeOf(validUlid)) == Set(inherent))
      },
      test("names the curve of a user column's series id") {
        assertTrue(ChartHoverBridge.parseSelectionStore(storeOf(s"$validUlid~A")) == Set(underA))
      },
      test("names every curve of a store with several entries") {
        assertTrue(ChartHoverBridge.parseSelectionStore(storeOf(validUlid, s"$validUlid~A")) == Set(inherent, underA))
      },
      test("returns no curves for an empty selection store") {
        val value: js.Dynamic = js.Array().asInstanceOf[js.Dynamic]
        assertTrue(ChartHoverBridge.parseSelectionStore(value).isEmpty)
      },
      test("returns no curves for malformed input") {
        val value: js.Dynamic = js.Dynamic.literal("unexpected" -> true)
        assertTrue(ChartHoverBridge.parseSelectionStore(value).isEmpty)
      },
      test("returns no curves for null/undefined") {
        val value: js.Dynamic = js.undefined.asInstanceOf[js.Dynamic]
        assertTrue(ChartHoverBridge.parseSelectionStore(value).isEmpty)
      },
      test("returns no curves for an invalid ULID string in values") {
        assertTrue(ChartHoverBridge.parseSelectionStore(storeOf("not-a-valid-ulid")).isEmpty)
      },
      test("returns no curves for an Overlay series id") {
        assertTrue(ChartHoverBridge.parseSelectionStore(storeOf(s"$validUlid@s1")).isEmpty)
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
      test("a store of several curves round-trips through parseSelectionStore") {
        val store = ChartHoverBridge.buildSelectionStore(Set(inherent, underA))
        assertTrue(ChartHoverBridge.parseSelectionStore(store.asInstanceOf[js.Dynamic]) == Set(inherent, underA))
      }
    ),
    suite("curvesDrawnIn")(
      test("names the curves of the colour scale's domain") {
        val fake = FakeView(Seq(inherentId, underAId), declaresHover = true)
        assertTrue(ChartHoverBridge.curvesDrawnIn(fake.view) == Set(inherent, underA))
      },
      test("names no curve for an Overlay series id") {
        val fake = FakeView(Seq(s"$inherentId@s1"), declaresHover = true)
        assertTrue(ChartHoverBridge.curvesDrawnIn(fake.view).isEmpty)
      },
      test("names no curve for a view with no colour scale") {
        val fake = FakeView(Seq.empty, declaresHover = false)
        assertTrue(ChartHoverBridge.curvesDrawnIn(fake.view).isEmpty)
      }
    ),
    suite("the bridge on a view")(
      test("a push writes the hover store's data set and no signal") {
        val fake   = FakeView(Seq(inherentId), declaresHover = true)
        val bridge = new ChartHoverBridge()
        bridge.attachToView(fake.view)
        bridge.pushToView(fake.view, Set(inherent))
        assertTrue(
          fake.storeWrites == 1,
          fake.signalWrites == 0,
          ChartHoverBridge.parseSelectionStore(fake.store) == Set(inherent)
        )
      },
      test("a listener call whose store holds what was pushed writes nothing") {
        val fake   = FakeView(Seq(inherentId, underAId), declaresHover = true)
        val bridge = new ChartHoverBridge()
        bridge.attachToView(fake.view)
        bridge.pushToView(fake.view, Set(inherent))
        // A value the listener would overwrite if it wrote.
        bridge.hoveredCurves.set(Set(underA))
        fake.fireHover()
        assertTrue(bridge.hoveredCurves.now() == Set(underA))
      },
      test("a listener call with another store writes the hovered curves and causes no push") {
        val fake   = FakeView(Seq(inherentId, underAId), declaresHover = true)
        val bridge = new ChartHoverBridge()
        bridge.attachToView(fake.view)
        // The pointer over the chart: Vega fills the store by itself.
        fake.store = storeOf(underAId)
        fake.fireHover()
        val hovered = bridge.hoveredCurves.now()
        // What the chart view's observer does with the value just written.
        bridge.pushToView(fake.view, hovered)
        assertTrue(hovered == Set(underA), fake.storeWrites == 0)
      },
      test("attach, push and detach on a view without the hover selection do not throw") {
        val fake   = FakeView(Seq.empty, declaresHover = false)
        val bridge = new ChartHoverBridge()
        bridge.attachToView(fake.view)
        bridge.pushToView(fake.view, Set(inherent))
        bridge.detachFromView(fake.view)
        assertTrue(fake.listener.isEmpty, fake.storeWrites == 0)
      },
      test("a curve outside the colour scale's domain is not pushed") {
        val fake   = FakeView(Seq(inherentId), declaresHover = true)
        val bridge = new ChartHoverBridge()
        bridge.attachToView(fake.view)
        bridge.pushToView(fake.view, Set(underA))
        assertTrue(fake.storeWrites == 0)
      },
      test("a newly attached view is pushed the curves the previous view already held") {
        val first  = FakeView(Seq(inherentId), declaresHover = true)
        val second = FakeView(Seq(inherentId), declaresHover = true)
        val bridge = new ChartHoverBridge()
        bridge.attachToView(first.view)
        bridge.pushToView(first.view, Set(inherent))
        bridge.detachFromView(first.view)
        bridge.attachToView(second.view)
        bridge.pushToView(second.view, Set(inherent))
        assertTrue(second.storeWrites == 1, ChartHoverBridge.parseSelectionStore(second.store) == Set(inherent))
      }
    )
  )
