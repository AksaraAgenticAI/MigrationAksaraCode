package my.aksara.nativeapp.feature.voice

import my.aksara.nativeapp.core.network.ChatApi
import my.aksara.nativeapp.core.network.ChatEvent
import my.aksara.nativeapp.core.network.NativeActionDirective
import my.aksara.nativeapp.core.network.NativeActionSchema
import my.aksara.nativeapp.feature.chat.AksaraNativeSystemBridge
import my.aksara.nativeapp.feature.chat.ChatWebSearchPreference
import my.aksara.nativeapp.feature.chat.LiveFactAction
import my.aksara.nativeapp.feature.chat.NativeRuntimePlanner
import my.aksara.nativeapp.feature.chat.SemanticNativeActions

/** Voice offers only its existing public, read-only actions through the shared native typed router.
 * A transcript cannot itself execute an action. The model proposes one using the common schema. */
internal object VoicePublicTools {
    val actions=listOf("today.crypto","today.github","live.weather","live.prayer")
    fun admits(action:NativeActionDirective,webSearchEnabled:Boolean=ChatWebSearchPreference.enabled()):Boolean=
        action.action in actions&&NativeActionSchema.validPrompt(action.action,action.prompt)&&
            (!action.action.startsWith("live.")||action.prompt.isNotBlank())&&
            SemanticNativeActions.webAllowed(action,webSearchEnabled)&&
            (if(action.action.startsWith("live."))LiveFactAction.request(action,null)!=null
            else SemanticNativeActions.request(action)!=null)

    suspend fun execute(action:NativeActionDirective,bridge:AksaraNativeSystemBridge,api:ChatApi):ChatEvent.Done? {
        if(!admits(action))return null
        if(action.action.startsWith("live."))return LiveFactAction.fetch(api,action,ChatWebSearchPreference.enabled())
        val request=SemanticNativeActions.request(action)?:return null
        return bridge.executePlan(NativeRuntimePlanner.Plan(listOf(request)))
    }
}
