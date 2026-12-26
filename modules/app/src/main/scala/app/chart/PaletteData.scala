package app.chart

import io.github.iltotore.iron.*
import io.github.iltotore.iron.constraint.string.Match

import com.risquanter.register.domain.data.iron.HexColor.HexColor

/** A card's colours: the family of its Inherent curves, the family of its
  * Residual curves, and the families of the columns the user adds, in the
  * order of `UserColumn`. `label` is the hover text of the palette's picker
  * cell.
  *
  * `mitigated` is the family of a user column's leaf curve while a mitigation
  * is on at its leaf: the cool family none of the palette's eight columns
  * uses, chosen by this project.
  *
  * No palette names a family twice, its mitigated family included. Across
  * palettes, no family appears twice among Inherent, Residual, A and B. The
  * families of C to F, and the mitigated family, may repeat another
  * palette's.
  */
enum CardPalette(
  val label:     String,
  val inherent:  Vector[HexColor],
  val residual:  Vector[HexColor],
  val mitigated: Vector[HexColor],
  val user:      Vector[Vector[HexColor]]
):
  case OrangeAqua extends CardPalette(
    "Orange and Aqua", PaletteData.Orange, PaletteData.Aqua, PaletteData.Emerald,
    Vector(PaletteData.Lime, PaletteData.Red, PaletteData.Purple, PaletteData.Green, PaletteData.Blue, PaletteData.Pink))
  case TangerineEmerald extends CardPalette(
    "Tangerine and Emerald", PaletteData.Tangerine, PaletteData.Emerald, PaletteData.Green,
    Vector(PaletteData.Blue, PaletteData.Lemon, PaletteData.Purple, PaletteData.Pink, PaletteData.Lime, PaletteData.Aqua))
  case PurplePink extends CardPalette(
    "Purple and Pink", PaletteData.Purple, PaletteData.Pink, PaletteData.Emerald,
    Vector(PaletteData.Green, PaletteData.Yellow, PaletteData.Aqua, PaletteData.Tangerine, PaletteData.Blue, PaletteData.Red))

object CardPalette:
  /** The palette of the first Analyze card and of the Design view's tree.
    * Chosen by this project. */
  val Default: CardPalette = OrangeAqua

  /** The family `column`'s curves take. */
  def familyOf(palette: CardPalette, column: GridColumn): Vector[HexColor] = column match
    case GridColumn.Inherent   => palette.inherent
    case GridColumn.Residual   => palette.residual
    case GridColumn.User(user) => palette.user(user.ordinal)

  /** The colour that stands for the card where one colour is needed. */
  def swatch(palette: CardPalette): HexColor = PaletteData.familySwatch(palette.inherent)

/** Twelve non-neutral palette families for LEC chart curve colouring.
  *
  * Each family provides 8 hex shades in light-to-dark order. A `CardPalette`
  * names the family of each column of a card, and `ColorAssigner.shade` picks
  * the shade of each curve. All families are available in the colour picker
  * grid.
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

  /** A yellow-green. Chosen by this project. */
  val Lime: Vector[HexColor] = Vector(
    "#d9f99d", "#bef264", "#a3e635", "#84cc16",
    "#65a30d", "#4d7c0f", "#3f6212", "#2c4a0e"
  ).map(hex)

  /** A red-orange. Chosen by this project. */
  val Tangerine: Vector[HexColor] = Vector(
    "#fed7aa", "#fdba74", "#fb923c", "#f97316",
    "#ea580c", "#c2410c", "#9a3412", "#7c2d12"
  ).map(hex)

  /** Chosen by this project. */
  val Blue: Vector[HexColor] = Vector(
    "#bfdbfe", "#93c5fd", "#60a5fa", "#3b82f6",
    "#2563eb", "#1d4ed8", "#1e3a8a", "#172554"
  ).map(hex)

  /** A green-yellow. Chosen by this project. */
  val Lemon: Vector[HexColor] = Vector(
    "#fdfd96", "#f9f871", "#f4f142", "#e9e100",
    "#c9c200", "#a39d00", "#6f6b0a", "#4d4a0b"
  ).map(hex)

  /** How many of a family's shades, from the lightest, a curve can take.
    * Chosen by this project: the darker four are hard to see on the dark
    * theme. */
  val CurveShadeCount: Int = 4

  /** The shades of `family` a curve can take. */
  def curveShades(family: Vector[HexColor]): Vector[HexColor] = family.take(CurveShadeCount)

  /** All families with their stable names, in picker grid order
    * (light-to-dark per row). The hex values may change, but a name once
    * released should keep pointing at a recognisable family. */
  val namedFamilies: Vector[(String, Vector[HexColor])] = Vector(
    "green"     -> Green,
    "aqua"      -> Aqua,
    "purple"    -> Purple,
    "yellow"    -> Yellow,
    "orange"    -> Orange,
    "red"       -> Red,
    "pink"      -> Pink,
    "emerald"   -> Emerald,
    "lime"      -> Lime,
    "tangerine" -> Tangerine,
    "blue"      -> Blue,
    "lemon"     -> Lemon
  )

  /** All families in picker grid order (light-to-dark per row). */
  val allFamilies: Vector[Vector[HexColor]] = namedFamilies.map(_._2)

  /** The family a stored assignment names, if the name is (still) known. */
  def familyByName(name: String): Option[Vector[HexColor]] =
    namedFamilies.collectFirst { case (n, family) if n == name => family }

  /** The shade that stands for a whole family where one colour is needed
    * (branch-card header swatches): the mid stop, saturated enough to read
    * as the family on both light and dark surfaces. */
  def familySwatch(family: Vector[HexColor]): HexColor = family(3)
