package my.aksara.engine.localinference

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalInferenceContractTest {
    private class FakeLocalInferenceEngine : LocalInferenceEngine {
        private var loaded = false

        override fun capabilities() = LocalInferenceCapabilities(
            supportedAbis = setOf("arm64-v8a"),
            backendNames = setOf("fake"),
            supportsCancellation = true,
            maximumRecommendedContextTokens = 1024
        )

        override suspend fun loadModel(model: LocalModelDescriptor): LocalInferenceResult<Unit> {
            loaded = true
            return LocalInferenceResult.Success(Unit)
        }

        override suspend fun generate(request: LocalInferenceRequest): LocalInferenceResult<LocalInferenceOutput> {
            if (!loaded) return LocalInferenceResult.Failure(LocalInferenceError.MODEL_NOT_LOADED)
            return LocalInferenceResult.Success(LocalInferenceOutput("fake response", 1, 2))
        }

        override suspend fun unloadModel(): LocalInferenceResult<Unit> {
            loaded = false
            return LocalInferenceResult.Success(Unit)
        }
    }

    @Test
    fun fakeEngineEnforcesModelLifecycle() {
        val engine = FakeLocalInferenceEngine()
        val beforeLoad = kotlinx.coroutines.runBlocking {
            engine.generate(LocalInferenceRequest("hello", 16))
        }
        assertTrue(beforeLoad is LocalInferenceResult.Failure)
        assertEquals(LocalInferenceError.MODEL_NOT_LOADED, (beforeLoad as LocalInferenceResult.Failure).code)

        kotlinx.coroutines.runBlocking {
            engine.loadModel(LocalModelDescriptor("/private/model.gguf", "b".repeat(64), 1024))
            val result = engine.generate(LocalInferenceRequest("hello", 16))
            assertTrue(result is LocalInferenceResult.Success)
            engine.unloadModel()
        }
    }

    @Test
    fun capabilitiesExposeOnlyDeclaredRuntimeSupport() {
        val capabilities = LocalInferenceCapabilities(
            supportedAbis = setOf("arm64-v8a"),
            backendNames = setOf("cpu"),
            supportsCancellation = true,
            maximumRecommendedContextTokens = 4096
        )

        assertEquals(setOf("arm64-v8a"), capabilities.supportedAbis)
        assertEquals(setOf("cpu"), capabilities.backendNames)
        assertTrue(capabilities.supportsCancellation)
        assertEquals(4096, capabilities.maximumRecommendedContextTokens)
    }

    @Test
    fun failuresHaveStableMachineReadableCodes() {
        val failure = LocalInferenceResult.Failure(LocalInferenceError.INSUFFICIENT_MEMORY)

        assertEquals(LocalInferenceError.INSUFFICIENT_MEMORY, failure.code)
    }

    @Test
    fun modelDescriptorCarriesIntegrityAndContextRequirements() {
        val descriptor = LocalModelDescriptor(
            absolutePath = "/data/user/0/example/files/models/model.gguf",
            expectedSha256 = "a".repeat(64),
            contextTokens = 2048
        )

        assertEquals(64, descriptor.expectedSha256.length)
        assertEquals(2048, descriptor.contextTokens)
    }
}
