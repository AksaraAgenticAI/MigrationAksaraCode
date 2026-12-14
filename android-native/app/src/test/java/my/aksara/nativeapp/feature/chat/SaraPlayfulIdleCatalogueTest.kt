package my.aksara.nativeapp.feature.chat
import org.junit.Assert.*
import org.junit.Test
import kotlin.random.Random
import my.aksara.nativeapp.core.design.normalizeSafeInlineMarkdown
import my.aksara.nativeapp.core.design.markdownPresentationNeeded
class SaraPlayfulIdleCatalogueTest {
    @Test fun timingAndCatalogue(){
        val c=SaraPlayfulIdleCatalogue(Random(82))
        assertEquals(100,SaraPlayfulIdleCatalogue.EXPRESSIONS.toSet().size)
        assertEquals(5000L,SaraPlayfulIdleCatalogue.DISPLAY_MS)
        var previous:String?=null
        repeat(500){
            val value=c.next()
            assertNotEquals(previous,value)
            assertTrue(value in SaraPlayfulIdleCatalogue.EXPRESSIONS)
            assertTrue(c.nextInterval() in 10000L..20000L)
            previous=value
        }
    }
    @Test fun inlineFormatting(){
        assertEquals("*breathe*",normalizeSafeInlineMarkdown("<i>breathe</i>"))
        assertEquals("**hello**",normalizeSafeInlineMarkdown("<strong>hello</strong>"))
        assertTrue(markdownPresentationNeeded("<i>breathe</i>"))
        assertTrue(markdownPresentationNeeded("- item"))
        val code=96.toChar()+"<i>breathe</i>"+96.toChar()
        assertEquals(code,normalizeSafeInlineMarkdown(code))
        val unsupported="<script>example</script>"
        assertEquals(unsupported,normalizeSafeInlineMarkdown(unsupported))
    }
}
