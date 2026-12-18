package my.aksara.nativeapp.feature.chat

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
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

/** Narrow, explicit intent aliases. Never execute code, remote actions or cloud memory by inference. */
internal object LiveExecutionIntent {
    private fun clean(q:String)=q.trim().trimEnd('?','!','.')
    private val diagnosticActions=setOf("analisis","audit","periksa","semak","check","inspect","diagnose","diagnosis")
    private val diagnosticLead=setOf("tolong","cuba","please")
    private val diagnosticQualifiers=setOf("keadaan","status","kesihatan","semasa","sekarang","current","health","my")
    private val diagnosticTail=diagnosticQualifiers+setOf("aku","saya","ini","this","now")
    private val diagnosticConnectors=setOf("dan","and","serta")
    private val diagnosticTargets=mapOf(
        "peranti" to "status peranti", "telefon" to "status peranti", "sistem" to "status peranti",
        "phone" to "status peranti", "device" to "status peranti", "android" to "status peranti",
        "linux" to "status linux", "kali" to "status linux", "alpine" to "status linux",
        "ubuntu" to "status linux", "cortex" to "status linux"
    )

    /** Every clause must request an existing read-only diagnostic, or leave the turn to chat. */
    fun agentObjective(q:String):String? {
        val text=clean(q).lowercase(java.util.Locale.ROOT)
        fun parse(input:String):String? {
            val words=input.replace(",", " dan ").replace(":", " ").split(' ', '\t', '\r', '\n').filter(String::isNotBlank)
            var index=0
            fun peek()=words.getOrNull(index)
            fun consume(value:String)=if(peek()==value){index++;true}else false
            fun directive():Boolean {
                while(peek() in diagnosticLead)index++
                when(peek()){
                    "boleh","bolehkah","can","could"->{index++;if(!consume("kau"))consume("you")}
                }
                if(peek() !in diagnosticActions)return false
                index++
                if(words.getOrNull(index)=="secara"&&words.getOrNull(index+1)=="mendalam")index+=2
                return true
            }
            if(!directive())return null
            val targets=linkedSetOf<String>()
            while(true){
                while(peek() in diagnosticQualifiers)index++
                targets.add(diagnosticTargets[peek()?:return null]?:return null)
                index++
                while(peek() in diagnosticTail)index++
                if(index==words.size)return targets.joinToString(" dan ")
                if(peek() !in diagnosticConnectors)return null
                while(peek() in diagnosticConnectors)index++
                val nextClause=index
                if(!directive())index=nextClause
            }
        }
        return parse(text)?:if('\n' in text)parse(text.lineSequence().map(String::trim).filter(String::isNotEmpty).joinToString(" dan ")) else null
    }
    fun nativeQuestion(q:String):String {
        val text=clean(q)
        if(text.length>500 || text.contains('\n'))return q
        StudioIntent.prompt(q)?.let{return "jana imej: "+it}
        if(Regex("^(?:tolong )?(?:semak|senaraikan|tunjukkan) (?:semua )?(?:compiler|kompiler) (?:dalam )?(?:linux|kali|alpine)(?: aku)?$",RegexOption.IGNORE_CASE).matches(text))return "compiler linux"
        if(Regex("^(?:tolong )?(?:semak|senaraikan|tunjukkan) (?:semua )?pakej (?:dalam )?(?:linux|kali|alpine)(?: aku)?$",RegexOption.IGNORE_CASE).matches(text))return "senarai semua pakej linux"
        if(Regex("^(?:tolong )?(?:semak|tunjukkan|senaraikan) (?:status )?(?:workspace|fail workspace)(?: aku)?$",RegexOption.IGNORE_CASE).matches(text))return "senaraikan fail workspace"
        if(Regex("^(?:tolong )?(?:semak|tunjukkan) (?:sejarah|status|imej terakhir) studio(?: aku)?$",RegexOption.IGNORE_CASE).matches(text))return "status studio"
        return q
    }
    fun memoryQuestion(q:String):String {
        val text=clean(q)
        if(text.length>300 || text.contains('\n'))return q
        val match=Regex("^(?:tolong )?(?:ingat semula|ingat balik|cari dalam ingatan) (?:tentang |mengenai )?(.+)$",RegexOption.IGNORE_CASE).matchEntire(text)?:return q
        return "ingat sesi lama: "+match.groupValues[1]
    }
}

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

internal fun liveExecutionTools(tools:Map<String,String>):List<Map.Entry<String,String>> =
    tools.entries.filter{(_,status)->status.isNotBlank()&&status!="idle"}.sortedBy{(_,status)->
        when(status){"running","processing"->0;"failed","error","unavailable","partial"->1;"queued","waiting"->2;else->3}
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

/** Current request only. No percentages, simulated provider events or cross-request bus leakage. */
@Composable internal fun LiveExecutionCard(state:ChatState,onStop:(()->Unit)?=null,clockNow:()->Long={AksaraMonotonicClock.nowMillis()}){
    if(!state.busy)return
    val english=uiLabel("en","ms")=="en"
    val elapsed=workspaceElapsedTimer(state.operationStartedElapsedMs,state.busy,clockNow)
    val mode=state.nativeTrace?.mode?.takeIf{it in thinkingModeIds}?:state.mode.takeIf{it in thinkingModeIds}
    val tools=liveExecutionTools(state.executionTools)
    Column(Modifier.fillMaxWidth().padding(vertical=4.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)){
            AksaraIcon("activity",Modifier.size(19.dp),AksaraUnifiedGlass.primary)
            Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(2.dp)){
                AksaraText(chatOperationStatus(state,english),size=14f,weight=650,line=19f,
                    color=uiExternalStatusTextColor(AksaraUnifiedGlass.primary))
                mode?.let{AksaraText(thinkingModeLabel(it),size=11.5f,weight=500,line=16f,
                    color=uiExternalStatusTextColor(AksaraUnifiedGlass.secondary))}
            }
            elapsed?.let{AksaraText(it,Modifier.semantics{testTag="live-execution-timer"},size=12f,weight=550,
                maxLines=1,softWrap=false,tabularNums=true,color=uiExternalStatusTextColor(AksaraUnifiedGlass.secondary))}
            if(onStop!=null) WorkspaceStopControl(onStop)
        }
        if(tools.isNotEmpty()){
            HorizontalDivider(color=AksaraUnifiedGlass.secondary.copy(alpha=.16f))
        }
        tools.forEach{(id,status)->
            key(id){
                val mcp=liveMcpPresentation(id,state.executionToolNames[id],english)
                val presentation=if(mcp!=null)mcp else {
                    val label=when(id){
                        "autonomous.project.plan"->"Workspace · dependency plan"
                        "autonomous.project.bundle"->"Workspace · verify & export"
                        "autonomous.research"->"Workspace · research evidence"
                        "autonomous.team.plan"->"Hermes · team planning"
                        "autonomous.team.review"->"Hermes · project review"
                        "autonomous.team.repair"->"OpenCode · project repair"
                        "autonomous.plan"->uiLabel("Autonomous · planning","Autonomous · perancangan")
                        "autonomous.content"->uiLabel("Autonomous · content","Autonomous · kandungan")
                        "autonomous.hermes"->"Hermes Agent · headless"
                        "autonomous.opencode"->"OpenCode · headless"
                        "autonomous.export"->uiLabel("Artifact · build and verify","Artifact · bina dan sahkan fail")
                        "autonomous.recover"->uiLabel("Autonomous · render recovery","Autonomous · pemulihan render")
                        "autonomous.task"->uiLabel("Autonomous · task result","Autonomous · hasil tugasan")
                        "autonomous.python"->"Linux · Python Runtime"
                        "autonomous.scene"->uiLabel("Autonomous · visual planning","Autonomous · rancang visual")
                        "autonomous.prepare"->uiLabel("Autonomous · scene preparation","Autonomous · sediakan scene")
                        "autonomous.render"->"Linux · FFmpeg rendering"
                        "autonomous.verify"->uiLabel("Autonomous · verify MP4","Autonomous · sahkan MP4")
                        "linux.inventory"->uiLabel("Linux · inventory","Kali Linux · inventori")
                        "linux.probe"->uiLabel("Linux · binary diagnostics","Linux · diagnostik binari")
                        "native_web_read"->uiLabel("Read web page","Baca laman web")
                        "native_web_crawl"->uiLabel("Crawl web pages","Teroka halaman web")
                        "google_search"->"Google Search Grounding"
                        "tavily_search"->"Tavily Search"
                        "tavily_extract"->uiLabel("Tavily · read page","Tavily · baca laman")
                        "brave_search"->"Brave Search"
                        "browser_search"->"Groq Browser Search"
                        "url_context"->"Gemini URL Context"
                        "code_execution"->"Gemini Code Execution"
                        "code_interpreter"->"Groq Code Interpreter"
                        "native_calculator"->"Native Calculator"
                        "native_function_calculator"->"Native Function Calling"
                        "gateway_function_calculator"->"Gateway Function Calling"
                        "consented_image_fallback"->uiLabel("Vision · consented fallback","Vision · fallback dengan izin")
                        "workers_ai_rerank"->"Workers AI · reranking"
                        "nvidia_public_embeddings"->"NVIDIA · public embeddings"
                        "deep_research"->"Deep Research"
                        "research.synthesis"->uiLabel("Research synthesis","Sintesis kajian")
                        "system.monitor"->"System Monitor"
                        "today.weather"->uiLabel("Weather","Cuaca")
                        "today.prayer"->uiLabel("Prayer times","Waktu solat")
                        "today.github"->"GitHub · commit"
                        "studio.generate"->uiLabel("Studio · image generation","Studio · penjanaan imej")
                        "provider.health"->uiLabel("Adaptive AI · provider health","Adaptive AI · kesihatan provider")
                        "explorer.list"->uiLabel("Explorer · inventory","Explorer · inventori")
                        "system.registry"->uiLabel("System registry","Registry sistem")
                        else->if(id.startsWith("autonomous.project.step."))"Workspace · "+id.substringAfterLast('.') else if(id.startsWith("research.angle."))uiLabel("Research angle ","Sudut kajian ")+id.substringAfterLast('.') else friendlyExecutionName(id)
                    }
                    val parts=label.split(" · ",limit=2)
                    LiveToolPresentation(parts[0],parts.getOrNull(1),if(id.startsWith("skill"))"skills" else "activity")
                }
                liveExecutionStatusLabel(status,english)?.let{LiveExecutionDetailRow(presentation,it,status)}
            }
        }
    }
}

/** Last detail in both expanded surfaces, even when other workspace operations are present. */
@Composable internal fun LiveExecutionDreamingRow(state:ChatState){
    val english=uiLabel("en","ms")=="en"
    val dreaming=liveDreamingStatus(state,english)?:return
    Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(6.dp)){
        if(liveExecutionTools(state.executionTools).isEmpty()){
            HorizontalDivider(color=AksaraUnifiedGlass.secondary.copy(alpha=.16f))
        }
        LiveExecutionDetailRow(LiveToolPresentation("Dreaming Memory",icon="dreaming-memory"),dreaming,state.dreamingExecutionStatus.orEmpty())
    }
}

/** Vote for the latest completed cloud response only, using the existing local metadata store. */
@Composable internal fun LiveExecutionFeedback(state:ChatState){
    val trace=state.nativeTrace?:return
    if(state.busy||trace.outcome!="done"||trace.requestId.isBlank()||trace.model.isBlank()||trace.provider !in ProviderConnectionStatus.expected)return
    val context=LocalContext.current
    val feedback=remember(context){NativeQualityFeedback(context)}
    var selected by remember(trace.requestId){mutableStateOf(feedback.rows().firstOrNull{it.id==trace.requestId.take(64)}?.good)}
    AksaraGlobalSelector(listOf("Berguna","Perlu baiki"),when(selected){true->"Berguna";false->"Perlu baiki";null->""}){choice->
        selected=feedback.record(trace,choice=="Berguna").firstOrNull{it.id==trace.requestId.take(64)}?.good
    }
}
