package my.aksara.nativeapp.feature.chat

import kotlinx.coroutines.runBlocking
import my.aksara.nativeapp.core.embedding.EmbeddingPurpose
import my.aksara.nativeapp.core.embedding.TextEmbeddingRuntime
import my.aksara.nativeapp.core.storage.DreamRecord
import my.aksara.nativeapp.core.storage.LearningLedger
import my.aksara.nativeapp.core.storage.Message
import my.aksara.nativeapp.core.storage.SavedConversationContext
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

/** What was learned is kept, however much there is of it. */
class MemoryWithoutLimitsTest {
    private fun note(n:Int,text:String="Nota $n: perkara nombor $n disimpan sepenuhnya.")=
        DreamingKnowledge.Entry(DreamingKnowledge.Kind.KNOWLEDGE,text,"answer-$n","groq",n.toLong(),slot="nota $n")

    @Test fun thousandsOfNotesAreAllKeptAndStayQuick() {
        val notes=DreamingKnowledge.merge("[Pengetahuan pengguna] Lokasi => Selangor",(1..5_000).map(::note),emptySet())
        val started=System.nanoTime()
        val next=DreamingKnowledge.merge(notes,listOf(note(5_001),note(7)),emptySet())
        val entries=MemoryBook.entries(next)
        val took=(System.nanoTime()-started)/1_000_000
        assertEquals(5_001,entries.count{it.dream!=null})
        assertTrue(next.startsWith("[Pengetahuan pengguna] Lokasi => Selangor"))
        assertTrue("$took ms",took<2_000)
        val saved=SavedConversationContext.decode(JSONObject(SavedConversationContext(memoryNotes=next).encode().toString()))
        assertEquals(next,saved.memoryNotes)
    }

    @Test fun waitingAnswersAndTheWholeHistoryOfDreamsSurviveStorage() {
        val waiting=(1..300).map{"a$it"}
        val dreams=(1..200L).map{DreamRecord(it,1,1,0,added=(1..90).map{n->"%016x".format(it*1000+n)})}
        val read=LearningLedger.decode(JSONObject(LearningLedger(pendingDreamingAnswers=waiting,dreams=dreams).encode().toString()))
        assertEquals(waiting,read.pendingDreamingAnswers)
        assertEquals(dreams,read.dreams)
    }

    @Test fun aLongSentenceIsKeptWholeAndCanBeCorrectedWithoutBeingCut() {
        val long="Transaksi SQLite "+"menggabungkan beberapa tulisan menjadi satu operasi, ".repeat(20)+"dan semuanya berjaya atau gagal bersama."
        assertTrue(long in DreamingPassages.collect(long).map{it.text})
        val notes=DreamingKnowledge.merge("",listOf(note(1,long)),emptySet())
        assertEquals(long,DreamingKnowledge.decode(notes)!!.text)
        val corrected=MemoryBook.correct(notes,MemoryBook.entries(notes).single(),"$long Betul.")!!
        assertTrue(corrected.endsWith("$long Betul."))
    }

    @Test fun everythingSaidAboutAPersonIsKept() {
        val about=(1..12).map{"suka perkara yang ke-$it dan selalu menceritakannya"}
        val notes=about.fold(""){notes,more->MemoryPeople.merge(notes,KnownPerson("Jenna","Kawan","","",listOf(more)))}
        assertEquals(about,MemoryPeople.of(notes.lines().single())!!.more)
    }

    @Test fun aLongAnswerThatIsInterruptedGoesOnWhereItWas()=runBlocking {
        var calls=0
        val runtime=object:TextEmbeddingRuntime {
            override fun embed(text:String,purpose:EmbeddingPurpose):FloatArray {calls++
                return if(text in DreamingKnowledge.Kind.DISCARD.examples)floatArrayOf(0f,1f) else floatArrayOf(1f,0f)}
            override fun close(){}
        }
        val engine=DreamingKnowledge.Extractor(runtime)
        val answer=Message("a1","assistant",(1..12).joinToString("\n"){"Perkara $it: penerangan lengkap tentang perkara nombor $it."},at=1,provider="groq")
        var asked=0
        val whole=DreamingKnowledge.Extractor(runtime).extract(DreamingKnowledge.Turn(answer,"",""),{asked++;true})
        val full=calls
        // Stopped one step before the end, it has nearly nothing left to do.
        calls=0;var left=asked-1
        val stopped=runCatching{engine.extract(DreamingKnowledge.Turn(answer,"",""),{left-->0})}
        assertTrue(stopped.exceptionOrNull() is InterruptedException)
        assertEquals(whole,engine.extract(DreamingKnowledge.Turn(answer,"",""),{true}))
        assertEquals(full,calls)
    }
}
