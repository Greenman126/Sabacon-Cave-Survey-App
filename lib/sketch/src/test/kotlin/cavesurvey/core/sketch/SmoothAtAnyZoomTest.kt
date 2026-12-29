package cavesurvey.core.sketch

import cavesurvey.core.geom.P2
import cavesurvey.core.geom.cubicAt
import cavesurvey.core.geom.segmentDistance
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.round
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Smoothing a stroke by limits in screen dp against the older limits in metres, on made-up hand
 * strokes where the line that was meant is known: a wandering wall, some with a sharp corner,
 * reported as a touch screen would, with a tremor and rounding.
 */
class SmoothAtAnyZoomTest {
    /** Page metres per dp: at true paper size (1:240), and zoomed out and in four times. */
    private val zooms = listOf(0.038, 0.152, 0.0095)

    private class Stroke(val meant: List<P2>, val drawn: List<P2>, val corner: P2?)

    private fun stroke(seed: Int, shake: Double): Stroke {
        val r = Random(seed)
        fun bell() = sqrt(-2 * ln(1 - r.nextDouble())) * cos(2 * PI * r.nextDouble())
        val corner = seed % 3 == 0
        val waves = List(4) { val wide = 40 * 2.0.pow(it) * r.nextDouble(0.8, 1.25); Triple(wide, r.nextDouble(0.02, 0.06) * wide, r.nextDouble(0.0, 2 * PI)) }
        val meant = (0..2000).map { it * 0.25 }.map { x ->
            P2(x, waves.sumOf { (wide, high, start) -> high * sin(2 * PI * x / wide + start) } +
                if (corner && x in 160.0..330.0) (if (x < 245) x - 160 else 330 - x) else 0.0)
        }
        val drawn = ArrayList<P2>()
        var along = 0.0; var nx = 0.0; var ny = 0.0
        val step = r.nextDouble(2.1, 5.0) // 250 to 600 dp a second, reported 120 times a second
        for (i in meant.indices) {
            if (i > 0) along += meant[i].distance(meant[i - 1])
            if (i != 0 && along < step && i != meant.size - 1) continue
            along = 0.0
            nx = nx * 0.6 + bell() * shake * 0.8; ny = ny * 0.6 + bell() * shake * 0.8
            drawn += P2(round((meant[i].x + nx) * 2) / 2, round((meant[i].y + ny) * 2) / 2)
        }
        return Stroke(meant, drawn, if (corner) meant.minBy { abs(it.x - 245) } else null)
    }

    private fun points(n: List<Node>): List<P2> = n.zipWithNext().flatMap { (a, b) ->
        if (b.c1 == null) listOf(a.p, b.p) else (0..12).map { cubicAt(a.p, b.c1!!, b.c2!!, b.p, it / 12.0) }
    }
    private fun off(p: P2, line: List<P2>) = (1 until line.size).minOf { segmentDistance(p, line[it - 1], line[it]).first }
    private fun turning(l: List<P2>): Double {
        var sum = 0.0
        for (i in 2 until l.size) {
            val a = l[i - 1] - l[i - 2]; val b = l[i] - l[i - 1]
            if (a.length > 1e-9 && b.length > 1e-9) sum += abs(atan2(a.x * b.y - a.y * b.x, a.dot(b)))
        }
        return sum * 180 / PI
    }

    private class Score(val rms: Double, val furthest: Double, val nodes: Double, val wiggle: Double)

    /** How well strokes come out, in dp, when drawn where a dp is [dp] metres. */
    private fun score(dp: Double, shake: Double, smooth: (List<P2>) -> List<Node>): Score {
        var rms = 0.0; var furthest = 0.0; var nodes = 0.0; var wiggle = 0.0
        val runs = 30
        for (seed in 0 until runs) {
            val s = stroke(seed, shake)
            val out = smooth(s.drawn.map { it * dp })
            val curve = points(out).map { it * (1 / dp) }
            val d = curve.map { off(it, s.meant) }
            rms += sqrt(d.sumOf { it * it } / d.size) / runs
            // How far the line jumps from the pen as it is lifted.
            furthest += s.drawn.maxOf { off(it, curve) } / runs
            nodes += out.size.toDouble() / runs
            wiggle += (turning(curve) - turning(s.meant)) / runs
        }
        return Score(rms, furthest, nodes, wiggle)
    }

    @Test
    fun aStrokeComesOutTheSameAtAnyZoom() {
        for (seed in 0..11) {
            val s = stroke(seed, 0.6)
            val (one, two, three) = zooms.map { dp -> StrokeFilter.apply(s.drawn.map { it * dp }, LineStyle.SMOOTH, dp = dp)!!.map { it.p * (1 / dp) } }
            assertEquals(one.size, two.size); assertEquals(one.size, three.size)
            for (i in one.indices) { assertTrue(one[i].distance(two[i]) < 1e-6); assertTrue(one[i].distance(three[i]) < 1e-6) }
        }
    }

    @Test
    fun itIsNearerToWhatWasMeantThanLimitsInMetres() {
        for (shake in listOf(0.4, 0.9)) for (dp in zooms) {
            val metres = score(dp, shake) { StrokeFilter.apply(it, LineStyle.SMOOTH)!! }
            val screen = score(dp, shake) { StrokeFilter.apply(it, LineStyle.SMOOTH, dp = dp)!! }
            val at = "shake $shake, $dp m a dp"
            assertTrue(screen.rms < metres.rms * 1.02, "$at: off by ${screen.rms} dp, was ${metres.rms}")
            // The curve may stray 1 dp from the softened stroke, and softening takes off about the shake.
            assertTrue(screen.furthest < 1.0 + shake, "$at: the line jumps ${screen.furthest} dp as the pen lifts")
            assertTrue(screen.nodes < 30, "$at: ${screen.nodes} points")
            assertTrue(abs(screen.wiggle) < 250, "$at: ${screen.wiggle}° of turning that wasn't meant")
        }
        // Zoomed out, a shaky hand's every tremor was kept; zoomed in, the line left the pen.
        val out = score(zooms[1], 0.9) { StrokeFilter.apply(it, LineStyle.SMOOTH)!! }
        assertTrue(out.nodes > 60 && out.wiggle > 1000)
        assertTrue(score(zooms[2], 0.4) { StrokeFilter.apply(it, LineStyle.SMOOTH)!! }.furthest > 4)
    }

    @Test
    fun endsAndCornersStayWhereTheyWereDrawn() {
        for (seed in 0..29) for (dp in zooms) {
            val s = stroke(seed, 0.5)
            val out = StrokeFilter.smoothDrawn(s.drawn.map { it * dp }, dp)
            assertTrue(out.first().p.distance(s.drawn.first() * dp) < 1e-9); assertTrue(out.last().p.distance(s.drawn.last() * dp) < 1e-9)
            val curve = points(out).map { it * (1 / dp) }
            s.corner?.let { c -> assertTrue(off(c, curve) < 3.0, "corner of $seed cut by ${off(c, curve)} dp") }
        }
    }

    @Test
    fun oddStrokesStillWork() {
        for (n in 2..6) for (dp in zooms) {
            val out = StrokeFilter.smoothDrawn(List(n) { P2(it * dp, (it % 2) * dp) }, dp)
            assertTrue(out.size >= 2 && out.all { it.p.x.isFinite() && it.p.y.isFinite() })
        }
        // A tap that shook, all within a dp; and a long straight line stays straight.
        assertTrue(StrokeFilter.smoothDrawn(List(20) { P2(0.001 * (it % 3), 0.001 * (it % 2)) }, 0.038).size >= 2)
        assertEquals(2, StrokeFilter.smoothDrawn(List(100) { P2(it * 0.1, it * 0.05) }, 0.038).size)
    }
}
