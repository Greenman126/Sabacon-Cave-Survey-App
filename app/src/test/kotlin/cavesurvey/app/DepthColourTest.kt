package cavesurvey.app

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.test.junit4.createComposeRule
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

/** The plot's stations coloured by depth: the colours of each look, and the switch on the ring. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [28], qualifiers = "w1920dp-h1080dp-land-mdpi")
class DepthColourTest {
    @get:Rule val compose = createComposeRule()

    @After fun backToClassic() { Field.look = Looks.CLASSIC }

    @Test
    fun deeperIsDarkerAndStillShowsInEveryLook() {
        fun contrast(a: Color, b: Color): Float { val x = a.luminance() + 0.05f; val y = b.luminance() + 0.05f; return maxOf(x, y) / minOf(x, y) }
        for (look in Looks.all.flatMap { listOfNotNull(it, it.dark) }) {
            val steps = (0..23).map { look.depthAt((it + 0.5) / 24) }
            for ((a, b) in steps.zipWithNext()) assertTrue("${look.id}: $a then $b", b.luminance() < a.luminance())
            for (c in steps) assertTrue("${look.id}: $c shows on the page", contrast(c, look.background) >= 3f)
            assertEquals(look.depth.first(), look.depthAt(-1.0)); assertEquals(look.depth.last(), look.depthAt(2.0))
        }
    }

    @Test
    fun theRingSwitchesItInEveryView() {
        val phone = OnAPhone(compose, LookSurveys::everyday)
        val m = phone.model
        if (m.depthColours) m.toggleDepthColours()
        compose.runOnUiThread { m.openPlot() }; phone.settle()
        phone.ring("Plot menu", "Color stations by depth")
        assertTrue(m.depthColours && phone.app.depthColours)
        for (view in listOf("Extended profile", "Projected profile", "3D view", "Plan")) phone.ring("Plot menu", view)
        phone.ring("Plot menu", "Stations colored by depth")
        assertFalse(m.depthColours || phone.app.depthColours)
    }
}
