package my.aksara.nativeapp
import androidx.compose.ui.graphics.Color
import my.aksara.nativeapp.core.design.*
import org.junit.Assert.*
import org.junit.Test
class GlobalVisualPolicyTest {
    @Test fun weightsRetainHierarchy(){
        val p=AksaraVisualPolicy
        assertEquals(listOf(450,500,550,600,650,650,700),listOf(400,450,500,550,600,650,700).map(p::opticalWeight))
        assertEquals(300,p.opticalWeight(300))
        assertTrue(p.nativeBodyAxes.contains("'wght' 450"))
        assertEquals(0f,p.trackingSp(11f),.001f)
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
    @Test fun shadowOnlyAtHighRisk(){
        val p=AksaraVisualPolicy
        assertEquals(0f,p.shadowAlpha(.5f),.001f)
        assertEquals(0f,p.shadowAlpha(.6f),.001f)
        assertTrue(p.shadowAlpha(.9f)>0f)
        assertTrue(p.shadowAlpha(1f,true)<=.141f)
    }
}
