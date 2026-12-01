package my.aksara.nativeapp.core.network

import org.json.JSONObject

/** Safe numerical/enum telemetry only. No claims, URL, prompts, or private text. */
internal object NativeResponseAudit {
    fun parse(item:JSONObject):Map<String,String> = buildMap {
        (item.opt("fallbackUsed") as? Boolean)?.let{put("Fallback used",it.toString())}
        val a=item.optJSONObject("nativeAnalysis")
        val prompt=a?.optJSONObject("prompt")
        fun number(label:String,obj:JSONObject?,key:String){if(obj!=null&&obj.has(key)&&!obj.isNull(key)){val n=obj.optInt(key,-1);if(n in 0..200000)put(label,n.toString())}}
        number("Prompt sections",prompt,"outputSections")
        number("Prompt duplicates",prompt,"duplicates")
        number("Prompt characters",prompt,"characters")
        number("Document characters",a,"documentCharacters")
        number("Document sections",a,"documentSections")
        number("Session decisions",a,"decisionCount")
        number("Episodic context chars",a,"episodicCharacters")
        number("Table rows",a,"tableRows")
        number("Table columns",a,"tableColumns")
        number("Literary lines",a?.optJSONObject("literary"),"lines")
        number("Literary stanzas",a?.optJSONObject("literary"),"stanzas")
        val graph=item.optJSONObject("evidenceGraph")
        number("Claims linked",graph,"linkedClaims")
        number("Claims unlinked",graph,"unlinkedClaims")
        number("Evidence quotes matched",graph,"quotesMatched")
        number("Evidence quotes unmatched",graph,"quotesUnmatched")
        number("Evidence conflict candidates",graph,"conflictCandidates")
        val issues=item.optJSONObject("responseAudit")?.optJSONArray("issues")
        if(issues!=null)put("Format audit",(0 until minOf(issues.length(),8)).map{issues.optString(it)}.filter{it in setOf("empty","invalid_json","possibly_too_brief","possible_language_drift")}.joinToString().ifBlank{"No detected issue"})
    }
}
