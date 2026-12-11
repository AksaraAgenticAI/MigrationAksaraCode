package my.aksara.nativeapp.feature.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import my.aksara.nativeapp.core.design.*
import my.aksara.nativeapp.core.linux.AksaraLinuxRuntime
import java.io.File
import java.text.DateFormat
import java.util.Date

/** Read-only, bounded presentation. Unobserved modules must never be described as online. */
internal object ObservatoryPolicy {
    fun modules(route:String):Set<String> = when(route){
        "explorer"->setOf("explorer.list")
        "monitor"->setOf("system.monitor")
        "research"->setOf("deep_research","research.workspace","research")
        "media"->setOf("media.process")
        "linux-observe"->setOf("linux.inventory","linux.probe")
        "studio-observe","studio"->setOf("studio.generate","studio.history")
        "router","network"->setOf("provider.health")
        "voice"->setOf("voice")
        "device-link"->setOf("device.link","device.remote","device.shared")
        "context","memory","chat","thinking","recovery","metrics","compose","intelligence-v8"->emptySet()
        else->emptySet()
    }
    fun label(status:String):String=when(status){
        "running"->"Sedang berjalan"
        "queued"->"Menunggu"
        "ok","returned","completed"->"Hasil diterima"
        "partial"->"Hasil separa / lapuk"
        "unavailable"->"Tidak tersedia"
        "cancelled"->"Dihentikan"
        "saved"->"Rekod disimpan"
        "deleted","cleared"->"Rekod dipadam"
        "credential_present"->"Token sesi ada (kesahan belum disahkan)"
        "unlinked"->"Tiada token setempat"
        "enabled"->"Diaktifkan setempat"
        "disabled"->"Dimatikan setempat"
        else->"Belum diperhatikan"
    }
    fun summary(route:String,active:Map<String,String>,snapshot:NativeRuntimeBus.Snapshot):String{
        val ids=modules(route)
        val running=active.any{(id,status)->id in ids&&status=="running"}
        if(running)return "Sedang berjalan"
        val current=active.entries.firstOrNull{it.key in ids&&it.value=="queued"}
        if(current!=null)return "Menunggu"
        val last=snapshot.recent.lastOrNull{it.module in ids}
        return label(last?.status.orEmpty())
    }
}

@Composable private fun ObservationFact(label:String,value:String){
    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)){
        AksaraText(label,Modifier.weight(1f),size=10f,line=15f,color=AksaraColors.muted)
        if(value.isNotBlank())AksaraText(value,Modifier.weight(1f),size=11f,line=15f,textAlign=androidx.compose.ui.text.style.TextAlign.End)
    }
}

@Composable internal fun AksaraModuleObservatory(route:String,state:ChatState){
    val runtime by NativeRuntimeBus.state.collectAsState()
    val activity by NativeEcosystemBridge.events.collectAsState()
    val context=LocalContext.current
    val local by produceState<String?>(null,route,context){
        value=withContext(Dispatchers.IO){
            when(route){
                "linux-observe"->if(AksaraLinuxRuntime.installed(context))"Kali disahkan dipasang" else "Kali belum disahkan"
                "explorer"->if(File(context.filesDir,"linux-workspace").isDirectory)"Direktori workspace tersedia" else "Workspace belum tersedia"
                "studio-observe","studio"->runCatching{my.aksara.nativeapp.feature.studio.StudioHistoryStore(context).list().size.toString()+" rekod imej setempat"}.getOrElse{"Sejarah tidak dapat dibaca"}
                else->null
            }
        }
    }
    val ids=ObservatoryPolicy.modules(route)
    val current=state.executionTools.filterKeys{it in ids || route=="research"&&it.startsWith("research.")}
    val events=runtime.recent.filter{it.module in ids}.takeLast(5).asReversed()
    AksaraGlassSurface(Modifier.fillMaxWidth(),radius=14.dp,border=androidx.compose.ui.graphics.Color.Transparent){
        Column(Modifier.fillMaxWidth().padding(11.dp),verticalArrangement=Arrangement.spacedBy(6.dp)){
            AksaraText("LIVE OBSERVATORY",size=10f,weight=700,color=AksaraUnifiedGlass.primary,tracking=.6f)
            if(ids.isNotEmpty())ObservationFact("Aktiviti terakhir",ObservatoryPolicy.summary(route,state.executionTools,runtime))
            local?.let{ObservationFact("Snapshot setempat",it)}
            when(route){
                "research"->{
                    ObservationFact("Kajian dengan hasil (proses)",activity.research.toString())
                    ObservationFact("Sudut kajian",""+DeepResearchEngine.angles.size)
                    ObservationFact("Worker chat","Maksimum 2 · ikut sumber")
                    ObservationFact("Evidence terakhir",state.lastEvidenceLevel)
                    AksaraText("Planning → Retrieval → Analisis → Sintesis",size=10f,color=AksaraColors.muted)
                    AksaraText("Minta kajian mendalam dalam Bilik Antara. Ruang kajian pilihan kekal untuk checkpoint dan eksport.",size=10f,line=15f,color=AksaraColors.muted)
                }
                "explorer"->AksaraText("Workspace → Inventori → Pemerhatian. Minta senarai fail dalam chat; pilih workspace untuk pengurusan fail.",size=10f,line=15f,color=AksaraColors.muted)
                "monitor"->AksaraText("Pemerhatian sumber melalui Native System Bridge; snapshot peranti di bawah.",size=10f,line=15f,color=AksaraColors.muted)
                "media"->AksaraText("Pemilihan fail → FFmpeg setempat → Output. Fail dan jenis operasi mesti dipilih secara eksplisit.",size=10f,line=15f,color=AksaraColors.muted)
                "linux-observe"->AksaraText("Kali → Inventori pakej → Diagnostik binari. Terminal kekal berasingan; tiada arahan shell automatik.",size=10f,line=15f,color=AksaraColors.muted)
                "studio-observe","studio"->AksaraText("Prompt → Gateway → FLUX → Sejarah. Minta imej melalui chat atau buka workspace kreatif.",size=10f,line=15f,color=AksaraColors.muted)
                "router","network"->{
                    ObservationFact("Provider terakhir",state.lastProvider.ifBlank{"Belum dilaporkan"})
                    ObservationFact("Model terakhir",state.lastModel.ifBlank{"Belum dilaporkan"})
                    state.providers.forEach{(id,status)->ObservationFact(id,status)}
                }
                "memory","context"->{
                    ObservationFact("Memori",if(state.memoryEnabled)"ON" else "OFF")
                    ObservationFact("Status konteks",state.summaryStatus)
                    if(state.memoryEnabled)ObservationFact("Nota dipilih terakhir",state.nativeTrace?.selectedNotes?.toString()?:"Belum dilaporkan")
                }
                "voice"->ObservationFact("Giliran selesai (proses)",activity.voice.toString())
                "device-link"->{
                    ids.forEach{id->ObservationFact(id,ObservatoryPolicy.label(runtime.latest[id]?.status.orEmpty()))}
                    AksaraText("Status setempat sahaja; bukan heartbeat server atau bukti token masih sah. Pairing dan kelulusan sensitif kekal eksplisit.",size=10f,line=15f,color=AksaraColors.muted)
                }
                else->{
                    ObservationFact("Fasa chat",if(state.busy)ChatResponseLifecycle.label(state.responsePhase).ifBlank{"Memproses"} else "Tiada request aktif")
                    ObservationFact("Respons lengkap (sesi)",state.completedRequests.toString())
                    ObservationFact("Ralat (sesi)",state.failedRequests.toString())
                    ObservationFact("Latency terakhir",state.lastRequestMs?.let{"$it ms"}?:"Belum dilaporkan")
                }
            }
            current.forEach{(id,status)->ObservationFact(id,ObservatoryPolicy.label(status))}
            ids.forEach{id->runtime.metrics[id]?.let{metric->
                ObservationFact(id,""+metric.success+"/"+metric.calls+" OK · "+metric.lastMs+" ms")
                Box(Modifier.fillMaxWidth().height(3.dp).background(AksaraColors.muted.copy(alpha=.2f),RoundedCornerShape(2.dp))){
                    Box(Modifier.fillMaxWidth(if(metric.calls>0)(metric.success.toFloat()/metric.calls).coerceIn(0f,1f) else 0f).height(3.dp).background(AksaraColors.gold,RoundedCornerShape(2.dp)))
                }
            }}
            if(events.isNotEmpty()){
                AksaraText("AKTIVITI TERKINI",size=10f,weight=650,color=AksaraColors.gold)
                events.forEach{event->ObservationFact(event.module,ObservatoryPolicy.label(event.status)+" · "+DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(event.at)))}
            }
            if(route!="chat") AksaraText("Metrik proses setempat · bar menunjukkan nisbah hasil OK, bukan peratus kemajuan atau uptime. Tiada probe berbayar dijalankan oleh paparan.",size=9.5f,line=14f,color=AksaraColors.muted)
        }
    }
}
