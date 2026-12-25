package app.components

import com.raquo.laminar.api.L
import com.raquo.laminar.api.L.*

import app.chart.GridColumn
import com.risquanter.register.domain.data.iron.HexColor.HexColor

/** A node cell's control in a card's table, which draws or hides one curve: a
  * button showing a short line with `column`'s marker in `colour` while `on`,
  * and an empty outline with the marker faint otherwise. A click reports the
  * state wanted. Owns no state.
  *
  * The marker is the text the column header shows, and the line and the
  * outline are drawn by the stylesheet block "Curve sample toggle". A button
  * keeps keyboard toggling and the disabled state, and `aria-pressed` says
  * which of the two states it is in.
  *
  * {{{
  * // on = true, colour = #2a9d8f, column = Residual
  * // draws ─▲─ in #2a9d8f; a click calls onSet(false)
  * }}}
  */
object CurveSampleToggle:

  /** The values of `aria-pressed`, a contract with ARIA. */
  private val PressedOn: String  = "true"
  private val PressedOff: String = "false"

  private def pressed(on: Boolean): String = on match
    case true  => PressedOn
    case false => PressedOff

  /** @param on Whether the control is checked */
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
      aria.pressed <-- on.map(pressed),
      L.disabled <-- disabled,
      title <-- tooltip,
      styleAttr <-- colour.map(_.fold("")(hex => s"--curve-colour: ${hex.value};")),
      onClick.compose(_.sample(on)) --> { current => onSet(!current) },
      span(cls := "curve-sample-line"),
      span(cls := "curve-sample-marker", GridColumn.glyph(column))
    )
