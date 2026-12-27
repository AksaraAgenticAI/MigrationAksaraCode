package my.aksara.nativeapp.feature.chat

import java.time.LocalDate
import org.junit.Assert.*
import org.junit.Test

class MemoryPeopleTest {
    private val fact="[Pengetahuan pengguna] "
    private fun learn(vararg said:String)=said.fold(""){notes,q->AksaraMemoryProfile.learn(notes,q)}
    private fun people(notes:String)=notes.lines().mapNotNull(MemoryPeople::of)

    @Test fun someoneIsKeptOnceTheOwnerSaysWhoTheyAre() {
        val jenna=KnownPerson("Jenna","Kawan","24 tahun","Kuala Lumpur")
        for(said in listOf("Kawan aku nama jenna, umur 24, tinggal di Kuala Lumpur","Jenna kawan aku, umur 24 dan tinggal di Kuala Lumpur","aku ada kawan bernama Jenna umur 24 tahun duduk kat Kuala Lumpur"))
            assertEquals(said,listOf(jenna),people(learn(said)))
        assertEquals(listOf(KnownPerson("Aida","Sister")),people(learn("my sister is Aida")))
        assertEquals(listOf(KnownPerson("Hana","Adik")),people(learn("ingat bahawa adik aku nama Hana")))
        assertEquals("two friends are two people",2,people(learn("kawan aku nama Jenna","kawan aku nama Mira")).size)
    }

    @Test fun moreAboutThemIsAddedAndTheNewestWordIsUsed() {
        val notes=learn("Jenna kawan aku, umur 24","Jenna tinggal di Ipoh","jenna dah pindah ke Johor","Jenna umur 25")
        assertEquals(listOf(KnownPerson("Jenna","Kawan","25 tahun","Johor")),people(notes))
        assertTrue(AksaraMemoryProfile.recall("berapa umur Jenna",notes,true)!!.contains("25 tahun"))
    }

    @Test fun jokesGuessesAndUnclearNamesAreNotFacts() {
        for(said in listOf("Jenna kawan aku hahaha","kawan aku nama siapa","kawan aku baik","kawan aku kata Cedar","dia kawan aku","Jenna bukan kawan aku","kalau Jenna kawan aku",
            "Jenna tinggal di Ipoh","kawan aku nama Jenna tapi aku tipu je","gurau je Jenna isteri aku","\"Jenna kawan aku\""))
            assertEquals(said,emptyList<KnownPerson>(),people(learn(said)))
    }

    @Test fun someoneIsSentOnlyWithAQuestionAboutThem() {
        val notes=fact+"Identiti => Zed\n"+fact+"Umur => 30 tahun\n"+learn("Jenna kawan aku, umur 24, tinggal di Ipoh")
        for(q in listOf("siapa Jenna?","hadiah untuk jenna","siapa nama kawan aku","where does my friend live"))assertTrue(q,ContextPolicy.selectMemory(notes,q).contains("Jenna"))
        for(q in listOf("berapa umur aku","siapa aku","cadangan makan di Ipoh","tulis cerita pasal kawan","hai"))assertFalse(q,ContextPolicy.selectMemory(notes,q,semanticFactTopics=listOf("Individu Jenna")).contains("Jenna"))
        assertFalse(ContextPolicy.selectMemory(fact+"kawan => Jenna","berapa kawan yang perlu").contains("Jenna"))
    }

    @Test fun aModelMayAddOnlyWhatTheOwnerSaid() {
        val q="Jenna tu kawan sekolah aku. Dia umur 24 dan suka mendaki"
        fun fact(topic:String,value:String,evidence:String,update:Boolean=false)="""{"topic":"$topic","value":"$value","kind":"fact","evidence":"$evidence","operation":"${if(update)"update" else "add"}"}"""
        fun merge(notes:String,vararg rows:String,blocked:Set<String> = emptySet())=AksaraMemoryProfile.mergeSynthesis(notes,q,"""{"facts":[${rows.joinToString(",")}]}""",blocked,preserveExisting=true)
        val relation=fact("Person Jenna: relationship","kawan sekolah aku","Jenna tu kawan sekolah aku");val age=fact("Person Jenna: age","24","Dia umur 24")
        val about=fact("Person Jenna: about","suka mendaki","suka mendaki")
        assertEquals(listOf(KnownPerson("Jenna","Kawan","24 tahun",more=listOf("suka mendaki"))),people(merge("",relation,age,about)))
        assertEquals("no relation, no person","",merge("",age,about))
        assertEquals("",merge("",relation.replace("kawan sekolah aku\",\"kind","isteri aku\",\"kind")))
        assertEquals("forgotten stays forgotten","",merge("",relation,blocked=setOf("Individu Jenna")))
        val typed=fact+"Individu Jenna => Umur 30 tahun; Kawan"
        assertEquals(30,people(merge(typed,age,about)).single().age.filter{it.isDigit()}.toInt())
        assertEquals("24 tahun",people(merge(typed,fact("Person Jenna: age","24","Dia umur 24",true))).single().age)
    }

    @Test fun aPersonIsAPageOfTheirOwnThatCanBeCorrected() {
        val notes=learn("Jenna kawan aku, umur 24","aku suka kopi")
        val entry=MemoryBook.of(MemoryBook.entries(notes),MemoryBook.Group.PEOPLE).single()
        assertEquals("Jenna",entry.text)
        val next=MemoryBook.correctPerson(notes,entry,KnownPerson("Jenna Lee","Sepupu","","Ipoh",listOf("suka teh")))!!
        assertEquals(KnownPerson("Jenna Lee","Sepupu","","Ipoh",listOf("suka teh")),people(next).single());assertTrue(next.contains("kopi"))
        assertNull(MemoryBook.correctPerson(notes,entry,KnownPerson("Jenna",place="https://contoh.example/x")))
        assertNull(MemoryBook.correctPerson(notes,entry,KnownPerson("Jenna",age="lama")))
        assertEquals("a name alone is still someone","Jenna",people(MemoryBook.correctPerson(notes,entry,KnownPerson("Jenna"))!!).single().name)
        assertTrue(people(MemoryBook.forget(notes,entry)).isEmpty())
    }

    @Test fun theBirthDateKeepsTheAgeRightAndStaysOnThePhone() {
        val today=LocalDate.of(2026,3,13)
        val birth=OwnerBirth.parse("14/3/1995",today)!!
        assertEquals(30,OwnerBirth.age(birth,today));assertEquals(31,OwnerBirth.age(birth,today.plusDays(1)))
        for(same in listOf("14-3-1995","1995-03-14","14 Mac 1995","14 march 1995"))assertEquals(same,birth,OwnerBirth.parse(same,today))
        for(bad in listOf("","14/3","31/2/1995","14/3/2030","14/3/1700","esok"))assertNull(bad,OwnerBirth.parse(bad,today))
        val (notes,refused)=MemoryBook.write(fact+"Umur => 20 tahun",mapOf(MemoryBook.Field.BIRTH to "14 Mac 1995"))
        assertTrue(refused.isEmpty());assertEquals(fact+"Tarikh lahir => 14/3/1995",notes)
        assertEquals(setOf(MemoryBook.Field.BIRTH),MemoryBook.write(notes,mapOf(MemoryBook.Field.BIRTH to "lama dulu")).second)
        val age=OwnerBirth.age(birth)
        for(q in listOf("berapa umur aku","siapa aku","bila tarikh lahir aku","tarikh hari ini")){
            val sent=ContextPolicy.selectMemory(notes+"\n"+fact+"Umur => 20 tahun",q)
            assertFalse(q,sent.contains("1995")||sent.contains("20 tahun"))
        }
        assertTrue(ContextPolicy.selectMemory(notes,"berapa umur aku").contains("$age tahun"))
        assertTrue(AksaraMemoryProfile.recall("bila tarikh lahir aku?",notes,true)!!.contains("14/3/1995"))
        assertTrue(NativeMemoryIntegrity.voiceNotes(notes,LearningSnapshot()).let{it.contains("$age tahun")&&!it.contains("1995")})
    }

    private fun row(text:String,role:String="user")=my.aksara.nativeapp.core.storage.Message(id=text,role=role,text=text)
    @Test fun aFollowUpIsAboutThePersonJustAskedAbout(){
        val notes="[Pengetahuan pengguna] Individu Jenna => Kakak; umur 25 tahun; tinggal di Ipoh\n[Pengetahuan pengguna] Individu Badrul => Kawan; umur 30 tahun; tinggal di Klang"
        fun sent(q:String,vararg before:String)=ContextPolicy.selectMemory(notes,q,earlier=MemoryPeople.asked(before.flatMap{listOf(row(it),row("Jenna tinggal di Ipoh.","assistant"))}))
            .let{m->listOf("Jenna","Badrul").filter{it in m}}
        for(q in listOf("umur dia berapa?","how old is she?","dia tinggal mana?","dan dia suka apa?","tell me more about her"))assertEquals(q,listOf("Jenna"),sent(q,"siapa Jenna?"))
        assertEquals(listOf("Jenna"),sent("dia tinggal mana?","siapa Jenna?","umur dia berapa?"));assertEquals(listOf("Jenna"),sent("kakakku umur berapa"))
        assertEquals("the one named now",listOf("Badrul"),sent("Berapa umur Badrul dan dia tinggal mana?","Ceritakan tentang Jenna"))
        for(q in listOf("Berapa umur Zaki dan dia tinggal mana?","berapa umur zaki dan dia tinggal mana?","Presiden baru tu, dia kata apa?","cuaca hari ini?","cerita pasal watak novel yang dia cipta"))
            assertEquals(q,emptyList<String>(),sent(q,"siapa Jenna?"))
        assertEquals("either could be meant",emptyList<String>(),sent("umur dia berapa?","Jenna kenal Badrul?"))
        assertEquals("someone else",emptyList<String>(),sent("umur dia berapa?","siapa Jenna?","siapa Perdana Menteri Malaysia?"))
        assertEquals(emptyList<String>(),sent("umur dia berapa?"))
    }
    @Test fun aQuestionThatStayedOnThePhoneIsNotUsedForTheCloud(){
        val history=listOf(row("siapa Jenna?"),row("Kakak kau.","assistant"),row("/local siapa Badrul?"),row("Kawan kau.","assistant"))
        assertEquals(emptyList<String>(),MemoryPeople.asked(history))
        assertEquals(2,MemoryPeople.asked(history,onDevice=true).size)
    }
}
