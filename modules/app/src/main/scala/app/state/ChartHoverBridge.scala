package app.state

import com.raquo.laminar.api.L.*

import scala.scalajs.js

import app.chart.{CurveKey, LECSpecBuilder}
import app.core.JsBoundary

/** Bidirectional hover bridge between the Vega chart and a Laminar card.
  *
  * Manages the shared `hoveredCurves` state and provides feedback-loop-safe
  * communication between the Vega signal system and Laminar reactive state.
  *
  * The guard field `externallySet` prevents hover echo:
  *   - Card → Chart: sets `externallySet` before pushing to Vega
  *   - Chart → Card: the signal listener ignores values matching `externallySet`
  */
final class ChartHoverBridge:

  /** The curves currently hovered, shared between the chart and the card. A
    * cell names one curve, a row's name every curve its node has drawn. */
  val hoveredCurves: Var[Set[CurveKey]] = Var(Set.empty)

  /** The curves last pushed to Vega, so their echo is not written back. */
  private var externallySet: Set[CurveKey] = Set.empty

  private var currentHandler: js.UndefOr[js.Function2[String, js.Dynamic, Unit]] = js.undefined

  /** Attach a signal listener to the Vega view for Chart → Card hover.
    *
    * Listens to the `"hover"` signal. On change, parses the selection value
    * into the curves it names and writes them to `hoveredCurves`, unless they
    * were pushed by `pushToView`.
    */
  def attachToView(view: js.Dynamic): Unit =
    val handler: js.Function2[String, js.Dynamic, Unit] = { (_, value) =>
      val hovered = ChartHoverBridge.parseHoverSignal(value)
      if hovered != externallySet then
        hoveredCurves.set(hovered)
    }
    currentHandler = handler
    view.addSignalListener("hover", handler)

  /** Remove the signal listener from the Vega view.
    *
    * Called during cleanup before re-embed or unmount.
    */
  def detachFromView(view: js.Dynamic): Unit =
    currentHandler.foreach { h =>
      view.removeSignalListener("hover", h)
      currentHandler = js.undefined
    }

  /** Push a hover state from Laminar to Vega (Card → Chart).
    *
    * Builds a selection store and sets it on the Vega view via
    * `view.signal("hover_store", store).run()`. Sets the guard field before
    * running to prevent the signal listener from echoing.
    */
  def pushToView(view: js.Dynamic, curves: Set[CurveKey]): Unit =
    val store = ChartHoverBridge.buildSelectionStore(curves)
    externallySet = curves
    view.signal("hover_store", store).run()


/** Named pure functions for Vega JS boundary parsing.
  *
  * `parseHoverSignal` and `buildSelectionStore` encapsulate all
  * `asInstanceOf` casts at the Vega JS boundary and are independently
  * unit-testable.
  */
object ChartHoverBridge:

  /** The curves a Vega selection signal value names: one per entry whose
    * first value is a series id `LECSpecBuilder.curveKeyOf` reads.
    *
    * Returns no curves on unexpected shapes — never throws. Encapsulates
    * `asInstanceOf` casts at the Vega JS boundary, guarded by
    * `JsBoundary.orElse` (ADR-033 §4).
    */
  def parseHoverSignal(value: js.Dynamic): Set[CurveKey] =
    JsBoundary.orElse(Set.empty[CurveKey]) {
      value.asInstanceOf[js.Array[js.Dynamic]].toSet.flatMap { entry =>
        entry.values.asInstanceOf[js.Array[String]].headOption.flatMap(LECSpecBuilder.curveKeyOf)
      }
    }

  /** A Vega selection store naming `curves`, one entry per curve, or an empty
    * store for none.
    *
    * The entry format matches Vega-Lite point selection internals:
    * `{fields: [{field: "curveId", type: "E"}], values: ["<series id>"]}`.
    * Vega tests a datum against every entry and takes their union.
    */
  def buildSelectionStore(curves: Set[CurveKey]): js.Array[js.Any] =
    js.Array(curves.toSeq.map { curve =>
      js.Dynamic.literal(
        "fields" -> js.Array(js.Dynamic.literal("field" -> "curveId", "type" -> "E")),
        "values" -> js.Array(LECSpecBuilder.seriesIdOf(curve))
      ): js.Any
    }*)
