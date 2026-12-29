package cavesurvey.core.store

import cavesurvey.core.LineCodec
import cavesurvey.core.ShotKind
import cavesurvey.core.SurveyInfo
import java.io.File
import java.nio.file.Files
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

/** What happens around a write that failed, and around a line a power cut damaged. */
class UnsavedAndDamagedTest {
    private val survey = SurveyFolder.create(Files.createTempDirectory("unsaved").toFile().resolve("s"),
        SurveyInfo("s", LocalDate.parse("2026-12-29")))
    private val log = File(survey.folder, SurveyFolder.LOG)

    private fun send(index: Long) = survey.record(ShotKind.SHOT, 4.0, 90.0, 0.0, source = "cavway-1", index = index, from = "1")

    /** Runs [work] while shots.log can't be written: a folder stands in its place. */
    private fun <T> whileUnwritable(work: () -> T): T {
        val aside = File(survey.folder, "aside")
        assertTrue(log.renameTo(aside)); assertTrue(log.mkdir())
        try { return work() } finally { assertTrue(log.delete()); assertTrue(aside.renameTo(log)) }
    }

    @Test
    fun aReadingSentAgainWhileItIsStillUnsavedIsNotAcknowledged() {
        send(1)
        whileUnwritable {
            assertIs<RecordResult.Pending>(send(2))
            // The instrument had no answer, so it sends the shot again. It is only in memory:
            // telling the instrument it is safe would lose it if the app stopped now.
            assertIs<RecordResult.Pending>(send(2))
            assertEquals(2, survey.shots.size, "it is not kept twice")
            assertIs<RecordResult.Duplicate>(send(1), "one that did reach the disk is still acknowledged")
        }
        assertIs<RecordResult.Duplicate>(send(2), "sent again once the log can be written, it is saved first")
        assertEquals(2, SurveyFolder.open(survey.folder).shots.size)
    }

    @Test
    fun theSameLineTwiceIsNotDamage() {
        // A write that reached the disk but reported an error is written again on the next try.
        send(1)
        log.appendText(log.readLines().last() + "\n")
        val again = SurveyFolder.open(survey.folder)
        assertTrue(again.check.isClean, again.check.problems.toString())
        assertEquals(1, again.shots.size)
        // A different line under the same number is still reported.
        log.appendText(LineCodec.seal("2 2026-12-29T00:00:00Z delete shot=2") + "\n")
        assertEquals("repeated entry number 2", SurveyFolder.open(survey.folder).check.damagedLines.single().reason)
    }

    @Test
    fun damageAlreadyShownIsNotReportedAgainButNewDamageIs() {
        send(1)
        log.appendText("3 2026-12-29T00:00:00Z reading kind=sh")   // a power cut mid-write
        assertFalse(SurveyFolder.open(survey.folder).check.isClean)
        SurveyFolder.damageSeen(survey.folder)
        val again = SurveyFolder.open(survey.folder)
        assertTrue(again.check.isClean, again.check.problems.toString())
        assertIs<RecordResult.Saved>(again.record(ShotKind.SHOT, 5.0, 10.0, 0.0, from = "1"))
        val lines = log.readLines()
        assertTrue("3 2026-12-29T00:00:00Z reading kind=sh" in lines, "the damaged line is kept")
        // The first reading goes bad later (a failing chip): that is new, and is shown.
        log.writeText(lines.joinToString("\n", postfix = "\n") { if ("idx=1 " in it) it.replace("dist=4", "dist=9") else it })
        val worse = SurveyFolder.open(survey.folder)
        assertEquals(listOf(2), worse.check.damagedLines.map { it.lineNumber })
        assertEquals(1, worse.shots.size)
        // With nothing damaged, nothing is written.
        val clean = SurveyFolder.create(File(survey.folder.parentFile, "clean"), SurveyInfo("clean"))
        val before = File(clean.folder, SurveyFolder.LOG).length()
        SurveyFolder.damageSeen(clean.folder)
        assertEquals(before, File(clean.folder, SurveyFolder.LOG).length())
    }
}
