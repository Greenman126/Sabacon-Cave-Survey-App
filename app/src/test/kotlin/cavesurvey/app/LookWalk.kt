package cavesurvey.app

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performTextInput
import cavesurvey.core.ShotKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue

/** A person using each look: taps on what its screens show, by the names they show. */
class LookWalk(
    private val compose: ComposeContentTestRule, private val model: AppModel, private val checks: LookChecks,
    /** Runs what waits for the main thread, such as a shot being saved. */
    private val pump: () -> Unit,
) {

    /** The button with this name or description, on the screen and not in a menu that is shut. */
    private fun button(name: String): SemanticsNodeInteraction = compose.onNode(hasClickAction() and (hasText(name) or hasContentDescription(name)))
    private fun tap(name: String) { button(name).assertIsDisplayed().performClick(); settle() }
    private fun settle() { compose.waitForIdle(); pump(); compose.waitForIdle() }
    private fun waitFor(what: String, done: () -> Boolean) {
        val until = System.currentTimeMillis() + 5_000
        while (!done() && System.currentTimeMillis() < until) { settle(); Thread.sleep(10) }
        assertTrue(what, done())
    }
    private fun shown(name: String) = compose.onAllNodes(hasText(name, substring = true) or hasContentDescription(name, substring = true)).fetchSemanticsNodes().isNotEmpty()

    /** Every screen can be reached from the shot list and left again, without the survey closing. */
    fun everyScreenIsATapAway(look: Look, w: Int, h: Int) {
        checks.show(LookCase(look, "walk", w, h, "shots"))
        val survey = model.survey
        val ways = when (look.layout) {
            Setout.CLASSIC, Setout.RADIAL -> listOf("Lineplot" to Screen.Plot, "Sketch" to Screen.Sketch, "Statistics" to Screen.SurveyStats)
            // The map is the shot screen itself, so it has no button of its own.
            Setout.MAP -> listOf("Sketch" to Screen.Sketch)
            else -> listOf("Plot" to Screen.Plot, "Sketch" to Screen.Sketch)
        }
        for ((name, screen) in ways) {
            // The Radial look's buttons are on a ring.
            if (look.layout == Setout.RADIAL) tap("Shot menu")
            tap(name); assertEquals("${look.id}: $name", screen, model.screen)
            if (look.layout == Setout.SIDE && !(w < 600 && screen == Screen.Sketch)) tap("Shots").also { compose.runOnIdle { model.goToShots() } }
            else tap(if (screen == Screen.SurveyStats) "Back" else "Back to shots")
            settle()
            assertEquals("${look.id}: back from $name", Screen.Shots, model.screen)
            assertEquals("the survey stays open", survey, model.survey)
        }
        if (look.layout == Setout.SIDE) { tap("Stats"); assertEquals(Screen.SurveyStats, model.screen); compose.runOnIdle { model.goToShots() }; settle() }
    }

    /** A shot typed in with the keyboard's own Next and Done keys, no other tap needed. */
    fun aShotCanBeTypedIn(look: Look, w: Int, h: Int) {
        checks.show(LookCase(look, "walk", w, h, "shots"))
        val before = model.survey!!.shots.size
        if (look.layout == Setout.RADIAL) tap("Shot menu")
        tap(if (look.layout == Setout.BIG || look.layout == Setout.MAP) "Add" else "Add a shot")
        assertTrue("the form opened", shown("Type a shot in"))
        fun field(name: String) = compose.onNode(hasSetTextAction() and hasText(name, substring = true))
        field("Distance").performClick(); field("Distance").performTextInput("12.5"); field("Distance").performImeAction()
        field("Azimuth").performTextInput("271"); field("Azimuth").performImeAction()
        field("Inclination").performTextInput("-7"); field("Inclination").performImeAction()
        field("Comment").performTextInput("typed"); field("Comment").performImeAction()
        waitFor("the shot was added") { model.survey!!.shots.size > before }
        val shot = model.survey!!.shots.last()
        assertEquals("one shot was added", before + 1, model.survey!!.shots.size)
        assertEquals(ShotKind.MANUAL, shot.kind); assertEquals(271.0, shot.azimuth, 1e-9); assertEquals(-7.0, shot.clino, 1e-9); assertEquals("typed", shot.comment)
        waitFor("the form closed") { !shown("Type a shot in") }
        // The newest shot is on the screen in every look: in the list, or read back in large numbers.
        waitFor("${look.id} doesn't show the new shot") { shown("271.0") }
    }

    /** The Radial plot's own views: turned and tipped from the ring, which stays open for the next step. */
    fun theRingTurnsThePlot(w: Int, h: Int) {
        fun facing() = compose.onAllNodes(hasText("Facing ", substring = true)).fetchSemanticsNodes().firstNotNullOf { n ->
            n.config[SemanticsProperties.Text].firstNotNullOfOrNull { Regex("Facing (\\d+)°").find(it.text) } }.groupValues[1].toInt()
        checks.show(LookCase(Looks.RADIAL, "turning", w, h, "plot")); settle()
        checks.press("Plot menu"); checks.press("3D view"); settle()
        assertTrue("no bar of buttons", !shown("Spin")); assertTrue("tipped a little to start with", shown("looking 30° down"))
        checks.press("Plot menu")
        checks.press("Look straight down"); settle(); assertTrue(shown("Facing 000°")); assertTrue(shown("looking 90° down"))
        checks.press("Look from the side"); settle(); assertTrue("the ring stayed open, and it looks level", shown("looking 0° down"))
        // It never comes to rest while it turns, so the clock is moved by hand.
        compose.mainClock.autoAdvance = false
        checks.press("Turn slowly"); repeat(60) { compose.mainClock.advanceTimeByFrame() }
        assertTrue("it turns by itself", facing() in 5..60)
        checks.press("Turning: tap to stop"); compose.mainClock.advanceTimeByFrame()
        compose.mainClock.autoAdvance = true; settle()
        checks.press("Projected profile"); settle(); assertTrue("no steps beside the dial", !shown("+15°"))
        checks.press("Plot menu")
        val best = facing()
        checks.press("Face 5° more"); checks.press("Face 5° more"); settle(); assertEquals((best + 10) % 360, facing())
        checks.press("Face 5° less"); settle(); assertEquals((best + 5) % 360, facing())
        checks.press("Best"); settle(); assertEquals(best, facing())
    }

    /** The number keys go from screen to screen, and the sketch answers its own keys. */
    fun theKeyboardWorks(look: Look, w: Int, h: Int) {
        checks.show(LookCase(look, "walk", w, h, "shots"))
        fun key(k: Shortcut): Boolean { var used = false; compose.runOnIdle { used = Shortcuts.send(k) }; settle(); return used }
        for ((k, screen) in listOf(Shortcut.PLOT to Screen.Plot, Shortcut.SKETCH to Screen.Sketch, Shortcut.STATS to Screen.SurveyStats, Shortcut.SHOTS to Screen.Shots)) {
            assertTrue("${look.id}: $k", key(k)); assertEquals("${look.id}: $k", screen, model.screen)
        }
        key(Shortcut.SKETCH)
        for (k in listOf(Shortcut.ERASE, Shortcut.SELECT, Shortcut.MOVE, Shortcut.ZOOM_IN, Shortcut.ZOOM_OUT, Shortcut.FIT, Shortcut.UNDO, Shortcut.REDO, Shortcut.DRAW)) assertTrue("${look.id}: $k", key(k))
        key(Shortcut.PLOT); assertTrue("${look.id}: zoom the plot", key(Shortcut.ZOOM_IN))
        assertTrue("${look.id}: the sketch's keys end with it", !key(Shortcut.ERASE))
        key(Shortcut.SHOTS); assertTrue(key(Shortcut.NEW_SHOT)); assertTrue("${look.id}: N opens the form", shown("Type a shot in"))
    }
}
