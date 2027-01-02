package my.aksara.engine.voice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class HeardAnswerTest {
    private val second=IlmuVoiceTransport.OUTPUT_HZ.toLong()
    private fun answer(start:Long=0)=HeardAnswer("apa itu aksara",start,"ms").apply{
        part("Aksara ialah aplikasi AI. ");sound((second*2*2).toInt())
        part("Ia dibina untuk telefon Android.");sound((second*2*2).toInt());partDone()
    }

    @Test fun onlyWhatWasPlayedWasHeard() {
        val told=answer()
        assertEquals("",told.until(0))
        assertEquals("Aksara ialah aplikasi AI.",told.until(second*2))
        assertEquals("Aksara ialah aplikasi AI. Ia dibina untuk",told.until(second*3))
        assertEquals("Aksara ialah aplikasi AI. Ia dibina untuk telefon Android.",told.until(second*9))
    }
    @Test fun thePlayHeadCountsFromTheStartOfTheAnswer() {
        assertEquals("Aksara ialah aplikasi AI.",answer(start=5_000).until(5_000+second*2))
    }
    @Test fun aPartThatIsStillArrivingIsMeasuredByAnOrdinaryPace() {
        val told=HeardAnswer("soalan",0,"ms").apply{part("satu dua tiga empat lima enam tujuh lapan");sound(second.toInt()*2)}
        assertEquals("satu dua tiga",told.until(second))
    }
    @Test fun anAnswerThatWasNeverSentToBeSpokenSaysNothing() = assertNull(HeardAnswer("soalan",0,"ms").until(second))
}
