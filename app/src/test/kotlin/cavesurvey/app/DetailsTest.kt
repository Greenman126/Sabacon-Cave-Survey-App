package cavesurvey.app

import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import cavesurvey.core.ShotKind
import cavesurvey.core.SurveyInfo
import cavesurvey.core.store.SurveyFolder
import cavesurvey.core.survex.Cavern
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.nio.file.Files
import java.time.Duration
import java.time.LocalDate

/** The date and declination on the details form. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [28])
class DetailsTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val info = SurveyInfo("Upper Series", LocalDate.parse("2026-12-21"), lengthUnit = "feet", declination = -3.0)
    private fun field(name: String) = compose.onNode(hasSetTextAction() and hasText(name, substring = true))

    @Test
    fun aNewDateAndDeclinationAreSavedAndAMistakeIsNot() {
        var saved: SurveyInfo? = null
        compose.setContent { FieldTheme { DetailsForm(info, {}) { saved = it } } }
        field("Declination").performTextReplacement("−7,5")
        compose.onNodeWithText("The whole survey turns by -4.5°", substring = true).assertExists()
        field("Date").performTextReplacement("12/1")
        compose.onNodeWithText("Save").assertIsNotEnabled()
        field("Date").performTextReplacement("12/19/2026")
        compose.onNodeWithText("Saturday 19 December 2026", substring = true).assertExists()
        compose.onNodeWithText("Save").assertIsEnabled().performClick()
        assertEquals(info.copy(date = LocalDate.parse("2026-12-19"), declination = -7.5), saved)
        field("Declination").performTextReplacement("120")
        compose.onNodeWithText("Save").assertIsNotEnabled()
        field("Declination").performTextReplacement("")
        compose.onNodeWithText("Save").performClick()
        assertEquals("cleared is none", null, saved!!.declination)
    }

    @Test
    fun survexRunsAgainWithTheNewDeclination() {
        val app = RuntimeEnvironment.getApplication() as CaveSurveyApp
        val m = AppModel(app) { Cavern(File(System.getProperty("cavern.exe") ?: ""), File(System.getProperty("survex.lib") ?: ""), Files.createTempDirectory("cavern").toFile()) }
        val s = SurveyFolder.create(File(Files.createTempDirectory("details").toFile(), "D"), info)
        s.record(ShotKind.MANUAL, 10.0, 90.0, 0.0, from = "1", to = "2")
        m.showSurvey(s)
        fun waitFor(what: String, done: () -> Boolean) {
            val until = System.currentTimeMillis() + 15_000
            while (!done() && System.currentTimeMillis() < until) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100)); Thread.sleep(10) }
            assertTrue(what, done())
        }
        waitFor("the first run") { m.survex != null && !m.survexBusy }
        m.updateDetails(s.info.copy(declination = 12.0))
        waitFor("a run with the new declination") { !m.survexBusy && "*declination 12 degrees" in m.survex!!.svxText }
        assertTrue(m.survex!!.isFor(s.info, s.shots))
    }
}
