package my.aksara.nativeapp.feature.chat

import org.junit.Assert.*
import org.junit.Test

class CameraUltimateModeTest {
    @Test fun normalPhotographyDoesNotInjectAnAiPrompt() {
        listOf(CameraUltimateMode.PHOTO, CameraUltimateMode.VIDEO, CameraUltimateMode.PORTRAIT,
            CameraUltimateMode.NIGHT, CameraUltimateMode.HDR, CameraUltimateMode.PRO).forEach {
            assertTrue(it.prompt().isBlank())
        }
    }

    @Test fun visionModesHaveDistinctIntentAndSearchUsesExistingProtocol() {
        val modes = listOf(CameraUltimateMode.VISION, CameraUltimateMode.TEXT, CameraUltimateMode.SCAN, CameraUltimateMode.SEARCH)
        assertTrue(modes.all { it.prompt().isNotBlank() })
        assertEquals(modes.size, modes.map { it.prompt() }.distinct().size)
        assertTrue(CameraUltimateMode.SEARCH.prompt().startsWith("CAMERA_VISION_SEARCH:"))
    }

    @Test fun onlyOemComputationalModesRequestExtensions() {
        assertEquals(setOf(CameraUltimateMode.PORTRAIT, CameraUltimateMode.NIGHT, CameraUltimateMode.HDR),
            CameraUltimateMode.entries.filter { it.extension != null }.toSet())
    }
}
