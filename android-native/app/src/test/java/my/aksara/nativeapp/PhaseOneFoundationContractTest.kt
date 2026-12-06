package my.aksara.nativeapp

import my.aksara.nativeapp.core.design.isKnownAksaraIcon
import my.aksara.nativeapp.core.design.AksaraUnifiedGlass
import my.aksara.nativeapp.core.design.resolveAppearanceTextColor
import my.aksara.nativeapp.core.design.appearanceColor
import my.aksara.nativeapp.core.design.AksaraThemeState
import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertTrue
import org.junit.Assert.assertEquals
import org.junit.Test

class PhaseOneFoundationContractTest {
    @Test fun cortexSemanticIconsAreRegistered() {
        val icons=listOf("keyboard","terminal","cortex-folder","activity","gauge","journal","repo-branch","key","toolchain","utilities","package","refresh","shield","settings","arrow-right","clipboard","save","archive","trash","network","grid")
        assertEquals(icons.size,icons.toSet().size)
        icons.forEach { assertTrue("Unknown icon: $it",isKnownAksaraIcon(it)) }
    }

    @Test fun normalTextUsesMonochromeThemeWithoutChangingSemanticColors() {
        assertTrue(appearanceColor("79B9EF")!=null)
        assertEquals(AksaraThemeState.foreground,resolveAppearanceTextColor(AksaraUnifiedGlass.primary,"79B9EF"))
        assertEquals(AksaraThemeState.foreground,resolveAppearanceTextColor(AksaraUnifiedGlass.secondary,"79B9EF"))
        assertEquals(AksaraThemeState.foreground,resolveAppearanceTextColor(AksaraUnifiedGlass.primary,"000000"))
        assertEquals(AksaraThemeState.secondary,resolveAppearanceTextColor(AksaraUnifiedGlass.secondary,"F4F7FB"))
        assertEquals(AksaraUnifiedGlass.ready,resolveAppearanceTextColor(AksaraUnifiedGlass.ready,"79B9EF"))
        val warning=Color(0xffffb1a8)
        assertEquals(warning,resolveAppearanceTextColor(warning,"000000"))
    }
}
