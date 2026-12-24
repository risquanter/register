package app.chart

import zio.test.*
import io.github.iltotore.iron.autoRefine

import com.risquanter.register.domain.data.iron.{NodeId, SafeName}
import com.risquanter.register.domain.data.iron.HexColor.HexColor
import com.risquanter.register.domain.data.LECNodeCurve

/** Pure tests for `CompareColorAssigner.pairForOverlay`. Series ids are
  * suffixed with the stable SLOT label ("active"/"s1"/"s2"), not the branch
  * name, so two sides on the same branch but different trees still get
  * distinct series. */
object CompareColorAssignerSpec extends ZIOSpecDefault:

  private val leaf1 = NodeId.fromString("01HX9ABCDE0000000000000001").toOption.get
  private val leaf2 = NodeId.fromString("01HX9ABCDE0000000000000002").toOption.get

  private def curve(id: NodeId): LECNodeCurve =
    LECNodeCurve(
      id,
      name = SafeName.fromString(s"Leaf ${id.value}").toOption.get,
      curve = Vector.empty,
      quantiles = Map.empty,
      averageAnnualLoss = 0.0,
      probabilityOfNoLoss = 1.0
    )

  /** A side drawing each node's curve under the Inherent column only. */
  private def side(
    curves: Map[NodeId, LECNodeCurve],
    visible: Set[NodeId],
    palette: CardPalette,
    slotLabel: String,
    displayLabel: String = "main · Demo Tree",
    overrides: Map[CurveKey, HexColor] = Map.empty,
    matched: Set[NodeId] = Set.empty
  ) = CompareColorAssigner.OverlaySide(
    curves.view.mapValues(c => List(GridColumn.Inherent -> c)).toMap,
    visible, matched, palette, slotLabel, displayLabel, overrides)

  def spec = suite("CompareColorAssigner.pairForOverlay")(

    test("a side's matched nodes mark its own series and no other side's") {
      val paired = CompareColorAssigner.pairForOverlay(Vector(
        side(Map(leaf1 -> curve(leaf1), leaf2 -> curve(leaf2)), Set(leaf1, leaf2), CardPalette.OrangeAqua, "active",
          matched = Set(leaf1)),
        side(Map(leaf1 -> curve(leaf1)), Set(leaf1), CardPalette.PurplePink, "s1")
      ))
      assertTrue(
        paired.filter(_.matched).map(_.seriesId) == Vector(s"${leaf1.value}@active")
      )
    },

    test("a node selected on both sides yields two entries with slot-label series ids") {
      val paired = CompareColorAssigner.pairForOverlay(Vector(
        side(Map(leaf1 -> curve(leaf1)), Set(leaf1), CardPalette.OrangeAqua, "active"),
        side(Map(leaf1 -> curve(leaf1)), Set(leaf1), CardPalette.PurplePink, "s1")
      ))
      val seriesIds = paired.map(_.seriesId)
      assertTrue(
        paired.length == 2,
        seriesIds.toSet == Set(s"${leaf1.value}@active", s"${leaf1.value}@s1")
      )
    },

    test("two sides on the SAME node but different slots still get distinct series (same-branch cross-tree)") {
      // Same node id, same palette family (as a same-branch cross-tree pair
      // would resolve before de-collision) — the slot label is what keeps the
      // two series apart, not the branch or the colour.
      val paired = CompareColorAssigner.pairForOverlay(Vector(
        side(Map(leaf1 -> curve(leaf1)), Set(leaf1), CardPalette.PurplePink, "s1"),
        side(Map(leaf1 -> curve(leaf1)), Set(leaf1), CardPalette.PurplePink, "s2")
      ))
      assertTrue(paired.map(_.seriesId).toSet == Set(s"${leaf1.value}@s1", s"${leaf1.value}@s2"))
    },

    test("cross-tree sides with disjoint nodes contribute the plain union, no pairing") {
      val paired = CompareColorAssigner.pairForOverlay(Vector(
        side(Map(leaf1 -> curve(leaf1)), Set(leaf1), CardPalette.OrangeAqua, "active"),
        side(Map(leaf2 -> curve(leaf2)), Set(leaf2), CardPalette.PurplePink, "s1")
      ))
      assertTrue(
        paired.length == 2,
        paired.map(_.seriesId).toSet == Set(s"${leaf1.value}@active", s"${leaf2.value}@s1")
      )
    },

    test("each side's shade comes from that side's own palette family") {
      val paired = CompareColorAssigner.pairForOverlay(Vector(
        side(Map(leaf1 -> curve(leaf1)), Set(leaf1), CardPalette.OrangeAqua, "active"),
        side(Map(leaf1 -> curve(leaf1)), Set(leaf1), CardPalette.PurplePink, "s1")
      ))
      val thisColor    = paired.find(_.seriesId == s"${leaf1.value}@active").get.colour
      val compareColor = paired.find(_.seriesId == s"${leaf1.value}@s1").get.colour
      assertTrue(
        PaletteData.Orange.contains(thisColor),
        PaletteData.Purple.contains(compareColor)
      )
    },

    test("three sides yield one entry per side with three distinct series ids and palettes") {
      val paired = CompareColorAssigner.pairForOverlay(Vector(
        side(Map(leaf1 -> curve(leaf1)), Set(leaf1), CardPalette.OrangeAqua, "active"),
        side(Map(leaf1 -> curve(leaf1)), Set(leaf1), CardPalette.PurplePink, "s1"),
        side(Map(leaf1 -> curve(leaf1)), Set(leaf1), CardPalette.TangerineEmerald, "s2")
      ))
      assertTrue(
        paired.length == 3,
        paired.map(_.seriesId).toSet == Set(s"${leaf1.value}@active", s"${leaf1.value}@s1", s"${leaf1.value}@s2"),
        PaletteData.Tangerine.contains(paired.find(_.seriesId == s"${leaf1.value}@s2").get.colour)
      )
    },

    test("a node missing from a side's curves contributes only the sides it exists on") {
      val paired = CompareColorAssigner.pairForOverlay(Vector(
        side(Map(leaf1 -> curve(leaf1)), Set(leaf1), CardPalette.OrangeAqua, "active"),
        side(Map.empty, Set(leaf1), CardPalette.PurplePink, "s1")
      ))
      assertTrue(
        paired.length == 1,
        paired.head.seriesId == s"${leaf1.value}@active"
      )
    },

    test("each side contributes only its own selection (independent visible sets)") {
      val paired = CompareColorAssigner.pairForOverlay(Vector(
        side(Map(leaf1 -> curve(leaf1), leaf2 -> curve(leaf2)), Set(leaf1), CardPalette.OrangeAqua, "active"),
        side(Map(leaf1 -> curve(leaf1), leaf2 -> curve(leaf2)), Set(leaf2), CardPalette.PurplePink, "s1")
      ))
      assertTrue(
        paired.map(_.seriesId).toSet == Set(s"${leaf1.value}@active", s"${leaf2.value}@s1")
      )
    },

    test("a node not in a side's visible set is excluded even if present in both curve maps") {
      val paired = CompareColorAssigner.pairForOverlay(Vector(
        side(Map(leaf1 -> curve(leaf1), leaf2 -> curve(leaf2)), Set(leaf1), CardPalette.OrangeAqua, "active"),
        side(Map(leaf1 -> curve(leaf1), leaf2 -> curve(leaf2)), Set(leaf1), CardPalette.PurplePink, "s1")
      ))
      assertTrue(paired.forall(_.curve.id == leaf1))
    },

    test("the same node always gets the same shade across repeated calls (deterministic)") {
      def run() = CompareColorAssigner.pairForOverlay(Vector(
        side(Map(leaf1 -> curve(leaf1)), Set(leaf1), CardPalette.OrangeAqua, "active")
      ))
      assertTrue(run().head.colour == run().head.colour)
    },

    test("the legend shows the node name and column over the side's display label (two lines)") {
      val paired = CompareColorAssigner.pairForOverlay(Vector(
        side(Map(leaf1 -> curve(leaf1)), Set(leaf1), CardPalette.OrangeAqua, "active", displayLabel = "main · Tree A (active)"),
        side(Map(leaf1 -> curve(leaf1)), Set(leaf1), CardPalette.PurplePink, "s1", displayLabel = "alpha · Tree A")
      ))
      assertTrue(
        paired.forall(_.label == s"Leaf ${leaf1.value} (Inherent)"),
        paired.map(_.origin).toSet == Set(Some("main · Tree A (active)"), Some("alpha · Tree A")),
        paired.flatMap(_.origin).count(_.contains("(active)")) == 1
      )
    },

    test("an explicit colour pick wins over the side's family shade") {
      val picked = PaletteData.Orange.head
      val paired = CompareColorAssigner.pairForOverlay(Vector(
        side(Map(leaf1 -> curve(leaf1)), Set(leaf1), CardPalette.PurplePink, "s1",
          overrides = Map(CurveKey(leaf1, GridColumn.Inherent) -> picked))
      ))
      assertTrue(paired.head.colour == picked)
    },

    test("a node's curves under two columns on one side are two series in two shades of the side's palette, the user column's marked") {
      val inherent  = curve(leaf1)
      val mitigated = curve(leaf1).copy(averageAnnualLoss = 1.0)
      val columnA   = GridColumn.User(UserColumn.A)
      val paired = CompareColorAssigner.pairForOverlay(Vector(
        CompareColorAssigner.OverlaySide(
          Map(leaf1 -> List(GridColumn.Inherent -> inherent, columnA -> mitigated)),
          Set(leaf1), Set.empty, CardPalette.PurplePink, "s1", "main · Demo Tree", Map.empty)
      ))
      assertTrue(
        paired.map(_.seriesId).toSet == Set(s"${leaf1.value}@s1", s"${leaf1.value}~A@s1"),
        paired.map(_.column) == Vector(GridColumn.Inherent, columnA),
        paired.map(_.colour) == Vector(
          ColorAssigner.shade(CardPalette.PurplePink,CurveKey(leaf1, GridColumn.Inherent)),
          ColorAssigner.shade(CardPalette.PurplePink,CurveKey(leaf1, columnA))
        ),
        paired.map(_.colour).distinct.size == 2,
        paired.find(_.column == columnA).get.label == s"Leaf ${leaf1.value} (A)"
      )
    },

    test("a non-overridden node on the same side keeps its family shade") {
      val picked = PaletteData.Orange.head
      val paired = CompareColorAssigner.pairForOverlay(Vector(
        side(Map(leaf1 -> curve(leaf1), leaf2 -> curve(leaf2)), Set(leaf1, leaf2), CardPalette.PurplePink, "s1",
          overrides = Map(CurveKey(leaf1, GridColumn.Inherent) -> picked))
      ))
      val overridden    = paired.find(_.curve.id == leaf1).get.colour
      val nonOverridden = paired.find(_.curve.id == leaf2).get.colour
      assertTrue(
        overridden == picked,
        PaletteData.Purple.contains(nonOverridden)
      )
    }
  )
