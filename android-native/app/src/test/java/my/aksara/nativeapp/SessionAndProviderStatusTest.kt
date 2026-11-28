package my.aksara.nativeapp

import my.aksara.nativeapp.core.storage.Message
import my.aksara.nativeapp.feature.chat.ProviderConnectionStatus
import my.aksara.nativeapp.feature.chat.groupSessions
import org.junit.Assert.*
import org.junit.Test

class SessionAndProviderStatusTest {
    private val ids = ProviderConnectionStatus.expected
    @Test fun providerEvidenceDistinguishesQuotaConfigurationAndAvailability() {
        assertEquals("rate limited", ProviderConnectionStatus.state("offline",429,"quota"))
        assertEquals("rate limited", ProviderConnectionStatus.state("offline",402,"free_quota_exhausted"))
        assertEquals("auth error", ProviderConnectionStatus.state("offline",403,"authorization_or_access"))
        assertEquals("misconfigured", ProviderConnectionStatus.state("off",0,"missing_or_invalid_token"))
        assertEquals("unavailable", ProviderConnectionStatus.state("offline",503))
        assertEquals("ready", ProviderConnectionStatus.state("ready"))
        assertEquals("rate limited", ProviderConnectionStatus.state("online",429,"quota"))
        assertEquals("degraded", ProviderConnectionStatus.state("online",503))
        assertEquals("online", ProviderConnectionStatus.state("online",200))
        assertEquals("Rate Limited",ProviderConnectionStatus.label(ids.map { it to "rate limited" }))
        assertEquals("Misconfigured",ProviderConnectionStatus.label(ids.map { it to "misconfigured" }))
        assertEquals("Degraded",ProviderConnectionStatus.label(ids.mapIndexed { i,id ->
            id to if(i==0) "rate limited" else "online" }))
    }
    @Test fun inconclusiveProbeDoesNotInventHttpOrDeclareProviderOffline() {
        assertEquals("timeout",ProviderConnectionStatus.state("timeout",0,"probe_timeout"))
        assertEquals("unverified",ProviderConnectionStatus.state("unverified",0,"probe_not_attempted"))
        assertEquals("cooldown",ProviderConnectionStatus.state("offline",0,"cooldown"))
        assertEquals("rate limited",ProviderConnectionStatus.state("offline",429,"probe_rate_limit"))
        assertEquals("Unverified",ProviderConnectionStatus.label(ids.mapIndexed{i,id->id to if(i==3)"timeout" else "online"}))
    }
    @Test fun readyIsNotARealOutageOrFakeConnection() {
        assertEquals("Connected",ProviderConnectionStatus.label(ids.map { it to "online" }))
        assertEquals("Ready",ProviderConnectionStatus.label(ids.mapIndexed { i,id -> id to if(i==0)"online" else "ready" }))
        assertEquals("Degraded",ProviderConnectionStatus.label(ids.mapIndexed { i,id -> id to if(i==2)"offline" else "online" }))
        assertEquals("Offline",ProviderConnectionStatus.label(ids.map { it to "off" }))
        assertEquals("Unverified",ProviderConnectionStatus.label(emptyList()))
        assertEquals("Backend unreachable",ProviderConnectionStatus.label(listOf("backend" to "Backend unreachable")))
        assertEquals("Status unavailable",ProviderConnectionStatus.label(listOf("backend" to "Backend error: 429")))
    }
    @Test fun onlyNewestHealthRefreshCanPublish() {
        val gate = my.aksara.nativeapp.feature.chat.LatestRefreshGate()
        val initial = gate.begin()
        assertTrue(gate.isCurrent(initial))
        val refreshed = gate.begin()
        assertFalse("Older health results must not override a newer request",gate.isCurrent(initial))
        assertTrue(gate.isCurrent(refreshed))
        assertFalse(gate.isCurrent(0L))
    }
    @Test fun splitsOnlyAtSavedBoundariesAndKeepsEveryLegacyMessage() {
        val messages=listOf(Message("a","user","Pertama",1), Message("b","assistant","Jawab",2),
            Message("c","user","Kedua",3),Message("d","assistant","Balas",4))
        val legacy=groupSessions(messages,emptyList())
        assertEquals(1,legacy.size)
        assertEquals(messages,legacy.single().messages)
        val sessions=groupSessions(messages,listOf("a","c"))
        assertEquals(listOf("a","c"),sessions.map { it.startId })
        assertEquals(listOf(2,2),sessions.map { it.messages.size })
        assertEquals("Kedua",sessions.last().title)
        assertTrue(groupSessions(emptyList(),listOf("a")).isEmpty())
    }
}
