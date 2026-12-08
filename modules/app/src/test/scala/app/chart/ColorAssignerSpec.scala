package app.chart

import zio.test.*

import com.risquanter.register.domain.data.iron.NodeId

/** Pure tests for `ColorAssigner`: every curve takes a shade of the card's
  * palette, the shade is the node's moved on by the column, and a picked
  * colour wins. */
object ColorAssignerSpec extends ZIOSpecDefault:

  private val fraud = NodeId.fromString("01HX9ABCDE0000000000000001").toOption.get

  private val inherent = CurveKey(fraud, GridColumn.Inherent)
  private val residual = CurveKey(fraud, GridColumn.Residual)

  private val palette = PaletteData.Orange

  private def shadeOf(curve: CurveKey) = ColorAssigner.shade(palette, curve)

  def spec = suite("ColorAssigner")(

    test("Fraud's Inherent box alone: its curve is a shade of the card's palette") {
      val colours = ColorAssigner.assign(Set(inherent), palette, Map.empty)
      assertTrue(colours == Map(inherent -> shadeOf(inherent)), palette.contains(colours(inherent)))
    },

    test("Fraud's Residual box as well: two shades of the card's palette") {
      val colours = ColorAssigner.assign(Set(inherent, residual), palette, Map.empty)
      assertTrue(
        colours == Map(inherent -> shadeOf(inherent), residual -> shadeOf(residual)),
        colours(inherent) != colours(residual)
      )
    },

    test("the Inherent box unchecked: the Residual curve keeps its shade") {
      val both = ColorAssigner.assign(Set(inherent, residual), palette, Map.empty)
      val one  = ColorAssigner.assign(Set(residual), palette, Map.empty)
      assertTrue(one == Map(residual -> both(residual)))
    },

    test("the Inherent box checked again: both curves have the shades they had") {
      val before = ColorAssigner.assign(Set(inherent, residual), palette, Map.empty)
      val again  = ColorAssigner.assign(Set(inherent, residual), palette, Map.empty)
      assertTrue(again == before)
    },

    test("another card's palette gives the same curve that palette's shade") {
      val colours = ColorAssigner.assign(Set(residual), PaletteData.Aqua, Map.empty)
      assertTrue(colours == Map(residual -> ColorAssigner.shade(PaletteData.Aqua, residual)))
    },

    test("a node checked under all eight columns takes eight distinct shades of one palette") {
      val curves = GridColumn.all.map(CurveKey(fraud, _))
      assertTrue(curves.map(ColorAssigner.shade(PaletteData.Aqua, _)).distinct.size == GridColumn.all.size)
    },

    test("an Inherent curve takes its node's shade") {
      val nodeShade = PaletteData.Aqua((fraud.value.hashCode & 0x7fffffff) % PaletteData.Aqua.size)
      assertTrue(ColorAssigner.shade(PaletteData.Aqua, inherent) == nodeShade)
    },

    test("a picked colour wins, and a picked colour of a curve with no checked box colours nothing") {
      val picked  = PaletteData.Purple.head
      val colours = ColorAssigner.assign(Set(inherent), palette, Map(inherent -> picked, residual -> picked))
      assertTrue(colours == Map(inherent -> picked))
    }
  )
