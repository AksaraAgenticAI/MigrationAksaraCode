package my.aksara.nativeapp.feature.chat
import org.junit.Assert.*
import org.junit.Test
class CameraRegionTrackerTest {
    @Test fun stableIdForOverlapAndNewIdAfterExpiry() {
        val t=CameraRegionTracker()
        fun d(x: Float)=CameraTrackDetection("cup",CameraTrackBox(x,0f,x+0.2f,0.2f),0.9f)
        val id=t.update(listOf(d(0f))).single().id
        assertEquals(id,t.update(listOf(d(0.02f))).single().id)
        repeat(3){t.update(emptyList())}
        assertNotEquals(id,t.update(listOf(d(0.02f))).single().id)
    }
    @Test fun noAssociationAcrossLabelsOrInvalidBounds() {
        val t=CameraRegionTracker()
        val box=CameraTrackBox(0f,0f,0.2f,0.2f)
        val a=t.update(listOf(CameraTrackDetection("cup",box,1f))).single()
        assertNotEquals(a.id,t.update(listOf(CameraTrackDetection("bottle",box,1f))).single().id)
        assertTrue(t.update(listOf(CameraTrackDetection("cup",CameraTrackBox(1f,1f,0f,0f),1f))).isEmpty())
    }
}
