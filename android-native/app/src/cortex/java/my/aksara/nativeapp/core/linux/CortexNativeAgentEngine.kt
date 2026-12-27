package my.aksara.nativeapp.core.linux

import my.aksara.nativeapp.core.concurrency.runCatchingCancellable
import android.content.Context
import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import kotlinx.coroutines.*
import org.json.JSONObject
import org.json.JSONArray
import java.io.RandomAccessFile
import java.io.File
import java.nio.file.Files
import java.util.concurrent.TimeUnit
import java.util.UUID

internal data class CortexProject(val name:String,val revision:String,val label:String,val remote:Boolean){
    init {
        require(name.matches(Regex("[A-Za-z0-9_][A-Za-z0-9_-]{0,63}")))
        require(revision.matches(Regex("[a-f0-9]{64}")))
    }
}
internal data class CortexProjectRequest(val target:CortexProject,val path:String="",val prompt:String="",val session:String="",val progress:((String,Int)->Unit)?=null,val approval:((CortexAgentEvent)->Unit)?=null,val mode:String="build",val vaultProfile:CortexProfileInfo?=null)
internal data class CortexNativeApproval(val job:String,val nonce:String,val promptId:String,val command:String,val description:String,val alwaysAllowed:Boolean=false,val agent:String="opencode",val session:String="")
internal data class CortexAgentEvent(val type:String,val label:String="",val text:String="",val session:String="",val code:Int?=null,val detail:String="",val approval:CortexNativeApproval?=null,
    /** Tool events only: the call as evidence, and the paths its structured input named. */
    val record:CortexToolRecord?=null,val paths:List<String> = emptyList())
internal data class CortexAgentResult(val exit:Int,val events:Int,val terminal:Boolean,val session:String,val answer:String,val diagnostic:String="")
/** A single UI-owned engineering session using the existing controller job and workspace supervisor. */
internal class CortexInspectorSession(val projectFile:String?=null) {
    private val commands=kotlinx.coroutines.channels.Channel<JSONObject>(1)
    private val stopped=java.util.concurrent.atomic.AtomicBoolean(false)
    var ready by androidx.compose.runtime.mutableStateOf(false)
        private set
    var finished by androidx.compose.runtime.mutableStateOf(false)
        private set
    var rows by androidx.compose.runtime.mutableStateOf(emptyList<String>())
        private set
    private var sequence=0
    private var delivered=-1
    private var terminalSeen=false
    fun send(action:String,text:String?=null,line:Int=0,column:Int=0):Boolean {
        if(!ready||finished||stopped.get())return false
        val next=sequence+1
        val row=JSONObject().put("seq",next).put("action",action).put("line",line).put("character",column)
        text?.let{row.put("text",it)}
        if(!commands.trySend(row).isSuccess)return false
        sequence=next;ready=false
        return true
    }
    fun close(){
        if(stopped.get())return
        if(ready)send("close")
        stopped.set(true)
        commands.close()
        ready=false
    }
    internal fun closed()=stopped.get()
    internal fun poll()=commands.tryReceive().getOrNull()
    internal fun accept(event:JSONObject){
        val seq=event.optInt("seq",-1)
        val state=event.optString("state")
        require(seq==sequence&&seq>delivered&&state in setOf("ready","closed")){"Invalid inspector response sequence"}
        val data=requireNotNull(event.optJSONArray("rows"))
        require(data.length()<=24)
        rows=(0 until data.length()).map{data.getString(it).take(4000)}
        delivered=seq
        ready=state=="ready"&&!stopped.get()
        terminalSeen=state=="closed"
    }
    internal fun finish(fallback:List<String>){
        if(fallback.isNotEmpty())rows=(rows.take(20)+fallback.take(4))
        else if(!terminalSeen&&!stopped.get())rows=listOf("Engineering session ended without terminal evidence")
        ready=false;finished=true;stopped.set(true);commands.close()
    }
}

internal data class CortexSourceWrite(val relative:String,val expectedSha256:String)
internal object CortexNativeAgentEngine {
    private const val script="/usr/local/bin/aksara-agents"
    private const val chunk=256*1024
    /** The event log is read in chunks from disk; this only stops a runaway engine. Free space is watched separately. */
    private const val MAX_EVENT_LOG=64L*1024*1024
    private val stageIds=setOf("preflight","download","extract","launcher","receipt")
    private val sessionPattern=Regex("[A-Za-z0-9_.:-]{1,160}")
    private fun safeSession(s:String)=s.takeIf{sessionPattern.matches(it)}.orEmpty()
    private fun clean(s:String)=s.filter{it=='\n'||it=='\t'||!Character.isISOControl(it)}
    private fun redactLog(s:String,limit:Int=500)=clean(s).replace(Regex("(?i)(https?://)[^\\s/@]+:[^\\s/@]+@"),"$1<redacted>@")
        .replace(Regex("(?i)\\bBearer\\s+[A-Za-z0-9._~+/=:-]+"),"Bearer <redacted>")
        .replace(Regex("(?i)(authorization|api[_-]?key|access[_-]?token|password|secret|bearer)([=:\\s]+)[^\\s,;]+"),"$1$2<redacted>").take(limit)
    internal fun classifyFailure(text:String):String {
        val s=text.lowercase(java.util.Locale.ROOT)
        return when {
            s.contains("permission.declined") -> "Stopped: You Declined a Command"
            listOf("modulenotfounderror","importerror").any{s.contains(it)} -> "Native Runtime / Dependency Failure"
            Regex("\\b(401|403)\\b").containsMatchIn(s)||listOf("unauthorized","authentication failed","invalid api key","missing api key","not authenticated","no api key","credential not found").any{s.contains(it)} -> "Provider Authentication Failed"
            Regex("\\b429\\b").containsMatchIn(s)||listOf("rate limit","quota exceeded","too many requests","insufficient quota").any{s.contains(it)} -> "Provider Quota / Rate Limit"
            Regex("\\b402\\b").containsMatchIn(s)||listOf("payment required","insufficient credits","billing").any{s.contains(it)} -> "Provider Billing / Credits"
            Regex("\\b404\\b").containsMatchIn(s)&&listOf("http","provider","endpoint").any{s.contains(it)} -> "Model / Provider Configuration (HTTP 404)"
            listOf("not connected to any ai provider","provider is not configured").any{s.contains(it)} -> "Model / Provider Configuration"
            listOf("provider.no-route","model not found","unknown model","no model","modelnotfound","provider not found","unknown provider").any{s.contains(it)} -> "Model / Provider Configuration"
            listOf("permission denied","approval required","permission rejected").any{s.contains(it)} -> "Permission / Approval Required"
            listOf("could not resolve","enotfound","eai_again","network unreachable","connection refused","certificate verify","tls handshake","connection reset","fetch failed","etimedout").any{s.contains(it)} -> "Network / TLS Failure"
            listOf("exit 127","exited 127","command not found","no such file or directory","cannot execute","error while loading shared libraries","exec format error").any{s.contains(it)} -> "Native Runtime / Dependency Failure"
            listOf("unknown option","unknown argument","unrecognized argument","invalid option").any{s.contains(it)} -> "CLI Compatibility Failure"
            else -> ""
        }
    }
    /** What the engine said stopped it: a known cause, else its own error kind and HTTP status. */
    internal fun engineError(error:JSONObject):String =
        classifyFailure(error.toString()).ifEmpty{listOfNotNull("Engine Error",error.optString("type").takeIf{Regex("[A-Za-z0-9_.-]{1,80}").matches(it)&&it!="unknown"},
            error.optInt("status").takeIf{it>0}?.let{"HTTP $it"}).joinToString(" · ")}
    internal fun completedOpenCodeStep(reason:String):Boolean = my.aksara.nativeapp.feature.chat.EngineeringRoutePolicy.completedOpenCodeStep(reason)
    internal fun verifiedReply(answer:String):Boolean = answer.trim()=="AKSARA_OK"
    private const val PROJECT_TURN_OUTPUT=16*1024*1024
    /** Whole lines after [offset] as UTF-8, and where the next read starts. */
    internal fun completeLines(file:File,offset:Long,limit:Int=4*1024*1024):Pair<List<String>,Long> = RandomAccessFile(file,"r").use{stream->
        stream.seek(offset)
        val bytes=ByteArray((stream.length()-offset).coerceIn(0,limit.toLong()).toInt()).also{stream.readFully(it)}
        val end=bytes.indexOfLast{it==10.toByte()}+1
        String(bytes,0,end,Charsets.UTF_8).split('\n').filter{it.isNotBlank()} to offset+end
    }
    internal val projectWorkloads=listOf("runtime","git","gh","python","node","c","cpp","go","rust","java","cmake","ffmpeg","dpkg","network")
    internal fun projectResult(rows:List<String>,expectedSession:String):JSONObject? {
        val row=rows.lastOrNull()?.let{runCatching{JSONObject(it)}.getOrNull()}?:return null
        val session=safeSession(row.optString("session"))
        return row.takeIf{
            it.optString("type")=="result"&&session.isNotEmpty()&&
                (expectedSession.isEmpty()||session==expectedSession)&&(it.optString("answer").isNotBlank()||it.optInt("tools")>0)
        }
    }
    internal fun projectTools(receipt:JSONObject):List<String> {
        val items=receipt.optJSONArray("tool_receipts")?:return emptyList()
        val valid=Regex("[A-Za-z0-9_.:/-]{1,100}")
        return (0 until minOf(items.length(),40)).mapNotNull{index->
            val item=items.optJSONObject(index)?:return@mapNotNull null
            val tool=item.optString("tool")
            val status=item.optString("status")
            if(!valid.matches(tool)||status !in setOf("started","completed","returned","error"))return@mapNotNull null
            val exit=item.opt("exit_code") as? Int
            "$tool · $status"+(exit?.let{" · exit $it"}?:"")
        }
    }
    internal fun projectStatus(shell:Boolean,rows:List<String>,receipt:JSONObject?):String =
        when {
            receipt!=null||shell&&rows.firstOrNull()=="Exit 0" -> "Completed"
            shell&&(rows.firstOrNull()?.removePrefix("Exit ")?.toIntOrNull() in setOf(1,2,69,75,126,127)) -> "Failed"
            rows.firstOrNull() in setOf("Project exit 69 · outcome unverified","Project exit 75 · outcome unverified") -> "Failed"
            else -> "Outcome Unknown"
        }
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
        if(type=="system"&&j.optString("subtype") in setOf("cortex_approval","cortex_approval_closed"))return when(j.optString("subtype")){
                "cortex_approval" -> {
                    val parsed=my.aksara.nativeapp.feature.chat.EngineeringApproval.parse(j,id,sid)
                    if(parsed==null||clean(parsed.command)!=parsed.command||clean(parsed.description)!=parsed.description)null
                    else CortexAgentEvent("approval","Approval Required",session=sid,approval=CortexNativeApproval(parsed.job,parsed.nonce,parsed.promptId,parsed.command,parsed.description,parsed.alwaysAllowed,id,sid))
                }
                "cortex_approval_closed" -> if(Regex("[a-f0-9]{32}").matches(j.optString("nonce")))CortexAgentEvent("approval_closed",j.optString("job_id"),j.optString("nonce"),sid) else null
                else -> null
        }
        if(type=="system")return when(j.optString("subtype")){
            "cortex_opencode_session" -> CortexAgentEvent("start","Private API Session",session=sid)
            // The engine repeats a request by itself only when the provider was busy, broken or out of reach.
            "cortex_opencode_step_failed" -> j.optJSONObject("error")?.takeIf{e->e.optInt("status").let{it==408||it==429||it>=500}||!e.has("status")&&e.optString("type").startsWith("provider.")}
                ?.let{CortexAgentEvent("retry",engineError(it),session=sid)}
            "cortex_opencode_terminal" -> CortexAgentEvent("opencode_terminal","Session settled",session=sid,code=(j.opt("exit_code") as? Int)?:-1)
            else -> null
        }
        return when(type) {
            "step_start" -> CortexAgentEvent("start","Step Started",session=sid)
            "text" -> CortexAgentEvent("text",text=clean(part?.optString("text").orEmpty()).take(32000),session=sid)
            "tool_use" -> {
                val state=part?.optJSONObject("state")
                val st=state?.optString("status").orEmpty()
                val input=state?.optJSONObject("input")
                val command=input?.optString("command").orEmpty()
                val output=state?.optString("output").orEmpty()
                val meta=state?.optJSONObject("metadata")
                val exit=when{meta?.has("exitCode")==true->meta.optInt("exitCode",Int.MIN_VALUE);meta?.has("exit")==true->meta.optInt("exit",Int.MIN_VALUE);else->Int.MIN_VALUE}.takeUnless{it==Int.MIN_VALUE}
                val tool=clean(part?.optString("tool").orEmpty()).take(100)
                CortexAgentEvent("tool",tool,clean(st).take(40),sid,exit,record=CortexToolRecord(tool,clean(st).take(40),redactLog(command,2000),exit,redactLog(output,2200),CortexActivityKind.of(tool,command),clean(part?.optString("callID").orEmpty()).take(160)),paths=CortexTaskActivity.paths(input))
            }
            "step_finish" -> CortexAgentEvent("step_finish",clean(part?.optString("reason").orEmpty()).take(80),session=sid)
            "error" -> CortexAgentEvent("error","Engine Error",session=sid,code=1,detail=j.optJSONObject("error")?.let(::engineError)?:classifyFailure(j.opt("error")?.toString().orEmpty()+" "+j.optString("message")))
            else -> null
        }
    }

    private const val LANGUAGE_GUIDANCE = "Jawab dalam Bahasa Melayu Malaysia yang natural dan teknikal. Gunakan aku/kau dalam perbualan santai; ikut bahasa yang pengguna minta. Kekalkan kod, command, identifier dan nama fail. Laksanakan objektif jika mod membenarkan. Jangan ganti maksud objektif (nombor perdana bermaksud prime numbers, bukan digit terakhir). Semak hasil terhadap objektif asal dengan ujian bebas, bukan exit code sahaja. Sahkan fail akhir wujud, boleh dibuka dan memenuhi spesifikasi. Jika tool gagal atau disekat, laporkan hasil separa; jangan ulang tindakan yang sudah berlaku tanpa semakan. Jangan pasang dependency tidak diperlukan. Jika dependency Python diperlukan dan pemasangan diizinkan, gunakan aksara-agents project-python dan .aksara-venv/bin/python dalam workspace, bukan Python sistem. Untuk animasi ringkas, math dan Pillow atau FFmpeg lazimnya memadai. Gunakan Markdown sah: code fence lengkap dan jadual dengan baris header/pemisah sendiri. Markdown sah tidak mengubah output command.\n\nObjektif pengguna:\n"
    private const val OBJECTIVE_HEADER = "\n\nObjektif pengguna:\n"
    /** Guidance, the verified runtime facts of this task ([CortexRuntimeFacts]) and the user's objective. */
    internal fun localizedObjective(prompt:String,runtime:String=""):String {
        require(prompt.isNotBlank()&&prompt.length<=16000&&runtime.length<=CortexRuntimeFacts.MAX_CHARS)
        return LANGUAGE_GUIDANCE.removeSuffix(OBJECTIVE_HEADER)+runtime+OBJECTIVE_HEADER+prompt
    }

    fun taskArgs(id:String,prompt:String,mode:String,model:String,provider:String,session:String):List<String> {
        require(id=="opencode"&&prompt.isNotBlank()&&prompt.length<=16000+LANGUAGE_GUIDANCE.length+CortexRuntimeFacts.MAX_CHARS)
        require(model.isEmpty()||Regex("[A-Za-z0-9._:/@+-]{1,160}").matches(model))
        require(provider.isEmpty()||Regex("[a-zA-Z0-9_-]{1,60}").matches(provider))
        require(session.isEmpty()||safeSession(session).isNotEmpty())
        require(mode in setOf("plan","build"))
        val args=mutableListOf("bash",script,"headless",id,"run","--format","json","--agent",mode)
        if(model.isNotEmpty())args+=listOf("--model",model)
        if(session.isNotEmpty())args+=listOf("--session",session)
        args+=listOf("--",prompt)
        return args
    }

    suspend fun execute(context:Context,id:String,folder:File,operation:String,prompt:String="",mode:String="build",model:String="",provider:String="",session:String="",credential:CortexAgentCredential?=null,onEvent:(CortexAgentEvent)->Unit):CortexAgentResult=withContext(Dispatchers.IO) {
        require(id=="opencode")
        val install=operation=="install"
        fun scrub(value:String)=credential?.redact(value)?:value
        val jobId=UUID.randomUUID().toString().replace("-", "")
        val test=operation=="test"
        val actualPrompt=if(test) "Reply only with AKSARA_OK. Do not use tools." else if(install) "" else localizedObjective(prompt,runCatching{CortexRuntimeFacts.collect(context,folder)}.getOrDefault(""))
        val args=when(operation) {
            "install"->listOf("bash",script,"native-install",id)
            "test","run"->taskArgs(id,actualPrompt,mode,model,provider,if(test) "" else session)
            else->error("Unknown operation")
        }
        val out=File.createTempFile("cortex-native-",".out",context.cacheDir)
        val err=File.createTempFile("cortex-native-",".err",context.cacheDir)
        var p:Process?=null
        var count=0;var terminal=false;var finalCode:Int?=null;var sid="";var answer="";var step=false;var diagnostic=""
        var offset=0L;var unshown=false
        val evidence=if(install)null else my.aksara.nativeapp.feature.chat.AutonomousOpenCodeProgress(
            openCodeJob=jobId,interactive=operation=="run",expectedSession=if(test)"" else session)
        val silentProgress:(String,String)->Unit={_,_->}
        val journal=CortexDiagnosticJournal(File(context.filesDir,"cortex-diagnostics"),id)
        journal.append("BEGIN $operation")
        suspend fun emit(e:CortexAgentEvent){
            if(e.type=="log")e.text.lineSequence().forEach{journal.append(redactLog(it))}
            else if(e.type in setOf("stage","error","waiting","retry","cancel"))journal.append(e.type+" "+e.label+" "+e.text.takeIf{e.type=="stage"}.orEmpty())
            withContext(Dispatchers.Main.immediate){onEvent(e)}
        }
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
                for(rawLine in String(bytes,0,end,Charsets.UTF_8).lineSequence()) {
                    val line=scrub(rawLine)
                    if(line.isBlank())continue
                    val row=if(evidence!=null)runCatching{JSONObject(line.trim())}.getOrNull() else null
                    if(evidence!=null){
                        if(row!=null)evidence.accept(row,silentProgress)
                        else if(line.trimStart().startsWith("{"))evidence.invalidate()
                    }
                    if(evidence?.unshownApproval==true)unshown=true
                    val approvalRecord=row?.optString("subtype") in setOf("cortex_approval","cortex_approval_closed")
                    val e=parse(id,line.trim())
                    // Only a request admitted by the shared reader can reach the Code viewer.
                    if(approvalRecord){
                        if(e?.type=="approval"){
                            val accepted=evidence?.takeApproval()
                            if(test||accepted==null||evidence?.failedEvidence()!=false||line!=rawLine||
                                e.approval?.job!=accepted.job||e.approval?.nonce!=accepted.nonce||
                                e.approval?.session!=accepted.session||e.approval?.agent!=accepted.agent){
                                evidence?.invalidate();unshown=true;continue
                            }
                        }else if(e?.type!="approval_closed"||test||evidence?.failedEvidence()!=false){
                            evidence?.invalidate();continue
                        }
                    }
                    if(e==null){
                        if(!install&&diagnostic.isEmpty())diagnostic=classifyFailure(line)
                        if(!line.startsWith("@AKSARA_STAGE")){if(logBatch.size==120)logBatch.removeFirst();logBatch.addLast(redactLog(line))}
                        continue
                    }
                    if(install&&e.type!="stage"||!install&&e.type=="stage")continue
                    if(e.type=="approval"&&(test||e.approval?.job!=jobId||e.approval?.agent!=id||line!=rawLine))continue
                    if(e.type=="approval_closed"&&(test||e.label!=jobId))continue
                    if(!install&&e.type in setOf("text","result","opencode_terminal","tool","tool_result","step_finish")&&e.session.isNotEmpty()&&evidence?.ownsSession(e.session)!=true){
                        evidence?.invalidate()
                        continue
                    }
                    count++
                    if(e.session.isNotEmpty()&&(install||evidence?.ownsSession(e.session)==true))sid=e.session
                    if(e.type in setOf("result","error")&&e.detail.isNotEmpty())diagnostic=e.detail
                    when(e.type) {
                        "text"->answer=(answer+e.text).take(100000)
                        "result"->{terminal=true;if(finalCode==null||finalCode==0)finalCode=e.code;answer=e.text}
                        "opencode_terminal"->{terminal=true;if(finalCode==null||finalCode==0)finalCode=e.code}
                        "error"->finalCode=1
                        "step_finish"->{step=completedOpenCodeStep(e.label);if(e.label in setOf("error","length","content-filter"))finalCode=1}
                    }
                    emit(if(test)e.copy(session="") else e)
                }
                if(logBatch.isNotEmpty())emit(CortexAgentEvent("log",text=logBatch.joinToString("\n")))
                if(!final&&end<bytes.size)return
            }
        }
        try {
            val builder=CortexAgentRuntime.builder(context,folder,args).redirectOutput(out)
            if(!install)credential?.applyTo(builder.environment())
            if(!install)builder.environment()["AKSARA_NATIVE_JOB_ID"]=jobId
            if(!install)builder.environment()["AKSARA_NATIVE_APPROVAL"]="1"
            if(test)builder.environment()["AKSARA_NATIVE_TEST"]="1"
            // Preserve installer stdout/stderr order; the real failure often precedes the final success banner.
            if(install)builder.redirectErrorStream(true) else builder.redirectError(err)
            val running=my.aksara.nativeapp.feature.chat.AutonomousProcessSupervisor.track(builder.start(),id,owner="code")
            p=running
            running.outputStream.close()
            val start=SystemClock.elapsedRealtime()
            var lastResourceCheck=start
            val deadline=if(install) 3L*60*60*1000 else if(test) 180000L else Long.MAX_VALUE
            var reportedWait=false
            var resourcePressure=false
            while(running.isAlive) {
                ensureActive()
                val now=SystemClock.elapsedRealtime()
                if(now-start>deadline||(!install&&(out.length()>MAX_EVENT_LOG||err.length()>8L*1024*1024))) return@withContext CortexAgentResult(124,count,false,sid,answer,"Timeout or Output Limit")
                if(now-lastResourceCheck>=5000){
                    lastResourceCheck=now
                    if(context.cacheDir.usableSpace in 1 until 16L*1024*1024)
                        return@withContext CortexAgentResult(76,count,false,sid,answer,"Low Android cache storage; View Logs")
                    val memory=android.app.ActivityManager.MemoryInfo()
                    context.getSystemService(android.app.ActivityManager::class.java)?.getMemoryInfo(memory)
                    val thermal=context.getSystemService(android.os.PowerManager::class.java)?.currentThermalStatus?:0
                    val pressure=memory.lowMemory||thermal>=android.os.PowerManager.THERMAL_STATUS_SEVERE
                    if(pressure&&!resourcePressure)emit(CortexAgentEvent("log",text="Android reports resource pressure; execution continues. Cancel the operation if needed."))
                    resourcePressure=pressure
                }
                drain(false)
                // The agent would wait for ever on a question that never reached the screen.
                if(unshown)return@withContext CortexAgentResult(70,count,false,sid,answer,"Permission Request Could Not Be Shown")
                if(!install&&count==0&&now-start>=30000&&!reportedWait){reportedWait=true;emit(CortexAgentEvent("waiting","Waiting for first engine event"))}
                if(!install&&count==0&&now-start>=120000){
                    val tail=RandomAccessFile(err,"r").use{file->file.seek((file.length()-8192).coerceAtLeast(0));ByteArray((file.length()-file.filePointer).toInt()).also{file.readFully(it)}}
                    return@withContext CortexAgentResult(124,count,false,sid,answer,classifyFailure(scrub(String(tail,Charsets.UTF_8))).ifEmpty{"No Engine Event / Startup Timeout"})
                }
                delay(250)
            }
            if(!install&&(out.length()>MAX_EVENT_LOG||err.length()>8L*1024*1024))return@withContext CortexAgentResult(124,count,false,sid,answer,"Output Limit")
            drain(true)
            if(err.length()>0){
                val tail=RandomAccessFile(err,"r").use{file->file.seek((file.length()-8192).coerceAtLeast(0));ByteArray((file.length()-file.filePointer).toInt()).also{file.readFully(it)}}
                val stderr=scrub(String(tail,Charsets.UTF_8))
                if(diagnostic.isEmpty())diagnostic=classifyFailure(stderr)
                stderr.lines().takeLast(80).filter{it.isNotBlank()}.forEach{emit(CortexAgentEvent("log",text=redactLog(it)))}
            }
            val rc=running.exitValue()
            if(evidence?.complete()==true)answer=clean(evidence.finalText())
            val complete=if(install)rc==0 else rc==0&&evidence?.complete()==true&&(!test||verifiedReply(answer))
            if(!complete&&diagnostic.isEmpty()&&evidence?.failedEvidence()==true&&!evidence.settled())diagnostic="Execution Receipt Identity Unverified"
            if(!complete&&diagnostic.isEmpty())diagnostic=classifyFailure(answer)
            if(!complete&&diagnostic.isEmpty())diagnostic=when{rc==69->"Agent Executable Requires Repair";rc==75->"Agent Session Busy";rc==126||rc==127->"Native Runtime / Dependency Failure";test&&answer.isNotBlank()->"Verification Reply Did Not Match";!install&&answer.isBlank()->"No Assistant Response";install->"Installer Failed (exit $rc) · View Logs";else->"Engine Did Not Complete"}
            journal.append("EXIT $rc; completed=$complete; $diagnostic")
            CortexAgentResult(if(rc!=0)rc else if(!complete)70 else 0,count,complete||evidence?.settled()==true,if(test)"" else sid,answer,if(complete)"" else diagnostic)
        } finally {
            withContext(NonCancellable) {
                val running=p
                if(running!=null&&running.isAlive) {
                    val stopped=my.aksara.nativeapp.feature.chat.AutonomousProcessSupervisor.releaseWithGrace(running,10)
                    if(out.length()<=MAX_EVENT_LOG||install)runCatchingCancellable{drain(true)}
                    emit(CortexAgentEvent("cancel",if(!install&&stopped&&running.exitValue() in setOf(130,143))"cancelled" else "unknown"))
                }
                my.aksara.nativeapp.feature.chat.AutonomousProcessSupervisor.release(p)
                journal.append("END $operation")
                out.delete();err.delete()
            }
        }
    }

    suspend fun respondApproval(context:Context,approval:CortexNativeApproval,choice:String):Boolean=
        my.aksara.nativeapp.feature.chat.EngineeringApprovalInbox.publish(context,
            my.aksara.nativeapp.feature.chat.EngineeringApproval(approval.job,approval.nonce,approval.session,approval.promptId,approval.command,approval.description,approval.alwaysAllowed,approval.agent),choice)

    suspend fun projectDecision(context:Context,target:CortexProject,a:CortexNativeApproval,choice:String):Boolean=withContext(Dispatchers.IO){
        require(choice in setOf("once","deny")||choice=="always"&&a.alwaysAllowed)
        val cmd=listOf("/usr/local/bin/aksara-workspace","decision",target.name,target.revision)
        val process=CortexAgentRuntime.builder(context,CortexAgentRuntime.home(context),cmd)
            .redirectError(File("/dev/null")).redirectOutput(File("/dev/null")).start()
        try{
            ensureActive()
            process.outputStream.use{it.write(JSONObject().put("agent",a.agent).put("job",a.job)
                .put("nonce",a.nonce).put("session",a.session).put("choice",choice)
                .toString().toByteArray(Charsets.UTF_8))}
            runInterruptible{process.waitFor(20,TimeUnit.SECONDS)&&process.exitValue()==0}
        }finally{if(process.isAlive)process.destroyForcibly()}
    }

    suspend fun inspect(context:Context,id:String,folder:File,kind:String,sourceSnapshot:Pair<String,String>?=null,cursorQuery:Triple<String,Int,Int>?=null,interaction:CortexInspectorSession?=null,writeTarget:CortexSourceWrite?=null,project:CortexProjectRequest?=null):List<String> = withContext(Dispatchers.IO) {
        require(interaction==null||(sourceSnapshot!=null&&kind in setOf("workspace-symbols","debugger-source")))
        require(interaction?.projectFile==null||kind=="workspace-symbols")
        require(sourceSnapshot==null||kind in setOf("workspace-diagnostics","workspace-symbols","debugger-source","workspace-save"))
        require((kind=="workspace-save")==(writeTarget!=null))
        require(writeTarget==null||(sourceSnapshot!=null&&interaction==null&&cursorQuery==null&&writeTarget.expectedSha256.matches(Regex("[a-f0-9]{64}"))))
        require(cursorQuery==null||(sourceSnapshot!=null&&cursorQuery.second>=0&&cursorQuery.third>=0&&((kind=="workspace-symbols"&&cursorQuery.first in setOf("hover","completion","definition"))||(kind=="debugger-source"&&cursorQuery.first in setOf("breakpoint","attach")))))
        require(kind!="debugger-source"||(sourceSnapshot!=null&&cursorQuery!=null))
        require(cursorQuery?.first!="attach"||interaction!=null)
        require(sourceSnapshot==null||sourceSnapshot.second.toByteArray(Charsets.UTF_8).size<=65536)
        require(id=="opencode")
        val launcher="/usr/local/bin/aksara-workspace"
        if(project!=null||kind=="project-list"){
            CortexPreviewRuntime.prepareAgentScripts(context)
            require(kind in setOf("project-list","project-files","project-read","project-turn","project-last","project-shell","project-verify","project-skills","changes","diff","workspace-symbols","workspace-diagnostics","workspace-save","debugger-source"))
            require((kind=="project-list")==(project==null))
            require(writeTarget==null||writeTarget.relative==project?.path)
        }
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
                    if(CortexPreviewRuntime.privateStorageName(name))continue
                    result+=name+if(Files.isDirectory(path,java.nio.file.LinkOption.NOFOLLOW_LINKS))" · Folder" else " · "+path.toFile().length()+" bytes"
                }
            }
            return@withContext result.sorted()
        }
        val projectFile=interaction?.projectFile?.let{relative->
            if(project!=null){
                require(relative==project.path)
                return@let relative
            }
            val source=CortexPreviewRuntime.exportSource(context,"aksara-agent-workspace/"+folder.name+"/"+relative)
            require(source.toPath().startsWith(folder.toPath())&&source.isFile)
            relative
        }
        val approvalJob=if(kind=="project-turn")UUID.randomUUID().toString().replace("-","") else null
        val vault=project?.vaultProfile?.let{expected->
            require(kind=="project-turn"&&project?.target?.remote==false)
            CortexProfileVault.selected(context,CortexSlot.OPENCODE)?.takeIf{it.info==expected}
                ?:return@withContext listOf("Vault profile changed. Select the current profile and review again.")
        }
        val command=if(kind=="debugger-source"&&sourceSnapshot?.first==".py"){
            require(interaction!=null&&cursorQuery?.first=="breakpoint")
            val adapter=context.assets.open("cortex-foundation/aksara_python_debug.py").bufferedReader().use{it.readText()}
            listOf("python3","-I","-c",adapter)
        }else when(kind) {
            "project-list"->listOf(launcher,"profiles")
            "project-last"->requireNotNull(project).let{listOf(launcher,"last",it.target.name,it.target.revision,id)}
            "project-verify"->requireNotNull(project).let{
                require(it.path in projectWorkloads)
                listOf(launcher,"verify",it.target.name,it.path,"--revision",it.target.revision)
            }
            "project-shell"->listOf("/bin/bash","--noprofile","--norc","-s")
            "project-turn"->{
                val request=requireNotNull(project)
                require(request.prompt.isNotBlank()&&request.prompt.length<=16000)
                require(request.mode in setOf("plan","build"))
                listOf(launcher,"turn",request.target.name,request.target.revision,id,"--mode",request.mode)+
                    (if(request.session.isEmpty())emptyList() else listOf("--session",request.session))+
                    (if(approvalJob==null)emptyList() else listOf("--approval-job",approvalJob))+
                    (vault?.let{listOf("--vault-profile",it.info.id,"--vault-model",it.info.model)}?:emptyList())
            }
            "workspace-skills","project-skills"->listOf("python3","-I","-c",CortexGuestScripts.load(context,"workspace-skills"))
            "project-files","project-read"->listOf("python3","-I","-c",CortexGuestScripts.load(context,"project-files"),kind,requireNotNull(project).path)

            "workspace-save"->listOf("python3","-I","-c",CortexGuestScripts.load(context,"workspace-save"))
            "diff"->listOf("git","--no-pager","diff","--no-ext-diff","--no-textconv","HEAD","--")
            "changes"->listOf("git","status","--short","--untracked-files=normal")
            "history"->listOf("bash",script,"headless",id,"session","list","--max-count","20","--format","json")
            "models"->listOf("bash",script,"headless",id,"models")
            "engineering","workspace-diagnostics","workspace-symbols"->listOf("python3","-I","-c",CortexGuestScripts.load(context,"engineering"),kind,if(sourceSnapshot==null)"workspace" else "buffer")
            "debugger-source"->listOf("python3","-I","-c",CortexGuestScripts.load(context,"debugger-source"))
            "debugger-target"->listOf("python3","-I","-c",CortexGuestScripts.load(context,"debugger-target"))
            "skill-audit"->listOf("bash","/usr/local/bin/aksara-doctor","--skill-audit")
            "tools"->listOf("bash",script,"headless",id,"tools","--summary")
            "provider"->listOf("bash",script,"headless",id,"auth","list")
            "compatibility"->listOf("bash",script,"headless",id,"run","--help")
            else->error("Unknown inspector")
        }
        val out=File.createTempFile("cortex-inspect-",".txt",context.cacheDir)
        var p:Process?=null
        var promptInput:File?=null
        try {
            val supervisor=listOf("python3","-I","/usr/local/bin/aksara-supervisor.py")
            val supervised=if(kind=="engineering")listOf("python3","/usr/local/bin/aksara-supervisor.py")+command
                else if(kind in setOf("project-list","project-turn","project-last","project-verify"))supervisor+command
                else if(project!=null)supervisor+listOf(launcher,"dispatch",project.target.name,project.target.revision)+command
                else if(kind=="workspace-save")listOf("python3","/usr/local/bin/aksara-supervisor.py","--workspace",folder.absolutePath,"--")+command
                else if(kind in setOf("workspace-diagnostics","workspace-symbols","debugger-target","debugger-source"))listOf("python3","/usr/local/bin/aksara-supervisor.py","--workspace",folder.absolutePath,"--")+command else command
            if(kind=="project-turn"||kind=="project-shell"){
                val payload=requireNotNull(project).prompt
                require(payload.isNotBlank()&&payload.length<=16000)
                val input=File.createTempFile("cortex-native-project-", ".in",context.cacheDir)
                promptInput=input
                input.writeText(payload)
            }
            val running=CortexAgentRuntime.builder(context,folder,supervised+if(interaction!=null)listOf("session") else emptyList()).apply{
                if(project==null&&kind!="project-list")redirectErrorStream(true)
                else redirectError(File("/dev/null"))
                promptInput?.let{redirectInput(it)}
                vault?.credential()?.applyTo(environment())
            }.redirectOutput(out).start()
            p=running
            promptInput?.delete()
            if(sourceSnapshot==null)running.outputStream.close() else {
                val row=JSONObject().put("suffix",sourceSnapshot.first).put("text",sourceSnapshot.second)
                cursorQuery?.let{row.put("query",it.first).put("position",JSONObject().put("line",it.second).put("character",it.third))}
                projectFile?.let{row.put("projectFile",it)}
                writeTarget?.let{row.put("writePath",it.relative).put("expectedSha256",it.expectedSha256)}
                val payload=(row.toString()+if(interaction!=null)"\n" else "").toByteArray(Charsets.UTF_8)
                require(payload.size<=400000)
                withTimeout(8000){runInterruptible{if(interaction==null)running.outputStream.use{it.write(payload);it.flush()} else {running.outputStream.write(payload);running.outputStream.flush()}}}
            }
            val start=SystemClock.elapsedRealtime()
            if(interaction!=null){
                var consumed=0
                var lastActivity=start
                fun frames():List<JSONObject>{
                    require(out.length()<=512*1024){"Inspector session output limit"}
                    val all=out.readText(Charsets.UTF_8)
                    val last=all.lastIndexOf('\n')
                    if(last<consumed)return emptyList()
                    val lines=all.substring(consumed,last+1).lineSequence().filter{it.startsWith("@AKSARA_INSPECT:")}.map{JSONObject(it.removePrefix("@AKSARA_INSPECT:"))}.toList()
                    consumed=last+1
                    return lines
                }
                while(!interaction.closed()){
                    ensureActive()
                    frames().forEach{event->withContext(Dispatchers.Main){interaction.accept(event)};lastActivity=SystemClock.elapsedRealtime()}
                    if(!running.isAlive){
                        frames().forEach{event->withContext(Dispatchers.Main){interaction.accept(event)}}
                        break
                    }
                    interaction.poll()?.let{row->
                        val payload=(row.toString()+"\n").toByteArray(Charsets.UTF_8)
                        require(payload.size<=400000)
                        withTimeout(8000){runInterruptible{running.outputStream.write(payload);running.outputStream.flush()}}
                        lastActivity=SystemClock.elapsedRealtime()
                    }
                    val now=SystemClock.elapsedRealtime()
                    if(now-start>300000||now-lastActivity>60000)error("Inspector session timed out")
                    delay(100)
                }
                // A close can race the poll above. Drain only the close frame,
                // never a queued edit after the owner has left the editor.
                if(interaction.closed()&&running.isAlive){
                    interaction.poll()?.takeIf{it.optString("action")=="close"}?.let{close->
                        runCatching{
                            running.outputStream.write((close.toString()+"\n").toByteArray(Charsets.UTF_8))
                            running.outputStream.flush()
                        }
                    }
                    runCatching{running.outputStream.close()}
                    running.waitFor(3,TimeUnit.SECONDS)
                }
                return@withContext if(interaction.closed()||running.exitValue()==0)emptyList() else listOf("Engineering session exit "+running.exitValue()+"; cleanup or result unverified")
            }
            val timeout=when(kind){
                "project-turn"->Long.MAX_VALUE // Like a local task: it ends by itself or by its owner.
                "project-shell"->900000L
                "project-verify"->210000L
                "skill-audit"->360000L
                else->if(kind in setOf("engineering","workspace-diagnostics","workspace-symbols","debugger-source"))45000L else 30000L
            }
            val outputLimit=if(kind=="project-turn")PROJECT_TURN_OUTPUT else 128*1024
            var offset=0L
            while(running.isAlive){
                ensureActive()
                if(out.length()>outputLimit||SystemClock.elapsedRealtime()-start>timeout)error("Inspection timed out or output limit reached.")
                if(kind=="project-turn"&&out.length()>offset){
                    val (lines,read)=completeLines(out,offset)
                    offset=read
                    for(line in lines){
                        val event=runCatching{JSONObject(line)}.getOrNull()?:continue
                        if(approvalJob!=null&&event.optString("job_id")==approvalJob){
                            val approval=parse(id,event.toString())
                            // Unseen, it would hold the task for ever.
                            if(approval==null&&event.optString("subtype")=="cortex_approval")error("A permission request could not be shown.")
                            if(approval!=null)withContext(Dispatchers.Main){project?.approval?.invoke(approval)}
                        }
                        if(event.has("count"))withContext(Dispatchers.Main){
                            project?.progress?.invoke(event.getString("type"),event.getInt("count"))
                        }
                    }
                }
                delay(150)
            }
            if(out.length()>outputLimit)error("Inspection output limit reached.")
            val content=out.inputStream().use{String(it.readNBytes(if(project!=null)outputLimit else 64*1024),Charsets.UTF_8)}
            if(project!=null||kind=="project-list"){
                if(kind=="project-shell")return@withContext listOf("Exit "+running.exitValue())+redactLog(content).lines().take(300)
                if(kind=="project-verify"){
                    val tool=requireNotNull(project).path
                    val exit=running.exitValue()
                    return@withContext if(exit==0&&content.trim()=="VERIFIED-"+tool)listOf("Workload passed · $tool")
                        else listOf("Workload unverified · $tool · exit $exit")
                }
                if(running.exitValue()!=0)return@withContext listOf("Project exit "+running.exitValue()+" · outcome unverified")+
                    listOfNotNull(content.lineSequence().mapNotNull{runCatching{JSONObject(it)}.getOrNull()?.optJSONObject("error")}.lastOrNull()?.let(::engineError))
                val rows=content.lines().filter{it.isNotBlank()}
                // A turn's result is its last line, however many progress lines came before it.
                return@withContext if(kind=="project-turn")rows.takeLast(1024) else rows.take(1024)
            }
            if(running.exitValue()!=0&&kind=="skill-audit")listOf("Audit exit "+running.exitValue())+clean(content).lines().filter{it.isNotBlank()}.take(180)
            else if(running.exitValue()!=0)listOf("Inspector exit "+running.exitValue()+". Use official terminal for details.")
            else if(kind=="history") {
                val array=runCatching{JSONArray(content.trim())}.getOrNull()
                if(array==null)clean(content).lines().filter{it.isNotBlank()}.take(180)
                else (0 until minOf(array.length(),20)).mapNotNull{i->array.optJSONObject(i)?.let{j->safeSession(j.optString("id")).takeIf{it.isNotEmpty()}?.let{it+" · "+clean(j.optString("title")).take(180)}}}
            } else if(kind=="provider")clean(content).lines().filter{it.isNotBlank()}.take(120).map(::redactLog)
            else clean(content).lines().filter{it.isNotBlank()}.take(180).ifEmpty{listOf("No entries.")}
        }finally{withContext(NonCancellable){
            try{
                var forced=false
                p?.takeIf{it.isAlive}?.let{owned->
                    owned.destroy()
                    if((project!=null||kind in setOf("engineering","workspace-diagnostics","workspace-symbols","debugger-target","debugger-source","workspace-save"))&&!owned.waitFor(6,TimeUnit.SECONDS)){forced=true;owned.destroyForcibly();owned.waitFor(2,TimeUnit.SECONDS)}
                }
                if(interaction!=null&&(forced||p?.let{it.isAlive||it.exitValue()==76}==true))error("Owned engineering session cleanup unverified")
            }finally{out.delete();promptInput?.delete()}
        }}
    }
}
