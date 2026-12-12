package my.aksara.nativeapp.feature.chat

import my.aksara.nativeapp.core.design.localizedUiStatus
import org.junit.Assert.*
import org.junit.Test

class GlobalLocalePresentationTest {
    @Test fun uiLocaleDoesNotRewriteIdentifiersOrUnknownExternalText(){
        assertEquals("Connected",localizedUiStatus("Connected",false))
        assertEquals("Disambungkan",localizedUiStatus("Connected",true))
        assertEquals("Menyemak…",localizedUiStatus("Checking…",true))
        assertEquals("vendor/model-v1",localizedUiStatus("vendor/model-v1",true))
        assertEquals("external diagnostic",localizedUiStatus("external diagnostic",true))
    }
    @Test fun techRegistryLocalizesEveryPresentedModuleWithoutChangingReferences(){
        val modules=AksaraTechRegistry.groups.flatMap{AksaraTechRegistry.presentationModules(it.first)}
        assertTrue(modules.isNotEmpty())
        modules.forEach{source->
            val en=localizedTechModule(source,false)
            val ms=localizedTechModule(source,true)
            assertEquals(source.id,en.id)
            assertEquals(source.id,ms.id)
            assertEquals(source.sources,en.sources)
            assertEquals(source.sources,ms.sources)
            assertNotEquals(en.description,ms.description)
            assertEquals(en.flow.size,ms.flow.size)
        }
    }
}
