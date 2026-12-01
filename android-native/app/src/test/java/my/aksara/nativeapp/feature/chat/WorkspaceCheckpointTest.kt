package my.aksara.nativeapp.feature.chat

import my.aksara.nativeapp.core.storage.Message
import my.aksara.nativeapp.core.storage.WorkspaceCheckpoint
import org.junit.Assert.*
import org.junit.Test

class WorkspaceCheckpointTest {
    @Test fun restoresExactSessionAndDraft() {
        val messages=listOf(Message("first","user","Question",1),Message("last","assistant","Answer",2))
        val checkpoint=WorkspaceCheckpoint.capture(messages,"draft",1,20,false)
        assertTrue(checkpoint.matches(messages,messages))
        assertEquals(checkpoint,WorkspaceCheckpoint.decode(checkpoint.encode()))
    }
    @Test fun rejectsStaleDraftAfterCommittedTurn() {
        val old=listOf(Message("first","user","Question",1))
        val checkpoint=WorkspaceCheckpoint.capture(old,"draft",0,0,true)
        assertFalse(checkpoint.matches(old+Message("new","assistant","Answer",2),old))
    }
    @Test fun emptySessionDoesNotRecoverDraftAfterNewerArchiveCommit() {
        val checkpoint=WorkspaceCheckpoint("","","draft",0,0,true,100)
        assertFalse(checkpoint.matches(emptyList(),listOf(Message("new","user","sent",101))))
        assertTrue(checkpoint.matches(emptyList(),listOf(Message("old","user","past",99))))
    }
}
