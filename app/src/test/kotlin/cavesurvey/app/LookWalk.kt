package cavesurvey.app

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performSemanticsAction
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
            if (look.layout == Setout.SIDE) tap("Shots").also { compose.runOnIdle { model.goToShots() } }
            else tap(if (screen == Screen.SurveyStats) "Back" else "Back to shots")
            settle()
            assertEquals("${look.id}: back from $name", Screen.Shots, model.screen)
            assertEquals("the survey stays open", survey, model.survey)
        }
        if (look.layout == Setout.SIDE) { tap("Stats"); assertEquals(Screen.SurveyStats, model.screen); compose.runOnIdle { model.goToShots() }; settle() }
    }

    /**
     * The Side by side look has no ring, no round button and no "more": everything an open survey can do
     * has a button of its own on the screen it belongs to, wholly in sight.
     */
    fun everyButtonIsInSight(w: Int, h: Int) {
        val sideways = w > h
        // By its place in the window, as some windows here are larger than the test's own screen.
        fun inSight(at: String, vararg names: String) = assertEquals("$at, $w x $h: not in sight", emptyList<String>(), names.filter { name ->
            val window = compose.onNodeWithTag(WINDOW).fetchSemanticsNode().positionInRoot
            compose.onAllNodes(hasClickAction() and (hasText(name) or hasContentDescription(name, substring = name.endsWith(" ")))).fetchSemanticsNodes().none {
                it.size.width >= 30 && it.size.height >= 30 && (it.positionInRoot - window).let { p -> p.x >= 0 && p.y >= 0 && p.x + it.size.width <= w && p.y + it.size.height <= h } }
        })
        fun all(screen: String, vararg names: String) {
            checks.show(LookCase(Looks.SIDE, "in sight", w, h, screen)); settle()
            val at = "$screen at $w x $h"
            inSight(screen, *names)
            assertTrue("$at: a round button", RING_BUTTONS.none(::shown))
            assertTrue("$at: a ring", compose.onAllNodes(hasTestTag(RING_TAG)).fetchSemanticsNodes().isEmpty())
        }
        val places = arrayOf("Shots", "Plot", "Sketch", "Stats", if (sideways) "Upright" else "Sideways")
        val plot = arrayOf("Plan", "Profile", "Projected", "3D", "Splays shown: tap to hide", "Station names shown: tap to hide", "Zoom in", "Zoom out", "Fit the drawing")
        all("shots", *places, "Back to surveys", "Survey details", "Splays shown: tap to hide", "Export", "Add a shot", "No instrument connected. Tap to connect.")
        all("plot", *places, *plot)
        button("Projected").performSemanticsAction(SemanticsActions.OnClick); settle(); inSight("projected", "−15°", "−5°", "+5°", "+15°", "Best")
        button("3D").performSemanticsAction(SemanticsActions.OnClick); settle(); inSight("3D", "Top", "Level", "Spin")
        all("sketch", *places, "Draw", "Erase", "Edit", "Select", "Move", "Undo", "Redo", "Plan", "Extended profile", "Projected profile", "Scraps: ", "Drawing settings",
            "Share this view as a picture", "Line joining ", "Smooth curves ", "Preset: ", "Weight: ", "Symbols: ", "All symbols ", "Wall", "Zoom in", "Zoom out", "Fit the drawing", "Paper size")
        all("stats", *places)
        all("surveys", "New survey", "Stats", "Import", "Look", "Allow sideways: turn the screen with the device", "SD card")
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

    private companion object { val RING_BUTTONS = listOf("Shot menu", "Plot menu", "Surveys menu", "Tools: ") }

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
