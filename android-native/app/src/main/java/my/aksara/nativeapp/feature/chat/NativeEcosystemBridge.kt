package my.aksara.nativeapp.feature.chat

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import my.aksara.nativeapp.core.design.appText

/** Typed metadata signals only. No cross-module mutable chat state or arbitrary task engine. */
internal object NativeEcosystemBridge {
    data class Activity(val chat:Int=0,val voice:Int=0,val research:Int=0)
    private val activity=MutableStateFlow(Activity())
    val events=activity.asStateFlow()
    fun chatCompleted(){activity.update{it.copy(chat=it.chat+1)}}
    fun voiceCompleted(count:Int){if(count>0){activity.update{it.copy(voice=it.voice+count)};NativeRuntimeBus.publish("voice","completed")}}
    fun researchCompleted(){activity.update{it.copy(research=it.research+1)};NativeRuntimeBus.publish("research","completed")}
    data class Proposal(val id:String,val command:String,val expires:Long)
    private val choices=mapOf("kernel" to "uname -a","disk" to "df -h","python" to "python3 --version","gcc" to "gcc --version","packages" to "dpkg-query -W")
    private val proposal=MutableStateFlow<Proposal?>(null)
    val pending=proposal.asStateFlow()
    @Synchronized fun prepare(id:String,now:Long=android.os.SystemClock.elapsedRealtime()):Proposal?{
        val command=choices[id]?:return null
        return Proposal(id,command,now+120000).also{proposal.value=it}
    }
    @Synchronized fun take(id:String,now:Long=android.os.SystemClock.elapsedRealtime()):String?{
        val value=proposal.value?:return null
        if(value.id!=id)return null
        proposal.value=null
        return value.command.takeIf{now<=value.expires}
    }
    @Synchronized fun clear(){proposal.value=null}
    fun reset(){clear();activity.value=Activity();NativeRuntimeBus.reset()}
    /** Optional deterministic command only (`diagnostik linux: <id>`); it prepares, never runs, a typed probe.
     * Product questions and status requests go to the selected model and typed actions, not phrase tables. */
    fun answer(@Suppress("UNUSED_PARAMETER") context:Context,question:String):String?{
        val q=question.trim().lowercase(java.util.Locale.ROOT)
        if(q.startsWith("diagnostik linux:")){
            val id=q.substringAfter(':').trim()
            val p=prepare(id)?:return appText("Diagnostics: kernel, disk, python, gcc, packages. Other shell commands are not accepted.","Pilihan diagnostik: kernel, disk, python, gcc, packages. Tiada arahan shell bebas diterima.")
            return appText("Suggested diagnostic: `","Cadangan diagnostik disediakan: `")+p.command+appText("`. Open Code, copy it within two minutes and run it yourself if it suits you. Nothing was run.","`. Buka Aksara Linux, salin cadangan dalam masa dua minit dan jalankan sendiri jika sesuai. Tiada arahan telah dilaksanakan.")
        }
        return null
    }
}
