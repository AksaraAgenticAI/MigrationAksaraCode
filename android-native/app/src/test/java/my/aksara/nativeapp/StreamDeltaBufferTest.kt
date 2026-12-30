package my.aksara.nativeapp

import my.aksara.nativeapp.feature.chat.StreamDeltaBuffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

class StreamDeltaBufferTest {
    @Test fun aggregatesAllTokensWithoutDroppingCharacters() {
        val visible=StringBuilder()
        val buffer=StreamDeltaBuffer { visible.append(it) }
        listOf("Antara ","aksara"," dan ","code.").forEach(buffer::append)
        buffer.flush()
        assertEquals("Antara aksara dan code.",visible.toString())
        buffer.flush()
        assertEquals("Antara aksara dan code.",visible.toString())
    }
    @Test fun stopFlushKeepsLastPartialReply() {
        val output=mutableListOf<String>()
        val buffer=StreamDeltaBuffer(output::add)
        buffer.append("separa")
        buffer.flush()
        buffer.append(" jawapan")
        buffer.flush()
        assertEquals(listOf("separa"," jawapan"),output)
    }
    @Test fun singleDeltaReusesImmutableInputAndLargeBurstsStayLossless() {
        val output=mutableListOf<String>()
        val buffer=StreamDeltaBuffer(output::add)
        val original=buildString{repeat(300_000){append('x')}}
        buffer.append(original);buffer.flush()
        assertSame(original,output.single())
        buffer.append(original);buffer.append(" 🐈 ");buffer.append(original);buffer.flush()
        assertEquals(original+" 🐈 "+original,output.last())
        buffer.append("next");buffer.flush();buffer.flush()
        assertEquals(listOf(original,original+" 🐈 "+original,"next"),output)
    }
}
