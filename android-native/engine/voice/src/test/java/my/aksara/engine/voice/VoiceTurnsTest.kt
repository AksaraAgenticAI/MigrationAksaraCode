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

class VoiceTurnsTest {
    private val good=SpeechEvidence(900,1_000,.95f,.99f)
    private val poor=SpeechEvidence(130,300,.5f,.7f)
    private open class Port:VoiceTurnPort {
        val done=mutableListOf<String>();var busy=false
        val asked get()=done.filter{it.startsWith("ask ")}.map{it.drop(4)}
        override fun send(pcm:ByteArray,offset:Int,count:Int):Boolean{done+="send";return true}
        override fun commit():Boolean{done+="commit";return true}
        override fun clear(){done+="clear"}
        override fun answering()=busy
        override fun spokenNow()=""
        override fun language()="ms"
        override fun hold(){done+="hold"}
        override fun release(){done+="release"}
        override fun transcribing(){done+="thinking"}
        override fun listening(doubt:TranscriptEvidence.Doubt?){done+="listening"}
        override fun submit(question:String,speechEndMs:Long){done+="ask $question"}
    }
    private val port=Port()
    private val turns=VoiceTurns(port)
    private fun say(evidence:SpeechEvidence=good,at:Long=1_000){
        turns.heard(GateEvent.Opened(ByteArray(7_000)),at);turns.heard(GateEvent.Ended(evidence),at)
    }

    @Test fun soundWithoutVoiceIsDroppedBeforeItIsTranscribed() {
        say(poor)
        assertEquals(listOf("send","send","send","clear","listening"),port.done)
        assertEquals(1,turns.counts.notSpeech);assertFalse(turns.busy)
    }
    @Test fun oneTranscriptIsOneQuestion() {
        say();turns.committed("a");turns.transcript("a","satu");turns.transcript("a","satu");turns.committed("a")
        assertEquals(listOf("satu"),port.asked);assertEquals(1,turns.counts.stale)
    }
    @Test fun aResultWithoutItsReceiptStillBelongsToItsTurn() {
        say();turns.transcript("a","satu")
        assertEquals(listOf("satu"),port.asked)
    }
    @Test fun aLaterResultWaitsForTheEarlierSentence() {
        say();turns.committed("a");say();turns.committed("b")
        turns.transcript("b","kedua")
        assertEquals(emptyList<String>(),port.asked)
        turns.transcript("a","pertama")
        assertEquals("one question, one inference",listOf("pertama\nkedua"),port.asked)
    }
    @Test fun aFailedSentenceDoesNotLoseTheNextOne() {
        say();turns.committed("a");say();turns.committed("b")
        turns.transcript("b","disimpan");turns.failed("a")
        assertEquals(listOf("disimpan"),port.asked)
    }
    @Test fun oneCommitWaitsForItsReceiptBeforeTheNext() {
        say();say()
        assertEquals(1,port.done.count{it=="commit"})
        turns.committed("a")
        assertEquals(2,port.done.count{it=="commit"})
        turns.committed("b");turns.transcript("a","satu");turns.transcript("b","dua")
        assertEquals(listOf("satu\ndua"),port.asked)
    }
    @Test fun nothingIsAskedWhileTheUserIsStillSpeaking() {
        say();turns.committed("a")
        turns.heard(GateEvent.Opened(ByteArray(7_000)),2_000);turns.transcript("a","macam mana nak")
        assertEquals(emptyList<String>(),port.asked)
        assertFalse("a known sentence is not overdue",turns.overdue(60_000))
        turns.heard(GateEvent.Ended(good),30_000);turns.committed("b");turns.transcript("b","masak nasi")
        assertEquals(listOf("macam mana nak\nmasak nasi"),port.asked)
    }
    @Test fun aNoiseAfterTheSentenceOnlyDelaysItsQuestion() {
        say();turns.committed("a")
        turns.heard(GateEvent.Opened(ByteArray(7_000)),2_000);turns.transcript("a","pukul berapa")
        turns.heard(GateEvent.Ended(poor),2_500)
        assertEquals(listOf("pukul berapa"),port.asked)
    }
    @Test fun soundThatLeftWithTheSentenceBeforeIsNotCommittedAgain() {
        say();say()
        turns.heard(GateEvent.Opened(ByteArray(7_000)),3_000)
        turns.committed("a") // the second commit takes what the third sentence has sent so far
        turns.heard(GateEvent.Sound(ByteArray(1_024)),3_100);turns.heard(GateEvent.Ended(good),3_200)
        assertEquals("the gateway would ignore it and never answer",2,port.done.count{it=="commit"})
        turns.committed("b");turns.transcript("a","satu");turns.transcript("b","dua tiga")
        assertEquals(listOf("satu\ndua tiga"),port.asked);assertFalse(turns.busy)
    }
    @Test fun aFailureWithoutAReceiptEndsTheWait() {
        say();turns.failed("a")
        assertFalse(turns.busy);assertEquals("listening",port.done.last())
    }
    @Test fun nothingFromAnOldConnectionReachesTheNewOne() {
        say();turns.committed("old")
        turns.disconnected()
        say();turns.committed("new")
        turns.transcript("old","keputusan lama");turns.transcript("new","soalan baru")
        assertEquals(listOf("soalan baru"),port.asked)
    }
    @Test fun aGivenUpSentenceIsNotTakenForTheNextOneOnTheSameConnection() {
        say() // its receipt is still on the way
        turns.discard()
        say()
        turns.committed("old");turns.transcript("old","keputusan lama")
        turns.committed("new");turns.transcript("new","soalan baru")
        assertEquals(listOf("soalan baru"),port.asked)
    }
    @Test fun aTranscriptNobodyAskedForChangesNothing() {
        turns.committed("ghost");turns.transcript("ghost","apa-apa")
        assertEquals(emptyList<String>(),port.done);assertTrue(turns.counts.stale>=1)
    }
    @Test fun aMissingTranscriptDoesNotLeaveAksaraThinking() {
        say(at=1_000);turns.committed("a")
        assertFalse(turns.overdue(1_000+VoiceTurns.OVERDUE_MS-1));assertTrue(turns.overdue(1_000+VoiceTurns.OVERDUE_MS))
        turns.disconnected();assertFalse(turns.overdue(Long.MAX_VALUE/2))
    }
    @Test fun anAnswerIsHeldOnceAndGoesOnWhenTheConnectionFails() {
        port.busy=true
        turns.heard(GateEvent.Opened(ByteArray(64)),1);turns.heard(GateEvent.Certain,2);turns.heard(GateEvent.Certain,3)
        assertEquals(1,port.done.count{it=="hold"})
        turns.disconnected()
        assertEquals(1,port.done.count{it=="release"});assertFalse(turns.holding)
    }
    @Test fun aChangeOfMicrophoneInsideASentenceEndsItWithoutAQuestion() {
        turns.heard(GateEvent.Opened(ByteArray(64)),1);turns.cut();turns.heard(GateEvent.Ended(good),2)
        assertEquals(0,port.done.count{it=="commit"});assertFalse(turns.busy)
    }
    @Test fun anEndedConversationIsNotRevived() {
        val log=VoicePhaseLog()
        for(late in listOf(VoicePhase.LISTENING,VoicePhase.THINKING,VoicePhase.SPEAKING)){
            assertFalse(log.allows(VoicePhase.IDLE,late));assertFalse(log.allows(VoicePhase.ERROR,late))
        }
        assertTrue(log.allows(VoicePhase.IDLE,VoicePhase.CONNECTING))
    }
    @Test fun aHeadsetIsListenedToOnlyThroughItsOwnMicrophone() {
        val sco=android.media.AudioDeviceInfo.TYPE_BLUETOOTH_SCO;val ble=android.media.AudioDeviceInfo.TYPE_BLE_HEADSET
        val phone=android.media.AudioDeviceInfo.TYPE_BUILTIN_MIC;val speaker=android.media.AudioDeviceInfo.TYPE_BUILTIN_SPEAKER
        assertFalse(VoiceAudioRoute.settled(sco,phone,100));assertFalse(VoiceAudioRoute.settled(ble,null,100))
        assertTrue(VoiceAudioRoute.settled(sco,sco,100));assertTrue(VoiceAudioRoute.settled(speaker,phone,0))
        assertTrue("the phone's microphone after three seconds",VoiceAudioRoute.settled(sco,phone,VoiceAudioRoute.SETTLE_MS))
    }

    /** Detector, gate, turns and the real WebSocket client against a recogniser that keeps the gateway's rules. */
    @Test fun aSpokenSentenceTravelsTheWholePipelineOnce() {
        val sockets=java.util.concurrent.atomic.AtomicInteger();val received=java.util.concurrent.atomic.AtomicInteger()
        val events=LinkedBlockingQueue<IlmuAsrEvent>()
        MockWebServer().use{server->
            server.enqueue(MockResponse().withWebSocketUpgrade(object:WebSocketListener(){
                var items=0;var buffered=0
                override fun onOpen(webSocket:WebSocket,response:Response){sockets.incrementAndGet();webSocket.send("""{"type":"ready","sampleRate":16000}""")}
                override fun onMessage(webSocket:WebSocket,bytes:ByteString){buffered+=bytes.size;received.addAndGet(bytes.size)}
                override fun onMessage(webSocket:WebSocket,text:String){
                    if("clear" in text){buffered=0;return}
                    if(buffered<3_200)return
                    buffered=0;val item="i"+items++
                    webSocket.send("""{"type":"input_audio_buffer.committed","item_id":"$item"}""")
                    webSocket.send("""{"type":"conversation.item.input_audio_transcription.completed","item_id":"$item","transcript":"hello, hello","usage":{"seconds":1}}""")
                }
            }))
            server.start()
            val session=IlmuVoiceTransport("http://127.0.0.1:"+server.port).openAsr("ms",manual=true){events+=it}
            assertEquals(IlmuAsrEvent.Ready,events.poll(5,TimeUnit.SECONDS))
            val live=object:Port(){
                override fun send(pcm:ByteArray,offset:Int,count:Int)=session.sendPcm(pcm,offset,count)
                override fun commit():Boolean{done+="commit";return session.commit()}
                override fun clear(){session.clear()}
            }
            val owner=VoiceTurns(live)
            VoiceSounds.detector().use{detector->
                val gate=SpeechGate(detector);var now=0L
                val room=VoiceSounds.fan(4.0)+VoiceSounds.quiet(1.0)+VoiceSounds.sentence("ms-2")+VoiceSounds.quiet(1.5)+VoiceSounds.household(5.0)
                val pcm=VoiceSounds.pcm(room)
                for(at in 0 until pcm.size step 640){now+=20;gate.accept(pcm.copyOfRange(at,minOf(at+640,pcm.size)),minOf(640,pcm.size-at),now)
                    .forEach{assertTrue(owner.heard(it,now))}}
            }
            while(live.asked.isEmpty())when(val event=events.poll(5,TimeUnit.SECONDS)){
                is IlmuAsrEvent.Committed -> owner.committed(event.itemId)
                is IlmuAsrEvent.Transcript -> owner.transcript(event.itemId,event.text)
                null -> fail("no transcript") ; else -> Unit
            }
            session.close()
            assertEquals(listOf("hello, hello"),live.asked)
            assertEquals(1,live.done.count{it=="commit"});assertEquals(1,sockets.get())
            assertTrue("only the sentence left the phone: ${received.get()} of ${VoiceSounds.pcm(VoiceSounds.sentence("ms-2")).size}",
                received.get()<VoiceSounds.sentence("ms-2").size*2*1.35)
        }
    }

    @Test fun longTtsPreservesAllNonWhitespaceContentAndSurrogatePairs(){
        val text=("Hello 🌷 ".repeat(1200))+"শেষ"
        for(limit in listOf(4_000,10_000)){
            val parts=VoiceTtsText.parts(text,limit)
            assertEquals(text,parts.joinToString(""))
            assertTrue(parts.all{it.length<=limit&&!Character.isHighSurrogate(it.last())})
        }
    }
    @Test fun actualFallbackProviderIsPreservedInCompletedPair(){
        val pair=VoiceContextSync.completedTurns("hi","answer","groq","actual-model")
        assertNull(pair.first().provider)
        assertEquals("groq",pair.last().provider)
        assertEquals("actual-model",pair.last().model)
    }
}
