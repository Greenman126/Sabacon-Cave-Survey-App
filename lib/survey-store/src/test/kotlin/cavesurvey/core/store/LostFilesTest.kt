package cavesurvey.core.store

import cavesurvey.core.Lengths
import cavesurvey.core.ShotKind
import cavesurvey.core.SurveyInfo
import cavesurvey.core.importer.ImportFormat
import cavesurvey.core.importer.SurveyImport
import java.io.File
import java.nio.file.Files
import java.time.LocalDate
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** One of a survey's files is gone or damaged: what the others still know is used, and nothing is written over it. */
class LostFilesTest {
    private val info = SurveyInfo("Upper Passage", LocalDate.parse("2026-12-21"), team = "Ana, Ben", lengthUnit = Lengths.FEET,
        declination = -4.5, cave = "Big Cave", comment = "Wet.\nBring rope.\nAnd food.\nAnd light.")
    private val survey = SurveyFolder.create(Files.createTempDirectory("lost").toFile().resolve("Upper-Passage"), info).also { s ->
        for (n in 1..3) s.record(ShotKind.MANUAL, 10.0 + n, 30.0 * n, -2.0, from = "$n", to = "${n + 1}")
    }
    private val dir = survey.folder
    private val txt = File(dir, SurveyInfoFile.NAME)
    private val log = File(dir, SurveyFolder.LOG)
    private val svx = File(dir, SurveyFolder.SVX)

    @Test
    fun aLostSurveyTxtDoesNotTurnFeetIntoMetres() {
        // survey.txt has no backup until it is first changed, so this is every survey nobody has edited.
        for (break_ in listOf<() -> Unit>({ txt.delete() }, { txt.writeText("# cave-survey survey.txt v1\nname=Upp") })) {
            File(dir, SurveyFolder.BACKUPS).deleteRecursively()
            break_()
            val again = SurveyFolder.open(dir)
            assertEquals(info, again.info, "read back from survey.svx")
            assertEquals(3, again.shots.size)
            assertTrue("survey.svx" in again.check.problems.single(), again.check.problems.toString())
            assertTrue(SurveyFolder.open(dir).check.isClean)
        }
    }

    @Test
    fun withNothingToReadTheDetailsFromTheShotsStayInFeet() {
        txt.delete(); svx.delete()
        val again = SurveyFolder.open(dir)
        assertEquals(Lengths.FEET, again.info.lengthUnit)
        assertEquals(LocalDate.ofInstant(again.shots.first().time, java.time.ZoneId.systemDefault()), again.info.date, "the day of the first shot")
        assertTrue("feet" in again.check.problems.single())
    }

    @Test
    fun aLostShotsLogIsSaidAndSurveySvxIsKept() {
        val whole = svx.readText()
        log.delete()
        val again = SurveyFolder.open(dir)
        assertFalse(again.check.isClean, "an empty survey in place of three shots is not all right")
        assertTrue(again.check.logMissing)
        val kept = assertNotNull(again.check.svxKept)
        assertEquals(3, again.check.svxShots)
        // What the app does next: survey.svx follows the empty log.
        again.refreshSvxIfStale()
        assertFalse(svx.readText() == whole)
        assertEquals(whole, kept.readText())
        // Import takes the copy, under the name it has.
        val back = SurveyImport.read(kept.name, kept.readBytes())
        assertEquals(ImportFormat.SURVEX, back.format)
        assertEquals(3, back.surveys.single().shots.size)
        assertTrue(SurveyFolder.open(dir).check.isClean, "said once")
    }

    @Test
    fun aSurveyThatNeverHadShotsOpensQuietly() {
        val fresh = SurveyFolder.create(File(dir.parentFile, "fresh"), info)
        fresh.writeSvx()
        File(fresh.folder, SurveyFolder.LOG).delete()   // stopped while the survey was being made
        assertTrue(SurveyFolder.open(fresh.folder).check.isClean)
    }

    @Test
    fun aDamagedShotStillInSurveySvxIsKeptOnce() {
        val whole = svx.readText()
        log.writeText(log.readText().replace("dist=12 ", "dist=92 "))
        val again = SurveyFolder.open(dir)
        assertEquals(2, again.shots.size)
        assertEquals(1, again.check.svxShots)
        assertEquals(whole, again.check.svxKept!!.readText())
        assertTrue("a shot that shots.log no longer gives" in again.check.problems.last(), again.check.problems.toString())
        // Looked at again before anyone has seen it, there is still the one copy.
        repeat(3) { SurveyFolder.open(dir) }
        again.refreshSvxIfStale()
        val later = SurveyFolder.open(dir)
        assertNull(later.check.svxKept, "nothing more to keep: survey.svx was written again without it")
        assertEquals(1, File(dir, SurveyFolder.BACKUPS).list()!!.count { it.startsWith("survey.svx") })
    }

    /** As a card gives back that lost its shots.log but not the newest shots beside it. */
    @Test
    fun wholeLinesGoneFromTheStartAreNoticed() {
        val whole = svx.readText()
        val lines = log.readLines()
        log.writeText((lines.take(1) + lines.drop(2)).joinToString("\n", postfix = "\n"))
        val again = SurveyFolder.open(dir)
        assertEquals(2, again.shots.size)
        assertEquals(1, again.check.svxShots)
        assertEquals(whole, again.check.svxKept!!.readText())
        again.refreshSvxIfStale()
        assertTrue(SurveyFolder.open(dir).check.isClean, "said once")
    }

    /** What the check goes by holds for every log the app writes, torn lines, notes and reopening included. */
    @Test
    fun noLogTheAppWritesLooksAsIfLinesWereGone() {
        val rnd = Random(29)
        var s = SurveyFolder.open(dir)
        repeat(300) {
            when (rnd.nextInt(8)) {
                0 -> log.appendText("torn off part-w")
                1 -> log.appendText("a damaged line\n")
                2 -> SurveyFolder.damageSeen(dir)
                3 -> s.shots.randomOrNull(rnd)?.let { s.delete(it.id) }
                else -> s.record(ShotKind.SHOT, 5.0, rnd.nextInt(360).toDouble(), 1.0, from = "1")
            }
            if (rnd.nextInt(3) == 0) s = SurveyFolder.open(dir)
            assertFalse(ShotLog(log).read().linesGone, "after step $it")
        }
    }
}
