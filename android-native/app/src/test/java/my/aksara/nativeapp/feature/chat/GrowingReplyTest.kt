package my.aksara.nativeapp.feature.chat

import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import my.aksara.nativeapp.core.storage.Message
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class GrowingReplyTest {
    private val asked = Message("u", "user", "Soalan", 1L)
    private fun at(text: String, incomplete: Boolean = true) =
        ChatState(messages = listOf(asked, Message("a", "assistant", text, 2L, incomplete = incomplete)), busy = incomplete)

    @Test fun onlyMoreWordsAreTheSameScreen() {
        assertTrue(SameButForWords.equivalent(at("Ini"), at("Ini jawapan")))
        assertFalse("first word", SameButForWords.equivalent(at(""), at("Ini")))
        assertFalse("finished", SameButForWords.equivalent(at("Ini"), at("Ini", incomplete = false)))
        assertFalse("another phase", SameButForWords.equivalent(at("Ini"), at("Ini jawapan").copy(responsePhase = "finalizing")))
        assertFalse("another message", SameButForWords.equivalent(at("Ini"), at("Ini").let { it.copy(messages = it.messages + asked.copy(id = "u2")) }))
        val edited = at("Ini jawapan").let { it.copy(messages = listOf(asked.copy(text = "Lain"), it.messages[1])) }
        assertFalse("an older message", SameButForWords.equivalent(at("Ini"), edited))
    }
    @Test fun theScreenRestsWhileTheReplyGrowsAndEndsWithAllOfIt() {
        val live = mutableStateOf(at(""))
        val screen by derivedStateOf(SameButForWords) { live.value }
        var changes = 0; var shown = screen
        val words = "Ini jawapan yang panjang sekali".split(' ')
        for (n in 1..words.size) {
            live.value = at(words.take(n).joinToString(" "))
            if (screen !== shown) { changes++; shown = screen }
            assertEquals(words.take(n).joinToString(" "), growingReply(live.value, "a")?.text)
        }
        assertEquals("only the first word", 1, changes)
        live.value = at(words.joinToString(" "), incomplete = false)
        assertSame(live.value, screen)
        assertEquals(words.joinToString(" "), screen.messages.last().text)
        assertNull(growingReply(live.value, "u"))
    }
}
