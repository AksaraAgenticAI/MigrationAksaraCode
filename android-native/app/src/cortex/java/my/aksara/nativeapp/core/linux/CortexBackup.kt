package my.aksara.nativeapp.core.linux

import android.app.Application
import android.net.Uri
import android.provider.DocumentsContract
import android.text.format.Formatter
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import java.io.File
import java.io.IOException
import java.time.LocalDate
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.*
import my.aksara.nativeapp.core.design.*
import my.aksara.nativeapp.feature.backup.*
import my.aksara.nativeapp.feature.chat.NativeRuntimeBus

/** One backup or restore at a time. It belongs to the workspace, so closing the page does not end it. */
internal class CortexBackup(private val app:Application,private val scope:CoroutineScope,private val changed:()->Unit={}) {
    enum class Work { NONE,SAVING,RESTORING }
    sealed interface Outcome {
        data class Saved(val bytes:Long,val gaps:CortexArchive.Gaps):Outcome
        data class Restored(val folder:String):Outcome
        data class Refused(val problem:BackupProblem):Outcome
        data class NoSpace(val needed:Long,val free:Long):Outcome
        data class Failed(val saving:Boolean):Outcome
        data object Stopped:Outcome
    }
    var work by mutableStateOf(Work.NONE);private set
    var moved by mutableLongStateOf(0L);private set
    var outcome by mutableStateOf<Outcome?>(null)
    private var job:Job?=null
    private val home get()=CortexPreviewRuntime.home(app)
    private fun guest(file:File)=CortexPreviewRuntime.agentPath(app,file.absolutePath)
    private fun start(command:List<String>):Process {
        if(Thread.currentThread().isInterrupted)throw InterruptedException()
        val process=CortexAgentRuntime.builder(app,home,command).apply{environment()["LC_ALL"]="C"}.start()
        running=process
        if(Thread.currentThread().isInterrupted||stopRequested){
            process.destroyForcibly()
            runCatching{process.waitFor(2,TimeUnit.SECONDS)}
            throw InterruptedException()
        }
        return process
    }
    /** A read from tar does not notice that it was cancelled; the end of tar ends it. */
    @Volatile private var running:Process?=null
    @Volatile private var stopRequested=false
    private fun report(bytes:Long){moved=bytes}

    fun save(target:Uri,passphrase:String)=begin(Work.SAVING) {
        var whole=false
        try {
            val folder=guest(home)
            val bytes=CortexArchive.measure(folder,::start)
            val key=BackupKey.create(passphrase)
            val output=app.contentResolver.openOutputStream(target,"wt")?:throw IOException("target")
            val gaps=output.use{CortexArchive.write(folder,bytes,key,it,::start,::report)}
            // Read back from where it was saved, to the last sealed piece.
            app.contentResolver.openInputStream(target)!!.use{source->
                val content=CortexArchive.open(key,source).second;val piece=ByteArray(64*1024)
                while(content.read(piece)>=0)if(Thread.interrupted())throw InterruptedException()
            }
            whole=true
            Outcome.Saved(bytes,gaps)
        } finally {if(!whole)runCatching{DocumentsContract.deleteDocument(app.contentResolver,target)}}
    }
    fun restore(source:Uri,passphrase:String)=begin(Work.RESTORING) {
        fun input()=app.contentResolver.openInputStream(source)?:throw IOException("source")
        val key=input().use{BackupKey.of(passphrase,it)}
        input().use{stream->
            val (bytes,content)=CortexArchive.open(key,stream)
            val free=home.usableSpace;val needed=bytes+bytes/20+RESERVE
            if(free<needed)return@begin Outcome.NoSpace(needed,free)
            val folder=CortexArchive.newFolder(home,LocalDate.now());var whole=false
            try {CortexArchive.unpack(content,guest(folder),::start,::report);whole=true}
            finally {if(!whole)CortexArchive.remove(folder)}
            Outcome.Restored(folder.name)
        }
    }
    fun stop(){
        stopRequested=true
        job?.cancel()
        val process=running ?: return
        // Process termination may close a blocking pipe; never do it on Main.
        scope.launch(Dispatchers.IO){if(process.isAlive)process.destroyForcibly()}
    }
    private fun begin(kind:Work,block:()->Outcome) {
        if(work!=Work.NONE)return
        stopRequested=false
        work=kind;moved=0;outcome=null;changed()
        NativeRuntimeBus.publish(OPERATION,if(kind==Work.SAVING)"saving" else "restoring")
        NativeRuntimeBus.cancellations.register(LABEL,this,::stop)
        job=scope.launch(start=CoroutineStart.UNDISPATCHED) {
            outcome=try {withContext(Dispatchers.IO){runInterruptible{block()}}}
                catch(e:CancellationException){Outcome.Stopped}
                catch(e:BackupException){if(isActive)Outcome.Refused(e.problem) else Outcome.Stopped}
                catch(_:Exception){if(isActive)Outcome.Failed(kind==Work.SAVING) else Outcome.Stopped}
                finally{
                    work=Work.NONE;running=null;changed()
                    NativeRuntimeBus.cancellations.unregister(LABEL,this@CortexBackup)
                    NativeRuntimeBus.publish(OPERATION,"idle")
                }
        }
    }
    private companion object {
        const val RESERVE=256L*1024*1024
        const val OPERATION="cortex.backup"
        /** The name of this work in the Dynamic Island. */
        const val LABEL="Cortex Backup"
    }
}

private enum class BackupStep { START,SAVE,RESTORE }

@Composable internal fun CortexBackupPanel(backup:CortexBackup) {
    val context=LocalContext.current
    var step by remember{mutableStateOf(BackupStep.START)}
    var first by remember{mutableStateOf("")};var second by remember{mutableStateOf("")}
    var file by remember{mutableStateOf<Uri?>(null)}
    fun clear(){step=BackupStep.START;first="";second="";file=null}
    val save=rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")){target->
        if(target!=null&&first.length>=BackupKey.MIN_PASSPHRASE){backup.save(target,first);clear()}
    }
    val pick=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()){chosen->if(chosen!=null){clear();file=chosen;step=BackupStep.RESTORE}}
    if(backup.work!=CortexBackup.Work.NONE) {
        val size=Formatter.formatShortFileSize(context,backup.moved)
        BackupText(if(backup.work==CortexBackup.Work.SAVING)uiLabel("Saving and checking… $size","Menyimpan dan menyemak… $size") else uiLabel("Restoring… $size","Memulihkan… $size"),strong=true)
        LinearProgressIndicator(Modifier.fillMaxWidth(),color=uiTextColor(AksaraUnifiedGlass.primary),trackColor=uiTextColor(AksaraUnifiedGlass.muted).copy(alpha=.22f))
        BackupText(uiLabel("You may close this page. Keep Aksara running.","Halaman ini boleh ditutup. Biarkan Aksara berjalan."))
        AksaraButton(uiLabel("Stop","Henti"),{backup.stop()},Modifier.fillMaxWidth(),height=44.dp)
        return
    }
    backup.outcome?.let{done->
        val error=done !is CortexBackup.Outcome.Saved&&done !is CortexBackup.Outcome.Restored&&done!=CortexBackup.Outcome.Stopped
        BackupText(when(done){
            is CortexBackup.Outcome.Saved->uiLabel("Saved and read back to its end. Keep the file and its passphrase in separate places.","Disimpan dan dibaca semula sampai habis. Simpan fail dan kata laluannya di tempat berasingan.")+
                (if(done.gaps.unread>0)" "+uiLabel("${done.gaps.unread} files could not be read and are not in it.","${done.gaps.unread} fail tidak dapat dibaca dan tiada di dalamnya.") else "")+
                (if(done.gaps.changed>0)" "+uiLabel("${done.gaps.changed} files were changing meanwhile and may be incomplete. Stop running tasks and back up again.","${done.gaps.changed} fail sedang berubah dan mungkin tidak lengkap. Hentikan tugasan dan buat backup semula.") else "")
            is CortexBackup.Outcome.Restored->uiLabel("Restored to ~/${done.folder}. Nothing else was changed; move what you need from there.","Dipulihkan ke ~/${done.folder}. Yang lain tidak berubah; pindahkan apa yang anda perlukan dari situ.")
            is CortexBackup.Outcome.Refused->backupProblemText(done.problem)
            is CortexBackup.Outcome.NoSpace->uiLabel("It needs ","Ia perlukan ")+Formatter.formatShortFileSize(context,done.needed)+uiLabel(" and this phone has "," dan telefon ini ada ")+Formatter.formatShortFileSize(context,done.free)+uiLabel(" free. Nothing was changed."," kosong. Tiada apa-apa yang berubah.")
            is CortexBackup.Outcome.Failed->if(done.saving)uiLabel("The backup was not saved. Your files are unchanged; try another place.","Backup tidak disimpan. Fail anda tidak berubah; cuba tempat lain.") else uiLabel("Not restored. Your files are unchanged.","Tidak dipulihkan. Fail anda tidak berubah.")
            CortexBackup.Outcome.Stopped->uiLabel("Stopped. Your files are unchanged.","Dihentikan. Fail anda tidak berubah.")
        },strong=!error,error=error)
    }
    when(step) {
        BackupStep.START->{
            BackupText(uiLabel("Your Ubuntu files in one locked file: projects, scripts and settings, with their links and permissions. You choose where it is kept.","Fail Ubuntu anda dalam satu fail berkunci: projek, skrip dan tetapan, bersama link dan permission. Anda pilih tempat simpannya."))
            BackupText(uiLabel("Not included: SSH keys, sign-ins and agent credentials, agent history, caches, installed packages and shared phone storage. After a restore you sign in again.","Tidak disertakan: kunci SSH, log masuk dan kredensial agen, sejarah agen, cache, pakej yang dipasang dan storan telefon. Selepas pulih, anda log masuk semula."))
            BackupText(uiLabel("Files inside a project, such as .env, are included. The passphrase protects them.","Fail dalam projek, seperti .env, disertakan. Kata laluan melindunginya."))
            Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                AksaraButton(uiLabel("Back up","Buat backup"),{backup.outcome=null;step=BackupStep.SAVE},Modifier.weight(1f).testTag("cortex-backup-make"),height=46.dp)
                AksaraButton(uiLabel("Restore","Pulihkan"),{backup.outcome=null;runCatching{pick.launch(arrayOf("*/*"))}},Modifier.weight(1f).testTag("cortex-backup-restore"),height=46.dp)
            }
            BackupText(uiLabel("A restore goes into a new folder in your home, never over your work.","Pemulihan masuk ke folder baharu dalam home, tidak sekali-kali menimpa kerja anda."))
        }
        BackupStep.SAVE->{
            BackupText(uiLabel("Without this passphrase nobody can open the file. Use a long sentence that you will remember.","Tanpa kata laluan ini, tiada siapa boleh membuka fail itu. Guna ayat panjang yang mudah diingat."))
            PassphraseField(first,uiLabel("Passphrase","Kata laluan"),true,"cortex-passphrase"){first=it}
            PassphraseField(second,uiLabel("The same passphrase again","Kata laluan yang sama sekali lagi"),true,"cortex-passphrase-again"){second=it}
            val short=first.length<BackupKey.MIN_PASSPHRASE
            if(first.isNotEmpty()&&short)BackupText(uiLabel("At least ${BackupKey.MIN_PASSPHRASE} characters.","Sekurang-kurangnya ${BackupKey.MIN_PASSPHRASE} aksara."))
            else if(second.isNotEmpty()&&first!=second)BackupText(uiLabel("The two are not the same yet.","Kedua-duanya belum sama."))
            BackupText(uiLabel("If you forget it, this backup cannot be opened again. There is no other way in.","Jika terlupa, backup ini tidak boleh dibuka lagi. Tiada jalan lain."),strong=true)
            BackupButtons({clear()},uiLabel("Save the file","Simpan fail"),!short&&first==second){runCatching{save.launch("cortex-"+LocalDate.now()+".aksara")}}
        }
        BackupStep.RESTORE->{
            BackupText(uiLabel("Type the passphrase of this backup. Its files go into a new folder.","Taip kata laluan backup ini. Failnya masuk ke folder baharu."))
            PassphraseField(first,uiLabel("Passphrase","Kata laluan"),true,"cortex-passphrase"){first=it}
            BackupButtons({clear()},uiLabel("Restore","Pulihkan"),first.isNotEmpty()&&file!=null){file?.let{backup.restore(it,first)};clear()}
        }
    }
}
@Composable private fun BackupButtons(onCancel:()->Unit,action:String,enabled:Boolean,onAction:()->Unit)=Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
    AksaraButton(uiLabel("Cancel","Batal"),onCancel,Modifier.weight(1f),height=46.dp)
    AksaraButton(action,onAction,Modifier.weight(1f).testTag("cortex-backup-go"),height=46.dp,enabled=enabled)
}
