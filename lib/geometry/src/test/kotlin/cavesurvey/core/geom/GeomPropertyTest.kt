package cavesurvey.core.geom

import kotlin.math.abs
import kotlin.math.sqrt
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Property tests: random inputs checked against slow, obviously right answers. */
class GeomPropertyTest {
    private val r = Random(7)
    private fun p(scale: Double = 100.0) = P2(r.nextDouble(-scale, scale), r.nextDouble(-scale, scale))

    @Test
    fun segmentDistanceIsTheClosestOfManySamples() {
        repeat(2_000) {
            val a = p(); val b = if (it % 10 == 0) a else p(); val q = p()
            val (d, t) = segmentDistance(q, a, b)
            assertTrue(t in 0.0..1.0)
            var best = Double.POSITIVE_INFINITY
            for (i in 0..2000) { val s = i / 2000.0; best = minOf(best, (a + (b - a) * s).distance(q)) }
            assertTrue(d <= best + 1e-9, "said $d, a sample gave $best")
            assertTrue(best - d < a.distance(b) / 2000 + 1e-9)
        }
    }

    @Test
    fun distanceToMatchesTheFlattenedPolyline() {
        repeat(500) {
            val segs = ArrayList<Seg>()
            segs += Seg.MoveTo(p(10.0))
            repeat(r.nextInt(1, 8)) {
                segs += if (r.nextBoolean()) Seg.LineTo(p(10.0)) else Seg.CubicTo(p(10.0), p(10.0), p(10.0))
            }
            if (r.nextBoolean()) segs += Seg.Close
            val path = Path2(segs)
            val q = p(12.0)
            var best = Double.POSITIVE_INFINITY
            for (c in path.flatten(0.01)) {
                val pts = if (c.closed) c.points + c.points[0] else c.points
                for (i in 1 until pts.size) best = minOf(best, segmentDistance(q, pts[i - 1], pts[i]).first)
            }
            assertEquals(best, path.distanceTo(q, 0.01), 1e-9)
        }
    }

    @Test
    fun boundsHoldEveryFlattenedPoint() {
        assertNull(Path2.EMPTY.bounds())
        repeat(500) {
            val segs = arrayListOf<Seg>(Seg.MoveTo(p()), Seg.CubicTo(p(), p(), p()), Seg.LineTo(p()))
            val path = Path2(segs)
            val b = path.bounds()!!
            for (c in path.flatten()) for (q in c.points) assertTrue(b.inset(-1e-9).contains(q), "$q outside $b")
        }
    }

    @Test
    fun affineAfterIsDoingOneThenTheOther() {
        repeat(1_000) {
            val t1 = Affine(r.nextDouble(-2.0, 2.0), r.nextDouble(-2.0, 2.0), r.nextDouble(-2.0, 2.0), r.nextDouble(-2.0, 2.0), r.nextDouble(-9.0, 9.0), r.nextDouble(-9.0, 9.0))
            val t2 = Affine.rotate(r.nextDouble(-7.0, 7.0)).after(Affine.translate(r.nextDouble(-9.0, 9.0), 1.0))
            val q = p(10.0)
            val one = t2.after(t1).map(q); val two = t2.map(t1.map(q))
            assertEquals(two.x, one.x, 1e-9); assertEquals(two.y, one.y, 1e-9)
        }
        // A turn keeps distances.
        repeat(200) {
            val a = p(); val b = p(); val turn = Affine.rotate(r.nextDouble(-7.0, 7.0))
            assertEquals(a.distance(b), turn.map(a).distance(turn.map(b)), 1e-9)
        }
    }

    @Test
    fun measureWalksPiecesOfNoLength() {
        val m = Measure(listOf(P2(0.0, 0.0), P2(0.0, 0.0), P2(3.0, 4.0), P2(3.0, 4.0), P2(3.0, 4.0), P2(6.0, 8.0)))
        assertEquals(10.0, m.length, 1e-12)
        for (d in listOf(-1.0, 0.0, 2.5, 5.0, 7.5, 10.0, 99.0)) {
            val (at, tan) = m.posTan(d)!!
            assertEquals(1.0, sqrt(tan.x * tan.x + tan.y * tan.y), 1e-9)
            assertEquals(d.coerceIn(0.0, 10.0), sqrt(at.x * at.x + at.y * at.y), 1e-9)
        }
        assertNull(Measure(listOf(P2(1.0, 1.0), P2(1.0, 1.0))).posTan(0.0))
        assertNull(Measure(listOf(P2(1.0, 1.0))).posTan(0.0))
    }

    @Test
    fun lengthsAreRightFarFromTheOriginAndForTinySteps() {
        assertEquals(5.0, P2(3.0, 4.0).length, 0.0)
        assertEquals(5e-200, P2(3e-200, 4e-200).length, 1e-210)
        assertEquals(5e6, P2(1e9, 1e9).distance(P2(1e9 + 3e6, 1e9 + 4e6)), 1e-6)
        assertTrue(abs(P2(0.0, 0.0).normalized().length) == 0.0)
    }
}
