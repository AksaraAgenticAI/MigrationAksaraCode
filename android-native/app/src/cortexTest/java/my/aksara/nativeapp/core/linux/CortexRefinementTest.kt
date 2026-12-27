package my.aksara.nativeapp.core.linux

import org.junit.Assert.*
import org.junit.Test

class CortexRefinementTest {
    @Test fun appCpuFractionUsesElapsedCpuTime(){
        assertEquals(.25f,requireNotNull(cortexAppCpuFraction(1000,1000,4)),.0001f)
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
        listOf("export OPENAI_API_KEY='abcdef'","gh auth login --token abcdef","mysql --password=hunter","psql https://me:pw@host/db","kata laluan aku ialah rahsia99").forEach{
            assertFalse(it,CortexClipboardHistory.eligible(it))}
        // Naming a password or a token is an ordinary command or sentence; only its value stays out.
        listOf("git status\npwd","passwd","gh auth token","How do I reset my password?","grep -rn secret src/","curl -H \"Authorization: \$AUTH\" https://example.com",
            "export API_KEY=\$(cat key.txt)","gh auth login --with-token < token.txt","node tokenizer.js --token-limit 40").forEach{assertTrue(it,CortexClipboardHistory.eligible(it))}
    }
}
