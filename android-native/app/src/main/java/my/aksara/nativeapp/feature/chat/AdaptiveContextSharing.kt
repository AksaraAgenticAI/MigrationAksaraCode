package my.aksara.nativeapp.feature.chat

import android.content.Context
import my.aksara.nativeapp.core.network.PublicInferenceEngine

/** Whether ordinary Adaptive chat may carry saved conversation and memory to the provider that answers.
 * Never a grant for Connector results, separately protected data or attachments, and it does not decide which
 * providers take part: all of them do. */
internal object AdaptiveContextSharing {
    // Earlier versions wrote the switch here. An OFF recorded then still holds.
    private const val STORE="aksara_adaptive_pool_approval"
    private const val KEY="ordinary_chat_pool_v1"
    private fun store(context:Context)=context.getSharedPreferences(STORE,Context.MODE_PRIVATE)
    fun allowed(context:Context):Boolean=store(context).getBoolean(KEY,true)
    fun set(context:Context,allowed:Boolean):Boolean=store(context).edit().putBoolean(KEY,allowed).commit()

    fun engine(context:Context):PublicInferenceEngine{
        val app=context.applicationContext
        val feedback=NativeQualityFeedback(app)
        return PublicInferenceEngine.shared(app,sharing={allowed(app)},ratings=feedback::ratings,
            ownerProvider={runCatching{IlmuConnection.PROVIDER in my.aksara.nativeapp.core.network.PersonalProviderVault(app).adaptiveRevisions()}.getOrDefault(false)})
    }
}
