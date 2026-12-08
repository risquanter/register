package app.components

import com.raquo.laminar.api.L.*

import com.risquanter.register.domain.data.iron.HexColor.HexColor

import app.chart.{CardPalette, PaletteData}

/** A slot card's header colours, made clickable: two joined swatches, the
  * Inherent family's and the Residual family's, inside one outline. Clicking
  * either opens a list of the palettes, each shown as the same joined pair with
  * its name and a strip of the six user-column families it also sets, plus
  * "↺ Auto" to reset to the slot's default palette. A palette is chosen whole,
  * so the two swatches are one control. Colour identity is per slot, not per
  * branch — two slots may deliberately hold the same palette.
  *
  * The popover is positioned in the viewport and closed as `Popover` states.
  *
  * Owns only the local popover-open flag and the popover's position; the
  * palette itself lives in the caller's `Var` (ADR-019 Pattern 2 — this child
  * emits via callbacks). Clicks stop propagating — the swatches sit inside the
  * card header whose own click toggles collapse.
  */
object SlotPalettePicker:

  /** Popover width used for the right-edge clamp, kept generous rather than
    * measured (the element doesn't exist yet at the moment the position is
    * computed). Chosen by this project to fit the longest palette label beside
    * its pair and its strip. */
  private val PopoverWidthPx: Double = 300.0

  private val TriggerTooltip: String = "Card colours: Inherent and Residual…"
  private val ResetLabel: String     = "↺ Auto"

  /** One half of a joined pair, filled with `colour`. */
  private def half(colour: Signal[HexColor]): HtmlElement =
    span(cls := "slot-palette-half", backgroundColor <-- colour.map(_.value))

  /** The swatches of a palette's Inherent and Residual families, side by side
    * inside one outline. */
  private def pair(palette: Signal[CardPalette], extraCls: String): HtmlElement =
    span(
      cls := s"slot-palette-pair $extraCls",
      half(palette.map(p => PaletteData.familySwatch(p.inherent))),
      half(palette.map(p => PaletteData.familySwatch(p.residual)))
    )

  /** The swatches of the six user-column families a palette sets. */
  private def userStrip(palette: CardPalette): HtmlElement =
    span(
      cls := "slot-palette-strip",
      palette.user.map { family =>
        span(cls := "slot-palette-strip-cell", backgroundColor := PaletteData.familySwatch(family).value)
      }
    )

  /** @param current  The palette this slot currently renders with — the
    *                 trigger's own colours and the active-row highlight.
    * @param onSelect Emitted with the chosen palette when a row is clicked.
    * @param onReset  Emitted when "↺ Auto" is clicked (caller restores its
    *                 slot default). */
  def apply(
    current:  Signal[CardPalette],
    onSelect: CardPalette => Unit,
    onReset:  () => Unit
  ): HtmlElement =
    val open: Var[Boolean] = Var(false)
    // Viewport coordinates for the fixed-position popover, captured from the
    // trigger's bounding box on the click that opens it.
    val anchor: Var[(Double, Double)] = Var((0.0, 0.0))
    span(
      cls := "slot-palette-picker",
      Popover.dismissal(open),
      pair(current, "slot-palette-trigger").amend(
        title := TriggerTooltip,
        inContext { trigger =>
          onClick.stopPropagation --> { _ =>
            anchor.set(Popover.anchorBelow(trigger.ref, PopoverWidthPx))
            open.update(!_)
          }
        }
      ),
      child.maybe <-- open.signal.map {
        case false => None
        case true  =>
          Some(div(
            cls := "slot-palette-popover",
            styleAttr <-- anchor.signal.map { (left, top) => s"left: ${left}px; top: ${top}px;" },
            onClick.stopPropagation --> { _ => () },
            div(
              cls := "slot-palette-rows",
              CardPalette.values.toSeq.map { palette =>
                div(
                  cls := "slot-palette-row",
                  cls("slot-palette-row--active") <-- current.map(_ == palette),
                  pair(Val(palette), ""),
                  span(cls := "slot-palette-label", palette.label),
                  userStrip(palette),
                  onClick.stopPropagation --> { _ =>
                    onSelect(palette)
                    open.set(false)
                  }
                )
              }
            ),
            button(
              cls := "swatch-reset-btn",
              ResetLabel,
              onClick.stopPropagation --> { _ =>
                onReset()
                open.set(false)
              }
            )
          ))
      }
    )
