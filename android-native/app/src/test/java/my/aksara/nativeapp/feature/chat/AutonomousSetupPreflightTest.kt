package my.aksara.nativeapp.feature.chat

import org.junit.Assert.*
import org.junit.Test

class AutonomousSetupPreflightTest {
    private fun warning(command:String,linux:Boolean=false,hermes:Boolean=false,opencode:Boolean=false,python:Boolean=false,ffmpeg:Boolean=false)=
        AutonomousRuntimeCatalog.setupWarning(AutonomousCore.parse(command),linux,hermes,opencode,python,ffmpeg)

    @Test fun benchmarkRequiresFullSetupByProductPolicy(){
        val missing=warning("/agent benchmark providers")
        assertNotNull(missing)
        assertTrue(missing!!.contains("Kali Linux"))
        assertTrue(missing.contains("Launch Hermes"))
        assertTrue(missing.contains("Launch OpenCode"))
        assertNotNull(warning("/agent benchmark providers",linux=true,hermes=true))
        assertNull(warning("/agent benchmark providers",linux=true,hermes=true,opencode=true))
    }
    @Test fun nativeDocumentsAreNotBlockedByMissingLinux(){
        assertNull(warning("/agent docx: sistem solar"))
        assertNull(warning("/agent pdf: sistem solar"))
    }
    @Test fun agentSetupFollowsActualRoute(){
        assertNotNull(warning("/agent run project: bina kalkulator",linux=true))
        assertNull(warning("/agent run project: bina kalkulator",linux=true,opencode=true))
        assertNotNull(warning("/agent run team: bina kalkulator",linux=true,opencode=true))
        assertNull(warning("/agent run team: bina kalkulator",linux=true,hermes=true,opencode=true))
        assertNotNull(warning("/agent run python: print(2)",linux=true))
        assertNull(warning("/agent run python: print(2)",linux=true,python=true))
        assertNotNull(warning("/agent buat video animasi neuron 10 saat",linux=true))
        assertNull(warning("/agent buat video animasi neuron 10 saat",linux=true,ffmpeg=true))
    }
    @Test fun benchmarkStatusDoesNotTreatMissingProvidersAsSuccess(){
        assertEquals("Tidak tersedia",AutonomousRuntimeCatalog.BenchmarkReport("",0,0,10).status)
        assertEquals("Hasil separa",AutonomousRuntimeCatalog.BenchmarkReport("",0,2,8).status)
        assertEquals("Hasil separa",AutonomousRuntimeCatalog.BenchmarkReport("",8,0,2).status)
        assertEquals("Selesai",AutonomousRuntimeCatalog.BenchmarkReport("",10,0,0).status)
    }
}
