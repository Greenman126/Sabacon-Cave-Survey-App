package cavesurvey.core.plot

import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class DepthBandsTest {
    @Test
    fun theHighestIsInTheFirstBandAndTheLowestInTheLast() {
        val d = DepthBands(10.0, -10.0, 4)
        assertEquals(listOf(0, 0, 1, 2, 3, 3), listOf(10.0, 5.1, 4.9, -0.1, -5.1, -10.0).map { d.of(it) })
        assertEquals(listOf(0, 3), listOf(99.0, -99.0).map { d.of(it) })
    }

    @Test
    fun deeperIsNeverAHigherBandAndEachLiesByItsMiddle() {
        val r = Random(3); val d = DepthBands(31.7, -212.4)
        val at = List(5000) { r.nextDouble(-212.4, 31.7) }.sortedDescending()
        at.zipWithNext { a, b -> assertTrue(d.of(a) <= d.of(b)) }
        for (z in at) assertTrue(kotlin.math.abs(d.middle(d.of(z)) - d.share(z)) <= 0.5 / d.count + 1e-9)
        assertEquals((0 until d.count).toList(), at.map { d.of(it) }.distinct())
    }

    @Test
    fun aLevelCaveIsOneColour() {
        val d = DepthBands(2.0, 2.0)
        assertTrue(d.level); assertEquals(d.of(2.0), d.of(1.0))
        assertTrue(DepthBands.of(Layout.EMPTY).level)
    }
}
