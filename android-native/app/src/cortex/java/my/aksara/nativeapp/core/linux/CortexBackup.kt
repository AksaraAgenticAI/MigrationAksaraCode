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
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.EOFException
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.nio.file.FileVisitResult
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.SimpleFileVisitor
import java.nio.file.attribute.BasicFileAttributes
import java.time.LocalDate
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.*
import my.aksara.nativeapp.core.design.*
import my.aksara.nativeapp.feature.backup.*

/**
 * The Ubuntu home folder in one locked file: a gzip tar made by Ubuntu's own tar, inside the encryption of Aksara's Backup.
 * Links and permissions are kept as they are. A backup is unpacked into a new folder and never over existing work.
 */
internal object CortexArchive {
    private const val KIND="aksara-cortex-home"
    private const val VERSION=1
    /** Whoever has these can act as the user somewhere else. They stay on this phone; the person signs in again. */
    internal val secrets=listOf(".ssh",".gnupg",".git-credentials",".netrc",".npmrc",".yarnrc.yml",".pypirc",".aws",".azure",".kube",".docker",".terraform.d",".vault-token",
        ".config/gh",".config/hub",".config/gcloud",".config/git/credentials",".config/op",".config/rclone",".config/containers",".cargo/credentials",".cargo/credentials.toml",
        ".gem/credentials",".bash_history",".python_history",".node_repl_history",
        ".claude",".claude.json",".codex",".gemini",".config/opencode",".local/share/opencode",".local/share/keyrings",".local/state/aksara-agents",".local/state/aksara-workspaces",".aksara*")
    /** Made again by the tools themselves. */
    internal val caches=listOf(".cache",".npm",".bun/install/cache",".cargo/registry",".gradle/caches",".local/share/Trash",".local/share/pnpm/store","aksara-imports/.import-*")

    /** Anchored: ".ssh" is the one in the home folder, not a folder of a project with the same name. */
    internal fun tar(home:String,vararg first:String)=listOf("tar",*first,"--ignore-failed-read","--warning=no-file-ignored","--exclude-caches","--anchored")+
        (secrets+caches).map{"--exclude=./$it"}+listOf("-C",home,".")

    /** Bytes that would be stored. GNU tar does not read the files when it writes to /dev/null. */
    fun measure(home:String,start:(List<String>)->Process):Long {
        val process=start(tar(home,"--totals","-cf","/dev/null"))
        process.outputStream.close();process.inputStream.close()
        val said=process.errorStream.bufferedReader().readText()
        if(!process.waitFor(5,TimeUnit.SECONDS)){process.destroyForcibly();throw IOException("tar")}
        return Regex("Total bytes written: (\\d+)").findAll(said).lastOrNull()?.groupValues?.get(1)?.toLong()?:throw IOException("tar")
    }
    /** [unread] files are not in the backup; [changed] ones were being written meanwhile and may be stored half done. */
    data class Gaps(val unread:Int,val changed:Int)
    fun write(home:String,bytes:Long,key:BackupKey,target:OutputStream,start:(List<String>)->Process,progress:(Long)->Unit={}):Gaps {
        val process=start(tar(home,"-czf","-"))
        try {
            process.outputStream.close()
            val said=Said(process)
            key.seal(target).use{sealed->
                DataOutputStream(sealed).apply{writeUTF(KIND);writeInt(VERSION);writeLong(bytes);flush()}
                copy(process.inputStream,sealed,progress)
                // A tar that stopped early must not leave a file that looks whole.
                if(process.waitFor()>1){target.close();throw IOException("tar ${process.exitValue()}")}
            }
            val lines=said.lines()
            return Gaps(lines.count{"Cannot " in it&&": Warning: " in it},lines.count{it.endsWith(": file changed as we read it")||it.endsWith(": File removed before we read it")})
        } finally {process.destroy()}
    }
    /** Opens a backup far enough to know that it is one of these, and how large its content is. */
    fun open(key:BackupKey,source:InputStream):Pair<Long,InputStream> {
        val opened=key.open(source);val head=DataInputStream(opened)
        val kind=try{head.readUTF()}catch(e:BackupException){throw e}catch(_:IOException){""}
        if(kind!=KIND)throw BackupException(BackupProblem.NOT_A_BACKUP)
        val version=try{head.readInt()}catch(_:EOFException){throw BackupException(BackupProblem.DAMAGED)}
        if(version!=VERSION)throw BackupException(BackupProblem.NEWER_VERSION)
        return head.readLong() to opened
    }
    /** Unpacks [content] into [folder], which must be new. */
    fun unpack(content:InputStream,folder:String,start:(List<String>)->Process,progress:(Long)->Unit={}) {
        val process=start(listOf("tar","-xzpf","-","--no-same-owner","--keep-old-files","-C",folder))
        try {
            val said=Said(process)
            process.inputStream.close()
            var broken:IOException?=null
            try{process.outputStream.use{copy(content,it,progress)}}catch(e:BackupException){process.destroy();throw e}catch(e:IOException){broken=e}
            val exit=process.waitFor()
            if(exit!=0||broken!=null)throw IOException("tar $exit "+said.lines().lastOrNull().orEmpty(),broken)
        } finally {process.destroy()}
    }
    private fun copy(from:InputStream,to:OutputStream,progress:(Long)->Unit) {
        val bytes=ByteArray(64*1024);var total=0L
        while(true){
            if(Thread.interrupted())throw InterruptedException()
            val count=from.read(bytes);if(count<0)return
            to.write(bytes,0,count);total+=count;progress(total)
        }
    }
    /** What tar says is read beside its work: a full pipe would stop it. */
    private class Said(process:Process) {
        private val kept=ArrayList<String>()
        private val reader=Thread{runCatching{process.errorStream.bufferedReader().forEachLine{synchronized(kept){if(kept.size<20_000)kept+=it}}}}.apply{isDaemon=true;start()}
        fun lines():List<String>{reader.join(5_000);return synchronized(kept){kept.toList()}}
    }

    fun newFolder(home:File,day:LocalDate):File {
        repeat(1_000){index->
            val folder=File(home,"restored-$day"+if(index==0)"" else "-${index+1}")
            if(!Files.exists(folder.toPath(),java.nio.file.LinkOption.NOFOLLOW_LINKS)&&folder.mkdir())return folder
        }
        throw IOException("folder")
    }
    /** Removes only what a failed restore had begun; links are removed, never followed. */
    fun remove(folder:File)=runCatching{
        Files.walkFileTree(folder.toPath(),object:SimpleFileVisitor<Path>(){
            override fun preVisitDirectory(dir:Path,attrs:BasicFileAttributes):FileVisitResult{dir.toFile().setWritable(true,true);dir.toFile().setExecutable(true,true);return FileVisitResult.CONTINUE}
            override fun visitFile(file:Path,attrs:BasicFileAttributes):FileVisitResult{Files.delete(file);return FileVisitResult.CONTINUE}
            override fun postVisitDirectory(dir:Path,failed:IOException?):FileVisitResult{Files.delete(dir);return FileVisitResult.CONTINUE}
        })
    }.isSuccess
}

/** One backup or restore at a time. It belongs to the workspace, so closing the page does not end it. */
internal class CortexBackup(private val app:Application,private val scope:CoroutineScope) {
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
    private fun start(command:List<String>)=CortexAgentRuntime.builder(app,home,command).apply{environment()["LC_ALL"]="C"}.start().also{running=it}
    /** A read from tar does not notice that it was cancelled; the end of tar ends it. */
    @Volatile private var running:Process?=null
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
    fun stop(){job?.cancel();running?.destroy()}
    private fun begin(kind:Work,block:()->Outcome) {
        if(work!=Work.NONE)return
        work=kind;moved=0;outcome=null
        job=scope.launch {
            outcome=try {withContext(Dispatchers.IO){runInterruptible{block()}}}
                catch(e:CancellationException){Outcome.Stopped}
                catch(e:BackupException){if(isActive)Outcome.Refused(e.problem) else Outcome.Stopped}
                catch(_:Exception){if(isActive)Outcome.Failed(kind==Work.SAVING) else Outcome.Stopped}
                finally{work=Work.NONE;running=null}
        }
    }
    private companion object { const val RESERVE=256L*1024*1024 }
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
        LinearProgressIndicator(Modifier.fillMaxWidth(),color=uiAccent(),trackColor=AksaraUnifiedGlass.muted.copy(alpha=.22f))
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
