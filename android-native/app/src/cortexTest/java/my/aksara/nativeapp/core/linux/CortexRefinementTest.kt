package my.aksara.nativeapp.core.linux

import java.io.File
import org.junit.Assert.*
import org.junit.Test

class CortexRefinementTest {
    @Test fun telemetryUsesMeasuredCapacityAndRealLowMemorySignal(){
        assertEquals(0,cortexTelemetryLevel(null))
        assertEquals(0,cortexTelemetryLevel(Float.NaN))
        assertEquals(1,cortexTelemetryLevel(0f))
        assertEquals(1,cortexTelemetryLevel(.79f))
        assertEquals(2,cortexTelemetryLevel(.80f))
        assertEquals(3,cortexTelemetryLevel(.95f))
        assertEquals(3,cortexTelemetryLevel(.3f,true))
        assertEquals(3,cortexTelemetryLevel(null,true))
        assertEquals(.25f,requireNotNull(cortexAppCpuFraction(1000,1000,4)),.0001f)
    }
    @Test fun catalogHas150UniqueLessonsIn25Categories() {
        val file=listOf(File("src/cortex/assets/cortex-advanced-tutorials.tsv"),File("app/src/cortex/assets/cortex-advanced-tutorials.tsv"),File("android-native/app/src/cortex/assets/cortex-advanced-tutorials.tsv")).first{it.isFile}
        val tutorials=file.readLines().filter(String::isNotBlank).map{requireNotNull(CortexAdvancedTutorials.parse(it))}
        assertEquals(150,tutorials.size)
        assertEquals(25,tutorials.map{it.category}.distinct().size)
        assertEquals(150,tutorials.map{it.category to it.title}.distinct().size)
        assertEquals(1050,tutorials.sumOf{it.steps.size})
        assertTrue(tutorials.all{it.steps.count{step->step.command.isNotBlank()}==4})
        assertTrue(tutorials.all{it.steps.last().explanation.isNotBlank()})
        assertTrue(tutorials.all{it.level in setOf("Advanced","Expert")})
        assertNull(CortexAdvancedTutorials.parse("malformed"))
    }
    @Test fun clipboardKeepsPreviousEntriesDeduplicatesAndBounds() {
        CortexClipboardHistory.clear()
        try {
            assertEquals(listOf("git status"),CortexClipboardHistory.merge(listOf("git status"),emptyList()))
            assertEquals(listOf("pwd","git status"),CortexClipboardHistory.merge(listOf("pwd"),emptyList()))
            assertEquals(listOf("git status","pwd"),CortexClipboardHistory.merge(listOf("git status"),emptyList()))
            assertEquals(listOf("ls\npwd","git status","pwd"),CortexClipboardHistory.merge(listOf("ls\npwd"),emptyList()))
            assertEquals(100,CortexClipboardHistory.merge((1..120).map{"echo "+it},emptyList()).size)
            CortexClipboardHistory.clear()
            assertTrue(CortexClipboardHistory.merge(emptyList(),emptyList()).isEmpty())
        } finally { CortexClipboardHistory.clear() }
    }
    @Test fun clipboardRejectsRecognizableSecretsAndTruncation() {
        assertFalse(CortexClipboardHistory.eligible("export API_KEY=dummy"))
        assertFalse(CortexClipboardHistory.eligible("Authorization: Bearer dummy"))
        assertFalse(CortexClipboardHistory.eligible("-----BEGIN PRIVATE KEY-----"))
        assertFalse(CortexClipboardHistory.eligible("a".repeat(12001)))
        assertFalse(CortexClipboardHistory.eligible("ls\u001b[2J"))
        assertTrue(CortexClipboardHistory.eligible("git status\npwd"))
    }
}
