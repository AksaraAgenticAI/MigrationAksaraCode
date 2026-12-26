package my.aksara.nativeapp.feature.chat

import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.nio.file.Files

class AksaraNativeCapabilitiesTest {
    @get:Rule val temporary = TemporaryFolder()
    @Test fun explorerListsOnlyRegularFilesAndDirectories() {
        val root = temporary.newFolder("workspace")
        File(root,"sub").mkdir()
        File(root,"hello.txt").writeText("hello")
        val external = temporary.newFolder("external")
        Files.createSymbolicLink(File(root,"outside").toPath(),external.toPath())
        val rows = WorkspaceExplorerPolicy.list(root,emptyList())
        assertEquals(listOf("sub","hello.txt"),rows.map { it.name })
        assertEquals(5L,rows.last().bytes)
    }
    @Test fun explorerRejectsTraversalAndSymlink() {
        val root = temporary.newFolder("workspace")
        val other = temporary.newFolder("external")
        Files.createSymbolicLink(File(root,"link").toPath(),other.toPath())
        for (parts in listOf(listOf(".."),listOf("link"),listOf("a/b"),listOf("."))) {
            assertTrue(runCatching { WorkspaceExplorerPolicy.resolve(root,parts) }.isFailure)
        }
    }
}
