package app.chart

import scala.scalajs.js

import app.core.NumberFormat
import app.state.LoadState
import com.risquanter.register.domain.data.{LECNodeCurve, LECPoint}
import com.risquanter.register.domain.data.LECNodeCurve.QuantileLevel
import com.risquanter.register.domain.data.iron.{NodeId, Probability}
import com.risquanter.register.domain.data.iron.HexColor.HexColor

/** Explicit axis extents for a spec, overriding the per-spec automatic ones.
  * Used by the side-by-side comparison layout: each branch's panel is pinned
  * to the extents of BOTH branches' visible curves, because per-panel
  * autoscaling would silently defeat the visual comparison.
  *
  * @param lossMax        Upper end of the x (loss) domain; lower end stays 0.
  * @param probabilityMax Upper end of the y (exceedance) domain, ≤ 1.0.
  */
final case class PinnedAxes(lossMax: Double, probabilityMax: Double)

/** A column a user adds to a card's grid. `markerShape` is the Vega symbol
  * name, a contract with Vega. `glyph` is that shape as text, for the column
  * header. */
enum UserColumn(val markerShape: String, val glyph: String):
  case A extends UserColumn("square", "■")
  case B extends UserColumn("cross", "✚")
  case C extends UserColumn("triangle-down", "▼")
  case D extends UserColumn("triangle-right", "▶")
  case E extends UserColumn("triangle-left", "◀")
  case F extends UserColumn("diamond", "◆")

/** A column of a card's grid, and so the selection a drawn curve is under. */
enum GridColumn:
  case Inherent
  case Residual
  case User(column: UserColumn)

object GridColumn:
  /** The Vega symbol names of the two fixed columns, a contract with Vega, and
    * each shape as text. */
  private val InherentShape = "circle"
  private val InherentGlyph = "●"
  private val ResidualShape = "triangle-up"
  private val ResidualGlyph = "▲"

  /** Every column a grid can hold, in display order. */
  val all: List[GridColumn] = Inherent :: Residual :: UserColumn.values.toList.map(User(_))

  /** The column's title: its case name, and a user column's letter. */
  def label(column: GridColumn): String = column match
    case Inherent | Residual => column.toString
    case User(user)          => user.toString

  def markerShape(column: GridColumn): String = column match
    case Inherent   => InherentShape
    case Residual   => ResidualShape
    case User(user) => user.markerShape

  def glyph(column: GridColumn): String = column match
    case Inherent   => InherentGlyph
    case Residual   => ResidualGlyph
    case User(user) => user.glyph

  /** The column's place among `all`, from 0. */
  def position(column: GridColumn): Int = all.indexOf(column)

/** One curve of a card: `node`'s curve under `column`. */
final case class CurveKey(node: NodeId, column: GridColumn)

/** One chart series: a node's curve, the column whose selection it is under,
  * its assigned colour, the series identity (`seriesId` — the
  * data/colour-scale/legend key), and the legend text — `label` (the node
  * name) stacked over `origin` ("branch · tree", when given) as two legend
  * lines. `matched` says that the matches highlight keeps the series at full
  * strength. A named type because the string fields are same-typed — as
  * positional tuple members a swap would compile silently and render a legend
  * of internal ids. */
final case class ChartSeries(
  curve: LECNodeCurve, column: GridColumn, colour: HexColor,
  seriesId: String, label: String, origin: Option[String],
  matched: Boolean
)

object PinnedAxes:
  /** The probability axis reaches this factor above the largest starting
    * exceedance, capped at 1.0. Chosen by this project: 10% headroom. */
  val Headroom: Double = 1.1

  /** The largest probability, and so the highest the probability axis
    * reaches. */
  private val MaxProbability: Double = 1.0

  /** The top of the probability axis over `curves`: `Headroom` above the
    * largest starting exceedance, capped at `MaxProbability`. With no point on
    * any curve the axis reaches `MaxProbability`.
    *
    * {{{
    * probabilityCeiling(curves starting at 0.5 and 0.3)   // 0.55
    * probabilityCeiling(Nil)                               // 1.0
    * }}}
    */
  def probabilityCeiling(curves: Iterable[LECNodeCurve]): Double =
    curves.flatMap(_.curve.headOption).map(point => point.exceedanceProbability: Double).maxOption
      .fold(MaxProbability)(start => math.min(MaxProbability, start * Headroom))

  /** Shared extents over every given curve. The probability top is
    * `probabilityCeiling`, the rule the unpinned spec applies to its own
    * curves. `None` when no curve has any points.
    *
    * The loss extent covers the annotation values (quantiles, AAL) as well
    * as the curve points: an unpinned spec gets that for free because
    * Vega-Lite unions the x domain across layers, but an explicit domain
    * overrides the union — without this, a P99.5 rule beyond the last curve
    * tick would draw outside the pinned plot area. */
  def fromCurves(curves: Iterable[LECNodeCurve]): Option[PinnedAxes] =
    val withData = curves.filter(_.curve.nonEmpty)
    val points = withData.flatMap(_.curve)
    Option.when(points.nonEmpty) {
      val annotationValues = withData.flatMap(nc => nc.quantiles.values ++ Seq(nc.averageAnnualLoss))
      val lossMax = (points.map(_.loss.toDouble) ++ annotationValues).max
      PinnedAxes(lossMax, probabilityCeiling(withData))
    }

/** The last chart that had a curve: its axes, and its series, whose legend
  * entries a chart with no curve keeps. */
final case class KeptChart(axes: PinnedAxes, series: Vector[ChartSeries])

object KeptChart:
  /** What a chart keeps after `series`: their axes and themselves when a
    * series has a point, else `previous`. `None` when no box is checked.
    * {{{
    * next(Some(kept), anyChecked = true,  Vector.empty)   // Some(kept)
    * next(Some(kept), anyChecked = false, Vector.empty)   // None
    * }}}
    */
  def next(previous: Option[KeptChart], anyChecked: Boolean, series: Vector[ChartSeries]): Option[KeptChart] =
    (anyChecked, PinnedAxes.fromCurves(series.map(_.curve))) match
      case (false, _)         => None
      case (true, Some(axes)) => Some(KeptChart(axes, series))
      case (true, None)       => previous

  /** What a chart keeps after `series`: `next` over them once loaded. Series
    * that have not loaded leave the chart kept as it is, or drop it when no
    * box is checked. */
  def after(previous: Option[KeptChart], anyChecked: Boolean, series: LoadState[Vector[ChartSeries]]): Option[KeptChart] =
    next(previous, anyChecked, series.toOption.getOrElse(Vector.empty))

/** Client-side Vega-Lite v6 specification builder for LEC curves.
  *
  * Produces a `js.Dynamic` spec ready for `vegaEmbed`.
  *
  * Spec features:
  *   - Hover selection param (`"hover"`) for pointer-based curve highlight
  *   - Invisible point layer for voronoi-based nearest-point detection
  *   - Opacity condition: hovered curve = 1.0, others = 0.2
  *   - Matches highlight (`highlightMatches`): while it is on and nothing is
  *     hovered, the series outside the `matchedSeries` param are drawn at 0.2
  *   - Data values shape: `{curveId, risk, loss, exceedance}`
  *   - Colour encoding: `scale.domain` (curveIds) + `scale.range` (hex colours)
  *   - Per-curve annotations, each coloured to match that curve's own line,
  *     each with its own show/hide toggle and a value in its label, stacked
  *     as two lines ("P95" over "131M"). Their text is drawn only for the
  *     hovered curve, and only while the Labels toggle (`showLabels`) is on:
  *     - Tail quantile lines (dashed), each independently toggleable:
  *       P90 (`showP90`), P95 (`showP95`), P99 (`showP99`), P99.5 (`showP995`);
  *       only P95 starts checked, the others are opt-in
  *     - AAL — Average Annual Loss (solid, to read as "central value" rather
  *       than a threshold): (`showAAL`)
  *     - Probability of no loss: plain text, fixed at a pixel position (not
  *       a chart line — this number is the *size of the drop* from the
  *       curve's trivial 100% at x=0 to its occurrence-probability plateau
  *       for x>0, not a y-coordinate the curve ever occupies, so there's no
  *       line to anchor it to): (`showNoLossProbability`)
  *   - X-axis domain starts at 0 (not the smallest actual loss) — a
  *     risk's true likely outcome (often "no loss") must stay representable
  *   - Axes: K/M/B abbreviation on X, percentage on Y
  *   - Dark theme config ([[VegaSpecShared.darkConfig]] — transparent
  *     background, light-on-dark text, app's own font stack, text sizes from
  *     `VegaSpecShared`)
  *   - One legend, with `labelExpr` mapping curveId → the series' legend
  *     label (node name by default; "node — branch · tree" in Overlay
  *     compare). Each entry's symbol is its column's marker shape in the
  *     series' colour, because the marker layer's shape channel encodes the
  *     colour channel's field with its title and legend
  *   - Interpolation toggle param (monotone/basis/linear/step-after)
  *   - Y-axis adaptive ceiling (capped at 1.0)
  */
object LECSpecBuilder:

  /** One marker every this many loss ticks, chosen by this project: ten
    * markers on a curve of 100 ticks. */
  val MarkerStride: Int = 10

  /** What separates a node id from a column's label in a series id, so a
    * node's curves under several columns are several series. Chosen by this
    * project: the character is in no node id. */
  private val SeriesSeparator: Char = '~'

  /** The title of the curve legend. */
  private val ColourLegendTitle = "Risk modelled"

  /** The name of the scale-bound interval selection that pans and zooms the
    * axes, a contract with the signals Vega derives from it. */
  private val ZoomParamName = "grid"

  /** A marker's area in square pixels, chosen by this project to stay readable
    * on a 1.5-pixel line without hiding it. */
  private val MarkerSize: Int = 45

  /** A curve's line width in pixels while no other curve is hovered. Chosen
    * by this project. */
  private val LineStrokeWidth: Double = 1.5

  /** The widest a legend label is drawn, in pixels, before Vega cuts it with
    * "…". Chosen by this project. */
  private val LegendLabelLimit: Int = 220

  /** The height in pixels of a chart given a fixed size and no height. Chosen
    * by this project. */
  private val DefaultHeight: Int = 400

  /** The series id of `curve`. The Inherent column's is the bare node id. The
    * result is a Vega data key, which is text.
    *
    * {{{
    * seriesIdOf(CurveKey(node, GridColumn.Inherent))             // 01HX…
    * seriesIdOf(CurveKey(node, GridColumn.User(UserColumn.A)))   // 01HX…~A
    * }}}
    */
  def seriesIdOf(curve: CurveKey): String = curve.column match
    case GridColumn.Inherent                      => curve.node.value
    case GridColumn.Residual | GridColumn.User(_) => s"${curve.node.value}$SeriesSeparator${GridColumn.label(curve.column)}"

  /** The curve a series id names. None for text `seriesIdOf` does not give,
    * which includes an Overlay series id. `curveKeyOf(seriesIdOf(c)) == Some(c)`.
    *
    * {{{
    * curveKeyOf("01HX…~A")      // Some(CurveKey(01HX…, User(A)))
    * curveKeyOf("01HX…~A@s1")   // None
    * }}}
    */
  def curveKeyOf(seriesId: String): Option[CurveKey] =
    for
      node   <- NodeId.fromString(seriesId.takeWhile(_ != SeriesSeparator)).toOption
      column <- GridColumn.all.find(column => seriesIdOf(CurveKey(node, column)) == seriesId)
    yield CurveKey(node, column)

  /** The legend text of `curve` under `column`: the node's name followed by
    * the column's label in brackets, so a node's legend entries and the names
    * drawn over its curves can be told apart.
    *
    * {{{
    * labelOf(cyber, GridColumn.Inherent)             // Cyber (Inherent)
    * labelOf(cyber, GridColumn.User(UserColumn.A))   // Cyber (A)
    * }}}
    */
  def labelOf(curve: LECNodeCurve, column: GridColumn): String =
    s"${curve.name.value} (${GridColumn.label(column)})"

  /** Build a Vega-Lite spec from paired curve data and colours.
    *
    * The interpolation mode and annotation-toggle visibility are driven live
    * off the Vega view's signals by `ChartParams.applyTo` — the spec only
    * declares those signals at their defaults (`Interpolation.default`, and
    * every switch off), so no initial-value parameter is taken here.
    *
    * @param curves        Ordered triples of (curve data, the column it is
    *                      under, assigned colour)
    * @param matched       The nodes whose curves the matches highlight keeps
    *                      at full strength
    * @param origin        Second legend line for every series ("branch ·
    *                      tree") — the legend format is the same in every
    *                      mode, so single-tree and compare read alike
    * @param width         Chart width in pixels
    * @param height        Chart height in pixels
    * @param pinned        Explicit axis extents; `None` keeps the automatic
    *                      per-spec extents
    * @param kept          The last chart that had a curve, whose axes and
    *                      legend entries a chart with no curve takes
    * @param responsive    When true, `width`/`height` become `"container"` so
    *                      the chart fills its box (single/overlay Analyze
    *                      chart); false keeps the fixed pixel size (side-by-side
    *                      panels, Design preview)
    * @param zoomable      When true, adds a `bind:"scales"` interval param so
    *                      the two continuous axes pan/zoom in place
    * @return Vega-Lite spec as `js.Dynamic`, ready for `vegaEmbed`
    */
  def build(
    curves: Vector[(LECNodeCurve, GridColumn, HexColor)],
    matched: Set[NodeId],
    origin: Option[String],
    width: Int = VegaSpecShared.DefaultChartWidth,
    height: Int = DefaultHeight,
    pinned: Option[PinnedAxes],
    kept: Option[KeptChart],
    responsive: Boolean = false,
    zoomable: Boolean = false
  ): js.Dynamic =
    buildFromSeries(series(curves, matched, origin), width, height, pinned, kept, responsive, zoomable)

  /** The series of `curves`, each with its default series id and label. */
  def series(curves: Vector[(LECNodeCurve, GridColumn, HexColor)], matched: Set[NodeId], origin: Option[String]): Vector[ChartSeries] =
    curves.map { case (nc, column, color) =>
      ChartSeries(nc, column, color, seriesIdOf(CurveKey(nc.id, column)), labelOf(nc, column), origin,
        matched.contains(nc.id))
    }

  /** Same as `build`, but each curve's series identity (`seriesId` — the
    * data points, colour-scale domain, and legend match) AND its legend
    * label are given explicitly instead of the defaults (`nc.id.value` /
    * `nc.name`). Needed when two curves share the same `NodeId` (e.g. the
    * same node's curve fetched from two different branches for an Overlay
    * comparison) — `NodeId` alone can't disambiguate them, and it can't be
    * faked with a synthetic string since it's Iron-refined to a real ULID;
    * the caller likewise says how the legend names each side
    * ("Root — main · Tree A"). `build` delegates here with those defaults.
    *
    * With a point on some series, the chart is drawn. With no series, the
    * axes of `pinned`, or else of `kept`, are drawn with no curve, and the
    * legend entries of `kept` take their space and are not visible, so the
    * plot keeps its size. With neither, and with series that hold no point,
    * `NoDataMessage` is drawn.
    */
  def buildFromSeries(
    series: Vector[ChartSeries],
    width: Int = VegaSpecShared.DefaultChartWidth,
    height: Int = DefaultHeight,
    pinned: Option[PinnedAxes],
    kept: Option[KeptChart],
    responsive: Boolean = false,
    zoomable: Boolean = false
  ): js.Dynamic =
    (series.exists(_.curve.curve.nonEmpty), series.isEmpty, pinned.orElse(kept.map(_.axes))) match
      case (true, _, _) =>
        buildSpec(series, width, height, pinned, responsive, zoomable, LegendOpacity.Visible)
      case (false, true, Some(axes)) =>
        buildSpec(kept.fold(Vector.empty)(_.series.map(withoutPoints)), width, height, Some(axes), responsive,
          zoomable = false, LegendOpacity.Hidden)
      case (false, _, _) =>
        VegaSpecShared.emptyMessageSpec(width, height, responsive, NoDataMessage)

  /** Shown in place of a chart when no series has any points and no axes are
    * kept. */
  private val NoDataMessage = "No data available"

  /** `series` with no point, which draws no curve, no marker and no
    * annotation and keeps its legend entry. */
  private def withoutPoints(series: ChartSeries): ChartSeries =
    series.copy(curve = series.curve.copy(curve = Vector.empty))

  /** Whether the legend's symbols, labels and title are visible. A hidden
    * legend is laid out like a visible one, so it takes the same width. */
  private enum LegendOpacity(val value: Double):
    case Visible extends LegendOpacity(1.0)
    case Hidden  extends LegendOpacity(0.0)

  // ── Private builders ──────────────────────────────────────────

  /** The chart's hover selection name — declared on the point layer, read by
    * the line and annotation layers' conditions, and by the hover bridge,
    * which listens to the signal Vega-Lite gives the selection. */
  val HoverParamName = "hover"

  private def buildSpec(
    series: Vector[ChartSeries],
    width: Int,
    height: Int,
    pinned: Option[PinnedAxes],
    responsive: Boolean,
    zoomable: Boolean,
    legendOpacity: LegendOpacity
  ): js.Dynamic =
    // Stable ordering: sort by seriesId for deterministic domain/range
    val ordered = series.sortBy(_.seriesId)

    // Y-axis ceiling: the pinned extent if given, else the one these curves set
    val yCeiling = pinned.fold(PinnedAxes.probabilityCeiling(ordered.map(_.curve)))(_.probabilityMax)

    // Legend labelExpr: map seriesId → the caller-supplied legend lines.
    // The expr returns an ARRAY per entry — Vega stacks array text as one
    // line per element — so every entry reads as the node name over its
    // origin ("branch · tree"), the same format in every mode.
    val labelParts = ordered.map { s =>
      val lines = (s.label +: s.origin.toSeq)
        .map(l => s"'${l.replace("'", "\\'")}'")
        .mkString("[", ", ", "]")
      s"datum.value == '${s.seriesId}' ? $lines"
    }
    val legendLabelExpr = (labelParts :+ "[datum.value]").mkString(" : ")

    // Per-curve annotations — tail quantiles, AAL, no-loss probability — each
    // coloured to match that curve's own assigned line colour (not a single
    // shared colour taken from just one curve), so when several curves are
    // shown together (Compare/Overlay, or a multi-select on one tree), each
    // curve's markers are told apart by the same colour as its line.
    // Each tail quantile gets its own independent toggle (not one shared
    // "show all percentiles" switch). The `LecAnnotation` case is the single
    // source of truth for each toggle's signal name and label, paired here
    // with the `QuantileLevel` it reads from the curve. All annotations
    // render as TWO datum-driven layers (rules + labels) regardless of curve
    // count — see `VegaSpecShared.verticalRuleLayers`.
    val quantileToggles = QuantileLevel.values.toList.map {
      case level @ QuantileLevel.P90  => level -> LecAnnotation.P90
      case level @ QuantileLevel.P95  => level -> LecAnnotation.P95
      case level @ QuantileLevel.P99  => level -> LecAnnotation.P99
      case level @ QuantileLevel.P995 => level -> LecAnnotation.P995
    }
    // Only curves with data get annotations — a node with an empty curve
    // (no simulation outcomes) carries aal = 0.0 / noLoss = 1.0 fallbacks
    // that would otherwise draw a solid rule pinned to the y-axis and a
    // "no loss: 100%" row for a line that isn't on the chart at all.
    val withData = ordered.filter(_.curve.curve.nonEmpty)
    val annotationData: Vector[VegaSpecShared.VerticalRuleDatum] =
      withData.flatMap { s =>
        val nc = s.curve
        val quantileRules = quantileToggles.flatMap { case (key, ann) =>
          nc.quantiles.get(key).map { value =>
            VegaSpecShared.VerticalRuleDatum(
              value, Seq(ann.label, formatLossValue(value)),
              ruleColor = s.colour, textColor = s.colour,
              dashed = true, visibilityKey = Some(ann.signalName),
              seriesId = Some(s.seriesId))
          }
        }
        quantileRules :+ VegaSpecShared.VerticalRuleDatum(
          nc.averageAnnualLoss, Seq(LecAnnotation.AAL.label, formatLossValue(nc.averageAnnualLoss)),
          ruleColor = s.colour, textColor = s.colour,
          dashed = false, visibilityKey = Some(LecAnnotation.AAL.signalName),
          seriesId = Some(s.seriesId))
      }

    // "Probability of no loss" rows — see `noLossLayer` for why this is text
    // at a fixed pixel position rather than a line.
    val noLossRows: Vector[(String, HexColor, String)] =
      withData.map { s =>
        (noLossRowText(s.label, s.curve.probabilityOfNoLoss), s.colour, s.seriesId)
      }

    // Fresh data values array — called per layer to avoid shared mutable state
    def makeDataValues(): js.Array[js.Any] =
      val arr = js.Array[js.Any]()
      ordered.foreach { s =>
        s.curve.curve.foreach { pt =>
          arr.push(js.Dynamic.literal(
            VegaSpecShared.SeriesIdField -> s.seriesId,
            "risk"       -> s.curve.name.value,
            "loss"       -> pt.loss.toDouble,
            "exceedance" -> (pt.exceedanceProbability: Double)
          ))
        }
      }
      arr

    // The legend of the series ids, used by the colour channel of every layer
    // and by the marker layer's shape channel, so Vega-Lite draws the two
    // channels as one legend. The three opacities hide a legend that is kept
    // for its width alone.
    val colourLegend = js.Dynamic.literal(
      "labelExpr"  -> legendLabelExpr,
      // "…" cap for extreme names — the untruncated names stay readable
      // on the slot cards.
      "labelLimit"    -> LegendLabelLimit,
      "symbolOpacity" -> legendOpacity.value,
      "labelOpacity"  -> legendOpacity.value,
      "titleOpacity"  -> legendOpacity.value
    )

    // The series ids in display order, the domain of the colour scale and of
    // the shape scale, and each series' marker shape in the same order.
    val seriesDomain = js.Array[js.Any]()
    val seriesShapes = js.Array[js.Any]()
    ordered.foreach { s =>
      seriesDomain.push(s.seriesId)
      seriesShapes.push(GridColumn.markerShape(s.column))
    }

    // Fresh colour encoding — called per layer to avoid shared mutable state
    def makeColorEncoding(): js.Dynamic =
      val domain = js.Array[js.Any]()
      val range = js.Array[js.Any]()
      ordered.foreach { s =>
        domain.push(s.seriesId)
        range.push(s.colour.value: String) // .value at the Vega edge
      }
      js.Dynamic.literal(
        "field" -> VegaSpecShared.SeriesIdField,
        "type"  -> "nominal",
        "title" -> ColourLegendTitle,
        "scale" -> js.Dynamic.literal(
          "domain" -> domain,
          "range"  -> range
        ),
        "legend" -> colourLegend
      )

    // Marker layer: every `MarkerStride`-th tick of each series drawn as a
    // point whose shape names the series' column, in the series' own colour.
    // The shape scale maps each series id to its column's marker shape.
    def makeMarkerValues(): js.Array[js.Any] =
      val arr = js.Array[js.Any]()
      ordered.foreach { s =>
        s.curve.curve.zipWithIndex.collect { case (pt, i) if i % MarkerStride == 0 => pt }.foreach { pt =>
          arr.push(js.Dynamic.literal(
            VegaSpecShared.SeriesIdField -> s.seriesId,
            "loss"       -> pt.loss.toDouble,
            "exceedance" -> (pt.exceedanceProbability: Double)
          ))
        }
      }
      arr

    val markerLayer = js.Dynamic.literal(
      "data" -> js.Dynamic.literal("values" -> makeMarkerValues()),
      "mark" -> js.Dynamic.literal("type" -> "point", "filled" -> true, "size" -> MarkerSize, "tooltip" -> false),
      "encoding" -> js.Dynamic.literal(
        "x"     -> js.Dynamic.literal("field" -> "loss", "type" -> "quantitative"),
        "y"     -> js.Dynamic.literal("field" -> "exceedance", "type" -> "quantitative"),
        "color" -> makeColorEncoding(),
        "shape" -> js.Dynamic.literal(
          "field"  -> VegaSpecShared.SeriesIdField,
          "type"   -> "nominal",
          "title"  -> ColourLegendTitle,
          "scale"  -> js.Dynamic.literal("domain" -> seriesDomain, "range" -> seriesShapes),
          "legend" -> colourLegend
        ),
        "opacity" -> VegaSpecShared.hoverOpacityConditions("false", HoverParamName)
      )
    )

    // Main line layer with opacity condition for hover
    val lineLayer = js.Dynamic.literal(
      "data" -> js.Dynamic.literal("values" -> makeDataValues()),
      "mark" -> js.Dynamic.literal(
        "type"        -> "line",
        "interpolate" -> js.Dynamic.literal("expr" -> "interpolate"),
        "point"       -> false,
        "tooltip"     -> true
      ),
      "encoding" -> js.Dynamic.literal(
        "x" -> js.Dynamic.literal(
          "field" -> "loss",
          "type"  -> "quantitative",
          "title" -> VegaSpecShared.LossAxisTitle,
          "axis"  -> js.Dynamic.literal(
            "labelAngle" -> 0,
            "labelExpr"  -> VegaSpecShared.lossAxisLabelExpr
          ),
          // Lower end is deliberately 0, not the curve's own smallest loss
          // tick: a risk's true likely outcome is often "no loss", which must
          // stay representable on the axis, not be clamped away — see
          // `probabilityOfNoLoss`'s doc comment (LECGenerator) for why.
          // A pinned upper end fixes the domain outright (shared axes across
          // side-by-side panels); otherwise it stays automatic.
          "scale" -> pinned.fold(
            js.Dynamic.literal("domainMin" -> 0.0)
          )(p => js.Dynamic.literal("domain" -> js.Array(0.0, p.lossMax)))
        ),
        "y" -> js.Dynamic.literal(
          "field" -> "exceedance",
          "type"  -> "quantitative",
          "title" -> VegaSpecShared.ProbabilityAxisTitle,
          "axis"  -> js.Dynamic.literal("format" -> VegaSpecShared.ProbabilityAxisFormat),
          "scale" -> js.Dynamic.literal("domain" -> js.Array(0.0, yCeiling))
        ),
        "color"   -> makeColorEncoding(),
        "opacity" -> js.Dynamic.literal(
          "condition" -> js.Array(
            js.Dynamic.literal("param" -> HoverParamName, "empty" -> false, "value" -> 1.0),
            js.Dynamic.literal("test" -> VegaSpecShared.restingTest(HoverParamName), "value" -> 1.0)
          ),
          "value" -> VegaSpecShared.DimmedOpacity
        ),
        "strokeWidth" -> js.Dynamic.literal(
          "condition" -> js.Array(
            js.Dynamic.literal("param" -> HoverParamName, "empty" -> false, "value" -> VegaSpecShared.HoveredStrokeWidth),
            js.Dynamic.literal("test" -> VegaSpecShared.hoverStoreEmptyTest(HoverParamName), "value" -> LineStrokeWidth)
          ),
          "value" -> LineStrokeWidth
        )
      )
    )

    // Point-layer params: the hover selection, plus (when zoomable) the
    // scale-bound interval selection for pan/zoom. Both live on this one layer
    // rather than at the top level: a `bind:"scales"` interval selection placed
    // at the top of a layered spec is pushed into every layer sharing the axes,
    // declaring its `grid_x`/`grid_y` signals more than once ("Duplicate signal
    // name"). Defined on a single layer it is generated once; the scales are
    // shared, so pan/zoom still applies to the whole chart.
    val pointParams = js.Array[js.Any](
      js.Dynamic.literal(
        "name"   -> HoverParamName,
        "select" -> js.Dynamic.literal(
          "type"    -> "point",
          "on"      -> "pointerover",
          "clear"   -> "pointerout",
          "nearest" -> true,
          "fields"  -> js.Array(VegaSpecShared.SeriesIdField)
        )
      )
    )
    if zoomable then
      pointParams.push(js.Dynamic.literal(
        "name"   -> ZoomParamName,
        "select" -> js.Dynamic.literal("type" -> "interval", "encodings" -> js.Array("x", "y")),
        "bind"   -> "scales"
      ))

    // Invisible point layer for voronoi-based nearest-point hover detection
    val pointLayer = js.Dynamic.literal(
      "data" -> js.Dynamic.literal("values" -> makeDataValues()),
      "mark" -> js.Dynamic.literal(
        "type"    -> "point",
        "opacity" -> 0,
        "tooltip" -> false
      ),
      "encoding" -> js.Dynamic.literal(
        "x" -> js.Dynamic.literal(
          "field" -> "loss",
          "type"  -> "quantitative"
        ),
        "y" -> js.Dynamic.literal(
          "field" -> "exceedance",
          "type"  -> "quantitative"
        ),
        "color" -> makeColorEncoding()
      ),
      "params" -> pointParams
    )

    // Assemble layers: annotation rule/label layers + no-loss rows + line
    // layer + marker layer + name layer + point layer, so the annotations
    // draw under the lines and a curve's name over them
    val hover = VegaSpecShared.HoverLink(HoverParamName, LecAnnotation.Labels)
    val allLayers = js.Array[js.Any]()
    VegaSpecShared.verticalRuleLayers(annotationData, hover = Some(hover)).foreach(allLayers.push(_))
    noLossLayer(noLossRows, hover).foreach(allLayers.push(_))
    allLayers.push(lineLayer)
    allLayers.push(markerLayer)
    allLayers.push(nameLayer(ordered, yCeiling))
    allLayers.push(pointLayer)

    // Named signals the chart's `expr`s read (the line's `interpolate`, each
    // annotation's opacity). No Vega `bind` inputs — these are driven live by
    // `ChartParams.applyTo` from the native `LecChartControls` panel; the spec
    // only declares them, each switch off. `LecAnnotation` is the single source
    // of truth for the switch signal names. The pan/zoom selection
    // is NOT here — it lives on the point layer (see `pointParams`) to avoid
    // duplicate signals on this layered spec. The matched series ids are the
    // values of their param, so no id is written into an expression.
    val matchedSeries = js.Array[js.Any]()
    ordered.filter(_.matched).foreach(s => matchedSeries.push(s.seriesId))
    val paramsArr = js.Array[js.Any](
      js.Dynamic.literal("name" -> "interpolate", "value" -> Interpolation.default.signalValue),
      js.Dynamic.literal("name" -> VegaSpecShared.MatchedSeriesParam, "value" -> matchedSeries)
    )
    LecAnnotation.values.foreach { a =>
      paramsArr.push(js.Dynamic.literal("name" -> a.signalName, "value" -> false))
    }

    js.Dynamic.literal(
      "$schema"    -> VegaSpecShared.SchemaUrl,
      // A responsive chart is sized to its box by vega-embed's ResizeObserver
      // (the single and Overlay Analyze chart). The others have a fixed pixel
      // size (the Side by side panels).
      "width"      -> VegaSpecShared.sizeField(responsive, width),
      "height"     -> VegaSpecShared.sizeField(responsive, height),
      "background" -> "transparent",
      "config"     -> VegaSpecShared.darkConfig,
      "params" -> paramsArr,
      "layer" -> allLayers
    )

  // ── The hovered curve's name ──────────────────────────────────

  /** The field of a name row that holds the series' legend label. */
  private[chart] val NameField: String = "curveName"

  /** The two heights a curve's name is placed between, as shares of the
    * probability axis from its foot, and the top of the band below them. The
    * quantile and AAL labels fill the band from a third to a half of the axis,
    * and the no-loss rows its top tenth. A name drawn above a point in either
    * band clears both, whichever of them are shown. Chosen by this project,
    * and checked by rendering a 250-pixel chart. */
  private val NameUpperBandTop: Double    = 0.8
  private val NameUpperBandBottom: Double = 0.55
  private val NameLowerBandTop: Double    = 0.2

  /** How far right of and above its point a curve's name is drawn, in pixels.
    * Chosen by this project. */
  private val NameOffset: Int = 6

  /** The point of `points` a curve's name is drawn at, as (loss, exceedance),
    * on a probability axis reaching `ceiling`. A curve starting in the upper
    * band is anchored where it falls to that band's top, and one starting
    * lower where it falls to the lower band's top. A curve already at or
    * below its band's top is anchored at its first point, and one that never
    * falls to it at its last point. The anchor between two points is
    * interpolated on the straight line joining them. `None` for a curve with
    * no point.
    *
    * {{{
    * nameAnchor(Vector((0, 0.9), (10, 0.7), (20, 0.5)), 1.0)   // Some((5.0, 0.8))
    * nameAnchor(Vector((0, 0.4), (10, 0.1)), 1.0)              // Some((6.67, 0.2))
    * }}}
    */
  private[chart] def nameAnchor(points: Vector[LECPoint], ceiling: Double): Option[(Double, Double)] =
    points.headOption.map { first =>
      val start: Double = first.exceedanceProbability
      val bandTop = if start >= NameUpperBandBottom * ceiling then NameUpperBandTop else NameLowerBandTop
      val level   = math.min(start, bandTop * ceiling)
      points.indexWhere(_.exceedanceProbability <= level) match
        case -1 => (points.last.loss.toDouble, points.last.exceedanceProbability)
        case 0  => (first.loss.toDouble, start)
        case i  =>
          val (above, below) = (points(i - 1), points(i))
          val share = (above.exceedanceProbability - level) / (above.exceedanceProbability - below.exceedanceProbability)
          (above.loss + (below.loss - above.loss) * share, level)
    }

  /** One text mark per series, at its curve's `nameAnchor` on a probability
    * axis reaching `ceiling`, drawn while the series is hovered and at no
    * other time. The text is the series' legend label, in the curve's colour.
    * A series with no point has no row.
    */
  private def nameLayer(series: Vector[ChartSeries], ceiling: Double): js.Dynamic =
    val values = js.Array[js.Any]()
    series.foreach { s =>
      nameAnchor(s.curve.curve, ceiling).foreach { (loss, exceedance) =>
        values.push(js.Dynamic.literal(
          VegaSpecShared.SeriesIdField -> s.seriesId,
          NameField    -> s.label,
          "color"      -> (s.colour.value: String),
          "loss"       -> loss,
          "exceedance" -> exceedance
        ))
      }
    }
    js.Dynamic.literal(
      "data" -> js.Dynamic.literal("values" -> values),
      "mark" -> js.Dynamic.literal(
        "type"     -> "text",
        "align"    -> "left",
        "baseline" -> "bottom",
        "dx"       -> NameOffset,
        "dy"       -> -NameOffset,
        "fontSize" -> VegaSpecShared.LabelFontSize,
        "color"    -> js.Dynamic.literal("expr" -> "datum.color"),
        "tooltip"  -> false
      ),
      "encoding" -> js.Dynamic.literal(
        "x"       -> js.Dynamic.literal("field" -> "loss", "type" -> "quantitative"),
        "y"       -> js.Dynamic.literal("field" -> "exceedance", "type" -> "quantitative"),
        "text"    -> js.Dynamic.literal("field" -> NameField),
        "opacity" -> VegaSpecShared.hoveredSeriesOpacity(HoverParamName)
      )
    )

  // ── Annotation helpers ────────────────────────────────────────

  /** Format a loss value for a static annotation label, with the thresholds and
    * suffixes of `VegaSpecShared.lossAxisLabelExpr`, so the label and the axis
    * never disagree. A loss carries no unit, so no currency sign is added.
    * {{{
    * formatLossValue(2500000.0)   // "2.5M"
    * }}}
    */
  private def formatLossValue(value: Double): String =
    if value >= 1e9 then trimmed(f"${value / 1e9}%,.1f") + "B"
    else if value >= 1e6 then trimmed(f"${value / 1e6}%,.1f") + "M"
    else if value >= 1e3 then f"${value / 1e3}%,.0f" + "K"
    else f"$value%,.0f"

  /** Drops a trailing ".0", as the axis's `~` format does. */
  private def trimmed(formatted: String): String =
    formatted.stripSuffix(".0")

  /** One series' "probability of no loss" row: its legend label, then the
    * probability as a whole-number percentage. */
  private def noLossRowText(label: String, probabilityOfNoLoss: Probability): String =
    s"$label — no loss: ${formatProbability(probabilityOfNoLoss)}"

  /** Format a probability (0.0-1.0) as a whole-number percentage, for the
    * no-loss annotation label. */
  private def formatProbability(p: Double): String =
    s"${NumberFormat.percentValue(p, 0)}%"

  /** The pixel offset of the no-loss text from the plot area's top-left
    * corner. Chosen by this project. */
  private val NoLossOffset: Int = 6

  /** "Probability of no loss" as plain text, fixed at a pixel position
    * within the plot area — ONE layer holding one row per curve, each drawn
    * at the same place, because only the hovered curve's row is shown.
    * Pixel-positioned, not a line: this number doesn't correspond to
    * any y-coordinate the curve's own P(Loss >= x) scale actually reaches —
    * the curve is trivially 100% at x=0 exactly, then jumps straight down to
    * the occurrence probability for any x>0, so the number is the *size of
    * the drop*, not a *level* a reference line could sit at. Neither channel
    * uses a data scale, so the rows can't collide with either domain.
    */
  private def noLossLayer(rows: Vector[(String, HexColor, String)], hover: VegaSpecShared.HoverLink): Option[js.Dynamic] =
    Option.when(rows.nonEmpty) {
      val values = js.Array[js.Any]()
      rows.foreach { (label, color, seriesId) =>
        values.push(js.Dynamic.literal("label" -> label, "color" -> (color.value: String), VegaSpecShared.SeriesIdField -> seriesId))
      }
      js.Dynamic.literal(
        "data" -> js.Dynamic.literal("values" -> values),
        "mark" -> js.Dynamic.literal(
          "type"     -> "text",
          "align"    -> "left",
          "baseline" -> "top",
          "fontSize" -> VegaSpecShared.LabelFontSize,
          "x"        -> NoLossOffset,
          "y"        -> NoLossOffset,
          "color"    -> js.Dynamic.literal("expr" -> "datum.color")
        ),
        "encoding" -> js.Dynamic.literal(
          "text" -> js.Dynamic.literal("field" -> "label"),
          // Shown for the hovered curve only; hidden when the NoLoss toggle is off.
          "opacity" -> VegaSpecShared.hoveredOnlyOpacity(s"!${LecAnnotation.NoLoss.signalName}", hover)
        )
      )
    }
