package my.aksara.nativeapp.feature.chat

import org.junit.Assert.*
import org.junit.Test

class MemoryGroundingTest {
    private val statement="nama aku shaiful ridhwan , hehehe"
    private fun proposal(value:String,evidence:String)=
        """{"facts":[{"topic":"Identity","value":"$value","kind":"fact","evidence":"$evidence","operation":"add"}]}"""

    @Test fun anIdentityValueMayBeNaturallyCapitalisedButNeverInvented(){
        assertTrue(AksaraMemoryProfile.groundedProposal(statement,proposal("Shaiful Ridhwan","shaiful ridhwan")))
        assertFalse(AksaraMemoryProfile.groundedProposal(statement,proposal("Shaiful Ridhwan Abdullah","shaiful ridhwan")))
        assertFalse(AksaraMemoryProfile.groundedProposal(statement,proposal("Ridhwan Shaiful","shaiful ridhwan")))
    }
    @Test fun wordsMustMatchWholeWordsAndStayContiguous(){
        assertFalse(MemoryGrounding.supported("the cabin","cab"))
        assertTrue(MemoryGrounding.supported("Tinggal di Kuala  Lumpur, Malaysia","kuala lumpur"))
        assertFalse(MemoryGrounding.supported("kuala di lumpur","kuala lumpur"))
        assertFalse(MemoryGrounding.supported("anything",""))
    }
    @Test fun storedValueKeepsNoDanglingSeparators(){
        assertEquals("Shaiful Ridhwan",MemoryGrounding.surface("  Shaiful   Ridhwan , "))
        assertEquals("日本語 テスト",MemoryGrounding.surface("「日本語 テスト」"))
    }
    @Test fun mergedIdentityIsTheMinimalNameNotTheSocialTail(){
        val notes=AksaraMemoryProfile.mergeSynthesis("",statement,proposal("Shaiful Ridhwan","shaiful ridhwan"))
        assertTrue(notes,notes.contains("Shaiful Ridhwan"))
        assertFalse(notes,notes.contains("hehehe"))
    }
}
