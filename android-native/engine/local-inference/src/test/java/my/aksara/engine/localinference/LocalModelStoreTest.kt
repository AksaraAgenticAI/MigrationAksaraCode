package my.aksara.engine.localinference

import java.io.ByteArrayInputStream
import java.io.File
import java.security.MessageDigest
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class LocalModelStoreTest {
    @Test fun verifiedImportIsAtomicIdempotentAndRejectsChangedBytes() = runBlocking {
        val root = java.nio.file.Files.createTempDirectory("aksara-import").toFile()
        try {
            val bytes = byteArrayOf(71,71,85,70,3,0,0,0) + ByteArray(32)
            val hash = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
            val manifest = LocalModelManifest("fixture","a".repeat(40),"https://example.org/model.gguf",
                "MIT",hash,bytes.size.toLong(),512)
            val store = LocalModelStore(root)
            assertTrue(store.importApproved(manifest.copy(sha256="b".repeat(64))) { ByteArrayInputStream(bytes) } is LocalInferenceResult.Failure)
            assertTrue(root.listFiles().orEmpty().isEmpty())
            assertTrue(store.importApproved(manifest) { ByteArrayInputStream(bytes+byteArrayOf(1)) } is LocalInferenceResult.Failure)
            assertTrue(root.listFiles().orEmpty().isEmpty())
            val loaded = store.importApproved(manifest) { ByteArrayInputStream(bytes) } as LocalInferenceResult.Success
            val target = File(loaded.value.absolutePath)
            assertEquals("$hash.gguf",target.name)
            assertArrayEquals(bytes,target.readBytes())
            assertEquals(loaded,store.importApproved(manifest) { error("verified existing file must not reopen source") })
            target.writeBytes(bytes.copyOf(10))
            assertTrue(store.importApproved(manifest) { error("corrupted target must not be silently overwritten") } is LocalInferenceResult.Failure)
            assertEquals(10L,target.length())
            assertEquals(listOf(target.name),root.listFiles().orEmpty().map { it.name })
        } finally { root.deleteRecursively() }
        Unit
    }

    @Test fun rejectsUnpinnedAndUnsafeManifestBeforeOpeningStream() = runBlocking {
        val root = java.nio.file.Files.createTempDirectory("aksara-manifest").toFile()
        try {
            val manifest = LocalModelManifest("fixture","main","https://example.org/model.gguf","MIT",
                "a".repeat(64),40,512)
            val store = LocalModelStore(root)
            assertTrue(store.importApproved(manifest) { error("no stream") } is LocalInferenceResult.Failure)
            assertTrue(store.importApproved(manifest.copy(immutableRevision="a".repeat(40),sourceUrl="http://example.org/model.gguf")) {
                error("no stream")
            } is LocalInferenceResult.Failure)
        } finally { root.deleteRecursively() }
        Unit
    }
}
