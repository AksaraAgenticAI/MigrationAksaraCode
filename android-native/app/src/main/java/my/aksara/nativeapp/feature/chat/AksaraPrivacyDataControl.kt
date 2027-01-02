package my.aksara.nativeapp.feature.chat

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import my.aksara.nativeapp.core.design.*
import my.aksara.nativeapp.core.mcp.ConnectorSharingPolicy
import my.aksara.nativeapp.feature.voice.IlmuVoiceConsent
import my.aksara.nativeapp.feature.voice.SpeechFallbackConsent

/** Local controls only. Never imply control over remote provider retention or training. */
@Composable
internal fun AksaraPrivacyDataControl(onErase:suspend()->Boolean,enabled:Boolean){
    val context=LocalContext.current
    val scope=rememberCoroutineScope()
    var policy by remember{mutableStateOf(ConnectorSharingPolicy.read(context))}
    var fallback by remember{mutableStateOf(SpeechFallbackConsent.allowed(context))}
    var contextShared by remember{mutableStateOf(AdaptiveContextSharing.allowed(context))}
    var confirmErase by remember{mutableStateOf(false)}
    var erasing by remember{mutableStateOf(false)}
    var eraseResult by remember{mutableStateOf<Boolean?>(null)}
    var policyError by remember{mutableStateOf(false)}
    var ilmuVoice by remember{mutableStateOf(IlmuVoiceConsent.allowed(context))}
    var details by remember{mutableStateOf(false)}
    val modes=ConnectorSharingPolicy.Mode.entries
    val labels=modes.map{mode->when(mode){
        ConnectorSharingPolicy.Mode.AUTOMATIC->uiLabel("On","Hidup")
        ConnectorSharingPolicy.Mode.ASK->uiLabel("Ask first","Tanya dulu")
        ConnectorSharingPolicy.Mode.LOCAL->uiLabel("Off","Mati")
    }}
    val on=uiLabel("On","Hidup");val off=uiLabel("Off","Mati")
    Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(AksaraSpacing.pageGroupGap)){
        AksaraSettingsCluster(readable=true){
            val activity=context as? my.aksara.nativeapp.MainActivity
            if(activity!=null){
                val lockedEnabled by activity.vaultEnabledState.collectAsState()
                val authenticating by activity.vaultAuthenticationState.collectAsState()
                val lockNotice by activity.vaultNoticeState.collectAsState()
                AksaraCompactSelector(uiLabel("Access Lock","Kunci Akses"),listOf(on,off),if(lockedEnabled)on else off,enabled=enabled&&!authenticating,icon="lock",
                    note=uiLabel("Open Aksara with device authentication","Buka Aksara dengan pengesahan peranti")){choice->
                    activity.setVaultEnabled(choice==on)
                }
                if(lockedEnabled)AksaraSettingsRow(uiLabel("Lock Now","Kunci sekarang"),"access-lock",{if(!authenticating)activity.lockVault()})
                if(lockNotice.isNotBlank())AksaraText(lockNotice,size=13f,line=18f,color=AksaraSemanticColour.error)
            }else AksaraSettingsLine(uiLabel("Access Lock","Kunci Akses"),"lock",uiLabel("Access lock unavailable","Kunci akses tidak tersedia"),enabled=false)
            AksaraCompactSelector(uiLabel("Context Sharing","Perkongsian Konteks"),listOf(on,off),if(contextShared)on else off,enabled=enabled,icon="memory",
                note=if(contextShared)uiLabel("Adaptive may use selected history and memory to answer.","Adaptive boleh menggunakan sejarah dan memori terpilih untuk menjawab.")
                    else uiLabel("Adaptive receives the current question only.","Adaptive menerima soalan semasa sahaja.")){choice->
                policyError=!AdaptiveContextSharing.set(context,choice==on)
                contextShared=AdaptiveContextSharing.allowed(context)
            }
        }
        AksaraSettingsCluster(readable=true){
            val ask=uiLabel("Ask","Tanya")
            AksaraCompactSelector(uiLabel("ILMU Voice Data","Data Suara ILMU"),listOf(on,off),if(ilmuVoice)on else off,enabled=enabled,icon="waveform",
                note=if(ilmuVoice)uiLabel("Active voice audio and selected reading text are sent to ILMU when used.","Audio suara aktif dan teks bacaan terpilih dihantar ke ILMU apabila digunakan.")
                    else uiLabel("No audio or reading text is sent to ILMU.","Tiada audio atau teks bacaan dihantar ke ILMU.")){choice->
                policyError=!IlmuVoiceConsent.set(context,choice==on)
                ilmuVoice=IlmuVoiceConsent.allowed(context)
            }
            AksaraCompactSelector(uiLabel("Voice Data","Data Suara"),listOf(on,ask),if(fallback)on else ask,enabled=enabled,icon="microphone",
                note=uiLabel("System speech recognition may use its own network.","Pengecaman pertuturan sistem mungkin menggunakan rangkaian sendiri.")){choice->
                SpeechFallbackConsent.set(context,choice==on);fallback=SpeechFallbackConsent.allowed(context)
            }
            AksaraCompactSelector(uiLabel("Data Sharing","Perkongsian Data"),labels,labels[modes.indexOf(policy.mode)],enabled=enabled,icon="connectors",note=when(policy.mode){
                ConnectorSharingPolicy.Mode.AUTOMATIC->uiLabel("Approve a named provider once per connector request.","Luluskan penyedia tertentu sekali bagi setiap permintaan Connector.")
                ConnectorSharingPolicy.Mode.ASK->uiLabel("Review private connector data before every provider exchange.","Semak data Connector peribadi sebelum setiap pertukaran dengan penyedia.")
                ConnectorSharingPolicy.Mode.LOCAL->uiLabel("Block private connector requests that need cloud sharing.","Sekat permintaan Connector peribadi yang memerlukan perkongsian awan.")
            }){choice->
                val mode=modes[labels.indexOf(choice)]
                policyError=!ConnectorSharingPolicy.set(context,mode)
                policy=ConnectorSharingPolicy.read(context)
            }
            if(policyError)AksaraText(uiLabel("Could not save setting.","Tetapan gagal disimpan."),size=13f,line=18f,color=AksaraSemanticColour.error)
        }
        AksaraSettingsCluster(readable=true){ my.aksara.nativeapp.feature.backup.BackupEntry(enabled&&!erasing) }
        AksaraSettingsCluster(readable=true){
            AksaraSettingsRow(if(details)uiLabel("Close full policy","Tutup dasar penuh") else uiLabel("Read full policy","Baca dasar penuh"),"documents",{details=!details})
            if(details)Column(Modifier.padding(bottom=10.dp),verticalArrangement=Arrangement.spacedBy(10.dp)){
                PrivacyNote(uiLabel("You control your personal data, memories and connected services. Data processing depends on the features and providers you use.","Anda mengawal data peribadi, memori dan servis yang disambungkan. Pemprosesan data bergantung pada ciri dan penyedia yang digunakan."))
                PrivacyNote(uiLabel("When the app is open and quiet, Dreaming Memory reads finished chats and keeps what is useful. The memory is stored on this phone; relevant parts go to the AI provider you use.","Apabila aplikasi dibuka dan senyap, Dreaming Memory membaca chat yang sudah siap dan menyimpan yang berguna. Memori disimpan dalam telefon ini; bahagian berkaitan dihantar kepada penyedia AI yang anda gunakan."))
                PrivacyNote(uiLabel("Aksara does not control provider training, retention or remote deletion. Review the terms of your selected service. Connector access does not authorize a different provider.","Aksara tidak mengawal latihan, retensi atau pemadaman awan penyedia. Semak terma servis yang dipilih. Akses Connector tidak membenarkan penyedia lain."))
                PrivacyNote(uiLabel("When Data Sharing is on, subsequent exchanges and eligible read-only actions within one named GitHub repository reuse the approval. When it is off, local-only inference is not yet available for these requests.","Apabila Perkongsian Data hidup, pertukaran berikutnya dan tindakan baca sahaja yang layak dalam satu repositori GitHub dinamakan menggunakan kelulusan sama. Apabila ia mati, inferens setempat belum tersedia untuk permintaan ini."))
                PrivacyNote(uiLabel("ILMU is the default voice engine. ILMU Voice Data is on by default: active audio or selected reading text is sent only when you use an ILMU feature. When it is off, speech is recognized and read on this phone and Voice Chat does not start. Microphone permission and session controls still apply. Older saved recordings stay local unless you request transcription. Android speech fallback is on by default and the service may send audio online; choose Ask under Voice Data to be asked first.","ILMU ialah enjin suara lalai. Data Suara ILMU hidup secara lalai: audio aktif atau teks bacaan terpilih hanya dihantar apabila ciri ILMU digunakan. Apabila ia mati, pertuturan dikenal dan dibaca pada telefon ini dan Voice Chat tidak bermula. Izin mikrofon dan kawalan sesi masih terpakai. Rakaman lama kekal setempat melainkan transkripsi diminta. Sandaran pertuturan Android hidup secara lalai dan perkhidmatannya mungkin menghantar audio dalam talian; pilih Tanya di Data Suara untuk ditanya dahulu."))
                PrivacyNote(uiLabel("Local account and session storage. JSON export contains plain-text session archives, not original attachments or memory. Remote retention and training are controlled by each provider.","Akaun dan sesi disimpan setempat. Eksport JSON mengandungi arkib sesi teks biasa, bukan lampiran asal atau memori. Retensi dan latihan awan dikawal penyedia masing-masing."))
                AksaraText("OCR (Tesseract)",size=14f,weight=650)
                PrivacyNote(uiLabel("Image OCR runs entirely on-device with a packaged open-source engine. It makes no network requests and sends no usage metrics.","OCR imej diproses sepenuhnya pada peranti dengan enjin sumber terbuka yang dibungkus. Tiada permintaan rangkaian dan tiada metrik penggunaan dihantar."))
            }
        }
        AksaraSettingsCluster(readable=true){
            AksaraSettingsLine(uiLabel("Delete Local Chat Data","Padam Data Chat Setempat"),"trash",
                eraseResult?.let{if(it)uiLabel("Local Chat data deleted.","Data Chat setempat dipadam.") else uiLabel("Deletion incomplete. Check again.","Pemadaman tidak lengkap. Semak semula.")},
                Modifier.aksaraBouncyClick(enabled=enabled&&!erasing){confirmErase=true},enabled&&!erasing,AksaraSemanticColour.error)
        }
    }
    if(confirmErase)AksaraConfirmDialog("Delete Local Chat Data","Padam Data Chat Setempat",
        uiLabel("Deletes local chat history with the files made in it, Dreaming Memory, drafts, Voice Notes, saved AI provider credentials and MCP registrations. Studio, profile, Cortex files and remote provider records are not deleted. This cannot be undone.",
            "Memadam sejarah chat setempat bersama fail yang dibuat di dalamnya, Dreaming Memory, draf, Nota Suara, kelayakan penyedia AI yang disimpan dan pendaftaran MCP. Studio, profil, fail Cortex dan rekod penyedia di awan tidak dipadam. Tindakan ini tidak boleh dibuat asal."),
        uiLabel("Delete data","Padam data"),{confirmErase=false},{erasing=true;scope.launch{try{eraseResult=onErase()}finally{erasing=false}}},destructive=true)
}
@Composable private fun PrivacyNote(text:String)=AksaraText(text,size=13f,line=19f,color=AksaraUnifiedGlass.secondary)
