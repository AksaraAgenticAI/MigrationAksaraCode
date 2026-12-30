package my.aksara.nativeapp

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import my.aksara.nativeapp.core.apps.serialWarmPass
import my.aksara.nativeapp.core.storage.Message
import my.aksara.nativeapp.feature.chat.ArchivedConversation
import my.aksara.nativeapp.feature.chat.ConversationArchiveProjection
import my.aksara.nativeapp.feature.chat.groupSessions
import org.junit.Assert.*
import org.junit.Test

class PerformanceRuntimeTest {
    @Test fun aSpeculativeProcessMustAcknowledgeBeforeTheNextOneStarts() = runBlocking {
        val firstReady = CompletableDeferred<Unit>()
        val called = mutableListOf<String>()
        val job = launch(start = CoroutineStart.UNDISPATCHED) {
            serialWarmPass(listOf("music", "browser", "editor"), before = { true }) {
                called.add(it)
                if (it == "music") firstReady.await()
                true
            }
        }
        assertEquals(listOf("music"), called)
        firstReady.complete(Unit)
        job.join()
        assertEquals(listOf("music", "browser", "editor"), called)
    }

    @Test fun aFailedOrCancelledWarmUpDoesNotStartAnotherProcess() = runBlocking {
        val called = mutableListOf<String>()
        serialWarmPass(listOf("music", "browser"), before = { true }) { called.add(it); false }
        assertEquals(listOf("music"), called)
        called.clear()
        val neverReady = CompletableDeferred<Unit>()
        val job = launch(start = CoroutineStart.UNDISPATCHED) {
            serialWarmPass(listOf("music", "browser"), before = { true }) {
                called.add(it)
                neverReady.await()
                true
            }
        }
        job.cancel()
        job.join()
        assertEquals(listOf("music"), called)
        called.clear()
        serialWarmPass(listOf("music"), before = { false }) { called.add(it); true }
        assertTrue(called.isEmpty())
    }

    private fun legacy(archive: List<Message>, starts: List<String>, visible: List<Message>): List<ArchivedConversation> {
        val saved = groupSessions(archive, starts)
        return (if (visible.isNotEmpty() && saved.none { s -> s.messages.any { it.id == visible.first().id } })
            saved + ArchivedConversation(visible.first().id, visible) else saved).asReversed()
    }

    @Test fun archiveProjectionPreservesExactOrderForLegacyRestoredAndNewConversations() {
        val archive = (0 until 120).map { Message("$it", "assistant", "answer $it", 1L) }
        val fresh = listOf(Message("fresh", "user", "new question", 2L))
        for (stored in listOf(emptyList(), archive)) for (starts in listOf(emptyList(), listOf("0", "40", "80", "missing"))) {
            val projection = ConversationArchiveProjection(stored, starts)
            for (visible in listOf(emptyList(), fresh, archive.subList(40, 42), archive.subList(41, 43))) {
                val result = projection.withVisible(visible, projection.contains(visible.firstOrNull()?.id))
                assertEquals(legacy(stored, starts, visible), result)
            }
        }
        // A new archive/boundary snapshot never reuses a deleted message.
        val revised = ConversationArchiveProjection(archive.drop(40), listOf("40", "80"))
        assertFalse(revised.contains("0"))
        assertEquals(listOf("80", "40"), revised.latestFirst.map { it.startId })
    }

    @Test fun aGrowingReplyDoesNotRegroupTheSavedArchive() {
        val stored = (0 until 10_000).map { Message("$it", "assistant", "answer $it", 1L) }
        class Counted : AbstractList<Message>() {
            var reads = 0
            override val size get() = stored.size
            override fun get(index: Int): Message { reads++; return stored[index] }
        }
        val starts = (0 until stored.size step 10).map(Int::toString)
        val question = Message("fresh", "user", "new chat", 1L)
        val raw = Counted()
        repeat(100) { update ->
            legacy(raw, starts, listOf(question, Message("answer", "assistant", "x".repeat(update), 1L)))
        }
        assertEquals(1_000_000, raw.reads)
        val optimized = Counted()
        val projection = ConversationArchiveProjection(optimized, starts)
        val saved = projection.contains(question.id)
        repeat(100) { update ->
            val current = listOf(question, Message("answer", "assistant", "x".repeat(update), 1L))
            val items = projection.withVisible(current, saved)
            assertEquals(current, items.first().messages)
            assertSame(projection.latestFirst.first(), items[1])
        }
        assertEquals(10_000, optimized.reads)
    }
}
