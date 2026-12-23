package my.aksara.nativeapp.feature.chat

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import my.aksara.nativeapp.core.design.*
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics

/** Every category has a distinct, present icon. Do not duplicate semantic identities. */
internal val SettingsCategoryIcons = mapOf(
    "Chat & Lampiran" to "chat",
    "Voice & Audio" to "voice",
    "Privacy" to "shield",
    "Tentang Aksara" to "home",
    "Evaluation & Benchmark" to "benchmark-neural"
)

/** P3 + P4 user-facing settings. Controls here are wired to real storage/backend metadata. */
@Composable
internal fun AksaraSettings(
    state:ChatState,
    composerDraft:String,
    onClose:()->Unit,
    onRefresh:()->Unit,
    onMode:(String)->Unit,
    onMemory:(Boolean,String)->Unit,
    onExport:()->Unit,
    onImport:()->Unit,
    onSaveDraft:suspend(String)->Boolean,
    onRemoveDraft:suspend(String)->Boolean,
    onUseDraft:(String)->Unit,
    onErase:suspend()->Boolean,
    onVoice:()->Unit,
    onAsk:(String)->Unit={},initialSection:String="",onAdaptive:()->Unit={},onSessions:()->Unit={},onOpen:(String)->Unit={},onConnectors:()->Unit={},onClearMemory:()->Unit={onMemory(false,"")}
) {
    val context=LocalContext.current
    val scope=rememberCoroutineScope()
    val preferences=remember(context){context.getSharedPreferences("aksara_voice",android.content.Context.MODE_PRIVATE)}
    var expanded by rememberSaveable(initialSection) { mutableStateOf(when(initialSection){"engineering","privacy","Privacy"->"";"Memori & Privasi","memory-summary"->"Chat & Lampiran";else->initialSection}) }
    var customizePage by rememberSaveable { mutableStateOf("") }
    var advancedPage by rememberSaveable(initialSection) { mutableStateOf(initialSection=="engineering") }
    var advancedTitle by remember { mutableStateOf<String?>(null) }
    var advancedBack by remember { mutableStateOf<(() -> Unit)?>(null) }
    var privacyPage by rememberSaveable(initialSection) { mutableStateOf(initialSection in setOf("privacy","Privacy")) }
    var memoryPage by rememberSaveable(initialSection) { mutableStateOf(if(initialSection=="memory-summary")"summary" else "") }
    var confirmClearMemory by remember { mutableStateOf(false) }
    var evaluationPage by rememberSaveable { mutableStateOf(false) }
    var notice by remember { mutableStateOf("") }
    var captions by rememberSaveable { mutableStateOf(preferences.getBoolean("captions_visible",false)) }
    var pushToTalk by rememberSaveable { mutableStateOf(preferences.getBoolean("push_to_talk",false)) }

    fun back(){notice="";when{customizePage.isNotBlank()->customizePage="";evaluationPage->evaluationPage=false;memoryPage.isNotBlank()->{memoryPage="";confirmClearMemory=false};privacyPage->privacyPage=false;advancedPage->{if(advancedBack!=null)advancedBack?.invoke() else advancedPage=false};expanded in setOf("Audio Devices","Voice Models","Voice Diagnostics")->expanded="Voice & Audio";expanded.isNotBlank()->expanded="";else->onClose()}}
    if(expanded=="Update"){my.aksara.nativeapp.feature.update.UpdatePage(onClose={expanded=""});return}
    val backProgress=fluidityBackProgress(enabled=!advancedPage,animated=aksaraMotionAllowed(),onBack={back()})
    CompositionLocalProvider(LocalFluidityBackProgress provides backProgress) {
    val compactDetail=!advancedPage&&!privacyPage&&!evaluationPage&&expanded in setOf("Chat & Lampiran","Voice & Audio","Audio Devices","Voice Models","Voice Diagnostics","Tentang Aksara")
    AksaraGlassModal(onClose = {back()},
        imeAware=memoryPage=="summary",
        refinedWallpaperOptics=(expanded.isBlank()||expanded=="Tentang Aksara")&&!advancedPage&&!privacyPage&&!evaluationPage,
        preferredHeight = when { compactDetail->androidx.compose.ui.unit.Dp.Unspecified; advancedPage->620.dp; expanded.isBlank()&&!advancedPage&&!privacyPage&&!evaluationPage->840.dp; else->620.dp }) {
        Column((if(compactDetail) Modifier.fillMaxWidth() else Modifier.fillMaxSize()).padding(AksaraSpacing.dialogPadding)) {
                AksaraDialogHeader(
                    when {
                        expanded=="customize"->AksaraCustomizeTitle(customizePage)
                        evaluationPage->uiLabel("Evaluation & Benchmark","Evaluation & Benchmark")
                        privacyPage->uiLabel("Privacy","Privasi")
                        advancedPage->advancedTitle?:uiLabel("Aksara Engineering","Kejuruteraan Aksara")
                        else->when(expanded){
                            "Chat & Lampiran"->when(memoryPage){"summary"->uiLabel("Memory Summary","Ringkasan Memori");"settings"->uiLabel("Memory Settings","Tetapan Memori");else->uiLabel("Chat & Attachments","Chat & Lampiran")}
                            "Tentang Aksara"->uiLabel("About","Tentang")
                            "Notification"->"Notification"
                            "Voice & Audio"->uiLabel("Voice & Audio","Suara & Audio")
                            "Voice Diagnostics"->uiLabel("Diagnostics","Diagnostik")
                            "account"->uiLabel("Account","Akaun")
                            else->expanded.ifBlank{uiLabel("Settings","Tetapan")}
                        }
                    },onBack={back()}
                )
                Spacer(Modifier.height(10.dp))
                key(expanded,privacyPage,evaluationPage,advancedPage,customizePage,memoryPage) {
                AksaraModalPages((if(compactDetail) Modifier.fillMaxWidth() else Modifier.weight(1f)).then(if(privacyPage)Modifier.clipToBounds() else Modifier).aksaraMotionEntrance(listOf(expanded,privacyPage,advancedPage,customizePage,memoryPage),enabled=!state.busy),verticalArrangement=Arrangement.spacedBy(AksaraSpacing.modalContentGap), enabled=!advancedPage) {
                    if(expanded=="account") {
                        LocalAccountSettings()
                    } else if(expanded=="customize") {
                        AksaraCustomize(customizePage,onPage={customizePage=it})
                    } else if(evaluationPage) {
                        AksaraEvaluationBenchmark(state)
                    } else if(privacyPage) {
                        AksaraPrivacyDataControl(onErase=onErase,enabled=state.loaded&&!state.busy)
                    } else if(advancedPage) {
                        AksaraAdvancedSettings(state,onBack={advancedPage=false},onRefresh=onRefresh,onMode=onMode,registerBack={advancedBack=it},onTitle={advancedTitle=it})
                    } else if(expanded.isBlank()) {
                        AksaraSettingsCluster {
                            AksaraAccountEntry { expanded="account" }
                            AdaptiveEntryRow(state,showStatus=true,onClick=onAdaptive)
                        }
                        AksaraSettingsCluster {
                            AksaraSettingsRow(uiLabel("Customize","Personalisasi"),"customize",{expanded="customize";customizePage=""})
                            AksaraSettingsRow(uiLabel("Notification","Notifikasi"),"notification-settings",{notice="";expanded="Notification"})
                        }
                        AksaraSettingsCluster {
                            AksaraSettingsAlignedRow(uiLabel("Voice & Audio","Suara & Audio"),{notice="";expanded="Voice & Audio"},icon={AksaraIcon("headphones",Modifier.size(20.dp),AksaraUnifiedGlass.primary)})
                            AksaraSettingsRow(uiLabel("Chat & Attachments","Chat & Lampiran"),"chat-module",{notice="";expanded="Chat & Lampiran"},navigationInk=true)
                            AksaraSettingsRow(uiLabel("Evaluation & Benchmark","Penilaian & Penanda Aras"),"benchmark-neural",{notice="";evaluationPage=true})
                        }
                        AksaraSettingsCluster {
                            AksaraSettingsRow("Cortex","cortex",{onOpen("linux-page")},navigationInk=true)
                            AksaraSettingsRow(uiLabel("Today","Hari Ini"),"calendar",{onOpen("today")})
                            AksaraSettingsRow(uiLabel("Browser","Pelayar"),"browser",{onOpen("browser")},navigationInk=true)
                            AksaraSettingsRow(uiLabel("Literature","Sastera"),"sastera",{onOpen("literary-notice")},navigationInk=true)
                            AksaraSettingsRow(uiLabel("Shared Workspace","Ruang Kerja Dikongsi"),"attachment-folder-open",{onOpen("explorer")})
                            AksaraSettingsRow(uiLabel("System Monitor","Pemantau Sistem"),"activity",{onOpen("monitor")})
                        }
                        AksaraSettingsCluster {
                            AksaraSettingsRow(uiLabel("Report a Problem","Laporkan Masalah"),"report-issue",{notice="";expanded="Report a Problem"})
                            AksaraSettingsRow(uiLabel("Privacy","Privasi"),"privacy",{notice="";privacyPage=true},navigationInk=true)
                            AksaraSettingsRow("Update","download",{notice="";expanded="Update"})
                            AksaraSettingsRow(uiLabel("About","Tentang"),"info",{notice="";expanded="Tentang Aksara"})
                        }

                    } else {
                        when(expanded) {
                                "Chat & Lampiran" -> {
                                    val exportWarning=uiLabel("JSON export is plain text. Original attachments and memory are excluded.","JSON eksport ialah teks biasa. Lampiran asal dan memori tidak termasuk.")
                                    val exportCancel=uiLabel("Cancel","Batal")
                                    val exportConfirm=uiLabel("Export","Eksport")
                                    val draftSaved=uiLabel("Draft encrypted on this device.","Draf disulitkan pada peranti.")
                                    val draftSaveFailed=uiLabel("Empty draft, active request, or save failed.","Teks kosong, request aktif, atau simpanan tidak berjaya.")
                                    val draftDeleteFailed=uiLabel("Could not delete draft.","Gagal memadam draf.")
                                    val canEdit=state.loaded&&!state.busy
                                    when(memoryPage){
                                        "summary"->AksaraMemoryContent(state,onMemory)
                                        "settings"->{
                                            val on=uiLabel("On","Hidup");val off=uiLabel("Off","Mati")
                                            AksaraGlobalSelector(listOf(on,off),if(state.memoryEnabled)on else off,enabled=canEdit){choice->onMemory(choice==on,state.memoryNotes)}
                                        }
                                        else->{
                                    AksaraSettingsCluster {
                                            MemoryNavigationRow(uiLabel("Memory Summary","Ringkasan Memori"),{memoryPage="summary"})
                                            MemoryNavigationRow(uiLabel("Memory Settings","Tetapan Memori"),{memoryPage="settings"})
                                            MemoryNavigationRow(uiLabel("Session","Sesi"),onSessions,enabled=canEdit)
                                            MemoryNavigationRow(uiLabel("Clear Memory","Kosongkan Memori"),{confirmClearMemory=true},enabled=canEdit,destructive=true)
                                            if(confirmClearMemory){
                                                AksaraText(uiLabel("Turn memory off and clear saved notes, goals and learned skills? Chat history is retained.","Matikan memori dan kosongkan nota, matlamat serta kemahiran tersimpan? Sejarah chat dikekalkan."),size=11f)
                                                Row(horizontalArrangement=Arrangement.spacedBy(6.dp)){
                                                    AksaraButton(uiLabel("Cancel","Batal"),{confirmClearMemory=false},Modifier.weight(1f),height=36.dp)
                                                    AksaraButton(uiLabel("Clear","Kosongkan"),{onClearMemory();confirmClearMemory=false},Modifier.weight(1f),height=36.dp,enabled=canEdit)
                                                }
                                            }
                                    }
                                    Spacer(Modifier.height(7.dp))
                                    Row(horizontalArrangement=Arrangement.spacedBy(7.dp)){
                                        AksaraButton(uiLabel("Export JSON","Eksport JSON"),{android.app.AlertDialog.Builder(context).setMessage(exportWarning).setNegativeButton(exportCancel,null).setPositiveButton(exportConfirm){_,_->onExport()}.show()},Modifier.weight(1f),
                                            height=36.dp,size=10f,enabled=state.loaded&&!state.busy)
                                        AksaraButton(uiLabel("Import JSON","Import JSON"),onImport,Modifier.weight(1f),
                                            height=36.dp,size=10f,enabled=state.loaded&&!state.busy)
                                    }


                                    AksaraButton(uiLabel("Save Draft","Simpan Draf"),{
                                        scope.launch {
                                            if(onSaveDraft(composerDraft))notice=draftSaved
                                            else notice=draftSaveFailed
                                        }
                                    },Modifier.fillMaxWidth(),height=36.dp,size=10.5f,
                                        enabled=composerDraft.isNotBlank()&&!state.busy)
                                    state.pendingDrafts.reversed().take(20).forEach { item ->
                                        Spacer(Modifier.height(6.dp))
                                        AksaraGlassSurface(Modifier.fillMaxWidth(),radius=12.dp){
                                            Column(Modifier.fillMaxWidth().padding(10.dp)){
                                                AksaraText(item.text.take(130),size=10.5f,line=16f)
                                                Spacer(Modifier.height(6.dp))
                                                Row(horizontalArrangement=Arrangement.spacedBy(6.dp)){
                                                    AksaraButton(uiLabel("Use draft","Guna draf"),{onUseDraft(item.text)},
                                                        Modifier.weight(1f),height=31.dp,size=9.5f)
                                                    AksaraButton(uiLabel("Delete","Padam"),{
                                                        scope.launch {
                                                            if(!onRemoveDraft(item.id))notice=draftDeleteFailed
                                                        }
                                                    },Modifier.weight(1f),height=31.dp,size=9.5f)
                                                }
                                            }
                                        }
                                    }
                                        }
                                    }
                                }
                                "Voice Models" -> { VoiceModelsContent(state.busy) }
                                "Voice Diagnostics" -> { VoiceSpeechDiagnostics(state.busy) }
                                "Audio Devices" -> {
                                    my.aksara.nativeapp.feature.voice.VoiceAudioDeviceSettings()
                                }
                                "Voice & Audio" -> {
                                    VoiceModelsContent(state.busy){
                                     var fallbackAllowed by remember{mutableStateOf(my.aksara.nativeapp.feature.voice.SpeechFallbackConsent.allowed(context))}
                                     if(fallbackAllowed){
                                         AksaraButton(uiLabel("Revoke system speech fallback","Tarik balik sandaran pengecaman sistem"),{
                                             my.aksara.nativeapp.feature.voice.SpeechFallbackConsent.set(context,false);fallbackAllowed=false
                                         },Modifier.fillMaxWidth(),height=36.dp)
                                     }
                                    AksaraCompactSelector(uiLabel("Microphone Mode","Mod mikrofon"),listOf("Push-to-Talk","Hands-free"),if(pushToTalk)"Push-to-Talk" else "Hands-free"){choice->
                                        pushToTalk=choice=="Push-to-Talk"
                                        preferences.edit().putBoolean("push_to_talk",pushToTalk).apply()
                                    }
                                    AksaraCompactSelector(uiLabel("Captions","Kapsyen"),listOf("On","Off"),if(captions)"On" else "Off"){choice->
                                        captions=choice=="On"
                                        preferences.edit().putBoolean("captions_visible",captions).apply()
                                    }
                                    my.aksara.nativeapp.feature.voice.VoiceAudioDeviceSettings()
                                    LocalAksaraAppearance.current?.let{appearance->
                                        AksaraCompactSelector(uiLabel("Sound Effect","Kesan Bunyi"),listOf("On","Off"),if(appearance.state.soundEffects)"On" else "Off"){choice->
                                            appearance.soundEffects(choice=="On")
                                            AksaraFeedback.play(context,AksaraSound.TOGGLE)
                                        }
                                        AksaraCompactSelector(uiLabel("Haptic Feedback","Maklum Balas Haptik"),listOf("On","Off"),if(appearance.state.hapticFeedback)"On" else "Off"){choice->
                                            appearance.hapticFeedback(choice=="On")
                                            AksaraFeedback.play(context,AksaraSound.TOGGLE)
                                        }
                                    }
                                    }
                                    AksaraCompactAction(uiLabel("Diagnostics","Diagnostik"),uiLabel("Check","Semak")){expanded="Voice Diagnostics"}
                                }
                                "Tentang Aksara" -> {
                                    AksaraAboutContent(state)
                                }
                                "Report a Problem" -> {
                                    AksaraReportIssuePage()
                                }
                                "Notification" -> {
                                    AksaraNotificationSettingsPage()
                                }
                        }
                    }
                    if(notice.isNotBlank()) {
                        AksaraText(notice,Modifier.aksaraMotionEntrance(notice,enabled=!state.busy),size=11f,line=16f,color=AksaraColors.foregroundInk)
                    }
                    if(expanded.isNotBlank() || advancedPage) Spacer(Modifier.height(6.dp))
                }
                }
            }
    }
    }
}



@Composable
private fun SettingsLabel(text:String) =
    AksaraText(text,size=12f,weight=600,color=AksaraColors.foregroundInk)

@Composable
private fun SettingsFact(name:String,value:String) {
    Row(Modifier.fillMaxWidth().padding(vertical=3.dp),
        horizontalArrangement=Arrangement.spacedBy(8.dp),
        verticalAlignment=Alignment.Top) {
        AksaraText(name,Modifier.weight(1f),size=10f,line=14f,color=AksaraColors.muted)
        if(value.isNotBlank())AksaraText(value.take(120),Modifier.weight(1f),size=10f,line=14f,textAlign=androidx.compose.ui.text.style.TextAlign.End)
    }
}

@Composable
internal fun SettingsGroup(name:String,description:String,icon:String,open:Boolean,
    toggle:()->Unit,content:@Composable ()->Unit
) {
    AksaraGlassSurface(Modifier.fillMaxWidth(),radius=14.dp,blur=4.dp,
        role=LiquidGlassRole.Row,border=Color.Transparent) {
        Column(Modifier.fillMaxWidth().padding(9.dp)) {
            Row(Modifier.fillMaxWidth().heightIn(min=32.dp).aksaraBouncyClick(onClick=toggle).padding(vertical=3.dp),
                horizontalArrangement=Arrangement.spacedBy(9.dp),verticalAlignment=Alignment.CenterVertically) {
                val iconDescription=uiLabel("Icon ","Ikon ")+name
                AksaraIcon(icon,Modifier.size(20.dp).semantics { contentDescription = iconDescription },AksaraUnifiedGlass.primary)
                Column(Modifier.weight(1f)) {
                    AksaraText(name,size=13f,weight=650)
                }
            }
            if(open) {
                Spacer(Modifier.height(10.dp))
                content()
                Spacer(Modifier.height(8.dp))
            }
        }
    }
}

@Composable
internal fun AksaraIntelligenceDiagnostics(state:ChatState){
    Spacer(Modifier.height(10.dp))
    SettingsLabel("Model Capability Registry")
    if(state.modelRegistry.isEmpty())AksaraText(uiLabel("Active models have not been reported.","Model aktif belum dilaporkan."),size=10f,color=AksaraColors.muted)
    state.modelRegistry.forEach { info ->
        SettingsFact(info.provider+" · "+info.model,info.status)
    }
    Spacer(Modifier.height(7.dp))
    AksaraText(uiLabel("Based on backend configuration, not a guarantee of a successful model response.","Berdasarkan manifest konfigurasi backend, bukan jaminan model berjaya menjawab."),
        size=10f,color=AksaraColors.muted)
    Spacer(Modifier.height(5.dp))
    if(state.capabilities.isEmpty())AksaraText(uiLabel("No manifest yet. Refresh to check.","Belum ada manifest. Tekan Semak semula."),size=10.5f)
    state.capabilities.take(18).forEach {
        SettingsFact(it.provider+" · "+it.name,
            if(it.configured)"Dikonfigurasi" else "Dimatikan")
    }
    Spacer(Modifier.height(8.dp))
    SettingsLabel(uiLabel("Task Planner · preview only","Task Planner · pratonton sahaja"))
    val lastRequest=state.messages.lastOrNull{it.role=="user"}?.text.orEmpty()
    val plan=P3Intelligence.previewPlan(lastRequest)
    if(plan.isEmpty())AksaraText(uiLabel("No multi-step request to preview.","Tiada permintaan berbilang langkah untuk dipratonton."),
        size=10.5f,color=AksaraColors.muted)
    else plan.forEachIndexed { index,step ->
        AksaraText((index+1).toString()+". "+step.label,
            size=11f,line=16f)
    }
    AksaraText(uiLabel("These steps are not executed automatically. Actual planning, tools and verification run on the web backend.","Langkah ini tidak dijalankan secara automatik. Planner, alat dan verifikasi sebenar berada pada backend Web."),
        size=10f,color=AksaraColors.muted)
    Spacer(Modifier.height(8.dp))
    SettingsLabel(uiLabel("Latest response verification","Pengesahan jawapan terkini"))
    AksaraText(P3Intelligence.reviewLabel(state.lastReviewApplied,state.lastEvidenceLevel),
        size=10.5f,line=15f)
    Spacer(Modifier.height(8.dp))
    SettingsLabel(uiLabel("Local topic connections","Peta kaitan topik · setempat"))
    val links=P3Intelligence.topicLinks(state.archive+state.messages)
    if(links.isEmpty())AksaraText(uiLabel("No explicit topic connections detected.","Tiada kaitan topik eksplisit dikesan."),
        size=10f,color=AksaraColors.muted)
    links.take(6).forEach { edge ->
        SettingsFact(edge.first+" + "+edge.second,
            edge.mentions.toString()+" sebutan bersama")
    }
    AksaraText(uiLabel("Counts co-occurrences in user messages only; not verified knowledge.","Hanya mengira sebutan bersama dalam mesej pengguna. Bukan pengetahuan yang terbukti."),
        size=9.5f,color=AksaraColors.muted)
}


@Composable
private fun AksaraEvaluationBenchmark(state:ChatState) {
    val context=LocalContext.current
    val benchmarkRows=remember(context,state.completedRequests){NativeThinkingBenchmark(context).rows()}
    val feedbackRows=remember(context,state.completedRequests){NativeQualityFeedback(context).rows()}
    val latencies=benchmarkRows.map{it.ms}.sorted()
    fun percentile(fraction:Double):Long? =
        latencies.takeIf{it.isNotEmpty()}?.let { values -> values[((values.size-1)*fraction).toInt()] }
    val passed=benchmarkRows.count{it.status=="LULUS"}
    val pssMb=android.os.Debug.getPss().coerceAtLeast(0)/1024
    SettingsLabel("Latest request")
    SettingsFact("Provider",state.lastProvider.ifBlank { "Not reported" })
    SettingsFact("Model",state.lastModel.ifBlank { "Not reported" })
    SettingsFact("Evidence",state.lastEvidenceLevel.ifBlank { "Not reported" })
    SettingsFact("Health RTT",state.healthRoundTripMs?.let { "$it ms" } ?: "Not measured")
    SettingsFact("Request duration",state.lastRequestMs?.let { "$it ms" } ?: "Not measured")
    SettingsFact("First token",state.lastFirstTokenMs?.let { "$it ms" } ?: "Not measured")
    SettingsFact("Requests",state.completedRequests.toString()+" completed, "+state.failedRequests+" failed")
    Spacer(Modifier.height(8.dp))
    SettingsLabel("Memory retrieval")
    SettingsFact("Memory",if(state.memoryEnabled)"ON" else "OFF")
    SettingsFact("E5-Small retrieval",state.lastRetrievalMs?.let { "$it ms" } ?: "Not measured")
    SettingsFact("Semantic matches",state.lastSemanticMatches.toString())
    SettingsFact("Graph matches",state.lastGraphMatches.toString())
    SettingsFact("Stored notes",state.memoryNotes.length.toString()+" characters")
    Spacer(Modifier.height(8.dp))
    SettingsLabel("Document intelligence")
    SettingsFact("Indexed chunks",state.lastDocumentChunks.toString())
    SettingsFact("Selected chunks",state.lastDocumentSelectedChunks.toString())
    SettingsFact("Local retrieval",state.lastDocumentRetrievalMs?.let { "$it ms" } ?: "Not measured")
    Spacer(Modifier.height(8.dp))
    SettingsLabel("On-Device LLM")
    val local by LocalChatTelemetry.state.collectAsState()
    fun measured(value:Any?,unit:String="")=value?.let{"$it$unit"}?:"Not measured"
    SettingsFact("Model",local.modelName?:"Not measured")
    SettingsFact("Runtime","llama.cpp")
    SettingsFact("Execution",local.status)
    SettingsFact("Available RAM at load",measured(local.availableRamMiB," MiB"))
    SettingsFact("Model-load PSS delta",measured(local.modelLoadPssDeltaMiB," MiB"))
    SettingsFact("Peak sampled app PSS",measured(local.peakSampledPssMiB," MiB"))
    SettingsFact("Model loading time",measured(local.loadingMs," ms"))
    SettingsFact("Prompt prefill",measured(local.prefillMs," ms"))
    SettingsFact("First-token latency (runtime)",measured(local.firstTokenMs," ms"))
    val rate=local.generationMs?.takeIf{it>0}?.let{ms->local.outputTokens?.let{tokens->tokens*1000.0/ms}}
    SettingsFact("Output tokens/s (end-to-end)",rate?.let{String.format(java.util.Locale.ROOT,"%.2f",it)}?:"Not measured")
    SettingsFact("Context window",measured(local.contextTokens," tokens"))
    SettingsFact("Input tokens",measured(local.promptTokens))
    SettingsFact("Output tokens",measured(local.outputTokens))
    SettingsFact("Thermal status at load",measured(local.thermal))
    Spacer(Modifier.height(8.dp))
    SettingsLabel("Benchmark history")
    SettingsFact("Samples",benchmarkRows.size.toString())
    SettingsFact("Pass rate",if(benchmarkRows.isEmpty())"Not measured" else passed.toString()+" / "+benchmarkRows.size.toString())
    SettingsFact("P50 latency",percentile(0.50)?.let{"$it ms"}?:"Not measured")
    SettingsFact("P95 latency",percentile(0.95)?.let{"$it ms"}?:"Not measured")
    benchmarkRows.takeLast(4).asReversed().forEach { row ->
        AksaraText(row.mode+" · "+row.fixture+" · "+row.status+" · "+row.ms+" ms",
            size=10f,color=AksaraUnifiedGlass.secondary)
    }
    Spacer(Modifier.height(8.dp))
    SettingsLabel("Owner feedback")
    SettingsFact("Recorded ratings",feedbackRows.size.toString())
    SettingsFact("Positive",feedbackRows.count{it.good}.toString())
    Spacer(Modifier.height(8.dp))
    SettingsLabel("Device")
    SettingsFact("App memory",pssMb.toString()+" MB PSS")
    SettingsFact("Resource governor",if(NativeResourceGovernor.allowExtraWork(context))"Normal" else "Restricted")
}

@Composable private fun MemoryNavigationRow(label:String,onClick:()->Unit,enabled:Boolean=true,destructive:Boolean=false){
    Row(Modifier.fillMaxWidth().heightIn(min=42.dp).aksaraBouncyClick(enabled=enabled,onClick=onClick).padding(horizontal=4.dp),verticalAlignment=Alignment.CenterVertically){
        AksaraText(label,size=13f,color=if(destructive)AksaraSemanticColour.error else if(enabled)AksaraSemanticColour.primary else AksaraSemanticColour.disabled)
    }
}
