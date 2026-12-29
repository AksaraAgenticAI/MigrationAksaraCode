package my.aksara.nativeapp.core.network

import org.json.JSONObject

/** Safe numerical/enum telemetry only. No claims, URL, prompts, or private text. */
internal object NativeResponseAudit {
    const val ROUTES="Routes compared"
    const val GATEWAY_ROUTES="Gateway providers compared"
    private const val FALLBACK="Fallback used"
    /** Why the answering route was chosen. A follow-up after an action goes back to that same route and compares nothing. */
    fun choice(audit:Map<String,String>)=audit.filter{(key,value)->key==ROUTES||key==GATEWAY_ROUTES||key==FALLBACK&&value=="true"}
    fun parse(item:JSONObject):Map<String,String> = buildMap {
        (item.opt("fallbackUsed") as? Boolean)?.let{put(FALLBACK,it.toString())}
        val a=item.optJSONObject("nativeAnalysis")
        val prompt=a?.optJSONObject("prompt")
        fun number(label:String,obj:JSONObject?,key:String){if(obj!=null&&obj.has(key)&&!obj.isNull(key)){val n=obj.optInt(key,-1);if(n in 0..200000)put(label,n.toString())}}
        val routing=item.optJSONObject("routing")
        routing?.optString("researchProvider")?.takeIf{it in NativeRequestPolicy.memoryProposalProviders}?.let{put("Research provider",it)}
        routing?.optJSONArray("researchAttempts")?.let{attempts->
            for(i in 0 until minOf(attempts.length(),NativeRequestPolicy.memoryProposalProviders.size)){
                val row=attempts.optJSONObject(i)?:continue
                val provider=row.optString("provider")
                val status=row.optString("status")
                if(provider in NativeRequestPolicy.memoryProposalProviders&&status in setOf("evidence_returned","no_verified_evidence","unavailable"))put("Research attempt "+provider,status)
            }
        }
        // In the order the gateway asked them; an instance that has just started has measured nothing yet.
        routing?.optJSONArray("compared")?.let{rows->
            (0 until minOf(rows.length(),6)).mapNotNull{i->
                val row=rows.optJSONObject(i)?:return@mapNotNull null
                val id=row.optString("provider").takeIf{it in NativeRequestPolicy.memoryProposalProviders}?:return@mapNotNull null
                val tries=row.optInt("tries",0).takeIf{it in 1..1000}?:return@mapNotNull "$id (untried)"
                val wait=row.optLong("responseMs",0).takeIf{it in 1..600_000}?.let{String.format(java.util.Locale.ROOT,"%.1f s, ",it/1000.0)}.orEmpty()
                val failed=row.optInt("failed",0).takeIf{it in 1..tries}?.let{", $it failed"}.orEmpty()
                "$id ($wait$tries tries$failed)"
            }.takeIf{it.isNotEmpty()}?.let{put(GATEWAY_ROUTES,it.joinToString(" · "))}
        }
        val outputBudget=item.optJSONObject("outputBudget")
        outputBudget?.optString("source")?.takeIf{it in setOf("provider_default","model_metadata","request_grant","model_and_grant","legacy_grant","ilmu_adapter_limit")}?.let{put("Output budget source",it)}
        number("Output token limit sent",outputBudget,"tokens")
        (item.opt("partial") as? Boolean)?.takeIf{it}?.let{put("Output incomplete","true")}
        if(routing?.optString("policy")=="observed_health_latency")put("Routing policy","observed_health_latency")
        routing?.optString("admission")?.takeIf{it in setOf("protected_context","consented_context","standalone","consented_image","consented_document","reduced_context","native_media_capability","explicit_text_scope","authorized_maintenance")}?.let{put("Routing admission",it)}
        val media=routing?.optJSONArray("mediaAdmission")?:item.optJSONArray("mediaAdmission")
        if(media!=null)for(i in 0 until minOf(media.length(),32)){
            val row=media.optJSONObject(i)?:continue
            val id=row.optString("provider")
            if(id !in NativeRequestPolicy.memoryProposalProviders)continue
            val reason=row.optString("reason")
            if(row.optBoolean("eligible"))put("Media candidate "+id,"Eligible")
            else if(reason in setOf("not_configured","provider_owned_receipt","media_sharing_disabled","unsupported_media_container","wire_modality_unsupported","compatible_model_unverified","capability_discovery_unavailable","adapter_unavailable"))put("Media candidate "+id,reason)
        }
        number("Intent preflight ms",routing,"intentElapsedMs")
        number("Gateway routing ms",routing,"elapsedMs")
        number("Prompt sections",prompt,"outputSections")
        number("Prompt duplicates",prompt,"duplicates")
        number("Prompt characters",prompt,"characters")
        if(prompt?.optString("scope")=="assembled_before_provider_adapter"){
            number("Brain core bytes",prompt,"coreBytes")
            number("Persona bytes",prompt,"personaBytes")
            number("Action instruction bytes",prompt,"actionBytes")
            number("Product knowledge bytes",prompt,"knowledgeBytes")
            number("System augmentation bytes",prompt,"augmentationBytes")
            number("Assembled system bytes",prompt,"assembledSystemBytes")
        }
        val dispatch=a?.optJSONObject("dispatch")
        if(dispatch?.optString("scope")=="selected_route_text_only_excludes_wire_tools_media_and_internal_calls"){
            fun bytes(label:String,key:String){val n=(dispatch.opt(key) as? Number)?.toDouble()?.takeIf{it.isFinite()&&it%1==0.0&&it in 0.0..2_000_000.0}?.toLong();n?.let{put(label,it.toString())}}
            bytes("System text bytes","systemBytes")
            bytes("Question/context bytes","questionBytes")
            bytes("History text bytes","historyBytes")
            bytes("Dispatch text bytes","totalTextBytes")
            number("Dispatch history turns",dispatch,"historyTurns")
        }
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
