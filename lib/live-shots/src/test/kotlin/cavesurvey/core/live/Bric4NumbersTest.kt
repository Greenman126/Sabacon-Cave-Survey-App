package cavesurvey.core.live

import cavesurvey.core.SurveyInfo
import cavesurvey.core.instrument.Bric4Assembler
import cavesurvey.core.instrument.Bric4Driver
import cavesurvey.core.instrument.InstrumentReading
import cavesurvey.core.instrument.SaveOutcome
import cavesurvey.core.instrument.SimulatedBric4
import cavesurvey.core.store.SurveyFolder
import java.nio.file.Files
import java.time.LocalDate
import java.time.LocalDateTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Shot numbers that don't simply count up: failed shots, a BRIC4 that starts again, a shot thrown away. */
class Bric4NumbersTest {
    private val survey = SurveyFolder.create(Files.createTempDirectory("numbers").toFile().resolve("s"),
        SurveyInfo("numbers", LocalDate.parse("2026-12-29")))
    private val loop = ManualLoop()
    private val notices = ArrayList<String>()

    private fun connect(sim: SimulatedBric4) = Bric4Driver("BRIC4_1234", sim,
        SurveyInstrumentHost(survey, onRecorded = {}, stateChanged = {}, notice = { notices += it }), loop).also { it.connect(); loop.runDue() }

    @Test
    fun aFailedShotIsReportedOnceAndNotAsMissing() {
        val sim = SimulatedBric4("BRIC4_1234")
        connect(sim)
        sim.takeShot(); loop.runDue()
        sim.takeShot(errors = listOf(8)); loop.runDue()
        sim.takeShot(); loop.runDue()
        loop.advance(20_000)
        assertEquals(1, notices.size, notices.toString())
        assertTrue("BRIC4 shot 2 failed" in notices.single(), notices.toString())
        // A link that drops and comes back sends the failed one again from memory.
        sim.dropLink(); loop.advance(20_000)
        sim.takeShot(); loop.runDue(); loop.advance(20_000)
        assertEquals(1, notices.size, notices.toString())
        assertEquals(listOf<Long?>(1, 3, 4), survey.shots.map { it.index })
    }

    @Test
    fun aShotLostOnTheWayIsStillAskedForAfterAFailedOne() {
        val sim = SimulatedBric4("BRIC4_1234")
        connect(sim)
        sim.takeShot(); loop.runDue()
        sim.dropOnce += 2L
        sim.takeShot(); loop.runDue()
        sim.takeShot(errors = listOf(8)); loop.runDue()
        loop.advance(20_000)
        assertEquals(listOf<Long?>(1, 2), survey.shots.map { it.index }, "the failed shot showed that one was missing")
    }

    @Test
    fun aBric4ThatStartsItsNumbersAgainLosesNoShot() {
        val first = SimulatedBric4("BRIC4_1234")
        val a = connect(first)
        repeat(4) { first.takeShot(); loop.runDue() }
        a.disconnect(); loop.runDue()
        val reset = SimulatedBric4("BRIC4_1234", start = LocalDateTime.of(2026, 12, 23, 9, 0, 0))
        connect(reset)
        reset.aim = Triple(8.0, 200.0, 5.0)
        repeat(4) { reset.takeShot(); loop.runDue() }
        loop.advance(20_000)
        assertEquals(listOf<Long?>(1, 2, 3, 4, 1, 2, 3, 4), survey.shots.map { it.index })
        assertEquals(8, SurveyFolder.open(survey.folder).shots.size)
    }

    @Test
    fun aHalfShotThatWasDeletedStaysDeleted() {
        val live = LiveShots(survey)
        val time = LocalDateTime.of(2026, 12, 29, 10, 0, 0)
        fun reading(index: Long?, raw: String) = InstrumentReading(source = "bric4-1234", index = index, deviceTime = time, distance = 5.0,
            azimuth = 10.0, clino = 1.0, roll = null, dip = null, scan = false, problems = emptyList(), raw = raw)
        val half = live.record(reading(null, "ea070c1d0a000000aabb")).shot!!
        survey.delete(half.id)
        assertEquals(SaveOutcome.ALREADY_HAD, live.record(reading(7, "ea070c1d0a000000aabb" + Bric4Assembler.RAW_SEPARATOR + "cc")).outcome)
        assertEquals(0, survey.shots.count { !it.deleted }, "the catch-up doesn't bring back what was thrown away")
        assertEquals(0, SurveyFolder.open(survey.folder).shots.count { !it.deleted })
    }
}
