package app.chart

import scala.scalajs.js

import app.state.DistributionViewMode
import com.risquanter.register.domain.data.iron.HexColor.HexColor
import com.risquanter.register.domain.data.DistributionShape
import com.risquanter.register.http.responses.{DistributionPreviewPoint, DistributionPreviewResponse}

/** Client-side Vega-Lite v6 specification builder for distribution preview charts.
  *
  * Produces `js.Dynamic` specs ready for `vegaEmbed` for both PDF and CDF views.
  * Dark theme config comes from [[VegaSpecShared]], shared with the LEC chart.
  *
  * The `draft` parameter supplies the shape the author stated — the quantile
  * anchors of a metalog fit, or the two bounds of a lognormal — and the overlay
  * annotations are drawn from it.
  */
object DistributionSpecBuilder:

  /** The colour of the fitted curve, and the opacity of the density area under
    * it. Chosen by this project. */
  private val CurveColor: HexColor  = PaletteData.hex("#4a8a8e")
  private val AreaOpacity: Double   = 0.7

  /** A CDF anchor dot's colour and its area in square pixels. Chosen by this
    * project. */
  private val AnchorDotColor: HexColor = PaletteData.hex("#e6a35a")
  private val AnchorDotSize: Int     = 60

  /** The anchor labels' size in pixels, and their vertical offset from the
    * rule's top. Chosen by this project: smaller than the LEC chart's labels,
    * because the preview is smaller. */
  private val AnchorFontSize: Int = 11
  private val AnchorTextDy: Int   = -6

  /** The Vega text baseline of an anchor label, so the label sits above its
    * offset point. */
  private val AnchorBaseline: String = "alphabetic"

  /** The labels of a lognormal's two bounds, which the fit reads as the 5th
    * and the 95th percentile. */
  private val LowerBoundLabel: String = "P05"
  private val UpperBoundLabel: String = "P95"

  /** The size in pixels of the text shown in place of a chart. Chosen by this
    * project. */
  private val EmptyMessageFontSize: Int = 14

  private val EmptyMessage: String = "Enter distribution parameters to see a preview"

  /** The height in pixels of a preview given no height. Chosen by this
    * project. */
  private val DefaultHeight: Int = 300

  /** The title of the density view's value axis. */
  private val DensityAxisTitle: String = "Density"

  def build(
    response: DistributionPreviewResponse,
    viewMode: DistributionViewMode,
    draft:    Option[DistributionShape],
    width:    Int = VegaSpecShared.DefaultChartWidth,
    height:   Int = DefaultHeight
  ): js.Dynamic =
    if response.points.isEmpty then emptySpec(width, height)
    else viewMode match
      case DistributionViewMode.PDF => buildPdfSpec(response, draft, width, height)
      case DistributionViewMode.CDF => buildCdfSpec(response, draft, width, height)

  // ── Private builders ──────────────────────────────────────────

  private def buildPdfSpec(
    response: DistributionPreviewResponse,
    draft:    Option[DistributionShape],
    width:    Int,
    height:   Int
  ): js.Dynamic =
    val dataValues = makeDataValues(response.points)

    val mainLayer = js.Dynamic.literal(
      "mark" -> js.Dynamic.literal(
        "type"    -> "area",
        "color"   -> (CurveColor.value: String),
        "opacity" -> AreaOpacity
      ),
      "encoding" -> js.Dynamic.literal(
        "x" -> xEncoding(VegaSpecShared.LossAxisTitle),
        "y" -> js.Dynamic.literal(
          "field" -> "pdf",
          "type"  -> "quantitative",
          "title" -> DensityAxisTitle
        )
      )
    )

    val annotationLayers = anchorAnnotations(response, draft, DistributionViewMode.PDF)

    val allLayers = js.Array[js.Any]()
    allLayers.push(mainLayer)
    for i <- 0 until annotationLayers.length do allLayers.push(annotationLayers(i))

    js.Dynamic.literal(
      "$schema"    -> VegaSpecShared.SchemaUrl,
      "width"      -> width,
      "height"     -> height,
      "background" -> "transparent",
      "autosize"   -> "fit",
      "data"       -> js.Dynamic.literal("values" -> dataValues),
      "layer"      -> allLayers,
      "config"     -> VegaSpecShared.darkConfig
    )

  private def buildCdfSpec(
    response: DistributionPreviewResponse,
    draft:    Option[DistributionShape],
    width:    Int,
    height:   Int
  ): js.Dynamic =
    val dataValues = makeDataValues(response.points)

    val mainLayer = js.Dynamic.literal(
      "mark" -> js.Dynamic.literal(
        "type"        -> "line",
        "interpolate" -> "monotone",
        "color"       -> (CurveColor.value: String)
      ),
      "encoding" -> js.Dynamic.literal(
        "x" -> xEncoding(VegaSpecShared.LossAxisTitle),
        "y" -> js.Dynamic.literal(
          "field"  -> "cdf",
          "type"   -> "quantitative",
          "title"  -> VegaSpecShared.ProbabilityAxisTitle,
          "axis"   -> js.Dynamic.literal("format" -> VegaSpecShared.ProbabilityAxisFormat),
          "scale"  -> js.Dynamic.literal("domain" -> js.Array(0.0, 1.0))
        )
      )
    )

    val annotationLayers = anchorAnnotations(response, draft, DistributionViewMode.CDF)

    val allLayers = js.Array[js.Any]()
    allLayers.push(mainLayer)
    for i <- 0 until annotationLayers.length do allLayers.push(annotationLayers(i))

    js.Dynamic.literal(
      "$schema"    -> VegaSpecShared.SchemaUrl,
      "width"      -> width,
      "height"     -> height,
      "background" -> "transparent",
      "autosize"   -> "fit",
      "data"       -> js.Dynamic.literal("values" -> dataValues),
      "layer"      -> allLayers,
      "config"     -> VegaSpecShared.darkConfig
    )

  private def emptySpec(width: Int, height: Int): js.Dynamic =
    VegaSpecShared.emptyMessageSpec(
      width, height, responsive = false,
      message = EmptyMessage, fontSize = EmptyMessageFontSize
    )

  // ── Data helpers ──────────────────────────────────────────────

  private def makeDataValues(points: Vector[DistributionPreviewPoint]): js.Array[js.Any] =
    val arr = js.Array[js.Any]()
    points.foreach { pt =>
      arr.push(js.Dynamic.literal("x" -> pt.x, "pdf" -> pt.pdf, "cdf" -> pt.cdf))
    }
    arr

  // ── Anchor overlay builders ───────────────────────────────────

  /** Build anchor overlay layers for both PDF and CDF views. Rules render as
    * TWO datum-driven layers regardless of anchor count
    * (`VegaSpecShared.verticalRuleLayers`); CDF anchor dots stay per-anchor. */
  private def anchorAnnotations(
    response: DistributionPreviewResponse,
    draft:    Option[DistributionShape],
    viewMode: DistributionViewMode
  ): js.Array[js.Any] =
    val layers = js.Array[js.Any]()
    val rules = Vector.newBuilder[VegaSpecShared.VerticalRuleDatum]
    draft.foreach {
      // Metalog mode: vertical rules at each anchor's x-position
      case DistributionShape.Metalog(anchors, _) =>
        anchors.values.foreach { anchor =>
          val percentile: Double = anchor.percentile
          val loss: Double       = anchor.loss
          viewMode match
            case DistributionViewMode.PDF =>
              // Vertical dashed rule + text label
              rules += anchorRule(loss, f"P${(percentile * 100).round}%d")
            case DistributionViewMode.CDF =>
              // Filled dot at (loss_x, percentile) for exact-fit verification
              layers.push(cdfAnchorDot(loss, percentile))
        }

      // Lognormal: rules at the two bounds — same in both views
      case DistributionShape.Lognormal(bounds) =>
        rules += anchorRule((bounds.min: Long).toDouble, LowerBoundLabel)
        rules += anchorRule((bounds.max: Long).toDouble, UpperBoundLabel)
    }
    VegaSpecShared
      .verticalRuleLayers(rules.result(), fontSize = AnchorFontSize, textDy = AnchorTextDy, baseline = AnchorBaseline, hover = None)
      .foreach(layers.push(_))
    layers

  private val AnchorRuleColor: HexColor = PaletteData.hex("#6a8a8e")
  private val AnchorTextColor: HexColor = PaletteData.hex("#a0b0b0")

  /** Always-visible dashed anchor rule in the preview's fixed colours — not
    * hover-linked (the preview has no hover selection). */
  private def anchorRule(x: Double, label: String): VegaSpecShared.VerticalRuleDatum =
    VegaSpecShared.VerticalRuleDatum(
      x, Seq(label),
      ruleColor = AnchorRuleColor, textColor = AnchorTextColor,
      dashed = true, visibilityKey = None, seriesId = None
    )

  /** Filled dot at (quantile_x, cdf_probability) for CDF anchor verification. */
  private def cdfAnchorDot(quantileX: Double, probability: Double): js.Dynamic =
    js.Dynamic.literal(
      "data"     -> js.Dynamic.literal(
        "values" -> js.Array(js.Dynamic.literal("x" -> quantileX, "cdf" -> probability))
      ),
      "mark"     -> js.Dynamic.literal(
        "type"   -> "point",
        "filled" -> true,
        "color"  -> (AnchorDotColor.value: String),
        "size"   -> AnchorDotSize
      ),
      "encoding" -> js.Dynamic.literal(
        "x" -> js.Dynamic.literal("field" -> "x",   "type" -> "quantitative"),
        "y" -> js.Dynamic.literal("field" -> "cdf", "type" -> "quantitative")
      )
    )

  // ── Shared encoding ───────────────────────────────────────────

  private def xEncoding(title: String): js.Dynamic =
    js.Dynamic.literal(
      "field" -> "x",
      "type"  -> "quantitative",
      "title" -> title,
      "axis"  -> js.Dynamic.literal(
        "labelAngle" -> 0,
        "labelExpr"  -> VegaSpecShared.lossAxisLabelExpr
      )
    )
