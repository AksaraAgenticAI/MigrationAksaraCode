package my.aksara.nativeapp.core.design

import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

class MarkdownFenceCursorTest {
    @Test fun fragmentationProvisionalClosingFenceAndReplacementMatchOriginal() {
        val cursor=MarkdownFenceCursor()
        val cases=listOf(
            "Plain\n\ntext \nwith paragraph",
            "Before\n\n```kotlin\r\nval a=1\r\n```\r\nAfter",
            "Before\n~~~html\n<main>Hi</main>\n~~~~\nAfter",
            "Before\n````kotlin\n```\nNested\n````",
            "Before\n```sh\ncode\n```tail not close\nmore\n```\nAfter",
            "A\n| H | V |\n| --- | --- |\n| x | y |\n\n```\ncode\n```\n\n最後 🌷"
        )
        for(value in cases){
            for(n in 0..value.length){
                val prefix=value.take(n)
                assertEquals("at $n",legacyFencePieces(prefix),cursor.split(prefix))
            }
            assertEquals(legacyFencePieces("rewritten"),cursor.split("rewritten"))
        }
    }

    @Test fun settledFenceAndPrecedingProseAreReused() {
        val cursor=MarkdownFenceCursor()
        val closed="Before\n```kt\ncode\n```\n"
        val initial=cursor.split(closed)
        val next=cursor.split(closed+"after")
        assertSame(initial[0],next[0])
        assertSame(initial[1],next[1])
        assertEquals(legacyFencePieces(closed+"after"),next)
    }
}

private val legacyFencePattern=Regex("(?m)^(`{3,}|~{3,})([A-Za-z0-9_+.#-]*)[ \\t]*\\r?\\n")
private fun legacyFencePieces(source:String):List<MarkdownFenceSlice> {
    val parts=mutableListOf<MarkdownFenceSlice>()
    var cursor=0
    while(cursor<source.length) {
        val open=legacyFencePattern.find(source,cursor) ?: break
        val fence=open.groupValues[1]
        val close=Regex("(?m)^"+Regex.escape(fence)+"["+fence.first()+"]*[ \\t]*(?:\\r?\\n|$)").find(source,open.range.last+1) ?: break
        if(open.range.first>cursor) parts.add(MarkdownFenceSlice(source.substring(cursor,open.range.first)))
        parts.add(MarkdownFenceSlice(source.substring(open.range.last+1,close.range.first),open.groupValues[2].ifBlank{"Code"}))
        cursor=close.range.last+1
    }
    if(cursor<source.length)parts.add(MarkdownFenceSlice(source.substring(cursor)))
    return parts.ifEmpty{listOf(MarkdownFenceSlice(source))}
}
