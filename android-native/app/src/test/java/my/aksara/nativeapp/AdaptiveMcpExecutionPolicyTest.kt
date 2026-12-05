package my.aksara.nativeapp

import my.aksara.nativeapp.core.mcp.AdaptiveMcpExecutionPolicy
import org.junit.Assert.assertThrows
import org.junit.Test

class AdaptiveMcpExecutionPolicyTest {
    @Test fun mcpExecutionIsBlockedOutsideAdaptiveMode() {
        assertThrows(IllegalArgumentException::class.java) {
            AdaptiveMcpExecutionPolicy.requireAllowed("cahaya", userApproved = true)
        }
        assertThrows(IllegalArgumentException::class.java) {
            AdaptiveMcpExecutionPolicy.requireAllowed("gelap", userApproved = true)
        }
    }

    @Test fun mcpExecutionRequiresExplicitOwnerApproval() {
        assertThrows(IllegalArgumentException::class.java) {
            AdaptiveMcpExecutionPolicy.requireAllowed("adaptive", userApproved = false)
        }
        AdaptiveMcpExecutionPolicy.requireAllowed("adaptive", userApproved = true)
    }
}
