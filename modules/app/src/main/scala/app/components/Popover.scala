package app.components

import com.raquo.laminar.api.L.*
import com.raquo.airstream.core.Source
import com.raquo.airstream.web.DomEventStream
import org.scalajs.dom

/** What a box positioned in the viewport needs: where it opens, what binds
  * its position, and what closes it.
  *
  * A popover inside a slot card is positioned in the viewport (`position:
  * fixed`), because the card's `overflow: hidden` would cut off a child
  * positioned inside it. A fixed position does not follow the card when
  * content scrolls under it, so any scroll closes the popover.
  */
object Popover:

  /** The gap in pixels between a trigger's edge and its box. Chosen by this
    * project. */
  private val GapPx: Double = 4.0

  /** Viewport coordinates for a popover opened under `trigger`: its left edge,
    * kept on screen for a popover `widthPx` wide, and its top.
    *
    * {{{
    * // a trigger at left 900 in a viewport 1000 wide, for a popover 240 wide
    * anchorBelow(trigger, 240.0)   // (760.0, trigger's bottom + 4)
    * }}}
    */
  def anchorBelow(trigger: dom.Element, widthPx: Double): (Double, Double) =
    val box = trigger.getBoundingClientRect()
    (leftEdge(box, widthPx), box.bottom + GapPx)

  /** Viewport coordinates for a box opened above `trigger`: its left edge,
    * kept on screen for a box `widthPx` wide, and the line its lower edge
    * stands on. CSS lifts the box by its own height. */
  def anchorAbove(trigger: dom.Element, widthPx: Double): (Double, Double) =
    val box = trigger.getBoundingClientRect()
    (leftEdge(box, widthPx), box.top - GapPx)

  /** A box's left edge at `box`'s left, kept on screen for a box `widthPx`
    * wide. `anchorBelow` and `anchorAbove` both read it. */
  private def leftEdge(box: dom.DOMRect, widthPx: Double): Double =
    math.max(0.0, math.min(box.left, dom.window.innerWidth - widthPx))

  /** Every scroll in the document, inner containers included. The listener
    * is capture-phase, because a scroll event does not bubble: a bubble-phase
    * document listener would never see an inner container scrolling.
    * `dismissal` and `FormInputs.blockableInViewport` both read it. */
  val documentScrolls: EventStream[dom.Event] =
    DomEventStream[dom.Event](dom.document, "scroll", useCapture = true)

  /** Binds a fixed-position box's left and top to `anchor`. */
  def fixedAt(anchor: Source[(Double, Double)]): Modifier[HtmlElement] =
    val at = anchor.toObservable
    Modifier[HtmlElement] { el =>
      (left <-- at.map((x, _) => s"${x}px")).apply(el)
      (top <-- at.map((_, y) => s"${y}px")).apply(el)
    }

  /** Closes `open` on a click anywhere in the document and on any scroll. The
    * flag is sampled with the event, so a closed popover is not written again. */
  def dismissal(open: Var[Boolean]): List[Modifier[HtmlElement]] =
    List(
      documentEvents(_.onClick).sample(open.signal).filter(identity) --> { _ => open.set(false) },
      documentScrolls.sample(open.signal).filter(identity) --> { _ => open.set(false) }
    )
