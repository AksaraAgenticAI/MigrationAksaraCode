package my.aksara.nativeapp.feature.chat

import androidx.compose.animation.core.*
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalContext
import my.aksara.nativeapp.core.linux.AksaraLinuxRuntime
import my.aksara.nativeapp.core.linux.CortexAgentRuntime
import my.aksara.nativeapp.BuildConfig
import my.aksara.nativeapp.R
import java.io.File
import my.aksara.nativeapp.core.design.*
import java.text.DateFormat
import java.util.Date

/** Compact fixed provider cards; no swipe scrolling and no fake HTTP success. */
@Composable internal fun ProviderHealthContent(
    state:ChatState,onRefresh:()->Unit,modifier:Modifier=Modifier,
    expandedId:String,onExpandedChange:(String)->Unit,onOpenLinux:(String)->Unit
){
    val context=LocalContext.current
    val agentNames=listOf("OpenCode","Hermes Agent")
    var installedAgents by remember(context){mutableStateOf(emptySet<String>())}
    var opencodeEvidence by remember(context){mutableStateOf("Checking")}
    var hermesEvidence by remember(context){mutableStateOf("Checking")}
    var hermesPhase by remember(context){mutableStateOf("")}
    LaunchedEffect(context,expandedId){
        if(expandedId!="opencode")return@LaunchedEffect
        while(true){
            val health=kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO){
                if(BuildConfig.CORTEX_PREVIEW){
                    mapOf(
                        "opencode" to runCatching{CortexAgentRuntime.health(context,"opencode")}.getOrDefault("Unknown"),
                        "hermes" to runCatching{CortexAgentRuntime.health(context,"hermes")}.getOrDefault("Unknown")
                    )
                }else{
                    runCatching{
                        val root=AksaraLinuxRuntime.rootfs(context)
                        if(!AksaraLinuxRuntime.installed(context)) mapOf("opencode" to "Not Installed","hermes" to "Not Installed")
                        else{
                            val stateDir=File(root,"root/.local/state/aksara-agents")
                            val opencode=File(root,"usr/local/bin/opencode").isFile||File(root,"root/.local/bin/opencode").isFile
                            val hermes= listOf("root/.local/bin/hermes","usr/local/bin/hermes").any{relative->val launcher=File(root,relative);launcher.isFile||java.nio.file.Files.isSymbolicLink(launcher.toPath())}
                            val codeState=when{File(stateDir,"install-pending-opencode").isFile->"Interrupted";opencode->"Installed";else->"Not Installed"}
                            val hermesState=when{
                                File(stateDir,"install-pending-hermes").isFile->"Interrupted"
                                !hermes->"Not Installed"
                                File(stateDir,"setup-pending-hermes").isFile||!File(root,"root/.hermes/config.yaml").isFile->"Setup Required"
                                File(stateDir,"ready-hermes").isFile->"Verified"
                                else->"Installed"
                            }
                            mapOf("opencode" to codeState,"hermes" to hermesState)
                        }
                    }.getOrDefault(mapOf("opencode" to "Unknown","hermes" to "Unknown"))
                }
            }
            opencodeEvidence=health["opencode"]?: "Unknown"
            hermesEvidence=health["hermes"]?: "Unknown"
            installedAgents=health.filterValues{it in setOf("Installed","Verified","Setup Required","Degraded")}.keys
            hermesPhase=kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO){
                runCatching{
                    val stateDir=if(BuildConfig.CORTEX_PREVIEW) File(CortexAgentRuntime.home(context),".local/state/aksara-agents")
                        else File(AksaraLinuxRuntime.rootfs(context),"root/.local/state/aksara-agents")
                    val file=File(stateDir,"hermes-phase")
                    if(file.isFile&&file.length() in 1L..256L)file.readText().trim().take(100) else ""
                }.getOrDefault("")
            }
            kotlinx.coroutines.delay(5000)
        }
    }
    val liveSessions by my.aksara.nativeapp.core.linux.LinuxMonitorSnapshot.sessions.collectAsState()
    val snapshot=state.providerHealth
    val backend=state.providers.firstOrNull{it.first=="backend"}?.second
    fun normalizedStatus(id:String):String {
        val detail=snapshot?.providers?.firstOrNull{it.id==id}
        return detail?.let{ProviderConnectionStatus.state(it.status,it.http?:0,it.reason)}
            ?:state.providers.firstOrNull{it.first==id}?.second?:"Unverified"
    }
    fun label(id:String)=snapshot?.providers?.firstOrNull{it.id==id}?.name?:when(id){
        "gemini"->"Google Gemini";"groq"->"Groq";"workers_ai"->"Cloudflare Workers AI";else->ProviderIdentity.of(id)?.name?:id
    }
    Column(modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(5.dp)){
        Spacer(Modifier.height(2.dp))
        if(expandedId.isBlank()){
            // Presentation order only: keep backend/provider identity and routing order untouched.
            val providerDisplayOrder=ProviderConnectionStatus.expected.toMutableList().apply {
                val crow=indexOf("crowllm")
                val kilo=indexOf("kilo")
                if(crow>=0 && kilo>=0) { val current=this[crow]; this[crow]=this[kilo]; this[kilo]=current }
            }
            providerDisplayOrder.chunked(2).forEach{pair->
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(5.dp)){
                    pair.forEach{id->
                        val normalized=normalizedStatus(id)
                        AksaraGlassSurface(Modifier.weight(1f).height(47.dp).aksaraBouncyClick{onExpandedChange(id)},radius=16.dp,blur=0.dp,role=LiquidGlassRole.Row,border=Color.Transparent){
                            Row(Modifier.fillMaxSize().padding(horizontal=7.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(5.dp)){
                                AdaptiveProviderGlyph(id, normalized, state.providerRefreshing, state.lastProvider, state.busy, Modifier.size(15.dp))
                                Column(Modifier.weight(1f)){
                                    AksaraText(label(id),size=10.5f,line=13f,weight=650)
                                    AksaraText(providerHealthLabel(id,normalized),size=9f,line=12f,color=aksaraMotionColor(ProviderStatusPalette.color(normalized)))
                                }
                            }
                        }
                    }
                }
            }
            AksaraGlassSurface(Modifier.fillMaxWidth().height(47.dp).aksaraBouncyClick{onExpandedChange("opencode")},radius=16.dp,blur=0.dp,role=LiquidGlassRole.Row,border=Color.Transparent){
                Row(Modifier.fillMaxSize().padding(horizontal=9.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(7.dp)){
                    AksaraIcon("terminal",Modifier.size(18.dp),AksaraColors.gold)
                    Column(Modifier.weight(1f)){
                        AksaraText("Agentic AI",size=11.5f,line=15f,weight=650)
                    }
                }
            }
        }else if(expandedId=="opencode"){
            AksaraGlassSurface(Modifier.fillMaxWidth(),radius=12.dp){
                Column(Modifier.fillMaxWidth().padding(10.dp),verticalArrangement=Arrangement.spacedBy(6.dp)){
                    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
                        AksaraText(if(BuildConfig.CORTEX_PREVIEW)"CORTEX · AGENT RUNTIME" else "KALI · AGENT RUNTIME",Modifier.weight(1f),size=10f,weight=650,color=AksaraColors.gold)
                        AksaraText("${installedAgents.size}/2 Installed",size=11f,weight=650,color=if(installedAgents.size==2)ProviderStatusPalette.online else ProviderStatusPalette.ready)
                    }
                    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(4.dp)){
                        agentNames.forEach{name->
                            Box(Modifier.weight(1f).height(4.dp).background(if(name in installedAgents)ProviderStatusPalette.online else AksaraColors.muted.copy(alpha=.25f),androidx.compose.foundation.shape.RoundedCornerShape(2.dp)))
                        }
                    }
                }
            }
            agentNames.forEach{name->
                val id=if(name=="OpenCode")"opencode" else "hermes"
                val active=liveSessions.any{it.name==name && it.running && !it.ended}
                val features=if(id=="opencode")listOf("Code generation","Debugging","Repository analysis","Terminal execution") else listOf("Persistent memory","Skill learning","Adaptive reasoning","Tool execution")
                val accent=AksaraColors.gold
                val evidence=if(id=="hermes")hermesEvidence else opencodeEvidence
                val pulse=if(active&&aksaraMotionAllowed()){
                    val transition=rememberInfiniteTransition(label="agent-pulse")
                    val opacity by transition.animateFloat(initialValue=.55f,targetValue=1f,animationSpec=infiniteRepeatable(tween(420),RepeatMode.Reverse),label="agent-icon")
                    opacity
                }else 1f
                AksaraGlassSurface(Modifier.fillMaxWidth(),radius=16.dp,blur=8.dp){
                    Column(Modifier.fillMaxWidth().background(accent.copy(alpha=.055f)).padding(9.dp),verticalArrangement=Arrangement.spacedBy(5.dp)){
                        Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(9.dp)){
                            Box(Modifier.size(36.dp).background(accent.copy(alpha=.12f+.13f*pulse),androidx.compose.foundation.shape.RoundedCornerShape(11.dp)).border(1.5.dp,accent.copy(alpha=.85f*pulse),androidx.compose.foundation.shape.RoundedCornerShape(11.dp)),contentAlignment=Alignment.Center){
                                androidx.compose.foundation.Image(
                                    painter=androidx.compose.ui.res.painterResource(if(id=="opencode")R.drawable.opencode_official_mark else R.drawable.aksara_hermes_agent),
                                    contentDescription=null,
                                    modifier=Modifier.size(24.dp),
                                    contentScale=androidx.compose.ui.layout.ContentScale.Fit
                                )
                            }
                            Column(Modifier.weight(1f)){
                                AksaraText(name,size=15f,line=19f,weight=700,color=accent)
                                AksaraText(if(id=="opencode")"Agentic Software Engineering" else "Adaptive Agentic Intelligence",size=10f,line=13f,color=AksaraColors.muted)
                            }
                            AksaraText(if(active)"Session active" else when(evidence){"Checking"->"Checking…";"Not Installed"->"Not installed";"Interrupted"->"Install interrupted";"Degraded"->"Installed · Degraded";"Setup Required"->"Setup required";"Installed"->"Installed";"Verified"->"Verified";"Installed (last inference passed)"->"Verified";else->"Status unavailable"},size=9f,color=if(active||evidence in setOf("Installed","Verified","Installed (last inference passed)"))ProviderStatusPalette.online else accent)
                        }
                        features.chunked(2).forEach{pair->
                            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(5.dp)){
                                pair.forEach{feature->
                                    Row(Modifier.weight(1f),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(4.dp)){
                                        Box(Modifier.size(4.dp).background(accent,androidx.compose.foundation.shape.CircleShape))
                                        AksaraText(feature,size=10f,line=13f)
                                    }
                                }
                            }
                        }
                        if(id=="hermes"&&hermesEvidence=="Install pending"&&hermesPhase.isNotBlank()) AksaraText(when(hermesPhase){"Installing: python-deps"->"Installing Python dependencies";"Installing: venv"->"Preparing Python environment";"Installing: products"->"Installing Hermes runtime";"Installing: config"->"Preparing configuration";else->hermesPhase},size=9f,line=12f,color=accent)
                        AksaraButton(if(active)"Open "+name else "Launch "+name,{
                            onOpenLinux(id)
                        },Modifier.fillMaxWidth(),height=34.dp,radius=10.dp,size=11f,enabled=evidence !in setOf("Checking","Unknown"))
                    }
                }
            }
        }else{
            val detail=snapshot?.providers?.firstOrNull{it.id==expandedId}
            val normalized=normalizedStatus(expandedId)
            Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)){
                ProviderBrandIcon(expandedId,Modifier.size(19.dp),AksaraColors.gold)
                AksaraText(label(expandedId),Modifier.weight(1f),size=13f,weight=650)
                AksaraText(providerHealthLabel(expandedId,normalized),size=10f,color=aksaraMotionColor(ProviderStatusPalette.color(normalized)))
            }
            AksaraGlassSurface(Modifier.fillMaxWidth(),radius=12.dp){
                Column(Modifier.fillMaxWidth().padding(9.dp),verticalArrangement=Arrangement.spacedBy(3.dp)){
                    AksaraText(healthSummary(detail,normalized),size=12f,line=16f,weight=650,color=aksaraMotionColor(ProviderStatusPalette.color(normalized)))
                    if(!detail?.model.isNullOrBlank()) AksaraText(detail!!.model,size=10f,line=14f)
                    val reason=detail?.reason.orEmpty()
                    AksaraText(when(reason){"native_gateway_configured"->"Dikonfigurasi · belum diuji";"synthetic_inference_verified"->"Ujian inferens berjaya";"model_metadata_verified"->"Sambungan API disahkan · inferens belum diuji";"metadata_rate_limit"->"Had API metadata Google";"recent_reply"->"Inferens sebenar berjaya";"cooldown"->"Cooldown provider";"not_configured"->"Belum dikonfigurasi";else->healthReason(reason).ifBlank{backend?:"Belum disahkan"}},size=10f,line=14f,color=AksaraColors.muted)
                    if(snapshot?.probeStatus=="restricted_or_rate_limited") AksaraText("Ujian langsung dihadkan oleh gateway.",size=9f,line=12f,color=AksaraColors.muted)
                    detail?.connectionProbe?.let{probe->
                        AksaraText("Probe: "+(probe.http?.let{"HTTP $it"}?:healthReason(probe.reason))+(probe.latencyMs?.let{" · $it ms"}.orEmpty()),size=9f,line=12f,color=AksaraColors.muted)
                    }
                    detail?.lastInference?.let{inference->
                        AksaraText("Inferens terakhir: "+(inference.http?.let{"HTTP $it"}?:"Tiada respons HTTP"),size=9f,line=12f,color=AksaraColors.muted)
                    }
                    detail?.retryAfterSeconds?.takeIf{it>0}?.let{
                        AksaraText("Semak semula dalam $it s",size=9f,line=12f,color=AksaraColors.muted)
                    }
                    if(expandedId=="gemini"&&detail!=null&&detail.slots.isNotEmpty()){
                        AksaraText("Slot Gemini · "+detail.slots.joinToString("  |  "){it.slot.toString()+": "+(it.http?.let{code->"HTTP $code"}?:healthLabel(it.status))},size=9f,line=13f,color=AksaraColors.muted)
                    }
                    if(expandedId=="openrouter"&&(snapshot?.catalogTotal?:0)>0) AksaraText("Katalog: "+snapshot!!.catalogTotal+" model disenaraikan",size=9f,line=13f,color=AksaraColors.muted)
                    snapshot?.potential?.firstOrNull{it.id==expandedId}?.let{group->
                        group.catalogCount?.let{AksaraText("Model metadata: $it",size=9f,line=12f,color=AksaraColors.muted)}
                        AksaraText("CAPABILITY · "+group.features.count{it.verified}+" verified · "+group.features.count{it.configured}+" configured",size=10f,weight=650,color=AksaraColors.gold)
                        group.features.chunked(2).forEach{pair->
                            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(5.dp)){
                                pair.forEach{feature->
                                    Column(Modifier.weight(1f)){
                                        AksaraText(capabilityLabel(feature.id),size=10f,line=13f)
                                        AksaraText(when{feature.verified->"Verified";feature.configured->"Configured";feature.supported->"Available / not enabled";else->"Unsupported"},size=8.5f,line=11f,color=if(feature.verified)ProviderStatusPalette.online else if(feature.configured)AksaraColors.gold else AksaraColors.muted)
                                        if(feature.execution=="shared_gateway_function")AksaraText("Gateway tool",size=8f,line=10f,color=AksaraColors.muted)
                                        if(feature.execution=="zero_price_model_conditional")AksaraText("Free model · conditional",size=8f,line=10f,color=AksaraColors.muted)
                                        if(feature.execution=="gateway_json_validation")AksaraText("Gateway validation",size=8f,line=10f,color=AksaraColors.muted)
                                    }
                                }
                                if(pair.size==1)Spacer(Modifier.weight(1f))
                            }
                        }
                    }

                }
            }
        }
        // Refresh belongs to the overview; detail cards are read-only and content-sized.
        if(expandedId.isBlank()) AksaraButton(if(state.providerRefreshing)"Refreshing…" else "Refresh",onRefresh,Modifier.fillMaxWidth(),height=36.dp,radius=12.dp,enabled=!state.providerRefreshing)
    }
}
internal fun capabilityLabel(id:String):String=when(id){
    "textToSpeech"->"Text-to-Speech";"imageToImage"->"Image-to-Image";"inpainting"->"Inpainting";"speechToText"->"Speech-to-Text";"imageGeneration"->"Image Generation";"chat"->"Chat";"reasoning"->"Reasoning";"urlContext"->"URL Context";"googleSearch"->"Google Search";"codeExecution"->"Code Execution";"structuredOutput"->"Structured Output";"multimodal"->"Vision / Media";"embeddings"->"Embeddings";"functionCalling"->"Function Calling";"browserSearch"->"Browser Search";"rerank"->"Reranking";"webFetch"->"Web Fetch";"paidSearch"->"Paid Search";"nativeRead"->"Native Web Read";"nativeCrawl"->"Native Crawl";"calculator"->"Calculator";"tavily"->"Tavily";"brave"->"Brave";"workersRest"->"Workers REST";else->id
}
private fun providerHealthLabel(id:String,value:String):String {
    val status=healthLabel(value)
    return if(id=="ai_horde") "$status for Image Generation" else status
}
private fun healthLabel(value:String):String=when(value.lowercase()){
    "online","connected"->"Online"
    "ready"->"Ready"
    "rate limited"->"Rate Limited"
    "offline","off","unavailable"->"Unavailable"
    "misconfigured"->"Misconfigured"
    "auth error"->"Auth Error"
    "cooldown"->"Cooldown"
    "timeout"->"Timeout"
    "degraded"->"Degraded"
    else->"Unverified"
}

private fun healthReason(reason:String):String=when(reason){
    "probe_timeout"->"Had masa probe dicapai"
    "probe_not_attempted"->"Probe belum dijalankan"
    "probe_inconclusive"->"Inferens probe belum disahkan"
    "probe_transport_or_no_output","probe_timeout_or_transport"->"Sambungan atau output tidak disahkan"
    "probe_upstream_unavailable"->"Provider menerima permintaan tetapi gateway upstream gagal"
    "probe_empty_output"->"Provider tidak memulangkan teks jawapan"
    "probe_transport_error"->"Sambungan ke endpoint provider gagal"
    "metadata_inconclusive"->"Metadata belum disahkan"
    "probe_rate_limit","rate_limit"->"Had permintaan provider"
    "recent_inference_failure"->"Inferens sebenar terakhir gagal"
    "probe_auth_rejected"->"API key ditolak (401)"
    "probe_access_denied"->"Akses model atau akaun ditolak (403)"
    "probe_rejected","metadata_rejected"->"Permintaan pemeriksaan ditolak"
    else->reason
}
private fun healthSummary(detail:ProviderHealthDetail?,status:String):String {
    val evidence=listOfNotNull(detail?.http?.let{"HTTP $it"},detail?.latencyMs?.takeIf{detail?.http!=null}?.let{"$it ms"}).joinToString(" · ")
    if(evidence.isNotBlank())return evidence
    return when(status.lowercase()){
        "ready"->"Dikonfigurasi · belum diuji"
        "timeout"->"Probe tamat masa"
        "cooldown"->"Cooldown · semakan ditangguh"
        "unverified"->"Probe belum disahkan"
        else->"HTTP belum disahkan"
    }
}
