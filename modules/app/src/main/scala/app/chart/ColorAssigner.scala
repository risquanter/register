package app.chart

import com.risquanter.register.domain.data.iron.NodeId
import com.risquanter.register.domain.data.iron.HexColor.HexColor
import com.risquanter.register.domain.data.LECNodeCurve

/** Assigns a hex colour to each curve of a card: a shade of the family the
  * card's palette names for the curve's column.
  *
  * Each column of a card has its own family, so a node's curves never share a
  * colour.
  *
  * Picked colours take precedence over automatic assignment.
  */
object ColorAssigner:

  /** Deterministic shade pick: the column picks the family, and the node's
    * hash picks one of the shades of it a curve can take. Shared with
    * `CompareColorAssigner`, which shades each side's curves.
    *
    * {{{
    * // the node's hash picks shade 2 of 4, on the first card's palette
    * shade(CardPalette.OrangeAqua, CurveKey(node, GridColumn.Inherent))   // PaletteData.Orange(2)
    * shade(CardPalette.OrangeAqua, CurveKey(node, GridColumn.Residual))   // PaletteData.Aqua(2)
    * }}}
    */
  def shade(palette: CardPalette, curve: CurveKey): HexColor =
    val shades = PaletteData.curveShades(CardPalette.familyOf(palette, curve.column))
    shades((curve.node.value.hashCode & 0x7fffffff) % shades.size)

  /** Assign each checked curve its colour.
    *
    * @param checked   Every curve the card holds a checked box for
    * @param palette   The card's palette
    * @param overrides Picked colours, applied over the automatic ones
    * @return Map from curve to HexColor for every curve in `checked`
    */
  def assign(
    checked:   Set[CurveKey],
    palette:   CardPalette,
    overrides: Map[CurveKey, HexColor]
  ): Map[CurveKey, HexColor] =
    val automatic: Map[CurveKey, HexColor] =
      checked.iterator.map(curve => curve -> shade(palette, curve)).toMap
    automatic ++ overrides.view.filterKeys(automatic.contains)

  /** Select the visible nodes' curves and pair each with its curve's colour.
    *
    * Pure function bridging the curves + colour map into the triples
    * `LECSpecBuilder.build` expects. A curve missing from the colour map is
    * silently dropped (defensive against mid-update signal races in Laminar).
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
