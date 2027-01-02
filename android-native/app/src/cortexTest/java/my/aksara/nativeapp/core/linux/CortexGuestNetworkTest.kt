package my.aksara.nativeapp.core.linux

import java.io.File
import java.nio.file.Files
import org.cortex.terminal.runtime.BootstrapManager
import org.junit.Assert.*
import org.junit.Test

class CortexGuestNetworkTest {
    private val folder=Files.createTempDirectory("cortex-dns").toFile()
    private fun file(text:String)=File(folder,"resolv.conf").apply{writeText(text)}

    @Test fun whatTheRuntimeWroteIsKeptUpToDate(){
        assertTrue(CortexGuestNetwork.ours(File(folder,"absent")))
        assertTrue(CortexGuestNetwork.ours(file(BootstrapManager.resolvConfFor(listOf("192.168.1.1","fe80::1%wlan0")))))
        assertTrue(CortexGuestNetwork.ours(file(BootstrapManager.resolvConfFor(emptyList()))))
    }
    @Test fun whatTheUserWroteIsLeftAlone(){
        for(text in listOf("","nameserver 9.9.9.9\n","search lan\nnameserver 10.0.0.1\noptions timeout:1 attempts:2\n","# mine\n"+BootstrapManager.resolvConfFor(listOf("10.0.0.1"))))
            assertFalse(text,CortexGuestNetwork.ours(file(text)))
        val link=File(folder,"link").toPath();Files.createSymbolicLink(link,file(BootstrapManager.resolvConfFor(emptyList())).toPath())
        assertFalse(CortexGuestNetwork.ours(link.toFile()))
    }
}
