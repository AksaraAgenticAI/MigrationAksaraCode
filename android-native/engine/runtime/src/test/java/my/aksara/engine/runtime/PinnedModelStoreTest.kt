package my.aksara.engine.runtime

import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.File
import java.nio.file.Files
import java.security.MessageDigest

class PinnedModelStoreTest {
    @Test fun resumesVerifiesAndDeletesSharedArtifact()=runBlocking{
        val bytes=ByteArray(48){it.toByte()}
        val hash=MessageDigest.getInstance("SHA-256").digest(bytes).joinToString(""){"%02x".format(it.toInt() and 255)}
        val revision="a".repeat(40)
        val artifact=PinnedModelStore.Artifact("https://huggingface.co/example/model/resolve/$revision/speech.bin",revision,".bin",hash,bytes.size.toLong())
        val root=Files.createTempDirectory("speech-model-store").toFile()
        try{
            assertEquals(PinnedModelStore.Status.INTERRUPTED,PinnedModelStore.install(root,artifact,open={offset->
                assertEquals(0L,offset);PinnedModelTransport.Transfer(ByteArrayInputStream(bytes.copyOf(20)),0)
            }))
            assertFalse(PinnedModelStore.file(root,artifact).exists())
            assertEquals(PinnedModelStore.Status.INSTALLED,PinnedModelStore.install(root,artifact,open={offset->
                assertEquals(20L,offset);PinnedModelTransport.Transfer(ByteArrayInputStream(bytes.copyOfRange(20,bytes.size)),offset)
            }))
            assertTrue(PinnedModelStore.verify(PinnedModelStore.file(root,artifact),artifact))
            assertTrue(PinnedModelStore.remove(root,artifact))
            assertFalse(PinnedModelStore.file(root,artifact).exists())
        }finally{root.deleteRecursively()}
    }
    @Test fun rejectsMutableRevisionAndWrongFormat(){
        val rev="a".repeat(40)
        assertFalse(PinnedModelTransport.pinned("https://huggingface.co/x/y/resolve/main/a.bin",rev,".bin"))
        assertFalse(PinnedModelTransport.pinned("https://huggingface.co/x/y/resolve/$rev/a.bin",rev,".gguf"))
    }
}
