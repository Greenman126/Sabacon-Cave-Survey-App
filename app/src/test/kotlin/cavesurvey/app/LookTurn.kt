package cavesurvey.app

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performSemanticsAction
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue

/**
 * The device held upright and turned. Upright, the shot screen is the shots and nothing beside them;
 * turned, what was on the screen is still there: the place in the list, the view of the plot, the
 * sketch as it was left.
 */
class LookTurn(
    private val compose: ComposeContentTestRule, private val model: AppModel, private val checks: LookChecks,
    /** Runs what waits for the main thread, such as a shot being saved. */
    private val pump: () -> Unit,
) {
    private fun settle() = repeat(3) { compose.waitForIdle(); pump(); compose.waitForIdle() }
    private fun turn(w: Int, h: Int, keyboard: Int = 0) { checks.resize(w, h, keyboard); settle() }
    private fun has(tag: String) = compose.onAllNodes(hasTestTag(tag)).fetchSemanticsNodes().isNotEmpty()
    private fun shown(name: String) = compose.onAllNodes(hasText(name) or hasContentDescription(name)).fetchSemanticsNodes().isNotEmpty()
    /** Presses a button by its action, as some windows here are larger than the test's own screen. */
    private fun tap(name: String) {
        compose.onNode(hasClickAction() and (hasText(name) or hasContentDescription(name))).performSemanticsAction(SemanticsActions.OnClick); settle()
    }

    private fun SemanticsNode.left() = positionInRoot.x
    private fun SemanticsNode.top() = positionInRoot.y
    private fun table() = compose.onAllNodes(hasTestTag(SHOTS_TAG)).fetchSemanticsNodes().single()
    private fun scrollTo(index: Int) { compose.onNode(hasScrollToIndexAction() and hasAnyAncestor(hasTestTag(SHOTS_TAG))).performScrollToIndex(index); settle() }

    /** The rows wholly on the screen, top to bottom, each as its first three words: from, to, length. */
    private fun rows(): List<String> {
        val list = compose.onNode(hasScrollToIndexAction() and hasAnyAncestor(hasTestTag(SHOTS_TAG))).fetchSemanticsNode()
        return compose.onAllNodes(hasClickAction() and hasAnyAncestor(hasTestTag(SHOTS_TAG))).fetchSemanticsNodes()
            .filter { it.size.width > 200 && it.top() >= list.top() - 1 && it.top() + it.size.height <= list.top() + list.size.height + 1 }
            .sortedBy { it.top() }
            .map { n -> n.config.getOrNull(SemanticsProperties.Text)?.take(3)?.joinToString(" ") { it.text } ?: "" }
    }

    /** Upright, nothing stands beside or under the shots, however large the screen; nor does the keyboard coming up change that. */
    fun uprightIsOnlyTheShots(look: Look) {
        for ((w, h) in UPRIGHT) {
            checks.show(LookCase(look, "upright", w, h, "shots")); settle()
            for (keyboard in listOf(0, h * 45 / 100)) {
                turn(w, h, keyboard)
                val at = "${look.id}, $w x $h upright, keyboard $keyboard"
                assertTrue("$at: no shots", has(SHOTS_TAG))
                assertTrue("$at: a plot is there too", !has(PLOT_TAG))
                assertTrue("$at: a sketch is there too", !has(SKETCH_CANVAS_TAG))
                assertTrue("$at: the figures are there too", !shown("Statistics") || look.layout == Setout.CLASSIC)
                assertEquals("$at: the list's width", w, table().size.width)
            }
        }
    }

    /** Sideways the Side by side look has its panes, and they come and go as the device is turned. */
    fun panesComeAndGo() {
        checks.show(LookCase(Looks.SIDE, "turned", 924, 1480, "shots")); settle()
        repeat(2) {
            turn(1480, 924); assertTrue("sideways, the plot is beside the list", has(SHOTS_TAG) && has(PLOT_TAG))
            turn(924, 1480); assertTrue("upright, only the list", has(SHOTS_TAG) && !has(PLOT_TAG))
        }
    }

    /** From a small phone up, sideways means the list and something beside it; the list can be put away and brought back. */
    fun everyPhoneSidewaysHasTwoPanes() {
        for ((w, h) in listOf(740 to 336, 840 to 363, 891 to 411, 960 to 600, 1280 to 800)) {
            checks.show(LookCase(Looks.SIDE, "sideways", w, h, "shots")); settle()
            assertTrue("$w x $h: the list and the plot", has(SHOTS_TAG) && has(PLOT_TAG))
            tap("Shots"); assertTrue("$w x $h: the plot alone", !has(SHOTS_TAG) && has(PLOT_TAG))
            tap("Shots"); assertTrue("$w x $h: both again", has(SHOTS_TAG) && has(PLOT_TAG))
            tap("Sketch"); assertEquals("$w x $h: the list beside the sketch", h >= 480, has(SHOTS_TAG)); assertTrue(has(SKETCH_CANVAS_TAG))
            tap("Shots"); assertEquals("$w x $h: its button changes that", h < 480, has(SHOTS_TAG)); assertTrue(has(SKETCH_CANVAS_TAG))
            val before = checks.turns
            tap("Upright"); assertEquals("$w x $h: Upright turns the screen", before + 1, checks.turns)
        }
        checks.show(LookCase(Looks.SIDE, "upright", 411, 891, "plot")); settle()
        val before = checks.turns
        tap("Sideways"); assertEquals("Sideways turns the screen", before + 1, checks.turns)
    }

    /** Someone reading the middle of the list, turning the device and back: the same shot is at the top. */
    fun thePlaceInTheListStays(look: Look) {
        for ((w, h) in turned(look)) {
            checks.show(LookCase(look, "turned", w, h, "shots")); settle()
            scrollTo(70)
            val top = rows().first()
            repeat(2) {
                turn(h, w); assertEquals("${look.id}, $w x $h turned sideways: the top row", top, rows().first())
                turn(w, h); assertEquals("${look.id}, $w x $h turned back: the top row", top, rows().first())
            }
        }
    }

    /** Someone taking shots has the newest at the foot of the list, and still has it after a turn; then the next one comes into view. */
    fun theNewestShotStaysInView(look: Look) {
        for ((w, h) in turned(look)) {
            checks.show(LookCase(look, "turned", w, h, "shots")); settle()
            val newest = rows().last()
            repeat(2) {
                turn(h, w); assertEquals("${look.id}, $w x $h turned sideways: the newest shot", newest, rows().last())
                turn(w, h); assertEquals("${look.id}, $w x $h turned back: the newest shot", newest, rows().last())
            }
            val n = model.survey!!.shots.last { it.isLeg }.to!!.toInt()
            scrollTo(20); turn(h, w)
            compose.runOnUiThread { model.addManual("$n", "${n + 1}", 9.0, 45.0, 1.0, null) }
            val until = System.currentTimeMillis() + 5_000
            while (rows().lastOrNull()?.startsWith("$n ${n + 1}") != true && System.currentTimeMillis() < until) { settle(); Thread.sleep(10) }
            assertTrue("${look.id}, $w x $h: a new shot comes into view, not ${rows().lastOrNull()}", rows().last().startsWith("$n ${n + 1}"))
        }
    }

    /** The plot's view and the sketch's open panel, in the Side by side look, where both change places when it turns. */
    fun theOtherScreensStayAsTheyWere() {
        for ((w, h) in listOf(411 to 891, 800 to 1280, 924 to 1480)) {
            checks.show(LookCase(Looks.SIDE, "turned", w, h, "plot")); settle()
            tap("3D"); assertTrue(shown("Spin"))
            turn(h, w); assertTrue("$w x $h sideways: the plot is still in 3D", shown("Spin"))
            turn(w, h); assertTrue("$w x $h turned back: the plot is still in 3D", shown("Spin"))
            checks.show(LookCase(Looks.SIDE, "turned", w, h, "sketch")); settle()
            tap("Drawing settings"); assertTrue(shown(PANEL))
            turn(h, w); assertTrue("$w x $h sideways: the sketch is as it was", shown(PANEL))
            turn(w, h); assertTrue("$w x $h turned back: the sketch is as it was", shown(PANEL))
        }
    }

    /** Reading an old shot beside the plot, with a turn that puts the list away: it comes back at the same place. */
    fun aListPutAwayKeepsItsPlace() {
        checks.show(LookCase(Looks.SIDE, "turned", 1480, 924, "plot")); settle()
        scrollTo(70)
        val top = rows().first()
        turn(924, 1480); assertTrue("upright, the plot has the screen", !has(SHOTS_TAG) && has(PLOT_TAG))
        turn(1480, 924); assertEquals("the top row", top, rows().first())
        tap("Shots"); assertTrue(!has(SHOTS_TAG))
        tap("Shots"); assertEquals("shut and opened again: the top row", top, rows().first())
    }

    /** A ring open while the device turns: its round button has moved, so the ring shuts. */
    fun aTurnShutsTheRing() {
        for ((screen, puck) in listOf("shots" to "Shot menu", "plot" to "Plot menu")) {
            checks.show(LookCase(Looks.RADIAL, "turned", 411, 891, screen)); settle()
            tap(puck); assertTrue(has(RING_TAG))
            turn(891, 411); assertTrue("$screen: the ring is shut", !has(RING_TAG))
            tap(puck); assertTrue("$screen: and opens again", has(RING_TAG))
        }
    }

    /** The windows that are turned. Big buttons leaves a small phone sideways no room for a list at all, so it starts at the next size. */
    private fun turned(look: Look) = UPRIGHT.take(5).drop(if (look.layout == Setout.BIG) 1 else 0)

    companion object {
        /** Upright windows from a small phone's to a laptop screen stood on its end. */
        val UPRIGHT = listOf(360 to 640, 411 to 891, 600 to 960, 800 to 1280, 924 to 1480, 1080 to 1920)
        private const val PANEL = "Pen only"
    }
}
