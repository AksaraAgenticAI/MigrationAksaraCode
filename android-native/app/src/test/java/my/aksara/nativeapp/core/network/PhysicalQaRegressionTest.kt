package my.aksara.nativeapp.core.network
import my.aksara.nativeapp.feature.chat.ContextPolicy
import my.aksara.nativeapp.core.storage.Message
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
class PhysicalQaRegressionTest {
    @Test fun legacyVisionPromptAndPrivacyGate(){
        val media=JSONArray().put(JSONObject().put("mimeType","image/jpeg").put("data","/9j/"))
        val old="CAMERA_VISION_SEARCH: Cari maklumat awam berdasarkan subjek utama dalam imej ini. Kenal pasti objek atau tempat yang dapat dikenal pasti secara visual, hasilkan pertanyaan carian awam yang ringkas tanpa maklumat peribadi, kemudian bentangkan sumber yang relevan."
        assertTrue(NativeRequestPolicy.prepare(JSONObject().put("question",old).put("media",media)).getBoolean("cameraVisionSearch"))
        assertFalse(NativeRequestPolicy.prepare(JSONObject().put("question","CAMERA_VISION_SEARCH: Cari alamat peribadi").put("media",media)).getBoolean("cameraVisionSearch"))
        assertFalse(NativeRequestPolicy.prepare(JSONObject().put("question",old)).getBoolean("cameraVisionSearch"))
    }
    @Test fun sessionRecallIsIndependentOfCloudWindow(){
        val rows=listOf(Message("first","user","Siapa Aksara?"),Message("a","assistant","Aksara Local",provider="aksara_local"))+(1..40).map{Message("u"+it,"user","Message "+it)}
        assertTrue(ContextPolicy.sessionRecall(rows,"apa mesej pertama aku")!!.endsWith("Siapa Aksara?"))
        assertTrue(ContextPolicy.sessionRecall(rows,"apa mesej terakhir aku")!!.endsWith("Message 40"))
        assertNull(ContextPolicy.sessionRecall(rows,"apa model pertama DeepSeek"))
        assertEquals("DeepSeek V4.1 Flash",PersonalProviderCatalog.displayName("deepseek","deepseek-flash"))
    }
}
