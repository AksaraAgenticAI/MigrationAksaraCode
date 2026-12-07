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
    fun plan(action:NativeActionDirective,question:String):NativeRuntimePlanner.Plan?{
        if(question.isBlank()||question.length>1200||question.trimStart().startsWith("/")||veto.containsMatchIn(question))return null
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
            val payload=JSONObject().put("question",question).put("nativeIntentOnly",true).put("contextFallback",allowContextFallback)
            if(priorImagePrompt.isNotBlank())payload.put("nativeIntentImageContext",priorImagePrompt.take(850))
            val result=api.post(BackendRoutes.CHAT,payload)
            if(result.optString("intentStatus")=="resolved")NativeActionDirective.parse(result.optJSONObject("nativeAction"))else null
        }
    }catch(e:CancellationException){throw e}catch(_:Exception){null}
}
