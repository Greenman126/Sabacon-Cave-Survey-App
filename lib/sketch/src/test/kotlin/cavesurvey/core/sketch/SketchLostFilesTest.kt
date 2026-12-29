package cavesurvey.core.sketch

import cavesurvey.core.geom.P2
import java.io.File
import java.nio.file.Files
import kotlin.concurrent.thread
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** A sketch whose drawing file is gone, and one closed and opened again in a hurry. */
class SketchLostFilesTest {
    private val folder: File = Files.createTempDirectory("sketch-lost").toFile()
    private val renderer = SketchRenderer()

    private fun draw(s: SketchStore, count: Int) = repeat(count) {
        val id = s.newId()
        s.commit(listOf(SketchOp.Add(LineItem(id, "wall", Ink(), listOf(Node(P2(id.toDouble(), 0.0)), Node(P2(id.toDouble(), 3.0)))))))
    }

    @Test
    fun aMissingSvgComesBackFromItsBackup() {
        val s = SketchStore.open(folder, SketchView.PLAN)
        repeat(3) { draw(s, 50); s.snapshot(renderer) }
        draw(s, 7)
        assertTrue(s.svgFile.delete())
        val again = SketchStore.open(folder, SketchView.PLAN)
        assertEquals(157, again.all.size)
        assertTrue("backup was used" in again.warnings.single(), again.warnings.toString())
        assertEquals(157, SketchStore.read(folder, SketchView.PLAN)!!.size, "exports read it the same way")
    }

    @Test
    fun aMissingSvgWithNoBackupIsSaid() {
        val s = SketchStore.open(folder, SketchView.PLAN)
        repeat(3) { draw(s, 50); s.snapshot(renderer) }
        s.svgFile.delete(); File(folder, SketchStore.BACKUPS_DIR).deleteRecursively()
        assertTrue("no good backup" in SketchStore.open(folder, SketchView.PLAN).warnings.single())
        // A sketch that was never written whole is not a lost one.
        draw(SketchStore.open(folder, SketchView.PROFILE), 5)
        val fresh = SketchStore.open(folder, SketchView.PROFILE)
        assertEquals(5, fresh.all.size)
        assertTrue(fresh.warnings.isEmpty(), fresh.warnings.toString())
    }

    /** Left and opened again at once: the last snapshot of the one being closed is still being written. */
    @Test
    fun strokesDrawnWhileTheClosedSketchIsStillWritingStayInTheLog() {
        var first = SketchStore.open(folder, SketchView.PLAN)
        draw(first, 60)
        first.snapshot(renderer)
        repeat(25) { round ->
            draw(first, 3)
            val old = first
            val closing = thread { old.snapshot(renderer) }
            val next = SketchStore.open(folder, SketchView.PLAN)
            draw(next, 12)
            closing.join()
            // The app dies here: only what is on disk counts.
            val found = SketchStore.open(folder, SketchView.PLAN)
            assertEquals(next.all.map { it.id }, found.all.map { it.id }, "round $round")
            assertTrue(found.warnings.isEmpty(), found.warnings.toString())
            first = found
        }
    }
}
