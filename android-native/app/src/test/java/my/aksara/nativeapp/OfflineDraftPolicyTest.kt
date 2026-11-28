package my.aksara.nativeapp

import my.aksara.nativeapp.core.storage.OfflineDraftPolicy
import my.aksara.nativeapp.core.storage.PendingDraft
import org.junit.Assert.*
import org.junit.Test

class OfflineDraftPolicyTest {
    @Test fun retryNeverHappensWithoutExplicitUserAction() {
        val one=OfflineDraftPolicy.add(emptyList(),"Sambung apabila online",40)
        assertEquals(1,one.size)
        assertEquals("Sambung apabila online",one[0].text)
        assertEquals(40,one[0].savedAt)
        assertEquals(one,one.toList())
        assertEquals(emptyList<PendingDraft>(),OfflineDraftPolicy.remove(one,one[0].id))
    }
    @Test fun unicodeAndEscapedDraftsFitTheSameSaveAndReadLimit() {
        val texts=listOf("漢".repeat(2400),"😀".repeat(1200),"\u0001".repeat(2400))
        for(value in texts){
            val rows=org.json.JSONArray()
            repeat(OfflineDraftPolicy.MAX_COUNT){i->
                rows.put(org.json.JSONObject().put("id","draft-"+i).put("text",value).put("savedAt",i))
            }
            val bytes=rows.toString().toByteArray(Charsets.UTF_8)
            assertTrue(bytes.size<=OfflineDraftPolicy.MAX_BYTES)
            assertEquals(value,org.json.JSONArray(String(bytes,Charsets.UTF_8)).getJSONObject(0).getString("text"))
        }
    }
    @Test fun deduplicatesAndBoundsWithoutSendingAttachments() {
        var queue=emptyList<PendingDraft>()
        repeat(26){queue=OfflineDraftPolicy.add(queue,"Mesej "+it,it.toLong())}
        assertEquals(20,queue.size)
        queue=OfflineDraftPolicy.add(queue,"Mesej 25")
        assertEquals(20,queue.size)
        assertThrows(IllegalArgumentException::class.java) {
            OfflineDraftPolicy.add(queue,"Analisis video\n\n[Lampiran: video.mp4]")
        }
        assertThrows(IllegalArgumentException::class.java) {
            OfflineDraftPolicy.add(queue,"a".repeat(2401))
        }
    }
}
