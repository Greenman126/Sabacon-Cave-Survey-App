package cavesurvey.core.live

import cavesurvey.core.SurveyInfo
import cavesurvey.core.instrument.InstrumentReading
import cavesurvey.core.instrument.SaveOutcome
import cavesurvey.core.store.SurveyFolder
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.test.Test
import java.io.File
import java.nio.file.Files
import java.time.LocalDate

class ShotCueTest {
    private fun reading(i: Long, d: Double = 5.0, scan: Boolean = false) = InstrumentReading("bric4-1", i, null, d, 120.0, -3.0, null, null, scan, emptyList(), "raw$i")

    @Test
    fun threeShotsThatAgreeSoundLikeTwoShotsAndALeg() {
        val s = SurveyFolder.create(File(Files.createTempDirectory("cue").toFile(), "S"), SurveyInfo("S", LocalDate.parse("2026-12-29")))
        val live = LiveShots(s)
        assertEquals(listOf(ShotCue.SHOT, ShotCue.SHOT, ShotCue.LEG), (1L..3L).map { ShotCue.of(live.record(reading(it))) })
        assertEquals(ShotCue.SHOT, ShotCue.of(live.record(reading(4, 2.0, scan = true))), "a splay is a shot, never a leg")
        assertNull(ShotCue.of(live.record(reading(4, 2.0, scan = true))), "one sent again says nothing")
    }

    @Test
    fun aShotThatIsNotOnDiskNeverSoundsSaved() {
        assertEquals(ShotCue.NOT_SAVED, ShotCue.of(LiveShots.Result(SaveOutcome.NOT_SAVED_YET, madeLeg = "1" to "2")))
        assertNull(ShotCue.of(LiveShots.Result(SaveOutcome.SKIPPED)))
    }

    @Test
    fun aBurstFromMemoryIsOneCueNotADozen() {
        val gate = CueGate(500)
        assertTrue(gate.lets(ShotCue.SHOT, 1000))
        assertEquals(0, (1..12).count { gate.lets(ShotCue.SHOT, 1000L + it * 30) })
        assertTrue(gate.lets(ShotCue.LEG, 1400), "the leg is still told")
        assertFalse(gate.lets(ShotCue.SHOT, 1450)); assertFalse(gate.lets(ShotCue.LEG, 1500))
        assertTrue(gate.lets(ShotCue.NOT_SAVED, 1510), "and trouble always is")
        assertTrue(gate.lets(ShotCue.SHOT, 2600), "shots taken by hand are far enough apart")
        assertTrue(gate.lets(ShotCue.SHOT, 3200))
    }
}
