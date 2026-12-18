package my.aksara.engine.localinference

import java.io.ByteArrayInputStream
import java.io.File
import java.net.URI
import java.security.MessageDigest
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class LocalModelManagerTest {
    private val bytes = byteArrayOf(71,71,85,70,3,0,0,0) + ByteArray(32)
    private val sha = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
    private val revision = "a".repeat(40)
    private val fixture = LocalModelManifest("fixture",revision,
        "https://huggingface.co/owner/model/resolve/$revision/model.gguf",
        "Apache-2.0",sha,bytes.size.toLong(),512)

    @Test fun explicitDownloadSelectionSurvivesNewManagerAndRemovalRequiresDeselect() = runBlocking {
        val root = java.nio.file.Files.createTempDirectory("aksara-model-manager").toFile()
        try {
            val catalog = LocalModelCatalog(listOf(fixture))
            val manager = LocalModelManager(root,catalog)
            val progress = mutableListOf<Pair<Long,Long>>()
            assertNull(manager.selectedDescriptor())
            assertNull(manager.installedDescriptorForMemory())
            assertTrue(manager.install("unknown",{_,_->}) { error("unapproved source") } is LocalInferenceResult.Failure)
            val result = manager.install("fixture",{ done,total -> progress.add(done to total) }) {
                ByteArrayInputStream(bytes)
            } as LocalInferenceResult.Success
            assertEquals(listOf(0L to bytes.size.toLong(),bytes.size.toLong() to bytes.size.toLong()),progress)
            assertTrue(manager.states().single().installed)
            assertFalse(manager.states().single().selected)
            assertNull(manager.selectedDescriptor())
            assertEquals(result.value,manager.installedDescriptorForMemory())
            assertNull(manager.selectedDescriptor())
            assertFalse(manager.states().single().selected)
            assertTrue(manager.select("fixture") is LocalInferenceResult.Success)
            val reopened = LocalModelManager(root,catalog)
            assertEquals(result.value,reopened.selectedDescriptor())
            assertTrue(reopened.states().single().selected)
            assertTrue(reopened.remove("fixture") is LocalInferenceResult.Failure)
            File(result.value.absolutePath).writeBytes(bytes.copyOf(10))
            assertNull(reopened.selectedDescriptor())
            assertNull(reopened.installedDescriptorForMemory())
            assertTrue(reopened.remove("fixture") is LocalInferenceResult.Failure)
            assertTrue(reopened.clearSelection() is LocalInferenceResult.Success)
            assertTrue(reopened.remove("fixture") is LocalInferenceResult.Success)
            assertFalse(reopened.states().single().installed)
            assertNull(reopened.selectedDescriptor())
        } finally { root.deleteRecursively() }
        Unit
    }

    @Test fun memoryPurposeChoosesSmallestInstalledArtifactWithoutChangingChatSelection()=runBlocking {
        val root=java.nio.file.Files.createTempDirectory("aksara-memory-model").toFile()
        try {
            val biggerBytes=bytes+ByteArray(32){1}
            val biggerSha=MessageDigest.getInstance("SHA-256").digest(biggerBytes).joinToString(""){"%02x".format(it)}
            val bigger=fixture.copy(modelId="bigger",sha256=biggerSha,bytes=biggerBytes.size.toLong())
            val manager=LocalModelManager(root,LocalModelCatalog(listOf(bigger,fixture)))
            val large=manager.install("bigger",{_,_->}){ByteArrayInputStream(biggerBytes)} as LocalInferenceResult.Success
            assertTrue(manager.select("bigger") is LocalInferenceResult.Success)
            val small=manager.install("fixture",{_,_->}){ByteArrayInputStream(bytes)} as LocalInferenceResult.Success
            assertEquals(small.value,manager.installedDescriptorForMemory())
            assertEquals(large.value,manager.installedDescriptorForMemory(setOf(small.value.expectedSha256)))
            assertNull(manager.installedDescriptorForMemory(setOf(small.value.expectedSha256,large.value.expectedSha256)))
            assertEquals(large.value,manager.selectedDescriptor())
            assertTrue(manager.remove("fixture") is LocalInferenceResult.Success)
            assertEquals(large.value,manager.installedDescriptorForMemory())
            assertEquals(large.value,manager.selectedDescriptor())
        }finally{root.deleteRecursively()}
        Unit
    }

    @Test fun rejectsUnpinnedCatalogAndForeignRedirects() {
        assertTrue(LocalModelDownload.isPinnedSource(fixture))
        assertFalse(LocalModelDownload.isPinnedSource(fixture.copy(sourceUrl=fixture.sourceUrl.replace(revision,"main"))))
        assertFalse(LocalModelDownload.isPinnedSource(fixture.copy(sourceUrl=fixture.sourceUrl.replace("huggingface.co","other.test"))))
        assertFalse(LocalModelDownload.allowedRedirect(URI("https://huggingface.co.evil.test/file")))
        assertFalse(LocalModelDownload.allowedRedirect(URI("https://hf.co@evil.test/file")))
        assertFalse(LocalModelDownload.allowedRedirect(URI("http://huggingface.co/file")))
        assertFalse(LocalModelDownload.allowedRedirect(URI("https://huggingface.co:8443/file")))
        assertTrue(LocalModelDownload.allowedRedirect(URI("https://cas-bridge.xethub.hf.co/file?signature=abc")))
        assertThrows(IllegalArgumentException::class.java) {
            LocalModelCatalog(listOf(fixture.copy(sourceUrl="https://example.org/file.gguf")))
        }
        assertTrue(LocalModelCatalog(emptyList()).available().isEmpty())
    }

    @Test fun validatesResumeRangesAndRejectsUnexpectedPartialResponse(){
        assertEquals(10L,LocalModelDownload.acceptedOffset(206,10L,40L,"bytes 10-39/40",30L))
        assertEquals(0L,LocalModelDownload.acceptedOffset(200,10L,40L,null,40L))
        for(range in listOf("bytes 11-39/40","bytes 10-38/40","bytes 10-39/41",null)){
            assertThrows(java.io.IOException::class.java){LocalModelDownload.acceptedOffset(206,10L,40L,range,30L)}
        }
        assertThrows(java.io.IOException::class.java){LocalModelDownload.acceptedOffset(206,0L,40L,"bytes 0-39/40",40L)}
        assertThrows(java.io.IOException::class.java){LocalModelDownload.acceptedOffset(200,10L,40L,null,30L)}
    }

    @Test fun interruptedTransferResumesAfterNewStoreAndVerifiesAllBytes()=runBlocking{
        val root=java.nio.file.Files.createTempDirectory("aksara-resume").toFile()
        try{
            val first=LocalModelStore(root).downloadApproved(fixture,{_,_->}){
                LocalModelDownload.Transfer(ByteArrayInputStream(bytes.copyOf(20)),0)
            }
            assertTrue(first is LocalInferenceResult.Failure)
            val partial=File(root,".partial-$sha.gguf")
            assertEquals(20L,partial.length())
            assertFalse(File(root,"$sha.gguf").exists())
            val second=LocalModelStore(root).downloadApproved(fixture,{_,_->}){offset->
                assertEquals(20L,offset)
                LocalModelDownload.Transfer(ByteArrayInputStream(bytes.copyOfRange(offset.toInt(),bytes.size)),offset)
            }
            assertTrue(second is LocalInferenceResult.Success)
            assertArrayEquals(bytes,File(root,"$sha.gguf").readBytes())
            assertFalse(partial.exists())
        }finally{root.deleteRecursively()}
        Unit
    }

    @Test fun corruptPartialNeverBecomesInstalled()=runBlocking{
        val root=java.nio.file.Files.createTempDirectory("aksara-bad-resume").toFile()
        try{
            val partial=File(root,".partial-$sha.gguf")
            partial.writeBytes(ByteArray(20))
            val result=LocalModelStore(root).downloadApproved(fixture,{_,_->}){offset->
                LocalModelDownload.Transfer(ByteArrayInputStream(bytes.copyOfRange(offset.toInt(),bytes.size)),offset)
            }
            assertTrue(result is LocalInferenceResult.Failure)
            assertFalse(partial.exists())
            assertFalse(File(root,"$sha.gguf").exists())
        }finally{root.deleteRecursively()}
        Unit
    }
}
