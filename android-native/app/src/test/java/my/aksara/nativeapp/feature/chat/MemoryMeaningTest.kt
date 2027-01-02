package my.aksara.nativeapp.feature.chat

import kotlinx.coroutines.runBlocking
import my.aksara.nativeapp.core.embedding.EmbeddingPurpose
import my.aksara.nativeapp.core.embedding.TextEmbeddingRuntime
import my.aksara.nativeapp.core.storage.*
import my.aksara.nativeapp.feature.backup.BackupMerge
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

/** How topics, ideas and recall by meaning are put together. The word-counting model here stands in for E5; how well the
 * real one does is measured in ci/memory_meaning_fixtures.py. */
class MemoryMeaningTest {
    private class Words:TextEmbeddingRuntime {
        var calls=0
        override fun embed(text:String,purpose:EmbeddingPurpose):FloatArray {calls++
            return FloatArray(4096).also{vector->text.lowercase().split(Regex("\\W+")).filter{it.length>2}.forEach{vector[Math.floorMod(it.hashCode(),4096)]+=1f};vector[0]+=.1f}}
        override fun close(){}
    }
    private class Index:VectorIndex {
        val rows=LinkedHashMap<String,Triple<String,FloatArray,String>>()
        override fun upsert(sourceId:String,modelVersion:String,vector:FloatArray)=upsert(sourceId,modelVersion,vector,"")
        override fun upsert(sourceId:String,modelVersion:String,vector:FloatArray,content:String){rows[VectorMath.sourceHash(sourceId)]=Triple(modelVersion,VectorMath.normalized(vector),content)}
        override fun contents(modelVersion:String)=rows.filterValues{it.first==modelVersion}.mapValues{it.value.third}
        override fun vector(sourceId:String,modelVersion:String)=rows[VectorMath.sourceHash(sourceId)]?.takeIf{it.first==modelVersion}?.second
        override fun deleteHashes(sourceHashes:Collection<String>)=sourceHashes.count{rows.remove(it)!=null}
        override fun search(query:FloatArray,modelVersion:String,limit:Int)=rows.filterValues{it.first==modelVersion}
            .map{VectorMatch(it.key,VectorMath.cosineNormalized(VectorMath.normalized(query),it.value.second))}.sortedByDescending{it.similarity}.take(limit)
        override fun deleteSource(sourceId:String)=if(rows.remove(VectorMath.sourceHash(sourceId))!=null)1 else 0
        override fun retainModelVersions(modelVersions:Set<String>)=0
        override fun clear()=rows.size.also{rows.clear()}
    }
    private fun note(text:String,source:String,kind:DreamingKnowledge.Kind=DreamingKnowledge.Kind.KNOWLEDGE)=
        DreamingKnowledge.Entry(kind,text,source,"groq",1,slot="")
    private fun chat(vararg rows:Pair<String,String>)=rows.flatMapIndexed{at,(question,answer)->listOf(
        Message("u$at","user",question,at=at*2L+1),Message("a$at","assistant",answer,at=at*2L+2,provider="groq"))}
    private suspend fun settle(engine:UnifiedContextEngine,notes:String,asked:Map<String,String>){
        repeat(500){if(engine.prepareMeanings(notes,asked).remaining==0)return}
        fail("never finished")
    }

    @Test fun everySubjectHasANameAndQuestionsInBothLanguages() {
        assertEquals(MemoryMeaning.SUBJECTS.size,MemoryMeaning.SUBJECTS.map{it.id}.distinct().size)
        MemoryMeaning.SUBJECTS.dropLast(1).forEach{assertTrue(it.id,it.english.isNotBlank()&&it.malay.isNotBlank()&&it.examples.size==8)}
        assertNull(MemoryMeaning.subject(MemoryMeaning.SUBJECTS.last().id))
    }

    @Test fun preparingGoesOnWhereItStoppedAndIsDoneOncePerModel() {
        val kept=HashMap<String,FloatArray>();val model=Words()
        val meaning=MemoryMeaning(model,kept::get,kept::put)
        var left=5
        assertFalse(meaning.prepare{left-->0});assertEquals(5,model.calls)
        assertTrue(meaning.prepare());val all=model.calls
        assertTrue(MemoryMeaning(model,kept::get,kept::put).prepare());assertEquals(all,model.calls)
    }

    @Test fun ownIdeasAreKeptAndRequestsAreNot() {
        val meaning=MemoryMeaning(Words()).apply{prepare()}
        fun ideas(text:String)=DreamingKnowledge.ideas(Message("u1","user",text,at=5),meaning::isIdea).map{it.text}
        assertEquals(listOf("aku terfikir nak buat satu aplikasi sendiri."),ideas("aku terfikir nak buat satu aplikasi sendiri. tolong buat aplikasi untuk aku"))
        assertEquals(emptyList<String>(),ideas("macam mana nak buka kedai"))
        val one=DreamingKnowledge.ideas(Message("u1","user","aku terfikir nak buat satu aplikasi sendiri",at=5),meaning::isIdea).single()
        assertEquals(DreamingKnowledge.Kind.IDEA to "u1",one.kind to one.source)
        assertEquals(emptyList<DreamingKnowledge.Entry>(),DreamingKnowledge.ideas(Message("a1","assistant","aku terfikir nak buat satu aplikasi sendiri",at=5),meaning::isIdea))
        // A pasted page is not what the owner said.
        assertEquals(emptyList<String>(),ideas((1..40).joinToString("\n"){"aku terfikir nak buat satu aplikasi sendiri $it"}))
    }

    @Test fun anIdeaIsNeverAFactCanBeCorrectedAndStaysForgotten() {
        val idea=note("aku terfikir nak buat satu aplikasi sendiri","u0",DreamingKnowledge.Kind.IDEA)
        val notes=DreamingKnowledge.merge("[Pengetahuan pengguna] Lokasi => Selangor",listOf(idea),emptySet())
        val entry=MemoryBook.entries(notes).single{it.idea}
        assertEquals(MemoryBook.Group.IDEAS,entry.group)
        val archive=chat("aku terfikir nak buat satu aplikasi sendiri" to "Menarik.")
        val sources=DreamingKnowledge.shareableSources(notes,archive,emptyList())
        assertEquals(setOf("u0"),sources)
        assertEquals(DreamingKnowledge.IDEA_DELIVERY+idea.text,ContextPolicy.selectMemory(notes,"aplikasi sendiri yang aku terfikir",dreamingSources=sources).lines().last())
        assertEquals(listOf(MemoryBook.ref(entry)),MemoryBook.used(notes,DreamingKnowledge.IDEA_DELIVERY+idea.text))
        assertTrue(MemoryBook.entries(MemoryBook.correct(notes,entry,"aku nak buat dua aplikasi sendiri")!!).any{it.idea&&it.text=="aku nak buat dua aplikasi sendiri"})
        val without=MemoryBook.forget(notes,entry)
        assertEquals(without,DreamingKnowledge.merge(without,listOf(idea),DreamingKnowledge.deletedKeys(notes,without).toSet()))
    }

    @Test fun notesAreFoundByMeaningAndTheirTopicsAreKeptBesideThem()=runBlocking {
        val index=Index();val engine=UnifiedContextEngine(index,Words(),"words",null)
        val archive=chat("how often should I water basil" to "Kemangi: siram dua hari sekali.","what makes jazz different from blues" to "Jazz: more complex harmony.")
        val notes=DreamingKnowledge.merge("[Pengetahuan pengguna] Lokasi => Selangor",
            listOf(note("Kemangi: siram dua hari sekali","a0"),note("Jazz: more complex harmony","a1")),emptySet())
        val asked=mapOf("a0" to archive[0].text,"a1" to archive[2].text)
        assertNull(engine.subjects(notes))
        settle(engine,notes,asked)
        val topics=engine.subjects(notes)!!
        val (basil,jazz)=MemoryBook.entries(notes).filter{it.dream!=null}
        assertEquals("gardening",topics[MemoryBook.subjectRef(basil)]);assertEquals("music",topics[MemoryBook.subjectRef(jazz)])
        val found=engine.retrieve(emptyList(),"how often should I water basil",notes,true,semanticMessages=archive).answerNotes
        assertEquals(listOf(basil.text),found)
        // Its own words share nothing with the question: only the meaning finds it.
        assertTrue(DreamingKnowledge.relevant(notes,"how often should I water basil",setOf("a0","a1")).isEmpty())
        assertEquals(listOf(DreamingKnowledge.DELIVERY+basil.text),DreamingKnowledge.relevant(notes,"how often should I water basil",setOf("a0","a1"),found))
        // A note from a chat that may not be shared is never sent, however near it is.
        assertTrue(DreamingKnowledge.relevant(notes,"how often should I water basil",setOf("a1"),found).isEmpty())
        val without=MemoryBook.forget(notes,basil)
        val before=index.rows.size
        settle(engine,without,asked)
        assertEquals(before-1,index.rows.size);assertFalse(MemoryBook.subjectRef(basil) in engine.subjects(without)!!)
    }

    @Test fun asManyNotesGoAsAreAboutTheQuestionAndFit() {
        val rows=(1..40).map{note("Kompos $it: bahan hijau dan perang disusun berlapis-lapis nombor $it","a$it")}
        val notes=DreamingKnowledge.merge("",rows,emptySet());val sources=rows.map{it.source}.toSet()
        fun sent(near:List<String>,room:Int)=ContextPolicy.selectMemory(notes,"macam mana nak buat kompos",dreamingSources=sources,nearAnswers=near,availableChars=room).lines().filter{it.isNotBlank()}
        assertEquals(12,sent(rows.take(12).map{it.text},8_000).count{line->rows.take(12).any{line.endsWith(it.text)}})
        assertTrue(sent(rows.map{it.text},500).let{it.isNotEmpty()&&it.sumOf(String::length)<=500})
    }

    @Test fun closeNotesAreMutualAndNotAboutDifferentThings() {
        fun unit(vararg x:Float)=VectorMath.normalized(floatArrayOf(*x))
        val rows=listOf("a" to unit(1f,0f,0f),"b" to unit(.9f,.2f,0f),"c" to unit(0f,0f,1f))
        assertEquals(listOf(setOf("a","b")),MemoryMeaning.close(rows,emptyMap()).map{setOf(it.first,it.second)})
        assertEquals(emptyList<Any>(),MemoryMeaning.close(rows,mapOf("a" to "music","b" to "gardening")))
        // A crowd of notes that are all alike does not become a web.
        val crowd=(1..60).map{"$it" to unit(1f,it/100f,(it%7)/50f)}
        val links=MemoryMeaning.close(crowd,emptyMap())
        assertTrue((1..60).all{n->links.count{it.first=="$n"||it.second=="$n"}<=3})
    }

    @Test fun topicsIdeasAndUnlimitedNotesSurviveStorageAndAMergeMakesNoCopies() {
        val many=(1..600).map{note("Nota $it: perkara nombor $it","a$it")}+note("aku terfikir nak buat satu aplikasi sendiri","u9",DreamingKnowledge.Kind.IDEA)
        val notes=DreamingKnowledge.merge("",many,emptySet())
        val topics=MemoryBook.entries(notes).take(300).associate{MemoryBook.subjectRef(it) to "music"}
        val saved=SavedConversationContext(memoryNotes=notes,learning=LearningLedger(topics=topics,pendingDreamingAnswers=listOf("a700")))
        val read=SavedConversationContext.decode(JSONObject(saved.encode().toString()))
        assertEquals(notes to topics,read.memoryNotes to read.learning.topics)
        assertEquals(notes,BackupMerge.memory(read,read).memoryNotes)
        // The same words learned again elsewhere are the same note.
        val other=saved.copy(memoryNotes=DreamingKnowledge.merge("",listOf(note("Nota 1: perkara nombor 1","z1"),note("Hanya dalam backup","z2")),emptySet()))
        val merged=BackupMerge.memory(read,other)
        assertEquals(602,MemoryBook.entries(merged.memoryNotes).size)
        assertEquals(listOf("a700"),merged.learning.pendingDreamingAnswers)
        // A backup from before topics were kept.
        assertEquals(emptyMap<String,String>(),LearningLedger.decode(JSONObject(saved.learning.encode().toString()).apply{remove("topics")}).topics)
    }
}
