package my.aksara.nativeapp.feature.chat

import org.junit.Assert.*
import org.junit.Test

class AutonomousSetupPreflightTest {
    private fun warning(mode:String,goal:String,linux:Boolean=false,opencode:Boolean=false,ffmpeg:Boolean=false)=
        AutonomousRuntimeCatalog.setupWarning(AutonomousCore.typed(mode,goal),linux,opencode,ffmpeg)

    @Test fun nativeDocumentsAreNotBlockedByMissingLinux(){
        assertNull(warning("docx","sistem solar"))
        assertNull(warning("pdf","sistem solar"))
    }
    @Test fun setupFollowsActualRoute(){
        val project=AutonomousCore.semanticPlan("""{"kind":"EXECUTION"}""","bina kalkulator")
        assertNotNull(AutonomousRuntimeCatalog.setupWarning(project,true,false,false))
        assertNull(AutonomousRuntimeCatalog.setupWarning(project,true,true,false))
        assertNotNull(warning("video","animasi neuron 10 saat",linux=true))
        assertNull(warning("video","animasi neuron 10 saat",linux=true,ffmpeg=true))
        assertNotNull(warning("video","wanita bergaun ayu 10 saat",linux=true,ffmpeg=true))
    }
}
