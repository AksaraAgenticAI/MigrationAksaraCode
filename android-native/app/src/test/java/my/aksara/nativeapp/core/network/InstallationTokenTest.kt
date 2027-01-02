package my.aksara.nativeapp.core.network

import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import my.aksara.nativeapp.core.network.DeviceRegistrationFixture.Gateway
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

/** The first question after installation, and every way registration can go wrong, as the transport sees it. */
class InstallationTokenTest {
    private val server = MockWebServer(); private val gateway = Gateway(); private val asked = mutableListOf<RecordedRequest>()
    private var registrationDelayMs = 0L; private var offline = false
    private val client by lazy { OkHttpClient.Builder().addInterceptor(InstallationToken.interceptor).build() }
    @Before fun start() {
        server.dispatcher = object : Dispatcher() {
            // The gateway enforces: only a proven request is answered.
            override fun dispatch(request: RecordedRequest): MockResponse {
                synchronized(asked) { asked += request }
                val token = request.getHeader(InstallationToken.HEADER).orEmpty(); val proof = request.getHeader(DeviceProof.HEADER).orEmpty().split(".")
                val proven = proof.size == 5 && gateway.states[token.split(".").getOrNull(1)] == "active" &&
                    DeviceRegistrationFixture.verified(proof[1], DeviceProof.requestStatement(request.method!!, request.path!!, token, proof[2].toLong(), proof[3], request.body.clone().readByteArray()), proof[4])
                return MockResponse().setResponseCode(if (proven) 200 else 401)
            }
        }
        server.start(); install()
    }
    private fun install() {
        val prefs = DeviceRegistrationFixture.preferences(mutableMapOf()); val began = System.nanoTime()
        InstallationToken.install(prefs, DeviceRegistration(prefs, DeviceRegistrationFixture.Keys(), { (System.nanoTime() - began) / 1_000_000_000 }) {
            Thread.sleep(registrationDelayMs); if (offline) null else gateway.answer(it)
        }, setOf(server.hostName))
    }
    @After fun stop() {
        val prefs = DeviceRegistrationFixture.preferences(mutableMapOf())
        InstallationToken.install(prefs, DeviceRegistration(prefs, DeviceRegistrationFixture.Keys(), { 0 }) { null }); server.shutdown()
    }
    private fun ask(): Pair<Int, Long> {
        val started = System.nanoTime()
        val code = client.newCall(Request.Builder().url(server.url("/api/question")).post("{\"q\":1}".toRequestBody()).build()).execute().use { it.code }
        return code to (System.nanoTime() - started) / 1_000_000
    }
    @Test fun theFirstQuestionAfterInstallationIsAnsweredWithoutAFailedAttempt() {
        registrationDelayMs = 150; val (code, ms) = ask()
        assertEquals(200, code); assertEquals(1, asked.size); assertTrue("$ms ms", ms < 1_500)
        println("first question: $ms ms with two registration steps of 150 ms; the next: ${ask().second} ms")
    }
    @Test fun aSlowRegistrationHoldsTheQuestionForAShortTimeOnlyAndThenCompletesIt() {
        registrationDelayMs = 1_000; val (code, ms) = ask()
        assertEquals(200, code); assertEquals(2, asked.size); assertTrue("$ms ms", ms in 1_500..4_000)
    }
    @Test fun withoutRegistrationTheQuestionGoesToTheOtherRoutesSoon() {
        offline = true; val (code, ms) = ask()
        // 401 is an answer that the engine takes to the public endpoints: PublicInferenceEngineTest.
        assertEquals(401, code); assertTrue("$ms ms", ms < 1_500); assertNull(asked.single().getHeader(InstallationToken.HEADER))
    }
    @Test fun aKeyTheGatewayForgotOrAnAccessItRefusesIsReplacedInsideTheQuestion() {
        assertEquals(200, ask().first); gateway.states.clear()
        assertEquals(200, ask().first); assertEquals(1, gateway.states.size)
    }
    @Test fun manyFirstQuestionsShareOneRegistration() {
        registrationDelayMs = 100; val ready = CountDownLatch(8); val codes = java.util.Collections.synchronizedList(mutableListOf<Int>())
        repeat(8) { Thread { codes += ask().first; ready.countDown() }.start() }
        assertTrue(ready.await(10, TimeUnit.SECONDS)); assertEquals(List(8) { 200 }, codes.toList()); assertEquals(1, gateway.states.size)
    }
    @Test fun noOtherServerGetsTheTokenOrAProof() {
        assertEquals(200, ask().first)
        val token = InstallationToken.current()!!
        val other = Request.Builder().url("https://example.invalid/").header(InstallationToken.HEADER, token).build()
        assertNull(InstallationToken.proven(other).header(DeviceProof.HEADER))
    }
}
