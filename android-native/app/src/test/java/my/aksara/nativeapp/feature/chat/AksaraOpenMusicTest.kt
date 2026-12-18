package my.aksara.nativeapp.feature.chat

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class AksaraOpenMusicTest {
    // Synthetic parser fixtures only, never a claimed live track.
    private fun page(license:String="CC BY 4.0",mime:String="audio/ogg",url:String="https://upload.wikimedia.org/example.ogg",artist:String="Example artist"):JSONObject {
        val metadata=JSONObject().put("LicenseShortName",JSONObject().put("value",license))
            .put("LicenseUrl",JSONObject().put("value","https://creativecommons.org/licenses/by/4.0/"))
            .put("Artist",JSONObject().put("value",artist))
            .put("ObjectName",JSONObject().put("value","Example recording"))
        return JSONObject().put("pageid",42).put("title","File:Example.ogg")
            .put("imageinfo",JSONArray().put(JSONObject().put("mime",mime).put("url",url)
                .put("descriptionurl","https://commons.wikimedia.org/wiki/File:Example.ogg").put("extmetadata",metadata)))
    }
    @Test fun acceptsOpenRecordingAndAttribution(){
        val track=requireNotNull(AksaraOpenMusic.parseTrack(page()))
        assertEquals("Example recording",track.title)
        assertEquals(AksaraStreamProvider.COMMONS,track.provider)
        assertEquals("CC BY 4.0",track.attribution)
        assertNotNull(track.sourceUrl)
    }
    @Test fun rejectsUnknownLicenseNonAudioAndUntrustedHosts(){
        assertNull(AksaraOpenMusic.parseTrack(page(license="All rights reserved")))
        assertNull(AksaraOpenMusic.parseTrack(page(license="CC BY-NC 4.0")))
        assertNull(AksaraOpenMusic.parseTrack(page(mime="video/webm")))
        assertNull(AksaraOpenMusic.parseTrack(page(url="https://upload.wikimedia.org.example.com/test.ogg")))
        assertNull(AksaraOpenMusic.parseTrack(page(artist="")))
    }
}
