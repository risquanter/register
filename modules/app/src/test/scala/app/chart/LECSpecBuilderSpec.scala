package app.chart

import scala.scalajs.js

import zio.test.*
import io.github.iltotore.iron.{autoRefine, refineUnsafe}

import app.state.LoadState
import com.risquanter.register.domain.data.{LECNodeCurve, LECPoint}
import com.risquanter.register.domain.data.iron.{NodeId, ProbabilityConstraint, SafeName}

/** Tests for what a built LEC spec declares: the matches highlight, the
  * switch signals, the hovered curve's name, the legend's markers, the
  * probability axis, and the chart with axes and no curve. */
object LECSpecBuilderSpec extends ZIOSpecDefault:

  private val fraud  = NodeId.fromString("01HX9ABCDE0000000000000001").toOption.get
  private val outage = NodeId.fromString("01HX9ABCDE0000000000000002").toOption.get

  /** A curve of one point, so the spec is a chart and not the no-data spec. */
  private def curve(id: NodeId): LECNodeCurve =
    LECNodeCurve(
      id,
      name = SafeName.fromString("Node").toOption.get,
      curve = Vector(LECPoint(100L, 0.5)),
      quantiles = Map.empty,
      averageAnnualLoss = 1.0,
      probabilityOfNoLoss = 0.5
    )

  private val colour = PaletteData.Orange.head

  /** Fraud under Inherent and Residual, and Outage under Inherent. */
  private val curves = Vector(
    (curve(fraud), GridColumn.Inherent, colour),
    (curve(fraud), GridColumn.Residual, colour),
    (curve(outage), GridColumn.Inherent, colour)
  )

  private def build(matched: Set[NodeId]): js.Dynamic =
    LECSpecBuilder.buildFromSeries(LECSpecBuilder.series(curves, matched, origin = None), pinned = None, kept = None)

  /** The series of `curves`, and the chart they leave kept. */
  private val series = LECSpecBuilder.series(curves, matched = Set.empty, origin = None)
  private val kept   = KeptChart(PinnedAxes(lossMax = 100.0, probabilityMax = 0.5 * PinnedAxes.Headroom), series)

  /** A chart built from `series`, at the builder's own size. */
  private def fromSeries(series: Vector[ChartSeries], pinned: Option[PinnedAxes], kept: Option[KeptChart]): js.Dynamic =
    LECSpecBuilder.buildFromSeries(series, pinned = pinned, kept = kept)

  /** The value the spec declares for the param `name`, if it declares one. */
  private def paramValue(spec: js.Dynamic, name: String): Option[js.Dynamic] =
    spec.params.asInstanceOf[js.Array[js.Dynamic]].toList
      .find(_.name.asInstanceOf[String] == name)
      .map(_.value)

  private def matchedSeries(spec: js.Dynamic): Option[List[String]] =
    paramValue(spec, VegaSpecShared.MatchedSeriesParam).map(_.asInstanceOf[js.Array[String]].toList)

  def spec = suite("LECSpecBuilder")(

    test("a matched node's series under every column drawn are the matched series, and no other node's") {
      val expected = List(
        LECSpecBuilder.seriesIdOf(CurveKey(fraud, GridColumn.Inherent)),
        LECSpecBuilder.seriesIdOf(CurveKey(fraud, GridColumn.Residual))
      )
      assertTrue(matchedSeries(build(Set(fraud))).map(_.toSet) == Some(expected.toSet))
    },

    test("no matched node gives an empty matched series param") {
      assertTrue(matchedSeries(build(Set.empty)) == Some(Nil))
    },

    test("a matched node the chart does not draw adds no series") {
      val absent = NodeId.fromString("01HX9ABCDE0000000000000003").toOption.get
      assertTrue(matchedSeries(build(Set(absent))) == Some(Nil))
    },

    test("the spec declares every switch signal, off") {
      val built = build(Set(fraud))
      assertTrue(LecAnnotation.values.forall { a =>
        paramValue(built, a.signalName).map(_.asInstanceOf[Boolean]) == Some(false)
      })
    },

    test("the spec holds one name row per series, at its anchor, with its legend label") {
      val rows = nameRows(build(Set.empty))
      assertTrue(
        rows.map(_.selectDynamic(VegaSpecShared.SeriesIdField).asInstanceOf[String]).toSet ==
          curves.map((c, column, _) => LECSpecBuilder.seriesIdOf(CurveKey(c.id, column))).toSet,
        rows.forall(_.loss.asInstanceOf[Double] == 100.0),
        rows.map(_.selectDynamic(LECSpecBuilder.NameField).asInstanceOf[String]).toSet == Set("Node (Inherent)", "Node (Residual)")
      )
    },

    test("a name is drawn for the hovered series whatever the switches say") {
      val opacity = js.JSON.stringify(nameLayer(build(Set.empty)).encoding.opacity)
      assertTrue(LecAnnotation.values.forall(a => !opacity.contains(a.signalName)))
    },

    test("a curve starting above the upper band is anchored where it falls to the band's top") {
      val anchor = LECSpecBuilder.nameAnchor(points(0L -> 0.9, 10L -> 0.7, 20L -> 0.5), ceiling = 1.0)
      assertTrue(near(anchor, 5.0, 0.8))
    },

    test("a curve starting inside the upper band is anchored at its first point") {
      val anchor = LECSpecBuilder.nameAnchor(points(0L -> 0.6, 10L -> 0.3, 20L -> 0.05), ceiling = 1.0)
      assertTrue(near(anchor, 0.0, 0.6))
    },

    test("a curve starting below the upper band is anchored where it falls to the lower band's top") {
      val anchor = LECSpecBuilder.nameAnchor(points(0L -> 0.4, 10L -> 0.1), ceiling = 1.0)
      assertTrue(near(anchor, 20.0 / 3.0, 0.2))
    },

    test("a curve starting inside the lower band is anchored at its first point") {
      val anchor = LECSpecBuilder.nameAnchor(points(0L -> 0.1, 10L -> 0.05), ceiling = 1.0)
      assertTrue(near(anchor, 0.0, 0.1))
    },

    test("the bands are shares of the axis, so a lower ceiling raises a curve into the upper band") {
      val anchor = LECSpecBuilder.nameAnchor(points(0L -> 0.4, 10L -> 0.1), ceiling = 0.5)
      assertTrue(near(anchor, 0.0, 0.4))
    },

    test("a curve that never falls to its band's top is anchored at its last point") {
      val anchor = LECSpecBuilder.nameAnchor(points(0L -> 0.4, 10L -> 0.3), ceiling = 1.0)
      assertTrue(near(anchor, 10.0, 0.3))
    },

    test("a curve with no point has no anchor") {
      assertTrue(LECSpecBuilder.nameAnchor(Vector.empty, ceiling = 1.0).isEmpty)
    },

    test("a series with no point has no name row among the others") {
      val empty = curve(outage).copy(curve = Vector.empty)
      val spec  = LECSpecBuilder.buildFromSeries(
        LECSpecBuilder.series(
          Vector((curve(fraud), GridColumn.Inherent, colour), (empty, GridColumn.Residual, colour)),
          Set.empty, origin = None),
        pinned = None, kept = None)
      assertTrue(
        nameRows(spec).map(_.selectDynamic(VegaSpecShared.SeriesIdField).asInstanceOf[String]) ==
          List(LECSpecBuilder.seriesIdOf(CurveKey(fraud, GridColumn.Inherent)))
      )
    },

    test("the axis top is the largest start plus headroom, and 1.0 with no point") {
      val lower = curve(outage).copy(curve = Vector(LECPoint(100L, 0.3)))
      assertTrue(
        PinnedAxes.probabilityCeiling(List(curve(fraud), lower)) == 0.5 * PinnedAxes.Headroom,
        PinnedAxes.probabilityCeiling(List(curve(fraud), curve(outage))) == 0.5 * PinnedAxes.Headroom,
        PinnedAxes.probabilityCeiling(Nil) == 1.0
      )
    },

    test("the marker layer's shape encodes the colour's field, title and legend, and no legend is titled Selection") {
      val built  = build(Set.empty)
      val marker = markerLayer(built)
      val shape  = marker.encoding.shape
      val colour = marker.encoding.color
      val shapes = shape.scale.range.asInstanceOf[js.Array[String]].toList
      val domain = shape.scale.domain.asInstanceOf[js.Array[String]].toList
      assertTrue(
        shape.field.asInstanceOf[String] == colour.field.asInstanceOf[String],
        shape.title.asInstanceOf[String] == colour.title.asInstanceOf[String],
        shape.legend.labelExpr.asInstanceOf[String] == colour.legend.labelExpr.asInstanceOf[String],
        domain == colour.scale.domain.asInstanceOf[js.Array[String]].toList,
        domain.zip(shapes).toMap == curves.map((c, column, _) =>
          LECSpecBuilder.seriesIdOf(CurveKey(c.id, column)) -> GridColumn.markerShape(column)).toMap,
        !js.JSON.stringify(built).contains("\"title\":\"Selection\"")
      )
    },

    test("the unpinned spec and the pinned extents take the same axis top") {
      val nodeCurves = curves.map(_._1)
      assertTrue(
        yDomainTop(build(Set.empty)) == PinnedAxes.probabilityCeiling(nodeCurves),
        PinnedAxes.fromCurves(nodeCurves).map(_.probabilityMax) == Some(PinnedAxes.probabilityCeiling(nodeCurves))
      )
    },

    test("a series with a point is drawn, with a visible legend") {
      val built = fromSeries(series, pinned = None, kept = Some(kept))
      assertTrue(
        lineRows(built).nonEmpty,
        legendOpacities(built) == List(1.0, 1.0, 1.0)
      )
    },

    test("no series with a kept chart: its axes, no curve, and its legend entries hidden") {
      val built = fromSeries(Vector.empty, pinned = None, kept = Some(kept))
      assertTrue(
        lineRows(built).isEmpty,
        xDomain(built) == List(0.0, kept.axes.lossMax),
        yDomainTop(built) == kept.axes.probabilityMax,
        legendDomain(built) == series.map(_.seriesId).sorted.toList,
        legendOpacities(built) == List(0.0, 0.0, 0.0)
      )
    },

    test("no series with pinned axes takes the pinned axes before the kept ones") {
      val pinned = PinnedAxes(lossMax = 900.0, probabilityMax = 0.9)
      val built  = fromSeries(Vector.empty, pinned = Some(pinned), kept = Some(kept))
      assertTrue(
        xDomain(built) == List(0.0, pinned.lossMax),
        yDomainTop(built) == pinned.probabilityMax,
        legendDomain(built) == series.map(_.seriesId).sorted.toList
      )
    },

    test("no series and no axes draws the no-data message") {
      assertTrue(isMessage(fromSeries(Vector.empty, pinned = None, kept = None)))
    },

    test("series that hold no point draw the no-data message, whatever is kept") {
      val empty = series.map(s => s.copy(curve = s.curve.copy(curve = Vector.empty)))
      assertTrue(isMessage(fromSeries(empty, pinned = None, kept = Some(kept))))
    },

    test("KeptChart.next, no box checked: nothing is kept") {
      assertTrue(KeptChart.next(Some(kept), anyChecked = false, Vector.empty).isEmpty)
    },

    test("KeptChart.next, no series: the previous chart stays kept") {
      assertTrue(KeptChart.next(Some(kept), anyChecked = true, Vector.empty) == Some(kept))
    },

    test("KeptChart.next, a series with a point: its axes and the series are kept") {
      val one = series.take(1)
      assertTrue(
        KeptChart.next(Some(kept), anyChecked = true, one) ==
          PinnedAxes.fromCurves(one.map(_.curve)).map(KeptChart(_, one)),
        KeptChart.next(None, anyChecked = true, one).map(_.series) == Some(one)
      )
    },

    test("KeptChart.after, series that have not loaded: the previous chart stays kept while a box is checked") {
      assertTrue(
        KeptChart.after(Some(kept), ChartInputs(anyChecked = true, LoadState.Loading)) == Some(kept),
        KeptChart.after(Some(kept), ChartInputs(anyChecked = true, LoadState.Idle)) == Some(kept)
      )
    },

    test("KeptChart.after, series that have not loaded and no box checked: nothing is kept") {
      assertTrue(KeptChart.after(Some(kept), ChartInputs(anyChecked = false, LoadState.Loading)).isEmpty)
    },

    test("KeptChart.after, loaded series: what KeptChart.next gives for them") {
      val one = series.take(1)
      assertTrue(
        KeptChart.after(Some(kept), ChartInputs(anyChecked = true, LoadState.Loaded(one))) ==
          KeptChart.next(Some(kept), anyChecked = true, one),
        KeptChart.after(Some(kept), ChartInputs(anyChecked = true, LoadState.Loaded(Vector.empty))) == Some(kept)
      )
    }
  )

  /** The layer of `spec` that draws the curves' lines. */
  private def lineLayer(spec: js.Dynamic): js.Dynamic =
    spec.layer.asInstanceOf[js.Array[js.Dynamic]].toList
      .find(layer => js.JSON.stringify(layer.mark).contains("\"line\"")).get

  private def lineRows(spec: js.Dynamic): List[js.Dynamic] =
    lineLayer(spec).data.values.asInstanceOf[js.Array[js.Dynamic]].toList

  /** The loss domain the spec's line layer declares. */
  private def xDomain(spec: js.Dynamic): List[Double] =
    lineLayer(spec).encoding.x.scale.domain.asInstanceOf[js.Array[Double]].toList

  /** The series ids the legend holds an entry for. */
  private def legendDomain(spec: js.Dynamic): List[String] =
    lineLayer(spec).encoding.color.scale.domain.asInstanceOf[js.Array[String]].toList

  /** The opacity of the legend's symbols, labels and title. */
  private def legendOpacities(spec: js.Dynamic): List[Double] =
    val legend = lineLayer(spec).encoding.color.legend
    List(legend.symbolOpacity, legend.labelOpacity, legend.titleOpacity).map(_.asInstanceOf[Double])

  /** Whether `spec` is the text-only spec, which has no layer. */
  private def isMessage(spec: js.Dynamic): Boolean = js.isUndefined(spec.layer)

  /** Curve points from (loss, exceedance) pairs. */
  private def points(pairs: (Long, Double)*): Vector[LECPoint] =
    pairs.toVector.map((loss, exceedance) => LECPoint(loss, exceedance.refineUnsafe[ProbabilityConstraint]))

  /** Whether `anchor` is the point (loss, exceedance), to rounding. */
  private def near(anchor: Option[(Double, Double)], loss: Double, exceedance: Double): Boolean =
    anchor.exists((l, e) => math.abs(l - loss) < Tolerance && math.abs(e - exceedance) < Tolerance)

  /** How far a computed coordinate may differ from the expected one, from
    * floating-point rounding. */
  private val Tolerance: Double = 1e-9

  /** The top of the y domain the spec's line layer declares. */
  private def yDomainTop(spec: js.Dynamic): Double =
    lineLayer(spec).encoding.y.scale.domain.asInstanceOf[js.Array[Double]](1)

  /** The layer of `spec` that encodes a shape: the marker layer. */
  private def markerLayer(spec: js.Dynamic): js.Dynamic =
    spec.layer.asInstanceOf[js.Array[js.Dynamic]].toList
      .find(layer => !js.isUndefined(layer.encoding) && !js.isUndefined(layer.encoding.shape)).get

  /** The layer of `spec` whose rows carry a series' name. */
  private def nameLayer(spec: js.Dynamic): js.Dynamic =
    spec.layer.asInstanceOf[js.Array[js.Dynamic]].toList
      .find(layer => js.JSON.stringify(layer.encoding).contains(LECSpecBuilder.NameField)).get

  private def nameRows(spec: js.Dynamic): List[js.Dynamic] =
    nameLayer(spec).data.values.asInstanceOf[js.Array[js.Dynamic]].toList
