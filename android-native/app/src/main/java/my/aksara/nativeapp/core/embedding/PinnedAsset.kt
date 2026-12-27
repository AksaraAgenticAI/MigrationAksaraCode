package my.aksara.nativeapp.core.embedding

import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.security.MessageDigest

/** App-private copies of files the APK carries, each tied to one SHA-256. */
internal object PinnedAsset {
    fun matches(file: File, sha256: String, checkActive: () -> Unit = {}): Boolean =
        file.isFile && file.inputStream().use { copy(it, null, Long.MAX_VALUE, checkActive).second }.equals(sha256, ignoreCase = true)

    /**
     * Refuses a file that differs from its hash and removes it, so that the next preparation copies it from the APK
     * again. A file that cannot be read says nothing about its content and is left alone.
     */
    fun require(file: File, sha256: String, message: String) {
        if (matches(file, sha256)) return
        file.delete()
        throw IllegalArgumentException(message)
    }

    /** [target] is replaced only by a whole, verified copy. */
    fun install(source: InputStream, target: File, sha256: String, maxBytes: Long, checkActive: () -> Unit) {
        val temporary = File(target.parentFile, target.name + ".partial")
        try {
            val (total, actual) = FileOutputStream(temporary).use { output ->
                copy(source, output, maxBytes, checkActive).also { output.fd.sync() }
            }
            require(total > 0 && actual.equals(sha256, ignoreCase = true)) { "Checksum aset E5-Small tidak sepadan." }
            if (target.exists()) target.delete()
            check(temporary.renameTo(target)) { "Could not install the E5-Small asset." }
        } finally {
            temporary.delete()
        }
    }

    private fun copy(source: InputStream, output: FileOutputStream?, maxBytes: Long, checkActive: () -> Unit): Pair<Long, String> {
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(64 * 1024)
        var total = 0L
        while (true) {
            checkActive()
            val count = source.read(buffer)
            if (count < 0) break
            total += count
            require(total <= maxBytes) { "Aset E5-Small melebihi had saiz." }
            digest.update(buffer, 0, count)
            output?.write(buffer, 0, count)
        }
        return total to digest.digest().joinToString("") { "%02x".format(it) }
    }
}
