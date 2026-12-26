package my.aksara.nativeapp.feature.chat

import my.aksara.nativeapp.core.storage.FactStamp
import my.aksara.nativeapp.core.storage.LearningLedger
import my.aksara.nativeapp.core.storage.Message
import org.junit.Assert.*
import org.junit.Test

class MemoryUseInChatTest {
    private val name="[Pengetahuan pengguna] Identiti => Zed Contoh"
    private val called="[Pilihan pengguna] Panggilan => Zed"
    private fun dream(text:String,source:String="a1",kind:DreamingKnowledge.Kind=DreamingKnowledge.Kind.DECISION,conflict:Boolean=false)=
        DreamingKnowledge.Entry(kind,text,source,"groq",1L,conflict=conflict).row()
    private val decision="Projek Zeta kekal guna SQLite"

    @Test fun everyChatKnowsHowToAddressTheOwner() {
        for(q in listOf("hai","tulis surat cuti untuk esok","siapa nama aku"))assertTrue(q,ContextPolicy.selectMemory(name,q).contains("Zed Contoh"))
        assertEquals("",ContextPolicy.selectMemory(name,"hai",enabled=false))
    }

    @Test fun theFullNameStaysHomeWhenAFormOfAddressIsEnough() {
        assertEquals(called,ContextPolicy.selectMemory(name+"\n"+called,"hai"))
        assertTrue(ContextPolicy.selectMemory(name+"\n"+called,"apa nama penuh aku").contains("Zed Contoh"))
    }

    @Test fun anEarlierAnswerIsUsedOnlyWhenItFitsAndIsAlwaysLabelled() {
        val notes=dream(decision)
        fun ask(q:String,sources:Set<String> = setOf("a1"))=ContextPolicy.selectMemory(notes,q,dreamingSources=sources)
        assertEquals(DreamingKnowledge.DELIVERY+decision,ask("apa keputusan projek Zeta SQLite"))
        assertEquals("",ask("resipi kari ayam"))
        assertEquals("",ask("apa keputusan projek Zeta SQLite",emptySet()))
        val labelled=ContextPolicy.selectMemory(dream(decision,kind=DreamingKnowledge.Kind.FICTION,conflict=true),"projek Zeta SQLite",dreamingSources=setOf("a1"))
        assertTrue(labelled.contains("(fiction)")&&labelled.contains("(another answer disagrees)"))
    }

    @Test fun privateDeletedAndCorrectedSourcesAreNeverShared() {
        fun pair(id:String,question:String,provider:String="groq",status:String?=null)=listOf(
            Message("u$id","user",question,at=5),Message("a$id","assistant","$decision. Butiran lain menyusul.",at=6,provider=provider,researchStatus=status))
        val notes=listOf("a1","a2","a3","a4").joinToString("\n"){dream(decision+" "+it,it)}
        val archive=pair("1","Apa keputusan Zeta?")+pair("2","/local Apa keputusan Zeta?")+pair("3","Semak repo aku",status="mcp_private_request")
        val shared=DreamingKnowledge.shareableSources(notes,archive,emptyList())
        assertTrue("a1" in shared)
        assertFalse("a private connector answer","a3" in shared)
        assertFalse("no longer in the archive","a4" in shared)
        assertEquals(emptySet<String>(),DreamingKnowledge.shareableSources(notes,pair("1","Apa keputusan Zeta?"),listOf(FactStamp("Zeta",2,100L))))
    }

    @Test fun backgroundReadingCannotReplaceWhatTheOwnerTyped() {
        val ledger=LearningLedger(factStamps=listOf(FactStamp("Lokasi",1,10L),FactStamp("Umur",1,10L,sourceMessageId="u1")))
        assertEquals(setOf("lokasi"),protectedTopics(ledger,"aku tinggal di Ipoh",20L,"u2"))
        assertEquals(emptySet<String>(),protectedTopics(ledger,"sebenarnya aku tinggal di Ipoh",20L,"u2"))
        assertEquals(emptySet<String>(),protectedTopics(ledger,"aku tinggal di Ipoh",20L,"u2",asked=true))
        assertEquals(setOf("lokasi","umur"),protectedTopics(ledger,"sebenarnya aku tinggal di Ipoh",5L,"u0"))
    }
}
