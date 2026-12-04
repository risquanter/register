package app.chart

import zio.test.*

import com.risquanter.register.domain.data.iron.NodeId

/** Pure tests for `ColorAssigner`: the palette each curve takes by who checked
  * its box, the shade within a palette, and picked colours. */
object ColorAssignerSpec extends ZIOSpecDefault:

  private val fraud = NodeId.fromString("01HX9ABCDE0000000000000001").toOption.get

  private val inherent = CurveKey(fraud, GridColumn.Inherent)
  private val residual = CurveKey(fraud, GridColumn.Residual)

  private def green(curve: CurveKey)  = ColorAssigner.shade(PaletteData.Green, curve)
  private def purple(curve: CurveKey) = ColorAssigner.shade(PaletteData.Purple, curve)

  def spec = suite("ColorAssigner")(

    test("the run checks Fraud's Inherent box: its Inherent curve is green") {
      val colours = ColorAssigner.assign(Set(inherent), queryNodes = Set(fraud), runBoxes = Set(fraud), Map.empty)
      assertTrue(colours == Map(inherent -> green(inherent)))
    },

    test("the user then checks Fraud's Residual box: Inherent stays green and Residual is purple") {
      val colours = ColorAssigner.assign(Set(inherent, residual), Set(fraud), Set(fraud), Map.empty)
      assertTrue(colours == Map(inherent -> green(inherent), residual -> purple(residual)))
    },

    test("the user then unchecks the Inherent box: Residual stays purple") {
      val colours = ColorAssigner.assign(Set(residual), Set(fraud), runBoxes = Set.empty, Map.empty)
      assertTrue(colours == Map(residual -> purple(residual)))
    },

    test("the user checks the Inherent box again: both are purple, in two shades") {
      val colours = ColorAssigner.assign(Set(inherent, residual), Set(fraud), runBoxes = Set.empty, Map.empty)
      assertTrue(
        colours == Map(inherent -> purple(inherent), residual -> purple(residual)),
        colours(inherent) != colours(residual)
      )
    },

    test("a box on a node the query does not colour takes the card's palette") {
      val colours = ColorAssigner.assign(Set(residual), Set.empty, Set.empty, Map.empty, aquaPalette = PaletteData.Orange)
      assertTrue(colours == Map(residual -> ColorAssigner.shade(PaletteData.Orange, residual)))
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
      val picked  = PaletteData.Orange.head
      val colours = ColorAssigner.assign(Set(inherent), Set.empty, Set.empty, Map(inherent -> picked, residual -> picked))
      assertTrue(colours == Map(inherent -> picked))
    }
  )
