package my.aksara.engine.localinference

import java.nio.ByteBuffer
import java.nio.CharBuffer

/** Request-scoped strict incremental decoder. Token pieces may split a Unicode
 * scalar; no modified UTF-8 JNI strings and no replacement characters. */
internal class LocalUtf8Stream {
    private val decoder = Charsets.UTF_8.newDecoder()
    private var carry = ByteArray(0)
    private var finished = false
    private var bytesSeen = 0
    private val output = StringBuilder()
    val text: String get() = output.toString()

    fun append(bytes: ByteArray): String {
        check(!finished)
        require(bytes.size in 1..65536 && bytesSeen <= 65536 - bytes.size)
        bytesSeen += bytes.size
        // Native callback bytes are consumed synchronously; avoid a copy when no scalar is split.
        val input = ByteBuffer.wrap(if (carry.isEmpty()) bytes else carry + bytes)
        val chars = CharBuffer.allocate(input.remaining() + 2)
        val status = decoder.decode(input, chars, false)
        if (status.isError) status.throwException()
        check(status.isUnderflow)
        carry = ByteArray(input.remaining()).also { input.get(it) }
        check(carry.size <= 3)
        chars.flip()
        return chars.toString().also { output.append(it) }
    }

    fun finish(): String {
        check(!finished)
        finished = true
        val input = ByteBuffer.wrap(carry)
        val chars = CharBuffer.allocate(8)
        val status = decoder.decode(input, chars, true)
        if (status.isError) status.throwException()
        check(status.isUnderflow && !input.hasRemaining())
        val flushed = decoder.flush(chars)
        if (flushed.isError) flushed.throwException()
        check(flushed.isUnderflow)
        chars.flip()
        return chars.toString().also { output.append(it) }
    }
}
