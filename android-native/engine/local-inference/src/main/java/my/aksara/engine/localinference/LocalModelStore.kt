package my.aksara.engine.localinference

import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Reviewed manifest supplied by the owner of model approval. These fields are
 * provenance receipts, not proof that a publisher or its license is trusted. */
data class LocalModelManifest(
    val modelId: String,
    val immutableRevision: String,
    val sourceUrl: String,
    val license: String,
    val sha256: String,
    val bytes: Long,
    val contextTokens: Int
) {
    internal fun valid(): Boolean =
        modelId.matches(Regex("[A-Za-z0-9._-]{1,100}")) &&
        immutableRevision.matches(Regex("[a-fA-F0-9]{40,64}")) &&
        license.matches(Regex("[A-Za-z0-9.+-]{1,80}")) &&
        sha256.matches(Regex("[a-fA-F0-9]{64}")) &&
        LocalResourceAdmission.requiredBytes(bytes, contextTokens) != null &&
        runCatching {
            val uri = java.net.URI(sourceUrl)
            uri.scheme == "https" && uri.host != null && uri.userInfo == null &&
                uri.query == null && uri.fragment == null && sourceUrl.length <= 2048
        }.getOrDefault(false)
}

/** Import only an explicitly selected stream. No network, overwrite, arbitrary
 * file name or automatic installation. Content-addressed files are immutable. */
class LocalModelStore(private val root: File) {
    companion object { private val importLock = Mutex() }

    suspend fun importApproved(manifest: LocalModelManifest, open: () -> InputStream): LocalInferenceResult<LocalModelDescriptor> =
        importApproved(manifest, { _, _ -> }, open)

    /** Progress is transfer progress, not a verified-installation signal. */
    suspend fun importApproved(manifest: LocalModelManifest, onProgress: (Long, Long) -> Unit,
                               open: () -> InputStream): LocalInferenceResult<LocalModelDescriptor> =
        importLock.withLock {
            withContext(Dispatchers.IO) {
                if (!manifest.valid()) return@withContext LocalInferenceResult.Failure(LocalInferenceError.INVALID_MODEL)
                var staging: File? = null
                try {
                    val canonical = root.canonicalFile
                    if (!canonical.isDirectory && !canonical.mkdirs())
                        return@withContext LocalInferenceResult.Failure(LocalInferenceError.INTERNAL)
                    val hash = manifest.sha256.lowercase(Locale.ROOT)
                    val target = File(canonical, "$hash.gguf")
                    val descriptor = LocalModelDescriptor(target.path, hash, manifest.contextTokens)
                    if (target.exists()) {
                        val verified = LocalModelAdmission.verify(canonical, descriptor) { ensureActive() }
                        if (verified?.bytes == manifest.bytes) onProgress(manifest.bytes, manifest.bytes)
                        return@withContext if (verified?.bytes == manifest.bytes) LocalInferenceResult.Success(descriptor)
                            else LocalInferenceResult.Failure(LocalInferenceError.INVALID_MODEL)
                    }
                    // Preserve 128 MiB disk headroom and refuse to consume an unknown-size stream.
                    if (canonical.usableSpace < manifest.bytes + 128L * 1024 * 1024)
                        return@withContext LocalInferenceResult.Failure(LocalInferenceError.INSUFFICIENT_MEMORY, "Insufficient model storage")
                    val tmp = File.createTempFile(".import-", ".gguf", canonical)
                    staging = tmp
                    var total = 0L
                    var reported = 0L
                    onProgress(0, manifest.bytes)
                    open().use { source ->
                        FileOutputStream(tmp).use { dest ->
                            val buffer = ByteArray(128 * 1024)
                            while (true) {
                                ensureActive()
                                val n = source.read(buffer)
                                if (n < 0) break
                                if (n == 0 || n.toLong() > manifest.bytes - total)
                                    return@withContext LocalInferenceResult.Failure(LocalInferenceError.INVALID_MODEL)
                                dest.write(buffer, 0, n)
                                total += n
                                if (total - reported >= 1024L * 1024 || total == manifest.bytes) {
                                    onProgress(total, manifest.bytes)
                                    reported = total
                                }
                            }
                            dest.fd.sync()
                        }
                    }
                    if (total != manifest.bytes ||
                        LocalModelAdmission.verify(canonical, descriptor.copy(absolutePath=tmp.path)) { ensureActive() }?.bytes != manifest.bytes)
                        return@withContext LocalInferenceResult.Failure(LocalInferenceError.INVALID_MODEL)
                    ensureActive()
                    // The private root has a single in-process writer. Do not expose
                    // staged files to the inference engine before atomic publication.
                    if (target.exists()) return@withContext LocalInferenceResult.Failure(LocalInferenceError.INVALID_MODEL)
                    Files.move(tmp.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE)
                    staging = null
                    LocalInferenceResult.Success(descriptor)
                } catch (e: kotlinx.coroutines.CancellationException) { throw e }
                  catch (e: java.io.IOException) { LocalInferenceResult.Failure(LocalInferenceError.INTERNAL) }
                  catch (e: SecurityException) { LocalInferenceResult.Failure(LocalInferenceError.INVALID_MODEL) }
                finally { staging?.delete() }
            }
        }
    /** Only user-initiated pinned downloads may keep an incomplete content-addressed file.
     * Never select a partial; explicit cancellation deletes it. A new gesture resumes
     * after network/process interruption, and final admission rehashes every byte. */
    internal suspend fun downloadApproved(manifest:LocalModelManifest,onProgress:(Long,Long)->Unit,
        open:(Long)->LocalModelDownload.Transfer):LocalInferenceResult<LocalModelDescriptor> = importLock.withLock {
        withContext(Dispatchers.IO){
            if(!manifest.valid()||!LocalModelDownload.isPinnedSource(manifest))
                return@withContext LocalInferenceResult.Failure(LocalInferenceError.INVALID_MODEL)
            val canonical=root.canonicalFile
            if(!canonical.isDirectory&&!canonical.mkdirs())
                return@withContext LocalInferenceResult.Failure(LocalInferenceError.INTERNAL)
            val hash=manifest.sha256.lowercase(Locale.ROOT)
            val target=File(canonical,"$hash.gguf")
            val partial=File(canonical,".partial-$hash.gguf")
            val descriptor=LocalModelDescriptor(target.path,hash,manifest.contextTokens)
            fun invalid():LocalInferenceResult<LocalModelDescriptor>{
                partial.delete()
                return LocalInferenceResult.Failure(LocalInferenceError.INVALID_MODEL)
            }
            try{
                if(target.canonicalFile!=target.absoluteFile||partial.canonicalFile!=partial.absoluteFile||
                    partial.exists()&&!partial.isFile)return@withContext LocalInferenceResult.Failure(LocalInferenceError.INVALID_MODEL)
                if(target.exists()){
                    if(LocalModelAdmission.verify(canonical,descriptor){ensureActive()}?.bytes!=manifest.bytes)
                        return@withContext LocalInferenceResult.Failure(LocalInferenceError.INVALID_MODEL)
                    partial.delete();onProgress(manifest.bytes,manifest.bytes)
                    return@withContext LocalInferenceResult.Success(descriptor)
                }
                var total=partial.length()
                if(total>manifest.bytes)return@withContext invalid()
                if(canonical.usableSpace<manifest.bytes-total+128L*1024*1024)
                    return@withContext LocalInferenceResult.Failure(LocalInferenceError.INSUFFICIENT_MEMORY,"Insufficient model storage")
                onProgress(total,manifest.bytes)
                if(total<manifest.bytes){
                    val transfer=open(total)
                    transfer.stream.use{source->
                        require(transfer.offset==0L||transfer.offset==total)
                        if(transfer.offset==0L)total=0L
                        if(canonical.usableSpace<manifest.bytes-total+128L*1024*1024)
                            return@withContext LocalInferenceResult.Failure(LocalInferenceError.INSUFFICIENT_MEMORY,"Insufficient model storage")
                        FileOutputStream(partial,transfer.offset>0).use{dest->
                            var reported=total
                            val buffer=ByteArray(128*1024)
                            onProgress(total,manifest.bytes)
                            while(true){
                                ensureActive()
                                val n=source.read(buffer)
                                if(n<0)break
                                if(n==0||n.toLong()>manifest.bytes-total)return@withContext invalid()
                                dest.write(buffer,0,n);total+=n
                                if(total-reported>=1024L*1024||total==manifest.bytes){
                                    onProgress(total,manifest.bytes);reported=total
                                }
                            }
                            dest.fd.sync()
                        }
                    }
                }
                if(total!=manifest.bytes)return@withContext LocalInferenceResult.Failure(LocalInferenceError.INTERNAL,"Transfer incomplete. Download again to resume.")
                if(LocalModelAdmission.verify(canonical,descriptor.copy(absolutePath=partial.path)){ensureActive()}?.bytes!=manifest.bytes)
                    return@withContext invalid()
                ensureActive()
                if(target.exists())return@withContext invalid()
                Files.move(partial.toPath(),target.toPath(),StandardCopyOption.ATOMIC_MOVE)
                LocalInferenceResult.Success(descriptor)
            }catch(e:kotlinx.coroutines.CancellationException){partial.delete();throw e}
            catch(_:java.io.IOException){
                try{ensureActive()}catch(e:kotlinx.coroutines.CancellationException){partial.delete();throw e}
                LocalInferenceResult.Failure(LocalInferenceError.INTERNAL,"Transfer interrupted. Download again to resume.")
            }
            catch(_:SecurityException){invalid()}
            catch(_:IllegalArgumentException){invalid()}
        }
    }

}
