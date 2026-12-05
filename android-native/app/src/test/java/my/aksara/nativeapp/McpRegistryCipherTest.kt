package my.aksara.nativeapp

import my.aksara.nativeapp.core.mcp.McpRegistryCipher
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Test
import javax.crypto.KeyGenerator

class McpRegistryCipherTest {
    @Test fun bearerCredentialRegistryIsEncryptedAndAuthenticated() {
        val key = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
        val cipher = McpRegistryCipher { key }
        val plain = """[{"id":"mcp-1","token":"owner-secret-token"}]""".toByteArray()
        val encrypted = cipher.encrypt(plain)

        assertFalse(encrypted.toString(Charsets.ISO_8859_1).contains("owner-secret-token"))
        assertArrayEquals(plain, cipher.decrypt(encrypted))
    }

    @Test fun rejectsTamperingUnsupportedVersionAndOversizedPayloads() {
        val key = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
        val cipher = McpRegistryCipher { key }
        val encrypted = cipher.encrypt("secret".toByteArray())
        val tampered = encrypted.copyOf().also { it[it.lastIndex] = (it.last().toInt() xor 1).toByte() }
        val unsupported = encrypted.copyOf().also { it[0] = 2 }

        assertThrows(Exception::class.java) { cipher.decrypt(tampered) }
        assertThrows(IllegalArgumentException::class.java) { cipher.decrypt(unsupported) }
        assertThrows(IllegalArgumentException::class.java) { cipher.decrypt(ByteArray(8)) }
        assertThrows(IllegalArgumentException::class.java) { cipher.encrypt(ByteArray(262_145)) }
    }
}
