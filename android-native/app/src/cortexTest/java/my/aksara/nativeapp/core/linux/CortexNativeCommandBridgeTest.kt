package my.aksara.nativeapp.core.linux

import org.junit.Assert.*
import org.junit.Test

class CortexNativeCommandBridgeTest {
    @Test fun onlyExplicitNativeOperationsAreAccepted() {
        assertEquals(
            setOf("status", "battery", "storage", "clipboard-get", "clipboard-set", "notify", "open", "share", "notification-settings", "storage-settings"),
            CortexNativeCommandBridge.supportedActions()
        )
        assertFalse(CortexNativeCommandBridge.supportedActions().contains("shell"))
        assertFalse(CortexNativeCommandBridge.supportedActions().contains("intent"))
        assertFalse(CortexNativeCommandBridge.supportedActions().contains("exec"))
    }

    @Test fun browserRequestsAreRestrictedToSafeHttpSchemes() {
        assertTrue(CortexNativeCommandBridge.validWebUrl("https://example.com/path?q=1"))
        assertTrue(CortexNativeCommandBridge.validWebUrl("http://localhost:8080"))
        assertFalse(CortexNativeCommandBridge.validWebUrl("file:///etc/passwd"))
        assertFalse(CortexNativeCommandBridge.validWebUrl("javascript:alert(1)"))
        assertFalse(CortexNativeCommandBridge.validWebUrl("intent://example.com"))
        assertFalse(CortexNativeCommandBridge.validWebUrl("https://user:pass@example.com"))
        assertFalse(CortexNativeCommandBridge.validWebUrl("https://example.com\nmalicious"))
    }

    @Test fun refusedRequestsHaveAReasonAndFullLengthTextIsAccepted() {
        assertNull(CortexNativeCommandBridge.refusal("clipboard-set", "界".repeat(4096)))
        assertNotNull(CortexNativeCommandBridge.refusal("clipboard-set", "a".repeat(4097)))
        assertNotNull(CortexNativeCommandBridge.refusal("notify", "a\u0000b"))
        assertNotNull(CortexNativeCommandBridge.refusal("shell", "id"))
    }
}
