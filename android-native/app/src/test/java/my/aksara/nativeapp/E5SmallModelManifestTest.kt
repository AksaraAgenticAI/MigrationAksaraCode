package my.aksara.nativeapp

import my.aksara.nativeapp.core.embedding.E5SmallModelManifest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class E5SmallModelManifestTest {
    @Test fun pinsTheSelectedMultilingualE5ArtifactPair() {
        assertEquals("intfloat/multilingual-e5-small", E5SmallModelManifest.MODEL_ID)
        assertEquals(384, E5SmallModelManifest.DIMENSIONS)
        assertTrue(E5SmallModelManifest.MODEL_SHA256.matches(Regex("[a-f0-9]{64}")))
        assertTrue(E5SmallModelManifest.TOKENIZER_SHA256.matches(Regex("[a-f0-9]{64}")))
        assertTrue(E5SmallModelManifest.MODEL_VERSION.matches(Regex("[A-Za-z0-9._:-]{1,100}")))
    }

    @Test fun keepsPinnedModelWithinRuntimeFileBudget() {
        assertTrue(E5SmallModelManifest.MODEL_MAX_BYTES <= 256L * 1024L * 1024L)
        assertEquals(256, E5SmallModelManifest.MAX_SEQUENCE_LENGTH)
    }
}
