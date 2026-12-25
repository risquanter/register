package app.views

import com.raquo.laminar.api.L.{*, given}

import scala.scalajs.js

import app.components.FailureNotice
import app.state.{DistributionChartState, DistributionViewMode, LoadState}
import com.risquanter.register.domain.data.DistributionShape
import com.risquanter.register.http.requests.DistributionShapeRequest

/** Reason the chart area shows idle text rather than a chart or loading state.
  *
  * Used by [[DistributionChartView.renderIdle]] to show context-appropriate copy.
  */
enum PreviewIdleReason:
  /** User has not enabled the live preview toggle. */
  case PreviewDisabled
  /** Preview is enabled but form fields are incomplete or invalid. */
  case ParametersIncomplete

/** Reactive distribution preview chart for the Design view.
  *
  * Pure derived view — owns no state (ADR-019 Pattern 4).
  *
  * Lifecycle:
  *   - Each spec state goes to the state's `frames`. A loaded spec is drawn in
  *     a hidden frame over the chart on screen, and replaces it once drawn
  *   - With no frame, the area shows the spec state's message
  *
  * Debounced fetch subscription:
  *   - On mount, subscribes to `chartState.draftSignal.changes`, debounced by
  *     `DraftDebounceMillis`, combined with the preview-enabled flag
  *   - Calls `chartState.loadPreview(req)` for each valid draft
  *   - Resets chart to Idle when draft becomes None (form unmounted or cleared)
  */
object DistributionChartView:

  /** How long the draft must rest before a preview is fetched, in
    * milliseconds. Chosen by this project. */
  private val DraftDebounceMillis: Int = 400

  /** The labels of the two view modes. */
  private val PdfLabel: String = "PDF"
  private val CdfLabel: String = "CDF"

  private val PreviewDisabledHint: String      = "Enable preview to see a distribution chart"
  private val ParametersIncompleteHint: String = "Enter distribution parameters to see a preview"
  private val LoadingPreview: String           = "Loading preview…"
  private val IdleIcon: String                 = "📊"

  /** The class of a frame's container, and the class that hides the frames
    * while Vega's failure is shown. */
  private val ContainerCls: String    = "distribution-chart-canvas"
  private val FramesFailedCls: String = "chart-frames--failed"

  /** The options of one embed. */
  private def embedOptions(): js.Dynamic =
    js.Dynamic.literal(
      "actions"  -> false,
      "renderer" -> "svg"
    )

  def apply(chartState: DistributionChartState): HtmlElement =
    val renderError$ : Var[Option[String]] = Var(None)

    val toggleEl = div(
      cls := "chart-mode-toggle",
      button(
        cls <-- chartState.viewModeVar.signal.map {
          case DistributionViewMode.PDF => "toggle-btn active"
          case DistributionViewMode.CDF => "toggle-btn"
        },
        PdfLabel,
        onClick --> { _ => chartState.viewModeVar.set(DistributionViewMode.PDF) }
      ),
      button(
        cls <-- chartState.viewModeVar.signal.map {
          case DistributionViewMode.CDF => "toggle-btn active"
          case DistributionViewMode.PDF => "toggle-btn"
        },
        CdfLabel,
        onClick --> { _ => chartState.viewModeVar.set(DistributionViewMode.CDF) }
      )
    )

    div(
      cls := "distribution-chart-view",
      toggleEl,

      // Debounced fetch subscription — scoped to this element's mounted lifetime.
      onMountCallback { ctx =>
        // Stream 1: Fetch on draft changes (debounced), sampling preview-enabled flag.
        // Handles the common case: user editing form fields while preview is already enabled.
        // Resetting always fires (draft → None means form cleared/unmounted).
        chartState.draftSignal.changes
          .debounce(DraftDebounceMillis)
          .withCurrentValueOf(chartState.previewEnabledVar.signal)
          .foreach {
            case (Some(draft), true) =>
              chartState.loadPreview(toPreviewRequest(draft))
            case (None, _) =>
              chartState.reset()
            case _ => ()
          }(using ctx.owner)

        // Stream 2: React immediately when the preview toggle itself is flipped.
        // Handles the case where the draft is already valid and stable but preview
        // was off — draftSignal.changes would never fire in that state.
        // No debounce: the user clicked intentionally.
        chartState.previewEnabledVar.signal.changes
          .withCurrentValueOf(chartState.draftSignal)
          .foreach {
            case (true, Some(draft)) =>
              chartState.loadPreview(toPreviewRequest(draft))
            case (false, _) =>
              chartState.reset()
            case _ => ()
          }(using ctx.owner)

        // Eager load on mount: neither .changes stream fires for values already set
        // before this element mounted. If preview is enabled and a valid draft exists
        // at the mount, kick off the first fetch immediately; the values are read
        // as they are at the mount, which is the moment the fetch is for.
        (chartState.previewEnabledVar.now(), chartState.draftSignal.now()) match
          case (true, Some(draft)) => chartState.loadPreview(toPreviewRequest(draft))
          case _                   => ()
      },

      chartState.specSignal --> chartState.frames.receive,

      // Clear render error when a new spec arrives (new fetch attempt started).
      // Deduplicated where it is read: Var.set emits even when the value is
      // unchanged.
      chartState.specSignal.changes --> { _ => renderError$.set(None) },

      child.maybe <-- chartState.specSignal
        .combineWith(renderError$.signal.distinct, chartState.previewEnabledVar.signal,
          chartState.frames.frames.map(_.isEmpty).distinct)
        .map(message),

      ChartFramesView(chartState.frames, ContainerCls, () => embedOptions(), _ => (), _ => (),
        msg => renderError$.set(Some(msg)))
        .amend(cls(FramesFailedCls) <-- renderError$.signal.map(_.nonEmpty)),

      // Coherence echo caption: Exact/Smoothed fit summary from the server response.
      child.maybe <-- chartState.coherenceCaptionSignal.map(_.map { caption =>
        p(cls := "distribution-chart-caption", caption)
      })
    )

  // ── State renderers ───────────────────────────────────────────

  /** What the preview area shows besides its frames: Vega's failure, or, with
    * no frame, the spec state's message. `Idle`'s message tells the user what
    * to do rather than showing a spinner that would never resolve. */
  private def message(
    specState:      LoadState[js.Dynamic],
    renderErr:      Option[String],
    previewEnabled: Boolean,
    noFrame:        Boolean
  ): Option[HtmlElement] =
    (renderErr, noFrame, specState) match
      case (Some(msg), _, _)                 => Some(renderError(FailureNotice.lines(List(msg), None)))
      case (None, false, _)                  => None
      case (None, true, LoadState.Loading)   => Some(renderLoading)
      case (None, true, LoadState.Failed(f)) => Some(renderError(FailureNotice(f, None)))
      case (None, true, LoadState.Loaded(_)) => None
      case (None, true, LoadState.Idle) =>
        previewEnabled match
          case false => Some(renderIdle(PreviewIdleReason.PreviewDisabled))
          case true  => Some(renderIdle(PreviewIdleReason.ParametersIncomplete))

  private def renderIdle(reason: PreviewIdleReason): HtmlElement =
    val text = reason match
      case PreviewIdleReason.PreviewDisabled      => PreviewDisabledHint
      case PreviewIdleReason.ParametersIncomplete => ParametersIncompleteHint
    div(
      cls := "distribution-chart-message",
      span(cls := "distribution-chart-icon", IdleIcon),
      p(text)
    )

  private def renderLoading: HtmlElement =
    div(
      cls := "distribution-chart-message",
      p(cls := "distribution-chart-loading", LoadingPreview)
    )

  /** A failure, in the app's failure box, inside the preview area's frame. */
  private def renderError(notice: HtmlElement): HtmlElement =
    div(cls := "distribution-chart-message", notice)

  // ── Draft → request conversion ────────────────────────────────

  /** Build a preview request from a gated draft shape.
    *
    * Percentiles are on the 0–1 domain scale in both the shape and the request,
    * so no rescaling happens here.
    */
  private def toPreviewRequest(draft: DistributionShape): DistributionShapeRequest =
    DistributionShapeRequest.fromShape(draft)
