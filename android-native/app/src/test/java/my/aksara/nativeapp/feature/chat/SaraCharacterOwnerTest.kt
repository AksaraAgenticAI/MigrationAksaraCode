package my.aksara.nativeapp.feature.chat

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import org.junit.Assert.*
import org.junit.Test

class SaraCharacterOwnerTest {
    @Test fun freeSaraReleasesOnlyTheVacatedAnchorRow(){
        val owner=SaraCharacterOwner()
        val anchor=Offset(100f,200f)
        owner.updateAnchorPlacement(true,Offset(300f,200f),anchor,42f)
        assertTrue(owner.anchorDetached)
        owner.updateAnchorPlacement(true,Offset(100f,260f),anchor,42f)
        assertTrue(owner.anchorDetached)
        owner.updateAnchorPlacement(true,Offset(100f,220f),anchor,42f)
        assertFalse(owner.anchorDetached)
        owner.updateAnchorPlacement(true,Offset(100f,300f),anchor,42f)
        assertTrue(owner.anchorDetached)
        owner.updateAnchorPlacement(false,Offset(100f,300f),anchor,42f)
        assertTrue(owner.anchorDetached)
        owner.updateAnchorPlacement(true,Offset(100f,300f),anchor,42f)
        assertTrue(owner.anchorDetached)
        owner.updateAnchorPlacement(false,null,anchor,42f)
        assertFalse(owner.anchorDetached)
    }

    @Test fun rapidHomeAndIslandHandoffsRetainOneMeasuredAnchor(){
        val owner=SaraCharacterOwner()
        val anchor=Any()
        val geometry=SaraCharacterGeometry(Offset(100f,200f),Size(60f,54f))
        val base=SaraCharacterPresentation(SaraMotionState.IDLE,false,true,0f,"anchor")
        owner.register(anchor,SaraCharacterSurface.ANCHOR)
        owner.presentation(anchor,base)
        owner.geometry(anchor,geometry)
        repeat(100){cycle->
            val overlay=Any()
            owner.register(overlay,if(cycle%2==0)SaraCharacterSurface.HOME else SaraCharacterSurface.ISLAND)
            val next=base.copy(state=SaraMotionState.GREETING,description="overlay")
            owner.presentation(overlay,next)
            assertEquals(base,owner.target()?.first)
            owner.geometry(overlay,geometry.copy(center=Offset(160f,260f)))
            assertEquals(next,owner.target()?.first)
            owner.unregister(overlay)
            assertEquals(base,owner.target()?.first)
            assertEquals(geometry,owner.target()?.second)
        }
    }

    @Test fun onlyMeasuredSlotsTakeOverAndDisposedAudioCannotReturn(){
        val owner=SaraCharacterOwner()
        val slots=SaraCharacterSurface.values()
        val geometry=SaraCharacterGeometry(Offset(100f,200f),Size(60f,54f))
        for(surface in slots){
            owner.register(surface,surface)
            val view=SaraCharacterPresentation(SaraMotionState.LISTENING,false,true,0.4f,surface.name)
            owner.presentation(surface,view)
            assertNotEquals(surface.name,owner.target()?.first?.description)
            owner.geometry(surface,geometry)
            assertEquals(view,owner.target()?.first)
        }
        for(surface in slots.reversed()){
            assertEquals(surface.name,owner.target()?.first?.description)
            owner.unregister(surface)
            owner.geometry(surface,geometry)
        }
        assertNull(owner.target())
    }
}
