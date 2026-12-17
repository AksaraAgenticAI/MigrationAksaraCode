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
    internal fun begin() = nativeBegin()
    internal fun cancel(ticket: Long) = nativeCancel(ticket)
    internal fun end(ticket: Long) = nativeEnd(ticket)
    internal fun load(ticket: Long, path: ByteArray, context: Int, threads: Int) =
        nativeLoad(ticket, path, context, threads)
    internal fun generate(ticket: Long, prompt: ByteArray, maxOutput: Int, temperature: Float,
                          threads: Int, receiver: NativeTokenReceiver, chatTemplate: Boolean) =
        nativeGenerate(ticket, prompt, maxOutput, temperature, threads, receiver, chatTemplate)
    internal fun unload(ticket: Long) = nativeUnload(ticket)

    private external fun nativeBegin(): Long
    private external fun nativeCancel(ticket: Long)
    private external fun nativeEnd(ticket: Long)
    private external fun nativeLoad(ticket: Long, path: ByteArray, context: Int, threads: Int): Int
    private external fun nativeGenerate(ticket: Long, prompt: ByteArray, maxOutput: Int,
                                        temperature: Float, threads: Int, receiver: NativeTokenReceiver, chatTemplate: Boolean): ByteArray?
    private external fun nativeUnload(ticket: Long): Int
}

/** JNI invokes this public method by its stable JVM name on the inference thread. */
fun interface NativeTokenReceiver {
    fun onBytes(bytes: ByteArray): Boolean
    fun onProgress(stage:Int,promptTokens:Int,processedTokens:Int) {}
}
