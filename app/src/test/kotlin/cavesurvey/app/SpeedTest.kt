package cavesurvey.app

import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** What was made quicker still does its job: answers kept between screens are never old ones, and the app's own buttons are buttons. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [28])
class SpeedTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun anAnswerIsKeptOnlyForWhatItWasWorkedOutWith() {
        val store = WorkedOut()
        store.keep("stats", listOf(1, "a"), 10)
        assertEquals(10, store.find<Int>("stats", listOf(1, "a"))?.value)
        assertNull(store.find<Int>("stats", listOf(2, "a")))
        assertNull(store.find<Int>("loops", listOf(1, "a")))
        store.keep("stats", listOf(2, "a"), null)
        assertNotNull("nothing is an answer too", store.find<Int?>("stats", listOf(2, "a")))
        store.clear()
        assertNull(store.find<Int?>("stats", listOf(2, "a")))
    }

    @Test
    fun theNextScreenHasTheAnswerAtOnceAndAChangeIsWorkedOutAgain() = withAnswers(many = false)

    @Test
    fun soDoesABigSurveyWorkedOutOffTheScreensThread() = withAnswers(many = true)

    private fun withAnswers(many: Boolean) {
        val store = WorkedOut()
        var screen by mutableStateOf("a")
        var revision by mutableIntStateOf(1)
        val worked = java.util.concurrent.atomic.AtomicInteger()
        val shown = LinkedHashMap<String, Int>()
        compose.setContent {
            androidx.compose.runtime.key(screen) {
                val n = rememberWorkedOut(store, "ten times", many, -1, revision) { worked.incrementAndGet(); revision * 10 }
                // The first thing each screen shows, and what it shows in the end.
                if (screen !in shown) shown[screen] = n
                androidx.compose.material3.Text("$screen $n")
            }
        }
        fun waitFor(text: String) = compose.waitUntil(5_000) { runCatching { compose.onNodeWithText(text).assertExists() }.isSuccess }
        waitFor("a 10")
        screen = "b"; waitFor("b 10")
        assertEquals("the second screen had it from its first moment", 10, shown["b"])
        assertEquals(1, worked.get())
        revision = 2; waitFor("b 20")
        screen = "a"; waitFor("a 20")
        assertEquals(2, worked.get())
    }

    @Test
    fun aPictureButtonShowsItsNameWhenHeldAndThenDoesNothingElse() {
        var taps = 0
        compose.setContent { FieldTheme { IconTool(SketchIcons.fit, "Fit the drawing", { taps++ }) } }
        compose.onNodeWithText("Fit the drawing").assertDoesNotExist()
        compose.onNodeWithContentDescription("Fit the drawing").performTouchInput { longClick() }
        compose.mainClock.autoAdvance = false
        assertEquals("holding it is not a tap", 0, taps)
        compose.mainClock.autoAdvance = true
        compose.waitUntil(5_000) { runCatching { compose.onNodeWithText("Fit the drawing").assertDoesNotExist() }.isSuccess }
        compose.onNodeWithContentDescription("Fit the drawing").performClick()
        assertEquals(1, taps)
    }

    @Test
    fun aButtonSwitchedOffCantBeTapped() {
        var taps = 0
        compose.setContent { FieldTheme { ToolButton("Undo", { taps++ }, enabled = false) } }
        compose.onNodeWithText("Undo").assertIsNotEnabled().performTouchInput { down(center); up() }
        compose.waitForIdle()
        assertEquals(0, taps)
    }
}
