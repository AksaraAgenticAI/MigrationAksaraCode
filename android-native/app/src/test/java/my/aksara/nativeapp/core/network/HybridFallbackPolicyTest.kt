package my.aksara.nativeapp.core.network
import org.junit.Assert.*
import org.junit.Test
import java.io.IOException
import java.net.SocketTimeoutException

class HybridFallbackPolicyTest {
    @Test fun transientErrorsOnly(){
        for(code in listOf(429,502,503,504))assertEquals("HTTP "+code,HybridFallbackPolicy.reason(ApiFailure(code,"error")))
        for(code in listOf(400,401,402,403,404))assertNull(HybridFallbackPolicy.reason(ApiFailure(code,"error")))
        assertNull(HybridFallbackPolicy.reason(IOException("invalid stream")))
        assertEquals("Timeout",HybridFallbackPolicy.reason(HybridFallbackPolicy.transport(SocketTimeoutException())))
    }
    @Test fun oldAccessDoesNotOptIn(){
        assertFalse(PersonalProviderVault.Access("Hybrid","gemini",billingFallback=true).transientFallback)
        assertTrue(PersonalProviderVault.Access("Hybrid","gemini",billingFallback=true,transientFallback=true).transientFallback)
    }
}
