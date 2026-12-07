package my.aksara.nativeapp.feature.chat
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
@RunWith(AndroidJUnit4::class)
class CameraAcceleratorDeviceTest {
    @Test fun halideAotPreservesConstantColorAndHandlesOddWidth() {
        val pixels=CameraAccelerators.smokeHalide()
        assertEquals(63,pixels.size)
        assertTrue(pixels.all{it==0xff4080c0.toInt()})
    }
    @Test fun realNcnnModelOnVulkanCapableDevice() {
        val context=InstrumentationRegistry.getInstrumentation().targetContext
        assumeTrue("NCNN Vulkan unavailable",CameraAccelerators.smokeVulkanDevices()>0)
        val output=CameraAccelerators.smokeVulkan(context)
        assertEquals(64*64,output.size)
        assertTrue(output.all{it ushr 24==255})
        assertTrue(output.distinct().size>1)
    }
}
