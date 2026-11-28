package my.aksara.nativeapp.feature.chat
import org.junit.Assert.*
import org.junit.Test
import my.aksara.nativeapp.core.design.isKnownAksaraIcon
import my.aksara.nativeapp.core.network.ChatEvent
import my.aksara.nativeapp.core.storage.Message
import my.aksara.nativeapp.core.storage.SavedConversationContext

class NativeEvolutionContractTest{
 @Test fun catalogueHasNineUniqueKnownIcons(){
  val entries=IntelligenceCatalogue.entries
  assertEquals(9,entries.size);assertEquals(entries.size,entries.map{it.icon}.toSet().size);assertTrue(entries.any{it.title=="Skill Intelligence"})
  assertTrue(entries.all{isKnownAksaraIcon(it.icon)&&it.subtitle.isNotBlank()})
 }
 @Test fun repeatedExperienceOnlyProducesQuarantinedDraft(){
  val previous=listOf(Message("a","user","Kotlin coroutine"),Message("b","user","debug Kotlin"))
  val answer=ChatEvent.Done("Semak log dan asingkan masalah melalui contoh Kotlin yang minimum sebelum menjalankan ujian regresi.","groq",emptyList())
  val s=SavedConversationContext(memoryEnabled=true)
  val next=NativeEvolution.cultivate(s,"Kotlin debugging",previous,answer)
  assertEquals(1,next.adaptiveDrafts.size);assertEquals(s.memoryNotes,next.memoryNotes)
  assertEquals(s.learning.skills,next.learning.skills)
  assertEquals(next,NativeEvolution.cultivate(next,"Kotlin debugging",previous,answer))
  val off=s.copy(memoryEnabled=false)
  assertEquals(off,NativeEvolution.cultivate(off,"Kotlin debugging",previous,answer))
 }
}
