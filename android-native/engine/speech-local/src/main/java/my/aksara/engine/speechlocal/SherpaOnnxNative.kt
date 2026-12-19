package my.aksara.engine.speechlocal

/** Streaming CPU ASR. Each session is confined to its owning decoding coroutine. */
object SherpaOnnxNative {
    private val loaded by lazy {
        runCatching { System.loadLibrary("aksara_speech_local_jni") }.isSuccess
    }

    fun isAvailable(): Boolean = loaded
    fun linkedOnnxRuntimeVersionOrNull(): String? =
        if (loaded) runCatching { nativeOnnxRuntimeVersion() }.getOrNull() else null

    fun open(modelDirectory: String): Session {
        check(loaded) { "Sherpa runtime unavailable in this build" }
        val handle = nativeOpen(modelDirectory)
        check(handle != 0L) { "Could not load built-in speech model" }
        return Session(handle)
    }

    class Session internal constructor(private var handle: Long) : AutoCloseable {
        fun feed(samples: FloatArray, count: Int = samples.size) =
            check(handle != 0L && nativeFeed(handle, samples, count, false)) { "Sherpa audio decode failed" }

        fun finish() = check(handle != 0L && nativeFeed(handle, FloatArray(0), 0, true)) { "Sherpa final decode failed" }
        fun text(): String = nativeText(handle)?.decodeToString()?.trim().orEmpty()
        fun voiceActivity(samples: FloatArray, count: Int): Int = nativeActivity(handle, samples, count).also {
            check(it >= 0) { "Could not detect speech activity" }
        }
        fun resetUtterance() = check(nativeReset(handle)) { "Could not reset the speech decoder" }
        override fun close() {
            if (handle != 0L) nativeClose(handle)
            handle = 0
        }
    }

    private external fun nativeOnnxRuntimeVersion(): String
    private external fun nativeOpen(root: String): Long
    private external fun nativeFeed(handle: Long, pcm: FloatArray, count: Int, finish: Boolean): Boolean
    private external fun nativeText(handle: Long): ByteArray?
    private external fun nativeActivity(handle: Long, samples: FloatArray, count: Int): Int
    private external fun nativeReset(handle: Long): Boolean
    private external fun nativeClose(handle: Long)
}
