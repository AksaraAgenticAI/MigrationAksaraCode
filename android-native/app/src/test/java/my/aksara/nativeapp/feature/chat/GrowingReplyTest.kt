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
    @Test fun streamingSnapshotsShareOnlyImmutableHistoryAndMatchOrdinaryLists() {
        val history=(1..2000).map { Message("u$it","user","Soalan $it",it.toLong()) }
        var snapshot:List<Message> = history+Message("active","assistant","",2001L,incomplete=true)
        val original=snapshot
        var old:List<Message>?=null
        var previousText=""
        for(i in 1..500){
            val next=appendStreamingText(snapshot,snapshot.lastIndex," sambung $i")
            if(old!=null){
                assertTrue((snapshot as StreamingMessageList).sharesHistory(next as StreamingMessageList))
                assertEquals(previousText,snapshot.last().text)
                assertTrue(SameButForWords.equivalent(ChatState(messages=snapshot),ChatState(messages=next)))
            }
            previousText=next.last().text
            old=snapshot
            snapshot=next
        }
        assertEquals("",original.last().text)
        assertEquals(history,snapshot.dropLast(1))
        val ordinary=snapshot.toList()
        assertEquals(ordinary,snapshot);assertEquals(snapshot,ordinary)
        assertEquals(ordinary.hashCode(),snapshot.hashCode())
        // A non-tail edit deliberately takes the normal replacement path.
        val edit=appendStreamingText(snapshot,0," modified")
        assertFalse(SameButForWords.equivalent(ChatState(messages=snapshot),ChatState(messages=edit)))
        assertEquals(history[0].text+" modified",edit.first().text)
        assertEquals(history[0].text,snapshot.first().text)
        assertFalse(SameButForWords.equivalent(ChatState(messages=snapshot),ChatState(messages=snapshot.dropLast(1)+snapshot.last().copy(incomplete=false))))
        println("history=${history.size} snapshots=500 baselinePrefixCopies=${history.size*500} sharedPrefixCopies=${history.size}")
    }

    @Test fun appendOnlySnapshotsRecoverUnreadFramesAndKeepOldCopiesExact() {
        val initial=listOf(asked,Message("active","assistant","",2L,incomplete=true))
        var current:List<Message> = initial
        val saved=mutableListOf<Pair<List<Message>,String>>()
        val expected=StringBuilder()
        repeat(2000){index->
            val delta=when(index%5){0->" 🐈 ";1->"e\u0301";2->"\r\n";3->"مرحبا";else->" aksara $index"}
            val before=current
            current=appendStreamingText(current,streamingReplyIndex(current,"active"),delta)
            expected.append(delta)
            assertEquals(expected.length,growingReplyLength(ChatState(messages=current),"active"))
            if(index>0)assertTrue(SameButForWords.equivalent(ChatState(messages=before),ChatState(messages=current)))
            if(index%200==0)saved+=current to expected.toString()
        }
        // Represents final/Stop, export and durable checkpoint materialization.
        assertEquals(expected.toString(),current.last().text)
        assertEquals(current.toList(),current)
        saved.forEach{(snapshot,original)->assertEquals(original,snapshot.last().text)}
        val restored=appendStreamingText(current,current.lastIndex," tail")
        assertEquals(expected.toString()+" tail",restored.last().text)
        assertEquals(expected.toString(),current.last().text)
        assertNull(growingReplyLength(ChatState(messages=restored),"another"))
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
