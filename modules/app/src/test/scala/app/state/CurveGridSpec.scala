package app.state

import zio.prelude.Validation
import zio.test.*

import app.chart.{CurveKey, GridColumn, UserColumn}
import com.risquanter.register.domain.data.MitigationSelection
import com.risquanter.register.domain.data.iron.{MitigationId, NodeId}

/** Pure tests for a card's grid: its columns, its checked boxes and their limit, the
  * boxes a query run checks, its hidden marks, following another grid, and what
  * it asks for. */
object CurveGridSpec extends ZIOSpecDefault:

  private def node(i: Int): NodeId = NodeId.fromString(f"01HX9ABCDE00000000000000$i%02d").toOption.get

  private val n1 = node(1)
  private val n2 = node(2)
  private val n3 = node(3)

  private val cap = 13

  private val columnA = GridColumn.User(UserColumn.A)
  private val columnB = GridColumn.User(UserColumn.B)

  private val selectingM: MitigationSelection.Enumerated = MitigationSelection.single(MitigationId(node(50).toSafeId))

  /** The grid after `count` columns were added to `grid`. */
  private def withColumns(grid: CurveGrid, count: Int): Option[CurveGrid] =
    (1 to count).foldLeft(Option(grid))((acc, _) => acc.flatMap(_.addColumn))

  /** `grid` with `nodes` checked in `column`, all within the limit. */
  private def checked(grid: CurveGrid, column: GridColumn, nodes: NodeId*): CurveGrid =
    nodes.foldLeft(grid)((acc, n) => acc.check(column, n, cap).get)

  private val withA: CurveGrid = CurveGrid.empty.addColumn.get

  def spec = suite("CurveGrid")(

    test("empty holds Inherent and Residual, with nothing checked and nothing hidden") {
      assertTrue(
        CurveGrid.empty.columns == List(GridColumn.Inherent, GridColumn.Residual),
        CurveGrid.empty.checkedNodes.isEmpty,
        !CurveGrid.empty.isHidden(GridColumn.Inherent),
        CurveGrid.empty.requested.isEmpty
      )
    },

    test("addColumn takes the first unused letter, applying nothing") {
      val twoColumns = withColumns(CurveGrid.empty, 2).get
      val withoutA   = twoColumns.removeColumn(UserColumn.A)
      assertTrue(
        withA.columns == List(GridColumn.Inherent, GridColumn.Residual, columnA),
        withA.userSelection(UserColumn.A) == MitigationSelection.Inherent,
        twoColumns.columns == List(GridColumn.Inherent, GridColumn.Residual, columnA, columnB),
        withoutA.addColumn.map(_.columns) == Some(List(GridColumn.Inherent, GridColumn.Residual, columnA, columnB))
      )
    },

    test("addColumn gives none once all six user columns are held") {
      val full = withColumns(CurveGrid.empty, UserColumn.values.length)
      assertTrue(
        full.map(_.columns) == Some(GridColumn.all),
        full.flatMap(_.addColumn).isEmpty
      )
    },

    test("removeColumn drops the column's selection, its checked boxes and its hidden mark") {
      val edited  = withA.editSelection(UserColumn.A, _ => Validation.succeed(selectingM)).toOption.get
      val used    = checked(edited, columnA, n1).toggleHidden(columnA)
      val removed = used.removeColumn(UserColumn.A)
      assertTrue(
        used.isChecked(columnA, n1),
        used.isHidden(columnA),
        removed == CurveGrid.empty,
        removed.userSelection(UserColumn.A) == MitigationSelection.Inherent
      )
    },

    test("editSelection changes a held column's selection and leaves a column not held as it is") {
      val edited    = withA.editSelection(UserColumn.A, _ => Validation.succeed(selectingM)).toOption
      val notHeld   = withA.editSelection(UserColumn.B, _ => Validation.succeed(selectingM)).toOption
      assertTrue(
        edited.map(_.userSelection(UserColumn.A)) == Some(selectingM),
        notHeld == Some(withA)
      )
    },

    test("a check is refused for a node past the limit, and accepted for a second column of a checked node") {
      val full = checked(CurveGrid.empty, GridColumn.Inherent, (1 to cap).map(node)*)
      assertTrue(
        full.checkedNodes.size == cap,
        full.check(GridColumn.Inherent, node(cap + 1), cap).isEmpty,
        full.check(GridColumn.Residual, node(cap + 1), cap).isEmpty,
        full.check(GridColumn.Residual, n1, cap).exists(_.isChecked(GridColumn.Residual, n1))
      )
    },

    test("a check in a column the grid does not hold changes nothing") {
      assertTrue(CurveGrid.empty.check(columnA, n1, cap) == Some(CurveGrid.empty))
    },

    test("uncheck clears the box, and a grid left with none checked equals one never checked") {
      val one = checked(withA, columnA, n1)
      assertTrue(
        one.isChecked(columnA, n1),
        !one.isChecked(GridColumn.Inherent, n1),
        one.uncheck(columnA, n1) == withA
      )
    },

    test("toggleHidden hides a shown column and shows a hidden one, and ignores a column not held") {
      val hidden = CurveGrid.empty.toggleHidden(GridColumn.Residual)
      assertTrue(
        hidden.isHidden(GridColumn.Residual),
        hidden.toggleHidden(GridColumn.Residual) == CurveGrid.empty,
        CurveGrid.empty.toggleHidden(columnA) == CurveGrid.empty
      )
    },

    test("withNoneChecked keeps the columns, their selections and the hidden marks") {
      val edited = withA.editSelection(UserColumn.A, _ => Validation.succeed(selectingM)).toOption.get.toggleHidden(columnA)
      val used   = checked(checked(edited, GridColumn.Inherent, n1), columnA, n2)
      assertTrue(
        used.withNoneChecked == edited,
        used.withNoneChecked.checkedNodes.isEmpty
      )
    },

    test("restrictedTo keeps only the checked boxes of the given nodes") {
      val used = checked(checked(withA, GridColumn.Inherent, n1, n2), columnA, n2, n3)
      val kept = used.restrictedTo(Set(n1, n3))
      assertTrue(
        kept.checkedNodes == Set(n1, n3),
        kept.isChecked(GridColumn.Inherent, n1),
        kept.isChecked(columnA, n3),
        used.restrictedTo(Set.empty) == withA
      )
    },

    test("withMatches checks the matches under Inherent as the run's boxes, and leaves the user's boxes the user's") {
      val byHand  = checked(checked(withA, GridColumn.Inherent, n1), columnA, n3)
      val applied = byHand.withMatches(List(n2, n1), cap)
      assertTrue(
        !applied.pastLimit,
        applied.grid.isChecked(GridColumn.Inherent, n1),
        applied.grid.isChecked(GridColumn.Inherent, n2),
        applied.grid.checkedByRun == Set(n2),
        applied.grid.handOnly.checkedNodes == Set(n1, n3),
        applied.grid.isChecked(columnA, n3)
      )
    },

    test("withMatches unchecks the boxes the previous run checked, and keeps a box the user checked on a node the run no longer matches") {
      val byHand = checked(CurveGrid.empty, GridColumn.Inherent, n1)
      val first  = byHand.withMatches(List(n2), cap).grid
      val second = first.withMatches(List(n3), cap).grid
      assertTrue(
        first.checkedNodes == Set(n1, n2),
        second.checkedNodes == Set(n1, n3),
        second.checkedByRun == Set(n3),
        first.withMatches(Nil, cap).grid == byHand
      )
    },

    test("withMatches checks in the answer's order until the limit, reports a match past it, and still checks one that holds a box in another column") {
      val elsewhere = node(cap + 5)
      val byHand    = checked(CurveGrid.empty, GridColumn.Residual, elsewhere)
      val matches   = (1 to cap + 2).map(node).toList :+ elsewhere
      val applied   = byHand.withMatches(matches, cap)
      assertTrue(
        applied.pastLimit,
        applied.grid.checkedNodes.size == cap,
        // The limit counts the node already holding a box, so the run checks one fewer.
        applied.grid.checkedByRun == (1 until cap).map(node).toSet + elsewhere,
        !applied.grid.isChecked(GridColumn.Inherent, node(cap)),
        applied.grid.isChecked(GridColumn.Inherent, elsewhere)
      )
    },

    test("unchecking a box the run checked makes it no run box, and unchecking another column's box leaves it one") {
      val applied  = checked(CurveGrid.empty, GridColumn.Residual, n1).withMatches(List(n1, n2), cap).grid
      val residual = applied.uncheck(GridColumn.Residual, n1)
      val inherent = applied.uncheck(GridColumn.Inherent, n1)
      assertTrue(
        applied.checkedByRun == Set(n1, n2),
        residual.checkedByRun == Set(n1, n2),
        inherent.checkedByRun == Set(n2),
        inherent.isChecked(GridColumn.Residual, n1),
        // Checked again by hand, it is the user's.
        inherent.check(GridColumn.Inherent, n1, cap).map(_.handOnly.checkedNodes) == Some(Set(n1))
      )
    },

    test("withChecked checks nodes in order until the limit, reports one past it, and still checks one that holds a box in another column") {
      val elsewhere = node(cap + 5)
      val byHand    = checked(CurveGrid.empty, GridColumn.Residual, elsewhere)
      val nodes     = (1 to cap + 2).map(node).toList :+ elsewhere
      val applied   = byHand.withChecked(GridColumn.Inherent, nodes, cap)
      assertTrue(
        applied.pastLimit,
        applied.grid.checkedNodes.size == cap,
        applied.grid.isChecked(GridColumn.Inherent, elsewhere),
        !applied.grid.isChecked(GridColumn.Inherent, node(cap)),
        applied.grid.checkedByRun.isEmpty,
        !byHand.withChecked(GridColumn.Inherent, List(n1), cap).pastLimit
      )
    },

    test("the boxes the user checked are every node holding a box other than an Inherent box the run checked") {
      val applied = checked(checked(withA, GridColumn.Inherent, n1), columnA, n2).withMatches(List(n2, n3), cap).grid
      assertTrue(
        applied.checkedByRun == Set(n2, n3),
        // n2 holds the run's Inherent box and the user's box under A.
        applied.handOnly.checkedNodes == Set(n1, n2)
      )
    },

    test("handOnly drops the boxes the run checked and keeps the rest") {
      val byHand  = checked(checked(withA, GridColumn.Inherent, n1), columnA, n2)
      val applied = byHand.withMatches(List(n2, n3), cap).grid
      assertTrue(applied.handOnly == byHand, byHand.handOnly == byHand)
    },

    test("withRunBoxes checks nodes under Inherent as the run's, past the limit, and keeps a user's box the user's") {
      val many   = (1 to cap + 2).map(node).toSet
      val byHand = checked(CurveGrid.empty, GridColumn.Inherent, n1)
      val added  = byHand.withRunBoxes(many)
      assertTrue(
        added.checkedNodes == many,
        added.checkedByRun == many - n1,
        added.handOnly.checkedNodes == Set(n1)
      )
    },

    test("withNoneChecked and restrictedTo keep the run's boxes in step with the checked boxes") {
      val applied = checked(CurveGrid.empty, GridColumn.Inherent, n1).withMatches(List(n2, n3), cap).grid
      assertTrue(
        applied.withNoneChecked == CurveGrid.empty,
        applied.restrictedTo(Set(n1, n2)).checkedByRun == Set(n2),
        applied.restrictedTo(Set(n1, n2)).checkedNodes == Set(n1, n2)
      )
    },

    test("following takes the source's columns, selections and checked boxes, and keeps this grid's own hidden marks") {
      val source = checked(
        withColumns(CurveGrid.empty, 2).get
          .editSelection(UserColumn.A, _ => Validation.succeed(selectingM)).toOption.get,
        columnA, n1
      ).toggleHidden(columnA)
      val own      = checked(withA, GridColumn.Inherent, n2).toggleHidden(GridColumn.Residual)
      val followed = own.following(source)
      assertTrue(
        followed.columns == source.columns,
        followed.userSelection(UserColumn.A) == selectingM,
        followed.isChecked(columnA, n1),
        !followed.isChecked(GridColumn.Inherent, n2),
        followed.isHidden(GridColumn.Residual),
        !followed.isHidden(columnA)
      )
    },

    test("following takes the boxes the source's run checked") {
      val source = CurveGrid.empty.withMatches(List(n1), cap).grid
      val own    = checked(CurveGrid.empty, GridColumn.Inherent, n2).withMatches(List(n3), cap).grid
      assertTrue(own.following(source) == source)
    },

    test("following drops the hidden mark of a column the source does not hold") {
      val own = withA.toggleHidden(columnA).toggleHidden(GridColumn.Inherent)
      assertTrue(
        own.following(CurveGrid.empty) == CurveGrid.empty.toggleHidden(GridColumn.Inherent),
        own.following(CurveGrid.empty).following(withA) == withA.toggleHidden(GridColumn.Inherent)
      )
    },

    test("requested gives each checked column its selection and nodes, the run's boxes among them, and leaves out a column with no checked box") {
      val edited = withColumns(CurveGrid.empty, 2).get
        .editSelection(UserColumn.A, _ => Validation.succeed(selectingM)).toOption.get
      val used   = checked(checked(edited, GridColumn.Residual, n1), columnA, n2)
      assertTrue(
        used.requested == Map(
          GridColumn.Residual -> (MitigationSelection.Residual, Set(n1)),
          columnA             -> (selectingM, Set(n2))
        ),
        used.withMatches(List(n3), cap).grid.requested.get(GridColumn.Inherent) ==
          Some((MitigationSelection.Inherent, Set(n3))),
        !used.withMatches(List(n3), cap).grid.requested.contains(columnB)
      )
    },

    test("checkedCurves names every checked box with its column, and shownCurves leaves out a hidden column's") {
      val grid = (for
        withA <- CurveGrid.empty.addColumn
        one   <- withA.check(GridColumn.Inherent, n1, cap)
        two   <- one.check(columnA, n1, cap)
        three <- two.check(GridColumn.Residual, n2, cap)
      yield three.toggleHidden(columnA)).get
      assertTrue(
        grid.checkedCurves == Set(CurveKey(n1, GridColumn.Inherent), CurveKey(n1, columnA), CurveKey(n2, GridColumn.Residual)),
        grid.shownCurves == Set(CurveKey(n1, GridColumn.Inherent), CurveKey(n2, GridColumn.Residual)),
        CurveGrid.empty.checkedCurves.isEmpty
      )
    }
  )
