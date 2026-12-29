package cavesurvey.app

import android.view.KeyEvent
import android.view.MotionEvent
import androidx.compose.ui.geometry.Offset

/**
 * Stands between Android and the app's window while the screen is locked against water: fingers go to
 * the [lock] and no further, a pen and a mouse go through as always.
 */
class WetTouches(private val lock: WetLock) {
    /** A touch that began before the lock goes on to its end, so nothing on the screen is left held down. */
    private var passing = false
    /** One that began under the lock never reaches the screen, even once it has opened it. */
    private var kept = false

    /** Whether [e] is the lock's, and the app isn't to see it. */
    fun takes(e: MotionEvent): Boolean {
        val i = e.actionIndex
        if (e.actionMasked == MotionEvent.ACTION_DOWN) {
            val at = Offset(e.getX(i), e.getY(i))
            // A pen may take the knob as well; anywhere else it goes on working.
            kept = lock.on && (lock.down(e.getPointerId(i), at) || e.getToolType(i) == MotionEvent.TOOL_TYPE_FINGER || e.getToolType(i) == MotionEvent.TOOL_TYPE_UNKNOWN)
            passing = !kept
            return kept
        }
        val mine = kept || (lock.on && !passing)
        if (mine) when (e.actionMasked) {
            MotionEvent.ACTION_POINTER_DOWN -> lock.down(e.getPointerId(i), Offset(e.getX(i), e.getY(i)))
            MotionEvent.ACTION_MOVE -> for (k in 0 until e.pointerCount) lock.move(e.getPointerId(k), Offset(e.getX(k), e.getY(k)))
            MotionEvent.ACTION_POINTER_UP -> lock.up(e.getPointerId(i))
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> lock.letGo()
        }
        if (e.actionMasked == MotionEvent.ACTION_UP || e.actionMasked == MotionEvent.ACTION_CANCEL) { kept = false; passing = false }
        return mine
    }

    private var heldKey = 0

    /** While locked, a volume key held for [WetLock.HOLD_MS] opens the lock, and doesn't change the volume. */
    fun takes(e: KeyEvent): Boolean {
        if (e.keyCode != KeyEvent.KEYCODE_VOLUME_UP && e.keyCode != KeyEvent.KEYCODE_VOLUME_DOWN) return false
        // The rest of the press that opened it is the lock's as well.
        if (!lock.on) { val rest = heldKey == e.keyCode; if (e.action == KeyEvent.ACTION_UP) heldKey = 0; return rest }
        heldKey = if (e.action == KeyEvent.ACTION_DOWN) e.keyCode else 0
        // Android repeats a held key; how long it has been down is in each repeat.
        if (e.action == KeyEvent.ACTION_DOWN && e.eventTime - e.downTime >= WetLock.HOLD_MS) lock.unlock()
        return true
    }
}
