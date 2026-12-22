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
        ProviderHealthDetail(p.id,p.name,v.status,engine.currentModel(p.id),v.http,v.firstTokenMs,v.reason,emptyList(),v.retryAfterSeconds,
            lastInference=v.verifiedAt?.let{ProviderCheckEvidence(200,v.firstTokenMs,it,"session_inference",null,v.model)})
    }
    override fun capabilities()=PublicProviderCatalog.providers.map{p->
        val v=engine.health.view(p.id)
        ProviderCapabilityGroup(p.id,listOf(ProviderCapabilityDetail("chat",true,approved(p.id),"direct_public_endpoint",v.verifiedAt!=null,v.model.takeIf{v.verifiedAt!=null}.orEmpty(),v.verifiedAt)),engine.modelCount(p.id))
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
