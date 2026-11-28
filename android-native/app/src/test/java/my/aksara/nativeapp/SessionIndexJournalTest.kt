package my.aksara.nativeapp

import my.aksara.nativeapp.core.storage.SessionIndexJournal
import org.junit.Assert.*
import org.junit.Test

class SessionIndexJournalTest {
    @Test fun pendingIndexAppliesOnlyToCommittedArchive() {
        val old="[\"old\"]"
        val next="[\"old\",\"new\"]"
        val journal=SessionIndexJournal.encode(next,listOf("old","new","new"))
        assertNull(SessionIndexJournal.matching(old,journal))
        assertEquals(listOf("old","new"),SessionIndexJournal.matching(next,journal))
    }

    @Test fun committedDeletionUsesEmptyIndexRatherThanOldBoundaries() {
        val journal=SessionIndexJournal.encode("[]",emptyList())
        assertEquals(emptyList<String>(),SessionIndexJournal.matching("[]",journal))
        assertNull(SessionIndexJournal.matching("[\"old\"]",journal))
    }
}
