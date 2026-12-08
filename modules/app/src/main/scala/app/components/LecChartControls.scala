package app.components

import com.raquo.laminar.api.L.*

import app.chart.{ChartParams, Interpolation, LecAnnotation}
import app.views.NoticeMessages

/** The LEC chart's control panel — a native, app-styled interpolation select
  * plus one switch per `LecAnnotation`, rendered as a left column beside the
  * chart.
  *
  * Pure derived view (ADR-019 Pattern 4): owns no state. It reads the current
  * `ChartParams` from a `Signal` and reports changes through callbacks; the
  * parent store is the single source of truth. Vega's own `bind` inputs are
  * not used, because they render inside the element Vega measures for width
  * and carry Vega's default styling.
  *
  * Rendered once per chart surface group and wired to the shared store's signal
  * and mutators, so it drives the single chart and every side-by-side panel at
  * once.
  */
object LecChartControls:

  private val InterpolationLabel: String = "Interpolation"
  private val NoTooltip: String          = ""

  /** @param params             Current control state.
    * @param matchesDrawn       Whether a card draws a curve of a node its last
    *                           query run matched. While it is false the
    *                           `Matches` switch is disabled.
    * @param onSetInterpolation Report a new interpolation mode.
    * @param onToggle           Report a flip of one control.
    */
  def apply(
    params: Signal[ChartParams],
    matchesDrawn: Signal[Boolean],
    onSetInterpolation: Interpolation => Unit,
    onToggle: LecAnnotation => Unit
  ): HtmlElement =
    div(
      cls := "lec-chart-controls",
      div(
        cls := "lec-controls-field",
        label(cls := "form-label", InterpolationLabel),
        select(
          cls := "form-input lec-controls-select",
          controlled(
            value <-- params.map(_.interpolation.signalValue),
            onInput.mapToValue --> { raw => onSetInterpolation(Interpolation.fromSignal(raw)) }
          ),
          Interpolation.values.toSeq.map(i => option(value := i.signalValue, i.label))
        )
      ),
      div(
        cls := "lec-controls-toggles",
        LecAnnotation.values.toSeq.map { a =>
          val (blocked, tooltip): (Signal[Boolean], Signal[String]) = a match
            case LecAnnotation.Matches =>
              (matchesDrawn.map(!_), matchesDrawn.map(if _ then NoTooltip else NoticeMessages.NoMatchesDrawn))
            case LecAnnotation.P90 | LecAnnotation.P95 | LecAnnotation.P99 | LecAnnotation.P995 |
                LecAnnotation.AAL | LecAnnotation.NoLoss | LecAnnotation.Labels =>
              (Val(false), Val(NoTooltip))
          Switch(a.label, params.map(_.annotations.contains(a)).distinct, blocked, tooltip, _ => onToggle(a))
        }
      )
    )
