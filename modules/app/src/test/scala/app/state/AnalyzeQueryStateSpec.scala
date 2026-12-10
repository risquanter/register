package app.state

import zio.test.*
import io.github.iltotore.iron.autoRefine
import com.raquo.laminar.api.L.*
import com.raquo.airstream.ownership.ManualOwner

import app.core.RequestFailure
import app.views.ErrorMessages
import com.risquanter.register.domain.data.iron.{BranchChoice, CommitHash, NodeId, QueryText, ScenarioName, TelemetryPlaceholders, TreeId, WorkspaceKeySecret}
import com.risquanter.register.http.errors.{LexProblem, ParseProblem, Positioned, QueryPosition, QueryProblem, RejectionDetail, WireError}
import com.risquanter.register.http.requests.QueryRequest
import com.risquanter.register.http.responses.{QueryMatch, QueryResponse}

/** Tests for what `AnalyzeQueryState` sends and how an answer settles: a run,
  * a reload of the last run after a branch switch, a reset or an edit of the
  * input, a followed request, the matches a run settles with, and where a
  * refusal of the query text lands. A reload fired by the branch's own change,
  * and a reset that follows a reload, are pinned as the Analyze view wires
  * them. Each `.now()` reads the state as it stands at the assertion, which is
  * the value a test checks. */
object AnalyzeQueryStateSpec extends ZIOSpecDefault:

  /** One send the state started. */
  private final case class Sent(
    key: WorkspaceKeySecret, treeId: TreeId, request: QueryRequest, branch: BranchChoice, at: Option[CommitHash])

  private val key       = WorkspaceKeySecret.fromString("abcdefghijklmnopqrstuv").toOption.get
  private val tree      = TreeId.fromString("01HX9ABCDE0000000000000001").toOption.get
  private val scenarioB = BranchChoice.Scenario(ScenarioName.fromString("scenario-b").toOption.get)
  private val earlier   = CommitHash.fromString("a" * 40).toOption.get
  private val matched   = NodeId.fromString("01HX9ABCDE0000000000000002").toOption.get

  /** The query text the answers echo. */
  private val echo: QueryText.QueryText = QueryText.fromString("query").toOption.get

  private def answer(satisfied: Boolean): QueryResponse =
    QueryResponse(satisfied, 1.0, 1, 1, 0, Nil, echo)

  /** An answer whose one match is `matched`. */
  private val oneMatch: QueryResponse =
    QueryResponse(true, 1.0, 1, 1, 1, List(QueryMatch(matched, 5L)), echo)

  /** A quoted literal left open, found at character 7. */
  private val unparseable: QueryProblem =
    QueryProblem.Unparseable(Positioned(QueryPosition.At(7), ParseProblem.Lexical(LexProblem.UnterminatedLiteral)))

  /** The server's refusal of a query's text. */
  private val refusedText: RequestFailure =
    RequestFailure.Wire(WireError.ValidationRejected(
      tree, RejectionDetail.Query(unparseable), TelemetryPlaceholders.UnlinkedTrace))

  private def requestOf(text: String): QueryRequest =
    QueryRequest(QueryText.fromString(text).toOption.get)

  /** A state on `tree` in workspace `key`, whose sends are recorded in `sent`
    * and answered through `answers`. `branch` is the card's branch and `at`
    * the commit it shows. */
  private def newState(
    branch:  Var[BranchChoice],
    at:      Var[Option[CommitHash]],
    sent:    Var[List[Sent]],
    answers: EventBus[Either[RequestFailure, QueryResponse]]
  ): AnalyzeQueryState =
    new AnalyzeQueryState(
      keySignal      = Var(Option(key)).signal,
      selectedTreeId = Var(Option(tree)).signal,
      branchSignal   = branch.signal,
      atSignal       = at.signal,
      sendQuery      = (k, t, r, b, a) => { sent.update(_ :+ Sent(k, t, r, b, a)); answers.events }
    )

  /** A state on main at the head. */
  private def newState(
    sent:    Var[List[Sent]],
    answers: EventBus[Either[RequestFailure, QueryResponse]]
  ): AnalyzeQueryState =
    newState(Var(BranchChoice.Main), Var(None), sent, answers)

  def spec = suite("AnalyzeQueryState")(

    test("a run sends the input's query for the selected tree and branch, at the head") {
      val sent  = Var(List.empty[Sent])
      val state = newState(sent, new EventBus)
      val text  = state.queryInput.now()
      state.executeQuery()
      assertTrue(sent.now() == List(Sent(key, tree, requestOf(text), BranchChoice.Main, None)))
    },

    test("a run sends the commit the card shows, and a reload the commit shown at the reload") {
      val at    = Var(Option(earlier))
      val sent  = Var(List.empty[Sent])
      val state = newState(Var(BranchChoice.Main), at, sent, new EventBus)
      val text  = state.queryInput.now()
      state.executeQuery()
      at.set(None)
      state.reloadResult()
      assertTrue(sent.now() == List(
        Sent(key, tree, requestOf(text), BranchChoice.Main, Some(earlier)),
        Sent(key, tree, requestOf(text), BranchChoice.Main, None)
      ))
    },

    test("a reload sends the last run's request on the branch selected at the reload, not the edited input") {
      val branch = Var[BranchChoice](BranchChoice.Main)
      val sent   = Var(List.empty[Sent])
      val state  = newState(branch, Var(None), sent, new EventBus)
      val text   = state.queryInput.now()
      state.executeQuery()
      branch.set(scenarioB)
      state.queryInput.set("edited")
      state.reloadResult()
      assertTrue(sent.now().drop(1) == List(Sent(key, tree, requestOf(text), scenarioB, None)))
    },

    test("a reload fired by an observer of the branch's change sends the branch just selected") {
      val owner  = new ManualOwner
      val branch = Var[BranchChoice](BranchChoice.Main)
      val sent   = Var(List.empty[Sent])
      val state  = newState(branch, Var(None), sent, new EventBus)
      val text   = state.queryInput.now()
      state.executeQuery()
      branch.signal.changes.foreach(_ => state.reloadResult())(using owner)
      branch.set(scenarioB)
      owner.killSubscriptions()
      assertTrue(sent.now().drop(1) == List(Sent(key, tree, requestOf(text), scenarioB, None)))
    },

    test("a reset that follows a reload drops the reload's answer") {
      val answers = new EventBus[Either[RequestFailure, QueryResponse]]
      val state   = newState(Var(List.empty[Sent]), answers)
      state.executeQuery()
      answers.emit(Right(answer(satisfied = false)))
      state.reloadResult()
      state.resetResult()
      answers.emit(Right(answer(satisfied = true)))
      assertTrue(state.queryResult.now() == LoadState.Idle)
    },

    test("a reload after a reset sends nothing") {
      val sent  = Var(List.empty[Sent])
      val state = newState(sent, new EventBus)
      state.executeQuery()
      state.resetResult()
      state.reloadResult()
      assertTrue(sent.now().size == 1)
    },

    test("a reload before any run sends nothing") {
      val sent  = Var(List.empty[Sent])
      val state = newState(sent, new EventBus)
      state.reloadResult()
      assertTrue(sent.now().isEmpty)
    },

    test("a reloaded answer settles the result as a run's answer does") {
      val answers = new EventBus[Either[RequestFailure, QueryResponse]]
      val state   = newState(Var(List.empty[Sent]), answers)
      state.executeQuery()
      answers.emit(Right(answer(satisfied = false)))
      state.reloadResult()
      val loading = state.queryResult.now()
      answers.emit(Right(answer(satisfied = true)))
      assertTrue(loading == LoadState.Loading, state.queryResult.now() == LoadState.Loaded(answer(satisfied = true)))
    },

    test("follow runs the given request on the card's branch and commit, and a reload sends it again") {
      val sent     = Var(List.empty[Sent])
      val state    = newState(Var[BranchChoice](scenarioB), Var(Option(earlier)), sent, new EventBus)
      val followed = requestOf("Q[>=]^{1/2} x (leaf(x), leaf(x))")
      state.follow(Some(followed))
      state.reloadResult()
      val expected = Sent(key, tree, followed, scenarioB, Some(earlier))
      assertTrue(sent.now() == List(expected, expected))
    },

    test("follow with no request resets the result and the matched nodes, and a reload then sends nothing") {
      val owner   = new ManualOwner
      val sent    = Var(List.empty[Sent])
      val answers = new EventBus[Either[RequestFailure, QueryResponse]]
      val state   = newState(sent, answers)
      val marks   = state.satisfyingNodeIds.observe(using owner)
      state.follow(Some(requestOf("Q[>=]^{1/2} x (leaf(x), leaf(x))")))
      answers.emit(Right(oneMatch))
      val marked = marks.now()
      state.follow(None)
      state.reloadResult()
      val cleared = marks.now()
      owner.killSubscriptions()
      assertTrue(
        marked == Set(matched),
        cleared.isEmpty,
        state.queryResult.now() == LoadState.Idle,
        sent.now().size == 1
      )
    },

    test("a run settles with its matches, the marks hold while the next run is in flight, and a reset sends no matches") {
      val owner   = new ManualOwner
      val answers = new EventBus[Either[RequestFailure, QueryResponse]]
      val state   = newState(Var(List.empty[Sent]), answers)
      val marks   = state.satisfyingNodeIds.observe(using owner)
      var settled = Vector.empty[List[QueryMatch]]
      state.runSettled.foreach(matches => settled :+= matches)(using owner)
      state.executeQuery()
      answers.emit(Right(oneMatch))
      state.reloadResult()
      val whileInFlight = marks.now()
      state.resetResult()
      val afterReset = marks.now()
      owner.killSubscriptions()
      assertTrue(
        settled == Vector(oneMatch.matches),
        whileInFlight == Set(matched),
        afterReset.isEmpty
      )
    },

    test("a refusal of a typed run's text settles under the input, and of a reload's as a failure of the result") {
      val answers = new EventBus[Either[RequestFailure, QueryResponse]]
      val state   = newState(Var(List.empty[Sent]), answers)
      state.executeQuery()
      answers.emit(Left(refusedText))
      val typedResult = state.queryResult.now()
      val typedError  = state.queryServerError.now()
      state.reloadResult()
      answers.emit(Left(refusedText))
      assertTrue(
        typedResult == LoadState.Idle,
        typedError == Some(ErrorMessages.query(unparseable)),
        state.queryResult.now() == LoadState.Failed(refusedText),
        state.queryServerError.now().isEmpty
      )
    }
  )
