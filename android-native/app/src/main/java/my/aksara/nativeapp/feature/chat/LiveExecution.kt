package my.aksara.nativeapp.feature.chat

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import my.aksara.nativeapp.core.design.*

/** Narrow, explicit intent aliases. Never execute code, remote actions or cloud memory by inference. */
internal object LiveExecutionIntent {
    private fun clean(q:String)=q.trim().trimEnd('?','!','.')
    fun agentObjective(q:String):String? {
        val text=clean(q)
        if(text.length>300 || text.contains('\n'))return null
        val match=Regex("^(?:tolong )?(?:analisis|audit|periksa secara mendalam) (?:keadaan |status )?(peranti|telefon|sistem|linux|kali|alpine)(?: aku)?(?: dan (?:status )?(linux|kali|alpine|peranti|telefon)(?: aku)?)?$",RegexOption.IGNORE_CASE).matchEntire(text)?:return null
        fun tool(value:String)=if(value.lowercase() in setOf("linux","kali","alpine"))"status linux" else "status peranti"
        return listOf(match.groupValues[1],match.groupValues[2]).filter{it.isNotBlank()}.map(::tool).distinct().joinToString(" dan ")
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

/** Current request only. No percentages, simulated provider events or cross-request bus leakage. */
@Composable internal fun LiveExecutionCard(state:ChatState){
    if(!state.busy)return
    AksaraGlassSurface(Modifier.fillMaxWidth().padding(bottom=7.dp),radius=15.dp){
        Column(Modifier.fillMaxWidth().padding(12.dp),verticalArrangement=Arrangement.spacedBy(6.dp)){
            Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)){
                AksaraIcon("activity",Modifier.size(18.dp),AksaraColors.gold)
                Column(Modifier.weight(1f)){
                    AksaraText("AKSARA · LIVE EXECUTION",size=11f,weight=650,color=AksaraColors.gold)
                    AksaraText(ChatResponseLifecycle.label(state.responsePhase).ifBlank{"Memproses permintaan"},size=11f,line=16f)
                }
                AksaraText("●",size=12f,color=AksaraColors.gold)
            }
            state.nativeTrace?.let{trace->AksaraText("Strategi: "+trace.reasoning+" · Effort: "+trace.effort+" · "+trace.mode,size=10f,color=AksaraColors.muted)}
            state.executionTools.entries.sortedBy{(_,status)->when(status){"running"->0;"unavailable","partial"->1;"queued"->2;else->3}}.take(12).forEach{(id,status)->
                val label=when(id){
                    "autonomous.project.plan"->"Workspace · dependency plan"
                    "autonomous.project.bundle"->"Workspace · verify & export"
                    "autonomous.research"->"Workspace · research evidence"
                    "autonomous.team.plan"->"Hermes · team planning"
                    "autonomous.team.review"->"Hermes · project review"
                    "autonomous.team.repair"->"OpenCode · project repair"
                    "autonomous.plan"->"Autonomous · perancangan"
                    "autonomous.content"->"Autonomous · kandungan"
                    "autonomous.hermes"->"Hermes Agent · headless"
                    "autonomous.opencode"->"OpenCode · headless"
                    "autonomous.export"->"Artifact · bina dan sahkan fail"
                    "autonomous.recover"->"Autonomous · pemulihan render"
                    "autonomous.task"->"Autonomous · hasil tugasan"
                    "autonomous.python"->"Kali Linux · Python Runtime"
                    "autonomous.scene"->"Autonomous · rancang visual"
                    "autonomous.prepare"->"Autonomous · sediakan scene"
                    "autonomous.render"->"Kali Linux · render FFmpeg"
                    "autonomous.verify"->"Autonomous · sahkan MP4"
                    "linux.inventory"->"Kali Linux · inventori"
                    "linux.probe"->"Linux · diagnostik binari"
                    "native_web_read"->"Baca laman web"
                    "native_web_crawl"->"Teroka halaman web"
                    "google_search"->"Google Search Grounding"
                    "tavily_search"->"Tavily Search"
                    "tavily_extract"->"Tavily · baca laman"
                    "brave_search"->"Brave Search"
                    "browser_search"->"Groq Browser Search"
                    "url_context"->"Gemini URL Context"
                    "code_execution"->"Gemini Code Execution"
                    "code_interpreter"->"Groq Code Interpreter"
                    "native_calculator"->"Native Calculator"
                    "native_function_calculator"->"Native Function Calling"
                    "gateway_function_calculator"->"Gateway Function Calling"
                    "consented_image_fallback"->"Vision · fallback dengan izin"
                    "workers_ai_rerank"->"Workers AI · reranking"
                    "nvidia_public_embeddings"->"NVIDIA · public embeddings"
                    "deep_research"->"Deep Research"
                    "research.synthesis"->"Sintesis kajian"
                    "system.monitor"->"System Monitor"
                    "today.weather"->"Cuaca"
                    "today.prayer"->"Waktu solat"
                    "today.github"->"GitHub · commit"
                    "studio.generate"->"Studio · penjanaan imej"
                    "provider.health"->"Adaptive AI · kesihatan provider"
                    "explorer.list"->"Explorer · inventori"
                    "system.registry"->"Registry sistem"
                    else->if(id.startsWith("autonomous.project.step."))"Workspace · "+id.substringAfterLast('.') else if(id.startsWith("research.angle."))"Sudut kajian "+id.substringAfterLast('.') else id
                }
                val mark=when(status){"running"->"●";"returned"->"✓";"partial"->"~";"unavailable"->"!";"cancelled"->"×";else->"○"}
                val detail=when(status){"running"->"Berjalan";"returned"->"Hasil diterima";"partial"->"Separa / lapuk";"unavailable"->"Tidak tersedia";"cancelled"->"Dihentikan";else->"Menunggu"}
                Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(7.dp)){
                    AksaraText(mark,size=12f,color=if(status=="running")AksaraColors.gold else AksaraColors.muted)
                    AksaraText(label,Modifier.weight(1f),size=10.5f,line=14f)
                    AksaraText(detail,size=9f,color=AksaraColors.muted)
                }
            }
        }
    }
}

/** Vote for the latest completed cloud response only, using the existing local metadata store. */
@Composable internal fun LiveExecutionFeedback(state:ChatState){
    val trace=state.nativeTrace?:return
    if(state.busy||trace.outcome!="done"||trace.requestId.isBlank()||trace.model.isBlank()||trace.provider !in ProviderConnectionStatus.expected)return
    val context=LocalContext.current
    val feedback=remember(context){NativeQualityFeedback(context)}
    var selected by remember(trace.requestId){mutableStateOf(feedback.rows().firstOrNull{it.id==trace.requestId.take(64)}?.good)}
    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(6.dp)){
        AksaraButton(if(selected==true)"✓ Berguna" else "Berguna",{selected=feedback.record(trace,true).firstOrNull{it.id==trace.requestId.take(64)}?.good},Modifier.weight(1f),height=30.dp,size=9.5f)
        AksaraButton(if(selected==false)"✓ Perlu baiki" else "Perlu baiki",{selected=feedback.record(trace,false).firstOrNull{it.id==trace.requestId.take(64)}?.good},Modifier.weight(1f),height=30.dp,size=9.5f)
    }
}
