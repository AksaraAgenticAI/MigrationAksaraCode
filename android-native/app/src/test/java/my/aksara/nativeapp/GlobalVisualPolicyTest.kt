package my.aksara.nativeapp
import androidx.compose.ui.graphics.Color
import my.aksara.nativeapp.core.design.*
import org.junit.Assert.*
import my.aksara.look.AksaraLook
import org.junit.Test
class GlobalVisualPolicyTest {
    @Test fun weightsRetainHierarchy(){
        val p=AksaraVisualPolicy
        assertEquals(listOf(500,550,600,650,700,700,700),listOf(400,450,500,550,600,650,700).map{p.opticalWeight(it,false)})
        assertEquals("one step over glass, never past bold",listOf(550,600,650,700,700,700,700),listOf(400,450,500,550,600,650,700).map{p.opticalWeight(it,true)})
        assertEquals(300,p.opticalWeight(300))
        val previous=AksaraThemeState.theme
        try {
            AksaraThemeState.set("default")
            assertTrue(p.nativeBodyAxes.contains("'wght' 550"))
            AksaraThemeState.set("dark")
            assertTrue(p.nativeBodyAxes.contains("'wght' 500"))
            AksaraThemeState.set("light")
            assertTrue(p.nativeBodyAxes.contains("'wght' 500"))
        } finally { AksaraThemeState.set(previous) }
        assertEquals(0f,p.trackingSp(11f),.001f)
    }
    @Test fun secondaryInkAddsOnlyOneOpticalWeightStep(){
        val p=AksaraVisualPolicy
        assertEquals(550,p.secondaryOpticalWeight(400,true,false))
        assertEquals(650,p.secondaryOpticalWeight(500,true,false))
        assertEquals(500,p.secondaryOpticalWeight(400,false,false))
        assertEquals(1000,p.secondaryOpticalWeight(1000,true))
    }
    @Test fun precisionSizeHasOneBoundedPassAndPreservesProtectedText(){
        val p=AksaraVisualPolicy
        val base=listOf(9f,10f,10.5f,11f,11.5f,12f,12.5f,13f,13.5f,14f,15f,16f,19f)
        val expected=listOf(9.5f,10.5f,11.5f,12f,12f,13f,13f,14f,14f,15f,15f,16f,19f)
        assertEquals(expected,base.map{p.precisionSize(it)})
        for(size in base){
            val delta=p.precisionSize(size)-size
            assertTrue(delta==0f||delta in .5f..1f)
            assertEquals(size,p.precisionSize(size,protected=true),.001f)
        }
        assertEquals(24f,p.precisionLine(16f,24f,16f),.001f)
        assertEquals(18f*12f/11f,p.precisionLine(11f,18f,12f),.001f)
    }
    @Test fun paletteIsExactlyTheLockedNeutralSet(){
        val p=AksaraVisualPolicy
        assertEquals(listOf(Color(0xFFF5F1EB),Color(0xFFFFFCF8),Color(0xFFE9E2D9),Color(0xFFD1C6B8),Color(0xFF211E1B),Color(0xFF514A43),Color(0xFF554E47)),
            listOf(p.lightBackground,p.lightSurface,p.lightSecondarySurface,p.lightSelectedSurface,p.lightPrimary,p.lightSecondary,p.lightMuted))
    }
    @Test fun contrastAcrossLockedSurfaces(){
        val p=AksaraVisualPolicy
        for(surface in listOf(p.lightBackground,p.lightSurface,p.lightSecondarySurface,p.lightSelectedSurface)){
            for(ink in listOf(p.lightPrimary,p.lightSecondary,p.lightMuted))
                assertTrue(p.contrastRatio(p.readableNeutralInk(ink,surface),surface)>=4.5f)
        }
        assertEquals(p.lightMuted,p.readableNeutralInk(p.lightMuted,p.lightSurface))
        val semantic=Color(0xFFA52D32)
        assertEquals(semantic,p.readableNeutralInk(semantic,p.lightBackground))
    }
    @Test fun integratedOpaqueRolesFollowGlobalAndContrastMediaLocally(){
        val before=AksaraLook.current
        val p=AksaraVisualPolicy
        try{
            for(theme in AksaraLook.Theme.entries){
                for(bright in listOf(false,true)){
                    AksaraLook.start{AksaraLook(theme,"",0,darkGlassInk=bright){null}}
                    val surfaces=listOf(AksaraLook.pageColor,AksaraLook.surfaceColor,AksaraLook.secondarySurfaceColor,AksaraLook.selectedSurfaceColor)
                    assertTrue(surfaces.all{it.alpha==1f})
                    if(theme==AksaraLook.Theme.LIGHT)
                        assertEquals(listOf(p.lightBackground,p.lightSurface,p.lightSecondarySurface,p.lightSelectedSurface),surfaces)
                    if(theme==AksaraLook.Theme.DARK)assertEquals(Color.Black,surfaces.first())
                    for(surface in surfaces+listOf(Color.Black,Color.White)){
                        assertTrue(p.contrastRatio(AksaraLook.textInkFor(surface),surface)>=4.5f)
                        assertTrue(p.contrastRatio(AksaraLook.iconInkFor(surface),surface)>=3f)
                    }
                }
            }
        }finally{AksaraLook.start{before}}
    }
    @Test fun shadowOnlyAtHighRisk(){
        val p=AksaraVisualPolicy
        assertEquals("a dark wallpaper needs none",0f,p.shadowAlpha(.3f),.001f)
        assertTrue("the kittens measure .357",p.shadowAlpha(.357f)>=.48f)
        assertTrue(p.shadowAlpha(.9f)>0f)
        assertTrue("a reply without a bubble has the stronger shadow",p.openShadowAlpha(.357f)>.85f&&p.openShadowAlpha(.15f)>p.shadowAlpha(.15f))
        assertEquals("a black wallpaper needs none",0f,p.openShadowAlpha(.02f),.001f)
        assertTrue(p.shadowAlpha(.67f)>=.36f)
        assertTrue(p.shadowAlpha(1f,true)<=.641f)
        assertTrue("readable text starts earlier", p.shadowAlpha(.30f,true)>0f)
    }
    @Test fun modalGlassTokensAreGlobalAndSeparateFromBubbleMaterial(){
        assertEquals(8f,AksaraGlassTokens.modalBlur.value,0f)
        assertEquals(20f,AksaraGlassTokens.modalWallpaperFocusBlur.value,0f)
        assertEquals(3f,AksaraGlassTokens.bubbleBlur.value,0f)
        // Owner-approved 2026-12-24 (Liquid Glass 2.0): no tint under the lens. Where there is none, light and never shade (2026-12-26).
        assertEquals(0f,AksaraGlassTokens.opticalTint(true).alpha,0f)
        assertEquals(Color(0x14FFFFFF),AksaraGlassTokens.opticalTint(false))
        assertEquals(3f,AksaraGlassTokens.wallpaperOpticalBlur.value,0f)
        assertEquals(.97f,AksaraGlassTokens.modalFlatOpacity,0f)
    }
}
