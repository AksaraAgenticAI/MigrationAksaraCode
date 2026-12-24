package my.aksara.nativeapp

import android.content.Context
import android.graphics.Rect
import android.os.SystemClock
import androidx.compose.runtime.snapshots.SnapshotStateMap
import androidx.test.uiautomator.By
import com.termux.terminal.TerminalSession
import com.termux.view.TerminalView
import java.util.regex.Pattern
import kotlin.math.abs
import my.aksara.nativeapp.core.linux.CortexPreviewViewModel
import my.aksara.nativeapp.core.linux.CortexSessionOwner
import my.aksara.nativeapp.core.linux.CortexSlot
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

/**
 * Where the command composer is in the real Code workspace, with a live terminal. The terminal runs Android's own shell,
 * because Ubuntu is ARM64 only; the screen, terminal view, composer and keyboard are the shipped ones.
 */
class CortexComposerPositionTest {
    private val aksara=AppOnScreen()
    private lateinit var cortex:CortexPreviewViewModel
    private lateinit var shell:TerminalSession
    private val input by lazy{aksara.app.getSharedPreferences("cortex_input",Context.MODE_PRIVATE)}
    private val paste=By.desc("Paste command")
    private val enter=By.desc(Pattern.compile("Enter.*"))
    private val island=By.desc("Aksara Dynamic Island")

    @Suppress("UNCHECKED_CAST")
    private fun sessions()=CortexPreviewViewModel::class.java.getDeclaredField("sessions").apply{isAccessible=true}.get(cortex) as SnapshotStateMap<CortexSlot,TerminalSession>

    @Before fun start(){
        input.edit().putBoolean("extra_keys",false).commit()
        aksara.useFixedKeyboard()
        aksara.open()
        aksara.main{
            cortex=CortexSessionOwner.model(aksara.app)
            shell=TerminalSession("/system/bin/sh","/",arrayOf("sh"),arrayOf("TERM=xterm-256color","PATH=/system/bin"),200,cortex)
            sessions()[CortexSlot.MAIN]=shell
        }
    }
    @After fun stop(){
        // A session that was never drawn has process ID 0, and the terminal library would send its kill to this whole process.
        if(::shell.isInitialized)aksara.main{sessions().remove(CortexSlot.MAIN);if(shell.pid>0)shell.finishIfRunning()}
        input.edit().remove("extra_keys").commit()
        aksara.close()
    }
    private fun code(){
        aksara.tap(By.text("Code")){aksara.view(TerminalView::class.java)!=null}
        aksara.see(paste);aksara.see(enter)
        // The island's greeting stays for eight seconds after launch and takes a row above the terminal. Positions are
        // compared without it; no new greeting starts while Code is open.
        aksara.until("the launch greeting has left the island"){aksara.find(island)==null}
    }
    private fun terminal():Rect{
        val at=IntArray(2);val view=aksara.view(TerminalView::class.java)!!
        return aksara.main{view.getLocationOnScreen(at);Rect(at[0],at[1],at[0]+view.width,at[1]+view.height)}
    }
    /** The composer row, from its two buttons. */
    private fun dock():Rect=Rect(aksara.see(paste).visibleBounds).apply{union(aksara.see(enter).visibleBounds)}
    /**
     * Waits until the workspace has stood still for a second with the island away. Work in the background, such as Dreaming
     * Memory, can bring the island back at any time, and its row is reserved before its text appears and until it has left.
     */
    private fun settled(what:String,test:(Rect,Rect)->Boolean):Pair<Rect,Rect>{
        var last:Pair<Rect,Rect>?=null
        var since=0L
        aksara.until(what,detail={"terminal=${last?.first} composer=${last?.second} keyboard=${aksara.keyboardHeight()} island=${aksara.find(island)!=null} screen=${aksara.device.displayHeight}"}){
            // One look can take longer than a second on a slow emulator, and the island can leave during it. The second
            // therefore starts at the first measurement that was made after the island was seen to be away.
            if(aksara.find(island)!=null){last=null;false}
            else{
                val now=terminal() to dock();val time=SystemClock.uptimeMillis()
                if(now!=last){last=now;since=time}
                time-since>=1_000&&test(now.first,now.second)
            }
        }
        return last!!
    }
    private fun aboveDock(terminal:Rect,dock:Rect)=terminal.bottom<=dock.top&&terminal.top<dock.top

    @Test fun theComposerIsAtTheBottomAndTheTerminalFillsTheSpaceAboveIt(){
        val chat=aksara.see(aksara.composer).visibleBounds
        code()
        val height=aksara.device.displayHeight
        val (terminal,dock)=settled("the terminal ends above the composer",::aboveDock)
        val header=aksara.see(By.text("Code")).visibleBounds
        aksara.shot("code-composer")
        assertTrue("In the lowest part of the screen: $dock of $height",dock.top>height*.8f)
        assertTrue("Level with Main Chat: $chat, $dock",abs(chat.centerY()-dock.centerY())<=16*aksara.dp)
        assertTrue("The terminal starts below the header: $header, $terminal",terminal.top>=header.bottom)
        assertTrue("No empty band between them: $terminal, $dock",dock.top-terminal.bottom<=32*aksara.dp)
        assertTrue("The terminal has most of the screen: $terminal of $height",terminal.height()>height*.55f)
        assertTrue("As wide as the workspace",terminal.width()>aksara.device.displayWidth*.8f)
    }

    @Test fun theComposerRidesOnTheKeyboardAndReturnsToTheSamePlace(){
        code()
        val height=aksara.device.displayHeight
        val closed=settled("the terminal ends above the composer",::aboveDock)
        repeat(2){
            aksara.tap(By.clazz("android.widget.EditText")){aksara.keyboardHeight()>0}
            val open=settled("composer above the keyboard, terminal above the composer"){terminal,dock->
                dock.bottom<=height-aksara.keyboardHeight()&&aboveDock(terminal,dock)&&dock.top<closed.second.top}
            aksara.shot("code-composer-keyboard")
            val gap=height-aksara.keyboardHeight()-open.second.bottom
            assertTrue("It rests on the keyboard, $gap px above it",gap<=64*aksara.dp)
            assertEquals("Only the bottom of the terminal moves",closed.first.top,open.first.top)
            aksara.device.pressBack()
            aksara.until("the keyboard closes"){aksara.keyboardHeight()==0}
            assertEquals(closed,settled("back in place"){terminal,dock->terminal==closed.first&&dock==closed.second})
        }
    }

    @Test fun extraKeysStandBetweenTheTerminalAndTheComposer(){
        input.edit().putBoolean("extra_keys",true).commit()
        aksara.show()
        code()
        val (terminal,dock)=settled("the terminal ends above the composer",::aboveDock)
        for(key in listOf("Esc","Show terminal keyboard")){
            val at=aksara.see(By.desc(key)).visibleBounds
            assertTrue("$key: terminal $terminal, key $at, composer $dock",at.top>=terminal.bottom&&at.bottom<=dock.top)
        }
    }
}
