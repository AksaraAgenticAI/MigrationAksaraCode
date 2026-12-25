package my.aksara.nativeapp.feature.chat

import android.app.Application
import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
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
                BackupArchive.write(content,key.seal((app.contentResolver.openOutputStream(target,"wt")?:throw IOException("Destination unavailable")).buffered()),::home){job.ensureActive()}
                val again=BackupArchive.read(key.open((app.contentResolver.openInputStream(target)?:throw IOException("Destination unavailable")).buffered()),alive={job.ensureActive()})
                if(again.created!=content.created||again.parts!=parts||again.files!=content.files||again.notes!=content.notes||
                    again.sessions.map{it.size}!=content.sessions.map{it.size}||again.drafts.map{it.id}!=content.drafts.map{it.id})throw IOException("Backup differs")
            }
        }catch(e:Throwable){
            withContext(NonCancellable+Dispatchers.IO){runCatching{DocumentsContract.deleteDocument(app.contentResolver,target)}}
            throw e
        }
    }

    /** Nothing on the phone changes here. Throws [BackupException] with the reason when the file cannot be used. */
    override suspend fun open(source:Uri,passphrase:String):OpenedBackup=withContext(Dispatchers.IO){
        val job=currentCoroutineContext().job
        val copy=File.createTempFile("restore-",".aksara",app.cacheDir)
        try{
            (app.contentResolver.openInputStream(source)?:throw IOException("File unavailable")).use{input->copy.outputStream().use{out->
                val buffer=ByteArray(64*1024);while(true){job.ensureActive();val count=input.read(buffer);if(count<0)break;out.write(buffer,0,count)}
            }}
            val key=copy.inputStream().use{BackupKey.of(passphrase,it)}
            OpenedBackup(BackupArchive.read(key.open(copy.inputStream().buffered()),alive={job.ensureActive()}),copy,key)
        }catch(e:Throwable){copy.delete();throw e}
    }

    /** A new phone has nothing to keep, so there the whole backup is the natural choice. */
    override suspend fun isEmpty():Boolean=inventory().let{it.chats==0&&it.notes==0&&it.drafts==0}

    /**
     * Everything is prepared and proved before the first change. Each store is written as a whole; if one of them fails,
     * chat and memory go back to what they were. Only the parts that are in the backup are touched. False means that all
     * of it is back except the names and pins of conversations.
     */
    override suspend fun restore(backup:OpenedBackup,replace:Boolean):Boolean=withContext(Dispatchers.Main.immediate) {
        if(!ready())throw IOException("Storage not ready")
        val content=backup.content
        val staging=File(app.noBackupFilesDir,"backup-staging")
        setArchiveMutation(true)
        try{
            val job=currentCoroutineContext().job
            withContext(Dispatchers.IO){
                check(!staging.exists()||staging.deleteRecursively());check(staging.mkdirs())
                fun keep(name:String,input:InputStream){File(staging,name.replace('/','_')).outputStream().use{out->input.copyTo(out,64*1024);out.fd.sync()}}
                if(content.files.isNotEmpty())BackupArchive.read(backup.key.open(backup.sealed.inputStream().buffered()),::keep){job.ensureActive()}
            }
            derivedContext.awaitPendingClear()
            withContext(NonCancellable){
                val added=archiveMutex.withLock{contextMutex.withLock{pendingMutex.withLock{commit(content,replace,staging)}}}
                val chat=BackupPart.CHAT in content.parts
                if(chat||BackupPart.MEMORY in content.parts)derivedContext.scheduleClear()
                // False only when this phone's own list of names and pins cannot be read; it is then kept.
                !chat||sessionMarks.change{here->if(replace)content.marks.remapped{id->id.takeIf{it in added}} else BackupMerge.marks(here,content.marks,added)}
            }
        }finally{
            setArchiveMutation(false)
            withContext(NonCancellable+Dispatchers.IO){staging.deleteRecursively()}
        }
    }

    /** Returns the conversations that came from the backup. */
    private suspend fun commit(content:BackupContent,replace:Boolean,staging:File):Set<String> {
        val before=mutable.value;val beforeMemory=readContext()
        val chat=BackupPart.CHAT in content.parts
        val phone=conversations(before)
        val sessions=if(!chat)phone else if(replace)content.sessions else BackupMerge.sessions(phone,content.sessions)
        val messages=sessions.flatten();val starts=sessions.map{it.first().id}
        val pending=if(!chat)before.pendingDrafts else if(replace)content.pending else BackupMerge.pending(before.pendingDrafts,content.pending)
        val memory=withContext(Dispatchers.Default){
            val saved=content.memory
            val next=if(saved==null)beforeMemory else if(replace)AksaraContinuousLearning.restore(BackupMerge.replaced(saved,messages)) else AksaraContinuousLearning.restore(BackupMerge.memory(beforeMemory,saved))
            // A replaced archive can also take away the conversation that this phone's own summary describes.
            if(chat&&replace&&saved==null)BackupMerge.replaced(next,messages) else next
        }
        try{
            if(chat){store.save(messages,starts);pendingStore.save(pending)}
            if(memory!=beforeMemory)contextStore.save(memory)
            if(BackupPart.WRITING in content.parts)WritingDrafts.restore(app,content.drafts,replace)
            withContext(Dispatchers.IO){files(content,replace,staging)}
        }catch(e:Throwable){
            // Best effort in both directions: the first error is the one that is reported.
            if(chat){runCatching{store.save(phone.flatten(),phone.map{it.first().id})};runCatching{pendingStore.save(before.pendingDrafts)}}
            if(memory!=beforeMemory)runCatching{contextStore.save(beforeMemory)}
            throw e
        }
        if(chat&&replace){incrementEraseEpoch();clearAttachment();workspaceCheckpoint.erase()}
        writeContext(memory)
        val mode=preferences("aksara_native_thinking").getString("mode",null)?.takeIf{replace&&it in setOf("cahaya","adaptive","gelap")}
        mutable.update{current->
            val shown=current.copy(memoryEnabled=memory.memoryEnabled,memoryNotes=memory.memoryNotes,learning=AksaraContinuousLearning.snapshot(memory),mode=mode?:current.mode)
            when{
                !chat->shown
                replace->clearAnswerDiagnostics(shown.copy(messages=emptyList(),archive=messages,sessionStarts=starts,pendingDrafts=pending,
                    restoredWorkspace=null,resumedFromHistory=false,summaryStatus="not_requested",error=null))
                else->shown.copy(archive=messages,sessionStarts=starts,pendingDrafts=pending)
            }
        }
        return if(replace)starts.toHashSet() else starts.toHashSet()-phone.mapTo(HashSet()){it.first().id}
    }

    private fun files(content:BackupContent,replace:Boolean,staging:File) {
        fun staged(name:String)=File(staging,name.replace('/','_'))
        fun move(from:File,to:File){if(!from.renameTo(to)){from.copyTo(to,overwrite=true);from.delete()}}
        if(BackupPart.VOICE_NOTES in content.parts){
            val folder=voiceFolder
            check(folder.isDirectory||folder.mkdirs())
            // The note's own record goes last, so a recording without its record is never shown as a note.
            val names=content.files.filter{it.startsWith("voice/")}.sortedBy{it.endsWith(".json")}
            for(name in names){val target=home(name);if(replace||!File(folder,target.nameWithoutExtension+".json").isFile)move(staged(name),target)}
            if(replace){val kept=names.mapTo(HashSet()){it.removePrefix("voice/")};folder.listFiles().orEmpty().filter{it.name !in kept}.forEach{it.delete()}}
        }
        if(BackupPart.SETTINGS in content.parts&&replace){
            for(name in BackupArchive.pictures.keys)if(name in content.files)move(staged(name),home(name))
            BackupSettings.write(content.settings,::preferences)
        }
    }
}
