package my.aksara.nativeapp.feature.chat

import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.withTimeout
import my.aksara.nativeapp.core.design.appText
import my.aksara.nativeapp.core.network.ChatApi
import my.aksara.nativeapp.core.network.ChatEvent
import my.aksara.nativeapp.core.network.publicEvidenceEligible

/** Runs a search a direct model proposed, through the gateway's existing public-evidence contract. */
internal object PublicSearchAction {
    private const val TIMEOUT_MS=90_000L
    suspend fun run(api:ChatApi,query:String,progress:(String)->Unit):ChatEvent.Done {
        fun unavailable(text:String)=ChatEvent.Done(text,"aksara_local",emptyList(),model="native-action-v1",researchStatus="native_unavailable",toolsUsed=listOf("web.search"))
        if(query.isBlank()||!publicEvidenceEligible(query))return unavailable(appText("This question is not suitable for a public search. No search was made.","Pertanyaan ini tidak sesuai untuk carian awam. Tiada carian dibuat."))
        progress("running")
        var found:ChatEvent.Done?=null
        try{withTimeout(TIMEOUT_MS){api.publicSearch(query).collect{if(it is ChatEvent.Done)found=it}}}
        catch(e:TimeoutCancellationException){found=null}
        catch(e:CancellationException){throw e}
        catch(e:IOException){found=null}
        val evidence=found?.takeIf{it.nativeAction==null&&it.actionTurn==null&&!it.partial&&it.reply.isNotBlank()&&it.sources.isNotEmpty()}
        progress(if(evidence==null)"unavailable" else "returned")
        if(evidence==null)return unavailable(appText("The public search returned nothing with a source. Do not treat current information as confirmed.","Carian awam tidak memulangkan bukti bersumber. Jangan anggap maklumat semasa telah disahkan."))
        return evidence.copy(provider="aksara_local",model="native-action-v1",researchStatus="native_observation",
            toolsUsed=(evidence.toolsUsed+"web.search").distinct(),nativeAudit=mapOf("Evidence provider" to evidence.provider,"Evidence model" to evidence.model))
    }
}
