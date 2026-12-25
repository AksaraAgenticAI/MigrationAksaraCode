package my.aksara.nativeapp.core.network

import okhttp3.Interceptor
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class GatewayLanguageTest {
    /** What leaves the shared client, answered here so that nothing reaches a network. */
    private fun sent(url:String):String? {
        var language:String?=null
        val answer=Interceptor{chain->
            language=chain.request().header("Accept-Language")
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("OK").body("{}".toResponseBody()).build()
        }
        SharedHttp.builder().addInterceptor(answer).build().newCall(Request.Builder().url(url).build()).execute().close()
        return language
    }
    @Test fun onlyTheGatewayIsToldTheLanguage() {
        assertEquals("en",sent(BackendRoutes.PRODUCTION.trimEnd('/')+BackendRoutes.LARGE_UPLOAD))
        assertNull(sent("https://example.com/"))
    }
}
