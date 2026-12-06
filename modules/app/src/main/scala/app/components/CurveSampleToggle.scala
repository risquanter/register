package app.components

import com.raquo.laminar.api.L
import com.raquo.laminar.api.L.*

import app.chart.GridColumn
import com.risquanter.register.domain.data.iron.HexColor.HexColor

/** A node row's cell control: a button showing a short line with `column`'s
  * marker in `colour` while `on`, and an empty outline with the marker faint
  * otherwise. A click reports the state wanted. Owns no state.
  *
  * The marker is the text the column header shows, and the line and the
  * outline are drawn by the stylesheet block "Curve sample toggle". A button
  * keeps keyboard toggling and the disabled state, and `aria-pressed` says
  * whether its box is checked.
  *
  * {{{
  * // on = true, colour = #2a9d8f, column = Residual
  * // draws ─▲─ in #2a9d8f; a click calls onSet(false)
  * }}}
  */
object CurveSampleToggle:

  def apply(
    column:   GridColumn,
    on:       Signal[Boolean],
    colour:   Signal[Option[HexColor]],
    disabled: Signal[Boolean],
    tooltip:  Signal[String],
    onSet:    Boolean => Unit
  ): HtmlElement =
    button(
      tpe := "button",
      cls := "curve-sample",
      cls("curve-sample--on") <-- on,
      // ARIA spells the two states "true" and "false", as Boolean does.
      aria.pressed <-- on.map(_.toString),
      L.disabled <-- disabled,
      title <-- tooltip,
      styleAttr <-- colour.map(_.fold("")(hex => s"--curve-colour: ${hex.value};")),
      onClick.compose(_.sample(on)) --> { current => onSet(!current) },
      span(cls := "curve-sample-line"),
      span(cls := "curve-sample-marker", GridColumn.glyph(column))
    )
