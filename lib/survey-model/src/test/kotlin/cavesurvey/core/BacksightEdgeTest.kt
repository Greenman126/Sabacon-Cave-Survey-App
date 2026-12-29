package cavesurvey.core

import java.time.Instant
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Backsights, next station names and bearing averages at their edges. */
class BacksightEdgeTest {
    private var id = 0L
    private fun shot(from: String, to: String?, d: Double, az: Double, inc: Double) =
        Shot(++id, Instant.EPOCH.plusSeconds(id), ShotKind.SHOT, from, to, d, az, inc, null, null, null, null, emptySet(), null, false)
    private val info = SurveyInfo("t")

    /**
     * Older surveys: a backsight of 1 to 2 named as the next leg (2 to 3), then 2 to 3 shot for
     * real, then a good backsight of that, 3 to 2. The last must be judged against the real 2 to 3.
     */
    @Test
    fun aBacksightNamedAsTheNextLegIsNotAveragedIntoThatLeg() {
        val shots = listOf(shot("1", "2", 5.0, 90.0, 0.0), shot("2", "3", 5.0, 270.0, 0.0),
            shot("2", "3", 4.0, 0.0, 0.0), shot("3", "2", 4.0, 180.5, 0.0))
        val c = Backsights.checks(shots, info).getValue(shots.last().id)
        assertEquals("2" to "3", c.foreFrom to c.foreTo)
        assertTrue(c.agrees, "off by ${c.azimuthOff}")
    }

    /** A real leg that happens to turn straight back, then its own backsight. */
    @Test
    fun aLegThatTurnsBackHasItsOwnBacksightFound() {
        val shots = listOf(shot("1", "2", 5.0, 90.0, 0.0), shot("2", "3", 5.0, 270.5, 0.0), shot("3", "2", 5.0, 90.4, 0.0))
        val c = Backsights.checks(shots, info).getValue(shots.last().id)
        assertEquals("2" to "3", c.foreFrom to c.foreTo)
        assertTrue(c.agrees)
    }

    @Test
    fun theNextLegAfterABacksightStartsWhereTheSurveyorIs() {
        val shots = listOf(shot("1", "2", 5.0, 0.0, 0.0), shot("2", "3", 5.0, 0.0, 0.0),
            shot("3", "2", 5.0, 180.0, 0.0), shot("3", "2", 5.0, 180.1, 0.0))
        assertEquals("3" to "4", Stations.next(shots))
    }

    @Test
    fun aLegShotTwiceTheSameWayIsNotABacksight() {
        val shots = listOf(shot("1", "2", 5.0, 0.0, 0.0), shot("2", "3", 5.0, 0.0, 0.0), shot("2", "3", 5.0, 0.0, 0.0))
        assertEquals("3" to "4", Stations.next(shots))
    }

    @Test
    fun nextStationWithEverythingDeletedOrSplays() {
        assertEquals("0" to "1", Stations.next(emptyList()))
        assertEquals("0" to "1", Stations.next(listOf(shot("5", null, 1.0, 0.0, 0.0))))
        val deleted = shot("1", "2", 1.0, 0.0, 0.0).copy(deleted = true)
        assertEquals("0" to "1", Stations.next(listOf(deleted)))
    }

    @Test
    fun nextNameEdgeCases() {
        assertEquals("A10", Stations.nextName("A09", emptyList()))
        assertEquals("1000000000000000000000", Stations.nextName("999999999999999999999", emptyList()))
        assertEquals("entrance1", Stations.nextName("entrance", emptyList()))
        assertEquals("A15aa", Stations.nextName("A15z", emptyList()))
    }

    @Test
    fun meanBearingStaysNearItsShotsAndInRange() {
        val r = Random(1)
        repeat(5_000) {
            val centre = r.nextDouble(0.0, 360.0)
            val list = (1..r.nextInt(1, 6)).map { (centre + r.nextDouble(-10.0, 10.0) + 360) % 360 }
            val m = ShotRow.meanAngle(list)
            assertTrue(m >= 0.0 && m < 360.0, "$m from $list")
            val off = ((m - centre + 540) % 360) - 180
            assertTrue(kotlin.math.abs(off) <= 10.0 + 1e-9, "$m from $list")
        }
    }
}
