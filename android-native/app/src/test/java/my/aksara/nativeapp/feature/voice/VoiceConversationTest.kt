package my.aksara.nativeapp.feature.voice

import my.aksara.engine.voice.VoiceState
import org.junit.Assert.*
import org.junit.Test

class VoiceConversationTest {
    private val quiet=VoiceState(phase="listening",ready=true,mic=true,capturingAudio=true)

    @Test fun fiveMinutesOfSilenceCountOnlyAwayFromThePage(){
        val away=VoiceQuiet()
        assertFalse(away.over(1))
        away.note(quiet,true,1_000);away.note(quiet,false,2_000)
        assertFalse(away.over(300_999));assertTrue(away.over(301_000))
        val seen=VoiceQuiet()
        for(minute in 1L..30L)seen.note(quiet,true,minute*60_000)
        assertFalse(seen.over(30*60_000L))
    }
    @Test fun aQuestionAndItsAnswerBeginTheCountAgain(){
        val count=VoiceQuiet()
        count.note(quiet,false,1_000)
        count.note(quiet.copy(lastHeard="apa khabar"),false,200_000)
        assertFalse(count.over(400_000))
        count.note(quiet.copy(phase="speaking",lastHeard="apa khabar"),false,450_000)
        count.note(quiet.copy(lastHeard="apa khabar"),false,455_000)
        assertFalse(count.over(700_000));assertTrue(count.over(750_000))
    }
    @Test fun onlyTheTwoFemaleVoicesAreUsed(){
        assertEquals(listOf("voice_1","voice_4"),VoicePreferences.voices)
        for(old in listOf(null,"","voice_2","voice_3","voice_5"))assertEquals("voice_1",VoicePreferences.voice(old))
        assertEquals("voice_4",VoicePreferences.voice("voice_4"))
        assertTrue(my.aksara.engine.voice.IlmuVoiceTransport.VOICES.containsAll(VoicePreferences.voices))
    }
    @Test fun theSpeedKeepsToWhatIlmuOffersInStepsOfFive(){
        assertEquals(100,VoicePreferences.speed(100))
        assertEquals(80,VoicePreferences.speed(10));assertEquals(120,VoicePreferences.speed(300))
        assertEquals(105,VoicePreferences.speed(104));assertEquals(100,VoicePreferences.speed(102))
        for(one in VoicePreferences.speeds)assertTrue(VoicePreferences.speed(one)/100.0 in my.aksara.engine.voice.IlmuVoiceTransport.SPEEDS)
    }
    @Test fun herFaceIsSeenAboveTheSettings(){
        for((top,height,panel) in listOf(Triple(110f,1250f,370f),Triple(160f,1200f,460f),Triple(110f,500f,600f))){
            val (size,eyes)=checkNotNull(voiceAside(top,height,panel,144f))
            assertTrue(size in .2f..1f)
            assertTrue("her hair is below the island",eyes-CROWN*height*size>=top)
            assertTrue("her chin is above the settings",eyes+CHIN*height*size<=panel+.01f)
        }
        assertNull("a small phone has no room for a face",voiceAside(110f,900f,200f,144f))
    }
    @Test fun theBarShowsTheSoundOrSaysWhyThereIsNone(){
        assertNull(voiceBarWord(quiet))
        assertNull(voiceBarWord(quiet.copy(phase="speaking")))
        assertEquals(VoiceBarWord.MUTED,voiceBarWord(quiet.copy(phase="paused",mic=false)))
        assertEquals(VoiceBarWord.MUTED,voiceBarWord(quiet.copy(phase="speaking",mic=false)))
        assertEquals(VoiceBarWord.PAUSED,voiceBarWord(quiet.copy(phase="paused")))
        assertEquals(VoiceBarWord.PAUSED,voiceBarWord(quiet.copy(phase="paused",mic=false,parked=true)))
        assertEquals(VoiceBarWord.RETRY,voiceBarWord(quiet.copy(phase="error",mic=false)))
        assertEquals(VoiceBarWord.HOLD,voiceBarWord(quiet.copy(pushToTalk=true)))
        assertNull(voiceBarWord(quiet.copy(pushToTalk=true,talkHeld=true)))
    }
    @Test fun aMutedMicrophoneIsNeverCalledListeningOrAFault(){
        assertEquals("listening",voiceWorkspacePhase(quiet))
        assertEquals("muted",voiceWorkspacePhase(quiet.copy(mic=false)))
        assertEquals("muted",voiceWorkspacePhase(quiet.copy(phase="paused",mic=false)))
        assertEquals("paused",voiceWorkspacePhase(quiet.copy(phase="paused")))
        assertEquals("paused",voiceWorkspacePhase(quiet.copy(phase="paused",mic=false,parked=true)))
    }
}
