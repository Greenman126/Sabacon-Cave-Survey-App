package cavesurvey.core.backup

import cavesurvey.core.LineCodec
import cavesurvey.core.ShotKind
import cavesurvey.core.SurveyInfo
import cavesurvey.core.store.RecordResult
import cavesurvey.core.store.SurveyFolder
import cavesurvey.core.store.SurveyLibrary
import java.io.File
import java.nio.file.Files
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

/**
 * The card copy of a long survey while it is being shot: the newest shots get there every time,
 * without the whole log being written again, and at every moment the card gives the survey back.
 */
class CardWhileShootingTest {
    private fun tmp(name: String) = Files.createTempDirectory(name).toFile()
    private class Ticking : Clock() {
        var now: Instant = Instant.parse("2026-12-29T10:00:00Z")
        override fun instant() = now
        override fun getZone(): ZoneId = ZoneOffset.UTC
        override fun withZone(zone: ZoneId?) = this
    }

    private val clock = Ticking()
    private val card = FileCardFolder(tmp("card"))
    private val survey = SurveyLibrary(tmp("tablet")).create(SurveyInfo("Long Cave", LocalDate.parse("2026-12-21")))
    private val log = File(survey.folder, SurveyFolder.LOG)
    private val onCard = File(card.root, "Long-Cave")
    private var n = 0

    init { survey.svxDelayMs = 60_000 }   // written by hand below, as the app's pause does

    private fun shoot(count: Int = 1, s: SurveyFolder = survey) = repeat(count) {
        n++
        assertIs<RecordResult.Saved>(s.record(ShotKind.SHOT, 3.0 + n % 17, (n * 37 % 360).toDouble(), -2.0, from = "$n", to = "${n + 1}",
            source = "bric4-1", index = n.toLong(), raw = "ea070c1d0a%06x.".format(n) + "0123456789abcdef".repeat(5)))
    }

    /** A log well past the size that is always copied whole. */
    private fun long(shots: Int = 600) { shoot(shots); survey.flushSvx(); assertTrue(log.length() > 2 * CardBackup.WHOLE_BYTES, "${log.length()}") }

    private fun done(r: CardBackup.Result) = assertIs<CardBackup.Result.Done>(r, r.toString())

    /** The shots the card gives back now, read by someone who has only the card. */
    private fun fromCard(): SurveyFolder {
        val lib = SurveyLibrary(tmp("other-tablet"))
        val back = CardBackup(card, clock)
        assertEquals(1, back.list().size)
        return lib.open(back.restore("Long-Cave", lib.root)).also { assertTrue(it.check.isClean, it.check.problems.toString()) }
    }

    @Test
    fun aLongSurveyIsNotWrittenAgainForEveryShot() {
        long(3000)
        val backup = CardBackup(card, clock)
        done(backup.backup(survey.folder))
        card.written = 0
        var asBefore = 0L
        for (leg in 1..100) {
            shoot(3)
            survey.flushSvx()
            clock.now = clock.now.plusSeconds(60)
            done(backup.backup(survey.folder, whole = false))
            asBefore += log.length() + File(survey.folder, SurveyFolder.SVX).length()
        }
        println("card, 100 legs onto a 3,000-shot survey: ${card.written / 1024} kB written, ${asBefore / 1024} kB before")
        assertTrue(card.written * 10 < asBefore, "${card.written} bytes against $asBefore")
        assertEquals(survey.shots, fromCard().shots)

        // Closing the survey leaves the card with the same plain files as the tablet.
        done(backup.backup(survey.folder))
        assertFalse(File(onCard, CardBackup.MORE).exists())
        for (name in listOf(SurveyFolder.LOG, SurveyFolder.SVX)) assertContentEquals(File(survey.folder, name).readBytes(), File(onCard, name).readBytes(), name)
        card.ops.clear()
        done(backup.backup(survey.folder)); done(backup.backup(survey.folder, whole = false))
        assertTrue(card.ops.isEmpty(), "nothing changed, nothing written: ${card.ops}")
    }

    /** Someone tidying the card on a computer deletes shots.log: what the file beside it holds still comes back. */
    @Test
    fun theNewestShotsComeBackEvenWithoutTheLongFile() {
        long()
        val backup = CardBackup(card, clock)
        done(backup.backup(survey.folder))
        shoot(3)
        done(backup.backup(survey.folder, whole = false))
        assertTrue(File(onCard, SurveyFolder.LOG).delete())
        val back = CardBackup(card, clock)
        assertEquals(3, back.list().single().readings)
        val lib = SurveyLibrary(tmp("other-tablet"))
        val opened = lib.open(back.restore("Long-Cave", lib.root))
        assertEquals(survey.shots.takeLast(3), opened.shots)
        assertFalse(opened.check.isClean, "it says the others are only in survey.svx")
    }

    @Test
    fun everyShotReachesTheCardAtTheNextLook() {
        long()
        val backup = CardBackup(card, clock)
        done(backup.backup(survey.folder))
        repeat(12) {
            shoot()
            done(backup.backup(survey.folder, whole = false))
            assertEquals(survey.shots, fromCard().shots)
            assertEquals(survey.shots.size, CardBackup(card).list().single().readings)
        }
        // A computer can join the two files by hand as well.
        val joined = File(tmp("computer"), "s").also { it.mkdirs() }
        File(joined, SurveyFolder.LOG).writeBytes(File(onCard, SurveyFolder.LOG).readBytes() + File(onCard, CardBackup.MORE).readBytes())
        File(onCard, "survey.txt").copyTo(File(joined, "survey.txt"))
        assertEquals(survey.shots, SurveyFolder.open(joined).shots)
    }

    /**
     * Writes fail at random points while shooting: the card pulled, the tablet dead, the app started
     * again. After every one the card alone must give back every shot up to some moment not before the
     * last copy that finished.
     */
    @Test
    fun randomFailuresNeverCostAShotThatWasOnTheCard() {
        long()
        val rnd = Random(20261229)
        var backup = CardBackup(card, clock)
        done(backup.backup(survey.folder))
        var safe = survey.shots.size
        var tails = 0
        for (round in 1..250) {
            shoot(rnd.nextInt(1, 30))
            if (rnd.nextInt(3) == 0) survey.flushSvx()
            if (rnd.nextInt(5) == 0) backup = CardBackup(card, clock)
            clock.now = clock.now.plusSeconds(rnd.nextLong(1, 200))
            val failAt = rnd.nextInt(0, 14)
            var count = 0
            card.failNext = { op, _ -> op in setOf("create", "delete", "rename", "files", "read") && count++ == failAt }
            val r = backup.backup(survey.folder, whole = rnd.nextInt(6) == 0)
            card.failNext = null
            if (r is CardBackup.Result.Done) safe = survey.shots.size
            if (File(onCard, CardBackup.MORE).exists()) tails++
            val got = fromCard().shots
            assertTrue(got.size >= safe, "round $round: ${got.size} shots on the card, $safe were safe")
            assertEquals(survey.shots.take(got.size), got, "round $round")
            safe = maxOf(safe, got.size)
        }
        assertTrue(tails > 50, "the short way was used: $tails")
        done(CardBackup(card, clock).backup(survey.folder))
        assertContentEquals(log.readBytes(), File(onCard, SurveyFolder.LOG).readBytes())
        assertEquals(listOf("Long-Cave"), card.root.list()!!.toList(), "never a second folder for the same survey")
    }

    @Test
    fun aCardWithNoRoomForTheWholeLogStillTakesTheNewShots() {
        long()
        val backup = CardBackup(card, clock)
        done(backup.backup(survey.folder))
        // Room for a megabyte and a bit, but not for the whole log beside the old one.
        card.capacity = card.root.walkTopDown().filter { it.isFile }.sumOf { it.length() } + CardBackup.SPARE_BYTES + 50_000
        shoot(20)
        done(backup.backup(survey.folder))
        assertEquals(survey.shots, fromCard().shots)
    }

    @Test
    fun aSurveySvxOnTheCardIsNeverMoreThanAFewMinutesBehind() {
        long(2000)
        val backup = CardBackup(card, clock)
        done(backup.backup(survey.folder))
        val svx = File(onCard, SurveyFolder.SVX)
        val first = svx.readText()
        shoot(); survey.flushSvx()
        done(backup.backup(survey.folder, whole = false))
        assertEquals(first, svx.readText())
        clock.now = clock.now.plusMillis(CardBackup.SVX_EVERY_MS)
        done(backup.backup(survey.folder, whole = false))
        assertEquals(File(survey.folder, SurveyFolder.SVX).readText(), svx.readText())
    }

    @Test
    fun aDamagedCardLogIsNotBuiltOn() {
        long()
        done(CardBackup(card, clock).backup(survey.folder))
        // A bad spot on the card: the same length, one character wrong.
        val f = File(onCard, SurveyFolder.LOG)
        val bytes = f.readBytes(); bytes[bytes.size / 2] = 'x'.code.toByte(); f.writeBytes(bytes)
        shoot()
        done(CardBackup(card, clock).backup(survey.folder, whole = false))
        assertContentEquals(log.readBytes(), f.readBytes(), "read back, found wrong, and written whole again")
    }
}
