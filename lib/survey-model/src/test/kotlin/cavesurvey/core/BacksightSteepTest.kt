package cavesurvey.core

import java.time.Instant
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.sqrt
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Backsights on steep legs, where a small error in pointing is many degrees of azimuth. */
class BacksightSteepTest {
    private var id = 0L
    private val info = SurveyInfo("t")
    private fun shot(from: String, to: String, d: Double, az: Double, inc: Double) =
        Shot(++id, Instant.EPOCH.plusSeconds(id), ShotKind.SHOT, from, to, d, (az + 720) % 360, inc, null, null, null, null, emptySet(), null, false)

    private fun check(inc: Double, azimuthOff: Double, up: Double = 0.0): Backsights.Check {
        val back = shot("2", "1", 10.0, 230.0 + azimuthOff, -inc + up)
        return Backsights.checks(listOf(shot("1", "2", 10.0, 50.0, inc), back), info).getValue(back.id)
    }

    @Test
    fun theSameErrorInPointingIsJudgedTheSameAtAnySlope() {
        for (inc in listOf(0.0, 30.0, -45.0, 60.0, 70.0, -74.0, 76.0, 84.0)) {
            val wide = 1 / cos(Math.toRadians(inc))
            assertTrue(check(inc, 1.9 * wide).agrees, "1.9 degrees to the side at $inc")
            assertTrue(!check(inc, 2.1 * wide).agrees, "2.1 degrees to the side at $inc")
            assertTrue(!check(inc, 0.0, up = 2.1).agrees, "2.1 degrees too high at $inc")
        }
        // On the flat that is the azimuth itself, as before.
        assertEquals(1.5, check(0.0, 1.5).azimuthOff!!, 1e-9); assertEquals(1.5, check(0.0, 1.5).sidewaysOff, 1e-9)
        assertNull(check(88.0, 40.0).azimuthOff)
    }

    /** Shots with the half degree of noise these instruments have, and shots 4 degrees off to the side (iron near the compass). */
    @Test
    fun goodBacksightsPassAndMistakesDontAtEverySlope() {
        val r = Random(5)
        fun bell() = 0.5 * sqrt(-2 * ln(1 - r.nextDouble())) * cos(2 * PI * r.nextDouble())
        val runs = 1000
        for (inc in listOf(0.0, 40.0, 55.0, 65.0, 74.0, 77.0, 82.0)) {
            val wide = 1 / cos(Math.toRadians(inc))
            var red = 0; var missed = 0
            repeat(runs) {
                // The foresight and the backsight each have noise, so the difference has both.
                if (!check(inc + bell(), (bell() + bell()) * wide, bell()).agrees) red++
                if (check(inc + bell(), (4 + bell() + bell()) * wide, bell()).agrees) missed++
            }
            assertTrue(red < runs * 0.03, "at $inc, $red of $runs good backsights were marked red")
            assertTrue(missed < runs * 0.03, "at $inc, $missed of $runs bad ones were let through")
        }
    }

    @Test
    fun aSteepBacksightIsNamedAsOne() {
        // 4 degrees of azimuth on a 70 degree pitch is 1.4 degrees of pointing: a backsight, not a new leg.
        val pitch = shot("1", "2", 12.0, 100.0, -70.0)
        assertNotNull(Backsights.reversedLeg(listOf(pitch), info, "2", listOf(Triple(12.05, 284.0, 70.3))))
        assertNull(Backsights.reversedLeg(listOf(pitch), info, "2", listOf(Triple(12.05, 290.0, 70.3))))
        // On the flat the same 4 degrees is another direction.
        val flat = shot("1", "2", 12.0, 100.0, 0.0)
        assertNull(Backsights.reversedLeg(listOf(flat), info, "2", listOf(Triple(12.05, 284.0, 0.3))))
    }
}
