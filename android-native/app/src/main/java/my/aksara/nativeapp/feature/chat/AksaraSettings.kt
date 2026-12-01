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
    "Tentang Aksara" to "home"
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
    onAsk:(String)->Unit={},initialSection:String="",onAdaptive:()->Unit={}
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
    var showNotes by rememberSaveable { mutableStateOf(false) }
    var notice by remember { mutableStateOf("") }
    var notes by remember(state.memoryNotes) { mutableStateOf(state.memoryNotes) }
    var style by rememberSaveable { mutableStateOf(
        preferences.getString("language_style","Bahasa Santai") ?: "Bahasa Santai") }
    var captions by rememberSaveable { mutableStateOf(preferences.getBoolean("captions_visible",false)) }
    var pushToTalk by rememberSaveable { mutableStateOf(preferences.getBoolean("push_to_talk",false)) }

    fun back(){notice="";when{customizePage.isNotBlank()->customizePage="";privacyPage->privacyPage=false;advancedPage->{if(advancedBack!=null)advancedBack?.invoke() else advancedPage=false};expanded.isNotBlank()->expanded="";else->onClose()}}
    val backProgress=fluidityBackProgress(enabled=!advancedPage,animated=aksaraMotionAllowed(),onBack={back()})
    CompositionLocalProvider(LocalFluidityBackProgress provides backProgress) {
    AksaraGlassModal(onClose = {back()},
        preferredHeight = when { advancedPage->665.dp; expanded.isBlank()&&!advancedPage&&!privacyPage->615.dp; else->665.dp }) {
        Column(Modifier.fillMaxSize().padding(16.dp)) {
                AksaraDialogHeader(
                    when {
                        expanded=="customize"->AksaraCustomizeTitle(customizePage)
                        privacyPage->uiLabel("Privacy & Data","Privasi & Data")
                        advancedPage->advancedTitle?:uiLabel("Aksara Engineering","Kejuruteraan Aksara")
                        else->when(expanded){
                            "Chat & Lampiran"->uiLabel("Chat & Attachments","Chat & Lampiran")
                            "Memori & Privasi"->uiLabel("Memory & Privacy","Memori & Privasi")
                            "Tentang Aksara"->uiLabel("About Aksara","Tentang Aksara")
                            "Voice & Audio"->uiLabel("Voice & Audio","Suara & Audio")
                            "Aksara Skill"->uiLabel("Aksara Skills","Kemahiran Aksara")
                            "Aksara Memory"->uiLabel("Aksara Memory","Memori Aksara")
                            "account"->uiLabel("Account","Akaun")
                            else->expanded.ifBlank{uiLabel("Settings","Tetapan")}
                        }
                    },onBack={back()}
                )
                Spacer(Modifier.height(10.dp))
                key(expanded,privacyPage,advancedPage,customizePage) {
                AksaraModalPages(Modifier.weight(1f).aksaraMotionEntrance(listOf(expanded,privacyPage,advancedPage,customizePage),enabled=!state.busy),verticalArrangement=Arrangement.spacedBy(6.dp), enabled=privacyPage || expanded.isNotBlank()) {
                    if(expanded=="account") {
                        LocalAccountSettings()
                    } else if(expanded=="customize") {
                        AksaraCustomize(customizePage,onPage={customizePage=it})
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
                        }
                        AksaraSettingsCluster {
                            AksaraSettingsRow(uiLabel("Chat & Attachments","Chat & Lampiran"),"chat",{notice="";expanded="Chat & Lampiran"})
                            AksaraSettingsRow(uiLabel("Voice & Audio","Suara & Audio"),"voice",{notice="";expanded="Voice & Audio"})
                            AksaraSettingsRow(uiLabel("Memory & Privacy","Memori & Privasi"),"shield",{notice="";expanded="Memori & Privasi"})
                        }
                        AksaraSettingsCluster {
                            AksaraSettingsRow(uiLabel("Aksara Skills","Kemahiran Aksara"),"grid",{notice="";expanded="Aksara Skill"})
                            AksaraSettingsRow(uiLabel("Aksara Memory","Memori Aksara"),"book",{notice="";expanded="Aksara Memory"})
                        }
                        AksaraSettingsCluster {
                            AksaraSettingsRow(uiLabel("Aksara Engineering","Kejuruteraan Aksara"),"microchip",{notice="";expanded="";advancedTitle=null;advancedPage=true})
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
                                    SettingsGroup(uiLabel("Memory notes","Nota memori"),"", "file-text",false,{showNotes=!showNotes}) {}
                                    if(showNotes){
                                        AksaraGlassSurface(Modifier.fillMaxWidth().height(110.dp),radius=13.dp) {
                                            BasicTextField(notes,{notes=it.take(8000)},
                                                Modifier.fillMaxSize().padding(10.dp),
                                                textStyle=AksaraTypography.style(12f,17f,color=uiTextColor(AksaraUnifiedGlass.primary)).copy(fontFamily=FluidityTypography.body),
                                                cursorBrush=SolidColor(uiAccent()))
                                        }
                                        AksaraButton(uiLabel("Save notes","Simpan nota"),{onMemory(state.memoryEnabled,notes)},
                                            Modifier.fillMaxWidth(),height=35.dp,size=11f,enabled=canEdit)
                                        var confirmClear by remember { mutableStateOf(false) }
                                        AksaraButton(if(confirmClear)"Sahkan kosongkan semua memori" else "Kosongkan memori",{
                                            if(confirmClear){notes="";onMemory(false,"");confirmClear=false}else confirmClear=true
                                        },Modifier.fillMaxWidth(),height=35.dp,size=11f,enabled=canEdit)
                                        if(confirmClear)AksaraButton(uiLabel("Cancel","Batal"),{confirmClear=false},Modifier.fillMaxWidth(),height=34.dp)
                                    }
                                    SettingsGroup(uiLabel("Privacy & Data","Privasi & Data"),"","book",false,{privacyPage=true}) {}
                                    SettingsLabel(uiLabel("Access lock","Kunci akses"))
                                    Row(horizontalArrangement=Arrangement.spacedBy(6.dp)){
                                        AksaraButton(uiLabel("Lock settings","Tetapan kunci"),{activity?.toggleVault()},Modifier.weight(1f),height=36.dp,enabled=activity!=null)
                                        AksaraButton(uiLabel("Lock now","Kunci sekarang"),{activity?.lockVault()},Modifier.weight(1f),height=36.dp,enabled=activity!=null)
                                    }
                                }
                                "Aksara Skill" -> { AksaraSkillContent(state) }
                                "Aksara Memory" -> { AksaraMemoryContent(state,onMemory) }
                                "Tentang Aksara" -> {
                                    AksaraAboutContent(state)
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
