package my.aksara.nativeapp

import java.io.FileNotFoundException
import java.security.ProviderException
import javax.crypto.AEADBadTagException
import my.aksara.nativeapp.core.storage.*
import org.junit.Assert.*
import org.junit.Test

/** The only copy of an answer that was still being written must survive a key store or disk that does not answer. */
class StreamCheckpointTest {
    private var file: String? = null
    private var failure: (() -> Exception)? = null
    private var failures = 0
    private val checkpoint = StreamCheckpoint({ file != null }, { if (failures > 0) { failures--; throw failure!!() }; file!! }, { file = it }, { file = null })
    private fun answer(text: String, id: String = "a") = Message(id, "assistant", text, 5, incomplete = true)
    private fun failing(times: Int, with: () -> Exception) { failures = times; failure = with }

    @Test fun theLongerTextIsRecovered() {
        checkpoint.save(answer("Hello wor")); checkpoint.save(answer("Hello world")); checkpoint.save(answer("Hello"))
        assertEquals("Hello world", checkpoint.recover(listOf(answer("Hel"))).single().text)
    }
    @Test fun aRecordThatCannotBeReadNowIsNeitherDeletedNorReplaced() {
        for (error in listOf({ ProviderException("busy") }, { FileNotFoundException("Too many open files") }, { java.security.InvalidKeyException() })) {
            file = null; failing(0, error); checkpoint.save(answer("Hello world")); val kept = file
            failing(2, error); assertEquals("Hel", checkpoint.recover(listOf(answer("Hel"))).single().text)
            failing(2, error); checkpoint.settle(listOf(answer("Hel"))); assertEquals(kept, file)
            failing(2, error); assertThrows(Exception::class.java) { checkpoint.save(answer("Another", "b")) }; assertEquals(kept, file)
            // The next start reads it.
            failing(1, error); assertEquals("Hello world", checkpoint.recover(listOf(answer("Hel"))).single().text)
        }
    }
    @Test fun aRecordIsRemovedWhenItIsTakenOverOrUnusable() {
        checkpoint.save(answer("Hello world")); checkpoint.settle(listOf(answer("Hel"))); assertNotNull(file)
        checkpoint.settle(listOf(answer("Hello world").copy(incomplete = false))); assertNull(file)
        checkpoint.save(answer("Hello world")); failing(1) { AEADBadTagException() }; checkpoint.settle(listOf(answer("Hel"))); assertNull(file)
        file = "not json"; checkpoint.save(answer("New")); assertEquals("New", checkpoint.recover(listOf(answer("N"))).single().text)
    }
}
