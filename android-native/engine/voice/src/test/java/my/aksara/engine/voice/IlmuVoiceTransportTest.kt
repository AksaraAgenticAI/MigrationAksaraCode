package my.aksara.engine.voice

import kotlinx.coroutines.runBlocking
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okio.ByteString
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

class IlmuVoiceTransportTest {
    @Test fun realWebSocketUsesSelectedLanguageBinaryPcmAndCommit() {
        MockWebServer().use{server->
            val packets=LinkedBlockingQueue<ByteArray>()
            val controls=LinkedBlockingQueue<String>()
            server.enqueue(MockResponse().withWebSocketUpgrade(object:WebSocketListener(){
                override fun onOpen(webSocket:WebSocket,response:Response){
                    webSocket.send("""{"type":"ready","sampleRate":16000}""")
                }
                override fun onMessage(webSocket:WebSocket,bytes:ByteString){packets.add(bytes.toByteArray())}
                override fun onMessage(webSocket:WebSocket,text:String){
                    controls.add(text)
                    if(JSONObject(text).optString("type")=="commit"){
                        webSocket.send("""{"type":"input_audio_buffer.committed","item_id":"b","previous_item_id":"a"}""")
                        webSocket.send("""{"type":"conversation.item.input_audio_transcription.completed","item_id":"b","transcript":"こんにちは","usage":{"seconds":0.1}}""")
                    }
                }
            }))
            val events=LinkedBlockingQueue<IlmuAsrEvent>()
            val transport=IlmuVoiceTransport(server.url("/").toString(),installationToken={"must-not-leak"})
            val session=transport.openAsr("ja",true){events.add(it)}
            try{
                val request=server.takeRequest(5,TimeUnit.SECONDS)!!
                assertEquals("/api/aksara-voice-asr?language=ja&mode=manual",request.path)
                assertNull(request.getHeader("X-Aksara-Installation"))
                assertEquals(IlmuAsrEvent.Ready,events.poll(5,TimeUnit.SECONDS))
                val pcm=ByteArray(3200){it.toByte()}
                assertFalse(session.sendPcm(ByteArray(3)))
                assertTrue(session.sendPcm(pcm))
                assertArrayEquals(pcm,packets.poll(5,TimeUnit.SECONDS))
                assertTrue(session.commit())
                assertEquals("commit",JSONObject(controls.poll(5,TimeUnit.SECONDS)!!).getString("type"))
                assertEquals(IlmuAsrEvent.Committed("b","a"),events.poll(5,TimeUnit.SECONDS))
                assertEquals(IlmuAsrEvent.Transcript("b","こんにちは",0.1),events.poll(5,TimeUnit.SECONDS))
            }finally{session.close()}
            assertFalse(session.sendPcm(ByteArray(640)))
        }
    }

    @Test fun ttsDeliversOnlyPcmAndRequiresTerminalReceipt()=runBlocking {
        MockWebServer().use{server->
            val start="""{"type":"start","sampleRate":48000,"channels":1}"""
            val audio="""{"type":"audio","audio":"AAABAA=="}"""
            server.enqueue(MockResponse().setBody("$start\n$audio\n{\"type\":\"done\",\"characters\":3}\n"))
            val transport=IlmuVoiceTransport(server.url("/").toString())
            val received=mutableListOf<ByteArray>()
            transport.speak("Hai","voice_5","ms"){received.add(it)}
            assertEquals(1,received.size)
            assertArrayEquals(byteArrayOf(0,0,1,0),received.single())
            val request=server.takeRequest(5,TimeUnit.SECONDS)!!
            assertEquals("/api/aksara-voice-tts",request.path)
            assertEquals("voice_5",JSONObject(request.body.readUtf8()).getString("voice"))
            server.enqueue(MockResponse().setBody("$start\n$audio\n"))
            assertTrue(runCatching{transport.speak("Hai"){} }.isFailure)
            assertEquals(2,server.requestCount)
        }
    }

    @Test fun threeOfficialLanguagesReachBothSpeechTransports()=runBlocking {
        for(language in listOf("ms","en","zh"))MockWebServer().use{server->
            server.enqueue(MockResponse().withWebSocketUpgrade(object:WebSocketListener(){
                override fun onOpen(webSocket:WebSocket,response:Response){
                    webSocket.send("""{"type":"ready","sampleRate":16000,"setupMs":25,"admissionMs":4}""")
                }
            }))
            val metrics=LinkedBlockingQueue<VoiceAsrMetrics>()
            val events=LinkedBlockingQueue<IlmuAsrEvent>()
            val transport=IlmuVoiceTransport(server.url("/").toString())
            val session=transport.openAsr(language,onMetrics={metrics.add(it)}){events.add(it)}
            try{
                assertEquals("/api/aksara-voice-asr?language=$language&mode=vad",server.takeRequest(5,TimeUnit.SECONDS)!!.path)
                assertEquals(IlmuAsrEvent.Ready,events.poll(5,TimeUnit.SECONDS))
                assertEquals(25L,metrics.poll(5,TimeUnit.SECONDS)!!.setupMs)
            }finally{session.close()}
            server.enqueue(MockResponse().setBody("""{"type":"start","channels":1,"sampleRate":48000,"admissionMs":8}
{"type":"audio","audio":"AAABAA==","upstreamFirstPcmMs":90,"upstreamHeaderMs":20}
{"type":"done","characters":3}
"""))
            val ttsMetrics=mutableListOf<VoiceTtsMetrics>()
            val pcm=mutableListOf<ByteArray>()
            transport.speak("Hai","voice_5",language,onMetrics={synchronized(ttsMetrics){ttsMetrics.add(it)}}){pcm.add(it)}
            assertEquals(language,JSONObject(server.takeRequest(5,TimeUnit.SECONDS)!!.body.readUtf8()).getString("language"))
            assertEquals(8L,ttsMetrics[0].admissionMs)
            assertEquals(90L,ttsMetrics[1].upstreamFirstPcmMs)
            assertArrayEquals(byteArrayOf(0,0,1,0),pcm.single())
            assertEquals(2,server.requestCount)
        }
    }

    @Test fun syntaxAndEndpointAdmissionFailClosed(){
        assertEquals(IlmuAsrEvent.SpeechStarted("item"),IlmuVoiceTransport.parseAsr("""{"type":"input_audio_buffer.speech_started","item_id":"item"}"""))
        assertEquals(IlmuAsrEvent.SpeechStopped("item"),IlmuVoiceTransport.parseAsr("""{"type":"input_audio_buffer.speech_stopped","item_id":"item"}"""))
        assertTrue(runCatching{IlmuVoiceTransport.parseAsr("""{"type":"ready","sampleRate":24000}""")}.isFailure)
        assertTrue(runCatching{IlmuVoiceTransport("https://attacker.example")}.isFailure)
        assertTrue(runCatching{IlmuVoiceTransport("https://aksara-native-gateway.netlify.app.evil.example")}.isFailure)
        assertTrue(runCatching{IlmuVoiceTransport("https://deploy-preview-0--aksara-native-gateway.netlify.app")}.isFailure)
        assertEquals(5,IlmuVoiceTransport.VOICES.distinct().size)
    }
}
