package app.chart

import zio.test.*

import com.risquanter.register.domain.data.iron.NodeId

/** Pure tests for `ColorAssigner` and `CardPalette`: every curve takes one of
  * the four lightest shades of the family its column has in the card's
  * palette, a mitigated curve one of its palette's mitigated family, the
  * palettes name each family as ruled, and a pick of the colour a curve shows
  * wins.
  */
object ColorAssignerSpec extends ZIOSpecDefault:

  private val fraud = NodeId.fromString("01HX9ABCDE0000000000000001").toOption.get

  private val inherent = CurveKey(fraud, GridColumn.Inherent)
  private val residual = CurveKey(fraud, GridColumn.Residual)
  private val underA   = CurveKey(fraud, GridColumn.User(UserColumn.A))
  private val underB   = CurveKey(fraud, GridColumn.User(UserColumn.B))

  private val palette = CardPalette.OrangeAqua

  private def shadeOf(curve: CurveKey) = ColorAssigner.shade(palette, curve)

  /** The key of a curve's own colour. */
  private def own(curve: CurveKey) = ColorAssigner.CurveColorKey(curve, ColorAssigner.CurveColorKind.Own)

  /** The families a palette names, in column order. */
  private def families(p: CardPalette) = p.inherent +: p.residual +: p.user

  def spec = suite("ColorAssigner")(

    test("Fraud's Inherent box alone: its curve is a shade of the palette's Inherent family") {
      val colours = ColorAssigner.assign(Set(inherent), Set.empty, palette, Map.empty)
      assertTrue(colours == Map(inherent -> shadeOf(inherent)), PaletteData.Orange.contains(colours(inherent)))
    },

    test("Fraud's Residual box as well: its curve is a shade of the palette's Residual family") {
      val colours = ColorAssigner.assign(Set(inherent, residual), Set.empty, palette, Map.empty)
      assertTrue(
        colours == Map(inherent -> shadeOf(inherent), residual -> shadeOf(residual)),
        PaletteData.Aqua.contains(colours(residual))
      )
    },

    test("the Inherent box unchecked: the Residual curve keeps its shade") {
      val both = ColorAssigner.assign(Set(inherent, residual), Set.empty, palette, Map.empty)
      val one  = ColorAssigner.assign(Set(residual), Set.empty, palette, Map.empty)
      assertTrue(one == Map(residual -> both(residual)))
    },

    test("the Inherent box checked again: both curves have the shades they had") {
      val before = ColorAssigner.assign(Set(inherent, residual), Set.empty, palette, Map.empty)
      val again  = ColorAssigner.assign(Set(inherent, residual), Set.empty, palette, Map.empty)
      assertTrue(again == before)
    },

    test("another card's palette gives the same curve that palette's shade") {
      val colours = ColorAssigner.assign(Set(residual), Set.empty, CardPalette.PurplePink, Map.empty)
      assertTrue(
        colours == Map(residual -> ColorAssigner.shade(CardPalette.PurplePink, residual)),
        PaletteData.Pink.contains(colours(residual))
      )
    },

    test("a curve under every column takes a shade of that column's family, among its four lightest") {
      assertTrue(CardPalette.values.forall { p =>
        GridColumn.all.forall { column =>
          val family = CardPalette.familyOf(p, column)
          family.take(PaletteData.CurveShadeCount).contains(ColorAssigner.shade(p, CurveKey(fraud, column)))
        }
      })
    },

    test("a node checked under all eight columns takes eight distinct colours") {
      val curves = GridColumn.all.map(CurveKey(fraud, _))
      assertTrue(CardPalette.values.forall(p => curves.map(ColorAssigner.shade(p, _)).distinct.size == GridColumn.all.size))
    },

    test("the user columns take the palette's user families in the order of UserColumn") {
      assertTrue(
        CardPalette.familyOf(palette, GridColumn.User(UserColumn.A)) == PaletteData.Lime,
        CardPalette.familyOf(palette, GridColumn.User(UserColumn.B)) == PaletteData.Red,
        CardPalette.familyOf(palette, GridColumn.User(UserColumn.F)) == PaletteData.Pink,
        CardPalette.values.forall(_.user.size == UserColumn.values.length)
      )
    },

    test("no palette names a family twice") {
      assertTrue(CardPalette.values.forall(p => families(p).distinct.size == families(p).size))
    },

    test("no family appears twice among the palettes' Inherent, Residual, A and B") {
      val firstFour = CardPalette.values.toVector.flatMap(p => families(p).take(4))
      assertTrue(firstFour.distinct.size == firstFour.size)
    },

    test("a card's swatch is its Inherent family's") {
      assertTrue(CardPalette.swatch(palette) == PaletteData.familySwatch(PaletteData.Orange))
    },

    test("a picked colour wins, and a picked colour of a curve with no checked box colours nothing") {
      val picked  = PaletteData.Purple.head
      val colours = ColorAssigner.assign(Set(inherent), Set.empty, palette, Map(own(inherent) -> picked, own(residual) -> picked))
      assertTrue(colours == Map(inherent -> picked))
    },

    test("a mitigated curve takes a shade of the palette's mitigated family, among its four lightest") {
      val colours = ColorAssigner.assign(Set(underA), Set((fraud, UserColumn.A)), palette, Map.empty)
      assertTrue(CardPalette.values.forall { p =>
        val shade = ColorAssigner.assign(Set(underA), Set((fraud, UserColumn.A)), p, Map.empty)(underA)
        p.mitigated.take(PaletteData.CurveShadeCount).contains(shade)
      }, PaletteData.Emerald.contains(colours(underA)))
    },

    test("columns A and B give one mitigated node two colours") {
      val colours = ColorAssigner.assign(Set(underA, underB), Set((fraud, UserColumn.A), (fraud, UserColumn.B)), palette, Map.empty)
      assertTrue(colours(underA) != colours(underB))
    },

    test("every user column gives a mitigated curve a shade of the palette's mitigated family") {
      assertTrue(CardPalette.values.forall { p =>
        UserColumn.values.forall { column =>
          val curve = CurveKey(fraud, GridColumn.User(column))
          p.mitigated.contains(ColorAssigner.assign(Set(curve), Set((fraud, column)), p, Map.empty)(curve))
        }
      })
    },

    test("a mitigated curve takes its mitigated pick and not its own pick, and an unmitigated curve the reverse") {
      val ownPick       = PaletteData.Red.head
      val mitigatedPick = PaletteData.Blue.head
      val picks         = Map(own(underA) -> ownPick, ColorAssigner.CurveColorKey(underA, ColorAssigner.CurveColorKind.Mitigated) -> mitigatedPick)
      val mitigated     = ColorAssigner.assign(Set(underA), Set((fraud, UserColumn.A)), palette, picks)
      val unmitigated   = ColorAssigner.assign(Set(underA), Set.empty, palette, picks)
      assertTrue(mitigated == Map(underA -> mitigatedPick), unmitigated == Map(underA -> ownPick))
    },

    test("a palette's mitigated family is none of its eight column families") {
      assertTrue(CardPalette.values.forall(p => !families(p).contains(p.mitigated)))
    }
  )
