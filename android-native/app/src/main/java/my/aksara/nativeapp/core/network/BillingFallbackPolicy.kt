package my.aksara.nativeapp.core.network

import org.json.JSONArray
import org.json.JSONObject
import my.aksara.nativeapp.feature.chat.NativeSemanticRetrieval

/** Explicit consent only; never replay paid calls, actions, attachments or protected context. */
internal object BillingFallbackPolicy{
    fun payload(original:JSONObject):JSONObject?{
        val q=original.optString("question")
        val intent=SaraRequestIdentity.body(q).trimStart()
        if(intent.isBlank()||q.length>32000||intent.startsWith("/")||intent.startsWith("CAMERA_VISION_SEARCH:",true)||NativeSemanticRetrieval.isPrivate(q))return null
        if(listOf("documentText","skillContext","episodicContext","nativeIntentImageContext").any{original.optString(it).isNotBlank()})return null
        if(listOf("media","fileUploads").any{(original.optJSONArray(it)?.length()?:0)>0}||original.has("coarseLocation"))return null
        if(listOf("nativeSynthesis","nativeIntentOnly","summarize","nativeBenchmark","cameraVisionSearch","calculatorOnly","providerStatus","probe").any{original.optBoolean(it)})return null
        if(original.has("nativeMcpProtocol")||original.has("nativeAction"))return null
        val raw=original.optJSONArray("history")?:if(original.has("history"))return null else JSONArray()
        // Inspect every input row before any disclosure. Do not construct orphaned
        // assistant/user pairs or skip oversized middle turns to fabricate continuity.
        val validated=mutableListOf<JSONObject>()
        for(i in 0 until raw.length()){
            val row=raw.optJSONObject(i)?:return null
            val text=row.optString("content")
            val expected=if(i%2==0)"user" else "assistant"
            if(row.optString("role")!=expected||text.isBlank()||NativeSemanticRetrieval.isPrivate(text))return null
            validated.add(JSONObject().put("role",expected).put("content",text))
        }
        if(validated.size%2!=0)return null
        val pairs=mutableListOf<List<JSONObject>>();var chars=0
        for(i in validated.size-2 downTo 0 step 2){
            val pair=listOf(validated[i],validated[i+1])
            val lengths=pair.map{it.optString("content").length}
            if(pairs.size>=12||lengths.any{it>30000}||chars+lengths.sum()>60000)break
            pairs.add(pair);chars+=lengths.sum()
        }
        if(validated.isNotEmpty()&&pairs.isEmpty())return null
        val history=JSONArray()
        pairs.asReversed().flatten().forEach{history.put(it)}
        return JSONObject().put("question",q).put("history",history).put("thoughtMode",original.optString("thoughtMode"))
            .put("contextFallback",true).put("nativeIntentResolved",true)
    }
}

/** Transport failures are sanitized and classified narrowly; malformed output and cancellation never qualify. */
internal class PersonalTransportUnavailable(val reason:String):java.io.IOException(reason)
internal object HybridFallbackPolicy {
    fun reason(error:java.io.IOException):String?=when(error){
        is ApiFailure -> if(error.status in setOf(429,502,503,504)) "HTTP "+error.status else null
        is PersonalTransportUnavailable -> error.reason
        else -> null
    }
    fun transport(error:Exception,providerAccepted:Boolean=false):java.io.IOException=when {
        providerAccepted -> java.io.IOException("Personal provider accepted this request, but the response was interrupted. No automatic replay.",error)
        else -> preAdmissionFailure(error)
    }
    private fun preAdmissionFailure(error:Exception):java.io.IOException=when(error){
        is ApiFailure -> error
        is java.net.SocketTimeoutException -> PersonalTransportUnavailable("Timeout")
        is java.net.ConnectException, is java.net.UnknownHostException -> PersonalTransportUnavailable("Provider unavailable")
        else -> java.io.IOException("Personal stream interrupted; no automatic replay.")
    }
}
