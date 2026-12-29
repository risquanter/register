package app.state

import zio.test.*
import com.raquo.airstream.ownership.ManualOwner

import scala.scalajs.js

import app.core.LocalProblem

/** Tests for how a chart's frames move: what each specification state does
  * to them, and what a drawn frame leaves on screen. */
object ChartFramesSpec extends ZIOSpecDefault:

  /** Three specifications, told apart by identity. */
  private val specA: js.Dynamic = js.Dynamic.literal("name" -> "a")
  private val specB: js.Dynamic = js.Dynamic.literal("name" -> "b")
  private val specC: js.Dynamic = js.Dynamic.literal("name" -> "c")

  private val drawnA   = ChartFrame(0, specA, drawn = true)
  private val pendingB = ChartFrame(1, specB, drawn = false)

  def spec = suite("ChartFrames")(

    test("receive, Loaded: the specification becomes a frame being drawn over the drawn one") {
      assertTrue(ChartFrames.receive(List(drawnA), LoadState.Loaded(specB)) == List(drawnA, pendingB))
    },

    test("receive, Loaded with no frame: the first frame is numbered 0 and is being drawn") {
      assertTrue(ChartFrames.receive(Nil, LoadState.Loaded(specA)) == List(ChartFrame(0, specA, drawn = false)))
    },

    test("receive, Loaded: a frame still being drawn is dropped, and the drawn one stays") {
      val after = ChartFrames.receive(List(drawnA, pendingB), LoadState.Loaded(specC))
      assertTrue(after == List(drawnA, ChartFrame(2, specC, drawn = false)))
    },

    test("receive, Loading: the frames stay") {
      assertTrue(ChartFrames.receive(List(drawnA, pendingB), LoadState.Loading) == List(drawnA, pendingB))
    },

    test("receive, Idle: the frames are cleared") {
      assertTrue(ChartFrames.receive(List(drawnA, pendingB), LoadState.Idle).isEmpty)
    },

    test("receive, Failed: the frames are cleared") {
      assertTrue(ChartFrames.receive(List(drawnA), LoadState.Failed(LocalProblem.NoActiveWorkspace)).isEmpty)
    },

    test("settle, the newest frame: that frame alone, marked drawn") {
      assertTrue(ChartFrames.settle(List(drawnA, pendingB), 1) == List(pendingB.copy(drawn = true)))
    },

    test("settle, the drawn frame reported again: the frame being drawn over it stays") {
      assertTrue(ChartFrames.settle(List(drawnA, pendingB), 0) == List(drawnA, pendingB))
    },

    test("settle, a frame reported twice: the same frames as reporting it once") {
      val once = ChartFrames.settle(List(drawnA, pendingB), 1)
      assertTrue(ChartFrames.settle(once, 1) == once)
    },

    test("settle, a number no frame holds: the frames are unchanged") {
      assertTrue(ChartFrames.settle(List(drawnA), 1) == List(drawnA))
    },

    test("the state: a specification drawn after another leaves only the later one") {
      val frames = new ChartFrames
      frames.receive(LoadState.Loaded(specA))
      frames.drawn(0)
      frames.receive(LoadState.Loaded(specB))
      frames.drawn(1)
      val owner  = new ManualOwner
      assertTrue(frames.frames.observe(using owner).now() == List(ChartFrame(1, specB, drawn = true)))
    }
  )
