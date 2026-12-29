package cavesurvey.app

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** How a look sets out the screens. */
enum class Setout { CLASSIC, BIG, SIDE, MAP, RADIAL }

/**
 * One whole look of the app: its colours, its sizes and how it sets out the screens. Every
 * screen takes these from [Field], so the same code draws in any look. What each number rests
 * on is in docs/LOOKS.md.
 *
 * Sizes are in dp, which Android keeps close to 1/160 inch (0.16 mm) on any screen, so 48 dp
 * is about 7.6 mm and 64 dp about 10 mm.
 */
class Look(
    val id: String,
    val label: String,
    /** One line for the chooser. */
    val about: String,
    val layout: Setout,
    val light: Boolean = false,

    val background: Color, val surface: Color, val panel: Color, val raised: Color, val line: Color,
    val text: Color, val muted: Color, val accent: Color, val onAccent: Color,
    val good: Color, val info: Color, val warnBg: Color, val warnText: Color, val danger: Color,
    val backsight: Color, val backsightGood: Color, val backsightNote: Color,

    /** Smallest tap target. */
    val touch: Dp = 48.dp,
    /** How tall a button is drawn; its tap area is never under [touch]. */
    val button: Dp = 40.dp,
    val icon: Dp = 24.dp,
    val row: Dp = 32.dp,
    val splayRow: Dp = 28.dp,
    val corner: Dp = 10.dp,
    val buttonCorner: Dp = 8.dp,
    /** The numbers in the shot list. */
    val numbers: TextUnit = 15.sp,
    /** Every other text size, against the classic look's. */
    val textScale: Float = 1f,
    /** Whether colours can't carry a meaning, so green and red need another sign. */
    val oneHue: Boolean = false,
    /** The same look for when Android is set to dark, where it has one. */
    val dark: Look? = null,
    /** How a sketch's own ink shows on this look's page. The files and prints keep the real ink. */
    val ink: (Color) -> Color = { it },
) {
    /**
     * Shallow to deep, for colouring by depth: lighter to darker all the way, so the order still reads without
     * the hues, and the darkest end still shows on this look's page. In a one-hue look it is shades of that hue.
     */
    val depth: List<Color> get() = when { oneHue -> DEPTH_ONE_HUE; light -> DEPTH_ON_LIGHT; else -> DEPTH_ON_DARK }

    /** The colour [share] of the way down, 0 to 1. */
    fun depthAt(share: Double): Color {
        val at = share.coerceIn(0.0, 1.0) * (depth.size - 1)
        val i = at.toInt().coerceAtMost(depth.size - 2)
        return lerp(depth[i], depth[i + 1], (at - i).toFloat())
    }

    /** Buttons too big for the sketch's bars to stay one row each on a phone. */
    val bigTools: Boolean get() = button > 44.dp
}

private val DEPTH_ON_DARK = listOf(Color(0xFFFFF3B0), Color(0xFFBFE08F), Color(0xFF66BF95), Color(0xFF2C9DB0), Color(0xFF4470D6))
private val DEPTH_ON_LIGHT = listOf(Color(0xFFB97A00), Color(0xFF64801A), Color(0xFF12705C), Color(0xFF0C527F), Color(0xFF1F2682))
private val DEPTH_ONE_HUE = listOf(Color(0xFFFFDDA8), Color(0xFFFFB46E), Color(0xFFF58A40), Color(0xFFD85F20), Color(0xFFB03C10))

object Looks {
    /** The look the app had before there were others. */
    val CLASSIC = Look(
        "classic", "Classic", "Small buttons in bars along the top and bottom", Setout.CLASSIC,
        background = Color(0xFF101418), surface = Color(0xFF1A2026), panel = Color(0xFF182029),
        // Buttons: a step lighter than the panels, so a plain button still reads as a button.
        raised = Color(0xFF29323C), line = Color(0xFF222A31),
        text = Color(0xFFE8ECEF), muted = Color(0xFF9AA6B1), accent = Color(0xFFF2A33A), onAccent = Color(0xFF1A1206),
        good = Color(0xFF4CC38A), info = Color(0xFF5BA4E6), warnBg = Color(0xFF2A2116), warnText = Color(0xFFFFD9A3),
        danger = Color(0xFFE76B60),
        // Plainly red, still easy to read white text on in the dark; and a quiet slate blue, so a
        // good backsight doesn't read as a leg shot.
        backsight = Color(0xFF7A1F1F), backsightGood = Color(0xFF1E3248), backsightNote = Color(0xFFF3C4BF),
    )

    /**
     * Big buttons: for wet gloves, mud and moving about. What is used at every station is a button
     * 72 dp (11 mm) high and wider than that, and sits along the bottom edge (or the right edge sideways), with its name
     * under its picture; the last shot is in numbers you can read at arm's length.
     */
    val BIG = Look(
        "big", "Big buttons", "For gloves: large buttons at the bottom, large numbers", Setout.BIG,
        background = Color(0xFF000000), surface = Color(0xFF14191E), panel = Color(0xFF0C1014),
        raised = Color(0xFF2A343E), line = Color(0xFF36424D),
        text = Color(0xFFFFFFFF), muted = Color(0xFFBCC7D1), accent = Color(0xFFFFB020), onAccent = Color(0xFF000000),
        good = Color(0xFF5BE09C), info = Color(0xFF7CC0FF), warnBg = Color(0xFF332611), warnText = Color(0xFFFFE0B0),
        danger = Color(0xFFFF7A6E),
        backsight = Color(0xFF8C1D1D), backsightGood = Color(0xFF17395A), backsightNote = Color(0xFFFFD6D1),
        touch = 64.dp, button = 56.dp, icon = 30.dp, row = 48.dp, splayRow = 44.dp, corner = 14.dp, buttonCorner = 12.dp,
        numbers = 19.sp, textScale = 1.12f,
    )

    private val SIDE_DARK = Look(
        "side", "Side by side", "", Setout.SIDE,
        background = Color(0xFF14171A), surface = Color(0xFF1D2125), panel = Color(0xFF191D20),
        raised = Color(0xFF2C3238), line = Color(0xFF2B3136),
        text = Color(0xFFECEFF1), muted = Color(0xFFA3AEB7), accent = Color(0xFFF2A33A), onAccent = Color(0xFF1A1206),
        good = Color(0xFF4CC38A), info = Color(0xFF6DB0EC), warnBg = Color(0xFF2A2116), warnText = Color(0xFFFFD9A3),
        danger = Color(0xFFEB766B),
        backsight = Color(0xFF7A1F1F), backsightGood = Color(0xFF1E3248), backsightNote = Color(0xFFF3C4BF),
        button = 38.dp, icon = 22.dp, row = 30.dp, splayRow = 27.dp, corner = 8.dp, buttonCorner = 7.dp, numbers = 14.sp, textScale = 0.94f,
    )

    /**
     * Side by side: the shot list, the plot and the sketch next to each other wherever the
     * window has room, with a rail to switch; dark ink on paper for daylight and a desk.
     */
    val SIDE = Look(
        "side", "Side by side", "List, plot and sketch next to each other, light like paper", Setout.SIDE, light = true,
        background = Color(0xFFFBFAF6), surface = Color(0xFFFFFFFF), panel = Color(0xFFF2F0EA),
        raised = Color(0xFFE6E3DA), line = Color(0xFFD8D4C8),
        text = Color(0xFF14181B), muted = Color(0xFF525A61), accent = Color(0xFFB04A00), onAccent = Color(0xFFFFFFFF),
        good = Color(0xFF1A7A48), info = Color(0xFF1C63AD), warnBg = Color(0xFFFFEFD0), warnText = Color(0xFF6A4200),
        danger = Color(0xFFB3261E),
        backsight = Color(0xFFF6C9C4), backsightGood = Color(0xFFD9E6F4), backsightNote = Color(0xFF7A1A14),
        button = 38.dp, icon = 22.dp, row = 30.dp, splayRow = 27.dp, corner = 8.dp, buttonCorner = 7.dp, numbers = 14.sp, textScale = 0.94f,
        dark = SIDE_DARK, ink = ::onPaper,
    )

    /**
     * Night: only reds and ambers on black, so the screen dazzles least and eyes stay used to
     * the dark, with the plot filling the screen and everything else floating over it. Hue can't
     * carry a meaning here, so what green, blue and red say elsewhere is said in words, by a
     * filled or hollow dot, and by brightness.
     */
    val NIGHT = Look(
        "night", "Night", "The map fills the screen, in dim red and amber", Setout.MAP,
        background = Color(0xFF000000), surface = Color(0xFF1A0700), panel = Color(0xFF110400),
        raised = Color(0xFF331000), line = Color(0xFF3A1400),
        text = Color(0xFFFF8038), muted = Color(0xFFE0561C), accent = Color(0xFFFFB35C), onAccent = Color(0xFF1A0700),
        good = Color(0xFFFF8038), info = Color(0xFFE0561C), warnBg = Color(0xFF331000), warnText = Color(0xFFFFB35C),
        danger = Color(0xFFFFC48A),
        backsight = Color(0xFF7A2200), backsightGood = Color(0xFF260C00), backsightNote = Color(0xFFFFC48A),
        touch = 56.dp, button = 48.dp, icon = 26.dp, row = 38.dp, splayRow = 34.dp, corner = 18.dp, buttonCorner = 16.dp,
        numbers = 16.sp, textScale = 1.04f, oneHue = true, ink = ::redOnly,
    )

    /**
     * Radial: no toolbars. The list or the drawing has the whole window, with one or two small
     * round buttons in the bottom corners; a ring of eight opens from them, and picking is one
     * short move. The colours and the shot list are the classic look's.
     */
    val RADIAL = Look(
        "radial", "Radial", "No toolbars: small round buttons that open a ring", Setout.RADIAL,
        background = CLASSIC.background, surface = CLASSIC.surface, panel = CLASSIC.panel, raised = CLASSIC.raised, line = CLASSIC.line,
        text = CLASSIC.text, muted = CLASSIC.muted, accent = CLASSIC.accent, onAccent = CLASSIC.onAccent,
        good = CLASSIC.good, info = CLASSIC.info, warnBg = CLASSIC.warnBg, warnText = CLASSIC.warnText, danger = CLASSIC.danger,
        backsight = CLASSIC.backsight, backsightGood = CLASSIC.backsightGood, backsightNote = CLASSIC.backsightNote,
    )

    /** The look the app opens in until another is picked. */
    val START = RADIAL

    /** In the order the chooser shows them. */
    val all: List<Look> = listOf(RADIAL, CLASSIC, BIG, SIDE, NIGHT)

    fun of(id: String?): Look = all.firstOrNull { it.id == id } ?: START
}

/** The brightest a sketch line may be on paper: dark enough for thin lines to show (4.5 to 1 against the page). */
private const val PAPER_INK = 0.17f

/** Ink made for a dark page, as it shows on a light one: pale ink turns dark and keeps its hue. */
internal fun onPaper(c: Color): Color {
    val y = c.luminance()
    if (y <= PAPER_INK) return c
    // White and pale greys become near black; a strong colour is only darkened as far as needed.
    val max = maxOf(c.red, c.green, c.blue); val min = minOf(c.red, c.green, c.blue)
    val strength = if (max <= 0f) 0f else (max - min) / max
    val want = PAPER_INK * (0.12f + 0.88f * strength)
    // Luminance goes roughly with the 2.2nd power of the channels.
    val k = Math.pow((want / y).toDouble(), 1 / 2.2).toFloat()
    return Color(c.red * k, c.green * k, c.blue * k, c.alpha)
}

/** Any ink as red to amber of about the same brightness, with no blue at all. */
internal fun redOnly(c: Color): Color {
    val v = Math.pow(c.luminance().toDouble(), 1 / 2.2).toFloat().coerceIn(0f, 1f)
    return Color((0.45f + 0.75f * v).coerceAtMost(1f), 0.12f + 0.5f * v * v, 0f, c.alpha)
}
