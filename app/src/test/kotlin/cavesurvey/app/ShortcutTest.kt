package cavesurvey.app

import android.view.KeyEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The keys of a real keyboard. */
class ShortcutTest {
    @Test
    fun eachKeyDoesOneThing() {
        for (s in Shortcut.entries) assertEquals(s, Shortcut.of(s.key, s.ctrl))
        assertEquals("no two share a key", Shortcut.entries.size, Shortcut.entries.map { it.key to it.ctrl }.toSet().size)
    }

    @Test
    fun aKeyWithCtrlIsAnotherKey() {
        // Ctrl+S, Ctrl+N and the like belong to Android or to nothing, never to the letter alone.
        for (s in Shortcut.entries) assertNull("$s", Shortcut.of(s.key, !s.ctrl))
    }

    @Test
    fun otherWaysToTheSameThing() {
        assertEquals(Shortcut.REDO, Shortcut.of(KeyEvent.KEYCODE_Z, ctrl = true, shift = true))
        assertEquals(Shortcut.ZOOM_IN, Shortcut.of(KeyEvent.KEYCODE_PLUS, ctrl = false))
        assertEquals(Shortcut.ZOOM_IN, Shortcut.of(KeyEvent.KEYCODE_NUMPAD_ADD, ctrl = false))
        assertEquals(Shortcut.ZOOM_OUT, Shortcut.of(KeyEvent.KEYCODE_NUMPAD_SUBTRACT, ctrl = false))
        assertNull(Shortcut.of(KeyEvent.KEYCODE_A, ctrl = false))
    }

    @Test
    fun theNewestPartOfTheScreenGetsTheKeyFirst() {
        val got = ArrayList<String>()
        val under = { s: Shortcut -> got += "under $s"; true }
        val over = { s: Shortcut -> if (s == Shortcut.UNDO) { got += "over $s"; true } else false }
        Shortcuts.add(under); Shortcuts.add(over)
        try { Shortcuts.send(Shortcut.UNDO); Shortcuts.send(Shortcut.PLOT) } finally { Shortcuts.remove(over); Shortcuts.remove(under) }
        assertEquals(listOf("over UNDO", "under PLOT"), got)
        assertEquals("nothing left behind", false, Shortcuts.send(Shortcut.UNDO))
    }
}
