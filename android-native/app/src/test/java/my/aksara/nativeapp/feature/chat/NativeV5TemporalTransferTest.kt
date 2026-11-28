package my.aksara.nativeapp.feature.chat
import my.aksara.nativeapp.core.storage.SavedConversationContext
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
  assertTrue(c.learning.factStamps.isEmpty())
 }
 @Test fun transferRequiresActiveNonPrivateSkill(){
  val a=AksaraContinuousLearning.sync(SavedConversationContext(memoryNotes="[Kemahiran Aksara] Kotlin => uji fungsi terasing"))
  assertNotNull(NativeLearningQuality.transfer("pindah kemahiran: Kotlin => Java",a))
  assertNull(NativeLearningQuality.transfer("pindah kemahiran: Kotlin => kata laluan",a))
  assertNull(NativeLearningQuality.transfer("pindah kemahiran: Kotlin => Java",a.copy(memoryEnabled=false)))
 }
}
