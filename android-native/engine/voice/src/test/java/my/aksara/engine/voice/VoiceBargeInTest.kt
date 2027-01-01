package my.aksara.engine.voice

import org.junit.AfterClass
import org.junit.Assert.*
import org.junit.Test

/** Speaking over an answer, and Aksara hearing itself. */
class VoiceBargeInTest {
    private val one=VoiceSounds.sentence("ms-1")
    private val two=VoiceSounds.sentence("ms-2")
    private val pause=VoiceSounds.quiet(1.6)
    private val reply="selepas itu kita boleh pergi ke pasar malam dan makan bersama keluarga"
    private fun talk(hears:(Int)->String?)=VoiceConversation(detector.also{it.reset()},answerText=reply,hears=hears).also{it.speakMs=20_000;it.answerLevel=.1f}

    /** Asks once, and returns when the answer is being spoken. */
    private fun VoiceConversation.asked()=apply{
        hear(pause+two+pause+VoiceSounds.quiet(1.5))
        assertEquals(VoicePhase.SPEAKING,phase);assertEquals(1,questions.size)
    }

    @Test fun theAnswerStopsWithinHalfASecondAndTheNewQuestionReplacesIt() {
        // The recording starts with breath; time counts from the first voiced sound.
        val one=one.copyOfRange((0 until one.size step 512).first{at->VoiceSounds.rms(one.copyOfRange(at,at+512))>.02},one.size)
        val talk=talk{if(it==0)"cerita sikit" else "tunggu, aku tanya benda lain"}.asked()
        val from=talk.now
        talk.hear(one+pause+VoiceSounds.quiet(1.0))
        val after=requireNotNull(talk.heldAt)-from
        assertTrue("held after $after ms",after in 200..500)
        assertEquals(listOf("cerita sikit","tunggu, aku tanya benda lain"),talk.questions)
        assertEquals(1,talk.turns.counts.held);assertEquals(0,talk.turns.counts.resumed)
    }

    @Test fun anAnswerThatWasOnlyDisturbedGoesOn() {
        val talk=talk{if(it==0)"cerita sikit" else ""}.asked()
        talk.hear(one+pause)
        assertEquals(1,talk.questions.size)
        assertEquals(VoicePhase.SPEAKING,talk.phase)
        assertFalse(talk.held);assertEquals(1,talk.turns.counts.resumed)
    }

    @Test fun householdNoiseDoesNotStopAnAnswer() {
        val talk=talk{"cerita sikit"}.asked()
        talk.hear(VoiceSounds.household(12.0))
        assertEquals(1,talk.questions.size);assertEquals(0,talk.turns.counts.held)
        assertEquals(VoicePhase.SPEAKING,talk.phase)
    }

    @Test fun aksaraDoesNotAnswerItself() {
        // The loudspeaker plays a real voice and the microphone hears it at a tenth of its level.
        for(hearsItself in listOf(reply,"kita boleh pergi ke pasar malam dan makan")){
            val talk=talk{if(it==0)"cerita sikit" else hearsItself}.asked()
            talk.hear(VoiceSounds.gain(one+two+one,-20.0))
            assertEquals(1,talk.questions.size)
        }
    }

    @Test fun aLouderEchoIsLearnedAndTheUserIsStillHeardOverIt() {
        val guard=EchoGuard()
        var let=0
        for(i in 0 until 200){guard.played(.1f,i*32L);if(!guard.masks(.02f+.005f*(i%3),i*32L))let++}
        assertEquals("its own voice",0,let)
        assertFalse("a clearly louder voice",guard.masks(.08f,200*32L))
        assertFalse("nothing is played any more",guard.masks(.02f,200*32L+2_000))
    }

    companion object {
        private val detector by lazy{VoiceSounds.detector()}
        @JvmStatic @AfterClass fun close(){detector.close()}
    }
}
