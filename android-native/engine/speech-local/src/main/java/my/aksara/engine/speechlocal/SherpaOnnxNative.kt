package my.aksara.engine.speechlocal

/**
 * Native runtime compatibility probe. It reports the ONNX Runtime version linked
 * into the sherpa C API; it does not load a speech model or capture audio.
 */
object SherpaOnnxNative {
    private val loaded: Boolean by lazy {
        runCatching { System.loadLibrary("aksara_speech_local_jni") }.isSuccess
    }

    fun isAvailable(): Boolean = loaded

    fun linkedOnnxRuntimeVersionOrNull(): String? =
        if (loaded) runCatching { nativeOnnxRuntimeVersion() }.getOrNull() else null

    /** Internal evaluation only; no app activation until complete archive admission and native testing. */
    internal fun evaluateQwen(root:String,pcm:FloatArray,threads:Int):String? =
        if(!loaded||pcm.size !in 1600..480000||threads !in 1..4)null else runCatching{
            nativeTranscribeQwen(root,pcm,threads)?.toString(Charsets.UTF_8)?.trim()?.takeIf{it.isNotBlank()}
        }.getOrNull()
    private external fun nativeTranscribeQwen(root:String,pcm:FloatArray,threads:Int):ByteArray?
    private external fun nativeOnnxRuntimeVersion(): String
}
