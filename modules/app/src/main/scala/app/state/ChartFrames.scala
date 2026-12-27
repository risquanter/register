package app.state

import com.raquo.laminar.api.L.*

import scala.scalajs.js

/** One specification of a chart, numbered in the order it arrived, and
  * whether Vega has finished drawing it. */
final case class ChartFrame(seq: Long, spec: js.Dynamic, drawn: Boolean)

/** The frames of one chart: at most one drawn frame, which is on screen, and
  * at most one frame being drawn over it. The state that owns the chart's
  * specification creates it, the chart view passes each specification in and
  * reports each frame Vega has drawn. */
final class ChartFrames:
  private val framesVar: Var[List[ChartFrame]] = Var(Nil)

  /** The frames, the drawn one first. */
  val frames: Signal[List[ChartFrame]] = framesVar.signal

  /** Take the chart's next specification state. */
  def receive(spec: LoadState[js.Dynamic]): Unit = framesVar.update(ChartFrames.receive(_, spec))

  /** Vega has drawn the frame numbered `seq`. */
  def drawn(seq: Long): Unit = framesVar.update(ChartFrames.settle(_, seq))

object ChartFrames:
  /** The frames after `spec`: a loaded specification becomes a frame being
    * drawn over the drawn one, and a frame still being drawn is dropped. A
    * load in flight keeps the frames. Idle and a failure clear them.
    * {{{
    * receive(List(ChartFrame(0, a, true)), Loaded(b))   // List(ChartFrame(0, a, true), ChartFrame(1, b, false))
    * receive(List(ChartFrame(0, a, true)), Loading)     // List(ChartFrame(0, a, true))
    * receive(List(ChartFrame(0, a, true)), Idle)        // Nil
    * }}}
    */
  def receive(frames: List[ChartFrame], spec: LoadState[js.Dynamic]): List[ChartFrame] =
    spec match
      case LoadState.Loaded(next)                 => frames.filter(_.drawn) :+ ChartFrame(nextSeq(frames), next, drawn = false)
      case LoadState.Loading                      => frames
      case LoadState.Idle | LoadState.Failed(_)   => Nil

  /** The frames once `seq` is drawn: that frame, marked drawn, and every
    * frame numbered after it. A number no frame holds, from a frame already
    * dropped, changes nothing.
    * {{{
    * settle(List(ChartFrame(0, a, true), ChartFrame(1, b, false)), 1)   // List(ChartFrame(1, b, true))
    * settle(List(ChartFrame(0, a, true), ChartFrame(1, b, false)), 0)   // List(ChartFrame(0, a, true), ChartFrame(1, b, false))
    * settle(List(ChartFrame(0, a, true)), 1)                            // List(ChartFrame(0, a, true))
    * }}}
    */
  def settle(frames: List[ChartFrame], seq: Long): List[ChartFrame] =
    frames.find(_.seq == seq) match
      case Some(frame) => frame.copy(drawn = true) :: frames.filter(_.seq > seq)
      case None        => frames

  /** One more than the highest number held, or 0. */
  private def nextSeq(frames: List[ChartFrame]): Long =
    frames.map(_.seq).maxOption.fold(0L)(_ + 1)
