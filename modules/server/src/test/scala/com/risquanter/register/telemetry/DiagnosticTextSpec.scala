package com.risquanter.register.telemetry

import zio.test.*

/** The bound on diagnostic text, as a span attribute uses it: no prefix, and
  * entries the caller chose. The log line's use with a prefix is pinned through
  * `Failure.logMessage` in `FailureSpec`. */
object DiagnosticTextSpec extends ZIOSpecDefault:

  private def entries(n: Int): List[String] = List.tabulate(n)(i => s"e${i + 1}")

  def spec = suite("DiagnosticText.bounded")(
    test("names every entry when there are at most 20") {
      assertTrue(DiagnosticText.bounded("", entries(20)) == entries(20).mkString("; "))
    },
    test("names the first 20 entries and counts the rest") {
      assertTrue(DiagnosticText.bounded("", entries(25)) == entries(20).mkString("", "; ", " and 5 more"))
    },
    test("cuts an entry longer than 300 characters and marks the cut") {
      val long = "x" * 301
      assertTrue(DiagnosticText.bounded("", List(long)) == s"${"x" * 300}… (message truncated)")
    },
    test("writes nothing after the prefix for no entries") {
      assertTrue(DiagnosticText.bounded("", Nil) == "")
    }
  )
