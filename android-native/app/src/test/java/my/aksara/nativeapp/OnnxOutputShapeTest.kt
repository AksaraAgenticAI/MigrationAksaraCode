package my.aksara.nativeapp

import my.aksara.nativeapp.core.embedding.OnnxOutputShapePolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class OnnxOutputShapeTest {
    @Test fun acceptsOnlyManifestCompatiblePooledAndTokenOutputs() {
        assertEquals(OnnxOutputShapePolicy.Layout.POOLED,
            OnnxOutputShapePolicy.layout(longArrayOf(1, 384), sequenceLength = 128, dimensions = 384))
        assertEquals(OnnxOutputShapePolicy.Layout.TOKEN_EMBEDDINGS,
            OnnxOutputShapePolicy.layout(longArrayOf(1, 128, 384), sequenceLength = 128, dimensions = 384))
    }

    @Test fun rejectsWrongBatchSequenceRankAndDimensions() {
        listOf(
            longArrayOf(2, 384),
            longArrayOf(1, 127, 384),
            longArrayOf(1, 128, 768),
            longArrayOf(128, 384),
            longArrayOf(1, 128, 384, 1)
        ).forEach { shape ->
            assertThrows(IllegalArgumentException::class.java) {
                OnnxOutputShapePolicy.layout(shape, sequenceLength = 128, dimensions = 384)
            }
        }
    }
}
