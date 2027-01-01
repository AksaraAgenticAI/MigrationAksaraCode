package my.aksara.nativeapp.feature.voice

import my.aksara.nativeapp.core.network.NativeActionDirective
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class VoiceDeviceActionsTest {
    private fun d(json:String)=NativeActionDirective.parse(JSONObject(json))!!
    @Test fun playersAreOfferedOnlyWhenTheyCanAnswer(){
        assertEquals(listOf("explore.open","explore.save"),VoiceDeviceActions.offered(player=false,songs=false))
        assertEquals(setOf("explore.open","explore.save","media.control","media.play"),VoiceDeviceActions.offered(player=true,songs=true).toSet())
        assertFalse("Reading an app stays in Chat","explore.read" in VoiceDeviceActions.offered(player=true,songs=true))
    }
    @Test fun theAnswerAnnouncesAndNeverClaimsThatItIsDone(){
        val open=d("""{"action":"explore.open","module":"streaming","prompt":"lagu raya"}""")
        assertEquals("Baik, saya buka Stream.",VoiceDeviceActions.announcement(open,"ms"))
        assertEquals("Opening Stream.",VoiceDeviceActions.announcement(open,"en"))
        val save=VoiceDeviceActions.announcement(d("""{"action":"explore.save","module":"literature","title":"Hujan","prompt":"Hujan turun"}"""),"ms")!!
        assertTrue(save.contains("Tekan Simpan"));assertFalse(save.contains("disimpan",true))
        assertNotNull(VoiceDeviceActions.announcement(d("""{"action":"media.play","prompt":"Cindai"}"""),"ms"))
    }
    @Test fun pauseAndWhatIsPlayingAreAnsweredAtOnce(){
        for(word in listOf("pause","now")){
            val action=d("""{"action":"media.control","prompt":"$word"}""")
            assertTrue(VoiceDeviceActions.immediate(action));assertNull(VoiceDeviceActions.announcement(action,"ms"))
        }
        val next=d("""{"action":"media.control","prompt":"next"}""")
        assertFalse(VoiceDeviceActions.immediate(next));assertNotNull(VoiceDeviceActions.announcement(next,"ms"))
        assertNull(VoiceDeviceActions.announcement(d("""{"action":"live.weather","prompt":"Ipoh","when":"today"}"""),"ms"))
    }
}
