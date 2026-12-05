package my.aksara.engine.speechlocal

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalSpeechContractTest {
    @Test
    fun speechCapabilitiesCanBeReportedWithoutLoadingNativeRuntime() {
        val capabilities = LocalSpeechCapabilities(
            supportsAsr = true,
            supportsTts = false,
            supportsVad = true,
            supportedLocales = setOf("ms-MY", "en-US"),
            isOffline = true
        )

        assertTrue(capabilities.supportsAsr)
        assertTrue(capabilities.supportsVad)
        assertTrue(capabilities.isOffline)
        assertEquals(false, capabilities.supportsTts)
        assertEquals(setOf("ms-MY", "en-US"), capabilities.supportedLocales)
    }

    @Test
    fun errorsRemainMachineReadable() {
        val failure = LocalSpeechResult.Failure(LocalSpeechError.UNSUPPORTED_LOCALE)

        assertEquals(LocalSpeechError.UNSUPPORTED_LOCALE, failure.code)
    }

    @Test
    fun audioContractPreservesSampleRateAndChannelMetadata() {
        val audio = LocalAudio(
            pcm16 = byteArrayOf(0, 1, 0, 1),
            sampleRateHz = 16000,
            channels = 1
        )

        assertEquals(16000, audio.sampleRateHz)
        assertEquals(1, audio.channels)
        assertEquals(4, audio.pcm16.size)
    }
}
