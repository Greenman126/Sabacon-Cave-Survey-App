package cavesurvey.core.live

import cavesurvey.core.Backsights
import cavesurvey.core.Stations
import cavesurvey.core.SurveyInfo
import cavesurvey.core.formats.ExportData
import cavesurvey.core.instrument.InstrumentReading
import cavesurvey.core.store.SurveyFolder
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * A backsight shot with the instrument (three agreeing shots back along the leg just
 * surveyed) is named 3 to 2, not as the next leg 3 to 4: Survex, the exports and the next
 * station then all see it for what it is. A real leg that only roughly turns back down the
 * passage keeps the next station's name.
 */
class BacksightNamingTest {
    private var index = 0L
    private fun reading(d: Double, az: Double, inc: Double, notes: List<String> = emptyList()) =
        InstrumentReading("bric4-test", ++index, null, d, az, inc, null, null, false, emptyList(), "", notes = notes)

    private fun survey(): SurveyFolder =
        SurveyFolder.create(Files.createTempDirectory("bs").toFile().resolve("s"), SurveyInfo("t", lengthUnit = "metres"))

    private fun leg(live: LiveShots, d: Double, az: Double, inc: Double, notes: List<String> = emptyList()) =
        (1..3).map { live.record(reading(d + it * 0.002, az + it * 0.1, inc - it * 0.05, notes)) }.last().madeLeg

    @Test
    fun aCloseBacksightIsNamedBackAlongTheLeg() {
        val s = survey()
        val live = LiveShots(s)
        assertEquals("0" to "1", leg(live, 5.0, 10.0, 2.0))
        assertEquals("1" to "2", leg(live, 6.0, 40.0, -3.0))
        // Back from 2 to 1: turned round, inclination the other way.
        assertEquals("2" to "1", leg(live, 6.01, 220.3, 3.1))
        // The surveyor is still at 2, so the next leg is 2 to 3, not 1 to something.
        assertEquals("2" to "3", Stations.next(s.shots))
        assertEquals("2" to "3", leg(live, 4.0, 100.0, 0.0))
        // The backsight agrees and goes with leg 1 to 2 in every export.
        val checks = Backsights.checks(s.shots, s.info)
        assertTrue(checks.values.all { it.agrees })
        val legs = ExportData(s.info, s.shots).legs.map { setOf(it.from, it.to) }
        assertEquals(listOf(setOf("0", "1"), setOf("1", "2"), setOf("2", "3")), legs)
    }

    @Test
    fun aLegThatOnlyRoughlyTurnsBackIsANewStation() {
        val s = survey()
        val live = LiveShots(s)
        leg(live, 5.0, 10.0, 2.0)
        // 8 degrees off reversing 0 to 1: inside the loose window that marks it, but a real
        // surveyor's backsight agrees within 2 degrees, so this is taken for the next leg.
        assertEquals("1" to "2", leg(live, 5.1, 198.0, -2.0))
    }

    @Test
    fun aShotTheInstrumentMarksAsABacksightUsesTheLooseWindow() {
        val s = survey()
        val live = LiveShots(s)
        leg(live, 5.0, 10.0, 2.0)
        assertEquals("1" to "0", leg(live, 5.1, 198.0, -2.0, notes = listOf("Backsight")))
    }
}
