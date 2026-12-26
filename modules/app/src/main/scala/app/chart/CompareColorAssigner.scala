package app.chart

import com.risquanter.register.domain.data.iron.NodeId
import com.risquanter.register.domain.data.iron.HexColor.HexColor
import com.risquanter.register.domain.data.LECNodeCurve

/** Pairs curve data for the Analyze Overlay comparison mode. A side's curves
  * take the colours its card draws them in, so a curve's colour in Overlay is
  * its colour on its card.
  */
object CompareColorAssigner:

  /** One branch's contribution to the Overlay chart. Each branch carries its
    * own visible set — each branch card holds its own grid, so the sides'
    * checked boxes need not agree.
    *
    * @param matched The nodes the side's last query run matched, whose
    *   curves the matches highlight keeps at full strength.
    * @param colors The colour the side's card gives each curve
    *   (`LECChartState.curveColorMap`).
    * @param slotLabel Stable series-id suffix ("active"/"s1"/"s2"…) — the
    *   side's chart identity, unique even when two sides pin the same
    *   branch + tree to different commits.
    * @param displayLabel Human legend text for the side ("branch · tree";
    *   the baseline side appends " (active)").
    */
  final case class OverlaySide(
    curves:       Map[NodeId, List[(GridColumn, LECNodeCurve)]],
    visible:      Set[NodeId],
    matched:      Set[NodeId],
    colors:       Map[CurveKey, HexColor],
    slotLabel:    String,
    displayLabel: String
  )

  /** For each side, one series per visible curve its colours hold, in the
    * order of `ColorAssigner.pairWithColors`, carrying a series id distinct
    * from the same node's entry on any other side, and the legend label. The
    * id is the curve's own series id (`LECSpecBuilder.seriesIdOf`) followed
    * by the side's stable SLOT label, not its branch name — so two sides on
    * the same branch but different trees still get distinct series. The
    * legend shows the node name over the side's `displayLabel` (two lines).
    *
    * A node missing from a side's curve map (fetch not landed yet, or the
    * node doesn't exist there), or a curve missing from its colours,
    * contributes nothing for that side.
    */
  def pairForOverlay(sides: Vector[OverlaySide]): Vector[ChartSeries] =
    sides.flatMap { s =>
      ColorAssigner.pairWithColors(s.curves, s.visible, s.colors).map { (curve, column, color) =>
        val key = CurveKey(curve.id, column)
        ChartSeries(
          curve,
          column,
          color,
          s"${LECSpecBuilder.seriesIdOf(key)}@${s.slotLabel}",
          LECSpecBuilder.labelOf(curve, column),
          Some(s.displayLabel),
          s.matched.contains(curve.id)
        )
      }
    }
