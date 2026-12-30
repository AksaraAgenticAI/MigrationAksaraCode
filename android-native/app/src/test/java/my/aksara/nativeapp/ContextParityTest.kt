package my.aksara.nativeapp

import my.aksara.nativeapp.core.storage.Message
import my.aksara.nativeapp.core.storage.ThoughtEntry
import my.aksara.nativeapp.feature.chat.ContextPolicy
import org.junit.Assert.*
import org.junit.Test

class ContextParityTest {
    @Test fun removingNonDisplayedSummaryOwnerClearsOnlyItsDerivedContext() {
        val saved=my.aksara.nativeapp.core.storage.SavedConversationContext(sessionFirstId="session-A",summary="A summary",summarizedThrough=5,thoughtLedger=listOf(ThoughtEntry("A idea","premis")),memoryNotes="owner note")
        val unrelated=saved.withoutRemovedSession(setOf("session-B"))
        assertEquals(saved,unrelated)
        val cleared=saved.withoutRemovedSession(setOf("session-A","answer-A"))
        assertEquals("",cleared.sessionFirstId);assertEquals("",cleared.summary);assertEquals(0,cleared.summarizedThrough);assertTrue(cleared.thoughtLedger.isEmpty())
        assertEquals(saved.memoryNotes,cleared.memoryNotes);assertEquals(saved.learning,cleared.learning);assertEquals(saved.memoryEnabled,cleared.memoryEnabled)
    }
    @Test fun ownerMemoryDefaultOnPreservesExplicitOptOut() {
        val defaults=my.aksara.nativeapp.core.storage.NativeMemoryDefaults
        assertTrue(my.aksara.nativeapp.core.storage.SavedConversationContext().memoryEnabled)
        assertTrue(defaults.enabled(org.json.JSONObject()))
        assertTrue(defaults.enabled(org.json.JSONObject().put("memoryEnabled",true)))
        assertFalse(defaults.enabled(org.json.JSONObject().put("memoryEnabled",false)))
    }
    @Test fun thoughtLedgerDeduplicatesAndKeepsOnlyRecentSessionIdeas() {
        val old=(1..12).map { ThoughtEntry("Idea $it","premis") }
        val merged=ContextPolicy.mergeThoughtLedger(old,listOf(ThoughtEntry("idea 12","premis"),ThoughtEntry("Baharu","kesimpulan")))
        assertEquals(12,merged.size)
        assertEquals("Idea 2",merged.first().idea)
        assertEquals("Baharu",merged.last().idea)
    }
    private fun row(id:String,role:String,content:String)=Message(id,role,content)
    @Test fun selectsOlderCorrectionForFollowUp() {
        val history=listOf(row("1","user","Keputusan akhir: jangan ubah rekaan voice Aksara, kekalkan suara ILMU voice_1."))
            .plus((2..23).map { row(it.toString(),if(it%2==0)"assistant" else "user","Sembang umum yang lain nombor "+it) })
        val selected=ContextPolicy.selectHistory(history,"Sambung yang tadi tentang voice")
        assertTrue(selected.any { it.id=="1" })
        assertTrue(selected.size<=24)
    }
    @Test fun olderAssistantAnswerKeepsItsInitiatingQuestion() {
        val history=listOf(row("question","user","Terangkan kalibrasi mikrofon Bluetooth."),
            row("answer","assistant","Kalibrasi mikrofon Bluetooth melibatkan AudioRecord dan route sebenar.")) +
            (1..19).map { row("other$it",if(it%2==0)"assistant" else "user",
                "Sembang mengenai topik lain "+it) }
        val selected=ContextPolicy.selectHistory(history,"Sambung kalibrasi Bluetooth tadi")
        assertTrue(selected.any { it.id=="answer" })
        assertTrue(selected.any { it.id=="question" })
    }
    @Test fun olderNumberedOptionSurvivesAnEllipticalFollowUp() {
        val old=row("options","assistant","1) Audio Bluetooth.\n2) Kesinambungan Voice.\n3) Studio.")
        val rest=(1..19).map { row("other$it",if(it%2==0)"assistant" else "user",
            "Perbualan yang tidak menyebut pilihan itu nombor $it") }
        val selected=ContextPolicy.selectHistory(listOf(old)+rest,"Buat pilihan kedua dulu")
        assertTrue("Older option was lost",selected.any { it.id=="options" })
        assertTrue(selected.size<=24)
    }
    @Test fun summarizesOnlyWhenEnoughUncompactedMessages() {
        assertNull(ContextPolicy.summaryWindow(19,0))
        assertEquals(0..7,ContextPolicy.summaryWindow(20,0))
        assertNull(ContextPolicy.summaryWindow(26,18))
        assertEquals(18..25,ContextPolicy.summaryWindow(38,18))
    }
    @Test fun preservesTheRecentUserUrlForAWebFollowUp() {
        val history=listOf(row("url","user","Ini rujukan https://example.org/page")) +
            (1..12).map { row("$it",if(it%2==0)"assistant" else "user","Perbualan lain nombor $it") }
        assertTrue(ContextPolicy.selectHistory(history,"Buka link tadi").any { it.id=="url" })
        assertFalse(ContextPolicy.selectHistory(history,"Jangan buka link tadi").any { it.id=="url" })
        assertFalse(ContextPolicy.selectHistory(history,"Terangkan perkara lain").any { it.id=="url" })
    }
    @Test fun memorySelectionRemainsEmptyWhenNoSavedNotes() {
        assertEquals("",ContextPolicy.selectMemory("","apa itu"))
        val long=(1..100).joinToString("\n") { if(it==50)"Kekalkan Bahasa Melayu Malaysia santai." else "Nota topik tertentu "+it }
        assertTrue(ContextPolicy.selectMemory(long,"Bahasa Melayu").contains("Kekalkan Bahasa"))
    }
}
