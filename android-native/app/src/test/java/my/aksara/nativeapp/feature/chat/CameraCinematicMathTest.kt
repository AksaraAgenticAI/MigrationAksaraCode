package my.aksara.nativeapp.feature.chat
import org.junit.Assert.*
import org.junit.Test
class CameraCinematicMathTest {
    @Test fun interpolatesSubjectAndDoesNotExtrapolateLostTrack() {
        val a=CameraFocusKey(0,0.2f,0.5f,0.1f,0.2f)
        val b=a.copy(timeUs=1_000_000,x=0.6f)
        assertEquals(0.4f,CameraCinematicMath.at(listOf(a,b),500_000)!!.x,0.0001f)
        assertNull(CameraCinematicMath.at(listOf(a,b),3_000_000))
        assertNull(CameraCinematicMath.at(listOf(a,b.copy(timeUs=5_000_000)),2_000_000))
    }
}
