package my.aksara.nativeapp.feature.chat

import my.aksara.nativeapp.core.network.NativeActionDirective
import my.aksara.nativeapp.core.network.ChatApi
import my.aksara.nativeapp.core.network.BackendRoutes
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject

/** Model selects intent; the app retains authority over typed execution and permissions. */
internal object SemanticNativeActions {
    private val veto=Regex("""^\s*(?:(?:tolong|please|boleh kau)\s+)?(?:jangan|don't|do not|stop|cancel|batalkan|bukan nak|tak nak|cara|how to|tutorial|apa itu|what is|terangkan|explain|tulis prompt|buat prompt|write a prompt|write code|tulis kod|ubah imej|edit (?:the )?image|cari gambar|find (?:an? )?image)\b""",RegexOption.IGNORE_CASE)
    private val generationDenied=Regex("""\b(?:jangan|tak nak|tidak mahu|do not|don't|never|without|tanpa)\s+(?:(?:kau|anda|please|tolong)\s+)?(?:jana|generate|hasilkan|buat|create|draw|lukis|gambarkan|render)\b|\b(?:contoh|example|terangkan|explain|tutorial|panduan|cara|how to|prompt)\s+(?:untuk\s+|for\s+)?(?:jana|generate|hasilkan|buat|create|draw|lukis|gambarkan|render)\b""",RegexOption.IGNORE_CASE)
    // Only an explicit observation/research request can enter the personal
    // semantic preflight. The model cannot broaden this user-derived scope.
    private val observationVerb=Regex("""^\s*(?:(?:tolong|please|boleh kau|boleh tak kau|aku nak kau|can you)\s+)?(?:semak|periksa|tunjukkan|senaraikan|lihat|check|show|list|inspect|diagnose)\b""",RegexOption.IGNORE_CASE)
    private val noAction=Regex("""\b(?:jangan|tidak mahu|tak nak|don't|do not|never|without|tanpa|contoh|example|tutorial|panduan|how to)\b""",RegexOption.IGNORE_CASE)
    private val cues=linkedMapOf(
        "studio.history" to Regex("""\b(?:sejarah studio|galeri studio|studio history|studio gallery)\b""",RegexOption.IGNORE_CASE),
        "system.monitor" to Regex("""\b(?:ram|bateri|battery|storan|storage|thermal|suhu|status peranti|system monitor)\b""",RegexOption.IGNORE_CASE),
        "linux.inventory" to Regex("""\b(?:pakej linux|linux packages|linux inventory|tool linux|tools linux|status linux)\b""",RegexOption.IGNORE_CASE),
        "explorer.list" to Regex("""\b(?:fail workspace|folder workspace|workspace files|workspace folders|fail linux|folder linux)\b""",RegexOption.IGNORE_CASE),
        "provider.health" to Regex("""\b(?:status provider|provider health|diagnostik adaptive ai|adaptive ai status|sambungan provider)\b""",RegexOption.IGNORE_CASE),
        "deep_research" to Regex("""\b(?:kajian mendalam|deep research)\b""",RegexOption.IGNORE_CASE)
    )
    fun personalCandidate(question:String):String? {
        if(question.isBlank()||question.length>32_000||question.any{it.isISOControl()&&it!='\n'&&it!='\r'&&it!='\t'}||
            question.trimStart().startsWith("/")||veto.containsMatchIn(question)||noAction.containsMatchIn(question)||
            !observationVerb.containsMatchIn(question))return null
        return cues.filterValues{it.containsMatchIn(question)}.keys.singleOrNull()
    }
    fun personalPlan(action:NativeActionDirective,question:String):NativeRuntimePlanner.Plan? {
        val candidate=personalCandidate(question)?:return null
        if(action.action!=candidate)return null
        // Never let a model-supplied rewrite introduce data into public research.
        val validated=if(candidate=="deep_research")action.copy(prompt=question.trim())else action
        return plan(validated,question)
    }
    private fun authorizesVisualHandoff(question:String):Boolean =
        StudioIntent.prompt(question.replace(Regex("\\s+")," "),32_000)!=null||
                Regex("""^\s*(?:(?:aku nak kau|saya mahu|tolong|please|can you)\s+)?(?:gambarkan|lukiskan|draw|render)\s+.+$""",RegexOption.IGNORE_CASE).matches(question)

    // Advertise only already-authorized capability IDs, never arguments or context.
    // The executor still validates the actual directive against the current turn.
    fun allowedHandoffActions(question:String):List<String> {
        val explicit=NativeToolRouter.explicit(question)?.tool?.id
        val candidates=listOfNotNull(explicit,personalCandidate(question),
            "studio.generate".takeIf{authorizesVisualHandoff(question)}).distinct()
        return candidates.filter { id ->
            val scopeProbe=if(id=="studio.generate"||id=="deep_research")"scope" else ""
            authorizedHandoff(NativeActionDirective(id,scopeProbe,"",""),question)!=null
        }
    }

    /** A gateway handoff is a proposal, never user authorization. */
    fun authorizedHandoff(action:NativeActionDirective,question:String):NativeRuntimePlanner.Plan? {
        if(action.action=="studio.generate"){
            // Arbitrary text must not become image generation; explicit repeat is handled upstream.
            if(!authorizesVisualHandoff(question))return null
            return plan(action,question)
        }
        val explicit=NativeToolRouter.explicit(question)
        if(explicit!=null&&explicit.tool.id==action.action){
            if(plan(action,question)==null)return null
            return NativeRuntimePlanner.Plan(listOf(explicit))
        }
        return personalPlan(action,question)
    }
    fun plan(action:NativeActionDirective,question:String):NativeRuntimePlanner.Plan?{
        if(question.isBlank()||question.length>32_000||question.trimStart().startsWith("/")||veto.containsMatchIn(question))return null
        // A model directive cannot turn a quoted instruction, negative request
        // or request to explain a feature into an actual generation operation.
        if(action.action=="studio.generate"&&generationDenied.containsMatchIn(question))return null
        val tool=when(action.action){
            "studio.generate"->NativeToolRouter.Tool.STUDIO_GENERATE
            "studio.history"->NativeToolRouter.Tool.STUDIO
            "system.monitor"->NativeToolRouter.Tool.MONITOR
            "linux.inventory"->NativeToolRouter.Tool.LINUX
            "explorer.list"->NativeToolRouter.Tool.EXPLORER
            "provider.health"->NativeToolRouter.Tool.PROVIDER_HEALTH
            "deep_research"->NativeToolRouter.Tool.RESEARCH
            else->return null
        }
        val argument=if(tool in setOf(NativeToolRouter.Tool.STUDIO_GENERATE,NativeToolRouter.Tool.RESEARCH))action.prompt else ""
        if(tool in setOf(NativeToolRouter.Tool.STUDIO_GENERATE,NativeToolRouter.Tool.RESEARCH)&&(argument.isBlank()||argument.length>850||argument.any{it.isISOControl()}))return null
        return NativeRuntimePlanner.Plan(listOf(NativeToolRouter.Request(tool,argument)))
    }
    suspend fun resolve(api:ChatApi,question:String,priorImagePrompt:String="",allowContextFallback:Boolean=false):NativeActionDirective?=try{
        withTimeoutOrNull(13_000L){
            val payload=JSONObject().put("question",question).put("nativeIntentOnly",true).put("equalProviderPool",true).put("contextFallback",allowContextFallback)
            if(priorImagePrompt.isNotBlank())payload.put("nativeIntentImageContext",priorImagePrompt.take(850))
            val result=api.post(BackendRoutes.CHAT,payload)
            if(result.optString("intentStatus")=="resolved")NativeActionDirective.parse(result.optJSONObject("nativeAction"))else null
        }
    }catch(e:CancellationException){throw e}catch(_:Exception){null}
}
