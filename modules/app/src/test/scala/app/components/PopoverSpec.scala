package app.components

import zio.test.*

import app.components.Popover.{Extent, Rect}

/** Pure tests for `Popover.placeBeside`: the side a box opens on, and that
  * it stays inside the window.
  */
object PopoverSpec extends ZIOSpecDefault:

  private val window = Extent(1000.0, 800.0)
  private val box    = Extent(240.0, 60.0)

  def spec = suite("Popover.placeBeside")(
    test("a box that fits above its trigger opens above it, at the trigger's left edge") {
      assertTrue(Popover.placeBeside(Rect(100.0, 300.0, 20.0, 20.0), box, window) == (100.0, 236.0))
    },
    test("a box with no room above its trigger opens below it") {
      assertTrue(Popover.placeBeside(Rect(100.0, 30.0, 20.0, 20.0), box, window) == (100.0, 54.0))
    },
    test("a box that fits on neither side takes the side with more room and stays inside the window") {
      val tall = Extent(240.0, 500.0)
      assertTrue(
        // 296 pixels of room above, 476 below: below, lifted to end at the window's lower edge.
        Popover.placeBeside(Rect(100.0, 300.0, 20.0, 20.0), tall, window) == (100.0, 300.0),
        // 496 pixels of room above, 276 below: above, lowered to start at the window's upper edge.
        Popover.placeBeside(Rect(100.0, 500.0, 20.0, 20.0), tall, window) == (100.0, 0.0)
      )
    },
    test("a box taller than the window starts at the window's upper edge") {
      assertTrue(Popover.placeBeside(Rect(100.0, 300.0, 20.0, 20.0), Extent(240.0, 900.0), window)._2 == 0.0)
    },
    test("a box that would pass the window's right edge is moved left, and never left of the window") {
      assertTrue(
        Popover.placeBeside(Rect(900.0, 300.0, 20.0, 20.0), box, window)._1 == 760.0,
        Popover.placeBeside(Rect(50.0, 300.0, 20.0, 20.0), Extent(1200.0, 60.0), window)._1 == 0.0
      )
    }
  )
