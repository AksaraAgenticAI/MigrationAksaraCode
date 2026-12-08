package my.aksara.nativeapp.feature.chat
import org.junit.Assert.assertEquals
import org.junit.Test
class CameraDirectorTest {
    private val face=CameraFaceRegion(0L,.5f,.5f,.16f,.24f)
    @Test fun adviceUsesMeasuredLightAndFraming(){
        assertEquals("Find more light",CameraDirector.guidance(CameraLiveQuality(10,20),face,true))
        assertEquals("Reduce harsh light",CameraDirector.guidance(CameraLiveQuality(95,20),face,true))
        assertEquals("Face the camera",CameraDirector.guidance(CameraLiveQuality(55,20),null,true))
        assertEquals("Move closer",CameraDirector.guidance(CameraLiveQuality(55,20),face.copy(rx=.04f),true))
        assertEquals("Center your face",CameraDirector.guidance(CameraLiveQuality(55,20),face.copy(x=.85f),true))
        assertEquals("Hold steady",CameraDirector.guidance(CameraLiveQuality(55,1),face,true))
        assertEquals("Ready",CameraDirector.guidance(CameraLiveQuality(55,20),face,true))
    }
}
