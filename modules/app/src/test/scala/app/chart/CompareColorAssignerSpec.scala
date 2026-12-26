package app.chart

import zio.test.*
import io.github.iltotore.iron.autoRefine

import com.risquanter.register.domain.data.iron.{NodeId, SafeName}
import com.risquanter.register.domain.data.iron.HexColor.HexColor
import com.risquanter.register.domain.data.LECNodeCurve

/** Pure tests for `CompareColorAssigner.pairForOverlay`. Series ids are
  * suffixed with the stable SLOT label ("active"/"s1"/"s2"), not the branch
  * name, so two sides on the same branch but different trees still get
  * distinct series. Each series takes the colour its side's card gives its
  * curve. */
object CompareColorAssignerSpec extends ZIOSpecDefault:

  private val leaf1 = NodeId.fromString("01HX9ABCDE0000000000000001").toOption.get
  private val leaf2 = NodeId.fromString("01HX9ABCDE0000000000000002").toOption.get

  /** The legend's second line where a test does not look at it. */
  private val DemoLabel: String = "main · Demo Tree"

  private def curve(id: NodeId): LECNodeCurve =
    LECNodeCurve(
      id,
      name = SafeName.fromString(s"Leaf ${id.value}").toOption.get,
      curve = Vector.empty,
      quantiles = Map.empty,
      averageAnnualLoss = 0.0,
      probabilityOfNoLoss = 1.0
    )

  /** The colours a card on `palette` gives each node's Inherent curve, as
    * `LECChartState.curveColorMap` does with nothing picked. */
  private def coloursOf(palette: CardPalette, nodes: NodeId*): Map[CurveKey, HexColor] =
    ColorAssigner.assign(nodes.map(CurveKey(_, GridColumn.Inherent)).toSet, Set.empty, palette, Map.empty)

  /** A side drawing each node's curve under the Inherent column only. */
  private def side(
    curves:    Map[NodeId, LECNodeCurve],
    visible:   Set[NodeId],
    colors:    Map[CurveKey, HexColor],
    slotLabel: String
  ) = CompareColorAssigner.OverlaySide(
    curves.view.mapValues(c => List(GridColumn.Inherent -> c)).toMap,
    visible, Set.empty, colors, slotLabel, DemoLabel)

  private def colourOf(paired: Vector[ChartSeries], seriesId: String): HexColor =
    paired.find(_.seriesId == seriesId).get.colour

  def spec = suite("CompareColorAssigner.pairForOverlay")(

    test("a side's matched nodes mark its own series and no other side's") {
      val paired = CompareColorAssigner.pairForOverlay(Vector(
        CompareColorAssigner.OverlaySide(
          Map(leaf1 -> List(GridColumn.Inherent -> curve(leaf1)), leaf2 -> List(GridColumn.Inherent -> curve(leaf2))),
          Set(leaf1, leaf2), Set(leaf1), coloursOf(CardPalette.OrangeAqua, leaf1, leaf2), "active", DemoLabel),
        side(Map(leaf1 -> curve(leaf1)), Set(leaf1), coloursOf(CardPalette.PurplePink, leaf1), "s1")
      ))
      assertTrue(
        paired.filter(_.matched).map(_.seriesId) == Vector(s"${leaf1.value}@active")
      )
    },

    test("a node selected on both sides yields two entries with slot-label series ids") {
      val paired = CompareColorAssigner.pairForOverlay(Vector(
        side(Map(leaf1 -> curve(leaf1)), Set(leaf1), coloursOf(CardPalette.OrangeAqua, leaf1), "active"),
        side(Map(leaf1 -> curve(leaf1)), Set(leaf1), coloursOf(CardPalette.PurplePink, leaf1), "s1")
      ))
      val seriesIds = paired.map(_.seriesId)
      assertTrue(
        paired.length == 2,
        seriesIds.toSet == Set(s"${leaf1.value}@active", s"${leaf1.value}@s1")
      )
    },

    test("two sides on the SAME node but different slots still get distinct series (same-branch cross-tree)") {
      // Same node id and the same colours — the slot label is what keeps the
      // two series apart, not the branch or the colour.
      val paired = CompareColorAssigner.pairForOverlay(Vector(
        side(Map(leaf1 -> curve(leaf1)), Set(leaf1), coloursOf(CardPalette.PurplePink, leaf1), "s1"),
        side(Map(leaf1 -> curve(leaf1)), Set(leaf1), coloursOf(CardPalette.PurplePink, leaf1), "s2")
      ))
      assertTrue(paired.map(_.seriesId).toSet == Set(s"${leaf1.value}@s1", s"${leaf1.value}@s2"))
    },

    test("cross-tree sides with disjoint nodes contribute the plain union, no pairing") {
      val paired = CompareColorAssigner.pairForOverlay(Vector(
        side(Map(leaf1 -> curve(leaf1)), Set(leaf1), coloursOf(CardPalette.OrangeAqua, leaf1), "active"),
        side(Map(leaf2 -> curve(leaf2)), Set(leaf2), coloursOf(CardPalette.PurplePink, leaf2), "s1")
      ))
      assertTrue(
        paired.length == 2,
        paired.map(_.seriesId).toSet == Set(s"${leaf1.value}@active", s"${leaf2.value}@s1")
      )
    },

    test("each side's series takes the colour that side's map gives its curve") {
      val activeColours = coloursOf(CardPalette.OrangeAqua, leaf1)
      val s1Colours     = coloursOf(CardPalette.PurplePink, leaf1)
      val paired = CompareColorAssigner.pairForOverlay(Vector(
        side(Map(leaf1 -> curve(leaf1)), Set(leaf1), activeColours, "active"),
        side(Map(leaf1 -> curve(leaf1)), Set(leaf1), s1Colours, "s1")
      ))
      val key = CurveKey(leaf1, GridColumn.Inherent)
      assertTrue(
        colourOf(paired, s"${leaf1.value}@active") == activeColours(key),
        colourOf(paired, s"${leaf1.value}@s1") == s1Colours(key)
      )
    },

    test("three sides yield one entry per side with three distinct series ids, each in its side's colour") {
      val s2Colours = coloursOf(CardPalette.TangerineEmerald, leaf1)
      val paired = CompareColorAssigner.pairForOverlay(Vector(
        side(Map(leaf1 -> curve(leaf1)), Set(leaf1), coloursOf(CardPalette.OrangeAqua, leaf1), "active"),
        side(Map(leaf1 -> curve(leaf1)), Set(leaf1), coloursOf(CardPalette.PurplePink, leaf1), "s1"),
        side(Map(leaf1 -> curve(leaf1)), Set(leaf1), s2Colours, "s2")
      ))
      assertTrue(
        paired.length == 3,
        paired.map(_.seriesId).toSet == Set(s"${leaf1.value}@active", s"${leaf1.value}@s1", s"${leaf1.value}@s2"),
        colourOf(paired, s"${leaf1.value}@s2") == s2Colours(CurveKey(leaf1, GridColumn.Inherent))
      )
    },

    test("a node missing from a side's curves contributes only the sides it exists on") {
      val paired = CompareColorAssigner.pairForOverlay(Vector(
        side(Map(leaf1 -> curve(leaf1)), Set(leaf1), coloursOf(CardPalette.OrangeAqua, leaf1), "active"),
        side(Map.empty, Set(leaf1), coloursOf(CardPalette.PurplePink, leaf1), "s1")
      ))
      assertTrue(
        paired.length == 1,
        paired.head.seriesId == s"${leaf1.value}@active"
      )
    },

    test("a curve absent from its side's colours contributes no series") {
      val paired = CompareColorAssigner.pairForOverlay(Vector(
        side(Map(leaf1 -> curve(leaf1), leaf2 -> curve(leaf2)), Set(leaf1, leaf2), coloursOf(CardPalette.OrangeAqua, leaf1), "active")
      ))
      assertTrue(paired.map(_.seriesId) == Vector(s"${leaf1.value}@active"))
    },

    test("each side contributes only its own selection (independent visible sets)") {
      val paired = CompareColorAssigner.pairForOverlay(Vector(
        side(Map(leaf1 -> curve(leaf1), leaf2 -> curve(leaf2)), Set(leaf1), coloursOf(CardPalette.OrangeAqua, leaf1, leaf2), "active"),
        side(Map(leaf1 -> curve(leaf1), leaf2 -> curve(leaf2)), Set(leaf2), coloursOf(CardPalette.PurplePink, leaf1, leaf2), "s1")
      ))
      assertTrue(
        paired.map(_.seriesId).toSet == Set(s"${leaf1.value}@active", s"${leaf2.value}@s1")
      )
    },

    test("a node not in a side's visible set is excluded even if present in both curve maps") {
      val paired = CompareColorAssigner.pairForOverlay(Vector(
        side(Map(leaf1 -> curve(leaf1), leaf2 -> curve(leaf2)), Set(leaf1), coloursOf(CardPalette.OrangeAqua, leaf1, leaf2), "active"),
        side(Map(leaf1 -> curve(leaf1), leaf2 -> curve(leaf2)), Set(leaf1), coloursOf(CardPalette.PurplePink, leaf1, leaf2), "s1")
      ))
      assertTrue(paired.forall(_.curve.id == leaf1))
    },

    test("the same node always gets the same colour across repeated calls (deterministic)") {
      def run() = CompareColorAssigner.pairForOverlay(Vector(
        side(Map(leaf1 -> curve(leaf1)), Set(leaf1), coloursOf(CardPalette.OrangeAqua, leaf1), "active")
      ))
      assertTrue(run().head.colour == run().head.colour)
    },

    test("the legend shows the node name and column over the side's display label (two lines)") {
      val inherent = Map(leaf1 -> List(GridColumn.Inherent -> curve(leaf1)))
      val paired = CompareColorAssigner.pairForOverlay(Vector(
        CompareColorAssigner.OverlaySide(inherent, Set(leaf1), Set.empty, coloursOf(CardPalette.OrangeAqua, leaf1), "active",
          "main · Tree A (active)"),
        CompareColorAssigner.OverlaySide(inherent, Set(leaf1), Set.empty, coloursOf(CardPalette.PurplePink, leaf1), "s1",
          "alpha · Tree A")
      ))
      assertTrue(
        paired.forall(_.label == s"Leaf ${leaf1.value} (Inherent)"),
        paired.map(_.origin).toSet == Set(Some("main · Tree A (active)"), Some("alpha · Tree A")),
        paired.flatMap(_.origin).count(_.contains("(active)")) == 1
      )
    },

    test("a picked colour in the side's map is the series' colour") {
      val picked = PaletteData.Orange.head
      val paired = CompareColorAssigner.pairForOverlay(Vector(
        side(Map(leaf1 -> curve(leaf1)), Set(leaf1), Map(CurveKey(leaf1, GridColumn.Inherent) -> picked), "s1")
      ))
      assertTrue(paired.head.colour == picked)
    },

    test("a node's curves under two columns on one side are two series in the colours the side's map gives, the user column's marked") {
      val inherent  = curve(leaf1)
      val mitigated = curve(leaf1).copy(averageAnnualLoss = 1.0)
      val columnA   = GridColumn.User(UserColumn.A)
      val colours   = ColorAssigner.assign(
        Set(CurveKey(leaf1, GridColumn.Inherent), CurveKey(leaf1, columnA)), Set.empty, CardPalette.PurplePink, Map.empty)
      val paired = CompareColorAssigner.pairForOverlay(Vector(
        CompareColorAssigner.OverlaySide(
          Map(leaf1 -> List(GridColumn.Inherent -> inherent, columnA -> mitigated)),
          Set(leaf1), Set.empty, colours, "s1", DemoLabel)
      ))
      assertTrue(
        paired.map(_.seriesId).toSet == Set(s"${leaf1.value}@s1", s"${leaf1.value}~A@s1"),
        paired.map(_.column) == Vector(GridColumn.Inherent, columnA),
        paired.map(_.colour) == Vector(colours(CurveKey(leaf1, GridColumn.Inherent)), colours(CurveKey(leaf1, columnA))),
        paired.map(_.colour).distinct.size == 2,
        paired.find(_.column == columnA).get.label == s"Leaf ${leaf1.value} (A)"
      )
    },

    test("a node with no pick on the same side keeps the colour its side's map gives") {
      val picked  = PaletteData.Orange.head
      val colours = coloursOf(CardPalette.PurplePink, leaf1, leaf2).updated(CurveKey(leaf1, GridColumn.Inherent), picked)
      val paired = CompareColorAssigner.pairForOverlay(Vector(
        side(Map(leaf1 -> curve(leaf1), leaf2 -> curve(leaf2)), Set(leaf1, leaf2), colours, "s1")
      ))
      val overridden    = paired.find(_.curve.id == leaf1).get.colour
      val nonOverridden = paired.find(_.curve.id == leaf2).get.colour
      assertTrue(
        overridden == picked,
        nonOverridden == colours(CurveKey(leaf2, GridColumn.Inherent))
      )
    }
  )
