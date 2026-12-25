package my.aksara.nativeapp.feature.chat

import android.content.Context
import my.aksara.nativeapp.BuildConfig
import my.aksara.nativeapp.core.design.appText
import my.aksara.nativeapp.core.network.ChatApi
import my.aksara.nativeapp.core.network.BackendRoutes
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject

/** Explicit, fixed public fixtures; no conversation, memory, or attachments sent. */
internal class NativeThinkingBenchmark(context:Context){
    private val prefs=context.getSharedPreferences("native_thinking_benchmark",Context.MODE_PRIVATE)
    data class Row(val build:String,val mode:String,val fixture:String,val provider:String,val model:String,val status:String,val ms:Long)
    fun rows():List<Row> = runCatching{
        val a=JSONArray(prefs.getString("rows","[]")?:"[]")
        (0 until minOf(a.length(),80)).mapNotNull{i->a.optJSONObject(i)?.let{
            Row(it.optString("build"),it.optString("mode"),it.optString("fixture"),it.optString("provider"),it.optString("model"),it.optString("status"),it.optLong("ms"))
        }}
    }.getOrDefault(emptyList())
    private fun add(row:Row){
        val next=(rows()+row).takeLast(80)
        prefs.edit().putString("rows",JSONArray().apply{next.forEach{r->put(JSONObject().put("build",r.build).put("mode",r.mode).put("fixture",r.fixture).put("provider",r.provider).put("model",r.model).put("status",r.status).put("ms",r.ms))}}.toString()).apply()
    }
    fun clear(){prefs.edit().clear().apply()}
    suspend fun run(api:ChatApi,progress:(String,String)->Unit,keepHistory:Boolean):String{
        val fixtures=listOf(
            Triple("arithmetic-v1","Balas nombor sahaja: kira 37 darab 24.","888"),
            Triple("correction-v1","Dalam senarai ini 1=A, 2=B, 3=C. Pembetulan: nombor 2 menjadi D. Balas huruf pilihan nombor 2 sahaja.","D")
        )
        val results=mutableListOf<Row>()
        for(mode in thinkingModeIds)for((id,question,expected) in fixtures){
            val key="benchmark."+mode+"."+id
            progress(key,"running")
            val started=android.os.SystemClock.elapsedRealtime()
            val payload=JSONObject().put("question",question).put("thoughtMode",mode).put("history",JSONArray()).put("contextFallback",false).put("memoryNotes","").put("summary","")
            val response=try{withTimeoutOrNull(12_000L){api.post(BackendRoutes.CHAT,payload)}}catch(e:CancellationException){throw e}catch(_:Exception){null}
            val provider=response?.optString("provider").orEmpty().take(40)
            val model=response?.optString("model").orEmpty().take(100)
            val valid=provider in ProviderConnectionStatus.expected&&model.isNotBlank()
            val status=if(!valid)"Unavailable" else if(response?.optString("reply")?.trim()==expected)"LULUS" else "GAGAL"
            val row=Row(BuildConfig.SOURCE_COMMIT_SHA.take(12).ifBlank{"unknown"},mode,id,provider,model,status,android.os.SystemClock.elapsedRealtime()-started)
            results.add(row)
            if(keepHistory)add(row)
            progress(key,if(valid)"returned" else "unavailable")
        }
        return results.joinToString("\n"){r->thinkingModeLabel(r.mode)+" · "+r.fixture+" · "+(when(r.status){"LULUS"->appText("PASS","LULUS");"GAGAL"->appText("FAIL","GAGAL");else->r.status})+" · "+r.provider+" / "+r.model+" · "+r.ms+" ms"}+
            appText("\nA small test with exact answers; not an IQ score, nor a fair comparison between different models. Build history is kept only while memory is on.","\nUjian kecil dengan jawapan tepat; bukan skor IQ atau perbandingan adil jika model berbeza. Sejarah build disimpan hanya apabila memori ON.")
    }
}
