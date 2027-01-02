package my.aksara.nativeapp.feature.chat

import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.*
import my.aksara.nativeapp.core.storage.Message
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ChatPipelineBoundaryTest {
    @Test fun streamFlushAndCheckpointKeepIdentityAndNeverLoseDelta() = runTest {
        val state = MutableStateFlow(ChatState(messages=listOf(
            Message("user", "user", "q"), Message("answer","assistant","",incomplete=true))))
        val saved = mutableListOf<Message>()
        var current = true
        val stream = ChatStreamCoordinator(state, "answer", { 20L }, { current }, { saved.add(it) },
            elapsedMs = { testScheduler.currentTime }, resourceDispatcher = StandardTestDispatcher(testScheduler))
        val renderer = stream.startRenderer(this)
        val checkpoint = stream.startCheckpoint(this)
        stream.append("a")
        stream.append("b")
        advanceTimeBy(21)
        assertEquals("ab",state.value.messages.last().text)
        stream.append("c")
        advanceTimeBy(5000)
        assertEquals("abc", saved.last().text)
        assertEquals("answer",saved.last().id)
        assertEquals("q",state.value.messages.first().text)
        current = false
        advanceTimeBy(5000)
        assertTrue(checkpoint.isCompleted)
        renderer.cancelAndJoin()
        stream.append("d")
        stream.flush()
        assertEquals("abcd",state.value.messages.last().text)
        assertEquals(1,saved.size)
    }

    @Test fun providerProbeSupersedesMetadataRefreshAndDeduplicatesActiveProbe() = runTest {
        val state = MutableStateFlow(ChatState())
        val old = CompletableDeferred<JSONObject>()
        val fresh = CompletableDeferred<JSONObject>()
        val calls = mutableListOf<Boolean>()
        val owner = ChatProviderRefreshCoordinator(this,state,{ probe ->
            calls.add(probe)
            if(probe) fresh.await() else old.await()
        }, { testScheduler.currentTime })
        val first = owner.refreshProviders()
        runCurrent()
        assertSame(first,owner.refreshProviders())
        val probe = owner.refreshProviders(true)
        runCurrent()
        assertSame(probe,owner.refreshProviders())
        assertEquals(listOf(false,true),calls)
        assertTrue(first.isCancelled)
        fresh.complete(JSONObject().put("providers",JSONArray().put(JSONObject().put("id","gemini").put("status","online").put("http",200))))
        probe.join()
        assertEquals(listOf("gemini" to "online"),state.value.providers)
        assertFalse(state.value.providerRefreshing)
        assertNotNull(state.value.providerHealth)
    }

    @Test fun namedProbeDoesNotReuseDifferentActiveProbe() = runTest {
        val state=MutableStateFlow(ChatState())
        val calls=mutableListOf<String>()
        val wait=CompletableDeferred<JSONObject>()
        val owner=ChatProviderRefreshCoordinator(this,state,{ wait.await() },{testScheduler.currentTime},fetchTargetHealth={id->
            calls.add(id)
            wait.await()
        })
        val nara=owner.refreshTarget("nararouter")
        runCurrent()
        assertSame(nara,owner.refreshTarget("nararouter"))
        val groq=owner.refreshTarget("groq")
        runCurrent()
        assertTrue(nara.isCancelled)
        assertEquals(listOf("nararouter","groq"),calls)
        wait.complete(JSONObject().put("probeTarget","groq").put("probeStatus","completed").put("providers",JSONArray().put(JSONObject().put("id","groq").put("status","online").put("http",200))))
        groq.join()
        assertEquals("groq",state.value.providerHealth?.probeTarget)
        assertFalse(state.value.providerRefreshing)
    }

    @Test fun failedProviderRefreshClearsStaleEvidence() = runTest {
        val state = MutableStateFlow(ChatState(providers=listOf("gemini" to "online")))
        val owner = ChatProviderRefreshCoordinator(this,state,{ throw java.io.IOException("Backend unreachable") }, { testScheduler.currentTime })
        owner.refreshProviders().join()
        assertEquals(listOf("backend" to "Backend unreachable"),state.value.providers)
        assertNull(state.value.providerHealth)
        assertFalse(state.value.providerRefreshing)
    }

    private class DeviceRows(var status:String="unverified"):DirectProviderStatus{
        val probes=mutableListOf<String>()
        override val ids=setOf("apisfreellm","kilo")
        override fun rows()=ids.map{ProviderHealthDetail(it,it,if(it=="kilo")status else "ready","m",null,null,"",emptyList())}
        override fun capabilities()=ids.map{ProviderCapabilityGroup(it,emptyList())}
        override suspend fun probe(target:String){probes+=target;if(target.isBlank()||target=="kilo")status="online"}
    }
    @Test fun deviceEvidenceReplacesGatewayClaimsAboutDirectProviders() = runTest {
        val state=MutableStateFlow(ChatState());val device=DeviceRows()
        val owner=ChatProviderRefreshCoordinator(this,state,{ JSONObject().put("providers",JSONArray()
            .put(JSONObject().put("id","groq").put("status","ready").put("http",200))
            .put(JSONObject().put("id","apisfreellm").put("status","offline").put("http",503))) },{testScheduler.currentTime},direct=device)
        owner.refreshProviders(true).join()
        assertEquals(listOf(""),device.probes)
        assertEquals(mapOf("groq" to "ready","apisfreellm" to "ready","kilo" to "online"),state.value.providerHealth!!.providers.associate{it.id to it.status})
    }
    /** The phone's own check ends while the gateway's report is still being read: what the check found stays. */
    @Test fun olderReadingOfTheDeviceNeverReplacesItsNewerProbe() = runTest {
        val state=MutableStateFlow(ChatState());val reading=kotlinx.coroutines.CompletableDeferred<Unit>();var status="unverified"
        val device=object:DirectProviderStatus{
            override val ids=setOf("kilo")
            override fun rows():List<ProviderHealthDetail>{
                val before=status
                reading.complete(Unit)
                // A slow reader on another thread leaves the check all the time it needs.
                if(!Thread.currentThread().name.contains("Test worker"))Thread.sleep(150)
                return listOf(ProviderHealthDetail("kilo","kilo",before,"m",null,null,"",emptyList()))
            }
            override fun capabilities()=listOf(ProviderCapabilityGroup("kilo",emptyList()))
            override suspend fun probe(target:String){reading.await();status="online"}
        }
        val owner=ChatProviderRefreshCoordinator(this,state,{ JSONObject().put("providers",JSONArray()
            .put(JSONObject().put("id","groq").put("status","ready").put("http",200))) },{testScheduler.currentTime},direct=device)
        owner.refreshProviders(true).join()
        assertEquals("online",state.value.providerHealth!!.providers.single{it.id=="kilo"}.status)
        assertEquals("online",state.value.providers.toMap()["kilo"])
    }
    @Test fun directProbeNeverAsksTheGatewayAndSurvivesItsOutage() = runTest {
        val state=MutableStateFlow(ChatState());val device=DeviceRows();var gateway=0
        val owner=ChatProviderRefreshCoordinator(this,state,{ gateway++;throw java.io.IOException("Backend unreachable") },{testScheduler.currentTime},
            fetchTargetHealth={gateway++;throw java.io.IOException("Backend unreachable")},direct=device)
        owner.refreshTarget("kilo").join()
        assertEquals(0,gateway);assertEquals(listOf("kilo"),device.probes)
        assertEquals("kilo",state.value.providerHealth?.probeTarget)
        owner.refreshProviders(true).join()
        assertEquals("online",state.value.providerHealth!!.providers.single{it.id=="kilo"}.status)
        assertEquals("backend",state.value.providers.first().first)
    }

    @Test fun idleRendererDoesNotSampleResourcesUntilTextArrives() = runTest {
        val state = MutableStateFlow(ChatState(messages=listOf(
            Message("answer","assistant","",incomplete=true))))
        var samples = 0
        val stream = ChatStreamCoordinator(state, "answer", { samples++; 32L }, { true }, {},
            elapsedMs = { testScheduler.currentTime }, resourceDispatcher = StandardTestDispatcher(testScheduler))
        val renderer = stream.startRenderer(this)
        advanceTimeBy(3000)
        assertEquals(0,samples)
        stream.append("")
        advanceTimeBy(100)
        assertEquals(0,samples)
        stream.append("ab")
        runCurrent()
        stream.append("c")
        advanceTimeBy(33)
        assertEquals("abc",state.value.messages.last().text)
        assertEquals(1,samples)
        advanceTimeBy(3000)
        assertEquals(1,samples)
        stream.append("d")
        runCurrent()
        assertEquals(2,samples)
        stream.append("e")
        stream.flush()
        assertEquals("abcde",state.value.messages.last().text)
        renderer.cancelAndJoin()
        stream.append("f")
        stream.flush()
        assertEquals("abcdef",state.value.messages.last().text)
        assertEquals(2,samples)
    }

    @Test fun burstSamplingIsBoundedWithoutDroppingText() = runTest {
        val state=MutableStateFlow(ChatState(messages=listOf(Message("answer","assistant","",incomplete=true))))
        var samples=0
        val stream=ChatStreamCoordinator(state,"answer",{ samples++; 32L },{ true },{},
            elapsedMs={testScheduler.currentTime},resourceDispatcher=StandardTestDispatcher(testScheduler))
        val renderer=stream.startRenderer(this)
        repeat(50){stream.append("x");advanceTimeBy(33);runCurrent()}
        assertEquals("x".repeat(50),state.value.messages.last().text)
        assertEquals(1,samples)
        advanceTimeBy(400)
        stream.append("y");advanceTimeBy(33);runCurrent()
        assertEquals("x".repeat(50)+"y",state.value.messages.last().text)
        assertEquals(2,samples)
        renderer.cancelAndJoin()
    }
}
