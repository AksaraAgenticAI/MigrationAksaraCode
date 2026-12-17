package my.aksara.nativeapp.feature.chat

import android.app.Application
import android.content.Context
import java.io.File
import java.util.Locale
import my.aksara.nativeapp.core.network.PersonalProviderVault
import org.json.JSONObject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal data class LocalModelCandidate(val id:String,val name:String,val tier:String,
    val repository:String,val filename:String,val revision:String,val sha256:String,val bytes:Long,
    val license:String,val contextTokens:Int) {
    val url:String get()="https://huggingface.co/$repository/resolve/$revision/$filename"
    val sizeLabel:String get()=if(bytes>=1_000_000_000L)
        String.format(Locale.ROOT,"%.2f GB",bytes/1_000_000_000.0)
        else String.format(Locale.ROOT,"%.0f MB",bytes/1_000_000.0)
}
internal data class LocalModelCatalogSnapshot(val approved:Boolean,val candidates:List<LocalModelCandidate>)
internal data class LocalModelUiRow(val candidate:LocalModelCandidate,val installed:Boolean=false,
    val selected:Boolean=false,val available:Boolean=false,val status:String="Evaluating")

/** One immutable manifest shared by the UI and the exact model evaluation job.
 * No remote catalog override or model bytes in the APK. */
internal object LocalModelUiCatalog {
    private const val ASSET="local-model-candidates.json"
    fun parse(raw:String):LocalModelCatalogSnapshot {
        val json=JSONObject(raw)
        require(json.getInt("schema")==1)
        val status=json.getString("status")
        require(status in setOf("evaluation-only","approved"))
        val models=json.getJSONArray("models")
        require(models.length()==1)
        val rows=(0 until models.length()).map{index->
            val row=models.getJSONObject(index)
            LocalModelCandidate(row.getString("id"),row.getString("name"),row.getString("tier"),
                row.getString("repo"),row.getString("file"),row.getString("revision"),
                row.getString("sha256"),row.getLong("bytes"),row.getString("license"),row.getInt("contextTokens"))
        }
        require(rows.map{it.id}==listOf("qwen35-08b"))
        require(rows.all{it.bytes in 24L..(4L*1024*1024*1024)&&
            it.contextTokens in 512..2048&&it.revision.matches(Regex("[a-f0-9]{40}"))&&
            it.sha256.matches(Regex("[a-f0-9]{64}"))&&
            it.repository.matches(Regex("[A-Za-z0-9._-]+/[A-Za-z0-9._-]+"))&&
            it.filename.matches(Regex("[A-Za-z0-9._-]+[.]gguf"))})
        return LocalModelCatalogSnapshot(status=="approved",rows)
    }
    // Only the immutable APK manifest is cached. Selection and installed weights
    // are still read/verified by the existing model manager on every operation.
    @Volatile private var cachedManifest: LocalModelCatalogSnapshot? = null
    suspend fun read(context:Context):LocalModelCatalogSnapshot {
        cachedManifest?.let { return it }
        return withContext(Dispatchers.IO) {
            synchronized(this@LocalModelUiCatalog) {
                cachedManifest ?: context.applicationContext.assets.open(ASSET).bufferedReader().use {
                    val parsed = parse(it.readText())
                    parsed.copy(candidates = java.util.Collections.unmodifiableList(parsed.candidates))
                        .also { ready -> cachedManifest = ready }
                }
            }
        }
    }
    /** Keep the existing persisted selection as the only authority. A damaged
     * selection or unreadable access vault must never reinterpret a private
     * default-local request as cloud input. BYOK/Hybrid stay independent. */
    fun selectedForChat(app:Application):Boolean {
        val marker=File(app.noBackupFilesDir,"local-models-v1/selected-model-v1")
        if(!marker.exists())return false
        if(adaptiveSelected(app))return true
        // Preserve online BYOK/Hybrid selection, but an activated local model
        // can answer ordinary messages without network access.
        return runCatching {
            val cm=app.getSystemService(android.net.ConnectivityManager::class.java)
            val caps=cm?.getNetworkCapabilities(cm.activeNetwork)
            cm!=null&&(caps==null||!caps.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_VALIDATED))
        }.getOrDefault(false)
    }

    fun adaptiveSelected(app:Application):Boolean {
        val marker=File(app.noBackupFilesDir,"local-models-v1/selected-model-v1")
        if(!marker.exists())return false
        return runCatching{PersonalProviderVault(app).access().mode=="Adaptive"}.getOrDefault(true)
    }
}
