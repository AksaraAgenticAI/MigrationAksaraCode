package my.aksara.nativeapp.feature.chat

import kotlinx.coroutines.*
import my.aksara.nativeapp.core.network.*
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class ContinuityTest {
    private val marker="\n\n[The time, output or session limit was reached; the answer is incomplete.]"
    private val text="Mira membuka pintu rumah lama di tepi sungai. Di tangannya ada sekeping ker"
    private fun answer(value:String)=ChatEvent.Done(value,"ilmu",emptyList(),model="ilmu-glm-5.3-flash",adaptiveTaskRouteVerified=true)
    private val partial=answer(text+marker).copy(partial=true,partialReason="gateway_deadline")
    @Test fun joinsMidWordOnlyAtVerifiedBoundary()=runBlocking {
        var calls=0
        val result=AnswerContinuation.extend(partial,"cerita",{true}){route,prompt->
            calls++
            assertEquals(partial.model,route.model)
            assertTrue(prompt.contains(text))
            answer(text.takeLast(48).trimStart()+"tas.")
        }
        assertEquals(text+"tas.",result.reply)
        assertFalse(result.partial)
        assertEquals(1,calls)
    }
    @Test fun suffixKeepsOriginalThinkingAndSelectedConsentWithoutToolOrRecipientExpansion() {
        val route=TaskInferenceRoute("ilmu","ilmu-glm-5.3-flash")
        for((mode,effort) in listOf("cahaya" to "low","adaptive" to "medium","gelap" to "high")){
            val original=JSONObject().put("question","original task").put("thoughtMode",mode)
                .put("contextFallback",true)
                .put("history",JSONArray().put(JSONObject().put("role","user").put("content","earlier detail")))
                .put("summary","selected summary").put("memoryNotes","selected memory")
                .put("thoughtLedger",JSONArray().put(JSONObject().put("idea","selected idea")))
                .put("nativeIntentRouting",true).put("allowedNativeHandoffActions",JSONArray().put("connector.use"))
            val suffix=textSuffixPayload(route,"suffix anchor",original)
            assertEquals(mode,suffix.getString("thoughtMode"))
            assertEquals(original.getJSONArray("history").toString(),suffix.getJSONArray("history").toString())
            assertEquals("selected memory",suffix.getString("memoryNotes"))
            assertFalse(suffix.has("nativeIntentRouting"))
            assertFalse(suffix.has("allowedNativeHandoffActions"))
            assertFalse(suffix.getBoolean("webSearchEnabled"))
            assertFalse(suffix.getJSONObject("adaptiveTaskRoute").has("planTakeover"))
            val plan=NativeRequestPolicy.prepare(suffix).getJSONObject("nativePlan")
            assertEquals(effort,plan.getString("effort"))
            assertEquals("provider",plan.getString("outputBudgetMode"))
            assertTrue(plan.isNull("outputBudget"))
            val revoked=textSuffixPayload(route,"suffix",JSONObject(original.toString()).put("contextFallback",false))
            assertFalse(revoked.has("history"));assertFalse(revoked.has("memoryNotes"))
        }
    }
    @Test fun continuationRetainsCompleteAdmittedQuestionAndUsesRemainingEnvelopeForEarlierText() {
        val question="q".repeat(19000)
        val text="a".repeat(40000)+"exact boundary"
        val anchor=text.takeLast(48)
        val prompt=requireNotNull(AnswerContinuation.continuationPrompt(question,text,anchor))
        assertTrue(prompt.length<=32000)
        val data=JSONObject(prompt.substring(prompt.indexOf('{')))
        assertEquals(question,data.getString("request"))
        assertEquals(anchor,data.getString("anchor"))
        assertTrue(data.getString("tail").endsWith(anchor))
        assertTrue(data.getInt("omittedCharacters")>0)
        assertEquals(text.length,data.getString("opening").length+data.getString("tail").length+data.getInt("omittedCharacters"))
        assertTrue(data.getString("opening").length+data.getString("tail").length>9200)
        assertNull(AnswerContinuation.continuationPrompt("q".repeat(32000),text,anchor))
    }
    @Test fun refusesUncertainDuplicateOrChangedRoute()=runBlocking {
        for(a in listOf(partial.copy(partialReason="session_limit"),partial.copy(partialReason="unknown"),
            partial.copy(toolsUsed=listOf("search")),partial.copy(direct=true))){
            assertSame(a,AnswerContinuation.extend(a,"q",{true}){_,_->error("unexpected dispatch")})
        }
        var calls=0
        for(next in listOf(answer(text),answer(text.takeLast(48)+"tas.").copy(model="other"))){
            assertSame(partial,AnswerContinuation.extend(partial,"q",{true}){_,_->calls++;next})
        }
        assertEquals(2,calls)
        assertSame(partial,AnswerContinuation.extend(partial,"q",{false}){_,_->error("consent revoked")})
    }
    @Test fun repeatedAnchorWithNewTextKeepsOriginalPartial()=runBlocking {
        val anchor=text.takeLast(48).trimStart()
        for(separator in listOf("", " ", "\n")){
            val result=AnswerContinuation.extend(partial,"q",{true}){_,_->
                answer(anchor+separator+anchor+"tas.")
            }
            assertSame(partial,result)
        }
    }
    @Test fun refusedBeforeDispatchKeepsCommittedSectionResumable()=runBlocking {
        val saved=DocumentSections.Draft(listOf("Arrival","Return"),listOf("She arrived."),listOf("Mira"))
        var persisted=saved
        var calls=0
        val refused=runCatching {
            DocumentSections.write("story",saved,{persisted=it},beforeRequest={error("Route changed")}){
                calls++
                answer("unexpected")
            }
        }
        assertTrue(refused.isFailure)
        assertEquals(0,calls)
        assertEquals(saved,persisted)
        val result=DocumentSections.write("story",DocumentSections.decode(persisted.encode()),{persisted=it}){
            assertTrue(persisted.pending)
            calls++
            answer("She returned.\n[[STATE]] End")
        }
        assertEquals("She arrived.\n\nShe returned.",result)
        assertEquals(1,calls)
        assertTrue(persisted.complete)
    }
    @Test fun stopDuringSuffixCannotDispatchAgain()=runBlocking {
        var calls=0
        val result=runCatching{AnswerContinuation.extend(partial,"q",{true}){_,_->calls++;throw CancellationException("Stop")}}
        assertTrue(result.exceptionOrNull() is CancellationException)
        assertEquals(1,calls)
    }
    @Test fun shortContentAndCompleteCheckpointNeedNoFurtherRequests()=runBlocking {
        var calls=0
        val short=DocumentSections.write("brief",null,{}){calls++;answer(if(calls==1)
            """{"sections":["Greeting"],"targetWords":1,"chapters":0}""" else "Hello\n[[STATE]] Done")}
        assertEquals("Hello",short)
        val complete=DocumentSections.Draft(listOf("first"),listOf("ready"),listOf("end"))
        assertEquals("ready",DocumentSections.write("brief",complete,{}){calls++;error("replayed")})
        assertEquals(2,calls)
    }
    @Test fun checkpointSurvivesRestartWithoutRegeneratingSections()=runBlocking {
        var persisted=""
        var calls=0
        val attempt=runCatching{
            DocumentSections.write("story",null,{d->
                persisted=d.encode().toString()
                if(d.parts.size==1)throw CancellationException("Stop")
            }){calls++;answer(if(calls==1)"""{"sections":["Arrival","Return"],"targetWords":4,"chapters":0}""" else "Mira arrived.\n[[STATE]] Mira has the key")}
        }
        assertTrue(attempt.exceptionOrNull() is CancellationException)
        val draft=DocumentSections.decode(JSONObject(persisted))
        val out=DocumentSections.write("story",draft,{}){prompt->
            calls++
            assertTrue(prompt.contains("Mira has the key")&&prompt.contains("Mira arrived."))
            answer("She returned.\n[[STATE]] End")
        }
        assertEquals("Mira arrived.\n\nShe returned.",out)
        assertEquals(3,calls)
    }
    @Test fun partialOrUnconfirmedSectionNeverExportsOrReplays()=runBlocking {
        for(reply in listOf(partial,answer("unfinished"),null)){
            var draft=DocumentSections.Draft(listOf("first"),emptyList(),emptyList())
            var calls=0
            repeat(2){
                val attempt=runCatching{DocumentSections.write("story",draft,{draft=it}){calls++;reply?:throw CancellationException("Stop")}}
                assertTrue(attempt.isFailure)
                assertFalse(draft.complete)
                draft=DocumentSections.decode(draft.encode())
            }
            assertEquals(1,calls)
            if(reply!=null)assertEquals(reply.reply,draft.fragment)
        }
    }
    @Test fun providerPlanMustHonorExplicitChapterCount()=runBlocking {
        val attempted=runCatching{DocumentSections.write("minimum 10 bab",null,{}){
            answer("""{"sections":["chapter 1"],"targetWords":10,"chapters":1}""")
        }}
        assertTrue(attempted.isFailure)
    }
    @Test fun shortDraftExpandsOnPinnedProviderPlanBeforeExport()=runBlocking {
        var saved:DocumentSections.Draft?=null
        var calls=0
        val result=DocumentSections.write("a full story",null,{saved=it}){prompt->
            calls++
            when(calls){
                1->answer("""{"sections":["Opening"],"targetWords":8,"chapters":0}""")
                2->answer("One short opening.\n[[STATE]] Opening complete")
                3->{assertTrue(prompt.contains("3 of 8"));answer("[\"Middle and ending\"]")}
                else->answer("A longer middle and a decisive ending arrive here.\n[[STATE]] End")
            }
        }
        assertEquals(4,calls)
        assertTrue(result.contains("decisive ending"))
        assertEquals(8,saved?.targetWords)
        assertTrue(saved?.complete==true)
    }
    @Test fun chapterHeadingsMustBeDistinctBeforeExport()=runBlocking {
        val draft=DocumentSections.Draft(listOf("One","Two"),listOf("Bab 1: Begin","Bab 1: End"),listOf("a","b"),
            targetWords=6,chapters=2)
        val failure=runCatching{DocumentSections.write("at least 2 bab",draft,{}){error("No request expected")}}
        assertTrue(failure.isFailure)
    }
}
