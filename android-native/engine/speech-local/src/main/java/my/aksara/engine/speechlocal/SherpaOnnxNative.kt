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

    private external fun nativeOnnxRuntimeVersion(): String
}
