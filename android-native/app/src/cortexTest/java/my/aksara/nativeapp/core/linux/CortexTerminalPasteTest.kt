package my.aksara.nativeapp.core.linux

import com.termux.terminal.TerminalEmulator
import com.termux.terminal.TerminalOutput
import com.termux.terminal.TextStyle
import org.junit.Assert.*
import org.junit.Test

/** What Bash 5.2 writes for one pasted command longer than the 40 columns it has, shown in the terminal the app uses. */
class CortexTerminalPasteTest {
    private object Nowhere:TerminalOutput() {
        override fun write(data:ByteArray,offset:Int,count:Int){}
        override fun titleChanged(oldTitle:String?,newTitle:String?){}
        override fun onCopyTextToClipboard(text:String?){}
        override fun onPasteTextFromClipboard(){}
        override fun onBell(){}
        override fun onColorsChanged(){}
    }
    /** Blank cells drawn in inverse video: the white blocks. */
    private fun blocks(pasted:String):Int {
        val terminal=TerminalEmulator(Nowhere,40,3,50,null)
        val bytes=("\r\n\r\n❯ "+pasted).toByteArray()
        terminal.append(bytes,bytes.size)
        val screen=terminal.screen
        return (-screen.activeTranscriptRows until 3).sumOf{row->
            val text=screen.getSelectedText(0,row,40,row).orEmpty()
            (text.length until 40).count{TextStyle.decodeEffect(screen.getStyleAt(row,it)) and TextStyle.CHARACTER_ATTRIBUTE_INVERSE!=0}
        }
    }
    @Test fun aPasteLeavesNoWhiteBlocksWithoutTheActiveRegion() {
        // At the last row a wrap scrolls, and the new row takes the colour that is on: inverse.
        assertTrue("the fault itself",blocks("\u001b[7mfor b in 1 2; do echo \$b && echo \"padam aa\u001b[27m\u001b[7ma\u001b[27m\u001b[7maa \$b\"; done\u001b[27m")>0)
        assertEquals(0,blocks("for b in 1 2; do echo \$b && echo \"padam aaaaa \$b\"; done"))
    }
}
