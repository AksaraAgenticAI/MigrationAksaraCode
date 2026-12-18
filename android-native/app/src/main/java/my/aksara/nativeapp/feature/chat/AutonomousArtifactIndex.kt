package my.aksara.nativeapp.feature.chat

import android.content.Context
import java.io.File
import java.nio.file.Files
import java.util.UUID
import java.util.zip.ZipFile
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

internal object AutonomousArtifactIndex {
    fun list(context:Context):String {
        val root=File(context.filesDir,"autonomous-artifacts")
        if(Files.isSymbolicLink(root.toPath()))return "Artifact root tidak sah."
        return root.listFiles().orEmpty().sortedByDescending{it.lastModified()}.take(100).mapNotNull{folder->
            val a=AutonomousArtifacts.lookup(context,folder.name)?:return@mapNotNull null
            folder.name+" · "+a.kind.name+" · "+a.file.length()+" bytes"
        }.joinToString("\n").ifBlank{"Tiada artifak tersedia."}+"\n\n/agent artifact: ID untuk akses fail."
    }
    suspend fun copyToMessage(context:Context,sourceId:String,targetId:String):File {
        require(UUID.fromString(sourceId).toString()==sourceId&&UUID.fromString(targetId).toString()==targetId)
        val a=requireNotNull(AutonomousArtifacts.lookup(context,sourceId)){"Artifak tidak tersedia."}
        val base=File(context.filesDir,"autonomous-artifacts")
        require(!Files.isSymbolicLink(base.toPath())&&base.usableSpace>a.file.length()+16L*1024*1024)
        val dir=File(base,targetId);require(dir.mkdir())
        val out=File(dir,a.kind.nameOnDisk);var ok=false
        val expectedBytes=a.file.length();val modified=a.file.lastModified()
        try{
            a.file.inputStream().buffered().use{input->out.outputStream().buffered().use{output->
                val buffer=ByteArray(65536);var copied=0L
                while(true){currentCoroutineContext().ensureActive();val n=input.read(buffer);if(n<0)break;copied+=n;require(copied<=expectedBytes);output.write(buffer,0,n)}
                require(copied==expectedBytes)
            }}
            require(out.length()==expectedBytes&&a.file.length()==expectedBytes&&a.file.lastModified()==modified){"Artifak sumber berubah semasa disalin."}
            AutonomousArtifacts.mark(context,targetId,a.kind,out);ok=true;return out
        }finally{if(!ok){out.delete();File(dir,"ready.json").delete();dir.delete()}}
    }
    fun cleanInterrupted(context:Context,id:String,filename:String){
        require(filename in setOf("output.zip","output.txt"))
        cleanUnpublished(context,id,filename)
    }
    internal fun cleanInterruptedExport(context:Context,id:String,kind:AutonomousCore.Kind){
        require(kind in setOf(AutonomousCore.Kind.PDF,AutonomousCore.Kind.DOCX,AutonomousCore.Kind.REPORT,
            AutonomousCore.Kind.CODE,AutonomousCore.Kind.TEXT,AutonomousCore.Kind.CSV,AutonomousCore.Kind.JSON,
            AutonomousCore.Kind.HTML,AutonomousCore.Kind.XLSX,AutonomousCore.Kind.PPTX))
        cleanUnpublished(context,id,kind.nameOnDisk)
    }
    private fun cleanUnpublished(context:Context,id:String,filename:String){
        require(UUID.fromString(id).toString()==id)
        val base=File(context.filesDir,"autonomous-artifacts");require(!Files.isSymbolicLink(base.toPath()))
        val dir=File(base,id);if(!dir.exists())return
        require(dir.isDirectory&&!Files.isSymbolicLink(dir.toPath())&&AutonomousArtifacts.lookup(context,id)==null)
        val children=dir.listFiles().orEmpty()
        require(children.all{it.name==filename&&it.isFile&&!Files.isSymbolicLink(it.toPath())}){"Fail pemulihan tidak dikenali; gunakan ID baharu."}
        children.forEach{require(it.delete())};require(dir.delete())
    }
    fun members(file:File):List<String> = ZipFile(file).use{z->
        z.entries().asSequence().filter{!it.isDirectory&&safeMember(it.name)&&it.size in 1..AutonomousVideo.MAX_BYTES}.take(4096).map{it.name}.toList()
    }
    suspend fun stageMember(context:Context,file:File,name:String):File {
        require(safeMember(name))
        val limit=256L*1024*1024
        val root=File(context.cacheDir,"cortex-open").apply{mkdirs()}
        require(root.isDirectory&&!Files.isSymbolicLink(root.toPath()))
        root.listFiles()?.filter{!Files.isSymbolicLink(it.toPath())&&System.currentTimeMillis()-it.lastModified()>24*60*60*1000L}?.forEach{it.deleteRecursively()}
        val folder=File(root,UUID.randomUUID().toString());require(folder.mkdir())
        val target=File(folder,name.substringAfterLast('/'))
        var ok=false
        try{
            ZipFile(file).use{z->
                val member=requireNotNull(z.getEntry(name))
                require(!member.isDirectory&&member.size in 1..limit&&root.usableSpace>member.size+8L*1024*1024)
                target.outputStream().use{out->exportMember(file,name,out)}
            }
            ok=true;return target
        }finally{if(!ok)folder.deleteRecursively()}
    }
    fun safeMember(name:String)=name.length in 1..512&&!name.startsWith("/")&&!name.contains('\\')&&!name.contains(':')&&name.split('/').all{it.isNotBlank()&&it!="."&&it!=".."&&!it.startsWith(".")}
    suspend fun exportMember(file:File,name:String,output:java.io.OutputStream){
        require(safeMember(name))
        ZipFile(file).use{z->
            val e=requireNotNull(z.getEntry(name));require(!e.isDirectory&&e.size in 1..AutonomousVideo.MAX_BYTES)
            z.getInputStream(e).use{input->val buffer=ByteArray(65536);var total=0L;val crc=java.util.zip.CRC32()
                while(true){currentCoroutineContext().ensureActive();val n=input.read(buffer);if(n<0)break;total+=n;require(total<=e.size);crc.update(buffer,0,n);output.write(buffer,0,n)}
                require(total==e.size&&(e.crc<0||crc.value==e.crc)){"CRC artifak tidak sepadan."}
            }
        }
    }
}
internal object AutonomousExecutionDiagnostics {
    fun report(context:Context):String{
        val runtime=AksaraRuntimeSampler.sample(context)
        val n=context.getSystemService(android.app.NotificationManager::class.java)
        val active=AutonomousMediaService.updates.value
        return buildString{
            append("Aksara Unified Runtime V25\n")
            append("Active: ").append(AutonomousMediaService.activeId()?:"none").append('\n')
            append("Runtime: ").append(active?.state?:"idle").append('\n')
            append("Notifications: ").append(if(n.areNotificationsEnabled())"enabled" else "disabled").append('\n')
            append("RAM: ").append(runtime.memory).append("\nHeap: ").append(runtime.heap)
            append("\nStorage: ").append(runtime.storage).append("\nBattery: ").append(runtime.battery)
            append("\nThermal: ").append(runtime.thermal).append("\nNetwork: ").append(runtime.network)
            append("\n\n").append(AutonomousProcessSupervisor.report())
            append("\n\n").append(AutonomousRuntimeCatalog.metrics())
            append("\n\n").append(NativeRuntimeBus.agentReport())
        }
    }
}
internal object AutonomousProcessSupervisor {
    data class Record(val label:String,val process:Process,val started:Long,val owner:String)
    private val processes=java.util.concurrent.ConcurrentHashMap<Process,Record>()
    fun track(process:Process,label:String,owner:String="chat"):Process{
        require(owner in setOf("chat","code"))
        processes[process]=Record(label,process,android.os.SystemClock.elapsedRealtime(),owner);return process
    }
    // Let the existing Cortex supervisor receive TERM and reap its own
    // descendants (including nested groups). Never kill a shared Hermes gateway.
    fun release(process:Process?){releaseWithGrace(process,6)}
    fun releaseWithGrace(process:Process?,seconds:Long):Boolean{
        if(process==null)return true
        require(seconds in 1..12)
        var graceful=true
        try{
            if(process.isAlive){
                process.destroy()
                if(!process.waitFor(seconds,java.util.concurrent.TimeUnit.SECONDS)){
                    graceful=false
                    process.destroyForcibly()
                    process.waitFor(2,java.util.concurrent.TimeUnit.SECONDS)
                }
            }
        }catch(e:InterruptedException){
            graceful=false
            process.destroyForcibly()
            Thread.currentThread().interrupt()
        }finally{
            if(!process.isAlive)processes.remove(process)
            else android.util.Log.w("AksaraAutonomous","Owned process termination not yet confirmed")
        }
        return graceful&&!process.isAlive
    }
    fun report():String{
        val active=processes.values.filter{it.process.isAlive}
        return "Managed Linux processes: "+active.size+"\n"+active.joinToString("\n"){it.owner+" · "+it.label+" · "+(android.os.SystemClock.elapsedRealtime()-it.started)+" ms"}
    }
    fun stopAll(){
        // Autonomous media service owns Chat only; never stop Code on its teardown.
        val owned=processes.values.filter{it.owner=="chat"}.map{it.process}
        if(owned.isEmpty())return
        // Foreground-service callbacks run on Main. Signal immediately, then
        // perform bounded waits off the UI thread only for these exact handles.
        owned.forEach{if(it.isAlive)it.destroy()}
        if(android.os.Looper.myLooper()==android.os.Looper.getMainLooper()){
            Thread({owned.forEach(::release)},"aksara-autonomous-reap").apply{isDaemon=true;start()}
        }else owned.forEach(::release)
    }
}
