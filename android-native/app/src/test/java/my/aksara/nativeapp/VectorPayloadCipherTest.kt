package my.aksara.nativeapp

import my.aksara.nativeapp.core.storage.VectorPayloadCipher
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Test
import java.nio.ByteBuffer
import javax.crypto.KeyGenerator

class VectorPayloadCipherTest {
    @Test fun encryptsAndAuthenticatesVectorPayloadsWithFreshNonces() {
        val key = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
        val cipher = VectorPayloadCipher { key }
        val plain = ByteBuffer.allocate(3 * 4).putFloat(0.25f).putFloat(-0.5f).putFloat(0.75f).array()

        val first = cipher.encrypt(plain)
        val second = cipher.encrypt(plain)
        assertFalse(first.contentEquals(plain))
        assertFalse(first.contentEquals(second))
        assertArrayEquals(plain, cipher.decrypt(first))
    }

    @Test fun rejectsTamperedTruncatedAndOversizedCiphertexts() {
        val key = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
        val cipher = VectorPayloadCipher { key }
        val encrypted = cipher.encrypt(byteArrayOf(1, 2, 3, 4))
        val tampered = encrypted.copyOf().also { it[it.lastIndex] = (it.last().toInt() xor 1).toByte() }

        assertThrows(Exception::class.java) { cipher.decrypt(tampered) }
        assertThrows(IllegalArgumentException::class.java) { cipher.decrypt(byteArrayOf(1, 2, 3)) }
        assertThrows(IllegalArgumentException::class.java) { cipher.encrypt(ByteArray(16_385)) }
    }
}
