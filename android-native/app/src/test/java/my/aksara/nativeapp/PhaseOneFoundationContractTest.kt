package my.aksara.nativeapp

import my.aksara.nativeapp.core.design.isKnownAksaraIcon
import my.aksara.nativeapp.core.design.AksaraUnifiedGlass
import my.aksara.nativeapp.core.design.resolveAppearanceTextColor
import my.aksara.nativeapp.core.design.AksaraThemeState
import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertTrue
import org.junit.Assert.assertEquals
import org.junit.Test

class PhaseOneFoundationContractTest {
    @Test fun cortexSemanticIconsAreRegistered() {
        val icons=listOf("keyboard","terminal","cortex-folder","activity","gauge","journal","repo-branch","key","toolchain","utilities","package","refresh","shield","settings","arrow-right","aksara-provider-arrow","stop","clipboard","save","archive","trash","network","grid")
        assertEquals(icons.size,icons.toSet().size)
        icons.forEach { assertTrue("Unknown icon: $it",isKnownAksaraIcon(it)) }
    }

    @Test fun normalTextUsesAutomaticGlobalInkWithoutChangingSemanticColors() {
        AksaraThemeState.set("dark")
        assertEquals(Color.White,resolveAppearanceTextColor(AksaraUnifiedGlass.primary))
        assertEquals(Color.White,resolveAppearanceTextColor(AksaraUnifiedGlass.secondary))
        assertTrue(my.aksara.nativeapp.core.design.AksaraVisualPolicy.contrastRatio(resolveAppearanceTextColor(AksaraUnifiedGlass.primary),AksaraThemeState.background)>=4.5f)
        assertEquals(AksaraUnifiedGlass.ready,resolveAppearanceTextColor(AksaraUnifiedGlass.ready))
        val warning=Color(0xffffb1a8)
        assertEquals(warning,resolveAppearanceTextColor(warning))
        AksaraThemeState.set("default")
    }
    @Test fun liquidGlassOrdinaryTextIsBlackOnIvoryAutomaticInk() {
        AksaraThemeState.set("default")
        AksaraThemeState.wallpaperLuminance=.76f
        val roles=listOf(AksaraUnifiedGlass.primary,AksaraUnifiedGlass.secondary,AksaraUnifiedGlass.muted,AksaraUnifiedGlass.highlightInk,
            my.aksara.nativeapp.core.design.AksaraColors.text,my.aksara.nativeapp.core.design.AksaraColors.muted,my.aksara.nativeapp.core.design.AksaraColors.foregroundInk)
        for(role in roles) {
            assertEquals(Color.Black,resolveAppearanceTextColor(role))
            assertEquals(Color.Black,my.aksara.nativeapp.core.design.liquidGlassOrdinaryTextInk(role))
        }
        val semantic=my.aksara.nativeapp.core.design.AksaraSemanticColour
        for(ink in listOf(semantic.success,semantic.error,semantic.warning,semantic.information,semantic.disabled,AksaraUnifiedGlass.ready)) {
            assertEquals(ink,resolveAppearanceTextColor(ink))
        }
        assertTrue(AksaraUnifiedGlass.primary!=AksaraUnifiedGlass.secondary)
        assertTrue(AksaraUnifiedGlass.secondary!=AksaraUnifiedGlass.muted)
    }
    @Test fun defaultLightAndDarkThemesSwitchWithoutLosingTheOriginalGlassPalette() {
        AksaraThemeState.set("default")
        AksaraThemeState.wallpaperLuminance=.76f
        assertTrue(AksaraThemeState.isDefault)
        assertEquals(Color.Black,AksaraUnifiedGlass.primary)
        assertEquals(Color(0x1AFFFFFF),AksaraUnifiedGlass.chatBubble)

        AksaraThemeState.set("light")
        assertTrue(AksaraThemeState.isLight)
        assertEquals(Color(0xFF211E1B),AksaraThemeState.foreground)
        assertEquals(Color(0xFFF5F1EB),AksaraThemeState.background)
        assertEquals(Color(0xFF514A43),AksaraThemeState.secondary)
        assertEquals(Color(0xFF554E47),AksaraThemeState.muted)
        assertEquals(Color(0xFFE9E2D9),AksaraUnifiedGlass.chatBubble)

        AksaraThemeState.set("dark")
        assertTrue(!AksaraThemeState.isLight && !AksaraThemeState.isDefault)
        assertEquals(Color.White,AksaraThemeState.foreground)
        assertEquals(Color(0x66111111),AksaraUnifiedGlass.chatBubble)

        AksaraThemeState.set("default")
        AksaraThemeState.wallpaperLuminance=.76f
        assertTrue(AksaraThemeState.isDefault)
        assertEquals(Color.Black,AksaraUnifiedGlass.primary)
    }

    @Test fun darkWallpaperStillHasReadableAutomaticInk() {
        AksaraThemeState.set("default")
        try {
            AksaraThemeState.wallpaperLuminance=.12f
            assertEquals(Color.White,AksaraUnifiedGlass.primary)
            assertEquals(Color.White,resolveAppearanceTextColor(AksaraUnifiedGlass.secondary))
        } finally { AksaraThemeState.wallpaperLuminance=.76f }
    }

}
