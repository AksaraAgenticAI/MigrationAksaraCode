package my.aksara.nativeapp.feature.chat
import my.aksara.nativeapp.core.network.NativeRequestPolicy
import my.aksara.nativeapp.core.storage.Message
import my.aksara.nativeapp.core.network.NativeCognitivePlan
import org.junit.Assert.*
import org.junit.Test
class NativeV5ContractTest{
 @Test fun nativeIdentityIsStableAndDoesNotGuessUser(){
  val identity=NativeIdentity.answer("Siapa kau?")
  assertNotNull("Exact identity question must resolve",identity)
  requireNotNull(identity)
  assertFalse(identity.contains("Shaiful Ridhwan"))
  assertTrue(identity.contains("BYOK"))
  assertTrue(identity.startsWith("Aku Aksara,"))
  assertFalse(identity.contains("Aksara A.I",ignoreCase=true))
  assertEquals(identity,NativeIdentity.answer("Apa itu Aksara?"))
  assertEquals(NativeIdentity.answer("Siapa pembangun Aksara A.I.?"),NativeIdentity.answer("Siapa pembangun Aksara?"))
  assertTrue(NativeIdentity.answer("Siapa pembangun Aksara A.I.?").orEmpty().contains("Shaiful Ridhwan"))
  assertTrue(identity.contains("Native Gateway"))
  for(q in listOf("Sape ko?","Kau siapa?","Apa itu Aksara A.I.?","Apa itu Aksara AI","Who are you?","Siapa pembangun Aksara A.I.?")){
   assertNotNull(q,NativeIdentity.answer(q))
  }
  for(q in listOf("Siapa aku?","Siapa?","Siapa pembangun aku?","Siapa kau dalam cerita ini?","Siapa yang membangunkan aku?")){
   assertNull(q,NativeIdentity.answer(q))
  }
  assertNull(NativeIdentity.answer("Model apa kau guna sekarang?"))
 }
 @Test fun theChosenThinkingModeReachesTheProviderWhateverTheLengthOfTheMessage(){
  assertEquals("adaptive",ChatState().mode)
  // Autonomous used to travel as Quick Thinking up to 220 characters and as Deep Reasoning above that.
  val long=(1..30).map{Message("m$it",if(it%2==0)"assistant" else "user","mesej $it")}
  for((mode,effort) in listOf("cahaya" to "low","adaptive" to "medium","gelap" to "high"))
   for(question in listOf("hai","x".repeat(300)))for(history in listOf(emptyList(),long)){
    val payload=ChatPayload.chatPayload(question,history,mode,"",false,"",emptyList())
    assertEquals(mode,payload.getString("thoughtMode"))
    assertEquals(effort,NativeRequestPolicy.prepare(payload).getJSONObject("nativePlan").getString("effort"))
   }
  assertTrue(my.aksara.nativeapp.core.design.isKnownAksaraIcon("person-outline"))
 }
 @Test fun latestMemoryWins(){
  val n="[Pengetahuan pengguna] projek => lama\n[Pengetahuan pengguna] projek => baharu"
  assertFalse(NativeMemoryIntegrity.consolidate(n).contains("lama"))
  assertTrue(ContextPolicy.selectMemory(n,"projek").contains("baharu"))
 }
 @Test fun plannerCarriesProtocolFactsNotWording(){
  assertEquals("direct",NativeCognitivePlan.reasoningFor("low","cahaya"))
  assertEquals("analysis",NativeCognitivePlan.reasoningFor("high","gelap"))
 }
 @Test fun outputBudgetFollowsEffortNotPhrasing(){
  assertEquals(4400,NativeCognitivePlan.budgetFor("high"))
  assertEquals(2500,NativeCognitivePlan.budgetFor("medium"))
  assertEquals(1600,NativeCognitivePlan.budgetFor("low"))
 }
}
