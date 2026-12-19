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
    @Test fun longConfirmedAndPartialTextIsNotSilentlyTruncated(){
        val s=SpeechSegments()
        val first="a".repeat(21000)
        val second="b".repeat(2000)
        s.add(first)
        assertEquals(first+" "+second,s.preview(second))
        s.add(second)
        assertEquals(first+" "+second,s.text())
    }
    @Test fun intentionalRepeatedSegmentsAreNotSilentlyDiscarded(){
        val s=SpeechSegments()
        s.add("helo");s.add("helo")
        assertEquals("helo helo",s.text())
    }
    @Test fun overlappingEngineSegmentsDoNotDuplicateWords(){
        val s=SpeechSegments()
        s.add("I am speaking today")
        assertEquals("I am speaking today about science",s.preview("today about science"))
        s.add("today about science")
        assertEquals("I am speaking today about science",s.text())
        s.add("I am speaking today about science and music")
        assertEquals("I am speaking today about science and music",s.text())
    }
    @Test fun restartedMicrophoneCommitsOnlyItsNewAttemptTail(){
        val session=SpeechSegments().apply{add("mula sekarang")}
        val attempt=SpeechSegments()
        val tail=attempt.preview("sekarang ini ayat terakhir")
        val display=session.preview(tail)
        assertEquals("mula sekarang ini ayat terakhir",display)
        assertEquals("mula sekarang",session.text())
        session.add(tail)
        assertEquals(display,session.text())
        assertEquals(display,session.preview(""))
    }
    @Test fun punctuationChangesAcrossClientsDoNotRepeatThePreviousTail(){
        val session=SpeechSegments()
        session.add("Selamat datang ke Kuala Lumpur.")
        session.add("kuala lumpur hari ini")
        assertEquals("Selamat datang ke Kuala Lumpur. hari ini",session.text())
    }
}
