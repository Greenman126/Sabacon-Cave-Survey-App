package cavesurvey.app

import androidx.compose.ui.geometry.Offset
import cavesurvey.core.sketch.LineItem
import cavesurvey.core.sketch.PointItem
import cavesurvey.core.sketch.Slot
import cavesurvey.core.sketch.SymbolKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

enum class Tool { FINGER, PEN, MOUSE }

/** What touches the screen: sends real pointer events of each kind, in dp of the sketch's window. */
interface Hand {
    /** Puts [tool] down at ([x], [y]). [side] holds the pen's side button, or presses the mouse's right one instead of the left. */
    fun down(tool: Tool, x: Float, y: Float, side: Boolean = false)
    fun move(x: Float, y: Float)
    fun up()
    /** Two fingers together: put down at the first pair, moved to the second, lifted. */
    fun pinch(from: Pair<Offset, Offset>, to: Pair<Offset, Offset>)
    /** Lets time pass with nothing moving. */
    fun rest(ms: Long)
    /** Waits for the app to be done with it. */
    fun settle()
}

/** The Radial sketch used with a finger, a pen and a mouse, through the screen's own touch handling. */
class RingWalk(private val hand: Hand, private val w: Float, private val h: Float, private val ui: SketchUi, private val session: SketchSession) {
    private val left = 36f to h - 36f
    private val right = w - 36f to h - 36f
    /** A line that never joins the last one, so each stroke is an item of its own. */
    private val LINE = Slot(SymbolKind.LINE, "u:user")
    private val items get() = session.items
    private fun lines() = items.count { it is LineItem }

    private fun tap(tool: Tool, x: Float, y: Float, side: Boolean = false) {
        hand.down(tool, x, y, side); hand.move(x + 1.5f, y - 1f); hand.up(); hand.settle()
    }
    private fun line(tool: Tool, x0: Float, y0: Float, x1: Float, y1: Float, rest: Long = 0, side: Boolean = false) {
        hand.down(tool, x0, y0, side)
        if (rest > 0) hand.rest(rest)
        for (k in 1..12) hand.move(x0 + (x1 - x0) * k / 12, y0 + (y1 - y0) * k / 12)
        hand.up(); hand.settle()
    }
    private fun waitFor(what: String, done: () -> Boolean) {
        val until = System.currentTimeMillis() + 5_000
        while (!done() && System.currentTimeMillis() < until) { hand.settle(); Thread.sleep(5) }
        assertTrue(what, done())
    }
    private fun drew(what: String, n: Int) {
        val until = System.currentTimeMillis() + 5_000
        while (items.size != n && System.currentTimeMillis() < until) { hand.settle(); Thread.sleep(5) }
        assertEquals("$what, last drawn ${items.takeLast(2).joinToString { i -> (i as? LineItem)?.nodes?.let { l -> listOf(l.first(), l.last()).map { ui.canvasView!!.toScreen(it.p) / density } }.toString() }}", n, items.size)
    }
    /** What is drawn is saved on another thread and shows a moment later, so this waits before it looks. */
    private fun nothingDrawn(what: String, n: Int) {
        val until = System.currentTimeMillis() + 300
        while (System.currentTimeMillis() < until) { hand.settle(); Thread.sleep(5) }
        assertEquals("$what drew something: ${items.drop(n)}", n, items.size)
    }
    private fun outer(ring: String) = when (ring) { "tools" -> listOf(15, 1, 3, 5); "symbols" -> listOf(11, 13, 15, 1); else -> emptyList() }.map { Spot(it, out = true) }
    private fun middle(ring: String, x: Float, y: Float) = RingShape.middle(x, y, w, h, Spot.AROUND + outer(ring))
    private fun onRing(ring: String, from: Pair<Float, Float>, s: Spot) = middle(ring, from.first, from.second).let { m -> RingShape.place(s).let { m.x + it.x to m.y + it.y } }
    private fun fresh() { ui.ring.close(); ui.mode = SketchMode.DRAW; ui.slot = LINE; ui.row = 0; ui.panel = null
        // Survex may have asked whether to reshape the drawing: that banner is over part of it.
        if (session.pending != null) session.hold()
        hand.settle()
    }

    /**
     * Drawing comes first: a stroke that starts anywhere but on a round button is drawn, also after
     * a rest long enough for a menu to open in many apps, and one that runs across a round button too.
     */
    fun drawsWhereARingCouldOpen() {
        for (tool in Tool.entries) {
            fresh()
            val spots = listOf(w * 0.5f to h * 0.4f, 80f to h - 80f, w - 80f to h - 80f, 78f to h - 30f, w - 78f to h - 30f, 20f to h * 0.3f, w - 20f to h * 0.3f)
            for ((x, y) in spots) for (rest in listOf(0L, 700L)) {
                val n = lines()
                line(tool, x, y, w / 2 + (x - w / 2) * 0.5f + 30, y - 60, rest)
                waitFor("$tool: a line from $x, $y after $rest ms wasn't drawn") { lines() == n + 1 }
                assertNull("$tool: a ring opened while drawing", ui.ring.open)
            }
            // Across both round buttons, from one side of the window to the other.
            val n = lines()
            line(tool, w * 0.5f, h - 36, w - 4, h - 36); waitFor("$tool: across the right button") { lines() == n + 1 }
            line(tool, w * 0.5f, h - 40, 4f, h - 40); waitFor("$tool: across the left button") { lines() == n + 2 }
            assertNull(ui.ring.open)
        }
        // A symbol placed with a slow press is still placed.
        for (tool in Tool.entries) {
            fresh(); ui.slot = Slot(SymbolKind.POINT, "blocks"); hand.settle()
            val n = items.size
            hand.down(tool, w * 0.45f, h * 0.35f); hand.rest(900); hand.up(); hand.settle()
            drew("$tool: a slow tap's symbol", n + 1)
            assertNull(ui.ring.open)
        }
    }

    /** Tap the round button, tap a button: every tool, every symbol, both of them two touches away. */
    fun everyButtonAnswersATap() {
        for (tool in Tool.entries) {
            fresh(); val n = items.size
            for ((s, m) in listOf(Spot.N to SketchMode.ERASE, Spot.SE to SketchMode.EDIT, Spot.S to SketchMode.PAN, Spot.SW to SketchMode.SELECT, Spot.NE to SketchMode.DRAW)) {
                tap(tool, left.first, left.second); assertEquals("$tool: a tap opens the tools", "tools", ui.ring.open)
                onRing("tools", left, s).let { (x, y) -> tap(tool, x, y) }
                assertEquals("$tool: $m", m, ui.mode); assertNull("the ring closes", ui.ring.open)
            }
            for ((i, slot) in ui.toolbar.rows[0].withIndex()) {
                tap(tool, right.first, right.second); assertEquals("symbols", ui.ring.open)
                onRing("symbols", right, Spot.AROUND[i]).let { (x, y) -> tap(tool, x, y) }
                assertEquals("$tool: symbol $i", slot, ui.slot); assertNull(ui.ring.open)
            }
            // The middle turns the rows over and the ring stays open.
            tap(tool, right.first, right.second)
            val m = middle("symbols", right.first, right.second)
            tap(tool, m.x, m.y); assertEquals(1, ui.row); assertEquals("symbols", ui.ring.open)
            onRing("symbols", right, Spot.AROUND[3]).let { (x, y) -> tap(tool, x, y) }
            assertEquals("$tool: a symbol of row B", ui.toolbar.rows[1][3], ui.slot)
            // Weight, preset and smooth, round the outside, stay open too.
            tap(tool, right.first, right.second)
            val weight = ui.weight; onRing("symbols", right, Spot(11, out = true)).let { (x, y) -> tap(tool, x, y) }; assertEquals((weight + 1) % 3, ui.weight)
            val preset = ui.preset; onRing("symbols", right, Spot(13, out = true)).let { (x, y) -> tap(tool, x, y) }; assertEquals((preset + 1) % ui.toolbar.presets.size, ui.preset)
            assertEquals("symbols", ui.ring.open)
            // More, then back by its middle; and from the tools' middle to the symbols.
            fresh(); tap(tool, left.first, left.second); onRing("tools", left, Spot.NW).let { (x, y) -> tap(tool, x, y) }; assertEquals("more", ui.ring.open)
            middle("more", left.first, left.second).let { tap(tool, it.x, it.y) }; assertEquals("tools", ui.ring.open)
            middle("tools", left.first, left.second).let { tap(tool, it.x, it.y) }; assertEquals("symbols", ui.ring.open)
            fresh(); nothingDrawn("$tool: the ring's buttons", n)
        }
    }

    /** A flick from the round button picks without the ring, up to 15 degrees off the way meant. */
    fun aFlickPicksWithoutTheRing() {
        for (tool in Tool.entries) {
            fresh(); val n = items.size
            for (i in 0 until 8) for (off in listOf(-15, 0, 15)) {
                ui.slot = Slot(SymbolKind.POINT, "sand"); hand.settle()
                val a = Math.toRadians(45.0 * i + off); val dx = sin(a).toFloat(); val dy = -cos(a).toFloat()
                // Towards the edge of the screen there is a little over 30 dp.
                hand.down(tool, right.first, right.second)
                for (k in 1..5) { hand.move(right.first + dx * 6.4f * k, right.second + dy * 6.4f * k); assertNull("$tool: the ring opened in a flick", ui.ring.open) }
                hand.up(); hand.settle()
                assertEquals("$tool: a flick to $i, $off off", ui.toolbar.rows[0][i], ui.slot)
                assertNull(ui.ring.open)
            }
            nothingDrawn("$tool: symbol flicks", n)
            line(tool, left.first, left.second, left.first, left.second - 60); assertEquals("$tool: up erases", SketchMode.ERASE, ui.mode)
            line(tool, left.first, left.second, left.first + 45, left.second - 45); assertEquals("$tool: up and right draws", SketchMode.DRAW, ui.mode)
            nothingDrawn("$tool: tool flicks", n)
        }
    }

    /** Resting on the round button brings the ring up under the finger; slide to a button and lift. */
    fun restingThenSlidingPicks() {
        for (tool in Tool.entries) {
            fresh(); val n = items.size
            hand.down(tool, left.first, left.second); hand.rest(500); hand.settle()
            assertEquals("$tool: a rest opens the ring", "tools", ui.ring.open)
            val (x, y) = onRing("tools", left, Spot.SW)
            for (k in 1..8) hand.move(left.first + (x - left.first) * k / 8, left.second + (y - left.second) * k / 8)
            assertEquals("the button under the finger lights up", Spot.SW, ui.ring.lit)
            hand.up(); hand.settle()
            assertEquals("$tool: lifting there picks it", SketchMode.SELECT, ui.mode); assertNull(ui.ring.open)
            // Lifted off every button, it picks nothing.
            fresh(); hand.down(tool, left.first, left.second); hand.rest(500)
            hand.move(w * 0.8f, h * 0.2f); hand.up(); hand.settle()
            assertEquals(SketchMode.DRAW, ui.mode); assertNull(ui.ring.open); nothingDrawn("$tool: sliding off the ring", n)
        }
    }

    /** With a ring open, a stroke beside it closes it and is drawn; a tap beside it only closes it. */
    fun drawingPastAnOpenRingWorks() {
        for (tool in Tool.entries) {
            fresh(); val n = items.size
            tap(tool, left.first, left.second); assertEquals("tools", ui.ring.open)
            line(tool, w * 0.3f, h * 0.2f, w * 0.7f, h * 0.25f)
            assertNull("$tool: the ring closes", ui.ring.open); drew("$tool: the line past the ring", n + 1)
            ui.slot = Slot(SymbolKind.POINT, "blocks"); hand.settle()
            tap(tool, right.first, right.second); assertEquals("symbols", ui.ring.open)
            tap(tool, w * 0.5f, h * 0.25f); hand.settle()
            assertNull("$tool: a tap outside closes it", ui.ring.open); nothingDrawn("$tool: that tap", n + 1)
            tap(tool, w * 0.5f, h * 0.25f); drew("$tool: the next tap's symbol", n + 2)
            assertTrue(items.any { it is PointItem })
        }
    }

    /** The ring where the hand is: a right click, the pen's side button, two fingers. All of it stays on the screen. */
    fun theRingOpensWhereTheHandIs() {
        fresh(); val n = items.size
        for ((x, y) in listOf(w * 0.5f to h * 0.4f, 4f to 100f, w - 4 to 60f, w - 4 to h * 0.5f)) {
            for (ask in listOf<Pair<String, () -> Unit>>(
                "a right click" to { tap(Tool.MOUSE, x, y, side = true) },
                "the pen's side button" to { tap(Tool.PEN, x, y, side = true) },
                "two fingers" to { /* Clear of the Back button, which a finger on it would press. */ val a = Offset(x.coerceIn(60f, w - 40), y - 20); val b = a + Offset(0f, 40f); hand.pinch(a to b, a + Offset(1f, 1f) to b + Offset(-1f, 1f)) },
            )) {
                ask.second(); hand.settle()
                assertEquals("${ask.first} at $x, $y", "tools", ui.ring.open)
                val m = middle("tools", ui.ring.asked.x / px(), ui.ring.asked.y / px())
                for (s in Spot.AROUND + outer("tools")) RingShape.place(s).let { p ->
                    assertTrue("$s is off the screen", m.x + p.x - 24 >= 0 && m.x + p.x + 24 <= w && m.y + p.y - 24 >= 0 && m.y + p.y + 24 <= h)
                }
                // And it works there.
                RingShape.place(Spot.N).let { tap(Tool.FINGER, m.x + it.x, m.y + it.y) }
                assertEquals("${ask.first}: picking from it", SketchMode.ERASE, ui.mode); ui.mode = SketchMode.DRAW; hand.settle()
            }
        }
        nothingDrawn("asking for a ring", n)
        // What those did before, they still do: a pinch zooms, a right drag moves the page, the side button erases.
        val v = ui.canvasView!!
        hand.pinch(Offset(w * 0.4f, h * 0.4f) to Offset(w * 0.6f, h * 0.4f), Offset(w * 0.3f, h * 0.4f) to Offset(w * 0.7f, h * 0.4f)); hand.settle()
        assertTrue("a pinch zooms", ui.canvasView!!.scale > v.scale * 1.5f); assertNull(ui.ring.open)
        val p = ui.canvasView!!.pan
        if (rightDrags)         line(Tool.MOUSE, w * 0.4f, h * 0.4f, w * 0.4f + 60, h * 0.4f, side = true)
        if (rightDrags) assertTrue("a right drag moves the page: $p to ${ui.canvasView!!.pan}", abs(ui.canvasView!!.pan.x - p.x) > 40 * px())
        assertNull("a right drag isn't a right click", ui.ring.open)
        nothingDrawn("a pinch and a right drag", n)
        line(Tool.FINGER, w * 0.3f, h * 0.3f, w * 0.6f, h * 0.3f); drew("a line to erase", n + 1)
        fun points() = items.filterIsInstance<LineItem>().sumOf { it.nodes.size }
        val drawn = points()
        line(Tool.PEN, w * 0.3f - 20, h * 0.3f - 20, w * 0.3f + 20, h * 0.3f + 20, side = true)
        waitFor("the side button still erases while dragged") { points() < drawn }
        assertNull(ui.ring.open)
    }

    private fun px(): Float = density
    /** Whether a mouse's right button reaches the drawing here: on Android it does, on Compose's desktop it doesn't. */
    var rightDrags = true
    /** Pixels in a dp here. */
    var density = 1f

    fun all() {
        drawsWhereARingCouldOpen(); everyButtonAnswersATap(); aFlickPicksWithoutTheRing(); restingThenSlidingPicks(); drawingPastAnOpenRingWorks(); theRingOpensWhereTheHandIs()
    }
}
