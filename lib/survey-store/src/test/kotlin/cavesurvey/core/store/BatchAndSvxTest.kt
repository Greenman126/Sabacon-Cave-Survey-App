package cavesurvey.core.store

import cavesurvey.core.ShotKind
import cavesurvey.core.SurveyInfo
import cavesurvey.core.formats.SvxWriter
import java.io.File
import java.nio.file.Files
import java.time.Instant
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Several edits in one append, and survey.svx written outside the survey's lock. */
class BatchAndSvxTest {
    private fun folder() = SurveyFolder.create(Files.createTempDirectory("batch").toFile().resolve("s"), SurveyInfo("b"))
    private fun lines(s: SurveyFolder) = File(s.folder, SurveyFolder.LOG).readLines().filter { !it.startsWith("#") }

    @Test
    fun editAllWritesEveryEditAsReadingBackGivesThem() {
        val a = folder()
        val b = folder()
        val ids = (1..3).map { (a.record(ShotKind.MANUAL, 5.0, 10.0, 0.0, from = "1") as RecordResult.Saved).shot.id }
        (1..3).forEach { b.record(ShotKind.MANUAL, 5.0, 10.0, 0.0, from = "1") }
        assertNull(a.editAll(ids.map { it to mapOf("to" to "2", "comment" to "leg") }))
        for (id in ids) assertNull(b.edit(id, mapOf("to" to "2", "comment" to "leg")))
        // The same shots either way, and the same once reopened.
        assertEquals(b.shots.map { it.copy(time = Instant.EPOCH) }, a.shots.map { it.copy(time = Instant.EPOCH) })
        assertEquals(a.shots, SurveyFolder.open(a.folder).shots)
        assertEquals(6, lines(a).size)
        assertNull(a.editAll(emptyList()))
        assertEquals(6, lines(a).size, "no edits, nothing written")
    }

    @Test
    fun editAllRefusesAnUnknownShotAndWritesNothing() {
        val s = folder()
        val id = (s.record(ShotKind.MANUAL, 5.0, 10.0, 0.0, from = "1") as RecordResult.Saved).shot.id
        assertFailsWith<IllegalArgumentException> { s.editAll(listOf(id to mapOf("to" to "2"), 999L to mapOf("to" to "3"))) }
        assertEquals(1, lines(s).size)
        assertEquals(null, s.shots.single().to)
    }

    @Test
    fun survexCopyAlwaysEndsAsTheNewestShots() {
        val s = folder()
        val start = CountDownLatch(1)
        val writers = (0 until 4).map { t ->
            Thread { start.await(); repeat(40) { s.record(ShotKind.MANUAL, 1.0 + t, 2.0, 0.0, from = "t$t", to = "t$t-$it"); if (it % 9 == 0) s.writeSvx() } }
                .also { it.start() }
        }
        start.countDown(); writers.forEach { it.join() }
        s.writeSvx()
        assertEquals(SvxWriter.write(s.info, s.shots), File(s.folder, SurveyFolder.SVX).readText())
        assertTrue(!s.refreshSvxIfStale())
    }

    /** Building and writing survey.svx takes the longest of anything the survey does. */
    @Test
    fun aReadingIsSavedWhileTheSurvexCopyIsBeingWritten() {
        val s = folder().apply { svxDelayMs = 60_000 } // as the app does: a pause before each rewrite
        val writing = SurveyFolder::class.java.getDeclaredField("svxLock").apply { isAccessible = true }.get(s)
        val saved = CountDownLatch(1)
        synchronized(writing) {
            val copy = Thread { s.writeSvx() }.apply { isDaemon = true; start() }
            while (copy.state != Thread.State.BLOCKED) Thread.sleep(1)
            Thread { s.record(ShotKind.MANUAL, 1.0, 2.0, 0.0, from = "1", to = "2"); saved.countDown() }.apply { isDaemon = true; start() }
            assertTrue(saved.await(10, TimeUnit.SECONDS), "the reading waited for survey.svx")
        }
        assertEquals(1, s.shots.size)
    }
}
