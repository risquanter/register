package app.state

import zio.prelude.Validation

import app.chart.{CurveKey, GridColumn, UserColumn}
import com.risquanter.register.domain.data.MitigationSelection
import com.risquanter.register.domain.data.iron.NodeId
import com.risquanter.register.domain.errors.ValidationError

/** One card's grid: the columns the user added with the selection each
  * states, the nodes whose box is checked in each column, the columns hidden
  * from the chart, and the nodes whose Inherent box the last query run
  * checked. Built from `empty` by the edits below, so a checked box or a
  * hidden mark never names a user column the grid does not hold, no column
  * holds an empty set of checked boxes, and every node of `checkedByRun` is
  * checked under Inherent.
  *
  * {{{
  * val withA = CurveGrid.empty.addColumn.get            // columns Inherent, Residual, A
  * withA.check(GridColumn.Inherent, cyber, cap = 13)    // Inherent holds cyber
  *   .map(_.requested)                                  // Inherent -> (Inherent, Set(cyber))
  * }}}
  */
final case class CurveGrid private (
  userColumns:  Map[UserColumn, MitigationSelection.Enumerated],
  checked:      Map[GridColumn, Set[NodeId]],
  hidden:       Set[GridColumn],
  checkedByRun: Set[NodeId]
):
  /** Whether the grid holds `column`. Inherent and Residual are always held. */
  private def holds(column: GridColumn): Boolean = column match
    case GridColumn.Inherent | GridColumn.Residual => true
    case GridColumn.User(user)                     => userColumns.contains(user)

  /** The selection `column` states. */
  private def selectionOf(column: GridColumn): MitigationSelection = column match
    case GridColumn.Inherent   => MitigationSelection.Inherent
    case GridColumn.Residual   => MitigationSelection.Residual
    case GridColumn.User(user) => userSelection(user)

  /** The checked boxes with `column` holding `nodes`. A column left with none
    * is dropped, so two grids with the same checked boxes are equal. */
  private def checkedWith(column: GridColumn, nodes: Set[NodeId]): Map[GridColumn, Set[NodeId]] =
    if nodes.isEmpty then checked - column else checked.updated(column, nodes)

  private def checkedIn(column: GridColumn): Set[NodeId] = checked.getOrElse(column, Set.empty)

  /** Inherent, Residual, then the user columns held, in letter order. */
  def columns: List[GridColumn] = GridColumn.all.filter(holds)

  /** The selection a user column states. A column not held applies nothing. */
  def userSelection(column: UserColumn): MitigationSelection.Enumerated =
    userColumns.getOrElse(column, MitigationSelection.Inherent)

  def isChecked(column: GridColumn, node: NodeId): Boolean = checkedIn(column).contains(node)

  def isHidden(column: GridColumn): Boolean = hidden.contains(column)

  /** Every node with a checked box in at least one column. The limit counts
    * these. */
  def checkedNodes: Set[NodeId] = checked.values.flatten.toSet

  /** Every checked box, as the curve it draws. */
  def checkedCurves: Set[CurveKey] =
    checked.iterator.flatMap((column, nodes) => nodes.iterator.map(CurveKey(_, column))).toSet

  /** The checked boxes of the columns not hidden. */
  def shownCurves: Set[CurveKey] = checkedCurves.filterNot(curve => hidden.contains(curve.column))

  /** The grid with the first unused letter added, applying nothing. `None`
    * when all six are held. */
  def addColumn: Option[CurveGrid] =
    UserColumn.values.find(user => !userColumns.contains(user))
      .map(user => copy(userColumns = userColumns.updated(user, MitigationSelection.Inherent)))

  /** The grid without `column`, its checked boxes and its hidden mark. */
  def removeColumn(column: UserColumn): CurveGrid =
    val gridColumn = GridColumn.User(column)
    copy(userColumns = userColumns - column, checked = checked - gridColumn, hidden = hidden - gridColumn)

  /** The grid with `edit` applied to a held column's selection. A column not
    * held is left as it is. */
  def editSelection(
    column: UserColumn,
    edit:   MitigationSelection.Enumerated => Validation[ValidationError, MitigationSelection.Enumerated]
  ): Validation[ValidationError, CurveGrid] =
    userColumns.get(column) match
      case Some(selection) => edit(selection).map(edited => copy(userColumns = userColumns.updated(column, edited)))
      case None            => Validation.succeed(this)

  /** The grid with `node`'s box checked in `column`. `None` when `node` has
    * no checked box yet and `cap` nodes already have one. A column not held
    * takes no checked box. */
  def check(column: GridColumn, node: NodeId, cap: Int): Option[CurveGrid] =
    (holds(column), checkedNodes) match
      case (false, _)                                                  => Some(this)
      case (true, nodes) if !nodes.contains(node) && nodes.size >= cap => None
      case (true, _)                                                   => Some(copy(checked = checkedWith(column, checkedIn(column) + node)))

  /** The grid with `node`'s box unchecked in `column`. An Inherent box the
    * last run checked is no longer one of the run's. */
  def uncheck(column: GridColumn, node: NodeId): CurveGrid =
    val runBoxes = column match
      case GridColumn.Inherent                      => checkedByRun - node
      case GridColumn.Residual | GridColumn.User(_) => checkedByRun
    copy(checked = checkedWith(column, checkedIn(column) - node), checkedByRun = runBoxes)

  /** Hide a shown column of the grid, or show a hidden one. A column not held
    * takes no mark. */
  def toggleHidden(column: GridColumn): CurveGrid =
    (holds(column), hidden.contains(column)) match
      case (false, _)    => this
      case (true, true)  => copy(hidden = hidden - column)
      case (true, false) => copy(hidden = hidden + column)

  /** The columns and their selections, with no box checked. */
  def withNoneChecked: CurveGrid = copy(checked = Map.empty, checkedByRun = Set.empty)

  /** The checked boxes kept to `nodes`. */
  def restrictedTo(nodes: Set[NodeId]): CurveGrid =
    copy(
      checked      = checked.view.mapValues(_.intersect(nodes)).filter((_, kept) => kept.nonEmpty).toMap,
      checkedByRun = checkedByRun.intersect(nodes)
    )

  /** This grid with every Inherent box the last run checked unchecked: the
    * boxes the user checked, only. */
  def handOnly: CurveGrid =
    copy(
      checked      = checkedWith(GridColumn.Inherent, checkedIn(GridColumn.Inherent) -- checkedByRun),
      checkedByRun = Set.empty
    )

  /** The previous run's Inherent boxes unchecked, then `matches` checked under
    * Inherent in order until `cap` nodes hold a box. A match the user already
    * checked stays the user's. A match the limit refuses is left unchecked
    * and reported, and the matches after it are still tried, because a node
    * holding a box in another column takes its Inherent box at any count.
    *
    * {{{
    * // the user checked outage; the previous run checked cyber
    * grid.withMatches(List(fraud, outage), cap = 13)
    * // Inherent holds fraud by the run and outage by the user; cyber is unchecked
    * }}}
    */
  def withMatches(matches: List[NodeId], cap: Int): MatchesApplied =
    val hand    = handOnly
    val applied = hand.withChecked(GridColumn.Inherent, matches, cap)
    val byRun   = applied.grid.checkedIn(GridColumn.Inherent) -- hand.checkedIn(GridColumn.Inherent)
    applied.copy(grid = applied.grid.copy(checkedByRun = byRun))

  /** `nodes` checked under `column` in order, each refused once `cap` nodes
    * hold a box. A refused node is left unchecked and reported, and the nodes
    * after it are still tried, because a node holding a box in another column
    * takes its box at any count.
    *
    * {{{
    * // cap = 2; Inherent holds n1; Residual holds n3
    * grid.withChecked(GridColumn.Inherent, List(n2, n3), cap = 2)
    * // n2 refused, n3 checked: MatchesApplied(Inherent holds n1 and n3, pastLimit = true)
    * }}}
    */
  def withChecked(column: GridColumn, nodes: List[NodeId], cap: Int): MatchesApplied =
    nodes.foldLeft(MatchesApplied(this, pastLimit = false)) { (applied, node) =>
      applied.grid.check(column, node, cap) match
        case Some(to) => applied.copy(grid = to)
        case None     => applied.copy(pastLimit = true)
    }

  /** `nodes` checked under Inherent as boxes a run checked. A node already
    * checked under Inherent stays the user's. For a mirrored card, whose run
    * boxes were capped when its run applied them. */
  def withRunBoxes(nodes: Set[NodeId]): CurveGrid =
    val added = nodes -- checkedIn(GridColumn.Inherent)
    copy(
      checked      = checkedWith(GridColumn.Inherent, checkedIn(GridColumn.Inherent) ++ added),
      checkedByRun = checkedByRun ++ added
    )

  /** `source`'s columns, selections and checked boxes, with the boxes its run
    * checked, and with this grid's hidden marks kept for the columns `source`
    * holds.
    *
    * {{{
    * // this hides Residual and A; source holds Inherent and Residual only
    * this.following(source)   // source's columns and checked boxes, Residual hidden
    * }}}
    */
  def following(source: CurveGrid): CurveGrid =
    source.copy(hidden = hidden.filter(source.holds))

  /** What the card asks for: each column holding a checked box, with its
    * selection and its nodes. */
  def requested: Map[GridColumn, (MitigationSelection, Set[NodeId])] =
    checked.map((column, nodes) => column -> (selectionOf(column), nodes))

/** A grid after nodes were checked in it, and whether the limit refused a
  * node its box. */
final case class MatchesApplied(grid: CurveGrid, pastLimit: Boolean)

object CurveGrid:
  /** Inherent and Residual, no box checked, nothing hidden. */
  val empty: CurveGrid = new CurveGrid(Map.empty, Map.empty, Set.empty, Set.empty)
