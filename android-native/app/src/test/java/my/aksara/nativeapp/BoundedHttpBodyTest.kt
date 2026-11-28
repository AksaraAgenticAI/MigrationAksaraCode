package my.aksara.nativeapp

import my.aksara.nativeapp.core.network.awaitBoundedText
import my.aksara.nativeapp.core.network.boundedText
import kotlinx.coroutines.*
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.ResponseBody.Companion.toResponseBody
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.SocketPolicy
import org.junit.Assert.*
import org.junit.Test
import java.io.IOException
import java.util.concurrent.TimeUnit

class BoundedHttpBodyTest {
    @Test fun exactByteLimitAcceptsUnicodeAndRejectsOversize() {
        val text = "A漢"
        text.toResponseBody().use { assertEquals(text,it.boundedText(4)) }
        text.toResponseBody().use {
            assertThrows(IOException::class.java) { it.boundedText(3) }
        }
    }
    @Test fun chunkedBodyCannotBypassLimit() = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setChunkedBody("a".repeat(1025),32))
            server.start()
            val client=OkHttpClient()
            val error=runCatching {
                client.newCall(Request.Builder().url(server.url("/")).build()).awaitBoundedText(1024)
            }.exceptionOrNull()
            assertTrue(error is IOException)
            assertEquals(1,server.requestCount)
        }
    }
    @Test fun cancellationClosesPendingBodyCall() = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.NO_RESPONSE))
            server.start()
            val client=OkHttpClient.Builder().callTimeout(10,TimeUnit.SECONDS).build()
            val call=client.newCall(Request.Builder().url(server.url("/")).build())
            val task=launch { call.awaitBoundedText(1024) }
            yield()
            withContext(Dispatchers.IO) { assertNotNull(server.takeRequest(3,TimeUnit.SECONDS)) }
            task.cancelAndJoin()
            assertTrue(call.isCanceled())
        }
    }
}
