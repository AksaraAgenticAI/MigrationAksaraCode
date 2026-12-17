package my.aksara.nativeapp

import my.aksara.nativeapp.feature.chat.visibleMessageOverflow
import my.aksara.nativeapp.feature.chat.settledImeBottom
import my.aksara.nativeapp.feature.chat.overlayNeedsImeSpace
import org.junit.Assert.assertEquals
import org.junit.Test

class KeyboardScrollPolicyTest {
    @Test fun fullyVisibleMessageDoesNotScroll() {
        assertEquals(0,visibleMessageOverflow(180,220,600,20))
    }

    @Test fun overflowingMessageScrollsOnlyTheMissingPixels() {
        assertEquals(90,visibleMessageOverflow(350,320,600,20))
    }

    @Test fun keyboardViewportShrinkRequiresOnlyNewOverflow() {
        val before=visibleMessageOverflow(300,160,720,0)
        val after=visibleMessageOverflow(300,160,400,0)
        assertEquals(0,before)
        assertEquals(60,after)
    }

    @Test fun openingImeOnlySettlesAtTarget() {
        assertEquals(null,settledImeBottom(0,320))
        assertEquals(null,settledImeBottom(48,320))
        assertEquals(null,settledImeBottom(319,320))
        assertEquals(320,settledImeBottom(320,320))
    }

    @Test fun closingImeOnlySettlesAtZero() {
        assertEquals(null,settledImeBottom(320,0))
        assertEquals(null,settledImeBottom(80,0))
        assertEquals(0,settledImeBottom(0,0))
    }

    @Test fun unchangedImeRemainsSettled() {
        assertEquals(0,settledImeBottom(0,0))
        assertEquals(320,settledImeBottom(320,320))
    }
    @Test fun editableProviderModalsRespectImeWhilePassivePortalDoesNot() {
        assertEquals(true,overlayNeedsImeSpace("thinking"))
        assertEquals(true,overlayNeedsImeSpace("connection"))
        assertEquals(true,overlayNeedsImeSpace("connectors"))
        assertEquals(false,overlayNeedsImeSpace("portal"))
        assertEquals(true,overlayNeedsImeSpace("search-hub"))
        assertEquals(true,overlayNeedsImeSpace("settings"))
        assertEquals(true,overlayNeedsImeSpace("studio"))
    }
}
