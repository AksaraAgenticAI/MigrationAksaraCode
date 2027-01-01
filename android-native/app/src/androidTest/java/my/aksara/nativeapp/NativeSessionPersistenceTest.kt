package my.aksara.nativeapp

import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.TimeoutCancellationException
import android.app.Application
import my.aksara.nativeapp.feature.sara.SaraCharacter
import my.aksara.engine.voice.VoiceContextTurn
import my.aksara.nativeapp.core.storage.Message
import my.aksara.nativeapp.core.storage.SessionStore
import my.aksara.nativeapp.core.storage.VectorIndexStore
import my.aksara.nativeapp.core.storage.VectorMath
import my.aksara.engine.knowledgegraph.GraphEdge
import my.aksara.engine.knowledgegraph.GraphNode
import my.aksara.engine.knowledgegraph.SqliteKnowledgeGraphStore
import my.aksara.nativeapp.core.storage.SavedConversationContext
import my.aksara.nativeapp.core.storage.SessionContextStore
import my.aksara.nativeapp.core.storage.ThoughtEntry
import my.aksara.nativeapp.feature.chat.mergeSessionArchive
import my.aksara.nativeapp.feature.chat.ChatViewModel
import my.aksara.nativeapp.feature.chat.ContextPolicy
import my.aksara.nativeapp.feature.chat.AksaraMemoryProfile
import my.aksara.nativeapp.feature.chat.AksaraContinuousLearning
import my.aksara.nativeapp.feature.chat.LocalChatRoute
import my.aksara.nativeapp.feature.chat.NativeMemoryIntegrity
import my.aksara.nativeapp.feature.chat.NativeSemanticRetrieval
import my.aksara.nativeapp.feature.chat.ChatPayload
import my.aksara.nativeapp.core.network.PersonalContextBudget
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.util.UUID
import java.io.RandomAccessFile
import my.aksara.nativeapp.feature.chat.AutonomousArtifacts
import my.aksara.nativeapp.feature.chat.AutonomousCore
import my.aksara.nativeapp.feature.chat.AutonomousJournal
import my.aksara.nativeapp.feature.chat.DocumentSections
import my.aksara.nativeapp.core.network.TaskInferenceRoute

class NativeSessionPersistenceTest {
    @Test fun exportedFilesMustOpenAndSameSizeCorruptionInvalidatesTheirReceipts(){
        val context=InstrumentationRegistry.getInstrumentation().targetContext
        for(kind in listOf(AutonomousCore.Kind.PDF,AutonomousCore.Kind.DOCX)){
            val id=UUID.randomUUID().toString()
            val file=AutonomousArtifacts.create(context,id,kind,"Chapter one\nMira arrived.\n\nChapter two\nShe returned.")
            try{
                assertEquals(file,AutonomousArtifacts.lookup(context,id)?.file)
                RandomAccessFile(file,"rw").use{out->
                    val first=out.read()
                    out.seek(0)
                    out.write(first xor 1)
                }
                assertNull(AutonomousArtifacts.lookup(context,id))
            }finally{file.parentFile?.deleteRecursively()}
        }
    }

    @Test fun onlyOneContinuationCanClaimACommittedSection(){
        val context=InstrumentationRegistry.getInstrumentation().targetContext
        val ids=List(3){UUID.randomUUID().toString()}
        val binding="adaptive:"+"a".repeat(64)
        val task=AutonomousCore.typed("docx","story").copy(continues=ids[0])
        val draft=DocumentSections.Draft(listOf("Arrival","Return"),listOf("She arrived."),listOf("Mira"))
        try{
            AutonomousJournal.write(context,ids[0],"cancelled",null)
            AutonomousJournal.saveDraft(context,ids[0],AutonomousCore.Kind.DOCX,"story",binding,TaskInferenceRoute("ilmu","ilmu-mini-v3.3"),draft)
            assertTrue(runCatching{AutonomousJournal.claimDraft(context,ids[0],task,"changed",ids[1])}.isFailure)
            AutonomousJournal.claimDraft(context,ids[0],task,binding,ids[1])
            assertEquals(draft,AutonomousJournal.savedDraft(context,ids[1])?.draft)
            assertTrue(runCatching{AutonomousJournal.claimDraft(context,ids[0],task,binding,ids[2])}.isFailure)
        }finally{
            ids.forEach{id->
                AutonomousJournal.clearStage(context,id)
                java.io.File(context.filesDir,"autonomous-journal/$id.json").delete()
            }
        }
    }

    private val context=InstrumentationRegistry.getInstrumentation().targetContext
    // Owner-approved permanent local conversations are part of the encrypted archive.
    private val permanentStarts=listOf("aksara-starter-random-thoughts-v1","aksara-starter-crazy-ideas-v1","aksara-starter-welcome-v1")
    /** Every encrypted byte of the conversation archive (manifest and session segments). */
    private fun archiveBytes():ByteArray=File(context.noBackupFilesDir,"sessions-v2").listFiles().orEmpty()
        .sortedBy{it.name}.fold(ByteArray(0)){acc,f->acc+f.readBytes()}

    @Test fun completedVoiceTurnsReachChatContextAndEncryptedArchive()=runBlocking {
        val store=SessionStore(context)
        val original=store.load()
        val token="VOICE_TEST_"+UUID.randomUUID()
        try {
            val vm=ChatViewModel(context.applicationContext as Application)
            withTimeout(10_000) { vm.state.first { it.loaded } }
            vm.acceptVoiceTurns(listOf(VoiceContextTurn("user",token),VoiceContextTurn("assistant","Jawapan $token")))
            val state=withTimeout(10_000) { vm.state.first { s -> s.archive.any { it.text=="Jawapan $token" } } }
            assertTrue(ContextPolicy.selectHistory(state.messages,"Sambung").any { it.text==token })
            val reopened=SessionStore(context).load()
            assertEquals(listOf(token,"Jawapan $token"),reopened.filter { it.text.contains(token) }.map { it.text })
            val bytes=archiveBytes()
            assertFalse(String(bytes,Charsets.ISO_8859_1).contains(token))
        } finally { store.save(original) }
    }

    @Test fun aVectorThatCannotBeDecryptedIsReported() {
        val model="damage-test-v1";val index=VectorIndexStore(context)
        try {
            index.clear();index.upsert("one",model,floatArrayOf(1f,0f),"c1");index.upsert("two",model,floatArrayOf(0f,1f),"c2")
            val one=VectorMath.sourceHash("one");val two=VectorMath.sourceHash("two")
            android.database.sqlite.SQLiteDatabase.openDatabase(context.getDatabasePath("aksara-vector-index-v1.db").path,null,android.database.sqlite.SQLiteDatabase.OPEN_READWRITE).use{
                it.execSQL("UPDATE vectors SET vector_ciphertext=zeroblob(80) WHERE source_id_hash=?",arrayOf(one))}
            val reopened=VectorIndexStore(context)
            assertEquals("Its digest alone looks fine","c1",reopened.contents(model)[one])
            assertTrue(reopened.damaged(one,model));assertFalse(reopened.damaged(two,model))
            reopened.upsert("one",model,floatArrayOf(1f,0f),"c1");assertFalse(VectorIndexStore(context).damaged(one,model))
        } finally { index.clear() }
    }

    @Test fun aCharacterThatCannotBeSavedLeavesTheOldOne() = runBlocking {
        val dir=context.filesDir;val sara=File(context.cacheDir,"own.vrm")
        context.assets.open("sara/sara.vrm").use{input->sara.outputStream().use(input::copyTo)}
        val before=withContext(Dispatchers.Main){SaraCharacter.load(context).choice}
        val blocked=File(dir,"aksara_character.json.new")
        try {
            assertNull(SaraCharacter.import(context,android.net.Uri.fromFile(sara)))
            val first=SaraCharacter.choice;val file=SaraCharacter.file(context)
            assertTrue(first.imported);assertEquals(first,SaraCharacter.read(context))
            // The settings cannot be written: neither the character nor the choice may move.
            assertTrue(blocked.mkdir());assertTrue(File(blocked,"x").createNewFile())
            assertNotNull(SaraCharacter.import(context,android.net.Uri.fromFile(sara)))
            assertFalse(SaraCharacter.save(context,first.copy(imported=false)))
            assertEquals(first,SaraCharacter.choice);assertEquals(file,SaraCharacter.file(context))
            assertEquals(listOf(file.name),dir.list().orEmpty().filter{it.endsWith(".vrm")||it.startsWith("aksara_character.new")})
            blocked.deleteRecursively()
            assertNull(SaraCharacter.import(context,android.net.Uri.fromFile(sara)))
            assertEquals(first.revision+1,SaraCharacter.choice.revision);assertFalse(file.exists());assertTrue(SaraCharacter.file(context).isFile)
        } finally {
            blocked.deleteRecursively();sara.delete()
            withContext(Dispatchers.Main){SaraCharacter.save(context,before)}
            dir.listFiles{f->f.name.endsWith(".vrm")}?.forEach{it.delete()}
        }
    }

    @Test fun theMeaningIndexIsUsableAfterARestartAndForgetsWhatWasRemoved() {
        val model="restart-test-v1"
        val index=VectorIndexStore(context)
        val graph=SqliteKnowledgeGraphStore(context)
        try {
            index.clear();graph.clear()
            index.upsert("one",model,floatArrayOf(1f,0f),"c1")
            index.upsert("two",model,floatArrayOf(0.8f,0.6f),"c2")
            index.upsert("note","notes",floatArrayOf(1f,0f))
            // What a new process sees.
            val reopened=VectorIndexStore(context)
            val one=VectorMath.sourceHash("one");val two=VectorMath.sourceHash("two")
            assertEquals(mapOf(one to "c1",two to "c2"),reopened.contents(model))
            assertFalse(reopened.damaged(one,model));assertTrue(reopened.damaged(VectorMath.sourceHash("never stored"),model))
            repeat(2){assertEquals(listOf(one,two),reopened.search(floatArrayOf(1f,0f),model,5).map{it.sourceIdHash})}
            reopened.upsert("one",model,floatArrayOf(0f,1f),"c3")
            assertEquals("A changed turn is not answered from memory",listOf(two,one),reopened.search(floatArrayOf(1f,0f),model,5).map{it.sourceIdHash})
            assertEquals(1,reopened.deleteHashes(listOf(two)))
            assertEquals(listOf(one),reopened.search(floatArrayOf(1f,0f),model,5).map{it.sourceIdHash})
            assertEquals(0,reopened.retainModelVersions(setOf(model,"notes")))
            assertEquals(1,reopened.retainModelVersions(setOf(model)))
            reopened.clear();assertTrue(reopened.search(floatArrayOf(1f,0f),model,5).isEmpty())

            fun turn(id:String,vararg concepts:String)=graph.batch {
                graph.upsertNode(GraphNode("turn:$id","turn","Conversation",id,1))
                concepts.forEach{graph.upsertNode(GraphNode("concept:$it","concept",it,it,1))
                    graph.upsertEdge(GraphEdge("$it:$id","concept:$it","turn:$id","mentioned_in",0.7f,id,1))}
            }
            turn("a","shared","only-a");turn("b","shared","only-b")
            assertEquals(2,graph.removeNodes(listOf("turn:a","turn:missing")))
            assertNull(graph.findNode("concept:only-a"));assertNotNull(graph.findNode("concept:shared"))
            assertEquals(listOf("turn:b"),graph.neighbors("concept:shared",5).map{it.node.id})
        } finally { index.clear();graph.clear() }
    }

    @Test fun naturalVoiceFactPersistsEncryptedAndRecallsAfterNewChatWithoutNetwork()=runBlocking {
        suspend fun <T> stage(name:String, block:suspend ()->T):T = try {
            withTimeout(10_000) { block() }
        } catch(e:TimeoutCancellationException) {
            throw AssertionError("Memory integration stage timed out: "+name,e)
        }
        settleProcessChat()
        val archive=SessionStore(context)
        val contexts=SessionContextStore(context)
        val originalArchive=archive.loadSnapshot()
        val originalContext=contexts.load()
        val marker=UUID.randomUUID().toString().replace("-","").map { ch ->
            ('a'.code + ch.digitToInt(16)).toChar()
        }.joinToString("")
        try {
            val capture=ChatViewModel(context.applicationContext as Application)
            stage("initial load") { capture.state.first { it.loaded } }
            if (!capture.state.value.memoryEnabled) {
                capture.setMemory(true,capture.state.value.memoryNotes)
                stage("memory enabled") { capture.state.first { it.memoryEnabled } }
            }
            capture.acceptVoiceTurns(listOf(VoiceContextTurn("user","nama projek aku $marker")))
            val captured=stage("voice capture persisted") {
                capture.state.first { it.memoryNotes.contains(marker) && it.archive.any { row -> row.text.contains(marker) } }
            }
            assertTrue(captured.memoryNotes.contains(marker))

            val reopened=SessionContextStore(context).load()
            assertTrue(reopened.memoryEnabled)
            assertTrue(reopened.memoryNotes.contains(marker))
            assertTrue(AksaraMemoryProfile.sections(reopened.memoryNotes)
                .flatMap { it.entries }.any { it.contains(marker) })
            val question="apa nama projek aku"
            val selected=ContextPolicy.selectMemory(reopened.memoryNotes,question)
            assertTrue(selected.contains(marker))
            val adaptive=ChatPayload.chatPayload(question,emptyList(),"adaptive","",true,
                reopened.memoryNotes,emptyList())
            val byok=ChatPayload.chatPayload(question,emptyList(),"adaptive","",true,
                reopened.memoryNotes,emptyList(),personalContextLimits=PersonalContextBudget.Limits(60_000,24))
            assertEquals(adaptive.getString("memoryNotes"),byok.getString("memoryNotes"))
            assertTrue(LocalChatRoute.prompt(question,emptyList(),selected,true).contains(marker))
            assertTrue(NativeMemoryIntegrity.voiceNotes(reopened.memoryNotes,AksaraContinuousLearning.snapshot(reopened)).contains(marker))
            val disabled=ChatPayload.chatPayload(question,emptyList(),"adaptive","",false,
                reopened.memoryNotes,emptyList())
            assertFalse(disabled.toString().contains(marker))
            val encrypted=File(context.noBackupFilesDir,"context-v1.enc").readBytes()
            assertFalse(String(encrypted,Charsets.ISO_8859_1).contains(marker))

            assertTrue("Direct canonical project recall",AksaraMemoryProfile.recall(question,reopened.memoryNotes,true)?.contains(marker)==true)
            val nextChat=ChatViewModel(context.applicationContext as Application)
            stage("reopened memory") { nextChat.state.first { it.loaded && it.memoryNotes.contains(marker) } }
            assertTrue(withContext(Dispatchers.Main.immediate){nextChat.clearScreen()})
            assertTrue(withContext(Dispatchers.Main.immediate){nextChat.send(question)})
            val answer=stage("offline local profile reply") {
                nextChat.state.first { state ->
                    state.messages.lastOrNull { it.role=="assistant" }?.let {
                        !state.busy && it.model=="native-profile-recall-v1" && it.text.contains(marker)
                    }==true
                }
            }
            assertTrue(answer.messages.last { it.role=="assistant" }.text.contains(marker))
            assertEquals("aksara_local",answer.lastProvider)
        } finally {
            archive.save(originalArchive.messages,originalArchive.sessionStarts)
            contexts.save(originalContext)
        }
    }
    @Test fun longArchiveAndFullMessageSurviveEncryptedReopen()=runBlocking {
        val store=SessionStore(context)
        val original=store.load()
        try {
            val messages=(0 until 250).map { Message("long-$it", "user", "message $it", at=it.toLong()) }
            val longMessage=Message("long-body", "assistant", "x".repeat(45_000))
            store.save(messages + longMessage)
            assertEquals(messages + longMessage, SessionStore(context).load())
        } finally { store.save(original) }
    }
    @Test fun interruptedChatSurvivesFreshEncryptedStoreInstance()=runBlocking {
        val store=SessionStore(context)
        val original=store.load()
        val token="PRIVATE_ANDROID_TEST_"+UUID.randomUUID()
        try {
            val user=Message("pending-chat","user",token)
            val unfinished=Message("pending-reply","assistant","partial",incomplete=true,provider="groq")
            store.save(mergeSessionArchive(original,listOf(user,unfinished)))
            val loaded=SessionStore(context).load()
            assertEquals(token,loaded.single{it.id=="pending-chat"}.text)
            assertTrue(loaded.single{it.id=="pending-reply"}.incomplete)
            assertEquals("groq",loaded.single{it.id=="pending-reply"}.provider)
            val bytes=archiveBytes()
            assertFalse("Encrypted storage must not contain plaintext",String(bytes,Charsets.ISO_8859_1).contains(token))
        }finally{store.save(original)}
    }

    @Test fun incrementalEncryptedCheckpointPreservesArchiveAndDoesNotResurrectDeletedMessages()=runBlocking {
        val store=SessionStore(context)
        val original=store.loadSnapshot()
        val id=UUID.randomUUID().toString()
        val token="CHECKPOINT_"+UUID.randomUUID()
        try {
            val unfinished=Message(id,"assistant","",incomplete=true)
            store.save(original.messages+unfinished,original.sessionStarts)
            val before=archiveBytes()
            store.saveStreamingCheckpoint(unfinished.copy(text=token))
            assertArrayEquals(before,archiveBytes())
            val checkpoint=File(context.noBackupFilesDir,"session-stream-checkpoint-v1.enc")
            assertFalse(String(checkpoint.readBytes(),Charsets.ISO_8859_1).contains(token))
            assertEquals(token,SessionStore(context).load().single{it.id==id}.text)
            store.save(original.messages+unfinished.copy(text="final",incomplete=false),original.sessionStarts)
            assertEquals("final",SessionStore(context).load().single{it.id==id}.text)
            assertFalse(checkpoint.exists())
            store.save(original.messages,original.sessionStarts)
            assertFalse(SessionStore(context).load().any{it.id==id})
        }finally{store.save(original.messages,original.sessionStarts)}
    }

    @Test fun deletingNonDisplayedSessionClearsItsEncryptedSummaryAndPreservesDisplayedSession()=runBlocking {
        val store=SessionStore(context)
        val summaries=SessionContextStore(context)
        val original=store.loadSnapshot()
        val originalContext=summaries.load()
        val originalMarks=store.readSessionMarks()
        val a="delete-summary-A-"+UUID.randomUUID()
        val b="keep-session-B-"+UUID.randomUUID()
        try {
            val rows=listOf(Message(a,"user","session A"),Message(a+"-reply","assistant","answer A"),Message(b,"user","session B"),Message(b+"-reply","assistant","answer B"))
            store.save(rows,listOf(a,b))
            summaries.save(SavedConversationContext(sessionFirstId=a,summary="private summary A",summarizedThrough=2,thoughtLedger=listOf(ThoughtEntry("private idea A","premis"))))
            val vm=ChatViewModel(context.applicationContext as Application)
            withTimeout(10_000){vm.state.first{it.loaded}}
            val starters=store.load().filter{it.id in permanentStarts}
            assertEquals(permanentStarts,starters.map{it.id})
            withContext(Dispatchers.Main.immediate){vm.restoreSession(b)}
            assertEquals(listOf(b,b+"-reply"),vm.state.value.messages.map{it.id})
            assertTrue(vm.deleteSession(a))
            assertEquals(listOf(b,b+"-reply"),vm.state.value.messages.map{it.id})
            val after=SessionStore(context).loadSnapshot()
            assertEquals(rows.drop(2)+starters,after.messages)
            assertEquals(listOf(b)+permanentStarts,after.sessionStarts)
            assertEquals(permanentStarts.take(2),store.readSessionMarks()!!.pinned.filter{it in permanentStarts})
            val reopened=SessionContextStore(context).load()
            assertEquals("",reopened.sessionFirstId);assertEquals("",reopened.summary);assertEquals(0,reopened.summarizedThrough);assertTrue(reopened.thoughtLedger.isEmpty())
        } finally {
            store.save(original.messages,original.sessionStarts);summaries.save(originalContext)
            if(originalMarks==null)store.clearSessionMarks() else store.writeSessionMarks(originalMarks)
        }
    }

    @Test fun explicitMemoryOptOutSurvivesEncryptedReopen()=runBlocking{
        val store=SessionContextStore(context)
        val original=store.load()
        val token="PRIVATE_MEMORY_"+UUID.randomUUID()
        try{
            val disabled=SavedConversationContext(memoryEnabled=false,memoryNotes=token,
                thoughtLedger=listOf(ThoughtEntry("Idea $token","premis")))
            store.save(disabled)
            val reopened=SessionContextStore(context).load()
            assertFalse(reopened.memoryEnabled)
            assertEquals(token,reopened.memoryNotes)
            assertEquals(listOf(ThoughtEntry("Idea $token","premis")),reopened.thoughtLedger)
            val bytes=File(context.noBackupFilesDir,"context-v1.enc").readBytes()
            assertFalse(String(bytes,Charsets.ISO_8859_1).contains(token))
        }finally{store.save(original)}
    }

    @Test fun reopenedMemoryAndHistoryReachExistingProviderPayloadWithoutOptOutLeak()=runBlocking {
        val archive=SessionStore(context)
        val contexts=SessionContextStore(context)
        val original=archive.loadSnapshot()
        val originalContext=contexts.load()
        // A random numeric UUID can match the existing sensitive-number detector.
        // Use a unique alphabetic reference for the non-sensitive fixture.
        val marker="CEDAR-"+UUID.randomUUID().toString().filter{it!='-'}.map{ ('a'.code+it.digitToInt(16)).toChar() }.joinToString("")
        // A number that passes the card check; any other long number is an ordinary reference.
        val protectedNote="Project cedar reference 4111111111111111"
        val ordinaryNote="Project cedar reference $marker"
        assertFalse(NativeSemanticRetrieval.isPrivate(ordinaryNote))
        assertTrue(NativeSemanticRetrieval.isPrivate(protectedNote))
        try {
            val first=Message("cedar-"+UUID.randomUUID(),"user","Project cedar reference $marker")
            val reply=Message(first.id+"-reply","assistant","Reference accepted",provider="groq")
            val next=Message("other-"+UUID.randomUUID(),"user","Unrelated session")
            archive.save(listOf(first,reply,next),listOf(first.id,next.id))
            contexts.save(SavedConversationContext(memoryEnabled=true,memoryNotes="$ordinaryNote\n$protectedNote",
                summary="Cedar project summary",thoughtLedger=listOf(ThoughtEntry("Cedar project idea","premis"))))
            val restored=SessionStore(context).loadSnapshot()
            val saved=SessionContextStore(context).load()
            assertEquals(listOf(first.id,next.id),restored.sessionStarts)
            assertTrue(saved.memoryEnabled)
            assertEquals("$ordinaryNote\n$protectedNote",saved.memoryNotes)
            val active=restored.messages.take(2)
            fun payload(enabled:Boolean,limits:PersonalContextBudget.Limits?)=
                ChatPayload.chatPayload("Recall project cedar",active,"cahaya",saved.summary,enabled,saved.memoryNotes,saved.thoughtLedger,personalContextLimits=limits)
            val adaptive=payload(true,null)
            val byok=payload(true,PersonalContextBudget.Limits(60000,24))
            assertTrue(adaptive.getString("memoryNotes").contains(marker))
            assertFalse(adaptive.getString("memoryNotes").contains(protectedNote))
            assertEquals(saved.summary,adaptive.getString("summary"))
            assertEquals(1,adaptive.getJSONArray("thoughtLedger").length())
            assertEquals(adaptive.getString("memoryNotes"),byok.getString("memoryNotes"))
            assertEquals(adaptive.getJSONArray("history").toString(),byok.getJSONArray("history").toString())
            val disabled=payload(false,null)
            assertEquals("",disabled.getString("memoryNotes"))
            assertEquals("",disabled.getString("summary"))
            assertEquals(0,disabled.getJSONArray("thoughtLedger").length())
            assertEquals(adaptive.getJSONArray("history").toString(),disabled.getJSONArray("history").toString())
            contexts.save(saved.copy(memoryEnabled=false))
            assertFalse(SessionContextStore(context).load().memoryEnabled)
            assertFalse(String(File(context.noBackupFilesDir,"context-v1.enc").readBytes(),Charsets.ISO_8859_1).contains(marker))
        } finally {
            archive.save(original.messages,original.sessionStarts)
            contexts.save(originalContext)
        }
    }

    /** Earlier versions kept a ChatGPT sign-in on the phone; an update leaves neither the file nor its key. */
    @Test fun aRetiredChatGptSignInIsErased() {
        val file=File(context.noBackupFilesDir,"chatgpt-plan-v1.enc")
        val keys=java.security.KeyStore.getInstance("AndroidKeyStore").apply{load(null)}
        javax.crypto.KeyGenerator.getInstance("AES","AndroidKeyStore").apply{
            init(android.security.keystore.KeyGenParameterSpec.Builder("aksara.chatgpt.plan.v1",android.security.keystore.KeyProperties.PURPOSE_ENCRYPT)
                .setBlockModes("GCM").setEncryptionPaddings("NoPadding").build())
        }.generateKey()
        file.writeText("fixture")
        my.aksara.nativeapp.core.network.RetiredChatGptAccount.erase(context)
        assertFalse(file.exists());assertFalse(keys.containsAlias("aksara.chatgpt.plan.v1"))
        my.aksara.nativeapp.core.network.RetiredChatGptAccount.erase(context)
    }

    @Test fun deletingOneMessageRepairsEncryptedSessionBoundaryAndSummary()=runBlocking {
        val store=SessionStore(context)
        val summaries=SessionContextStore(context)
        val original=store.loadSnapshot()
        val originalContext=summaries.load()
        val originalMarks=store.readSessionMarks()
        val a="remove-message-"+UUID.randomUUID()
        val b="keep-session-"+UUID.randomUUID()
        try {
            val rows=listOf(Message(a,"user","remove only this"),Message(a+"-reply","assistant","keep reply"),Message(b,"user","keep next session"))
            store.save(rows,listOf(a,b))
            summaries.save(SavedConversationContext(sessionFirstId=a,summary="summary includes removed message",summarizedThrough=2))
            val vm=withContext(Dispatchers.Main.immediate){ChatViewModel(context.applicationContext as Application)}
            withTimeout(10_000){vm.state.first{it.loaded}}
            val starters=store.load().filter{it.id in permanentStarts}
            assertEquals(permanentStarts,starters.map{it.id})
            withContext(Dispatchers.Main.immediate){vm.restoreSession(a)}
            assertTrue(withContext(Dispatchers.Main.immediate){vm.deleteMessage(a)})
            assertEquals(listOf(a+"-reply"),vm.state.value.messages.map{it.id})
            val after=SessionStore(context).loadSnapshot()
            assertEquals(rows.drop(1)+starters,after.messages)
            assertEquals(listOf(a+"-reply",b)+permanentStarts,after.sessionStarts)
            assertEquals("",SessionContextStore(context).load().summary)
            assertFalse(withContext(Dispatchers.Main.immediate){vm.deleteMessage(a)})
        } finally {
            store.save(original.messages,original.sessionStarts);summaries.save(originalContext)
            if(originalMarks==null)store.clearSessionMarks() else store.writeSessionMarks(originalMarks)
        }
    }
}
