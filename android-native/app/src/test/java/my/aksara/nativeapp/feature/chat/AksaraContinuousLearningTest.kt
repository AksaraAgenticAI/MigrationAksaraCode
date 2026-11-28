package my.aksara.nativeapp.feature.chat

import my.aksara.nativeapp.core.storage.*
import org.junit.Assert.*
import org.junit.Test

class AksaraContinuousLearningTest {
    private fun teach(s:SavedConversationContext,lesson:String)=AksaraContinuousLearning.sync(s.copy(memoryNotes=
        AksaraAdaptiveLearning.command("belajar: Kotlin => $lesson",true,s.memoryNotes)!!.notes!!),now=100)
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
