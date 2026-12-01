package my.aksara.nativeapp

import my.aksara.nativeapp.core.design.isKnownAksaraIcon
import org.junit.Assert.assertTrue
import org.junit.Assert.assertEquals
import org.junit.Test

class PhaseOneFoundationContractTest {
    @Test fun cortexSemanticIconsAreRegistered() {
        val icons=listOf("keyboard","terminal","cortex-folder","activity","gauge","journal","repo-branch","key","toolchain","utilities","package","refresh","shield","settings","arrow-right")
        assertEquals(icons.size,icons.toSet().size)
        icons.forEach { assertTrue("Unknown icon: $it",isKnownAksaraIcon(it)) }
    }
}
