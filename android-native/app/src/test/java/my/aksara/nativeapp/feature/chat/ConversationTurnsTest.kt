package my.aksara.nativeapp.feature.chat

import my.aksara.nativeapp.core.storage.Message
import org.junit.Assert.*
import org.junit.Test

/**
 * Physical-device regression: a turn that failed before the first token left its question in provider history, so
 * the next unrelated message ("Nebula is written in Rust") was answered with the previous math question's answer,
 * and an interrupted partial answer caused one combined reply to two questions.
 */
class ConversationTurnsTest {
    private var clock = 0L
    private fun user(id: String, text: String) = Message(id, "user", text, at = ++clock)
    private fun answer(id: String, text: String, incomplete: Boolean = false) = Message(id, "assistant", text, at = ++clock, incomplete = incomplete)

    @Test fun failedTurnBeforeFirstTokenIsNotSentWithTheNextQuestion() {
        val rows = listOf(
            user("u1", "RM10,000 with a 50% loss, how much is left?"),
            answer("a1", "", incomplete = true), // gateway closed the stream before the first token
        )
        val history = ConversationTurns.answeredPairs(rows)
        assertTrue("the failed question is not an open question for the next request", history.isEmpty())
    }

    @Test fun consecutiveTurnsKeepTheirOwnAnswersInOrder() {
        val rows = listOf(
            user("u1", "math"), answer("a1", "", incomplete = true),
            user("u2", "My app Nebula is written in Rust."), answer("a2", "Noted: Nebula, Rust."),
            user("u3", "What is my app name and language?"), answer("a3", "Nebula, written in Ru", incomplete = true),
        )
        val history = ConversationTurns.answeredPairs(rows)
        assertEquals(listOf("u2", "a2"), history.map { it.id })
        // No user message without its answer: the current question is the only open one.
        assertTrue(history.zipWithNext().none { (a, b) -> a.role == "user" && b.role == "user" })
    }

    @Test fun completedConversationIsUnchanged() {
        val rows = listOf(user("u1", "a"), answer("a1", "b"), user("u2", "c"), answer("a2", "d"))
        assertEquals(rows, ConversationTurns.answeredPairs(rows))
    }

    @Test fun retryAfterFailureProducesOneAnsweredPairAndNoDuplicates() {
        val rows = listOf(user("u1", "q"), answer("a1", "", incomplete = true), user("u1r", "q"), answer("a1r", "answer"))
        assertEquals(listOf("u1r", "a1r"), ConversationTurns.answeredPairs(rows).map { it.id })
    }

    @Test fun standaloneCompleteAssistantRowsKeepTheirMeaning() {
        val rows = listOf(answer("greeting", "Hello"), user("u1", "q"), answer("a1", "a"))
        assertEquals(listOf("greeting", "u1", "a1"), ConversationTurns.answeredPairs(rows).map { it.id })
    }

    @Test fun rankedSelectionsNeverEndWithOrConsecutiveOpenQuestions() {
        val rows = listOf(user("u1", "x"), user("u2", "y"), answer("a2", "z"), user("u3", "w"))
        assertEquals(listOf("u2", "a2"), ConversationTurns.withoutOpenQuestions(rows).map { it.id })
    }
}
