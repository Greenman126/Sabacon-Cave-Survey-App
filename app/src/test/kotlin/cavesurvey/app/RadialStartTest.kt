package cavesurvey.app

import android.content.Context
import android.os.Looper
import androidx.compose.ui.semantics.SemanticsActions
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
import java.time.LocalDate

/** Radial is the look the app opens in, and its Surveys screen does all that the toolbar did. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [28], qualifiers = "w411dp-h891dp-port-mdpi")
class RadialStartTest {
    @get:Rule val compose = createComposeRule()
    private val app get() = RuntimeEnvironment.getApplication() as CaveSurveyApp

    @After fun backToClassic() { Field.look = Looks.CLASSIC }

    /** The look the app's own window comes up in. */
    private fun openedIn(): Look {
        Field.look = Looks.CLASSIC
        val window = Robolectric.buildActivity(MainActivity::class.java).create()
        return Field.look.also { window.destroy() }
    }

    @Test fun aNewInstallOpensInRadial() = assertEquals(Looks.RADIAL, openedIn())

    /** Someone who had picked another look in an earlier build gets Radial once; what they pick after that stays. */
    @Test
    fun theUpdateOpensInRadialAndAPickAfterItStays() {
        for (before in listOf("classic", "side", "big", "night")) {
            // As the builds before this one wrote it, on the device.
            val saved = app.getSharedPreferences("cave-survey", Context.MODE_PRIVATE)
            saved.edit().clear().putString("look", before).putBoolean("allow_sideways", true).commit()
            assertEquals("updated from $before", Looks.RADIAL, openedIn())
            assertTrue("the other settings are as they were", app.allowSideways)
            app.look = Looks.SIDE
            repeat(2) { assertEquals("picked after the update", Looks.SIDE, openedIn()) }
            app.look = Looks.RADIAL
            assertEquals("and back", Looks.RADIAL, openedIn())
        }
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

    @Test
    fun aNewSurveyIsStraightUp() {
        val model = surveys(0)
        Field.look = Looks.RADIAL
        compose.setContent { FieldTheme { SurveyListScreen(model) } }
        assertTrue("an empty list says where to start", shown("Tap the round button and then New"))
        pick("New survey"); assertTrue("the form opened", shown("Create"))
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
