package my.aksara.nativeapp.feature.chat

import androidx.compose.animation.core.*
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.material3.HorizontalDivider
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTag
import kotlinx.coroutines.delay
import my.aksara.nativeapp.core.mcp.McpConnectorCatalog
import my.aksara.nativeapp.core.mcp.McpPublicCatalog
import my.aksara.nativeapp.core.design.*

/** Shared clock anchor and display format for Dynamic Island and Live Execution. */
internal fun workspaceElapsedText(started:Long?,now:Long):String? {
    val began=started?.takeIf{it>0}?:return null
    val seconds=(now-began).coerceAtLeast(0L)/1000L
    val hours=seconds/3600L
    return if(hours>0) "%d:%02d:%02d".format(hours,seconds/60%60,seconds%60)
        else "%02d:%02d".format(seconds/60,seconds%60)
}

@Composable internal fun workspaceElapsedTimer(started:Long?,active:Boolean,clockNow:()->Long={AksaraMonotonicClock.nowMillis()}):String? {
    val clock by rememberUpdatedState(clockNow)
    var now by remember(started){mutableLongStateOf(clockNow())}
    LaunchedEffect(started,active){
        val began=started?.takeIf{it>0}?:return@LaunchedEffect
        while(active){
            now=clock()
            delay(1000L-(now-began).coerceAtLeast(0L)%1000L)
        }
    }
    return workspaceElapsedText(started,now)
}

internal fun liveExecutionStatusLabel(status:String,english:Boolean):String? {
    fun label(en:String,ms:String)=if(english)en else ms
    return when(status){
        "", "idle"->null
        "queued","waiting"->label("Waiting","Menunggu")
        "running","processing"->label("Running","Berjalan")
        "returned"->label("Result received","Hasil diterima")
        "completed","done"->label("Completed","Selesai")
        "partial"->label("Partial / stale","Separa / lapuk")
        "unavailable"->label("Unavailable","Tidak tersedia")
        "failed","error"->label("Failed","Gagal")
        "cancelled"->label("Cancelled","Dihentikan")
        "deferred"->label("Deferred","Ditangguhkan")
        "unverified"->label("Unverified","Belum disahkan")
        else->label("Status unavailable","Status tidak tersedia")
    }
}

internal fun liveDreamingStatus(state:ChatState,english:Boolean):String? {
    if(!state.busy||!state.memoryEnabled)return null
    val status=state.dreamingExecutionStatus?:return null
    return if(status=="running")if(english)"Processing" else "Memproses" else liveExecutionStatusLabel(status,english)
}

private fun friendlyExecutionName(value:String,sentenceCase:Boolean=false):String =
    value.split('.','_','-').filter{it.isNotBlank()}.mapIndexed{index,part->
        when(part.lowercase()){
            "mcp","api","url","ssh","sftp","pdf","mp4","gpu","cpu","ram","sdk","json","html"->part.uppercase()
            else->if(!sentenceCase||index==0)part.replaceFirstChar{it.uppercase()} else part
        }
    }.joinToString(" ")

internal data class LiveToolPresentation(val title:String,val subtitle:String?=null,val icon:String="activity")

/** Names are request-owned registration metadata or pinned catalogue identities, never tool arguments. */
internal fun liveMcpPresentation(id:String,identity:Pair<String,String>?,english:Boolean):LiveToolPresentation? {
    fun label(en:String,ms:String)=if(english)en else ms
    if(!id.startsWith("mcp."))return null
    when(id){
        "mcp.scope"->return LiveToolPresentation("MCP",label("Preparing tools","Menyediakan alat"),"network")
        "mcp.discovery"->return LiveToolPresentation("MCP",label("Discovering tools","Mencari alat"),"network")
        "mcp.disclosure"->return LiveToolPresentation("MCP",label("Connector data approval","Kelulusan data Connector"),"network")
    }
    val rest=id.removePrefix("mcp.")
    val server=rest.substringBefore('.')
    val tool=identity?.second?:rest.substringAfter('.', "")
    val name=identity?.first?.takeIf{it.isNotBlank()}?:McpPublicCatalog.find(server)?.name
        ?:McpConnectorCatalog.find(server)?.name?: "MCP"
    val action=when(tool){
        "web_search_exa"->label("Web search","Carian web")
        "web_fetch_exa"->label("Read web page","Baca laman web")
        "get_code_context_exa"->label("Find code context","Cari konteks kod")
        "resolve-library-id"->label("Find library","Cari pustaka")
        "query-docs"->label("Read documentation","Baca dokumentasi")
        else->friendlyExecutionName(tool.ifBlank{rest},sentenceCase=true).ifBlank{label("Tool execution","Pelaksanaan alat")}
    }
    return LiveToolPresentation(name,action,if(tool=="web_search_exa")"search" else "network")
}

@Composable private fun LiveExecutionDetailRow(presentation:LiveToolPresentation,detail:String,rawStatus:String){
    Row(Modifier.fillMaxWidth().padding(vertical=2.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)){
        AksaraIcon(presentation.icon,Modifier.size(17.dp),AksaraUnifiedGlass.primary)
        Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(1.dp)){
            AksaraText(presentation.title,size=12.5f,weight=550,color=uiExternalStatusTextColor(AksaraUnifiedGlass.primary))
            presentation.subtitle?.takeIf{it.isNotBlank()}?.let{AksaraText(it,size=11f,line=15f,color=uiExternalStatusTextColor(AksaraUnifiedGlass.secondary))}
        }
        AksaraText(detail,size=11f,weight=500,color=uiExternalStatusTextColor(AksaraSemanticColour.status(rawStatus)),
            textAlign=androidx.compose.ui.text.style.TextAlign.End)
    }
}

/** Names of the native, web and Cortex tools a request can run. */
internal fun liveToolPresentation(id:String,identity:Pair<String,String>?,english:Boolean):LiveToolPresentation {
    fun label(en:String,ms:String)=if(english)en else ms
    liveMcpPresentation(id,identity,english)?.let{return it}
    val name=when(id){
        "autonomous.project.plan"->"Workspace · dependency plan"
        "autonomous.project.bundle"->"Workspace · verify & export"
        "autonomous.research"->"Workspace · research evidence"
        "autonomous.plan"->label("Autonomous · planning","Autonomous · perancangan")
        "autonomous.content"->label("Autonomous · content","Autonomous · kandungan")
        "autonomous.approval"->"Your approval"
        "autonomous.opencode"->"Cortex · headless"
        "autonomous.export"->label("Artifact · build and verify","Artifact · bina dan sahkan fail")
        "autonomous.recover"->label("Autonomous · render recovery","Autonomous · pemulihan render")
        "autonomous.task"->label("Autonomous · task result","Autonomous · hasil tugasan")
        "autonomous.scene"->label("Autonomous · visual planning","Autonomous · rancang visual")
        "autonomous.prepare"->label("Autonomous · scene preparation","Autonomous · sediakan scene")
        "autonomous.render"->"Linux · FFmpeg rendering"
        "autonomous.verify"->label("Autonomous · verify MP4","Autonomous · sahkan MP4")
        "linux.inventory"->label("Linux · inventory","Linux · inventori")
        "linux.probe"->label("Linux · binary diagnostics","Linux · diagnostik binari")
        "native_web_read","web.read"->label("Read web page","Baca laman web")
        "native_web_crawl"->label("Crawl web pages","Teroka halaman web")
        "google_search"->"Google Search Grounding"
        "tavily_search"->"Tavily Search"
        "tavily_extract"->label("Tavily · read page","Tavily · baca laman")
        "brave_search"->"Brave Search"
        "browser_search"->"Groq Browser Search"
        "url_context"->"Gemini URL Context"
        "code_execution"->"Gemini Code Execution"
        "code_interpreter"->"Groq Code Interpreter"
        "native_calculator"->"Native Calculator"
        "native_function_calculator"->"Native Function Calling"
        "gateway_function_calculator"->"Gateway Function Calling"
        "consented_image_fallback"->label("Vision · consented fallback","Vision · fallback dengan izin")
        "workers_ai_rerank"->"Workers AI · reranking"
        "nvidia_public_embeddings"->"NVIDIA · public embeddings"
        "deep_research"->"Deep Research"
        "research.synthesis"->label("Research synthesis","Sintesis kajian")
        "system.monitor"->"System Monitor"
        "media.control","media.play"->label("Music and video","Muzik dan video")
        "explore.open"->label("Open an app","Buka aplikasi")
        "explore.save"->label("Save to an app","Simpan ke aplikasi")
        "explore.read","explore.read.public"->label("Read an app","Baca aplikasi")
        "today.weather"->label("Weather","Cuaca")
        "today.prayer"->label("Prayer times","Waktu solat")
        "today.github"->"GitHub · commit"
        "studio.generate"->label("Studio · image generation","Studio · penjanaan imej")
        "provider.health"->label("Adaptive AI · provider health","Adaptive AI · kesihatan provider")
        "explorer.list"->label("Explorer · inventory","Explorer · inventori")
        "system.registry"->label("System registry","Registry sistem")
        else->if(id.startsWith("autonomous.project.step."))"Workspace · "+id.substringAfterLast('.') else if(id.startsWith("research.angle."))label("Research angle ","Sudut kajian ")+id.substringAfterLast('.') else friendlyExecutionName(id)
    }
    val parts=name.split(" · ",limit=2)
    return LiveToolPresentation(parts[0],parts.getOrNull(1),if(id.startsWith("skill"))"skills" else "activity")
}

/** The stage or tool as it was always named: this is where the technical wording lives now. */
internal fun executionStepLabel(step:ExecutionStep,english:Boolean):String =
    if(step.tool)liveToolPresentation(step.key,step.name,english).let{listOfNotNull(it.title,it.subtitle).joinToString(" · ")}
    else ChatResponseLifecycle.label(step.key,english).trimEnd('.').ifBlank{if(english)"Processing request" else "Memproses permintaan"}

/** Measured time, to a tenth while it is short enough for that to matter. */
internal fun executionStepDuration(ms:Long):String = when{
    ms<10_000L->"%.1f s".format(java.util.Locale.ROOT,ms/1000.0)
    ms<60_000L->"${ms/1000L} s"
    else->workspaceElapsedText(1L,ms+1L).orEmpty()
}

/** Only what a dot cannot say by itself. */
internal fun executionStepNote(outcome:StepOutcome,english:Boolean):String? {
    fun label(en:String,ms:String)=if(english)en else ms
    return when(outcome){
        StepOutcome.FAILED->label("Failed","Gagal")
        StepOutcome.TIMED_OUT->label("Timed out","Tamat masa")
        StepOutcome.STOPPED->label("Stopped","Dihentikan")
        StepOutcome.PARTIAL->label("Partial","Separa")
        StepOutcome.WAITING->label("Waiting","Menunggu")
        StepOutcome.RUNNING,StepOutcome.DONE->null
    }
}

@Composable private fun ExecutionStepDot(outcome:StepOutcome){
    val color=when(outcome){
        StepOutcome.DONE->AksaraSemanticColour.done
        StepOutcome.FAILED,StepOutcome.TIMED_OUT->AksaraSemanticColour.failure
        StepOutcome.RUNNING->AksaraUnifiedGlass.primary
        StepOutcome.STOPPED,StepOutcome.PARTIAL,StepOutcome.WAITING->AksaraUnifiedGlass.secondary.copy(alpha=.5f)
    }
    val pulse:State<Float> =if(outcome==StepOutcome.RUNNING&&aksaraMotionAllowed())
        rememberInfiniteTransition(label="step").animateFloat(1f,.3f,infiniteRepeatable(tween(700),RepeatMode.Reverse),label="running step")
        else remember{mutableFloatStateOf(1f)}
    androidx.compose.foundation.Canvas(Modifier.size(8.dp)){drawCircle(color.copy(alpha=color.alpha*pulse.value))}
}

/** Every stage of the running answer so far, with its measured time. No percentages and no simulated provider events. */
@Composable internal fun ExecutionStepList(steps:List<ExecutionStep>,active:Boolean,clockNow:()->Long={AksaraMonotonicClock.nowMillis()}){
    val english=uiLabel("en","ms")=="en"
    val clock by rememberUpdatedState(clockNow)
    val running=active&&steps.any{it.outcome.open}
    var now by remember{mutableLongStateOf(clockNow())}
    LaunchedEffect(running,steps.size){while(running){now=clock();delay(200L)}}
    ExecutionSteps.visible(steps).forEachIndexed{index,step->
        key(step.key,step.startedAtMs,index){
            val note=executionStepNote(step.outcome,english)
            Row(Modifier.fillMaxWidth().semantics(mergeDescendants=true){testTag="execution-step"},verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)){
                ExecutionStepDot(step.outcome)
                AksaraText(executionStepLabel(step,english),Modifier.weight(1f),size=12.5f,weight=500,line=17f,color=uiExternalStatusTextColor(AksaraUnifiedGlass.primary))
                note?.let{AksaraText(it,size=11.5f,weight=550,maxLines=1,color=uiExternalStatusTextColor(AksaraUnifiedGlass.primary))}
                if(step.outcome!=StepOutcome.WAITING)AksaraText(executionStepDuration(step.durationMs(now.coerceAtLeast(step.startedAtMs))),size=11.5f,maxLines=1,softWrap=false,tabularNums=true,color=uiExternalStatusTextColor(AksaraUnifiedGlass.secondary))
            }
        }
    }
}

/** The running answer inside the expanded island. The word, time and Stop are already in the island's own row. */
@Composable internal fun LiveExecutionCard(state:ChatState,clockNow:()->Long={AksaraMonotonicClock.nowMillis()}){
    if(!state.busy)return
    val mode=state.nativeTrace?.mode?.takeIf{it in thinkingModeIds}?:state.mode.takeIf{it in thinkingModeIds}
    Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(8.dp)){
        mode?.let{AksaraText(thinkingModeLabel(it),size=11.5f,weight=500,line=16f,color=uiExternalStatusTextColor(AksaraUnifiedGlass.secondary))}
        ExecutionStepList(state.executionSteps,active=true,clockNow=clockNow)
    }
}

/** Last detail of the expanded island, even when other workspace operations are present. */
@Composable internal fun LiveExecutionDreamingRow(state:ChatState){
    val english=uiLabel("en","ms")=="en"
    val dreaming=liveDreamingStatus(state,english)?:return
    Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(6.dp)){
        HorizontalDivider(color=AksaraUnifiedGlass.secondary.copy(alpha=.16f))
        LiveExecutionDetailRow(LiveToolPresentation("Dreaming Memory",icon="dreaming-memory"),dreaming,state.dreamingExecutionStatus.orEmpty())
    }
}

