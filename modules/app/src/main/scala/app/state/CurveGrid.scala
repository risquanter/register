package app.state

import zio.prelude.Validation

import app.chart.{GridColumn, UserColumn}
import com.risquanter.register.domain.data.MitigationSelection
import com.risquanter.register.domain.data.iron.NodeId
import com.risquanter.register.domain.errors.ValidationError

/** One card's grid: the columns the user added with the selection each
  * states, the nodes whose box is checked in each column, and the columns
  * hidden from the chart. Built from `empty` by the edits below, so a checked
  * box or a hidden mark never names a user column the grid does not hold, and
  * no column holds an empty set of checked boxes.
  *
  * {{{
  * val withA = CurveGrid.empty.addColumn.get            // columns Inherent, Residual, A
  * withA.check(GridColumn.Inherent, cyber, cap = 13)    // Inherent holds cyber
  *   .map(_.requested(query = Set.empty))               // Inherent -> (Inherent, Set(cyber))
  * }}}
  */
final case class CurveGrid private (
  userColumns: Map[UserColumn, MitigationSelection.Enumerated],
  checked:     Map[GridColumn, Set[NodeId]],
  hidden:      Set[GridColumn]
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

  def uncheck(column: GridColumn, node: NodeId): CurveGrid =
    copy(checked = checkedWith(column, checkedIn(column) - node))

  /** Hide a shown column of the grid, or show a hidden one. A column not held
    * takes no mark. */
  def toggleHidden(column: GridColumn): CurveGrid =
    (holds(column), hidden.contains(column)) match
      case (false, _)    => this
      case (true, true)  => copy(hidden = hidden - column)
      case (true, false) => copy(hidden = hidden + column)

  /** The columns and their selections, with no box checked. */
  def withNoneChecked: CurveGrid = copy(checked = Map.empty)

  /** The checked boxes kept to `nodes`. */
  def restrictedTo(nodes: Set[NodeId]): CurveGrid =
    copy(checked = checked.view.mapValues(_.intersect(nodes)).filter((_, kept) => kept.nonEmpty).toMap)

  /** `nodes` added to the Inherent column's checked boxes, uncapped. */
  def withInherentChecked(nodes: Set[NodeId]): CurveGrid =
    copy(checked = checkedWith(GridColumn.Inherent, checkedIn(GridColumn.Inherent) ++ nodes))

  /** `source`'s columns, selections and checked boxes, with this grid's
    * hidden marks kept for the columns `source` holds.
    *
    * {{{
    * // this hides Residual and A; source holds Inherent and Residual only
    * this.following(source)   // source's columns and checked boxes, Residual hidden
    * }}}
    */
  def following(source: CurveGrid): CurveGrid =
    source.copy(hidden = hidden.filter(source.holds))

  /** What the card asks for: each column holding a checked box, with its
    * selection and its nodes. `query` counts as checked boxes in the Inherent
    * column. */
  def requested(query: Set[NodeId]): Map[GridColumn, (MitigationSelection, Set[NodeId])] =
    withInherentChecked(query).checked.map((column, nodes) => column -> (selectionOf(column), nodes))

object CurveGrid:
  /** Inherent and Residual, no box checked, nothing hidden. */
  val empty: CurveGrid = new CurveGrid(Map.empty, Map.empty, Set.empty)
