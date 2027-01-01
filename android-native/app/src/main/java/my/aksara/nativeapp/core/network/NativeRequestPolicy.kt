package my.aksara.nativeapp.core.network

import org.json.JSONObject
import org.json.JSONArray

/** Native request policy, separate from server-side Web intent and context selection.
 * Server accepts only bounded enum values; no arbitrary system prompt or model identifier. */
internal object NativeRequestPolicy {
    const val VERSION=1
    internal val memoryProposalProviders=AdaptiveCredentialProviders.chatIds
    /** For what Aksara does on its own (summary, reflection, memory proposals): the paid main provider is kept for questions. */
    internal val backgroundProviders=AdaptiveCredentialProviders.ids
    // Advertise the complete registered chat pool. The gateway evaluates actual
    // wire compatibility, credentials, model evidence and receipt ownership.
    // Candidate membership never authorizes dispatch by itself.
    fun prepare(payload:JSONObject,personalTextTransport:Boolean=false):JSONObject{
        val out=JSONObject(payload.toString())
        val q=out.optString("question")
        val taskInference=out.optBoolean("adaptiveTaskInference")
        val hasDocument=out.optString("documentText").isNotBlank()||(out.optJSONArray("fileUploads")?.length()?:0)>0
        val hasMedia=(out.optJSONArray("media")?.length()?:0)>0
        val modernPoolRequested=out.optBoolean("equalProviderPool")&&(!out.optBoolean("nativeSynthesis")||taskInference)
        val modelBlocked=NativeSensitiveInput.protectedMaterial(q)
        val inferenceBlocked=if(modernPoolRequested)modelBlocked else NativeSensitiveInput.detected(q)
        val privateContext=NativeSensitiveInput.detected(q)||out.optString("episodicContext").isNotBlank()||out.optString("memoryNotes").isNotBlank()||
            out.optString("summary").isNotBlank()||out.optString("documentText").isNotBlank()||
            (out.optJSONArray("history")?.length()?:0)>0||
            (out.optJSONArray("thoughtLedger")?.length()?:0)>0||
            (out.optJSONArray("media")?.length()?:0)>0||(out.optJSONArray("fileUploads")?.length()?:0)>0
        val purpose=when{
            out.optBoolean("nativeBenchmark")->"benchmark"
            out.has("semanticQuery")->"semantic"
            out.optBoolean("providerStatus")||out.optBoolean("probe")->"health"
            out.optBoolean("summarize")->"summary"
            out.optBoolean("reflection")->"reflection"
            else->"chat"
        }
        // Attachment admission is typed; text in the prompt is not a
        // format, provider, tool or recipient selection for the answer.
        val selectedContext=hasDocument||hasMedia
        val typedAttachmentGrant=(out.optString("documentText").isBlank()||out.optBoolean("documentFallbackConsent"))&&
            (!(hasMedia||(out.optJSONArray("fileUploads")?.length()?:0)>0)||out.optBoolean("imageFallbackConsent"))
        val attachmentResponse=(personalTextTransport||modernPoolRequested&&typedAttachmentGrant)&&selectedContext&&purpose=="chat"&&
            !out.optBoolean("nativeSynthesis")&&!out.optBoolean("calculatorOnly")&&
            !q.trimStart().startsWith("/")&&out.optString("episodicContext").isBlank()
        // The provider decides what a turn needs through the structured intent route; the plan only carries
        // protocol facts. The gateway reads a field that is missing from it as the neutral value.
        val task=if(purpose=="chat")"general" else purpose
        val effort=if(purpose=="chat")NativeCognitivePlan.effortFor(out.optString("thoughtMode")) else "low"
        // Consent covers the full selected text context (including memory, summary and history).
        // Keep the separate document/media/archive/synthesis routes and sensitive current input unchanged.
        val textContextGrant=out.optBoolean("contextFallback")&&purpose=="chat"&&!out.optBoolean("nativeSynthesis")&&!inferenceBlocked&&out.optString("episodicContext").isBlank()&&out.optString("documentText").isBlank()&&(out.optJSONArray("media")?.length()?:0)==0&&(out.optJSONArray("fileUploads")?.length()?:0)==0
        val images=out.optJSONArray("media")
        val imageConsent=purpose=="chat"&&out.optBoolean("imageFallbackConsent")&&!inferenceBlocked&&!out.optBoolean("nativeSynthesis")&&out.optString("episodicContext").isBlank()&&out.optString("documentText").isBlank()&&(out.optJSONArray("fileUploads")?.length()?:0)==0&&images!=null&&images.length() in 1..3&&(0 until images.length()).all{index->images.optJSONObject(index)?.let{item->item.optString("mimeType") in setOf("image/jpeg","image/png","image/webp")&&item.optString("data").length in 4..4_800_000}==true}
        val document=out.optString("documentText")
        val documentConsent=out.optBoolean("documentFallbackConsent")&&purpose=="chat"&&!out.optBoolean("nativeSynthesis")&&!inferenceBlocked&&document.isNotBlank()&&document.length<=40000&&!(if(modernPoolRequested)NativeSensitiveInput.protectedMaterial(document) else NativeSensitiveInput.detected(document))&&out.optString("episodicContext").isBlank()&&(images?.length()?:0)==0&&(out.optJSONArray("fileUploads")?.length()?:0)==0
        val requestedMemoryProvider=out.optString("memoryProposalProvider")
        val pinnedMemoryProposal=requestedMemoryProvider.isNotBlank()
        val memoryProposalPool=out.optBoolean("memoryProposalPool")
        if(memoryProposalPool)require(!pinnedMemoryProposal&&out.optBoolean("nativeSynthesis")&&purpose=="chat"&&!modelBlocked&&
            !hasDocument&&!hasMedia&&out.optString("episodicContext").isBlank()&&
            out.optString("memoryNotes").isBlank()&&out.optString("summary").isBlank()&&
            (out.optJSONArray("history")?.length()?:0)==0&&(out.optJSONArray("thoughtLedger")?.length()?:0)==0&&
            !out.optBoolean("contextFallback")){"Invalid cooperative memory proposal scope."}
        if(pinnedMemoryProposal)require(out.optBoolean("nativeSynthesis")&&purpose=="chat"&&!modelBlocked&&
            !hasDocument&&!hasMedia&&out.optString("episodicContext").isBlank()&&
            out.optString("memoryNotes").isBlank()&&out.optString("summary").isBlank()&&
            (out.optJSONArray("history")?.length()?:0)==0&&(out.optJSONArray("thoughtLedger")?.length()?:0)==0&&
            requestedMemoryProvider in backgroundProviders){"Invalid isolated memory proposal route."}
        // Equal-pool protocol is scoped to ordinary Adaptive chat. Named
        // BYOK/local/connector recipients and internal embedding protocols
        // are independent, never alternate recipients of this payload.
        val equalPool=modernPoolRequested&&purpose=="chat"&&!pinnedMemoryProposal&&!memoryProposalPool
        val episode=out.optString("episodicContext")
        val maintenancePool=out.optBoolean("maintenancePool")&&purpose in setOf("summary","reflection")&&
            !hasDocument&&!hasMedia&&episode.isBlank()
        // Evaluate each independently authorized input scope once. A selected
        // attachment or Skill does not revoke permission for another scope.
        val ordinaryContext=out.optString("memoryNotes").isNotBlank()||out.optString("summary").isNotBlank()||
            (out.optJSONArray("history")?.length()?:0)>0||(out.optJSONArray("thoughtLedger")?.length()?:0)>0
        val hasInlineOrUploadedMedia=hasMedia||(out.optJSONArray("fileUploads")?.length()?:0)>0
        val modernAdmission=equalPool&&!modelBlocked&&
            (!ordinaryContext||out.optBoolean("contextFallback"))&&
            (episode.isBlank()||!NativeSensitiveInput.protectedMaterial(episode))&&
            (document.isBlank()||out.optBoolean("documentFallbackConsent")&&document.length<=40000&&!NativeSensitiveInput.protectedMaterial(document))&&
            (!hasInlineOrUploadedMedia||out.optBoolean("imageFallbackConsent")||imageConsent)
        val contextFallback=if(equalPool)modernAdmission&&out.optBoolean("contextFallback") else textContextGrant
        val providers=when {
            pinnedMemoryProposal->listOf(requestedMemoryProvider)
            memoryProposalPool->backgroundProviders.sorted()
            maintenancePool->backgroundProviders.sorted()
            equalPool&&!modernAdmission->emptyList()
            equalPool->memoryProposalProviders.sorted()
            imageConsent->memoryProposalProviders.sorted()
            purpose=="benchmark"->listOf(out.optString("benchmarkProvider","gemini")).filter{it in memoryProposalProviders}
            purpose=="semantic"->listOf("gemini") // the legacy embedding wire, not a chat preference
            (privateContext&&!contextFallback&&!documentConsent)||purpose in setOf("summary","reflection")->listOf("gemini") // historical protected recipient only
            else->memoryProposalProviders.toList()
        }
        // Permission to share a conversation is not permission to share a key or password that happens to be in it. A
        // personal provider was chosen by name and keeps the conversation as it is.
        var withheld=false
        if(!personalTextTransport&&(equalPool||maintenancePool||contextFallback)){
            fun clean(o:JSONObject,name:String){
                val text=o.opt(name) as? String?:return
                val kept=NativeSensitiveInput.redacted(text)
                if(kept!=text){withheld=true;o.put(name,kept)}
            }
            clean(out,"memoryNotes");clean(out,"summary")
            if(maintenancePool)clean(out,"question")
            for((rows,name) in listOf("history" to "content","thoughtLedger" to "idea"))out.optJSONArray(rows)?.let{list->
                (0 until list.length()).forEach{list.optJSONObject(it)?.let{row->clean(row,name)}}}
        }
        // A selected reference guide does not revoke an explicit public search request.
        // Send only the current public question/URL to research; never forward the guide.
        val suffixRoute=out.optJSONObject("adaptiveTaskRoute")
        val safeTextSuffix=out.optBoolean("textSuffix")&&taskInference&&out.optBoolean("nativeSynthesis")&&
            equalPool&&!hasDocument&&!hasMedia&&episode.isBlank()&&!out.optBoolean("webSearchEnabled",true)&&
            !out.optBoolean("nativeIntentRouting")&&!out.optBoolean("publicEvidence")&&
            suffixRoute!=null&&suffixRoute.optString("provider") in providers&&suffixRoute.optString("model").isNotBlank()&&
            !suffixRoute.optBoolean("direct")&&!suffixRoute.optBoolean("planTakeover")
        val providerManagedOutput=purpose=="chat"&&(!out.optBoolean("nativeSynthesis")||safeTextSuffix)&&!out.optBoolean("calculatorOnly")
        // The server stands elsewhere: a greeting must follow the clock of the person.
        if(purpose=="chat")out.put("timeZone",UserClock.zoneId()) else out.remove("timeZone")
        return out.put("nativeProtocol",VERSION).put("nativeReplyEnvelope",3).put("nativePlan",JSONObject()
            .put("purpose",purpose).put("task",task).put("effort",effort)
            .put("contextAnswerMode",if(attachmentResponse)"provider" else "legacy")
            .put("format",if(pinnedMemoryProposal||memoryProposalPool||maintenancePool&&purpose=="reflection")"json" else "default").put("preferredProvider",out.optString("preferredProvider").takeIf{it in providers}.orEmpty())
            .put("equalProviderPool",equalPool).put("maintenancePool",maintenancePool).put("memoryProposalPool",memoryProposalPool).put("contextFallback",contextFallback).put("reasoning",NativeCognitivePlan.reasoningFor(effort,out.optString("thoughtMode"))).put("outputBudgetMode",if(providerManagedOutput)"provider" else "bounded").put("outputBudget",if(providerManagedOutput)JSONObject.NULL else NativeCognitivePlan.budgetFor(effort))
            .apply{if(withheld)put("valuesWithheld",true)}
            .put("private",privateContext||purpose in setOf("summary","reflection","semantic","benchmark"))
            .put("providers",JSONArray(providers)))
    }
}
