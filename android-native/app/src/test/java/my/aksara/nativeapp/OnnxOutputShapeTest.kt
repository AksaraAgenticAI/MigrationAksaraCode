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

    @Test fun directPoolingPreservesMaskArithmeticAndBufferPosition() {
        val values = java.nio.FloatBuffer.wrap(floatArrayOf(99f, 1f, 3f, Float.NaN, Float.NaN, 5f, 7f))
        values.position(1)
        val pooled = my.aksara.nativeapp.core.embedding.OnnxMeanPooling.pool(values, longArrayOf(1, 0, 1), 2)
        org.junit.Assert.assertArrayEquals(floatArrayOf(3f, 5f), pooled, 0f)
        assertEquals(1, values.position())
        assertThrows(IllegalArgumentException::class.java) {
            my.aksara.nativeapp.core.embedding.OnnxMeanPooling.pool(values, longArrayOf(1, 1, 1), 2)
        }
        assertThrows(IllegalArgumentException::class.java) {
            my.aksara.nativeapp.core.embedding.OnnxMeanPooling.pool(values, longArrayOf(0, 0, 0), 2)
        }
    }
}
