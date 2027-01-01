package my.aksara.engine.voice

import java.util.PriorityQueue

/**
 * The real detector, gate, turn owner and phase log with a recogniser and an answer that only take time.
 * Time is counted in microphone frames, so that a conversation of an hour takes seconds and is always the same.
 */
internal class VoiceConversation(private val detector:SpeechProbability,private val language:String="ms",
    private val answerText:String="",private val hears:(Int)->String?) : VoiceTurnPort {
    val echo=EchoGuard()
    val gate=SpeechGate(detector,echo)
    val turns=VoiceTurns(this)
    val log=VoicePhaseLog()
    val questions=mutableListOf<String>()
    val doubts=mutableListOf<TranscriptEvidence.Doubt?>()
    val delivered=mutableListOf<Int>()
    var phase=VoicePhase.LISTENING;private set
    var now=0L;private set
    var commits=0;private set
    var held=false;private set
    var heldAt:Long?=null;private set
    /** Milliseconds of each step. */
    var recogniserMs=350L;var thinkMs=900L;var speakMs=4_000L
    /** How loud the answer plays, and how much of it the microphone hears. */
    var answerLevel=0f
    private var buffered=0
    private var spokenLeft=0L
    private var thinkLeft=0L
    private class Later(val at:Long,val order:Int,val run:()->Unit)
    private val later=PriorityQueue<Later>(compareBy({it.at},{it.order}))
    private var order=0
    fun after(ms:Long,run:()->Unit){later+=Later(now+ms,order++,run)}
    private fun enter(to:VoicePhase,why:String){if(log.allows(phase,to)){log.add(now,phase,to,why);phase=to}}

    override fun send(pcm:ByteArray,offset:Int,count:Int):Boolean{buffered+=count;return true}
    override fun clear(){buffered=0}
    override fun commit():Boolean {
        val number=commits++
        delivered+=buffered;buffered=0
        after(60){turns.committed("item-$number")}
        hears(number)?.let{text->after(recogniserMs){turns.transcript("item-$number",text)}}
        return true
    }
    override fun answering()=thinkLeft>0||spokenLeft>0
    override fun spokenNow()=if(echo.recent(now))answerText else ""
    override fun language()=language
    override fun hold(){held=true;heldAt=now;enter(VoicePhase.LISTENING,"interrupted")}
    override fun release(){held=false;enter(if(!answering())VoicePhase.LISTENING else if(thinkLeft>0)VoicePhase.THINKING else VoicePhase.SPEAKING,"nothing asked")}
    override fun transcribing()=enter(VoicePhase.THINKING,"speech ended")
    override fun listening(doubt:TranscriptEvidence.Doubt?){doubts+=doubt;enter(VoicePhase.LISTENING,"no speech")}
    override fun submit(question:String,speechEndMs:Long){
        questions+=question;held=false;thinkLeft=thinkMs;spokenLeft=speakMs
        enter(VoicePhase.THINKING,"question")
    }

    fun hear(sound:FloatArray,frameMs:Int=40):VoiceConversation {
        val pcm=VoiceSounds.pcm(sound);val frame=frameMs*32
        for(at in 0 until pcm.size step frame){
            val bytes=pcm.copyOfRange(at,minOf(at+frame,pcm.size))
            now+=frameMs
            while(later.isNotEmpty()&&later.peek().at<=now)later.poll().run()
            if(!held){
                if(thinkLeft>0){thinkLeft-=frameMs;if(thinkLeft<=0)enter(VoicePhase.SPEAKING,"first sound")}
                else if(spokenLeft>0){
                    turns.answered();echo.played(answerLevel,now);spokenLeft-=frameMs
                    if(spokenLeft<=0)enter(VoicePhase.LISTENING,"answer heard")
                }
            }
            gate.accept(bytes,bytes.size,now).forEach{turns.heard(it,now)}
        }
        return this
    }
}
