package app.views

import zio.test.*
import io.github.iltotore.iron.{autoRefine, refineUnsafe}

import app.chart.{ChartInputs, ChartSeries, CurveKey, GridColumn, KeptChart, LECSpecBuilder, PinnedAxes}
import app.core.{LocalProblem, ViewFailure}
import app.state.LoadState
import app.views.AnalyzeView.{DrawnCurves, PanelInput, PanelsKept}
import com.risquanter.register.domain.data.{LECNodeCurve, LECPoint}
import com.risquanter.register.domain.data.iron.{NodeId, ProbabilityConstraint, SafeName}
import com.risquanter.register.domain.data.iron.HexColor.HexColor

/** Tests for `AnalyzeView.panelCharts`: what each Side by side panel draws,
  * from every panel's inputs. Also for what the panels and the Overlay chart
  * keep of the last charts that had a curve. */
object AnalyzeViewPanelChartsSpec extends ZIOSpecDefault:

  private def nid(i: Int): NodeId =
    NodeId.fromString(f"01HX9ABCDE00000000000000$i%02d").toOption.get

  private def curve(i: Int, points: (Long, Double)*): LECNodeCurve =
    LECNodeCurve(
      nid(i),
      name = SafeName.fromString(s"c$i").toOption.get,
      curve = points.toVector.map((l, p) => LECPoint(l, p.refineUnsafe[ProbabilityConstraint])),
      quantiles = Map.empty,
      averageAnnualLoss = 0.0,
      probabilityOfNoLoss = 1.0
    )

  private val firstColor: HexColor  = HexColor("#aa0000")
  private val secondColor: HexColor = HexColor("#0000aa")

  /** The colour of each node's Inherent curve. */
  private val colors: Map[CurveKey, HexColor] = Map(
    CurveKey(nid(1), GridColumn.Inherent) -> firstColor,
    CurveKey(nid(2), GridColumn.Inherent) -> secondColor
  )

  private val firstCurve: LECNodeCurve  = curve(1, 10L -> 0.5, 200L -> 0.1)
  private val secondCurve: LECNodeCurve = curve(2, 50L -> 0.3, 800L -> 0.05)

  /** An answer holding one node's Inherent curve. */
  private def drawn(nodeCurve: LECNodeCurve): DrawnCurves =
    Map(nodeCurve.id -> List((GridColumn.Inherent, nodeCurve)))

  private val failure: ViewFailure = LocalProblem.NoActiveWorkspace

  private def panel(shown: Boolean, curves: LoadState[DrawnCurves], checked: Set[NodeId]): PanelInput =
    PanelInput(shown, curves, checked, matched = Set.empty, colors = colors, origin = None)

  /** A shown panel whose card holds a checked box on the first node and has
    * its answer, and one on the second node. */
  private val firstLoaded: PanelInput  = panel(shown = true, LoadState.Loaded(drawn(firstCurve)), Set(nid(1)))
  private val secondLoaded: PanelInput = panel(shown = true, LoadState.Loaded(drawn(secondCurve)), Set(nid(2)))

  /** A shown panel whose card holds a checked box and whose request is in
    * flight. */
  private val secondLoading: PanelInput = panel(shown = true, LoadState.Loading, Set(nid(2)))

  /** A shown panel whose card holds no checked box. */
  private val unchecked: PanelInput = panel(shown = true, LoadState.Idle, Set.empty)

  /** The series of one node's Inherent curve in `color`, as a panel with no
    * matched node and no legend origin draws it. */
  private def seriesOf(nodeCurve: LECNodeCurve, color: HexColor): Vector[ChartSeries] =
    LECSpecBuilder.series(Vector((nodeCurve, GridColumn.Inherent, color)), matched = Set.empty, origin = None)

  private val firstSeries  = seriesOf(firstCurve, firstColor)
  private val secondSeries = seriesOf(secondCurve, secondColor)

  /** Two panels that have kept nothing yet. */
  private val nothingKept: PanelsKept = PanelsKept(None, None, Vector(None))

  /** An Overlay chart kept from the first curve. */
  private val overlayKept: KeptChart =
    KeptChart(PinnedAxes(lossMax = 200.0, probabilityMax = 0.5), firstSeries)

  def spec = suite("AnalyzeView.panelCharts")(

    test("when every shown panel has its answer, each draws its own curves in its own colours") {
      val charts = AnalyzeView.panelCharts(firstLoaded, Vector(secondLoaded))
      assertTrue(
        charts.baseline.series == LoadState.Loaded(firstSeries),
        charts.slots.map(_.series) == Vector(LoadState.Loaded(secondSeries))
      )
    },

    test("a panel that has its answer is Loading while another shown panel's request is in flight") {
      val charts = AnalyzeView.panelCharts(firstLoaded, Vector(secondLoading))
      assertTrue(
        charts.baseline.series == LoadState.Loading,
        charts.slots.map(_.series) == Vector(LoadState.Loading)
      )
    },

    test("a shown panel whose card holds no checked box is Idle while another panel loads") {
      val charts = AnalyzeView.panelCharts(unchecked, Vector(secondLoading))
      assertTrue(
        charts.baseline.series == LoadState.Idle,
        charts.slots.map(_.series) == Vector(LoadState.Loading)
      )
    },

    test("a shown panel whose card holds no checked box is Idle once the others have their answers") {
      val charts = AnalyzeView.panelCharts(firstLoaded, Vector(unchecked))
      assertTrue(
        charts.baseline.series == LoadState.Loaded(firstSeries),
        charts.slots.map(_.series) == Vector(LoadState.Idle)
      )
    },

    test("a panel that is not shown is Idle, whatever its curves and checked boxes") {
      val hidden = secondLoaded.copy(shown = false)
      val charts = AnalyzeView.panelCharts(firstLoaded, Vector(hidden))
      assertTrue(charts.slots.map(_.series) == Vector(LoadState.Idle))
    },

    test("a panel that is not shown does not hold the shown panels at Loading") {
      val hidden = secondLoading.copy(shown = false)
      val charts = AnalyzeView.panelCharts(firstLoaded, Vector(hidden))
      assertTrue(charts.baseline.series == LoadState.Loaded(firstSeries))
    },

    test("a failed panel is Failed, and a panel that has its answer beside it draws its curves") {
      val failed = panel(shown = true, LoadState.Failed(failure), Set(nid(2)))
      val charts = AnalyzeView.panelCharts(firstLoaded, Vector(failed))
      assertTrue(
        charts.baseline.series == LoadState.Loaded(firstSeries),
        charts.slots.map(_.series) == Vector(LoadState.Failed(failure))
      )
    },

    test("a panel that has its answer waits for a loading panel though a third has failed, and the failed one is Failed at once") {
      val failed = panel(shown = true, LoadState.Failed(failure), Set(nid(2)))
      val charts = AnalyzeView.panelCharts(firstLoaded, Vector(failed, secondLoading))
      assertTrue(
        charts.baseline.series == LoadState.Loading,
        charts.slots.map(_.series) == Vector(LoadState.Failed(failure), LoadState.Loading)
      )
    },

    test("a panel with a checked box and Idle curves holds the others at Loading: its request is due") {
      val due = panel(shown = true, LoadState.Idle, Set(nid(2)))
      val charts = AnalyzeView.panelCharts(firstLoaded, Vector(due))
      assertTrue(
        charts.baseline.series == LoadState.Loading,
        charts.slots.map(_.series) == Vector(LoadState.Loading)
      )
    },

    test("an answer with no curve for the checked box is Loaded with nothing to draw") {
      val empty = panel(shown = true, LoadState.Loaded(Map.empty), Set(nid(1)))
      assertTrue(AnalyzeView.panelCharts(empty, Vector.empty).baseline.series == LoadState.Loaded(Vector.empty))
    },

    test("the axes span the curves of every shown panel") {
      val charts = AnalyzeView.panelCharts(firstLoaded, Vector(secondLoaded))
      assertTrue(charts.axes == PinnedAxes.fromCurves(List(firstCurve, secondCurve)))
    },

    test("the axes leave out the curves of a panel that is not shown") {
      val charts = AnalyzeView.panelCharts(firstLoaded, Vector(secondLoaded.copy(shown = false)))
      assertTrue(charts.axes == PinnedAxes.fromCurves(List(firstCurve)))
    },

    test("no axes are given while no shown panel has a curve") {
      assertTrue(AnalyzeView.panelCharts(unchecked, Vector(secondLoading)).axes.isEmpty)
    },

    test("the panels keep their shared axes and their charts while no panel draws a curve") {
      val drawing = AnalyzeView.panelsKeptAfter(nothingKept, AnalyzeView.panelCharts(firstLoaded, Vector(secondLoaded)))
      val noCurve = panel(shown = true, LoadState.Loaded(Map.empty), Set(nid(1)))
      val after   = AnalyzeView.panelsKeptAfter(drawing, AnalyzeView.panelCharts(noCurve, Vector(noCurve)))
      assertTrue(
        drawing.axes == PinnedAxes.fromCurves(List(firstCurve, secondCurve)),
        drawing.baseline.map(_.series.map(_.curve)) == Some(Vector(firstCurve)),
        after == drawing
      )
    },

    test("the panels drop their axes and their charts once no shown panel's card holds a checked box") {
      val drawing = AnalyzeView.panelsKeptAfter(nothingKept, AnalyzeView.panelCharts(firstLoaded, Vector(secondLoaded)))
      val after   = AnalyzeView.panelsKeptAfter(drawing, AnalyzeView.panelCharts(unchecked, Vector(unchecked)))
      assertTrue(after == nothingKept)
    },

    test("a panel whose card holds no checked box drops its chart, and the others keep theirs and the axes") {
      val drawing = AnalyzeView.panelsKeptAfter(nothingKept, AnalyzeView.panelCharts(firstLoaded, Vector(secondLoaded)))
      val noCurve = panel(shown = true, LoadState.Loaded(Map.empty), Set(nid(1)))
      val after   = AnalyzeView.panelsKeptAfter(drawing, AnalyzeView.panelCharts(noCurve, Vector(unchecked)))
      assertTrue(
        after.axes == drawing.axes,
        after.baseline == drawing.baseline,
        after.slots == Vector(None)
      )
    },

    test("the Overlay keeps nothing while the baseline card's own chart is shown") {
      assertTrue(AnalyzeView.overlayKeptAfter(Some(overlayKept), Left(LoadState.Idle)).isEmpty)
    },

    test("the Overlay keeps its chart while its series have not arrived, and drops it once no box is checked") {
      assertTrue(
        AnalyzeView.overlayKeptAfter(Some(overlayKept), Right(ChartInputs(anyChecked = true, LoadState.Loading))) == Some(overlayKept),
        AnalyzeView.overlayKeptAfter(Some(overlayKept), Right(ChartInputs(anyChecked = false, LoadState.Idle))).isEmpty
      )
    },

    test("a panel's chart holds a checked box when the panel is shown and its card holds one, whatever the state of its curves") {
      def chart(input: PanelInput): ChartInputs = AnalyzeView.panelCharts(input, Vector.empty).baseline
      assertTrue(
        !chart(unchecked).anyChecked,
        !chart(firstLoaded.copy(shown = false)).anyChecked,
        chart(secondLoading).anyChecked,
        chart(panel(shown = true, LoadState.Loaded(Map.empty), Set(nid(1)))).anyChecked,
        chart(panel(shown = true, LoadState.Failed(failure), Set(nid(1)))).anyChecked,
        chart(panel(shown = true, LoadState.Idle, Set(nid(1)))).anyChecked
      )
    }
  )
