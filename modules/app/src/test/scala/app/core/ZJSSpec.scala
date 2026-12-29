package app.core

import zio.test.*
import com.raquo.airstream.ownership.ManualOwner
import com.raquo.laminar.api.L.*

import app.core.ZJS.*

/** Tests for `writeChangedInto`: which events of a stream are written into a
  * `Var`. */
object ZJSSpec extends ZIOSpecDefault:

  def spec = suite("ZJS.writeChangedInto")(

    test("an event that differs from the value held is written, and an equal one is not") {
      val owner   = new ManualOwner
      val events  = new EventBus[Int]
      val target  = Var(0)
      var written = List.empty[Int]
      target.signal.changes.foreach(v => written = written :+ v)(using owner)
      events.events.writeChangedInto(target)(using owner)
      events.emit(1)
      events.emit(1)
      events.emit(2)
      events.emit(2)
      events.emit(1)
      owner.killSubscriptions()
      assertTrue(written == List(1, 2, 1), target.now() == 1)
    },

    test("an event equal to the initial value is not written") {
      val owner   = new ManualOwner
      val events  = new EventBus[Int]
      val target  = Var(0)
      var written = List.empty[Int]
      target.signal.changes.foreach(v => written = written :+ v)(using owner)
      events.events.writeChangedInto(target)(using owner)
      events.emit(0)
      owner.killSubscriptions()
      assertTrue(written.isEmpty)
    }
  )
