package my.aksara.nativeapp.feature.chat

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import my.aksara.nativeapp.core.design.*
import my.aksara.nativeapp.feature.voice.VoiceLanguageStyles
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics

/** Every category has a distinct, present icon. Do not duplicate semantic identities. */
internal val SettingsCategoryIcons = mapOf(
    "Chat & Lampiran" to "chat",
    "Voice & Audio" to "voice",
    "Memori & Privasi" to "shield",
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
    onAsk:(String)->Unit={},initialSection:String="",onAdaptive:()->Unit={},onSessions:()->Unit={}
) {
    val context=LocalContext.current
    val scope=rememberCoroutineScope()
    val preferences=remember(context){context.getSharedPreferences("aksara_voice",android.content.Context.MODE_PRIVATE)}
    var expanded by rememberSaveable(initialSection) { mutableStateOf(initialSection.takeUnless{it=="engineering"}.orEmpty()) }
    var customizePage by rememberSaveable { mutableStateOf("") }
    var advancedPage by rememberSaveable(initialSection) { mutableStateOf(initialSection=="engineering") }
    var advancedTitle by remember { mutableStateOf<String?>(null) }
    var advancedBack by remember { mutableStateOf<(() -> Unit)?>(null) }
    var privacyPage by rememberSaveable { mutableStateOf(false) }
    var evaluationPage by rememberSaveable { mutableStateOf(false) }
    var notice by remember { mutableStateOf("") }
    var style by rememberSaveable { mutableStateOf(
        preferences.getString("language_style","Bahasa Santai") ?: "Bahasa Santai") }
    var captions by rememberSaveable { mutableStateOf(preferences.getBoolean("captions_visible",false)) }
    var pushToTalk by rememberSaveable { mutableStateOf(preferences.getBoolean("push_to_talk",false)) }

    fun back(){notice="";when{customizePage.isNotBlank()->customizePage="";evaluationPage->evaluationPage=false;privacyPage->privacyPage=false;advancedPage->{if(advancedBack!=null)advancedBack?.invoke() else advancedPage=false};expanded.isNotBlank()->expanded="";else->onClose()}}
    val backProgress=fluidityBackProgress(enabled=!advancedPage,animated=aksaraMotionAllowed(),onBack={back()})
    CompositionLocalProvider(LocalFluidityBackProgress provides backProgress) {
    AksaraGlassModal(onClose = {back()},
        preferredHeight = when { advancedPage->620.dp; expanded.isBlank()&&!advancedPage&&!privacyPage->570.dp; else->620.dp }) {
        Column(Modifier.fillMaxSize().padding(AksaraSpacing.dialogPadding)) {
                AksaraDialogHeader(
                    when {
                        expanded=="customize"->AksaraCustomizeTitle(customizePage)
                        evaluationPage->uiLabel("Evaluation & Benchmark","Evaluation & Benchmark")
                        privacyPage->uiLabel("Privacy & Data","Privasi & Data")
                        advancedPage->advancedTitle?:uiLabel("Aksara Engineering","Kejuruteraan Aksara")
                        else->when(expanded){
                            "Chat & Lampiran"->uiLabel("Chat & Attachments","Chat & Lampiran")
                            "Memori & Privasi"->uiLabel("Memory & Privacy","Memori & Privasi")
                            "Tentang Aksara"->uiLabel("About Aksara","Tentang Aksara")
                            "Notification"->"Notification"
                            "Voice & Audio"->uiLabel("Voice & Audio","Suara & Audio")
                            "account"->uiLabel("Account","Akaun")
                            else->expanded.ifBlank{uiLabel("Settings","Tetapan")}
                        }
                    },onBack={back()}
                )
                Spacer(Modifier.height(10.dp))
                key(expanded,privacyPage,evaluationPage,advancedPage,customizePage) {
                AksaraModalPages(Modifier.weight(1f).aksaraMotionEntrance(listOf(expanded,privacyPage,advancedPage,customizePage),enabled=!state.busy),verticalArrangement=Arrangement.spacedBy(AksaraSpacing.modalContentGap), enabled=privacyPage || evaluationPage || expanded.isNotBlank()) {
                    if(expanded=="account") {
                        LocalAccountSettings()
                    } else if(expanded=="customize") {
                        AksaraCustomize(customizePage,onPage={customizePage=it})
                    } else if(evaluationPage) {
                        AksaraEvaluationBenchmark(state)
                    } else if(privacyPage) {
                        AksaraPrivacyDataControl(onBack={privacyPage=false},onExport=onExport,onErase=onErase)
                    } else if(advancedPage) {
                        AksaraAdvancedSettings(state,onBack={advancedPage=false},onRefresh=onRefresh,onMode=onMode,registerBack={advancedBack=it},onTitle={advancedTitle=it})
                    } else if(expanded.isBlank()) {
                        AksaraSettingsCluster {
                            val account=LocalAksaraAccount.current
                            if(account?.avatar==null) {
                                // The default Account icon matches the Search command exactly.
                                AksaraSettingsRow(uiLabel("Account","Akaun"),"user",{expanded="account"},account?.name?:"Guest")
                            } else Row(Modifier.fillMaxWidth().heightIn(min=43.dp).aksaraBouncyClick {expanded="account"}.padding(vertical=5.dp),
                                verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                                LocalAccountAvatar(Modifier.size(28.dp))
                                AksaraText(uiLabel("Account","Akaun"),Modifier.weight(1f),size=13f,weight=500)
                                AksaraText(account.name,size=10.5f,color=AksaraUnifiedGlass.secondary)
                            }
                            AdaptiveEntryRow(state,showStatus=true,onClick=onAdaptive)
                        }
                        AksaraSettingsCluster {
                            AksaraSettingsRow(uiLabel("Customize","Personalisasi"),"palette",{expanded="customize";customizePage=""})
                            AksaraSettingsRow("Notification","notification-settings",{notice="";expanded="Notification"})
                        }
                        AksaraSettingsCluster {
                            AksaraSettingsRow(uiLabel("Chat & Attachments","Chat & Lampiran"),"chat",{notice="";expanded="Chat & Lampiran"})
                            AksaraSettingsRow(uiLabel("Voice & Audio","Suara & Audio"),"voice",{notice="";expanded="Voice & Audio"})
                            AksaraSettingsRow(uiLabel("Memory & Privacy","Memori & Privasi"),"shield",{notice="";expanded="Memori & Privasi"})
                            AksaraSettingsRow("Evaluation & Benchmark","benchmark-neural",{notice="";evaluationPage=true})
                        }
                        AksaraSettingsCluster {
                            AksaraSettingsRow("Report a Problem","report-issue",{notice="";expanded="Report a Problem"})
                            AksaraSettingsRow(uiLabel("About Aksara","Tentang Aksara"),"info",{notice="";expanded="Tentang Aksara"})
                        }

                    } else {
                        when(expanded) {
                                "Chat & Lampiran" -> {
                                    AksaraModuleObservatory("chat",state)
                                    Spacer(Modifier.height(7.dp))
                                    Row(horizontalArrangement=Arrangement.spacedBy(7.dp)){
                                        AksaraButton(uiLabel("Export JSON","Eksport JSON"),{android.app.AlertDialog.Builder(context).setMessage("JSON eksport ialah teks biasa. Lampiran asal dan memori tidak termasuk.").setNegativeButton("Batal",null).setPositiveButton("Eksport"){_,_->onExport()}.show()},Modifier.weight(1f),
                                            height=36.dp,size=10f,enabled=state.loaded&&!state.busy)
                                        AksaraButton("Import JSON",onImport,Modifier.weight(1f),
                                            height=36.dp,size=10f,enabled=state.loaded&&!state.busy)
                                    }


                                    AksaraButton("Save",{
                                        scope.launch {
                                            if(onSaveDraft(composerDraft))notice="Draf disulitkan pada peranti."
                                            else notice="Teks kosong, request aktif, atau simpanan tidak berjaya."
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
                                                            if(!onRemoveDraft(item.id))notice="Gagal memadam draf."
                                                        }
                                                    },Modifier.weight(1f),height=31.dp,size=9.5f)
                                                }
                                            }
                                        }
                                    }
                                }
                                "Voice & Audio" -> {
                                    SettingsLabel(uiLabel("Communication device","Peranti komunikasi"))
                                    Spacer(Modifier.height(5.dp))
                                    AksaraButton(uiLabel("Open Voice & select device","Buka Voice & pilih peranti"),onVoice,
                                        Modifier.fillMaxWidth(),height=37.dp,size=10.5f)
                                    Spacer(Modifier.height(9.dp))
                                    SettingsLabel(uiLabel("Language style","Gaya bahasa"))
                                    VoiceLanguageStyles.forEach { item ->
                                        AksaraButton((if(style==item)"✓  " else "")+item,{
                                            style=item
                                            preferences.edit().putString("language_style",item).apply()
                                        },Modifier.fillMaxWidth(),height=32.dp,size=10.5f)
                                        Spacer(Modifier.height(4.dp))
                                    }
                                    Spacer(Modifier.height(7.dp))
                                    AksaraButton(if(captions)"✓ Kapsyen Live: ON" else "Kapsyen Live: OFF",{
                                        captions=!captions
                                        preferences.edit().putBoolean("captions_visible",captions).apply()
                                    },Modifier.fillMaxWidth(),height=35.dp,size=10.5f)
                                    Spacer(Modifier.height(7.dp))
                                    AksaraButton(if(pushToTalk)"✓ Push-to-Talk: ON" else "Hands-free: ON",{
                                        pushToTalk=!pushToTalk
                                        preferences.edit().putBoolean("push_to_talk",pushToTalk).apply()
                                    },Modifier.fillMaxWidth(),height=35.dp,size=10.5f)
                                    
                                }
                                "Memori & Privasi" -> {
                                    val activity=context as? my.aksara.nativeapp.MainActivity
                                    val canEdit=state.loaded&&!state.busy
                                    AksaraButton(if(state.memoryEnabled)"Matikan memori" else "Aktifkan memori",{
                                        onMemory(!state.memoryEnabled,state.memoryNotes)
                                    },Modifier.fillMaxWidth(),height=38.dp,size=11f,enabled=canEdit)
                                    AksaraMemoryContent(state,onMemory)
                                    Spacer(Modifier.height(8.dp))
                                    AksaraButton(uiLabel("Session","Sesi"),onSessions,
                                        Modifier.fillMaxWidth(),height=38.dp,size=11f,enabled=canEdit)
                                    AksaraButton(uiLabel("Privacy & Data","Privasi & Data"),{privacyPage=true},Modifier.fillMaxWidth(),height=38.dp,size=11f)
                                    Box(Modifier.fillMaxWidth(),contentAlignment=Alignment.Center){SettingsLabel(uiLabel("Access lock","Kunci akses"))}
                                    Row(horizontalArrangement=Arrangement.spacedBy(6.dp)){
                                        AksaraButton(uiLabel("Lock settings","Tetapan kunci"),{activity?.toggleVault()},Modifier.weight(1f),height=36.dp,enabled=activity!=null)
                                        AksaraButton(uiLabel("Lock now","Kunci sekarang"),{activity?.lockVault()},Modifier.weight(1f),height=36.dp,enabled=activity!=null)
                                    }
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
                        AksaraText(notice,Modifier.aksaraMotionEntrance(notice,enabled=!state.busy),size=11f,line=16f,color=AksaraColors.gold)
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
    AksaraText(text,size=12f,weight=600,color=AksaraColors.gold)

@Composable
private fun SettingsFact(name:String,value:String) {
    Row(Modifier.fillMaxWidth().padding(vertical=3.dp),
        horizontalArrangement=Arrangement.spacedBy(8.dp),
        verticalAlignment=Alignment.Top) {
        AksaraText(name,Modifier.weight(1f),size=10f,line=14f,color=AksaraColors.muted)
        AksaraText(value.take(120),Modifier.weight(1f),size=10f,line=14f)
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
                AksaraIcon(icon,Modifier.size(20.dp).semantics { contentDescription = "Ikon " + name },AksaraColors.gold)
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
