package my.aksara.nativeapp.core.linux

import org.junit.Assert.*
import org.junit.Test
import java.nio.file.Files
import java.io.File

class CortexDiagnosticJournalTest {
    @Test fun historyIsChronologicalAndBounded() {
        val dir=Files.createTempDirectory("cortex-journal").toFile()
        try {
            val journal=CortexDiagnosticJournal(dir,"opencode")
            journal.append("stage products running");journal.append("EXIT 17; completed=false")
            val tail=journal.tail()
            assertEquals(2,tail.size);assertTrue(tail[0].endsWith("stage products running"))
            assertTrue(tail[1].endsWith("EXIT 17; completed=false"))
            assertThrows(IllegalArgumentException::class.java){CortexDiagnosticJournal(dir,"other")}
            File(dir,"opencode.log").writeText("x".repeat(1024*1024+1))
            journal.append("next operation")
            assertTrue(File(dir,"opencode.previous.log").isFile)
            assertEquals(1,journal.tail().size)
            assertThrows(IllegalArgumentException::class.java){CortexDiagnosticJournal(dir,"../unsafe")}
        }finally{dir.deleteRecursively()}
    }
}
