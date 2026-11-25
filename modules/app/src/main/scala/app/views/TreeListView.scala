package app.views

import com.raquo.laminar.api.L.*

import app.state.{TreeViewState, LoadState}
import app.components.{FailureNotice, FormInputs, Icons}
import com.risquanter.register.domain.data.iron.TreeId
import com.risquanter.register.http.responses.TreeSummaryResponse

/** Dropdown selector for server-persisted risk trees.
  *
  * Ensures the tree list is loaded on mount via
  * `TreeViewState.ensureTreeListLoaded()` (skips when the shared
  * `TreeListState` already has this branch's list or a fetch in flight).
  * When the user selects a tree, triggers structure fetch via `selectTree()`.
  *
  * Pure view function — owns no state (ADR-019 Pattern 1 + 4).
  * Receives `TreeViewState` as constructor arg (Pattern 2).
  */
object TreeListView:

  /** The sentences shown where the tree `<select>` would be. */
  private val NoSavedTrees: String   = "No saved trees yet."
  private val LoadingTrees: String   = "Loading trees…"
  private val WaitingToLoad: String  = "Waiting to load…"

  /** The boxed list's title, its button and its two slot labels. */
  private val ListTitle: String     = "Saved Trees"
  private val NewTreeLabel: String  = "+ New Tree"
  private val TreeSlotLabel: String = "Tree"
  private val ScenarioSlotLabel: String = "Scenario"

  private val SelectPlaceholder: String = "— Select a tree —"
  private val RefreshTooltip: String    = "Refresh tree list and selected tree"

  /** @param onNewTree      Design-view-only "start a fresh, blank tree" action —
    *                       absent in Analyze view, which has no builder to reset.
    * @param leadingControl Analyze-only baseline-branch picker, rendered beside
    *                       the tree `<select>` in the same row, each taking half
    *                       the width — visually paired, since choosing a branch
    *                       and choosing a tree are the same kind of "what am I
    *                       looking at" decision. Absent in Design, which already
    *                       has its own branch control (`BranchBar.toolbar`)
    *                       above this component instead.
    * @param selectBlockedBy Why the tree `<select>` is blocked, or empty while
    *                       it is not. The refresh button is never blocked.
    * @param onRefreshExtra Called on the refresh button alongside the panel's
    *                       own list + selected-tree refresh — Analyze passes the
    *                       compare card's refresh so a failed fetch there is
    *                       recoverable from the same control.
    * @param bare           When true, renders only the picker controls
    *                       (leadingControl + tree selector) with no box,
    *                       header/title, or slot labels — for use inside a
    *                       slot-card header (Analyze baseline). When false, the
    *                       boxed list with title (Design).
    */
  def apply(
    state: TreeViewState,
    onNewTree: Option[() => Unit],
    leadingControl: Option[HtmlElement],
    selectBlockedBy: Signal[List[String]],
    onRefreshExtra: () => Unit = () => (),
    bare: Boolean = false
  ): HtmlElement =
    // Remembers the last successfully loaded list so a refetch (branch switch,
    // refresh click) doesn't blank the selector while in flight — every
    // subsequent load re-enters `Loading` the same way the first one did, and
    // without this, the whole selector + refresh button would tear down and
    // rebuild on every one of those, not just the first. Same principle as
    // AnalyzeView's combinedSpecSignal: don't discard a perfectly good display
    // just because a new fetch started; only replace it once the new data
    // actually lands. `None` only means "never loaded successfully yet" — the
    // one case that should still show `LoadingTrees`, not a stale selector.
    val lastKnownTrees: Var[Option[List[TreeSummaryResponse]]] = Var(None)

    // The tree <select> (or a placeholder/error), shared by both layouts.
    val treeSelectChild: Signal[HtmlElement] =
      state.availableTrees.combineWith(lastKnownTrees.signal).map {
        case (LoadState.Loaded(trees), _) =>
          if trees.isEmpty then renderPlaceholder(NoSavedTrees)
          else renderSelector(trees, state, selectBlockedBy, onRefreshExtra)
        case (LoadState.Loading, Some(prev)) if prev.nonEmpty =>
          renderSelector(prev, state, selectBlockedBy, onRefreshExtra)
        case (LoadState.Loading, _) => renderPlaceholder(LoadingTrees)
        case (LoadState.Failed(failure), _) => FailureNotice(failure, Some(() => state.loadTreeList()))
        case (LoadState.Idle, _) => renderPlaceholder(WaitingToLoad)
      }

    // ensureTreeListLoaded, not loadTreeList: both views' instances mount at
    // startup (only hidden via CSS), and the shared TreeListState collapses
    // their concurrent asks for the same branch into one request.
    val listPlumbing: Seq[Modifier[HtmlElement]] = Seq(
      onMountCallback(_ => state.ensureTreeListLoaded()),
      state.availableTrees.changes.collect { case LoadState.Loaded(trees) => trees } --> { trees =>
        lastKnownTrees.set(Some(trees))
      }
    )

    if bare then
      // Just the controls — no box, header/title, or slot labels — for use
      // inside a slot-card header. Tree + branch selects flex to fill the row.
      div(
        cls := "tree-list-bare",
        listPlumbing,
        div(cls := "tree-list-tree-slot tree-list-tree-slot--bare", child <-- treeSelectChild),
        leadingControl.getOrElse(emptyNode)
      )
    else
      div(
        cls := "tree-list-view",
        div(
          cls := "tree-list-header",
          h3(ListTitle),
          onNewTree.map(action =>
            button(
              cls := "new-tree-btn",
              tpe := "button",
              NewTreeLabel,
              onClick --> { _ => action() }
            )
          ).getOrElse(emptyNode)
        ),
        listPlumbing,
        div(
          cls := "tree-list-controls-row",
          // Labeled explicitly — otherwise two adjacent selects with no caption
          // read as unclear duplicates rather than "which tree, which scenario".
          div(
            cls := "tree-list-tree-slot",
            span(cls := "tree-list-slot-label", TreeSlotLabel),
            child <-- treeSelectChild
          ),
          leadingControl.map(c => div(
            cls := "tree-list-branch-slot",
            span(cls := "tree-list-slot-label", ScenarioSlotLabel),
            c
          )).getOrElse(emptyNode)
        )
      )

  private def renderPlaceholder(message: String): HtmlElement =
    div(cls := "tree-list-placeholder", p(message))

  private def renderSelector(
    trees:           List[TreeSummaryResponse],
    state:           TreeViewState,
    selectBlockedBy: Signal[List[String]],
    onRefreshExtra:  () => Unit
  ): HtmlElement =
    val selectedValue: Signal[String] = state.selectedTreeId.signal.map {
      case Some(id) => id.value
      case None     => ""
    }

    div(
      cls := "tree-list-selector",
      FormInputs.blockable(
        select(
          cls := "tree-select",
          value <-- selectedValue,
          onChange.mapToValue --> { idStr =>
            if idStr.nonEmpty then
              TreeId.fromString(idStr).foreach(state.selectTree)
          },
          option(value := "", disabled := true, selected := true, SelectPlaceholder),
          trees.map { tree =>
            option(value := tree.id.value, tree.name.value)
          }
        ),
        selectBlockedBy
      ),
      button(
        cls := "refresh-btn",
        Icons.refresh("refresh-icon"),
        title := RefreshTooltip,
        onClick --> { _ =>
          state.loadTreeList()
          state.refreshSelectedTree()
          onRefreshExtra()
        }
      )
    )
