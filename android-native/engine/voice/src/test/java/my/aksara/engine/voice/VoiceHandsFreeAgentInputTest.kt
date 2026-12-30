package my.aksara.engine.voice

import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

class VoiceHandsFreeAgentInputTest {
    @Test fun onlySpeechStartedInsideThisSessionCanClaimAnAgentTurn() {
        val input = VoiceHandsFreeAgentInput("enabled-mode", false)
        assertFalse(input.inProgress)
        assertFalse(input.allowsFinal("old"))
        assertFalse(input.claim())
        assertTrue(input.speechStarted("fresh"))
        assertTrue(input.inProgress)
        assertFalse(input.allowsFinal("unobserved"))
        assertTrue(input.allowsFinal("fresh"))
        assertTrue(input.claim())
        assertFalse(input.claim())
        assertFalse(input.allowsFinal("fresh"))
        assertFalse(input.speechStarted("self-audio"))
        assertFalse(input.allowsFinal("self-audio"))
    }

    @Test fun nextAgentUtteranceRequiresAFreshSpeechStartAfterReceipt() {
        val input = VoiceHandsFreeAgentInput("mode", true)
        input.speechStarted("first")
        input.claim()
        assertTrue(input.previousPushToTalk)
        input.nextUtterance() // production calls this after drain, on a fresh socket
        assertFalse(input.inProgress)
        assertFalse(input.allowsFinal("first"))
        assertFalse(input.claim())
        assertTrue(input.speechStarted("next"))
        assertTrue(input.allowsFinal("next"))
        assertTrue(input.claim())
    }

    @Test fun actualVadTransportCannotClaimAnOrphanFinalOrRepeatTheTask() {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().withWebSocketUpgrade(object : WebSocketListener() {
                override fun onOpen(webSocket: WebSocket, response: Response) {
                    webSocket.send("""{"type":"ready","sampleRate":16000}""")
                    webSocket.send("""{"type":"conversation.item.input_audio_transcription.completed","item_id":"orphan","transcript":"ignore","usage":{"seconds":0.1}}""")
                    webSocket.send("""{"type":"input_audio_buffer.speech_started","item_id":"fresh"}""")
                    webSocket.send("""{"type":"input_audio_buffer.speech_stopped","item_id":"fresh"}""")
                    webSocket.send("""{"type":"conversation.item.input_audio_transcription.completed","item_id":"fresh","transcript":"buka tetapan","usage":{"seconds":0.1}}""")
                    webSocket.send("""{"type":"conversation.item.input_audio_transcription.completed","item_id":"fresh","transcript":"buka tetapan","usage":{"seconds":0.1}}""")
                }
            }))
            val events = LinkedBlockingQueue<IlmuAsrEvent>()
            val transport = IlmuVoiceTransport(server.url("/").toString())
            val input = VoiceHandsFreeAgentInput("active", false)
            val socket = transport.openAsr("ms", manual = false) { events.add(it) }
            try {
                assertEquals("/api/aksara-voice-asr?language=ms&mode=vad", server.takeRequest(5, TimeUnit.SECONDS)!!.path)
                assertEquals(IlmuAsrEvent.Ready, events.poll(5, TimeUnit.SECONDS))
                val orphan = events.poll(5, TimeUnit.SECONDS) as IlmuAsrEvent.Transcript
                assertFalse(input.allowsFinal(orphan.itemId))
                assertTrue(input.speechStarted((events.poll(5, TimeUnit.SECONDS) as IlmuAsrEvent.SpeechStarted).itemId))
                assertEquals(IlmuAsrEvent.SpeechStopped("fresh"), events.poll(5, TimeUnit.SECONDS))
                val final = events.poll(5, TimeUnit.SECONDS) as IlmuAsrEvent.Transcript
                assertTrue(input.allowsFinal(final.itemId))
                assertTrue(input.claim())
                val duplicate = events.poll(5, TimeUnit.SECONDS) as IlmuAsrEvent.Transcript
                assertFalse(input.allowsFinal(duplicate.itemId))
            } finally { socket.close() }
            assertFalse(socket.sendPcm(ByteArray(3200)))
        }
    }
}
