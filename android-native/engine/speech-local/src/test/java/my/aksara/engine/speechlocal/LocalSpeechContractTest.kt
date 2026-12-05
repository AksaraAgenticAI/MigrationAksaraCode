package my.aksara.engine.speechlocal

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalSpeechContractTest {
    private class FakeLocalSpeechEngine : LocalSpeechEngine {
        override fun capabilities() = LocalSpeechCapabilities(
            supportsAsr = true,
            supportsTts = true,
            supportsVad = false,
            supportedLocales = setOf("ms-MY"),
            isOffline = true
        )

        override suspend fun transcribe(request: LocalAsrRequest): LocalSpeechResult<LocalTranscript> =
            if (request.audio.isEmpty()) LocalSpeechResult.Failure(LocalSpeechError.INVALID_AUDIO)
            else LocalSpeechResult.Success(LocalTranscript("ujian", request.localeTag, true))

        override suspend fun synthesize(request: LocalTtsRequest): LocalSpeechResult<LocalAudio> =
            LocalSpeechResult.Success(LocalAudio(byteArrayOf(1, 2), request.sampleRateHz))

        override suspend fun close() = Unit
    }

    @Test
    fun fakeSpeechEngineSupportsDeterministicOfflineFixtures() {
        val engine = FakeLocalSpeechEngine()
        kotlinx.coroutines.runBlocking {
            val invalid = engine.transcribe(LocalAsrRequest(byteArrayOf(), 16000, "ms-MY"))
            assertEquals(LocalSpeechError.INVALID_AUDIO, (invalid as LocalSpeechResult.Failure).code)

            val transcript = engine.transcribe(LocalAsrRequest(byteArrayOf(1, 2), 16000, "ms-MY"))
            assertEquals("ujian", (transcript as LocalSpeechResult.Success).value.text)

            val audio = engine.synthesize(LocalTtsRequest("ujian", "ms-MY"))
            assertEquals(2, (audio as LocalSpeechResult.Success).value.pcm16.size)
        }
    }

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
