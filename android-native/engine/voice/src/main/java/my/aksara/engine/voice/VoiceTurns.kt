package my.aksara.engine.voice

/** What the turn owner needs from the session that carries it. Called while the session's lock is held. */
internal interface VoiceTurnPort {
    /** False when the recogniser no longer takes sound. */
    fun send(pcm:ByteArray,offset:Int,count:Int):Boolean
    fun commit():Boolean
    fun clear()
    /** An answer is being prepared or spoken. */
    fun answering():Boolean
    /** What of that answer could be in the air now; empty while nothing is played. */
    fun spokenNow():String
    fun language():String
    /** Silence the answer without giving it up. */
    fun hold()
    /** The sound was not a question after all: the answer goes on where it stopped. */
    fun release()
    fun transcribing()
    fun listening(doubt:TranscriptEvidence.Doubt?)
    fun submit(question:String,speechEndMs:Long)
}

/** Counted since the conversation started. No words, no sound. */
data class VoiceTurnCounts(
    val opened:Int=0,val committed:Int=0,val notSpeech:Int=0,val doubtful:Int=0,val stale:Int=0,val unanswered:Int=0,
    val submitted:Int=0,val held:Int=0,val resumed:Int=0,val joined:Int=0
)

/**
 * The only owner of the user's turns. The gate says when speech starts and ends, the recogniser says what it was, and
 * a question is submitted exactly once, in the order it was spoken, with the evidence of its own sound.
 * Anything the recogniser says without a commit of this connection is stale and changes nothing.
 */
internal class VoiceTurns(private val port:VoiceTurnPort) {
    private class Utterance(val evidence:SpeechEvidence,val endedMs:Long,val answer:String){
        var item:String?=null
        var text:String?=null
    }
    private val waiting=ArrayDeque<Utterance>()
    private var open=false
    private var answerAtOpen=""
    private var commitDue=false
    private var unacknowledged=false
    private var unansweredQuestion=""
    /** Items of this connection whose turn was given up: whatever still arrives for them is stale. */
    private val dead=hashSetOf<String>()
    private var abandonedCommit=false
    /** Sound the gateway holds and has not been told to transcribe. It ignores a commit of less than 100 ms. */
    private var uncommitted=0
    var holding=false;private set
    var counts=VoiceTurnCounts();private set
    /** The recogniser owes a transcript, or speech is being heard. */
    val busy:Boolean get()=open||waiting.isNotEmpty()
    val transcribing:Boolean get()=waiting.isNotEmpty()

    /** False when the sound could not be delivered; the connection is then to be replaced. */
    fun heard(event:GateEvent,nowMs:Long):Boolean {
        when(event){
            is GateEvent.Opened -> {
                counts=counts.copy(opened=counts.opened+1)
                open=true
                answerAtOpen=port.spokenNow()
                return deliver(event.pcm)
            }
            is GateEvent.Sound -> return !open||deliver(event.pcm)
            GateEvent.Certain -> if(open&&!holding&&port.answering()){
                holding=true
                counts=counts.copy(held=counts.held+1)
                port.hold()
            }
            is GateEvent.Ended -> if(open){
                open=false
                if(event.evidence.isSpeech)return finish(event.evidence,nowMs,answerAtOpen)
                counts=counts.copy(notSpeech=counts.notSpeech+1)
                // Sound of a turn whose commit still waits for its receipt is not thrown away with this one.
                if(!commitDue)clear()
                if(!decide())settle(null)
            }
        }
        return true
    }

    /** The user let go of the talk button: the button, not the detector, says that this is a turn. */
    fun released(heldMs:Long,nowMs:Long):Boolean=finish(SpeechEvidence(heldMs,heldMs,1f,1f,held=true),nowMs,"")

    private fun finish(evidence:SpeechEvidence,nowMs:Long,answer:String):Boolean {
        // Its sound already went out with the sentence before it, when that one's turn to be committed came.
        if(!evidence.held&&!commitDue&&uncommitted<LEAST_COMMIT){
            clear()
            if(!decide())settle(null)
            return true
        }
        waiting.addLast(Utterance(evidence,nowMs,answer))
        counts=counts.copy(committed=counts.committed+1)
        if(!port.answering())port.transcribing()
        // The gateway takes one commit at a time.
        if(unacknowledged){commitDue=true;return true}
        return commit()
    }
    private fun commit():Boolean{unacknowledged=true;commitDue=false;uncommitted=0;return port.commit()}
    private fun clear(){uncommitted=0;port.clear()}

    fun committed(item:String){
        if(item in dead||waiting.any{it.item==item})return
        if(abandonedCommit){
            abandonedCommit=false;dead+=item;stale()
            acknowledged()
            return
        }
        val next=waiting.firstOrNull{it.item==null}
        if(next==null){stale();return}
        next.item=item
        acknowledged()
    }
    private fun acknowledged(){
        unacknowledged=false
        if(commitDue)commit()
    }

    fun transcript(item:String,text:String){
        if(item in dead){stale();return}
        // A receipt that arrives with its first result also acknowledges it.
        if(waiting.none{it.item==item}){
            if(unacknowledged)committed(item) else {stale();return}
        }
        val own=waiting.firstOrNull{it.item==item}
        if(own==null||own.text!=null){stale();return}
        own.text=text
        decide()
    }

    fun failed(item:String?){
        if(item!=null)transcript(item,"")
        else if(unacknowledged){
            // An error without an item answers the commit that is still open.
            if(abandonedCommit)abandonedCommit=false else waiting.firstOrNull{it.item==null}?.let(waiting::remove)
            acknowledged()
            if(!decide())settle(null)
        }
    }

    /**
     * Ask what was said, once all of it is known. Nothing is asked while the user is still speaking or a sentence is
     * still being transcribed: both belong to one question, and Aksara must not start to answer over the user.
     * False when there was nothing to decide.
     */
    private fun decide():Boolean {
        if(open||waiting.isEmpty()||waiting.any{it.text==null})return false
        val said=mutableListOf<String>();var doubt:TranscriptEvidence.Doubt?=null
        val ended=waiting.last().endedMs
        for(turn in waiting){
            turn.item?.let(dead::add)
            when(val verdict=TranscriptEvidence.judge(turn.text.orEmpty(),turn.evidence,port.language(),turn.answer)){
                is TranscriptEvidence.Verdict.Said -> said+=verdict.text
                is TranscriptEvidence.Verdict.Doubtful -> {counts=counts.copy(doubtful=counts.doubtful+1);doubt=verdict.why}
            }
        }
        waiting.clear()
        if(said.isEmpty()){settle(doubt);return true}
        // Going on after a pause, before anything was answered, belongs to the same question.
        if(unansweredQuestion.isNotBlank())said.add(0,unansweredQuestion)
        val question=said.joinToString("\n")
        counts=counts.copy(submitted=counts.submitted+1,joined=counts.joined+said.size-1)
        holding=false
        unansweredQuestion=question
        port.submit(question,ended)
        return true
    }

    /** Nothing was asked: an answer that was held goes on, otherwise Aksara listens. */
    private fun settle(why:TranscriptEvidence.Doubt?){
        if(busy)return
        if(holding){holding=false;counts=counts.copy(resumed=counts.resumed+1);port.release()}
        else if(!port.answering())port.listening(why)
    }

    /** A transcript that never comes must not leave Aksara thinking. True when the connection is to be replaced. */
    fun overdue(nowMs:Long):Boolean {
        val oldest=waiting.firstOrNull{it.text==null}?:return false
        if(nowMs-oldest.endedMs<OVERDUE_MS)return false
        counts=counts.copy(unanswered=counts.unanswered+waiting.size)
        return true
    }

    /** The answer was heard, or its turn is over: what follows is a new question. */
    fun answered(){unansweredQuestion=""}

    /** The microphone or its route changed in the middle of a sentence. The part that was sent is no turn. */
    fun cut(){
        if(!open)return
        open=false
        if(!commitDue)clear()
        if(!decide())settle(null)
    }

    /** Give up everything that was said so far on this connection. */
    fun discard(){
        waiting.forEach{it.item?.let(dead::add)}
        abandonedCommit=unacknowledged
        waiting.clear();open=false;commitDue=false
        clear()
        letGo()
    }

    /** The connection is gone, and with it every transcript it still owed. */
    fun disconnected(){
        waiting.clear();dead.clear();abandonedCommit=false;open=false;commitDue=false;unacknowledged=false;uncommitted=0
        letGo()
    }
    private fun letGo(){if(holding){holding=false;counts=counts.copy(resumed=counts.resumed+1);port.release()}}
    fun startOver(){
        waiting.clear();dead.clear();abandonedCommit=false;open=false;commitDue=false;unacknowledged=false
        uncommitted=0;holding=false;unansweredQuestion="";counts=VoiceTurnCounts()
    }

    private fun stale(){counts=counts.copy(stale=counts.stale+1)}
    private fun deliver(pcm:ByteArray):Boolean {
        var at=0
        while(at<pcm.size){
            val count=minOf(MAX_FRAME,pcm.size-at)
            if(!port.send(pcm,at,count))return false
            uncommitted+=count
            at+=count
        }
        return true
    }
    companion object {
        const val OVERDUE_MS=15_000L
        private const val MAX_FRAME=3_200
        private const val LEAST_COMMIT=3_200
    }
}
