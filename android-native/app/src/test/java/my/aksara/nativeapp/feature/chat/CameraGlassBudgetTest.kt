package my.aksara.nativeapp.feature.chat

import org.junit.Assert.*
import org.junit.Test

class CameraGlassBudgetTest {
    @Test fun copyIsBoundedAndPreservesViewfinderAspect() {
        assertEquals(216 to 480,CameraGlassBudget.copySize(1080,2400))
        assertEquals(480 to 216,CameraGlassBudget.copySize(2400,1080))
        assertEquals(320 to 240,CameraGlassBudget.copySize(320,240))
        assertNull(CameraGlassBudget.copySize(0,0))
        assertNull(CameraGlassBudget.copySize(1440,3200))
    }

    @Test fun stableTintDoesNotDependOnSceneBrightness() {
        assertEquals(.48f,CameraGlassBudget.tint().alpha,.01f)
    }

    @Test fun slowReadbackAndRecordingReduceSampling() {
        assertEquals(250L,CameraGlassBudget.interval(false,10L))
        assertEquals(500L,CameraGlassBudget.interval(true,10L))
        assertEquals(1000L,CameraGlassBudget.interval(false,30L))
        assertEquals(2000L,CameraGlassBudget.interval(true,60L))
    }
}
