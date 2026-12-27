package app.views

import com.raquo.laminar.api.L.*

import scala.scalajs.js

import app.core.JsBoundary
import app.facades.{vegaEmbed, EmbedResult}
import app.state.ChartFrames

/** The frames of one chart, stacked in one grid cell. Each frame is a
  * container with class `frameCls`, hidden while it is being drawn, so the
  * drawn frame stays on screen until the next one has been drawn over it.
  *
  * A frame's container embeds the frame's specification when it mounts. When
  * the embed resolves into a mounted container, `onDrawn` receives the view
  * and the frame is reported drawn, which drops the frame before it. A frame
  * that unmounts passes its view to `onReleased` and releases it. An embed
  * that resolves into a container already unmounted is released at once, and
  * one rejected there reports no failure. Owns no state.
  *
  * {{{
  * // frames: List(ChartFrame(0, a, true), ChartFrame(1, b, false))
  * // renders a's view on screen and b's container hidden; when b's embed
  * // resolves, onDrawn(viewOfB) runs, frame 0 unmounts and onReleased(viewOfA) runs
  * }}}
  */
object ChartFramesView:

  /** The class of the cell the frames stack in, and of a frame being drawn. */
  private val FramesCls: String  = "chart-frames"
  private val PendingCls: String = "chart-frame--pending"

  /** The class that hides the frames while Vega's failure is shown. */
  val FailedCls: String = "chart-frames--failed"

  /** The failure shown when Vega cannot draw a specification. */
  private def renderFailed(reason: String): String = s"Vega render failed: $reason"

  /** The text of what a rejected embed was rejected with: its `message` where
    * it has one, else the value as text. JavaScript can reject with any
    * value, `null` and `undefined` included, so reading `message` is done
    * inside the JavaScript boundary (ADR-033). */
  private def reasonOf(err: Any): String =
    JsBoundary.orElse(s"$err") {
      val msg = err.asInstanceOf[js.Dynamic].selectDynamic("message")
      if js.isUndefined(msg) then s"$err" else msg.toString
    }

  /** @param frameCls   The class of each frame's container
    * @param options    Builds the options of one embed
    * @param onDrawn    Receives a view Vega has drawn into a mounted frame
    * @param onReleased Receives a drawn view just before it is released
    * @param onError    Receives the failure when Vega cannot draw a frame
    */
  def apply(
    frames:     ChartFrames,
    frameCls:   String,
    options:    () => js.Dynamic,
    onDrawn:    EmbedResult => Unit,
    onReleased: EmbedResult => Unit,
    onError:    String => Unit
  ): HtmlElement =
    div(
      cls := FramesCls,
      children <-- frames.frames.split(_.seq) { (seq, initial, frame) =>
        frameContainer(seq, initial.spec, frame.map(_.drawn).distinct, frames, frameCls, options, onDrawn, onReleased, onError)
      }
    )

  /** The container of the frame numbered `seq`, which draws `spec`. */
  private def frameContainer(
    seq:        Long,
    spec:       js.Dynamic,
    drawn:      Signal[Boolean],
    frames:     ChartFrames,
    frameCls:   String,
    options:    () => js.Dynamic,
    onDrawn:    EmbedResult => Unit,
    onReleased: EmbedResult => Unit,
    onError:    String => Unit
  ): HtmlElement =
    // The view Vega drew into this container, held for its release when the
    // container unmounts. Local to the container's lifecycle.
    var drawnView: js.UndefOr[EmbedResult] = js.undefined
    div(
      cls := frameCls,
      cls(PendingCls) <-- drawn.map(!_),
      onMountUnmountCallback(
        mount = ctx =>
          vegaEmbed(ctx.thisNode.ref, spec, options())
            .`then`[Unit] { (result: EmbedResult) =>
              // The embed resolves asynchronously: a container already
              // unmounted releases the late view instead of showing it.
              if ctx.thisNode.ref.isConnected then
                drawnView = result
                onDrawn(result)
                frames.drawn(seq)
              else result.finalize()
              ()
            }
            .`catch`[Unit] { (err: Any) =>
              // A container already unmounted reports no failure: its frame
              // was dropped, and the chart shows a later one.
              if ctx.thisNode.ref.isConnected then onError(renderFailed(reasonOf(err)))
              ()
            }
          (),
        unmount = _ =>
          drawnView.foreach { result =>
            onReleased(result)
            result.finalize()
          }
          drawnView = js.undefined
      )
    )
