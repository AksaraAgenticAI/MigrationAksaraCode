package my.aksara.engine.voice

/** What a conversation is doing. Screens read [wire]; only [VoicePhaseLog] changes it. */
enum class VoicePhase(val wire:String) {
    IDLE("idle"),CONNECTING("connecting"),LISTENING("listening"),THINKING("thinking"),SPEAKING("speaking"),
    PAUSED("paused"),RECOVERING("reconnecting"),ERROR("error");
    companion object { fun of(wire:String)=entries.firstOrNull{it.wire==wire}?:IDLE }
}

data class VoiceTransition(val atMs:Long,val from:VoicePhase,val to:VoicePhase,val why:String)

/** Every change of phase with its reason, for the diagnostics of this conversation only. Never written to storage. */
internal class VoicePhaseLog {
    private val rows=ArrayDeque<VoiceTransition>()
    var total=0;private set
    /** A conversation that ended stays ended: work left over from it cannot make it listen or speak again. */
    fun allows(from:VoicePhase,to:VoicePhase)=from==to||when(from){
        VoicePhase.IDLE -> to==VoicePhase.CONNECTING||to==VoicePhase.ERROR
        VoicePhase.ERROR -> to==VoicePhase.CONNECTING||to==VoicePhase.IDLE
        else -> true
    }
    @Synchronized fun add(atMs:Long,from:VoicePhase,to:VoicePhase,why:String){
        if(from==to)return
        total++
        rows.addLast(VoiceTransition(atMs,from,to,why))
        while(rows.size>KEPT)rows.removeFirst()
    }
    @Synchronized fun recent():List<VoiceTransition> = rows.toList()
    @Synchronized fun startOver(){rows.clear();total=0}
    private companion object { const val KEPT=40 }
}
