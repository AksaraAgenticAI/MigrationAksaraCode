package my.aksara.engine.voice

import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test
import kotlin.math.ceil

class CommittedVoiceSpeechTest {
    private val examples=mapOf(
        "ms" to ("Ini contoh ayat lengkap dalam bahasa Melayu. " to "Ayat kedua ada code-switching dan masih lengkap."),
        "en" to ("The first sentence is long enough for speech. " to "The next words are spoken in the same order."),
        "zh" to ("这是第一个完整的普通话句子。" to "第二句话必须保持原样并按顺序朗读。")
    )
    @Test fun committedSentencesStartBeforeTerminalAndAllTextStaysOrdered()=runBlocking {
        for((language,pieces) in examples){
            val first=pieces.first
            val rest=pieces.second
            CommittedVoiceSpeech(language).use{stream->
                stream.append(first)
                val pending=async(start=CoroutineStart.UNDISPATCHED){stream.next()}
                assertFalse("Current edge is not yet a confirmed boundary",pending.isCompleted)
                stream.append(rest.take(3))
                val early=withTimeout(5_000L){pending.await()}
                assertEquals(first,early)
                stream.append(rest.drop(3))
                assertTrue(stream.finish(first+rest))
                val tail=stream.next()
                assertEquals(rest,tail)
                assertNull(stream.next())
                assertEquals(first+rest,early+tail)
            }
        }
    }
    @Test fun terminalOnlyPathNeverSpeculatesAndKeepsLongUnicodeAnswer()=runBlocking {
        val full=("你好😀 Hello. ").repeat(1700)
        CommittedVoiceSpeech("zh").use{stream->
            val waiting=async(start=CoroutineStart.UNDISPATCHED){stream.next()}
            assertFalse(waiting.isCompleted)
            assertTrue(stream.finish(full))
            val parts=mutableListOf(requireNotNull(waiting.await()))
            while(true)parts.add(stream.next()?:break)
            assertEquals(full,parts.joinToString(""))
            assertTrue(parts.all{it.length<=10_000&&!Character.isHighSurrogate(it.last())})
        }
    }
    @Test fun shortTerminalUsesOneRequestAndLongTerminalGroupsWithoutDroppingText()=runBlocking{
        for((language,example) in examples){
            val short=example.first+example.second
            CommittedVoiceSpeech(language).use{stream->
                assertTrue(stream.finish(short));assertEquals(short,stream.next());assertNull(stream.next())
            }
            val long=(short+" ").repeat(25)
            CommittedVoiceSpeech(language).use{stream->
                assertTrue(stream.finish(long))
                val first=requireNotNull(stream.next())
                assertTrue("First long-answer group should be substantially smaller than the whole request",first.length<long.length/2)
                val parts=mutableListOf(first)
                while(true)parts.add(stream.next{32}?:break)
                assertEquals(long,parts.joinToString(""))
                assertTrue(parts.size>1&&parts.size<25)
            }
        }
    }
    @Test fun changedTerminalNeverReplaysAlreadyDispatchedPrefixAndCloseWakesConsumer()=runBlocking {
        val (first,rest)=examples.getValue("en")
        CommittedVoiceSpeech("en").use{stream->
            stream.append(first+rest.take(5))
            assertEquals(first,withTimeout(5_000){stream.next()})
            assertFalse(stream.finish("Different terminal text."))
            assertNull(stream.next())
        }
        CommittedVoiceSpeech("ms").use{stream->
            val pending=async(start=CoroutineStart.UNDISPATCHED){stream.next()}
            stream.close()
            assertNull(withTimeout(5_000){pending.await()})
        }
    }

    // This is a controlled timing fixture: artificial GLM and TTS stage delays, real coroutine
    // execution and the actual speech planner. The first simulated PCM event is not acoustic output.
    private suspend fun timed(language:String,trial:Int,overlap:Boolean):Long=coroutineScope {
        val (first,rest)=examples.getValue(language)
        CommittedVoiceSpeech(language).use{stream->
            val start=System.nanoTime()
            val firstPcm=CompletableDeferred<Long>()
            val played=StringBuilder()
            val consumer=launch {
                while(true){
                    val part=stream.next()?:break
                    delay(12L+trial%3) // mock TTS first-PCM latency
                    if(!firstPcm.isCompleted)firstPcm.complete((System.nanoTime()-start)/1_000_000L)
                    played.append(part)
                    delay(10) // mock current audio playback while next model delta can arrive
                }
            }
            delay(20L+trial%4) // first completed sentence plus lookahead
            if(overlap)stream.append(first+rest.take(5))
            delay(90L+trial%5*5L) // rest of model generation
            if(overlap)stream.append(rest.drop(5))
            assertTrue(stream.finish(first+rest))
            val firstAt=withTimeout(5_000){firstPcm.await()}
            withTimeout(5_000){consumer.join()}
            assertEquals(first+rest,played.toString())
            firstAt
        }
    }
    @Test fun matchedFixtureReportsFirstMockPcmDistributions()=runBlocking{
        for(language in examples.keys){
            val serial=mutableListOf<Long>()
            val overlap=mutableListOf<Long>()
            repeat(10){trial->
                // Alternate order, same workload and synthetic stage durations on both arms.
                if(trial%2==0){serial+=timed(language,trial,false);overlap+=timed(language,trial,true)}
                else{overlap+=timed(language,trial,true);serial+=timed(language,trial,false)}
            }
            fun summary(values:List<Long>):String{
                val sorted=values.sorted()
                fun p(f:Double)=sorted[(ceil(sorted.size*f).toInt()-1).coerceIn(sorted.indices)]
                return "p50=${p(.5)} p95=${p(.95)} max=${sorted.last()}"
            }
            println("VOICE_TIMING_FIXTURE $language first_mock_pcm_ms n=10 serial ${summary(serial)} overlap ${summary(overlap)}")
        }
    }
    @Test fun monotonicStageDiagnosticsKeepUnknownsAndActualCounts(){
        var now=100L
        val timing=VoiceTurnTiming(100,75,{now},15)
        now=120;timing.modelText()
        now=160;timing.ttsRequest(15)
        now=175;timing.gateway(3,11,4,null)
        now=180;timing.pcm()
        now=185;timing.nativeWrite()
        now=190;timing.playback()
        now=250;timing.modelComplete();timing.ttsRequest(20)
        timing.gateway(99,99,99,9)
        timing.underruns(1)
        val measured=timing.snapshot()
        assertEquals(25L,measured.asrFinalMs)
        assertEquals(20L,measured.firstModelTextMs)
        assertEquals(60L,measured.firstTtsRequestMs)
        assertEquals(20L,measured.firstPcmMs)
        assertEquals(85L,measured.firstNativeWriteMs)
        assertEquals(115L,measured.endToPlaybackMs)
        assertEquals(150L,measured.modelCompleteMs)
        assertEquals(2,measured.ttsRequests)
        assertEquals(35L,measured.ttsRequestedCharacters)
        assertEquals(3L,measured.gatewayAdmissionMs)
        assertEquals(9L,measured.lastTtsUpstreamCompleteMs)
        assertEquals(1,measured.playbackUnderruns)
        assertNull(measured.glmDispatchCount)
    }
}
