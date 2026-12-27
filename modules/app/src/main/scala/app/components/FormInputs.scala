package app.components

import com.raquo.laminar.api.L.*
import org.scalajs.dom
import app.state.{ParentSelection, SummaryEntry}

/**
 * Reusable form input components with:
 * - Input filtering (prevent invalid characters)
 * - Error display with red border
 * - Blur-triggered validation
 */
object FormInputs:

  /** The label of `parentSelect`'s placeholder option. */
  private val UnsetOptionLabel: String = "— none selected —"

  /** The class of a reason box, which `reasonBoxWidth` looks the box up by. */
  private val ReasonBoxCls: String = "blockable-reason"

  /**
   * Text input with filtering and error display.
   * 
   * @param labelText Label shown above the input
   * @param inputId Element id of the input, which its label names and a
   *                summary entry focuses
   * @param valueVar Var to bind the input value
   * @param errorSignal Every message the input shows, one line each (empty = valid)
   * @param filter Function to filter allowed input characters
   * @param onBlurCallback Callback when field loses focus (for marking touched)
   * @param placeholderText Placeholder text
   * @param inputModeAttr HTML inputMode attribute ("text", "numeric", "decimal", "email", "url")
   *                      Controls mobile device keyboard - "numeric" shows number pad,
   *                      "decimal" shows number pad with decimal point
   */
  def textInput(
    labelText: String,
    inputId: String,
    valueVar: Var[String],
    errorSignal: Signal[List[String]],
    filter: String => Boolean = _ => true,
    onBlurCallback: () => Unit = () => (),
    placeholderText: String = "",
    inputModeAttr: String = "text",
    disabledSignal: Signal[Boolean] = Val(false),
    // Separate from `disabledSignal`: a field can be disabled without being
    // "locked" (e.g. FormMode.Inactive — the other node type is selected,
    // this field is irrelevant, but nothing here is a saved value being
    // protected from edits). Defaults to false (no caller currently disables
    // a field without also being able to say whether it's genuinely locked).
    lockedSignal: Signal[Boolean] = Val(false)
  ): HtmlElement =
    div(
      cls := "form-field",
      label(cls := "form-label", cls("form-label--locked") <-- lockedSignal, forId := inputId, labelText),
      input(
        idAttr := inputId,
        typ := "text",
        inputMode := inputModeAttr,
        cls <-- errorSignal.map {
          case Nil => "form-input"
          case _   => "form-input error"
        },
        placeholder := placeholderText,
        disabled <-- disabledSignal,
        controlled(
          value <-- valueVar.signal,
          onInput.mapToValue.filter(filter) --> valueVar
        ),
        // Guard: only mark touched if user actually typed something and then left.
        // Prevents showing "Name is required" when clicking into a pristine empty
        // field and clicking out — the field stays untouched until meaningful input.
        onBlur --> (_ => if valueVar.now().nonEmpty then onBlurCallback())
      ),
      errorLines(errorSignal)
    )

  /** One line per message under an input, in the order given. */
  private def errorLines(errorSignal: Signal[List[String]]): Modifier[HtmlElement] =
    children <-- errorSignal.map(_.map(msg => span(cls := "form-error", msg)))

  /**
   * Textarea for multi-line input (percentiles, quantiles).
   */
  def textAreaInput(
    labelText: String,
    valueVar: Var[String],
    errorSignal: Signal[List[String]],
    filter: String => Boolean = _ => true,
    onBlurCallback: () => Unit = () => (),
    placeholderText: String = "",
    rowCount: Int = 2,
    inputModeAttr: String = "text",
    disabledSignal: Signal[Boolean] = Val(false)
  ): HtmlElement =
    div(
      cls := "form-field",
      label(cls := "form-label", cls("form-label--locked") <-- disabledSignal, labelText),
      textArea(
        inputMode := inputModeAttr,
        cls <-- errorSignal.map {
          case Nil => "form-input form-textarea"
          case _   => "form-input form-textarea error"
        },
        placeholder := placeholderText,
        rows := rowCount,
        disabled <-- disabledSignal,
        controlled(
          value <-- valueVar.signal,
          onInput.mapToValue.filter(filter) --> valueVar
        ),
        // The value as it is when the user leaves the field, as in `textInput`.
        onBlur --> (_ => if valueVar.now().nonEmpty then onBlurCallback())
      ),
      errorLines(errorSignal)
    )

  /**
   * Radio button group for mode selection.
   */
  def radioGroup[T](
    labelText: String,
    options: List[(T, String)],  // (value, displayLabel)
    selectedVar: Var[T],
    disabledSignal: Signal[Boolean] = Val(false),
    // See `textInput`'s matching parameter doc.
    lockedSignal: Signal[Boolean] = Val(false)
  ): HtmlElement =
    div(
      cls := "form-field",
      label(cls := "form-label", cls("form-label--locked") <-- lockedSignal, labelText),
      div(
        cls := "radio-group",
        options.map { case (optValue, optLabel) =>
          label(
            cls := "radio-option",
            input(
              typ := "radio",
              nameAttr := labelText.toLowerCase.replace(" ", "-"),
              checked <-- selectedVar.signal.map(_ == optValue),
              disabled <-- disabledSignal,
              onChange.mapTo(optValue) --> selectedVar
            ),
            span(cls := "radio-label", optLabel)
          )
        }
      )
    )

  /**
   * `button`, disabled exactly while `blockedBy` holds a reason. While it is
   * disabled, hovering over it shows the reasons, one per line.
   *
   * The hover belongs to the wrapper rather than the button, because a browser
   * dispatches no pointer events to a disabled button. CSS shows the reasons
   * on hover, so the component holds no state of its own.
   */
  def blockable(button: HtmlElement, blockedBy: Signal[List[String]]): HtmlElement =
    div(
      cls := "blockable",
      button.amend(disabled <-- blockedBy.map(_.nonEmpty)),
      reasonBox(blockedBy)
    )

  /** `button` with its reason box drawn in the viewport, above the button and
    * running right from its left edge. A button inside a scrolling box needs
    * it, because that box cuts off a reason box positioned inside it. The box
    * is placed, measured at its own width, when the pointer enters the button,
    * when it moves over the button, and on every scroll while the button is
    * hovered. A reason that appears while the pointer rests on the button is
    * so placed at the pointer's next move.
    *
    * The coordinates are bound on the wrapper, which is not positioned, and
    * the box takes them over in CSS (`.blockable--viewport`), so the box keeps
    * its place when its reasons change. */
  def blockableInViewport(button: HtmlElement, blockedBy: Signal[List[String]]): HtmlElement =
    blockable(button, blockedBy).amend(
      cls := "blockable--viewport",
      inContext { wrapper =>
        val entered = wrapper.events(onMouseEnter)
        val hovered: Signal[Boolean] =
          EventStream.merge(entered.mapTo(true), wrapper.events(onMouseLeave).mapTo(false)).startWith(false)
        val placed: EventStream[(Double, Double)] =
          EventStream.merge(
            entered.mapTo(()),
            wrapper.events(onMouseMove).mapTo(()),
            Popover.documentScrolls.sample(hovered).filter(identity).mapTo(())
          )
            .map(_ => Popover.anchorAbove(wrapper.ref, reasonBoxWidth(wrapper.ref)))
        Popover.fixedAt(placed)
      }
    )

  /** `content` under one hover box: while `lockedBy` holds a reason, hovering
    * anywhere over it shows the reasons. Locking the inputs is the caller's. */
  def lockable(content: HtmlElement, lockedBy: Signal[List[String]]): HtmlElement =
    div(
      cls := "lockable",
      content,
      reasonBox(lockedBy)
    )

  /** The reason box under a control: one line per reason, and no box while
    * there is none. */
  private def reasonBox(reasons: Signal[List[String]]): Modifier[HtmlElement] =
    children <-- reasons.map {
      case Nil     => Nil
      case present => List(div(cls := ReasonBoxCls, present.map(div(_))))
    }

  /** The width in pixels of the reason box inside `wrapper`, or 0 while it
    * holds none. */
  private def reasonBoxWidth(wrapper: dom.html.Element): Double =
    Option(wrapper.querySelector(s".$ReasonBoxCls")).fold(0.0) {
      case box: dom.html.Element => box.offsetWidth
      case _                     => 0.0
    }

  /**
   * Submit button, disabled while `blockedBy` holds a reason, which hovering
   * over it then shows.
   */
  def submitButton(
    text: String,
    blockedBy: Signal[List[String]],
    onClickCallback: () => Unit
  ): HtmlElement =
    submitButton(Signal.fromValue(text), blockedBy, onClickCallback)

  def submitButton(
    textSignal: Signal[String],
    blockedBy: Signal[List[String]],
    onClickCallback: () => Unit
  ): HtmlElement =
    blockable(
      button(
        typ := "button",
        cls := "form-submit",
        child.text <-- textSignal,
        onClick --> (_ => onClickCallback())
      ),
      blockedBy
    )

  /**
   * Renders the reactive portion of a `<select>`'s option list, keyed by
   * each entry's own value string via `.split` — an option already present
   * keeps its same DOM node across list-signal emissions instead of being
   * torn down and recreated.
   *
   * Recreating the currently-selected `<option>` resets the browser's
   * native `<select>` selection independently of whatever Var/Signal the
   * app uses to track the choice, which is why `AnalyzeView`'s
   * compare-branch picker and `parentSelect` below both use this. Every
   * dynamic-option `<select>` in the app gets keyed options by construction
   * rather than per call site.
   *
   * @param options Signal of (value, label) pairs, in display order.
   */
  def splitOptions(options: Signal[List[(String, String)]]): Modifier[HtmlElement] =
    children <-- options.split(_._1) { (key, initial, _) =>
      option(value := key, initial._2)
    }

  /** A form's summary list, rendered under its submit button. Empty renders
    * nothing. An entry naming an input is a button that focuses it; an entry on
    * the form's own line is plain text. */
  def summaryList[Field](
    entries: Signal[List[SummaryEntry[Field]]],
    label: Field => String,
    inputId: Field => String
  ): HtmlElement =
    div(
      child.maybe <-- entries.map {
        case Nil  => None
        case list =>
          Some(div(
            cls := "summary-list",
            role := "alert",
            div(cls := "summary-list-heading", summaryHeading(list.size)),
            div(cls := "summary-list-body", list.map(summaryEntry(_, label, inputId)))
          ))
      }
    )

  def summaryHeading(count: Int): String = count match
    case 1 => "1 problem to fix"
    case n => s"$n problems to fix"

  /** One entry: `"<label>: <sentence>"` as a button that focuses the input when
    * that input is on the page, or the sentence alone on the form's own line. */
  private def summaryEntry[Field](
    entry: SummaryEntry[Field],
    label: Field => String,
    inputId: Field => String
  ): HtmlElement =
    entry.field match
      case Some(field) =>
        button(
          typ := "button",
          cls := "summary-list-entry",
          s"${label(field)}: ${entry.message}",
          onClick --> (_ =>
            Option(dom.document.getElementById(inputId(field))).foreach {
              case element: dom.HTMLElement => element.focus()
              case _                        => ()
            }
          )
        )
      case None =>
        div(cls := "summary-list-entry", entry.message)

  /**
   * Dropdown for selecting a parent node.
   *
   * Three-state (`ParentSelection`): `Unset` — a real, disabled "— none
   * selected —" placeholder option, never itself submittable — `Root`, or a
   * named `Portfolio`. Callers set `parentVar` to `Unset` at every explicit
   * clear/populate call site (`PortfolioFormView`/`RiskLeafFormView`); there
   * is no computed fallback value for this component or its callers to
   * silently pick on the user's behalf (see `ParentSelection`'s own doc).
   *
   * `parentVar` is corrected in exactly one situation: a NAMED portfolio it
   * currently points at has genuinely stopped existing (renamed or removed,
   * by the *other* sub-form, while this one sits on some other target) —
   * corrected to `Unset`, not to an arbitrary substitute. This check is
   * driven off `existingNames` (every portfolio name in the tree, unfiltered
   * — see `TreeBuilderState.allPortfolioNames`), deliberately NOT off
   * `options` (the self-exclusion-adjusted list actually rendered as
   * `<option>`s): `options` also shrinks on every plain target switch —
   * viewing/editing a DIFFERENT node excludes that node's own name and,
   * often, `rootLabel` — for reasons that have nothing to do with whether
   * the value already sitting in `parentVar` (still holding the *previous*
   * target's parent, an instant before that target's own populate step
   * overwrites it) stopped existing. `Root` is likewise never auto-corrected
   * by this check — its exclusion from `options` is *always* a self/target
   * relative judgement (who's asking), never "root was deleted", so there is
   * nothing here for it to legitimately go stale against.
   *
   * Keying the check off `existingNames` is what keeps it from racing a
   * target's populate step. Switching from node A (parent = B) to node B
   * makes `options` drop B at once, while B's populate step writes B's real
   * parent one Airstream transaction later; a check keyed off `options`
   * would read A's stale "B" in between and overwrite populate's write with
   * `Unset`. `existingNames` changes only on a real add, rename or remove,
   * never on a target switch.
   *
   * @param inputId Element id of the dropdown, which its label names and a
   *   summary entry focuses.
   * @param parentVar Var holding the current selection.
   * @param options Signal of available parent names (may include rootLabel)
   * @param rootLabel Sentinel string representing the root (e.g., "(root)")
   * @param errorSignal Submit-time "Parent is required" / topology refusals, one line each.
   * @param existingNames Every portfolio name currently in the tree,
   *   unfiltered by self-exclusion — see `TreeBuilderState.allPortfolioNames`.
   * @param lockedSignal See `textInput`'s matching parameter doc. Defaults to
   *   mirroring `disabledSignal`.
   */
  def parentSelect(
    inputId: String,
    parentVar: Var[ParentSelection],
    options: Signal[List[String]],
    rootLabel: String,
    existingNames: Signal[Set[String]],
    disabledSignal: Signal[Boolean] = Val(false),
    errorSignal: Signal[List[String]] = Val(Nil),
    lockedSignal: Signal[Boolean] = Val(false)
  ): HtmlElement =
    val unsetValue = ""

    def toValue(sel: ParentSelection): String = sel match
      case ParentSelection.Root     => rootLabel
      case ParentSelection.Under(n) => n
      case ParentSelection.Unset    => unsetValue

    def fromValue(raw: String): ParentSelection = raw match
      case `unsetValue` => ParentSelection.Unset
      case `rootLabel`  => ParentSelection.Root
      case name         => ParentSelection.Under(name)

    // A selection the options do not hold is shown as the placeholder.
    def correctedDisplay(sel: ParentSelection, opts: List[String]): String = sel match
      case ParentSelection.Unset                           => unsetValue
      case ParentSelection.Root | ParentSelection.Under(_) => Some(toValue(sel)).filter(opts.contains).getOrElse(unsetValue)

    div(
      cls := "form-field",
      label(cls := "form-label", cls("form-label--locked") <-- lockedSignal, forId := inputId, ParentSelection.Label),
      select(
        idAttr := inputId,
        cls := "form-input",
        cls("error") <-- errorSignal.map(_.nonEmpty),
        disabled <-- disabledSignal,
        option(value := unsetValue, disabled := true, UnsetOptionLabel),
        splitOptions(options.map(_.map(opt => opt -> opt))),
        controlled(
          value <-- parentVar.signal.combineWith(options).map(correctedDisplay(_, _)),
          onChange.mapToValue.map(fromValue) --> parentVar
        ),
        // See the doc comment above: triggered by `existingNames` alone
        // (never by a target switch), sampling `parentVar` with it — never
        // combined with it — so this cannot re-fire itself and cannot fire as
        // a side effect of a caller's own reset/populate sequence touching
        // `parentVar`.
        existingNames.withCurrentValueOf(parentVar.signal) --> {
          case (names, ParentSelection.Under(name)) if !names.contains(name) =>
            parentVar.set(ParentSelection.Unset)
          case _ => ()
        }
      ),
      errorLines(errorSignal)
    )
