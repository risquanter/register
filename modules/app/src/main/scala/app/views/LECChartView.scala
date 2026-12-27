package app.views

import com.raquo.laminar.api.L.*
import com.raquo.airstream.web.DomEventStream
import org.scalajs.dom

import scala.scalajs.js

import app.chart.{ChartParams, CurveKey}
import app.components.{FailureNotice, Icons}
import app.facades.EmbedResult
import app.state.{LoadState, ChartFrames, ChartHoverBridge, ChartParamStore}

/** Reactive LEC chart panel backed by Vega-Lite via VegaEmbed.
  *
  * Pure derived view — owns no state (ADR-019 Pattern 4).
  * Receives the chart spec lifecycle as a `Signal[LoadState[js.Dynamic]]`,
  * the chart's `ChartFrames`, and a `ChartHoverBridge` for bidirectional
  * hover.
  *
  * Lifecycle:
  *   - Each spec state goes to `frames.receive`. A loaded spec is drawn in a
  *     hidden frame over the chart on screen, and replaces it once drawn
  *   - The drawn frame's view takes the control state and the hover bridge;
  *     a view is detached from the bridge when the next one is drawn or its
  *     frame unmounts
  *   - With no frame, the area shows the spec state's message: the hint, the
  *     loading text or the failure
  */
object LECChartView:

  private val ChartTitle: String      = "LEC Chart"
  private val FullscreenTitle: String = "Fullscreen"
  private val ExitFullscreen: String  = "Exit fullscreen"
  private val IdleHint: String        = "Select a node to view its Loss Exceedance Curve"
  private val LoadingChart: String    = "Loading chart…"
  private val IdleIcon: String        = "📊"

  /** The class of the fullscreen button's icon. */
  private val FullscreenIconCls: String = "chart-icon"

  /** The class of a frame's container. */
  private val ContainerCls: String = "lec-chart-container"

  /** The options of one embed. Canvas text uses grayscale-only anti-aliasing
    * (no subpixel smoothing), which reads as blurrier than the app's
    * native-rendered text, so the svg renderer uses the browser's own text
    * engine, as `DistributionChartView` does. Vega's hover interaction works
    * the same under both renderers. */
  private def embedOptions(): js.Dynamic =
    js.Dynamic.literal(
      "actions"  -> false,
      "renderer" -> "svg",
      "hover"    -> true
    )

  /** @param frames     The chart's frames, owned by the caller, so a remount
    *                   of this view shows the frame drawn before it
    * @param paramStore Holds the user's interpolation/annotation choices as
    *                   app-side state (the source of truth). This view applies
    *                   them to its drawn view whenever they change and on each
    *                   draw. Pass one shared store to every chart surface whose
    *                   settings should feel like one chart (Analyze's single
    *                   chart and both side-by-side panels), so the one
    *                   `LecChartControls` panel drives them all.
    */
  def apply(
      specSignal:  Signal[LoadState[js.Dynamic]],
      frames:      ChartFrames,
      hoverBridge: ChartHoverBridge,
      paramStore:  ChartParamStore
  ): HtmlElement =
    // The drawn frame's view, which the controls and the hover bridge act on.
    // Local to the component lifecycle, not shared state.
    var currentResult: js.UndefOr[EmbedResult] = js.undefined
    // The failure Vega reports while drawing, shown in place of the chart.
    val renderError$ : Var[Option[String]] = Var(None)

    // The root element, captured on mount, is the fullscreen target; the button
    // reflects the live fullscreen state so Esc/F11 keep it in sync.
    var rootRef: dom.Element = null
    val isFullscreen: Var[Boolean] = Var(false)

    // Latest control state, kept off the store's signal so a freshly drawn
    // view can be initialised to it (the subscription only re-fires on change).
    // Same component-local edge pattern as `currentResult`.
    var latestParams: ChartParams = ChartParams.default
    // The hovered curves, kept the same way, so a freshly drawn view is told
    // what the pointer already rests on.
    var latestHover: Set[CurveKey] = Set.empty

    // A newly drawn view replaces the current one: the bridge holds one view's
    // listener, so the current view is detached before the new one attaches.
    def showView(result: EmbedResult): Unit =
      currentResult.foreach(previous => hoverBridge.detachFromView(previous.view))
      currentResult = result
      latestParams.applyTo(result.view)
      hoverBridge.attachToView(result.view)
      hoverBridge.pushToView(result.view, latestHover)

    // A released view is detached only while it is the current one.
    def releaseView(result: EmbedResult): Unit =
      currentResult.exists(_ eq result) match
        case true =>
          hoverBridge.detachFromView(result.view)
          currentResult = js.undefined
        case false => ()

    div(
      cls := "lec-chart-view",
      onMountCallback(ctx => rootRef = ctx.thisNode.ref),
      DomEventStream[dom.Event](dom.document, "fullscreenchange", useCapture = false)
        --> { _ => isFullscreen.set(dom.document.fullscreenElement != null) },
      div(
        cls := "lec-chart-header",
        h3(ChartTitle),
        button(
          cls := "chart-fullscreen-btn",
          tpe := "button",
          title <-- isFullscreen.signal.map {
            case true  => ExitFullscreen
            case false => FullscreenTitle
          },
          child <-- isFullscreen.signal.map {
            case true  => Icons.minimize(FullscreenIconCls)
            case false => Icons.maximize(FullscreenIconCls)
          },
          onClick --> { _ =>
            Option(dom.document.fullscreenElement) match
              case None    => rootRef.requestFullscreen()
              case Some(_) => dom.document.exitFullscreen()
            ()
          }
        )
      ),
      div(
        cls := "lec-chart-content",
        specSignal --> frames.receive,
        // Control panel → Vega: push the shared control state onto the drawn
        // view whenever it changes (and once on mount — a Signal emits its
        // current value on subscribe). A newly drawn view is initialised from
        // `latestParams` in `showView`, since this only re-fires on change.
        paramStore.signal --> { params =>
          latestParams = params
          currentResult.foreach(result => params.applyTo(result.view))
        },
        // Card → chart: the hovered curves go to the drawn view whenever they
        // change. A newly drawn view takes `latestHover` in `showView`.
        hoverBridge.hoveredCurves.signal --> { curves =>
          latestHover = curves
          currentResult.foreach(result => hoverBridge.pushToView(result.view, curves))
        },
        // Clear the render error when the spec changes (new fetch attempt).
        // Deduplicated where it is read: Var.set emits even when the value is
        // unchanged.
        specSignal.changes --> { _ => renderError$.set(None) },
        child.maybe <-- specSignal
          .combineWith(renderError$.signal.distinct, frames.frames.map(_.isEmpty).distinct)
          .map(message),
        ChartFramesView(frames, ContainerCls, () => embedOptions(), showView, releaseView,
          msg => renderError$.set(Some(msg)))
          .amend(cls(ChartFramesView.FailedCls) <-- renderError$.signal.map(_.nonEmpty))
      )
    )

  // ── State renderers ───────────────────────────────────────────

  /** What the chart area shows besides its frames: Vega's failure, or, with
    * no frame, the spec state's message. */
  private def message(state: LoadState[js.Dynamic], renderErr: Option[String], noFrame: Boolean): Option[HtmlElement] =
    (renderErr, noFrame, state) match
      case (Some(msg), _, _)                 => Some(renderError(FailureNotice.lines(List(msg), None)))
      case (None, false, _)                  => None
      case (None, true, LoadState.Idle)      => Some(renderIdle)
      case (None, true, LoadState.Loading)   => Some(renderLoading)
      case (None, true, LoadState.Failed(f)) => Some(renderError(FailureNotice(f, None)))
      case (None, true, LoadState.Loaded(_)) => None

  private def renderIdle: HtmlElement =
    div(
      cls := "lec-chart-message",
      span(cls := "lec-chart-icon", IdleIcon),
      p(IdleHint)
    )

  private def renderLoading: HtmlElement =
    div(
      cls := "lec-chart-message",
      p(cls := "lec-chart-loading", LoadingChart)
    )

  /** A failure, in the app's failure box, inside the chart area's frame. */
  private def renderError(notice: HtmlElement): HtmlElement =
    div(cls := "lec-chart-message", notice)
