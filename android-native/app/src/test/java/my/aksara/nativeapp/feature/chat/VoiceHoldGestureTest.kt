package my.aksara.nativeapp.feature.chat
import org.junit.Assert.*
import org.junit.Test
class VoiceHoldGestureTest {
    @Test fun releaseOnlyAfterHold(){val g=VoiceHoldGesture(72f);assertFalse(g.finish());g.start();assertTrue(g.finish());assertFalse(g.finish())}
    @Test fun cancellationCannotBeRearmedByDraggingBack(){val g=VoiceHoldGesture(72f);g.start();g.drag(-80f);g.drag(100f);assertFalse(g.finish());g.start();g.cancel();assertFalse(g.finish())}
}
