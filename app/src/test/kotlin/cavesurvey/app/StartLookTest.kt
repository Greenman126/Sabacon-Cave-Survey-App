package cavesurvey.app

import android.content.Context
import android.content.pm.ActivityInfo
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getAllSemanticsNodes
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import cavesurvey.core.SurveyInfo
import cavesurvey.core.store.SurveyLibrary
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowDialog
import java.time.Duration
import java.time.LocalDate

/** Side by side is the look the app opens in, and its Sideways button turns the screen; Radial's Surveys screen does all that the toolbar did. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [28], qualifiers = "w411dp-h891dp-port-mdpi")
class StartLookTest {
    @get:Rule val compose = createComposeRule()
    private val app get() = RuntimeEnvironment.getApplication() as CaveSurveyApp

    @After fun backToClassic() { Field.look = Looks.CLASSIC }

    /** The look the app's own window comes up in. */
    private fun openedIn(): Look {
        Field.look = Looks.CLASSIC
        val window = Robolectric.buildActivity(MainActivity::class.java).create()
        return Field.look.also { window.destroy() }
    }

    @Test fun aNewInstallOpensInSideBySide() = assertEquals(Looks.SIDE, openedIn())

    /** Someone who had Radial, or had picked another look in an earlier build, gets Side by side once; what they pick after that stays. */
    @Test
    fun theUpdateOpensInSideBySideAndAPickAfterItStays() {
        for (name in listOf("look", "look_picked")) for (before in listOf("classic", "radial", "big", "night")) {
            // As the builds before this one wrote it, on the device.
            val saved = app.getSharedPreferences("cave-survey", Context.MODE_PRIVATE)
            saved.edit().clear().putString(name, before).putBoolean("allow_sideways", true).commit()
            assertEquals("updated from $before", Looks.SIDE, openedIn())
            assertTrue("the other settings are as they were", app.allowSideways)
            app.look = Looks.RADIAL
            repeat(2) { assertEquals("picked after the update", Looks.RADIAL, openedIn()) }
            app.look = Looks.SIDE
            assertEquals("and back", Looks.SIDE, openedIn())
        }
    }

    /** Upright unless someone says otherwise; the Sideways button's turn is kept, and holds only in the look that can turn it back. */
    @Test
    fun theScreenTurnsOnlyWhenAsked() {
        fun asked(): Int = Robolectric.buildActivity(MainActivity::class.java).create().let { w -> w.get().requestedOrientation.also { w.destroy() } }
        app.getSharedPreferences("cave-survey", Context.MODE_PRIVATE).edit().clear().commit()
        assertEquals("to begin with", ActivityInfo.SCREEN_ORIENTATION_PORTRAIT, asked())
        app.turnedSideways = true
        assertEquals("turned with the button", ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE, asked())
        app.look = Looks.RADIAL
        assertEquals("a look without the button", ActivityInfo.SCREEN_ORIENTATION_PORTRAIT, asked())
        app.look = Looks.SIDE; app.allowSideways = true
        assertEquals("turning with the device", ActivityInfo.SCREEN_ORIENTATION_FULL_USER, asked())
        app.allowSideways = false; app.turnedSideways = false
        assertEquals("turned back", ActivityInfo.SCREEN_ORIENTATION_PORTRAIT, asked())
    }

    private fun surveys(names: Int): AppModel {
        app.surveyRoot.deleteRecursively(); app.crashMarker.delete()
        val library = SurveyLibrary(app.surveyRoot)
        repeat(names) { library.create(SurveyInfo("Survey $it", LocalDate.parse("2026-12-21"))) }
        val model = AppModel(app)
        model.start()
        val until = System.currentTimeMillis() + 10_000
        while ((model.screen == Screen.Loading || model.surveys.size < names) && System.currentTimeMillis() < until) { shadowOf(Looper.getMainLooper()).idle(); Thread.sleep(10) }
        assertEquals(Screen.Surveys, model.screen)
        return model
    }
    private fun button(name: String) = compose.onNode(hasClickAction() and (hasText(name) or hasContentDescription(name)))
    private fun shown(text: String) = compose.onAllNodes(hasText(text, substring = true)).fetchSemanticsNodes().isNotEmpty()
    /** Opens the ring with a real tap and presses one of its buttons. */
    private fun pick(name: String) { button("Surveys menu").assertIsDisplayed().performClick(); compose.waitForIdle(); button(name).assertIsDisplayed().performClick(); compose.waitForIdle() }

    @Test
    fun theSurveysRingDoesWhatTheToolbarDid() {
        val model = surveys(2)
        var turned = 0
        Field.look = Looks.RADIAL
        compose.setContent { FieldTheme { if (model.screen == Screen.Surveys) SurveyListScreen(model, HomeActions(setSideways = { if (it) turned++ })) } }
        for (gone in listOf("New survey", "Stats", "Look", "Import", "Allow sideways", "SD card"))
            assertTrue("$gone is still in a bar", compose.onAllNodes(hasClickAction() and hasText(gone)).fetchSemanticsNodes().isEmpty())
        pick("Kept upright: tap to allow sideways"); assertEquals(1, turned)
        pick("Statistics"); assertEquals(Screen.AllStats, model.screen)
    }

    /** The Compose parts of a window, found without waiting for anything to come to rest. */
    private fun parts(v: View): List<ViewRootForTest> = when (v) {
        is ViewRootForTest -> listOf(v)
        is ViewGroup -> (0 until v.childCount).flatMap { parts(v.getChildAt(it)) }
        else -> emptyList()
    }
    private fun ViewRootForTest.words() = semanticsOwner.getAllSemanticsNodes(mergingEnabled = true).flatMap { n -> n.config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text } }

    /**
     * What a form opened by [open] does once it is up. The New survey form never counts as idle in these tests, in any
     * look: a layout is marked as still to do, and yet nothing is laid out, drawn or changed. So this doesn't
     * wait for idle: it runs a second and then counts what still happens in the next one. A form that did
     * keep laying itself out would run a battery down.
     */
    private fun formAfter(open: () -> Unit): Pair<List<String>, Int> {
        ShadowDialog.reset()
        open()
        compose.mainClock.autoAdvance = false
        fun frame() {
            // Waiting for idle does this too: Compose's own messenger may have gone with an earlier test's main thread.
            Snapshot.sendApplyNotifications()
            compose.mainClock.advanceTimeByFrame(); shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(16))
        }
        repeat(60) { frame() }
        val form = ShadowDialog.getLatestDialog()
        assertTrue("a form is open", form != null && form.isShowing)
        var busy = 0
        val window = form.window!!.decorView
        window.viewTreeObserver.addOnGlobalLayoutListener { busy++ }
        window.viewTreeObserver.addOnDrawListener { busy++ }
        val writes = Snapshot.registerApplyObserver { changed, _ -> if (changed.isNotEmpty()) busy++ }
        repeat(60) { frame() }
        writes.dispose()
        return (parts(window).flatMap { it.words() } to busy).also { form.dismiss() }
    }

    @Test
    fun aNewSurveyIsStraightUp() {
        val model = surveys(0)
        Field.look = Looks.RADIAL
        compose.setContent { FieldTheme { SurveyListScreen(model) } }
        assertTrue("an empty list says where to start", shown("Tap the round button and then New"))
        button("Surveys menu").performClick(); compose.waitForIdle()
        val ring = button("New survey").assertIsDisplayed()
        val (words, busy) = formAfter { ring.performClick() }
        assertTrue("the form opened: $words", "New survey" in words && "Create" in words)
        // A text field's cursor blinks twice a second; something going round would do it at every one of the 60 frames.
        assertTrue("the form comes to rest: $busy layouts, drawings and changes in a second", busy <= 12)
    }

    @Test
    fun theLastSurveyScrollsClearOfTheRoundButton() {
        val model = surveys(25)
        Field.look = Looks.RADIAL
        compose.setContent { FieldTheme { SurveyListScreen(model) } }
        compose.onNode(hasScrollToIndexAction()).performScrollToIndex(24); compose.waitForIdle()
        val rows = compose.onAllNodes(hasText("Survey ", substring = true) and hasClickAction()).fetchSemanticsNodes()
        val puck = button("Surveys menu").fetchSemanticsNode()
        assertTrue(rows.isNotEmpty() && SemanticsActions.OnClick in puck.config)
        val lowest = rows.maxOf { it.positionInRoot.y + it.size.height }
        assertTrue("the last survey ends at $lowest, the round button begins at ${puck.positionInRoot.y}", lowest <= puck.positionInRoot.y)
    }
}
