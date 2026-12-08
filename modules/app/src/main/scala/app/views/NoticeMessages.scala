package app.views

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

  /** A card whose grid follows the baseline's. */
  val SelectionMirrored: String = "Checked boxes mirror the baseline — turn Mirror off to edit them."

  /** An Inherent cell of a node the card's last query run matched. */
  val MatchedByQuery: String = "Matched by the query."

  /** A Residual cell of a node no mitigation is scoped at or below. */
  val ResidualEqualsInherent: String =
    "No mitigation reaches this node, so its Residual curve equals its Inherent curve."

  /** The Highlight query matches switch while no card draws a matched node's curve. */
  val NoMatchesDrawn: String = "No drawn curve belongs to a node the last query run matched."

  /** A card whose Pin curves switch is on. */
  val CurvesPinned: String = "Further query runs leave this card's checked boxes as they are."
