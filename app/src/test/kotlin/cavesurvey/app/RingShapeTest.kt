package cavesurvey.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.random.Random

/** Where a ring's buttons are, whichever window it opens in and wherever it is asked for. */
class RingShapeTest {
    private val outers = listOf(emptyList(), listOf(15, 1, 3, 5), listOf(11, 13, 15, 1), listOf(13, 15)).map { l -> l.map { Spot(it, out = true) } }
    private fun size(s: Spot) = if (s.out) RingShape.OUTER_BUTTON / 2 else RingShape.BUTTON / 2

    @Test
    fun everyButtonIsOnTheScreenWhereverTheRingIsAskedFor() {
        val r = Random(1)
        for ((_, w, h) in WINDOWS) for (out in outers) repeat(500) {
            val spots = Spot.AROUND + out + Spot.MIDDLE
            val m = RingShape.middle(r.nextFloat() * w, r.nextFloat() * h, w.toFloat(), h - 40f, spots)
            for (s in spots) { val p = RingShape.place(s); val b = size(s)
                assertTrue("$s in $w x $h", m.x + p.x - b >= 0 && m.x + p.x + b <= w && m.y + p.y - b >= 0 && m.y + p.y + b <= h - 40) }
        }
    }

    @Test
    fun aRingWithRoomOpensRightWhereItWasAskedFor() =
        assertEquals(RingShape.At(400f, 300f), RingShape.middle(400f, 300f, 960f, 600f, Spot.AROUND + outers[1]))

    @Test
    fun noTwoButtonsAreUnderOneFinger() {
        for (out in outers) { val spots = Spot.AROUND + out + Spot.MIDDLE
            for (a in spots) for (b in spots) if (a != b) {
                val p = RingShape.place(a); val q = RingShape.place(b)
                assertTrue("$a and $b", hypot(p.x - q.x, p.y - q.y) - size(a) - size(b) >= 2)
            }
            for (a in spots) RingShape.place(a).let { p ->
                assertEquals(a, RingShape.under(p.x, p.y, spots))
                // Anywhere on its picture is it, and nothing else.
                for (k in 0 until 12) assertEquals(a, RingShape.under(p.x + 0.95f * size(a) * sin(k * 0.52f), p.y + 0.95f * size(a) * cos(k * 0.52f), spots))
                assertTrue("$a has the ring's ground under it", RingShape.covers(p.x, p.y, spots))
            }
        }
        assertNull("well outside is nothing", RingShape.under(300f, 0f, Spot.AROUND))
    }

    @Test
    fun aFlickGoesToTheNearestOfTheEight() {
        for (i in 0 until 8) for (off in -22..22) { val a = Math.toRadians(45.0 * i + off)
            assertEquals("$i, $off off", Spot.AROUND[i], RingShape.flicked((40 * sin(a)).toFloat(), (-40 * cos(a)).toFloat())) }
        assertNull("a tap that shakes is no flick", RingShape.flicked(10f, -14f))
    }

    @Test
    fun theOuterArcIsTheShortWayRound() {
        assertEquals(15 to 21, RingShape.band(Spot.AROUND + outers[1])); assertEquals(11 to 17, RingShape.band(Spot.AROUND + outers[2]))
        assertNull(RingShape.band(Spot.AROUND)); assertEquals(3 to 3, RingShape.band(listOf(Spot(3, out = true))))
        val spots = Spot.AROUND + outers[2]
        assertTrue(RingShape.covers(-120f, -40f, spots)); assertTrue("nothing out on the other side", !RingShape.covers(120f, 40f, spots))
    }
}
