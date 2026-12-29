package app.chart

import scala.scalajs.js

import com.risquanter.register.domain.data.iron.HexColor.HexColor

/** Shared Vega-Lite building blocks for every chart surface (LEC chart +
  * distribution preview): the dark theme, the loss-axis label formatting,
  * datum-driven vertical rule/label annotation layers, and the no-data spec.
  */
object VegaSpecShared:

  /** Text sizes in pixels, chosen by this project by eye for a chart that
    * fills a large screen: the text drawn on the chart, the axis and legend
    * labels, and the axis, legend and chart titles. */
  val LabelFontSize: Int     = 16
  val AxisLabelFontSize: Int = 14
  val TitleFontSize: Int     = 15

  /** The opacity of a curve, or of its rule, while another curve is hovered.
    * Chosen by this project. */
  val DimmedOpacity: Double = 0.2

  /** The width in pixels of a hovered curve's line and of its rules. Chosen by
    * this project: on dark shades the opacity change alone is hard to see. */
  val HoveredStrokeWidth: Double = 3.0

  /** A rule's width in pixels while its curve is not hovered. Chosen by this
    * project. */
  private val RuleStrokeWidth: Double = 1.0

  /** The width in pixels of a chart given a fixed size and no width, on every
    * chart surface. Chosen by this project. */
  val DefaultChartWidth: Int = 950

  /** The Vega-Lite schema every spec names, fixed by the Vega-Lite version the
    * app embeds. */
  val SchemaUrl: String = "https://vega.github.io/schema/vega-lite/v6.json"

  /** The app's own font stack, so Vega text does not fall back to a generic
    * default that differs from the rest of the UI. */
  private val FontStack: String = "'Geist', ui-sans-serif, system-ui, -apple-system, sans-serif"

  /** The dark theme's colours, chosen by this project to match the app's
    * stylesheet: titles and legend text, tick labels (bright enough against the
    * dark background), grid lines, axis lines and ticks, and the no-data text. */
  private val TitleColor: HexColor       = PaletteData.hex("#e6e8e8")
  private val TickLabelColor: HexColor   = PaletteData.hex("#c8ced0")
  private val GridColor: HexColor        = PaletteData.hex("#1c2225")
  private val AxisLineColor: HexColor    = PaletteData.hex("#4a5a5e")
  private val EmptyMessageColor: HexColor = PaletteData.hex("#b0b8b8")

  /** The gap in pixels added to a font size to give the line height of stacked
    * annotation text. Chosen by this project. */
  private val LineGap: Int = 3

  /** The default offset in pixels of an annotation's text from its rule.
    * Chosen by this project. */
  private val TextOffset: Int = 4

  /** The default size in pixels of the text shown in place of a chart. Chosen
    * by this project. */
  private val EmptyMessageFontSize: Int = 11

  /** App dark-theme Vega config — font stack, label/title colours and sizes.
    * Single source of truth for all chart surfaces. `.value` at the Vega edge. */
  def darkConfig: js.Dynamic =
    js.Dynamic.literal(
      "font"   -> FontStack,
      "legend" -> js.Dynamic.literal(
        "disable"       -> false,
        "labelColor"    -> (TitleColor.value: String),
        "titleColor"    -> (TitleColor.value: String),
        "labelFontSize" -> AxisLabelFontSize,
        "titleFontSize" -> TitleFontSize
      ),
      "axis" -> js.Dynamic.literal(
        "grid"          -> true,
        "gridColor"     -> (GridColor.value: String),
        "labelColor"    -> (TickLabelColor.value: String),
        "titleColor"    -> (TitleColor.value: String),
        "domainColor"   -> (AxisLineColor.value: String),
        "tickColor"     -> (AxisLineColor.value: String),
        "labelFontSize" -> AxisLabelFontSize,
        "titleFontSize" -> TitleFontSize
      ),
      "title" -> js.Dynamic.literal("color" -> (TitleColor.value: String), "fontSize" -> TitleFontSize)
    )

  /** How a spec's annotations follow its hover selection: the selection's
    * name, and the toggle whose signal shows their text. The host spec
    * declares both. */
  final case class HoverLink(selection: String, labels: LecAnnotation)

  /** The titles of the loss axis and of the probability axis, and the probability
    * axis's d3 format (a percentage with one decimal, trailing zeros dropped),
    * shared by every chart surface. */
  val LossAxisTitle: String         = "Loss"
  val ProbabilityAxisTitle: String  = "Probability"
  val ProbabilityAxisFormat: String = ".1~%"

  /** X-axis `labelExpr` shared by all loss axes, so annotation labels and axes
    * never disagree across chart surfaces. A loss carries no unit, so the label
    * abbreviates by magnitude and adds no currency sign. */
  val lossAxisLabelExpr: String =
    "if(datum.value >= 1e9, format(datum.value / 1e9, ',.1~f') + 'B', " +
      "if(datum.value >= 1e6, format(datum.value / 1e6, ',.1~f') + 'M', " +
      "if(datum.value >= 1e3, format(datum.value / 1e3, ',.0f') + 'K', " +
      "format(datum.value, ',.0f'))))"

  /** One vertical rule + its stacked text label, as data.
    *
    * @param labelLines Rendered as stacked lines (Vega text marks treat an
    *   array datum as one line per element) — a narrow column of text hugging
    *   the rule overlaps far less than a single long line when several rules
    *   sit close together.
    * @param dashed Dashed reads as "a threshold" (percentile), solid as "a
    *   central value" (AAL) — the distinction cat-modeling exhibits commonly
    *   use to tell a mean apart from a percentile at a glance.
    * @param visibilityKey The annotation-toggle signal name gating this datum
    *   — the host spec must declare a param of that name (the LEC chart's
    *   `LecAnnotation.signalName`s); `None` = always visible and no signal
    *   requirement.
    * @param seriesId The chart series this annotation belongs to (its hover
    *   identity, matched against the hover selection's `curveId` field);
    *   `None` = not hover-linked (distribution anchors).
    */
  final case class VerticalRuleDatum(
      x: Double,
      labelLines: Seq[String],
      ruleColor: HexColor,
      textColor: HexColor,
      dashed: Boolean,
      visibilityKey: Option[String],
      seriesId: Option[String]
  )

  /** Opacity expr mapping a datum's `toggle` field to its signal — chained
    * over exactly the toggle keys present in the data, so the emitted spec
    * references only the signals the data demands (Vega resolves every
    * signal name in an expression at spec-parse time, reachable or not; a
    * name the host spec doesn't declare fails the whole parse). A datum
    * without a toggle falls through to visible; no toggled datum at all
    * means no expression — `None`. */
  private def toggleOpacityExpr(toggleKeys: Vector[String]): Option[String] =
    Option.when(toggleKeys.nonEmpty)(
      toggleKeys
        .map(k => s"datum.toggle == '$k' ? ($k ? 1 : 0)")
        .mkString("", " : ", " : 1")
    )

  /** Boolean form of the same chain — true when the datum's toggle is OFF
    * (used as the "hidden" test in the hover-aware condition list); the
    * constant `false` (never hidden) when no datum carries a toggle. */
  private def toggleHiddenExpr(toggleKeys: Vector[String]): String =
    toggleKeys match
      case Vector() => "false"
      case keys =>
        keys
          .map(k => s"datum.toggle == '$k' ? !$k")
          .mkString("", " : ", " : false")

  /** The field every chart row names its series by, and the field a hover
    * selection matches on. The rows, the selection and the selection store's
    * entries must spell it alike. */
  val SeriesIdField: String = "curveId"

  /** The data set Vega-Lite keeps a point selection's entries in, a contract
    * with Vega-Lite: the selection's name followed by `_store`. */
  def hoverStoreName(hoverParam: String): String = s"${hoverParam}_store"

  /** Expr: the hover selection's store is empty (nothing hovered). */
  def hoverStoreEmptyTest(hoverParam: String): String =
    s"length(data('${hoverStoreName(hoverParam)}')) == 0"

  /** The param holding the ids of the series the matches highlight keeps at
    * full strength. A name of this project's, shared by the spec that declares
    * the param and the expressions that read it. */
  val MatchedSeriesParam: String = "matchedSeries"

  /** Expr: the matches highlight fades this row. It is on, the chart draws a
    * matched series, and this row's series is not one.
    *
    * {{{
    * // matchedSeries = ["01HX…"], the highlight on
    * // a row of series "01HX…"    -> false
    * // a row of series "01HY…~A"  -> true
    * // matchedSeries = []          -> false for every row
    * }}}
    */
  val fadedByHighlightTest: String =
    s"${LecAnnotation.Matches.signalName} && length($MatchedSeriesParam) > 0 && " +
      s"indexof($MatchedSeriesParam, datum.$SeriesIdField) < 0"

  /** Expr: nothing is hovered, and the matches highlight does not fade this
    * row. */
  def restingTest(hoverParam: String): String =
    s"${hoverStoreEmptyTest(hoverParam)} && !($fadedByHighlightTest)"

  /** The hover-follow opacity object shared by every hover-linked annotation
    * layer — hidden by its own toggle, full when its series is hovered, full
    * while nothing is hovered and the matches highlight does not fade it,
    * dimmed otherwise (first matching condition wins, mirroring the line
    * layer's own conditions). The spec that uses it declares the matches
    * signal and `MatchedSeriesParam`. */
  def hoverOpacityConditions(hiddenTest: String, hoverParam: String): js.Dynamic =
    js.Dynamic.literal(
      "condition" -> js.Array[js.Any](
        js.Dynamic.literal("test" -> hiddenTest, "value" -> 0),
        js.Dynamic.literal("param" -> hoverParam, "empty" -> false, "value" -> 1),
        js.Dynamic.literal("test" -> restingTest(hoverParam), "value" -> 1)
      ),
      "value" -> DimmedOpacity
    )

  /** The opacity of text drawn for the hovered series only: none where
    * `hiddenTest` holds or the labels toggle is off, full for the hovered
    * series, none otherwise. So nothing hovered draws no text.
    *
    * {{{
    * hoveredOnlyOpacity("!showAAL", HoverLink("hover", LecAnnotation.Labels))
    * // conditions: !showAAL -> 0, !showLabels -> 0, hovered -> 1; otherwise 0
    * }}}
    */
  def hoveredOnlyOpacity(hiddenTest: String, link: HoverLink): js.Dynamic =
    js.Dynamic.literal(
      "condition" -> js.Array[js.Any](
        js.Dynamic.literal("test" -> hiddenTest, "value" -> 0),
        js.Dynamic.literal("test" -> s"!${link.labels.signalName}", "value" -> 0),
        js.Dynamic.literal("param" -> link.selection, "empty" -> false, "value" -> 1)
      ),
      "value" -> 0
    )

  /** The opacity of a mark drawn for the hovered series only, whatever the
    * switches say: full for the hovered series, none otherwise.
    *
    * {{{
    * hoveredSeriesOpacity("hover")   // condition: hovered -> 1; otherwise 0
    * }}}
    */
  def hoveredSeriesOpacity(selection: String): js.Dynamic =
    js.Dynamic.literal(
      "condition" -> js.Dynamic.literal("param" -> selection, "empty" -> false, "value" -> 1),
      "value"     -> 0
    )

  /** TWO layers — one rule layer + one text layer — covering ALL given data.
    * Colour, dash, label, and toggle visibility come from datum fields (via
    * mark-property exprs), so any number of annotations costs two layers, not
    * two per annotation. Text styling params default to the LEC chart's
    * values; the distribution preview passes its own.
    *
    * @param hover `Some(link)`: the rules follow the hover selection the same
    *   way the curves do — the hovered series' rules stay at full opacity,
    *   other series' dim, no hover = full unless the matches highlight fades
    *   the series — and the text is drawn for the hovered series only, while
    *   the labels toggle is on. Requires the spec to declare the selection
    *   over a `curveId` field (the LEC chart's `"hover"`), the toggle's
    *   signal, the matches signal and `MatchedSeriesParam`. `None`: toggle-only visibility —
    *   mandatory for a spec without that selection (the distribution preview),
    *   whose missing `<p>_store` dataset would otherwise fail expression
    *   evaluation. */
  def verticalRuleLayers(
      data: Vector[VerticalRuleDatum],
      fontSize: Int = LabelFontSize,
      textDx: Int = TextOffset,
      textDy: Int = TextOffset,
      baseline: String = "top",
      hover: Option[HoverLink]
  ): Seq[js.Dynamic] =
    if data.isEmpty then Seq.empty
    else
      val ruleValues = js.Array[js.Any]()
      val textValues = js.Array[js.Any]()
      data.foreach { d =>
        // "" matches no signal name, so the opacity chain falls through to
        // visible; likewise no real series id ever equals "". `.value` here
        // is the Vega edge — colours stay `HexColor` until this push.
        val toggle: String = d.visibilityKey.getOrElse("")
        val curveId: String = d.seriesId.getOrElse("")
        ruleValues.push(js.Dynamic.literal(
          "x"       -> d.x,
          "color"   -> (d.ruleColor.value: String),
          "dashed"  -> d.dashed,
          "toggle"  -> toggle,
          SeriesIdField -> curveId
        ))
        textValues.push(js.Dynamic.literal(
          "x"       -> d.x,
          "label"   -> js.Array(d.labelLines*),
          "color"   -> (d.textColor.value: String),
          "toggle"  -> toggle,
          SeriesIdField -> curveId
        ))
      }
      val xEnc = js.Dynamic.literal("field" -> "x", "type" -> "quantitative")

      // The toggle signals this data actually gates on — the visibility
      // expressions are built over exactly this set, so the host spec only
      // needs to declare the toggle params its own annotations use (and a
      // spec with untoggled annotations, like the distribution preview,
      // needs none).
      val toggleKeys: Vector[String] = data.flatMap(_.visibilityKey).distinct

      // The two visibility modes, decided once, decorations produced
      // together: toggle-only puts one opacity expr on the MARKS; hover-aware
      // puts the shared condition list and the thickness boost on the rule
      // ENCODING, and the hovered-only condition list on the text ENCODING.
      val (markOpacity, ruleOpacity, textOpacity, hoveredRuleWidth)
          : (Option[js.Dynamic], Option[js.Dynamic], Option[js.Dynamic], Option[js.Dynamic]) =
        hover match
          case None =>
            (toggleOpacityExpr(toggleKeys).map(e => js.Dynamic.literal("expr" -> e)), None, None, None)
          case Some(link) =>
            val hiddenTest = toggleHiddenExpr(toggleKeys)
            (None,
             Some(hoverOpacityConditions(hiddenTest, link.selection)),
             Some(hoveredOnlyOpacity(hiddenTest, link)),
             Some(js.Dynamic.literal(
               "condition" -> js.Array[js.Any](
                 js.Dynamic.literal("param" -> link.selection, "empty" -> false, "value" -> HoveredStrokeWidth)
               ),
               "value" -> RuleStrokeWidth
             )))

      val ruleMark = js.Dynamic.literal(
        "type"       -> "rule",
        "color"      -> js.Dynamic.literal("expr" -> "datum.color"),
        "strokeDash" -> js.Dynamic.literal("expr" -> "datum.dashed ? [4,4] : []")
      )
      val textMark = js.Dynamic.literal(
        "type"       -> "text",
        "align"      -> "left",
        "baseline"   -> baseline,
        "dx"         -> textDx,
        "dy"         -> textDy,
        "fontSize"   -> fontSize,
        "lineHeight" -> (fontSize + LineGap),
        "color"      -> js.Dynamic.literal("expr" -> "datum.color")
      )
      markOpacity.foreach { o =>
        ruleMark.updateDynamic("opacity")(o)
        textMark.updateDynamic("opacity")(o)
      }

      val ruleEncoding = js.Dynamic.literal("x" -> xEnc)
      val textEncoding = js.Dynamic.literal(
        "x"    -> xEnc,
        "text" -> js.Dynamic.literal("field" -> "label")
      )
      ruleOpacity.foreach(ruleEncoding.updateDynamic("opacity")(_))
      textOpacity.foreach(textEncoding.updateDynamic("opacity")(_))
      hoveredRuleWidth.foreach(ruleEncoding.updateDynamic("strokeWidth")(_))

      Seq(
        js.Dynamic.literal(
          "data"     -> js.Dynamic.literal("values" -> ruleValues),
          "mark"     -> ruleMark,
          "encoding" -> ruleEncoding
        ),
        js.Dynamic.literal(
          "data"     -> js.Dynamic.literal("values" -> textValues),
          "mark"     -> textMark,
          "encoding" -> textEncoding
        )
      )

  /** The Vega-Lite size that makes a chart fill its box, a contract with
    * Vega-Lite. */
  private val ContainerSize: String = "container"

  /** A chart dimension: the Vega value that fills the chart's box when
    * `responsive`, else `pixels`. */
  def sizeField(responsive: Boolean, pixels: Int): js.Any = responsive match
    case true  => ContainerSize
    case false => pixels

  /** Text-only spec for the no-data state. */
  def emptyMessageSpec(
      width: Int,
      height: Int,
      responsive: Boolean,
      message: String,
      fontSize: Int = EmptyMessageFontSize
  ): js.Dynamic =
    js.Dynamic.literal(
      "$schema"    -> SchemaUrl,
      "width"      -> sizeField(responsive, width),
      "height"     -> sizeField(responsive, height),
      "background" -> "transparent",
      "data"       -> js.Dynamic.literal("values" -> js.Array[js.Any]()),
      "mark"       -> js.Dynamic.literal("type" -> "text", "color" -> (EmptyMessageColor.value: String), "fontSize" -> fontSize),
      "encoding"   -> js.Dynamic.literal("text" -> js.Dynamic.literal("value" -> message)),
      "config"     -> darkConfig
    )
