package my.aksara.engine.localinference

import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.net.URI
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** Only explicitly reviewed immutable entries may be selected or downloaded.
 * The production catalog can remain empty until the owner approves models. */
class LocalModelCatalog(manifests: Collection<LocalModelManifest>) {
    private val entries = manifests.toList()
    init {
        require(entries.all { it.valid() && LocalModelDownload.isPinnedSource(it) })
        require(entries.map { it.modelId }.distinct().size == entries.size)
        require(entries.map { it.sha256.lowercase(Locale.ROOT) }.distinct().size == entries.size)
    }
    fun available(): List<LocalModelManifest> = entries.toList()
    internal fun find(id: String): LocalModelManifest? = entries.firstOrNull { it.modelId == id }
}

data class LocalModelState(val manifest: LocalModelManifest, val installed: Boolean, val selected: Boolean)

/** No UI, background jobs, arbitrary URL entry or automatic model activation.
 * One writer for catalog-managed models, coordinated with the chat owner. */
class LocalModelManager(private val root: File, private val catalog: LocalModelCatalog) {
    companion object { private val lock = Mutex() }
    private val directory get() = root.canonicalFile
    private val selection get() = File(directory, "selected-model-v1")
    private fun descriptor(manifest: LocalModelManifest) = LocalModelDescriptor(
        File(directory, manifest.sha256.lowercase(Locale.ROOT) + ".gguf").path,
        manifest.sha256.lowercase(Locale.ROOT), manifest.contextTokens)
    private fun key(manifest: LocalModelManifest) =
        manifest.modelId + "\n" + manifest.immutableRevision.lowercase(Locale.ROOT) + "\n" +
            manifest.sha256.lowercase(Locale.ROOT) + "\n" + manifest.contextTokens
    private fun present(manifest: LocalModelManifest): Boolean {
        val file = File(descriptor(manifest).absolutePath)
        return file.canonicalFile == file.absoluteFile && file.isFile && file.length() == manifest.bytes
    }
    private fun selectedManifest(): LocalModelManifest? {
        val file = selection
        if (file.canonicalFile != file.absoluteFile || !file.isFile || file.length() !in 1L..512L) return null
        val value = file.readText(Charsets.UTF_8)
        return catalog.available().firstOrNull { key(it) == value && present(it) }
    }

    suspend fun states(): List<LocalModelState> = lock.withLock {
        withContext(Dispatchers.IO) {
            val selected = selectedManifest()
            catalog.available().map { LocalModelState(it, present(it), it == selected) }
        }
    }

    /** Persisted selection is metadata, not proof of integrity. The CPU engine
     * still verifies the complete file on every load before opening native code. */
    suspend fun selectedDescriptor(): LocalModelDescriptor? = lock.withLock {
        withContext(Dispatchers.IO) {
            try { selectedManifest()?.let(::descriptor) }
            catch (_: java.io.IOException) { null }
            catch (_: SecurityException) { null }
        }
    }

    /** Memory ON permits local processing of ordinary eligible owner statements.
     * Reuse a user-installed approved model without activating it for chat.
     * The native engine still verifies the entire artifact before every load.
     * Selection, download and removal state are not modified here. */
    suspend fun installedDescriptorForMemory(excludedSha256:Set<String> = emptySet()): LocalModelDescriptor? = lock.withLock {
        withContext(Dispatchers.IO) {
            try {
                catalog.available().filter{it.sha256.lowercase(Locale.ROOT) !in excludedSha256 && present(it)}
                    .minWithOrNull(compareBy<LocalModelManifest> { it.bytes }.thenBy { it.modelId })
                    ?.let(::descriptor)
            } catch (_: java.io.IOException) { null }
              catch (_: SecurityException) { null }
        }
    }

    suspend fun download(modelId: String, onProgress: (Long, Long) -> Unit = { _, _ -> }):
        LocalInferenceResult<LocalModelDescriptor> =
        lock.withLock {
            val manifest=catalog.find(modelId)?:return@withLock LocalInferenceResult.Failure(LocalInferenceError.INVALID_MODEL)
            val store=LocalModelStore(directory)
            suspend fun transfer()=store.downloadApproved(manifest,onProgress){offset->LocalModelDownload.openRange(manifest,offset)}
            try{
                var result=transfer()
                repeat(2){attempt->
                    val failure=result as? LocalInferenceResult.Failure
                    if(failure?.message?.startsWith("Transfer interrupted.")!=true&&failure?.message?.startsWith("Transfer incomplete.")!=true)
                        return@withLock result
                    kotlinx.coroutines.delay(1000L*(attempt+1))
                    result=transfer()
                }
                result
            }catch(e:CancellationException){
                withContext(kotlinx.coroutines.NonCancellable+Dispatchers.IO){
                    val partial=File(directory,".partial-"+manifest.sha256.lowercase(Locale.ROOT)+".gguf")
                    if(partial.canonicalFile==partial.absoluteFile)partial.delete()
                }
                throw e
            }
        }

    // Internal injection is used only by deterministic JVM tests. Network callers
    // use the pinned, restricted HTTPS implementation above.
    internal suspend fun install(modelId: String, onProgress: (Long, Long) -> Unit,
                                 open: (LocalModelManifest) -> InputStream): LocalInferenceResult<LocalModelDescriptor> =
        lock.withLock {
            val manifest = catalog.find(modelId)
                ?: return@withLock LocalInferenceResult.Failure(LocalInferenceError.INVALID_MODEL)
            LocalModelStore(directory).importApproved(manifest, onProgress) { open(manifest) }
        }

    suspend fun select(modelId: String): LocalInferenceResult<Unit> = lock.withLock {
        withContext(Dispatchers.IO) {
            val manifest = catalog.find(modelId)
                ?: return@withContext LocalInferenceResult.Failure(LocalInferenceError.INVALID_MODEL)
            val verified = LocalModelAdmission.verify(directory, descriptor(manifest)) { ensureActive() }
            if (verified?.bytes != manifest.bytes)
                return@withContext LocalInferenceResult.Failure(LocalInferenceError.INVALID_MODEL)
            try {
                if (selection.exists() && selection.canonicalFile != selection.absoluteFile)
                    return@withContext LocalInferenceResult.Failure(LocalInferenceError.INVALID_MODEL)
                val tmp = File.createTempFile(".selection-", ".tmp", directory)
                try {
                    FileOutputStream(tmp).use { output ->
                        output.write(key(manifest).toByteArray(Charsets.UTF_8))
                        output.fd.sync()
                    }
                    ensureActive()
                    Files.move(tmp.toPath(), selection.toPath(), StandardCopyOption.ATOMIC_MOVE,
                        StandardCopyOption.REPLACE_EXISTING)
                } finally { tmp.delete() }
                LocalInferenceResult.Success(Unit)
            } catch (e: CancellationException) { throw e }
              catch (_: java.io.IOException) { LocalInferenceResult.Failure(LocalInferenceError.INTERNAL) }
              catch (_: SecurityException) { LocalInferenceResult.Failure(LocalInferenceError.INTERNAL) }
        }
    }

    suspend fun clearSelection(): LocalInferenceResult<Unit> = lock.withLock {
        withContext(Dispatchers.IO) {
            try {
                if (selection.canonicalFile != selection.absoluteFile)
                    return@withContext LocalInferenceResult.Failure(LocalInferenceError.INVALID_MODEL)
                if (!selection.exists() || selection.delete()) LocalInferenceResult.Success(Unit)
                else LocalInferenceResult.Failure(LocalInferenceError.INTERNAL)
            } catch (_: java.io.IOException) { LocalInferenceResult.Failure(LocalInferenceError.INTERNAL) }
              catch (_: SecurityException) { LocalInferenceResult.Failure(LocalInferenceError.INTERNAL) }
        }
    }

    /** The caller must hold the existing runtime owner while changing installed
     * files. A selected model must be explicitly deselected before removal. */
    suspend fun remove(modelId: String): LocalInferenceResult<Unit> = lock.withLock {
        withContext(Dispatchers.IO) {
            val manifest = catalog.find(modelId)
                ?: return@withContext LocalInferenceResult.Failure(LocalInferenceError.INVALID_MODEL)
            try {
                // Check persisted selection even if the selected file is damaged.
                val selected = selection
                if (selected.canonicalFile != selected.absoluteFile ||
                    (selected.isFile && selected.length() in 1L..512L &&
                        selected.readText(Charsets.UTF_8) == key(manifest)))
                    return@withContext LocalInferenceResult.Failure(LocalInferenceError.INVALID_MODEL, "Deselect model first")
                val target = File(descriptor(manifest).absolutePath)
                if (target.canonicalFile != target.absoluteFile)
                    return@withContext LocalInferenceResult.Failure(LocalInferenceError.INVALID_MODEL)
                val partial=File(directory,".partial-"+manifest.sha256.lowercase(Locale.ROOT)+".gguf")
                if(partial.canonicalFile!=partial.absoluteFile||partial.exists()&&!partial.delete())
                    return@withContext LocalInferenceResult.Failure(LocalInferenceError.INTERNAL)
                if (!target.exists() || target.isFile && target.delete()) LocalInferenceResult.Success(Unit)
                else LocalInferenceResult.Failure(LocalInferenceError.INTERNAL)
            } catch (_: java.io.IOException) { LocalInferenceResult.Failure(LocalInferenceError.INTERNAL) }
              catch (_: SecurityException) { LocalInferenceResult.Failure(LocalInferenceError.INTERNAL) }
        }
    }
}
