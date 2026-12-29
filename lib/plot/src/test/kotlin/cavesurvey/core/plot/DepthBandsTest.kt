package cavesurvey.core.plot

import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class DepthBandsTest {
    private fun parts(d: DepthBands, z0: Double, z1: Double) = ArrayList<Triple<Double, Double, Int>>().also { out -> d.split(z0, z1) { a, b, k -> out += Triple(a, b, k) } }

    @Test
    fun aPitchGoesThroughEveryBandInOrder() {
        val d = DepthBands(10.0, -10.0, 4)
        assertEquals(listOf(Triple(0.0, 0.25, 0), Triple(0.25, 0.5, 1), Triple(0.5, 0.75, 2), Triple(0.75, 1.0, 3)), parts(d, 10.0, -10.0))
        assertEquals(listOf(3, 2, 1, 0), parts(d, -10.0, 10.0).map { it.third })
        assertEquals(listOf(Triple(0.0, 1.0, 1)), parts(d, 1.0, 4.0))
        assertEquals(listOf(0, 0, 3, 3), listOf(10.0, 99.0, -10.0, -99.0).map { d.of(it) })
    }

    @Test
    fun thePartsOfAnyLegJoinUpAndLieInTheirBands() {
        val r = Random(3); val d = DepthBands(31.7, -212.4)
        repeat(5000) {
            val a = r.nextDouble(-212.4, 31.7); val b = r.nextDouble(-212.4, 31.7)
            val p = parts(d, a, b)
            assertEquals(0.0, p.first().first); assertEquals(1.0, p.last().second)
            p.zipWithNext { x, y -> assertEquals(x.second, y.first); assertTrue(kotlin.math.abs(x.third - y.third) == 1) }
            for ((f, t, k) in p) assertEquals(k, d.of(a + (b - a) * (f + t) / 2))
        }
    }

    @Test
    fun aLevelCaveIsOneColour() {
        val d = DepthBands(2.0, 2.0)
        assertTrue(d.level); assertEquals(1, parts(d, 2.0, 2.0).size); assertEquals(d.of(2.0), d.of(1.0))
        assertTrue(DepthBands.of(Layout.EMPTY).level)
    }
}
