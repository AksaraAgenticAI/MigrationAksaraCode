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
                            if(job.optBoolean("approval"))linkNotice("Remote Android: "+job.optString("tool")+" · "+job.optString("arg").take(180)+". Taip /remote approve untuk luluskan tindakan dan penghantaran hasil.")
                            else if(NativeResourceGovernor.allowExtraWork(app))linkNotice(deviceLink.execute(job,false,nativeBridge))
                        }
                    }
                }catch(e:CancellationException){throw e}catch(_:Exception){linkNotice("Remote Android tergendala. Semak sambungan atau /remote off.")}
                delay(6000)
            }
        }
    }
    fun handleLinkCommand(question:String):Boolean{
        val q=question.trim()
        val command=ChatDeviceLinkCommands.command(q)
        if(!ChatDeviceLinkCommands.recognizes(q))return false
        if(linkJob?.isActive==true){linkNotice("Device Link sedang memproses arahan.");return true}
        val arg=q.substringAfter(' ',"").trim()
        linkJob=scope.launch {
            try{
                check(DeviceLinkForeground.active.value)
                when(command){
                    "/link"->{check(BuildConfig.NATIVE_CORE_ENABLED);remoteJob?.cancel();deviceLink.pause();deviceLink.pair(arg);linkNotice("Android dipasangkan. Sesi maksimum 8 jam; /shared on dan /remote on untuk mengaktifkan fungsi.")}
                    "/unlink"->{remoteEpoch++;remoteJob?.cancel();deviceLink.unlink();linkNotice("Android dinyahpaut dan nota bersama dipadam.")}
                    "/shared"->when(arg){
                        "on"->{check(memoryEnabled()&&contextReadable());deviceLink.enableShared();linkNotice("Nota bersama ON. Gunakan /remember nama teks. Nota peribadi asal tidak disalin.")}
                        "off","clear"->{deviceLink.disableShared();linkNotice("Nota bersama dipadam dan dimatikan.")}
                        "list"->{check(memoryEnabled()&&deviceLink.shared);linkNotice(deviceLink.notes().ifBlank{"Tiada nota bersama."})}
                        else->linkNotice("/shared on | off | list | clear")
                    }
                    "/remember","/forget"->{check(memoryEnabled()&&deviceLink.shared);deviceLink.request(if(command=="/remember")"remember" else "forget",arg);linkNotice("Nota bersama dikemas kini.")}
                    "/remote"->when(arg){
                        "on"->{deviceLink.enableRemote();startRemotePolling();linkNotice("Remote aktif ketika aplikasi di hadapan sahaja. Diagnostik berjalan automatik; tindakan sensitif memerlukan kelulusan.")}
                        "off"->{remoteEpoch++;remoteJob?.cancel();deviceLink.disableRemote();linkNotice("Remote dimatikan.")}
                        "approve"->{val job=deviceLink.pending?:error("Tiada tugasan");check(job.optBoolean("approval"));remoteJob?.cancelAndJoin();linkNotice(deviceLink.execute(job,true,nativeBridge));if(deviceLink.remote&&DeviceLinkForeground.active.value)startRemotePolling()}
                        "status"->linkNotice("Pairing: "+deviceLink.linked()+" · Remote: "+deviceLink.remote+" · Shared: "+deviceLink.shared+" · Pending: "+(deviceLink.pending?.optString("tool")?:"tiada"))
                        else->linkNotice("/remote on | off | status | approve")
                    }
                }
            }catch(e:CancellationException){throw e}catch(_:Exception){linkNotice("Device Link gagal atau arahan tidak dibenarkan. Semak pairing, memori dan sambungan.")}
        }
        return true
    }
}

/** Exact existing slash-command grammar, independently testable without network. */
internal object ChatDeviceLinkCommands {
    fun command(question: String): String = question.trim().substringBefore(' ').lowercase(java.util.Locale.ROOT)
    fun recognizes(question: String): Boolean = command(question) in setOf("/link","/unlink","/shared","/remember","/forget","/remote")
}
