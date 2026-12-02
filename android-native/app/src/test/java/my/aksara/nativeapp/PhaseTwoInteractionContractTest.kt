package my.aksara.nativeapp

import my.aksara.nativeapp.core.design.plainMessagePreview
import my.aksara.nativeapp.core.design.messageNeedsWideLayout
import my.aksara.nativeapp.feature.chat.WelcomeText
import org.junit.Assert.*
import org.junit.Test

class PhaseTwoInteractionContractTest {
    @Test fun previewsRemoveMarkupWithoutChangingSource() {
        val source="**puisi gaya bebas**\n[rujukan](https://example.com) `code`"
        assertEquals("puisi gaya bebas rujukan code",plainMessagePreview(source))
        assertTrue(source.startsWith("**"))
        assertEquals("a b",plainMessagePreview("# a\n> b"))
    }
    @Test fun complexContentUsesAvailableWidth() {
        assertFalse(messageNeedsWideLayout("hi"))
        assertTrue(messageNeedsWideLayout("```kotlin\nval x=1\n```"))
        assertTrue(messageNeedsWideLayout("| A | B |"))
        assertTrue(messageNeedsWideLayout("![photo](image)"))
        assertTrue(messageNeedsWideLayout("x".repeat(513)))
    }
    @Test fun welcomeRetainsFourOriginalLines() {
        assertEquals("Good to see you, curious mind.",WelcomeText)
    }
}
