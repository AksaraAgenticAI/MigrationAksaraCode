package my.aksara.nativeapp.core.linux

import org.junit.Assert.*
import org.junit.Test

class CortexRuntimeFactsTest {
    @Test fun releaseIsReadFromOsReleaseNotAssumed() {
        assertEquals("Ubuntu 26.04 LTS",CortexRuntimeFacts.prettyName("NAME=\"Ubuntu\"\nPRETTY_NAME=\"Ubuntu 26.04 LTS\"\n"))
        assertNull(CortexRuntimeFacts.prettyName(null))
        assertNull(CortexRuntimeFacts.prettyName("NAME=Ubuntu\n"))
        assertNull(CortexRuntimeFacts.prettyName("PRETTY_NAME=\"bad\u0007\"\n"))
    }
    @Test fun factsReportOnlyVerifiedToolsAndTheArchitecture() {
        val text=CortexRuntimeFacts.describe("Ubuntu 26.04 LTS","arm64-v8a","16","/home/cortex/app",mapOf("git" to true,"cargo" to false))
        assertTrue(text.contains("Ubuntu 26.04 LTS"))
        assertTrue(text.contains("arm64-v8a"))
        assertTrue(text.contains("Tiada PRoot, tiada root"))
        assertTrue(text.contains("Tool tersedia pada PATH: git"))
        assertTrue(text.contains("Tool tiada: cargo"))
        assertTrue(text.contains("/home/cortex/app"))
        val unknown=CortexRuntimeFacts.describe(null,null,null,null,emptyMap())
        assertTrue(unknown.contains("tidak dapat dibaca"))
        assertFalse(unknown.contains("Direktori kerja"))
        assertTrue(unknown.length<=CortexRuntimeFacts.MAX_CHARS)
    }
    @Test fun hostPathsMapToGuestPathsOnlyInsideTheRoot() {
        val root=java.io.File("/data/user/0/app/files/cortex")
        assertEquals("/root/aksara-agent-workspace/demo",CortexRuntimeFacts.guestPath(root,java.io.File(root,"root/aksara-agent-workspace/demo")))
        assertEquals("/",CortexRuntimeFacts.guestPath(root,root))
        assertNull(CortexRuntimeFacts.guestPath(root,java.io.File("/data/user/0/app/files/cortex-other")))
    }
    @Test fun objectiveKeepsGuidanceRuntimeAndUserTextInOrder() {
        val runtime=CortexRuntimeFacts.describe("Ubuntu","arm64-v8a","16",null,emptyMap())
        val text=CortexNativeAgentEngine.localizedObjective("betulkan ujian",runtime)
        assertTrue(text.indexOf("Persekitaran runtime")<text.indexOf("Objektif pengguna:"))
        assertTrue(text.endsWith("Objektif pengguna:\nbetulkan ujian"))
        assertTrue(CortexNativeAgentEngine.localizedObjective("x").endsWith("Objektif pengguna:\nx"))
    }
}
