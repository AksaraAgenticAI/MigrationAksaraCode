package my.aksara.nativeapp.feature.chat

import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withTimeout
import my.aksara.nativeapp.core.design.appText
import my.aksara.nativeapp.core.network.ChatApi
import my.aksara.nativeapp.core.network.ChatEvent
import my.aksara.nativeapp.core.network.publicEvidenceEligible

/** Runs a search, or opens a page, that a direct model proposed, through the gateway's existing public-evidence contract. */
internal object PublicSearchAction {
    private const val TIMEOUT_MS=90_000L
    suspend fun run(api:ChatApi,query:String,progress:(String)->Unit):ChatEvent.Done = evidence("web.search",query,progress,
        appText("This question is not suitable for a public search. No search was made.","Pertanyaan ini tidak sesuai untuk carian awam. Tiada carian dibuat."),
        appText("The public search returned nothing with a source. Do not treat current information as confirmed.","Carian awam tidak memulangkan bukti bersumber. Jangan anggap maklumat semasa telah disahkan.")){api.publicSearch(query)}
    suspend fun read(api:ChatApi,address:String,progress:(String)->Unit):ChatEvent.Done = evidence("web.read",address,progress,
        appText("This address may hold private information. No page was opened.","Alamat ini mungkin mengandungi maklumat peribadi. Tiada halaman dibuka."),
        appText("The page could not be read: it may be private, blocked or unavailable. Do not guess what it says.","Halaman itu tidak dapat dibaca: mungkin peribadi, disekat atau tidak tersedia. Jangan teka kandungannya.")){api.publicPage(address)}
    /** Whether the owner wrote this address, with or without its https:// and final slash. A page can never send the model to another one. */
    fun written(address:String,messages:List<String>):Boolean{
        val wanted=address.removePrefix("https://").trimEnd('/').ifEmpty{return false}
        return messages.any{text->ADDRESS.findAll(text).any{it.value.replace(SCHEME,"").trimEnd(*ENDINGS)==wanted}}
    }
    private val ADDRESS=Regex("""(?:https?://)?(?:[\w-]+\.)+[A-Za-z]{2,}[^\s<>"]*""")
    private val SCHEME=Regex("^https?://")
    private val ENDINGS=charArrayOf('/','.',',',';',':','!','?',')',']','\'')

    private suspend fun evidence(tool:String,query:String,progress:(String)->Unit,unsuitable:String,nothing:String,ask:()->Flow<ChatEvent>):ChatEvent.Done {
        fun unavailable(text:String)=ChatEvent.Done(text,"aksara_local",emptyList(),model="native-action-v1",researchStatus="native_unavailable",toolsUsed=listOf(tool))
        if(query.isBlank()||!publicEvidenceEligible(query))return unavailable(unsuitable)
        progress("running")
        var found:ChatEvent.Done?=null
        try{withTimeout(TIMEOUT_MS){ask().collect{if(it is ChatEvent.Done)found=it}}}
        catch(e:TimeoutCancellationException){found=null}
        catch(e:CancellationException){throw e}
        catch(e:IOException){found=null}
        val evidence=found?.takeIf{it.nativeAction==null&&it.actionTurn==null&&!it.partial&&it.reply.isNotBlank()&&it.sources.isNotEmpty()}
        progress(if(evidence==null)"unavailable" else "returned")
        if(evidence==null)return unavailable(nothing)
        return evidence.copy(provider="aksara_local",model="native-action-v1",researchStatus="native_observation",
            toolsUsed=(evidence.toolsUsed+tool).distinct(),nativeAudit=mapOf("Evidence provider" to evidence.provider,"Evidence model" to evidence.model))
    }
}
