package my.aksara.nativeapp

import my.aksara.nativeapp.core.design.packageCountLabel
import my.aksara.nativeapp.feature.chat.listenText
import org.junit.Assert.*
import org.junit.Test

class PhaseFourPolishTest {
    @Test fun packageCountsKeepPartialAndUnknownEvidence(){
        assertEquals("6",packageCountLabel(6,6))
        assertEquals("5/6",packageCountLabel(5,6))
        assertEquals("0/6",packageCountLabel(0,6))
        assertEquals("Checking",packageCountLabel(null,6))
    }
    @Test fun listenSkipsCodeAndReadsNormalWords(){
        assertEquals("Salam dunia",listenText("**Salam** dunia"))
        assertEquals("Sebelum Selepas",listenText("Sebelum\n```python\nprint(123)\n```\nSelepas"))
        assertEquals("",listenText("```\nsecret\n```"))
    }
}
