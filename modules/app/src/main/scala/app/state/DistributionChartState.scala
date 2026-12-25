package app.state

import com.raquo.laminar.api.L.*

import scala.scalajs.js

import app.chart.DistributionSpecBuilder
import app.core.ZJS.*
import com.risquanter.register.domain.data.DistributionShape
import com.risquanter.register.domain.data.iron.{MetalogTermCount, UserId, WorkspaceKeySecret}
import com.risquanter.register.http.endpoints.DistributionPreviewEndpoints
import com.risquanter.register.http.requests.DistributionShapeRequest
import com.risquanter.register.http.responses.{DistributionPreviewResponse, PreviewFit}

/** PDF/CDF view toggle for the distribution preview chart. */
enum DistributionViewMode:
  case PDF, CDF

/** Reactive state for the distribution preview chart panel in Design view.
  *
  * Owns the async data cache, view mode toggle, derived Vega-Lite spec signal,
  * and the chart's frames.
  * Extends [[DistributionPreviewEndpoints]] to access the Tapir endpoint definition
  * for ZJS bridge calls (same pattern as [[LECChartState]]).
  *
  * Constructed above `DesignView` per ADR-019 Pattern 1 (state above pure view).
  * The `draftSignal` is fed from [[TreeBuilderState.draftSignal]], which is written
  * by [[app.views.RiskLeafFormView]]'s debounce-free subscription.
  *
  * @param draftSignal    Current in-flight distribution draft; None when form is
  *                       empty, invalid, or unmounted.
  * @param keySignal      Active workspace key; None when no workspace is open.
  * @param userIdAccessor Returns the current user identity (None in capability-only mode).
  */
final class DistributionChartState(
  val draftSignal:    StrictSignal[Option[DistributionShape]],
  val keySignal:      StrictSignal[Option[WorkspaceKeySecret]],
  val userIdAccessor: () => Option[UserId.Authenticated]
) extends DistributionPreviewEndpoints:

  /** Whether the live preview is enabled. Starts enabled, and the leaf form's
    * checkbox toggles it.
    */
  val previewEnabledVar: Var[Boolean] = Var(true)

  /** Current PDF/CDF view mode — toggled by the user via the chart toggle buttons. */
  val viewModeVar: Var[DistributionViewMode] = Var(DistributionViewMode.PDF)

  /** Loaded preview data from the last successful server call. */
  private val previewVar: Var[LoadState[DistributionPreviewResponse]] = Var(LoadState.Idle)

  /** Complete Vega-Lite spec ready for `vegaEmbed`, derived reactively from the
    * preview cache, current view mode, and current draft (for anchor overlays).
    */
  val specSignal: Signal[LoadState[js.Dynamic]] =
    previewVar.signal
      .combineWith(viewModeVar.signal, draftSignal)
      .map { (loadState, viewMode, draft) =>
        loadState.map(resp => DistributionSpecBuilder.build(resp, viewMode, draft))
      }

  /** The preview chart's frames: the drawn chart, and the one drawn over it. */
  val frames: ChartFrames = new ChartFrames

  /** Trigger a preview fetch for the given request.
    *
    * Sets `previewVar` through the `Loading -> Loaded/Failed` lifecycle via
    * `loadInto`. Called from [[app.views.DistributionChartView]] on the
    * debounced `draftSignal.changes` stream.
    *
    * No workspace key required -- the endpoint is public at L0 and JWT-gated
    * at L1+ via the mesh + userCtx.extract in the controller.
    */
  def loadPreview(req: DistributionShapeRequest): Unit =
    distributionPreviewEndpoint((userIdAccessor(), req)).loadInto(previewVar)

  /** Reset the preview to Idle (e.g. when the form is unmounted). */
  def reset(): Unit = previewVar.set(LoadState.Idle)

  /** Coherence echo caption for the chart panel: the term count the server
    * fitted against the anchor count the author stated in the draft. `None` for
    * a lognormal fit, when no preview is loaded, or when the draft is not the
    * metalog the loaded preview was fitted from. */
  val coherenceCaptionSignal: Signal[Option[String]] =
    previewVar.signal
      .combineWith(draftSignal)
      .map(DistributionChartState.coherenceCaption)

object DistributionChartState:

  private def exactFit(terms: MetalogTermCount): String = s"Exact fit with $terms terms"

  private def smoothed(terms: MetalogTermCount, anchors: Int): String =
    s"Smoothed with $terms terms ($anchors anchor points)"

  /** The caption pairs a loaded metalog fit with the draft it was requested for.
    * The term count comes from the fit, because the server resolves it when the
    * author named none; the anchor count comes from the draft, which is where
    * the author stated the anchors.
    *
    * {{{
    * coherenceCaption(Loaded(fit = Metalog(3)), Some(Metalog(three anchors)))
    * // Some("Exact fit with 3 terms")
    * }}}
    */
  def coherenceCaption(
    preview: LoadState[DistributionPreviewResponse],
    draft:   Option[DistributionShape]
  ): Option[String] =
    (preview, draft) match
      case (LoadState.Loaded(DistributionPreviewResponse(PreviewFit.Metalog(terms), _)),
            Some(DistributionShape.Metalog(anchors, _))) =>
        if terms == anchors.size then Some(exactFit(terms))
        else Some(smoothed(terms, anchors.size))
      case _ => None
