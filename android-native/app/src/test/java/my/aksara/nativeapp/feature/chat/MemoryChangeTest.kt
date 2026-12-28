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

    @Test fun aBackgroundReadingChangesOnlyWhatTheMessageNames() {
        fun read(said:String,value:String,evidence:String,operation:String="update")=AksaraMemoryProfile.mergeSynthesis(notes,said,JSONObject().put("facts",JSONArray().put(
            JSONObject().put("topic","Location").put("value",value).put("kind","fact").put("evidence",evidence).put("operation",operation))).toString())
        assertEquals("the background cannot ask, so it changes nothing",listOf("Seremban 2"),row(read("skrg aku duduk Ipoh","Ipoh","duduk Ipoh"),"Lokasi"))
        assertEquals("unless the message names it",listOf("Ipoh"),row(read("sekarang lokasi aku Ipoh","Ipoh","lokasi aku Ipoh"),"Lokasi"))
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
        assertEquals("shown once",none,none.withMemoryReceipt("Memory was not changed by this message.",null))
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
        assertNull("a new fact is no change",AksaraMemoryProfile.suggestedUpdate(notes,said,proposal("add"),emptySet()))
        assertNull("nothing changed",AksaraMemoryProfile.suggestedUpdate(notes,"aku suka duduk Ipoh",proposal("update"),emptySet()))
        assertNull("forgotten",AksaraMemoryProfile.suggestedUpdate(notes,said,proposal("update"),setOf("lokasi")))
        assertTrue("motor aku Y15" in AksaraMemoryProfile.askedToKeep(notes,"ingat: motor aku Y15")!!)
        assertNull(AksaraMemoryProfile.askedToKeep(notes,"macam mana cuaca hari ni"))
    }
}
