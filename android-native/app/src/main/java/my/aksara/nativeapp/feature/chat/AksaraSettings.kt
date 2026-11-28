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
    onAsk:(String)->Unit={}
) {
    val context=LocalContext.current
    val scope=rememberCoroutineScope()
    val preferences=remember(context){context.getSharedPreferences("aksara_voice",android.content.Context.MODE_PRIVATE)}
    var expanded by rememberSaveable { mutableStateOf("") }
    var advancedPage by rememberSaveable { mutableStateOf(false) }
    var intelligencePage by rememberSaveable { mutableStateOf(false) }
    var advancedDetail by remember { mutableStateOf(false) }
    var intelligenceDetail by remember { mutableStateOf(false) }
    var privacyPage by rememberSaveable { mutableStateOf(false) }
    var showNotes by rememberSaveable { mutableStateOf(false) }
    var notice by remember { mutableStateOf("") }
    var notes by remember(state.memoryNotes) { mutableStateOf(state.memoryNotes) }
    var style by rememberSaveable { mutableStateOf(
        preferences.getString("language_style","Bahasa Santai") ?: "Bahasa Santai") }
    var captions by rememberSaveable { mutableStateOf(preferences.getBoolean("captions_visible",true)) }
    var pushToTalk by rememberSaveable { mutableStateOf(preferences.getBoolean("push_to_talk",false)) }
    val tabs=listOf(
        Triple("Chat & Lampiran","Konteks sesi, fail, eksport dan draf",SettingsCategoryIcons.getValue("Chat & Lampiran")),
        Triple("Voice & Audio","Gemini Live, bahasa dan peranti audio",SettingsCategoryIcons.getValue("Voice & Audio")),
        Triple("Memori & Privasi","Pembelajaran, kunci dan perlindungan data",SettingsCategoryIcons.getValue("Memori & Privasi")),
        Triple("Tentang Aksara","Versi, identiti dan maklumat sistem",SettingsCategoryIcons.getValue("Tentang Aksara"))
    )

    fun back(){notice="";when{privacyPage->privacyPage=false;intelligencePage->intelligencePage=false;advancedPage->advancedPage=false;expanded.isNotBlank()->expanded="";else->onClose()}}
    androidx.activity.compose.BackHandler(expanded.isNotBlank()||advancedPage||privacyPage||intelligencePage){back()}
    AksaraGlassModal(onClose = onClose,
        preferredHeight = when { advancedPage->665.dp; intelligencePage&&!intelligenceDetail->665.dp; expanded.isBlank()&&!advancedPage&&!privacyPage&&!intelligencePage->630.dp; else->665.dp }) {
        Column(Modifier.fillMaxSize().padding(16.dp)) {
                Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
                    if((expanded.isNotBlank()||advancedPage||privacyPage||intelligencePage)&&!(advancedPage&&advancedDetail)&&!(intelligencePage&&intelligenceDetail)){
                        AksaraButton("‹",{back()},Modifier.width(40.dp),height=40.dp,size=22f)
                        Spacer(Modifier.width(9.dp))
                    }
                    Column(Modifier.weight(1f)){
                        AksaraText(if(privacyPage)"Privasi & Data" else if(advancedPage)"Advanced Settings" else if(intelligencePage)"Aksara Intelligence" else expanded.ifBlank{"Settings"},size=16f,weight=700,
                            family=AksaraTypography.heading)
                        if(expanded.isBlank()&&!advancedPage&&!privacyPage&&!intelligencePage) AksaraText("Di Sebalik Aksara · "+if(state.busy)"Aktiviti sedang berjalan" else "Pemerhatian sistem",size=10f,color=AksaraColors.muted)
                    }
                    AksaraButton("×",onClose,Modifier.width(44.dp),height=44.dp,size=20f,radius=13.dp)
                }
                Spacer(Modifier.height(10.dp))
                key(expanded,privacyPage,advancedPage,intelligencePage) {
                AksaraModalPages(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(6.dp), enabled=privacyPage || expanded.isNotBlank() || (intelligencePage && intelligenceDetail)) {
                    if(privacyPage) {
                        AksaraPrivacyDataControl(onBack={privacyPage=false},onExport=onExport,onErase=onErase)
                    } else if(advancedPage) {
                        AksaraAdvancedSettings(state,onBack={advancedPage=false},onRefresh=onRefresh,onDetail={advancedDetail=it},onMode=onMode)
                    } else if(intelligencePage){
                        AksaraIntelligencePanel(state,onBack={intelligencePage=false},onDetail={intelligenceDetail=it},onAsk=onAsk)
                    } else if(expanded.isBlank()) {
                        tabs.filter{it.first!="Tentang Aksara"}.forEach { (name,description,icon) ->
                            SettingsGroup(name,description,icon,false,{notice="";expanded=name}) {}
                        }
                        SettingsGroup("Aksara Intelligence","Pemerhatian kognitif dan evolusi kecerdasan","research",false,{notice="";expanded="";intelligenceDetail=false;intelligencePage=true}) {}
                        SettingsGroup("Aksara Skill","Katalog playbook dan aktiviti pemilihan","grid",false,{notice="";expanded="Aksara Skill"}) {}
                        SettingsGroup("Aksara Memory","Ringkasan diri, pilihan dan pengetahuan pengguna","book",false,{notice="";expanded="Aksara Memory"}) {}
                        SettingsGroup("Tentang Aksara","Identiti, seni bina, versi dan status runtime","home",false,{notice="";expanded="Tentang Aksara"}) {}
                        SettingsGroup("Advanced Settings","Seni bina, Explorer, Deep Research dan System Monitor","settings",false,{notice="";expanded="";advancedDetail=false;advancedPage=true}) {}

                    } else {
                        when(expanded) {
                                "Chat & Lampiran" -> {
                                    AksaraModuleObservatory("chat",state)
                                    SettingsFact("Sesi tersulit",state.sessionStarts.size.toString())
                                    Spacer(Modifier.height(7.dp))
                                    Row(horizontalArrangement=Arrangement.spacedBy(7.dp)){
                                        AksaraButton("Eksport JSON",onExport,Modifier.weight(1f),
                                            height=36.dp,size=10f,enabled=state.loaded&&!state.busy)
                                        AksaraButton("Import JSON",onImport,Modifier.weight(1f),
                                            height=36.dp,size=10f,enabled=state.loaded&&!state.busy)
                                    }
                                    AksaraText("JSON eksport ialah teks biasa. Lampiran asal dan memori tidak termasuk.",
                                        size=10f,color=AksaraColors.muted)
                                    Spacer(Modifier.height(10.dp))
                                    AksaraText("Chat menghantar sejarah terpilih dalam sesi, bukan keseluruhan arkib. Lampiran dihantar apabila pengguna menekan Hantar. Aliran separa dikekalkan jika sambungan gagal.",size=11f,line=16f,color=AksaraColors.muted)
                                    SettingsLabel("Draf offline · disulitkan")
                                    AksaraText("Draf hanya dihantar apabila kau tekan Hantar.",
                                        size=10f,color=AksaraColors.muted)
                                    Spacer(Modifier.height(5.dp))
                                    AksaraButton("Simpan teks kotak Chat",{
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
                                                    AksaraButton("Guna draf",{onUseDraft(item.text)},
                                                        Modifier.weight(1f),height=31.dp,size=9.5f)
                                                    AksaraButton("Padam",{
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
                                    AksaraText("Gemini Live menggunakan sesi audio dupleks dan laluan input/output Android. Pilih peranti daripada skrin Voice.",size=11f,line=16f,color=AksaraColors.muted)
                                    SettingsLabel("Peranti komunikasi")
                                    Spacer(Modifier.height(5.dp))
                                    AksaraButton("Buka Voice & pilih peranti",onVoice,
                                        Modifier.fillMaxWidth(),height=37.dp,size=10.5f)
                                    Spacer(Modifier.height(9.dp))
                                    SettingsLabel("Gaya bahasa")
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
                                    AksaraText("Digunakan pada sesi Voice seterusnya.",
                                        size=10f,color=AksaraColors.muted)
                                }
                                "Memori & Privasi" -> {
                                    val activity=context as? my.aksara.nativeapp.MainActivity
                                    val canEdit=state.loaded&&!state.busy
                                    SettingsFact("Continuous Learning",if(!state.loaded)"Memuatkan" else if(state.memoryEnabled)"ON" else "OFF")
                                    AksaraText("Memori ON secara lalai untuk pemasangan baharu. Nota relevan boleh dihantar kepada Gemini; pilihan OFF kekal dihormati.",size=10.5f,color=AksaraColors.muted)
                                    AksaraButton(if(state.memoryEnabled)"Matikan memori" else "Aktifkan memori",{
                                        onMemory(!state.memoryEnabled,state.memoryNotes)
                                    },Modifier.fillMaxWidth(),height=38.dp,size=11f,enabled=canEdit)
                                    SettingsGroup("Nota memori","Arahan dan maklumat pilihan pemilik", "file-text",false,{showNotes=!showNotes}) {}
                                    if(showNotes){
                                        AksaraGlassSurface(Modifier.fillMaxWidth().height(110.dp),radius=13.dp) {
                                            BasicTextField(notes,{notes=it.take(8000)},
                                                Modifier.fillMaxSize().padding(10.dp),
                                                textStyle=AksaraTypography.style(12f,17f),
                                                cursorBrush=SolidColor(AksaraColors.gold))
                                        }
                                        AksaraButton("Simpan nota",{onMemory(state.memoryEnabled,notes)},
                                            Modifier.fillMaxWidth(),height=35.dp,size=11f,enabled=canEdit)
                                        var confirmClear by remember { mutableStateOf(false) }
                                        AksaraButton(if(confirmClear)"Sahkan kosongkan semua memori" else "Kosongkan memori",{
                                            if(confirmClear){notes="";onMemory(false,"");confirmClear=false}else confirmClear=true
                                        },Modifier.fillMaxWidth(),height=35.dp,size=11f,enabled=canEdit)
                                        if(confirmClear)AksaraButton("Batal",{confirmClear=false},Modifier.fillMaxWidth(),height=34.dp)
                                    }
                                    SettingsLabel("Kunci akses")
                                    Row(horizontalArrangement=Arrangement.spacedBy(6.dp)){
                                        AksaraButton("Tetapan kunci",{activity?.toggleVault()},Modifier.weight(1f),height=36.dp,enabled=activity!=null)
                                        AksaraButton("Kunci sekarang",{activity?.lockVault()},Modifier.weight(1f),height=36.dp,enabled=activity!=null)
                                    }
                                    SettingsGroup("Privasi & Data","Eksport dan pemadaman data setempat","book",false,{privacyPage=true}) {}
                                }
                                "Aksara Skill" -> { AksaraSkillContent(state) }
                                "Aksara Memory" -> { AksaraMemoryContent(state,onMemory) }
                                "Tentang Aksara" -> {
                                    AksaraAboutContent(state)
                                }
                        }
                    }
                    if(notice.isNotBlank()) {
                        AksaraText(notice,size=11f,line=16f,color=AksaraColors.gold)
                    }
                    if(expanded.isNotBlank() || advancedPage) Spacer(Modifier.height(6.dp))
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
        border=AksaraModalStyle.border) {
        Column(Modifier.fillMaxWidth().padding(9.dp)) {
            Row(Modifier.fillMaxWidth().heightIn(min=32.dp).clickable(onClick=toggle).padding(vertical=3.dp),
                horizontalArrangement=Arrangement.spacedBy(9.dp),verticalAlignment=Alignment.CenterVertically) {
                AksaraIcon(icon,Modifier.size(20.dp).semantics { contentDescription = "Ikon " + name },AksaraColors.gold)
                Column(Modifier.weight(1f)) {
                    AksaraText(name,size=13f,weight=650)
                    if(description.isNotBlank()){Spacer(Modifier.height(3.dp));AksaraText(description,size=10.5f,color=AksaraColors.muted)}
                }
                AksaraText("›",size=19f,color=AksaraColors.gold)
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
    if(state.modelRegistry.isEmpty())AksaraText("Model aktif belum dilaporkan.",size=10f,color=AksaraColors.muted)
    state.modelRegistry.forEach { info ->
        SettingsFact(info.provider+" · "+info.model,info.status)
    }
    Spacer(Modifier.height(7.dp))
    AksaraText("Berdasarkan manifest konfigurasi backend, bukan jaminan model berjaya menjawab.",
        size=10f,color=AksaraColors.muted)
    Spacer(Modifier.height(5.dp))
    if(state.capabilities.isEmpty())AksaraText("Belum ada manifest. Tekan Semak semula.",size=10.5f)
    state.capabilities.take(18).forEach {
        SettingsFact(it.provider+" · "+it.name,
            if(it.configured)"Dikonfigurasi" else "Dimatikan")
    }
    Spacer(Modifier.height(8.dp))
    SettingsLabel("Task Planner · pratonton sahaja")
    val lastRequest=state.messages.lastOrNull{it.role=="user"}?.text.orEmpty()
    val plan=P3Intelligence.previewPlan(lastRequest)
    if(plan.isEmpty())AksaraText("Tiada permintaan berbilang langkah untuk dipratonton.",
        size=10.5f,color=AksaraColors.muted)
    else plan.forEachIndexed { index,step ->
        AksaraText((index+1).toString()+". "+step.label,
            size=11f,line=16f)
    }
    AksaraText("Langkah ini tidak dijalankan secara automatik. Planner, alat dan verifikasi sebenar berada pada backend Web.",
        size=10f,color=AksaraColors.muted)
    Spacer(Modifier.height(8.dp))
    SettingsLabel("Pengesahan jawapan terkini")
    AksaraText(P3Intelligence.reviewLabel(state.lastReviewApplied,state.lastEvidenceLevel),
        size=10.5f,line=15f)
    Spacer(Modifier.height(8.dp))
    SettingsLabel("Peta kaitan topik · setempat")
    val links=P3Intelligence.topicLinks(state.archive+state.messages)
    if(links.isEmpty())AksaraText("Tiada kaitan topik eksplisit dikesan.",
        size=10f,color=AksaraColors.muted)
    links.take(6).forEach { edge ->
        SettingsFact(edge.first+" + "+edge.second,
            edge.mentions.toString()+" sebutan bersama")
    }
    AksaraText("Hanya mengira sebutan bersama dalam mesej pengguna. Bukan pengetahuan yang terbukti.",
        size=9.5f,color=AksaraColors.muted)
}
