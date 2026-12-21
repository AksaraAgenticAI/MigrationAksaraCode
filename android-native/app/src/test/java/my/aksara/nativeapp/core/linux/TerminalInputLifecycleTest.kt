package my.aksara.nativeapp.core.linux

import android.view.KeyEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The terminal input lifecycle with the real [TerminalModifierLatch], beyond Ctrl+C: IME commits and composition,
 * duplicate and stale input, raw ACTION_MULTIPLE text, extra keys, focus moving to the composer and back.
 *
 * [Terminal] replays the order in which Termux terminal-view 0.118.0 consults its client (TerminalView.onKeyDown,
 * the InputConnection's commitText/finishComposingText and inputCodePoint), and the client calls the Cortex and
 * legacy terminals make. It records what reaches the shell. It is a faithful model of that order, not the platform
 * view: on-device behaviour still needs a physical check.
 */
class TerminalInputLifecycleTest {
    private class Terminal {
        val latch = TerminalModifierLatch()
        val shell = StringBuilder()
        private val editable = StringBuilder()

        // TerminalView.inputCodePoint: modifiers are read first, then client.onCodePoint, then the code is written.
        fun inputCodePoint(codePoint: Int, ctrlFromEvent: Boolean = false, altFromEvent: Boolean = false) {
            val ctrl = ctrlFromEvent || latch.ctrl
            val alt = altFromEvent || latch.alt
            latch.onCodePoint() // client.onCodePoint returns false: the view writes the character
            var code = codePoint
            if (ctrl && code in 'a'.code..'z'.code) code = code - 'a'.code + 1
            else if (ctrl && code in 'A'.code..'Z'.code) code = code - 'A'.code + 1
            if (alt) shell.append('\u001b')
            shell.appendCodePoint(code)
        }

        // TerminalView.onKeyDown for a key with a character (soft-keyboard key event or hardware key).
        fun keyDown(keyCode: Int, char: Char?, eventMeta: Int = 0, action: Int = KeyEvent.ACTION_DOWN, system: Boolean = false,
                    rawText: String = "") {
            val added = latch.keyMeta(action, keyCode, system) // client.onKeyDown
            if (added != null) { keyDown(keyCode, char, eventMeta or added, action, system, rawText); return } // re-delivered once
            if (system) return
            if (action == KeyEvent.ACTION_MULTIPLE && keyCode == KeyEvent.KEYCODE_UNKNOWN) { shell.append(rawText); return }
            val ctrl = eventMeta and KeyEvent.META_CTRL_ON != 0 || latch.ctrl
            val alt = eventMeta and KeyEvent.META_ALT_LEFT_ON != 0 || latch.alt
            when (keyCode) { // handleKeyCode: keys TerminalView turns into sequences itself
                KeyEvent.KEYCODE_ENTER -> { shell.append(if (alt) "\u001b\r" else "\r"); return }
                KeyEvent.KEYCODE_DPAD_UP -> { shell.append(if (ctrl) "\u001b[1;5A" else "\u001b[A"); return }
                KeyEvent.KEYCODE_TAB -> { shell.append('\t'); return }
            }
            char?.let { inputCodePoint(it.code, ctrl, alt) }
        }

        // The InputConnection: setComposingText keeps text in the editable; commit/finish send it once and clear it.
        fun setComposing(text: String) { editable.setLength(0); editable.append(text) }
        fun commitText(text: String) { editable.setLength(0); editable.append(text); send() }
        fun finishComposing() = send()
        private fun send() { editable.forEach { inputCodePoint(it.code) }; editable.setLength(0) }

        // Extra-key bar (Cortex extraKey / legacy extraKey) and composer focus (onFocused -> resetExtraModifiers).
        fun tapCtrl() = latch.toggleCtrl()
        fun tapAlt() = latch.toggleAlt()
        fun extraKey(keyCode: Int) {
            val meta = latch.takeMeta() // TerminalExtraKeys.dispatch(view, code, modifiers.takeMeta())
            keyDown(keyCode, null, meta)
        }
        fun focusComposer() = latch.release()
    }

    @Test fun repeatedCtrlCFromTheSoftKeyboardSendsEtxEveryTimeAndNoLetter() {
        val t = Terminal()
        repeat(5) { t.tapCtrl(); t.commitText("c") }
        assertEquals("\u0003".repeat(5), t.shell.toString())
        assertFalse(t.latch.engaged)
    }

    @Test fun ctrlAppliesOnlyToTheFirstCharacterOfAMultiCharacterCommit() {
        val t = Terminal()
        t.tapCtrl(); t.commitText("cd")
        assertEquals("\u0003d", t.shell.toString())
    }

    @Test fun compositionIsSentOnceOnCommitOrFinishAndNeverDuplicated() {
        val t = Terminal()
        t.setComposing("ls"); assertEquals("composing text is not sent", "", t.shell.toString())
        t.commitText("ls")
        t.finishComposing() // a finish after the commit has nothing left to send
        assertEquals("ls", t.shell.toString())
        t.setComposing("pwd"); t.finishComposing()
        assertEquals("lspwd", t.shell.toString())
    }

    @Test fun aLatchSetDuringCompositionAppliesToTheCommittedTextOnly() {
        val t = Terminal()
        t.setComposing("c"); t.tapCtrl(); t.commitText("c"); t.commitText("c")
        assertEquals("\u0003c", t.shell.toString())
    }

    @Test fun hardwareAndKeyEventInputUseTheLatchOnceThenTypePlainLetters() {
        val t = Terminal()
        t.tapCtrl(); t.keyDown(KeyEvent.KEYCODE_C, 'c'); t.keyDown(KeyEvent.KEYCODE_C, 'c')
        assertEquals("\u0003c", t.shell.toString())
        // A physical Ctrl held on a hardware keyboard works without the latch and does not engage it.
        t.keyDown(KeyEvent.KEYCODE_CTRL_LEFT, null); t.keyDown(KeyEvent.KEYCODE_C, 'c', TerminalModifierLatch.CTRL_META)
        assertEquals("\u0003c\u0003", t.shell.toString())
        assertFalse(t.latch.engaged)
    }

    @Test fun modifierAndSystemKeysDoNotConsumeOrInjectAnything() {
        val t = Terminal()
        t.tapCtrl()
        t.keyDown(KeyEvent.KEYCODE_SHIFT_LEFT, null); t.keyDown(KeyEvent.KEYCODE_VOLUME_DOWN, null, system = true)
        assertEquals("", t.shell.toString())
        assertTrue("still waiting for the key it modifies", t.latch.ctrl)
        t.commitText("c")
        assertEquals("\u0003", t.shell.toString())
    }

    @Test fun rawActionMultipleTextEndsTheLatchSoTheNextCharacterIsNotAControlCode() {
        val t = Terminal()
        t.tapCtrl()
        t.keyDown(KeyEvent.KEYCODE_UNKNOWN, null, action = KeyEvent.ACTION_MULTIPLE, rawText = "echo")
        t.commitText("c")
        assertEquals("echoc", t.shell.toString())
        assertFalse(t.latch.engaged)
    }

    @Test fun extraKeysCarryTheLatchToSpecialKeysOnceAndAltPrefixesEscape() {
        val t = Terminal()
        t.tapCtrl(); t.extraKey(KeyEvent.KEYCODE_DPAD_UP); t.extraKey(KeyEvent.KEYCODE_DPAD_UP)
        assertEquals("\u001b[1;5A\u001b[A", t.shell.toString())
        t.shell.setLength(0)
        t.tapAlt(); t.commitText("b"); t.commitText("b")
        assertEquals("\u001bbb", t.shell.toString())
    }

    @Test fun focusingTheComposerReleasesTheLatchAndTheTerminalReceivesNothing() {
        val t = Terminal()
        t.tapCtrl(); t.focusComposer()
        assertEquals("", t.shell.toString())
        // Back in the terminal, typing is plain: no stale Ctrl from before the composer had focus.
        t.commitText("c")
        assertEquals("c", t.shell.toString())
    }

    @Test fun ctrlTappedTwiceIsCancelledAndInjectsNothing() {
        val t = Terminal()
        t.tapCtrl(); t.tapCtrl(); t.commitText("c")
        assertEquals("c", t.shell.toString())
    }

    @Test fun keyMetaIsTheSameOneShotDecisionTheClientUses() {
        val latch = TerminalModifierLatch()
        assertEquals(null, latch.keyMeta(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_C, false))
        latch.toggleCtrl()
        assertEquals("key up never consumes", null, latch.keyMeta(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_C, false))
        assertEquals(TerminalModifierLatch.CTRL_META, latch.keyMeta(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_C, false))
        assertEquals("consumed", null, latch.keyMeta(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_C, false))
    }
}
