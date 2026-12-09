package my.aksara.engine.localinference

import org.junit.Assert.*
import org.junit.Test

class LocalUtf8StreamTest {
    @Test fun everyByteBoundaryMatchesFinalText() {
        val expected = "Selamat 🦋 café 中文"
        val bytes = expected.toByteArray(Charsets.UTF_8)
        for (split in 1 until bytes.size) {
            val stream = LocalUtf8Stream()
            val first = stream.append(bytes.copyOfRange(0, split))
            val second = stream.append(bytes.copyOfRange(split, bytes.size))
            assertEquals(expected, first + second + stream.finish())
            assertEquals(expected, stream.text)
        }
        val stream = LocalUtf8Stream()
        assertEquals(expected, bytes.joinToString("") { stream.append(byteArrayOf(it)) } + stream.finish())
    }

    @Test fun rejectsMalformedAndTruncatedInput() {
        assertThrows(java.nio.charset.CharacterCodingException::class.java) {
            LocalUtf8Stream().append(byteArrayOf(0xff.toByte()))
        }
        val stream = LocalUtf8Stream()
        assertEquals("", stream.append(byteArrayOf(0xf0.toByte(), 0x9f.toByte())))
        assertThrows(java.nio.charset.CharacterCodingException::class.java) { stream.finish() }
    }
}
