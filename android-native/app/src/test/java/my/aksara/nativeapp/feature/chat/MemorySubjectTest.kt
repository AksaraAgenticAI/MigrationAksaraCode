package my.aksara.nativeapp.feature.chat

import org.junit.Assert.*
import org.junit.Test

class MemorySubjectTest {
    private val fact="[Pengetahuan pengguna] "
    private fun of(name:String,q:String,value:String,relation:Boolean=false,evidence:String=q)=MemorySubject.isOf(name,q,evidence,value,relation)

    @Test fun aValueBelongsToThePersonItIsSaidOf() {
        for((q,value) in listOf("Jenna kawan aku. Dia umur 24" to "24","Jenna umur 24" to "24","Jenna kawan aku, umur 24 dan tinggal di Ipoh" to "Ipoh","Jenna kawan aku, umur 24 dan tinggal di Ipoh" to "24",
            "Kawan aku Jenna umur 24" to "24","kawan aku jenna umur 24" to "24","aku ada kawan bernama Jenna umur 24" to "24","Jenna is my friend. She lives in Kuala Lumpur" to "Kuala Lumpur",
            "My sister Jenna is 24" to "24","Umur Jenna 24" to "24","Jenna Lim umur 24" to "24","Semalam aku jumpa Jenna. Dia umur 24" to "24","Jenna dan Mira tinggal di Ipoh" to "Ipoh",
            "Mira umur 25. Jenna umur 24" to "24","Jenna tinggal di Ipoh, umur 24" to "24","Jenna kawan aku. Dia suka mendaki" to "suka mendaki"))assertTrue("$q → $value",of("Jenna",q,value))
        for(q in listOf("Jenna kawan aku","Kawan aku Jenna","Jenna tu kawan sekolah aku","my friend Jenna","Jenna baru pindah. Dia kawan aku","Jenna dan Mira kawan aku"))
            assertTrue(q,of("Jenna",q,if("friend" in q)"friend" else "kawan",true))
    }

    @Test fun aValueOfSomeoneElseIsNotTheirs() {
        for((q,value) in listOf("Jenna kawan aku. Mira umur 25 tahun" to "25","jenna kawan aku. mira umur 25" to "25","Jenna kawan aku, mira umur 25" to "25","Jenna kawan aku. Aku umur 30" to "30",
            "Jenna kawan aku. Adik dia umur 10" to "10","Kakak Jenna umur 30" to "30","Jenna's brother is 24" to "24","Jenna ada adik umur 10" to "10","Mira lebih muda dari Jenna, umur 20" to "20",
            "Jenna dan Mira kawan aku. Dia umur 25" to "25","Mira umur 25, kawan Jenna" to "25","Jenna kawan aku. Mira pun. Dia umur 25" to "25","Jenna bukan umur 25" to "25",
            "Jenna tahu aku umur 30" to "30","Aku jumpa Jenna, umur 30" to "30","Adik aku sakit. Jenna datang. Adik aku umur 10" to "10"))assertFalse("$q → $value",of("Jenna",q,value))
        for(q in listOf("Jenna kawan Mira","Mira kawan aku, Jenna tak kenal","Jenna bukan kawan aku","Jenna kawan adik aku","Dia kawan aku","adik aku punya kawan Jenna"))assertFalse(q,of("Jenna",q,"kawan",true))
        assertFalse("only the quoted place counts",of("Jenna","Jenna ada 25 kucing. Mira umur 25","25",evidence="Mira umur 25"))
    }

    @Test fun theOwnersAgeAndPlaceAreTheirOwn() {
        fun own(q:String,value:String,self:String="")=MemorySubject.isOwners(q,q,value,self)
        for((q,value) in listOf("Aku umur 30" to "30","umur aku 30" to "30","My age is 30" to "30","Umur 30, tinggal di Ipoh" to "30","Aku kawan Jenna, umur 30" to "30","Nama penuh Zed Contoh" to "Zed Contoh","nama Ari duk Klang" to "Ari",
            "Jenna kawan aku. Aku tinggal di Ipoh" to "Ipoh"))assertTrue("$q → $value",own(q,value))
        assertTrue(own("Zed umur 30","30","Zed"))
        for((q,value) in listOf("Mira umur 25" to "25","mira umur 25" to "25","Mira duk Klang" to "Klang","Jenna kawan aku, umur 24" to "24","adik aku umur 10" to "10","Jenna kawan aku. Dia tinggal di Ipoh" to "Ipoh","Nama kawan aku Jenna" to "Jenna"))assertFalse("$q → $value",own(q,value))
    }

    @Test fun aModelCannotMoveAFactToSomeoneElse() {
        fun row(topic:String,value:String,evidence:String)="""{"topic":"$topic","value":"$value","kind":"fact","evidence":"$evidence","operation":"add"}"""
        fun merge(q:String,vararg rows:String)=AksaraMemoryProfile.mergeSynthesis("",q,"""{"facts":[${rows.joinToString(",")}]}""",preserveExisting=true)
        val q="Jenna kawan aku. Mira umur 25 tahun."
        val friend=row("Person Jenna: relationship","kawan aku","Jenna kawan aku")
        assertEquals(KnownPerson("Jenna","Kawan"),MemoryPeople.of(merge(q,friend,row("Person Jenna: age","25 tahun","Mira umur 25 tahun"))))
        assertEquals("a wider quotation is no way around it",KnownPerson("Jenna","Kawan"),MemoryPeople.of(merge(q,friend,row("Person Jenna: age","25 tahun","Jenna kawan aku. Mira umur 25 tahun"))))
        assertEquals("nor is the owner that old","",merge(q,row("Umur","25 tahun","Mira umur 25 tahun")))
        assertEquals(fact+"Umur => 30 tahun",merge("Aku umur 30 tahun dan suka lepak dengan kawan lama aku",row("Umur","30 tahun","Aku umur 30 tahun")))
    }

    /** A proposal that quotes nothing is held to the same rule: whose fact it is, is then read from the whole message. */
    @Test fun aProposalWithoutEvidenceIsNoWayAroundTheOwner() {
        fun merge(q:String,topic:String,value:String,evidence:String,kind:String)=AksaraMemoryProfile.mergeSynthesis("",q,"""{"facts":[{"topic":"$topic","value":"$value"$kind$evidence}]}""",preserveExisting=true)
        for(evidence in listOf("",""","evidence":""""",""","evidence":"  """",""","evidence":null"""))for(kind in listOf("",""","kind":"fact"""")) {
            fun kept(q:String,topic:String,value:String)=merge(q,topic,value,evidence,kind)
            for((q,topic,value) in listOf(
                Triple("Mira umur 25 tahun","Umur","25 tahun"),
                Triple("Jenna kawan aku, umur 24 tahun","Umur","24 tahun"),
                Triple("Jenna kawan aku. Lokasi dia di Ipoh","Lokasi","Ipoh"),
                Triple("Aku ada 25 tahun lagi nak bayar rumah. Mira umur 25 tahun","Umur","25 tahun")))
                assertEquals("$q $evidence$kind","",kept(q,topic,value))
            assertEquals(evidence,fact+"Umur => 30 tahun",kept("Umur aku 30 tahun","Umur","30 tahun"))
        }
    }
}
