package my.aksara.nativeapp.feature.chat

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.io.File

class AutonomousOpenCodeProgressTest {
    private val emit:(String,String)->Unit={_,_->}
    private fun event(progress:AutonomousOpenCodeProgress,source:String)=progress.accept(JSONObject(source),emit)
    private fun tool(progress:AutonomousOpenCodeProgress,id:String,state:String)=
        event(progress,"""{"type":"tool_use","part":{"callID":"$id","tool":"bash","state":{"status":"$state"}}}""")
    private fun stop(progress:AutonomousOpenCodeProgress)=event(progress,"""{"type":"step_finish","part":{"reason":"stop"}}""")

    @Test fun requiresTerminalAndAllDistinctToolCalls(){
        val progress=AutonomousOpenCodeProgress()
        tool(progress,"first","running")
        tool(progress,"second","running")
        tool(progress,"first","completed")
        stop(progress)
        assertFalse(progress.complete())
        progress.finish(emit)
        assertFalse(progress.complete())
        tool(progress,"second","completed")
        assertTrue(progress.complete())
    }

    @Test fun newStepInvalidatesOldTerminalAndFatalErrorCannotBeOverwritten(){
        val progress=AutonomousOpenCodeProgress()
        stop(progress)
        assertTrue(progress.complete())
        event(progress,"""{"type":"step_start"}""")
        assertFalse(progress.complete())
        event(progress,"""{"type":"error"}""")
        stop(progress)
        assertFalse(progress.complete())
    }

    @Test fun onlyAcceptsUnterminatedJsonAtFinalDrain(){
        val progress=AutonomousOpenCodeProgress()
        val file=File.createTempFile("opencode-events",".jsonl")
        try {
            file.writeText("""{"type":"text","part":{"text":"Hasil sebenar"}}"""+ "\n"+"""{"type":"step_finish","part":{"reason":"stop"}}""")
            progress.drain(file,emit)
            assertEquals("Hasil sebenar",progress.finalText())
            assertFalse(progress.complete())
            progress.drain(file,emit,final=true)
            assertTrue(progress.complete())
        } finally {file.delete()}
    }

    @Test fun unidentifiedPendingToolCannotBeClearedByAnotherCall(){
        val progress=AutonomousOpenCodeProgress()
        event(progress,"""{"type":"tool_use","part":{"tool":"bash","state":{"status":"running"}}}""")
        tool(progress,"other","completed")
        stop(progress)
        assertFalse(progress.complete())
    }

    @Test fun contentFilterIsNotSuccessfulCompletion(){
        val progress=AutonomousOpenCodeProgress()
        event(progress,"""{"type":"step_finish","part":{"reason":"content-filter"}}""")
        stop(progress)
        assertFalse(progress.complete())
    }
}
