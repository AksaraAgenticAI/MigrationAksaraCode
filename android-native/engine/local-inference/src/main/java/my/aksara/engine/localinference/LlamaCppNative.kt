package my.aksara.engine.localinference

/**
 * Optional native capability probe. It does not load models or start inference.
 * The app must explicitly include the local-inference AAR before calling this.
 */
object LlamaCppNative {
    private val loaded: Boolean by lazy {
        runCatching { System.loadLibrary("aksara_local_inference_jni") }.isSuccess
    }

    fun isAvailable(): Boolean = loaded

    fun systemInfoOrNull(): String? =
        if (loaded) runCatching { nativeSystemInfo() }.getOrNull() else null

    private external fun nativeSystemInfo(): String
}
