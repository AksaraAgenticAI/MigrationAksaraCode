package my.aksara.engine.voice

import android.media.AudioDeviceInfo
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okio.ByteString
import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

class VoiceHandsFreeAgentInputTest {
    @Test fun onlySpeechStartedAfterAdmittedPcmCanClaimAgentTurn() {
        val input = VoiceHandsFreeAgentInput("mode", false)
        assertFalse(input.speechStarted("orphan"))
        assertFalse(input.allowsFinal("orphan"))
        input.audioForwarded()
        assertFalse(input.speechStarted("orphan"))
        assertTrue(input.speechStarted("fresh"))
        assertFalse(input.speechStarted("fresh"))
        assertTrue(input.allowsFinal("fresh"))
        val first=input.claimTurnId()!!
        assertFalse(input.allowsFinal("fresh"))
        assertFalse(input.speechStarted("before-window"))
        input.openInterruptionWindow()
        input.audioForwarded()
        assertFalse(input.speechStarted("fresh"))
        assertTrue(input.speechStarted("next"))
        assertEquals(first,input.revokeActiveTurn())
        assertTrue(input.allowsFinal("next"))
        val second=input.claimTurnId()!!
        assertEquals(first,input.takeInterruptedTurn())
        assertNotEquals(first,second)
        assertEquals(null,input.takeInterruptedTurn())
    }

    @Test fun naturalBargeInDuringEachPreSpeechWorkPhaseRevokesOnlyOldToken() {
        for (phase in listOf(VoiceAgentWorkPhase.PLANNING, VoiceAgentWorkPhase.ACTING,
                VoiceAgentWorkPhase.VERIFYING, VoiceAgentWorkPhase.APPROVAL, VoiceAgentWorkPhase.PAUSED)) {
            assertTrue(VoiceAgentBargeInPolicy.allows(phase,false,false,null))
            val input=VoiceHandsFreeAgentInput("mode",false)
            input.audioForwarded();input.speechStarted("first")
            val old=input.claimTurnId()!!
            input.openInterruptionWindow()
            input.audioForwarded()
            assertTrue(input.speechStarted("interrupt"))
            assertEquals(old,input.revokeActiveTurn())
            assertNull(input.revokeActiveTurn())
            assertFalse(input.allowsFinal("first"))
            assertTrue(input.allowsFinal("interrupt"))
            val next=input.claimTurnId()!!
            assertEquals(old,input.takeInterruptedTurn())
            assertNotEquals(old,next)
            assertFalse(input.allowsFinal("interrupt"))
        }
    }

    @Test fun speakingRequiresActualDuplexRouteAndAecForBuiltInSpeaker() {
        val speaker=VoiceAgentDuplexEvidence(1,AudioDeviceInfo.TYPE_BUILTIN_SPEAKER,
            AudioDeviceInfo.TYPE_BUILTIN_MIC,AudioDeviceInfo.TYPE_BUILTIN_SPEAKER,false)
        assertFalse(VoiceAgentBargeInPolicy.allows(VoiceAgentWorkPhase.SPEAKING,true,false,speaker))
        assertFalse(VoiceAgentBargeInPolicy.allows(VoiceAgentWorkPhase.SPEAKING,true,false,null))
        assertFalse(VoiceAgentBargeInPolicy.allows(VoiceAgentWorkPhase.SPEAKING,true,false,speaker.copy(aecEnabled=true,outputType=null)))
        assertTrue(VoiceAgentBargeInPolicy.allows(VoiceAgentWorkPhase.SPEAKING,true,false,speaker.copy(aecEnabled=true)))
        val headset=VoiceAgentDuplexEvidence(2,AudioDeviceInfo.TYPE_BLUETOOTH_SCO,
            AudioDeviceInfo.TYPE_BLUETOOTH_SCO,AudioDeviceInfo.TYPE_BLUETOOTH_SCO,false)
        assertTrue(VoiceAgentBargeInPolicy.allows(VoiceAgentWorkPhase.SPEAKING,true,false,headset))
        assertFalse(VoiceAgentBargeInPolicy.allows(VoiceAgentWorkPhase.SPEAKING,true,true,headset))
        assertFalse(VoiceAgentBargeInPolicy.allows(VoiceAgentWorkPhase.SPEAKING,true,false,headset.copy(inputType=null)))
    }

    @Test fun spokenReceiptEchoAndBlockedCaptureCannotBecomeANewGoal() {
        val input=VoiceHandsFreeAgentInput("mode",false)
        input.audioForwarded();input.speechStarted("first");input.claimTurnId()
        input.openInterruptionWindow()
        input.recordSpokenReceipt("Android accepted two actions.")
        input.audioForwarded();input.speechStarted("echo",duringPlayback=true)
        input.revokeActiveTurn()
        assertTrue(input.isPlaybackEcho("Android accepted two actions"))
        assertTrue(input.isPlaybackEcho("accepted TWO actions!"))
        assertFalse(input.isPlaybackEcho("Open the settings"))
        input.rejectStarted()
        assertFalse(input.allowsFinal("echo"))
        input.audioForwarded();input.speechStarted("unsafe")
        input.blockCapture()
        assertFalse(input.allowsFinal("unsafe"))
        input.audioForwarded()
        assertFalse(input.speechStarted("no-pcm"))
        input.unblockCapture()
        assertFalse(input.speechStarted("no-pcm"))
        input.audioForwarded()
        assertTrue(input.speechStarted("new"))
    }

    @Test fun postDrainAcousticTailCannotReplayLastReceiptAsANewTask() {
        val input=VoiceHandsFreeAgentInput("mode",false)
        input.audioForwarded();input.speechStarted("first");input.claimTurnId()
        input.recordSpokenReceipt("Android accepted two actions.")
        input.nextUtterance()
        input.audioForwarded();assertTrue(input.speechStarted("tail",duringPlayback=false))
        assertTrue(input.isPlaybackEcho("accepted two actions"))
        input.rejectStarted()
        input.audioForwarded();assertTrue(input.speechStarted("goal"))
        assertFalse(input.isPlaybackEcho("Open settings"))
        assertNotNull(input.claimTurnId())
    }

    @Test fun liveMockVadSocketReusesConnectionAndRejectsRetiredAndOrphanFinals() {
        MockWebServer().use { server ->
            var speech=0
            server.enqueue(MockResponse().withWebSocketUpgrade(object : WebSocketListener() {
                override fun onOpen(webSocket: WebSocket, response: Response) {
                    webSocket.send("""{"type":"ready","sampleRate":16000}""")
                    webSocket.send("""{"type":"conversation.item.input_audio_transcription.completed","item_id":"orphan","transcript":"ignore","usage":{"seconds":0.1}}""")
                }
                override fun onMessage(webSocket: WebSocket, bytes: ByteString) {
                    val id="fresh${++speech}"
                    webSocket.send("""{"type":"input_audio_buffer.speech_started","item_id":"$id"}""")
                    webSocket.send("""{"type":"input_audio_buffer.speech_stopped","item_id":"$id"}""")
                    webSocket.send("""{"type":"conversation.item.input_audio_transcription.completed","item_id":"$id","transcript":"buka tetapan","usage":{"seconds":0.1}}""")
                    webSocket.send("""{"type":"conversation.item.input_audio_transcription.completed","item_id":"$id","transcript":"duplicate","usage":{"seconds":0.1}}""")
                }
            }))
            val events=LinkedBlockingQueue<IlmuAsrEvent>()
            val input=VoiceHandsFreeAgentInput("active",false)
            val socket=IlmuVoiceTransport(server.url("/").toString()).openAsr("ms",manual=false){events.add(it)}
            try {
                assertEquals("/api/aksara-voice-asr?language=ms&mode=vad",server.takeRequest(5,TimeUnit.SECONDS)!!.path)
                assertEquals(IlmuAsrEvent.Ready,events.poll(5,TimeUnit.SECONDS))
                assertFalse(input.allowsFinal((events.poll(5,TimeUnit.SECONDS) as IlmuAsrEvent.Transcript).itemId))
                var prior: String?=null
                repeat(2) { index ->
                    assertTrue(socket.sendPcm(ByteArray(3200)))
                    input.audioForwarded()
                    val start=events.poll(5,TimeUnit.SECONDS) as IlmuAsrEvent.SpeechStarted
                    assertTrue(input.speechStarted(start.itemId))
                    assertEquals(prior,input.revokeActiveTurn())
                    assertEquals(IlmuAsrEvent.SpeechStopped(start.itemId),events.poll(5,TimeUnit.SECONDS))
                    val final=events.poll(5,TimeUnit.SECONDS) as IlmuAsrEvent.Transcript
                    assertTrue(input.allowsFinal(final.itemId))
                    val token=input.claimTurnId()!!
                    assertNotEquals(prior,token)
                    assertEquals(prior,input.takeInterruptedTurn())
                    assertFalse(input.allowsFinal((events.poll(5,TimeUnit.SECONDS) as IlmuAsrEvent.Transcript).itemId))
                    prior=token
                    input.openInterruptionWindow()
                }
                assertEquals(1,server.requestCount)
            } finally { socket.close() }
            assertFalse(socket.sendPcm(ByteArray(3200)))
        }
    }
}
