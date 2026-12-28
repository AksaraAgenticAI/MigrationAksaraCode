package my.aksara.nativeapp.feature.chat

import my.aksara.nativeapp.core.storage.FactStamp
import my.aksara.nativeapp.core.storage.LearningLedger
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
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
        val along=change("aku dah pindah Ipoh dengan Mira, tukar ingatan kau","replace","target" to "Lokasi","value" to "Ipoh")
        assertEquals("others may be mentioned in passing",listOf("Ipoh"),row(along,"Lokasi"))
        assertEquals("and stay as they are",row(notes,"Individu Mira"),row(along,"Individu Mira"))
        assertNull("not the owner's word",change("aku dah pindah, tukar ingatan kau","replace","target" to "Lokasi","value" to "Ipoh"))
        assertNull("no such entry",change("skrg duduk Ipoh","replace","target" to "Rumah kedua","value" to "Ipoh"))
        assertNull("part of a word is not the word",change("aku suka Ipohmali","replace","target" to "Lokasi","value" to "Ipoh"))
        assertNull("that is where the friend lives",change("kawan aku duduk Ipoh, ingat tau","replace","target" to "Lokasi","value" to "Ipoh"))
        assertNull("that is where the friend lives",change("kawan aku duduk Ipoh, ingat tau","add","topic" to "Lokasi","value" to "Ipoh"))
    }

    @Test fun whatTheOwnerNamesIsTheOnlyThingThatChanges() {
        val question="tukar nama kucing kepada Oyen"
        assertEquals(listOf("Oyen"),row(change(question,"replace","target" to "Kucing","value" to "Oyen"),"Kucing"))
        assertNull(change(question,"replace","target" to "Lokasi","value" to "Oyen"))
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

    @Test fun aBackgroundReadingUpdatesWhatTheOwnerSaysHasChanged() {
        fun read(said:String,value:String,evidence:String,operation:String="update")=AksaraMemoryProfile.mergeSynthesis(notes,said,JSONObject().put("facts",JSONArray().put(
            JSONObject().put("topic","Location").put("value",value).put("kind","fact").put("evidence",evidence).put("operation",operation))).toString())
        assertEquals(listOf("Ipoh"),row(read("skrg aku duduk Ipoh","Ipoh","duduk Ipoh"),"Lokasi"))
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
}
