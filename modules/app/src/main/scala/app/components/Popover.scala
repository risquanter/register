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

  /** A rectangle in viewport pixels. */
  final case class Rect(left: Double, top: Double, width: Double, height: Double)

  /** A width and a height in pixels. */
  final case class Extent(width: Double, height: Double)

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
    (leftEdge(box.left, widthPx, dom.window.innerWidth), box.bottom + GapPx)

  /** The left and top edge of a box of size `box` opened beside `trigger` in a
    * window of size `viewport`. The box opens above the trigger where it fits,
    * below where it fits only there, and otherwise on the side with more room.
    * Its left edge is the trigger's, moved left as far as the window's right
    * edge requires, and never left of the window. Its top edge is kept inside
    * the window, so a box that fits on neither side is still drawn in full.
    *
    * {{{
    * val window = Extent(1000.0, 800.0)
    * val box    = Extent(240.0, 60.0)
    * placeBeside(Rect(100.0, 300.0, 20.0, 20.0), box, window)   // (100.0, 236.0), above
    * placeBeside(Rect(100.0, 30.0, 20.0, 20.0), box, window)    // (100.0, 54.0), below
    * placeBeside(Rect(900.0, 300.0, 20.0, 20.0), box, window)   // (760.0, 236.0), moved left
    * }}}
    */
  def placeBeside(trigger: Rect, box: Extent, viewport: Extent): (Double, Double) =
    val triggerBottom = trigger.top + trigger.height
    val roomAbove     = trigger.top - GapPx
    val roomBelow     = viewport.height - triggerBottom - GapPx
    val above         = trigger.top - GapPx - box.height
    val below         = triggerBottom + GapPx
    val top = (box.height <= roomAbove, box.height <= roomBelow) match
      case (true, _)      => above
      case (false, true)  => below
      case (false, false) => if roomAbove >= roomBelow then above else below
    val lowestTop = math.max(0.0, viewport.height - box.height)
    (leftEdge(trigger.left, box.width, viewport.width), math.max(0.0, math.min(top, lowestTop)))

  /** `element`'s rectangle in the viewport. */
  private[components] def rectOf(element: dom.Element): Rect =
    val box = element.getBoundingClientRect()
    Rect(box.left, box.top, box.width, box.height)

  /** `element`'s laid-out size. */
  private[components] def extentOf(element: dom.html.Element): Extent =
    Extent(element.offsetWidth, element.offsetHeight)

  /** The size of the browser window's content area. */
  private[components] def viewport: Extent =
    Extent(dom.window.innerWidth, dom.window.innerHeight)

  /** A box's left edge at `left`, kept inside a window `viewportWidth` wide
    * for a box `widthPx` wide. `anchorBelow` and `placeBeside` both read it. */
  private def leftEdge(left: Double, widthPx: Double, viewportWidth: Double): Double =
    math.max(0.0, math.min(left, viewportWidth - widthPx))

  /** Every scroll in the document, inner containers included. The listener
    * is capture-phase, because a scroll event does not bubble: a bubble-phase
    * document listener would never see an inner container scrolling.
    * `dismissal` and the reason box of `FormInputs` both read it. It is
    * built at its first use, so the object's pure functions load where no
    * document exists. */
  lazy val documentScrolls: EventStream[dom.Event] =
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
