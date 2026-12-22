package my.aksara.nativeapp.feature.chat

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalContext
import my.aksara.nativeapp.core.design.*

/** Compact fixed provider cards; no swipe scrolling and no fake HTTP success. */
@Composable internal fun ProviderHealthContent(
    state:ChatState,onRefresh:()->Unit,modifier:Modifier=Modifier,
    expandedId:String,onExpandedChange:(String)->Unit,showRefresh:Boolean=true
){
    val context=LocalContext.current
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
            // One continuous list. Display order is independent of adaptive routing.
            ProviderConnectionStatus.expected.forEach { id ->
                ProviderOverviewCard(id,label(id),normalizedStatus(id),state,Modifier.fillMaxWidth(),onClick={onExpandedChange(id)})
            }
        }else{
            val detail=currentDetail(expandedId)
            val normalized=normalizedStatus(expandedId)
            Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)){
                ProviderBrandIcon(expandedId,Modifier.size(ProviderListIconSize),AksaraUnifiedGlass.primary,navigationInk=true)
                AksaraText(label(expandedId),Modifier.weight(1f),size=13f,weight=650)
                AksaraText(providerHealthLabel(normalized),size=10f,weight=AksaraTypeRole.STATUS.weight,color=aksaraMotionColor(aiModelStatusInk(normalized)))
            }
            if(expandedId in my.aksara.nativeapp.core.network.AdaptiveCredentialProviders.ids) {
                key(expandedId){AdaptiveFallbackCredentialContent(expandedId,state.busy||state.providerRefreshing){
                    credentialRevisions=null;credentialChange++;onRefresh()
                }}
            }
            if(expandedId in AdaptivePoolConsent.added)AdaptivePoolReview(!state.busy)
            AksaraGlassSurface(Modifier.fillMaxWidth(),radius=12.dp){
                Column(Modifier.fillMaxWidth().padding(9.dp),verticalArrangement=Arrangement.spacedBy(3.dp)){
                    val summary=healthSummary(detail,normalized)
                    AksaraText(summary,size=12f,line=16f,weight=650,color=aksaraMotionColor(aiModelStatusInk(normalized)))
                    if(!detail?.model.isNullOrBlank()) AksaraText(detail!!.model,size=10f,line=14f)
                    detail?.models?.let{(open,total)->AksaraText(uiLabel("$open of $total models available","$open daripada $total model tersedia"),size=10f,line=14f,color=AksaraColors.muted)}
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
                                        AksaraText(uiStatusLabel(when{feature.verified->"Verified";feature.configured->"Configured";feature.supported->"Available / not enabled";else->"Unsupported"}),size=8.5f,line=11f,weight=AksaraTypeRole.STATUS.weight,color=aiModelStatusInk(when{feature.verified->"Verified";feature.configured->"Configured";feature.supported->"Available / not enabled";else->"Unsupported"}))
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
        Row(Modifier.weight(1f),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(7.dp)){
            AksaraText(label,size=13f,line=16f,weight=550,maxLines=1)
            AksaraText(providerAccessLabel(id),size=10f,line=13f,color=AksaraColors.muted,maxLines=1,softWrap=false)
        }
        AksaraText(providerHealthLabel(normalized),size=10f,line=13f,weight=AksaraTypeRole.STATUS.weight,color=aksaraMotionColor(aiModelStatusInk(normalized)))
    }
}

internal fun capabilityLabel(id:String):String=when(id){
    "textToSpeech"->"Text-to-Speech";"imageToImage"->"Image-to-Image";"inpainting"->"Inpainting";"speechToText"->"Speech-to-Text";"imageGeneration"->"Image Generation";"chat"->"Chat";"reasoning"->"Reasoning";"urlContext"->"URL Context";"googleSearch"->"Google Search";"codeExecution"->"Code Execution";"structuredOutput"->"Structured Output";"multimodal"->"Vision / Media";"embeddings"->"Embeddings";"functionCalling"->"Function Calling";"browserSearch"->"Browser Search";"rerank"->"Reranking";"webFetch"->"Web Fetch";"paidSearch"->"Paid Search";"nativeRead"->"Native Web Read";"nativeCrawl"->"Native Crawl";"calculator"->"Calculator";"workersRest"->"Workers REST";else->id
}
@Composable private fun providerHealthLabel(value:String):String=uiStatusLabel(healthLabel(value))
/** How Aksara reaches the provider: with a key, by network address, or as an anonymous public caller. */
internal fun providerAccessLabel(id:String):String=
    when(my.aksara.nativeapp.core.network.PublicProviderCatalog.providers.firstOrNull{it.id==id}?.access){
        null->"API Key"
        my.aksara.nativeapp.core.network.PublicProviderCatalog.Access.IP_BASED->"IP Based"
        my.aksara.nativeapp.core.network.PublicProviderCatalog.Access.ANONYMOUS->"Anonymous"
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
    "approval required"->"Approval Required"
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
    "session_inference"->uiLabel("Answered from this device","Menjawab daripada peranti ini")
    "unreachable"->uiLabel("Could not be reached","Tidak dapat dihubungi")
    "interrupted"->uiLabel("Last answer was interrupted","Jawapan terakhir terputus")
    "empty_answer"->uiLabel("Returned no answer text","Tidak memulangkan teks jawapan")
    "provider_error"->uiLabel("Reported an internal error","Melaporkan ralat dalaman")
    "timeout"->uiLabel("Did not answer in time","Tidak menjawab dalam masa")
    PublicProviderStatus.APPROVAL_REQUIRED->""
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
        PublicProviderStatus.APPROVAL_REQUIRED->uiLabel("Not contacted until you approve","Tidak dihubungi sehingga anda luluskan")
        "ready"->uiLabel("Configured · inference not tested","Dikonfigurasi · belum diuji")
        "timeout"->uiLabel("Probe timed out","Probe tamat masa")
        "cooldown"->uiLabel("Cooldown · check deferred","Cooldown · semakan ditangguh")
        "unverified"->uiLabel("Probe unverified","Probe belum disahkan")
        else->uiLabel("HTTP unverified","HTTP belum disahkan")
    }
}
