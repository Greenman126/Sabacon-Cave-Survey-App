package cavesurvey.app

import androidx.compose.ui.test.junit4.createComposeRule
import cavesurvey.core.ShotsAt
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** From a station on the plot to its shots, and back to the whole list. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [28], qualifiers = "w1920dp-h1080dp-land-mdpi")
class StationShotsTest {
    @get:Rule val compose = createComposeRule()

    @After fun backToClassic() { Field.look = Looks.CLASSIC }

    @Test
    fun aStationsShotsAloneThenTheWholeListAtThatStation() {
        val phone = OnAPhone(compose, LookSurveys::long)
        val m = phone.model
        // Splays hidden from the list are still what a station's shots are about.
        if (m.showSplays) m.toggleSplays()
        phone.settle()
        assertTrue("the list is at its newest shot", phone.count("60") > 0 && !phone.shows("Shots at"))
        compose.runOnUiThread { m.showShotsAt(ShotsAt("20")) }
        phone.settle()
        assertTrue(phone.shows("Shots at 20: 2 legs, 2 splays"))
        assertEquals("only its own two legs", listOf(1, 1, 0, 0), listOf("19", "21", "18", "60").map { phone.count(it) })
        phone.press("Show all")
        assertFalse(phone.shows("Shots at"))
        assertNull(m.looking)
        assertTrue("the whole list opens at the station", phone.count("20") > 0 && phone.count("22") > 0 && phone.count("60") == 0)
        // Anything else that opens, and any new shot, ends it.
        compose.runOnUiThread { m.showShotsAt(ShotsAt("20")); m.openPlot() }
        phone.settle()
        assertTrue("the plot opens on that station", phone.shows("Shots at 20"))
        phone.press("Shots at 20")
        assertTrue(phone.shows("Shots at 20: 2 legs"))
        compose.runOnUiThread { m.addManual("61", "62", 5.0, 10.0, 0.0, null) }
        phone.waitFor("the new shot on the screen") { phone.count("62") > 0 }
        assertNull(m.looking)
    }

    @Test
    fun aTapOnThePlotPicksTheStation() {
        val phone = OnAPhone(compose, LookSurveys::everyday)
        phone.ring("Shot menu", "Lineplot")
        assertFalse(phone.shows("Shots at"))
        // Wherever the stations lie, a sweep of taps finds one.
        sweep@ for (y in 200..800 step 40) for (x in 30..390 step 40) {
            phone.tap(PLOT_TAG, x.toFloat(), y.toFloat())
            if (phone.shows("Shots at")) break@sweep
        }
        assertTrue(phone.shows("Shots at"))
        phone.press("Shots at")
        assertEquals(Screen.Shots, phone.model.screen)
        assertTrue(phone.shows("Show all"))
    }
}
