package app.views

import zio.test.*
import io.github.iltotore.iron.{autoRefine, refineUnsafe}

import app.chart.{CurveKey, GridColumn, PinnedAxes}
import app.core.{LocalProblem, ViewFailure}
import app.state.LoadState
import app.views.AnalyzeView.{DrawnCurves, PanelChart, PanelInput}
import com.risquanter.register.domain.data.{LECNodeCurve, LECPoint}
import com.risquanter.register.domain.data.iron.{NodeId, ProbabilityConstraint, SafeName}
import com.risquanter.register.domain.data.iron.HexColor.HexColor

/** Tests for `AnalyzeView.panelCharts`: what each Side by side panel draws,
  * from every panel's inputs. */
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

  private val firstPairs  = Vector((firstCurve, GridColumn.Inherent, firstColor))
  private val secondPairs = Vector((secondCurve, GridColumn.Inherent, secondColor))

  def spec = suite("AnalyzeView.panelCharts")(

    test("when every shown panel has its answer, each draws its own curves in its own colours") {
      val charts = AnalyzeView.panelCharts(firstLoaded, Vector(secondLoaded))
      assertTrue(
        charts.baseline.curves == LoadState.Loaded(firstPairs),
        charts.slots.map(_.curves) == Vector(LoadState.Loaded(secondPairs))
      )
    },

    test("a panel that has its answer is Loading while another shown panel's request is in flight") {
      val charts = AnalyzeView.panelCharts(firstLoaded, Vector(secondLoading))
      assertTrue(
        charts.baseline.curves == LoadState.Loading,
        charts.slots.map(_.curves) == Vector(LoadState.Loading)
      )
    },

    test("a shown panel whose card holds no checked box is Idle while another panel loads") {
      val charts = AnalyzeView.panelCharts(unchecked, Vector(secondLoading))
      assertTrue(
        charts.baseline.curves == LoadState.Idle,
        charts.slots.map(_.curves) == Vector(LoadState.Loading)
      )
    },

    test("a shown panel whose card holds no checked box is Idle once the others have their answers") {
      val charts = AnalyzeView.panelCharts(firstLoaded, Vector(unchecked))
      assertTrue(
        charts.baseline.curves == LoadState.Loaded(firstPairs),
        charts.slots.map(_.curves) == Vector(LoadState.Idle)
      )
    },

    test("a panel that is not shown is Idle, whatever its curves and checked boxes") {
      val hidden = secondLoaded.copy(shown = false)
      val charts = AnalyzeView.panelCharts(firstLoaded, Vector(hidden))
      assertTrue(charts.slots.map(_.curves) == Vector(LoadState.Idle))
    },

    test("a panel that is not shown does not hold the shown panels at Loading") {
      val hidden = secondLoading.copy(shown = false)
      val charts = AnalyzeView.panelCharts(firstLoaded, Vector(hidden))
      assertTrue(charts.baseline.curves == LoadState.Loaded(firstPairs))
    },

    test("a failed panel is Failed, and a panel that has its answer beside it draws its curves") {
      val failed = panel(shown = true, LoadState.Failed(failure), Set(nid(2)))
      val charts = AnalyzeView.panelCharts(firstLoaded, Vector(failed))
      assertTrue(
        charts.baseline.curves == LoadState.Loaded(firstPairs),
        charts.slots.map(_.curves) == Vector(LoadState.Failed(failure))
      )
    },

    test("an answer with no curve for the checked box is Loaded with nothing to draw") {
      val empty = panel(shown = true, LoadState.Loaded(Map.empty), Set(nid(1)))
      assertTrue(AnalyzeView.panelCharts(empty, Vector.empty).baseline.curves == LoadState.Loaded(Vector.empty))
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

    test("an Idle panel keeps nothing, and a Loading, Loaded or Failed panel keeps what it kept") {
      def chart(curves: LoadState[Vector[(LECNodeCurve, GridColumn, HexColor)]]): PanelChart =
        PanelChart(curves, matched = Set.empty, origin = None)
      assertTrue(
        !chart(LoadState.Idle).anyChecked,
        chart(LoadState.Loading).anyChecked,
        chart(LoadState.Loaded(Vector.empty)).anyChecked,
        chart(LoadState.Failed(failure)).anyChecked
      )
    }
  )
