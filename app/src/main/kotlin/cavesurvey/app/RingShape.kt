package cavesurvey.app

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * A place on a ring of buttons. [turn] is in sixteenths of a turn, clockwise from straight up.
 * The ring proper has eight places, at the even turns: up, up and right, right and so on. More than
 * eight ways to go are hard to tell apart without looking (docs/LOOKS.md has the studies). What
 * is wanted less often sits further out, on the odd turns, in the gaps between those eight.
 */
data class Spot(val turn: Int, val out: Boolean = false) {
    companion object {
        val MIDDLE = Spot(-1)
        /** The eight places in clock order, from straight up. */
        val AROUND = List(8) { Spot(it * 2) }
        val N = AROUND[0]; val NE = AROUND[1]; val E = AROUND[2]; val SE = AROUND[3]
        val S = AROUND[4]; val SW = AROUND[5]; val W = AROUND[6]; val NW = AROUND[7]
    }
}

/**
 * Where a ring's buttons are and which one a finger is on. All of it is in dp from the ring's
 * middle, x to the right and y down, with nothing of the screen's in it.
 */
object RingShape {
    /** Middle of the ring to the middles of its eight buttons: 78 dp puts them 60 dp apart, about 9.5 mm. */
    const val RADIUS = 78f
    /** Middle of the ring to the middles of the buttons further out. */
    const val OUTER = 134f
    /** How wide a round button is on the ring, and further out. */
    const val BUTTON = 52f
    const val OUTER_BUTTON = 48f
    /** The disc behind the eight, and the band behind the outer ones. */
    const val DISC = RADIUS + BUTTON / 2 + 6f
    const val BAND = OUTER + OUTER_BUTTON / 2 + 6f
    /** A press this far from where it began is a flick; nearer than that it is a tap. */
    const val FLICK = 24f
    /** Kept clear between a ring and the edge of the window. */
    const val EDGE = 6f

    data class At(val x: Float, val y: Float) {
        val far: Float get() = hypot(x, y)
    }

    fun place(s: Spot): At {
        if (s == Spot.MIDDLE) return At(0f, 0f)
        val a = s.turn * PI / 8
        val r = if (s.out) OUTER else RADIUS
        return At((r * sin(a)).toFloat(), (-r * cos(a)).toFloat())
    }

    /** The button of [spots] that a finger at ([x], [y]) is on, or null between them and outside. */
    fun under(x: Float, y: Float, spots: Collection<Spot>): Spot? {
        // A little beyond a button's edge still counts for it: there is nothing else there to hit.
        val best = spots.minByOrNull { place(it).let { p -> hypot(p.x - x, p.y - y) } } ?: return null
        val p = place(best)
        val reach = when { best == Spot.MIDDLE -> RADIUS - BUTTON / 2 - 4f; best.out -> OUTER_BUTTON / 2 + 5f; else -> BUTTON / 2 + 4f }
        return best.takeIf { hypot(p.x - x, p.y - y) <= reach }
    }

    /** The way a quick flick by ([dx], [dy]) went, as one of the eight places; null when it was only a tap. */
    fun flicked(dx: Float, dy: Float): Spot? {
        if (hypot(dx, dy) < FLICK) return null
        val turn = atan2(dx.toDouble(), -dy.toDouble()) / (2 * PI) * 8
        return Spot.AROUND[Math.floorMod(turn.roundToInt(), 8)]
    }

    /** How far a ring with these [spots] reaches from its middle: left, top, right and bottom. */
    fun reach(spots: Collection<Spot>): FloatArray {
        val out = floatArrayOf(DISC, DISC, DISC, DISC)
        for (s in spots) if (s.out) {
            val p = place(s); val half = OUTER_BUTTON / 2 + 6f
            out[0] = max(out[0], half - p.x); out[1] = max(out[1], half - p.y)
            out[2] = max(out[2], half + p.x); out[3] = max(out[3], half + p.y)
        }
        return out
    }

    /**
     * Where the middle of a ring asked for at ([x], [y]) goes in a window [w] by [h]: right there
     * when it fits, otherwise just as far in as keeps every button on the screen.
     */
    fun middle(x: Float, y: Float, w: Float, h: Float, spots: Collection<Spot>): At {
        val r = reach(spots)
        fun fit(v: Float, before: Float, after: Float, room: Float) =
            if (before + after + 2 * EDGE >= room) (room + before - after) / 2 else v.coerceIn(before + EDGE, room - after - EDGE)
        return At(fit(x, r[0], r[2], w), fit(y, r[1], r[3], h))
    }

    /** The outer places in use as one arc: its first turn and its last, going clockwise; null when there are none. */
    fun band(spots: Collection<Spot>): Pair<Int, Int>? {
        val turns = spots.filter { it.out }.map { Math.floorMod(it.turn, 16) }.distinct().sorted()
        if (turns.isEmpty()) return null
        // The arc starts after the widest gap.
        val i = turns.indices.maxByOrNull { k -> Math.floorMod(turns[k] - turns[(k + turns.size - 1) % turns.size] - 1, 16) }!!
        val from = turns[i]
        val to = turns[(i + turns.size - 1) % turns.size]
        return from to if (to < from) to + 16 else to
    }

    /** Whether ([x], [y]) is on the ring's own ground: the disc, or the band where there is one. */
    fun covers(x: Float, y: Float, spots: Collection<Spot>): Boolean {
        val far = hypot(x, y)
        if (far <= DISC) return true
        val (from, to) = band(spots) ?: return false
        val half = BAND - OUTER
        // Round ends past the first and last of the outer buttons.
        if (listOf(from, to).any { t -> place(Spot(t, out = true)).let { hypot(it.x - x, it.y - y) } <= half }) return true
        val turn = atan2(x.toDouble(), -y.toDouble()) / (2 * PI) * 16
        val off = (turn - (from + to) / 2.0).let { it - 16 * floor(it / 16 + 0.5) }
        return far <= BAND && abs(off) <= (to - from) / 2.0
    }
}
