package my.aksara.nativeapp.feature.chat

import my.aksara.nativeapp.core.storage.FactStamp
import my.aksara.nativeapp.core.storage.LearningLedger
import my.aksara.nativeapp.core.storage.SavedConversationContext
import kotlinx.coroutines.runBlocking
import my.aksara.nativeapp.core.storage.Message
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** What the owner says about themselves changes the entry it is about, and never leaves a broken one behind. */
class MemoryChangeTest {
    private val fact="[Pengetahuan pengguna] "
    private val notes=fact+"Lokasi => Seremban 2\n"+fact+"Kucing => Tompok\n"+fact+"Alahan => udang\n"+fact+"Individu Mira => Umur 24 tahun; Kawan; Lokasi Klang"
    private fun change(question:String,op:String,vararg kv:Pair<String,String>,from:String=notes)=
        AksaraMemoryProfile.applyTypedProposal(from,question,JSONObject().put("op",op).also{o->kv.forEach{(k,v)->o.put(k,v)}})
    private fun row(notes:String?,topic:String)=notes?.lines()?.filter{it.startsWith("$fact$topic => ")}?.map{it.substringAfter(" => ")}

    @Test fun aNewValueReachesTheEntryTheOwnerDidNotName() {
        for(question in listOf("eh aku dah pindah, skrg duduk Ipoh. tukar ingatan kau","skrg aku duduk Ipoh, ingat tau","ingat: aku duduk kat Ipoh")) {
            assertEquals(question,listOf("Ipoh"),row(change(question,"replace","target" to "Lokasi","value" to "Ipoh"),"Lokasi"))
            assertEquals("a second home takes the place of the first",listOf("Ipoh"),row(change(question,"add","topic" to "Lokasi","value" to "Ipoh"),"Lokasi"))
        }
        assertNull("not the owner's word",change("aku dah pindah, tukar ingatan kau","replace","target" to "Lokasi","value" to "Ipoh"))
        assertNull("no such entry",change("skrg duduk Ipoh","replace","target" to "Rumah kedua","value" to "Ipoh"))
        assertNull("part of a word is not the word",change("aku suka Ipohmali","replace","target" to "Lokasi","value" to "Ipoh"))
        assertNull("that is where the friend lives",change("kawan aku duduk Ipoh, ingat tau","replace","target" to "Lokasi","value" to "Ipoh"))
        assertNull("that is where the friend lives",change("kawan aku duduk Ipoh, ingat tau","add","topic" to "Lokasi","value" to "Ipoh"))
    }

    @Test fun aSentenceIsNeverStoredAsThePlace() {
        val question="saje je test , aku still duk selangor sebenarnya"
        for(value in listOf("aku still duk selangor sebenarnya",question,"duk selangor sebenarnya","selangor")) {
            assertEquals(value,listOf("selangor"),row(change(question,"replace","target" to "Lokasi","value" to value),"Lokasi"))
            assertEquals(value,listOf("selangor"),row(change(question,"add","topic" to "tempat tinggal","value" to value),"Lokasi"))
            val read=JSONObject().put("facts",JSONArray().put(JSONObject().put("topic","Lokasi").put("value",value).put("evidence",question).put("operation","update"))).toString()
            assertEquals(value,listOf("selangor"),row(AksaraMemoryProfile.mergeSynthesis(fact+"Kucing => Tompok",question,read),"Lokasi"))
        }
        assertEquals("Johor Baru",MemorySubject.bare("aku duduk kat Johor Baru sekarang"))
        assertEquals("26 tahun",MemorySubject.bare("umur aku 26 tahun"))
        assertEquals("a place is left alone","Kampung Baru, Kuala Lumpur",MemorySubject.bare("Kampung Baru, Kuala Lumpur"))
        for(unclear in listOf("aku tak duduk Ipoh","aku duduk Ipoh tapi aku duduk Klang juga","aku duduk Ipoh, aku duduk Klang","aku dah pindah"))assertNull(unclear,MemorySubject.bare(unclear))
        assertEquals("a name is not a sentence",listOf("Ku Ahmad"),row(change("nama aku Ku Ahmad","add","topic" to "Nama","value" to "Ku Ahmad"),"Identiti"))
    }

    @Test fun whereTheOwnerLivesIsSentHoweverItIsAsked() {
        for(question in listOf("jadi sekarang aku duk kat mana","aku duduk mana","aku dok mana skrg","apa tempat tinggal lama aku dan sekarang aku duk mana","where do i live"))
            assertTrue(question,"Lokasi => Seremban 2" in ContextPolicy.selectMemory(notes,question))
        assertFalse("Lokasi" in ContextPolicy.selectMemory(notes,"macam mana nak masak nasi"))
    }

    @Test fun whatTheOwnerNamesIsTheOnlyThingThatChanges() {
        val question="tukar nama kucing kepada Oyen"
        assertEquals(listOf("Oyen"),row(change(question,"replace","target" to "Kucing","value" to "Oyen"),"Kucing"))
        assertNull("a deletion has to be asked for by name",change("lupakan yang tu","delete","target" to "Lokasi"))
        assertEquals(emptyList<String>(),row(change("lupakan tempat tinggal aku","delete","target" to "Lokasi"),"Lokasi"))
    }

    @Test fun aSecondAllergyDoesNotReplaceTheFirst() {
        val question="ingat aku alah kacang jugak"
        val next=change(question,"add","topic" to "Alahan","value" to "kacang")
        assertEquals(listOf("udang; kacang"),row(next,"Alahan"))
        assertEquals("told twice, kept once",next,change(question,"add","topic" to "Alahan","value" to "kacang",from=next!!))
    }

    @Test fun aPersonKeepsWhatIsKnownAboutThem() {
        assertEquals(listOf("Umur 25 tahun; Kawan; Lokasi Klang"),row(change("Mira umur 25 tahun","replace","target" to "Mira","value" to "25 tahun"),"Individu Mira"))
        assertNull("one value never takes the place of the whole person",change("tukar Mira jadi 25","replace","target" to "Individu Mira","value" to "25"))
        assertEquals(emptyList<String>(),row(change("lupakan Mira","delete","target" to "Mira"),"Individu Mira"))
    }

    @Test fun wordsBeforeAkuAreNotAFactByTheirPlaceAlone() {
        for(said in listOf("eh aku dah pindah, skrg duduk Ipoh. tukar ingatan kau","skrg aku duduk Ipoh","tukar lokasi aku kepada Ipoh","semalam aku tidur lambat","petang tadi aku makan nasi","beli kucing aku makanan","lepas tu aku balik"))
            assertEquals(said,notes,AksaraMemoryProfile.learn(notes,said))
        for((said,kept) in listOf("umur aku 31 tahun" to "Umur => 31 tahun","kampung asal aku Alor Setar" to "Tempat asal => Alor Setar","bola kegemaran aku futsal" to "bola kegemaran => futsal",
            "motor aku ialah Y15" to "motor => Y15","hobi aku: memancing" to "hobi => memancing"))
            assertTrue(said,kept in AksaraMemoryProfile.learn("",said))
        assertTrue("the model still reads it","" != AksaraMemoryProfile.synthesisPrompt("skrg aku duduk Ipoh").orEmpty())
    }

    @Test fun aLooseSentenceDoesNotTakeThePlaceOfWhatIsKnown() {
        val known=notes+"\n"+fact+"Peranan => juruteknik lif"
        for(said in listOf("aku duduk di kedai mamak","I am a bit tired","aku seorang je kat rumah"))assertEquals(said,known,AksaraMemoryProfile.learn(known,said))
        assertEquals(listOf("Ipoh"),row(AksaraMemoryProfile.learn(known,"aku dah pindah ke Ipoh"),"Lokasi"))
        assertEquals(listOf("Ipoh"),row(AksaraMemoryProfile.learn(known,"ingat: aku duduk di Ipoh"),"Lokasi"))
        assertEquals("a gap may be filled",listOf("Ipoh"),row(AksaraMemoryProfile.learn("","aku duduk di Ipoh"),"Lokasi"))
    }

    @Test fun aBackgroundReadingLeavesWhatIsKnown() {
        fun read(said:String,value:String,evidence:String,operation:String="update")=AksaraMemoryProfile.keepKnown(notes,said,AksaraMemoryProfile.mergeSynthesis(notes,said,JSONObject().put("facts",JSONArray().put(
            JSONObject().put("topic","Location").put("value",value).put("kind","fact").put("evidence",evidence).put("operation",operation))).toString()))
        assertEquals("the background cannot ask, so it changes nothing",listOf("Seremban 2"),row(read("skrg aku duduk Ipoh","Ipoh","duduk Ipoh"),"Lokasi"))
        assertEquals("also when the message names it: that is asked about",listOf("Seremban 2"),row(read("sekarang lokasi aku Ipoh","Ipoh","lokasi aku Ipoh"),"Lokasi"))
        assertEquals("nothing says it changed",listOf("Seremban 2"),row(read("aku duduk Ipoh","Ipoh","duduk Ipoh"),"Lokasi"))
        assertEquals("the reading calls it another fact",listOf("Seremban 2"),row(read("skrg aku duduk Ipoh","Ipoh","duduk Ipoh","add"),"Lokasi"))
        assertEquals("somebody else moved",listOf("Seremban 2"),row(read("sekarang kawan aku duduk Ipoh","Ipoh","duduk Ipoh"),"Lokasi"))
    }

    @Test fun whatWasForgottenCanBeAskedForAgain() {
        val ledger=LearningLedger(factStamps=listOf(FactStamp("Lokasi",2,10L,forgotten=true)))
        assertEquals(emptySet<String>(),protectedTopics(ledger,"ingat: aku kat Ipoh",20L,"u2",asked=true))
        assertEquals("not by an ordinary message",setOf("lokasi"),protectedTopics(ledger,"aku kat Ipoh",20L,"u2"))
        assertEquals("not by an older request",setOf("lokasi"),protectedTopics(ledger,"ingat: aku kat Ipoh",5L,"u0",asked=true))
    }

    /** One proposal through the same path as a chat turn: what it would do, the owner's answer, the write. */
    private class Turn(val outcome:OwnerMemoryChange.Outcome?,val asked:List<String>,val saved:SavedConversationContext)
    private fun turn(question:String,op:String,vararg kv:Pair<String,String>,agree:Boolean=false,start:String=notes,
        during:(SavedConversationContext)->SavedConversationContext={it},store:()->Unit={}):Turn=runBlocking {
        var context=SavedConversationContext(memoryEnabled=true,memoryNotes=start,learning=LearningLedger(pendingMemorySources=listOf("u9")))
        val asked=mutableListOf<String>()
        val learned=change(question,op,*kv,from=start)
        val outcome=learned?.let{OwnerMemoryChange({context},{rows->asked+=MemoryChange.question(rows){english,_->english};context=during(context);agree},{_,next->store();context=next})
            .apply(start,it,question,20L,"u9",AksaraMemoryProfile.revisionKind(question))}
        Turn(outcome,asked,context)
    }

    @Test fun aWrongReadingByTheModelChangesNothingUntilTheOwnerAgrees() {
        val wrong=listOf(
            Triple("ingat: aku suka kopi","replace",listOf("target" to "Kucing","value" to "kopi")) to "Kucing: Tompok → kopi",
            Triple("aku dah pindah Ipoh, tukar nama kucing kepada Oyen","replace",listOf("target" to "Alahan","value" to "Ipoh")) to "Alahan: udang → Ipoh",
            Triple("ingat: nama kucing aku Oyen","add",listOf("topic" to "Alahan","value" to "Oyen")) to "Alahan: udang → udang; Oyen",
            Triple("ingat: nama kucing aku Oyen","add",listOf("topic" to "Pekerjaan","value" to "Oyen")) to "Add Peranan: Oyen",
            Triple("ingat: kucing aku Oyen, adik aku suka teh","add",listOf("topic" to "Adik","value" to "Oyen")) to "Add Adik: Oyen")
        for((proposal,card) in wrong) {
            val (question,op,args)=proposal
            val refused=turn(question,op,*args.toTypedArray())
            assertEquals(question,listOf(card),refused.asked)
            assertEquals(question,OwnerMemoryChange.Outcome.Declined,refused.outcome)
            assertEquals("not one entry differs",notes,refused.saved.memoryNotes)
            assertEquals("and the background does not bring it back",emptyList<String>(),refused.saved.learning.pendingMemorySources)
        }
    }

    @Test fun namingAnEntryIsNotPermissionToDeleteOrChangeIt() {
        for(question in listOf("jangan lupakan Kucing","dia cakap \"lupakan kucing\"","kalau aku suruh lupakan kucing, apa jadi","lupakan kucing aku")) {
            val t=turn(question,"delete","target" to "Kucing")
            assertEquals(question,listOf("Delete Kucing: Tompok"),t.asked)
            assertEquals(question,notes,t.saved.memoryNotes)
        }
        assertEquals(notes,turn("jangan tukar nama kucing kepada Oyen","replace","target" to "Kucing","value" to "Oyen").saved.memoryNotes)
        val agreed=turn("lupakan kucing aku","delete","target" to "Kucing",agree=true)
        assertEquals(notes.lines().filterNot{"Kucing" in it},agreed.saved.memoryNotes.lines())
    }

    @Test fun anAgreedChangeTouchesOnlyThatEntry() {
        val t=turn("eh aku dah pindah, skrg duduk Ipoh. tukar ingatan kau","replace","target" to "Lokasi","value" to "Ipoh",agree=true)
        assertEquals(listOf("Lokasi: Seremban 2 → Ipoh"),t.asked)
        assertEquals(notes.replace("Seremban 2","Ipoh").lines().toSet(),t.saved.memoryNotes.lines().toSet())
        val rows=(t.outcome as OwnerMemoryChange.Outcome.Saved).rows
        assertEquals("Memory updated: Lokasi: Ipoh (before: Seremban 2)",MemoryChange.receipt(rows){english,_->english})
        assertEquals("memory.replace",MemoryChange.tool(rows))
    }

    @Test fun whatTheMessageShowsByItselfIsNotAskedAgain() {
        for((question,args) in listOf("ingat: aku duduk di Ipoh" to arrayOf("target" to "Lokasi","value" to "Ipoh"),"aku dah pindah ke Ipoh" to arrayOf("target" to "Lokasi","value" to "Ipoh"))) {
            val t=turn(question,"replace",*args)
            assertEquals(question,emptyList<String>(),t.asked);assertEquals(listOf("Ipoh"),row(t.saved.memoryNotes,"Lokasi"))
        }
        val motor=turn("ingat: motor aku Y15","add","topic" to "Motor","value" to "Y15")
        assertEquals(emptyList<String>(),motor.asked);assertEquals(listOf("Y15"),row(motor.saved.memoryNotes,"Motor"))
    }

    @Test fun onlyAStoredChangeIsReportedAsSaved() {
        val args=arrayOf("target" to "Lokasi","value" to "Ipoh");val said="skrg aku duduk Ipoh"
        assertEquals("storage refused",OwnerMemoryChange.Outcome.Failed,turn(said,"replace",*args,agree=true,store={error("disk")}).outcome)
        val moved=turn(said,"replace",*args,agree=true,during={it.copy(memoryNotes=fact+"Lokasi => Melaka")})
        assertEquals("the notes changed while the card stood",OwnerMemoryChange.Outcome.Failed,moved.outcome)
        assertEquals(fact+"Lokasi => Melaka",moved.saved.memoryNotes)
        assertEquals("switched off meanwhile",OwnerMemoryChange.Outcome.Failed,turn(said,"replace",*args,agree=true,during={it.copy(memoryEnabled=false)}).outcome)
        val claimed=Message("a1","assistant","Dah tukar!",provider="ilmu")
        val none=claimed.withMemoryReceipt("Memory was not changed by this message.",null)
        assertEquals("Dah tukar!\n\n_Memory was not changed by this message._",none.text);assertEquals(emptyList<String>(),none.toolsUsed);assertNull(none.researchStatus)
        val copied=Message("a1","assistant","Memory saved: Motor: Y15",provider="ilmu").withMemoryReceipt("Memory saved: Motor: Y15",listOf(MemoryRowChange("Motor","","Y15")))
        assertEquals("a model's copy of the words is no receipt",listOf("memory.add"),copied.toolsUsed);assertTrue(copied.text.endsWith("_Memory saved: Motor: Y15_"))
        val native=Message("a1","assistant","Memory saved: Motor: Y15",provider="aksara_local")
        assertEquals("the app's own is not repeated",native,native.withMemoryReceipt("Memory saved: Motor: Y15",null))
        assertEquals("what this message already saved is known",listOf(MemoryRowChange("Lokasi","","Ipoh")),
            MemoryChange.savedFrom(turn("ingat: aku duduk di Ipoh","replace",*args).saved,"u9"))
        val saved=claimed.withMemoryReceipt("Memory saved: Motor: Y15",listOf(MemoryRowChange("Motor","","Y15")))
        assertEquals(listOf("memory.add"),saved.toolsUsed);assertEquals("native_observation",saved.researchStatus)
    }

    @Test fun aRequestTheModelOnlyTalkedAboutIsStillSettled() {
        val said="eh aku dah pindah, skrg duduk Ipoh. tukar ingatan kau"
        fun proposal(operation:String,topic:String="Location",value:String="Ipoh")=JSONObject().put("facts",JSONArray().put(JSONObject().put("topic",topic).put("value",value)
            .put("kind","fact").put("evidence","duduk Ipoh").put("operation",operation))).toString()
        val next=AksaraMemoryProfile.suggestedUpdate(notes,said,proposal("update"),emptySet())!!
        assertEquals(listOf(MemoryRowChange("Lokasi","Seremban 2","Ipoh")),MemoryChange.rows(notes,next))
        assertFalse("so the owner is asked",AksaraMemoryProfile.evident(notes,said,next))
        assertNotNull("whatever the reader calls it, another home is a change to ask about",AksaraMemoryProfile.suggestedUpdate(notes,said,proposal("add"),emptySet()))
        assertNull("nothing changed",AksaraMemoryProfile.suggestedUpdate(notes,"aku suka duduk Ipoh",proposal("update"),emptySet()))
        assertNull("forgotten",AksaraMemoryProfile.suggestedUpdate(notes,said,proposal("update"),setOf("lokasi")))
        assertTrue("motor aku Y15" in AksaraMemoryProfile.askedToKeep(notes,"ingat: motor aku Y15")!!)
        assertNull(AksaraMemoryProfile.askedToKeep(notes,"macam mana cuaca hari ni"))
    }

    private fun fact(topic:String,value:String,evidence:String,operation:String="update")=JSONObject().put("topic",topic).put("value",value).put("kind","fact").put("evidence",evidence).put("operation",operation)
    private fun read(vararg rows:JSONObject,asked:Boolean=false)=JSONObject().put("facts",JSONArray(rows.toList())).apply{if(asked)put("asked",true)}.toString()
    /** The conversation's own maintenance, with its queue and its storage, and everything it asked the owner. */
    private inner class Kept(said:String,agree:Boolean=false,start:String=notes) {
        val user=Message("u9","user",said,at=20L);val answer=Message("a9","assistant","Dah tukar!",at=21L,provider="blockrun")
        var context=SavedConversationContext(memoryEnabled=true,memoryNotes=start,learning=LearningLedger(pendingMemorySources=listOf("u9")))
        val asked=mutableListOf<String>()
        val confirm:suspend (List<MemoryRowChange>)->Boolean={rows->asked+=MemoryChange.question(rows){e,_->e};agree}
        val commit:suspend (SavedConversationContext,SavedConversationContext)->Unit={before,next->assertEquals(before,context);context=next}
        val maintenance=ChatContextMaintenance({true},{true},kotlinx.coroutines.flow.MutableStateFlow(ChatState()),{context},{context=it},{},commit)
        fun inline(proposal:String)=runBlocking{maintenance.commitInlineOwnerFact(user.text,user.at,user.id,proposal){true}}
        /** The later background reading. Returns the proposal it read. */
        fun later(proposal:String?):String?=runBlocking{
            var seen:String?=null
            maintenance.prepareDeferredMemory(listOf(user,answer),{_,_,_->proposal},{source,reply,text->assertEquals(user.id to answer.id,source.id to reply.id);seen=text}){true}?.let{commit(it.first,it.second)}
            seen
        }
        fun settle(proposal:String?,explicit:String?=null)=runBlocking{settleMemory(context,user,explicit,user.text.takeIf{explicit==null},proposal,{e,_->e}){learned,question->
            OwnerMemoryChange({context},confirm,commit).apply(context.memoryNotes,learned,question,user.at,user.id,AksaraMemoryProfile.revisionKind(question))}}
    }

    @Test fun mentioningAnEntryBesideAnAnswerOrLaterDoesNotReplaceIt() {
        val said="Tompok sedang tidur, kopi dah sejuk";val wrong=read(fact("Kucing","kopi",said))
        assertEquals("the reading itself would",listOf(MemoryRowChange("Kucing","Tompok","kopi")),MemoryChange.rows(notes,AksaraMemoryProfile.mergeSynthesis(notes,said,wrong)))
        val beside=Kept(said);assertTrue(beside.inline(wrong));assertEquals(notes,beside.context.memoryNotes)
        val receipt=beside.settle(wrong)!!
        assertEquals("the owner decides",listOf("Kucing: Tompok → kopi"),beside.asked);assertNull(receipt.saved);assertEquals(notes,beside.context.memoryNotes)
        val later=Kept(said);assertEquals(wrong,later.later(wrong)?.let{wrong});assertEquals(notes,later.context.memoryNotes)
        val explicit=Kept(said)
        assertFalse("nothing is saved without agreement",runBlocking{explicit.maintenance.synthesizeOwnerFact(said,20L,"u9",{wrong},explicit.confirm){true}})
        assertEquals(listOf("Kucing: Tompok → kopi"),explicit.asked);assertEquals(notes,explicit.context.memoryNotes)
    }

    @Test fun aPersonGainsDetailsButNothingKnownIsReplacedUnasked() {
        val said="Mira sekarang umur 30 tahun, Mira suka teh"
        val k=Kept(said);k.inline(read(fact("Person Mira: age","30 tahun","Mira sekarang umur 30 tahun"),fact("Person Mira: about","suka teh","Mira suka teh","add")))
        assertTrue(k.context.memoryNotes,"Umur 24 tahun" in row(k.context.memoryNotes,"Individu Mira").orEmpty().single())
        val more=Kept("kawan aku Mira suka teh");more.inline(read(fact("Person Mira: about","suka teh","Mira suka teh","add")))
        assertTrue(more.context.memoryNotes,row(more.context.memoryNotes,"Individu Mira").orEmpty().single().let{"Umur 24 tahun" in it&&"Klang" in it})
    }

    @Test fun safeReadingsStillLearnAndACorrectionStillWorks() {
        val new=Kept("motor aku tu Y15 dah lama");new.inline(read(fact("Motor","Y15","motor aku tu Y15","add")))
        assertTrue(new.context.memoryNotes,"motor => Y15" in new.context.memoryNotes);assertEquals(notes.lines().size+1,new.context.memoryNotes.lines().size)
        val moved=Kept("aku dah pindah ke Ipoh");moved.inline(read(fact("Location","Ipoh","pindah ke Ipoh")))
        assertEquals("the app reads this itself",listOf("Ipoh"),row(moved.context.memoryNotes,"Lokasi"));assertEquals(emptyList<String>(),moved.asked)
        assertNull("and an ordinary message says nothing",moved.settle(read(fact("Location","Ipoh","pindah ke Ipoh"))))
    }

    @Test fun aClaimWithoutAnActionIsSettledByTheLaterReading() {
        val said="eh aku dah pindah, skrg duduk Ipoh. tukar ingatan kau";val proposal=read(fact("Location","Ipoh","duduk Ipoh"),asked=true)
        val silent=Kept(said)
        assertNull("no action and no reading: nothing is known yet",silent.settle(null))
        assertEquals("so it stays marked as waiting",listOf("u9"),silent.context.learning.pendingMemorySources)
        assertNull("also while no reader can be reached",silent.later(null));assertEquals(listOf("u9"),silent.context.learning.pendingMemorySources)
        for(agree in listOf(false,true)) {
            val k=Kept(said,agree);val seen=k.later(proposal)
            assertEquals("the background changes nothing",notes,k.context.memoryNotes)
            val receipt=k.settle(seen)!!
            assertEquals(listOf("Lokasi: Seremban 2 → Ipoh"),k.asked)
            assertEquals(listOf(if(agree)"Ipoh" else "Seremban 2"),row(k.context.memoryNotes,"Lokasi"))
            assertEquals(if(agree)"Memory updated: Lokasi: Ipoh (before: Seremban 2)" else "Not confirmed. Memory was not changed.",receipt.text)
            assertEquals(emptyList<String>(),k.context.learning.pendingMemorySources)
        }
        assertEquals("a request nothing came of","Memory was not changed by this message.",Kept("tukar ingatan kau pasal tu").settle(read(asked=true))!!.text)
        assertNull("an ordinary chat",Kept("aku penat hari ni").settle(read()))
        assertEquals("kept in the owner's words","Memory saved: motor: Y15",Kept("ingat: motor aku ialah Y15").settle(null,"ingat: motor aku ialah Y15")!!.text)
    }
}
