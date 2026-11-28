package my.aksara.nativeapp.core.linux

import org.junit.Assert.*
import org.junit.Test
import org.junit.Rule
import org.junit.rules.TemporaryFolder
import java.io.File

class KaliMigrationFoundationTest {
    @get:Rule val temp = TemporaryFolder()

    @Test fun bundleReadinessIdentifiesMissingParts() {
        assertNull(AksaraLinuxRuntime.bundleProblem(true, true, true, true))
        val missing = AksaraLinuxRuntime.bundleProblem(true, false, false, false)!!
        assertTrue(missing.contains("libaksara_proot.so"))
        assertTrue(missing.contains("libaksara_proot_loader.so"))
        assertTrue(missing.contains("manifest Kali"))
        assertTrue(AksaraLinuxRuntime.bundleProblem(false, true, true, true)!!.contains("ARM64 ABI"))
    }

    @Test fun detectsKaliFromGuestNotHost() {
        val root = temp.newFolder()
        File(root, "usr/lib").mkdirs()
        File(root, "usr/lib/os-release").writeText("ID=kali\nNAME=\"Kali GNU/Linux\"\nVERSION_ID=\"2026.3\"\n")
        val identity = LinuxRuntimeIdentity.detect(root)!!
        assertEquals("kali", identity.id)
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
