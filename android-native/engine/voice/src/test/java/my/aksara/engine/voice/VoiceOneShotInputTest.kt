package my.aksara.engine.voice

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

class VoiceOneShotInputTest {
    @Test fun preparingCannotConsumeAmbientOrInFlightTranscript() {
        val input = VoiceOneShotInput("device-input", false)
        assertEquals(VoiceOneShotPhase.PREPARING, input.phase)
        assertFalse(input.begin())
        assertFalse(input.claim())
        assertFalse(input.acknowledge("old"))
        assertFalse(input.allowsFinal("old"))
        assertTrue(input.ready())
        assertFalse(input.allowsFinal("ambient"))
        assertTrue(input.begin())
        assertFalse(input.allowsFinal("during-hold"))
        assertFalse(input.acknowledge("before-release"))
        assertFalse(input.begin())
        assertTrue(input.commit())
        assertEquals(VoiceOneShotPhase.TRANSCRIBING, input.phase)
    }

    @Test fun onlyOneCommitAndExactAcknowledgedFinalCanBeClaimed() {
        val input = VoiceOneShotInput("device-input", true)
        assertTrue(input.previousPushToTalk)
        input.ready(); input.begin(); input.commit()
        assertTrue(input.acknowledge("fresh"))
        assertTrue(input.acknowledge("fresh"))
        assertFalse(input.acknowledge("unexpected"))
        assertFalse(input.allowsFinal("stale"))
        assertTrue(input.allowsFinal("fresh"))
        assertTrue(input.claim())
        assertFalse(input.claim())
        assertFalse(input.commit())
        assertFalse(input.allowsFinal("fresh"))
    }

    @Test fun terminalBeforeOptionalAckIsAcceptedOnlyAfterExplicitManualCommit() {
        val input = VoiceOneShotInput("tag", false)
        assertFalse(input.allowsFinal("fresh"))
        input.ready(); input.begin(); input.commit()
        assertTrue(input.allowsFinal("fresh"))
        assertTrue(input.claim())
        assertFalse(input.acknowledge("fresh"))
        assertFalse(input.allowsFinal("fresh"))
    }

    @Test fun freshManualSocketFinalRequiresHoldCommitAndMatchingAck() {
        MockWebServer().use { server ->
            val captured = LinkedBlockingQueue<Int>()
            server.enqueue(MockResponse().withWebSocketUpgrade(object : WebSocketListener() {
                override fun onOpen(webSocket: WebSocket, response: Response) {
                    webSocket.send("""{"type":"ready","sampleRate":16000}""")
                    webSocket.send("""{"type":"conversation.item.input_audio_transcription.completed","item_id":"early","transcript":"ambient","usage":{"seconds":0.1}}""")
                }
                override fun onMessage(webSocket: WebSocket, bytes: ByteString) { captured.add(bytes.size) }
                override fun onMessage(webSocket: WebSocket, text: String) {
                    if (text.contains("commit")) {
                        webSocket.send("""{"type":"input_audio_buffer.committed","item_id":"accepted"}""")
                        webSocket.send("""{"type":"conversation.item.input_audio_transcription.completed","item_id":"wrong","transcript":"ignore","usage":{"seconds":0.1}}""")
                        webSocket.send("""{"type":"conversation.item.input_audio_transcription.completed","item_id":"accepted","transcript":"buka tetapan","usage":{"seconds":0.1}}""")
                    }
                }
            }))
            val events = LinkedBlockingQueue<IlmuAsrEvent>()
            val transport = IlmuVoiceTransport(server.url("/").toString())
            val session = transport.openAsr("ms", manual = true) { events.add(it) }
            val input = VoiceOneShotInput("task", false)
            try {
                assertEquals("/api/aksara-voice-asr?language=ms&mode=manual", server.takeRequest(5, TimeUnit.SECONDS)!!.path)
                assertEquals(IlmuAsrEvent.Ready, events.poll(5, TimeUnit.SECONDS))
                assertTrue(input.ready())
                val early = events.poll(5, TimeUnit.SECONDS) as IlmuAsrEvent.Transcript
                assertFalse(input.allowsFinal(early.itemId))
                assertTrue(input.begin())
                assertTrue(session.sendPcm(ByteArray(3200)))
                assertEquals(3200, captured.poll(5, TimeUnit.SECONDS)?.toInt())
                assertTrue(session.commit())
                assertTrue(input.commit())
                val ack = events.poll(5, TimeUnit.SECONDS) as IlmuAsrEvent.Committed
                assertTrue(input.acknowledge(ack.itemId))
                val wrong = events.poll(5, TimeUnit.SECONDS) as IlmuAsrEvent.Transcript
                assertFalse(input.allowsFinal(wrong.itemId))
                val accepted = events.poll(5, TimeUnit.SECONDS) as IlmuAsrEvent.Transcript
                assertTrue(input.allowsFinal(accepted.itemId))
                assertEquals("buka tetapan", accepted.text)
                assertTrue(input.claim())
                assertFalse(input.claim())
            } finally { session.close() }
            assertFalse(session.commit())
        }
    }

    @Test fun replacementCannotInheritAnOlderManualCommit() {
        val input = VoiceOneShotInput("old", false)
        input.ready(); input.begin(); input.commit()
        val replacement = VoiceOneShotInput("new", false)
        assertNotEquals(input.tag, replacement.tag)
        assertFalse(replacement.claim())
        assertFalse(replacement.allowsFinal("old"))
        assertFalse(replacement.acknowledge("old"))
    }
}
