package app.views

import zio.test.*

import app.core.{LocalProblem, ViewFailure}
import app.state.LoadState
import com.risquanter.register.domain.data.iron.NodeId

/** Tests for `AnalyzeView.arrival`: whether a chart built from several
  * cards' curves can be built, from each card's curves and checked nodes. */
object AnalyzeViewArrivalSpec extends ZIOSpecDefault:

  private def nid(i: Int): NodeId =
    NodeId.fromString(f"01HX9ABCDE00000000000000$i%02d").toOption.get

  private val checked: Set[NodeId] = Set(nid(1))

  /** Two failures, told apart by their case. */
  private val firstFailure: ViewFailure  = LocalProblem.NoActiveWorkspace
  private val secondFailure: ViewFailure = LocalProblem.FormInvalid(Nil)

  /** Sides holding a checked box: one whose answer drew no curve, one whose
    * request is in flight, and one whose request failed. */
  private val loaded: (LoadState[AnalyzeView.DrawnCurves], Set[NodeId])  = (LoadState.Loaded(Map.empty), checked)
  private val loading: (LoadState[AnalyzeView.DrawnCurves], Set[NodeId]) = (LoadState.Loading, checked)
  private val failed: (LoadState[AnalyzeView.DrawnCurves], Set[NodeId])  = (LoadState.Failed(firstFailure), checked)

  def spec = suite("AnalyzeView.arrival")(

    test("a side with a checked box and Idle curves has not arrived: its request is due") {
      assertTrue(AnalyzeView.arrival(Vector(loaded, (LoadState.Idle, checked))) == LoadState.Loading)
    },

    test("every side arrived with no curve to draw is Loaded: every checked column is hidden") {
      assertTrue(AnalyzeView.arrival(Vector(loaded)) == LoadState.Loaded(()))
    },

    test("a side with no checked box takes no part, whatever its curves") {
      assertTrue(
        AnalyzeView.arrival(Vector((LoadState.Failed(firstFailure), Set.empty))) == LoadState.Idle,
        AnalyzeView.arrival(Vector(loaded, (LoadState.Loading, Set.empty))) == LoadState.Loaded(())
      )
    },

    test("no side is Idle, the neutral element") {
      assertTrue(AnalyzeView.arrival(Vector.empty) == LoadState.Idle)
    },

    test("a Loaded, a Loading and a Failed side are Failed in every order") {
      assertTrue(Vector(loaded, loading, failed).permutations.forall(AnalyzeView.arrival(_) == LoadState.Failed(firstFailure)))
    },

    test("a Loaded and a Loading side are Loading in either order") {
      assertTrue(
        AnalyzeView.arrival(Vector(loaded, loading)) == LoadState.Loading,
        AnalyzeView.arrival(Vector(loading, loaded)) == LoadState.Loading
      )
    },

    test("of two failed sides, the first in side order is reported") {
      val second = (LoadState.Failed(secondFailure): LoadState[AnalyzeView.DrawnCurves], checked)
      assertTrue(
        AnalyzeView.arrival(Vector(failed, second)) == LoadState.Failed(firstFailure),
        AnalyzeView.arrival(Vector(second, failed)) == LoadState.Failed(secondFailure)
      )
    }
  )
