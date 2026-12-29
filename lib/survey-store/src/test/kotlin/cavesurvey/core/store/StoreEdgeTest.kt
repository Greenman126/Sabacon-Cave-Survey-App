package cavesurvey.core.store

import cavesurvey.core.LogEntry
import cavesurvey.core.ShotKind
import cavesurvey.core.SurveyInfo
import java.io.File
import java.nio.file.Files
import java.time.Instant
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The survey folder under concurrent use and with odd log lines. */
class StoreEdgeTest {
    private fun folder(): SurveyFolder =
        SurveyFolder.create(Files.createTempDirectory("edge").toFile().resolve("s"), SurveyInfo("edge"))

    /**
     * The screen reads the shot list on every frame. It must never wait for a save in progress:
     * while another thread holds the survey (as it does through a sync, or a survey.svx rewrite),
     * reading the shots, the typed sizes and the unsaved count still answers at once.
     */
    @Test
    fun readingTheShotsNeverWaitsForASave() {
        val s = folder()
        s.record(ShotKind.MANUAL, 1.0, 2.0, 3.0, from = "1", to = "2")
        val holding = CountDownLatch(1)
        val release = CountDownLatch(1)
        val holder = Thread { synchronized(s) { holding.countDown(); release.await(5, TimeUnit.SECONDS) } }
        holder.start()
        holding.await()
        val read = CountDownLatch(1)
        var got = -1
        val reader = Thread { got = s.shots.size + s.typedLruds.size + s.pendingCount; read.countDown() }
        reader.start()
        val answered = read.await(1, TimeUnit.SECONDS)
        release.countDown(); holder.join(); reader.join()
        assertTrue(answered, "reading the shots waited for the survey's lock")
        assertEquals(1, got)
    }

    @Test
    fun manyThreadsSavingAtOnceLoseNothing() {
        val s = folder()
        val start = CountDownLatch(1)
        val threads = (0 until 6).map { t ->
            Thread {
                start.await()
                val r = Random(t)
                repeat(60) { i ->
                    val saved = s.record(ShotKind.MANUAL, r.nextDouble(1.0, 9.0), r.nextDouble(0.0, 360.0), 0.0, from = "t$t", to = "t$t-$i")
                    val shot = (saved as RecordResult.Saved).shot
                    if (i % 5 == 0) s.edit(shot.id, mapOf("comment" to "edited by $t"))
                    if (i % 7 == 0) s.delete(shot.id)
                }
            }.also { it.start() }
        }
        start.countDown(); threads.forEach { it.join() }
        assertEquals(360, s.shots.size)
        assertEquals(s.shots.map { it.id }.toSet().size, 360)
        val again = SurveyFolder.open(s.folder)
        assertTrue(again.check.isClean, again.check.problems.toString())
        assertEquals(s.shots, again.shots)
    }

    /** A log line that edits a number to "NaN" (a damaged or hand-made file) must not stop survey.svx. */
    @Test
    fun anEditToANumberThatIsNotOneIsIgnored() {
        val s = folder()
        val shot = (s.record(ShotKind.MANUAL, 5.0, 10.0, 0.0, from = "1", to = "2") as RecordResult.Saved).shot
        ShotLog(File(s.folder, SurveyFolder.LOG)).append(LogEntry.Edit(99, Instant.now(), shot.id, mapOf("az" to "NaN", "dist" to "Infinity")))
        val again = SurveyFolder.open(s.folder)
        val back = again.shots.single()
        assertTrue(back.azimuth.isFinite() && back.distance.isFinite(), "$back")
        again.writeSvx()
        assertTrue("NaN" !in File(s.folder, SurveyFolder.SVX).readText())
    }

    @Test
    fun aSurveyWithNothingInItOpensAndWrites() {
        val s = folder()
        s.writeSvx()
        assertTrue(s.refreshSvxIfStale().not())
        val again = SurveyFolder.open(s.folder)
        assertTrue(again.check.isClean)
        assertEquals(0, again.shots.size)
    }
}

class RecordValidationTest {
    @Test
    fun aReadingThatIsNotNumbersIsRefusedPlainlyAndUsesNoNumber() {
        val s = SurveyFolder.create(Files.createTempDirectory("v").toFile().resolve("s"), SurveyInfo("v"))
        val first = s.record(ShotKind.MANUAL, 1.0, 1.0, 1.0) as RecordResult.Saved
        for (bad in listOf(Double.NaN, Double.POSITIVE_INFINITY)) {
            val e = kotlin.runCatching { s.record(ShotKind.MANUAL, bad, 1.0, 1.0) }.exceptionOrNull()
            assertTrue(e is IllegalArgumentException && "numbers" in e.message!!, "$e")
        }
        val ok = s.record(ShotKind.MANUAL, 1.0, 1.0, 1.0) as RecordResult.Saved
        assertEquals(first.shot.id + 1, ok.shot.id, "a refused reading used up an entry number")
        assertEquals(2, s.shots.size)
    }
}
