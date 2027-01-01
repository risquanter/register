package app.views

import com.risquanter.register.domain.data.iron.SafeName

/** The sentences a view shows beside a control to say what it is showing.
  * `BlockedMessages` says why a control is disabled and `ErrorMessages` what
  * failed; a notice is neither. */
object NoticeMessages:

  /** Checked nodes the tree at the pinned commit does not hold. */
  def droppedSelections(count: Int): String =
    s"$count selected node(s) not present at this point in time"

  /** Mitigations a column names that the tree at the pinned commit does not hold. */
  def absentMitigations(count: Int): String =
    s"$count selected mitigation(s) not present at this point in time"

  /** A card whose grid follows the baseline's. The reason box shows each
    * sentence on a line of its own. */
  val SelectionMirrored: String = "This card mirrors the baseline.\nTurn Mirror off to change it."

  /** An Inherent cell of a node the card's last query run matched. */
  val MatchedByQuery: String = "Matched by the query."

  /** A Residual cell of a node no mitigation is scoped at or below. */
  val ResidualEqualsInherent: String =
    "No mitigation reaches this node, so its Residual curve equals its Inherent curve."

  /** What a click on a node's Inherent control draws. */
  val ShowInherent: String = "Show the risk without mitigations"

  /** What a click on a node's Residual control draws. */
  val ShowResidual: String = "Show the total mitigation effect"

  /** What a click on `node`'s control under a column the user added draws. */
  def showSelected(node: SafeName.SafeName): String =
    s"Show the combined effect of ${node.value}'s selected mitigations"

  /** What a click on `mitigation`'s control in the Mitigations section does. */
  def applyEverywhere(mitigation: SafeName.SafeName): String =
    s"Apply ${mitigation.value} wherever it is scoped, in this column"

  /** What a click on `mitigation`'s control in its row under `node` does. */
  def applyAt(mitigation: SafeName.SafeName, node: SafeName.SafeName): String =
    s"Apply ${mitigation.value} at ${node.value}, in this column"

  /** A Mitigations line whose mitigation applies at some of its nodes only. */
  val AppliedAtSome: String = "Applied at some of its nodes. Click to apply it everywhere."

  /** The Highlight query matches switch while no card draws a matched node's curve. */
  val NoMatchesDrawn: String = "No drawn curve belongs to a node the last query run matched."

  /** A card whose Pin curves switch is on. */
  val CurvesPinned: String = "Further query runs leave this card's checked boxes as they are."
