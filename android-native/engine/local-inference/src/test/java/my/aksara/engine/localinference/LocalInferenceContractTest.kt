package my.aksara.engine.localinference

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalInferenceContractTest {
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
