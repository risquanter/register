package app.components

import com.raquo.laminar.api.L.*

/** The CSS `display` value of an element while it is shown. Each case's
  * `css` is the CSS keyword, a contract with CSS. */
enum CssDisplay(val css: String):
  case Block    extends CssDisplay("block")
  case Flex     extends CssDisplay("flex")
  case TableRow extends CssDisplay("table-row")

object CssDisplay:
  /** The CSS `display` value that hides an element, a contract with CSS. */
  private val Hidden: String = "none"

  /** Binds the element's `display`: `shown` while `visible`, and hidden
    * otherwise. */
  def when(visible: Signal[Boolean], shown: CssDisplay): Modifier[HtmlElement] =
    display <-- visible.map { case true => shown.css; case false => Hidden }
