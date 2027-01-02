package my.aksara.nativeapp.feature.voice

import android.content.Context
import android.widget.Toast
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import my.aksara.nativeapp.core.design.backgroundUiLabel
import my.aksara.nativeapp.core.network.ChatEvent
import my.aksara.nativeapp.core.network.ExploreReaders
import my.aksara.nativeapp.core.network.NativeActionDirective
import my.aksara.nativeapp.feature.chat.AksaraNativeSystemBridge
import my.aksara.nativeapp.feature.chat.ChatRuntimeOwner
import my.aksara.nativeapp.feature.chat.ExploreActions
import my.aksara.nativeapp.feature.chat.NativeRuntimePlanner
import my.aksara.nativeapp.feature.chat.SemanticNativeActions
import my.aksara.nativeapp.feature.dashboard.dashboardModule

/**
 * What a spoken request may do in the Explore apps and the players, from the capability list that Chat uses.
 *
 * An opened app takes the screen and a song takes the sound, and the voice conversation goes on behind them: with a song
 * it waits. The answer is therefore spoken to its end first, and only says what is about to happen. A save waits for a tap on the card Chat shows; a voice cannot give it.
 * Reading an app's contents stays in Chat.
 */
internal object VoiceDeviceActions {
    /** [takesSound]: a song. The voice conversation waits while it plays. [tells]: the result is not plain to see. */
    class Work(val takesSound:Boolean,val tells:Boolean,val run:suspend ()->ChatEvent.Done?)
    class Prepared(val spoken:String,val work:Work)

    fun offered(player:Boolean,songs:Boolean)=buildList{
        add("explore.open");add("explore.save")
        if(player)add("media.control")
        if(songs)add("media.play")
    }
    /** Answered from the player at once: neither starts a sound. */
    fun immediate(action:NativeActionDirective)=action.action=="media.control"&&action.prompt in setOf("now","pause")
    /** Null for everything that is not done after speaking. */
    fun announcement(action:NativeActionDirective,language:String):String?{
        fun say(en:String,ms:String,zh:String)=when(language){"en"->en;"zh","yue"->zh;else->ms}
        val id=action.args.optString("module")
        val app=dashboardModule(id)?.primary
        return when(action.action){
            "explore.open"->app?.takeIf{id in ExploreReaders.opens}?.let{say("Opening $it.","Baik, saya buka $it.","好的，正在打开 $it。")}
            "explore.save"->app?.takeIf{id in ExploreReaders.saves}?.let{say("It is on the screen. Tap Save to keep it in $it.","Ada pada skrin. Tekan Simpan kalau mahu simpan dalam $it.","已显示在屏幕上。点按保存即可存入 $it。")}
            "media.play"->say("Asking Mochy to play it.","Baik, saya minta Mochy mainkan.","好的，交给 Mochy 播放。")
            "media.control"->if(immediate(action))null else say("Okay.","Baik.","好的。")
            else->null
        }
    }
    fun prepare(context:Context,action:NativeActionDirective,language:String,bridge:AksaraNativeSystemBridge,
        written:List<String>,previous:String):Prepared? {
        val spoken=announcement(action,language)?:return null
        val app=context.applicationContext
        fun label(en:String,ms:String)=backgroundUiLabel(app,en,ms)
        return Prepared(spoken,when(action.action){
            "explore.open"->Work(false,false){ExploreActions.open(app,action,written,::label)}
            "explore.save"->Work(false,true){ExploreActions.save(app,action,previous,::label){ChatRuntimeOwner.model(app as android.app.Application).awaitMcpApproval(it).allowed}}
            else->Work(true,false){play(action,bridge)}
        })
    }
    suspend fun play(action:NativeActionDirective,bridge:AksaraNativeSystemBridge):ChatEvent.Done? =
        SemanticNativeActions.request(action)?.let{bridge.executePlan(NativeRuntimePlanner.Plan(listOf(it)))}

    /** Outlives the voice page, which an opened app replaces. */
    private val scope=CoroutineScope(SupervisorJob()+Dispatchers.Main)
    /** Nobody speaks any more, so a failure and a finished save are told on the screen. */
    fun start(context:Context,works:List<Work>){
        val app=context.applicationContext
        scope.launch{
            for(work in works){
                val result=work.run()?:continue
                if(work.tells||result.researchStatus=="native_unavailable")
                    Toast.makeText(app,result.reply.replace("**",""),Toast.LENGTH_LONG).show()
            }
        }
    }
}
