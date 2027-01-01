package my.aksara.nativeapp.feature.backup

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.system.Os
import android.system.OsConstants
import java.io.File
import java.io.IOException
import java.security.KeyStore
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import my.aksara.nativeapp.core.storage.AesGcmArchiveCipher

/** Cold-start recovery runs off Main, before the host exposes any restored store.
 * A failed recovery retains its authenticated undo generation and fails closed.
 * No process is killed, and no canonical generation is silently discarded. */
internal object RestoreRecovery {
    enum class State { READY,RECOVERING,FAILED }
    private val mutable=MutableStateFlow(State.READY)
    val state:StateFlow<State> get()=mutable
    private val scope=CoroutineScope(SupervisorJob()+Dispatchers.IO)
    @Volatile private var job:Deferred<Unit>?=null
    private var started=false
    private var inProcessRecovery:(suspend ()->Unit)?=null

    private fun root(context:Context)=File(context.noBackupFilesDir,"restore-journal-v1")
    fun hasPending(context:Context)=File(root(context),"active").exists()

    @Synchronized fun start(context:Context) {
        if(started)return
        started=true
        launch(context.applicationContext)
    }
    @Synchronized fun retry(context:Context) {
        if(mutable.value!=State.FAILED)return
        launch(context.applicationContext)
    }
    private fun launch(context:Context) {
        val leftovers=listOf("preparing","completed").any{File(root(context),it).exists()}
        if(!hasPending(context)&&!leftovers&&inProcessRecovery==null){mutable.value=State.READY;return}
        mutable.value=State.RECOVERING
        job=scope.async {
            try {
                val retry=inProcessRecovery
                if(retry!=null)retry() else {
                    val journal=journal(context)
                    journal.lock().use {
                        if(journal.pending)journal.rollback{BackupSettings.undo(it){name->context.getSharedPreferences(name,Context.MODE_PRIVATE)}}
                        else runCatching{journal.discardInactive()} // cleanup alone never blocks sound canonical data
                    }
                }
                // A recovered settings generation can contain old swatches. Retire them
                // before exposing the restored owner to any module or host controller.
                my.aksara.nativeapp.core.design.migrateRetiredAppearanceSwatches(context)
                inProcessRecovery=null
                mutable.value=State.READY
            }catch(e:Throwable){mutable.value=State.FAILED;throw e}
        }
    }
    suspend fun awaitReady(context:Context) {
        start(context)
        // Keep startup consumers suspended through a failed attempt and Retry;
        // do not poison the process-owned ChatViewModel with a partial load.
        mutable.first{it==State.READY}
        requireReady()
    }
    fun requireReady() {
        if(mutable.value!=State.READY)throw IOException("Restore recovery is not complete")
    }
    /** A failed in-process rollback leaves the same gate as a failed cold recovery. */
    fun failed(retry:suspend ()->Unit){inProcessRecovery=retry;mutable.value=State.FAILED}

    fun journal(context:Context):RestoreJournal {
        // Android may alias /data/user/0 to /data/data. Resolve only the
        // framework sandbox prefix. Journal checks still examine every child.
        val sandbox=context.dataDir.absoluteFile
        val files=restoreSandboxPath(sandbox,context.filesDir)
        val privateFiles=restoreSandboxPath(sandbox,context.noBackupFilesDir)
        val targets=linkedMapOf<String,File>(
            "sessions" to File(privateFiles,"sessions-v2"),
            "writing" to File(files,"writing"),"voice" to File(files,"voice-notes")
        )
        fun atomic(id:String,file:File){
            targets[id]=file;targets["$id-bak"]=File(file.path+".bak");targets["$id-new"]=File(file.path+".new")
        }
        atomic("context",File(privateFiles,"context-v1.enc"))
        atomic("pending",File(privateFiles,"offline-drafts-v1.enc"))
        atomic("marks",File(privateFiles,"session-marks-v1.enc"))
        atomic("workspace",File(privateFiles,"workspace-checkpoint-v1.enc"))
        atomic("stream",File(privateFiles,"session-stream-checkpoint-v1.enc"))
        BackupArchive.pictures.forEach{(id,path)->atomic(id,File(files,path))}
        val key by lazy {
            val keys=KeyStore.getInstance("AndroidKeyStore").apply{load(null)}
            val existing=keys.getKey("aksara.restore.undo.v1",null) as? SecretKey
            if(existing==null&&hasPending(context))throw IOException("Restore recovery key unavailable")
            existing?:KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES,"AndroidKeyStore").apply{
                init(KeyGenParameterSpec.Builder("aksara.restore.undo.v1",KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())
            }.generateKey()
        }
        return RestoreJournal(File(privateFiles,"restore-journal-v1"),targets,AesGcmArchiveCipher{key},::syncDirectory)
    }
    fun targetIds(parts:Set<BackupPart>,replace:Boolean):Set<String> = buildSet {
        fun atomic(id:String){add(id);add("$id-bak");add("$id-new")}
        if(BackupPart.CHAT in parts){add("sessions");atomic("pending");atomic("stream");atomic("marks");atomic("workspace")}
        // Chat replacement may invalidate a summary even without MEMORY.
        if(BackupPart.MEMORY in parts||BackupPart.CHAT in parts)atomic("context")
        if(BackupPart.WRITING in parts)add("writing")
        if(BackupPart.VOICE_NOTES in parts)add("voice")
        if(BackupPart.SETTINGS in parts&&replace)BackupArchive.pictures.keys.forEach(::atomic)
    }
    private fun syncDirectory(file:File) {
        val fd=Os.open(file.absolutePath,OsConstants.O_RDONLY,0)
        try{Os.fsync(fd)}finally{Os.close(fd)}
    }
}
