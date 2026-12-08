package app.chart

import io.github.iltotore.iron.*
import io.github.iltotore.iron.constraint.string.Match

import com.risquanter.register.domain.data.iron.HexColor.HexColor

/** Eight non-neutral palette families for LEC chart curve colouring.
  *
  * Each family provides 8 hex shades in light-to-dark order (200 → 900),
  * trimmed from a Tailwind-derived 13-shade ramp.
  *
  * A card draws its curves in the shades of one family, and
  * `ColorAssigner.shade` picks the shade of each curve. All 8 families are
  * available for the colour picker grid and as a card's family.
  */
object PaletteData:

  /** Refine a `#RRGGBB` literal to `HexColor`. Safe for compile-time
    * constants. The chart package's single copy of this idiom — spec builders
    * needing fixed colours use it rather than re-deriving the refinement. */
  private[chart] def hex(s: String): HexColor =
    HexColor(s.refineUnsafe[Match["^#[0-9a-fA-F]{6}$"]])

  val Green: Vector[HexColor] = Vector(
    "#bbf7d0", "#86efac", "#4ade80", "#22c55e",
    "#16a34a", "#15803d", "#145c2f", "#0f3e21"
  ).map(hex)

  val Aqua: Vector[HexColor] = Vector(
    "#aee9f8", "#7bdaf3", "#42c9ed", "#00b3e6",
    "#0094bf", "#007299", "#005370", "#003a52"
  ).map(hex)

  val Purple: Vector[HexColor] = Vector(
    "#e5ccff", "#dab2ff", "#c27aff", "#ad46ff",
    "#9810fa", "#7b0acd", "#5a1094", "#3e0f61"
  ).map(hex)

  val Yellow: Vector[HexColor] = Vector(
    "#fef08a", "#fde047", "#facc15", "#eab308",
    "#ca8a04", "#a16207", "#73430c", "#542f0d"
  ).map(hex)

  val Orange: Vector[HexColor] = Vector(
    "#fde68a", "#fcd34d", "#fbbf24", "#f59e0b",
    "#d97706", "#b45309", "#7e370c", "#56260b"
  ).map(hex)

  val Red: Vector[HexColor] = Vector(
    "#fecaca", "#fca5a5", "#f87171", "#ef4444",
    "#da2828", "#a81a1a", "#6e1111", "#4f0c0c"
  ).map(hex)

  val Pink: Vector[HexColor] = Vector(
    "#fbcfe8", "#f9a8d4", "#f472b6", "#ec4899",
    "#db2777", "#be185d", "#8e1546", "#5b112e"
  ).map(hex)

  val Emerald: Vector[HexColor] = Vector(
    "#a7f3d0", "#6ee7b7", "#34d399", "#10b981",
    "#0e8b63", "#0b5b46", "#093f34", "#072e27"
  ).map(hex)

  /** The family a card starts with where nothing else assigns one: the first
    * card of the Analyze view, and the Design view's tree. Chosen by this
    * project. */
  val Default: Vector[HexColor] = Orange

  /** All 8 families with their stable names, in picker grid order
    * (light-to-dark per row). The names label the cells in `SlotPalettePicker`;
    * the hex values may change, but a name once released should keep pointing
    * at a recognisable family. */
  val namedFamilies: Vector[(String, Vector[HexColor])] = Vector(
    "green"   -> Green,
    "aqua"    -> Aqua,
    "purple"  -> Purple,
    "yellow"  -> Yellow,
    "orange"  -> Orange,
    "red"     -> Red,
    "pink"    -> Pink,
    "emerald" -> Emerald
  )

  /** All 8 families in picker grid order (light-to-dark per row). */
  val allFamilies: Vector[Vector[HexColor]] = namedFamilies.map(_._2)

  /** The family a stored assignment names, if the name is (still) known. */
  def familyByName(name: String): Option[Vector[HexColor]] =
    namedFamilies.collectFirst { case (n, family) if n == name => family }

  /** The shade that stands for a whole family where one colour is needed
    * (branch-card header swatches): the mid stop, saturated enough to read
    * as the family on both light and dark surfaces. */
  def familySwatch(family: Vector[HexColor]): HexColor = family(3)
