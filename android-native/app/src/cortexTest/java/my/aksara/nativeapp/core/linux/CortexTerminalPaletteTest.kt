package my.aksara.nativeapp.core.linux

import com.termux.terminal.TerminalColors
import com.termux.terminal.TerminalEmulator
import com.termux.terminal.TerminalOutput
import com.termux.terminal.TextStyle
import org.junit.After
import org.junit.Assert.*
import org.junit.Test

/** The actual pinned Termux escape-sequence parser and cell style encoding,
 * not a simulated palette array. No Android view/device claim. */
class CortexTerminalPaletteTest {
    private val owner=CortexTerminalPalette.Owner()
    private val scheme=TerminalColors.COLOR_SCHEME.mDefaultColors
    private val initial=scheme.copyOf()
    private val fg=TextStyle.COLOR_INDEX_FOREGROUND
    private val bg=TextStyle.COLOR_INDEX_BACKGROUND
    private val cursor=TextStyle.COLOR_INDEX_CURSOR
    private val black=0xFF000000.toInt()
    private val white=0xFFFFFFFF.toInt()
    private val cream=0xFFF5F1EB.toInt()
    private val dark=0xFF101010.toInt()

    private fun emulator()=TerminalEmulator(object:TerminalOutput(){
        override fun write(data:ByteArray,offset:Int,count:Int) {}
        override fun titleChanged(oldTitle:String?,newTitle:String?) {}
        override fun onCopyTextToClipboard(text:String?) {}
        override fun onPasteTextFromClipboard() {}
        override fun onBell() {}
        override fun onColorsChanged() {}
    },20,5,100,null)
    private fun TerminalEmulator.input(text:String){ val bytes=text.toByteArray();append(bytes,bytes.size) }
    private val TerminalEmulator.palette get()=mColors.mCurrentColors
    private fun apply(ink:Int,vararg live:TerminalEmulator,theme:String="default",brightness:Float=.8f) {
        owner.apply(scheme,live.map{it.palette},CortexTerminalPalette.appearance(theme,ink,brightness))
    }
    @After fun restore(){initial.copyInto(scheme)}

    @Test fun liveDefaultInkUpdatesExistingAndFutureSessionsWithoutRecreatingEmulators() {
        val main=emulator()
        val other=emulator()
        main.input("Ubuntu")
        apply(black,main,other)
        for(session in listOf(main,other,emulator())){
            assertEquals(black,session.palette[fg])
            assertEquals(black,session.palette[cursor])
            assertEquals(cream,session.palette[bg])
            assertEquals(0xFFB3001B.toInt(),session.palette[CortexTerminalPalette.SIGNATURE_INDEX])
            assertEquals(0xFFB3001B.toInt(),session.palette[CortexTerminalPalette.STATUS_INDEX])
            assertEquals(0,owner.viewBackground(scheme,session.palette))
        }
        val oldCell=main.screen.getStyleAt(0,0)
        val colour=0xFF294E89.toInt()
        apply(colour,main,other)
        assertEquals(colour,main.palette[fg])
        assertEquals(colour,main.palette[cursor])
        assertEquals(oldCell,main.screen.getStyleAt(0,0))
        assertEquals(fg,TextStyle.decodeForeColor(oldCell))
        assertEquals("Ubuntu",main.getSelectedText(0,0,5,0))
    }

    @Test fun oscOverridesSurviveSwatchAndThemeChangesAndResetUsesNewHostDefaults() {
        val active=emulator()
        val idle=emulator()
        apply(white,active,idle,brightness=.2f)
        active.input("]10;#119933]11;#112233]12;#AA55FF")
        active.input("]4;1;#ABCDEF]4;88;#101ABC")
        val preserved=active.palette.copyOf()
        apply(black,active,idle)
        for(index in listOf(fg,bg,cursor,1,88))assertEquals(preserved[index],active.palette[index])
        assertEquals(0xFF112233.toInt(),owner.viewBackground(scheme,active.palette))
        assertEquals(black,idle.palette[fg])
        assertEquals(black,idle.palette[cursor])
        active.input("]110]111]112]104;1;88")
        for(index in listOf(fg,bg,cursor,1,88))assertEquals(scheme[index],active.palette[index])
        assertEquals(0,owner.viewBackground(scheme,active.palette))
        active.reset()
        assertArrayEquals(scheme,active.palette)
    }

    @Test fun knownProgramOverrideSurvivesHostMatchingItsValue() {
        val terminal=emulator()
        val program=0xFF007744.toInt()
        apply(white,terminal)
        terminal.input("\u001b]10;#007744\u0007")
        owner.observe(scheme,terminal.palette)
        apply(program,terminal)
        assertEquals(program,terminal.palette[fg])
        apply(black,terminal)
        assertEquals(program,terminal.palette[fg])
        assertEquals(black,terminal.palette[cursor])
        terminal.input("\u001b]110\u0007")
        owner.observe(scheme,terminal.palette)
        assertEquals(black,terminal.palette[fg])
        apply(white,terminal)
        assertEquals(white,terminal.palette[fg])
    }

    @Test fun sgrExplicitIndexedAndRgbAndInverseCellsAreNotRewritten() {
        val terminal=emulator()
        apply(white,terminal,brightness=.2f)
        terminal.input("A[31;44mB[38;2;1;2;3;48;2;4;5;6mC[0;7mD")
        val before=(0..3).map{terminal.screen.getStyleAt(0,it)}
        val unmanaged=terminal.palette[200]
        apply(black,terminal)
        assertEquals(before,(0..3).map{terminal.screen.getStyleAt(0,it)})
        assertEquals(1,TextStyle.decodeForeColor(before[1]))
        assertEquals(4,TextStyle.decodeBackColor(before[1]))
        assertEquals(0xFF010203.toInt(),TextStyle.decodeForeColor(before[2]))
        assertEquals(0xFF040506.toInt(),TextStyle.decodeBackColor(before[2]))
        assertTrue(TextStyle.decodeEffect(before[3]) and TextStyle.CHARACTER_ATTRIBUTE_INVERSE!=0)
        assertEquals(bg,TextStyle.decodeBackColor(before[3]))
        assertEquals(cream,terminal.palette[bg]) // reverse text contrasts with black
        assertEquals(unmanaged,terminal.palette[200])
        apply(white,terminal,theme="dark",brightness=.2f)
        assertEquals(dark,terminal.palette[bg])
        assertEquals(white,terminal.palette[cursor])
    }
}
