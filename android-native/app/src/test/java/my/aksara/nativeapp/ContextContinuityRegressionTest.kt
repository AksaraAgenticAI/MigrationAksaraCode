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

    @Test fun selectedContextBudgetDoesNotChargeCurrentQuestionTwice(){
        val rows=listOf(user(1,"alpha ".repeat(180)),assistant(1,"beta ".repeat(180)),user(2,"recent"),assistant(2,"answer"))
        val question="alpha ".repeat(300)
        val payload=WebBrainBridge.chatPayload(question,rows,"cahaya","",false,"",emptyList(),
            personalContextLimits=PersonalContextBudget.Limits(4500,24))
        val history=payload.getJSONArray("history")
        assertEquals(4,history.length())
        assertTrue(ContextPolicy.selectHistory(rows,question,0,24).isEmpty())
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

    @Test fun explicitArchiveBoundaryReturnsExactRetainedTextAcrossSessions() {
        val old=user(1,"First saved message").copy(at=100L)
        val newest=user(2,"Most recent saved message").copy(at=300L)
        val pending=user(3,"apa mesej terakhir aku dalam semua sesi").copy(at=400L)
        val rows=listOf(newest,assistant(2,"reply"),old,assistant(1,"reply"),pending)
        val first=NativeEpisodicMemory.archiveBoundary("apa mesej pertama aku dalam semua sesi")!!
        val last=NativeEpisodicMemory.archiveBoundary("what was my last message across all chats?")!!
        assertEquals(first,NativeEpisodicMemory.archiveBoundary("apa mesej pertama aku di aksara app"))
        assertEquals(first,NativeEpisodicMemory.archiveBoundary("apa mesej pertama aku dalam aplikasi Aksara?"))
        assertNull(NativeEpisodicMemory.archiveBoundary("apa mesej pertama aku di chat?"))
        assertNull(NativeEpisodicMemory.archiveBoundary("apa mesej pertama aku"))
        assertNull(NativeEpisodicMemory.archiveBoundary("write a story about my first message across all chats"))
        assertTrue(NativeEpisodicMemory.recallArchiveBoundary(rows,listOf(newest),setOf(pending.id),first).endsWith(old.text))
        assertTrue(NativeEpisodicMemory.recallArchiveBoundary(rows,listOf(newest),setOf(pending.id),last).endsWith(newest.text))
        assertTrue(NativeEpisodicMemory.recallArchiveBoundary(rows.filterNot{it.id==old.id},emptyList(),setOf(pending.id),first).endsWith(newest.text))
        assertTrue(NativeEpisodicMemory.recallArchiveBoundary(emptyList(),emptyList(),emptySet(),first).startsWith("Tiada"))
    }

    @Test fun archiveBoundaryRequestAndResultNeverEnterCloudHistory() {
        val recall=user(1,"apa mesej pertama aku merentas sesi")
        val answer=Message("r","assistant","local excerpt",provider="aksara_local",model="native-archive-boundary-v1")
        assertTrue(NativeEpisodicMemory.cloudHistory(listOf(recall,answer)).isEmpty())
        assertTrue(NativeEpisodicMemory.cloudHistory(listOf(recall)).isEmpty())
    }

    @Test fun episodicRecallNeverPairsIncompleteOrLocalOnlyRowsWithOrphanAnswers() {
        val rows=listOf(user(1,"alpha project"),assistant(1,"partial").copy(incomplete=true),
            assistant(9,"unrelated orphan"),user(2,"alpha project actual"),assistant(2,"actual answer"))
        val result=NativeEpisodicMemory.retrieve(rows,listOf("u1"),emptySet(),"alpha")
        assertEquals(1,result.size)
        assertEquals("actual answer",result.single().answer)
    }

    @Test fun explicitCloudArchiveRecallDoesNotSharePrivatePairs() {
        val rows=listOf(user(1,"alpha project token = fixture-only"),assistant(1,"private value"),
            user(2,"alpha design"),assistant(2,"public design discussion"))
        assertEquals(2,NativeEpisodicMemory.retrieve(rows,listOf("u1"),emptySet(),"alpha").size)
        val cloud=NativeEpisodicMemory.retrieve(rows,listOf("u1"),emptySet(),"alpha",cloud=true)
        assertEquals(1,cloud.size)
        assertEquals("alpha design",cloud.single().user)
        val ordinary = listOf(user(3,"alpha project token budget"),assistant(3,"Token count discussion"))
        assertEquals("alpha project token budget",NativeEpisodicMemory.retrieve(ordinary,listOf("u3"),emptySet(),"alpha",cloud=true).single().user)
    }

    @Test fun longRecentExchangeCannotCrowdOutRelevantEarlierCorrection(){
        val rows=listOf(user(1,"Opening"),assistant(1,"Introduction"),
            user(2,"Kotlin correction: kekalkan coroutine scope asal"),assistant(2,"Scope asal dikekalkan"))+
            (3..8).flatMap{listOf(user(it,"Unrelated topic $it"),assistant(it,"Unrelated response $it"))}+
            listOf(user(9,"x".repeat(30000)),assistant(9,"y".repeat(30000)))
        val selected=ContextPolicy.selectHistory(rows,"Kotlin coroutine",6000,24)
        assertTrue(selected.any{it.id=="u2"&&it.text.contains("scope asal")})
        assertTrue(selected.any{it.id=="a2"})
        assertTrue(selected.any{it.id=="u9"})
        assertTrue(selected.any{it.id=="a9"})
        assertTrue(selected.sumOf{it.text.length}<=6000)
    }

    @Test fun sparseRecallPreservesRankPrivacyAndCancellationAcrossLargeArchive() {
        val irrelevant = (1..600).flatMap {
            listOf(user(it,"Unrelated weather report $it"),assistant(it,"Unrelated reply $it"))
        }
        val relevant = listOf(
            user(601,"alpha design").copy(at=601),assistant(601,"alpha design"),
            user(602,"alpha project token = fixture-only").copy(at=602),assistant(602,"private value"),
            user(603,"alpha local").copy(at=603),assistant(603,"local result").copy(provider="aksara_local"),
            user(604,"alpha planning").copy(at=604),assistant(604,"alpha planning")
        )
        val rows = irrelevant + relevant
        val starts = listOf("u1")
        val local = NativeEpisodicMemory.retrieve(rows,starts,emptySet(),"alpha")
        assertEquals(listOf("alpha planning","alpha design","alpha project token = fixture-only"),local.map{it.user})
        val cloud = NativeEpisodicMemory.retrieve(rows,starts,emptySet(),"alpha",cloud=true)
        assertEquals(listOf("alpha planning","alpha design"),cloud.map{it.user})
        var checks = 0
        try {
            NativeEpisodicMemory.retrieve(rows,starts,emptySet(),"alpha",checkCancelled={
                if (++checks == 30) throw java.util.concurrent.CancellationException("fixture")
            })
            fail("Expected cancellation")
        } catch (_: java.util.concurrent.CancellationException) {
            assertEquals(30,checks)
        }
    }

    @Test fun reusableRecallRulesPreserveExplicitScopeAndCloudBoundary() {
        repeat(3) {
            assertEquals(NativeEpisodicMemory.ArchiveBoundary.FIRST,
                NativeEpisodicMemory.archiveBoundary("APA MESEJ TERAWAL AKU MERENTAS SESI?"))
            assertEquals(NativeEpisodicMemory.ArchiveBoundary.LAST,
                NativeEpisodicMemory.archiveBoundary("what was my latest message in my full chat history?"))
            assertNull(NativeEpisodicMemory.archiveBoundary("apa mesej pertama aku"))
            for (q in listOf("/umum", "/umum   hello", "STATUS LINUX", "status peranti", "status workspace")) {
                assertTrue(NativeEpisodicMemory.cloudHistory(listOf(user(1,q),assistant(1,"reply"))).isEmpty())
            }
            assertEquals(2,NativeEpisodicMemory.cloudHistory(listOf(user(1,"/umumkan"),assistant(1,"reply"))).size)
        }
    }
}
