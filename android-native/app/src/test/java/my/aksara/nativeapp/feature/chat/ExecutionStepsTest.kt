package my.aksara.nativeapp.feature.chat

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import my.aksara.nativeapp.core.design.OrbGeometry
import my.aksara.nativeapp.core.design.OrbShape
import my.aksara.nativeapp.core.storage.Message
import org.junit.Assert.*
import org.junit.Test

class ExecutionStepsTest {
    private var now=1_000L
    private val state=ChatStateFlow(MutableStateFlow(ChatState())){now}
    private fun at(ms:Long,change:(ChatState)->ChatState){now=ms;state.update(change)}
    private fun begin()=at(1_000){it.copy(busy=true,responsePhase="saving",operationStartedElapsedMs=1_000)}
    private val steps get()=state.value.executionSteps.map{Triple(it.key,it.outcome,it.durationMs(now))}

    @Test fun everyRealStageIsListedWithItsMeasuredTime() {
        begin()
        at(1_200){it.copy(responsePhase="connecting")}
        at(1_900){it.copy(responsePhase="streaming")}
        // Text arriving is not a new step.
        at(2_000){it.copy(lastFirstTokenMs=5)}
        now=3_000
        assertEquals(listOf(Triple("saving",StepOutcome.DONE,200L),Triple("connecting",StepOutcome.DONE,700L),Triple("streaming",StepOutcome.RUNNING,1_100L)),steps)
        at(4_000){it.copy(responsePhase="finalizing")}
        at(4_100){it.copy(busy=false,responsePhase="idle")}
        assertTrue("nothing is kept once the answer is complete",steps.isEmpty())
    }

    @Test fun toolsAreStepsOfTheirOwnAndKeepTheirName() {
        begin()
        at(1_100){it.copy(responsePhase="native_tool",executionTools=mapOf("mcp.x.find" to "queued"),executionToolNames=mapOf("mcp.x.find" to ("Server" to "find_file")))}
        at(1_500){it.copy(executionTools=mapOf("mcp.x.find" to "running"))}
        at(1_800){it.copy(executionTools=mapOf("mcp.x.find" to "returned","today.weather" to "failed"))}
        at(1_900){it.copy(responsePhase="streaming")}
        val shown=ExecutionSteps.visible(state.value.executionSteps)
        assertEquals("the general stage gives way to the tools it ran",listOf("saving","mcp.x.find","today.weather","streaming"),shown.map{it.key})
        assertEquals(listOf(StepOutcome.DONE,StepOutcome.DONE,StepOutcome.FAILED,StepOutcome.RUNNING),shown.map{it.outcome})
        assertEquals("Server · Find file",executionStepLabel(shown[1],true))
        assertEquals(700L,shown[1].durationMs(now))
        assertEquals("Weather",executionStepLabel(shown[2],true))
    }

    @Test fun aRefusedRouteIsRedAndTheAnswerGoesOn() {
        begin()
        at(1_100){it.copy(responsePhase="connecting")}
        at(1_600){ExecutionSteps.refused(it,true,now).copy(responsePhase="provider_connecting")}
        at(1_700){ExecutionSteps.refused(it,false,now).copy(responsePhase="provider_connecting")}
        assertEquals(listOf(StepOutcome.DONE,StepOutcome.TIMED_OUT,StepOutcome.FAILED,StepOutcome.RUNNING),steps.map{it.second})
    }

    @Test fun stoppingIsGreyNotRedAndStaysUntilDismissed() {
        begin()
        at(1_100){it.copy(responsePhase="streaming")}
        val answer=Message("a","assistant","",incomplete=true,failureClass="cancelled")
        at(1_500){it.copy(busy=false,responsePhase="idle",error="stopped",messages=listOf(answer))}
        assertEquals(Triple("streaming",StepOutcome.STOPPED,400L),steps.last())
        at(9_000){it.copy(error=null)}
        assertTrue(steps.isEmpty())
    }

    @Test fun anInterruptedAnswerThatWasSavedDoesNotSayThatSavingFailed() {
        val answer=Message("a","assistant","half",incomplete=true,failureClass="transport")
        fun fail(){begin();at(1_100){it.copy(responsePhase="streaming")};at(1_500){it.copy(error="cut off",messages=listOf(answer))}
            at(1_600){it.copy(responsePhase="finalizing")}}
        fail()
        at(1_700){it.copy(busy=false,responsePhase="idle")}
        assertEquals(Triple("finalizing",StepOutcome.DONE,100L),steps.last())
        at(9_000){it.copy(error=null)}
        fail()
        at(1_650){ExecutionSteps.refused(it,false,now).copy(responsePhase="idle")}
        at(1_700){it.copy(busy=false,responsePhase="idle")}
        assertEquals("a save that did fail stays red",StepOutcome.FAILED,steps.last().second)
    }

    @Test fun aNewTurnStartsWithAnEmptyList() {
        begin()
        at(1_500){it.copy(busy=false,responsePhase="idle",error="failed",messages=listOf(Message("a","assistant","",incomplete=true,failureClass="backend")))}
        assertEquals(StepOutcome.FAILED,steps.single().second)
        at(5_000){it.copy(busy=true,responsePhase="saving",error=null,operationStartedElapsedMs=5_000)}
        assertEquals(listOf(Triple("saving",StepOutcome.RUNNING,0L)),steps)
    }

    @Test fun plainWordsNeverHideWhatThePersonMustRead() {
        for(phase in listOf("saving","context","semantic_intent","connecting","provider_connecting"))assertEquals("Thinking",ThoughtState.of(phase)?.label(true))
        assertEquals(listOf("Mencari","Mengingat","Bekerja","Menulis"),listOf("researching","recall","native_tool","streaming").map{ThoughtState.of(it)?.label(false)})
        for(phase in listOf("local_preparing","local_loading","embedding_install","finalizing","reflecting"))assertNull(phase,ThoughtState.of(phase))
        assertEquals("Loading local model",chatOperationStatus(ChatState(busy=true,responsePhase="local_loading"),true))
        val approval=ChatState(busy=true,responsePhase="native_tool",executionTools=mapOf("mcp.x.find" to "queued"))
        assertEquals("Awaiting Tool Approval",chatOperationStatus(approval,true))
        assertNull(chatThought(approval))
    }

    @Test fun durationsAreReadable() {
        assertEquals(listOf("0.4 s","9.9 s","12 s","01:05"),listOf(400L,9_900L,12_345L,65_000L).map(::executionStepDuration))
        assertEquals("Timed out",executionStepNote(StepOutcome.TIMED_OUT,true))
        assertNull(executionStepNote(StepOutcome.DONE,true))
    }

    @Test fun everyOrbShapeStaysInsideItsCircleAndLoopsWithoutAJump() {
        val start=FloatArray(OrbGeometry.DOTS*OrbGeometry.STRIDE);val end=start.copyOf();val any=start.copyOf()
        for(shape in OrbShape.entries){
            for(t in 0..20){
                OrbGeometry.fill(shape,t/20f,any)
                for(i in 0 until OrbGeometry.DOTS){
                    assertTrue("$shape",kotlin.math.hypot(any[i*3],any[i*3+1])<=1.26f)
                    assertTrue("$shape",any[i*3+2] in 0f..1f)
                }
            }
            OrbGeometry.fill(shape,0f,start);OrbGeometry.fill(shape,1f,end)
            for(i in start.indices)assertEquals("$shape $i",start[i],end[i],.01f)
        }
    }

    @Test fun mediaPositionMovesOnlyWhilePlaying() {
        val media=IslandMedia("Song",playing=true,durationMs=10_000,positionMs=2_000,updatedAtMs=1_000,speed=2f)
        assertEquals(4_000L,media.position(2_000))
        assertEquals("never past the end",10_000L,media.position(60_000))
        assertEquals(2_000L,media.copy(playing=false).position(9_000))
        assertEquals("at double speed",1_500L,media.millisUntil(5_000,1_000))
        assertNull("a paused song reaches nothing",media.copy(playing=false).millisUntil(5_000,1_000))
    }

    @Test fun aTappedLineIsWhereTheSongGoesOn() {
        val asked=mutableListOf<Long>();val song=IslandMedia("Song",playing=true,positionMs=5_000,updatedAtMs=1,durationMs=90_000)
        try {
            SongOnStage.controls=IslandMediaControls(null,{},{},{},{asked+=it})
            SongOnStage.song=song;SongOnStage.goTo(30_000,0);assertTrue("this player cannot be moved",asked.isEmpty());assertEquals(song,SongOnStage.song)
            SongOnStage.song=song.copy(canSeek=true);SongOnStage.goTo(30_000,0)
            assertEquals(listOf(30_000L),asked);assertEquals(30_000L,SongOnStage.song!!.position(0))
        } finally {SongOnStage.song=null;SongOnStage.controls=null}
    }

    @Test fun aSwipeTurnsTheSongOrMovesTheVideo() {
        val asked=mutableListOf<String>()
        val controls=IslandMediaControls(null,{},{asked+="previous"},{asked+="next"},{asked+="$it"})
        val song=IslandMedia("Song",durationMs=60_000,positionMs=5_000,canPrevious=true,canNext=true,canSeek=true)
        swipeMedia(song,controls,right=false,now=0);swipeMedia(song,controls,right=true,now=0)
        assertEquals(listOf("next","previous"),asked);asked.clear()
        val video=song.copy(canPrevious=false,canNext=false)
        swipeMedia(video,controls,right=true,now=0);swipeMedia(video,controls,right=false,now=0)
        assertEquals("ten seconds, never before the start",listOf("15000","0"),asked);asked.clear()
        assertEquals("never past the end",60_000L,video.stepped(90_000,0))
        swipeMedia(song.copy(canNext=false),controls,right=false,now=0)
        swipeMedia(video.copy(canSeek=false),controls,right=true,now=0)
        assertTrue("the last song stays where it is",asked.isEmpty())
    }

    @Test fun lyricsFollowTheSong() {
        val lines=parseLyricLines("[ar:Someone]\n[00:12.50]First\n[00:16.00]\n[01:02.03]Last [live]\nno time")
        assertEquals(listOf(LyricLine(12_500,"First"),LyricLine(16_000,""),LyricLine(62_030,"Last [live]")),lines)
        assertEquals(listOf(-1,0,1,2),listOf(0L,12_500L,20_000L,99_000L).map{lines.lineAt(it)})
        assertTrue(parseLyricLines("").isEmpty())
        assertEquals("the times inside a line are no words of it, and never go back",
            listOf(LyricLine(12_500,"So far",listOf(LyricMark(0,12_500),LyricMark(2,12_700),LyricMark(3,12_700),LyricMark(6,13_400)))),
            parseLyricLines("[00:12.50]<00:12.50>So<00:12.70> <00:12.60>far<00:13.40>"))
    }

    @Test fun aSongReadAgainOnlyCountsWhenItSaysSomethingNew(){
        val song=IslandMedia("Song",durationMs=200_000,positionMs=10_000,updatedAtMs=5_000)
        assertTrue(song.foretells(IslandMedia("Song",durationMs=200_000,positionMs=11_000,updatedAtMs=6_000),6_000))
        assertFalse("moved to another place",song.foretells(IslandMedia("Song",durationMs=200_000,positionMs=40_000,updatedAtMs=6_000),6_000))
        assertFalse("paused",song.foretells(IslandMedia("Song",playing=false,durationMs=200_000,positionMs=11_000,updatedAtMs=6_000),6_000))
        assertFalse("another song",song.foretells(IslandMedia("Next",durationMs=200_000,positionMs=11_000,updatedAtMs=6_000),6_000))
    }
}
