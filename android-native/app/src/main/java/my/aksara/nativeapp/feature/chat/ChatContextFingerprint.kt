package my.aksara.nativeapp.feature.chat

import my.aksara.nativeapp.core.storage.Message
import my.aksara.nativeapp.core.storage.hex

/** Preserves the existing ordered SHA-256 identity of the canonical context. */
internal object ChatContextFingerprint {
    fun compute(messages: List<Message>, checkActive: () -> Unit = {}): String {
        val digest = java.security.MessageDigest.getInstance("SHA-256")
        messages.forEach { row ->
            checkActive()
            digest.update(row.id.toByteArray(Charsets.UTF_8))
            digest.update(0.toByte())
            digest.update(row.role.toByteArray(Charsets.UTF_8))
            digest.update(0.toByte())
            digest.update(row.text.toByteArray(Charsets.UTF_8))
            digest.update(if (row.incomplete) 1.toByte() else 0.toByte())
        }
        return digest.digest().hex()
    }
}
