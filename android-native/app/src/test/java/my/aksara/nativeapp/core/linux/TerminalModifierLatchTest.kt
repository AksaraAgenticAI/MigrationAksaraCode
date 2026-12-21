package my.aksara.nativeapp.core.linux

import android.view.KeyEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The Ctrl+C defect of build #754: an extra-key latch that was only read stayed engaged after ^C, so the next tap on
 * Ctrl switched it off and the following C reached the shell as a literal letter. The latch must be one-shot.
 */
class TerminalModifierLatchTest {
    @Test fun ctrlAppliesToExactlyOneCharacter() {
        val latch = TerminalModifierLatch()
        latch.toggleCtrl()
        assertTrue(latch.ctrl)
        // TerminalView reads the modifier for 'c' (sending ^C), then reports the character.
        latch.onCodePoint()
        assertFalse("the latch is released after the character it modified", latch.ctrl)
        assertFalse(latch.engaged)
    }

    @Test fun repeatedCtrlCInterruptsEveryTime() {
        val latch = TerminalModifierLatch()
        repeat(3) { attempt ->
            latch.toggleCtrl()
            assertTrue("attempt $attempt engages Ctrl, never toggles a stale latch off", latch.ctrl)
            latch.onCodePoint()
            assertFalse(latch.ctrl)
        }
    }

    @Test fun tappingCtrlTwiceCancelsWithoutConsumingInput() {
        val latch = TerminalModifierLatch()
        latch.toggleCtrl(); latch.toggleCtrl()
        assertFalse(latch.engaged)
    }

    @Test fun extraKeyTakesLatchedModifiersOnce() {
        val latch = TerminalModifierLatch()
        latch.toggleCtrl(); latch.toggleAlt()
        val meta = latch.takeMeta()
        assertEquals(TerminalModifierLatch.CTRL_META or TerminalModifierLatch.ALT_META, meta)
        assertTrue(meta and KeyEvent.META_CTRL_ON != 0)
        assertTrue("Termux reads left Alt for the ESC prefix", meta and KeyEvent.META_ALT_LEFT_ON != 0)
        assertFalse(latch.engaged)
        assertEquals("nothing latched, nothing added", 0, latch.takeMeta())
    }

    @Test fun releaseClearsBothModifiers() {
        val latch = TerminalModifierLatch()
        latch.toggleAlt(); latch.toggleCtrl()
        latch.release()
        assertFalse(latch.ctrl); assertFalse(latch.alt)
    }

    @Test fun modifierAndSystemKeysNeverConsumeTheLatch() {
        for (key in listOf(KeyEvent.KEYCODE_SHIFT_LEFT, KeyEvent.KEYCODE_SHIFT_RIGHT, KeyEvent.KEYCODE_CTRL_LEFT,
            KeyEvent.KEYCODE_ALT_LEFT, KeyEvent.KEYCODE_META_LEFT, KeyEvent.KEYCODE_CAPS_LOCK, KeyEvent.KEYCODE_UNKNOWN))
            assertFalse("$key", TerminalModifierLatch.consumes(key, system = false))
        assertFalse("Back / volume", TerminalModifierLatch.consumes(KeyEvent.KEYCODE_BACK, system = true))
        for (key in listOf(KeyEvent.KEYCODE_C, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_DEL, KeyEvent.KEYCODE_TAB,
            KeyEvent.KEYCODE_ESCAPE, KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_FORWARD_DEL))
            assertTrue("$key", TerminalModifierLatch.consumes(key, system = false))
    }

    @Test fun extraKeysMapToRealKeyCodesAndNothingElse() {
        assertEquals(KeyEvent.KEYCODE_ESCAPE, TerminalExtraKeys.keyCode("Esc"))
        assertEquals(KeyEvent.KEYCODE_ESCAPE, TerminalExtraKeys.keyCode("ESC"))
        assertEquals(KeyEvent.KEYCODE_TAB, TerminalExtraKeys.keyCode("Tab"))
        assertEquals(KeyEvent.KEYCODE_ENTER, TerminalExtraKeys.keyCode("ENTER"))
        assertEquals(KeyEvent.KEYCODE_DPAD_UP, TerminalExtraKeys.keyCode("↑"))
        assertEquals(KeyEvent.KEYCODE_DPAD_LEFT, TerminalExtraKeys.keyCode("←"))
        assertEquals(KeyEvent.KEYCODE_PAGE_UP, TerminalExtraKeys.keyCode("PgUp"))
        assertEquals(KeyEvent.KEYCODE_MOVE_END, TerminalExtraKeys.keyCode("End"))
        assertEquals(KeyEvent.KEYCODE_INSERT, TerminalExtraKeys.keyCode("Ins"))
        assertEquals(KeyEvent.KEYCODE_FORWARD_DEL, TerminalExtraKeys.keyCode("Del"))
        // Modifiers and unknown labels are not keys to send.
        for (label in listOf("Ctrl", "Alt", "Keyboard", "ROOT", "")) assertNull(label, TerminalExtraKeys.keyCode(label))
    }
}
