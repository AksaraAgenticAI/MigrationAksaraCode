package my.aksara.nativeapp.feature.chat
import my.aksara.nativeapp.core.storage.Message
import my.aksara.nativeapp.core.network.NativeRequestPolicy
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class NativeEcosystemContractTest{
 @Test fun episodeOnlyReturnsCompletedRelevantOlderSessions(){
  val rows=listOf(Message("a","user","Kotlin coroutine"),Message("b","assistant","Structured concurrency"),Message("c","user","Kotlin current"),Message("d","assistant","Current"))
  val hits=NativeEpisodicMemory.retrieve(rows,listOf("a","c"),setOf("c"),"Kotlin")
  assertEquals(1,hits.size);assertEquals("Kotlin coroutine",hits.first().user)
  assertNull(NativeEpisodicMemory.request("Kotlin"))
  assertFalse(NativeEpisodicMemory.request("ingat sesi lama: Kotlin")!!.cloud)
  assertTrue(NativeEpisodicMemory.request("rujuk sesi lama: Kotlin")!!.cloud)
 }
 @Test fun episodicRecallBridgesMalayAndEnglishMemoryConcepts(){
  val rows=listOf(
   Message("old-user","user","Semantic memory retrieval from an earlier conversation"),
   Message("old-answer","assistant","The previous session discussed semantic memory and context retrieval")
  )
  val hits=NativeEpisodicMemory.retrieve(rows,listOf("old-user"),emptySet(),"ingatan semantik daripada sesi lama")
  assertEquals(1,hits.size)
  assertEquals("Semantic memory retrieval from an earlier conversation",hits.first().user)
 }
 @Test fun recalledAndLocalDiagnosticsAreNotReplayedToCloud(){
  val rows=listOf(Message("1","user","ingat sesi lama: Kotlin"),Message("2","assistant","private quote",model="native-episodic-v1"),Message("3","user","status peranti"),Message("4","assistant","private status",model="native-ecosystem-v1"),Message("5","user","rujuk sesi lama: Kotlin"),Message("6","assistant","private answer",provider="gemini"),Message("7","user","hello"),Message("8","assistant","hello"))
  assertEquals(listOf("7","8"),NativeEpisodicMemory.cloudHistory(rows).map{it.id})
 }
 @Test fun sharedEpisodeUsesNegotiatedPool(){
  val p=NativeRequestPolicy.prepare(JSONObject().put("question","rujuk sesi lama: Kotlin").put("episodicContext","archive").put("contextFallback",true).put("equalProviderPool",true))
  val plan=p.getJSONObject("nativePlan")
  assertEquals(7,plan.getJSONArray("providers").length());assertTrue(plan.getBoolean("equalProviderPool"));assertFalse(plan.has("search"))
 }
 @Test fun commandBridgeOnlyOffersExpiringReadOnlyLiterals(){
  assertNull(NativeEcosystemBridge.prepare("rm -rf /",100))
  val p=NativeEcosystemBridge.prepare("kernel",100)!!
  assertEquals("uname -a",p.command);assertNull(NativeEcosystemBridge.take("disk",101))
  assertEquals("uname -a",NativeEcosystemBridge.take("kernel",101));assertNull(NativeEcosystemBridge.take("kernel",102))
  NativeEcosystemBridge.prepare("disk",100);assertNull(NativeEcosystemBridge.take("disk",120101))
 }
}
