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
    @Test fun compositionBounded(){
        val notes=(1..5).joinToString("\n"){"[Kemahiran Aksara] Kotlin $it => langkah $it"}
        assertEquals(2,ContextPolicy.selectMemory(notes,"Kotlin").lines().size)
    }
}
