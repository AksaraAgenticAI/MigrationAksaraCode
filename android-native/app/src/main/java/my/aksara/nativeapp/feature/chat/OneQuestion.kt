package my.aksara.nativeapp.feature.chat

import android.app.Application
import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import my.aksara.nativeapp.BuildConfig
import my.aksara.nativeapp.core.network.*
import org.json.JSONObject
import java.io.IOException

/**
 * One question outside a conversation. It goes to the model the user already chose for Chat and to no other, with no
 * history, memory, tools or web search, and nothing is stored.
 */
internal object OneQuestion {
    /** [mode]: a short verdict needs no long thought; an answer the owner reads follows their Thinking Mode. */
    fun payload(question:String,mode:String="cahaya"):JSONObject = ChatPayload.chatPayload(question,emptyList(),mode,"",false,"",emptyList())
        .put("nativeSynthesis",true).put("contextFallback",false).put("webSearchEnabled",false)

    /** The Adaptive route with the measurements and waits this phone keeps, so a provider that is resting is not asked again. */
    fun api(app:Context):ChatApi = ChatApi(BuildConfig.API_ORIGIN).withAdaptiveVault(app).withPublicInference(AdaptiveContextSharing.engine(app))

    /** One request without a stream through [api]; the gateway alone moves on when a provider refuses. */
    suspend fun ask(api:ChatApi,question:String):String = api.post(BackendRoutes.CHAT,payload(question)).optString("reply")

    /** The answer of the personal provider that is selected, or null when Adaptive answers. */
    suspend fun selected(app:Context,question:String,mode:String="cahaya"):String?{
        withContext(Dispatchers.IO){PersonalProviderVault(app).route(question)}?.let{(access,credential)->
            return NativeInferenceScheduler.runNetwork{PersonalInferenceSession(app,access,credential).post(payload(question,mode))}.optString("reply")
        }
        return null
    }

    /** The answer, with [onDelta] receiving its parts as they arrive when the route streams them. */
    suspend fun answer(app:Application,question:String,onDelta:(String)->Unit):String{
        // A model activated on this phone answers here, so the text never leaves it.
        if(LocalModelUiCatalog.selectedForChat(app)){
            val result=NativeInferenceScheduler.run{
                LocalChatRuntime.generate(app,{tokens->LocalChatRoute.prompt(question,emptyList(),"",false,contextTokens=tokens)},onDelta=onDelta)
            }
            return result.answer?.takeIf(String::isNotBlank)?:throw IOException(result.error?:"Local inference failed.")
        }
        val mode=withContext(Dispatchers.IO){NativeCognitivePlan.savedMode(app)}
        selected(app,question,mode)?.let{return it.ifBlank{throw IOException("The answer was empty.")}}
        var reply=""
        api(app).chat(payload(question,mode)).collect{event->
                if(event is ChatEvent.Delta)onDelta(event.text) else if(event is ChatEvent.Done)reply=event.reply
            }
        return reply.ifBlank{throw IOException("The answer was empty.")}
    }
}
