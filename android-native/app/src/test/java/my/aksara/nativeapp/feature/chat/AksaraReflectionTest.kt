package my.aksara.nativeapp.feature.chat

import my.aksara.nativeapp.core.network.ChatEvent
import my.aksara.nativeapp.core.storage.SavedConversationContext
import org.junit.Assert.*
import org.junit.Test

class AksaraReflectionTest {
    @Test fun defaultOnAndDisabledNoLearning(){
        assertTrue(SavedConversationContext().memoryEnabled)
        val off=SavedConversationContext(memoryEnabled=false)
        assertEquals(off,AksaraReflection.record(off,AksaraReflection.Audit("audit","Kotlin => semak hasil")))
        assertNull(AksaraReflection.command("lulus kemahiran: 1",off)?.updated)
    }
    @Test fun draftsQuarantinedAndApprovalPersists(){
        val original=SavedConversationContext()
        val draft=AksaraReflection.record(original,AksaraReflection.Audit("audit","Kotlin => semak hasil"))
        assertEquals("",draft.memoryNotes)
        assertEquals(1,AksaraReflection.record(draft,AksaraReflection.Audit("audit","Kotlin => semak hasil")).adaptiveDrafts.size)
        val approved=AksaraReflection.command("lulus kemahiran: 1",draft)!!.updated!!
        assertTrue(approved.adaptiveDrafts.isEmpty())
        assertTrue(ContextPolicy.selectMemory(approved.memoryNotes,"Kotlin").contains("semak hasil"))
        assertFalse(ContextPolicy.selectMemory(approved.memoryNotes,"cuaca").contains("semak hasil"))
    }
    @Test fun draftDeduplicationUsesNormalizedTopicNotFullWording(){
        val original=SavedConversationContext()
        val first=AksaraReflection.record(original,AksaraReflection.Audit("first","Kotlin debugging => semak hasil"))
        val second=AksaraReflection.record(first,AksaraReflection.Audit("second"," kotlin   debugging => jalankan ujian regresi"))
        assertEquals(1,second.adaptiveDrafts.size)
        assertEquals("Kotlin debugging => semak hasil",second.adaptiveDrafts.single())
    }
    @Test fun auditNeverTreatsLinksAsProof(){
        val event=ChatEvent.Done("Jawapan","gemini",listOf("Sumber" to "https://example.com"),evidenceLevel="links_only")
        val audit=AksaraReflection.audit("kajian",event)
        assertNotNull(audit.draft)
        assertFalse(AksaraReflection.eligible("cara semak sumber",event))
    }
}
