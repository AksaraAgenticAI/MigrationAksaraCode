package my.aksara.nativeapp.core.linux

import java.io.*
import java.nio.file.FileVisitResult
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.SimpleFileVisitor
import java.nio.file.attribute.BasicFileAttributes
import java.time.LocalDate
import java.util.concurrent.TimeUnit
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

    /** tar still visits every file, and a large home takes minutes. This ends only a tar that hangs;
     * cancelling interrupts the wait at once. */
    internal const val MEASURE_TIMEOUT_MS=600_000L
    /** How often, 10 ms apart, the messages of an ended tar are found empty before they count as complete. */
    private const val QUIET=10
    /** Bytes that would be stored. GNU tar does not read the files when it writes to /dev/null. */
    fun measure(home:String,start:(List<String>)->Process,timeoutMs:Long=MEASURE_TIMEOUT_MS):Long {
        val began=System.nanoTime()
        val process=start(tar(home,"--totals","-cf","/dev/null"))
        val said=Said(process)
        try {
            process.outputStream.close();process.inputStream.close()
            fun remaining()=(timeoutMs-TimeUnit.NANOSECONDS.toMillis(System.nanoTime()-began)).coerceAtLeast(0)
            if (!process.waitFor(remaining(),TimeUnit.MILLISECONDS) || !said.await(remaining()))
                throw IOException("tar measurement timed out")
            if(process.exitValue()>1)throw IOException("tar measurement failed")
            return said.total ?: throw IOException("tar measurement did not report size")
        } finally { finish(process,said) }
    }
    /** [unread] files are not in the backup; [changed] ones were being written meanwhile and may be stored half done. */
    data class Gaps(val unread:Int,val changed:Int)
    fun write(home:String,bytes:Long,key:BackupKey,target:OutputStream,start:(List<String>)->Process,progress:(Long)->Unit={}):Gaps {
        val process=start(tar(home,"-czf","-"))
        val said=Said(process)
        try {
            process.outputStream.close()
            key.seal(target).use{sealed->
                DataOutputStream(sealed).apply{writeUTF(KIND);writeInt(VERSION);writeLong(bytes);flush()}
                copy(process.inputStream,sealed,progress)
                // A tar that stopped early must not leave a file that looks whole.
                if(process.waitFor()>1){target.close();throw IOException("tar ${process.exitValue()}")}
            }
            if(!said.await(5_000))throw IOException("tar diagnostics incomplete")
            return Gaps(said.unread,said.changed)
        } finally {finish(process,said)}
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
        val said=Said(process)
        try {
            process.inputStream.close()
            var broken:IOException?=null
            try{process.outputStream.use{copy(content,it,progress)}}catch(e:BackupException){process.destroy();throw e}catch(e:IOException){broken=e}
            val exit=process.waitFor()
            if(!said.await(5_000))throw IOException("tar diagnostics incomplete")
            if(exit!=0||broken!=null)throw IOException("tar $exit "+said.last.orEmpty(),broken)
        } finally {finish(process,said)}
    }
    private fun copy(from:InputStream,to:OutputStream,progress:(Long)->Unit) {
        val bytes=ByteArray(64*1024);var total=0L
        while(true){
            if(Thread.interrupted())throw InterruptedException()
            val count=from.read(bytes);if(count<0)return
            to.write(bytes,0,count);total+=count;progress(total)
        }
    }
    /** Drain stderr concurrently with waitFor, keeping counts and the last
     * totals line rather than retaining the entire archive's diagnostic text. */
    private class Said(process:Process) {
        private val totalPattern=Regex("Total bytes written: (\\d+)")
        @Volatile var total:Long?=null;private set
        @Volatile var unread=0;private set
        @Volatile var changed=0;private set
        @Volatile var last:String?=null;private set
        @Volatile private var complete=false
        private val reader=Thread({
            try {
                val input=process.errorStream
                val chunk=ByteArray(8192)
                val line=java.io.ByteArrayOutputStream()
                fun accept(){
                    val text=line.toString("UTF-8").trimEnd('\r')
                    last=text.take(1_024)
                    totalPattern.find(text)?.groupValues?.get(1)?.toLongOrNull()?.let{total=it}
                    if("Cannot " in text&&": Warning: " in text)unread++
                    if(text.endsWith(": file changed as we read it")||text.endsWith(": File removed before we read it"))changed++
                    line.reset()
                }
                // Only the direct child's output counts. Never await EOF from
                // an inherited pipe after that child has exited. What it wrote last
                // can arrive just after it is seen to have exited, while the runtime
                // moves the rest of the pipe into memory: only a quiet pipe is at its end.
                var quiet=0
                while(true){
                    val alive=process.isAlive
                    val available=try{input.available()}catch(e:IOException){if(alive)throw e else 0}
                    if(available==0){
                        if(!alive&&++quiet>=QUIET)break
                        Thread.sleep(10)
                        continue
                    }
                    quiet=0
                    val n=input.read(chunk,0,minOf(chunk.size,available))
                    if(n<0)break
                    for(i in 0 until n){
                        if(chunk[i]==10.toByte())accept()
                        else if(line.size()<65_536)line.write(chunk[i].toInt())
                    }
                }
                if(line.size()>0)accept()
                complete=true
            }catch(_:IOException){}catch(_:InterruptedException){}
        },"cortex-backup-stderr").apply{isDaemon=true;start()}
        fun await(timeoutMs:Long):Boolean {
            if(timeoutMs>0)reader.join(timeoutMs)
            return !reader.isAlive&&complete
        }
    }

    /** Finally runs on the backup worker, not Android Main. Reap the exact child
     * even on interruption, restore the interrupt flag for structured cancellation. */
    private fun finish(process:Process,said:Said) {
        var interrupted=Thread.interrupted()
        try {
            if(process.isAlive)process.destroyForcibly()
            try { process.waitFor(2,TimeUnit.SECONDS) }
            catch(_:InterruptedException){interrupted=true}
            // Close after termination so the reader can see EOF; on Android this
            // is the direct runner's own pipes, not any unrelated process.
            try{said.await(1_000)}catch(_:InterruptedException){interrupted=true}
            runCatching{process.outputStream.close()}
            runCatching{process.inputStream.close()}
            runCatching{process.errorStream.close()}
        }finally{if(interrupted)Thread.currentThread().interrupt()}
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
