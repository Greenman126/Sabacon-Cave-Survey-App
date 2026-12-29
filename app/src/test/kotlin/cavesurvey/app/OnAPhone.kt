package cavesurvey.app

import android.os.Looper
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.onNodeWithTag
import cavesurvey.core.store.SurveyFolder
import cavesurvey.core.survex.Cavern
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import java.io.File
import java.nio.file.Files

/** The app open on a survey in a phone's window, for tests that use one thing on it. A dp is a pixel there. */
internal class OnAPhone(private val compose: ComposeContentTestRule, make: (File) -> SurveyFolder, look: Look = Looks.RADIAL, w: Int = 411, h: Int = 891) {
    val app = RuntimeEnvironment.getApplication() as CaveSurveyApp
    val model = AppModel(app) { Cavern(File(System.getProperty("cavern.exe") ?: ""), File(System.getProperty("survex.lib") ?: ""), Files.createTempDirectory("cavern").toFile()) }
    val survey: SurveyFolder = make(File(Files.createTempDirectory("phone").toFile(), "Survey"))
    private val checks = LookChecks(compose, model)

    init {
        model.showSurvey(survey)
        settle()
        checks.start()
        checks.show(LookCase(look, "phone", w, h, "shots"))
    }

    /** Waits for Survex, and for what waits on the screen's thread. */
    fun settle() {
        val until = System.currentTimeMillis() + 20_000
        while ((model.survexBusy || model.survex == null) && System.currentTimeMillis() < until) { shadowOf(Looper.getMainLooper()).idle(); Thread.sleep(10) }
        shadowOf(Looper.getMainLooper()).idle()
        compose.waitForIdle()
    }

    fun waitFor(what: String, done: () -> Boolean) {
        val until = System.currentTimeMillis() + 15_000
        while (true) {
            settle()
            if (done()) return
            check(System.currentTimeMillis() < until) { "Not in time: $what" }
            Thread.sleep(10)
        }
    }

    fun press(name: String) { checks.press(name); settle() }

    /** A button on the ring that [puck] opens. */
    fun ring(puck: String, name: String) { press(puck); press(name) }

    fun tap(tag: String, x: Float, y: Float) {
        compose.onNodeWithTag(tag).performTouchInput { down(androidx.compose.ui.geometry.Offset(x, y)); up() }
        // A single tap waits to see whether it is the first of two.
        compose.mainClock.advanceTimeBy(500)
        settle()
    }

    fun shows(text: String): Boolean = compose.onAllNodes(hasText(text, substring = true)).fetchSemanticsNodes().isNotEmpty()

    /** How many things on the screen say [text]. */
    fun count(text: String): Int = compose.onAllNodes(hasText(text)).fetchSemanticsNodes().size
}
