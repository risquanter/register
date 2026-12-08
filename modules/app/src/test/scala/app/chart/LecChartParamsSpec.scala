package app.chart

import scala.scalajs.js

import zio.test.*

/** Tests for the LEC chart-control model — the enums that are the single
  * source of truth for the Vega signals and the `ChartParams` state the
  * control panel drives. `ChartParams.applyTo` is run against a stand-in for
  * a Vega view that records the signals set on it.
  */
object LecChartParamsSpec extends ZIOSpecDefault:

  def spec = suite("LEC chart params")(

    test("ChartParams.default uses the enum defaults") {
      assertTrue(
        ChartParams.default.interpolation == Interpolation.default,
        ChartParams.default.annotations == LecAnnotation.defaults
      )
    },

    test("LecAnnotation.defaults is exactly the defaultOn cases") {
      assertTrue(
        LecAnnotation.defaults == Set(LecAnnotation.P95, LecAnnotation.AAL, LecAnnotation.NoLoss, LecAnnotation.Labels),
        LecAnnotation.values.filter(_.defaultOn).toSet == LecAnnotation.defaults
      )
    },

    test("the matches highlight is off at the start, and a toggle turns it on") {
      assertTrue(
        !LecAnnotation.Matches.defaultOn,
        !ChartParams.default.annotations.contains(LecAnnotation.Matches),
        ChartParams.default.toggle(LecAnnotation.Matches).annotations.contains(LecAnnotation.Matches)
      )
    },

    test("applyTo sets every control's signal on the view, the matches highlight among them") {
      val signals = js.Dictionary.empty[js.Any]
      val view    = js.Dynamic.literal()
      val setSignal: js.Function2[String, js.Any, js.Dynamic] = (name, value) => { signals(name) = value; view }
      val run: js.Function0[js.Dynamic]                        = () => view
      view.updateDynamic("signal")(setSignal)
      view.updateDynamic("run")(run)
      ChartParams.default.toggle(LecAnnotation.Matches).applyTo(view)
      assertTrue(
        signals(LecAnnotation.Matches.signalName).asInstanceOf[Boolean],
        signals(LecAnnotation.P90.signalName).asInstanceOf[Boolean] == false,
        LecAnnotation.values.forall(a => signals.contains(a.signalName))
      )
    },

    test("toggle adds an off annotation, then removes it (round-trip to default)") {
      val added   = ChartParams.default.toggle(LecAnnotation.P90)
      val removed = added.toggle(LecAnnotation.P90)
      assertTrue(
        !ChartParams.default.annotations.contains(LecAnnotation.P90),
        added.annotations.contains(LecAnnotation.P90),
        removed == ChartParams.default
      )
    },

    test("toggle removes an on-by-default annotation") {
      assertTrue(!ChartParams.default.toggle(LecAnnotation.P95).annotations.contains(LecAnnotation.P95))
    },

    test("toggle leaves interpolation untouched") {
      val p = ChartParams(Interpolation.Linear, LecAnnotation.defaults)
      assertTrue(p.toggle(LecAnnotation.P90).interpolation == Interpolation.Linear)
    },

    test("Interpolation.fromSignal round-trips every case; unknown falls back to default") {
      assertTrue(
        Interpolation.values.forall(i => Interpolation.fromSignal(i.signalValue) == i),
        Interpolation.fromSignal("nonsense") == Interpolation.default
      )
    },

    test("annotation signal names are unique and non-empty") {
      val names = LecAnnotation.values.map(_.signalName).toList
      assertTrue(names.distinct.size == names.size, names.forall(_.nonEmpty))
    }
  )
