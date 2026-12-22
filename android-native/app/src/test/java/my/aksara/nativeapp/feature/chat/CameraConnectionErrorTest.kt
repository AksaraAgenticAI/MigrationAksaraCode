package my.aksara.nativeapp.feature.chat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CameraConnectionErrorTest {
    private val waiting = "Preview is not active yet."

    @Test fun aPreviewThatArrivesLateRemovesTheWaitingError() {
        assertNull(cameraErrorOnStream(waiting, waiting, live = true))
    }
    @Test fun theErrorStaysWhileThereIsNoPreview() {
        assertEquals(waiting, cameraErrorOnStream(waiting, waiting, live = false))
    }
    @Test fun aCaptureErrorIsNotHiddenByThePreview() {
        assertEquals("Not enough storage.", cameraErrorOnStream("Not enough storage.", waiting, live = true))
        assertEquals("Not enough storage.", cameraErrorOnStream("Not enough storage.", null, live = true))
    }
}
