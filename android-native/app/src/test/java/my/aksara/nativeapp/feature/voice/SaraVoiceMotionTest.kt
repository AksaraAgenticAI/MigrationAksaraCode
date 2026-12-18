package my.aksara.nativeapp.feature.voice

import my.aksara.engine.voice.VoiceState
import my.aksara.nativeapp.feature.chat.SaraMotionState
import org.junit.Assert.assertEquals
import org.junit.Test

class SaraVoiceMotionTest {
    @Test fun readyDoesNotMeanListeningAndMutedOrReleasedCaptureIsIdle() {
        val ready=VoiceState(phase="listening",ready=true)
        assertEquals(SaraMotionState.IDLE,saraVoiceMotion(ready))
        val capture=ready.copy(capturingAudio=true,micLevel=.4f)
        assertEquals(SaraMotionState.LISTENING,saraVoiceMotion(capture))
        assertEquals(.4f,saraVoiceLevel(capture,saraVoiceMotion(capture)),.001f)
        assertEquals(SaraMotionState.IDLE,saraVoiceMotion(capture.copy(mic=false)))
        assertEquals(SaraMotionState.IDLE,saraVoiceMotion(capture.copy(pushToTalk=true,talkHeld=false)))
        assertEquals(SaraMotionState.LISTENING,saraVoiceMotion(capture.copy(pushToTalk=true,talkHeld=true)))
    }
    @Test fun queuedOrMutedPlaybackIsNotSpeaking() {
        val queued=VoiceState(phase="speaking",ready=true)
        assertEquals(SaraMotionState.IDLE,saraVoiceMotion(queued))
        val writing=queued.copy(playbackWriting=true,playbackLevel=.6f,volume=.5f)
        assertEquals(SaraMotionState.SPEAKING,saraVoiceMotion(writing))
        assertEquals(.3f,saraVoiceLevel(writing,saraVoiceMotion(writing)),.001f)
        assertEquals(SaraMotionState.IDLE,saraVoiceMotion(writing.copy(speaker=false)))
        assertEquals(SaraMotionState.IDLE,saraVoiceMotion(writing.copy(volume=0f)))
        assertEquals(SaraMotionState.IDLE,saraVoiceMotion(writing.copy(ready=false)))
    }
    @Test fun islandDoesNotClaimInactiveCaptureOrPlayback() {
        val listening=VoiceState(phase="listening",ready=true)
        assertEquals("active",saraVoiceWorkspacePhase(listening))
        assertEquals("listening",saraVoiceWorkspacePhase(listening.copy(capturingAudio=true)))
        assertEquals("active",saraVoiceWorkspacePhase(listening.copy(capturingAudio=true,mic=false)))
        val speaking=listening.copy(phase="speaking",playbackWriting=true)
        assertEquals("speaking",saraVoiceWorkspacePhase(speaking))
        assertEquals("active",saraVoiceWorkspacePhase(speaking.copy(speaker=false)))
        assertEquals("paused",saraVoiceWorkspacePhase(speaking.copy(phase="paused")))
        assertEquals("idle",saraVoiceWorkspacePhase(VoiceState()))
    }
    @Test fun spokenLanguagePreferenceIsIndependentAndRejectsUnknownValues() {
        assertEquals("ms-MY",restoreVoiceSpokenLanguage(null))
        assertEquals("ms-MY",restoreVoiceSpokenLanguage("invalid"))
        assertEquals("ms-MY",restoreVoiceSpokenLanguage("ms-MY"))
        assertEquals("en",restoreVoiceSpokenLanguage("en"))
        assertEquals("Sara",restoreVoicePersonality(null,null))
        assertEquals("Sara",restoreVoicePersonality("unknown",null))
        assertEquals("Sara",restoreVoicePersonality("Sara",null))
        assertEquals("Sara",restoreVoicePersonality("Default",null))
        assertEquals("auto",restoreVoiceSpokenLanguage("auto"))
        assertEquals(true,voiceSpokenLanguageInstruction("en").contains("English"))
        assertEquals(true,voiceSpokenLanguageInstruction("ms-MY").contains("Bahasa Melayu Malaysia"))
    }
    @Test fun measuredLevelsAreBoundedAndInactiveMotionIsZero() {
        val listening=VoiceState(phase="listening",ready=true,capturingAudio=true,micLevel=2f)
        assertEquals(1f,saraVoiceLevel(listening,saraVoiceMotion(listening)),.001f)
        val muted=listening.copy(mic=false)
        assertEquals(0f,saraVoiceLevel(muted,saraVoiceMotion(muted)),.001f)
        val speaking=VoiceState(phase="speaking",ready=true,playbackWriting=true,playbackLevel=2f,volume=1f)
        assertEquals(1f,saraVoiceLevel(speaking,saraVoiceMotion(speaking)),.001f)
        val paused=speaking.copy(phase="paused")
        assertEquals(0f,saraVoiceLevel(paused,saraVoiceMotion(paused)),.001f)
    }
    @Test fun interruptionErrorAndPreviewHavePriority() {
        val state=VoiceState(phase="paused",ready=true,capturingAudio=true,playbackWriting=true)
        assertEquals(SaraMotionState.INTERRUPTED,saraVoiceMotion(state))
        assertEquals(SaraMotionState.ERROR,saraVoiceMotion(state,actionableError=true))
        assertEquals(SaraMotionState.IDLE,saraVoiceMotion(state,preview=true))
        assertEquals(0f,saraVoiceLevel(state,SaraMotionState.INTERRUPTED),.001f)
    }
}
