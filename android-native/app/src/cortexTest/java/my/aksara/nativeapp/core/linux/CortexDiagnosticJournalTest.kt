package my.aksara.nativeapp.core.linux

import org.junit.Assert.*
import org.junit.Test
import java.nio.file.Files
import java.io.File

class CortexDiagnosticJournalTest {
    @Test fun historyIsChronologicalBoundedAndOwnedByOneAgent() {
        val dir=Files.createTempDirectory("cortex-journal").toFile()
        try {
            val journal=CortexDiagnosticJournal(dir,"hermes")
            journal.append("stage products running");journal.append("EXIT 17; completed=false")
            val tail=journal.tail()
            assertEquals(2,tail.size);assertTrue(tail[0].endsWith("stage products running"))
            assertTrue(tail[1].endsWith("EXIT 17; completed=false"))
            assertTrue(CortexDiagnosticJournal(dir,"opencode").tail().isEmpty())
            File(dir,"hermes.log").writeText("x".repeat(1024*1024+1))
            journal.append("next operation")
            assertTrue(File(dir,"hermes.previous.log").isFile)
            assertEquals(1,journal.tail().size)
            assertThrows(IllegalArgumentException::class.java){CortexDiagnosticJournal(dir,"../unsafe")}
        }finally{dir.deleteRecursively()}
    }
}
