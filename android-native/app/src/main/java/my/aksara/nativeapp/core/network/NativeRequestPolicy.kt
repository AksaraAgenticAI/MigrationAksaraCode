package my.aksara.nativeapp.core.network

import org.json.JSONObject
import org.json.JSONArray

/** Native request policy, separate from server-side Web intent and context selection.
 * Server accepts only bounded enum values; no arbitrary system prompt or model identifier. */
internal object NativeRequestPolicy {
    const val VERSION=1
    internal val memoryProposalProviders=AdaptiveCredentialProviders.chatIds
    // Advertise the complete registered chat pool. The gateway evaluates actual
    // wire compatibility, credentials, model evidence and receipt ownership.
    // Candidate membership never authorizes dispatch by itself.
    private val technical=Regex("""\b(kod|code|kotlin|python|debug|build|compile|linux|gradle|programming|javascript|ralat|error|ujian|test)\b""",RegexOption.IGNORE_CASE)
    private val creative=Regex("""\b(puisi|sajak|caption|pantun|novel|cerpen|karya|puitis)\b""",RegexOption.IGNORE_CASE)
    private val hypothesis=Regex("""\b(hipotesis|andaian|what if|bagaimana jika|jika benar)\b""",RegexOption.IGNORE_CASE)
    private val detail=Regex("""\b(terperinci|mendalam|komprehensif|step by step|langkah demi langkah)\b""",RegexOption.IGNORE_CASE)
    private val critical=Regex("""\b(kritik|bantah|hujah|hipotesis|andaian|bandingkan|analisis|audit|why|kenapa|bagaimana)\b""",RegexOption.IGNORE_CASE)
    fun prepare(payload:JSONObject,personalTextTransport:Boolean=false):JSONObject{
        val out=JSONObject(payload.toString())
        val webSearchEnabled=out.optBoolean("webSearchEnabled",true)
        // Normalize only the exact legacy app-generated prompt, including retries.
        val original=out.optString("question").let{if(it.trim()=="CAMERA_VISION_SEARCH: Cari maklumat awam berdasarkan subjek utama dalam imej ini. Kenal pasti objek atau tempat yang dapat dikenal pasti secara visual, hasilkan pertanyaan carian awam yang ringkas tanpa maklumat peribadi, kemudian bentangkan sumber yang relevan.")"CAMERA_VISION_SEARCH: Cari maklumat awam berdasarkan subjek utama dalam imej ini. Kenal pasti objek atau tempat yang dapat dikenal pasti secara visual, hasilkan pertanyaan carian awam yang ringkas tanpa butiran identiti individu, kemudian bentangkan sumber yang relevan." else it}
        if(original!=out.optString("question"))out.put("question",original)
        val taskInference=out.optBoolean("adaptiveTaskInference")
        val hasSelectedSkills=out.optString("skillContext").isNotBlank()
        val hasDocument=out.optString("documentText").isNotBlank()||(out.optJSONArray("fileUploads")?.length()?:0)>0
        val hasMedia=(out.optJSONArray("media")?.length()?:0)>0
        val cameraVisionSearchRequested = original.trim().startsWith("CAMERA_VISION_SEARCH:", ignoreCase = true)
        val q=NativeCognitivePlan.normalizeIntent(SaraRequestIdentity.body(if(cameraVisionSearchRequested) original.trim().substringAfter(":").trim() else original))
        // Upgrade an explicitly shared, selected legacy archive/guide to the existing
        // negotiated pool, never broaden a caller that explicitly disabled equalPool.
        val legacyEpisode=out.optString("episodicContext")
        val legacyDoc=out.optString("documentText")
        val legacyScopedGrant=!out.has("equalProviderPool")&&out.optBoolean("contextFallback")&&!out.optBoolean("nativeSynthesis")&&
            (legacyEpisode.isNotBlank()||hasSelectedSkills)&&!NativeSensitiveInput.blocksOrdinaryInference(q)&&
            (legacyEpisode.isBlank()||!NativeSensitiveInput.protectedMaterial(legacyEpisode))&&
            (legacyDoc.isBlank()||out.optBoolean("documentFallbackConsent")&&!NativeSensitiveInput.protectedMaterial(legacyDoc))&&
            (!hasMedia&&(out.optJSONArray("fileUploads")?.length()?:0)==0||out.optBoolean("imageFallbackConsent"))
        if(legacyScopedGrant)out.put("equalProviderPool",true)
        val modernPoolRequested=out.optBoolean("equalProviderPool")&&(!out.optBoolean("nativeSynthesis")||taskInference)
        val directUrl=Regex("""https://[^\s<>]+""").containsMatchIn(q)&&NativeCognitivePlan.requestsUrlRead(q)
        val webFollow=NativeCognitivePlan.requestsPreviousUrl(q)
        val pastUrl=out.optJSONArray("history")?.let{ h -> (0 until h.length()).reversed().any{ i -> h.optJSONObject(i)?.let{ it.optString("role")=="user"&&Regex("""https://[^\s<>]+""").containsMatchIn(it.optString("content")) }==true } }?:false
        val url=directUrl||webFollow&&pastUrl
        val modelBlocked=if(modernPoolRequested)NativeSensitiveInput.blocksOrdinaryInference(q) else NativeSensitiveInput.protectedMaterial(q)
        val inferenceBlocked=if(modernPoolRequested)modelBlocked else NativeSensitiveInput.detected(q)
        val privateContext=hasSelectedSkills||NativeSensitiveInput.detected(q)||out.optString("nativeIntentImageContext").isNotBlank()||out.optString("episodicContext").isNotBlank()||out.optString("memoryNotes").isNotBlank()||
            out.optString("summary").isNotBlank()||out.optString("documentText").isNotBlank()||
            (out.optJSONArray("history")?.length()?:0)>0||
            (out.optJSONArray("thoughtLedger")?.length()?:0)>0||
            (out.optJSONArray("media")?.length()?:0)>0||(out.optJSONArray("fileUploads")?.length()?:0)>0
        val purpose=when{
            out.optBoolean("nativeBenchmark")->"benchmark"
            out.has("semanticQuery")->"semantic"
            out.optBoolean("providerStatus")||out.optBoolean("probe")->"health"
            out.optBoolean("summarize")->"summary"
            q.startsWith("Semak contoh tugasan dan jawapan di bawah sebagai data")->"reflection"
            else->"chat"
        }
        // For plain text, the actual selected Direct/BYOK/Hybrid transport can use
        // the same ordinary-chat planning contract without enabling the Adaptive pool.
        // Special modes, selected skills, attachments and explicit link/tool work retain
        // their existing contracts; no change to credentials, permission or context share.
        val personalPlainText=personalTextTransport&&!hasSelectedSkills&&!hasDocument&&!hasMedia&&!url&&
            !original.trimStart().startsWith("/")&&out.optString("episodicContext").isBlank()
        // Attachment admission is typed; text in the prompt is not a
        // format, provider, tool or recipient selection for the answer.
        val selectedContext=hasDocument||hasMedia
        val typedAttachmentGrant=(out.optString("documentText").isBlank()||out.optBoolean("documentFallbackConsent"))&&
            (!(hasMedia||(out.optJSONArray("fileUploads")?.length()?:0)>0)||out.optBoolean("imageFallbackConsent"))
        val attachmentResponse=(personalTextTransport||modernPoolRequested&&typedAttachmentGrant)&&selectedContext&&purpose=="chat"&&
            !out.optBoolean("nativeSynthesis")&&!out.optBoolean("nativeIntentOnly")&&!out.optBoolean("calculatorOnly")&&
            !cameraVisionSearchRequested&&!original.trimStart().startsWith("/")&&legacyEpisode.isBlank()
        val semanticFirst=attachmentResponse||(modernPoolRequested||personalPlainText)&&purpose=="chat"&&
            out.optBoolean("nativeIntentRouting")&&!out.optBoolean("nativeIntentResolved")&&
            !out.optBoolean("nativeSynthesis")&&!cameraVisionSearchRequested
        val domain=if(semanticFirst)"general" else NativeCognitivePlan.domain(q)
        val format=if(semanticFirst)"default" else NativeCognitivePlan.format(q)
        val task=when{
            purpose!="chat"->purpose
            semanticFirst->"general"
            !NativeCognitivePlan.deniesSearch(q)&&(url||NativeCognitivePlan.requestsResearch(q)) && !out.optBoolean("nativeSynthesis")->"research"
            creative.containsMatchIn(q)->"creative"
            technical.containsMatchIn(q)||domain in setOf("coding","math","science")->"technical"
            critical.containsMatchIn(q)->"critical"
            else->"general"
        }
        val depth=if(semanticFirst)"normal" else NativeCognitivePlan.depth(q,out.optJSONArray("history"))
        // Manual guidance takes precedence over automatic task-specific playbooks.
        val skills=if(purpose=="chat"&&!semanticFirst)NativeCognitivePlan.skills(q,task,hasDocument,hasMedia)
            .filter{!hasSelectedSkills||it=="document"&&hasDocument}else emptyList()
        val coreSkills=if(purpose=="chat"&&!semanticFirst) NativeSkillRegistryV9.route(q,hasDocument,hasMedia,manualGuidance=hasSelectedSkills).map{it.id} else emptyList()
        val effort=if(semanticFirst)when(out.optString("thoughtMode")){"gelap"->"high";"cahaya"->"low";else->"medium"} else if(purpose=="chat")NativeCognitivePlan.adaptiveEffort(q,task,depth,format,out.optString("thoughtMode")) else "low"
        val strategy=if(semanticFirst)NativeCognitivePlan.Strategy(false,false,when(effort){"high"->4400;"medium"->2500;else->1600},null,"direct") else NativeCognitivePlan.plan(q,out.optJSONArray("history"),effort,out.optString("thoughtMode"))
        // Consent covers the full selected text context (including memory, summary and history).
        // Keep the separate document/media/archive/synthesis routes and sensitive current input unchanged.
        val textContextGrant=!hasSelectedSkills&&out.optBoolean("contextFallback")&&purpose=="chat"&&!out.optBoolean("nativeSynthesis")&&!inferenceBlocked&&out.optString("episodicContext").isBlank()&&out.optString("documentText").isBlank()&&(out.optJSONArray("media")?.length()?:0)==0&&(out.optJSONArray("fileUploads")?.length()?:0)==0
        val safeContextFallback=false
        val images=out.optJSONArray("media")
        val cameraVisionSearch = !hasSelectedSkills && cameraVisionSearchRequested && purpose=="chat" && images!=null && images.length() in 1..3 &&
            (0 until images.length()).all { index -> images.optJSONObject(index)?.let { item ->
                item.optString("mimeType") in setOf("image/jpeg","image/png","image/webp") && item.optString("data").length in 4..4_800_000
            } == true } && (out.optJSONArray("fileUploads")?.length()?:0)==0 && out.optString("documentText").isBlank() && !NativeSensitiveInput.detected(q)
        val imageConsent=(!hasSelectedSkills||modernPoolRequested)&&purpose=="chat"&&(out.optBoolean("imageFallbackConsent")||original.trim().startsWith("izin fallback imej:",ignoreCase=true)&&original.substringAfter(":").isNotBlank())&&!inferenceBlocked&&!out.optBoolean("nativeSynthesis")&&(format!="json"||cameraVisionSearch)&&out.optString("episodicContext").isBlank()&&out.optString("documentText").isBlank()&&(out.optJSONArray("fileUploads")?.length()?:0)==0&&images!=null&&images.length() in 1..3&&(0 until images.length()).all{index->images.optJSONObject(index)?.let{item->item.optString("mimeType") in setOf("image/jpeg","image/png","image/webp")&&item.optString("data").length in 4..4_800_000}==true}
        val document=out.optString("documentText")
        val documentConsent=out.optBoolean("documentFallbackConsent")&&(!hasSelectedSkills||modernPoolRequested)&&purpose=="chat"&&!out.optBoolean("nativeSynthesis")&&!inferenceBlocked&&document.isNotBlank()&&document.length<=40000&&!(if(modernPoolRequested)NativeSensitiveInput.protectedMaterial(document) else NativeSensitiveInput.detected(document))&&out.optString("episodicContext").isBlank()&&(images?.length()?:0)==0&&(out.optJSONArray("fileUploads")?.length()?:0)==0
        val requestedMemoryProvider=out.optString("memoryProposalProvider")
        val pinnedMemoryProposal=requestedMemoryProvider.isNotBlank()
        val memoryProposalPool=out.optBoolean("memoryProposalPool")
        if(memoryProposalPool)require(!pinnedMemoryProposal&&out.optBoolean("nativeSynthesis")&&purpose=="chat"&&!modelBlocked&&
            !hasSelectedSkills&&!hasDocument&&!hasMedia&&out.optString("episodicContext").isBlank()&&
            out.optString("nativeIntentImageContext").isBlank()&&out.optString("memoryNotes").isBlank()&&out.optString("summary").isBlank()&&
            (out.optJSONArray("history")?.length()?:0)==0&&(out.optJSONArray("thoughtLedger")?.length()?:0)==0&&
            !out.optBoolean("nativeIntentOnly")&&!out.optBoolean("contextFallback")){"Invalid cooperative memory proposal scope."}
        if(pinnedMemoryProposal)require(out.optBoolean("nativeSynthesis")&&purpose=="chat"&&!modelBlocked&&
            !hasSelectedSkills&&!hasDocument&&!hasMedia&&out.optString("episodicContext").isBlank()&&
            out.optString("nativeIntentImageContext").isBlank()&&out.optString("memoryNotes").isBlank()&&out.optString("summary").isBlank()&&
            (out.optJSONArray("history")?.length()?:0)==0&&(out.optJSONArray("thoughtLedger")?.length()?:0)==0&&
            requestedMemoryProvider in memoryProposalProviders){"Invalid isolated memory proposal route."}
        // Equal-pool protocol is scoped to ordinary Adaptive chat. Named
        // BYOK/local/connector recipients and internal embedding protocols
        // are independent, never alternate recipients of this payload.
        val equalPool=modernPoolRequested&&purpose=="chat"&&!pinnedMemoryProposal&&!memoryProposalPool
        val episode=out.optString("episodicContext")
        val maintenancePool=out.optBoolean("maintenancePool")&&purpose in setOf("summary","reflection")&&
            !hasSelectedSkills&&!hasDocument&&!hasMedia&&episode.isBlank()
        // Evaluate each independently authorized input scope once. A selected
        // attachment or Skill does not revoke permission for another scope.
        val ordinaryContext=out.optString("nativeIntentImageContext").isNotBlank()||
            out.optString("memoryNotes").isNotBlank()||out.optString("summary").isNotBlank()||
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
            memoryProposalPool->memoryProposalProviders.sorted()
            maintenancePool->memoryProposalProviders.sorted()
            equalPool&&!modernAdmission->emptyList()
            equalPool->memoryProposalProviders.sorted()
            imageConsent->memoryProposalProviders.sorted()
            purpose=="benchmark"->listOf(out.optString("benchmarkProvider","gemini")).filter{it in memoryProposalProviders}
            purpose=="semantic"->listOf("gemini") // the legacy embedding wire, not a chat preference
            (privateContext&&!contextFallback&&!safeContextFallback&&!documentConsent)||purpose in setOf("summary","reflection")->listOf("gemini") // historical protected recipient only
            else->memoryProposalProviders.toList()
        }
        // A selected reference guide does not revoke an explicit public search request.
        // Send only the current public question/URL to research; never forward the guide.
        val publicSkillResearch=hasSelectedSkills&&equalPool&&contextFallback&&!hasDocument&&!hasMedia&&episode.isBlank()&&!NativeSensitiveInput.detected(q)&&(directUrl||NativeCognitivePlan.requestsResearch(q))
        // An explicitly supplied public query is an independent grant for that query only.
        // The gateway constructs a separate research request without attachments or memory.
        val publicQuery=if(attachmentResponse)NativeCognitivePlan.explicitPublicQuery(q) else strategy.publicQuery
        val isolatedPublicQuery=publicQuery?.takeIf{webSearchEnabled&&purpose=="chat"&&!out.optBoolean("nativeSynthesis")&&
            !NativeSensitiveInput.detected(q)&&!NativeCognitivePlan.deniesSearch(q)}
        val providerManagedOutput=purpose=="chat"&&!out.optBoolean("nativeSynthesis")&&!out.optBoolean("nativeIntentOnly")&&!out.optBoolean("calculatorOnly")&&!cameraVisionSearch
        out.put("cameraVisionSearch", cameraVisionSearch)
        return out.put("nativeProtocol",VERSION).put("nativeReplyEnvelope",2).put("nativePlan",JSONObject()
            .put("purpose",purpose).put("task",task).put("effort",effort).put("visionSearch",cameraVisionSearch)
            .put("contextAnswerMode",if(attachmentResponse)"provider" else "legacy")
            .put("search",webSearchEnabled&&(isolatedPublicQuery!=null||(!hasSelectedSkills||publicSkillResearch)&&task=="research"&&(!privateContext||contextFallback)&&!NativeSensitiveInput.detected(q)&&out.optString("episodicContext").isBlank()&&out.optString("documentText").isBlank()&&(out.optJSONArray("media")?.length()?:0)==0&&(out.optJSONArray("fileUploads")?.length()?:0)==0&&purpose=="chat"&&!out.optBoolean("nativeSynthesis")&&!NativeCognitivePlan.deniesSearch(q)))
            .put("publicQuery",isolatedPublicQuery?:JSONObject.NULL)
            .put("depth",depth).put("coreSkills",JSONArray(coreSkills)).put("skills",JSONArray(skills)).put("domain",domain).put("format",if(pinnedMemoryProposal||memoryProposalPool||maintenancePool&&purpose=="reflection")"json" else format).put("preferredProvider",out.optString("preferredProvider").takeIf{it in providers}.orEmpty())
            .put("equalProviderPool",equalPool).put("maintenancePool",maintenancePool).put("memoryProposalPool",memoryProposalPool).put("contextFallback",contextFallback).put("safeContextFallback",safeContextFallback).put("reasoning",strategy.reasoning).put("outputBudgetMode",if(providerManagedOutput)"provider" else "bounded").put("outputBudget",if(providerManagedOutput)JSONObject.NULL else strategy.budget)
            .put("url",(!hasSelectedSkills||publicSkillResearch)&&url&&!NativeSensitiveInput.detected(q)&&out.optString("episodicContext").isBlank()&&out.optString("documentText").isBlank()&&(out.optJSONArray("media")?.length()?:0)==0&&(out.optJSONArray("fileUploads")?.length()?:0)==0&&purpose=="chat"&&!out.optBoolean("nativeSynthesis")&&!NativeCognitivePlan.deniesSearch(q)).put("private",privateContext||purpose in setOf("summary","reflection","semantic","benchmark"))
            .put("hypothesis",!semanticFirst&&purpose=="chat"&&hypothesis.containsMatchIn(q))
            .put("verify",!pinnedMemoryProposal&&!out.optBoolean("nativeSynthesis")&&!out.optBoolean("calculatorOnly")&&purpose=="chat"&&
                (if(equalPool)contextFallback&&!modelBlocked&&!hasSelectedSkills&&!hasDocument&&!hasMedia&&episode.isBlank()&&out.optString("nativeIntentImageContext").isBlank()
                 else !privateContext)&&effort=="high"&&task in setOf("technical","critical"))
            .put("providers",JSONArray(providers)))
    }
}
