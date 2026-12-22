package my.aksara.nativeapp.core.linux

import org.junit.Assert.*
import org.junit.Test
import org.junit.Rule
import org.junit.rules.TemporaryFolder
import java.io.File

class LinuxPayloadFoundationTest {
    @get:Rule val temp = TemporaryFolder()

    @Test fun detectsDistroFromGuestNotHost() {
        val root = temp.newFolder()
        File(root, "usr/lib").mkdirs()
        File(root, "usr/lib/os-release").writeText("ID=ubuntu\nNAME=\"Ubuntu\"\nVERSION_ID=\"26.04\"\n")
        val identity = LinuxRuntimeIdentity.detect(root)!!
        assertEquals("ubuntu", identity.id)
        assertEquals("APT/DPKG", identity.packageManager)
    }

    @Test fun dpkgExcludesRemovedAndIncompletePackages() {
        val status = """Package: gcc
Status: install ok installed
Version: 15.1

Package: removed
Status: deinstall ok config-files
Version: 1

Package: python3
Version: 3.13
Status: install ok installed"""
        assertEquals(mapOf("gcc" to "15.1", "python3" to "3.13"),
            LinuxRuntimeIdentity.parseDpkg(status.lineSequence()))
    }

    @Test fun resumeRangeMustMatchPinnedSize() {
        assertTrue(LinuxPayloadDownload.validRange("bytes 10-99/100", 10, 100))
        assertFalse(LinuxPayloadDownload.validRange("bytes 9-99/100", 10, 100))
        assertFalse(LinuxPayloadDownload.validRange("bytes 10-99/101", 10, 100))
    }

    @Test fun digestMustMatchBeforeActivation() {
        val f = temp.newFile()
        f.writeText("abc")
        val manifest = LinuxPayloadDownload.Manifest("https://example.com/payload", 
            "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", 3)
        assertTrue(LinuxPayloadDownload.verify(f, manifest))
        f.writeText("abd")
        assertFalse(LinuxPayloadDownload.verify(f, manifest))
    }
}
