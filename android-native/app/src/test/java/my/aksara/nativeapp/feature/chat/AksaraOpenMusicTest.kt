package my.aksara.nativeapp.feature.chat
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
class AksaraOpenMusicTest {
    private fun mixter(license:String="https://creativecommons.org/licenses/by/4.0/",stream:String="https://ccmixter.org/content/example/track.mp3")=JSONObject()
        .put("upload_id","42").put("upload_name","Example song").put("user_real_name","Example artist")
        .put("license_url",license).put("file_page_url","https://ccmixter.org/files/example/42")
        .put("files",JSONArray().put(JSONObject().put("file_name","track.mp3").put("download_url",stream)))
    @Test fun acceptsLicensedMixterTrack(){
        val t=requireNotNull(AksaraOpenMusic.parseMixter(mixter()))
        assertEquals(AksaraStreamProvider.CCMIXTER,t.provider)
        assertEquals("Example song",t.title)
        assertEquals(1,AksaraOpenMusic.unique(listOf(t,t)).size)
    }
    @Test fun rejectsUnsupportedLicenseAndHost(){
        assertNull(AksaraOpenMusic.parseMixter(mixter(license="https://creativecommons.org/licenses/by-nc/4.0/")))
        assertNull(AksaraOpenMusic.parseMixter(mixter(stream="https://ccmixter.org.example.com/track.mp3")))
    }
}
