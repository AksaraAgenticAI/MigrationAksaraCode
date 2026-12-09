package my.aksara.nativeapp.core.linux

import java.io.InputStream

/** Exact streaming comparison. Memory stays bounded regardless of script size. */
internal object FoundationScriptContent {
    fun matches(expected: InputStream, actual: InputStream): Boolean {
        val left = ByteArray(8192)
        val right = ByteArray(8192)
        while (true) {
            val count = fill(expected, left)
            if (count != fill(actual, right)) return false
            if (count == 0) return true
            for (i in 0 until count) if (left[i] != right[i]) return false
        }
    }
    private fun fill(input: InputStream, buffer: ByteArray): Int {
        var offset = 0
        while (offset < buffer.size) {
            val read = input.read(buffer, offset, buffer.size - offset)
            if (read < 0) break
            if (read == 0) {
                val byte = input.read()
                if (byte < 0) break
                buffer[offset++] = byte.toByte()
            } else offset += read
        }
        return offset
    }
}
