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
    var adaptiveApproved by remember{mutableStateOf(AdaptivePoolConsent.allowed(context))}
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
            // Owner-default ON, with explicit OFF always respected.
            PrivacyNote(uiLabel(AdaptivePoolConsent.NOTICE_EN,AdaptivePoolConsent.NOTICE_MS))
            AksaraCompactSelector(uiLabel("Context Sharing","Perkongsian Konteks"),listOf(on,off),if(adaptiveApproved)on else off,enabled=enabled){choice->
                policyError=!AdaptivePoolConsent.set(context,choice==on)
                adaptiveApproved=AdaptivePoolConsent.allowed(context)
            }
            if(!adaptiveApproved)PrivacyNote(uiLabel(AdaptivePoolConsent.OFF_EN,AdaptivePoolConsent.OFF_MS))
            PublicProviderApproval(enabled)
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
                ConnectorSharingPolicy.Mode.AUTOMATIC->uiLabel("Approve a named provider once per connector request. Subsequent exchanges and eligible read-only actions for a single named Google service reuse the approval.","Luluskan penyedia tertentu sekali bagi setiap permintaan Connector. Pertukaran berikutnya dan tindakan baca sahaja yang layak untuk satu servis Google dinamakan menggunakan kelulusan sama.")
                ConnectorSharingPolicy.Mode.ASK->uiLabel("Review private connector data before every provider exchange.","Semak data Connector peribadi sebelum setiap pertukaran dengan penyedia.")
                ConnectorSharingPolicy.Mode.LOCAL->uiLabel("Block private connector inference that requires cloud sharing. Local-only inference is not yet available for these requests.","Sekat inferens Connector peribadi yang memerlukan perkongsian awan. Inferens setempat belum tersedia untuk permintaan ini.")
            })
            if(policyError)AksaraText(uiLabel("Could not save setting.","Tetapan gagal disimpan."),size=11f,color=AksaraSemanticColour.error)
        }
        if(details)PrivacySection(uiLabel("Data Privacy","Privasi Data")){
            PrivacyNote(uiLabel("Control how Aksara accesses and shares your data. Cloud providers process requests under their own terms.","Kawal cara Aksara mengakses dan berkongsi data. Penyedia awan memproses permintaan mengikut terma masing-masing."))
            run {
                PrivacyNote(uiLabel("Local account and session storage. JSON export contains plain-text session archives, not original attachments or memory. Remote retention and training are controlled by each provider.","Akaun dan sesi disimpan setempat. Eksport JSON mengandungi arkib sesi teks biasa, bukan lampiran asal atau memori. Retensi dan latihan awan dikawal penyedia masing-masing."))
                AksaraText("ML Kit OCR",size=13f,weight=650)
                PrivacyNote(uiLabel("Image OCR runs on-device. The SDK may contact Google for model updates and compatibility and send performance/usage metrics; images and OCR results are not sent to Google for OCR processing.","OCR imej diproses pada peranti. SDK boleh hubungi Google untuk kemas kini model dan keserasian serta menghantar metrik prestasi/penggunaan; imej dan hasil OCR tidak dihantar ke Google untuk pemprosesan OCR."))
            }
        }
        PrivacySection(uiLabel("Delete Local Chat Data","Padam Data Chat Setempat")){
            PrivacyNote(uiLabel("Review and delete local chat history, Dreaming Memory, drafts, Voice Notes and saved chat connections. Studio, profile, Cortex files and remote provider records are not deleted.","Semak dan padam sejarah chat setempat, Dreaming Memory, draf, Nota Suara dan sambungan chat yang disimpan. Studio, profil, fail Cortex dan rekod penyedia di awan tidak dipadam."))
            if(!confirmErase)AksaraButton(uiLabel("Review local deletion","Semak pemadaman setempat"),{confirmErase=true},Modifier.fillMaxWidth(),height=38.dp,enabled=enabled&&!erasing)
            else{
                PrivacyNote(uiLabel("This also clears saved AI provider credentials, MCP registrations, device links and personal goals. This cannot be undone.","Tindakan ini turut memadam kelayakan penyedia AI yang disimpan, pendaftaran MCP, pautan peranti dan matlamat peribadi. Tindakan ini tidak boleh dibuat asal."))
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

/** The one approval for public providers contacted by this device, wherever it is shown. */
@Composable internal fun PublicProviderApproval(enabled:Boolean){
    val context=LocalContext.current
    val changes by AdaptivePoolConsent.publicChanges.collectAsState()
    val approved=remember(changes){AdaptivePoolConsent.publicAllowed(context)}
    val on=uiLabel("On","Hidup");val off=uiLabel("Off","Mati")
    Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(5.dp)){
        PrivacyNote(uiLabel(AdaptivePoolConsent.PUBLIC_EN,AdaptivePoolConsent.PUBLIC_MS))
        AksaraCompactSelector(uiLabel("Public Providers","Penyedia Awam"),listOf(on,off),if(approved)on else off,enabled=enabled){choice->
            AdaptivePoolConsent.setPublic(context,choice==on)
        }
    }
}
