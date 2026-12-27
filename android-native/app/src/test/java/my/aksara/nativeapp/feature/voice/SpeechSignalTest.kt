package my.aksara.nativeapp.feature.voice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import kotlin.random.Random

/** Generated signals only; no recording of a person. */
class SpeechSignalTest {
    private val window=320
    /** Syllables: 200 ms of tone, 100 ms of near silence. */
    private fun syllables(amplitude:Float,seconds:Int)=FloatArray(16_000*seconds){i->
        val on=(i/160)%30<20
        (sin(2*PI*220*i/16_000)*if(on)amplitude else amplitude*.01f).toFloat()
    }
    private fun lifted(source:FloatArray):FloatArray{
        val gain=SpeechGain();val out=FloatArray(source.size)
        for(at in 0..source.size-window step window){
            val part=source.copyOfRange(at,at+window);gain.apply(part,window);part.copyInto(out,at)
        }
        return out
    }
    private fun loudest(samples:FloatArray,from:Int=samples.size/2)=(from until samples.size).maxOf{abs(samples[it])}

    @Test fun aQuietVoiceIsBroughtUpAndALoudOneIsLeftAlone(){
        assertEquals(.5f,loudest(lifted(syllables(.03f,3))),.05f)
        val loud=syllables(.7f,2)
        assertTrue(loud.contentEquals(lifted(loud)))
    }
    @Test fun aSuddenLoudWordAfterAQuietOneNeverClips(){
        val out=lifted(syllables(.03f,2)+syllables(.6f,1))
        assertTrue(loudest(out,32_000)<=.61f)
    }
    @Test fun steadyRoomNoiseIsNotRaisedToSpeech(){
        val random=Random(7)
        val room=FloatArray(48_000){(random.nextFloat()-.5f)*.04f}
        assertTrue(loudest(lifted(room))<.05f)
    }
    @Test fun presenceCountsSpeechAndIgnoresAQuietOrHummingRoom(){
        val room=SpeechPresence();repeat(250){room.add(.22f,40)}
        assertEquals(0L,room.voicedMs)
        val person=SpeechPresence()
        repeat(100){i->person.add(if(i%6<4).6f else .2f,40)}
        assertTrue(person.voicedMs in 2_000L..3_000L)
        val atOnce=SpeechPresence();repeat(50){atOnce.add(.7f,40)}
        assertTrue("speaking from the first moment counts",atOnce.voicedMs>1_500L)
    }
    @Test fun aSilentServiceIsReplacedOnlyOnceSomebodySpoke(){
        assertFalse(SpeechPatience.mute(0L,60_000L))
        assertFalse(SpeechPatience.mute(2_400L,10_000L))
        assertFalse(SpeechPatience.mute(2_600L,3_000L))
        assertTrue(SpeechPatience.mute(2_600L,4_000L))
        assertFalse(SpeechPatience.spoken(100L))
        assertTrue(SpeechPatience.spoken(400L))
    }
    @Test fun aServiceThatStopsWritingIsReplacedOnlyAfterMuchMoreSpeech(){
        assertFalse(SpeechPatience.stalled(0L,60_000L))
        assertFalse(SpeechPatience.stalled(5_000L,20_000L))
        assertFalse(SpeechPatience.stalled(9_000L,9_000L))
        assertTrue(SpeechPatience.stalled(8_000L,10_000L))
    }
    @Test fun doneWaitsForWordsThatStillArriveButNotForever(){
        assertFalse(SpeechPatience.settled(900L,900L))
        assertTrue(SpeechPatience.settled(1_800L,1_800L))
        assertFalse(SpeechPatience.settled(3_000L,400L))
        assertTrue(SpeechPatience.settled(6_000L,10L))
    }
    @Test fun aShortRecordingShowsProgressToo(){
        assertEquals(50,SpeechProgress.percent(1,1,96_000,192_000))
        assertEquals(100,SpeechProgress.percent(1,1,192_000,192_000))
        assertEquals(75,SpeechProgress.percent(2,2,240_000,480_000))
        assertEquals(0,SpeechProgress.percent(1,0,1,1))
    }
    @Test fun theLastWordsStayReadableAfterTheMicrophoneCloses(){
        val ring=PcmRing(64);ring.append(ByteArray(10){1},10);ring.close()
        val into=ByteArray(32)
        val (next,n)=ring.read(0,into){ring.written}
        assertEquals(10,n)
        assertEquals(-1,ring.read(next,into){ring.written}.second)
    }
}
