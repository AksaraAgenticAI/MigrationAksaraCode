package my.aksara.nativeapp.feature.chat

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import my.aksara.nativeapp.core.design.*
import my.aksara.nativeapp.core.mcp.ConnectorSharingPolicy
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
    var details by remember{mutableStateOf(false)}
    val modes=ConnectorSharingPolicy.Mode.entries
    val labels=modes.map{mode->when(mode){
        ConnectorSharingPolicy.Mode.AUTOMATIC->uiLabel("On","Hidup")
        ConnectorSharingPolicy.Mode.ASK->uiLabel("Ask Before Sharing","Tanya Sebelum Berkongsi")
        ConnectorSharingPolicy.Mode.LOCAL->uiLabel("Off","Mati")
    }}
    Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(AksaraSpacing.modalContentGap)){
        PrivacySection(""){
            PrivacyNote(uiLabel("You control your personal data, memories and connected services. Data processing depends on the features and providers you use.","Anda mengawal data peribadi, memori dan servis yang disambungkan. Pemprosesan data bergantung pada ciri dan penyedia yang digunakan."))
            AksaraButton(uiLabel(if(details)"Close full policy" else "Read full policy",if(details)"Tutup dasar penuh" else "Baca dasar penuh"),{details=!details},Modifier.fillMaxWidth(),height=36.dp)
        }
        PrivacySection(uiLabel("AI Provider Privacy","Privasi Penyedia AI")){
            if(details)PrivacyNote(uiLabel("Aksara does not control provider training, retention or remote deletion. Review the terms of your selected service. Connector access does not authorize a different provider.","Aksara tidak mengawal latihan, retensi atau pemadaman awan penyedia. Semak terma servis yang dipilih. Akses Connector tidak membenarkan penyedia lain."))
            val on=uiLabel("On","Hidup");val off=uiLabel("Off","Mati")
            AksaraCompactSelector(uiLabel("Context Sharing","Perkongsian Konteks"),listOf(on,off),if(contextShared)on else off,enabled=enabled){choice->
                policyError=!AdaptiveContextSharing.set(context,choice==on)
                contextShared=AdaptiveContextSharing.allowed(context)
            }
            PrivacyNote(if(contextShared)uiLabel("Adaptive may use selected history and memory to answer.","Adaptive boleh menggunakan sejarah dan memori terpilih untuk menjawab.")
                else uiLabel("Adaptive receives the current question only.","Adaptive menerima soalan semasa sahaja."))
        }
        PrivacySection(""){
            val activity=context as? my.aksara.nativeapp.MainActivity
            if(activity!=null){
                val lockedEnabled by activity.vaultEnabledState.collectAsState()
                val authenticating by activity.vaultAuthenticationState.collectAsState()
                val lockNotice by activity.vaultNoticeState.collectAsState()
                val on=uiLabel("On","Hidup");val off=uiLabel("Off","Mati")
                AksaraCompactSelector(uiLabel("Access Lock","Kunci Akses"),listOf(on,off),if(lockedEnabled)on else off,enabled=enabled&&!authenticating){choice->
                    activity.setVaultEnabled(choice==on)
                }
                PrivacyNote(uiLabel("Protect access to Aksara with device authentication.","Lindungi akses kepada Aksara dengan pengesahan peranti."))
                if(lockedEnabled)AksaraButton(uiLabel("Lock Now","Kunci sekarang"),activity::lockVault,Modifier.fillMaxWidth(),height=AksaraGlassTokens.controlHeight,enabled=!authenticating)
                if(lockNotice.isNotBlank())AksaraText(lockNotice,size=11f,color=AksaraSemanticColour.error)
            }else{
                AksaraText(uiLabel("Access Lock","Kunci Akses"),size=13f,weight=650)
                PrivacyNote(uiLabel("Access lock unavailable","Kunci akses tidak tersedia"))
            }
        }
        PrivacySection(""){
            val on=uiLabel("On","Hidup");val off=uiLabel("Ask","Tanya")
            AksaraCompactSelector(uiLabel("Voice Data","Data Suara"),listOf(on,off),if(fallback)on else off,enabled=enabled){choice->
                SpeechFallbackConsent.set(context,choice==on);fallback=SpeechFallbackConsent.allowed(context)
            }
            PrivacyNote(uiLabel("System speech recognition may use its own network. Permission can be revoked here; cloud voice processing follows the selected provider.","Pengecaman pertuturan sistem mungkin menggunakan rangkaian sendiri. Kebenaran boleh ditarik balik di sini; pemprosesan suara awan mengikut penyedia."))
        }
        PrivacySection(""){
            AksaraCompactSelector(uiLabel("Data Sharing","Perkongsian Data"),labels,labels[modes.indexOf(policy.mode)],enabled=enabled){choice->
                val mode=modes[labels.indexOf(choice)]
                policyError=!ConnectorSharingPolicy.set(context,mode)
                policy=ConnectorSharingPolicy.read(context)
            }
            PrivacyNote(when(policy.mode){
                ConnectorSharingPolicy.Mode.AUTOMATIC->uiLabel("Approve a named provider once per connector request. Subsequent exchanges and eligible read-only actions within one named GitHub repository reuse the approval.","Luluskan penyedia tertentu sekali bagi setiap permintaan Connector. Pertukaran berikutnya dan tindakan baca sahaja yang layak dalam satu repositori GitHub dinamakan menggunakan kelulusan sama.")
                ConnectorSharingPolicy.Mode.ASK->uiLabel("Review private connector data before every provider exchange.","Semak data Connector peribadi sebelum setiap pertukaran dengan penyedia.")
                ConnectorSharingPolicy.Mode.LOCAL->uiLabel("Block private connector inference that requires cloud sharing. Local-only inference is not yet available for these requests.","Sekat inferens Connector peribadi yang memerlukan perkongsian awan. Inferens setempat belum tersedia untuk permintaan ini.")
            })
            if(policyError)AksaraText(uiLabel("Could not save setting.","Tetapan gagal disimpan."),size=11f,color=AksaraSemanticColour.error)
        }
        if(details)PrivacySection(uiLabel("Data Privacy","Privasi Data")){
            PrivacyNote(uiLabel("Control how Aksara accesses and shares your data. Cloud providers process requests under their own terms.","Kawal cara Aksara mengakses dan berkongsi data. Penyedia awan memproses permintaan mengikut terma masing-masing."))
            run {
                PrivacyNote(uiLabel("Local account and session storage. JSON export contains plain-text session archives, not original attachments or memory. Remote retention and training are controlled by each provider.","Akaun dan sesi disimpan setempat. Eksport JSON mengandungi arkib sesi teks biasa, bukan lampiran asal atau memori. Retensi dan latihan awan dikawal penyedia masing-masing."))
                AksaraText("OCR (Tesseract)",size=13f,weight=650)
                PrivacyNote(uiLabel("Image OCR runs entirely on-device with a packaged open-source engine. It makes no network requests and sends no usage metrics.","OCR imej diproses sepenuhnya pada peranti dengan enjin sumber terbuka yang dibungkus. Tiada permintaan rangkaian dan tiada metrik penggunaan dihantar."))
            }
        }
        PrivacySection(uiLabel("Backup & Restore","Backup & Pulihkan")){
            PrivacyNote(uiLabel("One locked file with your chats, memory, drafts and settings, kept where you choose. API keys and sign-ins are not included.","Satu fail berkunci berisi chat, memori, draf dan tetapan anda, disimpan di tempat pilihan anda. Kunci API dan log masuk tidak disertakan."))
            my.aksara.nativeapp.feature.backup.BackupEntry(enabled&&!erasing)
        }
        PrivacySection(uiLabel("Delete Local Chat Data","Padam Data Chat Setempat")){
            PrivacyNote(uiLabel("Review and delete local chat history, Dreaming Memory, drafts, Voice Notes and saved chat connections. Studio, profile, Cortex files and remote provider records are not deleted.","Semak dan padam sejarah chat setempat, Dreaming Memory, draf, Nota Suara dan sambungan chat yang disimpan. Studio, profil, fail Cortex dan rekod penyedia di awan tidak dipadam."))
            if(!confirmErase)AksaraButton(uiLabel("Review local deletion","Semak pemadaman setempat"),{confirmErase=true},Modifier.fillMaxWidth(),height=38.dp,enabled=enabled&&!erasing)
            else{
                PrivacyNote(uiLabel("This also clears saved AI provider credentials, MCP registrations and device links. This cannot be undone.","Tindakan ini turut memadam kelayakan penyedia AI yang disimpan, pendaftaran MCP dan pautan peranti. Tindakan ini tidak boleh dibuat asal."))
                Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){
                    AksaraButton(uiLabel("Cancel","Batal"),{confirmErase=false},Modifier.weight(1f),height=38.dp)
                    AksaraButton(uiLabel("Delete data","Padam data"),{
                        confirmErase=false;erasing=true
                        scope.launch{try{eraseResult=onErase()}finally{erasing=false}}
                    },Modifier.weight(1f),height=38.dp,enabled=enabled&&!erasing)
                }
            }
            eraseResult?.let{success->AksaraText(if(success)uiLabel("Local Chat data deleted.","Data Chat setempat dipadam.")else uiLabel("Deletion incomplete. Check again.","Pemadaman tidak lengkap. Semak semula."),size=11f,color=if(success)AksaraSemanticColour.success else AksaraSemanticColour.error)}
        }
    }
}
@Composable private fun PrivacySection(title:String,content:@Composable ()->Unit){
    AksaraSettingsCluster{
        Column(Modifier.fillMaxWidth().padding(10.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
            if(title.isNotBlank())AksaraText(title,size=13f,weight=650)
            content()
        }
    }
}
@Composable private fun PrivacyNote(text:String)=AksaraText(text,size=11f,line=17f,color=AksaraUnifiedGlass.secondary)
