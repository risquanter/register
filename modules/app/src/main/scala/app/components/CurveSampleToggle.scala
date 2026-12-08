package app.components

import com.raquo.laminar.api.L
import com.raquo.laminar.api.L.*

import app.chart.GridColumn
import com.risquanter.register.domain.data.iron.HexColor.HexColor

/** A cell control of a card's table: a button showing a short line with
  * `column`'s marker in `colour` while `on`, and an empty outline with the
  * marker faint otherwise. While `partial`, the line and the marker are drawn
  * at half strength in a dashed outline. A click reports the state wanted.
  * Owns no state.
  *
  * The marker is the text the column header shows, and the line and the
  * outline are drawn by the stylesheet block "Curve sample toggle". A button
  * keeps keyboard toggling and the disabled state, and `aria-pressed` says
  * which of the three states it is in.
  *
  * {{{
  * // on = true, colour = #2a9d8f, column = Residual
  * // draws ─▲─ in #2a9d8f; a click calls onSet(false)
  * }}}
  */
object CurveSampleToggle:

  /** The values of `aria-pressed`, a contract with ARIA. */
  private val PressedOn: String    = "true"
  private val PressedOff: String   = "false"
  private val PressedMixed: String = "mixed"

  private def pressed(on: Boolean, partial: Boolean): String = (on, partial) match
    case (true, _)      => PressedOn
    case (false, true)  => PressedMixed
    case (false, false) => PressedOff

  /** @param on      Whether the control is checked
    * @param partial Whether what the control stands for holds in part: a
    *                mitigation applied at some of its nodes only
    */
  def apply(
    column:   GridColumn,
    on:       Signal[Boolean],
    partial:  Signal[Boolean],
    colour:   Signal[Option[HexColor]],
    disabled: Signal[Boolean],
    tooltip:  Signal[String],
    onSet:    Boolean => Unit
  ): HtmlElement =
    button(
      tpe := "button",
      cls := "curve-sample",
      cls("curve-sample--on") <-- on.combineWith(partial).map(_ || _),
      cls("curve-sample--partial") <-- partial,
      aria.pressed <-- on.combineWith(partial).map(pressed),
      L.disabled <-- disabled,
      title <-- tooltip,
      styleAttr <-- colour.map(_.fold("")(hex => s"--curve-colour: ${hex.value};")),
      onClick.compose(_.sample(on)) --> { current => onSet(!current) },
      span(cls := "curve-sample-line"),
      span(cls := "curve-sample-marker", GridColumn.glyph(column))
    )
