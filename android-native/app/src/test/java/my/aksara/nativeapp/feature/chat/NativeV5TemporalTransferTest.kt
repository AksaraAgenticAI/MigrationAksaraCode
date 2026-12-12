package my.aksara.nativeapp.feature.chat
import my.aksara.nativeapp.core.storage.SavedConversationContext
import my.aksara.nativeapp.core.storage.Message
import my.aksara.nativeapp.core.storage.LearningLedger
import org.junit.Assert.*
import org.junit.Test
class NativeV5TemporalTransferTest{
 @Test fun temporalRevisionAndForget(){
  val s=SavedConversationContext()
  val a=AksaraContinuousLearning.command("ingat fakta: projek => versi lama",s)!!.updated!!
  val b=AksaraContinuousLearning.command("ingat fakta: projek => versi baharu",a)!!.updated!!
  assertEquals(2,b.learning.factStamps.single().revision)
  assertFalse(b.memoryNotes.contains("versi lama"))
  val c=AksaraContinuousLearning.command("lupakan fakta: projek",b)!!.updated!!
  assertTrue(c.learning.factStamps.single().forgotten)
  assertFalse(c.memoryNotes.contains("versi baharu"))
  assertTrue(LearningLedger.decode(c.learning.encode()).factStamps.single().forgotten)
  val old=listOf(Message("u","user","projek versi lama",at=1),
      Message("a","assistant","versi lama",at=2))
  assertTrue(ContextPolicy.withoutSupersededPairs(old,c.learning.factStamps).isEmpty())
  assertTrue(NativeEpisodicMemory.retrieve(old,listOf("u"),emptySet(),"projek",
      factStamps=c.learning.factStamps).isEmpty())
 }
 @Test fun transferRequiresActiveNonPrivateSkill(){
  val a=AksaraContinuousLearning.sync(SavedConversationContext(memoryNotes="[Kemahiran Aksara] Kotlin => uji fungsi terasing"))
  assertNotNull(NativeLearningQuality.transfer("pindah kemahiran: Kotlin => Java",a))
  assertNull(NativeLearningQuality.transfer("pindah kemahiran: Kotlin => kata laluan",a))
  assertNull(NativeLearningQuality.transfer("pindah kemahiran: Kotlin => Java",a.copy(memoryEnabled=false)))
 }
}
