package cavesurvey.app

import android.app.Dialog
import android.os.Looper
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowDialog
import java.time.Duration

/** Temporary: what a real tap does to each dialog of the Surveys screen. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [28], qualifiers = "w411dp-h891dp-port-mdpi")
class DialogProbeTest {
    @get:Rule val compose = createComposeRule()

    private fun run(look: Look, menu: String?, name: String, stopClockFirst: Boolean = false, press: (SemanticsNodeInteraction) -> Unit) {
        val app = RuntimeEnvironment.getApplication() as CaveSurveyApp
        app.surveyRoot.deleteRecursively(); app.crashMarker.delete()
        val model = AppModel(app); model.start()
        val until = System.currentTimeMillis() + 5_000
        while (model.screen == Screen.Loading && System.currentTimeMillis() < until) { shadowOf(Looper.getMainLooper()).idle(); Thread.sleep(10) }
        Field.look = look
        compose.setContent { FieldTheme { SurveyListScreen(model) } }
        fun button(n: String) = compose.onNode(hasClickAction() and (hasText(n) or hasContentDescription(n)))
        if (menu != null) { button(menu).performClick(); compose.waitForIdle() }
        val b = button(name); b.fetchSemanticsNode()
        val out = StringBuilder("\n${look.id} $name at ${b.fetchSemanticsNode().boundsInRoot}: ")
        ShadowDialog.reset()
        if (stopClockFirst) compose.mainClock.autoAdvance = false
        press(b)
        compose.mainClock.autoAdvance = false
        var last = ""; var seen: Dialog? = null
        for (i in 0..90) {
            val d = ShadowDialog.getLatestDialog()
            val now = "latest=${d?.isShowing} all=${ShadowDialog.getShownDialogs().map { it.isShowing }}"
            if (now != last) { out.append("\n  frame $i: $now"); last = now }
            if (d != null && d !== seen) { seen = d; d.setOnDismissListener { out.append("\n  frame $i or later: dismissed\n" + Throwable().stackTrace.filter { "cavesurvey" in it.className || "compose" in it.className || "Dialog" in it.className }.take(14).joinToString("\n") { "      $it" }) } }
            compose.mainClock.advanceTimeByFrame(); shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(16))
        }
        Field.look = Looks.CLASSIC
        fail(out.toString())
    }
    private val tap: (SemanticsNodeInteraction) -> Unit = { it.performClick() }
    private val touch: (SemanticsNodeInteraction) -> Unit = { it.performTouchInput { click() } }
    private val act: (SemanticsNodeInteraction) -> Unit = { it.performSemanticsAction(SemanticsActions.OnClick) }

    @Test fun radialNewTap() = run(Looks.RADIAL, "Surveys menu", "New survey", press = tap)
    @Test fun radialNewTouch() = run(Looks.RADIAL, "Surveys menu", "New survey", press = touch)
    @Test fun radialNewAct() = run(Looks.RADIAL, "Surveys menu", "New survey", press = act)
    @Test fun radialNewTapStopped() = run(Looks.RADIAL, "Surveys menu", "New survey", stopClockFirst = true, press = tap)
    @Test fun radialLookTap() = run(Looks.RADIAL, "Surveys menu", "Look", press = tap)
    @Test fun radialCardTap() = run(Looks.RADIAL, "Surveys menu", "SD card backup", press = tap)
    @Test fun classicNewTap() = run(Looks.CLASSIC, null, "New survey", press = tap)
    @Test fun classicNewAct() = run(Looks.CLASSIC, null, "New survey", press = act)
    @Test fun classicLookTap() = run(Looks.CLASSIC, null, "Look", press = tap)
}
