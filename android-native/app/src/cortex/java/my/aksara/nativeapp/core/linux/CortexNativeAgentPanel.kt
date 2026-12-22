package my.aksara.nativeapp.core.linux

import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import my.aksara.nativeapp.feature.chat.NativeResourceGovernor
import my.aksara.nativeapp.feature.chat.LocalAccountAvatar
import my.aksara.nativeapp.feature.chat.LocalAksaraAccount
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import my.aksara.nativeapp.core.design.*

private val agentGold get()=AksaraUnifiedGlass.primary
private val agentText get()=AksaraUnifiedGlass.primary
private val agentMuted get()=AksaraUnifiedGlass.secondary
private val agentGreen get()=AksaraUnifiedGlass.ready
private val agentRed get()=AksaraSemanticColour.error
private val agentEdge get()=AksaraUnifiedGlass.edge

@Composable
private fun AgentMarkdown(value:String) {
    // Main Chat's own renderer and type scale: prose in the app font, monospace only inside code.
    FluidityMarkdown(value,size=15f,line=23.85f,color=uiTextColor(agentText))
}

/** Name of the engine that produced a reply: the real CLI, not a product alias. */
internal fun cortexEngineName(slot:CortexSlot)=when(slot){CortexSlot.MAIN->"SSH Terminal";CortexSlot.OPENCODE->"opencode";CortexSlot.HERMES->"hermes"}

/** Main Chat's bubble: same type scale, padding, tints and minimum width, so a short reply never wraps per letter.
 * The engine is named once in the panel header and in Settings, not on every reply. */
@Composable
internal fun CortexAgentBubble(slot:CortexSlot,value:String,fromUser:Boolean,status:String?=null,onMenu:((String)->Unit)?=null){
    if(value.isEmpty())return
    val name=if(fromUser)(LocalAksaraAccount.current?.name?:"Developer") else cortexEngineName(slot)
    BoxWithConstraints(Modifier.fillMaxWidth().padding(vertical=4.dp)){
        val style=aksaraResolvedTextStyle(15f,23.85f,400,agentText,tracking=-.12f)
        val minimum=if(fromUser)singleLineIdentityWidth(name,maxWidth,aksaraResolvedTextStyle(11f,15f,550,agentText),
            horizontalPadding=13.dp,avatar=13.dp,gap=6.dp,minimum=112.dp) else 220.dp
        val bubbleWidth=adaptiveMessageWidth(value,maxWidth,30.dp,style,minimum=minimum)
        Column(Modifier.align(if(fromUser)Alignment.CenterEnd else Alignment.CenterStart),
            horizontalAlignment=Alignment.Start,verticalArrangement=Arrangement.spacedBy(3.dp)){
            AksaraGlassSurface(
                modifier=Modifier.width(bubbleWidth).semantics{contentDescription=name}.then(if(onMenu!=null)Modifier.aksaraMotionCombinedClick(onLongClickLabel=uiLabel("Message actions","Tindakan mesej"),onLongClick={onMenu(value)},onClick={}) else Modifier),
                radius=22.dp,
                role=LiquidGlassRole.Bubble,
                border=Color.Transparent,
                bubbleTint=AksaraUnifiedGlass.chatBubble
            ) {
                Column(Modifier.fillMaxWidth().padding(horizontal=13.dp,vertical=11.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
                    if(fromUser){
                        Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                            LocalAccountAvatar(Modifier.size(13.dp))
                            AksaraText(name,Modifier.weight(1f),color=agentText,size=11f,line=15f,weight=550,maxLines=1,softWrap=false,overflow=TextOverflow.Ellipsis)
                        }
                        SelectionContainer{AksaraText(value,color=agentText,size=15f,line=23.85f,tracking=-.12f)}
                    }else AgentMarkdown(value.take(100000))
                }
            }
            if(status!=null&&status !in setOf("Completed","Verified"))
                AksaraText(uiStatusLabel(status),size=10f,color=uiTextColor(agentMuted))
        }
    }
}

@Composable
internal fun AgentButton(label:String,enabled:Boolean=true,action:()->Unit) {
    AksaraGlassSurface(Modifier.fillMaxWidth().aksaraBouncyClick(enabled=enabled,onClick=action),radius=13.dp,blur=4.dp,brush=GlassGradient,border=agentEdge) {
        AksaraText(label,Modifier.padding(horizontal=10.dp,vertical=11.dp),size=12f,color=if(enabled)agentGold else agentMuted)
    }
}

@Composable
private fun AgentLine(label:String,value:String,color:Color=agentMuted) {
    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp),verticalAlignment=Alignment.CenterVertically){
        AksaraText(label,Modifier.weight(1f),size=12f,color=uiTextColor(agentText))
        AksaraText(value,size=11f,color=color)
    }
}

internal fun cortexElapsedLabel(ms:Long):String {
    val seconds=ms.coerceAtLeast(0L)/1000L
    return if(seconds>=3600L) java.lang.String.format(java.util.Locale.ROOT,"%d:%02d:%02d",seconds/3600L,seconds/60L%60L,seconds%60L)
    else java.lang.String.format(java.util.Locale.ROOT,"%02d:%02d",seconds/60L,seconds%60L)
}

@Composable
private fun CortexArtifactCard(artifact:CortexArtifact,onOpen:()->Unit) {
    val context=LocalContext.current
    val entry=artifact.entry
    val mime=CortexArtifacts.mime(entry.name)
    val kind=when {
        mime=="application/pdf" -> "PDF"
        mime.startsWith("image/") -> uiLabel("Image","Imej")
        mime.startsWith("video/") -> "Video"
        mime.startsWith("audio/") -> "Audio"
        CortexArtifacts.interpreter(entry.name)!=null -> uiLabel("Source","Sumber")
        else -> uiLabel("File","Fail")
    }
    val change=when(artifact.change){
        CortexArtifact.Change.NEW->uiLabel("New","Baharu")
        CortexArtifact.Change.MODIFIED->uiLabel("Modified","Diubah")
        CortexArtifact.Change.CHANGED->uiLabel("Written during this task","Ditulis semasa tugasan ini")
    }
    val content:@Composable ()->Unit={
        Row(Modifier.fillMaxWidth().padding(9.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)){
            AksaraIcon("file-text",Modifier.size(20.dp),agentGold)
            Column(Modifier.weight(1f)){
                AksaraText(entry.name,color=uiTextColor(agentText),size=12f,maxLines=2)
                AksaraText(change+" · "+kind+" · "+android.text.format.Formatter.formatFileSize(context,entry.bytes),color=uiTextColor(agentMuted),size=10f)
                AksaraText(if(artifact.openable)entry.relative.substringBeforeLast('/',"").ifEmpty{"/home"} else entry.relative+" · "+uiLabel("outside Storage","di luar Storan"),color=uiTextColor(agentMuted),size=10f,maxLines=1,overflow=TextOverflow.Ellipsis)
            }
        }
    }
    // Storage cannot open a file outside Ubuntu Home, so it is listed without pretending to be a button.
    AksaraGlassSurface(Modifier.fillMaxWidth().then(if(artifact.openable)Modifier.aksaraBouncyClick(onClick=onOpen) else Modifier),radius=12.dp,role=LiquidGlassRole.Row,border=Color.Transparent){content()}
}

/** Raw evidence for one tool call: command, engine-reported exit and output, in one shared glass row. */
@Composable
private fun CortexEvidenceCard(record:CortexToolRecord) {
    AksaraGlassSurface(Modifier.fillMaxWidth(),radius=12.dp,role=LiquidGlassRole.Row,border=Color.Transparent){
        Column(Modifier.fillMaxWidth().padding(9.dp),verticalArrangement=Arrangement.spacedBy(3.dp)){
            AksaraText(listOfNotNull(uiLabel(record.kind.english,record.kind.malay),record.tool.takeIf{it.isNotBlank()},record.state.takeIf{it.isNotBlank()},record.exit?.let{"exit $it"}).joinToString(" · "),
                size=11f,weight=550,color=if(record.failed)AksaraSemanticColour.warning else uiTextColor(agentText))
            if(record.text.isNotBlank())AksaraText(record.text,color=uiTextColor(agentText),size=11f,line=16f,family=FluidityTypography.mono)
        }
    }
}

/** What was actually observed about a requested file; the engine finishing is a separate fact. */
@Composable
private fun cortexDeliverableNote(outcome:CortexTaskOutcome.Result):String? {
    val names=outcome.formats.joinToString{it.uppercase(java.util.Locale.ROOT)}
    return when(outcome.deliverable){
        CortexTaskOutcome.Deliverable.NONE_REQUESTED,CortexTaskOutcome.Deliverable.OBSERVED->null
        CortexTaskOutcome.Deliverable.EXISTING_UNCHANGED->uiLabel("$names already existed; this task did not change it.","$names sudah wujud; tugasan ini tidak mengubahnya.")
        CortexTaskOutcome.Deliverable.NOT_OBSERVED->uiLabel("No $names file was found where the task ran.","Tiada fail $names ditemui di tempat tugasan dijalankan.")
        CortexTaskOutcome.Deliverable.SCAN_INCOMPLETE->uiLabel("Could not confirm a $names file: the folder is too large to check fully.","Fail $names tidak dapat disahkan: folder terlalu besar untuk disemak sepenuhnya.")
        CortexTaskOutcome.Deliverable.NO_FILE_CREATED->uiLabel("The agent only replied; no file was created.","Agent hanya membalas; tiada fail dicipta.")
    }
}

@Composable
internal fun AgentField(label:String,value:String,limit:Int=160,placeholder:String=uiLabel("Default / Empty","Lalai / Kosong"),onValue:(String)->Unit) {
    val requester=remember{BringIntoViewRequester()}
    var focused by remember{mutableStateOf(false)}
    val keyboardInset=WindowInsets.ime.getBottom(LocalDensity.current)
    LaunchedEffect(focused,keyboardInset){if(focused)requester.bringIntoView()}
    Text(label,color=uiTextColor(agentMuted),fontSize=11.sp)
    BasicTextField(value=value,onValueChange={onValue(it.take(limit))},singleLine=true,
        textStyle=AksaraTypography.style(size=12f,color=uiTextColor(agentText)).copy(fontFamily=FluidityTypography.body),cursorBrush=SolidColor(uiAccent()),
        modifier=Modifier.fillMaxWidth().bringIntoViewRequester(requester).onFocusChanged{focused=it.isFocused}.background(AksaraUnifiedGlass.primary.copy(alpha=.06f),RoundedCornerShape(10.dp)).padding(9.dp),
        decorationBox={inner->Box{if(value.isEmpty())Text(placeholder,color=uiTextColor(agentMuted),fontSize=12.sp);inner()}})
}

@Composable
internal fun CortexNativeAgentPanel(slot:CortexSlot,vm:CortexPreviewViewModel,modifier:Modifier=Modifier,onArtifacts:(String)->Unit,onMessageMenu:(CortexMessageSelection)->Unit={},onTerminal:(()->Unit)?=null) {
    val controller=vm.nativeAgents
    val s=controller.state(slot)
    val health=vm.slotStatus(slot)
    val busy=controller.isBusy(slot)
    val raw=vm.rawActive(slot)
    val usable=vm.agentUsable(slot)
    var settings by remember(slot){mutableStateOf(false)}
    var showHistory by remember(slot){mutableStateOf(false)}
    var showSettings by remember(slot){mutableStateOf(false)}
    var providerSetup by remember(slot){mutableStateOf(false)}
    var showLogs by remember(slot){mutableStateOf(false)}
    var showToolEvidence by remember(slot){mutableStateOf(false)}
    var showControls by remember(slot){mutableStateOf(false)}
    var advanced by remember(slot){mutableStateOf(false)}
    var showQueue by remember(slot){mutableStateOf(false)}
    val queue=controller.queue(slot)
    val queueRunning=controller.queueRunning(slot)
    var clearHistory by remember(slot){mutableStateOf(false)}
    var previewArtifact by remember(slot){mutableStateOf<String?>(null)}
    var previewPosition by remember(slot){mutableStateOf<Pair<Int,Int>?>(null)}
    // The Storage folder of the last task's project, else the named workspace.
    val storageFolder=s.project?.folder?:"aksara-agent-workspace/"+s.workspace
    CortexSharedAgentApproval(slot,controller)
    if(s.artifactNotice&&!busy){
        my.aksara.nativeapp.core.design.AksaraGlassAlertDialog(onDismissRequest={controller.dismissArtifactNotice(slot)},title={Text(uiLabel("Task Artifacts","Artifak Tugasan"),color=uiAccent())},text={
            Column(Modifier.heightIn(max=340.dp).verticalScroll(rememberScrollState())){
                Text(uiLabel("Files created or changed while this task ran.","Fail yang dicipta atau diubah semasa tugasan ini berjalan."),color=uiTextColor(agentMuted),fontSize=11.sp)
                s.artifacts.forEach{entry->CortexArtifactCard(entry){controller.dismissArtifactNotice(slot);previewPosition=null;previewArtifact=entry.entry.relative}}
                if(s.artifactPartial)Text(uiLabel("Scan limited; check Storage for other files.","Imbasan terhad; semak Storage untuk fail lain."),color=uiTextColor(agentMuted),fontSize=11.sp)
            }
        },confirmButton={TextButton(onClick={controller.dismissArtifactNotice(slot)}){Text(uiLabel("Close","Tutup"),color=uiAccent())}},dismissButton={TextButton(onClick={controller.dismissArtifactNotice(slot);onArtifacts(storageFolder)}){Text(uiLabel("Storage","Storan"),color=uiAccent())}})
    }
    previewArtifact?.let{relative->CortexArtifactPreview(relative,vm,onClose={previewArtifact=null;previewPosition=null},onExport={previewArtifact=null;previewPosition=null;onArtifacts(storageFolder)},initialPosition=previewPosition,onRelated={entry,position->previewPosition=position;previewArtifact=entry.relative})}
    val stages=if(slot==CortexSlot.OPENCODE)listOf("preflight" to uiLabel("Environment Preflight","Semakan Awal Persekitaran"),"download" to uiLabel("Download & SHA256 Verification","Muat Turun & Pengesahan SHA256"),"extract" to uiLabel("Binary Extraction","Pengekstrakan Binari"),"launcher" to uiLabel("Native Launcher Verification","Pengesahan Pelancar Native"),"receipt" to uiLabel("Installation Receipt","Rekod Pemasangan"))
        else listOf("preflight" to uiLabel("Environment Preflight","Semakan Awal Persekitaran"),"source" to uiLabel("Pinned Repository","Repositori Ditetapkan"),"environment" to uiLabel("UV & Python Environment","Persekitaran UV & Python"),"compatibility" to uiLabel("Native Child Execution","Pelaksanaan Proses Anak Native"),"dependencies" to uiLabel("Python Dependencies","Kebergantungan Python"),"products" to uiLabel("Native Core & Maintenance","Teras Native & Penyelenggaraan"),"launcher" to uiLabel("Launcher Verification","Pengesahan Pelancar"),"receipt" to uiLabel("Installation Receipt","Rekod Pemasangan"))
    val completed=stages.count{s.stages[it.first]=="completed"}
    val scroll=rememberScrollState()
    val scrollScope=rememberCoroutineScope()
    var settingsReturn by remember(slot){mutableIntStateOf(-1)}
    LaunchedEffect(showSettings){
        if(showSettings)scroll.scrollTo(0) else if(settingsReturn>=0){withFrameNanos{};scroll.scrollTo(settingsReturn.coerceAtMost(scroll.maxValue));settingsReturn=-1}
    }
    var previousMax by remember(slot){mutableIntStateOf(0)}
    LaunchedEffect(scroll.maxValue) {
        val next=scroll.maxValue
        if(next!=Int.MAX_VALUE && busy && !showSettings && !scroll.isScrollInProgress && previousMax-scroll.value<160)scroll.scrollTo(next)
        if(next!=Int.MAX_VALUE)previousMax=next
    }
    LaunchedEffect(busy,s.prompt){if(busy&&s.operation=="run"&&scroll.maxValue!=Int.MAX_VALUE)scroll.scrollTo(scroll.maxValue)}
    Column(modifier.padding(horizontal=6.dp,vertical=3.dp),verticalArrangement=Arrangement.spacedBy(4.dp)) {
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(5.dp)) {
            AksaraText(cortexEngineName(slot),Modifier.weight(1f),color=uiAccent(),size=11f,maxLines=1,overflow=TextOverflow.Ellipsis)
            // While a task runs, the Dynamic Island alone owns status, timer and Stop.
            if(health!="Online"&&!busy&&!queueRunning) Text(uiStatusLabel(health),color=AksaraSemanticColour.status(health),fontSize=11.sp)
            val settingsDescription=if(showSettings)uiLabel("Close settings","Tutup tetapan") else uiLabel("Settings","Tetapan")
            if(usable&&!busy&&!queueRunning) IconButton(onClick={if(!showSettings)settingsReturn=scroll.value;showSettings=!showSettings;settings=false;providerSetup=false;advanced=false;showLogs=false},modifier=Modifier.size(32.dp).semantics{contentDescription=settingsDescription}){AksaraIcon(if(showSettings)"close" else "settings",Modifier.size(16.dp),agentGold)}
            if(onTerminal!=null&&!showSettings)TextButton(onClick=onTerminal,contentPadding=PaddingValues(horizontal=8.dp,vertical=0.dp),modifier=Modifier.height(32.dp)){Text(uiLabel("Terminal","Terminal"),color=uiAccent(),fontSize=11.sp)}
        }
        if(busy&&s.operation!="install"){
            val live=if(s.status=="Cancelling")uiLabel("Cancelling…","Membatalkan…") else uiLabel(s.liveActivity.english,s.liveActivity.malay)
            AksaraText(live,Modifier.fillMaxWidth().aksaraMotionChange(live),color=uiTextColor(agentText),size=12f,weight=500,maxLines=1,overflow=TextOverflow.Ellipsis)
        }
    Box(Modifier.weight(1f).fillMaxWidth()){
    Column(Modifier.fillMaxSize().verticalScroll(scroll),verticalArrangement=Arrangement.spacedBy(5.dp)) content@{
        if(!controller.historyReady(slot)){Text(uiLabel("Loading agent history…","Memuatkan sejarah agent…"),color=uiTextColor(agentMuted),fontSize=11.sp);return@content}
        if(vm.status!="Ready"){
            Text(uiLabel("Initialize Ubuntu in Main Session first.","Initialize Ubuntu dalam Main Session dahulu."),color=uiTextColor(agentMuted),fontSize=12.sp);return@content
        }
        if(raw){
            Text(uiLabel("Raw Terminal is stopping. Native UI uses a headless bridge without TUI.","Raw Terminal sedang ditamatkan. Native UI menggunakan bridge headless tanpa TUI."),color=uiAccent(),fontSize=12.sp)
            AgentButton(uiLabel("Open Raw Terminal","Buka Terminal Mentah")){vm.showRaw(slot)}
            AgentButton(uiLabel("Stop Raw Terminal","Hentikan Terminal Mentah")){vm.stopRaw(slot)}
            return@content
        }
        s.pending?.let{request->
            var fullPrompt by remember(request){mutableStateOf(false)}
            AksaraGlassSurface(Modifier.fillMaxWidth().padding(vertical=4.dp),radius=22.dp,role=LiquidGlassRole.Content,border=Color.Transparent){
                Column(Modifier.fillMaxWidth().padding(14.dp),verticalArrangement=Arrangement.spacedBy(9.dp)){
                    AksaraText(when(request.operation){"install"->uiLabel("Install / Repair Agent","Pasang / Baiki Agent");"test"->uiLabel("Verify Provider Inference","Sahkan Inferens Provider");else->uiLabel("Approve Execution","Luluskan Pelaksanaan")},color=uiTextColor(agentText),size=16f,weight=600)
                    AksaraText(when(request.operation){
                        "install"->uiLabel("Install or repair the official agent and required Ubuntu dependencies. Internet and storage are required; existing profiles are preserved.","Pasang atau repair agent rasmi dan dependency Ubuntu yang diperlukan. Internet dan storage diperlukan; profil sedia ada dikekalkan.")
                        "test"->uiLabel("One real inference through the same bridge as chat, using the selected model/provider. Provider quota or charges may apply.","Satu inference sebenar melalui bridge yang sama seperti chat, dengan model/provider yang dipilih. Kuota atau caj provider mungkin digunakan.")
                        else->uiLabel("The agent can run commands and change files in Ubuntu, and sends this task to your selected provider, which may charge for it. The folder it starts in is not a sandbox. Its own permission prompts still apply.","Agent boleh menjalankan arahan dan mengubah fail dalam Ubuntu, serta menghantar tugasan ini kepada provider pilihan anda yang mungkin mengenakan caj. Folder permulaannya bukan sandbox. Permintaan kebenaran agent tetap terpakai.")
                    },color=uiTextColor(agentMuted),size=12f,line=18f)
                    if(request.prompt.isNotEmpty()){
                        SelectionContainer{AksaraText(request.prompt,color=uiTextColor(agentText),size=13f,line=20f,maxLines=if(fullPrompt)Int.MAX_VALUE else 3,overflow=TextOverflow.Ellipsis)}
                        if(request.prompt.length>140||request.prompt.count{it=='\n'}>2)AksaraText(if(fullPrompt)uiLabel("Hide full prompt","Sembunyi prompt penuh") else uiLabel("Show full prompt","Papar prompt penuh"),
                            Modifier.aksaraBouncyClick{fullPrompt=!fullPrompt}.padding(vertical=6.dp),color=uiAccent(),size=11f,weight=550)
                    }
                    if(request.issue.isNotBlank())AksaraText(request.issue,color=agentRed,size=11f)
                    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)){
                        AksaraButton(uiLabel("Cancel","Batal"),{controller.dismiss(slot)},Modifier.weight(1f),height=40.dp)
                        AksaraButton(uiLabel("Confirm","Sahkan"),{vm.confirmNative(slot)},Modifier.weight(1f),height=40.dp)
                    }
                }
            }
            return@content
        }
        if(s.operation=="install"&&(busy||s.stages.isNotEmpty()||s.status=="Failed")) {
            Text(uiLabel("Native Installation Progress","Kemajuan Pemasangan Native"),color=uiAccent(),fontFamily=FluidityTypography.heading,fontSize=14.sp)
            LinearProgressIndicator(progress={completed.toFloat()/stages.size},modifier=Modifier.fillMaxWidth(),color=uiAccent(),trackColor=AksaraUnifiedGlass.muted.copy(alpha=.22f))
            for((key,label)in stages.filterNot{it.first in setOf("compatibility","dependencies")}){
                val value=when(s.stages[key]){"completed"->if(key in setOf("launcher","receipt"))"Verified" else "Completed";"running"->if(busy)"Running" else "Interrupted";else->if(busy)"Pending" else if(s.status=="Installed")"Skipped" else "Not Run"}
                AgentLine(label,uiStatusLabel(value),AksaraSemanticColour.status(value))
            }
            Text("$completed / ${stages.size} "+uiLabel("stages","tahap"),color=uiTextColor(agentMuted),fontSize=10.sp)
        }
        if(!busy&&s.status !in setOf("Idle","Online","Completed")){
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(5.dp)){
                Text(uiStatusLabel(s.status),color=aksaraMotionColor(AksaraSemanticColour.status(s.status)),
                    fontSize=11.sp,modifier=Modifier.weight(1f).aksaraMotionEntrance(s.status),maxLines=2,overflow=TextOverflow.Ellipsis)
            }
        }
        if(s.diagnostic.isNotEmpty()){
            Text(s.diagnostic,modifier=Modifier.aksaraMotionChange(s.diagnostic),color=agentRed,fontSize=12.sp,fontWeight=FontWeight(AksaraVisualPolicy.opticalWeight(500)))
            if(!busy && s.diagnostic in setOf("Provider Authentication Failed","Model / Provider Configuration","Provider Billing / Credits")) Text(if(slot==CortexSlot.HERMES)uiLabel("Adaptive Router has no compatible provider yet. Retry after cooldown; inspect View Logs in Settings.","Adaptive Router belum mendapat provider yang serasi. Cuba semula selepas cooldown; semak View Logs dalam Settings.") else uiLabel("Check Provider Status or Configure Provider before retrying.","Semak Provider Status atau Configure Provider sebelum cuba semula."),color=uiTextColor(agentMuted),fontSize=11.sp)
            if(!busy && s.diagnostic=="Native Runtime / Dependency Failure") Text(uiLabel("Check Cortex Doctor and Repair Agent. Existing profiles are preserved.","Semak Cortex Doctor dan Repair Agent. Profil sedia ada dikekalkan."),color=uiTextColor(agentMuted),fontSize=11.sp)
        }

        if(!busy&&!queueRunning&&slot==CortexSlot.HERMES&&s.session.isNotBlank()&&(s.diagnostic.contains("Approval",true)||s.diagnostic.contains("Input required",true)||s.toolEvidence.any{it.state=="Approval / Policy Block"})){
            AgentButton(uiLabel("Review in Hermes Session","Semak dalam Sesi Hermes")){vm.resumeHermesApproval()}
        }

        if(!showSettings){
        val conversation=s.turns.withIndex().filter{it.value.workspace==s.workspace&&s.session.isNotEmpty()&&it.value.session==s.session}
        val current=conversation.lastOrNull()?.takeIf{!busy&&s.operation=="run"&&it.value.prompt==s.prompt&&it.value.answer==s.answer}
        val previous=if(current!=null)conversation.dropLast(1) else conversation
        fun menu(text:String,fromUser:Boolean,entry:IndexedValue<CortexNativeTurn>?,status:String?)=
            onMessageMenu(CortexMessageSelection(slot,text,fromUser,status,entry?.index,entry?.value))
        previous.forEach{entry->
            val turn=entry.value
            CortexAgentBubble(slot,turn.prompt,fromUser=true,onMenu={menu(it,true,entry,turn.status)})
            CortexAgentBubble(slot,turn.answer,fromUser=false,status=turn.status,onMenu={menu(it,false,entry,turn.status)})
            if(turn.answer.isEmpty()&&turn.status!="Completed")Text(uiStatusLabel(turn.status),color=uiTextColor(agentMuted),fontSize=10.sp)
        }
        if(s.prompt.isNotEmpty()&&s.operation=="run"){
            CortexAgentBubble(slot,s.prompt,fromUser=true,onMenu={menu(it,true,current,s.status)})
        }
        if(s.answer.isNotEmpty()&&s.operation in setOf("run","test")){
            CortexAgentBubble(slot,s.answer,fromUser=false,status=if(s.operation=="test")"Verification Response" else null,onMenu={menu(it,false,current,s.status)})
        }
        if(!busy)s.outcome?.let{cortexDeliverableNote(it)}?.let{AksaraText(it,color=AksaraSemanticColour.warning,size=12f,line=17f)}
        if(!busy)s.project?.let{project->
            AksaraGlassSurface(Modifier.fillMaxWidth().aksaraBouncyClick{onArtifacts(project.folder)},radius=12.dp,role=LiquidGlassRole.Row,border=Color.Transparent){
                Row(Modifier.fillMaxWidth().padding(9.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)){
                    AksaraIcon("folder",Modifier.size(20.dp),agentGold)
                    Column(Modifier.weight(1f)){
                        AksaraText(project.folder.substringAfterLast('/'),color=uiTextColor(agentText),size=12f,weight=550,maxLines=1,overflow=TextOverflow.Ellipsis)
                        AksaraText((if(project.existing)uiLabel("Existing project folder","Folder projek sedia ada") else uiLabel("New project folder","Folder projek baharu"))+" · "+
                            if(s.artifacts.isEmpty())uiLabel("no file changes seen","tiada perubahan fail dilihat") else uiLabel("${s.artifacts.size} files changed","${s.artifacts.size} fail berubah"),color=uiTextColor(agentMuted),size=10f)
                    }
                }
            }
        }
        if(!busy&&s.artifacts.isNotEmpty()){
            AksaraText(uiLabel("Task Artifacts","Artifak Tugasan")+" · "+s.artifacts.size,color=uiAccent(),size=12f,weight=550)
            s.artifacts.take(3).forEach{artifact->CortexArtifactCard(artifact){previewPosition=null;previewArtifact=artifact.entry.relative}}
            if(s.artifacts.size>3)TextButton(onClick={controller.showArtifactNotice(slot)}){Text(uiLabel("View All Artifacts","Lihat Semua Artifak"),color=uiAccent())}
        }
        if(!busy&&s.artifactPartial&&s.toolEvidence.isNotEmpty())AksaraText(uiLabel("Large folder: the file list may be incomplete. Check Storage.","Folder besar: senarai fail mungkin tidak lengkap. Semak Storan."),color=uiTextColor(agentMuted),size=10f)
        if(s.toolEvidence.isNotEmpty()){
            if(busy)CortexTaskActivity.steps(s.toolEvidence).takeLast(4).forEach{(kind,count)->
                AksaraText(uiLabel(kind.english,kind.malay)+if(count>1)" · $count" else "",color=uiTextColor(agentMuted),size=11f)
            }
            val reported=s.toolEvidence.count{it.failed}
            TextButton(onClick={showToolEvidence=!showToolEvidence}){Text(if(showToolEvidence)uiLabel("Hide Evidence","Sembunyi Bukti") else
                listOfNotNull(uiLabel("Evidence","Bukti")+" · "+s.toolEvidence.size+uiLabel(" tool calls"," panggilan alat"),reported.takeIf{it>0}?.let{"$it "+uiLabel("reported an error","melaporkan ralat")}).joinToString(" · "),color=uiAccent(),fontSize=11.sp)}
            if(showToolEvidence){
                val metrics=listOfNotNull(s.durationMs?.let(::cortexElapsedLabel),s.exit?.let{uiLabel("engine exit $it","exit engine $it")}).joinToString(" · ")
                if(metrics.isNotBlank())AksaraText(metrics,color=uiTextColor(agentMuted),size=10f)
                SelectionContainer{Column(verticalArrangement=Arrangement.spacedBy(4.dp)){s.toolEvidence.forEach{record->CortexEvidenceCard(record)}}}
            }
        }
        }
        if(s.inspection.isNotEmpty()){
            Text(when(s.inspection){
                "workspaces"->uiLabel("Workspaces","Ruang kerja")
                "history"->uiLabel("History","Sejarah")
                "models"->uiLabel("Models","Model")
                "changes"->uiLabel("Files Changed","Fail Berubah")
                "workspace-diagnostics"->uiLabel("Workspace Diagnostics","Diagnostik workspace")
                "workspace-symbols"->uiLabel("Workspace Symbols","Simbol workspace")
                "debugger-target"->uiLabel("Debugger Target Test","Ujian target debugger")
                "skill-audit"->uiLabel("Local Skill Audit","Audit Skill Tempatan")
                "artifacts"->uiLabel("Workspace Artifacts","Artifak Ruang Kerja")
                else->s.inspection.replaceFirstChar{it.uppercase()}
            },color=uiAccent(),fontFamily=FluidityTypography.heading,fontSize=14.sp)
            if(s.inspection=="workspaces"&&!busy){s.results.forEach{name->AgentButton(uiLabel("Use","Guna")+" "+name){controller.selectWorkspace(slot,name)}}}
            else if(s.inspection=="history"&&slot==CortexSlot.OPENCODE&&!busy){
                s.results.forEach{row->val id=row.substringBefore(" · ");if(id.startsWith("ses_")&&Regex("[A-Za-z0-9_.:-]{1,160}").matches(id))AgentButton(uiLabel("Resume","Sambung")+" "+row){controller.resumeSession(slot,id)}else Text(row,color=uiTextColor(agentText),fontSize=11.sp)}
            }else if(s.inspection=="models"&&slot==CortexSlot.OPENCODE&&!busy){
                s.results.forEach{row->if(Regex("[A-Za-z0-9._:@+-]+/[A-Za-z0-9._:/@+-]+").matches(row))AgentButton(uiLabel("Use","Guna")+" "+row){controller.settings(slot,s.workspace,s.mode,row,s.provider,s.session)}else Text(row,color=uiTextColor(agentText),fontSize=11.sp)}
            }else SelectionContainer{Column(verticalArrangement=Arrangement.spacedBy(3.dp)){s.results.forEach{Text(it,color=uiTextColor(agentText),fontSize=11.sp)}}}
            if(!busy)TextButton(onClick={controller.closeInspection(slot)}){Text(uiLabel("Close Details","Tutup Butiran"),color=uiAccent())}
        }
        if(queueRunning){
            Text(uiLabel("Task Queue · Running","Giliran Tugasan · Berjalan"),color=uiAccent(),fontSize=12.sp)
            queue?.let{q->Text("${q.tasks.count{it.state=="Completed"}} / ${q.tasks.size} "+uiLabel("completed","selesai"),color=uiTextColor(agentMuted),fontSize=11.sp)}
            if(!busy)AgentButton(uiLabel("Stop Queue","Henti Giliran")){controller.cancel(slot)}
            return@content
        }
        // Keep the project editor and live inspector mounted for the entire operation.
        if((showSettings&&advanced)||!usable)ProjectTools(slot,vm)
        if(busy)return@content
        if(usable && s.operation=="run" && s.prompt.isNotBlank() && s.status in setOf("Failed","Interrupted","Cancelled","Timeout or Output Limit","Unsupported or Incomplete Stream","Partial / Unverified")) {
            Text(uiLabel("Retry may repeat actions or file changes. Inspect the workspace first.","Retry boleh mengulang tindakan atau perubahan fail. Semak workspace dahulu."),color=uiTextColor(agentMuted),fontSize=10.sp)
            AgentButton(uiLabel("Retry Task","Cuba Semula Tugasan")){vm.requestNative(slot,"run",s.prompt)}
        }
        if(!usable){
            if(health=="Checking"){Text(uiLabel("Checking executable health…","Menyemak keadaan executable…"),color=uiTextColor(agentMuted),fontSize=11.sp);return@content}
            AgentButton(if(health in setOf("Degraded","Interrupted"))uiLabel("Repair & Verify Agent","Baiki & Sahkan Agent") else uiLabel("Install & Verify Agent","Pasang & Sahkan Agent")){vm.installNative(slot)}
            if(slot==CortexSlot.OPENCODE)AgentButton(uiLabel("Refresh Health","Muat Semula Status")){vm.refreshNative()}
            return@content
        }
        if(slot==CortexSlot.OPENCODE&&!showSettings&&!controller.hasNativeProvider(slot)&&health=="Setup Required"){
            Text(uiLabel("Provider setup is required once. Select a provider or sign in through the wizard.","Provider diperlukan sekali sahaja. Pilih provider atau login melalui wizard."),color=uiTextColor(agentMuted),fontSize=12.sp)
            AgentButton(uiLabel("Configure Provider","Konfigurasi Provider")){showSettings=true;providerSetup=true}
            AgentButton(uiLabel("Official Provider Wizard","Wizard Provider Rasmi")){vm.showRaw(slot,"provider")}
        }
        if(!showSettings)return@content
        if(s.logs.isNotEmpty()){
            TextButton(onClick={showLogs=!showLogs}){Text(if(showLogs)uiLabel("Hide Logs","Sembunyi Log") else uiLabel("View Logs","Lihat Log"),color=uiAccent())}
            if(showLogs){Text(uiLabel("Private diagnostic output; common credential patterns are masked, but review before sharing.","Output diagnostik peribadi; corak kelayakan biasa disamarkan, tetapi semak sebelum berkongsi."),color=uiTextColor(agentMuted),fontSize=10.sp);SelectionContainer{Text(s.logs.joinToString("\n"),color=uiTextColor(agentMuted),fontSize=10.sp)}}
        }
        val lastModel=if(slot==CortexSlot.HERMES) s.logs.asReversed().firstOrNull{it.startsWith("HERMES_AUTO_FREE provider=")||it.startsWith("HERMES_BYOK provider=")}?.substringAfter(" model=","").orEmpty() else s.model
        if(lastModel.isNotBlank())AgentLine(uiLabel("Model","Model"),lastModel)
        if(slot==CortexSlot.HERMES){
            AgentLine(uiLabel("Last operation","Operasi terakhir"),s.durationMs?.let(::cortexElapsedLabel) ?: uiLabel("Not reported","Tidak dilaporkan"))
            val reportedPython=remember(s.toolEvidence){s.toolEvidence.asReversed().firstNotNullOfOrNull{Regex("""\bPython\s+(\d+\.\d+(?:\.\d+)?)\b""").find(it.text)?.groupValues?.get(1)}}
            AgentLine(uiLabel("Python · reported","Python · dilaporkan"),reportedPython ?: uiLabel("Not reported","Tidak dilaporkan"))
            Text(uiLabel("Duration includes engine startup, routing, inference and tools; stage timings are not reported separately.","Tempoh merangkumi permulaan engine, routing, inferens dan tool; tempoh setiap tahap tidak dilaporkan berasingan."),color=uiTextColor(agentMuted),fontSize=10.sp)
        }
        HorizontalDivider(color=agentEdge)
        // Accurate engine identity lives here: the CLI that runs tasks and the route it is configured to use.
        val hermesRoute=s.logs.asReversed().firstOrNull{it.startsWith("HERMES_AUTO_FREE provider=")||it.startsWith("HERMES_BYOK provider=")}
        AgentLine(uiLabel("Engine","Engine"),cortexEngineName(slot))
        AgentLine(uiLabel("Route","Laluan"),if(slot==CortexSlot.HERMES)hermesRoute?.substringAfter("provider=")?.substringBefore(" model=")?.takeIf{it.isNotBlank()}?:uiLabel("Adaptive Router","Router Adaptif") else s.model.ifBlank{s.provider.ifBlank{uiLabel("Engine Default","Lalai Engine")}})
        AgentLine(uiLabel("Workspace","Ruang kerja"),s.workspace)
        if(s.session.isNotEmpty())Text(uiLabel("Session","Sesi")+": "+s.session,color=uiTextColor(agentMuted),fontSize=10.sp)
        if(providerSetup&&slot==CortexSlot.OPENCODE){
            val choices=CortexAgentProviders.ids(slot)
            var selected by remember(slot){mutableStateOf(s.provider.takeIf{it in choices}?:s.model.substringBefore("/").takeIf{slot==CortexSlot.OPENCODE&&it in choices}?:choices.first())}
            var model by remember(slot){mutableStateOf(s.model.takeIf{if(slot==CortexSlot.HERMES)s.provider==selected else it.startsWith(selected+"/")}?.takeIf{it.isNotBlank()}?:CortexAgentProviders.defaultModel(slot,selected))}
            var providerMenu by remember(slot){mutableStateOf(false)}
            var editModel by remember(slot){mutableStateOf(false)}
            var key by remember(slot){mutableStateOf("")}
            var error by remember{mutableStateOf(false)}
            Text(uiLabel("Native Provider · Session Only","Provider Native · Sesi Sahaja"),color=uiAccent(),fontSize=13.sp)
            Box(Modifier.fillMaxWidth()){
                AgentButton(uiLabel("Provider","Provider")+" · "+selected){providerMenu=true}
                androidx.activity.compose.BackHandler(providerMenu){providerMenu=false}
                if(providerMenu) my.aksara.nativeapp.feature.chat.AksaraGlassModal(onClose={providerMenu=false},preferredHeight=440.dp) {
                    Column(Modifier.fillMaxSize().padding(AksaraSpacing.dialogPadding),verticalArrangement=Arrangement.spacedBy(6.dp)){
                        my.aksara.nativeapp.feature.chat.AksaraDialogHeader("Provider",onBack={providerMenu=false},size=19f)
                        Column(Modifier.weight(1f).verticalScroll(rememberScrollState())){
                            if(choices.isNotEmpty())my.aksara.nativeapp.feature.chat.AksaraGlobalSelector(choices,selected,vertical=true){id->
                                if(selected!=id){selected=id;model=CortexAgentProviders.defaultModel(slot,id);key="";error=false;editModel=false}
                                providerMenu=false
                            }
                        }
                    }
                }
            }
            AgentLine(uiLabel("Model","Model"),model.ifBlank{"Engine Default"})
            TextButton(onClick={editModel=!editModel}){Text(if(editModel)uiLabel("Hide Model Override","Sembunyi Model Override") else uiLabel("Change Model (Optional)","Tukar Model (Pilihan)"),color=uiAccent(),fontSize=11.sp)}
            if(editModel){
                AgentField(uiLabel("Model ID","ID Model"),model){model=it}
                TextButton(onClick={model=CortexAgentProviders.defaultModel(slot,selected)}){Text(uiLabel("Use Default Model","Guna Model Lalai"),color=uiAccent())}
            }
            Text(uiLabel("API key","Kunci API"),color=uiTextColor(agentMuted),fontSize=11.sp)
            BasicTextField(value=key,onValueChange={key=it.take(2048)},singleLine=true,visualTransformation=PasswordVisualTransformation(),
                textStyle=AksaraTypography.style(size=12f,color=uiTextColor(agentText)),cursorBrush=SolidColor(uiAccent()),
                modifier=Modifier.fillMaxWidth().border(1.dp,agentEdge,RoundedCornerShape(10.dp)).padding(9.dp))
            AgentButton(uiLabel("Connect Provider","Sambung Provider"),key.isNotBlank()&&model.isNotBlank()){
                if(controller.setSessionCredential(slot,selected,model.trim(),key.trim())){key="";providerSetup=false}else error=true
            }
            if(error)Text(uiLabel("Check key and model ID format. OpenCode requires a provider/model prefix.","Semak format key dan model ID. OpenCode memerlukan prefix provider/model."),color=agentRed,fontSize=11.sp)
            AgentButton(uiLabel("Cancel","Batal")){key="";providerSetup=false}
        }else if(settings) {
            var workspace by remember(slot,s.workspace){mutableStateOf(s.workspace)}
            var model by remember(slot,s.model){mutableStateOf(s.model)}
            var provider by remember(slot,s.provider){mutableStateOf(s.provider)}
            var session by remember(slot,s.session){mutableStateOf(s.session)}
            var mode by remember(slot,s.mode){mutableStateOf(s.mode)}
            var error by remember{mutableStateOf(false)}
            AgentField(uiLabel("Workspace Name","Nama Ruang Kerja"),workspace){workspace=it}
            if(slot==CortexSlot.OPENCODE)my.aksara.nativeapp.feature.chat.AksaraGlobalSelector(listOf("Plan","Build"),if(mode=="plan")"Plan" else "Build"){mode=if(it=="Plan")"plan" else "build"}
            if(slot==CortexSlot.OPENCODE)AgentField(uiLabel("Model Override (Not API Key)","Model Gantian (Bukan Kunci API)"),model){model=it}
            AgentField(uiLabel("Resume Session ID","ID Sambung Sesi"),session){session=it}
            Text(uiLabel("Clear the session for a new one. Changing workspace starts a new session.","Kosongkan session untuk sesi baharu. Tukar workspace memulakan sesi baharu."),color=uiTextColor(agentMuted),fontSize=10.sp)
            AgentButton(uiLabel("Apply Settings","Guna Tetapan")){if(controller.settings(slot,workspace,mode,model,provider,session))settings=false else error=true}
            if(error)Text(uiLabel("Invalid workspace or ID/model format.","Workspace atau format ID/model tidak sah."),color=agentRed,fontSize=11.sp)
            TextButton(onClick={settings=false}){Text(uiLabel("Cancel","Batal"),color=uiAccent())}
        }else{
            if(slot==CortexSlot.OPENCODE){
                AgentLine(uiLabel("Provider","Provider"),s.provider.ifEmpty{s.model.substringBefore("/").ifBlank{"Engine Default"}})
                AgentButton(uiLabel("Configure Provider","Konfigurasi Provider")){providerSetup=true}
            }else AgentLine(uiLabel("Provider","Provider"),"Adaptive Router")
            AgentButton(uiLabel("Verify Selected Provider Inference","Sahkan Inferens Provider Dipilih")){vm.requestNative(slot,"test")}
            AgentButton(uiLabel("New Session","Sesi Baharu")){controller.resumeSession(slot,"")}
            var showWorkspaceSessions by remember(slot,s.workspace){mutableStateOf(false)}
            AgentButton(if(showWorkspaceSessions)uiLabel("Hide Workspace Sessions","Sembunyi Sesi Workspace") else uiLabel("Workspace Sessions","Sesi Workspace")){showWorkspaceSessions=!showWorkspaceSessions}
            if(showWorkspaceSessions){
                val sessions=controller.workspaceSessions(slot)
                if(sessions.isEmpty())Text(uiLabel("No locally recorded sessions for this workspace.","Tiada sesi tempatan direkodkan untuk workspace ini."),color=uiTextColor(agentMuted),fontSize=11.sp)
                sessions.forEach{turn->
                    AgentLine(turn.session,uiStatusLabel(turn.status),AksaraSemanticColour.status(turn.status))
                    Text(turn.prompt.take(100),color=uiTextColor(agentMuted),fontSize=11.sp)
                    AgentButton(uiLabel("Select Session","Pilih Sesi"),turn.session!=s.session){if(controller.resumeWorkspaceSession(slot,turn.session))showWorkspaceSessions=false}
                }
                Text(uiLabel("Local history only. Resume continues with the original engine; no task is automatically rerun.","Sejarah tempatan sahaja. Sambung menggunakan engine asal; tiada tugas dijalankan semula secara automatik."),color=uiTextColor(agentMuted),fontSize=10.sp)
            }
            AgentButton(if(showQueue)uiLabel("Hide Task Queue","Sembunyi Giliran Tugasan") else uiLabel("Task Queue","Giliran Tugasan")+(queue?.let{" · "+it.tasks.count{t->t.state=="Queued"}}?:"")){showQueue=!showQueue}
            if(showQueue){
                CortexQueuePanel(queue,controller.queueAvailable(slot),queue?.matches(s)?:true,
                    onStart={vm.startNativeQueue(slot,it)},onDiscard={controller.discardQueue(slot)})
            }
            AgentButton(if(advanced)uiLabel("Hide Advanced Settings","Sembunyi Tetapan Lanjutan") else uiLabel("Advanced Settings","Tetapan Lanjutan")){advanced=!advanced}
            if(advanced){
            AgentButton(uiLabel("Workspace, Model & Session","Ruang Kerja, Model & Sesi")){settings=true}
            AgentButton(uiLabel("Select Existing Workspace","Pilih Ruang Kerja Sedia Ada")){controller.inspect(slot,"workspaces")}
            if(slot==CortexSlot.OPENCODE)AgentButton(uiLabel("Available Models","Model Tersedia")){controller.inspect(slot,"models")}
            if(controller.hasSessionCredential(slot)){
                Text(uiLabel("Session credential supplied · inference not necessarily verified","Session credential supplied · inference belum semestinya verified"),color=uiTextColor(agentMuted),fontSize=10.sp)
                AgentButton(uiLabel("Clear Session Credential","Padam Kelayakan Sesi")){controller.clearSessionCredential(slot)}
            }
            if(slot==CortexSlot.OPENCODE)AgentButton(uiLabel("Official Provider Wizard (CLI fallback)","Wizard Provider Rasmi (CLI fallback)")){vm.showRaw(slot,"provider")}
            AgentButton(uiLabel("Provider Status","Status Provider")){controller.inspect(slot,"provider")}
            AgentButton(uiLabel("Engine Session History","Sejarah Sesi Engine")){controller.inspect(slot,"history")}
            TextButton(onClick={showControls=!showControls}){Text(if(showControls)uiLabel("Hide Agent Tools","Sembunyi Tool Agent") else uiLabel("Agent Tools & Diagnostics","Tool Agent & Diagnostik"),color=uiAccent())}
            if(showControls){
            AgentButton(uiLabel("Files Changed","Fail Berubah")){controller.inspect(slot,"changes")}
            AgentButton(uiLabel("Git Diff","Perbezaan Git")){controller.inspect(slot,"diff")}
            AgentButton(uiLabel("Workspace Skills","Skill Ruang Kerja")){controller.inspect(slot,"workspace-skills")}
            AgentButton(uiLabel("Tool Configuration Summary","Ringkasan Konfigurasi Tool")){controller.inspect(slot,"tools")}
            AgentButton(uiLabel("CLI Compatibility","Keserasian CLI")){controller.inspect(slot,"compatibility")}
            if(slot==CortexSlot.HERMES){
                AgentButton(uiLabel("Memory Explorer","Peneroka Memori")){controller.inspect(slot,"memory")}
                AgentButton(uiLabel("Local Skills","Skill Tempatan")){controller.inspect(slot,"skills")}
                AgentButton(uiLabel("Hermes Execution Policy","Polisi Pelaksanaan Hermes")){vm.showRaw(slot,"execution-policy")}
            }
            AgentButton(uiLabel("Engineering Runtime","Runtime kejuruteraan")){controller.inspect(slot,"engineering")}
            AgentButton(uiLabel("Workspace Diagnostics","Diagnostik workspace")){controller.inspect(slot,"workspace-diagnostics")}
            AgentButton(uiLabel("Workspace Symbols","Simbol workspace")){controller.inspect(slot,"workspace-symbols")}
            AgentButton(uiLabel("Debugger Target Test","Ujian target debugger")){controller.inspect(slot,"debugger-target")}
            AgentButton(uiLabel("Local Skill Audit","Audit Skill Tempatan")){controller.inspect(slot,"skill-audit")}
            AgentButton(uiLabel("Workspace Artifacts","Artifak Ruang Kerja")){controller.inspect(slot,"artifacts")}
            AgentButton(uiLabel("Open Storage Manager","Buka Pengurus Storan")){onArtifacts(storageFolder)}
            }
            if(s.turns.isNotEmpty()){
                TextButton(onClick={showHistory=!showHistory}){Text(if(showHistory)uiLabel("Hide Local Turns","Sembunyi Giliran Tempatan") else uiLabel("Local Turns","Giliran Tempatan")+" (${s.turns.size})",color=uiAccent())}
                if(showHistory)s.turns.asReversed().forEach{turn->
                    Text(listOfNotNull(turn.workspace,uiStatusLabel(turn.status),turn.durationMs?.let(::cortexElapsedLabel),turn.exitCode?.let{uiLabel("Exit","Keluar")+" "+it}).joinToString(" · "),color=uiAccent(),fontSize=11.sp)
                    Text(turn.prompt.take(500),color=uiTextColor(agentMuted),fontSize=11.sp)
                    AgentMarkdown(turn.answer.take(2000))
                }
            }
            if(clearHistory){
                Text(uiLabel("Delete only the Aksara history copy. Engine memory and official history are preserved.","Padam salinan sejarah dalam Aksara sahaja. Memori dan sejarah rasmi engine kekal."),color=uiTextColor(agentMuted),fontSize=11.sp)
                AgentButton(uiLabel("Confirm Clear Local History","Sahkan Padam Sejarah Tempatan")){controller.clearHistory(slot);clearHistory=false}
                AgentButton(uiLabel("Cancel","Batal")){clearHistory=false}
            }else AgentButton(uiLabel("Clear Local History","Padam Sejarah Tempatan")){clearHistory=true}
            if(slot==CortexSlot.OPENCODE)AgentButton(uiLabel("Refresh Health","Muat Semula Status")){vm.refreshNative()}
            }
        }
    }
    // Same control as Main Chat, floating over the conversation so it never shifts the content.
    if(!showSettings && scroll.maxValue != Int.MAX_VALUE && scroll.maxValue-scroll.value>160) AksaraButton(uiLabel("Jump to latest message","Ke mesej terkini"),{scrollScope.launch{scroll.scrollTo(scroll.maxValue)}},
        Modifier.align(Alignment.BottomEnd).padding(6.dp),size=9.5f,height=33.dp,radius=999.dp)
    }
    }
}


@Composable
private fun CortexQueuePanel(queue:CortexNativeQueue?,available:Boolean,routeMatches:Boolean,onStart:(String?)->Boolean,onDiscard:()->Unit){
    var input by remember{mutableStateOf("")}
    var error by remember{mutableStateOf(false)}
    var discard by remember{mutableStateOf(false)}
    if(!available){Text(uiLabel("Encrypted queue unavailable; existing file retained.","Giliran disulitkan tidak tersedia; fail sedia ada dikekalkan."),color=agentRed,fontSize=11.sp);return}
    if(queue==null){
        Text(uiLabel("One task per line · maximum 12","Satu tugasan setiap baris · maksimum 12"),color=uiTextColor(agentMuted),fontSize=11.sp)
        BasicTextField(value=input,onValueChange={input=it.take(192000)},textStyle=AksaraTypography.style(size=12f,color=uiTextColor(agentText)),
            cursorBrush=SolidColor(uiAccent()),modifier=Modifier.fillMaxWidth().heightIn(min=80.dp,max=180.dp)
                .border(1.dp,agentEdge,RoundedCornerShape(10.dp)).padding(8.dp))
        Text(uiLabel("Run in sequence in the current workspace and provider. API charges may apply.","Jalankan mengikut giliran dalam workspace dan provider semasa. Caj API mungkin berlaku."),color=uiTextColor(agentMuted),fontSize=11.sp)
        AgentButton(uiLabel("Start Queue","Mula Giliran"),input.isNotBlank()){if(onStart(input)){input="";error=false}else error=true}
    }else{
        Text(queue.workspace+" · "+queue.model.ifBlank{uiLabel("Engine Default","Lalai Engine")},color=uiAccent(),fontSize=11.sp)
        queue.tasks.forEachIndexed{i,t->AgentLine((i+1).toString()+". "+t.prompt.take(70),uiStatusLabel(t.state),AksaraSemanticColour.status(t.state))}
        if(!routeMatches)Text(uiLabel("Restore the original workspace, mode and model before resuming.","Pilih semula workspace, mode dan model asal sebelum menyambung."),color=agentRed,fontSize=11.sp)
        if(queue.tasks.any{it.state in setOf("Interrupted","Stopped")})Text(uiLabel("Started tasks are not replayed. Review their results first.","Tugasan yang telah bermula tidak diulang. Semak hasilnya dahulu."),color=uiTextColor(agentMuted),fontSize=11.sp)
        AgentButton(uiLabel("Continue Remaining","Sambung Baki"),routeMatches&&queue.next()>=0){error=!onStart(null)}
        if(discard){
            AgentButton(uiLabel("Confirm Discard Queue","Sahkan Buang Giliran")){onDiscard();discard=false}
            AgentButton(uiLabel("Cancel","Batal")){discard=false}
        }else AgentButton(uiLabel("Discard Queue","Buang Giliran")){discard=true}
    }
    if(error)Text(uiLabel("Queue could not start. Check task count and runtime.","Queue tidak boleh dimulakan. Semak jumlah tugasan dan runtime."),color=agentRed,fontSize=11.sp)
}

/** Visual activity only; arc uses actual completed installer stages when available. */
@Composable
private fun CortexAgentOrbit(slot:CortexSlot,busy:Boolean,health:String,progress:Float?,modifier:Modifier=Modifier) {
    val lifecycle=androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    val context=LocalContext.current
    var phase by remember { mutableFloatStateOf(0f) }
    var allowed by remember { mutableStateOf(false) }
    LaunchedEffect(lifecycle,busy) {
        if(busy&&aksaraAnimationsEnabled())lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            var sample=0
            while(true) {
                if(sample++%50==0)allowed=withContext(Dispatchers.IO){NativeResourceGovernor.allowExtraWork(context)}
                if(allowed)phase=(phase+8f)%360f
                delay(40)
            }
        }
    }
    val easedProgress=aksaraMotionProgress(progress?:0f)
    val accent=AksaraSemanticColour.status(health)
    Box(modifier,contentAlignment=Alignment.Center) {
        Canvas(Modifier.fillMaxSize()){
            val r=size.minDimension*.43f
            drawCircle(accent.copy(alpha=.18f),r,style=Stroke(1.dp.toPx()))
            drawCircle(accent.copy(alpha=.08f),r,style=Stroke(5.dp.toPx()))
            if(progress!=null)drawArc(accent,-90f,360f*easedProgress,false,Offset(center.x-r,center.y-r),Size(r*2,r*2),style=Stroke(2.dp.toPx()))
            for(angle in listOf(45f,-45f)) rotate(angle+if(busy&&allowed)phase else 0f,center){
                drawOval(accent.copy(alpha=.65f),Offset(center.x-r,center.y-r*.48f),Size(r*2,r*.96f),style=Stroke(1.dp.toPx()))
                drawCircle(accent,2.dp.toPx(),Offset(center.x+r,center.y))
            }
        }
        AksaraIcon(slot.icon,Modifier.size(25.dp),agentGold)
    }
}

// This chooser never changes the main composer, its provider or its queue.
@Composable
private fun ProjectTools(slot:CortexSlot,vm:CortexPreviewViewModel){
    val controller=vm.nativeAgents
    val busy=controller.isBusy(slot)
    var shellMode by remember(slot){mutableStateOf(false)}
    var targets by remember(slot){mutableStateOf(emptyList<CortexProject>())}
    var selected by remember(slot){mutableStateOf<CortexProject?>(null)}
    var status by remember(slot){mutableStateOf("")}
    var session by remember(slot){mutableStateOf("")}
    var prompt by remember(slot){mutableStateOf("")}
    var confirm by remember(slot){mutableStateOf(false)}
    val unavailable=uiLabel("Operation unverified. Check the profile and connection before retrying.","Operasi belum disahkan. Semak profil dan sambungan sebelum mencuba lagi.")
    val empty=uiLabel("No entries","Tiada entri")
    val newSession=uiLabel("New session","Sesi baharu")
    val tools=uiLabel("Tool calls","Panggilan alat")
    val done=uiLabel("Completed","Selesai")
    fun result(rows:List<String>)=if(rows.isEmpty())empty else rows.joinToString("\n").take(12000)
    fun select(target:CortexProject?){
        selected=target;shellMode=false;status="";session="";prompt="";confirm=false
    }
    AgentButton(uiLabel("Local and SSH Projects","Projek Tempatan dan SSH"),!busy){
        select(null)
        targets=emptyList()
        if(!controller.inspect(slot,"project-list"){rows->
            targets=rows.mapNotNull{line->runCatching{
                val row=org.json.JSONObject(line)
                CortexProject(row.getString("name"),row.getString("revision"),row.getString("label"),row.getString("kind")=="ssh")
            }.getOrNull()}
            if(targets.isEmpty())status=if(rows.isEmpty())"aksara-workspace --help" else unavailable
        })status=unavailable
    }
    if(selected==null)targets.forEach{target->AgentButton(target.label,!busy){select(target)}}
    selected?.let{target->
        val request=CortexProjectRequest(target)
        Text(target.label,color=uiAccent(),fontSize=12.sp)
        Text(uiLabel("Only the controls below use this project. The main composer stays local. SSH requires key access or an active aksara-workspace connect session.","Hanya kawalan di bawah menggunakan projek ini. Komposer utama kekal tempatan. SSH memerlukan kunci atau sesi aksara-workspace connect aktif."),color=uiTextColor(agentMuted),fontSize=11.sp)
        AgentButton(uiLabel("Project Terminal","Terminal Projek"),!busy){vm.launchAgent(slot,"shell",project=target)}
        if(target.remote)AgentButton("SFTP · "+target.name,!busy){vm.launchAgent(slot,"sftp",project=target)}
        AgentButton(uiLabel("Interactive Agent","Agent Interaktif")+" · "+slot.label+" · "+target.name,!busy){
            vm.launchAgent(slot,"agent",project=target)
        }
        CortexProjectFiles(slot,vm,target)
        AgentButton(if(shellMode)uiLabel("Switch to Agent","Tukar ke Agent") else uiLabel("Switch to Shell Command","Tukar ke Arahan Shell"),!busy){
            shellMode=!shellMode;prompt="";confirm=false
        }
        if(!shellMode)AgentButton(uiLabel("Select Last Project Session","Pilih Sesi Projek Terakhir"),!busy){
            if(!controller.inspect(slot,"project-last",project=request){rows->
                val saved=rows.singleOrNull()?.takeIf{it.matches(Regex("[A-Za-z0-9_.:-]{1,160}"))}
                if(saved==null)status=if(rows.isEmpty())empty else unavailable
                else{session=saved;confirm=false;status=""}
            })status=unavailable
        }
        if(!shellMode&&session.isNotEmpty())AgentButton(newSession+" · "+session,!busy){session="";confirm=false}
        AgentField(if(shellMode)"Bash" else slot.label+" · "+uiLabel("Project task","Tugas projek"),prompt,16000){prompt=it;confirm=false}
        if(!confirm)AgentButton(uiLabel("Review Project Task","Semak Tugas Projek"),!busy&&prompt.isNotBlank()){confirm=true}
        else{
            Text(target.label+" · "+if(shellMode)"Bash" else slot.label+" · "+session.ifBlank{newSession},color=uiAccent(),fontSize=12.sp)
            if(shellMode)Text(uiLabel("Run this command on the selected machine with your account permissions. Keep secrets out of commands and output.","Jalankan arahan ini pada mesin terpilih dengan izin akaun anda. Elakkan rahsia dalam arahan dan output."),color=uiTextColor(agentMuted),fontSize=11.sp)
            else Text(uiLabel("Send this prompt to the selected machine. Its CLI may send project data to its provider, charge for usage, run tools and edit files using its own permissions. SSH tasks require the managed Cortex agent launcher on the host.","Hantar prompt ini ke mesin terpilih. CLI boleh menghantar data projek kepada penyedia, mengenakan caj, menjalankan alat dan mengedit fail mengikut izinnya. Tugas SSH memerlukan pelancar agent Cortex terurus pada hos."),color=uiTextColor(agentMuted),fontSize=11.sp)
            AgentButton(uiLabel("Send and Run","Hantar dan Jalankan"),!busy){
                confirm=false;status=""
                if(shellMode){
                    if(!controller.inspect(slot,"project-shell",project=request.copy(prompt=prompt)){status=result(it)})status=unavailable
                }else if(!controller.inspect(slot,"project-turn",project=request.copy(prompt=prompt,session=session,progress={event,n->status=event+" · "+tools+" "+n})){rows->
                    val event=CortexNativeAgentEngine.projectResult(rows,session)
                    if(event!=null){
                        session=event.optString("session")
                        status=done+" · "+tools+" "+event.optInt("tools")+"\n"+event.optString("answer")
                    }else status=unavailable
                })status=unavailable
            }
            AgentButton(uiLabel("Cancel","Batal")){confirm=false}
        }
    }
    if(status.isNotBlank())SelectionContainer{Text(status,color=uiTextColor(agentText),fontSize=12.sp)}
}

@Composable
internal fun CortexProjectFiles(slot:CortexSlot,vm:CortexPreviewViewModel,target:CortexProject){
    val controller=vm.nativeAgents
    val busy=controller.isBusy(slot)
    val request=CortexProjectRequest(target)
    var buffer by remember(slot,target.revision){mutableStateOf<CortexProjectBuffer?>(null)}
    var files by remember(slot,target.revision){mutableStateOf(emptyList<String>())}
    var path by remember(slot,target.revision){mutableStateOf("")}
    var status by remember(slot,target.revision){mutableStateOf("")}
    var showWorkloads by remember(slot,target.revision){mutableStateOf(false)}
    val unavailable=uiLabel("Operation unverified. Check the profile and connection before retrying.","Operasi belum disahkan. Semak profil dan sambungan sebelum mencuba lagi.")
    val empty=uiLabel("No entries","Tiada entri")
    fun result(rows:List<String>)=if(rows.isEmpty())empty else rows.joinToString("\n").take(12000)
    AgentButton(uiLabel("Browse Source","Semak Sumber"),!busy){
        if(!controller.inspect(slot,"project-files",project=request){rows->
            files=rows.filter{CortexArtifacts.sourceSuffix(it)!=null}
            status=if(files.isEmpty())result(rows) else ""
        })status=unavailable
    }
    if(files.isNotEmpty())Column(Modifier.heightIn(max=180.dp).verticalScroll(rememberScrollState())){
        files.forEach{entry->AgentButton(entry,!busy){path=entry;files=emptyList()}}
    }
    AgentField(uiLabel("Project file","Fail projek"),path){path=it}
    fun openSource(relative:String,position:Pair<Int,Int>?=null){
        val open=request.copy(path=relative)
        if(!controller.inspect(slot,"project-read",project=open){rows->
            val data=rows.singleOrNull()?.takeIf{it.startsWith("source:")}
            val source=data?.let{runCatching{String(java.util.Base64.getDecoder().decode(it.removePrefix("source:")),Charsets.UTF_8)}.getOrNull()}
            val offset=if(position==null)0 else source?.let{CortexArtifacts.sourceOffset(it,position.first,position.second)}
            if(source==null||offset==null)status=unavailable
            else{status="";path=relative;buffer=CortexProjectBuffer(open,slot,source,offset)}
        })status=unavailable
    }
    AgentButton(uiLabel("Open Source Editor","Buka Editor Sumber"),!busy&&CortexArtifacts.sourceSuffix(path)!=null){
        openSource(path)
    }
    listOf("changes" to uiLabel("Git Status","Status Git"),"diff" to uiLabel("Git Diff","Perbezaan Git")).forEach{(kind,label)->
        AgentButton(label,!busy){if(!controller.inspect(slot,kind,project=request){status=result(it)})status=unavailable}
    }
    AgentButton(uiLabel("Workspace Skills","Skill Ruang Kerja"),!busy){
        if(!controller.inspect(slot,"project-skills",project=request){status=result(it)})status=unavailable
    }
    AgentButton("Verify Toolchain",!busy){showWorkloads=!showWorkloads}
    if(showWorkloads){
        CortexNativeAgentEngine.projectWorkloads.forEach{tool->
            AgentButton(tool,!busy){
                status=""
                if(!controller.inspect(slot,"project-verify",project=request.copy(path=tool)){status=result(it)})status=unavailable
            }
        }
    }
    buffer?.let{open->
        key(open){
            CortexArtifactPreview(open.request.path,vm,onClose={buffer=null},onExport={},buffer=open,
                onDefinition={file,line,column->openSource(file,line to column)})
        }
    }
    if(status.isNotBlank())SelectionContainer{Text(status,color=uiTextColor(agentText),fontSize=12.sp)}
}

@Composable
internal fun CortexSharedAgentApproval(slot:CortexSlot,controller:CortexNativeAgentController){
    val s=controller.state(slot)
    s.approval?.let{approval->
        // Compact consent: who asks, the exact command, and one row of decisions. Nothing is approved without a
        // tap; "Always" appears only when the agent itself offers a rule, and its scope is stated in one line.
        my.aksara.nativeapp.core.design.AksaraGlassAlertDialog(onDismissRequest={},
            title={Text(cortexEngineName(slot)+" · "+uiLabel("Run this command?","Jalankan arahan ini?"),color=uiAccent(),fontSize=15.sp,maxLines=1,overflow=TextOverflow.Ellipsis)},
            text={
                Column(Modifier.heightIn(max=280.dp).verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(6.dp)){
                    controller.projectApprovalLabel(slot)?.let{Text(it,color=uiTextColor(agentMuted),fontSize=11.sp,maxLines=1,overflow=TextOverflow.Ellipsis)}
                    if(approval.description.isNotBlank())Text(approval.description,color=uiTextColor(agentText),fontSize=12.sp,maxLines=2,overflow=TextOverflow.Ellipsis)
                    SelectionContainer{Text(approval.command,color=uiTextColor(agentText),fontSize=12.sp,lineHeight=17.sp,fontFamily=FluidityTypography.mono,
                        modifier=Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(AksaraUnifiedGlass.muted.copy(alpha=.14f)).padding(horizontal=8.dp,vertical=6.dp))}
                    if(s.approvalSending)Text(uiLabel("Sending decision…","Menghantar keputusan…"),color=uiTextColor(agentMuted),fontSize=11.sp)
                    else if(approval.alwaysAllowed)Text(uiLabel("Always also allows matching future commands.","Sentiasa turut membenarkan arahan sepadan pada masa depan."),color=uiTextColor(agentMuted),fontSize=11.sp)
                    if(s.diagnostic.isNotBlank())Text(s.diagnostic,color=agentRed,fontSize=11.sp,maxLines=2,overflow=TextOverflow.Ellipsis)
                }
            },
            confirmButton={Row(horizontalArrangement=Arrangement.spacedBy(2.dp),verticalAlignment=Alignment.CenterVertically){
                TextButton(enabled=!s.approvalSending,onClick={controller.respondApproval(slot,approval.nonce,"once")},contentPadding=PaddingValues(horizontal=8.dp)){Text(uiLabel("Allow Once","Benarkan Sekali"),color=uiAccent(),fontWeight=FontWeight(AksaraVisualPolicy.opticalWeight(600)))}
                if(approval.alwaysAllowed)TextButton(enabled=!s.approvalSending,onClick={controller.respondApproval(slot,approval.nonce,"always")},contentPadding=PaddingValues(horizontal=8.dp)){Text(uiLabel("Always","Sentiasa"),color=uiAccent())}
            }},
            dismissButton={TextButton(enabled=!s.approvalSending,onClick={controller.respondApproval(slot,approval.nonce,"deny")},contentPadding=PaddingValues(horizontal=8.dp)){Text(uiLabel("Deny","Tolak"),color=agentRed)}})
    }
}
