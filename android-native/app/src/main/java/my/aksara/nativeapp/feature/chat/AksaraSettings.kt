package my.aksara.nativeapp.feature.chat

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import my.aksara.nativeapp.core.design.*
import my.aksara.nativeapp.core.linux.CortexSessionOwner
import my.aksara.nativeapp.core.linux.CortexSlot
import my.aksara.nativeapp.core.linux.CortexMonitorSettings
import my.aksara.nativeapp.core.linux.CortexSavedOutputSettings
import my.aksara.nativeapp.core.linux.GlobalCortexKeyboardSettings

/** P3 + P4 user-facing settings. Controls here are wired to real storage/backend metadata. */
@Composable
internal fun AksaraSettings(
    state:ChatState,
    composerDraft:String,
    onClose:()->Unit,
    onMemory:(Boolean,String)->Unit,
    onExport:()->Unit,
    onImport:()->Unit,
    onSaveDraft:suspend(String)->Boolean,
    onRemoveDraft:suspend(String)->Boolean,
    onUseDraft:(String)->Unit,
    onErase:suspend()->Boolean,
    onVoice:()->Unit,
    onAsk:(String)->Unit={},initialSection:String="",onSessions:()->Unit={},onConnectors:()->Unit={},onClearMemory:()->Unit={onMemory(false,"")}
) {
    val context=LocalContext.current
    val scope=rememberCoroutineScope()
    val preferences=remember(context){context.getSharedPreferences("aksara_voice",android.content.Context.MODE_PRIVATE)}
    var expanded by rememberSaveable(initialSection) { mutableStateOf(when(initialSection){"privacy","Privacy"->"";"Memori & Privasi"->"Chat & Lampiran";"memory-summary","core-memory"->"Dreaming Memory";else->initialSection}) }
    var savedOutputSlot by rememberSaveable { mutableStateOf(CortexSlot.MAIN.name) }
    var customizePage by rememberSaveable { mutableStateOf("") }
    var privacyPage by rememberSaveable(initialSection) { mutableStateOf(initialSection in setOf("privacy","Privacy")) }
    var memoryPage by rememberSaveable(initialSection) { mutableStateOf(if(initialSection in setOf("memory-summary","core-memory"))MemoryPages.HOME else "") }
    var confirmClearMemory by remember { mutableStateOf(false) }
    var confirmExport by remember { mutableStateOf(false) }
    var notice by remember { mutableStateOf("") }
    var captions by rememberSaveable { mutableStateOf(preferences.getBoolean("captions_visible",false)) }
    var pushToTalk by rememberSaveable { mutableStateOf(preferences.getBoolean("push_to_talk",false)) }

    val ilmu=remember{IlmuCheck()}
    fun back(){notice="";when{customizePage.isNotBlank()->customizePage="";expanded=="Dreaming Memory"->{memoryPage=MemoryPages.parent(memoryPage);confirmClearMemory=false;if(memoryPage.isBlank()){if(initialSection=="core-memory")onClose() else expanded="Chat & Lampiran"}};privacyPage->privacyPage=false;expanded in setOf("Audio Devices","Voice Models","Voice Diagnostics")->expanded="Voice & Audio";expanded=="Saved Output"->expanded="System Monitor";expanded.isNotBlank()->expanded="";else->onClose()}}
    if(expanded=="Update"){my.aksara.nativeapp.feature.update.UpdatePage(onClose={expanded=""});return}
    val backProgress=fluidityBackProgress(enabled=true,animated=aksaraMotionAllowed(),onBack={back()})
    CompositionLocalProvider(LocalFluidityBackProgress provides backProgress) {
    // A page of separate groups, each its own piece of glass; it is only as tall as what it holds.
    AksaraGlassModal(onClose = {back()},preferredHeight = androidx.compose.ui.unit.Dp.Unspecified,open=true) {
        Column(Modifier.fillMaxWidth().padding(horizontal=10.dp)) {
                AksaraDialogHeader(
                    when {
                        expanded=="customize"->AksaraCustomizeTitle(customizePage)
                        privacyPage->uiLabel("Privacy","Privasi")
                        else->when(expanded){
                            "Chat & Lampiran"->"Chat"
                            "Dreaming Memory"->MemoryPages.title(memoryPage)
                            "Tentang Aksara"->uiLabel("About","Tentang")
                            "Usage"->uiLabel("Usage and Limit","Penggunaan dan Had")
                            "Notification"->uiLabel("Notification","Notifikasi")
                            "Voice & Audio"->"Audio"
                            "Voice Diagnostics"->uiLabel("Diagnostics","Diagnostik")
                            "account"->uiLabel("Account","Akaun")
                            else->expanded.ifBlank{uiLabel("Settings","Tetapan")}
                        }
                    },onBack={back()},onRefresh=if(expanded=="Usage")ilmu::again else null
                )
                Spacer(Modifier.height(10.dp))
                key(expanded,privacyPage,customizePage,memoryPage) {
                AksaraModalPages(Modifier.weight(1f,fill=false).fillMaxWidth().aksaraMotionEntrance(listOf(expanded,privacyPage,customizePage,memoryPage),enabled=!state.busy),verticalArrangement=Arrangement.spacedBy(AksaraSpacing.pageGroupGap)) {
                    if(expanded=="account") {
                        LocalAccountSettings()
                    } else if(expanded=="customize") {
                        AksaraCustomize(customizePage,onPage={customizePage=it})
                    } else if(privacyPage) {
                        AksaraPrivacyDataControl(onErase=onErase,enabled=state.loaded&&!state.busy)
                    } else if(expanded.isBlank()) {
                        AksaraSettingsCluster { AksaraAccountCard { expanded="account" } }
                        AksaraSettingsCluster {
                            AksaraSettingsRow(uiLabel("Usage","Penggunaan"),"gauge",{notice="";expanded="Usage"})
                            AksaraSettingsRow(uiLabel("Notification","Notifikasi"),"notification-settings",{notice="";expanded="Notification"})
                        }
                        AksaraSettingsCluster {
                            AksaraSettingsRow(uiLabel("Customize","Personalisasi"),"customize",{expanded="customize";customizePage=""})
                            AksaraSettingsRow("Audio","headphones",{notice="";expanded="Voice & Audio"})
                            AksaraSettingsRow("Chat","chat-module",{notice="";expanded="Chat & Lampiran"},navigationInk=true)
                        }
                        AksaraSettingsCluster {
                            AksaraSettingsRow("Keyboard","keyboard",{expanded="Keyboard"})
                            AksaraSettingsRow("System Monitor","system-monitor",{expanded="System Monitor"})
                        }
                        AksaraSettingsCluster {
                            AksaraSettingsRow(uiLabel("Privacy","Privasi"),"privacy",{notice="";privacyPage=true},navigationInk=true)
                            AksaraSettingsRow("Update","download",{notice="";expanded="Update"})
                            AksaraSettingsRow(uiLabel("About","Tentang"),"info",{notice="";expanded="Tentang Aksara"})
                            AksaraSettingsRow(uiLabel("Report a Problem","Laporkan Masalah"),"report-issue",{notice="";expanded="Report a Problem"})
                        }

                    } else {
                        when(expanded) {
                                "Keyboard" -> GlobalCortexKeyboardSettings()
                                "System Monitor" -> CortexMonitorSettings(CortexSessionOwner.peek()){savedOutputSlot=it.name;expanded="Saved Output"}
                                "Saved Output" -> CortexSavedOutputSettings(CortexSlot.valueOf(savedOutputSlot))
                                "Usage" -> IlmuUsageContent(ilmu)
                                "Dreaming Memory" -> {
                                    val canEdit=state.loaded&&!state.busy
                                    AksaraMemoryContent(state,memoryPage,{memoryPage=it},onMemory)
                                    if(memoryPage==MemoryPages.HOME){
                                        AksaraSettingsCluster {
                                            AksaraSettingsLine(uiLabel("Clear Memory","Kosongkan Memori"),"trash",null,Modifier.aksaraBouncyClick(enabled=canEdit){confirmClearMemory=true},canEdit,AksaraSemanticColour.error)
                                        }
                                        my.aksara.nativeapp.feature.core.MemoryAbout()
                                    }
                                }
                                "Chat & Lampiran" -> {
                                    val draftSaved=uiLabel("Draft encrypted on this device.","Draf disulitkan pada peranti.")
                                    val draftSaveFailed=uiLabel("Empty draft, active request, or save failed.","Teks kosong, request aktif, atau simpanan tidak berjaya.")
                                    val draftDeleteFailed=uiLabel("Could not delete draft.","Gagal memadam draf.")
                                    val canEdit=state.loaded&&!state.busy
                                    AksaraSettingsCluster {
                                        AksaraSettingsLine(uiLabel("Session","Sesi"),"history",null,Modifier.aksaraBouncyClick(enabled=canEdit,onClick=onSessions),canEdit)
                                    }
                                    AksaraGroupLabel(uiLabel("Files","Fail"))
                                    AksaraSettingsCluster {
                                        AksaraSettingsLine(uiLabel("Export JSON","Eksport JSON"),"upload",null,Modifier.aksaraBouncyClick(enabled=canEdit){confirmExport=true},canEdit)
                                        AksaraSettingsLine(uiLabel("Import JSON","Import JSON"),"download",null,Modifier.aksaraBouncyClick(enabled=canEdit,onClick=onImport),canEdit)
                                        val ready=composerDraft.isNotBlank()&&!state.busy
                                        AksaraSettingsLine(uiLabel("Save Draft","Simpan Draf"),"save",null,
                                            Modifier.aksaraBouncyClick(enabled=ready){scope.launch{notice=if(onSaveDraft(composerDraft))draftSaved else draftSaveFailed}},ready)
                                    }
                                    state.pendingDrafts.reversed().take(20).forEach { item ->
                                        AksaraSettingsCluster(readable=true) {
                                            Column(Modifier.fillMaxWidth().padding(vertical=8.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
                                                AksaraText(item.text.take(130),size=13f,line=19f)
                                                Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){
                                                    AksaraButton(uiLabel("Use draft","Guna draf"),{onUseDraft(item.text)},Modifier.weight(1f))
                                                    AksaraButton(uiLabel("Delete","Padam"),{scope.launch{if(!onRemoveDraft(item.id))notice=draftDeleteFailed}},Modifier.weight(1f),contentColor=AksaraSemanticColour.error)
                                                }
                                            }
                                        }
                                    }
                                }
                                "Voice Models" -> { VoiceModelsContent(state.busy) }
                                "Voice Diagnostics" -> AksaraSettingsCluster(readable=true) { Column(Modifier.padding(vertical=10.dp),verticalArrangement=Arrangement.spacedBy(10.dp)) { VoiceSpeechDiagnostics(state.busy) } }
                                "Audio Devices" -> {
                                    AksaraSettingsCluster { my.aksara.nativeapp.feature.voice.VoiceAudioDeviceSettings() }
                                }
                                "Voice & Audio" -> {
                                    VoiceModelsContent(state.busy){
                                        var fallbackAllowed by remember{mutableStateOf(my.aksara.nativeapp.feature.voice.SpeechFallbackConsent.allowed(context))}
                                        AksaraSettingsCluster {
                                            AksaraCompactSelector(uiLabel("Microphone Mode","Mod mikrofon"),listOf("Hands-free","Push-to-Talk"),if(pushToTalk)"Push-to-Talk" else "Hands-free"){choice->
                                                pushToTalk=choice=="Push-to-Talk"
                                                preferences.edit().putBoolean("push_to_talk",pushToTalk).apply()
                                                if(my.aksara.nativeapp.feature.voice.VoiceConversation.live.value)my.aksara.nativeapp.feature.voice.VoiceConversation.client(context).setPushToTalk(pushToTalk)
                                            }
                                            var endsInSilence by remember{mutableStateOf(my.aksara.nativeapp.feature.voice.VoicePreferences.endsInSilence(context))}
                                            AksaraSettingsSwitch(uiLabel("End After 5 Minutes of Silence","Tamat selepas 5 minit senyap"),endsInSilence,{
                                                endsInSilence=it;my.aksara.nativeapp.feature.voice.VoicePreferences.setEndsInSilence(context,it)
                                            })
                                            my.aksara.nativeapp.feature.voice.VoiceAudioDeviceSettings()
                                            if(fallbackAllowed)AksaraSettingsRow(uiLabel("Revoke system speech fallback","Tarik balik sandaran pengecaman sistem"),"undo",{
                                                my.aksara.nativeapp.feature.voice.SpeechFallbackConsent.set(context,false);fallbackAllowed=false
                                            })
                                        }
                                        AksaraSettingsCluster {
                                            AksaraCompactSelector(uiLabel("Captions","Kapsyen"),listOf("On","Off"),if(captions)"On" else "Off",icon="captions"){choice->
                                                captions=choice=="On"
                                                preferences.edit().putBoolean("captions_visible",captions).apply()
                                            }
                                            LocalAksaraAppearance.current?.let{appearance->
                                                AksaraCompactSelector(uiLabel("Sound Effect","Kesan Bunyi"),listOf("On","Off"),if(appearance.state.soundEffects)"On" else "Off",icon="volume"){choice->
                                                    appearance.soundEffects(choice=="On")
                                                    AksaraFeedback.play(context,AksaraSound.TOGGLE)
                                                }
                                                AksaraCompactSelector(uiLabel("Haptic Feedback","Maklum Balas Haptik"),listOf("On","Off"),if(appearance.state.hapticFeedback)"On" else "Off",icon="haptic"){choice->
                                                    appearance.hapticFeedback(choice=="On")
                                                    AksaraFeedback.play(context,AksaraSound.TOGGLE)
                                                }
                                            }
                                        }
                                        AksaraSettingsCluster { AksaraSettingsRow(uiLabel("Diagnostics","Diagnostik"),"diagnostics",{expanded="Voice Diagnostics"}) }
                                    }
                                }
                                "Tentang Aksara" -> {
                                    AksaraAboutContent()
                                }
                                "Report a Problem" -> {
                                    AksaraReportIssuePage()
                                }
                                "Notification" -> {
                                    AksaraNotificationSettingsPage()
                                }
                        }
                    }
                    if(notice.isNotBlank())
                        AksaraText(notice,Modifier.padding(horizontal=16.dp).aksaraMotionEntrance(notice,enabled=!state.busy),size=13f,line=19f,color=AksaraColors.foregroundInk)
                    Spacer(Modifier.height(10.dp))
                }
                }
            }
    }
    if(confirmExport)AksaraConfirmDialog("Export JSON","Eksport JSON",uiLabel("JSON export is plain text. Original attachments and memory are excluded.","JSON eksport ialah teks biasa. Lampiran asal dan memori tidak termasuk."),
        uiLabel("Export","Eksport"),{confirmExport=false},onExport)
    if(confirmClearMemory)AksaraConfirmDialog("Clear Memory","Kosongkan Memori",uiLabel("Turn memory off and clear saved notes and learned skills? Chat history is retained.","Matikan memori dan kosongkan nota serta kemahiran tersimpan? Sejarah chat dikekalkan."),
        uiLabel("Clear","Kosongkan"),{confirmClearMemory=false},onClearMemory,destructive=true)
    }
}

/** A question of Aksara's own, over the blurred page; never Android's grey dialog. */
@Composable internal fun AksaraConfirmDialog(english:String,malay:String,text:String,action:String,onDismiss:()->Unit,onConfirm:()->Unit,destructive:Boolean=false) {
    AksaraNativeGlassDialog(onDismissRequest=onDismiss) {
        AksaraGlassSurface(Modifier.fillMaxWidth(),radius=28.dp,role=LiquidGlassRole.Modal,border=androidx.compose.ui.graphics.Color.Transparent,readable=true) {
            Column(Modifier.fillMaxWidth().padding(20.dp),verticalArrangement=Arrangement.spacedBy(12.dp)) {
                AksaraText(uiLabel(english,malay),size=18f,line=24f,weight=650)
                AksaraText(text,size=14f,line=21f)
                Row(Modifier.fillMaxWidth().padding(top=4.dp),horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                    AksaraButton(uiLabel("Cancel","Batal"),onDismiss,Modifier.weight(1f))
                    AksaraButton(action,{onDismiss();onConfirm()},Modifier.weight(1f),contentColor=if(destructive)AksaraSemanticColour.error else AksaraColors.text)
                }
            }
        }
    }
}



@Composable
internal fun SettingsLabel(text:String) =
    AksaraText(text,size=12f,weight=600,color=AksaraColors.foregroundInk)

@Composable
internal fun SettingsFact(name:String,value:String) {
    Row(Modifier.fillMaxWidth().padding(vertical=3.dp),
        horizontalArrangement=Arrangement.spacedBy(8.dp),
        verticalAlignment=Alignment.Top) {
        AksaraText(name,Modifier.weight(1f),size=10f,line=14f,color=AksaraColors.muted)
        if(value.isNotBlank())AksaraText(value.take(300),Modifier.weight(1f),size=10f,line=14f,textAlign=androidx.compose.ui.text.style.TextAlign.End)
    }
}
