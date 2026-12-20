package my.aksara.nativeapp.feature.chat

import my.aksara.nativeapp.core.runCatchingCancellable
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
                "studio-observe","studio"->runCatchingCancellable{my.aksara.nativeapp.feature.studio.StudioHistoryStore(context).list().size.toString()+" rekod imej setempat"}.getOrElse{"Sejarah tidak dapat dibaca"}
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
            if(ids.isNotEmpty())ObservationFact(uiLabel("Last activity","Aktiviti terakhir"),observationDisplay(ObservatoryPolicy.summary(route,state.executionTools,runtime)))
            local?.let{snapshot->
                val display=when {
                    snapshot=="Kali disahkan dipasang"->uiLabel("Linux installation detected","Pemasangan Linux dikesan")
                    snapshot=="Kali belum disahkan"->uiLabel("Linux installation not verified","Pemasangan Linux belum disahkan")
                    snapshot=="Direktori workspace tersedia"->uiLabel("Workspace directory available","Direktori workspace tersedia")
                    snapshot=="Workspace belum tersedia"->uiLabel("Workspace unavailable","Workspace belum tersedia")
                    snapshot=="Sejarah tidak dapat dibaca"->uiLabel("History unreadable","Sejarah tidak dapat dibaca")
                    snapshot.endsWith(" rekod imej setempat")->snapshot.substringBefore(" ")+uiLabel(" local image records"," rekod imej setempat")
                    else->snapshot
                }
                ObservationFact(uiLabel("Local snapshot","Snapshot setempat"),display)
            }
            when(route){
                "research"->{
                    ObservationFact(uiLabel("Research with results (process)","Kajian dengan hasil (proses)"),activity.research.toString())
                    ObservationFact(uiLabel("Research angles","Sudut kajian"),""+DeepResearchEngine.angles.size)
                    ObservationFact("Worker chat",uiLabel("Maximum 2 · resource-dependent","Maksimum 2 · ikut sumber"))
                    ObservationFact(uiLabel("Last evidence","Evidence terakhir"),state.lastEvidenceLevel)
                    AksaraText(uiLabel("Planning → Retrieval → Analysis → Synthesis","Planning → Retrieval → Analisis → Sintesis"),size=10f,color=AksaraColors.muted)
                    AksaraText(uiLabel("Request deep research in Chat. The optional research workspace supports checkpoints and exports.","Minta kajian mendalam dalam Bilik Antara. Ruang kajian pilihan kekal untuk checkpoint dan eksport."),size=10f,line=15f,color=AksaraColors.muted)
                }
                "explorer"->AksaraText(uiLabel("Workspace → Inventory → Observation. Request a file list in Chat; select a workspace to manage files.","Workspace → Inventori → Pemerhatian. Minta senarai fail dalam chat; pilih workspace untuk pengurusan fail."),size=10f,line=15f,color=AksaraColors.muted)
                "monitor"->AksaraText(uiLabel("Resource observation through Native System Bridge; device snapshot below.","Pemerhatian sumber melalui Native System Bridge; snapshot peranti di bawah."),size=10f,line=15f,color=AksaraColors.muted)
                "media"->AksaraText(uiLabel("File selection → Local FFmpeg → Output. Select the file and operation explicitly.","Pemilihan fail → FFmpeg setempat → Output. Fail dan jenis operasi mesti dipilih secara eksplisit."),size=10f,line=15f,color=AksaraColors.muted)
                "linux-observe"->AksaraText(uiLabel("Kali → Package inventory → Binary diagnostics. The terminal remains separate; no automatic shell commands.","Kali → Inventori pakej → Diagnostik binari. Terminal kekal berasingan; tiada arahan shell automatik."),size=10f,line=15f,color=AksaraColors.muted)
                "studio-observe","studio"->AksaraText(uiLabel("Prompt → Gateway → FLUX → History. Request an image in Chat or open the creative workspace.","Prompt → Gateway → FLUX → Sejarah. Minta imej melalui chat atau buka workspace kreatif."),size=10f,line=15f,color=AksaraColors.muted)
                "router","network"->{
                    ObservationFact(uiLabel("Last provider","Provider terakhir"),state.lastProvider.ifBlank{uiLabel("Not reported","Belum dilaporkan")})
                    ObservationFact(uiLabel("Last model","Model terakhir"),state.lastModel.ifBlank{uiLabel("Not reported","Belum dilaporkan")})
                    state.providers.forEach{(id,status)->ObservationFact(id,status)}
                }
                "memory","context"->{
                    ObservationFact(uiLabel("Memory","Memori"),if(state.memoryEnabled)"ON" else "OFF")
                    ObservationFact(uiLabel("Context status","Status konteks"),state.summaryStatus)
                    if(state.memoryEnabled)ObservationFact(uiLabel("Last selected notes","Nota dipilih terakhir"),state.nativeTrace?.selectedNotes?.toString()?:uiLabel("Not reported","Belum dilaporkan"))
                }
                "voice"->ObservationFact(uiLabel("Completed turns (process)","Giliran selesai (proses)"),activity.voice.toString())
                "device-link"->{
                    ids.forEach{id->ObservationFact(id,observationDisplay(ObservatoryPolicy.label(runtime.latest[id]?.status.orEmpty())))}
                    AksaraText(uiLabel("Local status only; not a server heartbeat or proof that a token is valid. Pairing and sensitive approvals remain explicit.","Status setempat sahaja; bukan heartbeat server atau bukti token masih sah. Pairing dan kelulusan sensitif kekal eksplisit."),size=10f,line=15f,color=AksaraColors.muted)
                }
                else->{
                    ObservationFact(uiLabel("Chat phase","Fasa chat"),if(state.busy)ChatResponseLifecycle.label(state.responsePhase,uiLabel("en","ms")=="en").ifBlank{uiLabel("Processing","Memproses")} else uiLabel("No active request","Tiada request aktif"))
                    ObservationFact(uiLabel("Completed responses (session)","Respons lengkap (sesi)"),state.completedRequests.toString())
                    ObservationFact(uiLabel("Errors (session)","Ralat (sesi)"),state.failedRequests.toString())
                    ObservationFact(uiLabel("Last latency","Latency terakhir"),state.lastRequestMs?.let{"$it ms"}?:uiLabel("Not reported","Belum dilaporkan"))
                }
            }
            current.forEach{(id,status)->ObservationFact(id,observationDisplay(ObservatoryPolicy.label(status)))}
            ids.forEach{id->runtime.metrics[id]?.let{metric->
                ObservationFact(id,""+metric.success+"/"+metric.calls+" OK · "+metric.lastMs+" ms")
                Box(Modifier.fillMaxWidth().height(3.dp).background(AksaraColors.muted.copy(alpha=.2f),RoundedCornerShape(2.dp))){
                    Box(Modifier.fillMaxWidth(if(metric.calls>0)(metric.success.toFloat()/metric.calls).coerceIn(0f,1f) else 0f).height(3.dp).background(AksaraColors.foregroundInk,RoundedCornerShape(2.dp)))
                }
            }}
            if(events.isNotEmpty()){
                AksaraText(uiLabel("RECENT ACTIVITY","AKTIVITI TERKINI"),size=10f,weight=650,color=AksaraSemanticColour.primary)
                events.forEach{event->ObservationFact(event.module,observationDisplay(ObservatoryPolicy.label(event.status))+" · "+DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(event.at)))}
            }
            if(route!="chat") AksaraText(uiLabel("Local process metrics · the bar shows the ratio of successful results, not progress or uptime. This display does not run paid probes.","Metrik proses setempat · bar menunjukkan nisbah hasil OK, bukan peratus kemajuan atau uptime. Tiada probe berbayar dijalankan oleh paparan."),size=9.5f,line=14f,color=AksaraColors.muted)
        }
    }
}

/** Preserve existing pure evidence labels; translate only at the UI boundary. */
@Composable private fun observationDisplay(raw:String):String=when(raw){
    "Sedang berjalan"->uiLabel("Running","Sedang berjalan")
    "Menunggu"->uiLabel("Queued","Menunggu")
    "Hasil diterima"->uiLabel("Result received","Hasil diterima")
    "Hasil separa / lapuk"->uiLabel("Partial / stale result","Hasil separa / lapuk")
    "Tidak tersedia"->uiLabel("Unavailable","Tidak tersedia")
    "Dihentikan"->uiLabel("Stopped","Dihentikan")
    "Rekod disimpan"->uiLabel("Record saved","Rekod disimpan")
    "Rekod dipadam"->uiLabel("Record deleted","Rekod dipadam")
    "Token sesi ada (kesahan belum disahkan)"->uiLabel("Session token present (validity unverified)","Token sesi ada (kesahan belum disahkan)")
    "Tiada token setempat"->uiLabel("No local token","Tiada token setempat")
    "Diaktifkan setempat"->uiLabel("Enabled locally","Diaktifkan setempat")
    "Dimatikan setempat"->uiLabel("Disabled locally","Dimatikan setempat")
    "Belum diperhatikan"->uiLabel("Not observed","Belum diperhatikan")
    else->raw
}
