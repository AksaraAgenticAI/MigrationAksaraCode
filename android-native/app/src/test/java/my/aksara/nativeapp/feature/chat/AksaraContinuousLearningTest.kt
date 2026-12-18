package my.aksara.nativeapp.feature.chat

import my.aksara.nativeapp.core.storage.*
import org.junit.Assert.*
import org.junit.Test

class AksaraContinuousLearningTest {
    @Test fun revisionsPreserveProvenanceButForgetRemovesPriorReferences(){
        val a=AksaraContinuousLearning.stampFactChanges(SavedConversationContext(summary="unrelated"),
            "[Pengetahuan pengguna] Projek utama => Cedar",10,"u1")
        assertEquals("unrelated",a.summary)
        val b=AksaraContinuousLearning.stampFactChanges(a,"[Pengetahuan pengguna] Projek utama => Orchid",20,"u2","reported_change")
        val stamp=b.learning.factStamps.single()
        assertEquals("u1",stamp.previous.single().sourceMessageId)
        assertEquals("reported_change",stamp.previous.single().supersededBy)
        assertEquals(b.learning.factStamps,LearningLedger.decode(b.learning.encode()).factStamps)
        val c=AksaraContinuousLearning.stampFactChanges(b,"",30,"u3")
        assertTrue(c.learning.factStamps.single().forgotten)
        assertTrue(c.learning.factStamps.single().previous.isEmpty())
    }
    @Test fun ownerFactCorrectionAdvancesTimestampAndRevision() {
        val first = AksaraContinuousLearning.stampFactChanges(SavedConversationContext(),
            "[Pengetahuan pengguna] Aksara architecture => old design", 10)
        val corrected = AksaraContinuousLearning.stampFactChanges(first.copy(
            summary = "old design", summarizedThrough = 12,
            thoughtLedger = listOf(ThoughtEntry("old design", "premis"))),
            "[Pengetahuan pengguna] Aksara architecture => new design", 20)
        assertEquals(2, corrected.learning.factStamps.single().revision)
        assertEquals(20, corrected.learning.factStamps.single().at)
        assertEquals("", corrected.summary)
        assertTrue(corrected.thoughtLedger.isEmpty())
        assertEquals(corrected, AksaraContinuousLearning.stampFactChanges(corrected,
            corrected.memoryNotes, 30))
    }

    private fun teach(s:SavedConversationContext,lesson:String)=AksaraContinuousLearning.sync(s.copy(memoryNotes=
        AksaraAdaptiveLearning.command("belajar: Kotlin => $lesson",true,s.memoryNotes)!!.notes!!),now=100)
    @Test fun successfulDeliveryDoesNotImplyReviewOrApproval() {
        val s = teach(SavedConversationContext(), "uji coroutine")
        val notes = ContextPolicy.selectMemory(s.memoryNotes, "Kotlin", s.learning)
        val counted = AksaraContinuousLearning.recordUsage(s, notes)
        assertEquals(1, counted.learning.skills.single().uses)
        assertEquals(s.learning.reviews, counted.learning.reviews)
        assertEquals(s.learning.attempts, counted.learning.attempts)
        assertEquals(s, AksaraContinuousLearning.recordUsage(s, notes.dropLast(1)))
        val disabled = s.copy(memoryEnabled = false)
        assertEquals(disabled, AksaraContinuousLearning.recordUsage(disabled, notes))
    }

    @Test fun versionsFeedbackAndRollback(){
        val first=teach(SavedConversationContext(),"uji coroutine")
        val second=teach(first,"uji structured concurrency")
        assertEquals(2,second.learning.skills.single().revision)
        assertEquals(1,second.learning.evolutions)
        val voted=AksaraContinuousLearning.command("maklum balas baik: Kotlin",second)!!.updated!!
        assertEquals(1,voted.learning.skills.single().positive)
        val rolled=AksaraContinuousLearning.command("undur kemahiran: Kotlin",voted)!!.updated!!
        assertTrue(rolled.memoryNotes.contains("uji coroutine"))
        assertEquals(1,rolled.learning.rollbacks)
        assertEquals(0,rolled.learning.skills.single().positive)
    }
    @Test fun legacyMigrationAndCanonicalRestoreDoNotResurrectStaleNotes(){
        val legacy=SavedConversationContext(memoryNotes="Nota biasa\n[Kemahiran Aksara] Kotlin => uji coroutine")
        val migrated=AksaraContinuousLearning.restore(legacy)
        assertEquals(1,migrated.skillLedgerRevision)
        val current=migrated.copy(learning=migrated.learning.copy(skills=listOf(
            SkillRecord("Kotlin","uji versi semasa",revision=3,negative=2,retired=true))))
        val restored=AksaraContinuousLearning.restore(current)
        assertTrue(restored.memoryNotes.contains("Nota biasa"))
        assertTrue(restored.memoryNotes.contains("uji versi semasa"))
        assertFalse(restored.memoryNotes.contains("uji coroutine"))
        assertEquals(current.learning,restored.learning)
        val deleted=AksaraContinuousLearning.restore(current.copy(learning=current.learning.copy(skills=emptyList())))
        assertFalse(deleted.memoryNotes.contains("[Kemahiran Aksara]"))
        assertTrue(deleted.memoryNotes.contains("Nota biasa"))
        val edited=teach(restored,"uji versi pilihan pemilik")
        assertEquals(4,edited.learning.skills.single().revision)
        assertTrue(edited.learning.skills.single().retired)
    }
    @Test fun legacyOverflowMigratesWithoutDroppingSkills(){
        val notes=(1..41).joinToString("\n"){"[Kemahiran Aksara] Topik $it => uji prosedur"}
        val restored=AksaraContinuousLearning.restore(SavedConversationContext(memoryNotes=notes))
        assertEquals(1,restored.skillLedgerRevision)
        assertEquals(notes,restored.memoryNotes)
        assertEquals(41,restored.learning.skills.size)
        assertEquals(41,my.aksara.nativeapp.core.storage.LearningLedger.decode(restored.learning.encode()).skills.size)
        assertTrue(AksaraContinuousLearning.canRepresentNotes(notes))
    }
    @Test fun noLearningWhenOffAndRateLimit(){
        val s=SavedConversationContext(memoryEnabled=false)
        assertEquals(s,AksaraContinuousLearning.failed(s,"backend"))
        assertFalse(AksaraContinuousLearning.canReview(s))
        val active=AksaraContinuousLearning.attempted(SavedConversationContext(),1000)
        assertFalse(AksaraContinuousLearning.canReview(active,2000))
        assertTrue(AksaraContinuousLearning.canReview(active,61000))
    }
    @Test fun observedUsageNotGuessed(){
        val s=teach(SavedConversationContext(),"uji coroutine")
        val no=AksaraContinuousLearning.reviewed(s,"",false,false)
        assertEquals(0,no.learning.skills.single().uses)
        val yes=AksaraContinuousLearning.reviewed(no,s.memoryNotes,false,false)
        assertEquals(1,yes.learning.skills.single().uses)
        assertEquals(2,yes.learning.reviews)
        val deleted=AksaraContinuousLearning.sync(yes.copy(memoryNotes=""))
        assertTrue(deleted.learning.skills.isEmpty())
    }
}
