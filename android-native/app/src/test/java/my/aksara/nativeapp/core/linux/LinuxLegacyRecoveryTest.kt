package my.aksara.nativeapp.core.linux

import java.io.File
import java.nio.file.Files
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class LinuxLegacyRecoveryTest {
    @get:Rule val folder = TemporaryFolder()

    @Test fun noOldRootDoesNotCreateBackup() {
        assertNull(LinuxLegacyRecovery.preserve(folder.root))
        assertFalse(File(folder.root, "linux-legacy-recovery").exists())
    }

    @Test fun oldRootIsPreservedAndLinksAreNotFollowed() {
        val home = File(folder.root, "alpine-arm64/root").apply { mkdirs() }
        val original = File(home, "notes.txt").apply { writeText("user data") }
        val outside = File(folder.root, "outside.txt").apply { writeText("private") }
        Files.createSymbolicLink(File(home, "external-link").toPath(), outside.toPath())
        assertNotNull(LinuxLegacyRecovery.preserve(folder.root))
        val backup = File(folder.root, "linux-legacy-recovery")
        assertEquals("user data", File(backup, "notes.txt").readText())
        assertFalse(File(backup, "external-link").exists())
        assertEquals("user data", original.readText())
        assertEquals("private", outside.readText())
        assertNotNull(LinuxLegacyRecovery.preserve(folder.root))
    }
}
