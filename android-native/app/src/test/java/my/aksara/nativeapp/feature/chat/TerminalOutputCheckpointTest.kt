package my.aksara.nativeapp.feature.chat

import my.aksara.nativeapp.core.storage.TerminalOutputCheckpoint
import org.junit.Assert.*
import org.junit.Test

class TerminalOutputCheckpointTest {
    @Test fun snapshotIsBoundedAndRetainsNewestOutput() {
        val original="old"+"x".repeat(TerminalOutputCheckpoint.MAX_CHARS)+"new"
        val snapshot=TerminalOutputCheckpoint.capture("MAIN",original,123)
        assertTrue(snapshot.truncated)
        assertEquals(TerminalOutputCheckpoint.MAX_CHARS,snapshot.text.length)
        assertTrue(snapshot.text.endsWith("new"))
        assertEquals(123L,snapshot.savedAt)
    }
    @Test fun emptyAndShortSnapshotsAreNotTruncated() {
        assertFalse(TerminalOutputCheckpoint.capture("OPENCODE","").truncated)
        assertEquals("output",TerminalOutputCheckpoint.capture("OPENCODE","output").text)
    }
    @Test(expected=IllegalArgumentException::class)
    fun invalidSlotIsRejected() {
        TerminalOutputCheckpoint.capture("../secrets","output")
    }
}
