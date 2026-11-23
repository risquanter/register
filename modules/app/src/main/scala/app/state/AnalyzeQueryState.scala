package app.state

import com.raquo.laminar.api.L.*

import app.core.ZJS.*
import app.core.{RequestFailure, ViewFailure}
import app.views.ErrorMessages
import com.risquanter.register.domain.data.iron.{BranchChoice, NodeId, QueryText, TreeId, UserId, ValidationMessages, WorkspaceKeySecret}
import com.risquanter.register.domain.errors.FieldProblem
import com.risquanter.register.http.endpoints.WorkspaceQueryEndpoints
import com.risquanter.register.http.errors.{RejectionDetail, WireError}
import com.risquanter.register.http.requests.QueryRequest
import com.risquanter.register.http.responses.QueryResponse
import vql.logic.ParsedQuery

/** Reactive state for the Analyze view query pane (ADR-028).
  *
  * Owns the query input lifecycle: raw text → client-side parse
  * validation → server-side evaluation → result display.
  *
  * Views receive this as a constructor argument (ADR-019 Pattern 2).
  * The query is sent through `sendQuery`; the app passes `AnalyzeQueryState.overHttp`.
  *
  * @param keySignal      Read-only signal providing the active workspace key.
  * @param selectedTreeId Signal for the currently selected tree ID.
  * @param branchAccessor Returns this tab's active branch (BranchChoice) — BranchBar.
  * @param sendQuery      Starts one query for a workspace, tree, request and branch, and gives its answer.
  */
final class AnalyzeQueryState(
  keySignal: StrictSignal[Option[WorkspaceKeySecret]],
  selectedTreeId: StrictSignal[Option[TreeId]],
  branchAccessor: () => BranchChoice,
  sendQuery: (WorkspaceKeySecret, TreeId, QueryRequest, BranchChoice) => EventStream[Either[RequestFailure, QueryResponse]]
):

  // ── Query input ───────────────────────────────────────────────
  /** The text the query box starts with: an example screening query. */
  private val defaultQuery = "Q[>=]^{2/3} x (leaf(x), gt_loss(p95(x, \"inherent\"), 50))"
  val queryInput: Var[String] = Var(defaultQuery)

  // ── Client-side parse validation ──────────────────────────────
  //
  // QueryText's length bound and QueryRequest.resolve run in-browser
  // (vql-engine cross-compiled to JS via common), the same boundary the server
  // decodes and parses through. Validation is triggered by:
  //   - Blur (always) — textarea loses focus
  //   - Run / Ctrl+Enter — executeQuery() validates before submitting
  //   - Keystroke debounce (300ms) — only when instantValidate is on
  //
  // None when not yet validated or input is empty, Left(problem) on a refused
  // text, Right(parsed) on a query the service can answer. The refusal is
  // rendered through ValidationMessages.render, so the pane and the server show
  // one sentence for one refusal.

  /** When true, parse validation runs on every keystroke (debounced 300ms). */
  val instantValidate: Var[Boolean] = Var(false)

  val parseResult: Var[Option[Either[FieldProblem, ParsedQuery]]] = Var(None)

  /** The request a text makes, and its parse, or why the text is refused: it
    * is over the length bound, or the parser refuses it. */
  private def checked(text: String): Either[FieldProblem, (QueryRequest, ParsedQuery)] =
    QueryText.fromString(text) match
      case Left(_) => Left(FieldProblem.TooLong(QueryText.MaxLength))
      case Right(query) =>
        val request = QueryRequest(query)
        QueryRequest.resolve(request).map(parsed => (request, parsed)).left.map(FieldProblem.Query(_))

  /** Run the parser against the current input and update parseResult. The
    * input is read as it is when this is called: from the blur and run
    * handlers, and after the keystroke debounce, whose emission is the text
    * typed last. */
  def validateNow(): Unit =
    val text = queryInput.now()
    parseResult.set(Option.unless(text.trim.isEmpty)(checked(text).map((_, parsed) => parsed)))

  /** The refusal's sentence for display, None when not yet validated or valid. */
  val parseError: Signal[Option[String]] =
    parseResult.signal.map {
      case Some(Left(problem)) => Some(ValidationMessages.render(problem))
      case _                   => None
    }

  /** True when the last validation passed. */
  val isParseValid: Signal[Boolean] =
    parseResult.signal.map {
      case Some(Right(_)) => true
      case _              => false
    }

  // ── Server-side evaluation result ─────────────────────────────
  //
  // `queryResult`/`queryServerError` are public `Var`s read through their
  // `.signal`, and neither is written by `executeQuery`/`resetResult`/
  // `reloadResult`. Both are driven from one place: `outcome`, an
  // `EventStream[Outcome]` built with `flatMapSwitch` over the triggers. Each
  // new trigger (an `executeQuery()` or `reloadResult()` call, or a
  // `resetResult()`) makes `flatMapSwitch` drop
  // its subscription to whatever the *previous* trigger's request stream was
  // still doing — a response for a superseded query can therefore never
  // land after a newer one has already started, regardless of which
  // request's server round trip happens to finish first.
  //
  // `flatMapSwitch` stops *observing* the superseded request's stream; it
  // does not cancel the underlying ZIO fiber (`forkProvided`, see
  // `ZJS.scala`, discards the fiber handle). The abandoned network call
  // still runs to completion server-side, and its result goes nowhere.
  val queryResult: Var[LoadState[QueryResponse]] = Var(LoadState.Idle)

  /** The server's refusal of the query text, for inline display.
    *
    * Populated when `executeQuery()` receives a 422 `ValidationRejected`
    * carrying `RejectionDetail.Query`, rendered through `ErrorMessages.query`.
    * Shown as `span.form-error` in the query panel, parallel to `parseError`.
    *
    * Cleared on every new query execution. Every other failure lands in
    * `queryResult` as `LoadState.Failed`, which the result card renders.
    */
  val queryServerError: Var[Option[String]] = Var(None)

  /** Node IDs satisfying the last successful query (derived, read-only). */
  val satisfyingNodeIds: Signal[Set[NodeId]] =
    queryResult.signal.map {
      case LoadState.Loaded(resp) => resp.satisfyingNodeIds.toSet
      case _                     => Set.empty
    }

  /** True while a query is in flight. */
  val isExecuting: Signal[Boolean] =
    queryResult.signal.map {
      case LoadState.Loading => true
      case _                 => false
    }

  // ── Trigger → outcome pipeline ─────────────────────────────────

  /** One request for the `outcome` stream to (re)switch to. `Reset` is a
    * trigger like any other — modelling "clear the result" as a value this
    * pipeline emits, not as a side-channel `Var.set` outside it, is what
    * lets `flatMapSwitch` also supersede an in-flight query the moment the
    * tree changes: `resetResult()` enqueues a trigger rather than writing
    * state directly.
    */
  private enum Trigger:
    case Reset
    case Run(key: WorkspaceKeySecret, treeId: TreeId, request: QueryRequest, branch: BranchChoice)

  /** Outcome of one trigger, folding `queryResult`/`queryServerError` into a
    * single value so both stay in lockstep as one thing switches to the
    * next — there is no window where one has caught up to a new trigger and
    * the other hasn't.
    */
  private enum Outcome:
    case Idle
    case Loading
    case Loaded(resp: QueryResponse)
    case DomainError(message: String)
    case Failed(failure: ViewFailure)

  private val triggerBus: EventBus[Trigger] = new EventBus[Trigger]

  private val reloadBus: EventBus[Unit] = new EventBus[Unit]

  /** The request of the last run, until a reset clears it. */
  private val lastRequest: Signal[Option[QueryRequest]] =
    triggerBus.events.scanLeft(Option.empty[QueryRequest]) {
      case (_, Trigger.Run(_, _, request, _)) => Some(request)
      case (_, Trigger.Reset)                 => None
    }

  /** The last run's request again, for the workspace and tree selected when
    * the reload fires. `branchAccessor` reads the active branch's Var, which is
    * written before its change event reaches a reload, so a branch switch sends
    * the new branch. */
  private val reloads: EventStream[Trigger] =
    reloadBus.events
      .withCurrentValueOf(lastRequest, keySignal, selectedTreeId)
      .collect { case (Some(request), Some(key), Some(treeId)) => Trigger.Run(key, treeId, request, branchAccessor()) }

  // Built on the shared `requestPipeline` (see ZJS) — the same
  // "one request, or reset, supersedes whatever the previous one was still
  // doing" skeleton `ChangedNodesState` and `ScenarioListState` use via
  // `loadStatePipeline`. Only the settle mapping is local: it needs the
  // `DomainError` case (a refusal of the query text, shown under the input),
  // which the plain `LoadState` specialization can't carry.
  private val outcome: EventStream[Outcome] =
    requestPipeline[Either[RequestFailure, QueryResponse], Outcome](
      EventStream.merge(triggerBus.events, reloads).map {
        case Trigger.Reset => None
        case Trigger.Run(key, treeId, request, branch) =>
          Some(() => sendQuery(key, treeId, request, branch))
      },
      idle    = Outcome.Idle,
      loading = Outcome.Loading,
      settle  = {
        case Right(resp) => Outcome.Loaded(resp)
        // A refused query is the one failure this pane renders itself. The
        // wire already separates it from a wiring fault: only a problem with
        // the query text arrives as a rejection carrying a query detail, while
        // a model-validation or evaluation fault arrives as `InternalFault`.
        case Left(RequestFailure.Wire(
          WireError.ValidationRejected(_, RejectionDetail.Query(problem), _)
        )) =>
          Outcome.DomainError(ErrorMessages.query(problem))
        // Any other failure is shown by the result card, where the query was run.
        case Left(f) => Outcome.Failed(f)
      }
    )

  // App-lifetime subscription (AnalyzeQueryState lives for the app lifetime,
  // like TreeBuilderState's isEditDirtyVar wiring) — the one and only writer
  // of queryResult/queryServerError.
  outcome.foreach {
    case Outcome.Idle =>
      queryResult.set(LoadState.Idle)
      queryServerError.set(None)
    case Outcome.Loading =>
      queryResult.set(LoadState.Loading)
      queryServerError.set(None)
    case Outcome.Loaded(resp) =>
      queryResult.set(LoadState.Loaded(resp))
    case Outcome.DomainError(message) =>
      queryResult.set(LoadState.Idle)
      queryServerError.set(Some(message))
    case Outcome.Failed(failure) =>
      queryResult.set(LoadState.Failed(failure))
      queryServerError.set(None)
  }(using unsafeWindowOwner)

  // ── Actions ───────────────────────────────────────────────────

  /** Clear the last query's server result (and any inline server error)
    * without touching the input text or client-side parse state.
    *
    * Call this when the selected tree changes: `satisfyingNodeIds` derives
    * from `queryResult`, and `AnalyzeView.chartNodeIds` folds that set into
    * the chart's node selection — without this reset, a previous tree's
    * matched node IDs would keep flowing into the newly selected tree's
    * chart (and, for comparand slots, into curve fetches against the new tree
    * using node IDs that may not even exist there). Also supersedes an
    * in-flight query for the *previous* tree, if one was still running.
    */
  def resetResult(): Unit =
    triggerBus.emit(Trigger.Reset)

  /** Send the last run's query again, against the tree as it is stored now.
    * No-op when no query has run since the last reset. Call this when the
    * selected tree is read again without changing: a refresh or a branch switch. */
  def reloadResult(): Unit = reloadBus.emit(())

  /** Fire a query against the backend.
    *
    * Sends `POST /w/{key}/risk-trees/{treeId}/query` with the current
    * `queryInput` text. Result lifecycle tracked in `queryResult`.
    * No-op if no workspace or tree is selected.
    *
    * Error routing (ADR-010):
    *   - a refusal of the query text → `queryServerError`, under the input
    *   - any other failure → `queryResult` as `LoadState.Failed`, in the result card
    */
  def executeQuery(): Unit =
    // The input, workspace, tree and branch as they are at the user's run.
    val queryText = queryInput.now()
    if queryText.trim.isEmpty then ()
    else
      // Validate client-side first — update parseResult for UI feedback
      val result = checked(queryText)
      parseResult.set(Some(result.map((_, parsed) => parsed)))
      result match
        case Left(_) => () // Refused text — displayed via parseResult, do not submit
        case Right((request, _)) =>
          (keySignal.now(), selectedTreeId.now()) match
            case (Some(key), Some(treeId)) =>
              triggerBus.emit(Trigger.Run(key, treeId, request, branchAccessor()))
            case _ => () // No workspace or tree selected

object AnalyzeQueryState extends WorkspaceQueryEndpoints:
  /** The send the app uses: the workspace query endpoint, called as the user
    * `userIdAccessor` returns when the send starts. */
  def overHttp(
    userIdAccessor: () => Option[UserId.Authenticated]
  ): (WorkspaceKeySecret, TreeId, QueryRequest, BranchChoice) => EventStream[Either[RequestFailure, QueryResponse]] =
    (key, treeId, request, branch) =>
      queryWorkspaceTreeEndpoint((userIdAccessor(), key, treeId, request, branch)).toOutcomeEventStream
