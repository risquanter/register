package app.components

import com.raquo.laminar.api.L
import com.raquo.laminar.api.L.*

/** An on/off setting that takes effect at once: a native checkbox with the
  * switch role, drawn as a track and a thumb, with `text` beside it. A click
  * reports the state wanted. Owns no state (ADR-019 §5).
  */
object Switch:

  /** The ARIA role that makes a checkbox announce as a switch, a contract
    * with the browser's accessibility tree. */
  private val SwitchRole: String = "switch"

  /** @param text     The label beside the switch
    * @param on       Whether the setting is on
    * @param disabled Whether the switch refuses a click
    * @param tooltip  The hover text, empty for none
    * @param onSet    Report the state the click asks for
    */
  def apply(
    text:     String,
    on:       Signal[Boolean],
    disabled: Signal[Boolean],
    tooltip:  Signal[String],
    onSet:    Boolean => Unit
  ): HtmlElement =
    label(
      cls := "switch",
      title <-- tooltip,
      input(
        typ := "checkbox",
        role := SwitchRole,
        cls := "switch-input",
        L.disabled <-- disabled,
        controlled(
          checked <-- on,
          onInput.mapToChecked --> onSet
        )
      ),
      span(cls := "switch-track"),
      span(cls := "switch-text", text)
    )
