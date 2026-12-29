package cavesurvey.app

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** That every look can be read, and that the Night look keeps to red and amber. */
class LookColourTest {
    private val looks = Looks.all + Looks.all.mapNotNull { it.dark }

    /** How much two colours differ, as web pages are measured: 1 for the same, 21 for black on white. */
    private fun contrast(a: Color, b: Color): Double {
        val x = a.compositeOver(b).luminance(); val y = b.luminance()
        return (maxOf(x, y) + 0.05) / (minOf(x, y) + 0.05)
    }

    private fun Look.grounds() = mapOf("background" to background, "surface" to surface, "panel" to panel, "raised" to raised)

    @Test
    fun wordsStandOutFromWhatTheyAreOn() {
        val low = ArrayList<String>()
        fun need(look: Look, what: String, on: String, a: Color, b: Color, least: Double) {
            val c = contrast(a, b)
            if (c < least) low += "${look.id}${if (look in Looks.all) "" else " (dark)"}: $what on $on is %.2f to 1, wanted %.1f".format(c, least)
        }
        for (l in looks) {
            for ((on, g) in l.grounds()) {
                // 7 to 1 is the stricter of the two usual limits, 4.5 to 1 the ordinary one; the red
                // look can't be both dim and that strong, so its words keep to the ordinary one.
                need(l, "text", on, l.text, g, if (l.oneHue) 4.5 else 7.0)
                need(l, "muted text", on, l.muted, g, if (l.oneHue) 4.0 else 4.5)
                need(l, "accent", on, l.accent, g, 4.0)
                need(l, "danger", on, l.danger, g, 4.0)
                need(l, "good", on, l.good, g, 3.0)
                need(l, "info", on, l.info, g, 3.0)
            }
            need(l, "words", "the accent", l.onAccent, l.accent, 4.5)
            need(l, "words", "a warning", l.warnText, l.warnBg, 4.5)
            need(l, "text", "a backsight", l.text, l.backsight, 3.0)
            need(l, "text", "a good backsight", l.text, l.backsightGood, 4.5)
            need(l, "the note", "a backsight", l.backsightNote, l.backsight, 4.5)
        }
        assertEquals("", low.joinToString("\n"))
    }

    @Test
    fun nightHasNoBlueToSpeakOf() {
        val n = Looks.NIGHT
        val all = n.grounds().values + listOf(n.text, n.muted, n.accent, n.onAccent, n.good, n.info, n.warnBg, n.warnText, n.danger, n.line, n.backsight, n.backsightGood, n.backsightNote)
        for (c in all) {
            assertTrue("$c has more blue than half its red", c.blue <= c.red * 0.55f + 0.001f)
            assertTrue("$c is not red to amber", c.red >= c.green && c.green >= c.blue)
        }
        // And a sketch's own ink, whatever colour it was drawn in.
        for (c in INKS) assertEquals("$c", 0f, n.ink(c).blue)
        assertTrue("brighter ink stays brighter", INKS.sortedBy { it.luminance() }.map { n.ink(it).luminance() }.zipWithNext().all { (a, b) -> a <= b + 1e-4 })
    }

    @Test
    fun inkForTheDarkShowsOnPaper() {
        for (c in INKS) {
            val ink = onPaper(c)
            // Faint ink stays faint, so what counts is the colour it is a faint version of.
            val full = contrast(ink.copy(alpha = 1f), Looks.SIDE.background)
            assertTrue("$c on paper is only $full to 1", full >= 4.0)
            // The same colour, only darker: which of red, green and blue is strongest stays.
            val was = listOf(c.red, c.green, c.blue); val now = listOf(ink.red, ink.green, ink.blue)
            assertEquals("$c", was.indexOf(was.max()), now.indexOf(now.max()))
            assertEquals(c.alpha, ink.alpha, 0f)
        }
        // Ink that is dark already is left as it is, and black stays black.
        assertEquals(Color(0xFF102040), onPaper(Color(0xFF102040)))
        assertEquals(Color.Black, onPaper(Color.Black))
    }

    @Test
    fun buttonsAreAsLargeAsEachLookPromises() {
        // 48 dp is Android's least; 64 dp is about 10 mm, what the studies on walking and gloves ask for.
        for (l in looks) assertTrue(l.id, l.touch >= 48.dp && l.button >= 38.dp)
        assertTrue(Looks.BIG.touch >= 64.dp && Looks.BIG.button >= 56.dp)
        assertTrue(Looks.NIGHT.touch >= 56.dp && Looks.NIGHT.button >= 48.dp)
    }

    @Test
    fun anUnknownLookIsTheOneTheAppOpensIn() {
        assertEquals(Looks.RADIAL, Looks.of(null)); assertEquals(Looks.RADIAL, Looks.of("")); assertEquals(Looks.RADIAL, Looks.of("gone"))
        for (l in Looks.all) assertEquals(l, Looks.of(l.id))
        assertEquals("ids differ", Looks.all.size, Looks.all.map { it.id }.toSet().size)
    }

    private companion object {
        /** The colours the sketch's symbols and layers use, and the corners between them. */
        val INKS = listOf(0xFFFFFFFF, 0xFFE8E0C8, 0xFFF2A33A, 0xFF5BA4E6, 0xFF4CC38A, 0xFFE5675C, 0xFFFFFF00, 0xFF00FFFF, 0xFFFF00FF,
            0xFF00FF00, 0xFF808080, 0xFF3355FF, 0x80FFFFFF, 0xFFC89060).map { Color(it) }
    }
}
