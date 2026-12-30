package my.aksara.nativeapp.feature.chat

import my.aksara.nativeapp.core.storage.Message
import my.aksara.nativeapp.core.storage.SessionSnapshot
import org.junit.Assert.*
import org.junit.Test

class DefaultPinnedChatsTest {
    @Test fun onlyAnUndamagedEmptyArchiveReceivesTwoLocalStarters(){
        assertTrue(DefaultPinnedChats.emptyArchive(SessionSnapshot(emptyList())))
        assertFalse(DefaultPinnedChats.emptyArchive(SessionSnapshot(emptyList(),damagedSessions=1)))
        assertFalse(DefaultPinnedChats.emptyArchive(SessionSnapshot(listOf(Message("user","user","hello")))))
        val rows=DefaultPinnedChats.starters(123L)
        assertEquals(listOf("Random Thoughts","Crazy Ideas"),rows.map{it.text})
        assertEquals(2,rows.map{it.id}.distinct().size)
        assertTrue(rows.all{it.provider=="aksara_local"&&it.model==DefaultPinnedChats.MODEL})
        assertTrue(DefaultPinnedChats.pendingArchive(SessionSnapshot(rows,rows.map{it.id})))
        assertFalse(DefaultPinnedChats.pendingArchive(SessionSnapshot(rows.take(1),rows.take(1).map{it.id})))
        assertFalse(DefaultPinnedChats.pendingArchive(SessionSnapshot(rows+Message("user","user","hello"),rows.map{it.id})))
        assertFalse(DefaultPinnedChats.pendingArchive(SessionSnapshot(rows,rows.map{it.id},1)))
    }
}
