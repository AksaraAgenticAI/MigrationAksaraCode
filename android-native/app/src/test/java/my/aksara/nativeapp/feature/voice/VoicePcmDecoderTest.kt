package my.aksara.nativeapp.feature.voice

import org.junit.Assert.*
import org.junit.Test

class VoicePcmDecoderTest {
    @Test fun thirtySecondChunkPreservesDurationAtCommonRates(){
        for(rate in listOf(8000,16000,44100,48000,96000)){
            val source=FloatArray(rate*VoicePcmDecoder.CHUNK_SECONDS){0.25f}
            val result=VoicePcmDecoder.resample(source,source.size,rate)
            assertEquals(480000,result.size)
            assertEquals(0.25f,result.first(),0.0001f)
            assertEquals(0.25f,result.last(),0.0001f)
        }
    }
    @Test fun emptyTailAndInvalidBounds(){
        assertEquals(0,VoicePcmDecoder.resample(FloatArray(0),0,16000).size)
        assertEquals(1600,VoicePcmDecoder.resample(FloatArray(4410),4410,44100).size)
        assertTrue(runCatching{VoicePcmDecoder.resample(FloatArray(10),11,16000)}.isFailure)
        assertEquals(21,VoicePcmDecoder.estimatedChunks(601_000_000L))
        assertEquals(121,VoicePcmDecoder.estimatedChunks(3_601_000_000L))
        assertEquals(0,VoicePcmDecoder.estimatedChunks(0L))
    }
}
