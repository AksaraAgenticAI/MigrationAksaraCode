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
 @Test fun slangAndBoundedFormatAreRecognized(){
  assertEquals("sambung",NativeCognitivePlan.normalizeIntent("sambg"))
  assertEquals("coding",NativeCognitivePlan.domain("Kotlin coroutines"))
  assertEquals("three_sentences",NativeCognitivePlan.format("Jawab 3 ayat"))
 }
 @Test fun adaptiveModeSelectsExistingStrategyWithoutChangingExplicitModes(){
  assertEquals("adaptive",ChatState().mode)
  assertEquals("cahaya",NativeCognitivePlan.resolveMode("adaptive","hai",null))
  assertEquals("gelap",NativeCognitivePlan.resolveMode("adaptive","audit Kotlin dan debug build",null))
  assertEquals("cahaya",NativeCognitivePlan.resolveMode("cahaya","audit Kotlin",null))
  assertEquals("gelap",NativeCognitivePlan.resolveMode("gelap","hai",null))
  assertTrue(my.aksara.nativeapp.core.design.isKnownAksaraIcon("person-outline"))
 }
 @Test fun latestMemoryWins(){
  val n="[Pengetahuan pengguna] projek => lama\n[Pengetahuan pengguna] projek => baharu"
  assertFalse(NativeMemoryIntegrity.consolidate(n).contains("lama"))
  assertTrue(ContextPolicy.selectMemory(n,"projek").contains("baharu"))
 }
 @Test fun plannerKeepsContinuityAndPrivateSearchBoundary(){
  assertEquals("continuity",NativeCognitivePlan.plan("sambung tadi",JSONArray().put("turn"),"low").reasoning)
  assertEquals("repair",NativeCognitivePlan.plan("maksud aku lain",null,"low").reasoning)
  assertNull(NativeCognitivePlan.plan("cari sumber awam: kata laluan",null,"low").publicQuery)
  assertEquals("sejarah komputer",NativeCognitivePlan.plan("cari sumber awam: sejarah komputer",null,"low").publicQuery)
  assertEquals(1000,NativeCognitivePlan.plan("jawapan ringkas",null,"high").budget)
  val short=NativeCognitivePlan.plan("Pendekkan penerangan tadi kepada tiga ayat.",JSONArray().put("turn"),"low")
  assertEquals("continuity",short.reasoning);assertEquals(1000,short.budget)
 }
 @Test fun r23DetailedOutputIsIndependentOfReasoning(){
  assertEquals(4400,NativeCognitivePlan.plan("Huraikan konsep ini dengan terperinci",null,"medium").budget)
  assertEquals(2500,NativeCognitivePlan.plan("Terangkan Kotlin",null,"medium").budget)
  assertEquals(1000,NativeCognitivePlan.plan("Jawab dalam tiga ayat",null,"high").budget)
 }
}
