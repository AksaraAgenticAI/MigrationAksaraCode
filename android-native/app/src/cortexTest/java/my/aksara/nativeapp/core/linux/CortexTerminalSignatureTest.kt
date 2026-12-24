package my.aksara.nativeapp.core.linux

import org.junit.Assert.assertEquals
import org.junit.Test

class CortexTerminalSignatureTest {
    @Test fun signatureIsRedOnlyOverAWallpaperAndFollowsItsBrightness() {
        assertEquals(0xFFB3001B.toInt(), CortexTerminalStyle.signatureColor("default", .67f))
        assertEquals(0xFFFF6B6B.toInt(), CortexTerminalStyle.signatureColor("default", .17f))
        for (brightness in listOf(.1f, .9f)) {
            assertEquals(0xFF155D55.toInt(), CortexTerminalStyle.signatureColor("light", brightness))
            assertEquals(0xFF9BE3D6.toInt(), CortexTerminalStyle.signatureColor("dark", brightness))
        }
    }
}
