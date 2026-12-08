package app.components

import com.raquo.laminar.api.L.*
import com.raquo.airstream.web.DomEventStream
import org.scalajs.dom

/** What a popover positioned in the viewport needs: where it opens, and what
  * closes it.
  *
  * A popover inside a slot card is positioned in the viewport (`position:
  * fixed`), because the card's `overflow: hidden` would cut off a child
  * positioned inside it. A fixed position does not follow the card when
  * content scrolls under it, so any scroll closes the popover.
  */
object Popover:

  /** The gap in pixels between a trigger's lower edge and its popover. Chosen
    * by this project. */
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
    val box  = trigger.getBoundingClientRect()
    val left = math.max(0.0, math.min(box.left, dom.window.innerWidth - widthPx))
    (left, box.bottom + GapPx)

  /** Closes `open` on a click anywhere in the document and on any scroll. The
    * flag is sampled with the event, so a closed popover is not written again.
    * The scroll listener is capture-phase: scroll events do not bubble, so a
    * bubble-phase document listener would never see an inner container
    * scrolling. */
  def dismissal(open: Var[Boolean]): List[Modifier[HtmlElement]] =
    List(
      documentEvents(_.onClick).sample(open.signal).filter(identity) --> { _ => open.set(false) },
      DomEventStream[dom.Event](dom.document, "scroll", useCapture = true)
        .sample(open.signal).filter(identity) --> { _ => open.set(false) }
    )
