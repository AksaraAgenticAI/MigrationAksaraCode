package my.aksara.nativeapp.feature.dive

import org.junit.Assert.*
import org.junit.Test

class DiveVisualGroundingTest {
    private val tap = """{"kind":"tap","label":"Like","left":800,"top":320,"right":880,"bottom":400}"""
    private val scroll = """{"kind":"scroll","label":"Video feed","direction":"forward","left":100,"top":250,"right":800,"bottom":900}"""
    private val drag = """{"kind":"drag","label":"Card","left":100,"top":200,"right":180,"bottom":300,"toLabel":"Shelf","toLeft":650,"toTop":450,"toRight":750,"toBottom":550}"""

    @Test fun acceptsOnlyBoundedVisualTapLongPressScrollAndTwoBoxDrag() {
        assertEquals(DiveActionKind.TAP,DiveVisualGrounding.parse(tap)?.kind)
        assertEquals(DiveActionKind.LONG_PRESS,DiveVisualGrounding.parse(tap.replace("\"tap\"","\"long_press\""))?.kind)
        assertEquals(DiveDirection.FORWARD,DiveVisualGrounding.parse(scroll)?.direction)
        val d=requireNotNull(DiveVisualGrounding.parse(drag))
        assertEquals(DiveActionKind.DRAG,d.kind)
        assertEquals("Shelf",d.destination?.label)
        assertNull(DiveVisualGrounding.parse(drag.replace("650","130").replace("450","240").replace("750","160").replace("550","280"))) // overlapping endpoints
        assertNull(DiveVisualGrounding.parse(tap.replace("880","1200")))
        assertNull(DiveVisualGrounding.parse(tap.replace("800","880")))
        assertNull(DiveVisualGrounding.parse(scroll.replace("900","300")))
    }

    @Test fun swipeRequiresBoundedDirectionAndMeaningfulVisibleRegion() {
        val swipe = scroll.replace("\"scroll\"","\"swipe\"").replace("forward","left")
        val left=requireNotNull(DiveVisualGrounding.parse(swipe))
        assertEquals(DiveActionKind.SWIPE,left.kind)
        assertTrue(left.horizontal)
        assertEquals(DiveDirection.FORWARD,left.direction)
        assertFalse(requireNotNull(DiveVisualGrounding.parse(swipe.replace("\"left\",","\"down\","))).horizontal)
        assertNull(DiveVisualGrounding.parse(swipe.replace("\"left\",","\"arbitrary\",")))
        assertNull(DiveVisualGrounding.parse(swipe.replace("800","110")))
    }

    @Test fun rejectsModelAuthorityMalformedAndProtectedActions() {
        listOf(tap.dropLast(1)+",\"approval\":true}",tap.dropLast(1)+",\"left\":0}",
            tap+tap,tap.replace("800","800.0"),tap.replace("800","\"800\""),
            tap.replace("Like","Pay now"),tap.replace("Like","Password"),tap.replace("Like","Post comment"),tap.replace("Like","Send"),
            tap.replace("\"tap\"","\"type_text\""),tap.replace("Like","sample@example.invalid"),
            """{"kind":"unavailable"}""").forEach { assertNull(it,DiveVisualGrounding.parse(it)) }
    }

    @Test fun availableSemanticTargetAlwaysTakesPrecedenceAndEditableSurfaceIsDenied() {
        val screen=DiveScreen("org.example.test",44,listOf(DiveElement(0,"Like","tap")))
        val t=requireNotNull(DiveVisualGrounding.parse(tap))
        assertFalse(DiveVisualGrounding.missingSemanticTarget(screen,t))
        assertTrue(DiveVisualGrounding.missingSemanticTarget(screen.copy(elements=emptyList()),t))
        assertFalse(DiveVisualGrounding.missingSemanticTarget(screen.copy(protectedSurface=true),t))
        assertFalse(DiveVisualGrounding.missingSemanticTarget(screen.copy(elements=listOf(DiveElement(0,"Input","type_text",editable=true))),t))
        val s=requireNotNull(DiveVisualGrounding.parse(scroll))
        assertFalse(DiveVisualGrounding.missingSemanticTarget(screen.copy(elements=listOf(DiveElement(0,"Feed","scroll",directions=setOf(DiveDirection.FORWARD)))),s))
    }

    @Test fun ordinaryClickableContentCanBeSwipedButSensitiveControlsCannotBeCrossed() {
        assertFalse(DiveVisualGrounding.blocksGesture(DiveElement(0,"Video player","tap")))
        assertTrue(DiveVisualGrounding.blocksGesture(DiveElement(0,"Pay now","tap")))
        assertTrue(DiveVisualGrounding.blocksGesture(DiveElement(0,"Send","tap")))
        assertTrue(DiveVisualGrounding.blocksGesture(DiveElement(0,"Like","tap")))
        assertTrue(DiveVisualGrounding.blocksGesture(DiveElement(0,"Input","type_text",editable=true)))
    }

    @Test fun groundingPayloadUsesOneImageNoHistoryAndExplicitExistingImageGrant() {
        val screen=DiveScreen("org.example.test",44,listOf(DiveElement(0,"Next","tap",identity="local-only-node")))
        val p=requireNotNull(DiveVisualGrounding.payload("/9j/2Q==","Scroll the example feed",screen,"gelap"))
        assertTrue(p.optBoolean("imageFallbackConsent"));assertTrue(p.optBoolean("equalProviderPool"))
        assertFalse(p.optBoolean("nativeIntentRouting"));assertFalse(p.optBoolean("webSearchEnabled",true))
        assertEquals(0,p.getJSONArray("history").length()); assertEquals(1,p.getJSONArray("media").length())
        assertFalse(p.getString("question").contains("local-only-node"))
        assertNull(DiveVisualGrounding.payload("/9j/2Q==","Open sample@example.invalid",screen,"gelap"))
    }
}
