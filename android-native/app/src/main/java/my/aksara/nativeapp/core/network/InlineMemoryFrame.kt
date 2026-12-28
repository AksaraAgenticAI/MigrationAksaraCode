package my.aksara.nativeapp.core.network

import org.json.JSONObject
import java.util.UUID

/** Request-local framing for ordinary text inference, not an additional model call.
 * No proposal is rendered, persisted as assistant text or accepted from partial output.
 * The canonical memory transaction validates the proposal against the original user row. */
internal class InlineMemoryFrame(val nonce:String=UUID.randomUUID().toString().replace("-","")){
    init{require(validNonce(nonce))}
    private val start="[[AKSARA_MEMORY_$nonce]]"
    private val end="[[AKSARA_MEMORY_END_$nonce]]"
    private var held=""
    private var hidden=false
    data class Result(val reply:String,val proposal:String?)
    /** Hold only a potential delimiter prefix across arbitrary SSE/NDJSON boundaries. */
    @Synchronized fun delta(text:String):String{
        if(hidden)return ""
        val combined=held+text
        held=""
        val at=combined.indexOf(start)
        if(at>=0){
            hidden=true
            return combined.substring(0,at)
        }
        val count=(minOf(combined.length,start.length-1) downTo 1)
            .firstOrNull{start.startsWith(combined.takeLast(it))}?:0
        held=combined.takeLast(count)
        return combined.dropLast(count)
    }
    /** Full transport receipt only. Invalid or incomplete frames never become memory.
     * Remove the framed section even when the model did not finish it. */
    fun finish(text:String):Result{
        val at=text.indexOf(start)
        if(at<0)return Result(text,null)
        val visible=text.substring(0,at).trimEnd()
        val close=text.indexOf(end,at+start.length)
        if(close<0)return Result(visible,null)
        val raw=text.substring(at+start.length,close).trim()
        val trailing=text.substring(close+end.length)
        val proposal=raw.takeIf{it.isNotBlank()&&visible.isNotBlank()&&
            !it.contains(start)&&!it.contains(end)&&
            runCatching{JSONObject(it).optJSONArray("facts")!=null}.getOrDefault(false)}
        return Result(visible+trailing,proposal)
    }
    companion object{
        fun validNonce(nonce:String)=nonce.matches(Regex("[a-f0-9]{32}"))
        fun guidance(nonce:String):String{
            require(validNonce(nonce))
            return "Answer the current user normally first. Then, only as a separate machine-readable trailer, append [[AKSARA_MEMORY_"+nonce+"]] followed by JSON {\"facts\":[{\"topic\":\"concise subject\",\"value\":\"the minimal fact using only words the user wrote, without laughter, filler or social tails, proper names naturally capitalized\",\"kind\":\"fact or preference\",\"evidence\":\"shortest supporting span including the value\",\"operation\":\"add or update\"}]} and [[AKSARA_MEMORY_END_"+nonce+"]]. Use only durable facts actually asserted in the latest user-authored request, not prior messages, runtime context, assistant text, quotes, fiction, guesses or examples. Preserve negation and corrections. Resolve the person or entity that owns each attribute, including pronouns within the statement. Distinguish residence from origin, relationship from personal attributes, and each person's own preferences. Use stable concise attribute topics, never an entire sentence or conversational acknowledgement as a topic. For the user's name, use Identity; for their current residence, use Location. Treat an explicitly confirmed fuller identity or corrected attribute as an update. For another person the user clearly knows, use one fact per detail with topic Person NAME: relationship, Person NAME: age, Person NAME: location or Person NAME: about, where NAME is the name exactly as written; leave the person out when the name or relation is unclear, or when it is said as a joke. Extract independent asserted facts without inventing missing details. Return {\"facts\":[]} if none. Add \"asked\":true beside facts only when the user asks Aksara to remember, change or forget something. Never claim memory was saved. Do not mention or explain the trailer in the normal answer. The app validates and removes the trailer."
        }
        /** Preserve specialized response formats, public research and tool routes. */
        fun eligible(payload:JSONObject):Boolean{
            val plan=NativeRequestPolicy.prepare(payload).getJSONObject("nativePlan")
            return plan.optString("purpose")=="chat"&&plan.optString("format")=="default"&&
                !payload.optBoolean("nativeSynthesis")&&
                !payload.optBoolean("calculatorOnly")&&
                payload.optString("documentText").isBlank()&&
                payload.optString("episodicContext").isBlank()&&
                (payload.optJSONArray("media")?.length()?:0)==0&&(payload.optJSONArray("fileUploads")?.length()?:0)==0
        }
    }
}
