package my.aksara.nativeapp.feature.chat

import android.app.Application

/** Fail closed in the standard APK; no local runtime binary or remote fallback. */
internal object LocalChatRuntime {
    suspend fun generate(app: Application, prompt: String, onDelta: (String) -> Unit): LocalChatRoute.Result =
        LocalChatRoute.Result(error = "Local Generative belum diaktifkan dalam build ini. Tiada permintaan dihantar ke cloud.")
}
