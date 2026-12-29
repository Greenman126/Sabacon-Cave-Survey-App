package cavesurvey.app

import android.os.Looper
import cavesurvey.core.SurveyInfo
import cavesurvey.core.store.SurveyFolder
import cavesurvey.core.survex.Cavern
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File
import java.nio.file.Files
import java.time.LocalDate

/** The Survex line on the shot list, with the real cavern: red only when something is wrong. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class SurvexLineTest {
    private val exe = File(System.getProperty("cavern.exe") ?: "")
    private val model by lazy {
        AppModel(RuntimeEnvironment.getApplication() as CaveSurveyApp) {
            Cavern(exe, File(System.getProperty("survex.lib") ?: ""), Files.createTempDirectory("cavern").toFile())
        }
    }

    /** The line once Survex has answered for the shots there are now. */
    private fun line(shots: Int): SurvexLine {
        val deadline = System.currentTimeMillis() + 20_000
        fun ready(): Boolean {
            val s = model.survey!!
            return s.shots.size == shots && !model.survexBusy && model.survex?.isFor(s.info, s.shots) == true
        }
        while (!ready() && System.currentTimeMillis() < deadline) {
            shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(200))
            Thread.sleep(20)
        }
        assertTrue("Survex has answered", ready())
        return survexLine(model.survex, busy = false, current = true)
    }

    @Test
    fun aNewSurveyDoesNotLookBrokenAndARealErrorDoes() {
        assumeTrue("cavern not built for this computer", exe.canExecute())
        val dir = File(Files.createTempDirectory("line").toFile(), "New")
        model.showSurvey(SurveyFolder.create(dir, SurveyInfo("New", LocalDate.parse("2026-12-29"))))
        val new = line(shots = 0)
        assertEquals("Survex: nothing to work out yet", new.text)
        assertEquals(Field.muted, new.colour)
        assertFalse(new.hasDetails)

        model.addManual("1", "2", 5.0, 10.0, 0.0, null)
        assertEquals(Field.good, line(shots = 1).colour)

        model.addManual("7", "7", 5.0, 10.0, 0.0, null)
        val wrong = line(shots = 2)
        assertEquals(Field.danger, wrong.colour)
        assertTrue(wrong.text, "to fix" in wrong.text)
        assertTrue(wrong.hasDetails)
    }
}
