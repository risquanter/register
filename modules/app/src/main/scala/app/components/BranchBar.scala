package app.components

import com.raquo.laminar.api.L.*

import app.core.LocalProblem
import app.state.{ScenarioState, SubmitState, LoadState}
import app.views.ErrorMessages
import com.risquanter.register.domain.data.iron.{BranchChoice, ScenarioName}
import com.risquanter.register.http.responses.{ScenarioResponse, ScenarioSummaryResponse}

/** The scenario control and scenario management surfaces. Independent pieces:
  *
  *   - `dropdown`        — the scenario button and its menu, shared by the two
  *                        below.
  *   - `toolbar`         — the Design view's "Scenarios" row: the dropdown with
  *                        the management menu (switch/create/duplicate/delete/
  *                        merge), atop TreeBuilderView.
  *   - `picker`          — a card's scenario control in the Analyze view: the
  *                        dropdown with a menu that only picks.
  *
  * All are entirely absent from the DOM when scenarios are unavailable —
  * removed outright, not grayed out.
  *
  * The management menu shows a failed list load with a retry, and a failed
  * delete under the row of the scenario it was for.
  */
object BranchBar:

  /** Source branch a new scenario forks from, as the `forkOf` request field
    * (a genuine wire `Option`: `None` = main's current head — main is not a
    * scenario). `Main` always forks main; `Current` forks whatever branch is
    * active, which on main issues the identical `forkOf`. [[forkTarget]] is a
    * pure function so the equivalence is unit-testable without a DOM harness.
    */
  enum CreateSource:
    case Main, Current

  def forkTarget(source: CreateSource, current: BranchChoice): Option[ScenarioName.ScenarioName] =
    source match
      case CreateSource.Main    => None
      case CreateSource.Current => current.toWire

  /** Plain display name for a branch — `"main"` or the scenario's own name.
    * Shared by the Compare branch cards and the chart legend's branch
    * suffixes. */
  def branchDisplayName(choice: BranchChoice): String = choice match
    case BranchChoice.Main           => "main"
    case BranchChoice.Scenario(name) => name.value.toString

  /** Display name with the ⎇ glyph, as the scenario button and the menu's
    * items show a branch. */
  private def branchLabel(choice: BranchChoice): String =
    s"⎇ ${branchDisplayName(choice)}"

  /** The text of the scenario button while no scenario is chosen. */
  val ChooseScenario: String = "Choose a scenario"

  /** The scenario button's text: the chosen branch, or `ChooseScenario`.
    *
    * {{{
    * triggerText(Some(BranchChoice.Main))   // "⎇ main"
    * triggerText(None)                      // "Choose a scenario"
    * }}}
    */
  def triggerText(current: Option[BranchChoice]): String =
    current.fold(ChooseScenario)(branchLabel)

  /** The element id of the new scenario's name input, unique on the page. */
  val CreateNameInputId: String = "scenario-create-name"

  /** The mark after the scenario button's text, showing that it opens a menu. */
  private val TriggerGlyph: String = "▾"

  /** The menu's width for the right-edge clamp: the `min-width` the
    * stylesheet gives `.scenario-menu`. */
  private val MenuWidthPx: Double = 220.0

  private val ToolbarLabel: String        = "Scenarios:"
  private val CreateFromMain: String      = "+ Create from main…"
  private val CreateFromCurrent: String   = "⧉ Create from current…"
  private val MergeIntoMain: String       = "⇄ Merge into main…"
  private val DeleteGlyph: String         = "✕"
  private val CreateLabel: String         = "Create"
  private val CancelLabel: String         = "Cancel"
  private val CreateNamePlaceholder: String = "scenario-name"

  /** What the name input lets the user type: the characters `ScenarioName`
    * admits, so a refused character never appears. */
  private val CreateNameTyped: String = "^[a-zA-Z0-9 _-]*$"

  private def deleteTooltip(name: ScenarioName.ScenarioName): String =
    s"Delete scenario '${name.value}'"
  private def deleteConfirm(name: ScenarioName.ScenarioName): String =
    s"Delete scenario '${name.value}'? This cannot be undone."

  /** The CSS `display` of the open menu and of the closed one. */
  private val ShownMenu: String  = "block"
  private val HiddenMenu: String = "none"

  /** The CSS `display` of the toolbar while scenarios are on and while they
    * are off. */
  private val ShownToolbar: String  = "flex"
  private val HiddenToolbar: String = "none"

  /** The scenario dropdown of both views: a button showing `text`, and under
    * it `menu` while `open`. The menu is positioned in the viewport and
    * closed as `Popover` states. Owns the menu's position only.
    */
  def dropdown(text: Signal[String], open: Var[Boolean], menu: Signal[HtmlElement]): HtmlElement =
    // Viewport coordinates of the menu, read off the button on the click
    // that opens it.
    val anchor: Var[(Double, Double)] = Var((0.0, 0.0))
    div(
      cls := "scenario-dropdown",
      Popover.dismissal(open),
      button(
        cls := "scenario-dropdown-trigger",
        tpe := "button",
        child.text <-- text.map(t => s"$t $TriggerGlyph"),
        inContext { trigger =>
          onClick.stopPropagation --> { _ =>
            anchor.set(Popover.anchorBelow(trigger.ref, MenuWidthPx))
            open.update(!_)
          }
        }
      ),
      div(
        cls := "scenario-menu",
        display <-- open.signal.map(if _ then ShownMenu else HiddenMenu),
        Popover.fixedAt(anchor.signal),
        onClick.stopPropagation --> { _ => () },
        child <-- menu
      )
    )

  /** A menu of main and every scenario, with no management action.
    *
    * @param scenarios The held last-Loaded list
    *                  (`ScenarioState.lastLoadedScenarios`), not the raw
    *                  `LoadState`, so the items stay while a refresh runs.
    */
  def pickMenu(
    scenarios: Signal[List[ScenarioSummaryResponse]],
    current:   Signal[Option[BranchChoice]],
    onPick:    BranchChoice => Unit
  ): Signal[HtmlElement] =
    scenarios.combineWith(current).map { (list, chosen) =>
      val choices = BranchChoice.Main :: list.map(s => BranchChoice.Scenario(s.name))
      div(choices.map(choice => menuItem(branchLabel(choice), chosen.contains(choice), () => onPick(choice))))
    }

  /** A card's scenario control: `dropdown` over `pickMenu`. A pick closes the
    * menu. It refreshes the scenario list when mounted.
    *
    * @param current The scenario the card shows, or none while none is chosen.
    * @param open    Owned by the caller.
    */
  def picker(
    scenarioState: ScenarioState,
    current:       Signal[Option[BranchChoice]],
    open:          Var[Boolean],
    onPick:        BranchChoice => Unit
  ): HtmlElement =
    dropdown(
      current.map(triggerText),
      open,
      pickMenu(scenarioState.lastLoadedScenarios, current, choice => { onPick(choice); open.set(false) })
    ).amend(onMountCallback(_ => scenarioState.refresh()))

  /** Design-view "Scenarios" toolbar row: switch / create / duplicate /
    * delete / merge.
    *
    * @param menuOpen Owned by the caller (DesignView) so a click anywhere in
    *                 the surrounding panel can dismiss the menu — mirrors the
    *                 `pickerOpenFor` pattern in `TreeDetailView`.
    * @param onMergeRequest Opens the merge modal for the given scenario —
    *                 shown only while a scenario branch is active (main has
    *                 nothing to merge into itself). The modal itself is owned
    *                 by the caller alongside `ScenarioMergeState`.
    */
  def toolbar(
    scenarioState: ScenarioState,
    scenariosEnabled: Signal[Boolean],
    menuOpen: Var[Boolean],
    onMergeRequest: ScenarioName.ScenarioName => Unit
  ): HtmlElement =
    // None = create form closed. Some(forkOf) = open, forking from `forkOf`
    // (None = main, Some(name) = duplicating an existing scenario).
    val createTrigger: Var[Option[Option[ScenarioName.ScenarioName]]] = Var(None)
    val createState: Var[SubmitState[ScenarioResponse]] = Var(SubmitState.Idle)
    val createNameInput: Var[String] = Var("")

    def closeCreate(): Unit =
      createTrigger.set(None)
      createState.set(SubmitState.Idle)
      createNameInput.set("")

    def closeAll(): Unit =
      menuOpen.set(false)
      closeCreate()

    div(
      cls := "scenario-toolbar",
      display <-- scenariosEnabled.map(if _ then ShownToolbar else HiddenToolbar),
      onMountCallback(_ => scenarioState.refresh()),
      span(cls := "scenario-toolbar-label", ToolbarLabel),
      dropdown(
        scenarioState.activeBranch.signal.map(branch => triggerText(Some(branch))),
        menuOpen,
        scenarioState.scenarios.combineWith(scenarioState.activeBranch.signal).map {
          (listState, current) =>
            renderMenuBody(scenarioState, listState, current, createTrigger, createState, createNameInput, closeCreate, closeAll, onMergeRequest)
        }
      )
    )

  private def renderMenuBody(
    scenarioState: ScenarioState,
    listState: LoadState[List[ScenarioSummaryResponse]],
    current: BranchChoice,
    createTrigger: Var[Option[Option[ScenarioName.ScenarioName]]],
    createState: Var[SubmitState[ScenarioResponse]],
    createNameInput: Var[String],
    closeCreate: () => Unit,
    closeAll: () => Unit,
    onMergeRequest: ScenarioName.ScenarioName => Unit
  ): HtmlElement =
    val names: List[ScenarioName.ScenarioName] = listState.toOption.fold(Nil)(_.map(_.name))

    div(
      menuItem(branchLabel(BranchChoice.Main), current == BranchChoice.Main, () => { scenarioState.switchTo(BranchChoice.Main); closeAll() }),
      listState match
        case LoadState.Failed(f) => FailureNotice(f, Some(() => scenarioState.refresh()))
        case _                   => emptyNode,
      names.map(name => scenarioRow(scenarioState, name, current == BranchChoice.Scenario(name), closeAll)),
      div(cls := "scenario-menu-divider"),
      child.maybe <-- createTrigger.signal.map {
        case None => Some(actionItem(CreateFromMain, () => createTrigger.set(Some(forkTarget(CreateSource.Main, current)))))
        case Some(_) => None
      },
      current match
        case BranchChoice.Scenario(_) =>
          child.maybe <-- createTrigger.signal.map {
            case None => Some(actionItem(CreateFromCurrent, () => createTrigger.set(Some(forkTarget(CreateSource.Current, current)))))
            case Some(_) => None
          }
        case BranchChoice.Main => emptyNode,
      current match
        case BranchChoice.Scenario(name) =>
          actionItem(MergeIntoMain, () => { onMergeRequest(name); closeAll() })
        case BranchChoice.Main => emptyNode,
      child.maybe <-- createTrigger.signal.map {
        case Some(forkOf) => Some(renderCreateForm(scenarioState, forkOf, createState, createNameInput, closeCreate))
        case None         => None
      }
    )

  private def menuItem(label: String, active: Boolean, onSelect: () => Unit): HtmlElement =
    div(
      cls := "scenario-menu-item",
      cls("scenario-menu-item--active") := active,
      label,
      onClick --> { _ => onSelect() }
    )

  /** Named-scenario row: clicking the label switches to the scenario and
    * closes the menu, and clicking the ✕ deletes it, whichever branch is
    * active. `stopPropagation` on the ✕ keeps a delete click from also firing
    * the row's own switch-to action. A delete leaves the menu open, so the
    * result shows where it was asked for: the row disappears once the list
    * refreshes, or a failed delete is shown under the row.
    */
  private def scenarioRow(
    scenarioState: ScenarioState,
    name: ScenarioName.ScenarioName,
    active: Boolean,
    closeAll: () => Unit
  ): HtmlElement =
    div(
      div(
        cls := "scenario-menu-item-row",
        span(
          cls := "scenario-menu-item-label",
          cls("scenario-menu-item--active") := active,
          branchLabel(BranchChoice.Scenario(name)),
          onClick --> { _ => scenarioState.switchTo(BranchChoice.Scenario(name)); closeAll() }
        ),
        span(
          cls := "scenario-menu-item-delete",
          title := deleteTooltip(name),
          DeleteGlyph,
          onClick.stopPropagation --> { _ =>
            ConfirmGuard.proceedOrConfirm(true, deleteConfirm(name)) { () =>
              scenarioState.delete(name)
            }
          }
        )
      ),
      child.maybe <-- scenarioState.deleteFailure.signal.map(_.collect {
        case (`name`, failure) => FailureNotice(failure, None)
      })
    )

  private def actionItem(label: String, onSelect: () => Unit): HtmlElement =
    div(cls := "scenario-menu-item", label, onClick --> { _ => onSelect() })

  private def renderCreateForm(
    scenarioState: ScenarioState,
    forkOf: Option[ScenarioName.ScenarioName],
    createState: Var[SubmitState[ScenarioResponse]],
    nameInput: Var[String],
    onDone: () => Unit
  ): HtmlElement =
    def submit(): Unit =
      // The name as it is at the user's click on Create.
      ScenarioName.fromString(nameInput.now()) match
        case Left(errors) => createState.set(SubmitState.Failed(LocalProblem.FormInvalid(errors)))
        case Right(name)  => scenarioState.create(name, forkOf, createState)

    div(
      cls := "scenario-create-form",
      onClick.stopPropagation --> { _ => () },
      FormInputs.textInput(
        labelText = "",
        inputId = BranchBar.CreateNameInputId,
        valueVar = nameInput,
        errorSignal = createState.signal.map {
          case SubmitState.Failed(failure) => ErrorMessages.viewFailedLines(failure)
          case _                                   => Nil
        },
        filter = s => s.matches(CreateNameTyped),
        placeholderText = CreateNamePlaceholder
      ),
      div(
        cls := "scenario-create-actions",
        button(tpe := "button", CreateLabel, onClick --> { _ => submit() }),
        button(tpe := "button", CancelLabel, onClick --> { _ => onDone() })
      ),
      // Close the form automatically once creation succeeds.
      createState.signal.changes.collect { case SubmitState.Success(_) => () } --> { _ => onDone() }
    )
