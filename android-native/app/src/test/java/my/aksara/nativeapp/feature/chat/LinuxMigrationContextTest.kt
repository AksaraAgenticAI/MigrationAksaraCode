package my.aksara.nativeapp.feature.chat

import org.junit.Assert.*
import org.junit.Test

class LinuxMigrationContextTest {
    @Test fun obsoleteInstructionsAreQuarantined() {
        assertTrue(LinuxMigrationContext.obsoleteNote("Alpine Linux"))
        assertTrue(LinuxMigrationContext.obsoleteNote("apk add python3"))
        assertTrue(LinuxMigrationContext.obsoleteNote("musl"))
        assertFalse(LinuxMigrationContext.obsoleteNote("apt install python3"))
        assertFalse(LinuxMigrationContext.obsoleteNote("Android APK release"))
    }

    @Test fun historicalTextRemainsAvailableWithExplicitLabel() {
        val text = "Old Linux was Alpine"
        val result = LinuxMigrationContext.historyForInference(text)
        assertTrue(result.contains("Rekod sejarah"))
        assertTrue(result.endsWith(text))
        if(my.aksara.nativeapp.BuildConfig.CORTEX_PREVIEW) assertTrue(LinuxMigrationContext.historyForInference("Kali Linux").startsWith("[Rekod sejarah"))
        else assertEquals("Kali Linux", LinuxMigrationContext.historyForInference("Kali Linux"))
    }

    @Test fun detectsRelevantQuestion() {
        assertTrue(LinuxMigrationContext.concernsLinux("gcc dah dipasang?"))
        assertTrue(LinuxMigrationContext.concernsLinux("apa distro kita"))
        assertTrue(LinuxMigrationContext.concernsLinux("Apa itu Cortex Engine?"))
        assertFalse(LinuxMigrationContext.concernsLinux("apa waktu solat"))
    }
}
