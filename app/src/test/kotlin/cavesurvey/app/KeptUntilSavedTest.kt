package cavesurvey.app

import android.os.Looper
import cavesurvey.core.SurveyInfo
import cavesurvey.core.geom.P2
import cavesurvey.core.sketch.Ink
import cavesurvey.core.sketch.LineItem
import cavesurvey.core.sketch.Node
import cavesurvey.core.sketch.SketchStore
import cavesurvey.core.sketch.SketchView
import cavesurvey.core.store.SurveyFolder
import cavesurvey.core.survex.Cavern
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File
import java.nio.file.Files
import java.time.LocalDate
import java.util.zip.ZipFile

/** What is only in memory, because the disk wouldn't take it, isn't dropped by closing something. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class KeptUntilSavedTest {
    private val root = Files.createTempDirectory("kept").toFile()
    private val model by lazy {
        AppModel(RuntimeEnvironment.getApplication() as CaveSurveyApp) {
            Cavern(File(System.getProperty("cavern.exe") ?: ""), File(System.getProperty("survex.lib") ?: ""), Files.createTempDirectory("cavern").toFile())
        }
    }

    private fun survey(name: String) = SurveyFolder.create(File(root, name), SurveyInfo(name, LocalDate.parse("2026-12-29")))

    private fun waitFor(what: String, done: () -> Boolean) {
        val deadline = System.currentTimeMillis() + 15_000
        while (!done() && System.currentTimeMillis() < deadline) { shadowOf(Looper.getMainLooper()).idle(); Thread.sleep(20) }
        assertTrue("timed out: $what (the notice says \"${model.notice}\")", done())
    }

    /** Stands a folder in a file's place, so nothing can be written to it; the answer puts it back. */
    private fun block(file: File): () -> Unit {
        val aside = File(file.parentFile, file.name + "-aside")
        assertTrue(file.renameTo(aside)); assertTrue(file.mkdir())
        return { assertTrue(file.delete()); assertTrue(aside.renameTo(file)) }
    }

    private fun line(x: Double) = LineItem(0, "wall", Ink(), listOf(Node(P2(x, 0.0)), Node(P2(x, 3.0))))

    private fun openSketch(s: SurveyFolder): SketchSession {
        model.showSurvey(s)
        model.openSketch()
        return model.sketch(SketchView.PLAN)!!.also { k -> waitFor("the sketch opens") { k.loaded } }
    }

    @Test
    fun aSurveyWithAShotNotSavedYetStaysOpen() {
        val s = survey("A")
        model.showSurvey(s)
        val free = block(File(s.folder, SurveyFolder.LOG))
        model.addManual("1", "2", 5.0, 10.0, 0.0, null)
        waitFor("the shot is held") { s.pendingCount == 1 }
        model.closeSurvey()
        waitFor("it says so") { model.notice.orEmpty().contains("stays open") }
        assertSame(s, model.survey)
        free()
        model.closeSurvey()
        waitFor("it closes once all is saved") { model.survey == null }
        assertEquals(1, SurveyFolder.open(s.folder).shots.size)
    }

    @Test
    fun aStrokeNotSavedYetIsStillThereWhenTheSketchOpensAgain() {
        val s = survey("A")
        val sketch = openSketch(s)
        sketch.add(line(1.0))
        waitFor("the first stroke") { sketch.items.size == 1 }
        val free = block(File(s.folder, "sketches/plan-1.log"))
        sketch.add(line(2.0))
        waitFor("the second is held") { sketch.unsaved == 1 }
        model.closeSketch()
        waitFor("it says so") { model.notice.orEmpty().contains("not saved yet") }
        model.openSketch()
        assertSame(sketch, model.sketch(SketchView.PLAN))
        assertEquals(2, sketch.items.size)
        model.closeSurvey()
        waitFor("the survey stays open") { model.notice.orEmpty().contains("stays open") }
        assertSame(s, model.survey)
        free()
        model.closeSurvey()
        waitFor("it closes once all is saved") { model.survey == null }
        waitFor("both strokes are on disk") { SketchStore.read(s.folder, SketchView.PLAN)?.size == 2 }
    }

    /** In Side by side the way back to the surveys is beside an open sketch. */
    @Test
    fun aSurveyClosedFromItsSketchLeavesNothingOfItInTheNext() {
        val a = survey("A")
        val b = survey("B")
        val first = openSketch(a)
        first.add(line(1.0))
        waitFor("the stroke") { first.items.size == 1 }
        model.closeSurvey()
        waitFor("the survey closes") { model.survey == null }
        val second = openSketch(b)
        assertEquals("drawing goes into the open survey's own files", b.folder, second.folder)
        assertEquals(0, second.items.size)
        fun zips() = File(a.folder, SurveyFolder.BACKUPS).listFiles().orEmpty().filter { it.name.endsWith(".zip") }
        waitFor("the zip made on closing") { zips().isNotEmpty() }
        assertTrue("it has the drawing", ZipFile(zips().single()).use { it.getEntry("sketches/plan-1.svg") != null })
    }
}
