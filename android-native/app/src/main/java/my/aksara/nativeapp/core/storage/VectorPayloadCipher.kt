package my.aksara.nativeapp.core.storage

import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** AES-GCM payload envelope shared by encrypted vector and registry stores. */
internal class VectorPayloadCipher(private val keyProvider: () -> SecretKey) {
    fun encrypt(plain: ByteArray): ByteArray {
        require(plain.size in 1..MAX_PLAINTEXT_BYTES)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, keyProvider())
        return cipher.iv + cipher.doFinal(plain)
    }

    fun decrypt(payload: ByteArray): ByteArray {
        require(payload.size in MIN_CIPHERTEXT_BYTES..MAX_CIPHERTEXT_BYTES)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, keyProvider(), GCMParameterSpec(128, payload.copyOfRange(0, IV_BYTES)))
        return cipher.doFinal(payload.copyOfRange(IV_BYTES, payload.size))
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
