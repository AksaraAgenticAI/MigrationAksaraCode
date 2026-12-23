package my.aksara.nativeapp.feature.chat

import android.app.Application
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.collect
import my.aksara.nativeapp.BuildConfig

/** Owns the session-only link credential and foreground-scoped jobs, without
 * creating another coroutine scope or moving any request into chat history. */
internal class ChatDeviceLinkController(
    private val app: Application,
    private val scope: CoroutineScope,
    private val nativeBridge: AksaraNativeSystemBridge,
    private val canPoll: () -> Boolean,
    private val memoryEnabled: () -> Boolean,
    private val contextReadable: () -> Boolean,
    private val linkNotice: (String) -> Unit
) {
    private val deviceLink = DeviceLinkSession()
    private var remoteJob: Job? = null
    private var linkJob: Job? = null
    private var remoteEpoch = 0L

    val commandActive: Boolean get() = linkJob?.isActive == true
    val sharedAndLinked: Boolean get() = deviceLink.shared && deviceLink.linked()
    fun stopShared() = deviceLink.stopShared()
    suspend fun notes(): String = deviceLink.notes()

    fun observeForeground() {
        scope.launch {
            DeviceLinkForeground.active.collect { active ->
                if (!active) {
                    remoteEpoch++
                    remoteJob?.cancel()
                    remoteJob = null
                    linkJob?.cancel()
                    deviceLink.pause()
                }
            }
        }
    }

    suspend fun clearLocal() {
        remoteEpoch++
        remoteJob?.cancelAndJoin()
        linkJob?.cancelAndJoin()
        deviceLink.clearLocal()
    }

    private fun startRemotePolling(){
        remoteJob?.cancel()
        val epoch=++remoteEpoch
        remoteJob=scope.launch {
            while(isActive&&deviceLink.remote&&DeviceLinkForeground.active.value&&epoch==remoteEpoch){
                try{
                    if(canPoll()&&linkJob?.isActive!=true){
                        val job=deviceLink.poll()
                        if(job!=null){
                            if(job.optBoolean("approval"))linkNotice("Remote Android: "+job.optString("tool")+" · "+job.optString("arg").take(180)+". Type /remote approve to allow the action and send its result.")
                            else if(NativeResourceGovernor.allowExtraWork(app))linkNotice(deviceLink.execute(job,false,nativeBridge))
                        }
                    }
                }catch(e:CancellationException){throw e}catch(_:Exception){linkNotice("Android remote is interrupted. Check the connection or use /remote off.")}
                delay(6000)
            }
        }
    }
    fun handleLinkCommand(question:String):Boolean{
        val q=question.trim()
        val command=ChatDeviceLinkCommands.command(q)
        if(!ChatDeviceLinkCommands.recognizes(q))return false
        if(!DeviceLinkOrigin.supported(BuildConfig.NATIVE_API_ORIGIN.trimEnd('/'))){
            linkNotice("Device Link is not available in this build because its gateway does not provide it. Nothing was sent.")
            return true
        }
        if(linkJob?.isActive==true){linkNotice("Device Link is processing an instruction.");return true}
        val arg=q.substringAfter(' ',"").trim()
        linkJob=scope.launch {
            try{
                check(DeviceLinkForeground.active.value)
                when(command){
                    "/link"->{remoteJob?.cancel();deviceLink.pause();deviceLink.pair(arg);linkNotice("Android paired. Sessions last at most 8 hours; use /shared on and /remote on to turn features on.")}
                    "/unlink"->{remoteEpoch++;remoteJob?.cancel();deviceLink.unlink();linkNotice("Android unpaired and shared notes deleted.")}
                    "/shared"->when(arg){
                        "on"->{check(memoryEnabled()&&contextReadable());deviceLink.enableShared();linkNotice("Shared notes ON. Use /remember name text. Your personal notes are not copied.")}
                        "off","clear"->{deviceLink.disableShared();linkNotice("Shared notes deleted and turned off.")}
                        "list"->{check(memoryEnabled()&&deviceLink.shared);linkNotice(deviceLink.notes().ifBlank{"No shared notes."})}
                        else->linkNotice("/shared on | off | list | clear")
                    }
                    "/remember","/forget"->{check(memoryEnabled()&&deviceLink.shared);deviceLink.request(if(command=="/remember")"remember" else "forget",arg);linkNotice("Shared notes updated.")}
                    "/remote"->when(arg){
                        "on"->{deviceLink.enableRemote();startRemotePolling();linkNotice("Remote is active only while the app is open. Diagnostics run automatically; sensitive actions need approval.")}
                        "off"->{remoteEpoch++;remoteJob?.cancel();deviceLink.disableRemote();linkNotice("Remote turned off.")}
                        "approve"->{val job=deviceLink.pending?:error("No task");check(job.optBoolean("approval"));remoteJob?.cancelAndJoin();linkNotice(deviceLink.execute(job,true,nativeBridge));if(deviceLink.remote&&DeviceLinkForeground.active.value)startRemotePolling()}
                        "status"->linkNotice("Pairing: "+deviceLink.linked()+" · Remote: "+deviceLink.remote+" · Shared: "+deviceLink.shared+" · Pending: "+(deviceLink.pending?.optString("tool")?:"none"))
                        else->linkNotice("/remote on | off | status | approve")
                    }
                }
            }catch(e:CancellationException){throw e}catch(_:Exception){linkNotice("Device Link failed or the instruction is not allowed. Check pairing, memory and connection.")}
        }
        return true
    }
}

/** Exact existing slash-command grammar, independently testable without network. */
internal object ChatDeviceLinkCommands {
    fun command(question: String): String = question.trim().substringBefore(' ').lowercase(java.util.Locale.ROOT)
    fun recognizes(question: String): Boolean = command(question) in setOf("/link","/unlink","/shared","/remember","/forget","/remote")
}
