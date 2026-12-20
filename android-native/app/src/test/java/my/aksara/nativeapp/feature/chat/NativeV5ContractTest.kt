package my.aksara.nativeapp.feature.chat
import my.aksara.nativeapp.core.network.NativeCognitivePlan
import org.json.JSONArray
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
 @Test fun adaptiveModeSelectsExistingStrategyWithoutChangingExplicitModes(){
  assertEquals("adaptive",ChatState().mode)
  assertEquals("cahaya",NativeCognitivePlan.resolveMode("adaptive","hai",null))
  assertEquals("gelap",NativeCognitivePlan.resolveMode("adaptive","x".repeat(300),null))
  assertEquals("cahaya",NativeCognitivePlan.resolveMode("cahaya","audit Kotlin",null))
  assertEquals("gelap",NativeCognitivePlan.resolveMode("gelap","hai",null))
  assertTrue(my.aksara.nativeapp.core.design.isKnownAksaraIcon("person-outline"))
 }
 @Test fun latestMemoryWins(){
  val n="[Pengetahuan pengguna] projek => lama\n[Pengetahuan pengguna] projek => baharu"
  assertFalse(NativeMemoryIntegrity.consolidate(n).contains("lama"))
  assertTrue(ContextPolicy.selectMemory(n,"projek").contains("baharu"))
 }
 @Test fun plannerCarriesProtocolFactsNotWording(){
  assertNull(NativeCognitivePlan.plan("cari sumber awam: kata laluan","low").publicQuery)
  assertEquals("sejarah komputer",NativeCognitivePlan.plan("cari sumber awam: sejarah komputer","low").publicQuery)
  assertEquals("direct",NativeCognitivePlan.plan("sambung tadi","low").reasoning)
  assertEquals("analysis",NativeCognitivePlan.plan("jelaskan","high","gelap").reasoning)
 }
 @Test fun outputBudgetFollowsEffortNotPhrasing(){
  assertEquals(4400,NativeCognitivePlan.plan("Huraikan dengan terperinci","high").budget)
  assertEquals(2500,NativeCognitivePlan.plan("Terangkan Kotlin","medium").budget)
  assertEquals(1600,NativeCognitivePlan.plan("Jawab dalam tiga ayat","low").budget)
 }
}
