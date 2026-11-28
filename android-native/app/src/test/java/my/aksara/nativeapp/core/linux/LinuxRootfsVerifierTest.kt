package my.aksara.nativeapp.core.linux

import java.io.File
import java.nio.file.Files
import java.nio.file.Paths
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class LinuxRootfsVerifierTest {
    @get:Rule val temporaryFolder = TemporaryFolder()
    @Test fun guestLinksNeedNotResolveOnAndroidHost() {
        val root = temporaryFolder.newFolder("kali")
        val bin = File(root, "usr/bin").apply { mkdirs() }
        for (name in listOf("sh", "apt", "dpkg"))
            Files.createSymbolicLink(File(bin, name).toPath(), Paths.get("/guest-not-on-host/" + name))
        assertTrue(LinuxRootfsVerifier.hasRequiredCommands(root))
    }
    @Test fun missingCommandsAreNotReady() {
        val root = temporaryFolder.newFolder("missing")
        assertEquals(listOf("usr/bin/sh", "usr/bin/apt", "usr/bin/dpkg"), LinuxRootfsVerifier.missingRequiredCommands(root))
        assertFalse(LinuxRootfsVerifier.hasRequiredCommands(root))
    }
}
