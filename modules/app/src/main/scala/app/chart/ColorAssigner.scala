package app.chart

import com.risquanter.register.domain.data.iron.NodeId
import com.risquanter.register.domain.data.iron.HexColor.HexColor
import com.risquanter.register.domain.data.LECNodeCurve

/** Assigns a hex colour to each curve of a card: a shade of the family the
  * card's palette names for the curve's column, or, for a leaf curve under a
  * user column while a mitigation is on at the leaf, a shade of the palette's
  * mitigated family.
  *
  * Each column of a card has its own family, so a node's own colours never
  * coincide.
  *
  * Picked colours take precedence over automatic assignment.
  */
object ColorAssigner:

  /** Which of a drawn curve's two colours: its own, or the one it takes while
    * a mitigation is on at its leaf in its column. */
  enum CurveColorKind:
    case Own, Mitigated

  /** One of a curve's two colours: the key a pick and a preview are held
    * under. */
  final case class CurveColorKey(curve: CurveKey, kind: CurveColorKind)

  /** Deterministic shade pick: the column picks the family, and the node's
    * hash picks one of the shades of it a curve can take.
    *
    * {{{
    * // the node's hash picks shade 2 of 4, on the first card's palette
    * shade(CardPalette.OrangeAqua, CurveKey(node, GridColumn.Inherent))   // PaletteData.Orange(2)
    * shade(CardPalette.OrangeAqua, CurveKey(node, GridColumn.Residual))   // PaletteData.Aqua(2)
    * }}}
    */
  def shade(palette: CardPalette, curve: CurveKey): HexColor =
    val shades = PaletteData.curveShades(CardPalette.familyOf(palette, curve.column))
    shades(shadeIndex(curve.node) % shades.size)

  /** Each checked curve's colour: for a mitigated curve its mitigated pick,
    * else the shade of the palette's mitigated family; for any other curve its
    * own pick, else its column's shade. A pick of the kind a curve does not
    * show colours nothing.
    *
    * {{{
    * // Ransomware under A, mitigated, with an own pick of red only
    * assign(Set(a), Set((ransomware, UserColumn.A)), OrangeAqua,
    *   Map(CurveColorKey(a, Own) -> red))                     // Map(a -> an Emerald shade)
    * }}}
    *
    * @param checked   Every curve the card holds a checked box for
    * @param mitigated The leaves under a user column with a mitigation on there
    * @param palette   The card's palette
    * @param picks     Picked colours, each for one of a curve's two colours
    */
  def assign(
    checked:   Set[CurveKey],
    mitigated: Set[(NodeId, UserColumn)],
    palette:   CardPalette,
    picks:     Map[CurveColorKey, HexColor]
  ): Map[CurveKey, HexColor] =
    checked.iterator.map { curve =>
      val (kind, automatic) = curve.column match
        case GridColumn.Inherent | GridColumn.Residual => (CurveColorKind.Own, shade(palette, curve))
        case GridColumn.User(user) =>
          mitigated.contains((curve.node, user)) match
            case true  => (CurveColorKind.Mitigated, mitigatedShade(palette, curve.node, user))
            case false => (CurveColorKind.Own, shade(palette, curve))
      curve -> picks.getOrElse(CurveColorKey(curve, kind), automatic)
    }.toMap

  /** A mitigated curve's automatic colour: a shade of the palette's mitigated
    * family. The node's hash picks the shade as in `shade`, moved on by the
    * column's position, so columns A to D give one node four colours. The
    * index is reduced before the position is added, so the sum cannot
    * overflow. */
  private def mitigatedShade(palette: CardPalette, node: NodeId, column: UserColumn): HexColor =
    val shades = PaletteData.curveShades(palette.mitigated)
    shades((shadeIndex(node) % shades.size + column.ordinal) % shades.size)

  /** The node's hash made non-negative. */
  private def shadeIndex(node: NodeId): Int = node.value.hashCode & 0x7fffffff

  /** Select the visible nodes' curves and pair each with its curve's colour.
    *
    * Pure function bridging the curves + colour map into the triples
    * `LECSpecBuilder.build` expects. A curve missing from the colour map is
    * dropped, which covers a colour map one update behind the curves.
    *
    * @param curves   Each node's curves to draw, each with its column
    * @param visible  Set of node IDs that should appear in the chart
    * @param colorMap Colour assignments (output of `assign`)
    * @return The curves sorted by NodeId for deterministic legend order
    */
  def pairWithColors(
    curves:   Map[NodeId, List[(GridColumn, LECNodeCurve)]],
    visible:  Set[NodeId],
    colorMap: Map[CurveKey, HexColor]
  ): Vector[(LECNodeCurve, GridColumn, HexColor)] =
    visible.toVector
      .sortBy(_.value)
      .flatMap { nid =>
        for
          (column, curve) <- curves.getOrElse(nid, Nil).toVector
          color           <- colorMap.get(CurveKey(nid, column)).toVector
        yield (curve, column, color)
      }
