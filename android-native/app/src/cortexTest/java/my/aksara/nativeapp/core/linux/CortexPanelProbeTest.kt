package my.aksara.nativeapp.core.linux

import org.junit.Assert.*
import org.junit.Test

class CortexPanelProbeTest {
    @Test fun dpkgFormatAndArgvAreLiteral() {
        assertEquals("-f=\u0024{Package}\t\u0024{db:Status-Abbrev}\t\u0024{Version}\n", CortexPanelProbe.PACKAGE_FORMAT)
        val args = CortexPanelProbe.packageQuery()
        assertEquals(listOf("dpkg-query", "-W", CortexPanelProbe.PACKAGE_FORMAT), args.take(3))
        assertTrue(args.contains("dnsutils"))
        assertTrue(args.contains("bind9-dnsutils"))
        assertEquals(args.size, args.distinct().size)
    }
    @Test fun aHeldPackageIsInstalledAndARemovedOneIsNot() {
        assertEquals(mapOf("git" to "1","nodejs" to "2"),CortexPanelProbe.installedPackages(listOf("git\tii \t1","nodejs\thi \t2","npm\trc \t3","gh\tun \t","noise")))
    }
    @Test fun installedProviderSatisfiesDnsutils() {
        assertEquals("1.2", CortexPanelProbe.packageAliases(mapOf("bind9-dnsutils" to "1.2"))["dnsutils"])
        assertEquals("2.0", CortexPanelProbe.packageAliases(mapOf("dnsutils" to "2.0", "bind9-dnsutils" to "1.2"))["dnsutils"])
        assertFalse(CortexPanelProbe.packageAliases(mapOf("git" to "1")).containsKey("dnsutils"))
        assertEquals("1", CortexPanelProbe.packageAliases(mapOf("git" to "1"))["git"])
    }
}
