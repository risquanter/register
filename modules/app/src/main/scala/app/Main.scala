package app

import com.raquo.laminar.api.L.*
import org.scalajs.dom

import app.components.{AppShell, BranchBar}
import app.chart.PaletteData
import app.state.{NavigationState, TreeBuilderState, TreeListState, TreeViewState, LECChartState, WorkspaceState, GlobalError, HealthState, AnalyzeQueryState, DistributionChartState, ScenarioState, ScenarioListState, ScenarioMergeState, AppConfigState, CompareState, CompareSlot, ChangedNodesState, OverrideEditEvent, OverrideEditState, Section, TreeHistoryState}
import app.views.{DesignView, AnalyzeView, ErrorMessages}
import app.core.ZJS
import app.core.RequestFailure
import com.risquanter.register.domain.data.iron.{BranchChoice, CommitHash, MitigationId, TreeId}

object Main:

  def main(args: Array[String]): Unit =
    val container = dom.document.querySelector("#app")

    // ── Workspace state (owns the key lifecycle) ──────────────────
    val wsState = new WorkspaceState

    // Global error state — safety net for errors with no per-view handler
    val globalError: Var[Option[GlobalError]] = Var(None)

    // Scenario (branch) + tree-selection state (BranchBar).
    // Design and Analyze each own an independent ScenarioState instance for
    // `activeBranch` — a single shared instance meant Design-only actions
    // (switching branches, handling "tree not found on this branch")
    // silently reset what Analyze was showing, with no feedback on the
    // Analyze side. `wsState` stays shared: it's the
    // actual server-side session, both views legitimately look at the same
    // one. The workspace's actual scenario list is likewise genuinely shared
    // server state, not per-view — a single ScenarioListState passed to both
    // instances (its list is read-only from ScenarioState's side — every
    // write goes through create/delete/refresh, never a raw Var), so
    // creating a scenario through Design's toolbar is immediately visible in
    // Analyze's own picker too, and deleting one resets any view's
    // `activeBranch` that was pointing at it (see ScenarioState's own
    // branch-fallback subscription).
    val scenarioListState = new ScenarioListState(wsState.keySignal, () => wsState.currentUserId)
    val designScenarioState = new ScenarioState(wsState.keySignal, scenarioListState, () => wsState.currentUserId)
    val analyzeScenarioState = new ScenarioState(wsState.keySignal, scenarioListState, () => wsState.currentUserId)
    val designMergeState = new ScenarioMergeState(wsState.keySignal, () => wsState.currentUserId)
    val appConfigState = new AppConfigState
    appConfigState.refresh()

    // The workspace's tree lists, keyed by branch — shared for the same
    // reason as scenarioListState: one list per branch on the server, so one
    // owner here. A mutation through Design refreshes the entry Analyze reads.
    val treeListState = new TreeListState(
      wsState.keySignal, scenarioListState.scenarios, () => wsState.currentUserId
    )

    val builderState = new TreeBuilderState
    // Every tree view reads trees and curves through the same two sends.
    val sendStructure = TreeViewState.overHttp(() => wsState.currentUserId)
    val sendCurves    = LECChartState.overHttp(() => wsState.currentUserId)
    // The Design view reads the head of its branch, and its tree is chosen
    // only by its own clicks.
    val designTreeViewState = new TreeViewState(
      wsState.keySignal, treeListState, designScenarioState.activeBranch.signal,
      atSignal = Val(Option.empty[CommitHash]),
      treeChoices = EventStream.empty,
      userPalette = Val(PaletteData.Default),
      branchDisplay = Some(BranchBar.branchDisplayName),
      sendStructure = sendStructure,
      sendCurves = sendCurves
    )
    // Compare state is built before the baseline tree view so the baseline
    // slider's pin (`baselineAt`) and palette feed the baseline's own tree
    // view.
    val analyzeCompareState = new CompareState
    val analyzeTreeViewState = new TreeViewState(
      wsState.keySignal, treeListState, analyzeScenarioState.activeBranch.signal,
      atSignal = analyzeCompareState.baselineAt.signal,
      treeChoices = EventStream.empty,
      userPalette = analyzeCompareState.baselinePalette.signal,
      branchDisplay = Some(BranchBar.branchDisplayName),
      sendStructure = sendStructure,
      sendCurves = sendCurves
    )
    val analyzeBaselineHistoryState = new TreeHistoryState(wsState.keySignal, () => wsState.currentUserId)
    // Compare cards: each compared-branch slot gets its own full
    // TreeViewState — an independent tree view, its own grid, and
    // curve cache on the slot's chosen branch — plus its own hash-diff
    // state. Colour identity is the slot's own per-slot family
    // (`CompareSlotState.palette`, default set by `CompareState`), so two
    // slots on the same branch stay distinct; passing it to the TreeViewState
    // makes the card's tree highlights match its curves.
    // Each card runs its query against its own tree, branch and commit.
    val sendQuery = AnalyzeQueryState.overHttp(() => wsState.currentUserId)
    val analyzeCompareSlots = analyzeCompareState.slots.map { slotState =>
      // The slot's branch and pin derive from its target. TreeViewState and
      // AnalyzeQueryState need StrictSignals (they read .now()), so observe
      // the derived signals for the app's lifetime instead of keeping
      // hand-synced Vars. The slot's card shows the tree its target chooses.
      val slotBranch = slotState.branchSignal.observe(using unsafeWindowOwner)
      val slotAt     = slotState.atSignal.observe(using unsafeWindowOwner)
      val slotTreeViewState = new TreeViewState(
        wsState.keySignal, treeListState,
        slotBranch,
        atSignal = slotAt,
        treeChoices = slotState.treeChoices(analyzeTreeViewState.selectedTreeId.signal),
        userPalette = slotState.palette.signal,
        branchDisplay = Some(BranchBar.branchDisplayName),
        sendStructure = sendStructure,
        sendCurves = sendCurves
      )
      new CompareSlot(
        state = slotState,
        treeViewState = slotTreeViewState,
        diffState = new ChangedNodesState(wsState.keySignal, () => wsState.currentUserId),
        historyState = new TreeHistoryState(wsState.keySignal, () => wsState.currentUserId),
        queryState = new AnalyzeQueryState(
          keySignal = wsState.keySignal,
          selectedTreeId = slotTreeViewState.selectedTreeId.signal,
          branchSignal = slotBranch,
          atSignal = slotAt,
          sendQuery = sendQuery
        )
      )
    }
    val analyzeQueryState = new AnalyzeQueryState(
      keySignal = wsState.keySignal,
      selectedTreeId = analyzeTreeViewState.selectedTreeId.signal,
      branchSignal = analyzeScenarioState.activeBranch.signal,
      atSignal = analyzeCompareState.baselineAt.signal,
      sendQuery = sendQuery
    )

    // Register the global error observer at the ZJS chokepoint. Every API call
    // forked via forkProvided reports to it: a failure that reveals a condition
    // of the session sets the banner, every other failure is shown only where
    // its action was taken, and a success clears the banner, because an answer
    // proves the server reachable again.
    ZJS.registerErrorObserver(new ZJS.ErrorObserver:
      def onError(error: RequestFailure): Unit =
        GlobalError.from(error).foreach(condition => globalError.set(Some(condition)))
      def onSuccess(): Unit =
        globalError.set(None)
    )

    // ── Pre-validate workspace key from URL ──────────────────────
    wsState.preValidate(
      onTreesLoaded = trees =>
        // Seeds the shared list's main entry — both views' TreeListView
        // mounts then find it Loaded and skip their own fetch
        // (ensureTreeListLoaded), instead of re-requesting what this
        // startup call just returned.
        treeListState.seedMain(trees),
      onExpired = () =>
        globalError.set(Some(GlobalError.WorkspaceExpired(ErrorMessages.WorkspaceUnavailableOnStartup)))
    )

    // ── Navigation state ────────────────────────────────────────
    val navState = new NavigationState

    // The override edit popup, shared by both views: the Design view opens it
    // from its statement list, and the Analyze view's stale badge links to it.
    val overrideEditState = new OverrideEditState

    // The Analyze link opens the popup on a statement of the tree at the head
    // of the Analyze view's branch. The Design view edits the head of its own
    // branch, so it is moved onto that branch and that tree, and the popup
    // waits for that tree to load there.
    def openOverride(branch: BranchChoice, tree: TreeId, id: MitigationId): Unit =
      overrideEditState.dispatch(OverrideEditEvent.Requested(tree, id), Set.empty)
      designScenarioState.switchTo(branch)
      designTreeViewState.selectTree(tree)
      navState.navigate(Section.Design)

    // Workspace badge — indicates whether a workspace session is active
    val workspaceBadge: Signal[String] = wsState.keySignal.map:
      case Some(_) => "workspace active"
      case None    => "no workspace"

    // ── Health state (one-shot probe at startup) ─────────────────
    val healthState = new HealthState
    healthState.refresh()

    val appElement = AppShell(
      navState = navState,
      globalError = globalError.signal,
      onDismissError = () => globalError.set(None),
      healthStatus = healthState.status.signal,
      workspaceBadge = workspaceBadge,
      appVersion = appConfigState.appVersion.signal,
      designView = DesignView(
        builderState,
        designTreeViewState,
        wsState,
        new DistributionChartState(
          draftSignal    = builderState.draftSignal,
          keySignal      = wsState.keySignal,
          userIdAccessor = () => wsState.currentUserId
        ),
        designScenarioState,
        designMergeState,
        appConfigState,
        overrideEditState
      ),
      analyzeView = AnalyzeView(
        analyzeTreeViewState,
        analyzeQueryState,
        analyzeScenarioState,
        appConfigState,
        analyzeCompareState,
        analyzeCompareSlots,
        analyzeBaselineHistoryState,
        openOverride,
        builderState.hasUnsavedWorkSignal
      )
    )

    render(container, appElement)
