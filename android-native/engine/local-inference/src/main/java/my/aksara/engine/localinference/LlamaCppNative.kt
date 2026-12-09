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

    // Ticket creation precedes dispatch; cancellation cannot be lost between
    // coroutine cancellation and entry to native load/decode.
    internal external fun nativeBegin(): Long
    internal external fun nativeCancel(ticket: Long)
    internal external fun nativeEnd(ticket: Long)
    internal external fun nativeLoad(ticket: Long, path: ByteArray, context: Int, threads: Int): Int
    internal external fun nativeGenerate(ticket: Long, prompt: ByteArray, maxOutput: Int, temperature: Float): ByteArray?
    internal external fun nativeUnload(ticket: Long): Int
}
