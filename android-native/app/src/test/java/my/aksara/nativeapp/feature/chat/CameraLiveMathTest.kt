package my.aksara.nativeapp.feature.chat

import org.junit.Assert.*
import org.junit.Test
import java.nio.ByteBuffer

class CameraLiveMathTest {
    @Test fun paddedRowsAreNotTreatedAsImagePixels() {
        val bytes = byteArrayOf(0, -1, 33, 33, 0, -1, 33, 33)
        val result = CameraLiveMath.sample(ByteBuffer.wrap(bytes), 4, 1, 0, 0, 2, 2)
        assertEquals(CameraLiveQuality(50, 100), result)
    }
    @Test fun respectsBufferPositionAndPixelStride() {
        val buffer = ByteBuffer.wrap(byteArrayOf(99, 0, 33, -1, 33, 0, 33, -1, 33))
        buffer.position(1)
        assertEquals(CameraLiveQuality(50, 100), CameraLiveMath.sample(buffer, 4, 2, 0, 0, 2, 2))
        assertEquals(1, buffer.position())
    }
    @Test fun invalidEmptyPlanesReturnNull() {
        assertNull(CameraLiveMath.sample(ByteBuffer.allocate(0), 4, 1, 0, 0, 2, 2))
        assertNull(CameraLiveMath.sample(ByteBuffer.allocate(8), 0, 1, 0, 0, 2, 2))
    }
}
