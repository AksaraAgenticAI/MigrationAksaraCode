package my.aksara.nativeapp.core.linux

import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayInputStream

class FoundationScriptContentTest {
    @Test fun exactContentOnlyEvenAcrossShortReads() {
        val data = ByteArray(20000) { (it % 251).toByte() }
        val short = object : ByteArrayInputStream(data) {
            override fun read(b: ByteArray, off: Int, len: Int): Int =
                super.read(b, off, minOf(len, 7))
        }
        assertTrue(FoundationScriptContent.matches(data.inputStream(), short))
        assertTrue(FoundationScriptContent.matches(byteArrayOf().inputStream(), byteArrayOf().inputStream()))
        assertFalse(FoundationScriptContent.matches(data.inputStream(), data.copyOf(19999).inputStream()))
        assertFalse(FoundationScriptContent.matches(data.inputStream(), (data + byteArrayOf(0)).inputStream()))
        val changed = data.copyOf().also { it[8192] = (it[8192].toInt() xor 1).toByte() }
        assertFalse(FoundationScriptContent.matches(data.inputStream(), changed.inputStream()))
    }
}
