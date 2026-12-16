package my.aksara.nativeapp.feature.chat

import android.animation.ValueAnimator
import android.os.Build
import android.content.Intent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.keyframes
import android.net.Uri

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.*
import my.aksara.nativeapp.core.design.*
import my.aksara.nativeapp.core.storage.Message
import dev.chrisbanes.haze.*
import kotlinx.coroutines.launch
import my.aksara.engine.runtime.RuntimeClient
import my.aksara.nativeapp.feature.voice.VoiceContent
import my.aksara.nativeapp.feature.voice.VoiceScreen
import my.aksara.engine.voice.VoiceState
import my.aksara.engine.voice.VoiceContextTurn
import my.aksara.nativeapp.feature.studio.StudioContent
import my.aksara.nativeapp.feature.browser.AksaraBrowserActivity
import my.aksara.nativeapp.feature.library.LibraryContent
import my.aksara.nativeapp.feature.library.NovelContent
import my.aksara.nativeapp.feature.tools.*

@Composable fun AksaraOverlay(kind:String,state:ChatState,onClose:()->Unit,onNavigate:(String)->Unit,onRefresh:()->Unit,
    onMode:(String)->Unit,onRestore:()->Unit,onRestoreSession:(String)->Unit = {},onClear:()->Unit,onPickAttachment:(String)->Unit,onAsk:(String)->Unit,onMemory:(Boolean,String)->Unit={_,_->},
    onVoiceTurns:(List<VoiceContextTurn>)->Unit={},
    onExportSessions:()->Unit={},onImportSessions:()->Unit={},
    onExportSession:(String?)->Unit={},onDeleteSession:suspend(String)->Boolean={false},
    composerDraft:String="",
    onSaveDraft:suspend(String)->Boolean={false},
    onRemoveDraft:suspend(String)->Boolean={false},
    onUseDraft:(String)->Unit={},
    onEraseLocal:suspend()->Boolean={false},
    onJumpToMessage:(String)->Unit={},
    onVoiceState:(String,Boolean)->Unit={_,_->},
    selectedAnswer:Message?=null, selectedAttachmentNames:String?=null,onNewMessage:()->Unit=onClear,literarySearchId:Int=-1,onAttachWorkspace:(android.net.Uri)->Unit={},onClearMemory:()->Unit={onMemory(false,"")}) {
    // Shared browser is a native full-screen surface, launched directly from Aksara Hub.
    if(kind=="browser") {
        val context=LocalContext.current
        LaunchedEffect(kind) {
            runCatching { context.startActivity(Intent(context,AksaraBrowserActivity::class.java)) }
            onClose()
        }
        return
    }
    if(kind in setOf("music-player","video-editor")) {
        AksaraMediaModuleScreen(kind,onBack=onClose)
        return
    }
    // Android Lite: preserve the engines on disk, but expose no inactive entry points.
    if(kind=="code" || kind=="terminal" || kind=="engines") return
    if(kind in setOf("voice","voice-audio")){VoiceContent(onClose,state.mode,onMode,state.messages,state.memoryEnabled,if(state.memoryEnabled)NativeMemoryIntegrity.voiceNotes(state.memoryNotes,state.learning) else "",onVoiceTurns,onStatus=onVoiceState,initialRoutePicker=kind=="voice-audio",factStamps=state.learning.factStamps);return}
    if(kind=="voice-fixture"){VoiceScreen(VoiceState(phase="preview"),onClose,preview=true);return}
    if(kind=="search-hub" || kind=="memory-session-manager") {
        AksaraSearchHub(state,onClose,
            onRestore=onRestore,onRestoreSession=onRestoreSession,onClear=onClear,onNewMessage=onNewMessage,
            onJumpToMessage=onJumpToMessage,onExportSessions=onExportSessions,
            onExportSession=onExportSession,onImportSessions=onImportSessions,
            onDeleteSession=onDeleteSession,onAction=onNavigate,initialManagement=kind=="memory-session-manager")
        return
    }
    if(kind=="portal") { AksaraHub(onClose,onNavigate); return }
    if(kind=="settings" || kind.startsWith("settings:")){
        AksaraSettings(state,composerDraft,onClose,onRefresh,onMode,onMemory,
            onExportSessions,onImportSessions,onSaveDraft,onRemoveDraft,onUseDraft,
            onEraseLocal,onVoice={onNavigate("voice-permission-audio")},onAsk=onAsk,initialSection=kind.substringAfter("settings:",""),onAdaptive={onNavigate("connection")},onSessions={onNavigate("memory-session-manager")},onConnectors={onNavigate("connectors")},onClearMemory=onClearMemory)
        return
    }
    if(kind=="explorer" && my.aksara.nativeapp.BuildConfig.CORTEX_PREVIEW) {
        my.aksara.nativeapp.core.linux.CortexSharedWorkspace(onClose,onAttachWorkspace)
        return
    }
    if(kind in setOf("explorer","monitor","research","media","linux-observe","studio-observe")){
        AksaraUtilityPage(kind,state,onBack={onNavigate(if(kind in setOf("explorer","monitor","research"))"settings" else "portal")},onClose=onClose,onNavigate=onNavigate)
        return
    }
    val margins=aksaraDeviceMargins()
    val haze=LocalBackdrop.current
    // Modal lens samples the original scene.
    var notice by remember(kind) {mutableStateOf<String?>(null)}
    val passiveDialog=kind !in setOf("voice","voice-audio")
    val animateClose=passiveDialog&&aksaraMotionAllowed()&&!state.busy
    var closing by remember(kind){mutableStateOf(false)}
    var expandedProviderId by remember(kind){mutableStateOf("")}
    val latestClose by rememberUpdatedState(onClose)
    val requestClose:()->Unit={
        if(expandedProviderId.isNotBlank())expandedProviderId=AdaptiveMenuRoutes.parent(expandedProviderId)
        else if(!closing){
            if(animateClose)closing=true else onClose()
        }
    }
    LaunchedEffect(kind,closing){
        if(closing){
            kotlinx.coroutines.delay(AksaraMotionTokens.exitMs.toLong())
            latestClose()
        }
    }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val h=maxHeight
        Box(Modifier.fillMaxSize().background(AksaraModalStyle.scrim).clickable(onClick=requestClose))
        fluidityBackProgress(enabled=expandedProviderId.isNotBlank(),animated=aksaraMotionAllowed()){expandedProviderId=AdaptiveMenuRoutes.parent(expandedProviderId)}
        val isAgenticPanel=kind in setOf("connection","thinking")&&expandedProviderId in setOf("opencode",AdaptiveMenuRoutes.AGENTIC)
        val compactConnection=kind=="connection"
        val wrapModal=kind in setOf("thinking","attachments","plugins","voice-permission","voice-permission-audio","response-details")||compactConnection
        val height=when(kind){"external-home"->245.dp;"response-details"->minOf(600.dp,h-36.dp);"context-status"->345.dp;"connection"->minOf(if(expandedProviderId.isBlank()||expandedProviderId==AdaptiveMenuRoutes.FREE||expandedProviderId==AdaptiveMenuRoutes.LOCAL) 650.dp else if(isAgenticPanel) 420.dp else 315.dp,h-36.dp);"code"->minOf(740.dp,h-28.dp);"terminal"->minOf(650.dp,h*.82f);"literary-notice"->minOf(350.dp,h-32.dp);"thinking"->minOf(if(state.nativeTrace==null)370.dp else 470.dp,h-36.dp);"attachments"->minOf(310.dp,h-36.dp);"voice-permission","voice-permission-audio"->280.594.dp;"studio"->minOf(800.dp,h-24.dp);"library"->minOf(710.dp,h-32.dp);"novel"->minOf(750.dp,h-32.dp);"knowledge"->minOf(550.dp,h-36.dp);"metrics"->minOf(640.dp,h-36.dp);"security"->minOf(540.dp,h-36.dp);"engines"->minOf(520.dp,h-36.dp);else->minOf(650.dp,h-60.dp)}
        val side=when(kind){"terminal"->14.dp;"voice-permission"->15.dp;else->17.dp}+4.dp
        CompositionLocalProvider(LocalBackdrop provides haze) {
        AksaraGlassSurface(Modifier.align(Alignment.Center).padding(horizontal=side).widthIn(max=680.dp).fillMaxWidth().heightIn(max=h-maxOf(28.dp,margins.top+margins.bottom+16.dp)).then(if(wrapModal) Modifier.wrapContentHeight().then(if(compactConnection||kind=="response-details")Modifier.heightIn(max=height) else Modifier) else Modifier.height(height)).then(if(compactConnection && expandedProviderId.isBlank()) Modifier.adaptiveOverviewEntrance() else Modifier.aksaraModalEntrance()).then(if(passiveDialog)Modifier.aksaraMotionDismiss(closing) else Modifier).then(if(kind in setOf("attachments","plugins"))Modifier.aksaraMotionEntrance(kind,enabled=!state.busy) else Modifier).fluidityBackTransform().testTag("aksara-glass-modal").clickable(enabled=false){},
            radius=if(kind=="voice-permission")24.dp else AksaraModalStyle.radius,blur=AksaraModalStyle.blur,
            role=LiquidGlassRole.Modal,
            border=AksaraModalStyle.border) {
            AksaraModalPages((if(wrapModal) Modifier.fillMaxWidth() else Modifier.fillMaxSize()).then(if(isAgenticPanel) Modifier.padding(start=16.dp,top=16.dp,end=16.dp,bottom=12.dp) else Modifier.padding(if(kind=="voice-permission")18.dp else if(kind=="terminal")15.dp else 16.dp)),enabled=kind in setOf("response-details","context-status","knowledge","metrics","security","engines","privacy","literary-notice")) {
                if(kind in setOf("voice-permission","voice-permission-audio")) {
                    Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(13.dp)) {
                        AksaraGlassSurface(Modifier.size(44.dp),radius=999.dp) { AksaraIcon("mic",Modifier.align(Alignment.Center).size(22.dp)) }
                        AksaraText(uiLabel("Enable microphone","Aktifkan mikrofon"),size=17f,line=22.1f,weight=600,family=AksaraTypography.heading)
                    }
                    Spacer(Modifier.height(17.dp))
                    AksaraText(uiLabel("Aksara needs microphone permission to listen. Audio is only sent to Gemini Live during an active voice session.","Aksara perlukan izin mikrofon untuk mendengar kau. Audio hanya dihantar ke Gemini Live apabila sesi suara aktif."),size=13f,line=21.45f,weight=500)
                    Spacer(Modifier.height(22.dp))
                    Row(horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                        AksaraButton(uiLabel("Cancel","Batal"),onClose,Modifier.weight(.37f))
                        AksaraButton(uiLabel("Enable Microphone","Aktifkan Mikrofon"),{onNavigate(if(kind=="voice-permission-audio")"voice-audio" else "voice")},Modifier.weight(.63f))
                    }
                } else {
                    val title=when(kind){"external-home"->"Buka Laman Utama?";"response-details"->"Butiran Jawapan";"context-status"->"Konteks Sesi";"connection"->"AI Models";"code"->"Code Engine · Runtime Health";"terminal"->"AKSARA Terminal";"literary-notice"->"AMARAN: KAWASAN SASTERA DILINDUNGI";"thinking"->"AI Models";"attachments"->"Attachments";"plugins"->"Plugins";"sessions"->"Sesi & Sejarah";"knowledge"->"Pusat Pengetahuan & Rujukan";"studio"->"Studio Antara";"library"->"Perpustakaan AKSARA";"novel"->"Baca Novel";"security"->"Security Lab";"metrics"->"Prestasi A.I."; "engines"->"Native Engines";else->kind}
                    if(kind=="literary-notice") {
                        // Preserve literary layout and dismissal; use the shared visual typography.
                        Row(Modifier.fillMaxWidth(),verticalAlignment=if(kind=="literary-notice")Alignment.CenterVertically else Alignment.Top,horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                            Column(Modifier.weight(1f)) {
                                AksaraText(title,Modifier.aksaraMotionChange(kind),size=16f,line=20.8f,weight=if(LocalFluidityEnabled.current)600 else 700,tracking=if(LocalFluidityEnabled.current)0f else .4f,family=if(LocalFluidityEnabled.current)FluidityTypography.dialog else AksaraTypography.body)
                            }
                            AudioControl("arrow-left",uiLabel("Back","Kembali"),requestClose,diameter=37.dp)
                        }
                    } else {
                        val localizedTitle=when(kind){
                            "external-home"->uiLabel("Open Main Website?","Buka Laman Utama?")
                            "response-details"->uiLabel("Intelligence Inspector","Pemeriksa Intelligence")
                            "context-status"->uiLabel("Session Context","Konteks Sesi")
                            "sessions"->uiLabel("Sessions & History","Sesi & Sejarah")
                            "knowledge"->uiLabel("Knowledge & Sources","Pusat Pengetahuan & Rujukan")
                            "metrics"->uiLabel("AI Performance","Prestasi A.I.")
                            else->title
                        }
                        AksaraDialogHeader(AdaptiveMenuRoutes.title(expandedProviderId) ?: if(AdaptiveMenuRoutes.isHybrid(expandedProviderId)||kind=="thinking")localizedTitle else if(isAgenticPanel)"Agentic AI" else if(kind in setOf("connection","thinking") && expandedProviderId.isNotBlank())ProviderIdentity.of(expandedProviderId)?.name?:expandedProviderId else localizedTitle,onBack=requestClose)
                    }
                    when(kind) {
                        "external-home" -> {
                            val context=LocalContext.current
                            Spacer(Modifier.height(15.dp))
                            AksaraText(uiLabel("You will leave Aksara A.I and open the main website.","Anda akan dibawa keluar dari aplikasi Aksara A.I ke laman web utama Shaiful Ridhwan."),
                                size=13f,line=20f,color=AksaraColors.text)
                            Spacer(Modifier.height(18.dp))
                            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(9.dp)) {
                                AksaraButton(uiLabel("Cancel","Batal"),onClose,Modifier.weight(1f),height=42.dp)
                                AksaraButton(uiLabel("Open Website","Buka Laman"),{
                                    runCatching {
                                        context.startActivity(Intent(Intent.ACTION_VIEW,
                                            Uri.parse("https://shaifulridhwan-penulispuisigayabebas.netlify.app/")))
                                    }.onSuccess { onClose() }.onFailure {
                                        notice="Pelayar tidak tersedia pada peranti."
                                    }
                                },Modifier.weight(1f),height=42.dp)
                            }
                        }
                        "response-details" -> {
                            val answer=selectedAnswer
                            val notReported=uiLabel("Not Reported","Tidak dilaporkan")
                            val entries=listOfNotNull(
                                answer?.let{uiLabel("Role","Peranan") to if(it.role=="user")uiLabel("Sent","Dihantar") else uiLabel("Received","Diterima")},
                                answer?.let{uiLabel("Timestamp","Masa") to java.time.format.DateTimeFormatter.ofPattern("d MMM yyyy · HH:mm",java.util.Locale.ENGLISH).withZone(java.time.ZoneId.of("Asia/Kuala_Lumpur")).format(java.time.Instant.ofEpochMilli(it.at))},
                                uiLabel("Provider","Penyedia") to (answer?.provider?.let{ProviderIdentity.displayName(it) ?: it.takeIf{raw->raw.isNotBlank()}} ?: notReported),
                                uiLabel("Model","Model") to (answer?.model?.takeIf { it.isNotBlank() } ?: notReported),
                                uiLabel("Research Status","Status kajian") to (answer?.researchStatus?.takeIf { it.isNotBlank() }?.let{if(it=="not_requested")uiLabel("Not Requested","Tidak diminta") else it.replace('_',' ')} ?: notReported),
                                uiLabel("Source Level","Tahap sumber") to when(answer?.evidenceLevel) {
                                    "page_text" -> uiLabel("Page Text","Teks halaman dirujuk")
                                    "search_excerpt" -> uiLabel("Search Excerpts","Petikan carian sahaja")
                                    "grounded_search" -> uiLabel("Grounded Search","Carian berasaskan sumber")
                                    "links_only" -> uiLabel("Unverified Links","Pautan tanpa pengesahan kandungan")
                                    "no_external_evidence" -> uiLabel("No External Evidence","Tiada bukti luaran")
                                    else -> uiLabel("Unverified","Belum disahkan")
                                },
                                uiLabel("Tools Used","Alat digunakan") to answer?.toolsUsed.orEmpty().joinToString(", ").ifBlank { notReported },
                                uiLabel("Routing Mode","Mod laluan") to (answer?.routingMode?.takeIf{it.isNotBlank()}?.let{if(it in thinkingModeIds)thinkingModeLabel(it) else it} ?: notReported),
                                uiLabel("Thinking Target","Sasaran pemikiran") to (answer?.thinkingTarget ?: notReported),
                                uiLabel("First Token","Token pertama") to (answer?.firstTokenMs?.let{"$it ms"} ?: notReported),
                                uiLabel("Duration","Tempoh") to (answer?.durationMs?.let{"$it ms"} ?: notReported),
                                uiLabel("Fallback","Laluan alternatif") to (answer?.fallbackUsed?.let{if(it)uiLabel("Yes","Ya") else uiLabel("No","Tidak")} ?: notReported),
                                answer?.takeIf{it.incomplete}?.let{uiLabel("Response state","Keadaan respons") to uiLabel("Partial","Separa")},
                                answer?.takeIf{it.role=="assistant"}?.let{row->UnifiedContextEngine.echoedContextMarkers(row.text).takeIf{it.isNotEmpty()}?.let{markers->uiLabel("Echoed context markers (not external evidence)","Penanda konteks diulang (bukan bukti luaran)") to markers.joinToString("\n")}},
                                answer?.routingAdmission?.let{admission->uiLabel("Routing eligibility","Kelayakan laluan") to when(admission){
                                    "protected_context"->uiLabel("Protected context · authorized route only","Konteks terlindung · laluan dibenarkan sahaja")
                                    "consented_context"->uiLabel("Context sharing authorized","Perkongsian konteks dibenarkan")
                                    "standalone"->uiLabel("Standalone request","Permintaan tersendiri")
                                    else->admission.replace('_',' ')
                                }},
                                answer?.intentPreflightMs?.let{uiLabel("Intent preflight","Semakan niat") to "$it ms"},
                                answer?.gatewayRoutingMs?.let{uiLabel("Gateway routing","Laluan Gateway") to "$it ms"},
                                answer?.providerUsage?.input?.let{uiLabel("Input tokens","Token input") to it.toString()},
                                answer?.providerUsage?.output?.let{uiLabel("Output tokens","Token output") to it.toString()},
                                answer?.providerUsage?.total?.let{uiLabel("Total tokens","Jumlah token") to it.toString()},
                                answer?.providerUsage?.reasoning?.let{uiLabel("Reasoning tokens","Token penaakulan") to it.toString()},
                                answer?.providerUsage?.cachedInput?.let{uiLabel("Cached input tokens","Token input cache") to it.toString()}
                            )
                            (if(answer?.role=="user")entries.take(2) else entries).forEach { (label,value) ->
                                AksaraText(label,size=10f,color=AksaraColors.muted)
                                AksaraText(value,size=12f,weight=600)
                                Spacer(Modifier.height(9.dp))
                            }
                        }
                        "context-status" -> {
                            Spacer(Modifier.height(14.dp))
                            Spacer(Modifier.height(14.dp))
                            val summaryText=when(state.summaryStatus) {
                                "saved" -> "Ringkasan konteks tersimpan"
                                "unavailable" -> "Ringkasan belum tersedia"
                                else -> "Tiada ringkasan disahkan"
                            }
                            val facts=listOf(
                                "Mesej sesi semasa" to state.messages.size.toString(),
                                "Memori peribadi" to if(state.memoryEnabled) "AKTIF (izin pengguna)" else "OFF",
                                "Ringkasan perbualan" to summaryText,
                                "Lampiran mesej baharu" to (selectedAttachmentNames?.take(100) ?: "Tiada dipilih"),
                                "Data AKSARA TODAY" to "Tidak dikongsi secara automatik"
                            )
                            facts.forEach { (label,value) ->
                                AksaraText(label,size=10f,color=AksaraColors.muted)
                                AksaraText(value,size=12f,weight=600)
                                Spacer(Modifier.height(10.dp))
                            }
                        }
                        "connection" -> Column(Modifier.fillMaxWidth().weight(1f,fill=false)) {
                            AdaptiveAccessContent(state,onRefresh,expandedId=expandedProviderId,
                                onExpandedChange={expandedProviderId=it},onHybridInfo={onClose();onAsk("Apa Itu Hybrid AI?")},onMode=onMode)
                        }
                        "code" -> CodeEngineContent(onNavigate)
                        "terminal" -> TerminalContent()
                        "studio" -> StudioContent()
                        "literary-notice" -> {
                            Spacer(Modifier.height(18.dp))
                            Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                                AksaraIcon("shield",Modifier.size(29.dp),Color(0xffffa29c))
                                AksaraText("KHAZANAH SASTERA AKSARA",size=12f,weight=700,color=AksaraUnifiedGlass.primary,tracking=.5f)
                            }
                            Spacer(Modifier.height(12.dp))
                            AksaraGlassSurface(Modifier.fillMaxWidth(),radius=13.dp) {
                                Column(Modifier.fillMaxWidth().padding(13.dp)) {
                                    AksaraText("Sebarang akses pengubahsuaian oleh Agentic A.I. adalah DISEKAT SEPENUHNYA, termasuk oleh Shaiful Ridhwan sendiri.",size=12.5f,line=20f,weight=650,color=Color(0xffffb1a8))
                                }
                            }
                            Spacer(Modifier.height(13.dp))
                            AksaraText("PERMANENT READ-ONLY · ACCESS DENIED",size=10.5f,line=16f,weight=700,color=AksaraUnifiedGlass.secondary,tracking=.3f)
                            Spacer(Modifier.height(14.dp))
                            AksaraButton("Saya Faham · Masuk Perpustakaan",{onNavigate("library")},Modifier.fillMaxWidth(),height=48.dp)

                        }
                        "library" -> Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState())) { LibraryContent(onNavigate,initialPoemId=literarySearchId) }
                        "novel" -> Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState())) { NovelContent() }
                        "knowledge" -> KnowledgeContent(onAsk)
                        "metrics" -> MetricsContent(state,onRefresh)
                        "security" -> SecurityContent()
                        "engines" -> AdvancedEnginesContent()
                        "thinking" -> {
                            Spacer(Modifier.height(12.dp))
                            Column(Modifier.fillMaxWidth().weight(1f,fill=false)) {
                                AdaptiveAccessContent(state,onRefresh,expandedId=expandedProviderId,
                                    onExpandedChange={expandedProviderId=it},onHybridInfo={onClose();onAsk("Apa Itu Hybrid AI?")},onMode=onMode)
                            }
                        }
                        "attachments" -> {
                            Spacer(Modifier.height(12.dp))
                            listOf(Triple("Photos","Foto","attachment-gallery"),Triple("Documents","Dokumen","attachment-folder-open")).forEachIndexed { index,(label,category,icon) -> FeatureRow(label,"",icon,height=52.dp,motionIndex=index,animateMotion=!state.busy){onPickAttachment(category);onClose()};Spacer(Modifier.height(6.dp)) }
                            FeatureRow("Plugins","","plugin",height=52.dp,motionIndex=2,animateMotion=!state.busy){onNavigate("plugin-hub")}
                            FeatureRow("Connector","","attachment-connector",height=52.dp,motionIndex=3,animateMotion=!state.busy){onNavigate("connectors")}
                            FeatureRow("Smart Clipboard","","cortex-paste",height=52.dp,motionIndex=4,animateMotion=!state.busy){onNavigate("smart-clipboard")}
                        }
                        "plugins" -> {
                            Spacer(Modifier.height(112.dp).aksaraMotionEntrance("plugins",enabled=!state.busy))
                        }
                        "privacy" -> {
                            var draft by remember(state.memoryNotes) { mutableStateOf(state.memoryNotes) }
                            Spacer(Modifier.height(12.dp))
                            AksaraText(uiLabel("Optional memory: ","Memori pilihan: ")+if(state.memoryEnabled)uiLabel("ON","AKTIF") else uiLabel("OFF","DIMATIKAN"),size=12f,weight=600)
                            Spacer(Modifier.height(7.dp))
                            AksaraText(uiLabel("Notes are selected for sending only when memory is enabled. Saved chat sessions are separate.","Nota hanya dipilih untuk dihantar jika memori diaktifkan. Sesi chat tersimpan ialah fungsi berasingan."),size=11f,color=AksaraColors.muted)
                            Spacer(Modifier.height(10.dp))
                            AksaraGlassSurface(Modifier.fillMaxWidth().height(160.dp),radius=13.dp){
                                BasicTextField(draft,{if(it.length<=8000)draft=it},Modifier.fillMaxSize().padding(12.dp),
                                    textStyle=AksaraTypography.style(12f,18f,color=uiTextColor(AksaraUnifiedGlass.primary)).copy(fontFamily=FluidityTypography.body))
                            }
                            Spacer(Modifier.height(10.dp))
                            AksaraButton(if(state.memoryEnabled)uiLabel("Turn off memory","Matikan memori") else uiLabel("Turn on memory","Aktifkan memori"),
                                {onMemory(!state.memoryEnabled,draft)},Modifier.fillMaxWidth())
                            Spacer(Modifier.height(8.dp))
                            AksaraButton(uiLabel("Save optional notes","Simpan nota pilihan"),{onMemory(state.memoryEnabled,draft)},Modifier.fillMaxWidth())
                            Spacer(Modifier.height(8.dp))
                            AksaraButton(uiLabel("Delete memory notes","Padam nota memori"),{draft="";onMemory(false,"")},Modifier.fillMaxWidth())
                            Spacer(Modifier.height(10.dp))
                            AksaraText(uiLabel("Local memory is encrypted using Android Keystore. You can turn memory off. No cross-device sync.","Memori setempat disulitkan menggunakan Android Keystore. Kau boleh matikan memori. Tiada penyegerakan silang peranti."),size=10f,color=AksaraColors.muted)
                        }
                        "sessions" -> {
                            val sessions = remember(state.archive,state.sessionStarts) {
                                groupSessions(state.archive,state.sessionStarts)
                            }
                            var search by remember(kind) { mutableStateOf("") }
                            Spacer(Modifier.height(14.dp))
                            AksaraText(sessions.size.toString()+uiLabel(" sessions · "," sesi · ")+state.archive.size+uiLabel(" messages encrypted on device."," mesej disulitkan pada peranti."),size=12f)
                            Spacer(Modifier.height(8.dp))
                            AksaraText(uiLabel("JSON imports and exports contain unencrypted conversation text. Keep them private; original attachments and memory are excluded.","Import/eksport JSON mengandungi teks perbualan tanpa penyulitan. Simpan secara peribadi; lampiran asal dan memori tidak termasuk."),size=10f,color=AksaraColors.muted)
                            Spacer(Modifier.height(8.dp))
                            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                                AksaraButton(uiLabel("Export JSON","Eksport JSON"),onExportSessions,Modifier.weight(1f),height=37.dp,size=10f,
                                    enabled=state.archive.isNotEmpty() || state.messages.isNotEmpty())
                                AksaraButton("Import JSON",onImportSessions,Modifier.weight(1f),height=37.dp,size=10f)
                            }
                            Spacer(Modifier.height(12.dp))
                            AksaraGlobalSearchField(search,{search=it},contentDescription="Search sessions or messages",maxLength=120)
                            Spacer(Modifier.height(12.dp))
                            val matches = sessions.asReversed().filter { session ->
                                search.isBlank() || session.messages.any { it.text.contains(search,ignoreCase=true) }
                            }
                            if(matches.isEmpty()) AksaraText(if(sessions.isEmpty())
                                "Belum ada perbualan tersimpan. Mesej baharu akan disimpan secara automatik."
                                else "Tiada sesi sepadan dengan carian.",size=12f,color=AksaraColors.muted)
                            matches.forEach { session ->
                                AksaraGlassSurface(Modifier.fillMaxWidth().clickable {
                                    onRestoreSession(session.startId);onClose()
                                },radius=14.dp) {
                                    Column(Modifier.fillMaxWidth().padding(12.dp)) {
                                        AksaraText(session.title,size=12f,weight=600)
                                        Spacer(Modifier.height(5.dp))
                                        AksaraText(session.messages.size.toString()+" mesej · "+
                                            java.text.SimpleDateFormat("dd MMM, HH:mm",java.util.Locale("ms","MY"))
                                                .format(java.util.Date(session.lastAt)),
                                            size=10f,color=AksaraColors.muted)
                                    }
                                }
                                Spacer(Modifier.height(8.dp))
                            }
                            Spacer(Modifier.height(8.dp))
                            AksaraButton(uiLabel("Open all messages","Buka semua mesej"),{onRestore();onClose()},Modifier.fillMaxWidth())
                            Spacer(Modifier.height(9.dp))
                            AksaraButton(uiLabel("New session · clear view","Sesi baharu · kosongkan paparan"),{onClear();onClose()},Modifier.fillMaxWidth())
                        }
                        "voice" -> VoiceContent(onClose)
                        else -> {
                            Spacer(Modifier.height(20.dp));AksaraText(when(kind){"privacy"->"Sesi disulitkan menggunakan Android Keystore. Memori pilihan tidak dihantar. Audio tidak disimpan. Tiada API key penyedia di dalam APK.";"metrics"->"Status provider datang daripada backend. Ukuran RAM dan startup terdapat dalam laporan QA CI, bukan angka anggaran.";else->"Integrasi native $kind belum lengkap. Ciri ini belum boleh dianggap berfungsi atau lulus parity."},size=13f)
                        }
                    }
                    if(notice!=null){Spacer(Modifier.height(10.dp));AksaraText(notice!!,size=11f,color=Color(0xffe7a08e))}
                }
            }
        }
        }
        if(closing) Box(Modifier.matchParentSize().pointerInput(Unit){
            awaitPointerEventScope { while(true){awaitPointerEvent().changes.forEach{it.consume()}} }
        })
    }
}
@Composable private fun MenuRow(name:String,status:String,height:Dp=49.dp,icon:String?=null,onClick:()->Unit) {
    AksaraGlassSurface(Modifier.fillMaxWidth().height(height).clickable(onClick=onClick),radius=13.dp) {
        Row(Modifier.fillMaxSize().padding(horizontal=12.dp),verticalAlignment=Alignment.CenterVertically) {
            if(icon!=null) {
                AksaraIcon(icon,Modifier.size(16.dp),AksaraUnifiedGlass.primary)
                Spacer(Modifier.width(8.dp))
            }
            AksaraText(name,Modifier.weight(1f),size=12f,weight=600)
            if(status.isNotBlank()){
                val tone=ProviderStatusPalette.color(status)
                AksaraText(uiStatusLabel(status),size=10.5f,line=14f,color=tone,weight=600,textAlign=androidx.compose.ui.text.style.TextAlign.End)
            }
        }
    }
}
@Composable private fun FeatureRow(name:String,desc:String,icon:String,height:Dp=72.dp,motionIndex:Int=-1,animateMotion:Boolean=true,onClick:()->Unit) {
    AksaraGlassSurface(Modifier.fillMaxWidth().height(height).then(if(motionIndex>=0)Modifier.aksaraMotionEntrance(name,enabled=animateMotion,delayMillis=motionIndex*AksaraMotionTokens.staggerMs) else Modifier).aksaraBouncyClick(onClick=onClick),radius=14.dp) {
        Row(Modifier.fillMaxSize().padding(horizontal=11.dp),horizontalArrangement=Arrangement.spacedBy(12.dp),verticalAlignment=Alignment.CenterVertically) {
            AksaraIcon(icon,Modifier.size(28.dp),AksaraColors.foregroundInk)
            Column(Modifier.weight(1f)) {
                AksaraText(name,size=12.5f,line=16.25f,weight=600)
            }
        }
    }
}
@Composable private fun TerminalContent() {
    var code by rememberSaveableCompat {mutableStateOf("console.log('Aksara native');")}
    var command by remember {mutableStateOf("")};var output by remember {mutableStateOf("Belum diuji")}
    val context=LocalContext.current;val scope=rememberCoroutineScope()
    val runtime=remember {RuntimeClient(context)}
    var activeJob by remember {mutableStateOf<kotlinx.coroutines.Job?>(null)}
    var language by remember {mutableStateOf("javascript")}
    DisposableEffect(Unit){onDispose{activeJob?.cancel()}}
    fun run(lang:String,text:String){if(activeJob?.isActive==true)return;output="Menjalankan $lang…";activeJob=scope.launch{try{output=runtime.execute(lang,text)}catch(e:Exception){output=e.message?:"Runtime gagal."}}}
    Spacer(Modifier.height(14.dp));AksaraText(uiLabel("Code Intelligence","Kecerdasan Kod"),size=13f,weight=600)
    Spacer(Modifier.height(8.dp));Row(horizontalArrangement=Arrangement.spacedBy(6.dp)){listOf("javascript","sql","shell").forEach {lang-> AksaraButton(lang,{language=lang},Modifier.weight(1f),size=10f,height=32.dp)}}
    Spacer(Modifier.height(12.dp));AksaraGlassSurface(Modifier.fillMaxWidth().height(160.dp)) {
        BasicTextField(code,{code=it},Modifier.fillMaxSize().padding(12.dp),textStyle=AksaraTypography.style(12f,18f,color=uiTextColor(AksaraUnifiedGlass.primary)).copy(fontFamily=androidx.compose.ui.text.font.FontFamily.Monospace))
    }
    Spacer(Modifier.height(10.dp));Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
        AksaraButton(uiLabel("Run","Jalankan"),{run(language,code)},Modifier.weight(1f),icon="audio-play")
        AksaraButton(uiLabel("Stop","Henti"),{activeJob?.cancel();output="Proses dihentikan."},Modifier.weight(1f),icon="stop")
    }
    Spacer(Modifier.height(16.dp));AksaraText("TERMINAL",size=12f,weight=600)
    AksaraText(output,Modifier.fillMaxWidth().height(100.dp).verticalScroll(rememberScrollState()).padding(vertical=10.dp),size=11f,color=AksaraColors.muted)
    AksaraGlassSurface(Modifier.fillMaxWidth().height(44.dp)) {BasicTextField(command,{command=it},Modifier.fillMaxWidth().padding(10.dp),textStyle=AksaraTypography.style(12f,color=uiTextColor(AksaraUnifiedGlass.primary)).copy(fontFamily=FluidityTypography.mono))}
    Spacer(Modifier.height(8.dp));AksaraButton(uiLabel("Enter","Masuk"),{run("shell",command)},Modifier.fillMaxWidth())
}
@Composable private fun <T> rememberSaveableCompat(calculation:()->T):T = remember(calculation=calculation)


/** Fast, spring-style entrance scoped to the Adaptive AI overview only. */
@Composable
private fun Modifier.adaptiveOverviewEntrance(): Modifier {
    val allowMotion = aksaraMotionAllowed()
    if(!allowMotion) return this
    val scale = remember { Animatable(.94f) }
    LaunchedEffect(Unit) {
        scale.animateTo(1f, keyframes {
            durationMillis = 220
            1.012f at 145
            1f at 220
        })
    }
    return graphicsLayer {
        scaleX = scale.value
        scaleY = scale.value
        alpha = ((scale.value - .94f) / .06f).coerceIn(.65f, 1f)
    }
}
