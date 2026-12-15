package my.aksara.nativeapp.core.network

import org.json.JSONObject
import org.json.JSONArray

/** Native request policy, separate from server-side Web intent and context selection.
 * Server accepts only bounded enum values; no arbitrary system prompt or model identifier. */
internal object NativeRequestPolicy {
    const val VERSION=1
    internal val memoryProposalProviders=setOf("gemini","groq","workers_ai","openrouter","sealion","crowllm","apisfreellm","nararouter")
    private val imageProviders=listOf("gemini","openrouter","groq","nararouter")
    private val inlineMediaTypes=setOf("image/jpeg","image/png","image/webp","audio/mpeg","audio/wav","audio/mp4","audio/ogg","audio/webm","video/mp4","video/webm","application/pdf")
    // Candidate list only; gateway checks current model catalogue and actual wire.
    private fun inlineMediaCandidates(media:JSONArray?,files:JSONArray?):List<String>{
        if((files?.length()?:0)>0||media==null||media.length() !in 1..4)return listOf("gemini")
        var total=0L
        val supported=(0 until media.length()).all{i->
            val row=media.optJSONObject(i)?:return@all false
            val data=row.optString("data")
            total+=data.length
            row.optString("mimeType") in inlineMediaTypes&&data.length in 4..5_200_000
        }
        return if(supported&&total<=5_133_332L)listOf("gemini","openrouter")else listOf("gemini")
    }

    private val technical=Regex("""\b(kod|code|kotlin|python|debug|build|compile|linux|gradle|programming|javascript|ralat|error|ujian|test)\b""",RegexOption.IGNORE_CASE)
    private val creative=Regex("""\b(puisi|sajak|caption|pantun|novel|cerpen|karya|puitis)\b""",RegexOption.IGNORE_CASE)
    private val hypothesis=Regex("""\b(hipotesis|andaian|what if|bagaimana jika|jika benar)\b""",RegexOption.IGNORE_CASE)
    private val detail=Regex("""\b(terperinci|mendalam|komprehensif|step by step|langkah demi langkah)\b""",RegexOption.IGNORE_CASE)
    private val critical=Regex("""\b(kritik|bantah|hujah|hipotesis|andaian|bandingkan|analisis|audit|why|kenapa|bagaimana)\b""",RegexOption.IGNORE_CASE)
    fun prepare(payload:JSONObject):JSONObject{
        val out=JSONObject(payload.toString())
        // Normalize only the exact legacy app-generated prompt, including retries.
        val original=out.optString("question").let{if(it.trim()=="CAMERA_VISION_SEARCH: Cari maklumat awam berdasarkan subjek utama dalam imej ini. Kenal pasti objek atau tempat yang dapat dikenal pasti secara visual, hasilkan pertanyaan carian awam yang ringkas tanpa maklumat peribadi, kemudian bentangkan sumber yang relevan.")"CAMERA_VISION_SEARCH: Cari maklumat awam berdasarkan subjek utama dalam imej ini. Kenal pasti objek atau tempat yang dapat dikenal pasti secara visual, hasilkan pertanyaan carian awam yang ringkas tanpa butiran identiti individu, kemudian bentangkan sumber yang relevan." else it}
        if(original!=out.optString("question"))out.put("question",original)
        val modernPoolRequested=out.optBoolean("equalProviderPool")&&!out.optBoolean("nativeSynthesis")
        val hasSelectedSkills=out.optString("skillContext").isNotBlank()
        val hasDocument=out.optString("documentText").isNotBlank()||(out.optJSONArray("fileUploads")?.length()?:0)>0
        val hasMedia=(out.optJSONArray("media")?.length()?:0)>0
        val cameraVisionSearchRequested = original.trim().startsWith("CAMERA_VISION_SEARCH:", ignoreCase = true)
        val q=NativeCognitivePlan.normalizeIntent(SaraRequestIdentity.body(if(cameraVisionSearchRequested) original.trim().substringAfter(":").trim() else original))
        val directUrl=Regex("""https://[^\s<>]+""").containsMatchIn(q)&&NativeCognitivePlan.requestsUrlRead(q)
        val webFollow=NativeCognitivePlan.requestsPreviousUrl(q)
        val pastUrl=out.optJSONArray("history")?.let{ h -> (0 until h.length()).reversed().any{ i -> h.optJSONObject(i)?.let{ it.optString("role")=="user"&&Regex("""https://[^\s<>]+""").containsMatchIn(it.optString("content")) }==true } }?:false
        val url=directUrl||webFollow&&pastUrl
        val modelBlocked=NativeSensitiveInput.protectedMaterial(q)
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
        val domain=NativeCognitivePlan.domain(q)
        val format=NativeCognitivePlan.format(q)
        val task=when{
            purpose!="chat"->purpose
            !NativeCognitivePlan.deniesSearch(q)&&(url||NativeCognitivePlan.requestsResearch(q)) && !out.optBoolean("nativeSynthesis")->"research"
            creative.containsMatchIn(q)->"creative"
            technical.containsMatchIn(q)||domain in setOf("coding","math","science")->"technical"
            critical.containsMatchIn(q)->"critical"
            else->"general"
        }
        val depth=NativeCognitivePlan.depth(q,out.optJSONArray("history"))
        // Manual guidance takes precedence over automatic task-specific playbooks.
        val skills=if(purpose=="chat")NativeCognitivePlan.skills(q,task,hasDocument,hasMedia)
            .filter{!hasSelectedSkills||it=="document"&&hasDocument}else emptyList()
        val coreSkills=if(purpose=="chat") NativeSkillRegistryV9.route(q,hasDocument,hasMedia,manualGuidance=hasSelectedSkills).map{it.id} else emptyList()
        val effort=if(purpose=="chat")NativeCognitivePlan.adaptiveEffort(q,task,depth,format,out.optString("thoughtMode")) else "low"
        val strategy=NativeCognitivePlan.plan(q,out.optJSONArray("history"),effort,out.optString("thoughtMode"))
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
        val equalPool=out.optBoolean("equalProviderPool")&&purpose=="chat"&&!out.optBoolean("nativeSynthesis")&&!pinnedMemoryProposal
        val episode=out.optString("episodicContext")
        val scopedTextGrant=equalPool&&!hasDocument&&!hasMedia&&!modelBlocked&&
            (hasSelectedSkills||episode.isNotBlank())&&(episode.isBlank()||q.startsWith("rujuk sesi lama:",true)&&!NativeSensitiveInput.protectedMaterial(episode))
        // Inline bytes can use a compatible transport; provider-owned upload receipts are not portable.
        val nativeMediaGrant=equalPool&&episode.isBlank()&&
            (hasMedia||(out.optJSONArray("fileUploads")?.length()?:0)>0)&&
            out.optBoolean("imageFallbackConsent")&&!modelBlocked&&
            (document.isBlank()||!NativeSensitiveInput.protectedMaterial(document))
        val maintenancePool=out.optBoolean("maintenancePool")&&purpose in setOf("summary","reflection")&&
            !hasSelectedSkills&&!hasDocument&&!hasMedia&&episode.isBlank()
        val contextFallback=textContextGrant||(equalPool&&out.optBoolean("contextFallback")&&(imageConsent||documentConsent||scopedTextGrant||nativeMediaGrant))
        // An attachment-only grant is not authorization for saved history or
        // memory. Require the text-context grant if either is present.
        val extraContext=hasSelectedSkills||out.optString("nativeIntentImageContext").isNotBlank()||
            out.optString("episodicContext").isNotBlank()||out.optString("memoryNotes").isNotBlank()||
            out.optString("summary").isNotBlank()||(out.optJSONArray("history")?.length()?:0)>0||
            (out.optJSONArray("thoughtLedger")?.length()?:0)>0
        val attachmentOnlyGrant=(imageConsent||documentConsent||nativeMediaGrant)&&!extraContext
        val ordinaryContext=out.optString("nativeIntentImageContext").isNotBlank()||
            out.optString("memoryNotes").isNotBlank()||out.optString("summary").isNotBlank()||
            (out.optJSONArray("history")?.length()?:0)>0||(out.optJSONArray("thoughtLedger")?.length()?:0)>0
        val scopeOnlyGrant=(scopedTextGrant||equalPool&&hasSelectedSkills&&(imageConsent||documentConsent||nativeMediaGrant))&&!ordinaryContext
        val standaloneGrant=equalPool&&!modelBlocked&&!extraContext&&!hasDocument&&!hasMedia
        val providers=when {
            pinnedMemoryProposal->listOf(requestedMemoryProvider)
            memoryProposalPool->memoryProposalProviders.sorted()
            maintenancePool->memoryProposalProviders.sorted()
            equalPool&&(modelBlocked||privateContext&&!contextFallback&&!attachmentOnlyGrant&&!scopeOnlyGrant&&!standaloneGrant)->emptyList()
            equalPool&&imageConsent->imageProviders
            equalPool&&nativeMediaGrant->inlineMediaCandidates(images,out.optJSONArray("fileUploads"))
            equalPool->memoryProposalProviders.sorted()
            imageConsent->imageProviders
            (privateContext&&!contextFallback&&!safeContextFallback&&!documentConsent)||purpose in setOf("summary","reflection","semantic","benchmark")->listOf("gemini")
            else->memoryProposalProviders.toList()
        }
        out.put("cameraVisionSearch", cameraVisionSearch)
        return out.put("nativeProtocol",VERSION).put("nativePlan",JSONObject()
            .put("purpose",purpose).put("task",task).put("effort",effort).put("visionSearch",cameraVisionSearch)
            .put("search",!hasSelectedSkills&&task=="research"&&(!privateContext||contextFallback)&&!NativeSensitiveInput.detected(q)&&out.optString("episodicContext").isBlank()&&out.optString("documentText").isBlank()&&(out.optJSONArray("media")?.length()?:0)==0&&(out.optJSONArray("fileUploads")?.length()?:0)==0&&purpose=="chat"&&!out.optBoolean("nativeSynthesis")&&!NativeCognitivePlan.deniesSearch(q))
            .put("publicQuery",if(!out.optBoolean("nativeSynthesis")&&!hasSelectedSkills&&purpose=="chat"&&!NativeSensitiveInput.detected(q)&&out.optString("episodicContext").isBlank()&&out.optString("documentText").isBlank()&&(out.optJSONArray("media")?.length()?:0)==0&&(out.optJSONArray("fileUploads")?.length()?:0)==0)strategy.publicQuery else JSONObject.NULL)
            .put("depth",depth).put("coreSkills",JSONArray(coreSkills)).put("skills",JSONArray(skills)).put("domain",domain).put("format",if(pinnedMemoryProposal||memoryProposalPool||maintenancePool&&purpose=="reflection")"json" else format).put("preferredProvider",out.optString("preferredProvider").takeIf{it in providers}.orEmpty())
            .put("equalProviderPool",equalPool).put("maintenancePool",maintenancePool).put("memoryProposalPool",memoryProposalPool).put("contextFallback",contextFallback).put("safeContextFallback",safeContextFallback).put("reasoning",strategy.reasoning).put("outputBudget",strategy.budget)
            .put("url",!hasSelectedSkills&&url&&!NativeSensitiveInput.detected(q)&&out.optString("episodicContext").isBlank()&&out.optString("documentText").isBlank()&&(out.optJSONArray("media")?.length()?:0)==0&&(out.optJSONArray("fileUploads")?.length()?:0)==0&&purpose=="chat"&&!out.optBoolean("nativeSynthesis")&&!NativeCognitivePlan.deniesSearch(q)).put("private",privateContext||purpose in setOf("summary","reflection","semantic","benchmark"))
            .put("hypothesis",purpose=="chat"&&hypothesis.containsMatchIn(q))
            .put("verify",!pinnedMemoryProposal&&!out.optBoolean("nativeSynthesis")&&!out.optBoolean("calculatorOnly")&&purpose=="chat"&&
                (if(equalPool)contextFallback&&!modelBlocked&&!hasSelectedSkills&&!hasDocument&&!hasMedia&&episode.isBlank()&&out.optString("nativeIntentImageContext").isBlank()
                 else !privateContext)&&effort=="high"&&task in setOf("technical","critical"))
            .put("providers",JSONArray(providers)))
    }
}
