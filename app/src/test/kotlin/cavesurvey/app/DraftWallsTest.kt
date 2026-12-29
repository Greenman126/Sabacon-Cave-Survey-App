package cavesurvey.app

import androidx.compose.ui.test.junit4.createComposeRule
import cavesurvey.core.sketch.SketchView
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Draft walls are shown and hidden from the sketch's ring, remembered, and never become part of the sketch. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [28], qualifiers = "w1920dp-h1080dp-land-mdpi")
class DraftWallsTest {
    @get:Rule val compose = createComposeRule()

    @After fun backToClassic() { Field.look = Looks.CLASSIC }

    @Test
    fun shownFromTheRingAndNeverSaved() {
        val phone = OnAPhone(compose, LookSurveys::everyday)
        val m = phone.model
        if (m.draftWalls) m.toggleDraftWalls()
        compose.runOnUiThread { m.openSketch() }; phone.settle()
        phone.press("Tools: "); phone.press("Views, scraps"); phone.press("Draft walls from the splays")
        assertTrue(m.draftWalls && phone.app.draftWalls)
        for (v in listOf(SketchView.PROFILE, SketchView.PROJECTED, SketchView.PLAN)) { compose.runOnUiThread { m.sketchView = v }; phone.settle() }
        assertEquals("nothing drawn", 0, m.sketch(SketchView.PLAN)!!.items.size)
        phone.press("Tools: "); phone.press("Views, scraps"); phone.press("Draft walls shown")
        assertFalse(m.draftWalls || phone.app.draftWalls)
    }
}
