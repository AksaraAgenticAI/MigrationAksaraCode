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
}
