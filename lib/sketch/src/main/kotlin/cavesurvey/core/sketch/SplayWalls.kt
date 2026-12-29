package cavesurvey.core.sketch

import cavesurvey.core.geom.P2
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * A first guess at the walls (floor and roof on a profile) from where the splays end, to draw over.
 *
 * Each passage is walked along its legs. A splay end counts for the side it lies on, at the place along the
 * passage it reached, and only the outermost ones make the wall: a splay straight up, down or along the passage
 * says nothing of its sides. Where a side passage leaves, the wall is left open and the side passage's own walls
 * start there. Where the splays say nothing for two stations together, nothing is guessed.
 *
 * It is a drawing aid. Nothing here is part of the sketch or saved.
 */
object SplayWalls {
    /** A splay end nearer than this to the line of the legs says nothing about a wall, metres. */
    private const val LEAST = 0.2
    /** Of a station's splays on one side, those this much of the way out as the furthest are the wall. */
    private const val OUTER = 0.5
    /** Wall points closer together along the passage than this are one, the outer of them. */
    private const val TOGETHER = 0.5
    /** Legs turned more sharply than this (the cosine between one and the next) don't share walls: the sides change over. */
    private const val DOUBLES_BACK = -0.6
    private const val STEPS = 6

    /** A leg walked one way: from station [a] to station [b]. */
    private class Way(val leg: Int, val a: P2, val b: P2) {
        val length = a.distance(b)
        val dir = (b - a).normalized()
    }

    /** A wall point: [along] the passage and [off] to its side, and where that is on the page. */
    private class Mark(val along: Double, val off: Double, val at: P2, val station: Int)

    /** [legs] and [splays] as they lie on the page, each from its station. Every wall is a line of points along a smooth curve. */
    fun of(legs: List<Pair<P2, P2>>, splays: List<Pair<P2, P2>>): List<List<P2>> {
        val real = legs.filter { (a, b) -> a.distance(b) > 1e-6 }.distinctBy { (a, b) -> setOf(a, b) }
        if (real.isEmpty() || splays.isEmpty()) return emptyList()
        val ends = HashMap<P2, MutableList<P2>>()
        for ((s, e) in splays) if (e.x.isFinite() && e.y.isFinite()) ends.getOrPut(s) { ArrayList() } += e
        val near = HashMap<P2, MutableList<Int>>()
        real.forEachIndexed { i, (a, b) -> near.getOrPut(a) { ArrayList() } += i; near.getOrPut(b) { ArrayList() } += i }
        val passages = passages(real, near)

        // How wide the passage is on each side of each leg, at its two ends, for leaving side passages open.
        val wide = HashMap<Int, FloatArray>()
        val out = ArrayList<List<P2>>()
        val found = ArrayList<Pair<List<Way>, List<List<Mark>>>>()
        for (p in passages) {
            val marks = listOf(1, -1).map { side -> marks(p, side, ends, near) }
            for ((k, way) in p.withIndex()) wide[way.leg] = widths(real[way.leg], way, k, marks)
            found += p to marks
        }
        for ((p, sides) in found) for (marks in sides) for (run in runs(marks)) {
            val points = run.toMutableList()
            val curve = curve(points.map { it.at })
            // Open where another passage leaves from a station of this one.
            val mine = p.mapTo(HashSet()) { it.leg }
            val others = p.flatMap { listOf(it.a, it.b) }.distinct().flatMap { near.getValue(it) }.filter { it !in mine }.distinct()
            out += cut(curve) { q -> others.any { inside(q, real[it], wide[it]) } }
        }
        return out.filter { it.size >= 2 }
    }

    /** The legs joined into passages: at each station the two that run on most nearly straight belong together. */
    private fun passages(legs: List<Pair<P2, P2>>, near: Map<P2, List<Int>>): List<List<Way>> {
        fun away(leg: Int, from: P2): P2 = legs[leg].let { (a, b) -> if (a == from) b - a else a - b }.normalized()
        val next = HashMap<Pair<P2, Int>, Int>()
        for ((s, at) in near) {
            if (at.size < 2) continue
            val left = at.toMutableList()
            // A junction of many legs is paired off straightest first; a dozen at one place is already unheard of.
            val pairs = left.take(12).let { l -> l.indices.flatMap { i -> (i + 1 until l.size).map { j -> l[i] to l[j] } } }
                .map { (i, j) -> Triple(i, j, -away(i, s).dot(away(j, s))) }.sortedByDescending { it.third }
            for ((i, j, straight) in pairs) if (i in left && j in left && straight > if (at.size == 2) DOUBLES_BACK else 0.3) {
                next[s to i] = j; next[s to j] = i; left -= i; left -= j
            }
        }
        val used = BooleanArray(legs.size)
        val out = ArrayList<List<Way>>()
        fun walk(first: Int, from: P2): List<Way> {
            val way = ArrayList<Way>(); var at = from; var leg: Int? = first
            while (leg != null && !used[leg]) {
                used[leg] = true
                val to = legs[leg].let { (a, b) -> if (a == at) b else a }
                way += Way(leg, at, to); leg = next[to to leg]; at = to
            }
            return way
        }
        // From loose ends first, then whatever goes round and round.
        for ((s, at) in near) for (i in at) if (!used[i] && next[s to i] == null) out += walk(i, s)
        for (i in legs.indices) if (!used[i]) out += walk(i, legs[i].first)
        return out
    }

    private fun marks(p: List<Way>, side: Int, ends: Map<P2, List<P2>>, near: Map<P2, List<Int>>): List<Mark> {
        val out = ArrayList<Mark>()
        var along = 0.0
        for (k in 0..p.size) {
            val s = if (k < p.size) p[k].a else p[k - 1].b
            val before = p.getOrNull(k - 1); val after = p.getOrNull(k)
            val dir = ((before?.dir ?: P2.ZERO) + (after?.dir ?: P2.ZERO)).let { if (it.length > 0.2) it.normalized() else (after ?: before!!).dir }
            // Page y runs down, so this is to the right walking along.
            val across = P2(-dir.y, dir.x) * side.toDouble()
            val leaves = (before == null || after == null) && near.getValue(s).size > 1
            // A passage that starts at a junction leaves its walls there to the one it leaves; its own start at the mouth.
            if (!leaves) {
                val seen = ends[s].orEmpty().map { it - s }.map { v -> Mark(along + v.dot(dir).coerceIn(-(before?.length ?: 1e9), after?.length ?: 1e9), v.dot(across), s + v, k) }.filter { it.off >= LEAST }
                val most = seen.maxOfOrNull { it.off } ?: 0.0
                out += seen.filter { it.off >= most * OUTER }
            }
            if (after != null) along += after.length
        }
        // The mouth of a side passage: as wide as it is at its next station, where the other passage's wall would be.
        fun mouth(way: Way, station: P2, inward: P2, at: Double, step: Int, first: Mark?) {
            if (near.getValue(station).size < 2 || first == null) return
            val reach = min(ends[station].orEmpty().maxOfOrNull { (it - station).dot(inward) } ?: 0.0, way.length * 0.6)
            if (reach <= 0.0) return
            val across = P2(-way.dir.y, way.dir.x) * side.toDouble()
            out += Mark(at + (if (step == 0) reach else -reach), first.off, station + inward * reach + across * first.off, step)
        }
        out.sortBy { it.along }
        // A station with nothing on this side, between two that have: as far out as those two, on average, so the wall still turns with the passage.
        val by = out.groupBy { it.station }.mapValues { (_, m) -> m.maxOf { it.off } }
        var gone = 0.0
        for (k in 1 until p.size) {
            gone += p[k - 1].length
            val a = by[k - 1]; val b = by[k + 1]
            if (k in by || a == null || b == null) continue
            val dir = (p[k - 1].dir + p[k].dir).let { if (it.length > 0.2) it.normalized() else p[k].dir }
            val off = (a + b) / 2
            out += Mark(gone, off, p[k].a + P2(-dir.y, dir.x) * (side * off), k)
        }
        out.sortBy { it.along }
        val start = out.firstOrNull { it.station == 1 && p.size > 1 }; val end = out.lastOrNull { it.station == p.size - 1 && p.size > 1 }
        mouth(p.first(), p.first().a, p.first().dir, 0.0, 0, start)
        mouth(p.last(), p.last().b, p.last().dir * -1.0, along, p.size, end)
        out.sortBy { it.along }
        // One point for each place along the passage, the outermost.
        val kept = ArrayList<Mark>()
        for (m in out) {
            val last = kept.lastOrNull()
            if (last != null && m.along - last.along < TOGETHER) { if (m.off > last.off) kept[kept.size - 1] = m } else kept += m
        }
        return kept
    }

    /** A wall with nothing to go on for two stations together stops and starts again. */
    private fun runs(marks: List<Mark>): List<List<Mark>> {
        val out = ArrayList<List<Mark>>(); var now = ArrayList<Mark>()
        for (m in marks) {
            if (now.isNotEmpty() && m.station - now.last().station > 1) { out += now; now = ArrayList() }
            now += m
        }
        out += now
        return out.filter { it.size >= 2 }
    }

    /** How far the wall is on each side of [leg] at its start and end, as the leg was shot: right start, right end, left start, left end. */
    private fun widths(leg: Pair<P2, P2>, way: Way, k: Int, marks: List<List<Mark>>): FloatArray {
        fun off(side: Int, station: Int) = marks[side].filter { it.station == station }.maxOfOrNull { it.off }?.toFloat()
        fun both(side: Int): Pair<Float, Float> { val a = off(side, k); val b = off(side, k + 1); return (a ?: b ?: 0f) to (b ?: a ?: 0f) }
        val r = both(0); val l = both(1)
        return if (way.a == leg.first) floatArrayOf(r.first, r.second, l.first, l.second) else floatArrayOf(l.second, l.first, r.second, r.first)
    }

    /** Whether [q] is inside the passage round [leg]. */
    private fun inside(q: P2, leg: Pair<P2, P2>, wide: FloatArray?): Boolean {
        if (wide == null) return false
        val d = leg.second - leg.first; val length = d.length
        val v = q - leg.first; val f = v.dot(d) / (length * length)
        if (f <= 0.0 || f >= 1.0) return false
        val off = (v.x * -d.y + v.y * d.x) / length
        val k = if (off >= 0) 0 else 2
        return abs(off) < (wide[k] + (wide[k + 1] - wide[k]) * f) * 0.98
    }

    /** What is left of [line] where [gone] doesn't hold. */
    private fun cut(line: List<P2>, gone: (P2) -> Boolean): List<List<P2>> {
        val out = ArrayList<List<P2>>(); var now = ArrayList<P2>()
        for (q in line) if (gone(q)) { if (now.size > 1) out += now; now = ArrayList() } else now += q
        if (now.size > 1) out += now
        return out
    }

    /**
     * A smooth line through [p]: a Catmull-Rom curve spaced by the root of the distances, which neither loops nor
     * swings wide where points are close together.
     */
    private fun curve(p: List<P2>): List<P2> {
        val q = p.filterIndexed { i, a -> i == 0 || a.distance(p[i - 1]) > 1e-6 }
        if (q.size < 3) return q
        val out = arrayListOf(q[0])
        for (i in 0 until q.size - 1) {
            val b = q[i]; val c = q[i + 1]
            val a = q.getOrElse(i - 1) { b - (c - b) }; val d = q.getOrElse(i + 2) { c + (c - b) }
            val t1 = kotlin.math.sqrt(a.distance(b)); val t2 = t1 + kotlin.math.sqrt(b.distance(c)); val t3 = t2 + kotlin.math.sqrt(c.distance(d))
            val steps = max(STEPS, (b.distance(c) / 0.3).toInt()).coerceAtMost(60)
            for (k in 1..steps) {
                val t = t1 + (t2 - t1) * k / steps
                fun mix(x: P2, y: P2, u: Double, v: Double) = x * ((v - t) / (v - u)) + y * ((t - u) / (v - u))
                val ab = mix(a, b, 0.0, t1); val bc = mix(b, c, t1, t2); val cd = mix(c, d, t2, t3)
                out += mix(mix(ab, bc, 0.0, t2), mix(bc, cd, t1, t3), t1, t2)
            }
        }
        return out
    }
}
