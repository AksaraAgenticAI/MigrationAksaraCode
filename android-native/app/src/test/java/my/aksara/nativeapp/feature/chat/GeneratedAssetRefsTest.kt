package my.aksara.nativeapp.feature.chat

import my.aksara.nativeapp.core.network.NativeActionDirective
import my.aksara.nativeapp.core.network.NativeActionSchema
import my.aksara.nativeapp.core.network.PersonalMediaProposal
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

/** Multimodal continuity: models refer to existing assets only through handles the application issued. */
class GeneratedAssetRefsTest {
    @Test fun handlesAreIssuedNewestFirstForImageAndVideoArtifactsOnly(){
        val kinds=mapOf("m1" to "image","m2" to null,"m3" to "video","m4" to "image")
        val refs=GeneratedAssetRefs.issue(listOf("m1","m2","m3","m4")){kinds[it]}
        assertEquals(listOf("a1" to "m4","a2" to "m3","a3" to "m1"),refs.map{it.handle to it.messageId})
        assertEquals(listOf("image","video","image"),refs.map{it.kind})
        val many=GeneratedAssetRefs.issue((1..20).map{"m$it"}){"image"}
        assertEquals(6,many.size)
        assertEquals("m20",many.first().messageId)
    }
    @Test fun describedHandlesNeverContainIdsOrPaths(){
        val refs=GeneratedAssetRefs.issue(listOf("2f6c1f7e-0000-4000-8000-000000000001")){"image"}
        val wire=GeneratedAssetRefs.describe(refs,"audio").toString()
        assertFalse(wire.contains("2f6c1f7e"))
        assertTrue(wire.contains("\"attachment\"")&&wire.contains("\"a1\""))
    }
    @Test fun proposalsAcceptOnlyIssuedHandleShapes(){
        fun parse(ref:String)=NativeActionDirective.parse(JSONObject().put("action","media.generate").put("prompt","Kekalkan muka, tukar latar").put("kind","edit").put("reference",ref))
        assertEquals("a2",parse("a2")!!.args.getString("reference"))
        assertEquals("attachment",parse("attachment")!!.args.getString("reference"))
        for(bad in listOf("a7","../x","/sdcard/DCIM/x.png","content://media/1","asset:1"))assertNull(bad,parse(bad))
        assertNull(NativeActionDirective.parse(JSONObject("""{"action":"task.run","mode":"pdf","prompt":"x","reference":"a1"}""")))
    }
    @Test fun referenceEnumIsOfferedOnlyWithIssuedAssets(){
        val with=NativeActionSchema.functionSchema("media.generate",listOf("a1" to "image","attachment" to "audio"))
        assertEquals(2,with.getJSONObject("properties").getJSONObject("reference").getJSONArray("enum").length())
        assertFalse(NativeActionSchema.functionSchema("media.generate").getJSONObject("properties").has("reference"))
    }
    @Test fun anEditProposalNeedsAReferenceImageToBecomeACommand(){
        // With the reference resolved the provider contract sees a real image input; without it no command exists.
        val args=JSONObject().put("kind","edit")
        assertTrue(PersonalMediaProposal.from(args,"Night version",true,false).referenceImage)
        assertFalse(PersonalMediaProposal.from(args,"Night version",false,false).referenceImage)
    }
    @Test fun containerIsSniffedNotTrustedFromTheFileName(){
        assertEquals("image/jpeg",GeneratedAssetRefs.sniff(byteArrayOf(0xff.toByte(),0xd8.toByte(),0xff.toByte(),0)))
        assertEquals("image/png",GeneratedAssetRefs.sniff(byteArrayOf(0x89.toByte(),0x50,0x4e,0x47,0x0d,0x0a,0x1a,0x0a)))
        assertNull(GeneratedAssetRefs.sniff("<svg>".toByteArray()))
    }
}
