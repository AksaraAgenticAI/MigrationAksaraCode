package my.aksara.engine.voice

import my.aksara.engine.voice.VoiceSounds.HZ
import org.junit.AfterClass
import org.junit.Assert.*
import org.junit.Test

/** The packaged detector on real speech and on rooms. Host CPU; no claim about a phone's microphone. */
class SpeechGateTest {
    private fun conversation(hears:(Int)->String?={"ini soalan saya"})=VoiceConversation(detector.also{it.reset()},hears=hears)
    private val one=VoiceSounds.sentence("ms-1")
    private val two=VoiceSounds.sentence("ms-2")
    private val pause=VoiceSounds.quiet(1.6)

    @Test fun anEmptyOrNoisyRoomNeverBecomesATurnAndNeverLeavesThePhone() {
        val rooms=mapOf("silence" to FloatArray(60*HZ),"quiet" to VoiceSounds.quiet(60.0),"fan" to VoiceSounds.fan(60.0),
            "air conditioner" to VoiceSounds.airConditioner(60.0),"wind" to VoiceSounds.wind(60.0),"household" to VoiceSounds.household(60.0))
        for((name,room) in rooms)for((route,sound) in mapOf("phone" to room,"raised by AGC" to VoiceSounds.gain(room,12.0),"bluetooth" to VoiceSounds.bluetooth(room))){
            val talk=conversation().hear(sound,if(route=="bluetooth")60 else 40)
            assertEquals("$name, $route: questions",emptyList<String>(),talk.questions)
            assertEquals("$name, $route: commits",0,talk.commits)
            assertEquals("$name, $route: phase changes",0,talk.log.total)
        }
    }

    @Test fun aSentenceIsOneTurnOnEveryRouteAndInEveryRoom() {
        for((name,sentence) in mapOf("first" to one,"second" to two)){
            val padded=pause+sentence+pause
            val heard=mapOf("clear" to padded,"quiet speech" to VoiceSounds.gain(padded,-20.0),"bluetooth" to VoiceSounds.bluetooth(padded),
                "beside a fan" to VoiceSounds.mix(padded,VoiceSounds.level(VoiceSounds.fan(9.0),-32.0)),
                "air conditioner" to VoiceSounds.mix(padded,VoiceSounds.airConditioner(9.0)))
            for((route,sound) in heard){
                val talk=conversation().hear(sound,if(route=="bluetooth")60 else 20)
                assertEquals("$name, $route",1,talk.questions.size)
                assertEquals("$name, $route: one commit",1,talk.commits)
                val sent=talk.delivered.single()/32_000.0
                assertTrue("$name, $route: $sent s of ${sentence.size/HZ.toDouble()} s was sent",sent>=sentence.size/HZ.toDouble()*.8)
                assertEquals("$name, $route: listening to thinking once",1,talk.log.recent().count{it.to==VoicePhase.THINKING})
            }
        }
    }

    @Test fun aShortWordIsATurn() {
        val word=two.copyOfRange(HZ/2,HZ/2+HZ*45/100)
        for(sound in listOf(word,VoiceSounds.gain(word,-14.0),VoiceSounds.bluetooth(word))){
            val talk=conversation{"ya"}.hear(pause+sound+pause)
            assertEquals(listOf("ya"),talk.questions)
        }
    }

    @Test fun aPauseInsideASentenceKeepsItWhole() {
        val middle=one.size/2
        val talk=conversation().hear(pause+one.copyOfRange(0,middle)+VoiceSounds.quiet(.3)+one.copyOfRange(middle,one.size)+pause)
        assertEquals(1,talk.questions.size)
        assertEquals(0,talk.turns.counts.joined)
    }

    @Test fun goingOnBeforeTheAnswerStartsBelongsToTheSameQuestion() {
        val talk=conversation{listOf("macam mana nak","masak nasi lemak")[it]}
        talk.thinkMs=8_000
        talk.hear(pause+two+VoiceSounds.quiet(1.2)+one+pause)
        assertEquals("macam mana nak\nmasak nasi lemak",talk.questions.last())
        assertEquals(1,talk.turns.counts.joined)
    }

    @Test fun theEndIsFoundWithoutAnUnneededWait() {
        val talk=conversation()
        talk.hear(pause+two)
        val spoken=talk.now
        while(talk.commits==0&&talk.now-spoken<2_000)talk.hear(VoiceSounds.quiet(.04))
        assertTrue("commit ${talk.now-spoken} ms after the sentence",talk.now-spoken<=800)
    }

    @Test fun twentyMinutesOfTalkInANoisyRoomStaysOneTurnForEachSentence() {
        val talk=conversation();talk.thinkMs=600;talk.speakMs=1_500
        val round=VoiceSounds.mix(two+VoiceSounds.quiet(5.0),VoiceSounds.level(VoiceSounds.fan(9.0),-36.0))
        repeat(130){talk.hear(round)}
        assertTrue("longer than twenty minutes",talk.now>=20*60_000-60_000)
        assertEquals(130,talk.questions.size)
        assertEquals(130,talk.commits)
        assertEquals("listening, thinking, speaking and back",130*3,talk.log.total)
        assertFalse(talk.turns.busy)
    }

    companion object {
        private val detector by lazy{VoiceSounds.detector()}
        @JvmStatic @AfterClass fun close(){detector.close()}
    }
}
