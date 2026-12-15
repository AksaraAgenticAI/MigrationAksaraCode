package my.aksara.nativeapp.core.network

import org.junit.Assert.*
import org.junit.Test
import org.json.JSONObject

class InlineMemoryFrameTest {
    private val nonce="0123456789abcdef0123456789abcdef"
    private val start="[[AKSARA_MEMORY_$nonce]]"
    private val end="[[AKSARA_MEMORY_END_$nonce]]"
    private val proposal="""{"facts":[]}"""
    @Test fun arbitraryStreamBoundariesNeverPublishProposal(){
        val raw="Normal answer\n"+start+proposal+end
        for(size in 1..raw.length){
            val f=InlineMemoryFrame(nonce)
            val visible=raw.chunked(size).joinToString(""){f.delta(it)}
            assertEquals("Normal answer\n",visible)
            assertEquals("Normal answer",f.finish(raw).reply)
            assertEquals(proposal,f.finish(raw).proposal)
        }
    }
    @Test fun malformedOrInterruptedTrailerNeverBecomesMemory(){
        val f=InlineMemoryFrame(nonce)
        assertEquals("Normal answer",f.finish("Normal answer\n"+start+"{").reply)
        assertNull(f.finish("Normal answer\n"+start+"{").proposal)
        assertNull(f.finish("Normal answer\n"+start+"not json"+end).proposal)
        assertEquals("Normal answer",f.finish("Normal answer").reply)
        assertNull(f.finish("Normal answer").proposal)
        assertEquals("Normal [brackets]",f.finish("Normal [brackets]").reply)
    }
    @Test fun preserveExistingStrictFormatAndAttachmentRoutes(){
        val ordinary=JSONObject().put("question","Aku suka kopi")
        assertTrue(InlineMemoryFrame.eligible(ordinary))
        assertFalse(InlineMemoryFrame.eligible(JSONObject(ordinary.toString()).put("nativeSynthesis",true)))
        assertFalse(InlineMemoryFrame.eligible(JSONObject(ordinary.toString()).put("documentText","document")))
        assertFalse(InlineMemoryFrame.validNonce("arbitrary instructions"))
    }
}
