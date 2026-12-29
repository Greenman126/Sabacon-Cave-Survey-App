package cavesurvey.app

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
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
import kotlin.random.Random

/** What opens the wet screen lock and what doesn't, and where its slider is. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [28], qualifiers = "w1920dp-h1080dp-land-mdpi")
class WetLockTest {
    @get:Rule val compose = createComposeRule()

    @After fun backToClassic() { Field.look = Looks.CLASSIC }

    private val rest = Offset(40f, 800f)
    private fun locked() = WetLock().apply { laidOut(rest, 300f, 35f); lock() }

    /** Slides finger [id] from the knob in steps of [step], [drift] down for each; stops at [to] of the way. */
    private fun WetLock.slide(id: Int = 0, step: Float = 20f, to: Float = 1f, drift: Float = 0f): WetLock {
        assertTrue(down(id, rest + Offset(6f, -4f)))
        var x = 0f; var y = 0f
        while (x < 300f * to && on) { x += step; y += drift; move(id, rest + Offset(6f + x, -4f + y)) }
        up(id)
        return this
    }

    @Test
    fun aPullAllTheWayOpensIt() {
        assertFalse("slowly", locked().slide(step = 2f).on)
        assertFalse("in a hurry", locked().slide(step = 90f).on)
        assertFalse("a little down as it goes", locked().slide(drift = 2f).on)
        val short = locked().slide(to = 0.8f)
        assertTrue("not far enough", short.on); assertEquals("and the knob goes back", 0f, short.slid)
        assertFalse(short.slide().on)
    }

    @Test
    fun waterDoesNot() {
        locked().let { l -> assertFalse("a touch elsewhere", l.down(1, Offset(200f, 400f))); l.move(1, Offset(340f, 800f)); assertTrue(l.on) }
        // A drop on the knob, and the next one at the far end, read as one finger.
        locked().let { l -> l.down(1, rest); l.move(1, rest + Offset(300f, 0f)); assertTrue(l.on); l.move(1, rest + Offset(305f, 0f)); assertTrue("not picked up again", l.on) }
        locked().let { l -> l.slide(drift = 12f); assertTrue("off the slider", l.on) }
        // Drops all over the screen for ten minutes, some running down it.
        val r = Random(5); val l = locked()
        for (drop in 0 until 6000) {
            var at = Offset(r.nextFloat() * 411, r.nextFloat() * 891); val id = drop % 3
            l.down(id, at)
            repeat(r.nextInt(12)) { at += Offset(r.nextFloat() * 6 - 3, r.nextFloat() * 14); l.move(id, at) }
            if (r.nextInt(4) > 0) l.up(id)
        }
        assertTrue(l.on)
        // A finger still opens it with drops landing round it.
        l.letGo(); assertTrue(l.down(7, rest)); for (x in 0..300 step 10) { l.move(7, rest + Offset(x.toFloat(), 0f)); l.move(1, Offset(r.nextFloat() * 411, 300f)) }
        assertFalse(l.on)
    }

    @Test
    fun theSliderIsAlongTheBottomWhereAFingerFindsIt() {
        val phone = OnAPhone(compose, LookSurveys::everyday)
        val lock = phone.model.lock
        fun shown() = compose.onAllNodesWithTag(LOCK_TAG).fetchSemanticsNodes().isNotEmpty()
        fun place(tag: String = LOCK_TAG) = compose.onNodeWithTag(tag).fetchSemanticsNode().let { Rect(it.positionInWindow, Size(it.size.width.toFloat(), it.size.height.toFloat())) }
        assertFalse(shown())
        phone.ring("Shot menu", "Lock the screen")
        assertTrue(lock.on && shown() && phone.shows("Slide to unlock"))
        val box = place()
        val window = place(WINDOW)
        assertTrue("at the bottom, across the window: $box", box.bottom > window.bottom - 20 && box.bottom < window.bottom && box.width > 380)
        compose.runOnUiThread {
            assertTrue(lock.down(0, Offset(box.left + 30, box.center.y)))
            var x = box.left + 30; while (x < box.right - 25) { x += 15; lock.move(0, Offset(x, box.center.y)) }
            lock.up(0)
        }
        phone.settle()
        assertFalse(lock.on || shown())

        // On the sketch it leaves the corners to the pen, and a screen reader can open it.
        compose.runOnUiThread { phone.model.openSketch() }; phone.settle()
        phone.press("Tools: "); phone.press("Views, scraps"); phone.press("Lock the screen")
        val small = place()
        assertTrue("$small", small.left > window.left + 64 && small.right < window.right - 64)
        phone.press("Screen locked against water")
        assertFalse(lock.on || shown())
    }
}
