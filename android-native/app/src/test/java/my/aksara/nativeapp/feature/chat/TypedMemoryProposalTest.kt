package my.aksara.nativeapp.feature.chat

import my.aksara.nativeapp.core.network.NativeActionSchema
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Natural memory requests are understood by the reasoning model; the application applies only grounded edits. */
class TypedMemoryProposalTest {
    private val notes="[Pengetahuan pengguna] editor => Helix\n[Pengetahuan pengguna] Projek utama => Cedar"
    private fun args(vararg kv:Pair<String,String>)=NativeActionSchema.args("memory.manage",JSONObject().also{o->kv.forEach{(k,v)->o.put(k,v)}})

    @Test fun naturalForgetRequestWithoutCommandWordsDeletesTheFact() {
        val question="eh lupakan je pasal editor aku tu"
        assertFalse("no command phrase is needed",AksaraMemoryProfile.isManagementRequest(question))
        val next=AksaraMemoryProfile.applyTypedProposal(notes,question,args("op" to "delete","target" to "editor")!!)!!
        assertEquals("[Pengetahuan pengguna] Projek utama => Cedar",next)
        assertFalse("a deleted fact does not reappear",next.contains("Helix"))
    }

    @Test fun naturalCorrectionReplacesOnlyTheNamedItem() {
        val question="sebenarnya editor aku sekarang Zed, bukan Helix"
        val next=AksaraMemoryProfile.applyTypedProposal(notes,question,args("op" to "replace","target" to "editor","value" to "Zed")!!)!!
        assertTrue(next.contains("editor => Zed"))
        assertTrue(next.contains("Projek utama => Cedar"))
    }

    @Test fun naturalSaveAddsAGroundedFact() {
        val question="ingat ya, instrumen kegemaran aku piano"
        val next=AksaraMemoryProfile.applyTypedProposal(notes,question,args("op" to "add","topic" to "instrumen kegemaran","value" to "piano","kind" to "fact")!!)!!
        assertTrue(next.contains("instrumen kegemaran => piano"))
    }

    @Test fun inventedOrAmbiguousProposalsChangeNothing() {
        val question="lupakan editor aku"
        assertNull("value not in the owner's words",AksaraMemoryProfile.applyTypedProposal(notes,"tukar editor aku",args("op" to "replace","target" to "editor","value" to "Emacs")!!))
        assertNull("target not in the owner's words",AksaraMemoryProfile.applyTypedProposal(notes,question,args("op" to "delete","target" to "Projek utama")!!))
        assertNull("ambiguous target",AksaraMemoryProfile.applyTypedProposal(notes+"\n[Pilihan pengguna] editor => Nano",question,args("op" to "delete","target" to "editor")!!))
        assertNull("blocked private content never enters memory",AksaraMemoryProfile.applyTypedProposal(notes,"ingat kata laluan aku hunter2",
            args("op" to "add","topic" to "kata laluan","value" to "hunter2","kind" to "fact")!!))
    }

    @Test fun proposalGrammarIsClosed() {
        assertNotNull(args("op" to "delete","target" to "editor"))
        assertNull("delete needs a target",args("op" to "delete"))
        assertNull("replace needs a value",args("op" to "replace","target" to "editor"))
        assertNull("unknown op",args("op" to "wipe_all"))
        assertNull("unknown field",NativeActionSchema.args("memory.manage",JSONObject().put("op","delete").put("target","editor").put("index",0)))
        assertTrue(NativeActionSchema.validPrompt("memory.manage",""))
        assertFalse(NativeActionSchema.validPrompt("memory.manage","delete everything"))
        val offered=SemanticNativeActions.allowedHandoffActions("lupakan editor aku",SemanticNativeActions.Offer(memory=true))
        assertTrue("memory.manage" in offered)
        assertFalse("memory.manage" in SemanticNativeActions.allowedHandoffActions("lupakan editor aku",SemanticNativeActions.Offer()))
    }
}
