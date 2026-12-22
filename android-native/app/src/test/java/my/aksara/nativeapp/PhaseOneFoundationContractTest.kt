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
        val icons=listOf("keyboard","terminal","cortex-folder","activity","gauge","journal","repo-branch","key","toolchain","utilities","package","refresh","shield","settings","arrow-right","aksara-provider-arrow","stop","clipboard","save","archive","trash","network","grid")
        assertEquals(icons.size,icons.toSet().size)
        icons.forEach { assertTrue("Unknown icon: $it",isKnownAksaraIcon(it)) }
    }

    @Test fun normalTextUsesSelectedFontInkWithoutChangingSemanticColors() {
        AksaraThemeState.set("dark")
        assertTrue(appearanceColor("79B9EF")!=null)
        assertEquals(appearanceColor("79B9EF"),resolveAppearanceTextColor(AksaraUnifiedGlass.primary,"79B9EF"))
        assertEquals(appearanceColor("79B9EF"),resolveAppearanceTextColor(AksaraUnifiedGlass.secondary,"79B9EF"))
        assertTrue(my.aksara.nativeapp.core.design.AksaraVisualPolicy.contrastRatio(resolveAppearanceTextColor(AksaraUnifiedGlass.primary,"000000"),AksaraThemeState.background)>=4.5f)
        assertEquals(AksaraThemeState.secondary,resolveAppearanceTextColor(AksaraUnifiedGlass.secondary,"F4F7FB"))
        assertEquals(AksaraUnifiedGlass.ready,resolveAppearanceTextColor(AksaraUnifiedGlass.ready,"79B9EF"))
        val warning=Color(0xffffb1a8)
        assertEquals(warning,resolveAppearanceTextColor(warning,"000000"))
        AksaraThemeState.set("default")
    }
    @Test fun liquidGlassOrdinaryTextIsPureWhiteByDefaultAndFollowsTheChosenFontSwatch() {
        AksaraThemeState.set("default")
        val roles=listOf(AksaraUnifiedGlass.primary,AksaraUnifiedGlass.secondary,AksaraUnifiedGlass.muted,AksaraUnifiedGlass.highlightInk,
            my.aksara.nativeapp.core.design.AksaraColors.text,my.aksara.nativeapp.core.design.AksaraColors.muted,my.aksara.nativeapp.core.design.AksaraColors.foregroundInk)
        for(role in roles) for(swatch in listOf(null,"F4F7FB")) {
            assertEquals(Color.White,resolveAppearanceTextColor(role,swatch))
            assertEquals(Color.White,my.aksara.nativeapp.core.design.liquidGlassOrdinaryTextInk(role))
        }
        for(role in roles) {
            for(swatch in listOf("79B9EF","EA8895","EE9B58"))assertEquals(appearanceColor(swatch),resolveAppearanceTextColor(role,swatch))
            // Black is lifted only as far as the dark glass base needs to stay readable.
            assertTrue(my.aksara.nativeapp.core.design.AksaraVisualPolicy.contrastRatio(resolveAppearanceTextColor(role,"000000"),AksaraThemeState.background)>=4.5f)
        }
        val semantic=my.aksara.nativeapp.core.design.AksaraSemanticColour
        for(ink in listOf(semantic.success,semantic.error,semantic.warning,semantic.information,semantic.disabled,AksaraUnifiedGlass.ready)) {
            assertEquals(ink,resolveAppearanceTextColor(ink,"79B9EF"))
        }
        assertTrue(AksaraUnifiedGlass.primary!=AksaraUnifiedGlass.secondary)
        assertTrue(AksaraUnifiedGlass.secondary!=AksaraUnifiedGlass.muted)
    }
    @Test fun defaultLightAndDarkThemesSwitchWithoutLosingTheOriginalGlassPalette() {
        AksaraThemeState.set("default")
        assertTrue(AksaraThemeState.isDefault)
        assertEquals(Color(0xFFF4F7FB),AksaraUnifiedGlass.primary)
        assertEquals(Color(0x66262626),AksaraUnifiedGlass.assistantBubble)
        assertEquals(AksaraUnifiedGlass.assistantBubble,AksaraUnifiedGlass.userBubble)

        AksaraThemeState.set("light")
        assertTrue(AksaraThemeState.isLight)
        assertEquals(Color(0xFF211E1B),AksaraThemeState.foreground)
        assertEquals(Color(0xFFF5F1EB),AksaraThemeState.background)
        assertEquals(Color(0xFF514A43),AksaraThemeState.secondary)
        assertEquals(Color(0xFF554E47),AksaraThemeState.muted)
        assertEquals(Color(0xFFE9E2D9),AksaraUnifiedGlass.assistantBubble)
        assertEquals(AksaraUnifiedGlass.assistantBubble,AksaraUnifiedGlass.userBubble)

        AksaraThemeState.set("dark")
        assertTrue(!AksaraThemeState.isLight && !AksaraThemeState.isDefault)
        assertEquals(Color.White,AksaraThemeState.foreground)
        assertEquals(Color(0x66111111),AksaraUnifiedGlass.assistantBubble)
        assertEquals(AksaraUnifiedGlass.assistantBubble,AksaraUnifiedGlass.userBubble)

        AksaraThemeState.set("default")
        assertTrue(AksaraThemeState.isDefault)
        assertEquals(Color(0xFFF4F7FB),AksaraUnifiedGlass.primary)
    }

}
