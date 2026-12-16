package my.aksara.nativeapp.feature.chat

import android.content.Context

/** User-owned normal-chat web search setting. Explicit independent tools retain their own controls. */
internal object ChatWebSearchPreference {
    private const val STORE="aksara_chat_tools"
    private const val KEY="web_search_enabled"
    fun enabled(context:Context):Boolean =
        context.applicationContext.getSharedPreferences(STORE,Context.MODE_PRIVATE).getBoolean(KEY,true)
    fun set(context:Context,enabled:Boolean) {
        context.applicationContext.getSharedPreferences(STORE,Context.MODE_PRIVATE).edit().putBoolean(KEY,enabled).apply()
    }
}
