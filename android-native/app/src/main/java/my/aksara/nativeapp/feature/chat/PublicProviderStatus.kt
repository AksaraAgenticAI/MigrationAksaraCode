package my.aksara.nativeapp.feature.chat

import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import my.aksara.nativeapp.core.network.PublicInferenceEngine
import my.aksara.nativeapp.core.network.PublicProviderCatalog

/** Health rows for providers this device contacts itself. The gateway has no evidence about them. */
internal interface DirectProviderStatus{
    val ids:Set<String>
    fun rows():List<ProviderHealthDetail>
    fun capabilities():List<ProviderCapabilityGroup>
    /** Synthetic check of one provider, or of every approved one when [target] is blank. */
    suspend fun probe(target:String)
}

internal class PublicProviderStatus(private val engine:PublicInferenceEngine,private val approved:(String)->Boolean):DirectProviderStatus{
    override val ids=PublicProviderCatalog.ids
    override fun rows()=PublicProviderCatalog.providers.map{p->
        if(!approved(p.id))return@map ProviderHealthDetail(p.id,p.name,APPROVAL_REQUIRED,"",null,null,APPROVAL_REQUIRED,emptyList())
        val v=engine.health.view(p.id)
        val capacity=engine.capacity(p.id)
        // An endpoint that answered can still have no model left to ask: each one has its own allowance.
        val spent=capacity.models>0&&capacity.available==0&&v.status in setOf("online","ready","degraded")
        ProviderHealthDetail(p.id,p.name,if(spent)"rate limited" else v.status,engine.currentModel(p.id),v.http,v.firstTokenMs,if(spent)"rate_limit" else v.reason,emptyList(),
            v.retryAfterSeconds?:capacity.opensInSeconds.takeIf{spent},models=(capacity.available to capacity.models).takeIf{capacity.models>0},
            lastInference=v.verifiedAt?.let{ProviderCheckEvidence(200,v.firstTokenMs,it,"session_inference",null,v.model)})
    }
    override fun capabilities()=PublicProviderCatalog.providers.map{p->
        val v=engine.health.view(p.id)
        val capacity=engine.capacity(p.id)
        ProviderCapabilityGroup(p.id,listOfNotNull(
            ProviderCapabilityDetail("chat",true,approved(p.id),"direct_public_endpoint",v.verifiedAt!=null,v.model.takeIf{v.verifiedAt!=null}.orEmpty(),v.verifiedAt),
            // Listed as reading images is a claim; an answered image is the proof.
            if(capacity.vision==0)null else ProviderCapabilityDetail("vision",true,approved(p.id),"direct_public_endpoint",capacity.visionProven!=null,capacity.visionProven.orEmpty())),engine.modelCount(p.id))
    }
    override suspend fun probe(target:String):Unit=coroutineScope{
        PublicProviderCatalog.providers.filter{approved(it.id)&&(target.isBlank()||it.id==target)}
            // A provider that answered within the last minutes needs no second proof and keeps its allowance.
            .filter{target.isNotBlank()||engine.health.view(it.id).status!="online"}
            .forEach{p->launch{withTimeoutOrNull(PROBE_TIMEOUT_MS){engine.probe(p.id)}}}
    }
    companion object{
        const val APPROVAL_REQUIRED="approval required"
        private const val PROBE_TIMEOUT_MS=25_000L
    }
}

/** Gateway evidence for gateway providers, device evidence for direct ones; never one in place of the other. */
internal fun ProviderHealthSnapshot.withDirect(direct:DirectProviderStatus):ProviderHealthSnapshot{
    val own=direct.capabilities()
    return copy(providers=providers.filterNot{it.id in direct.ids}+direct.rows(),
        runtime=runtime.filterNot{it.id in direct.ids},
        potential=potential.filterNot{it.id in direct.ids}+own.map{group->
            val media=potential.firstOrNull{it.id==group.id}?.features.orEmpty().filter{it.id in setOf("imageGeneration","imageToImage","inpainting")}
            group.copy(features=group.features+media)})
}
