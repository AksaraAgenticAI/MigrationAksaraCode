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

/** UI-localized view of the source registry. IDs, paths and routing remain canonical. */
internal fun localizedTechModule(module:AksaraTechModule,malay:Boolean):AksaraTechModule{
    fun pick(en:String,ms:String)=if(malay)ms else en
    return when(module.id){
        "intelligence-v8"->module.copy(title=pick("Aksara Native Intelligence","Kecerdasan Native Aksara"),subtitle=pick("Native cognitive policy · context and runtime","Polisi kognitif native · konteks dan runtime"),
            description=pick("The same project facts answer native and backend module questions. Simple factual answers can use the APK without a cloud model.","Fakta projek yang sama digunakan untuk soalan modul native dan backend. Jawapan fakta mudah boleh menggunakan APK tanpa model awan."),flow=if(malay)listOf("Niat pengguna","Fakta projek diketahui","Jawapan setempat atau backend","Metadata provider") else listOf("User intent","Known project facts","Local answer or backend","Provider metadata"),
            caveat=pick("The registry describes design facts, not runtime health. New backend versions require deployment.","Registri menerangkan fakta reka bentuk, bukan status runtime. Backend baharu perlu dideploy."))
        "context"->module.copy(title=pick("Chat & Context Pipeline","Pipeline Chat & Konteks"),subtitle=pick("Session, NDJSON, attachments and context","Sesi, NDJSON, lampiran dan konteks"),
            description=pick("Relevant conversation history and context are prepared before a request. Chat displays streaming text, provider sources, attachments and conversation actions.","Sejarah perbualan dan konteks relevan disediakan sebelum permintaan. Chat memaparkan teks berstrim, sumber provider, lampiran dan tindakan perbualan."),flow=if(malay)listOf("Input & lampiran","Sesi & konteks","Permintaan backend / strim NDJSON","Keadaan mesej & paparan Compose") else listOf("Input & attachments","Session & context","Backend request / NDJSON stream","Message state & Compose rendering"),
            caveat=pick("Topic selection is not necessarily vector retrieval. Encrypted archived recall requires explicit requests; attachments require sending.","Pemilihan topik bukan semestinya carian vektor. Ingatan arkib tersulit memerlukan permintaan eksplisit; lampiran perlu dihantar."))
        "router"->module.copy(title=pick("Adaptive AI & Provider Health","Adaptive AI & Kesihatan Provider"),subtitle=pick("Routing, provenance and network health","Routing, asal respons dan kesihatan rangkaian"),
            description=pick("The active gateway and Native Core policy determine eligible routes and context. Provider metadata reports the resulting route and observed health.","Gateway aktif dan polisi Native Core menentukan laluan dan konteks yang layak. Metadata provider melaporkan laluan dan kesihatan yang diperhatikan."),flow=if(malay)listOf("Permintaan chat & asal API","Routing & pengangkutan","Hasil provider / fallback","Snapshot kesihatan & asal respons") else listOf("Chat request & API origin","Routing & transport","Provider result / fallback","Health snapshot & provenance"),
            caveat=pick("Configuration does not prove online inference. Backend fallback policy and observed samples govern status; no next-request guarantee.","Konfigurasi bukan bukti inferens dalam talian. Polisi fallback backend dan sampel diperhatikan menentukan status; tiada jaminan permintaan seterusnya."))
        "thinking"->module.copy(title=pick("Thinking & Verification","Penaakulan & Pengesahan"),subtitle=pick("Autonomous / Deep Reasoning · evidence and review","Autonomi / Penaakulan mendalam · bukti dan semakan"),
            description=pick("Thinking modes select task-specific strategy, effort, budget and verification. Actual response metadata remains distinct from planner targets.","Mod pemikiran memilih strategi, usaha, bajet dan pengesahan mengikut tugas. Metadata respons sebenar dibezakan daripada sasaran planner."),flow=if(malay)listOf("Mod pemikiran","Model & alat","Metadata bukti","Paparan jawapan") else listOf("Thinking mode","Model & tools","Evidence metadata","Answer display"),
            caveat=pick("The local planner is a preview. Reviewing an answer does not guarantee correctness.","Planner setempat ialah pratonton. Semakan jawapan bukan jaminan ketepatan."))
        "recovery"->module.copy(title=pick("Reliability & Recovery","Kebolehpercayaan & Pemulihan"),subtitle=pick("Streaming, cancellation and transport errors","Strim, pembatalan dan ralat pengangkutan"),
            description=pick("The client distinguishes network failures, response failures and stream cancellation.","Klien membezakan kegagalan rangkaian, respons dan pembatalan strim."),flow=if(malay)listOf("Permintaan","Pengangkutan / strim","Klasifikasi ralat","Maklum balas pengguna") else listOf("Request","Transport / stream","Error classification","User feedback"),
            caveat=pick("Retry must not duplicate inference that already ran.","Cubaan semula tidak boleh menggandakan inferens yang sudah berjalan."))
        "voice"->module.copy(title=pick("Voice Architecture","Seni Bina Suara"),subtitle=pick("Gemini Live & audio routing","Gemini Live & routing audio"),
            description=pick("Live sessions use backend tokens and available Android audio routes.","Sesi Live menggunakan token backend dan laluan audio Android yang tersedia."),flow=if(malay)listOf("Izin mikrofon","Sesi langsung","Audio dupleks","Pemulihan") else listOf("Microphone consent","Live session","Duplex audio","Recovery"),
            caveat=pick("Bluetooth, volume and reconnection require physical device QA.","Bluetooth, volum dan sambungan semula memerlukan QA peranti fizikal."))
        "studio"->module.copy(title=pick("Studio","Studio"),subtitle=pick("Cloud image generation","Penjanaan imej awan"),
            description=pick("Studio uses backend endpoints for image generation and prompt enhancement.","Studio menggunakan endpoint backend untuk penjanaan imej dan penambahbaikan prompt."),flow=if(malay)listOf("Prompt","Backend Studio","Provider imej","Pratonton") else listOf("Prompt","Studio backend","Image provider","Preview"),
            caveat=pick("Quotas and providers may change.","Kuota dan provider mungkin berubah."))
        "research"->module.copy(title=pick("Deep Research & Evidence","Kajian Mendalam & Bukti"),subtitle=pick("Research, tools, sources and evidence","Kajian, alat, sumber dan bukti"),
            description=pick("Tool information and evidence levels are displayed when the backend reports them.","Maklumat alat dan tahap bukti dipaparkan apabila backend melaporkannya."),flow=if(malay)listOf("Soalan","Polisi alat backend","Sumber","Metadata jawapan") else listOf("Question","Backend tool policy","Sources","Answer metadata"),
            caveat=pick("Tool metadata does not establish source accuracy or tool availability.","Metadata alat bukan bukti ketepatan sumber atau ketersediaan alat."))
        "explorer"->module.copy(title=pick("Explorer","Explorer"),subtitle=pick("Workspace & local files","Workspace & fail setempat"),
            description=pick("Authorized local workspace file operations reuse Cortex. New or changed files can be previewed, and selected scripts can run in a separate PTY.","Operasi fail workspace setempat yang dibenarkan menggunakan Cortex. Fail baharu atau berubah boleh dipratonton, dan skrip terpilih boleh dijalankan dalam PTY berasingan."),flow=if(malay)listOf("Workspace","Inventori","Pemeriksaan fail","Operasi eksplisit") else listOf("Workspace","Inventory","File inspection","Explicit operation"),
            caveat=pick("No file access outside the authorized scope; file operations require user action.","Tiada akses fail di luar skop dibenarkan; operasi fail memerlukan tindakan pengguna."))
        "media"->module.copy(title=pick("Media Engine","Enjin Media"),subtitle=pick("FFmpeg · local processing","FFmpeg · pemprosesan setempat"),
            description=pick("Extract WAV audio or MP4 clips from selected files. Autonomous /agent chooses an existing renderer or media agent; artifacts are checked for format, dimensions, FPS and duration.","Ekstrak audio WAV atau klip MP4 daripada fail terpilih. Autonomous /agent memilih renderer atau media agent sedia ada; hasil diperiksa mengikut format, dimensi, FPS dan durasi."),flow=if(malay)listOf("Pilih media","FFmpeg setempat","Output workspace","Eksport pilihan") else listOf("Select media","Local FFmpeg","Workspace output","Optional export"),
            caveat=pick("No upload. Operations require explicit file and action selection; codec compatibility depends on input.","Tiada muat naik. Operasi memerlukan pemilihan fail dan tindakan eksplisit; keserasian codec bergantung pada input."))
        "memory"->module.copy(title=pick("Memory & Privacy","Memori & Privasi"),subtitle=pick("Consent, encrypted drafts and sessions","Izin, draf tersulit dan sesi"),
            description=pick("Sessions, encrypted drafts and memory preferences are controlled in the app.","Sesi, draf tersulit dan pilihan memori dikawal dalam aplikasi."),flow=if(malay)listOf("Izin pengguna","Storan setempat","Pulihkan","Eksport pilihan") else listOf("User consent","Local storage","Restore","Optional export"),
            caveat=pick("JSON exports are plain text. Memory defaults to ON on fresh installations; OFF is respected.","Eksport JSON ialah teks biasa. Memori ON secara lalai untuk pemasangan baharu; pilihan OFF dihormati."))
        "compose"->module.copy(title=pick("Android UI Runtime","Runtime UI Android"),subtitle=pick("Kotlin, Compose, Haze","Kotlin, Compose, Haze"),
            description=pick("Components share Liquid Glass tokens, typography and animation.","Komponen berkongsi token Liquid Glass, tipografi dan animasi."),flow=if(malay)listOf("Keadaan Compose","Token Glass","Paparan Haze","Navigasi") else listOf("Compose state","Glass tokens","Haze rendering","Navigation"),
            caveat=pick("Performance and visual parity require physical device testing.","Prestasi dan pariti visual memerlukan ujian peranti fizikal."))
        "metrics"->module.copy(title=pick("System Monitor & Diagnostics","Pemantauan Sistem & Diagnostik"),subtitle=pick("CPU, RAM, battery, processes and diagnostics","CPU, RAM, bateri, proses dan diagnostik"),
            description=pick("Displays Android process metrics, network status and local app readings.","Memaparkan metrik proses Android, status rangkaian dan bacaan aplikasi setempat."),flow=if(malay)listOf("Runtime","Snapshot metrik","Laporan UI") else listOf("Runtime","Metrics snapshot","UI report"),
            caveat=pick("Heap is not total RAM. Thermal, battery and Bluetooth tests require a real device.","Heap bukan jumlah RAM. Ujian haba, bateri dan Bluetooth memerlukan peranti sebenar."))
        else->module
    }
}

@Composable internal fun AksaraAdvancedSettings(state: ChatState, onBack: () -> Unit, onRefresh: () -> Unit, onDetail:(Boolean)->Unit={}, onMode:(String)->Unit={}, registerBack:((()->Unit)?)->Unit={},onTitle:(String?)->Unit={}) {
    var group by rememberSaveable { mutableStateOf("") }
    var moduleId by rememberSaveable { mutableStateOf("") }
    val context = LocalContext.current
    val exportReport=androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.CreateDocument("text/plain")){ uri ->
        if(uri!=null)runCatching{context.contentResolver.openOutputStream(uri,"wt")?.use{it.write(NativeRequestTrace.report(state).toByteArray(Charsets.UTF_8))}}
    }
    val malay=uiLabel("en","ms")=="ms"
    val selected = AksaraTechRegistry.groups.flatMap{AksaraTechRegistry.presentationModules(it.first)}.firstOrNull { it.id == moduleId }?.let{localizedTechModule(it,malay)}
    LaunchedEffect(group,moduleId,malay){onDetail(group.isNotBlank()||moduleId.isNotBlank());onTitle(selected?.title?:group.takeIf{it.isNotBlank()})}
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
                        state.nativeTrace?.rows(uiLabel("en","ms")=="en")?.forEach{(label,value)->AdvancedFact(label,value)}
                    }
                    "explorer"->AksaraExplorer()
                    "media"->AksaraMediaPanel()
                    "research"->{
                        AdvancedHeading(uiLabel("Research & Evidence","Kajian & Bukti"))
                        AdvancedFact(uiLabel("Last tools","Alat terakhir"),state.lastToolsUsed.joinToString().ifBlank{uiLabel("Not reported","Tidak dilaporkan")})
                        AdvancedFact(uiLabel("Research status","Status research"),state.lastResearchStatus.ifBlank{uiLabel("Not reported","Tidak dilaporkan")})
                        AdvancedFact(uiLabel("Evidence","Bukti"),state.lastEvidenceLevel)
                        AksaraDeepResearch()
                    }
                    "metrics"->AksaraSystemMonitor(state)
                    "router"->{
                        AdvancedModelRouting(state)
                        AdvancedHeading(uiLabel("Provider Observatory","Pemerhatian Provider"))
                        val observed=state.providerHealth?.runtime.orEmpty()
                        if(observed.isEmpty())AksaraText(uiLabel("No runtime samples reported yet.","Belum ada sampel runtime dilaporkan."),size=10f,color=AksaraColors.muted)
                        observed.forEach{r->AdvancedFact(r.id,"${r.successes} OK · ${r.failures} "+uiLabel("failed","gagal")+" · "+(r.averageMs?.let{"$it ms"}?:"—"))}
                        AdvancedFact(uiLabel("Verified online providers","Penyedia disahkan Online"),state.providers.count{it.second=="online"}.toString())
                        AksaraText(uiLabel("Warm-instance samples, not global statistics or a quota guarantee.","Sampel warm instance, bukan statistik global atau jaminan kuota."),size=10f,color=AksaraColors.muted)
                    }
                }
                AdvancedHeading(uiLabel("Architecture Flow","Aliran Seni Bina"))
                selected.flow.forEachIndexed { i, step ->
                    AksaraGlassSurface(Modifier.fillMaxWidth(), radius=12.dp,
                        border=AksaraModalStyle.border) {
                        AksaraText((i+1).toString()+". "+step,
                            Modifier.padding(horizontal=12.dp,vertical=8.dp),size=11f,weight=600)
                    }
                }
                AdvancedHeading(uiLabel("Implementation References","Rujukan Implementasi"))
                selected.sources.forEach { AksaraText(it,size=10f,line=15f,color=AksaraColors.muted) }
                AdvancedHeading(uiLabel("Verification","Pengesahan"))
                AksaraText(uiLabel("Source identified · Runtime not guaranteed","Sumber dikenal pasti · Runtime belum dijamin"),
                    size=10.5f,color=AksaraColors.foregroundInk)
                AksaraText(selected.caveat,size=10.5f,line=16f,color=AksaraColors.muted)
                if(selected.id=="metrics") {
                    // Single owner for the former Settings > Sistem & Diagnostik tools.
                    // These are real local metrics, not a claimed live provider test.
                    AdvancedHeading(uiLabel("Native Intelligence Inspector","Pemeriksa Native Intelligence"))
                    state.nativeTrace?.let{trace->trace.rows(uiLabel("en","ms")=="en").forEach{(key,value)->AdvancedFact(key,value)}} ?: AksaraText(uiLabel("No native request in this session yet.","Belum ada request Native dalam sesi ini."),size=10f,color=AksaraColors.muted)
                    if(my.aksara.nativeapp.BuildConfig.NATIVE_CORE_ENABLED){
                        AdvancedHeading(uiLabel("Native Ecosystem · Runtime","Ekosistem Native · Runtime"))
                        val activity by NativeEcosystemBridge.events.collectAsState()
                        AdvancedFact("Chat / Voice / Research", "${activity.chat} / ${activity.voice} / ${activity.research}")
                        AksaraText("ingat sesi lama: topik · rujuk sesi lama: soalan · status peranti · status workspace · status linux · diagnostik linux: kernel",size=10f,line=15f,color=AksaraColors.muted)
                        AksaraText(uiLabel("Explicit episodic recall follows context policy and eligible routes. Native diagnostics can be requested in Chat; this page is read-only.","Ingatan episodik untuk rujukan eksplisit tertakluk kepada polisi konteks dan laluan yang layak. Diagnostik native boleh diminta dalam Chat; halaman ini hanya memerhati."),size=10f,line=15f,color=AksaraColors.muted)
                    }
                    AdvancedHeading(uiLabel("Self-Diagnostic","Diagnostik Kendiri"))
                    AksaraSelfDiagnostic(state)
                    AdvancedHeading(uiLabel("Runtime Event Journal","Jurnal Acara Runtime"))
                    AksaraRuntimeJournal()
                    AdvancedHeading(uiLabel("Current Runtime Snapshot","Snapshot Runtime Semasa"))
                    if(my.aksara.nativeapp.BuildConfig.NATIVE_CORE_ENABLED){
                        val active by my.aksara.nativeapp.core.network.NativeInferenceScheduler.activeCount.collectAsState()
                        AdvancedFact(uiLabel("Native inference lane","Laluan inferens native"),uiLabel("$active / 2 active","$active / 2 aktif"))
                    }
                    AdvancedFact(uiLabel("Context","Konteks"),uiStatusLabel(state.summaryStatus))
                    AdvancedFact(uiLabel("Memory","Memori"),if(state.memoryEnabled)"ON" else "OFF")
                    AdvancedFact(uiLabel("Saved notes","Nota tersimpan"),state.memoryNotes.length.toString()+uiLabel(" characters"," aksara"))
                    AksaraButton(uiLabel("Copy diagnostic report","Salin laporan diagnostik"),{
                        val clipboard=context.getSystemService(android.content.ClipboardManager::class.java)
                        clipboard?.setPrimaryClip(android.content.ClipData.newPlainText("AKSARA diagnostics",NativeRequestTrace.report(state)))
                    },Modifier.fillMaxWidth(),height=36.dp,size=11f)
                    AksaraButton(uiLabel("Export TXT report","Eksport laporan TXT"),{exportReport.launch("aksara-diagnostics.txt")},Modifier.fillMaxWidth(),height=36.dp,size=11f)
                    AdvancedFact(uiLabel("Power saving","Penjimatan kuasa"),if(context.getSystemService(PowerManager::class.java)?.isPowerSaveMode==true)uiLabel("Active","Aktif") else "OFF")
                    AksaraModuleObservatory("device-link",state)
                    AksaraIntelligenceDiagnostics(state)
                    AdvancedHeading(uiLabel("Permission Manager","Pengurusan Kebenaran"))
                    val micGranted = context.checkSelfPermission(Manifest.permission.RECORD_AUDIO)==PackageManager.PERMISSION_GRANTED
                    val bluetoothGranted = Build.VERSION.SDK_INT<Build.VERSION_CODES.S ||
                        context.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT)==PackageManager.PERMISSION_GRANTED
                    AdvancedFact(uiLabel("Microphone","Mikrofon"),if(micGranted)uiLabel("Granted","Dibenarkan") else uiLabel("Not granted","Belum dibenarkan"))
                    AdvancedFact("Bluetooth",if(bluetoothGranted)uiLabel("Granted / not required","Dibenarkan / tidak perlu") else uiLabel("Not granted","Belum dibenarkan"))
                    AksaraButton(uiLabel("Open Android permissions","Buka kebenaran Android"),{
                        context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS)
                            .setData(Uri.parse("package:"+context.packageName)))
                    },Modifier.fillMaxWidth(),height=36.dp,size=10.5f)
                    AksaraText(uiLabel("The brief log contains counts and statuses, not prompt text. Actual model, battery, thermal and Bluetooth tests require device QA.","Log ringkas hanya bilangan dan status, bukan teks prompt. Ujian model sebenar, bateri, haba dan Bluetooth fizikal perlu QA pada peranti."),
                        size=10f,line=15f,color=AksaraColors.muted)
                }
            }
            group.isNotBlank() -> {
                AksaraTechRegistry.presentationModules(group).forEach { module ->
                    val display=localizedTechModule(module,malay)
                    AdvancedCard(AksaraTechRegistry.moduleIcons.getValue(module.id),display.title,display.subtitle){moduleId=module.id}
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
    AksaraText(label,size=12f,weight=600,color=AksaraColors.foregroundInk)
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
    var contextFallback by rememberSaveable { mutableStateOf(routingPrefs.getBoolean("context_fallback",false)) }
    AdvancedFact(uiLabel("Last response model","Model respons terakhir"),state.lastModel.ifBlank{uiLabel("Not reported","Belum dilaporkan")})
    AksaraText(uiLabel("Models are selected automatically according to task, quota and provider health.","Model dipilih automatik mengikut tugasan, kuota dan kesihatan provider."),size=10.5f,color=AksaraColors.muted)
    AdvancedFact(uiLabel("Last provider","Provider terakhir"),state.lastProvider.ifBlank{uiLabel("Unverified","Belum disahkan")})
    AdvancedFact("Gateway",if(my.aksara.nativeapp.BuildConfig.NATIVE_CORE_ENABLED)"Android Native" else "Web Gateway")
    AdvancedHeading(uiLabel("Adaptive routing","Routing Adaptive"))
    if(my.aksara.nativeapp.BuildConfig.NATIVE_CORE_ENABLED){
        AksaraText(uiLabel("Automatic routing stays available for eligible standalone requests. Enable context sharing only if additional eligible providers may receive selected conversation context. Attachment sharing still requires its own approval. Existing explicit choices are preserved.","Routing automatik kekal tersedia untuk permintaan tersendiri yang layak. Aktifkan perkongsian konteks hanya jika provider tambahan yang layak boleh menerima konteks perbualan terpilih. Perkongsian lampiran masih memerlukan kelulusan sendiri. Pilihan eksplisit sedia ada dikekalkan."),size=11f,line=16f,color=AksaraColors.muted)
        AksaraButton(uiLabel(if(contextFallback)"Context sharing: On" else "Context sharing: Off",if(contextFallback)"Perkongsian konteks: On" else "Perkongsian konteks: Off"),{
            contextFallback=!contextFallback
            routingPrefs.edit().putBoolean("context_fallback",contextFallback).apply()
        },Modifier.fillMaxWidth(),height=38.dp,size=11f,enabled=!state.busy)
    }
    AksaraText(uiLabel("For live diagnostics, type uji adaptive ai aksara in Chat.","Untuk diagnostik langsung, taip uji adaptive ai aksara dalam Chat."),size=10.5f,color=AksaraColors.muted)
    state.providers.forEach { (id,status) -> AdvancedFact(id,uiStatusLabel(status)) }
}
