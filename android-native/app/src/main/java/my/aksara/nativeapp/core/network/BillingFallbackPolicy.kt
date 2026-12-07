package my.aksara.nativeapp.core.network

import org.json.JSONArray
import org.json.JSONObject
import my.aksara.nativeapp.feature.chat.NativeSemanticRetrieval

/** Explicit consent only; never replay paid calls, actions, attachments or protected context. */
internal object BillingFallbackPolicy{
    fun payload(original:JSONObject):JSONObject?{
        val q=original.optString("question")
        if(q.isBlank()||q.length>32000||q.trimStart().startsWith("/")||NativeSemanticRetrieval.isPrivate(q))return null
        if(listOf("documentText","skillContext","episodicContext","nativeIntentImageContext").any{original.optString(it).isNotBlank()})return null
        if(listOf("media","fileUploads").any{(original.optJSONArray(it)?.length()?:0)>0}||original.has("coarseLocation"))return null
        if(listOf("nativeSynthesis","nativeIntentOnly","summarize","nativeBenchmark","cameraVisionSearch").any{original.optBoolean(it)})return null
        val raw=original.optJSONArray("history")?:JSONArray()
        val history=JSONArray();var chars=0
        val rows=mutableListOf<JSONObject>()
        for(i in raw.length()-1 downTo 0){
            val row=raw.optJSONObject(i)?:return null
            val text=row.optString("content")
            if(NativeSemanticRetrieval.isPrivate(text))return null
            val role=row.optString("role")
            if(role !in setOf("user","assistant"))return null
            if(rows.size<24&&text.length<=30000&&chars+text.length<=60000){rows.add(JSONObject().put("role",role).put("content",text));chars+=text.length}
        }
        rows.asReversed().forEach{history.put(it)}
        return JSONObject().put("question",q).put("history",history).put("thoughtMode",original.optString("thoughtMode"))
            .put("contextFallback",true).put("nativeIntentResolved",true)
    }
}
