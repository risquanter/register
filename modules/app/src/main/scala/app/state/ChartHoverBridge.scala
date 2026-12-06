package app.state

import com.raquo.laminar.api.L.*

import scala.scalajs.js

import app.chart.{CurveKey, LECSpecBuilder, VegaSpecShared}
import app.core.JsBoundary

/** Links the hover of a Vega chart and of a Laminar card, in both directions.
  *
  * `hoveredCurves` is the state both sides share. The card writes it, and
  * `pushToView` puts its curves into the view's hover store. The pointer over
  * the chart changes that store, and the listener `attachToView` adds writes
  * the store's curves to `hoveredCurves`.
  */
final class ChartHoverBridge:

  /** The curves currently hovered, shared between the chart and the card. A
    * cell names one curve, a row's name every curve its node has drawn. */
  val hoveredCurves: Var[Set[CurveKey]] = Var(Set.empty)

  /** The curves the attached view's hover store holds, whichever side put
    * them there. A write in either direction that would repeat them is
    * skipped, so neither side answers the other. */
  private var inView: Set[CurveKey] = Set.empty

  private var currentHandler: js.UndefOr[js.Function2[String, js.Dynamic, Unit]] = js.undefined

  /** Listen to the view's hover selection. On a change, the curves its store
    * names are written to `hoveredCurves`, unless the store holds what this
    * bridge put there. A view whose spec declares no hover selection, as the
    * no-data spec does not, is left without a listener. */
  def attachToView(view: js.Dynamic): Unit =
    inView = Set.empty
    val handler: js.Function2[String, js.Dynamic, Unit] = { (_, _) =>
      val hovered = ChartHoverBridge.parseSelectionStore(view.data(ChartHoverBridge.HoverStore))
      if hovered != inView then
        inView = hovered
        hoveredCurves.set(hovered)
    }
    currentHandler = JsBoundary.orElse(js.undefined: js.UndefOr[js.Function2[String, js.Dynamic, Unit]]) {
      view.addSignalListener(LECSpecBuilder.HoverParamName, handler)
      handler
    }

  /** Remove the listener `attachToView` added, where it added one. */
  def detachFromView(view: js.Dynamic): Unit =
    currentHandler.foreach { h =>
      JsBoundary.orElse(()) { view.removeSignalListener(LECSpecBuilder.HoverParamName, h); () }
      currentHandler = js.undefined
    }

  /** Put the curves of `curves` that the view draws into its hover store. A
    * curve the view does not draw is left out, because a store naming a
    * series the chart lacks dims every curve it has. A view with no hover
    * store takes nothing. */
  def pushToView(view: js.Dynamic, curves: Set[CurveKey]): Unit =
    val drawn = curves.intersect(ChartHoverBridge.curvesDrawnIn(view))
    if drawn != inView then
      inView = drawn
      JsBoundary.orElse(()) {
        view.data(ChartHoverBridge.HoverStore, ChartHoverBridge.buildSelectionStore(drawn)).run(); ()
      }


/** The reads and writes of a Vega view's hover selection. Every cast at the
  * Vega boundary is in here, guarded by `JsBoundary.orElse` (ADR-033 §4). */
object ChartHoverBridge:

  /** The data set holding the LEC chart's hover selection. */
  private val HoverStore: String = VegaSpecShared.hoverStoreName(LECSpecBuilder.HoverParamName)

  /** The curves the view's colour scale holds. None for a view with no colour
    * scale, as the no-data spec has none, and none for an Overlay series id,
    * which names no curve of a card.
    *
    * {{{
    * // the scale's domain is ["01HX…", "01HX…~A@s1"]
    * curvesDrawnIn(view)   // Set(CurveKey(01HX…, Inherent))
    * }}}
    */
  def curvesDrawnIn(view: js.Dynamic): Set[CurveKey] =
    JsBoundary.orElse(Set.empty[CurveKey]) {
      view.scale("color").domain().asInstanceOf[js.Array[String]].toSet.flatMap { seriesId =>
        LECSpecBuilder.curveKeyOf(seriesId)
      }
    }

  /** The curves a selection store names: one per entry whose first value is
    * a series id `LECSpecBuilder.curveKeyOf` reads. No curves for any other
    * shape. `parseSelectionStore(buildSelectionStore(cs)) == cs`. */
  def parseSelectionStore(store: js.Dynamic): Set[CurveKey] =
    JsBoundary.orElse(Set.empty[CurveKey]) {
      store.asInstanceOf[js.Array[js.Dynamic]].toSet.flatMap { entry =>
        entry.values.asInstanceOf[js.Array[String]].headOption.flatMap(LECSpecBuilder.curveKeyOf)
      }
    }

  /** A Vega selection store naming `curves`, one entry per curve, or an empty
    * store for none.
    *
    * The entry format is Vega-Lite's for a point selection:
    * `{fields: [{field: "curveId", type: "E"}], values: ["<series id>"]}`.
    * Vega tests a datum against every entry and takes their union.
    */
  def buildSelectionStore(curves: Set[CurveKey]): js.Array[js.Any] =
    js.Array(curves.toSeq.map { curve =>
      js.Dynamic.literal(
        "fields" -> js.Array(js.Dynamic.literal("field" -> VegaSpecShared.SeriesIdField, "type" -> "E")),
        "values" -> js.Array(LECSpecBuilder.seriesIdOf(curve))
      ): js.Any
    }*)
