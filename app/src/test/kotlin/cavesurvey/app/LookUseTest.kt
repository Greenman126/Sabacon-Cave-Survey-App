package cavesurvey.app

import android.os.Looper
import androidx.compose.ui.test.junit4.createComposeRule
import cavesurvey.core.sketch.SketchView
import cavesurvey.core.survex.Cavern
import org.junit.After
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

/** Each look used by tapping, on a phone and on a large screen. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [28], qualifiers = "w1920dp-h1080dp-land-mdpi")
class LookUseTest {
    @get:Rule val compose = createComposeRule()
    private lateinit var model: AppModel
    private lateinit var checks: LookChecks

    private fun open(): LookWalk {
        val app = RuntimeEnvironment.getApplication() as CaveSurveyApp
        model = AppModel(app) { Cavern(File(System.getProperty("cavern.exe") ?: ""), File(System.getProperty("survex.lib") ?: ""), Files.createTempDirectory("cavern").toFile()) }
        model.showSurvey(LookSurveys.everyday(File(Files.createTempDirectory("use").toFile(), "Use")))
        val deadline = System.currentTimeMillis() + 20_000
        while ((model.survexBusy || model.survex == null) && System.currentTimeMillis() < deadline) { shadowOf(Looper.getMainLooper()).idle(); Thread.sleep(20) }
        checks = LookChecks(compose, model).also { it.start() }
        return LookWalk(compose, model, checks) { shadowOf(Looper.getMainLooper()).idle() }
    }

    @After fun backToClassic() { Field.look = Looks.CLASSIC }

    @Test fun everyScreenIsATapAwayOnAPhone() { val walk = open(); for (l in Looks.all) walk.everyScreenIsATapAway(l, 411, 891) }
    @Test fun everyScreenIsATapAwayOnALargeScreen() { val walk = open(); for (l in Looks.all) walk.everyScreenIsATapAway(l, 1280, 800) }
    @Test fun aShotCanBeTypedInOnAPhone() { val walk = open(); for (l in Looks.all) walk.aShotCanBeTypedIn(l, 411, 891) }
    @Test fun aShotCanBeTypedInOnALargeScreen() { val walk = open(); for (l in Looks.all) walk.aShotCanBeTypedIn(l, 1280, 800) }

    @Test fun sideBySideHasEveryButtonInSight() {
        val walk = open()
        for ((w, h) in listOf(360 to 640, 411 to 891, 600 to 960, 800 to 1280, 740 to 336, 891 to 411, 960 to 600, 1280 to 800, 1900 to 1060)) walk.everyButtonIsInSight(w, h)
    }

    @Test fun theRingTurnsThePlotOnAPhone() = open().theRingTurnsThePlot(411, 891)
    @Test fun theRingTurnsThePlotOnALargeScreen() = open().theRingTurnsThePlot(1280, 800)

    @Test fun theKeyboardWorksOnAPhone() { val walk = open(); for (l in Looks.all) walk.theKeyboardWorks(l, 411, 891) }
    @Test fun theKeyboardWorksOnALargeScreen() { val walk = open(); for (l in Looks.all) walk.theKeyboardWorks(l, 1600, 900) }

    /** A window dragged narrower and wider again, or a tablet turned: the screen and the sketch stay as they were. */
    @Test
    fun aChangedWindowKeepsTheSketch() {
        open()
        for (l in Looks.all) {
            checks.show(LookCase(l, "wide", 1500, 900, "sketch"))
            val session = model.sketch(SketchView.PLAN)
            for ((w, h) in listOf(411 to 891, 960 to 600, 1500 to 900)) {
                checks.show(LookCase(l, "$w", w, h, "sketch"))
                assertEquals(Screen.Sketch, model.screen)
                assertTrue("${l.id} at $w: the same sketch, with its undo", session === model.sketch(SketchView.PLAN))
            }
        }
    }
}
