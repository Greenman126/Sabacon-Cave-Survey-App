package cavesurvey.core.durable

import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.util.concurrent.CountDownLatch
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/** Edge cases for the two ways the app writes files. */
class DurableTest {
    private val dir: File = Files.createTempDirectory("durable").toFile()

    @Test
    fun appendMakesTheFileAndKeepsEveryByteInOrder() {
        val f = File(dir, "new/log")
        f.parentFile.mkdirs()
        Durable.append(f, ByteArray(0))
        assertEquals(0, f.length())
        Durable.append(f, "a".toByteArray())
        Durable.append(f, ByteArray(200_000) { (it % 251).toByte() })
        val bytes = f.readBytes()
        assertEquals(200_001, bytes.size)
        assertEquals('a'.code.toByte(), bytes[0])
        assertEquals((199_999 % 251).toByte(), bytes.last())
    }

    @Test
    fun appendsFromSeveralThreadsNeverInterleave() {
        val f = File(dir, "shared.log")
        val start = CountDownLatch(1)
        val threads = (0 until 8).map { t ->
            Thread {
                start.await()
                repeat(200) { i -> Durable.append(f, "t$t-$i ${"x".repeat(50)}\n".toByteArray()) }
            }.also { it.start() }
        }
        start.countDown()
        threads.forEach { it.join() }
        val lines = f.readLines()
        assertEquals(1600, lines.size)
        assertTrue(lines.all { Regex("t\\d-\\d+ x{50}").matches(it) }, "a line was cut into by another")
        assertEquals(1600, lines.toSet().size)
    }

    @Test
    fun anAppendThatFailsLeavesTheFileAsItWas() {
        val f = File(dir, "full.log")
        Durable.append(f, "good line\n".toByteArray())
        assertFailsWith<IOException> { Durable.append(f, "half a li".toByteArray()) { throw IOException("no space") } }
        assertEquals("good line\n", f.readText())
        // When something else was added meanwhile, nothing is cut off.
        assertFailsWith<IOException> {
            Durable.append(f, "mine\n".toByteArray()) { Durable.append(f, "theirs\n".toByteArray()); throw IOException("no space") }
        }
        assertEquals("good line\nmine\ntheirs\n", f.readText())
    }

    @Test
    fun replaceIsWholeAndLeavesNoTemporaryFiles() {
        val f = File(dir, "deep/er/file.txt")
        Durable.replace(f, "one".toByteArray())
        Durable.replace(f, ByteArray(0))
        assertEquals(0, f.length())
        Durable.replace(f, "three".toByteArray())
        assertEquals("three", f.readText())
        assertTrue(f.parentFile.listFiles()!!.none { Durable.TMP_MARK in it.name })
    }

    @Test
    fun replaceKeepsOnlyTheNewestBackups() {
        val f = File(dir, "survey.txt")
        val backups = File(dir, "backups")
        repeat(30) { Durable.replace(f, "v$it".toByteArray(), backups, keepBackups = 5) }
        val kept = Durable.backupsOf("survey.txt", backups)
        assertEquals(5, kept.size)
        // Newest last, and each the copy that was replaced, in order.
        assertEquals((24..28).map { "v$it" }, kept.map { it.readText() })
        assertEquals("v29", f.readText())
    }

    @Test
    fun backupsMadeInTheSameMomentGetTheirOwnNames() {
        val f = File(dir, "a.txt").apply { writeText("x") }
        val backups = File(dir, "b")
        repeat(15) { Durable.keepBackup(f, backups, 100) }
        assertEquals(15, Durable.backupsOf("a.txt", backups).size)
    }

    @Test
    fun backupsOfIgnoresOtherFilesAndTemporaryCopies() {
        val backups = File(dir, "c").apply { mkdirs() }
        File(backups, "a.txt.20260101-000000-000").writeText("1")
        File(backups, "a.txt${Durable.TMP_MARK}123").writeText("2")
        File(backups, "ab.txt.20260101-000000-000").writeText("3")
        File(backups, "a.txt.20260101-000000-001").apply { mkdirs() }
        assertEquals(listOf("a.txt.20260101-000000-000"), Durable.backupsOf("a.txt", backups).map { it.name })
    }

    @Test
    fun syncDirCopesWithNothingThere() {
        Durable.syncDir(null)
        Durable.syncDir(File(dir, "missing"))
        assertContentEquals(ByteArray(0), ByteArray(0))
    }
}
