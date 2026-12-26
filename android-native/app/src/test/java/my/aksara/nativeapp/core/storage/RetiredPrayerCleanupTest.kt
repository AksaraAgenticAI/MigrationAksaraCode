package my.aksara.nativeapp.core.storage

import java.io.File
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class RetiredPrayerCleanupTest {
    @get:Rule val folder = TemporaryFolder()

    @Test fun onlyTheCopiedRecordingsGo() {
        val copies = folder.newFolder("prayer")
        File(copies, "azan").writeText("a"); File(copies, "azan-subuh").writeText("b")
        val other = folder.newFile("azan").apply { writeText("not ours") }
        assertTrue(RetiredPrayerCleanup.removeRecordings(folder.root))
        assertFalse(copies.exists())
        assertTrue(other.isFile)
        assertTrue("nothing to remove is done too", RetiredPrayerCleanup.removeRecordings(folder.root))
    }
    @Test fun anUnknownFileIsKept() {
        val stranger = File(folder.newFolder("prayer"), "note").apply { writeText("x") }
        assertFalse(RetiredPrayerCleanup.removeRecordings(folder.root))
        assertTrue(stranger.isFile)
    }
}
