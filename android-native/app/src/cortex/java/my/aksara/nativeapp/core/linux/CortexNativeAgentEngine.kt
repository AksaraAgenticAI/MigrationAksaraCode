package my.aksara.nativeapp.core.linux

import android.content.Context
import android.os.SystemClock
import kotlinx.coroutines.*
import org.json.JSONObject
import org.json.JSONArray
import java.io.RandomAccessFile
import java.io.File
import java.nio.file.Files
import java.util.concurrent.TimeUnit

internal data class CortexAgentEvent(val type:String,val label:String="",val text:String="",val session:String="",val code:Int?=null,val detail:String="")
internal data class CortexAgentResult(val exit:Int,val events:Int,val terminal:Boolean,val session:String,val answer:String)
internal object CortexNativeAgentEngine {
    private const val script="/usr/local/bin/aksara-agents"
    private const val limit=768*1024
    private const val installLimit=16*1024*1024
    private const val chunk=256*1024
    private val stageIds=setOf("preflight","download","extract","source","environment","compatibility","dependencies","products","launcher","receipt")
    private val sessionPattern=Regex("[A-Za-z0-9_.:-]{1,160}")
    private fun safeSession(s:String)=s.takeIf{sessionPattern.matches(it)}.orEmpty()
    private fun clean(s:String)=s.filter{it=='\n'||it=='\t'||!Character.isISOControl(it)}
    private fun redactLog(s:String)=clean(s).replace(Regex("(?i)(https?://)[^\\s/@]+:[^\\s/@]+@"),"$1<redacted>@")
        .replace(Regex("(?i)(authorization|api[_-]?key|access[_-]?token|password|secret|bearer)([=:\\s]+)[^\\s,;]+"),"$1$2<redacted>").take(500)
    fun workspace(context:Context,name:String):File {
        require(Regex("[A-Za-z0-9][A-Za-z0-9_-]{0,47}").matches(name)){"Workspace name: letters, numbers, underscore or hyphen."}
        val base=CortexAgentRuntime.workspace(context).canonicalFile
        val dir=File(base,name)
        require(!Files.isSymbolicLink(dir.toPath()) && (dir.isDirectory||dir.mkdir()) && dir.canonicalFile.parentFile==base)
        return dir
    }
    fun parse(id:String,line:String):CortexAgentEvent? {
        if(line.startsWith("@AKSARA_STAGE\t")) {
            val a=line.split('\t')
            return if(a.size==3&&a[1] in stageIds&&a[2] in setOf("running","completed")) CortexAgentEvent("stage",a[1],a[2]) else null
        }
        val j=runCatching{JSONObject(line)}.getOrNull()?:return null
        val type=j.optString("type")
        val part=j.optJSONObject("part")
        val sid=safeSession(j.optString("session_id",j.optString("sessionID",part?.optString("sessionID").orEmpty())))
        if(id=="hermes") return when(type) {
            "system" -> CortexAgentEvent("start",clean(j.optString("model")).take(160),session=sid)
            "text" -> CortexAgentEvent("text",text=clean(j.optString("text")).take(32000),session=sid)
            "tool_use" -> CortexAgentEvent("tool",clean(j.optString("name")).take(100),session=sid,
                detail=j.optJSONObject("input")?.optString("command").orEmpty().takeIf{it.isNotBlank()}?.let{"Command: "+redactLog(it)}.orEmpty())
            "tool_result" -> CortexAgentEvent("tool_result",clean(j.optString("name")).take(100),if(j.optBoolean("is_error"))"Error" else "Returned",sid,
                detail=redactLog(j.optString("output")))
            "result" -> CortexAgentEvent("result",if(j.optBoolean("replay_gap"))"Recovered Final Result" else "Final Result",clean(j.optString("text")).take(100000),sid,j.optInt("exit_code",-1))
            else -> null
        }
        return when(type) {
            "step_start" -> CortexAgentEvent("start","Step Started",session=sid)
            "text" -> CortexAgentEvent("text",text=clean(part?.optString("text").orEmpty()).take(32000),session=sid)
            "tool_use" -> {
                val state=part?.optJSONObject("state")
                val st=state?.optString("status").orEmpty()
                val command=state?.optJSONObject("input")?.optString("command").orEmpty()
                val output=state?.optString("output").orEmpty()
                val meta=state?.optJSONObject("metadata")
                val exit=when{meta?.has("exitCode")==true->meta.optInt("exitCode",Int.MIN_VALUE);meta?.has("exit")==true->meta.optInt("exit",Int.MIN_VALUE);else->Int.MIN_VALUE}.takeUnless{it==Int.MIN_VALUE}
                val detail=listOfNotNull(command.takeIf{it.isNotBlank()}?.let{"Command: "+redactLog(it)},exit?.let{"Reported exit: $it"},output.takeIf{it.isNotBlank()}?.let{"Output: "+redactLog(it)}).joinToString("\n")
                CortexAgentEvent("tool",clean(part?.optString("tool").orEmpty()).take(100),clean(st).take(40),sid,exit,detail)
            }
            "step_finish" -> CortexAgentEvent("step_finish",clean(part?.optString("reason").orEmpty()).take(80),session=sid)
            "error" -> CortexAgentEvent("error","Engine Error",session=sid,code=1)
            else -> null
        }
    }

    fun taskArgs(id:String,prompt:String,mode:String,model:String,provider:String,session:String,workspacePath:String=""):List<String> {
        require(id in setOf("opencode","hermes")&&prompt.isNotBlank()&&prompt.length<=16000)
        require(model.isEmpty()||Regex("[A-Za-z0-9._:/@+-]{1,160}").matches(model))
        require(provider.isEmpty()||Regex("[a-zA-Z0-9_-]{1,60}").matches(provider))
        require(session.isEmpty()||safeSession(session).isNotEmpty())
        val args=mutableListOf("bash",script,"headless",id)
        if(id=="opencode") {
            require(mode in setOf("plan","build"))
            args+=listOf("run","--format","json","--agent",mode)
            if(model.isNotEmpty())args+=listOf("--model",model)
            if(session.isNotEmpty())args+=listOf("--session",session)
            args+=listOf("--",prompt)
        } else {
            if(workspacePath.isNotEmpty())args+=listOf("--in",workspacePath)
            args+=listOf("chat","--oneshot","--format","stream-json","--query-file","-")
            if(model.isNotEmpty())args+=listOf("--model",model)
            if(provider.isNotEmpty())args+=listOf("--provider",provider)
            if(session.isNotEmpty())args+=listOf("--resume",session)
        }
        return args
    }

    suspend fun execute(context:Context,id:String,folder:File,operation:String,prompt:String="",mode:String="plan",model:String="",provider:String="",session:String="",onEvent:(CortexAgentEvent)->Unit):CortexAgentResult=withContext(Dispatchers.IO) {
        require(id in setOf("opencode","hermes"))
        val install=operation=="install"
        val test=operation=="test"
        val args=when(operation) {
            "install"->listOf("bash",script,"native-install",id)
            "test"->listOf("bash",script,"native-test",id)
            "run"->taskArgs(id,prompt,mode,model,provider,session,folder.absolutePath)
            else->error("Unknown operation")
        }
        val out=File.createTempFile("cortex-native-",".out",context.cacheDir)
        val err=File.createTempFile("cortex-native-",".err",context.cacheDir)
        var p:Process?=null
        var count=0;var terminal=false;var finalCode:Int?=null;var sid="";var answer="";var step=false
        var offset=0L
        val maximum=if(install) installLimit else limit
        suspend fun emit(e:CortexAgentEvent){withContext(Dispatchers.Main.immediate){onEvent(e)}}
        suspend fun drain(final:Boolean) {
            // Read bounded chunks and advance only after a complete newline (UTF-8 safe).
            while(offset<out.length()) {
                val bytes=RandomAccessFile(out,"r").use{file->
                    file.seek(offset)
                    val n=minOf(chunk.toLong(),(file.length()-offset).coerceAtLeast(0)).toInt()
                    ByteArray(n).also{file.readFully(it)}
                }
                val last=bytes.indexOfLast{it==10.toByte()}+1
                val end=if(final&&offset+bytes.size>=out.length())bytes.size else last
                if(end<=0){if(bytes.size==chunk)error("Oversized engine event");return}
                offset+=end
                val logBatch=ArrayDeque<String>()
                for(line in String(bytes,0,end,Charsets.UTF_8).lineSequence()) {
                    if(line.isBlank())continue
                    val e=parse(id,line.trim())
                    if(e==null){
                        if(install&&!line.startsWith("@AKSARA_STAGE")){if(logBatch.size==30)logBatch.removeFirst();logBatch.addLast(redactLog(line))}
                        continue
                    }
                    if(install&&e.type!="stage"||!install&&e.type=="stage"||test)continue
                    count++
                    if(e.session.isNotEmpty())sid=e.session
                    when(e.type) {
                        "text"->answer=(answer+e.text).take(100000)
                        "result"->{terminal=true;finalCode=e.code;answer=e.text}
                        "error"->finalCode=1
                        "step_finish"->{step=true;if(e.label in setOf("error","length","content-filter"))finalCode=1}
                    }
                    emit(e)
                }
                if(logBatch.isNotEmpty())emit(CortexAgentEvent("log",text=logBatch.joinToString("\n")))
                if(!final&&end<bytes.size)return
            }
        }
        try {
            val running=CortexAgentRuntime.builder(context,folder,args).redirectOutput(out).redirectError(err).start()
            p=running
            running.outputStream.use{if(id=="hermes"&&operation=="run")it.write(prompt.toByteArray(Charsets.UTF_8))}
            val start=SystemClock.elapsedRealtime()
            var lastResourceCheck=start
            val deadline=if(install) 3L*60*60*1000 else if(test) 180000L else 1800000L
            while(running.isAlive) {
                ensureActive()
                val now=SystemClock.elapsedRealtime()
                if(out.length()>maximum||err.length()>maximum||now-start>deadline) return@withContext CortexAgentResult(124,count,false,sid,answer)
                if(!install&&now-lastResourceCheck>=5000){
                    lastResourceCheck=now
                    val memory=android.app.ActivityManager.MemoryInfo()
                    context.getSystemService(android.app.ActivityManager::class.java)?.getMemoryInfo(memory)
                    val thermal=context.getSystemService(android.os.PowerManager::class.java)?.currentThermalStatus?:0
                    if(memory.lowMemory||thermal>=android.os.PowerManager.THERMAL_STATUS_SEVERE)return@withContext CortexAgentResult(76,count,false,sid,answer)
                }
                drain(false);delay(250)
            }
            if(out.length()>maximum||err.length()>maximum)return@withContext CortexAgentResult(124,count,false,sid,answer)
            drain(true)
            if(install&&err.length()>0){
                val tail=RandomAccessFile(err,"r").use{file->file.seek((file.length()-8192).coerceAtLeast(0));ByteArray((file.length()-file.filePointer).toInt()).also{file.readFully(it)}}
                String(tail,Charsets.UTF_8).lines().takeLast(20).filter{it.isNotBlank()}.forEach{emit(CortexAgentEvent("log",text=redactLog(it)))}
            }
            val rc=running.exitValue()
            val complete=when{install||test->rc==0;id=="hermes"->terminal&&finalCode==0;else->step&&finalCode==null}
            CortexAgentResult(if(rc!=0)rc else if(!complete)70 else 0,count,complete,sid,answer)
        } finally {
            withContext(NonCancellable) {
                p?.takeIf{it.isAlive}?.let{it.destroy();if(!it.waitFor(5,TimeUnit.SECONDS))it.destroyForcibly()}
                out.delete();err.delete()
            }
        }
    }

    suspend fun inspect(context:Context,id:String,folder:File,kind:String):List<String> = withContext(Dispatchers.IO) {
        require(id in setOf("opencode","hermes"))
        if(kind=="workspaces") {
            val base=CortexAgentRuntime.workspace(context)
            return@withContext base.listFiles().orEmpty().filter{it.isDirectory&&!Files.isSymbolicLink(it.toPath())&&Regex("[A-Za-z0-9][A-Za-z0-9_-]{0,47}").matches(it.name)}.take(100).map{it.name}.sorted()
        }
        if(kind=="artifacts") {
            val result=mutableListOf<String>()
            // Local metadata only; never follow symlinks or read file contents.
            Files.newDirectoryStream(folder.toPath()).use{stream->
                for(path in stream) {
                    if(result.size>=150)break
                    if(path.fileName.toString().startsWith(".")||Files.isSymbolicLink(path))continue
                    val name=path.fileName.toString()
                    if(name.lowercase().contains("secret")||name.lowercase().contains("credential")||name.endsWith(".key")||name.endsWith(".pem"))continue
                    result+=name+if(Files.isDirectory(path,java.nio.file.LinkOption.NOFOLLOW_LINKS))" · Folder" else " · "+path.toFile().length()+" bytes"
                }
            }
            return@withContext result.sorted()
        }
        if(kind=="memory"||kind=="skills") {
            require(id=="hermes")
            val profile=File(CortexAgentRuntime.home(context),".hermes")
            val root=profile.canonicalFile
            val target=File(profile,if(kind=="memory")"memories" else "skills")
            require(!Files.isSymbolicLink(profile.toPath())&&!Files.isSymbolicLink(target.toPath())&&target.canonicalFile.parentFile==root)
            if(!target.isDirectory)return@withContext listOf("Local "+kind+" directory unavailable. Use official CLI.")
            if(kind=="memory") {
                return@withContext listOf("MEMORY.md","USER.md").mapNotNull{name->
                    val file=File(target,name)
                    if(!file.isFile||Files.isSymbolicLink(file.toPath()))null else name+"\n"+file.inputStream().use{String(it.readNBytes(8192),Charsets.UTF_8)}
                }.ifEmpty{listOf("No built-in memory files detected.")}
            }
            val skills=mutableListOf<String>()
            Files.walk(target.toPath(),4).use{stream->
                val it=stream.iterator()
                var scanned=0
                while(it.hasNext()&&skills.size<100&&scanned++<5000){val path=it.next();if(path.fileName.toString()=="SKILL.md"&&Files.isRegularFile(path,java.nio.file.LinkOption.NOFOLLOW_LINKS)&&!Files.isSymbolicLink(path))skills+=target.toPath().relativize(path.parent).toString()}
            }
            return@withContext skills.sorted().ifEmpty{listOf("No local SKILL.md entries detected.")}
        }
        val command=when(kind) {
            "diff"->listOf("git","--no-pager","diff","--no-ext-diff","--no-textconv","HEAD","--")
            "changes"->listOf("git","status","--short","--untracked-files=normal")
            "history"->if(id=="opencode")listOf("bash",script,"headless",id,"session","list","--max-count","20","--format","json") else listOf("bash",script,"headless",id,"sessions","list")
            "models"->if(id=="opencode")listOf("bash",script,"headless",id,"models") else listOf("bash",script,"headless",id,"model","--help")
            "tools"->listOf("bash",script,"headless",id,"tools","--summary")
            "provider"->if(id=="opencode")listOf("bash",script,"headless",id,"auth","list") else listOf("bash",script,"headless",id,"status")
            "compatibility"->if(id=="opencode")listOf("bash",script,"headless",id,"run","--help") else listOf("bash",script,"headless",id,"chat","--help")
            else->error("Unknown inspector")
        }
        val out=File.createTempFile("cortex-inspect-",".txt",context.cacheDir)
        var p:Process?=null
        try {
            val running=CortexAgentRuntime.builder(context,folder,command).redirectErrorStream(true).redirectOutput(out).start()
            p=running;running.outputStream.close()
            val start=SystemClock.elapsedRealtime()
            while(running.isAlive){ensureActive();if(out.length()>128*1024||SystemClock.elapsedRealtime()-start>30000)error("Inspection timed out or output limit reached.");delay(150)}
            val content=out.inputStream().use{String(it.readNBytes(64*1024),Charsets.UTF_8)}
            if(running.exitValue()!=0)listOf("Inspector exit "+running.exitValue()+". Use official terminal for details.")
            else if(kind=="history"&&id=="opencode") {
                val array=runCatching{JSONArray(content.trim())}.getOrNull()
                if(array==null)clean(content).lines().filter{it.isNotBlank()}.take(180)
                else (0 until minOf(array.length(),20)).mapNotNull{i->array.optJSONObject(i)?.let{j->safeSession(j.optString("id")).takeIf{it.isNotEmpty()}?.let{it+" · "+clean(j.optString("title")).take(180)}}}
            } else if(kind=="provider")clean(content).lines().filter{it.isNotBlank()}.take(120).map(::redactLog)
            else clean(content).lines().filter{it.isNotBlank()}.take(180).ifEmpty{listOf("No entries.")}
        }finally{withContext(NonCancellable){p?.takeIf{it.isAlive}?.destroy();out.delete()}}
    }
}
