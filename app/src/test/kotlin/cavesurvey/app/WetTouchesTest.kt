package cavesurvey.app

import android.view.KeyEvent
import android.view.MotionEvent
import android.view.MotionEvent.ACTION_CANCEL
import android.view.MotionEvent.ACTION_DOWN
import android.view.MotionEvent.ACTION_MOVE
import android.view.MotionEvent.ACTION_POINTER_DOWN
import android.view.MotionEvent.ACTION_UP
import android.view.MotionEvent.TOOL_TYPE_FINGER
import android.view.MotionEvent.TOOL_TYPE_MOUSE
import android.view.MotionEvent.TOOL_TYPE_STYLUS
import androidx.compose.ui.geometry.Offset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Android's own touches and keys, with the screen locked against water and not. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class WetTouchesTest {
    private val lock = WetLock().apply { laidOut(Offset(40f, 800f), 300f, 35f) }
    private val wet = WetTouches(lock)
    private var now = 1000L
    private var began = 0L

    private fun send(action: Int, first: Offset, second: Offset? = null, tool: Int = TOOL_TYPE_FINGER): Boolean {
        val at = listOfNotNull(first, second)
        now += 10
        if (action == ACTION_DOWN) began = now
        val props = Array(at.size) { i -> MotionEvent.PointerProperties().apply { id = i; toolType = tool } }
        val coords = Array(at.size) { i -> MotionEvent.PointerCoords().apply { x = at[i].x; y = at[i].y; pressure = 1f; size = 1f } }
        val e = MotionEvent.obtain(began, now, action, at.size, props, coords, 0, 0, 1f, 1f, 0, 0, 0, 0)
        return try { wet.takes(e) } finally { e.recycle() }
    }

    private fun key(code: Int, action: Int, heldFor: Long): Boolean = wet.takes(KeyEvent(5000, 5000 + heldFor, action, code, if (heldFor > 400) 1 else 0))

    @Test
    fun unlockedEverythingGoesThrough() {
        assertFalse(send(ACTION_DOWN, Offset(40f, 800f))); assertFalse(send(ACTION_MOVE, Offset(90f, 800f))); assertFalse(send(ACTION_UP, Offset(90f, 800f)))
        assertFalse(key(KeyEvent.KEYCODE_VOLUME_UP, KeyEvent.ACTION_DOWN, 2000))
    }

    @Test
    fun lockedNoFingerGetsThroughButThePenDoes() {
        lock.lock()
        assertTrue(send(ACTION_DOWN, Offset(200f, 300f))); assertTrue(send(ACTION_MOVE, Offset(210f, 300f))); assertTrue(send(ACTION_UP, Offset(210f, 300f)))
        for (tool in listOf(TOOL_TYPE_STYLUS, TOOL_TYPE_MOUSE)) {
            assertFalse(send(ACTION_DOWN, Offset(200f, 300f), tool = tool)); assertFalse(send(ACTION_MOVE, Offset(210f, 300f), tool = tool)); assertFalse(send(ACTION_UP, Offset(210f, 300f), tool = tool))
        }
        assertTrue(lock.on)
        // The finger that opens it isn't seen by the screen, right to its end.
        assertTrue(send(ACTION_DOWN, Offset(40f, 800f)))
        for (x in 60..340 step 20) assertTrue(send(ACTION_MOVE, Offset(x.toFloat(), 800f)))
        assertFalse(lock.on)
        assertTrue(send(ACTION_UP, Offset(340f, 800f)))
        assertFalse("the next one is the screen's again", send(ACTION_DOWN, Offset(200f, 300f)))
    }

    @Test
    fun aDropLyingOnTheScreenDoesNotStopTheFinger() {
        lock.lock()
        val drop = Offset(200f, 300f)
        send(ACTION_DOWN, drop)
        send(ACTION_POINTER_DOWN or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT), drop, Offset(40f, 800f))
        for (x in 60..340 step 20) assertTrue(send(ACTION_MOVE, drop, Offset(x.toFloat(), 800f)))
        assertFalse(lock.on)
    }

    @Test
    fun aTouchBegunBeforeTheLockIsFinished() {
        assertFalse(send(ACTION_DOWN, Offset(200f, 300f)))
        lock.lock()
        assertFalse(send(ACTION_MOVE, Offset(210f, 300f))); assertFalse("the screen hears it lift", send(ACTION_UP, Offset(210f, 300f)))
        assertTrue(send(ACTION_DOWN, Offset(200f, 300f))); assertTrue(send(ACTION_CANCEL, Offset(200f, 300f)))
    }

    @Test
    fun aVolumeKeyHeldOpensItAndATapOnOneDoesNot() {
        lock.lock()
        assertTrue(key(KeyEvent.KEYCODE_VOLUME_DOWN, KeyEvent.ACTION_DOWN, 0)); assertTrue(key(KeyEvent.KEYCODE_VOLUME_DOWN, KeyEvent.ACTION_UP, 90))
        assertTrue(lock.on)
        assertFalse("another key is the screen's", key(KeyEvent.KEYCODE_A, KeyEvent.ACTION_DOWN, 0))
        assertEquals(listOf(true, true, true), listOf(0L, 600L, 1200L).map { key(KeyEvent.KEYCODE_VOLUME_UP, KeyEvent.ACTION_DOWN, it) })
        assertTrue(lock.on)
        assertTrue(key(KeyEvent.KEYCODE_VOLUME_UP, KeyEvent.ACTION_DOWN, 1550)); assertFalse(lock.on)
        assertTrue("still held: the volume stays", key(KeyEvent.KEYCODE_VOLUME_UP, KeyEvent.ACTION_DOWN, 1650)); assertTrue(key(KeyEvent.KEYCODE_VOLUME_UP, KeyEvent.ACTION_UP, 1700))
        assertFalse(key(KeyEvent.KEYCODE_VOLUME_UP, KeyEvent.ACTION_DOWN, 0))
    }
}
