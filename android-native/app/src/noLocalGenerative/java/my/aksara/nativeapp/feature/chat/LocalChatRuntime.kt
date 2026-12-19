package my.aksara.nativeapp.feature.chat

import android.app.Application

/** Fail closed in explicitly disabled diagnostic builds; no local runtime binary or remote fallback. */
internal object LocalChatRuntime {
    suspend fun legacyMemorySelected(app:Application):Boolean=false
    suspend fun models(app:Application):List<LocalModelUiRow> =
        LocalModelUiCatalog.read(app).candidates.map{LocalModelUiRow(it,status="Unavailable")}
    suspend fun download(app:Application,modelId:String,onProgress:(Long,Long)->Unit):String="Runtime unavailable"
    suspend fun activate(app:Application,modelId:String):String="Runtime unavailable"
    suspend fun deactivate(app:Application):String="Runtime unavailable"
    suspend fun remove(app:Application,modelId:String):String="Runtime unavailable"
    suspend fun memoryProposal(app:Application,prompt:String):String?=null
    suspend fun memoryBatchProposal(app:Application,rows:List<Pair<String,String>>):Pair<List<String>,String>?=null
    suspend fun generate(app: Application, promptForContext: (Int)->String,onPhase:(String)->Unit={}, onDelta: (String) -> Unit): LocalChatRoute.Result =
        LocalChatRoute.Result(error = "Local Generative belum diaktifkan dalam build ini. Tiada permintaan dihantar ke cloud.")
}
