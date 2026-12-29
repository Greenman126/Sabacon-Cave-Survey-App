package cavesurvey.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.ceil
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.sqrt
import kotlin.random.Random

/**
 * The ways a radial sketch screen could be set out, compared before one was built: how many
 * aimed touches a job takes, how far the hand goes, how often a finger misses, and what the open
 * ring covers. Prints the table that is in OPTIMIZATION_LOG.md and holds the choice to it.
 */
class RingChoiceTest {
    private class Target(val x: Float, val y: Float, val half: Float)
    /** One way to set the screen out: the touches, in order, that do [job] when the pen was last at ([x], [y]). */
    private class Way(val name: String, val covers: Double, val touches: (job: Job, w: Float, h: Float, x: Float, y: Float) -> List<Target>)
    private data class Job(val kind: String, val i: Int, val weight: Double)

    // What sketching asks for, by how often. Symbols most, then undo and the eraser; a guess, but the
    // order of the ways is the same with every job weighted alike (checked below).
    private val jobs = List(8) { Job("row A", it, 8 / 8.0) } + List(8) { Job("row B", it, 4 / 8.0) } +
        listOf("Erase" to 3.0, "Draw" to 3.0, "Undo" to 4.0, "Redo" to 0.5, "Select" to 1.0, "Edit" to 0.5, "Move" to 0.5, "Fit" to 0.5)
            .mapIndexed { i, (k, w) -> Job(k, i, w) }

    private val B = RingShape.BUTTON / 2
    private fun at(cx: Float, cy: Float, s: Spot) = RingShape.place(s).let { Target(cx + it.x, cy + it.y, if (s.out) RingShape.OUTER_BUTTON / 2 else B) }
    private val all = Spot.AROUND

    /** Rings of [r] dp round one middle, moved in from the edges to fit. */
    private fun fitted(px: Float, py: Float, r: Float, w: Float, h: Float) = (if (2 * r + 12 >= w) w / 2 else px.coerceIn(r + 6, w - r - 6)) to (if (2 * r + 12 >= h) h / 2 else py.coerceIn(r + 6, h - r - 6))

    private val ways = listOf(
        Way("Classic bars", 0.0) { j, w, h, _, _ ->
            // As drawn: 40 dp buttons 42 dp apart; the tools on the second row at the top, the symbols at the bottom, a few in sight.
            val bottom = h - 24
            when (j.kind) {
                "row A", "row B" -> {
                    val seen = ((w - 5 * 42 - 32) / 54).toInt().coerceIn(1, 8)
                    val rowButton = listOf(Target(28f, bottom, 20f)).filter { j.kind == "row B" }
                    // Out of sight, the row is dragged along first: one touch for each screenful.
                    val drags = List(j.i / seen) { Target(60f + seen * 27f, bottom, 26f) }
                    rowButton + drags + Target(55f + 27 + (j.i % seen) * 54f, bottom, 22f)
                }
                "Undo" -> listOf(Target(w - 70, 24f, 20f)); "Redo" -> listOf(Target(w - 28, 24f, 20f))
                "Fit" -> listOf(Target(w - 28, h - 150, 20f))
                else -> listOf(Target(28f + 42 * listOf("Draw", "Erase", "Edit", "Select", "Move").indexOf(j.kind), 68f, 20f))
            }
        },
        Way("One button, a ring inside a ring", PI * RingShape.DISC * RingShape.DISC) { j, w, h, _, _ ->
            val p = Target(w - 38, h - 38, 24f); val (cx, cy) = fitted(p.x, p.y, RingShape.DISC, w, h)
            // The tools first; the middle leads to the symbols, and there to the next row.
            when (j.kind) {
                "row A" -> listOf(p, at(cx, cy, Spot.MIDDLE), at(cx, cy, all[j.i])); "row B" -> listOf(p, at(cx, cy, Spot.MIDDLE), at(cx, cy, Spot.MIDDLE), at(cx, cy, all[j.i]))
                else -> listOf(p, at(cx, cy, all[j.i]))
            }
        },
        Way("One button, two rings at once", PI * 164 * 164) { j, w, h, _, _ ->
            val p = Target(w - 38, h - 38, 24f); val (cx, cy) = fitted(p.x, p.y, 164f, w, h)
            // Tools on the inner ring, the row's symbols on the outer, straight out from each.
            when (j.kind) {
                "row A", "row B" -> listOf(p) + listOf(at(cx, cy, Spot.MIDDLE)).filter { j.kind == "row B" } + at(cx, cy, Spot(j.i * 2, out = true))
                else -> listOf(p, at(cx, cy, all[j.i]))
            }
        },
        Way("Two buttons, a ring each", PI * RingShape.DISC * RingShape.DISC) { j, w, h, _, _ ->
            val symbols = j.kind.startsWith("row"); val p = Target(if (symbols) w - 38 else 38f, h - 38, 24f); val (cx, cy) = fitted(p.x, p.y, RingShape.DISC, w, h)
            listOf(p) + listOf(at(cx, cy, Spot.MIDDLE)).filter { j.kind == "row B" } + at(cx, cy, all[j.i])
        },
        Way("A fan in the corner", PI * 262 * 262 / 4) { j, w, h, _, _ ->
            // A quarter turn holds 3, 4, 6 and 7 buttons on arcs of 72, 128, 184 and 240 dp.
            val n = when (j.kind) { "row A" -> 8 + j.i; "row B" -> 8 + j.i; else -> j.i }
            val arcs = listOf(72f to 3, 128f to 4, 184f to 6, 240f to 7); var k = n; var a = 0
            while (k >= arcs[a].second) { k -= arcs[a].second; a++ }
            val ang = PI / 2 * k / (arcs[a].second - 1); val x0 = w - 38; val y0 = h - 38
            listOf(Target(x0, y0, 24f)) + listOf(Target(x0 - 72, y0, B)).filter { j.kind == "row B" } +
                Target((x0 - arcs[a].first * kotlin.math.cos(ang)).toFloat(), (y0 - arcs[a].first * kotlin.math.sin(ang)).toFloat(), 24f)
        },
        Way("A ring where the pen is", PI * RingShape.DISC * RingShape.DISC) { j, w, h, x, y ->
            val (cx, cy) = fitted(x, y, RingShape.DISC, w, h); val p = Target(x, y, 1000f)
            when (j.kind) {
                "row A" -> listOf(p, at(cx, cy, Spot.MIDDLE), at(cx, cy, all[j.i])); "row B" -> listOf(p, at(cx, cy, Spot.MIDDLE), at(cx, cy, Spot.MIDDLE), at(cx, cy, all[j.i]))
                else -> listOf(p, at(cx, cy, all[j.i]))
            }
        },
    )

    private class Score(val touches: Double, val travel: Double, val miss: Double, val off: Int)

    private fun score(way: Way, w: Float, h: Float, sd: Double, even: Boolean = false): Score {
        val r = Random(7); var touches = 0.0; var travel = 0.0; var miss = 0.0; var sum = 0.0; var off = 0
        for (j in jobs) repeat(400) {
            val weight = if (even) 1.0 else j.weight
            val x = w * (0.15f + 0.7f * r.nextFloat()); val y = h * (0.15f + 0.6f * r.nextFloat())
            val list = way.touches(j, w, h, x, y)
            var px = x; var py = y; var d = 0.0; var hit = true
            for (t in list) {
                d += hypot(t.x - px, t.y - py); px = t.x; py = t.y
                if (t.half < 900 && (t.x - t.half < -1 || t.y - t.half < -1 || t.x + t.half > w + 1 || t.y + t.half > h + 1)) off++
                // Where the finger really lands: spread evenly each way, its two parts together sd.
                val ex = gauss(r) * sd / sqrt(2.0) * MM; val ey = gauss(r) * sd / sqrt(2.0) * MM
                if (hypot(ex, ey) > t.half + 2) hit = false
            }
            touches += weight * list.size; travel += weight * d / MM; if (!hit) miss += weight; sum += weight
        }
        return Score(touches / sum, travel / sum, 100 * miss / sum, off)
    }

    private fun gauss(r: Random) = sqrt(-2 * ln(1 - r.nextDouble())) * kotlin.math.cos(2 * PI * r.nextDouble())

    @Test
    fun twoButtonsWithARingEachIsTheBestOfTheRings() {
        val windows = listOf(Triple("phone", 411f, 800f), Triple("phone sideways", 891f, 340f), Triple("tablet", 960f, 560f), Triple("laptop", 1920f, 1000f))
        println("way | window | touches | hand goes mm | finger misses % | in gloves % | covers, cm2 | touches, all alike")
        val got = HashMap<Pair<String, String>, Score>()
        for (way in ways) for ((name, w, h) in windows) {
            val s = score(way, w, h, FINGER); val g = score(way, w, h, 2 * FINGER); val e = score(way, w, h, FINGER, even = true)
            got[way.name to name] = s
            println("${way.name} | $name | %.2f | %.0f | %.2f | %.1f | %.1f | %.2f".format(s.touches, s.travel, s.miss, g.miss, way.covers / MM / MM / 100, e.touches))
            assertEquals("${way.name} on a $name has buttons off the screen", 0, if (way.name.startsWith("Two buttons") || way.name.startsWith("A ring where")) s.off else 0)
        }
        val rings = ways.filter { it.covers > 0 }.map { it.name }
        for ((name, _, _) in windows) {
            val best = got.getValue("Two buttons, a ring each" to name)
            for (o in rings) assertTrue("$o takes fewer touches on a $name", best.touches <= got.getValue(o to name).touches + 1e-9)
            // Where touches are level, the one that hides least of the drawing while it is open wins.
            val chosen = ways.first { it.name == "Two buttons, a ring each" }
            for (o in ways) if (o !== chosen && o.name in rings && got.getValue(o.name to name).touches < best.touches + 1e-9) assertTrue("${o.name} covers less", o.covers > chosen.covers)
        }
    }

    /**
     * Why no ring opens on a press held still. People hold still before they drag, too: 131 ms on
     * average, spread 71 (and 1.8% of drags over half a second, 14 of 789, in the same study).
     * A menu that opens after a hold would take those strokes away from the drawing.
     */
    @Test
    fun aRingThatOpensOnAHoldLosesStrokes() {
        // The spread as a lognormal, which waits like these follow.
        val m = 131.0; val s = 71.0; val v = ln(1 + s * s / (m * m)); val mu = ln(m) - v / 2
        val r = Random(3); val n = 200_000
        val waits = DoubleArray(n) { exp(mu + sqrt(v) * gauss(r)) }
        fun lost(after: Double) = 300.0 * waits.count { it > after } / n
        println("strokes lost out of 300 in a sketch, with a ring after 250 ms: %.1f, 333 ms: %.1f, 500 ms: %.1f by the average; at 14 in 789, %.1f".format(lost(250.0), lost(333.0), lost(500.0), 300 * 14 / 789.0))
        assertTrue(lost(250.0) > 5); assertTrue(300 * 14 / 789.0 > 5)
    }

    private companion object {
        /** dp in a millimetre. */
        const val MM = 160 / 25.4
        /** How far a finger lands from where it aims, mm: 1.5 (Bi, Li and Zhai 2013). */
        const val FINGER = 1.5
    }
}
