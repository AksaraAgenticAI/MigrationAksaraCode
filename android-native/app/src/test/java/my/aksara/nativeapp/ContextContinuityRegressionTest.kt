package my.aksara.nativeapp

import my.aksara.nativeapp.core.storage.Message
import my.aksara.nativeapp.feature.chat.ContextPolicy
import my.aksara.nativeapp.feature.chat.NativeEpisodicMemory
import my.aksara.nativeapp.feature.chat.NativeIdentity
import my.aksara.nativeapp.feature.chat.WebBrainBridge
import my.aksara.nativeapp.core.network.PersonalContextBudget
import org.junit.Assert.*
import org.junit.Test

class ContextContinuityRegressionTest {
    private fun user(i:Int,text:String)=Message("u"+i,"user",text)
    private fun assistant(i:Int,text:String)=Message("a"+i,"assistant",text,provider="groq")

    @Test fun shortConversationDoesNotLoseUnrelatedEarlierMessages(){
        val rows=(1..9).flatMap{listOf(user(it,"Topic "+it),assistant(it,"Reply "+it))}
        val selected=ContextPolicy.selectHistory(rows,"Okay")
        assertEquals(rows.map{it.id},selected.map{it.id})
    }

    @Test fun beginningAndRecentTurnsSurviveBoundedLongConversation(){
        val rows=(1..170).flatMap{listOf(user(it,"Question "+it),assistant(it,"Answer "+it))}
        val selected=ContextPolicy.selectHistory(rows,"apa maksud kau")
        assertTrue(selected.any{it.id=="u1"})
        assertTrue(selected.any{it.id=="a1"})
        assertTrue(selected.any{it.id=="u170"})
        assertTrue(selected.any{it.id=="a170"})
        assertTrue(selected.size<=24)
        assertTrue(selected.sumOf{it.text.length}<=28000)
        assertEquals(selected.map{it.id},rows.filter{r->selected.any{it.id==r.id}}.map{it.id})
    }

    @Test fun activeHistorySurvivesProviderSwitchAndMemoryOff(){
        val rows=listOf(user(1,"DeepSeek mana mu"),assistant(1,"Jawapan awal"))+(2..10).flatMap{listOf(user(it,"Topic "+it),assistant(it,"Reply "+it))}
        fun payload(limits:PersonalContextBudget.Limits?)=WebBrainBridge.chatPayload("Sambung tadi",rows,"cahaya","",false,"",emptyList(),personalContextLimits=limits)
        val adaptive=payload(null).getJSONArray("history")
        val personal=payload(PersonalContextBudget.Limits(60000,24)).getJSONArray("history")
        assertEquals("DeepSeek mana mu",adaptive.getJSONObject(0).getString("content"))
        assertEquals(adaptive.toString(),personal.toString())
        assertTrue(ContextPolicy.sessionRecall(rows,"apa mesej pertama aku")!!.endsWith("DeepSeek mana mu"))
    }

    @Test fun onlyExactPublicIdentityMayEnterCloudHistory(){
        val q="siapa kau"
        val identity=Message("identity","assistant",NativeIdentity.answer(q)!!,provider="aksara_local",model="native-identity-v2")
        val privateAnswer=Message("private","assistant","Private workspace result",provider="aksara_local",model="native-identity-v2")
        val rows=listOf(user(1,q),identity,user(2,"lihat fail"),privateAnswer,user(3,"normal"),assistant(3,"OK"))
        assertEquals(listOf("u1","identity","u3","a3"),NativeEpisodicMemory.cloudHistory(rows).map{it.id})
    }

    @Test fun boundedLargeMessagesDoNotExceedNativeWireLimits(){
        val rows=listOf(user(1,"a".repeat(50000)),assistant(1,"b".repeat(50000)),user(2,"continue"),assistant(2,"okay"))
        val selected=ContextPolicy.selectHistory(rows,"sambung",60000,24)
        assertTrue(selected.all{it.text.length<=30000})
        assertTrue(selected.sumOf{it.text.length}<=60000)
        assertTrue(selected.any{it.id=="u1"})
        assertTrue(selected.any{it.id=="a2"})
    }
}
