package cavesurvey.core.store

import cavesurvey.core.ShotKind
import cavesurvey.core.SurveyInfo
import java.nio.file.Files
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

/** An instrument whose shot numbers start again, after a reset or because it is another one with the same name. */
class NumbersStartAgainTest {
    private val survey = SurveyFolder.create(Files.createTempDirectory("again").toFile().resolve("s"),
        SurveyInfo("s", LocalDate.parse("2026-12-29")))

    /** A shot as the BRIC4 sends it: the packets start with its clock, 8 bytes. */
    private fun send(index: Long, distance: Double, clock: String) = survey.record(ShotKind.SHOT, distance, 90.0, 0.0,
        from = "1", source = "bric4-1", index = index, raw = "$clock.0000")

    @Test
    fun aNewShotWithAnOldNumberIsKeptAndARepeatIsNot() {
        for (n in 1L..5L) assertIs<RecordResult.Saved>(send(n, 4.0 + n, "ea070c1d0a00000$n"))
        for (n in 1L..5L) assertIs<RecordResult.Duplicate>(send(n, 4.0 + n, "ea070c1d0a00000$n"))
        for (round in 1..3) for (n in 1L..5L) {
            assertIs<RecordResult.Saved>(send(n, 10.0 * round + n, "ea070c1e0${round}00000$n"), "shot $n, round $round, is another shot")
            assertIs<RecordResult.Duplicate>(send(n, 10.0 * round + n, "ea070c1e0${round}00000$n"))
        }
        assertIs<RecordResult.Duplicate>(send(3, 7.0, "ea070c1d0a000003"), "the first of them is still known")
        assertEquals(20, survey.shots.size)
        val again = SurveyFolder.open(survey.folder)
        assertEquals(survey.shots, again.shots, "and all are there when the survey is opened again")
        assertTrue(again.check.replayWarnings.isEmpty(), again.check.replayWarnings.toString())
    }

    @Test
    fun theSameClockIsTheSameShot() {
        // The survey's unit was changed between the two copies: the numbers differ, the shot doesn't.
        send(1, 4.0, "ea070c1d0a000001")
        assertIs<RecordResult.Duplicate>(send(1, 13.1234, "ea070c1d0a000001"))
        assertEquals(1, survey.shots.size)
    }
}
