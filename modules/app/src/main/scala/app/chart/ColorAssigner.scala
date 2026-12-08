package app.chart

import com.risquanter.register.domain.data.iron.NodeId
import com.risquanter.register.domain.data.iron.HexColor.HexColor
import com.risquanter.register.domain.data.LECNodeCurve

/** Assigns a hex colour to each curve of a card: a shade of the card's
  * palette.
  *
  * The shade is the node's shade moved on by the column's position. A palette
  * holds eight shades and a card at most eight columns, so a node's curves
  * never share a shade.
  *
  * Picked colours take precedence over automatic assignment.
  */
object ColorAssigner:

  /** Deterministic shade pick: the node's hash picks a shade, and the column's
    * position moves it on. An Inherent curve takes its node's shade. Shared
    * with `CompareColorAssigner`, which shades each side's curves.
    *
    * {{{
    * // the node's hash picks shade 6 of 8
    * shade(palette, CurveKey(node, GridColumn.Inherent))   // palette(6)
    * shade(palette, CurveKey(node, GridColumn.Residual))   // palette(7)
    * shade(palette, CurveKey(node, GridColumn.User(A)))    // palette(0)
    * }}}
    */
  def shade(palette: Vector[HexColor], curve: CurveKey): HexColor =
    val nodeShade = (curve.node.value.hashCode & 0x7fffffff) % palette.size
    palette((nodeShade + GridColumn.position(curve.column)) % palette.size)

  /** Assign each checked curve its colour.
    *
    * @param checked   Every curve the card holds a checked box for
    * @param palette   The card's palette
    * @param overrides Picked colours, applied over the automatic ones
    * @return Map from curve to HexColor for every curve in `checked`
    */
  def assign(
    checked:   Set[CurveKey],
    palette:   Vector[HexColor],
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
