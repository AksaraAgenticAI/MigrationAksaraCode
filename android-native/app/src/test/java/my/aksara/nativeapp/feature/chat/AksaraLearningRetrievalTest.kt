package my.aksara.nativeapp.feature.chat

import my.aksara.nativeapp.core.storage.SavedConversationContext
import org.junit.Assert.*
import org.junit.Test

class AksaraLearningRetrievalTest {
    @Test fun localChecksAreReal(){
        AksaraContinuousLearning.localChecks().forEach{(name,passed)->assertTrue(name,passed)}
    }
    @Test fun ownerKnowledgeConflictAndRemoval(){
        val first=AksaraContinuousLearning.command("ingat fakta: Kotlin => versi satu",SavedConversationContext())!!.updated!!
        val second=AksaraContinuousLearning.command("ingat fakta: kotlin => versi dua",first)!!.updated!!
        assertFalse(second.memoryNotes.contains("versi satu"))
        assertTrue(ContextPolicy.selectMemory(second.memoryNotes,"Kotlin").contains("versi dua"))
        assertFalse(ContextPolicy.selectMemory(second.memoryNotes,"cuaca").contains("versi dua"))
        val removed=AksaraContinuousLearning.command("lupakan fakta: Kotlin",second)!!.updated!!
        assertTrue(removed.memoryNotes.isBlank())
    }
    @Test fun ledgerOwnsSelectedLessonAndCannotResurrectDeletedProjection(){
        val notes="[Kemahiran Aksara] Kotlin => versi lama"
        val ledger=my.aksara.nativeapp.core.storage.LearningLedger(skills=listOf(
            my.aksara.nativeapp.core.storage.SkillRecord("Kotlin","versi terkini")))
        val selected=ContextPolicy.selectMemory(notes,"Kotlin",ledger)
        assertTrue(selected.contains("versi terkini"))
        assertFalse(selected.contains("versi lama"))
        assertTrue(ContextPolicy.selectMemory(notes,"Kotlin",ledger.copy(skills=emptyList())).isBlank())
        assertTrue(ContextPolicy.selectMemory(notes,"Kotlin",ledger.copy(skills=ledger.skills.map{it.copy(retired=true)})).isBlank())
    }
    @Test fun compositionBounded(){
        val notes=(1..5).joinToString("\n"){"[Kemahiran Aksara] Kotlin $it => langkah $it"}
        assertEquals(5,ContextPolicy.selectMemory(notes,"Kotlin").lines().size)
        assertTrue(ContextPolicy.selectMemory(notes,"Kotlin",availableChars=100).length<=100)
    }
}
