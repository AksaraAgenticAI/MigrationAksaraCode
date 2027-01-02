package my.aksara.nativeapp.feature.voice

import android.app.ActivityManager
import android.app.Application
import android.content.Context
import android.os.SystemClock
import android.widget.Toast
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import my.aksara.engine.voice.LiveVoiceClient
import my.aksara.engine.voice.VoiceState
import my.aksara.nativeapp.BuildConfig
import my.aksara.nativeapp.core.design.backgroundUiLabel
import my.aksara.nativeapp.core.storage.Message
import my.aksara.nativeapp.feature.chat.*

/** How long nobody asked and nothing was answered, while the voice page was out of sight. */
internal class VoiceQuiet(private val limitMs:Long=5*60_000L) {
    private var since=0L
    private var heard=""
    fun note(state:VoiceState,visible:Boolean,nowMs:Long){
        if(visible||since==0L||state.phase in setOf("thinking","speaking")||state.lastHeard!=heard)since=nowMs
        heard=state.lastHeard
    }
    fun over(nowMs:Long)=since!=0L&&nowMs-since>=limitMs
}

/**
 * Which messages belong to the conversation of one voice session: every chat that was open when a question was spoken,
 * and everything spoken since it began. Only their names are kept. The words are read from the chats each time, so a
 * New Chat or another chat takes the conversation along, and a deleted message is gone from it too.
 */
internal class VoiceSessionContext {
    private val known=mutableSetOf<String>()
    data class Turn(val history:List<Message>,/** Something of it was deleted, so nothing may come from elsewhere. */val deleted:Boolean)
    @Synchronized fun begin()=known.clear()
    @Synchronized fun spoken(ids:Set<String>){known+=ids}
    @Synchronized fun turn(open:List<Message>,archive:List<Message>):Turn {
        val here=open.mapTo(HashSet()){it.id}
        val elsewhere=if(known.all{it in here})emptyList() else archive.filter{it.id in known&&it.id !in here}
        val deleted=known.size>known.count{it in here}+elsewhere.size
        known.clear();known+=here;elsewhere.forEach{known+=it.id}
        if(elsewhere.isEmpty())return Turn(open,deleted)
        // In the order it was said. A question and its answer stay together.
        val exchanges=mutableListOf<MutableList<Message>>()
        for(rows in listOf(elsewhere,open))rows.forEachIndexed{i,row->if(i==0||row.role=="user")exchanges+=mutableListOf(row) else exchanges.last()+=row}
        return Turn(exchanges.sortedBy{it.first().at}.flatten(),deleted)
    }
}

internal object VoicePreferences {
    /** The two female voices of ILMU (owner decision 2027-01-02). Any other saved voice becomes the first. */
    val voices=listOf("voice_1","voice_4")
    fun of(context:Context)=context.getSharedPreferences("aksara_voice",Context.MODE_PRIVATE)
    fun voice(saved:String?)=saved?.takeIf{it in voices}?:voices.first()
    /** In hundredths and in steps of five, as far as ILMU goes: 80 to 120. */
    val speeds=80..120
    fun speed(saved:Int)=((saved.coerceIn(speeds)+2)/5)*5
    fun speed(context:Context)=speed(of(context).getInt("voice_speed",100))
    fun setSpeed(context:Context,percent:Int)=of(context).edit().putInt("voice_speed",speed(percent)).apply()
    fun endsInSilence(context:Context)=of(context).getBoolean("end_after_silence",false)
    fun setEndsInSilence(context:Context,on:Boolean)=of(context).edit().putBoolean("end_after_silence",on).apply()
}

/**
 * The one voice conversation of the process. The voice page shows and steers it and may go away; only Stop in the
 * island or the notification, a failure, or the silence the user set a limit for ends it. Main thread.
 */
internal object VoiceConversation {
    private val scope=CoroutineScope(SupervisorJob()+Dispatchers.Main.immediate)
    private val admission=VoiceSessionLease(VoiceCaptureOwner.lease)
    private var shared:LiveVoiceClient?=null
    private var adapter:VoiceChatTurnAdapter?=null
    /** The conversation, and its turn at the microphone, which it gives back while it is parked. */
    private var session:Any?=null
    private var ticket:Any?=null
    private var watching:Job?=null
    private var page:Any?=null
    private val said=VoiceSessionContext()
    private val liveFlow=MutableStateFlow(false)
    /** A conversation goes on, whether or not its page is on the screen. */
    val live=liveFlow.asStateFlow()
    private val endings=MutableSharedFlow<Unit>(extraBufferCapacity=1)
    /** It was ended on purpose, so its page closes too. After a failure the page stays and says why. */
    val ended=endings.asSharedFlow()
    private val linkFlow=MutableStateFlow(VoiceLinkState.IDLE)
    val link=linkFlow.asStateFlow()

    fun client(context:Context):LiveVoiceClient=shared?:run{
        val app=context.applicationContext as Application
        val chat=ChatRuntimeOwner.model(app)
        val turns=VoiceChatTurnAdapter(app).also{adapter=it}
        LiveVoiceClient(app,BuildConfig.API_ORIGIN,
            my.aksara.nativeapp.core.network.SharedHttp.base,
            my.aksara.nativeapp.core.network.InstallationToken::current,
            my.aksara.nativeapp.core.network.InstallationToken::rejected){chat.acceptVoiceTurns(it,said::spoken)}.also{live->
            live.setCaptureConsent{IlmuVoiceConsent.allowed(app)}
            live.setLocalFallbackAllowed{SpeechFallbackConsent.allowed(app)}
            // Chat, mode and memory are read at the start of each turn; a change does not interrupt an answer.
            live.setTurnHandler{question,voiceHistory,turnLanguage,onText,onCommittedText->
                val now=chat.state.value
                val context=said.turn(now.messages,now.archive)
                if(context.deleted)live.forgetConversation()
                turns.answer(question,context.history,if(context.deleted)emptyList() else voiceHistory,now.mode,turnLanguage,
                    now.memoryEnabled,if(now.memoryEnabled)NativeMemoryIntegrity.voiceNotes(now.memoryNotes,now.learning) else "",
                    now.learning.factStamps,onText,onCommittedText)
            }
            shared=live
        }
    }

    /** Starts a conversation, or goes on with the one there is. False when another feature holds the microphone. */
    fun start(context:Context):Boolean {
        val app=context.applicationContext
        val client=client(app)
        if(session!=null){
            if(!admission.active)ticket=admission.admit()?:return false
            client.resume()
            return true
        }
        ticket=admission.admit()?:return false
        val mine=Any();session=mine
        said.begin()
        val saved=VoicePreferences.of(app)
        client.setSpokenLanguage(ilmuVoiceLanguage(restoreVoiceSpokenLanguage(saved.getString("spoken_language",null))))
        client.setVoice(selectedIlmuVoice(app))
        client.setVoiceSpeed(VoicePreferences.speed(app)/100.0)
        // Each conversation begins with an open microphone and a voice that is heard.
        client.setMic(true);client.setSpeaker(true)
        client.setPushToTalk(saved.getBoolean("push_to_talk",false))
        client.selectAudioDevice(VoiceAudioPreferences.resolve(app))
        liveFlow.value=true
        NativeRuntimeBus.cancellations.register("Voice",this){end()}
        watch(app,client)
        // Only now, while Aksara is on the screen, may Android let the microphone go on behind other apps.
        VoiceSessionService.start(app)
        try{
            client.start{scope.launch{terminated(app,mine)}}
        }catch(e:Exception){
            try{client.close()}finally{terminated(app,mine)}
            throw e
        }
        return true
    }

    /** Something else in Aksara is about to be heard. */
    fun makeRoom(){if(session!=null)shared?.park("The sound belongs to another app.")}

    fun end(){
        shared?.close()
        endings.tryEmit(Unit)
    }

    /** The page that is on the screen now, or [owner] leaving it. */
    fun visible(owner:Any,shown:Boolean){if(shown)page=owner else if(page===owner)page=null}

    private fun onScreen():Boolean {
        val me=ActivityManager.RunningAppProcessInfo().also(ActivityManager::getMyMemoryState)
        return me.importance<=ActivityManager.RunningAppProcessInfo.IMPORTANCE_VISIBLE
    }

    private fun terminated(app:Context,mine:Any){
        if(session!==mine)return
        session=null
        release()
        watching?.cancel();watching=null
        liveFlow.value=false
        NativeRuntimeBus.cancellations.unregister("Voice",this)
        NativeRuntimeBus.publish("voice.live","idle")
        linkFlow.value=VoiceLinkState.IDLE
        VoiceSessionService.stop(app)
        if(page==null&&shared?.state?.value?.phase=="error")tell(app,"Voice Chat ended. Open it again to go on.","Voice Chat tamat. Buka semula untuk sambung.")
    }
    private fun release(){ticket?.let(admission::release);ticket=null}
    private fun tell(app:Context,en:String,ms:String)=Toast.makeText(app,backgroundUiLabel(app,en,ms),Toast.LENGTH_LONG).show()

    private fun watch(app:Context,client:LiveVoiceClient){
        watching?.cancel()
        val quiet=VoiceQuiet()
        watching=scope.launch{
            launch{client.state.map(::voiceWorkspacePhase).distinctUntilChanged().collect{NativeRuntimeBus.publish("voice.live",it)}}
            launch{client.state.map{VoiceLinkState.from(it.phase,it.ready)}.distinctUntilChanged().collect{linkFlow.value=it}}
            launch{client.state.map{it.parked}.distinctUntilChanged().collect{if(it)release()}}
            // An app or a song that was asked for begins when the answer about it has been heard to its end. Speaking
            // over the answer calls it off: the next question replaces it.
            launch{client.state.map{it.spokenTurns}.distinctUntilChanged().drop(1).collect{
                val works=adapter?.takeAfterSpeech().orEmpty()
                if(works.any{it.takesSound})makeRoom()
                if(works.isNotEmpty())VoiceDeviceActions.start(app,works)
            }}
            while(true){
                delay(5_000)
                // Without its service Android silences the microphone behind other apps, and nobody would know why.
                if(!VoiceSessionService.running&&!onScreen())end()
                quiet.note(client.state.value,page!=null,SystemClock.elapsedRealtime())
                if(quiet.over(SystemClock.elapsedRealtime())&&VoicePreferences.endsInSilence(app)){
                    tell(app,"Voice Chat ended after 5 minutes of silence.","Voice Chat tamat selepas 5 minit senyap.")
                    end()
                }
            }
        }
    }
}
