package my.aksara.nativeapp.feature.chat

import my.aksara.nativeapp.core.storage.*
import org.junit.Assert.*
import org.junit.Test

class SessionMarksTest {
    private fun session(vararg ids:String)=ArchivedConversation(ids.first(),ids.map{Message(it,"user","text $it",1)})

    @Test fun pinsAreUniqueWithTheLatestFirst() {
        val marks=SessionMarks().withPinned("a",true).withPinned("b",true).withPinned("a",true)
        assertEquals(listOf("a","b"),marks.pinned)
        assertEquals(listOf("b"),marks.withPinned("a",false).pinned)
    }
    @Test fun namesAreCleanedAndABlankNameRestoresTheDerivedTitle() {
        val marks=SessionMarks().withTitle("a","  My \n chat  ")
        assertEquals("My chat",conversationTitle(session("a"),marks))
        assertTrue(marks.withTitle("a","  ").titles.isEmpty())
        assertEquals(SessionMarks.TITLE_MAX,SessionMarks.cleanTitle("x".repeat(500)).length)
    }
    @Test fun marksSurviveStorage() {
        val marks=SessionMarks(listOf("b","a"),mapOf("a" to "Nama"))
        assertEquals(marks,SessionMarks.decode(marks.encode()))
        assertThrows(IllegalArgumentException::class.java){SessionMarks.decode("""{"schema":9,"pinned":[],"titles":{}}""")}
    }
    @Test fun marksFollowASessionWhoseFirstMessageWasDeletedAndDropWithTheSession() {
        val before=listOf(session("a","b"),session("c","d"))
        val after=listOf(session("b"))
        assertEquals("b",followSession("a",before,after))
        assertNull(followSession("c",before,after))
        val marks=SessionMarks(listOf("c","a"),mapOf("a" to "Nama","c" to "Lain")).remapped{followSession(it,before,after)}
        assertEquals(SessionMarks(listOf("b"),mapOf("b" to "Nama")),marks)
    }
    @Test fun theVisibleConversationIsListedOnceAndFirst() {
        val saved=session("a","b").messages
        val current=session("c").messages
        assertEquals(listOf("c","a"),conversationList(ChatState(archive=saved,sessionStarts=listOf("a"),messages=current)).map{it.startId})
        assertEquals(listOf("a"),conversationList(ChatState(archive=saved,sessionStarts=listOf("a"),messages=saved)).map{it.startId})
    }
    @Test fun onlyFullPagesRememberWhereTheyWereOpened() {
        for(page in listOf("literature","literary-notice:gutenberg","studio","explorer","monitor"))assertTrue(page,overlayPage(page))
        for(other in listOf("dashboard","settings","attachments","message-actions","voice"))assertFalse(other,overlayPage(other))
        assertFalse("portal" in RestorableOverlayRoutes)
        assertTrue("dashboard" in RestorableOverlayRoutes)
    }
}
