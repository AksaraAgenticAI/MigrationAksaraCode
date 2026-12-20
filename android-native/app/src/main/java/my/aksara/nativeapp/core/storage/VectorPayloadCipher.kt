package my.aksara.nativeapp.core.storage

import javax.crypto.Cipher
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** AES-GCM payload envelope shared by encrypted vector and registry stores. */
internal class VectorPayloadCipher(private val keyProvider: () -> SecretKey) {
    /** [aad] binds the ciphertext to its row (for example source hash and model version). */
    fun encrypt(plain: ByteArray, aad: ByteArray? = null): ByteArray {
        require(plain.size in 1..MAX_PLAINTEXT_BYTES)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, keyProvider())
        aad?.let { cipher.updateAAD(it) }
        return cipher.iv + cipher.doFinal(plain)
    }

    fun decrypt(payload: ByteArray, aad: ByteArray? = null): ByteArray {
        require(payload.size in MIN_CIPHERTEXT_BYTES..MAX_CIPHERTEXT_BYTES)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, keyProvider(), GCMParameterSpec(128, payload, 0, IV_BYTES))
        aad?.let { cipher.updateAAD(it) }
        return cipher.doFinal(payload, IV_BYTES, payload.size - IV_BYTES)
            .also { require(it.size in 1..MAX_PLAINTEXT_BYTES) }
    }

    companion object {
        private const val IV_BYTES = 12
        private const val TAG_BYTES = 16
        private const val MAX_PLAINTEXT_BYTES = 4096 * 4
        private const val MIN_CIPHERTEXT_BYTES = IV_BYTES + TAG_BYTES + 1
        private const val MAX_CIPHERTEXT_BYTES = IV_BYTES + TAG_BYTES + MAX_PLAINTEXT_BYTES
    }
}
