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
    @Test fun textSampleDoesNotRejectSplitUtf8Character() {
        val file=temporary.newFile("utf8.txt")
        file.writeText("a".repeat(65535)+"漢"+"tail")
        assertTrue(WorkspaceOperations.textProfile(file).contains("sampel terhad"))
        file.writeBytes(byteArrayOf(0xc3.toByte(),0x28))
        assertTrue(runCatching{WorkspaceOperations.textProfile(file)}.isFailure)
    }
    @Test fun cpuUsesMeasuredProcessTimeAndRejectsInvalidIntervals() {
        val first = AksaraRuntimeSampler.Sample("","","","","","",100,1000)
        assertNull(AksaraRuntimeSampler.processCpuPercent(null,first))
        assertNull(AksaraRuntimeSampler.processCpuPercent(first,first))
        assertEquals(50.0,AksaraRuntimeSampler.processCpuPercent(first,first.copy(cpuMs=600,elapsedMs=2000))!!,0.001)
        assertEquals(150.0,AksaraRuntimeSampler.processCpuPercent(first,first.copy(cpuMs=1600,elapsedMs=2000))!!,0.001)
    }
}
