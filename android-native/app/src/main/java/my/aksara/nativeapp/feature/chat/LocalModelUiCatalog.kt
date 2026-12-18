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
internal data class LocalModelCatalogSnapshot(val candidates:List<LocalModelCandidate>,val legacyMemory:LocalModelCandidate?)
internal data class LocalModelUiRow(val candidate:LocalModelCandidate,val installed:Boolean=false,
    val selected:Boolean=false,val available:Boolean=false,val status:String="Evaluating")

/** One immutable manifest shared by the UI and the exact model evaluation job.
 * No remote catalog override or model bytes in the APK. */
internal object LocalModelUiCatalog {
    private const val ASSET="local-model-candidates.json"
    fun parse(raw:String):LocalModelCatalogSnapshot {
        val json=JSONObject(raw)
        require(json.getInt("schema")==1)
        require(json.getString("status")=="evaluation-only")
        val models=json.getJSONArray("models")
        require(models.length()==1)
        val askesis=parseCandidate(models.getJSONObject(0))
        require(askesis.id==ASKESIS_ID)
        val legacy=json.optJSONObject("legacyMemory")?.let(::parseCandidate)
        require(legacy==null||legacy.id=="qwen35-08b")
        return LocalModelCatalogSnapshot(listOf(askesis),legacy)
    }

    const val ASKESIS_ID="askesis-135m"
    const val ASKESIS_DISPLAY_NAME="Askesis 135M Instruct"
    private fun parseCandidate(row:JSONObject):LocalModelCandidate {
        val candidate=LocalModelCandidate(row.getString("id"),row.getString("name"),row.getString("tier"),
            row.getString("repo"),row.getString("file"),row.getString("revision"),row.getString("sha256"),
            row.getLong("bytes"),row.getString("license"),row.getInt("contextTokens"))
        require(candidate.bytes in 24L..(4L*1024*1024*1024)&&candidate.contextTokens in 512..2048&&
            validArtifactName(candidate.repository,candidate.filename,candidate.revision,candidate.sha256))
        return candidate
    }

    internal fun validArtifactName(repository:String, filename:String, revision:String, sha256:String):Boolean {
        fun hex(value:String,size:Int) = value.length==size&&value.all{it in '0'..'9'||it in 'a'..'f'}
        fun segment(value:String) = value.isNotEmpty()&&value.all{
            it in 'A'..'Z'||it in 'a'..'z'||it in '0'..'9'||it=='.'||it=='_'||it=='-'
        }
        val repo=repository.split('/')
        return repo.size==2&&repo.all(::segment)&&filename.endsWith(".gguf")&&
            segment(filename.removeSuffix(".gguf"))&&hex(revision,40)&&hex(sha256,64)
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
        if(!hasSelectionMarker(app))return false
        val adaptive=adaptiveSelected(app)
        // With a selected local model, airplane/offline does not need a command.
        // Preserve the user's explicit online BYOK/Hybrid and do not
        // reinterpret unknown connectivity as offline.
        val validatedNetwork=if(adaptive)null else runCatching {
            val cm=app.getSystemService(android.net.ConnectivityManager::class.java)
            cm?.let{
                it.getNetworkCapabilities(it.activeNetwork)
                    ?.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_VALIDATED)==true
            }
        }.getOrNull()
        return routesSelectedLocal(adaptive,validatedNetwork)
    }

    internal fun routesSelectedLocal(adaptive:Boolean,validatedNetwork:Boolean?):Boolean =
        adaptive||validatedNetwork==false

    fun hasSelectionMarker(app:Application):Boolean = File(app.noBackupFilesDir,"local-models-v1/selected-model-v1").exists()

    fun adaptiveSelected(app:Application):Boolean {
        if(!hasSelectionMarker(app))return false
        return runCatching{PersonalProviderVault(app).access().mode=="Adaptive"}.getOrDefault(true)
    }
}
