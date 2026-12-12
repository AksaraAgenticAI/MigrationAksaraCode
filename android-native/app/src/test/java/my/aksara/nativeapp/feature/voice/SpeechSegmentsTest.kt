package my.aksara.nativeapp.feature.voice

import org.junit.Assert.*
import org.junit.Test

class SpeechSegmentsTest {
    @Test fun confirmedSegmentsRemainAcrossPartialUpdates(){
        val s=SpeechSegments()
        s.add("helo helo")
        assertEquals("helo helo aku lapar",s.preview("aku lapar"))
        assertEquals("helo helo",s.text())
        s.add("aku lapar nak makan")
        assertEquals("helo helo aku lapar nak makan",s.text())
        assertEquals(s.text(),s.preview(s.text()))
        assertEquals(s.text(),s.preview(""))
    }
    @Test fun intentionalRepeatedSegmentsAreNotSilentlyDiscarded(){
        val s=SpeechSegments()
        s.add("helo");s.add("helo")
        assertEquals("helo helo",s.text())
    }
}
