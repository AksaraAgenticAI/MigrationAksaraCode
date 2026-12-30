package my.aksara.nativeapp

import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import my.aksara.nativeapp.core.network.BackendRoutes
import my.aksara.nativeapp.core.network.ChatApi
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.net.InetAddress
import java.util.concurrent.TimeUnit

/** Live instrumentation: validates actual emulator DNS/HTTP, not a mocked backend. */
class NativeBackendNetworkTest {
    @Test fun androidDnsAndRealProductionProviderHealth()=runBlocking {
        val hostname=java.net.URI(BackendRoutes.configuredOrigin).host
        assertEquals("aksara-native-gateway.netlify.app",hostname)
        assertTrue("Emulator cannot resolve production Netlify",InetAddress.getAllByName(hostname).isNotEmpty())
        val response=withTimeout(65000) {
            ChatApi(BackendRoutes.configuredOrigin).post(BackendRoutes.CHAT,JSONObject().put("providerStatus",true))
        }
        assertTrue("Backend provider-health JSON missing ok",response.optBoolean("ok"))
        assertTrue("Missing provider rows",(response.optJSONArray("providers")?.length()?:0)>0)
    }
    @Test fun productionVoiceRoutesRequireTheCorrectTransport() {
        val client=OkHttpClient.Builder().connectTimeout(15,TimeUnit.SECONDS)
            .readTimeout(30,TimeUnit.SECONDS).build()
        for((path,status) in listOf("/api/aksara-voice-asr" to 426,"/api/aksara-voice-tts" to 405)){
            val request=Request.Builder().url(BackendRoutes.configuredOrigin+path).get().build()
            client.newCall(request).execute().use{response->
                assertEquals("Production Voice route must be deployed (no audio or inference sent)",status,response.code)
            }
        }
    }
}
