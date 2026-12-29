package cavesurvey.core.sketch

import cavesurvey.core.geom.P2
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class SplayWallsTest {
    /** Splays from [s] square to both sides of a passage running along +x, [half] to each wall, with one up, one down and one ahead. */
    private fun fan(s: P2, half: Double) = listOf(P2(0.0, half), P2(0.0, -half), P2(0.05, 0.02), P2(-0.1, 0.1), P2(3.0, 0.1)).map { s to s + it }

    @Test
    fun aStraightPassageHasAWallOnEachSide() {
        val st = List(5) { P2(it * 5.0, 0.0) }
        val walls = SplayWalls.of(st.zipWithNext(), st.flatMap { fan(it, 1.5) })
        assertEquals(2, walls.size)
        for (w in walls) { assertTrue(w.all { abs(abs(it.y) - 1.5) < 1e-6 }, "$w"); assertEquals(0.0, w.minOf { it.x }, 1e-9); assertEquals(20.0, w.maxOf { it.x }, 1e-9) }
        assertEquals(setOf(true, false), walls.map { it.first().y > 0 }.toSet())
    }

    @Test
    fun wherePassagesMeetTheWayIsLeftOpen() {
        // A main passage along x, and one that leaves the middle of it along +y.
        val st = List(5) { P2(it * 5.0, 0.0) }; val side = listOf(st[2], P2(10.0, 6.0), P2(10.0, 12.0))
        val turned = side.drop(1).flatMap { s -> listOf(s to s + P2(1.0, 0.0), s to s + P2(-1.0, 0.0)) }
        val walls = SplayWalls.of(st.zipWithNext() + side.zipWithNext(), st.flatMap { fan(it, 1.5) } + turned)
        fun crosses(a: P2, b: P2) = walls.any { w -> w.zipWithNext().any { (p, q) ->
            fun turn(o: P2, x: P2, y: P2) = (x.x - o.x) * (y.y - o.y) - (x.y - o.y) * (y.x - o.x)
            turn(a, b, p) * turn(a, b, q) < 0 && turn(p, q, a) * turn(p, q, b) < 0 } }
        assertTrue((st.zipWithNext() + side.zipWithNext()).none { (a, b) -> crosses(a, b) }, "no wall lies across a passage")
        assertEquals(5, walls.size, "one whole wall, the other in two parts, and two of the side passage")
        // The side passage's walls begin where the main one's wall is open.
        val own = walls.filter { w -> w.any { it.y > 8 } }
        assertEquals(2, own.size); for (w in own) assertEquals(1.5, w.minOf { it.y }, 0.01)
    }

    @Test
    fun boulderSplaysInsideTheWallAreLeftOutAndGapsAreNotGuessed() {
        val st = List(9) { P2(it * 5.0, 0.0) }
        // Nothing to the sides at the three stations in the middle.
        val splays = st.filterIndexed { i, _ -> i !in 3..5 }.flatMap { fan(it, 2.0) } + (st[1] to st[1] + P2(0.5, 0.8)) + (st[4] to st[4] + P2(0.0, 0.1))
        val walls = SplayWalls.of(st.zipWithNext(), splays)
        assertEquals(4, walls.size)
        assertTrue(walls.flatten().none { it.x > 10.1 && it.x < 29.9 }); assertTrue(walls.flatten().all { abs(it.y) > 1.9 })
    }

    @Test
    fun oneStationWithNothingIsBridged() {
        val st = List(5) { P2(it * 5.0, 0.0) }
        assertEquals(2, SplayWalls.of(st.zipWithNext(), st.filterIndexed { i, _ -> i != 2 }.flatMap { fan(it, 1.0) }).size)
    }

    @Test
    fun nothingToGoOnGivesNothing() {
        val st = List(4) { P2(it * 5.0, 0.0) }
        assertEquals(emptyList(), SplayWalls.of(st.zipWithNext(), emptyList()))
        assertEquals(emptyList(), SplayWalls.of(emptyList(), fan(P2.ZERO, 1.0)))
        assertEquals(emptyList(), SplayWalls.of(st.zipWithNext(), st.map { it to it + P2(0.0, 0.05) }), "roof and floor shots, seen from above")
        assertEquals(emptyList(), SplayWalls.of(listOf(st[0] to st[0]), listOf(st[0] to P2(Double.NaN, 1.0))))
    }

    @Test
    fun aWanderingCaveOfAnySizeIsQuickAndItsWallsFollowIt() {
        val r = Random(9); val legs = ArrayList<Pair<P2, P2>>(); val splays = ArrayList<Pair<P2, P2>>()
        val st = arrayListOf(P2.ZERO); val from = arrayListOf(0.0)
        repeat(4000) { val k = if (r.nextInt(12) == 0) r.nextInt(st.size) else st.size - 1; val a = from[k] + r.nextDouble(-0.9, 0.9)
            val p = st[k] + P2(cos(a), sin(a)) * r.nextDouble(2.0, 12.0); legs += st[k] to p; st += p; from += a }
        for (s in st) repeat(8) { val a = r.nextDouble(2 * PI); splays += s to s + P2(cos(a), sin(a)) * r.nextDouble(0.1, 2.5) }
        val t = System.nanoTime(); val walls = SplayWalls.of(legs, splays); val ms = (System.nanoTime() - t) / 1_000_000
        println("4000 legs, 32000 splays: ${walls.size} walls, ${walls.sumOf { it.size }} points, $ms ms")
        assertTrue(walls.size > 500); assertTrue(ms < 3000, "$ms ms"); assertTrue(walls.flatten().all { it.x.isFinite() && it.y.isFinite() })
        // Every point is within a splay's reach, and a little, of some leg.
        val grid = HashMap<Pair<Int, Int>, MutableList<Pair<P2, P2>>>()
        for ((a, b) in legs) for (k in 0..12) { val q = a + (b - a) * (k / 12.0); grid.getOrPut((q.x / 5).toInt() to (q.y / 5).toInt()) { ArrayList() } += a to b }
        fun far(q: P2): Double { var best = 99.0; for (i in -1..1) for (j in -1..1) for ((a, b) in grid[(q.x / 5).toInt() + i to (q.y / 5).toInt() + j].orEmpty()) {
            val d = b - a; val f = ((q - a).dot(d) / d.dot(d)).coerceIn(0.0, 1.0); best = minOf(best, q.distance(a + d * f)) }; return best }
        val off = walls.flatten().map(::far).sorted()
        println("how far from a leg: middle ${off[off.size / 2]}, 99 in 100 within ${off[off.size * 99 / 100]}, most ${off.last()}")
        assertTrue(off[off.size * 99 / 100] < 3.2)
    }
}
