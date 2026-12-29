package cavesurvey.app

import android.os.Looper
import androidx.compose.ui.test.junit4.createComposeRule
import cavesurvey.core.store.SurveyFolder
import cavesurvey.core.survex.Cavern
import org.junit.Assert.assertEquals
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

/**
 * Every screen of every look, in windows from a small phone's to a laptop's: nothing off the edge,
 * cut off, overlapping or too small to tap, with ordinary and with long names and numbers.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [28], qualifiers = "w1920dp-h1080dp-land-mdpi")
class LookFitTest {
    @get:Rule val compose = createComposeRule()

    private fun check(look: Look, survey: (File) -> SurveyFolder, windows: List<Triple<String, Int, Int>>, fontScale: Float = 1f, forms: Boolean = false) {
        val app = RuntimeEnvironment.getApplication() as CaveSurveyApp
        val model = AppModel(app) { Cavern(File(System.getProperty("cavern.exe") ?: ""), File(System.getProperty("survex.lib") ?: ""), Files.createTempDirectory("cavern").toFile()) }
        model.showSurvey(survey(File(Files.createTempDirectory("fit").toFile(), "Fit")))
        val deadline = System.currentTimeMillis() + 20_000
        while ((model.survexBusy || model.survex == null) && System.currentTimeMillis() < deadline) { shadowOf(Looper.getMainLooper()).idle(); Thread.sleep(20) }
        val checks = LookChecks(compose, model)
        checks.start()
        val wrong = ArrayList<String>()
        try {
            val cases = if (forms) lookForms(model) else SCREENS.map { it to null }
            for ((name, w, h) in windows) for ((screen, form) in cases) {
                checks.show(LookCase(look, name, w, h, screen, fontScale, form))
                shadowOf(Looper.getMainLooper()).idle(); compose.waitForIdle()
                (checks.problems() + if (look.layout == Setout.RADIAL && form == null) checks.ringProblems() else emptyList()).mapTo(wrong) { "${look.id}, $name, $screen: $it" }
            }
        } finally { compose.runOnUiThread { Field.look = Looks.CLASSIC } }
        assertEquals("", wrong.joinToString("\n"))
    }

    @Test fun classicFits() = check(Looks.CLASSIC, LookSurveys::everyday, WINDOWS)
    @Test fun bigFits() = check(Looks.BIG, LookSurveys::everyday, WINDOWS)
    @Test fun sideFits() = check(Looks.SIDE, LookSurveys::everyday, WINDOWS)
    @Test fun nightFits() = check(Looks.NIGHT, LookSurveys::everyday, WINDOWS)
    @Test fun radialFits() = check(Looks.RADIAL, LookSurveys::everyday, WINDOWS)

    @Test fun longNamesFitInClassic() = check(Looks.CLASSIC, LookSurveys::strained, WINDOWS.take(4))
    @Test fun longNamesFitInBig() = check(Looks.BIG, LookSurveys::strained, WINDOWS.take(4))
    @Test fun longNamesFitInSide() = check(Looks.SIDE, LookSurveys::strained, WINDOWS.take(5))
    @Test fun longNamesFitInNight() = check(Looks.NIGHT, LookSurveys::strained, WINDOWS.take(4))
    @Test fun longNamesFitInRadial() = check(Looks.RADIAL, LookSurveys::strained, WINDOWS.take(4))

    @Test fun largeTextFitsInClassic() = check(Looks.CLASSIC, LookSurveys::everyday, WINDOWS.take(4), 1.6f)
    @Test fun largeTextFitsInBig() = check(Looks.BIG, LookSurveys::everyday, WINDOWS.take(4), 1.6f)
    @Test fun largeTextFitsInSide() = check(Looks.SIDE, LookSurveys::everyday, WINDOWS.take(5), 1.6f)
    @Test fun largeTextFitsInNight() = check(Looks.NIGHT, LookSurveys::everyday, WINDOWS.take(4), 1.6f)
    @Test fun largeTextFitsInRadial() = check(Looks.RADIAL, LookSurveys::everyday, WINDOWS.take(4), 1.6f)

    @Test fun formsFitInClassic() = check(Looks.CLASSIC, LookSurveys::everyday, FORM_WINDOWS, forms = true)
    @Test fun formsFitInBig() = check(Looks.BIG, LookSurveys::everyday, FORM_WINDOWS, forms = true)
    @Test fun formsFitInSide() = check(Looks.SIDE, LookSurveys::everyday, FORM_WINDOWS, forms = true)
    @Test fun formsFitInNight() = check(Looks.NIGHT, LookSurveys::everyday, FORM_WINDOWS, forms = true)
    @Test fun formsFitInRadial() = check(Looks.RADIAL, LookSurveys::everyday, FORM_WINDOWS, forms = true)

    private companion object {
        val FORM_WINDOWS = listOf(WINDOWS[0], WINDOWS[2], WINDOWS[4], Triple("phone with its keyboard up", 360, 330))
        val SCREENS = listOf("surveys", "shots", "plot", "sketch", "stats")
    }
}
