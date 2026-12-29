package app.chart

import scala.scalajs.js

import zio.test.*

/** Pure tests for the opacity rules: text drawn for the hovered curve only,
  * and the matches highlight. Also for a chart's size. */
object VegaSpecSharedSpec extends ZIOSpecDefault:

  private val HoverName = "hover"

  private val link = VegaSpecShared.HoverLink(HoverName, LecAnnotation.Labels)

  private val opacity = VegaSpecShared.hoveredOnlyOpacity("!showAAL", link)

  private val conditions = opacity.condition.asInstanceOf[js.Array[js.Dynamic]].toList

  private val ruleConditions =
    VegaSpecShared.hoverOpacityConditions("false", HoverName).condition.asInstanceOf[js.Array[js.Dynamic]].toList

  def spec = suite("VegaSpecShared")(
    suite("hoveredSeriesOpacity")(

      test("it names the selection and no switch signal: full for the hovered series, none otherwise") {
        val seriesOpacity = VegaSpecShared.hoveredSeriesOpacity(HoverName)
        val text          = js.JSON.stringify(seriesOpacity)
        assertTrue(
          seriesOpacity.condition.param.asInstanceOf[String] == HoverName,
          seriesOpacity.condition.value.asInstanceOf[Int] == 1,
          seriesOpacity.value.asInstanceOf[Int] == 0,
          LecAnnotation.values.forall(a => !text.contains(a.signalName))
        )
      }
    ),
    suite("hoveredOnlyOpacity")(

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
          hovered.param.asInstanceOf[String] == HoverName,
          hovered.empty.asInstanceOf[Boolean] == false,
          hovered.value.asInstanceOf[Int] == 1
        )
      }
    ),
    suite("the matches highlight")(

      test("the fade test reads the Matches signal, the matched series param and the row's series id") {
        val test = VegaSpecShared.fadedByHighlightTest
        assertTrue(
          test.startsWith(LecAnnotation.Matches.signalName),
          test.contains(s"length(${VegaSpecShared.MatchedSeriesParam}) > 0"),
          test.contains(s"indexof(${VegaSpecShared.MatchedSeriesParam}, datum.${VegaSpecShared.SeriesIdField}) < 0")
        )
      },

      test("the resting test holds while nothing is hovered and the highlight does not fade the row") {
        assertTrue(
          VegaSpecShared.restingTest(HoverName) ==
            s"${VegaSpecShared.hoverStoreEmptyTest(HoverName)} && !(${VegaSpecShared.fadedByHighlightTest})"
        )
      },

      test("a rule is full while its series is hovered, and otherwise while the resting test holds") {
        assertTrue(
          ruleConditions(1).param.asInstanceOf[String] == HoverName,
          ruleConditions.last.test.asInstanceOf[String] == VegaSpecShared.restingTest(HoverName),
          ruleConditions.last.value.asInstanceOf[Int] == 1
        )
      }
    ),

    suite("sizeField")(

      test("a responsive chart fills its box, and any other has its size in pixels") {
        assertTrue(
          VegaSpecShared.sizeField(responsive = true, pixels = 460).asInstanceOf[String] == "container",
          VegaSpecShared.sizeField(responsive = false, pixels = 460).asInstanceOf[Int] == 460
        )
      }
    )
  )
