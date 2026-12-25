package my.aksara.nativeapp.feature.chat

import android.app.Application
import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import my.aksara.nativeapp.BuildConfig
import my.aksara.nativeapp.core.network.*
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException

/**
 * One question outside a conversation. It goes to the model the user already chose for Chat and to no other, with no
 * history, memory, tools or web search, and nothing is stored.
 */
internal object OneQuestion {
    fun payload(question:String):JSONObject = WebBrainBridge.chatPayload(question,emptyList(),"cahaya","",false,"",emptyList())
        .put("nativeSynthesis",true).put("contextFallback",false).put("webSearchEnabled",false)

    /** The personal provider or ChatGPT plan that is selected, or null when Adaptive answers. */
    suspend fun selected(app:Context,question:String,role:String,onDelta:(String)->Unit={}):String?{
        withContext(Dispatchers.IO){PersonalProviderVault(app).route(question)}?.let{(access,credential)->
            return NativeInferenceScheduler.runNetwork{PersonalInferenceSession(app,access,credential).post(payload(question))}.optString("reply")
        }
        ChatGptTrialOwner.initialize(app)
        if(!ChatGptTrialOwner.routeSelected)return null
        if(ChatGptTrialOwner.blocked.isNotBlank())throw IOException(ChatGptTrialOwner.blocked)
        val input=JSONArray().put(JSONObject().put("role","developer").put("content",role))
            .put(JSONObject().put("role","user").put("content",question))
        return NativeInferenceScheduler.runNetwork{ChatGptTrialOwner.respondTurn(input,onDelta=onDelta)}.second.text
    }

    /** The answer, with [onDelta] receiving its parts as they arrive when the route streams them. */
    suspend fun answer(app:Application,question:String,role:String,onDelta:(String)->Unit):String{
        // A model activated on this phone answers here, so the text never leaves it.
        if(LocalModelUiCatalog.selectedForChat(app)){
            val result=NativeInferenceScheduler.run{
                LocalChatRuntime.generate(app,{tokens->LocalChatRoute.prompt(question,emptyList(),"",false,contextTokens=tokens)},onDelta=onDelta)
            }
            return result.answer?.takeIf(String::isNotBlank)?:throw IOException(result.error?:"Local inference failed.")
        }
        selected(app,question,role,onDelta)?.let{return it.ifBlank{throw IOException("The answer was empty.")}}
        var reply=""
        ChatApi(BuildConfig.API_ORIGIN).withAdaptiveVault(app).withPublicInference(AdaptiveContextSharing.engine(app))
            .chat(payload(question)).collect{event->
                if(event is ChatEvent.Delta)onDelta(event.text) else if(event is ChatEvent.Done)reply=event.reply
            }
        return reply.ifBlank{throw IOException("The answer was empty.")}
    }
}
