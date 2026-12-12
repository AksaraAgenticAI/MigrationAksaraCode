package my.aksara.nativeapp

import my.aksara.nativeapp.core.storage.VectorMath
import org.junit.Assert.assertEquals
import org.junit.Assert.assertArrayEquals
import java.nio.ByteBuffer
import org.junit.Assert.assertThrows
import org.junit.Test

class VectorIndexMathTest {
    @Test fun normalizationProducesUnitLengthVector() {
        val vector = VectorMath.normalized(floatArrayOf(3f, 4f))
        assertEquals(0.6f, vector[0], 0.0001f)
        assertEquals(0.8f, vector[1], 0.0001f)
        assertEquals(1f, VectorMath.cosineNormalized(vector, vector), 0.0001f)
    }

    @Test fun cosineRanksOrthogonalAndOppositeVectorsCorrectly() {
        val east = VectorMath.normalized(floatArrayOf(1f, 0f))
        val north = VectorMath.normalized(floatArrayOf(0f, 1f))
        val west = VectorMath.normalized(floatArrayOf(-1f, 0f))
        assertEquals(0f, VectorMath.cosineNormalized(east, north), 0.0001f)
        assertEquals(-1f, VectorMath.cosineNormalized(east, west), 0.0001f)
    }

    @Test fun invalidVectorsAreRejectedInsteadOfIndexed() {
        assertThrows(IllegalArgumentException::class.java) {
            VectorMath.normalized(floatArrayOf())
        }
        assertThrows(IllegalArgumentException::class.java) {
            VectorMath.normalized(floatArrayOf(0f, 0f))
        }
        assertThrows(IllegalArgumentException::class.java) {
            VectorMath.normalized(floatArrayOf(Float.NaN, 1f))
        }
    }

    @Test fun storedVectorDecodePreservesLegacyBytesAndRejectsInvalidPayloads() {
        val original = FloatArray(384) { i -> (i - 192) / 384f }
        original[0] = -0.0f
        val bytes = ByteBuffer.allocate(original.size * 4).apply {
            original.forEach { putFloat(it) }
        }.array()
        val decoded = VectorMath.decodeStored(bytes, original.size)
        assertArrayEquals(original.map { it.toRawBits() }.toIntArray(), decoded.map { it.toRawBits() }.toIntArray())
        assertThrows(IllegalArgumentException::class.java) {
            VectorMath.decodeStored(bytes, original.size - 1)
        }
        assertThrows(IllegalArgumentException::class.java) {
            VectorMath.decodeStored(ByteBuffer.allocate(4).putFloat(Float.NaN).array(), 1)
        }
        assertThrows(IllegalArgumentException::class.java) {
            VectorMath.decodeStored(ByteBuffer.allocate(4).putFloat(Float.POSITIVE_INFINITY).array(), 1)
        }
    }

    @Test fun mismatchedDimensionsAreRejected() {
        val vector = VectorMath.normalized(floatArrayOf(1f, 0f))
        assertThrows(IllegalArgumentException::class.java) {
            VectorMath.cosineNormalized(vector, floatArrayOf(1f))
        }
    }
}
