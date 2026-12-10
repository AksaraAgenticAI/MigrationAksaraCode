package my.aksara.nativeapp.feature.voice

import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import my.aksara.nativeapp.BuildConfig
import my.aksara.nativeapp.core.network.BackendRoutes
import my.aksara.nativeapp.core.network.ChatApi
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** Explicit, isolated reuse of the existing gateway transcription route.
 * The caller must obtain consent for this particular file before invoking it.
 * No history, memory, provider credentials, or alternate provider fallback. */
internal object VoiceFileTranscription {
    const val MAX_BYTES=3_600_000
    fun eligible(file:File)=BuildConfig.NATIVE_CORE_ENABLED&&file.isFile&&file.length() in 1L..MAX_BYTES.toLong()
    internal fun payload(base64:String):JSONObject{
        require(base64.length in 4..4_800_000)
        return JSONObject().put("question","izin transkripsi groq")
            .put("contextFallback",false).put("mediaFallback",false)
            .put("media",JSONArray().put(JSONObject().put("mimeType","audio/mp4").put("data",base64)))
    }
    suspend fun transcribe(file:File,consented:Boolean):String{
        require(consented&&eligible(file)){"Audio is not eligible for explicit transcription"}
        val request=withContext(Dispatchers.IO){
            val bytes=file.inputStream().use{input->
                val output=java.io.ByteArrayOutputStream()
                val chunk=ByteArray(8192)
                while(true){val count=input.read(chunk);if(count<0)break;require(output.size()+count<=MAX_BYTES);output.write(chunk,0,count)}
                output.toByteArray()
            }
            require(bytes.size in 1..MAX_BYTES)
            payload(Base64.encodeToString(bytes,Base64.NO_WRAP))
        }
        val response=withTimeout(40_000L){ChatApi(BuildConfig.API_ORIGIN).post(BackendRoutes.CHAT,request)}
        val tools=response.optJSONArray("toolsUsed")?:JSONArray()
        check(response.optString("provider")=="groq"&&(0 until tools.length()).any{tools.optString(it)=="audio_transcription"})
        return response.optString("reply").trim().take(20000).also{check(it.isNotBlank())}
    }
}
