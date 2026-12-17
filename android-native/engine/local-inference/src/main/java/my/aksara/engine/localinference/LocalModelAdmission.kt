package my.aksara.engine.localinference

import java.io.File
import java.security.MessageDigest
import java.util.Locale

/** A caller must supply an independently reviewed model digest. A matching digest
 * verifies bytes, not license or publisher trust. Only single-file private GGUFs. */
internal object LocalModelAdmission {
    internal const val MAX_MODEL_BYTES = 4L * 1024 * 1024 * 1024
    internal data class Verified(val file: File, val bytes: Long)
    fun verify(root: File, model: LocalModelDescriptor, checkCancelled: () -> Unit = {}): Verified? {
        if (model.contextTokens !in 512..2048 ||
            !model.expectedSha256.matches(Regex("[0-9a-fA-F]{64}"))) return null
        return try {
            checkCancelled()
            val requested = File(model.absolutePath)
            val privateRoot = root.canonicalFile
            val canonical = requested.canonicalFile
            if (!requested.isAbsolute || requested.absoluteFile != canonical ||
                !canonical.toPath().startsWith(privateRoot.toPath()) || canonical == privateRoot ||
                !canonical.isFile || !canonical.name.endsWith(".gguf", ignoreCase = true) ||
                Regex("-[0-9]{5}-of-[0-9]{5}\\.gguf$", RegexOption.IGNORE_CASE).containsMatchIn(canonical.name))
                return null
            val length = canonical.length()
            if (length !in 24L..MAX_MODEL_BYTES) return null
            val modified = canonical.lastModified()
            val digest = MessageDigest.getInstance("SHA-256")
            canonical.inputStream().buffered().use { input ->
                val header = ByteArray(8)
                var filled = 0
                while (filled < header.size) {
                    val n = input.read(header, filled, header.size - filled)
                    if (n <= 0) return null
                    filled += n
                }
                if (!header.copyOfRange(0, 4).contentEquals(byteArrayOf(71, 71, 85, 70)) ||
                    header[4].toInt() !in 2..3 || header.slice(5..7).any { it.toInt() != 0 }) return null
                digest.update(header)
                val buffer = ByteArray(128 * 1024)
                var read = 8L
                while (true) {
                    checkCancelled()
                    val n = input.read(buffer)
                    if (n < 0) break
                    read += n
                    if (read > length) return null
                    digest.update(buffer, 0, n)
                }
                if (read != length) return null
            }
            val actual = digest.digest().joinToString("") { "%02x".format(Locale.ROOT, it) }
            checkCancelled()
            if (actual != model.expectedSha256.lowercase(Locale.ROOT) ||
                canonical.length() != length || canonical.lastModified() != modified ||
                requested.canonicalFile != canonical) null else Verified(canonical, length)
        } catch (e: java.io.IOException) { null } catch (e: SecurityException) { null }
    }
}

data class LocalResourceSnapshot(
    val availableBytes: Long,
    val lowMemory: Boolean,
    /** Android PowerManager thermal status: 3 = severe. Null means unavailable. */
    val thermalStatus: Int?,
    val processors: Int
)

internal object LocalResourceAdmission {
    private const val MIB = 1024L * 1024
    // Conservative admission heuristic, not a measured KV/scratch requirement.
    // Actual model allocation still needs native checks and physical verification.
    fun requiredBytes(modelBytes: Long, contextTokens: Int, chatTrial:Boolean=false): Long? {
        if (modelBytes !in 24L..LocalModelAdmission.MAX_MODEL_BYTES || contextTokens !in 512..2048) return null
        // Opt-in chat experiment removes the two fixed 512 MiB reserves.
        // This remains an estimate, not measured model allocation; Android pressure,
        // thermal checks and actual native allocation failures remain authoritative.
        val contextReserve=contextTokens * 256L * 1024
        return modelBytes + contextReserve + if(chatTrial)0L else 1024 * MIB
    }
    fun threads(snapshot: LocalResourceSnapshot): Int? =
        if (snapshot.lowMemory || snapshot.thermalStatus == null ||
            snapshot.thermalStatus !in 0..2 || snapshot.processors < 1) null
        else snapshot.processors.coerceIn(1, if (snapshot.thermalStatus == 2) 2 else 4)

    fun admittedContext(modelBytes:Long, requestedContext:Int, snapshot:LocalResourceSnapshot,chatTrial:Boolean=false):Int? {
        if(requiredBytes(modelBytes,requestedContext,chatTrial)==null||threads(snapshot)==null)return null
        val candidates=(listOf(requestedContext,1536,1024,768,512).filter{it<=requestedContext}).distinct().sortedDescending()
        return candidates.firstOrNull{admit(modelBytes,it,snapshot,chatTrial)!=null}
    }

    fun admit(modelBytes: Long, contextTokens: Int, snapshot: LocalResourceSnapshot,chatTrial:Boolean=false): Int? {
        val required = requiredBytes(modelBytes, contextTokens,chatTrial) ?: return null
        if (snapshot.availableBytes < required) return null
        return threads(snapshot)
    }
}
