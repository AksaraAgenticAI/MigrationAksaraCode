package my.aksara.nativeapp.core.storage

import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class RetiredMapCleanupTest {
    @get:Rule val folder=TemporaryFolder()
    @Test fun removesOnlyWhatTheMapKept(){
        for(name in listOf("mbgl-offline.db","mbgl-offline.db-journal","aksara_navigation_last_route.json","notes.db","offline.db"))folder.newFile(name)
        assertTrue(RetiredMapCleanup.removeFiles(folder.root))
        assertEquals(setOf("notes.db","offline.db"),folder.root.list()!!.toSet())
    }
}
