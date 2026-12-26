package my.aksara.nativeapp.core.storage

import java.io.File
import java.nio.file.Files
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class RetiredQueueCleanupTest {
    @get:Rule val folder=TemporaryFolder()

    @Test fun onlyTheQueueLeavesAndAnEmptyPhoneIsDone(){
        val root=folder.newFolder("files")
        assertTrue(RetiredQueueCleanup.removeFiles(root))
        File(root,"autonomous-queues").mkdir();File(root,"autonomous-queues/a.json").writeText("{}")
        val artifact=File(root,"autonomous-projects/p/project.json").apply{parentFile!!.mkdirs();writeText("{}")}
        assertTrue(RetiredQueueCleanup.removeFiles(root))
        assertFalse(File(root,"autonomous-queues").exists());assertTrue(artifact.isFile)
    }
    @Test fun aLinkIsNeverFollowed(){
        val root=folder.newFolder("files");val outside=folder.newFolder("outside")
        val mine=File(outside,"mine.json").apply{writeText("{}")}
        Files.createSymbolicLink(File(root,"autonomous-queues").toPath(),outside.toPath())
        assertTrue(RetiredQueueCleanup.removeFiles(root));assertTrue(mine.isFile)
    }
}
