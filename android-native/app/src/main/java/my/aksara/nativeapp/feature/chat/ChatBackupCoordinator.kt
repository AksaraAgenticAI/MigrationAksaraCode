package my.aksara.nativeapp.feature.chat

import android.app.Application
import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.util.AtomicFile
import java.io.File
import java.io.IOException
import java.io.InputStream
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import my.aksara.nativeapp.core.storage.*
import my.aksara.nativeapp.feature.backup.*
import my.aksara.nativeapp.feature.voice.VoiceNoteStore
import my.aksara.nativeapp.feature.writing.WritingDrafts
import my.aksara.nativeapp.feature.writing.WritingStore

/** Writes and restores a backup with the chat's own stores, locks and state, like the local erase does. */
internal class ChatBackupCoordinator(
    private val app:Application,
    private val mutable:MutableStateFlow<ChatState>,
    private val store:SessionStore,
    private val contextStore:SessionContextStore,
    private val pendingStore:PendingDraftStore,
    private val archiveMutex:Mutex,
    private val contextMutex:Mutex,
    private val pendingMutex:Mutex,
    private val storageReadable:()->Boolean,
    private val contextReadable:()->Boolean,
    private val pendingReadable:()->Boolean,
    private val archiveMutation:()->Boolean,
    private val setArchiveMutation:(Boolean)->Unit,
    private val incrementEraseEpoch:()->Unit,
    private val readContext:()->SavedConversationContext,
    private val writeContext:(SavedConversationContext)->Unit,
    private val workspaceCheckpoint:ChatWorkspaceCheckpointCoordinator,
    private val sessionMarks:ChatSessionMarksCoordinator,
    private val derivedContext:ChatDerivedContextCoordinator,
    private val clearAttachment:()->Unit,
    private val clearAnswerDiagnostics:(ChatState)->ChatState
) : BackupActions {
    companion object {
        private val cleaned=hashSetOf<String>()
        @Synchronized internal fun cleanupPreviousProcess(cache:File,privateFiles:File){
            if(!cleaned.add(cache.absolutePath))return
            cache.listFiles().orEmpty().filter{it.name.startsWith("restore-")&&it.name.endsWith(".aksara")}.forEach{it.delete()}
            // Older builds staged plaintext here. New staging contains only individually encrypted files.
            File(privateFiles,"backup-staging").deleteRecursively()
            privateFiles.listFiles().orEmpty().filter{it.name.startsWith("backup-sealed-")}.forEach{it.deleteRecursively()}
        }
        private fun requireSpace(folder:File,bytes:Long) {
            if(folder.usableSpace<bytes+16L*1024*1024)throw IOException("Not enough backup storage")
        }
    }
    private val voiceFolder get()=File(app.filesDir,"voice-notes")
    private fun preferences(name:String)=app.getSharedPreferences(name,Context.MODE_PRIVATE)
    private fun ready()=mutable.value.loaded&&!mutable.value.busy&&!archiveMutation()&&storageReadable()&&contextReadable()&&pendingReadable()
    private fun conversations(state:ChatState)=groupSessions(mergeActiveSessionArchive(state.archive,state.messages,state.sessionStarts),state.sessionStarts).map{it.messages}
    /** Where one of the backup's files lives in the app. */
    private fun home(name:String)=BackupArchive.pictures[name]?.let{File(app.filesDir,it)}?:File(voiceFolder,name.removePrefix("voice/"))

    override suspend fun inventory():BackupInventory {
        val state=mutable.value
        val drafts=WritingDrafts.read(app)
        return withContext(Dispatchers.IO){
            val voice=VoiceNoteStore(app).list()
            BackupInventory(conversations(state).size,readContext().memoryNotes.lineSequence().count{it.isNotBlank()},drafts.documents.size,drafts.unreadable,
                voice.size,voiceFolder.listFiles().orEmpty().sumOf{it.length()})
        }
    }

    /** Writes the file, then reads all of it back. Only a backup that opens again counts as made; a failed one is removed. */
    override suspend fun write(target:Uri,parts:Set<BackupPart>,passphrase:String):Unit=withContext(Dispatchers.Main.immediate) {
        if(!ready()||parts.isEmpty())throw IOException("Storage not ready")
        val state=mutable.value;val memory=readContext()
        NativeRuntimeBus.publish(OPERATION,"saving")
        try{
            withContext(Dispatchers.IO){
                val job=currentCoroutineContext().job
                val files=buildSet{
                    if(BackupPart.VOICE_NOTES in parts)VoiceNoteStore(app).list().forEach{add("voice/"+it.id+".json");if(it.hasAudio)add("voice/"+it.id+".m4a")}
                    if(BackupPart.SETTINGS in parts)BackupArchive.pictures.filterValues{File(app.filesDir,it).isFile}.keys.forEach(::add)
                }
                val content=BackupContent(System.currentTimeMillis(),parts,
                    if(BackupPart.CHAT in parts)conversations(state) else emptyList(),state.sessionMarks,state.pendingDrafts,
                    memory.takeIf{BackupPart.MEMORY in parts},if(BackupPart.WRITING in parts)WritingDrafts.read(app).documents else emptyList(),
                    if(BackupPart.SETTINGS in parts)BackupSettings.read(::preferences) else emptyMap(),files)
                val key=BackupKey.create(passphrase)
                val fingerprint=BackupArchive.write(content,key.seal((app.contentResolver.openOutputStream(target,"wt")?:throw IOException("Destination unavailable")).buffered()),::home){job.ensureActive()}
                val again=BackupArchive.preview(key.open((app.contentResolver.openInputStream(target)?:throw IOException("Destination unavailable")).buffered()),alive={job.ensureActive()})
                if(again!=content.preview().copy(fingerprint=fingerprint))throw IOException("Backup differs")
            }
        }catch(e:Throwable){
            withContext(NonCancellable+Dispatchers.IO){runCatching{DocumentsContract.deleteDocument(app.contentResolver,target)}}
            throw e
        }finally{NativeRuntimeBus.publish(OPERATION,"idle")}
    }

    /** Nothing on the phone changes here. Throws [BackupException] with the reason when the file cannot be used. */
    override suspend fun open(source:Uri,passphrase:String):OpenedBackup {
        var copy:File?=null
        try{return withContext(Dispatchers.IO){
            val job=currentCoroutineContext().job
            cleanupPreviousProcess(app.cacheDir,app.noBackupFilesDir)
            val target=File.createTempFile("restore-",".aksara",app.cacheDir).also{copy=it}
            // Admit the format before copying a potentially enormous encrypted file.
            val key=(app.contentResolver.openInputStream(source)?:throw IOException("File unavailable")).buffered().use{input->
                val found=BackupKey.of(passphrase,input)
                target.outputStream().use{out->
                    out.write(found.header)
                    val buffer=ByteArray(64*1024);var total=found.header.size.toLong()
                    while(true){job.ensureActive();val count=input.read(buffer);if(count<0)break
                        total+=count;if(total>BackupArchive.MAX_SEALED)throw BackupException(BackupProblem.DAMAGED)
                        requireSpace(app.cacheDir,count.toLong());out.write(buffer,0,count)
                    }
                }
                found
            }
            OpenedBackup(BackupArchive.preview(key.open(target.inputStream().buffered()),alive={job.ensureActive()}),target,key)
        }}catch(e:Throwable){withContext(NonCancellable+Dispatchers.IO){copy?.delete()};throw e}
    }

    /** A new phone has nothing to keep, so there the whole backup is the natural choice. */
    override suspend fun isEmpty():Boolean {
        if(!ready())return false
        val state=mutable.value
        // Fresh installations contain three permanent starter sessions. They do
        // not constitute user history until a real message is added. Keep the
        // actual archive/backup intact, and never silently replace pending drafts.
        if(DefaultPinnedChats.hasUserChatData(conversations(state),state.pendingDrafts.isNotEmpty()))return false
        val existing=inventory()
        return withContext(Dispatchers.IO){
            existing.notes==0&&existing.drafts==0&&existing.unreadableDrafts==0&&
                existing.voiceNotes==0&&voiceFolder.listFiles().orEmpty().isEmpty()&&
                BackupSettings.read(::preferences).isEmpty()&&BackupArchive.pictures.values.none{File(app.filesDir,it).exists()}
        }
    }

    /**
     * Everything is prepared and proved before the first change. Each store is written as a whole; if one of them fails,
     * a durable encrypted undo generation restores every affected store. Only selected parts are touched. False means that all
     * of it is back except the names and pins of conversations.
     */
    override suspend fun restore(backup:OpenedBackup,replace:Boolean):Boolean=withContext(Dispatchers.Main.immediate) {
        if(!ready())throw IOException("Storage not ready")
        val staging=File(app.noBackupFilesDir,"backup-sealed-"+java.util.UUID.randomUUID())
        val stageKeys=mutableMapOf<String,BackupKey>()
        var recovered=true
        setArchiveMutation(true)
        NativeRuntimeBus.publish(OPERATION,"restoring")
        try{
            val job=currentCoroutineContext().job
            val content=withContext(Dispatchers.IO){
                check(staging.mkdirs())
                fun keep(name:String,input:InputStream){
                    val key=BackupKey.ephemeral();stageKeys[name]=key
                    val target=File(staging,name.replace('/','_'))
                    key.seal(target.outputStream().buffered()).use{out->
                        val buffer=ByteArray(64*1024)
                        while(true){job.ensureActive();val count=input.read(buffer);if(count<0)break
                            requireSpace(staging,count.toLong());out.write(buffer,0,count)
                        }
                    }
                }
                val (restored,checked)=BackupArchive.readChecked(backup.key.open(backup.sealed.inputStream().buffered()),::keep){job.ensureActive()}
                if(checked!=backup.content)throw BackupException(BackupProblem.DAMAGED)
                restored
            }
            derivedContext.awaitPendingClear()
            job.ensureActive()
            withContext(NonCancellable){
                workspaceCheckpoint.pauseForRestore()
                val committed=archiveMutex.withLock{contextMutex.withLock{pendingMutex.withLock{sessionMarks.withRestore{writeMarks->
                    // The Typewriter queue and Voice Notes use these same owners;
                    // no queued autosave can race the undo generation or rollback.
                    WritingDrafts.withRestore(app){writing->VoiceNoteStore.withRestore {
                        val journal=RestoreRecovery.journal(app)
                        val before=mutable.value;val beforeMemory=readContext()
                        suspend fun undo() {
                            withContext(Dispatchers.IO) {
                                journal.rollback{values->BackupSettings.undo(values,::preferences)}
                            }
                            // Raw undo restores the exact encrypted generation; reset
                            // the archive's memoized segment/manifest references too.
                            store.loadSnapshot()
                            writeContext(beforeMemory)
                            mutable.value=before
                        }
                        withContext(Dispatchers.IO){journal.lock()}.use {
                            val committed=try {
                                if(BackupPart.CHAT in content.parts||BackupPart.MEMORY in content.parts)derivedContext.clearDerivedContext()
                                withContext(Dispatchers.IO) {
                                    val prefs=if(BackupPart.SETTINGS !in content.parts)"{}".toByteArray()
                                        else if(replace)BackupSettings.undoSnapshot(store=::preferences) else BackupSettings.undoSnapshot(setOf(BackupSettings.PUZZLES),::preferences)
                                    journal.prepare(RestoreRecovery.targetIds(content.parts,replace),prefs)
                                }
                                val committed=commit(content,replace,staging,stageKeys,writing,writeMarks)
                                withContext(Dispatchers.IO){journal.finish()}
                                committed
                            }catch(e:Throwable){
                                try{undo()}catch(rollback:Throwable){
                                    recovered=false
                                    e.addSuppressed(rollback)
                                    // Keep all canonical mutations gated until this exact
                                    // rollback and cache reset can complete, or cold start.
                                    RestoreRecovery.failed {
                                        withContext(Dispatchers.Main.immediate) {
                                            archiveMutex.withLock{contextMutex.withLock{pendingMutex.withLock{
                                                WritingDrafts.withRestore(app){VoiceNoteStore.withRestore {
                                                    withContext(Dispatchers.IO){journal.lock()}.use{undo()}
                                                }}
                                                setArchiveMutation(false)
                                            }}}
                                        }
                                    }
                                }
                                throw e
                            }
                            committed
                        }
                    }}
                }}}}
                committed.publish()
                if(BackupPart.CHAT in content.parts||BackupPart.MEMORY in content.parts)derivedContext.scheduleClear()
                committed.marksRestored
            }
        }finally{
            if(recovered)setArchiveMutation(false)
            NativeRuntimeBus.publish(OPERATION,"idle")
            withContext(NonCancellable+Dispatchers.IO){stageKeys.clear();staging.deleteRecursively()}
        }
    }

    /** What the Dynamic Island shows while a backup is written or put back. */
    private val OPERATION="backup.operation"
    private data class Committed(val marksRestored:Boolean,val publish:()->Unit)
    /** Write canonical stores; publish only after the undo journal retires. */
    private suspend fun commit(content:BackupContent,replace:Boolean,staging:File,stageKeys:Map<String,BackupKey>,writing:WritingStore,writeMarks:suspend (SessionMarks)->Boolean):Committed {
        val before=mutable.value;val beforeMemory=readContext()
        val chat=BackupPart.CHAT in content.parts
        val phone=conversations(before)
        val sessions=if(!chat)phone else if(replace)content.sessions else BackupMerge.sessions(phone,content.sessions)
        if(chat){
            // The existing canonical store encrypts one complete session at a time.
            // Reserve for its largest serialized generation and list references before the first write.
            val largest=sessions.maxOfOrNull{session->session.sumOf{it.text.length*12L+2048}}?:0L
            val refs=sessions.sumOf{it.size.toLong()}*48L
            val runtime=Runtime.getRuntime()
            if(runtime.maxMemory()-(runtime.totalMemory()-runtime.freeMemory())<largest+refs+16L*1024*1024)
                throw IOException("Not enough memory to restore this backup")
        }
        val restored=SessionSnapshot(sessions.flatten(),sessions.map{it.first().id})
        val permanent=if(chat)DefaultPinnedChats.ensure(restored,System.currentTimeMillis()) else restored
        val messages=permanent.messages;val starts=permanent.sessionStarts
        val pending=if(!chat)before.pendingDrafts else if(replace)content.pending else BackupMerge.pending(before.pendingDrafts,content.pending)
        val memory=withContext(Dispatchers.Default){
            val saved=content.memory.takeIf{BackupPart.MEMORY in content.parts}
            val next=if(saved==null)beforeMemory else if(replace)AksaraContinuousLearning.restore(BackupMerge.replaced(saved,messages)) else AksaraContinuousLearning.restore(BackupMerge.memory(beforeMemory,saved))
            // A replaced archive can also take away the conversation that this phone's own summary describes.
            if(chat&&replace&&saved==null)BackupMerge.replaced(next,messages) else next
        }
        if(chat){store.save(messages,starts);pendingStore.save(pending)}
        if(memory!=beforeMemory)contextStore.save(memory)
        if(BackupPart.WRITING in content.parts)withContext(Dispatchers.IO){writing.restore(content.drafts,replace)}
        withContext(Dispatchers.IO){files(content,replace,staging,stageKeys)}
        val added=if(replace)starts.toHashSet() else starts.toHashSet()-phone.mapTo(HashSet()){it.first().id}
        val marks=DefaultPinnedChats.enforceMarks(if(replace)content.marks.remapped{id->id.takeIf{it in added}} else BackupMerge.marks(before.sessionMarks,content.marks,added))
        val marksRestored=!chat||writeMarks(marks)
        if(chat&&replace)workspaceCheckpoint.erase()
        val mode=preferences("aksara_native_thinking").getString("mode",null)?.takeIf{replace&&it in setOf("cahaya","adaptive","gelap")}
        return Committed(marksRestored){
        if(chat&&replace){incrementEraseEpoch();clearAttachment()}
        writeContext(memory)
        mutable.update{current->
            val shown=current.copy(memoryEnabled=memory.memoryEnabled,memoryNotes=memory.memoryNotes,learning=AksaraContinuousLearning.snapshot(memory),mode=mode?:current.mode,
                sessionMarks=if(chat&&marksRestored)marks else current.sessionMarks)
            when{
                !chat->shown
                replace->clearAnswerDiagnostics(shown.copy(messages=emptyList(),archive=messages,sessionStarts=starts,pendingDrafts=pending,
                    restoredWorkspace=null,resumedFromHistory=false,summaryStatus="not_requested",error=null))
                else->shown.copy(archive=messages,sessionStarts=starts,pendingDrafts=pending)
            }
        }
        }
    }

    private fun files(content:BackupContent,replace:Boolean,staging:File,stageKeys:Map<String,BackupKey>) {
        fun move(name:String,to:File){
            val from=File(staging,name.replace('/','_'))
            val atomic=AtomicFile(to)
            requireSpace(to.parentFile?:throw IOException("Invalid destination"),from.length())
            val output=atomic.startWrite()
            try{
                val key=stageKeys[name]?:throw IOException("Missing staged backup file")
                key.open(from.inputStream().buffered()).use{it.copyTo(output,64*1024)}
                atomic.finishWrite(output)
            }catch(e:Throwable){atomic.failWrite(output);throw e}
        }
        if(BackupPart.VOICE_NOTES in content.parts){
            val folder=voiceFolder
            check(folder.isDirectory||folder.mkdirs())
            // The note's own record goes last, so a recording without its record is never shown as a note.
            val names=content.files.filter{it.startsWith("voice/")}.sortedBy{it.endsWith(".json")}
            for(name in names){val target=home(name);if(replace||!File(folder,target.nameWithoutExtension+".json").isFile)move(name,target)}
            if(replace){val kept=names.mapTo(HashSet()){it.removePrefix("voice/")};folder.listFiles().orEmpty().filter{it.name !in kept}.forEach{
                if(!it.delete()&&it.exists())throw IOException("Voice Notes could not be replaced")
            }}
        }
        if(BackupPart.SETTINGS in content.parts&&replace){
            for(name in BackupArchive.pictures.keys)if(name in content.files)move(name,home(name))
            BackupSettings.write(content.settings,::preferences)
        }else if(BackupPart.SETTINGS in content.parts)BackupSettings.merge(content.settings,::preferences)
    }
}
