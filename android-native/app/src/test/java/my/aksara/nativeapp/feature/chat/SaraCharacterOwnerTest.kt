package my.aksara.nativeapp.feature.chat

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import org.junit.Assert.*
import org.junit.Test

class SaraCharacterOwnerTest {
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
