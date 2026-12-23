package my.aksara.nativeapp.core.linux

import org.junit.Assert.*
import org.junit.Test

class LinuxFilePolicyTest {
    @Test fun backupExcludesCommonSecrets() {
        assertFalse(LinuxVaultPaths.includeInBackup(".ssh/id_ed25519"))
        assertFalse(LinuxVaultPaths.includeInBackup(".config/gh/hosts.yml"))
        assertFalse(LinuxVaultPaths.includeInBackup("project/.env.production"))
        assertFalse(LinuxVaultPaths.includeInBackup("project/service.key"))
        assertFalse(LinuxVaultPaths.includeInBackup("project/../escape"))
        assertFalse(LinuxVaultPaths.includeInBackup("/workspace/file.txt"))
        assertFalse(LinuxVaultPaths.includeInBackup("evil\\path"))
        assertTrue(LinuxVaultPaths.includeInBackup("src/main.py"))
    }

    @Test fun preservesUsefulFileExtensions() {
        assertEquals("about_you.py", LinuxFileNames.safeName("about_you.py"))
        assertEquals("About_You_00-02.mp3", LinuxFileNames.safeName("About_You_00-02.mp3"))
    }

    @Test fun stripsTraversalAndControlCharacters() {
        assertEquals("private.key", LinuxFileNames.safeName("../../private.key"))
        assertEquals("run.py", LinuxFileNames.safeName("C:\\Users\\any\\run.py"))
        assertEquals("a_b.txt", LinuxFileNames.safeName("a\nb.txt"))
        assertEquals("imported-file", LinuxFileNames.safeName("..."))
        assertEquals("imported-file", LinuxFileNames.safeName(null))
    }

    @Test fun duplicatesNeverOverwritePreviousImport() {
        assertEquals("song.mp3", LinuxFileNames.numbered("song.mp3", 0))
        assertEquals("song-1.mp3", LinuxFileNames.numbered("song.mp3", 1))
        assertEquals("script-1", LinuxFileNames.numbered("script", 1))
    }
}
