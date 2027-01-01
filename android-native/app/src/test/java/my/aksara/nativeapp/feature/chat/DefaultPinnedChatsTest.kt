package my.aksara.nativeapp.feature.chat

import my.aksara.nativeapp.core.storage.Message
import my.aksara.nativeapp.core.storage.SessionSnapshot
import my.aksara.nativeapp.core.storage.SessionMarks
import org.junit.Assert.*
import org.junit.Test

class DefaultPinnedChatsTest {
    @Test fun threeStableLocalChatsAreSeededExactlyOnce(){
        val fresh=DefaultPinnedChats.ensure(SessionSnapshot(emptyList()),123L)
        assertEquals(listOf("Random Thoughts","Crazy Ideas","Welcome to Aksara"),fresh.messages.map{it.text})
        assertEquals(fresh.messages.map{it.id},fresh.sessionStarts)
        assertTrue(fresh.messages.all{it.provider=="aksara_local"&&it.model==DefaultPinnedChats.MODEL})
        assertEquals(fresh,DefaultPinnedChats.ensure(fresh,456L))
        val marks=DefaultPinnedChats.enforceMarks(SessionMarks())
        assertEquals(fresh.sessionStarts.take(2),marks.pinned)
        assertEquals("Welcome to Aksara",marks.titles[DefaultPinnedChats.WELCOME])
        assertTrue(fresh.sessionStarts.all{DefaultPinnedChats.permanent(it)})
    }
    @Test fun migrationPreservesExistingHistoryAndOrdinaryMarks(){
        val old=Message("user","user","hello")
        val starter=DefaultPinnedChats.starters(123L).first()
        val next=DefaultPinnedChats.ensure(SessionSnapshot(listOf(old,starter),listOf(old.id,starter.id)),456L)
        assertEquals(listOf(old,starter),next.messages.take(2))
        assertEquals(4,next.messages.size)
        assertEquals(next,DefaultPinnedChats.ensure(next,789L))
        val marks=DefaultPinnedChats.enforceMarks(SessionMarks(listOf("user",DefaultPinnedChats.WELCOME),mapOf("user" to "Old chat",starter.id to "Changed")))
        assertTrue("user" in marks.pinned)
        assertFalse(DefaultPinnedChats.WELCOME in marks.pinned)
        assertEquals("Old chat",marks.titles["user"])
        assertEquals("Random Thoughts",marks.titles[starter.id])
    }
    @Test fun onlyExactEmptyStarterSessionsAreNotUserHistory(){
        val starters=DefaultPinnedChats.starters(123L)
        assertTrue(starters.all{DefaultPinnedChats.isPlaceholderSession(listOf(it))})
        val sessions=starters.map{listOf(it)}
        assertFalse(DefaultPinnedChats.hasUserChatData(sessions,false))
        assertFalse(DefaultPinnedChats.hasUserChatData(emptyList(),false))
        assertTrue(DefaultPinnedChats.hasUserChatData(sessions,true))
        val anchor=starters.first()
        val actual=Message("real","user","keep this")
        assertTrue(DefaultPinnedChats.hasUserChatData(listOf(listOf(anchor,actual))+sessions.drop(1),false))
        assertTrue(DefaultPinnedChats.hasUserChatData(sessions+listOf(listOf(actual)),false))
        assertFalse(DefaultPinnedChats.isPlaceholderSession(listOf(anchor,Message("real","user","keep this"))))
        assertFalse(DefaultPinnedChats.isPlaceholderSession(listOf(anchor.copy(text="personal text"))))
        assertFalse(DefaultPinnedChats.isPlaceholderSession(listOf(anchor.copy(model=null))))
        assertFalse(DefaultPinnedChats.isPlaceholderSession(listOf(anchor.copy(incomplete=true))))
        assertFalse(DefaultPinnedChats.isPlaceholderSession(listOf(Message("ordinary","assistant",anchor.text))))
        assertFalse(DefaultPinnedChats.isPlaceholderSession(emptyList()))
    }
    @Test fun damagedArchiveIsNeverModified(){
        val damaged=SessionSnapshot(emptyList(),damagedSessions=1)
        assertEquals(damaged,DefaultPinnedChats.ensure(damaged,123L))
    }
}
