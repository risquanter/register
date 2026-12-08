package app.chart

import scala.scalajs.js

import zio.test.*
import io.github.iltotore.iron.autoRefine

import com.risquanter.register.domain.data.{LECNodeCurve, LECPoint}
import com.risquanter.register.domain.data.iron.{NodeId, SafeName}

/** Tests for what a built LEC spec declares for the matches highlight. */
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
    LECSpecBuilder.build(curves, matched, origin = None, pinned = None)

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

    test("the spec declares the matches highlight signal, off") {
      val declared = paramValue(build(Set(fraud)), LecAnnotation.Matches.signalName)
      assertTrue(declared.map(_.asInstanceOf[Boolean]) == Some(false))
    }
  )
