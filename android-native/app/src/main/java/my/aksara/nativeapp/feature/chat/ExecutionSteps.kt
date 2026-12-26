package my.aksara.nativeapp.feature.chat

import kotlinx.coroutines.ExperimentalForInheritanceCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow

internal enum class StepOutcome { RUNNING, WAITING, DONE, PARTIAL, FAILED, TIMED_OUT, STOPPED;
    val open get()=this==RUNNING||this==WAITING }

/** One real stage or tool of the running answer. [key] is a response phase or a tool id; never arguments or chat text. */
data class ExecutionStep internal constructor(internal val key:String,internal val tool:Boolean,internal val startedAtMs:Long,
    internal val endedAtMs:Long?=null,internal val outcome:StepOutcome=StepOutcome.RUNNING,internal val name:Pair<String,String>?=null) {
    internal fun durationMs(now:Long)=((endedAtMs?:now)-startedAtMs).coerceAtLeast(0L)
}

/** Keeps the steps of the running answer from the state changes the owners already publish. Nothing is invented or stored. */
internal object ExecutionSteps {
    private const val MAX=64
    private const val SAVED="finalizing"
    /** Presentation of a turn that ended. They are not steps. */
    private val quiet=setOf("","idle")

    fun advance(old:ChatState,new:ChatState,now:Long):ChatState {
        val started=new.busy&&(!old.busy||new.operationStartedElapsedMs!=old.operationStartedElapsedMs)
        var steps=if(started)emptyList() else new.executionSteps
        if(!new.busy){
            // A finished answer keeps nothing. One that stopped or failed keeps its steps until its message is dismissed.
            if(steps.isEmpty())return new
            return new.copy(executionSteps=if(new.error==null)emptyList() else
                // The answer failed, but what there is of it was still saved. A save that fails closes its own step first.
                close(close(steps,now,StepOutcome.DONE){it.key==SAVED&&!it.tool&&old.error!=null},now,ended(new)){true})
        }
        val phase=new.responsePhase
        if(phase in quiet||steps.none{!it.tool&&it.key==phase&&it.outcome.open}){
            steps=close(steps,now,ended(new)){!it.tool}
            if(phase !in quiet)steps=steps+ExecutionStep(phase,false,now)
        }
        val before=if(started)emptyMap() else old.executionTools
        for((id,status) in new.executionTools){
            val outcome=outcome(status)?:continue
            val index=steps.indexOfLast{it.tool&&it.key==id&&it.outcome.open}
            val name=new.executionToolNames[id]
            steps=when{
                index>=0->steps.toMutableList().also{it[index]=it[index].copy(outcome=outcome,endedAtMs=if(outcome.open)null else now,name=name?:it[index].name)}
                before[id]!=status->steps+ExecutionStep(id,true,now,if(outcome.open)null else now,outcome,name)
                else->steps
            }
        }
        if(new.executionTools.isEmpty()||phase=="finalizing")steps=close(steps,now,ended(new)){it.tool}
        if(steps.size>MAX)steps=steps.takeLast(MAX)
        return if(steps==new.executionSteps)new else new.copy(executionSteps=steps)
    }

    /** A route refused and another one is asked: that attempt failed, although the answer goes on. */
    fun refused(state:ChatState,timedOut:Boolean,now:Long):ChatState =
        state.copy(executionSteps=close(state.executionSteps,now,if(timedOut)StepOutcome.TIMED_OUT else StepOutcome.FAILED){!it.tool})

    /** What the expanded island lists. "Running native tools" says nothing once the tools themselves are listed. */
    fun visible(steps:List<ExecutionStep>):List<ExecutionStep> = steps.filterNot{step->
        !step.tool&&step.key=="native_tool"&&steps.any{it.tool&&it.startedAtMs>=step.startedAtMs&&it.startedAtMs<=(step.endedAtMs?:Long.MAX_VALUE)}
    }

    private fun close(steps:List<ExecutionStep>,now:Long,outcome:StepOutcome,which:(ExecutionStep)->Boolean)=
        steps.map{if(it.outcome.open&&which(it))it.copy(outcome=outcome,endedAtMs=now) else it}

    private fun ended(state:ChatState):StepOutcome=when(state.nativeTrace?.outcome){
        "cancelled"->StepOutcome.STOPPED
        "timeout"->StepOutcome.TIMED_OUT
        "failed","unavailable"->if(state.nativeTrace.failure==my.aksara.nativeapp.core.network.InferenceFailure.TIMEOUT)StepOutcome.TIMED_OUT else StepOutcome.FAILED
        else->if(!state.busy&&state.error!=null&&state.messages.lastOrNull()?.failureClass=="cancelled")StepOutcome.STOPPED
            else if(!state.busy&&state.error!=null)StepOutcome.FAILED else StepOutcome.DONE
    }

    private fun outcome(status:String):StepOutcome?=when(status){
        "","idle"->null
        "queued","waiting"->StepOutcome.WAITING
        "running","processing"->StepOutcome.RUNNING
        "failed","error","unavailable"->StepOutcome.FAILED
        "timeout"->StepOutcome.TIMED_OUT
        "cancelled"->StepOutcome.STOPPED
        "partial","unverified","deferred"->StepOutcome.PARTIAL
        else->StepOutcome.DONE
    }
}

/** Every owner already writes the one chat state, so its steps are kept here and no stage can be missed or announced twice. */
@OptIn(ExperimentalForInheritanceCoroutinesApi::class)
internal class ChatStateFlow(private val state:MutableStateFlow<ChatState>,private val now:()->Long={AksaraMonotonicClock.nowMillis()}):MutableStateFlow<ChatState> by state {
    override var value:ChatState
        get()=state.value
        set(next){while(true){val current=state.value;if(state.compareAndSet(current,ExecutionSteps.advance(current,next,now())))return}}
    override fun compareAndSet(expect:ChatState,update:ChatState)=state.compareAndSet(expect,ExecutionSteps.advance(expect,update,now()))
}

/** What the assistant is doing, in one plain word. The technical stage stays one tap away. */
internal enum class ThoughtState(private val en:String,private val ms:String) {
    THINKING("Thinking","Berfikir"),SEARCHING("Searching","Mencari"),REMEMBERING("Remembering","Mengingat"),
    WORKING("Working","Bekerja"),WRITING("Writing","Menulis"),LISTENING("Listening","Mendengar");
    fun label(english:Boolean)=if(english)en else ms
    companion object {
        /** null for work the person should read as it is: installing or loading a model, and saving after the answer. */
        fun of(phase:String):ThoughtState?=when(phase){
            "saving","context","semantic_intent","connecting","provider_connecting","local_prefill"->THINKING
            "researching"->SEARCHING
            "recall","dreaming_memory"->REMEMBERING
            "native_tool"->WORKING
            "streaming","local_generating"->WRITING
            else->null
        }
    }
}
/** The answer is complete; only its bookkeeping runs. */
internal fun ChatState.settling()=busy&&responsePhase in setOf("finalizing","reflecting")
