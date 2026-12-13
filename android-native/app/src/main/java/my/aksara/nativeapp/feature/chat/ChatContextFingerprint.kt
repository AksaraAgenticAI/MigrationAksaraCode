package my.aksara.nativeapp.feature.chat

import my.aksara.nativeapp.core.storage.Message

/** Preserves the existing ordered SHA-256 identity of the canonical context. */
internal object ChatContextFingerprint {
    private const val HEX = "0123456789abcdef"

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
        val bytes = digest.digest()
        return String(CharArray(bytes.size * 2).also { chars ->
            bytes.forEachIndexed { i, byte ->
                val value = byte.toInt() and 0xff
                chars[i * 2] = HEX[value ushr 4]
                chars[i * 2 + 1] = HEX[value and 0x0f]
            }
        })
    }
}
