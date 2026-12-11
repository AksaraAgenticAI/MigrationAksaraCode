package my.aksara.nativeapp.feature.chat

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import my.aksara.nativeapp.core.design.*

/**
 * Settings V2: a source-grounded reference catalogue, never a hidden switch panel.
 * Source availability is NOT equivalent to runtime health. Keep shared glass tokens.
 */
internal data class AksaraTechModule(
    val id: String, val group: String, val title: String, val subtitle: String,
    val description: String, val flow: List<String>, val sources: List<String>,
    val caveat: String
)
internal object AksaraTechRegistry {
    const val SYSTEM = "System Architecture"
    const val CAPABILITIES = "Capabilities & Integrations"
    const val DIAGNOSTICS = "Diagnostics & Runtime"
    val groups = listOf(
        Triple(SYSTEM, "code", "Context, reasoning, routing dan recovery"),
        Triple(CAPABILITIES, "network", "Chat, Voice, Studio, Tools dan Memory"),
        Triple(DIAGNOSTICS, "activity", "Prestasi, sumber peranti dan status runtime")
    )
    val moduleIcons=mapOf("intelligence-v8" to "brain","context" to "book","router" to "network","thinking" to "moon","recovery" to "activity","chat" to "chat","voice" to "voice","studio" to "image","research" to "research","memory" to "shield","compose" to "grid","network" to "external","metrics" to "clock","explorer" to "file-text","media" to "video")
    // Each reference is relative to android-native/app/src/main/java/my/aksara/nativeapp.
    val modules = listOf(
        AksaraTechModule("intelligence-v8", SYSTEM, if(my.aksara.nativeapp.BuildConfig.NATIVE_CORE_ENABLED)"Aksara Native Intelligence · V8 candidate" else "Aksara Intelligence V8", "Native cognitive policy · context dan runtime",
            "Fakta projek yang sama digunakan pada soalan modul native dan backend. Jawapan fakta mudah boleh menggunakan APK tanpa model awan.",
            listOf("User intent", "Known project facts", "Local answer or backend", "Provider metadata"),
            listOf("core/network/NativeCognitivePlan.kt", "core/network/NativeRequestPolicy.kt", "feature/chat/ChatViewModel.kt"),
            "Registri ialah fakta reka bentuk, bukan status runtime. Backend versi baharu perlu dideploy."),
        AksaraTechModule("context", SYSTEM, "Context & Session Pipeline", "Request-local context",
            "Penyediaan konteks menggabungkan sejarah dan maklumat relevan sebelum request.",
            listOf("Input pengguna", "Session & context", "Backend request", "Respons"),
            listOf("feature/chat/ContextPolicy.kt", "feature/chat/SessionTimeline.kt", "feature/chat/ChatViewModel.kt"),
            "Pemilihan topik bukan vector embedding. Arkib tersulit sedia ada menyokong ingatan episodik atas permintaan; cloud hanya melalui rujukan eksplisit."),
        AksaraTechModule("router", SYSTEM, "Adaptive AI Orchestration", "Provider routing & provenance",
            if(my.aksara.nativeapp.BuildConfig.NATIVE_CORE_ENABLED) "Android menggunakan Native Gateway berasingan; keputusan konteks dan pemilihan provider bermula di Native Core." else "Android menggunakan Web Gateway lama; Native Core belum diaktifkan.",
            listOf("Chat request", "Backend orchestration", "Provider result", "Metadata display"),
            listOf("core/network/ChatApi.kt", "feature/chat/ProviderIdentity.kt"),
            "Status konfigurasi bukan bukti provider online. Polisi fallback sebenar milik backend."),
        AksaraTechModule("thinking", SYSTEM, "Thinking & Verification", "CAHAYA / GELAP, evidence dan review",
            "Cahaya dan Gelap memilih strategi Native, effort, bajet dan verifikasi mengikut tugas. Metadata hasil sebenar dibezakan daripada sasaran planner.",
            listOf("Thinking mode", "Model & tools", "Evidence metadata", "Paparan jawapan"),
            listOf("feature/chat/AksaraSettings.kt", "feature/chat/P3Intelligence.kt", "core/network/EvidenceIntegrity.kt"),
            "Planner setempat hanyalah pratonton. Semakan jawapan bukan jaminan kebenaran."),
        AksaraTechModule("recovery", SYSTEM, "Reliability & Recovery", "Streaming, cancellation, transport errors",
            "Klien membezakan kegagalan rangkaian, respons dan pembatalan aliran.",
            listOf("Request", "Transport / stream", "Error classification", "User feedback"),
            listOf("core/network/BackendRoutes.kt", "core/network/ChatApi.kt"),
            "Retry tidak boleh menggandakan request yang sudah menjalankan inferens."),
        AksaraTechModule("chat", CAPABILITIES, "Conversational Engine", "NDJSON, Markdown, attachments",
            "Chat Compose memaparkan aliran teks, sumber penyedia, lampiran dan tindakan perbualan.",
            listOf("Input & lampiran", "NDJSON stream", "Message state", "Compose rendering"),
            listOf("feature/chat/AksaraScreen.kt", "feature/chat/AttachmentSendPolicy.kt", "core/network/ChatApi.kt"),
            "Pengguna mesti menekan Hantar sebelum lampiran diproses."),
        AksaraTechModule("voice", CAPABILITIES, "Voice Architecture", "Gemini Live & audio device routing",
            "Sesi Live menggunakan token backend dan laluan audio Android yang tersedia.",
            listOf("Microphone consent", "Live session", "Duplex audio", "Recovery"),
            listOf("feature/voice/VoiceScreen.kt", "feature/voice/VoiceContent.kt", "core/network/BackendRoutes.kt"),
            "Bluetooth, volum dan reconnect memerlukan QA pada peranti fizikal."),
        AksaraTechModule("studio", CAPABILITIES, "Studio Antara", "Cloud image generation",
            "Studio menggunakan endpoint backend untuk jana imej dan penambahbaikan prompt.",
            listOf("Prompt", "Studio backend", "Image provider", "Preview"),
            listOf("feature/studio/", "core/network/BackendRoutes.kt"),
            "Kuota dan provider mungkin berubah."),
        AksaraTechModule("research", CAPABILITIES, "Tools & Research", "Tools, URL dan evidence",
            "Maklumat tool dan tahap bukti dipaparkan apabila backend melaporkannya.",
            listOf("Question", "Backend tool policy", "Sources", "Answer metadata"),
            listOf("core/network/ChatApi.kt", "core/network/EvidenceIntegrity.kt"),
            "Metadata tool bukan bukti sumber sahih atau tool semestinya tersedia."),
        AksaraTechModule("explorer", CAPABILITIES, "Explorer", "Workspace & fail setempat",
            "Inventori dan pengurusan fail workspace setempat menggunakan operasi yang dibenarkan. Cortex mengesan fail baharu atau berubah selepas operasi agent, menawarkan preview dan membenarkan Run skrip dengan PTY berasingan apabila pengguna memilihnya.",
            listOf("Workspace", "Inventori", "Pemeriksaan fail", "Operasi eksplisit"),
            listOf("feature/chat/AksaraNativeCapabilities.kt", "feature/chat/WorkspaceArchives.kt"),
            "Tiada akses fail di luar skop yang dibenarkan; operasi fail memerlukan tindakan pengguna."),
        AksaraTechModule("media", CAPABILITIES, "Media Engine", "FFmpeg · pemprosesan setempat",
            "Ekstrak audio WAV atau klip MP4 daripada fail pilihan pengguna. Autonomous /agent memilih renderer animasi setempat atau media agent berdasarkan jenis visual; hasil diperiksa untuk format, dimensi, FPS dan durasi.",
            listOf("Pilih media", "FFmpeg setempat", "Output workspace", "Eksport pilihan"),
            listOf("feature/chat/AksaraMediaPanel.kt", "core/linux/AksaraMediaEngine.kt","feature/chat/AutonomousCore.kt","feature/chat/AutonomousMediaService.kt"),
            "Tiada upload. Operasi memerlukan pilihan fail dan tindakan eksplisit; keserasian codec bergantung pada input."),
        AksaraTechModule("memory", CAPABILITIES, "Memory & Privacy", "Consent, encrypted drafts, sessions",
            "Sesi, draf tersulit dan pilihan memori dikawal dalam aplikasi.",
            listOf("User consent", "Local storage", "Restore", "Optional export"),
            listOf("feature/chat/AksaraSettings.kt", "feature/chat/ChatViewModel.kt", "core/storage/"),
            "Eksport JSON ialah teks biasa. Memori ON secara lalai untuk pemasangan baharu; pilihan OFF dihormati."),
        AksaraTechModule("compose", DIAGNOSTICS, "Android UI Runtime", "Kotlin, Compose, Haze",
            "Komponen menggunakan token Liquid Glass, typography dan animasi bersama.",
            listOf("Compose state", "Glass tokens", "Haze rendering", "Navigation"),
            listOf("core/design/AksaraDesign.kt", "core/design/AksaraMotion.kt", "feature/chat/AksaraGlassModal.kt"),
            "Prestasi dan visual parity memerlukan ujian fizikal."),
        AksaraTechModule("network", DIAGNOSTICS, "Network & Provider Health", "Netlify and provider snapshots",
            "Konfigurasi laluan backend, status penyedia dan counter request.",
            listOf("API origin", "Transport", "Health snapshot", "User diagnostic"),
            listOf("core/network/BackendRoutes.kt", "feature/chat/ProviderHealthContent.kt"),
            "Status mungkin stale dan tidak menjamin request seterusnya berjaya."),
        AksaraTechModule("metrics", DIAGNOSTICS, "Performance & Diagnostics", "Heap, battery, request counts",
            "Paparan proses Android, status rangkaian dan metrik aplikasi setempat.",
            listOf("Runtime", "Metrics snapshot", "UI report"),
            listOf("feature/chat/AksaraAdvancedSettings.kt", "feature/tools/NativeToolsContent.kt"),
            "Heap bukan jumlah RAM. Ujian thermal, bateri dan Bluetooth perlu peranti sebenar.")
    )
    // Preserve the source registry; combine only duplicate destinations in the UI.
    val related=mapOf("context" to "chat","router" to "network")
    fun presentationModules(group:String)=modules.filter{it.group==group && it.id !in related.values}.map { module ->
        val extra=modules.firstOrNull{it.id==related[module.id]}
        when(module.id){
            "context"->module.copy(title="Chat & Context Pipeline",subtitle="Session, NDJSON, lampiran dan konteks",description=module.description+" "+extra!!.description,flow=listOf("Input & lampiran","Session & context","Backend request / NDJSON stream","Message state & Compose rendering"),sources=(module.sources+extra.sources).distinct(),caveat=module.caveat+" "+extra.caveat)
            "router"->module.copy(title="Adaptive AI & Provider Health",subtitle="Routing, provenance dan network health",description=module.description+" "+extra!!.description,flow=listOf("Chat request & API origin","Routing & transport","Provider result / fallback","Health snapshot & provenance"),sources=(module.sources+extra.sources).distinct(),caveat=module.caveat+" "+extra.caveat)
            "metrics"->module.copy(title="System Monitor & Diagnostics",subtitle="CPU, RAM, bateri, proses dan diagnostik")
            "research"->module.copy(title="Deep Research & Evidence",subtitle="Kajian, tools, sumber dan bukti")
            else->module
        }
    }
}

@Composable internal fun AksaraAdvancedSettings(state: ChatState, onBack: () -> Unit, onRefresh: () -> Unit, onDetail:(Boolean)->Unit={}, onMode:(String)->Unit={}, registerBack:((()->Unit)?)->Unit={},onTitle:(String?)->Unit={}) {
    var group by rememberSaveable { mutableStateOf("") }
    var moduleId by rememberSaveable { mutableStateOf("") }
    val context = LocalContext.current
    val exportReport=androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.CreateDocument("text/plain")){ uri ->
        if(uri!=null)runCatching{context.contentResolver.openOutputStream(uri,"wt")?.use{it.write(NativeRequestTrace.report(state).toByteArray(Charsets.UTF_8))}}
    }
    val selected = AksaraTechRegistry.groups.flatMap{AksaraTechRegistry.presentationModules(it.first)}.firstOrNull { it.id == moduleId }
    LaunchedEffect(group,moduleId){onDetail(group.isNotBlank()||moduleId.isNotBlank());onTitle(selected?.title?:group.takeIf{it.isNotBlank()})}
    fun back(){when {selected!=null->moduleId="";group.isNotBlank()->group="";else->onBack()}}
    val currentBack by rememberUpdatedState<()->Unit>({back()})
    DisposableEffect(Unit){registerBack{currentBack()};onDispose{registerBack(null);onTitle(null)}}
    fluidityBackProgress(enabled=true,animated=aksaraMotionAllowed(),onBack={back()})
    val rootScroll=rememberScrollState()
    val detailScroll=key(group,moduleId){rememberScrollState()}
    Column(Modifier.fillMaxWidth().verticalScroll(if(group.isBlank()&&moduleId.isBlank())rootScroll else detailScroll),verticalArrangement = Arrangement.spacedBy(10.dp)) {

        when {
            selected != null -> {
                AksaraText(selected.description, size=11f, line=17f)
                AksaraModuleObservatory(if(selected.id=="metrics")"monitor" else selected.id,state)
                when(selected.id){
                    "thinking"->{
                        NativeThinkingContent(state,onMode)
                        state.nativeTrace?.rows()?.forEach{(label,value)->AdvancedFact(label,value)}
                    }
                    "explorer"->AksaraExplorer()
                    "media"->AksaraMediaPanel()
                    "research"->{
                        AdvancedHeading("Research & Evidence")
                        AdvancedFact("Alat terakhir",state.lastToolsUsed.joinToString().ifBlank{"Tidak dilaporkan"})
                        AdvancedFact("Status research",state.lastResearchStatus.ifBlank{"Tidak dilaporkan"})
                        AdvancedFact("Evidence",state.lastEvidenceLevel)
                        AksaraDeepResearch()
                    }
                    "metrics"->AksaraSystemMonitor(state)
                    "router"->{
                        AdvancedModelRouting(state)
                        AdvancedHeading("Provider Observatory")
                        val observed=state.providerHealth?.runtime.orEmpty()
                        if(observed.isEmpty())AksaraText("Belum ada sampel runtime dilaporkan.",size=10f,color=AksaraColors.muted)
                        observed.forEach{r->AdvancedFact(r.id,"${r.successes} OK · ${r.failures} gagal · "+(r.averageMs?.let{"$it ms"}?:"—"))}
                        AdvancedFact("Penyedia disahkan Online",state.providers.count{it.second=="online"}.toString())
                        AksaraText("Sampel warm instance, bukan statistik global atau jaminan kuota.",size=10f,color=AksaraColors.muted)
                    }
                }
                AdvancedHeading("Architecture Flow")
                selected.flow.forEachIndexed { i, step ->
                    AksaraGlassSurface(Modifier.fillMaxWidth(), radius=12.dp,
                        border=AksaraModalStyle.border) {
                        AksaraText((i+1).toString()+". "+step,
                            Modifier.padding(horizontal=12.dp,vertical=8.dp),size=11f,weight=600)
                    }
                }
                AdvancedHeading("Implementation References")
                selected.sources.forEach { AksaraText(it,size=10f,line=15f,color=AksaraColors.muted) }
                AdvancedHeading("Verification")
                AksaraText("Source identified · Runtime not guaranteed",
                    size=10.5f,color=AksaraColors.gold)
                AksaraText(selected.caveat,size=10.5f,line=16f,color=AksaraColors.muted)
                if(selected.id=="metrics") {
                    // Single owner for the former Settings > Sistem & Diagnostik tools.
                    // These are real local metrics, not a claimed live provider test.
                    AdvancedHeading("Native Intelligence Inspector")
                    state.nativeTrace?.let{trace->trace.rows().forEach{(key,value)->AdvancedFact(key,value)}} ?: AksaraText("Belum ada request Native dalam sesi ini.",size=10f,color=AksaraColors.muted)
                    if(my.aksara.nativeapp.BuildConfig.NATIVE_CORE_ENABLED){
                        AdvancedHeading("Native Ecosystem · Runtime")
                        val activity by NativeEcosystemBridge.events.collectAsState()
                        AdvancedFact("Chat / Voice / Research", "${activity.chat} / ${activity.voice} / ${activity.research}")
                        AksaraText("ingat sesi lama: topik · rujuk sesi lama: soalan · status peranti · status workspace · status linux · diagnostik linux: kernel",size=10f,line=15f,color=AksaraColors.muted)
                        AksaraText("Ingatan setempat tidak dihantar ke cloud kecuali rujukan eksplisit (Gemini sahaja). Diagnostik native boleh diminta dalam Bilik Antara; halaman ini hanya memerhati.",size=10f,line=15f,color=AksaraColors.muted)
                    }
                    AdvancedHeading("Self-Diagnostic")
                    AksaraSelfDiagnostic(state)
                    AdvancedHeading("Runtime Event Journal")
                    AksaraRuntimeJournal()
                    AdvancedHeading("Current Runtime Snapshot")
                    if(my.aksara.nativeapp.BuildConfig.NATIVE_CORE_ENABLED){
                        val active by my.aksara.nativeapp.core.network.NativeInferenceScheduler.activeCount.collectAsState()
                        AdvancedFact("Native inference lane","$active / 2 aktif")
                    }
                    AdvancedFact("Context",state.summaryStatus)
                    AdvancedFact("Memori",if(state.memoryEnabled)"ON" else "OFF")
                    AdvancedFact("Nota tersimpan",state.memoryNotes.length.toString()+" aksara")
                    AksaraButton("Salin laporan diagnostik",{
                        val clipboard=context.getSystemService(android.content.ClipboardManager::class.java)
                        clipboard?.setPrimaryClip(android.content.ClipData.newPlainText("AKSARA diagnostics",NativeRequestTrace.report(state)))
                    },Modifier.fillMaxWidth(),height=36.dp,size=11f)
                    AksaraButton("Eksport laporan TXT",{exportReport.launch("aksara-diagnostics.txt")},Modifier.fillMaxWidth(),height=36.dp,size=11f)
                    AdvancedFact("Penjimatan kuasa",if(context.getSystemService(PowerManager::class.java)?.isPowerSaveMode==true)"Aktif" else "OFF")
                    AksaraModuleObservatory("device-link",state)
                    AksaraIntelligenceDiagnostics(state)
                    AdvancedHeading("Permission Manager")
                    val micGranted = context.checkSelfPermission(Manifest.permission.RECORD_AUDIO)==PackageManager.PERMISSION_GRANTED
                    val bluetoothGranted = Build.VERSION.SDK_INT<Build.VERSION_CODES.S ||
                        context.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT)==PackageManager.PERMISSION_GRANTED
                    AdvancedFact("Mikrofon",if(micGranted)"Dibenarkan" else "Belum dibenarkan")
                    AdvancedFact("Bluetooth",if(bluetoothGranted)"Dibenarkan / tidak perlu" else "Belum dibenarkan")
                    AksaraButton("Buka kebenaran Android",{
                        context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS)
                            .setData(Uri.parse("package:"+context.packageName)))
                    },Modifier.fillMaxWidth(),height=36.dp,size=10.5f)
                    AksaraText("Log ringkas hanya bilangan dan status, bukan teks prompt. Ujian model sebenar, bateri, haba dan Bluetooth fizikal perlu QA pada peranti.",
                        size=10f,line=15f,color=AksaraColors.muted)
                }
            }
            group.isNotBlank() -> {
                AksaraTechRegistry.presentationModules(group).forEach { module ->
                    AdvancedCard(AksaraTechRegistry.moduleIcons.getValue(module.id),module.title,module.subtitle){moduleId=module.id}
                }

            }
            else -> {
                AksaraNetlifyEnvironment(state,onRefresh)

            }
        }
    }
}

@Composable private fun AdvancedHeading(label:String){
    Spacer(Modifier.height(2.dp))
    AksaraText(label,size=12f,weight=600,color=AksaraColors.gold)
}
@Composable private fun AdvancedFact(label:String,value:String){
    Row(Modifier.fillMaxWidth(), horizontalArrangement=Arrangement.spacedBy(8.dp)){
        AksaraText(label,Modifier.weight(1f),size=10f,color=AksaraColors.muted)
        AksaraText(value.take(100),Modifier.weight(1f),size=10f)
    }
}
@Composable private fun AdvancedCard(icon:String,title:String,description:String,open:()->Unit){
    SettingsGroup(title,description,icon,false,open){}
}

@Composable private fun AdvancedModelRouting(state:ChatState){
    val context=LocalContext.current
    val routingPrefs=remember(context){context.getSharedPreferences("aksara_native_routing",android.content.Context.MODE_PRIVATE)}
    var contextFallback by rememberSaveable { mutableStateOf(routingPrefs.getBoolean("context_fallback",true)) }
    var imageFallback by rememberSaveable { mutableStateOf(routingPrefs.getBoolean("image_fallback",false)) }
    var documentFallback by rememberSaveable { mutableStateOf(routingPrefs.getBoolean("document_fallback",false)) }
    AdvancedFact("Model respons terakhir",state.lastModel.ifBlank{"Belum dilaporkan"})
    AksaraText("Model dipilih automatik mengikut tugasan, kuota dan kesihatan provider.",size=10.5f,color=AksaraColors.muted)
    AdvancedFact("Provider terakhir",state.lastProvider.ifBlank{"Belum disahkan"})
    AdvancedFact("Gateway",if(my.aksara.nativeapp.BuildConfig.NATIVE_CORE_ENABLED)"Android Native" else "Web Gateway")
    AdvancedHeading("Adaptive AI · konteks penuh")
    if(my.aksara.nativeapp.BuildConfig.NATIVE_CORE_ENABLED){
        AksaraText("ON secara lalai. Gemini diutamakan; jika gagal, provider sandaran menerima sejarah, nota memori dan ringkasan terpilih yang sama. Data teks ini diproses oleh provider cloud yang menjawab, termasuk data sensitif dalam sejarah. OFF untuk sesi sulit. Lampiran, rujukan arkib dan soalan sensitif semasa kekal pada laluan asal.",size=11f,line=16f,color=AksaraColors.muted)
        AksaraButton(if(contextFallback)"Fallback konteks: ON" else "Fallback konteks: OFF",{
            contextFallback=!contextFallback
            routingPrefs.edit().putBoolean("context_fallback",contextFallback).apply()
        },Modifier.fillMaxWidth(),height=38.dp,size=11f,enabled=!state.busy)
    }
    if(my.aksara.nativeapp.BuildConfig.NATIVE_CORE_ENABLED){
        AksaraText(uiLabel("Allow eligible cloud vision providers to process selected images and the current question. History and memory are excluded from alternative vision routes. Do not enable for sensitive images.","Benarkan provider vision cloud yang layak memproses imej terpilih dan soalan semasa. Sejarah dan memori tidak disertakan dalam laluan alternatif. Jangan aktifkan untuk imej sensitif."),size=11f,line=16f,color=AksaraColors.muted)
        AksaraButton(uiLabel(if(imageFallback)"Image sharing: On" else "Image sharing: Off",if(imageFallback)"Perkongsian imej: On" else "Perkongsian imej: Off"),{imageFallback=!imageFallback;routingPrefs.edit().putBoolean("image_fallback",imageFallback).apply()},Modifier.fillMaxWidth(),height=38.dp,enabled=!state.busy)
        AksaraText(uiLabel("Allow eligible cloud text models to analyze extracted document text and the current question, without history or memory. Do not enable for confidential documents.","Benarkan model teks cloud yang layak menganalisis teks dokumen dan soalan semasa tanpa sejarah atau memori. Jangan aktifkan untuk dokumen sulit."),size=11f,line=16f,color=AksaraColors.muted)
        AksaraButton(uiLabel(if(documentFallback)"Document sharing: On" else "Document sharing: Off",if(documentFallback)"Perkongsian dokumen: On" else "Perkongsian dokumen: Off"),{documentFallback=!documentFallback;routingPrefs.edit().putBoolean("document_fallback",documentFallback).apply()},Modifier.fillMaxWidth(),height=38.dp,enabled=!state.busy)
    }
    AksaraText("Untuk diagnostik langsung, taip status adaptive ai dalam Bilik Antara.",size=10.5f,color=AksaraColors.muted)
    state.providers.forEach { (id,status) -> AdvancedFact(id,status) }
}
