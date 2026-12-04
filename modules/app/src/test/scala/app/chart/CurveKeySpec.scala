package app.chart

import zio.test.*

import com.risquanter.register.domain.data.iron.NodeId

/** Pure tests for a curve's series id and its inverse. */
object CurveKeySpec extends ZIOSpecDefault:

  private val node = NodeId.fromString("01HX9ABCDE0000000000000001").toOption.get

  def spec = suite("CurveKey series ids")(

    test("curveKeyOf reads back the series id of every column's curve") {
      assertTrue(GridColumn.all.forall { column =>
        val curve = CurveKey(node, column)
        LECSpecBuilder.curveKeyOf(LECSpecBuilder.seriesIdOf(curve)) == Some(curve)
      })
    },

    test("the Inherent curve's series id is the bare node id, and another column's carries its label") {
      assertTrue(
        LECSpecBuilder.seriesIdOf(CurveKey(node, GridColumn.Inherent)) == node.value,
        LECSpecBuilder.seriesIdOf(CurveKey(node, GridColumn.User(UserColumn.A))) == s"${node.value}~A"
      )
    },

    test("an Overlay series id, an unknown label and text that is no id give no curve") {
      assertTrue(
        LECSpecBuilder.curveKeyOf(s"${node.value}@s1").isEmpty,
        LECSpecBuilder.curveKeyOf(s"${node.value}~A@s1").isEmpty,
        LECSpecBuilder.curveKeyOf(s"${node.value}~Z").isEmpty,
        LECSpecBuilder.curveKeyOf("not an id").isEmpty
      )
    },

    test("position gives each column its place among all columns") {
      assertTrue(GridColumn.all.zipWithIndex.forall((column, i) => GridColumn.position(column) == i))
    }
  )
