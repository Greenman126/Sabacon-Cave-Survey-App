package cavesurvey.app

import android.view.KeyEvent
import android.view.MotionEvent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEvent
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.isPrimaryPressed
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.pointerInput
import kotlin.math.pow

/** What a key on a real keyboard does (a Chromebook, a tablet's keyboard cover). */
enum class Shortcut(val label: String, val key: Int, val ctrl: Boolean = false) {
    NEW_SHOT("Add a shot", KeyEvent.KEYCODE_N),
    SHOTS("Shot list", KeyEvent.KEYCODE_1),
    PLOT("Lineplot", KeyEvent.KEYCODE_2),
    SKETCH("Sketch", KeyEvent.KEYCODE_3),
    STATS("Statistics", KeyEvent.KEYCODE_4),
    UNDO("Undo in the sketch", KeyEvent.KEYCODE_Z, ctrl = true),
    REDO("Redo in the sketch", KeyEvent.KEYCODE_Y, ctrl = true),
    ZOOM_IN("Zoom in", KeyEvent.KEYCODE_EQUALS),
    ZOOM_OUT("Zoom out", KeyEvent.KEYCODE_MINUS),
    FIT("Fit the drawing", KeyEvent.KEYCODE_0),
    DRAW("Sketch: draw", KeyEvent.KEYCODE_D),
    ERASE("Sketch: erase", KeyEvent.KEYCODE_E),
    SELECT("Sketch: select", KeyEvent.KEYCODE_S),
    MOVE("Sketch: move", KeyEvent.KEYCODE_M),
    ;

    companion object {
        fun of(code: Int, ctrl: Boolean, shift: Boolean = false): Shortcut? = when {
            ctrl && shift && code == KeyEvent.KEYCODE_Z -> REDO
            // The number pad's keys, and plus with or without shift.
            !ctrl && (code == KeyEvent.KEYCODE_PLUS || code == KeyEvent.KEYCODE_NUMPAD_ADD) -> ZOOM_IN
            !ctrl && code == KeyEvent.KEYCODE_NUMPAD_SUBTRACT -> ZOOM_OUT
            else -> entries.firstOrNull { it.key == code && it.ctrl == ctrl }
        }
    }
}

/**
 * Whether a pen's side button is held, for an event from a pen. Compose counts Android's first pen
 * button as a primary one and the second as a secondary, so either means a button is down; the tip
 * alone sets none (see Android's MotionEvent.BUTTON_PRIMARY).
 */
val PointerEvent.penButton: Boolean get() = buttons.isPrimaryPressed || buttons.isSecondaryPressed

/**
 * A Samsung S Pen with its side button held sends actions of its own (211 down, 212 up, 213 move,
 * 214 cancel) in place of Android's, which nothing else understands: the press never arrives and the
 * lift neither. Gives such an event back as the ordinary one, with its button still down in its
 * button state; null for every other event. The caller recycles it.
 */
fun plainPen(e: MotionEvent): MotionEvent? {
    val plain = when (e.actionMasked) {
        211 -> MotionEvent.ACTION_DOWN
        212 -> MotionEvent.ACTION_UP
        213 -> MotionEvent.ACTION_MOVE
        214 -> MotionEvent.ACTION_CANCEL
        else -> return null
    }
    return MotionEvent.obtain(e).apply { action = plain }
}

/** Passes keys to whatever is on the screen: the newest part that wants a key gets it. */
object Shortcuts {
    private val handlers = ArrayList<(Shortcut) -> Boolean>()
    fun send(s: Shortcut): Boolean = handlers.asReversed().toList().any { it(s) }
    internal fun add(h: (Shortcut) -> Boolean) { handlers += h }
    internal fun remove(h: (Shortcut) -> Boolean) { handlers -= h }
}

/** While this is on the screen, [handle] gets the keys; it answers whether it used one. */
@Composable
fun OnShortcut(handle: (Shortcut) -> Boolean) {
    val now by rememberUpdatedState(handle)
    DisposableEffect(Unit) {
        val h: (Shortcut) -> Boolean = { now(it) }
        Shortcuts.add(h)
        onDispose { Shortcuts.remove(h) }
    }
}

/** A mouse wheel or touchpad scroll zooms at the pointer, as maps do: [onZoom] gets how much, and where. */
fun Modifier.wheelZoom(onZoom: (Float, Offset) -> Unit): Modifier = pointerInput(Unit) {
    awaitPointerEventScope {
        while (true) {
            val event = awaitPointerEvent()
            if (event.type != PointerEventType.Scroll) continue
            val change = event.changes.firstOrNull() ?: continue
            // One notch is 1; touchpads send many small steps.
            val turn = change.scrollDelta.y.coerceIn(-3f, 3f)
            if (turn != 0f) { onZoom(1.2f.pow(-turn), change.position); change.consume() }
        }
    }
}
