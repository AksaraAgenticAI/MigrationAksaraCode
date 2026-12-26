package my.aksara.nativeapp.feature.chat

import kotlinx.coroutines.delay

/** A player that is already open in one of Aksara's own apps. [media] reads it afresh. */
internal class RemotePlayer(val name:String,val controls:IslandMediaControls,val media:()->IslandMedia?)

/**
 * What Chat may ask of a player: the same buttons as in the Dynamic Island, and a song in Mochy.
 * A song that the person names is found and started by Mochy itself. Success is only said once the player shows it.
 */
internal object MediaRemote {
    data class Outcome(val done:Boolean,val text:String)
    /** Mochy found nothing or could not reach its source. It says so once, in its own words. */
    interface Refusal { fun words():String? }
    /** Heard, not only asked for: a player that is still loading has not started yet and may still fail. */
    private val IslandMedia.heard get()=playing&&!loading
    /**
     * [ask] hands the wanted song to Mochy, whose own search picks it, the same as when a person asks Android's assistant.
     * What plays afterwards is reported, not what was asked for: the two can differ.
     */
    suspend fun start(player:RemotePlayer,refusal:Refusal,t:(String,String)->String,clock:()->Long={AksaraMonotonicClock.nowMillis()},
        waitMs:Long=30_000L,ask:()->Unit):Outcome {
        val before=player.media()
        val from=before?.position(clock())?:0L
        ask()
        repeat((waitMs/POLL_MS).toInt()){
            delay(POLL_MS)
            val now=player.media()
            if(now!=null&&now.heard&&now.title.isNotBlank()&&(before==null||!before.playing||other(before,now)||now.position(clock())<from))
                return Outcome(true,described(player.name,now,t))
            refusal.words()?.let{return Outcome(false,plain(it))}
        }
        return Outcome(false,t("Mochy did not start a song in time","Mochy tidak memulakan lagu dalam masa yang diberi"))
    }
    private fun other(before:IslandMedia,now:IslandMedia)=now.title!=before.title||now.artist!=before.artist||now.durationMs!=before.durationMs
    /** The player that plays now, or else the first one that waits. */
    fun choose(players:List<RemotePlayer>):RemotePlayer? = players.firstOrNull{it.media()?.playing==true}?:players.firstOrNull()

    suspend fun run(command:String,players:List<RemotePlayer>,t:(String,String)->String,
        clock:()->Long={AksaraMonotonicClock.nowMillis()},waitMs:Long=4_000L):Outcome {
        val player=choose(players)
        val before=player?.media()?:return Outcome(false,t("nothing is open in Mochy or Stream","tiada apa yang terbuka dalam Mochy atau Stream"))
        suspend fun shows(done:(IslandMedia)->Boolean):IslandMedia? {
            repeat((waitMs/POLL_MS).toInt()){player.media()?.takeIf(done)?.let{return it};delay(POLL_MS)}
            return player.media()?.takeIf(done)
        }
        val after=when(command){
            "now"->before
            "play"->{if(!before.playing)player.controls.playPause();shows{it.heard}?:player.media()?.takeIf{it.playing}?.let{
                return Outcome(false,t("${player.name} is still loading","${player.name} masih memuatkan"))}}
            "pause"->{if(before.playing)player.controls.playPause();shows{!it.playing}}
            "next"->if(!before.canNext)return Outcome(false,t("there is nothing after this one in the queue","tiada yang seterusnya dalam giliran"))
                else{player.controls.next();shows{other(before,it)}}
            // A player may answer "previous" by starting the same one again.
            "previous"->if(!before.canPrevious)return Outcome(false,t("there is nothing before this one in the queue","tiada yang sebelumnya dalam giliran"))
                else{val from=before.position(clock());player.controls.previous();shows{other(before,it)||it.position(clock())<from}}
            else->{
                val distance=(command.toIntOrNull()?:return Outcome(false,t("this control is not known","kawalan ini tidak dikenali")))*1_000L
                val seek=player.controls.seek?.takeIf{before.canSeek}?:return Outcome(false,t("this one cannot be moved forward or back","yang ini tidak boleh dimajukan atau diundurkan"))
                val target=before.stepped(distance,clock())
                seek(target)
                shows{kotlin.math.abs(it.position(clock())-target)<=SEEK_TOLERANCE_MS}
            }
        }?:return Outcome(false,t("${player.name} did not confirm the change","${player.name} tidak mengesahkan perubahan itu"))
        return Outcome(true,described(player.name,after,t,clock().takeIf{command.toIntOrNull()!=null}))
    }
    /** Titles come from the outside: shown as plain words, never as Markdown. */
    private fun plain(text:String)=text.replace(Regex("""[\r\n*_`\[\]<>#]+""")," ").trim().take(160)
    /** A message stays as it was written, so it gives the whole length; the island counts. Only a jump says where it went, at [movedAt]. */
    fun described(name:String,media:IslandMedia,t:(String,String)->String,movedAt:Long?=null):String {
        fun time(ms:Long)=workspaceElapsedText(1L,ms+1L).orEmpty()
        val state=if(media.playing&&media.loading)t("Loading","Sedang dimuatkan") else if(media.playing)t("Playing","Sedang dimainkan") else t("Paused","Dijeda")
        return "**"+plain(media.title).ifBlank{name}+"**"+plain(media.artist).let{if(it.isBlank())"" else "\n"+it}+
            "\n\n$state · $name"+if(media.durationMs>0)" · "+movedAt?.let{time(media.position(it))+" / "}.orEmpty()+time(media.durationMs) else ""
    }
    private const val POLL_MS=150L
    private const val SEEK_TOLERANCE_MS=3_000L
}
