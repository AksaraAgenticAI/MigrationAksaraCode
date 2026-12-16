package my.aksara.nativeapp.feature.chat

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

/** Compact fixed provider cards; no swipe scrolling and no fake HTTP success. */
@Composable internal fun ProviderHealthContent(
    state:ChatState,onRefresh:()->Unit,modifier:Modifier=Modifier,
    expandedId:String,onExpandedChange:(String)->Unit,showRefresh:Boolean=true,showAgentic:Boolean=true
){
    val context=LocalContext.current
    val agentNames=listOf("Hermes Agent","OpenCode")
    val (opencodeEvidence,hermesEvidence)=rememberAgentHealth(expandedId=="opencode")
    val agenticReadyCount=listOf(opencodeEvidence,hermesEvidence).count{it in setOf("Installed","Verified","Installed (last inference passed)")}
    val agenticStatus=when {
        agenticReadyCount==2 -> "Installed · 2/2"
        agenticReadyCount==1 -> "Partially Ready · 1/2"
        opencodeEvidence=="Checking" || hermesEvidence=="Checking" -> "Not checked"
        opencodeEvidence=="Interrupted" || hermesEvidence=="Interrupted" -> "Install interrupted"
        opencodeEvidence=="Setup Required" || hermesEvidence=="Setup Required" -> "Setup required"
        opencodeEvidence=="Not Installed" && hermesEvidence=="Not Installed" -> "Not installed"
        else -> "Status unavailable"
    }
    val agenticStatusColor=AksaraSemanticColour.status(when{agenticReadyCount==2->"Installed";agenticReadyCount==1->"Partial";else->agenticStatus})
    val snapshot=state.providerHealth
    val vault=remember(context){my.aksara.nativeapp.core.network.PersonalProviderVault(context)}
    var credentialRevisions by remember{mutableStateOf<Map<String,String>?>(null)}
    var credentialChange by remember{mutableStateOf(0)}
    LaunchedEffect(vault,snapshot,expandedId,credentialChange){
        credentialRevisions=try{kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO){vault.adaptiveRevisions()}}
            catch(e:kotlinx.coroutines.CancellationException){throw e}
            catch(_:Exception){null}
    }
    fun currentDetail(id:String)=snapshot?.providers?.firstOrNull{it.id==id}?.takeIf{
        credentialRevisions!=null&&it.credentialRevision==(credentialRevisions?.get(id)?:"default")
    }
    val backend=state.providers.firstOrNull{it.first=="backend"}?.second
    fun normalizedStatus(id:String):String {
        val detail=currentDetail(id)
        return detail?.let{ProviderConnectionStatus.state(it.status,it.http?:0,it.reason)}
            ?:"Unverified"
    }
    fun label(id:String)=ProviderIdentity.of(id)?.name?:id
    Column(modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(5.dp)){
        Spacer(Modifier.height(2.dp))
        if(expandedId.isBlank()){
            // Visual order is independent of adaptive routing.
            val providerDisplayOrder=ProviderConnectionStatus.expected
            providerDisplayOrder.forEach { id ->
                ProviderOverviewCard(id,label(id),normalizedStatus(id),state,Modifier.fillMaxWidth(),onClick={onExpandedChange(id)})
            }
            if(showAgentic) Row(Modifier.fillMaxWidth().heightIn(min=44.dp).aksaraBouncyClick{onExpandedChange("opencode")}.padding(horizontal=4.dp),
                verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                androidx.compose.foundation.Image(painter=androidx.compose.ui.res.painterResource(R.drawable.humanistic_hermes_agent),
                    contentDescription="Nous Research Hermes Agent",modifier=Modifier.size(ProviderListIconSize),contentScale=androidx.compose.ui.layout.ContentScale.Fit)
                AksaraText("Agentic Cortex Engine",Modifier.weight(1f),size=13f,weight=550)
                AksaraText(uiStatusLabel(agenticStatus),size=10f,line=13f,color=aksaraMotionColor(agenticStatusColor),textAlign=androidx.compose.ui.text.style.TextAlign.End)
            }
        }else if(expandedId=="opencode"){
            agentNames.forEach { name ->
                val id=if(name=="OpenCode")"opencode" else "hermes"
                val evidence=if(id=="hermes")hermesEvidence else opencodeEvidence
                val installed=evidence in setOf("Installed","Verified","Installed (last inference passed)")
                val status=when {
                    evidence=="Checking" -> "Checking…"
                    evidence=="Interrupted" -> "Install interrupted"
                    evidence=="Setup Required" -> "Setup required"
                    evidence=="Degraded" -> "Installed · Degraded"
                    evidence=="Installed (last inference passed)" -> "Verified"
                    evidence=="Unknown" -> "Status unavailable"
                    else -> evidence.takeIf { it=="Verified" || it=="Installed" } ?: "Not installed"
                }
                val statusColor=AksaraSemanticColour.status(evidence)
                AksaraGlassSurface(Modifier.fillMaxWidth(),radius=16.dp,blur=8.dp){
                    Row(
                        Modifier.fillMaxWidth().heightIn(min=47.dp).padding(horizontal=13.dp),
                        verticalAlignment=Alignment.CenterVertically,
                        horizontalArrangement=Arrangement.spacedBy(11.dp)
                    ){
                        androidx.compose.foundation.Image(
                            painter=androidx.compose.ui.res.painterResource(if(id=="opencode")R.drawable.humanistic_opencode else R.drawable.humanistic_hermes_agent),
                            contentDescription=null,
                            modifier=Modifier.size(ProviderListIconSize),
                            contentScale=androidx.compose.ui.layout.ContentScale.Fit
                        )
                        AksaraText(name,Modifier.weight(1f),size=13.5f,line=17f,weight=650)
                        AksaraText(uiStatusLabel(status),size=10f,line=13f,color=statusColor,textAlign=androidx.compose.ui.text.style.TextAlign.End)
                    }
                }
            }
        }else{
            val detail=currentDetail(expandedId)
            val normalized=normalizedStatus(expandedId)
            Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)){
                ProviderBrandIcon(expandedId,Modifier.size(ProviderListIconSize),AksaraUnifiedGlass.primary)
                AksaraText(label(expandedId),Modifier.weight(1f),size=13f,weight=650)
                AksaraText(providerHealthLabel(expandedId,normalized),size=10f,color=aksaraMotionColor(ProviderStatusPalette.color(normalized)))
            }
            if(expandedId in my.aksara.nativeapp.core.network.AdaptiveCredentialProviders.ids) {
                key(expandedId){AdaptiveFallbackCredentialContent(expandedId,state.busy||state.providerRefreshing){
                    credentialRevisions=null;credentialChange++;onRefresh()
                }}
            }
            AksaraGlassSurface(Modifier.fillMaxWidth(),radius=12.dp){
                Column(Modifier.fillMaxWidth().padding(9.dp),verticalArrangement=Arrangement.spacedBy(3.dp)){
                    val summary=healthSummary(detail,normalized)
                    AksaraText(summary,size=12f,line=16f,weight=650,color=aksaraMotionColor(ProviderStatusPalette.color(normalized)))
                    if(!detail?.model.isNullOrBlank()) AksaraText(detail!!.model,size=10f,line=14f)
                    if(detail!=null)ProviderTelemetryContent(expandedId,detail.connectionProbe)
                    val reason=detail?.reason.orEmpty()
                    val reasonText=when(reason){"native_gateway_configured"->uiLabel("Configured · inference not tested","Dikonfigurasi · belum diuji");"synthetic_inference_verified"->uiLabel("Inference probe passed","Ujian inferens berjaya");"model_metadata_verified"->uiLabel("API connection verified · inference not tested","Sambungan API disahkan · inferens belum diuji");"metadata_rate_limit"->uiLabel("Google metadata API rate limit","Had API metadata Google");"recent_reply","session_inference"->uiLabel("Actual inference succeeded","Inferens sebenar berjaya");"cooldown"->uiLabel("Provider cooldown","Cooldown provider");"not_configured"->uiLabel("Not configured","Belum dikonfigurasi");else->healthReason(reason).ifBlank{backend?:uiLabel("Unverified","Belum disahkan")}}
                    if(reasonText.isNotBlank() && reasonText!=summary) AksaraText(reasonText,size=10f,line=14f,color=AksaraColors.muted)
                    if(snapshot?.probeStatus=="restricted_or_rate_limited") AksaraText(uiLabel("Live probes are restricted by the gateway.","Ujian langsung dihadkan oleh gateway."),size=9f,line=12f,color=AksaraColors.muted)
                    detail?.connectionProbe?.let{probe->
                        AksaraText(uiLabel("Probe: ","Semakan: ")+(probe.http?.let{"HTTP $it"}?:healthReason(probe.reason))+(probe.latencyMs?.let{" · $it ms"}.orEmpty()),size=9f,line=12f,color=AksaraColors.muted)
                    }
                    detail?.lastInference?.let{inference->
                        AksaraText(uiLabel("Last inference: ","Inferens terakhir: ")+(inference.http?.let{"HTTP $it"}?:uiLabel("No HTTP response","Tiada respons HTTP")),size=9f,line=12f,color=AksaraColors.muted)
                    }
                    detail?.retryAfterSeconds?.takeIf{it>0}?.let{
                        AksaraText(uiLabel("Check again in $it s","Semak semula dalam $it s"),size=9f,line=12f,color=AksaraColors.muted)
                    }
                    if(expandedId=="gemini"&&detail!=null&&detail.slots.isNotEmpty()){
                        AksaraText(uiLabel("Gemini slots · ","Slot Gemini · ")+detail.slots.joinToString("  |  "){it.slot.toString()+": "+(it.http?.let{code->"HTTP $code"}?:healthLabel(it.status))},size=9f,line=13f,color=AksaraColors.muted)
                    }
                    if(detail!=null&&expandedId=="openrouter"&&(snapshot?.catalogTotal?:0)>0) AksaraText(uiLabel("Catalogue: ","Katalog: ")+snapshot!!.catalogTotal+uiLabel(" models listed"," model disenaraikan"),size=9f,line=13f,color=AksaraColors.muted)
                    snapshot?.potential?.firstOrNull{it.id==expandedId&&detail!=null}?.let{group->
                        group.catalogCount?.let{AksaraText(uiLabel("Model metadata: $it","Metadata model: $it"),size=9f,line=12f,color=AksaraColors.muted)}
                        AksaraText(uiLabel("CAPABILITY","KEUPAYAAN")+" · "+group.features.count{it.verified}+uiLabel(" verified · "," disahkan · ")+group.features.count{it.configured}+uiLabel(" configured"," dikonfigurasi"),size=10f,weight=650,color=AksaraSemanticColour.primary)
                        group.features.chunked(2).forEach{pair->
                            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(5.dp)){
                                pair.forEach{feature->
                                    Column(Modifier.weight(1f)){
                                        AksaraText(capabilityLabel(feature.id),size=10f,line=13f)
                                        AksaraText(uiStatusLabel(when{feature.verified->"Verified";feature.configured->"Configured";feature.supported->"Available / not enabled";else->"Unsupported"}),size=8.5f,line=11f,color=AksaraSemanticColour.status(when{feature.verified->"Verified";feature.configured->"Configured";feature.supported->"Available / not enabled";else->"Unsupported"}))
                                        if(feature.verified&&feature.verifiedModel.isNotBlank())AksaraText(feature.verifiedModel,size=8f,line=10f,color=AksaraColors.muted)
                                        if(feature.execution=="shared_gateway_function")AksaraText(uiLabel("Gateway tool","Tool Gateway"),size=8f,line=10f,color=AksaraColors.muted)
                                        if(feature.execution=="zero_price_model_conditional")AksaraText(uiLabel("Free model · conditional","Model percuma · bersyarat"),size=8f,line=10f,color=AksaraColors.muted)
                                        if(feature.execution=="gateway_json_validation")AksaraText(uiLabel("Gateway validation","Pengesahan Gateway"),size=8f,line=10f,color=AksaraColors.muted)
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
        if(expandedId.isBlank()&&showRefresh) AksaraButton(if(state.providerRefreshing)uiLabel("Refreshing…","Memuat semula…") else uiLabel("Refresh","Muat Semula"),onRefresh,Modifier.fillMaxWidth(),height=36.dp,radius=12.dp,enabled=!state.providerRefreshing)
    }
}
@Composable
private fun ProviderOverviewCard(
    id:String,
    label:String,
    normalized:String,
    state:ChatState,
    modifier:Modifier=Modifier,
    onClick:()->Unit
){
    Row(modifier.heightIn(min=44.dp).aksaraBouncyClick(onClick=onClick).padding(horizontal=4.dp),
        verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)){
        AdaptiveProviderGlyph(id,normalized,state.providerRefreshing,state.lastProvider,state.busy,Modifier.size(ProviderListIconSize))
        AksaraText(label,Modifier.weight(1f),size=13f,line=16f,weight=550)
        AksaraText(providerHealthLabel(id,normalized),size=10f,line=13f,color=aksaraMotionColor(ProviderStatusPalette.color(normalized)))
    }
}

internal fun capabilityLabel(id:String):String=when(id){
    "textToSpeech"->"Text-to-Speech";"imageToImage"->"Image-to-Image";"inpainting"->"Inpainting";"speechToText"->"Speech-to-Text";"imageGeneration"->"Image Generation";"chat"->"Chat";"reasoning"->"Reasoning";"urlContext"->"URL Context";"googleSearch"->"Google Search";"codeExecution"->"Code Execution";"structuredOutput"->"Structured Output";"multimodal"->"Vision / Media";"embeddings"->"Embeddings";"functionCalling"->"Function Calling";"browserSearch"->"Browser Search";"rerank"->"Reranking";"webFetch"->"Web Fetch";"paidSearch"->"Paid Search";"nativeRead"->"Native Web Read";"nativeCrawl"->"Native Crawl";"calculator"->"Calculator";"tavily"->"Tavily";"brave"->"Brave";"workersRest"->"Workers REST";else->id
}
@Composable private fun providerHealthLabel(id:String,value:String):String {
    val status=uiStatusLabel(healthLabel(value))
    return if(id=="ai_horde") status+uiLabel(" for Image Generation"," untuk penjanaan imej") else status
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

@Composable private fun healthReason(reason:String):String=when(reason){
    "probe_timeout"->uiLabel("Probe timed out","Had masa probe dicapai")
    "probe_not_attempted"->uiLabel("Probe not attempted","Probe belum dijalankan")
    "probe_inconclusive"->uiLabel("Inference probe unverified","Inferens probe belum disahkan")
    "probe_transport_or_no_output","probe_timeout_or_transport"->uiLabel("Connection or output unverified","Sambungan atau output tidak disahkan")
    "probe_upstream_unavailable"->uiLabel("Provider accepted request but upstream gateway failed","Provider menerima permintaan tetapi gateway upstream gagal")
    "probe_empty_output"->uiLabel("Provider returned no response text","Provider tidak memulangkan teks jawapan")
    "probe_transport_error"->uiLabel("Provider endpoint connection failed","Sambungan ke endpoint provider gagal")
    "metadata_inconclusive"->uiLabel("Metadata unverified","Metadata belum disahkan")
    "probe_rate_limit","rate_limit"->uiLabel("Provider rate limit","Had permintaan provider")
    "recent_inference_failure"->uiLabel("Last actual inference failed","Inferens sebenar terakhir gagal")
    "probe_auth_rejected"->uiLabel("API key rejected (401)","API key ditolak (401)")
    "probe_access_denied"->uiLabel("Model or account access denied (403)","Akses model atau akaun ditolak (403)")
    "probe_rejected","metadata_rejected"->uiLabel("Verification request rejected","Permintaan pemeriksaan ditolak")
    else->reason
}
@Composable private fun healthSummary(detail:ProviderHealthDetail?,status:String):String {
    val evidence=listOfNotNull(detail?.http?.let{"HTTP $it"},detail?.latencyMs?.takeIf{detail?.http!=null}?.let{"$it ms"}).joinToString(" · ")
    if(evidence.isNotBlank())return evidence
    return when(status.lowercase()){
        "ready"->uiLabel("Configured · inference not tested","Dikonfigurasi · belum diuji")
        "timeout"->uiLabel("Probe timed out","Probe tamat masa")
        "cooldown"->uiLabel("Cooldown · check deferred","Cooldown · semakan ditangguh")
        "unverified"->uiLabel("Probe unverified","Probe belum disahkan")
        else->uiLabel("HTTP unverified","HTTP belum disahkan")
    }
}

/** Same agent evidence source for overview and detail, with no extra inference. */
@Composable internal fun rememberAgentHealth(enabled:Boolean,poll:Boolean=true):Pair<String,String>{
    val context=LocalContext.current
    var opencodeEvidence by remember(context){mutableStateOf("Checking")}
    var hermesEvidence by remember(context){mutableStateOf("Checking")}
    LaunchedEffect(context,enabled,poll){
        if(!enabled)return@LaunchedEffect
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
            if(!poll)break
            kotlinx.coroutines.delay(5000)
        }
    }

    return opencodeEvidence to hermesEvidence
}
