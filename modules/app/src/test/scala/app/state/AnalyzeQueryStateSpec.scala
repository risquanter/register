package app.state

import zio.test.*
import com.raquo.laminar.api.L.*
import com.raquo.airstream.ownership.ManualOwner

import app.core.RequestFailure
import com.risquanter.register.domain.data.iron.{BranchChoice, QueryText, ScenarioName, TreeId, WorkspaceKeySecret}
import com.risquanter.register.http.requests.QueryRequest
import com.risquanter.register.http.responses.QueryResponse

/** Tests for what `AnalyzeQueryState` sends: a run, and a reload of the last
  * run after a branch switch, a reset or an edit of the input. A reload fired
  * by the branch's own change, and a reset that follows a reload, are pinned
  * as the Analyze view wires them. */
object AnalyzeQueryStateSpec extends ZIOSpecDefault:

  /** One send the state started. */
  private final case class Sent(key: WorkspaceKeySecret, treeId: TreeId, request: QueryRequest, branch: BranchChoice)

  private val key       = WorkspaceKeySecret.fromString("abcdefghijklmnopqrstuv").toOption.get
  private val tree      = TreeId.fromString("01HX9ABCDE0000000000000001").toOption.get
  private val scenarioB = BranchChoice.Scenario(ScenarioName.fromString("scenario-b").toOption.get)

  private def answer(satisfied: Boolean): QueryResponse =
    QueryResponse(satisfied, 1.0, 1, 1, 0, Nil, "query")

  private def requestOf(text: String): QueryRequest =
    QueryRequest(QueryText.fromString(text).toOption.get)

  /** A state on `tree` in workspace `key`, whose sends are recorded in `sent`
    * and answered through `answers`; `branch` is the tab's active branch. */
  private def newState(
    branch:  Var[BranchChoice],
    sent:    Var[List[Sent]],
    answers: EventBus[Either[RequestFailure, QueryResponse]]
  ): AnalyzeQueryState =
    new AnalyzeQueryState(
      keySignal      = Var(Option(key)).signal,
      selectedTreeId = Var(Option(tree)).signal,
      branchAccessor = () => branch.now(),
      sendQuery      = (k, t, r, b) => { sent.update(_ :+ Sent(k, t, r, b)); answers.events }
    )

  def spec = suite("AnalyzeQueryState")(

    test("a run sends the input's query for the selected tree and branch") {
      val sent  = Var(List.empty[Sent])
      val state = newState(Var(BranchChoice.Main), sent, new EventBus)
      val text  = state.queryInput.now()
      state.executeQuery()
      assertTrue(sent.now() == List(Sent(key, tree, requestOf(text), BranchChoice.Main)))
    },

    test("a reload sends the last run's request on the branch selected at the reload, not the edited input") {
      val branch = Var[BranchChoice](BranchChoice.Main)
      val sent   = Var(List.empty[Sent])
      val state  = newState(branch, sent, new EventBus)
      val text   = state.queryInput.now()
      state.executeQuery()
      branch.set(scenarioB)
      state.queryInput.set("edited")
      state.reloadResult()
      assertTrue(sent.now().drop(1) == List(Sent(key, tree, requestOf(text), scenarioB)))
    },

    test("a reload fired by an observer of the branch's change sends the branch just selected") {
      val owner  = new ManualOwner
      val branch = Var[BranchChoice](BranchChoice.Main)
      val sent   = Var(List.empty[Sent])
      val state  = newState(branch, sent, new EventBus)
      val text   = state.queryInput.now()
      state.executeQuery()
      branch.signal.changes.foreach(_ => state.reloadResult())(using owner)
      branch.set(scenarioB)
      owner.killSubscriptions()
      assertTrue(sent.now().drop(1) == List(Sent(key, tree, requestOf(text), scenarioB)))
    },

    test("a reset that follows a reload drops the reload's answer") {
      val answers = new EventBus[Either[RequestFailure, QueryResponse]]
      val state   = newState(Var(BranchChoice.Main), Var(List.empty[Sent]), answers)
      state.executeQuery()
      answers.emit(Right(answer(satisfied = false)))
      state.reloadResult()
      state.resetResult()
      answers.emit(Right(answer(satisfied = true)))
      assertTrue(state.queryResult.now() == LoadState.Idle)
    },

    test("a reload after a reset sends nothing") {
      val sent  = Var(List.empty[Sent])
      val state = newState(Var(BranchChoice.Main), sent, new EventBus)
      state.executeQuery()
      state.resetResult()
      state.reloadResult()
      assertTrue(sent.now().size == 1)
    },

    test("a reload before any run sends nothing") {
      val sent  = Var(List.empty[Sent])
      val state = newState(Var(BranchChoice.Main), sent, new EventBus)
      state.reloadResult()
      assertTrue(sent.now().isEmpty)
    },

    test("a reloaded answer settles the result as a run's answer does") {
      val answers = new EventBus[Either[RequestFailure, QueryResponse]]
      val state   = newState(Var(BranchChoice.Main), Var(List.empty[Sent]), answers)
      state.executeQuery()
      answers.emit(Right(answer(satisfied = false)))
      state.reloadResult()
      val loading = state.queryResult.now()
      answers.emit(Right(answer(satisfied = true)))
      assertTrue(loading == LoadState.Loading, state.queryResult.now() == LoadState.Loaded(answer(satisfied = true)))
    }
  )
