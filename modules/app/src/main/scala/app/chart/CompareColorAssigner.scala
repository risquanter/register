package app.chart

import com.risquanter.register.domain.data.iron.NodeId
import com.risquanter.register.domain.data.iron.HexColor.HexColor
import com.risquanter.register.domain.data.LECNodeCurve

/** Pairs curve data for the Analyze Overlay comparison mode — colour is
  * branch identity (a fixed palette family per branch), with per-curve
  * distinction as a shade within that family, from `ColorAssigner.shade`,
  * keyed by branch instead of by who checked the box.
  */
object CompareColorAssigner:

  /** One branch's contribution to the Overlay chart. Each branch carries its
    * own visible set — each branch card holds its own grid, so the sides'
    * checked boxes need not agree.
    *
    * @param matched The nodes the side's last query run matched, whose
    *   curves the matches highlight keeps at full strength.
    * @param slotLabel Stable series-id suffix ("active"/"s1"/"s2"…) — the
    *   side's chart identity, unique even when two sides pin the same
    *   branch + tree to different commits.
    * @param displayLabel Human legend text for the side ("branch · tree";
    *   the baseline side appends " (active)").
    * @param overrides The side's colours picked per curve
    *   (`LECChartState.explicitColors`) — they win over the family shade,
    *   exactly as `curveColorMap` makes them win on the single-tree chart
    *   and the side-by-side panels.
    */
  final case class OverlaySide(
    curves:       Map[NodeId, List[(GridColumn, LECNodeCurve)]],
    visible:      Set[NodeId],
    matched:      Set[NodeId],
    palette:      Vector[HexColor],
    slotLabel:    String,
    displayLabel: String,
    overrides:    Map[CurveKey, HexColor]
  )

  /** For each side's visible nodes present in that side's curve map, emit
    * one series per curve, carrying the side's colour (explicit pick if
    * present, else the palette shade), a series id distinct from the same
    * node's entry on any other side, and the legend label. The id is the
    * curve's own series id (`LECSpecBuilder.seriesIdOf`) followed by the side's
    * stable SLOT label, not its branch name — so two sides on the same
    * branch but different trees (cross-tree comparison) still get distinct
    * series (`NodeId` alone can't disambiguate several sides' curves for
    * the same node — see `LECSpecBuilder.buildFromSeries`). The legend
    * shows the node name over the side's `displayLabel` (two lines).
    *
    * A node selected on a side but missing from that side's curve map
    * (fetch not landed yet, or the node doesn't exist there) contributes
    * nothing for that side.
    */
  def pairForOverlay(sides: Vector[OverlaySide]): Vector[ChartSeries] =
    sides.flatMap { s =>
      s.visible.toVector.sortBy(_.value).flatMap { nid =>
        s.curves.getOrElse(nid, Nil).map { (column, curve) =>
          val key = CurveKey(nid, column)
          ChartSeries(
            curve,
            column,
            s.overrides.getOrElse(key, ColorAssigner.shade(s.palette, key)),
            s"${LECSpecBuilder.seriesIdOf(key)}@${s.slotLabel}",
            LECSpecBuilder.labelOf(curve, column),
            Some(s.displayLabel),
            s.matched.contains(nid)
          )
        }
      }
    }
