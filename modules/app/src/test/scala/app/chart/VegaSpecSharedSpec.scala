package app.chart

import scala.scalajs.js

import zio.test.*

/** Pure tests for the opacity rule of text drawn for the hovered curve only. */
object VegaSpecSharedSpec extends ZIOSpecDefault:

  private val link = VegaSpecShared.HoverLink("hover", LecAnnotation.Labels)

  private val opacity = VegaSpecShared.hoveredOnlyOpacity("!showAAL", link)

  private val conditions = opacity.condition.asInstanceOf[js.Array[js.Dynamic]].toList

  def spec = suite("VegaSpecShared.hoveredOnlyOpacity")(

    test("text with nothing hovered is not drawn: the value outside every condition is 0") {
      assertTrue(opacity.value.asInstanceOf[Int] == 0)
    },

    test("the annotation's own toggle and the Labels toggle each hide the text") {
      assertTrue(
        conditions.map(_.test.asInstanceOf[js.UndefOr[String]].toOption).flatten == List("!showAAL", "!showLabels"),
        conditions.take(2).forall(_.value.asInstanceOf[Int] == 0)
      )
    },

    test("the hovered curve's text is drawn at full opacity") {
      val hovered = conditions.last
      assertTrue(
        hovered.param.asInstanceOf[String] == "hover",
        hovered.empty.asInstanceOf[Boolean] == false,
        hovered.value.asInstanceOf[Int] == 1
      )
    }
  )
