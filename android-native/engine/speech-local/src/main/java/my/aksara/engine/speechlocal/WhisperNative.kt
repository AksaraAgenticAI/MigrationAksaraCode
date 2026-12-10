package my.aksara.engine.speechlocal

import java.util.concurrent.atomic.AtomicBoolean

/** Optional native build. Load success alone is not model approval. */
object WhisperNative {
    private val loaded by lazy{runCatching{System.loadLibrary("aksara_whisper_jni")}.isSuccess}
    fun available()=loaded
    fun transcribe(model:String,pcm:FloatArray,language:String,threads:Int,cancel:AtomicBoolean):String?{
        if(!loaded||pcm.size !in 1600..960000||threads !in 1..4||cancel.get())return null
        return runCatching{nativeTranscribe(model,pcm,language,threads,cancel)?.toString(Charsets.UTF_8)?.trim()?.takeIf{it.isNotBlank()}}.getOrNull()
    }
    private external fun nativeTranscribe(model:String,pcm:FloatArray,language:String,threads:Int,cancel:AtomicBoolean):ByteArray?
}
