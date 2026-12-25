package my.aksara.nativeapp.feature.chat

import kotlinx.coroutines.delay

/** A player that is already open in one of Aksara's own apps. [media] reads it afresh. */
internal class RemotePlayer(val name:String,val controls:IslandMediaControls,val media:()->IslandMedia?)

/**
 * What Chat may ask of a player that is already open: the same buttons as in the Dynamic Island, and nothing else.
 * No song is searched for or started from here, and success is only said once the player itself shows it.
 */
internal object MediaRemote {
    data class Outcome(val done:Boolean,val text:String)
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
        fun other(now:IslandMedia)=now.title!=before.title||now.artist!=before.artist||now.durationMs!=before.durationMs
        val after=when(command){
            "now"->before
            "play"->{if(!before.playing)player.controls.playPause();shows{it.playing}}
            "pause"->{if(before.playing)player.controls.playPause();shows{!it.playing}}
            "next"->if(!before.canNext)return Outcome(false,t("there is nothing after this one in the queue","tiada yang seterusnya dalam giliran"))
                else{player.controls.next();shows(::other)}
            // A player may answer "previous" by starting the same one again.
            "previous"->if(!before.canPrevious)return Outcome(false,t("there is nothing before this one in the queue","tiada yang sebelumnya dalam giliran"))
                else{val from=before.position(clock());player.controls.previous();shows{other(it)||it.position(clock())<from}}
            else->{
                val distance=(command.toIntOrNull()?:return Outcome(false,t("this control is not known","kawalan ini tidak dikenali")))*1_000L
                val seek=player.controls.seek?.takeIf{before.canSeek}?:return Outcome(false,t("this one cannot be moved forward or back","yang ini tidak boleh dimajukan atau diundurkan"))
                val target=before.stepped(distance,clock())
                seek(target)
                shows{kotlin.math.abs(it.position(clock())-target)<=SEEK_TOLERANCE_MS}
            }
        }?:return Outcome(false,t("${player.name} did not confirm the change","${player.name} tidak mengesahkan perubahan itu"))
        return Outcome(true,described(player.name,after,clock(),t))
    }
    fun described(name:String,media:IslandMedia,now:Long,t:(String,String)->String):String {
        fun time(ms:Long)=workspaceElapsedText(1L,ms+1L).orEmpty()
        val state=if(media.playing)t("Playing","Sedang dimainkan") else t("Paused","Dijeda")
        // Titles come from the outside: shown as plain words, never as Markdown.
        fun plain(text:String)=text.replace(Regex("""[\r\n*_`\[\]<>#]+""")," ").trim().take(160)
        return "**"+plain(media.title).ifBlank{name}+"**"+plain(media.artist).let{if(it.isBlank())"" else "\n"+it}+
            "\n\n$state · $name"+if(media.durationMs>0)" · ${time(media.position(now))} / ${time(media.durationMs)}" else ""
    }
    private const val POLL_MS=150L
    private const val SEEK_TOLERANCE_MS=3_000L
}
