package my.aksara.nativeapp.core.linux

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
internal data class CortexNativeApproval(val job:String,val nonce:String,val promptId:String,val command:String,val description:String,val alwaysAllowed:Boolean=false,val agent:String="hermes",val session:String="")
internal data class CortexAgentEvent(val type:String,val label:String="",val text:String="",val session:String="",val code:Int?=null,val detail:String="",val approval:CortexNativeApproval?=null)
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
    private val stageIds=setOf("preflight","download","extract","source","environment","compatibility","dependencies","products","launcher","receipt")
    private val sessionPattern=Regex("[A-Za-z0-9_.:-]{1,160}")
    private fun safeSession(s:String)=s.takeIf{sessionPattern.matches(it)}.orEmpty()
    private fun clean(s:String)=s.filter{it=='\n'||it=='\t'||!Character.isISOControl(it)}
    private fun redactLog(s:String)=clean(s).replace(Regex("(?i)(https?://)[^\\s/@]+:[^\\s/@]+@"),"$1<redacted>@")
        .replace(Regex("(?i)\\bBearer\\s+[A-Za-z0-9._~+/=:-]+"),"Bearer <redacted>")
        .replace(Regex("(?i)(authorization|api[_-]?key|access[_-]?token|password|secret|bearer)([=:\\s]+)[^\\s,;]+"),"$1$2<redacted>").take(500)
    internal fun classifyFailure(text:String):String {
        val s=text.lowercase(java.util.Locale.ROOT)
        return when {
            listOf("modulenotfounderror","importerror").any{s.contains(it)} -> "Native Runtime / Dependency Failure"
            Regex("\\b(401|403)\\b").containsMatchIn(s)||listOf("unauthorized","authentication failed","invalid api key","missing api key","not authenticated","no api key","credential not found").any{s.contains(it)} -> "Provider Authentication Failed"
            Regex("\\b429\\b").containsMatchIn(s)||listOf("rate limit","quota exceeded","too many requests","insufficient quota").any{s.contains(it)} -> "Provider Quota / Rate Limit"
            Regex("\\b402\\b").containsMatchIn(s)||listOf("payment required","insufficient credits","billing").any{s.contains(it)} -> "Provider Billing / Credits"
            Regex("\\b404\\b").containsMatchIn(s)&&listOf("http","provider","endpoint").any{s.contains(it)} -> "Model / Provider Configuration (HTTP 404)"
            listOf("not connected to any ai provider","provider is not configured","hermes isn't configured").any{s.contains(it)} -> "Model / Provider Configuration"
            listOf("flagged as dangerous","single-query mode","approvals.single_query_mode","input required; detached").any{s.contains(it)} -> "Hermes Approval Required"
            listOf("model not found","unknown model","no model","modelnotfound","provider not found","unknown provider").any{s.contains(it)} -> "Model / Provider Configuration"
            listOf("permission denied","approval required","permission rejected").any{s.contains(it)} -> "Permission / Approval Required"
            listOf("could not resolve","enotfound","eai_again","network unreachable","connection refused","certificate verify","tls handshake","connection reset","fetch failed","etimedout").any{s.contains(it)} -> "Network / TLS Failure"
            listOf("exit 127","exited 127","command not found","no such file or directory","cannot execute","error while loading shared libraries","exec format error").any{s.contains(it)} -> "Native Runtime / Dependency Failure"
            listOf("unknown option","unknown argument","unrecognized argument","invalid option").any{s.contains(it)} -> "CLI Compatibility Failure"
            else -> ""
        }
    }
    internal fun successfulTurn(id:String,exit:Int,terminal:Boolean,finalCode:Int?,step:Boolean,answer:String):Boolean =
        exit==0&&answer.isNotBlank()&&(if(id=="hermes")terminal&&my.aksara.nativeapp.feature.chat.EngineeringRoutePolicy.completedHermesResult(finalCode) else (terminal&&finalCode==0)||(step&&finalCode==null))
    internal fun completedOpenCodeStep(reason:String):Boolean = my.aksara.nativeapp.feature.chat.EngineeringRoutePolicy.completedOpenCodeStep(reason)
    internal fun verifiedReply(answer:String):Boolean = answer.trim()=="AKSARA_OK"
    internal val projectWorkloads=listOf("runtime","git","gh","python","node","c","cpp","go","rust","java","cmake","ffmpeg","dpkg","network")
    internal fun projectResult(rows:List<String>,expectedSession:String):JSONObject? {
        val row=rows.lastOrNull()?.let{runCatching{JSONObject(it)}.getOrNull()}?:return null
        val session=safeSession(row.optString("session"))
        return row.takeIf{
            it.optString("type")=="result"&&session.isNotEmpty()&&
                (expectedSession.isEmpty()||session==expectedSession)&&it.optString("answer").isNotBlank()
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
        if(id=="opencode"&&type=="system")return when(j.optString("subtype")){
            "cortex_opencode_session" -> CortexAgentEvent("start","Private API Session",session=sid)
            "cortex_opencode_terminal" -> CortexAgentEvent("opencode_terminal","Session settled",session=sid,code=(j.opt("exit_code") as? Int)?:-1)
            else -> null
        }
        if(id=="hermes") return when(type) {
            "system" -> when(j.optString("subtype")){
                "cortex_cancel" -> cancellationEvent(j)
                else -> CortexAgentEvent("start",clean(j.optString("model")).take(160),session=sid)
            }
            "text" -> CortexAgentEvent("text",text=clean(j.optString("text")).take(32000),session=sid)
            "tool_use" -> CortexAgentEvent("tool",clean(j.optString("name")).take(100),session=sid,
                detail=j.optJSONObject("input")?.optString("command").orEmpty().takeIf{it.isNotBlank()}?.let{"Command: "+redactLog(it)}.orEmpty())
            "tool_result" -> {
                val raw=j.optString("output")
                val payload=runCatching{JSONObject(raw)}.getOrNull()
                val exit=payload?.opt("exit_code") as? Int
                val blocked=payload?.optString("status")=="blocked"||classifyFailure(raw)=="Hermes Approval Required"
                val failed=j.optBoolean("is_error")||blocked||exit?.let{it!=0}==true||payload?.optBoolean("success",true)==false
                val detail=listOfNotNull(exit?.let{"Reported exit: $it"},raw.takeIf{it.isNotBlank()}?.let{redactLog(it.take(2000))+"\n"+if(it.length>2000)"Tail: "+redactLog(it.takeLast(500))else ""}).joinToString("\n")
                CortexAgentEvent("tool_result",clean(j.optString("name")).take(100),if(blocked)"Approval / Policy Block" else if(failed)"Error" else "Returned",sid,exit,detail)
            }
            "result" -> CortexAgentEvent("result",if(j.optBoolean("replay_gap"))"Recovered Final Result" else "Final Result",clean(j.optString("text")).take(100000),sid,(j.opt("exit_code") as? Int)?:-1,classifyFailure(j.optString("error")))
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
            "error" -> CortexAgentEvent("error","Engine Error",session=sid,code=1,detail=classifyFailure(j.opt("error")?.toString().orEmpty()+" "+j.optString("message")))
            else -> null
        }
    }

    private fun cancellationEvent(j:JSONObject)=CortexAgentEvent("cancel",
        if(j.opt("confirmed")==true)"cancelled" else if(j.opt("terminal")==true)clean(j.optString("outcome")).take(80) else "unknown",
        session=safeSession(j.optString("session_id")))
    internal fun cancellationControl(line:String,job:String):CortexAgentEvent? {
        val j=runCatching{JSONObject(line)}.getOrNull()?:return null
        return if(j.optString("type")=="cortex_cancel"&&j.optString("job_id")==job)cancellationEvent(j) else null
    }

    private const val LANGUAGE_GUIDANCE = "Jawab dalam Bahasa Melayu Malaysia yang natural dan teknikal. Gunakan aku/kau dalam perbualan santai; ikut bahasa yang pengguna minta. Kekalkan kod, command, identifier dan nama fail. Laksanakan objektif jika mod membenarkan. Jangan ganti maksud objektif (nombor perdana bermaksud prime numbers, bukan digit terakhir). Semak hasil terhadap objektif asal dengan ujian bebas, bukan exit code sahaja. Sahkan fail akhir wujud, boleh dibuka dan memenuhi spesifikasi. Jika tool gagal atau disekat, laporkan hasil separa; jangan ulang tindakan yang sudah berlaku tanpa semakan. Jangan pasang dependency tidak diperlukan. Jika dependency Python diperlukan dan pemasangan diizinkan, gunakan aksara-agents project-python dan .aksara-venv/bin/python dalam workspace, bukan environment terurus Hermes. Untuk animasi ringkas, math dan Pillow atau FFmpeg lazimnya memadai. Gunakan Markdown sah: code fence lengkap dan jadual dengan baris header/pemisah sendiri. Markdown sah tidak mengubah output command.\n\nObjektif pengguna:\n"
    internal fun localizedObjective(prompt:String):String { require(prompt.isNotBlank()&&prompt.length<=16000);return LANGUAGE_GUIDANCE+prompt }

    fun taskArgs(id:String,prompt:String,mode:String,model:String,provider:String,session:String,workspacePath:String=""):List<String> {
        require(id in setOf("opencode","hermes")&&prompt.isNotBlank()&&prompt.length<=16000+LANGUAGE_GUIDANCE.length)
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
            // Hermes model and provider are fixed by its managed Auto Free bridge.
            args+=my.aksara.nativeapp.feature.chat.EngineeringRoutePolicy.hermesStreamArgs(workspacePath,session)
        }
        return args
    }

    suspend fun execute(context:Context,id:String,folder:File,operation:String,prompt:String="",mode:String="build",model:String="",provider:String="",session:String="",credential:CortexAgentCredential?=null,onEvent:(CortexAgentEvent)->Unit):CortexAgentResult=withContext(Dispatchers.IO) {
        require(id in setOf("opencode","hermes"))
        val install=operation=="install"
        fun scrub(value:String)=credential?.redact(value)?:value
        val jobId=UUID.randomUUID().toString().replace("-", "")
        val test=operation=="test"
        val actualPrompt=if(test) "Reply only with AKSARA_OK. Do not use tools." else if(install) "" else localizedObjective(prompt)
        val args=when(operation) {
            "install"->listOf("bash",script,"native-install",id)
            "test","run"->taskArgs(id,actualPrompt,mode,model,provider,if(test) "" else session,folder.absolutePath)
            else->error("Unknown operation")
        }
        val out=File.createTempFile("cortex-native-",".out",context.cacheDir)
        val err=File.createTempFile("cortex-native-",".err",context.cacheDir)
        var p:Process?=null
        var count=0;var terminal=false;var finalCode:Int?=null;var sid="";var answer="";var step=false;var diagnostic=""
        var offset=0L
        val evidence=if(install)null else my.aksara.nativeapp.feature.chat.AutonomousOpenCodeProgress(
            hermesJob=jobId.takeIf{id=="hermes"},openCodeJob=jobId.takeIf{id=="opencode"},interactive=operation=="run",expectedSession=if(test)"" else session)
        val silentProgress:(String,String)->Unit={_,_->}
        val journal=CortexDiagnosticJournal(File(context.filesDir,"cortex-diagnostics"),id)
        journal.append("BEGIN $operation")
        suspend fun emit(e:CortexAgentEvent){
            if(e.type=="log")e.text.lineSequence().forEach{journal.append(redactLog(it))}
            else if(e.type in setOf("stage","error","waiting","cancel"))journal.append(e.type+" "+e.label+" "+e.text.takeIf{e.type=="stage"}.orEmpty())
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
                    val approvalRecord=row?.optString("subtype") in setOf("cortex_approval","cortex_approval_closed")
                    val e=parse(id,line.trim())
                    // Only a request admitted by the shared reader can reach the Code viewer.
                    if(approvalRecord){
                        if(e?.type=="approval"){
                            val accepted=evidence?.takeApproval()
                            if(test||accepted==null||evidence?.failedEvidence()!=false||line!=rawLine||
                                e.approval?.job!=accepted.job||e.approval?.nonce!=accepted.nonce||
                                e.approval?.session!=accepted.session||e.approval?.agent!=accepted.agent){
                                evidence?.invalidate();continue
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
            if(!install&&id=="opencode")credential?.applyTo(builder.environment())
            if(!install&&id=="hermes"&&credential!=null)credential.applyHermes(builder.environment(),provider,model)
            if(!install)builder.environment()["AKSARA_NATIVE_JOB_ID"]=jobId
            if(operation=="run"||id=="opencode"&&test)builder.environment()["AKSARA_NATIVE_APPROVAL"]="1"
            if(id=="opencode"&&test)builder.environment()["AKSARA_NATIVE_TEST"]="1"
            // Preserve installer stdout/stderr order; the real failure often precedes the final success banner.
            if(install)builder.redirectErrorStream(true) else builder.redirectError(err)
            val running=my.aksara.nativeapp.feature.chat.AutonomousProcessSupervisor.track(builder.start(),id,owner="code")
            p=running
            running.outputStream.use{if(id=="hermes"&&!install)it.write(actualPrompt.toByteArray(Charsets.UTF_8))}
            val start=SystemClock.elapsedRealtime()
            var lastResourceCheck=start
            val deadline=if(install) 3L*60*60*1000 else if(test) (if(id=="hermes") 300000L else 180000L) else Long.MAX_VALUE
            var reportedWait=false
            var resourcePressure=false
            while(running.isAlive) {
                ensureActive()
                val now=SystemClock.elapsedRealtime()
                if(now-start>deadline||(!install&&(out.length()>8L*1024*1024||err.length()>8L*1024*1024))) return@withContext CortexAgentResult(124,count,false,sid,answer,"Timeout or Output Limit")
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
                if(!install&&count==0&&now-start>=30000&&!reportedWait){reportedWait=true;emit(CortexAgentEvent("waiting","Waiting for first engine event"))}
                if(!install&&count==0&&now-start>=120000){
                    val tail=RandomAccessFile(err,"r").use{file->file.seek((file.length()-8192).coerceAtLeast(0));ByteArray((file.length()-file.filePointer).toInt()).also{file.readFully(it)}}
                    return@withContext CortexAgentResult(124,count,false,sid,answer,classifyFailure(scrub(String(tail,Charsets.UTF_8))).ifEmpty{"No Engine Event / Startup Timeout"})
                }
                delay(250)
            }
            if(!install&&(out.length()>8L*1024*1024||err.length()>8L*1024*1024))return@withContext CortexAgentResult(124,count,false,sid,answer,"Output Limit")
            drain(true)
            if(err.length()>0){
                val tail=RandomAccessFile(err,"r").use{file->file.seek((file.length()-8192).coerceAtLeast(0));ByteArray((file.length()-file.filePointer).toInt()).also{file.readFully(it)}}
                val stderr=scrub(String(tail,Charsets.UTF_8))
                val stderrDiagnostic=classifyFailure(stderr)
                if(diagnostic.isEmpty()||stderrDiagnostic=="Native Runtime / Dependency Failure"&&stderr.contains("Hermes bridge unavailable:",ignoreCase=true))diagnostic=stderrDiagnostic
                stderr.lines().takeLast(80).filter{it.isNotBlank()}.forEach{emit(CortexAgentEvent("log",text=redactLog(it)))}
            }
            val rc=running.exitValue()
            if(evidence?.complete()==true)answer=clean(evidence.finalText())
            val complete=if(install)rc==0 else rc==0&&evidence?.complete()==true&&answer.isNotBlank()&&(!test||verifiedReply(answer))
            if(!complete&&evidence?.failedEvidence()==true)diagnostic="Execution Receipt Identity Unverified"
            if(!complete&&diagnostic.isEmpty())diagnostic=classifyFailure(answer)
            if(!complete&&diagnostic.isEmpty())diagnostic=when{rc==69->"Agent Executable Requires Repair";rc==75->"Agent Session Busy";rc==126||rc==127->"Native Runtime / Dependency Failure";test&&answer.isNotBlank()->"Verification Reply Did Not Match";!install&&answer.isBlank()->"No Assistant Response";install->"Installer Failed (exit $rc) · View Logs";else->"Engine Did Not Complete"}
            journal.append("EXIT $rc; completed=$complete; $diagnostic")
            CortexAgentResult(if(rc!=0)rc else if(!complete)70 else 0,count,complete,if(test)"" else sid,answer,if(complete)"" else diagnostic)
        } finally {
            withContext(NonCancellable) {
                val running=p
                if(running!=null&&running.isAlive) {
                    if(id=="hermes"&&!install) {
                        val control=File.createTempFile("cortex-cancel-",".json",context.cacheDir)
                        var interrupt:Process?=null
                        try {
                            interrupt=CortexAgentRuntime.builder(context,folder,listOf("python3","/usr/local/bin/aksara_hermes_bridge.py","interrupt",jobId))
                                .redirectOutput(control).redirectError(File("/dev/null")).start()
                            if(interrupt.waitFor(12,TimeUnit.SECONDS)) {
                                control.inputStream().use{String(it.readNBytes(16384),Charsets.UTF_8)}.lineSequence()
                                    .mapNotNull{cancellationControl(it,jobId)}.forEach{emit(it)}
                            } else emit(CortexAgentEvent("cancel","unknown"))
                        } catch(_:Exception) { emit(CortexAgentEvent("cancel","unknown")) }
                        finally { interrupt?.takeIf{it.isAlive}?.destroyForcibly();control.delete() }
                    }
                    val stopped=my.aksara.nativeapp.feature.chat.AutonomousProcessSupervisor.releaseWithGrace(running,10)
                    if(out.length()<=8L*1024*1024||install)runCatching{drain(true)}
                    if(id!="hermes"||install)emit(CortexAgentEvent("cancel",if(!install&&stopped&&running.exitValue() in setOf(130,143))"cancelled" else "unknown"))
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
        require(id in setOf("opencode","hermes"))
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
            val slot=if(id=="opencode")CortexSlot.OPENCODE else CortexSlot.HERMES
            CortexProfileVault.selected(context,slot)?.takeIf{it.info==expected}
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
                require(request.mode=="build"||id=="opencode"&&request.mode=="plan")
                listOf(launcher,"turn",request.target.name,request.target.revision,id,"--mode",request.mode)+
                    (if(request.session.isEmpty())emptyList() else listOf("--session",request.session))+
                    (if(approvalJob==null)emptyList() else listOf("--approval-job",approvalJob))+
                    (vault?.let{listOf("--vault-profile",it.info.id)+(if(id=="opencode")listOf("--vault-model",it.info.model) else emptyList())}
                        ?:emptyList())
            }
            "workspace-skills","project-skills"->listOf("python3","-I","-c","""
                import os, pathlib
                root = pathlib.Path.cwd().resolve()
                entries = []
                remaining = 5000

                def visit(directory, depth):
                    global remaining
                    with os.scandir(directory) as children:
                        for child in children:
                            if remaining <= 0 or len(entries) >= 100:
                                return
                            remaining -= 1
                            if child.name == "SKILL.md" and child.is_file(follow_symlinks=False):
                                relative = pathlib.Path(child.path).relative_to(root).as_posix()
                                if relative.isprintable():
                                    entries.append(relative)
                            elif depth < 4 and child.is_dir(follow_symlinks=False):
                                visit(child.path, depth + 1)

                print("Workspace skill files. Discovery does not establish loading or execution.")
                for relative in (".agents/skills", ".opencode/skills", ".claude/skills", "skills"):
                    directory = root / relative
                    if directory.is_dir() and directory.resolve() == directory:
                        visit(directory, 1)
                for entry in sorted(set(entries)):
                    print(entry)
                if not entries:
                    print("No workspace SKILL.md files found within limits.")
            """.trimIndent())
            "project-files","project-read"->listOf("python3","-I","-c","""
                import base64, os, pathlib, stat, sys
                allowed={".c",".cpp",".cc",".cxx",".h",".hpp",".py",".pyi",".go",".rs",".kt",".java",".lua",".ts",".tsx",".js",".jsx"}
                if sys.argv[1]=="project-files":
                    count=0
                    for directory, dirs, files in os.walk("."):
                        dirs[:]=sorted(d for d in dirs if not d.startswith(".") and d not in ("node_modules","target","build"))
                        for name in sorted(files):
                            path=pathlib.Path(directory,name)
                            if not name.startswith(".") and path.suffix.lower() in allowed and not path.is_symlink() and path.is_file() and str(path).isprintable():
                                print(path)
                                count+=1
                                if count>=150:sys.exit(0)
                else:
                    parts=sys.argv[2].split("/")
                    if any(not p or p.startswith(".") for p in parts) or pathlib.Path(parts[-1]).suffix.lower() not in allowed:sys.exit(64)
                    fd=os.open(".",os.O_DIRECTORY|os.O_RDONLY)
                    for part in parts[:-1]:
                        child=os.open(part,os.O_DIRECTORY|os.O_RDONLY|os.O_NOFOLLOW,dir_fd=fd)
                        os.close(fd)
                        fd=child
                    with os.fdopen(os.open(parts[-1],os.O_RDONLY|os.O_NOFOLLOW|os.O_NONBLOCK,dir_fd=fd),"rb") as source:
                        info=os.fstat(source.fileno())
                        if not stat.S_ISREG(info.st_mode) or info.st_nlink!=1:sys.exit(65)
                        data=source.read(65537)
                        if len(data)>65536 or b"\0" in data:sys.exit(65)
                        data.decode("utf-8")
                        print("source:"+base64.b64encode(data).decode())
            """.trimIndent(),kind,requireNotNull(project).path)

            "workspace-save"->listOf("python3","-I","-c","""
                import hashlib,json,os,pathlib,re,secrets,stat,sys
                def write_source():
                    raw=sys.stdin.buffer.read(400001)
                    if len(raw)>400000:raise ValueError("Input limit")
                    row=json.loads(raw)
                    relative=row.get("writePath")
                    expected=row.get("expectedSha256")
                    source=row.get("text")
                    if not isinstance(relative,str) or len(relative)>512 or not isinstance(expected,str) or not re.fullmatch("[a-f0-9]{64}",expected) or not isinstance(source,str):
                        raise ValueError("Invalid write request")
                    data=source.encode("utf-8")
                    if len(data)>65536 or b"\0" in data:raise ValueError("Invalid source buffer")
                    parts=relative.split("/")
                    if not parts or any(not p or p in (".","..") or p.startswith(".") for p in parts):
                        raise ValueError("Invalid workspace path")
                    if pathlib.Path(parts[-1]).suffix.lower() not in (".c",".cpp",".cc",".cxx",".h",".hpp",".py",".pyi",".go",".rs",".kt",".java",".lua",".ts",".tsx",".js",".jsx"):
                        raise ValueError("Unsupported source type")
                    fd=os.open(".",os.O_RDONLY|os.O_DIRECTORY|os.O_NOFOLLOW)
                    temp=None
                    try:
                        for part in parts[:-1]:
                            child=os.open(part,os.O_RDONLY|os.O_DIRECTORY|os.O_NOFOLLOW,dir_fd=fd)
                            os.close(fd);fd=child
                        name=parts[-1]
                        def snapshot():
                            desc=os.open(name,os.O_RDONLY|os.O_NOFOLLOW|os.O_NONBLOCK,dir_fd=fd)
                            with os.fdopen(desc,"rb") as stream:
                                info=os.fstat(stream.fileno())
                                if not stat.S_ISREG(info.st_mode) or info.st_nlink!=1 or info.st_size>65536:raise ValueError("Source is not a bounded regular file")
                                contents=stream.read(65537)
                                after=os.fstat(stream.fileno())
                            signature=lambda item:(item.st_dev,item.st_ino,item.st_size,item.st_mtime_ns,item.st_ctime_ns)
                            if len(contents)>65536 or b"\0" in contents or signature(info)!=signature(after):raise ValueError("Source changed while reading")
                            if hashlib.sha256(contents).hexdigest()!=expected:raise ValueError("Original changed; reload before saving")
                            return info,signature(info)
                        info,original=snapshot()
                        temp=".aksara-save-"+secrets.token_hex(12)
                        desc=os.open(temp,os.O_WRONLY|os.O_CREAT|os.O_EXCL|os.O_NOFOLLOW,0o600,dir_fd=fd)
                        with os.fdopen(desc,"wb") as stream:
                            stream.write(data)
                            os.fchmod(stream.fileno(),stat.S_IMODE(info.st_mode)&0o777)
                            stream.flush();os.fsync(stream.fileno())
                        _,latest=snapshot()
                        if latest!=original:raise ValueError("Original identity changed; reload before saving")
                        # Workspace supervisor serializes cooperative Aksara writers. External writers
                        # ignoring the lock are not covered by a filesystem compare-and-swap.
                        os.replace(temp,name,src_dir_fd=fd,dst_dir_fd=fd)
                        temp=None
                        os.fsync(fd)
                        print("Saved source: "+hashlib.sha256(data).hexdigest(),flush=True)
                    finally:
                        if temp is not None:
                            try:os.unlink(temp,dir_fd=fd)
                            except FileNotFoundError:pass
                        os.close(fd)
                try:write_source()
                except (OSError,ValueError,UnicodeError) as exc:
                    print("Save unverified: "+str(exc)[:400],flush=True)
            """.trimIndent())
            "diff"->listOf("git","--no-pager","diff","--no-ext-diff","--no-textconv","HEAD","--")
            "changes"->listOf("git","status","--short","--untracked-files=normal")
            "history"->if(id=="opencode")listOf("bash",script,"headless",id,"session","list","--max-count","20","--format","json") else listOf("bash",script,"headless",id,"sessions","list")
            "models"->if(id=="opencode")listOf("bash",script,"headless",id,"models") else listOf("bash",script,"headless",id,"model","--help")
            "engineering","workspace-diagnostics","workspace-symbols"->listOf("python3","-I","-c","""
                import json, os, select, shutil, subprocess, tempfile, time, pathlib, sys, stat

                tools = ("clangd", "rust-analyzer", "gopls", "typescript-language-server", "pyright-langserver", "lua-language-server", "kotlin-language-server", "jdtls", "gdb", "lldb", "debugpy")
                print("Engineering runtime inventory (presence is not capability parity)")
                for tool in tools:
                    print(tool + "\t" + ("Present" if shutil.which(tool) else "Not installed"))

                def session_emit(seq,state,rows):
                    print("@AKSARA_INSPECT:"+json.dumps({"seq":seq,"state":state,"rows":[str(x)[:4000] for x in rows[:24]]},ensure_ascii=True),flush=True)
                def session_input(limit=400000):
                    raw=sys.stdin.buffer.readline(limit+1)
                    if not raw:raise EOFError("Editor session closed")
                    if len(raw)>limit or not raw.endswith(b"\n"):raise ValueError("Editor request limit")
                    row=json.loads(raw)
                    if not isinstance(row,dict):raise ValueError("Invalid editor request")
                    return row
                def lsp_probe(tool, args, source=None, symbols=False, query=None, position=None, persistent=False, project_file=None):
                    path = shutil.which(tool)
                    if not path:
                        return "Not installed"
                    proc = None
                    seq = 0
                    try:
                        with tempfile.TemporaryDirectory(prefix="aksara-lsp-") as work:
                            env = dict(os.environ, HOME=work, XDG_CONFIG_HOME=work, XDG_CACHE_HOME=work, XDG_DATA_HOME=work, GOPROXY="off", GOSUMDB="off", GOTOOLCHAIN="local")
                            root=pathlib.Path.cwd().resolve() if project_file else pathlib.Path(work)
                            if project_file:
                                parts=pathlib.PurePosixPath(project_file).parts
                                if not parts or any(part in ("..",".","/") or part.startswith(".") for part in parts):
                                    raise ValueError("Invalid project file")
                                snapshot=root.joinpath(*parts)
                                if snapshot.resolve()!=snapshot or not snapshot.is_file() or not snapshot.is_relative_to(root):
                                    raise ValueError("Project file is not a regular workspace member")
                                if snapshot.suffix.lower()!=source[0]:raise ValueError("Source suffix mismatch")
                            else:
                                snapshot=pathlib.Path(work,"aksara-probe"+(source[0] if source else ".cpp"))
                            fixture=source[1] if source else "int main() { return missing_aksara_symbol; }\n"
                            if source is not None and not project_file:
                                snapshot.write_text(fixture,encoding="utf-8")
                            launch=[path]+args+(["--compile-commands-dir="+work] if tool=="clangd" and not project_file else [])
                            if tool=="jdtls":launch+=["-data",os.path.join(work,"jdt-workspace")]
                            if tool=="rust-analyzer":env["CARGO_NET_OFFLINE"]="true"
                            proc=subprocess.Popen(launch,cwd=root,env=env,stdin=subprocess.PIPE,stdout=subprocess.PIPE,stderr=subprocess.DEVNULL)
                            uri=snapshot.as_uri()
                            buffer=b""
                            received=0
                            request_id=0
                            version=1
                            cached=None
                            def send(method,params,ident=None):
                                row={"jsonrpc":"2.0","method":method,"params":params}
                                if ident is not None:row["id"]=ident
                                wire(row)
                            def wire(row):
                                message=json.dumps(row).encode()
                                if len(message)>400000:raise ValueError("LSP request limit")
                                proc.stdin.write(("Content-Length: %d\r\n\r\n"%len(message)).encode()+message)
                                proc.stdin.flush()
                            def read(deadline):
                                nonlocal buffer,received,cached
                                while True:
                                    if time.monotonic()>=deadline:raise TimeoutError("LSP response timeout")
                                    if b"\r\n\r\n" in buffer:
                                        header,payload=buffer.split(b"\r\n\r\n",1)
                                        lengths=[line.split(b":",1)[1].strip() for line in header.split(b"\r\n") if line.lower().startswith(b"content-length:")]
                                        if len(lengths)!=1:raise ValueError("Invalid LSP framing")
                                        length=int(lengths[0])
                                        if not 0<length<=262144:raise ValueError("Invalid LSP length")
                                        if len(payload)>=length:
                                            reply=json.loads(payload[:length])
                                            buffer=payload[length:]
                                            if not isinstance(reply,dict) or reply.get("jsonrpc")!="2.0":raise ValueError("Invalid LSP response")
                                            if "method" in reply and "id" in reply:
                                                answer={"jsonrpc":"2.0","id":reply["id"]}
                                                params=reply.get("params")
                                                if reply["method"]=="workspace/configuration" and isinstance(params,dict) and isinstance(params.get("items"),list) and len(params["items"])<=64:
                                                    answer["result"]=[None]*len(params["items"])
                                                else:answer["error"]={"code":-32601,"message":"Unsupported client request"}
                                                wire(answer)
                                                continue
                                            if reply.get("method")=="textDocument/publishDiagnostics":
                                                params=reply.get("params")
                                                if isinstance(params,dict) and params.get("uri")==uri and isinstance(params.get("diagnostics"),list):
                                                    # A stale unversioned diagnostic is not proof for an edited buffer.
                                                    if params.get("version")==version or (version==1 and params.get("version") is None):
                                                        cached=params["diagnostics"]
                                            return reply
                                    if len(buffer)>270000:raise ValueError("LSP buffer limit")
                                    ready,_,_=select.select([proc.stdout],[],[],max(0,deadline-time.monotonic()))
                                    if not ready:raise TimeoutError("LSP response timeout")
                                    data=os.read(proc.stdout.fileno(),4096)
                                    if not data:raise EOFError("Language server exited")
                                    received+=len(data)
                                    if received>(2097152 if persistent else 262144):raise ValueError("LSP output limit")
                                    buffer+=data
                            def request(method,params):
                                nonlocal request_id
                                request_id+=1
                                ident=request_id
                                send(method,params,ident)
                                deadline=time.monotonic()+8
                                while True:
                                    reply=read(deadline)
                                    if type(reply.get("id")) is int and reply["id"]==ident and "method" not in reply:
                                        if "error" in reply or "result" not in reply:raise ValueError("LSP request rejected: "+method)
                                        return reply["result"]
                            capabilities={"general":{"positionEncodings":["utf-16"]},"textDocument":{"publishDiagnostics":{"versionSupport":True}}}
                            init=request("initialize",{"processId":None,"rootUri":root.as_uri() if project_file else None,"capabilities":capabilities,"workspaceFolders":[{"uri":root.as_uri(),"name":root.name}] if project_file else None})
                            if not isinstance(init,dict) or not isinstance(init.get("capabilities"),dict):raise ValueError("Invalid initialize result")
                            caps=init["capabilities"]
                            if tool!="clangd" and source is None:return "Initialize response verified"
                            if caps.get("positionEncoding","utf-16")!="utf-16":return "Unverified (unsupported position encoding)"
                            send("initialized",{})
                            send("textDocument/didOpen",{"textDocument":{"uri":uri,"languageId":source[2] if source else "cpp","version":version,"text":fixture}})
                            def diagnostic_rows(rows):
                                rows=[item for item in rows if isinstance(item,dict)]
                                counts={i:sum(item.get("severity")==i for item in rows) for i in (1,2)}
                                detail=[]
                                for item in rows[:4]:
                                    span=item.get("range")
                                    start=span.get("start") if isinstance(span,dict) else None
                                    line=start.get("line") if isinstance(start,dict) else None
                                    if type(line) is int and line>=0:
                                        detail.append("line "+str(line+1)+": "+str(item.get("message","")).replace("\n"," ").replace("\r"," ")[:140])
                                return "%d errors, %d warnings"%(counts[1],counts[2])+(" | "+" | ".join(detail) if detail else "")
                            def diagnostics():
                                if isinstance(caps.get("diagnosticProvider"),dict):
                                    report=request("textDocument/diagnostic",{"textDocument":{"uri":uri}})
                                    if isinstance(report,dict) and report.get("kind")=="full" and isinstance(report.get("items"),list):
                                        return report["items"]
                                deadline=time.monotonic()+8
                                while cached is None:read(deadline)
                                return cached
                            def format_result(action,pos):
                                if action=="diagnostics":
                                    rows=diagnostics()
                                    if source is None:
                                        return "Initialize response verified; synthetic diagnostics verified" if any(isinstance(item,dict) and item.get("severity")==1 and "missing_aksara_symbol" in str(item.get("message","")) for item in rows) else "Initialize response verified; diagnostics unverified"
                                    return diagnostic_rows(rows)
                                cap={"symbols":"documentSymbolProvider","hover":"hoverProvider","completion":"completionProvider","definition":"definitionProvider"}[action]
                                if caps.get(cap) is None or caps.get(cap) is False:return action.capitalize()+" unavailable (server capability not advertised)"
                                params={"textDocument":{"uri":uri}}
                                if action!="symbols":params["position"]=pos
                                value=request("textDocument/"+("documentSymbol" if action=="symbols" else action),params)
                                if value is None:return action.capitalize()+": None reported"
                                if action=="hover":
                                    if not isinstance(value,dict):return "Hover unverified"
                                    contents=value.get("contents")
                                    items=contents if isinstance(contents,list) else [contents]
                                    rows=[]
                                    for item in items[:8]:
                                        entry=item if isinstance(item,str) else item.get("value") if isinstance(item,dict) else None
                                        if isinstance(entry,str):rows.append(entry[:500])
                                    return "Hover: "+(" | ".join(rows) if rows else "None reported")
                                if action=="completion":
                                    items=value.get("items") if isinstance(value,dict) else value
                                    if not isinstance(items,list):return "Completion unverified"
                                    rows=[item["label"][:100] for item in items[:20] if isinstance(item,dict) and isinstance(item.get("label"),str)]
                                    return "Completion: "+(" | ".join(rows) if rows else "None reported")
                                if action=="symbols":
                                    if not isinstance(value,list):return "Symbols unverified"
                                    items=[]
                                    queue=list(value[:40])
                                    while queue and len(items)<20:
                                        item=queue.pop(0)
                                        if not isinstance(item,dict):continue
                                        name=item.get("name")
                                        if not isinstance(name,str) or not name.strip():continue
                                        location=item.get("location")
                                        if isinstance(location,dict) and location.get("uri")!=uri:continue
                                        span=item.get("selectionRange") or (location.get("range") if isinstance(location,dict) else None) or item.get("range")
                                        pos=span.get("start",{}) if isinstance(span,dict) else {}
                                        line=pos.get("line") if isinstance(pos,dict) else None
                                        if type(line) is int and line>=0:items.append(name.replace("\n"," ").replace("\r"," ")[:80]+" @ "+str(line+1))
                                        children=item.get("children")
                                        if isinstance(children,list) and len(queue)<40:queue.extend(children[:40-len(queue)])
                                    return "Symbols: "+(" | ".join(items) if items else "None reported")
                                items=value if isinstance(value,list) else [value]
                                rows=[]
                                outside=0
                                from urllib.parse import urlsplit,unquote
                                for item in items[:20]:
                                    if not isinstance(item,dict):continue
                                    target=item.get("targetUri",item.get("uri"))
                                    span=item.get("targetSelectionRange",item.get("range"))
                                    pos=span.get("start") if isinstance(span,dict) else None
                                    if not isinstance(pos,dict) or type(pos.get("line")) is not int or type(pos.get("character")) is not int or pos["line"]<0 or pos["character"]<0:continue
                                    location="line %d, column %d"%(pos["line"]+1,pos["character"]+1)
                                    if target==uri:rows.append(location)
                                    elif project_file and isinstance(target,str):
                                        parsed=urlsplit(target)
                                        candidate=pathlib.Path(unquote(parsed.path))
                                        if parsed.scheme=="file" and not parsed.netloc and candidate.is_absolute() and candidate.resolve()==candidate and candidate.is_relative_to(root) and candidate.is_file():
                                            relative=candidate.relative_to(root)
                                            if not any(part.startswith(".") for part in relative.parts):
                                                rows.append(str(relative)[:180]+":"+str(pos["line"]+1)+":"+str(pos["character"]+1))
                                            else:outside+=1
                                        else:outside+=1
                                    else:outside+=1
                                return "Definition: "+(" | ".join(rows) if rows else "No local definition reported")+(" | External locations omitted" if outside else "")
                            if not persistent:
                                return format_result(query or ("symbols" if symbols else "diagnostics"),position)
                            session_emit(0,"ready",["Project language server ready" if project_file else "Isolated language server ready"])
                            for expected in range(1,33):
                                row=session_input()
                                seq=expected
                                if type(row.get("seq")) is not int or row["seq"]!=expected:raise ValueError("Editor request sequence")
                                action=row.get("action")
                                if action=="close":
                                    send("textDocument/didClose",{"textDocument":{"uri":uri}})
                                    request("shutdown",None)
                                    send("exit",None)
                                    session_emit(seq,"closed",["Language server closed"])
                                    return ""
                                if action not in ("diagnostics","symbols","hover","completion","definition"):raise ValueError("Unsupported editor action")
                                updated=row.get("text")
                                if not isinstance(updated,str) or len(updated.encode("utf-8"))>65536 or "\0" in updated:raise ValueError("Invalid editor buffer")
                                if updated!=fixture:
                                    sync=caps.get("textDocumentSync")
                                    mode=sync.get("change") if isinstance(sync,dict) else sync
                                    if mode not in (1,2):
                                        session_emit(seq,"ready",["Document changes unsupported by server; reopen session"])
                                        continue
                                    change={"text":updated}
                                    if mode==2:
                                        old=fixture.split("\n")
                                        change["range"]={"start":{"line":0,"character":0},"end":{"line":len(old)-1,"character":len(old[-1].encode("utf-16-le"))//2}}
                                    version+=1
                                    cached=None
                                    send("textDocument/didChange",{"textDocument":{"uri":uri,"version":version},"contentChanges":[change]})
                                    fixture=updated
                                line,character=row.get("line"),row.get("character")
                                lines=fixture.split("\n")
                                if action in ("hover","completion","definition") and (type(line) is not int or type(character) is not int or not 0<=line<len(lines) or not 0<=character<=len(lines[line].encode("utf-16-le"))//2):raise ValueError("Invalid cursor position")
                                result=format_result(action,{"line":line,"character":character})
                                session_emit(seq,"closed" if expected==32 else "ready",["Editor buffer: "+result])
                                if expected==32:return ""
                            return ""
                    except Exception as exc:
                        if persistent:
                            session_emit(seq,"closed",["Language server unverified: "+str(exc)[:500]])
                            return ""
                        return "Unverified (probe could not complete)"
                    finally:
                        if proc is not None:
                            try:
                                if proc.poll() is None:proc.kill()
                                proc.wait(timeout=1)
                            except Exception:pass

                servers = (
                    ("clangd", ["--enable-config=false", "--background-index=false"]),
                    ("gopls", ["serve"]),
                    ("rust-analyzer", []),
                    ("kotlin-language-server", []),
                    ("lua-language-server", []),
                    ("jdtls", []),
                    ("typescript-language-server", ["--stdio"]),
                    ("pyright-langserver", ["--stdio"]),
                )
                if len(sys.argv)>1 and sys.argv[1] in ("workspace-diagnostics","workspace-symbols"):
                    symbols=sys.argv[1]=="workspace-symbols"
                    print("Isolated workspace symbols:" if symbols else "Isolated workspace diagnostics:", "at most four source snapshots; no project include paths or build flags.")
                    commands=dict(servers)
                    language_by_suffix={
                        ".c":("clangd","c"), ".cpp":("clangd","cpp"), ".cc":("clangd","cpp"), ".cxx":("clangd","cpp"), ".h":("clangd","cpp"), ".hpp":("clangd","cpp"),
                        ".py":("pyright-langserver","python"), ".pyi":("pyright-langserver","python"),
                        ".rs":("rust-analyzer","rust"), ".kt":("kotlin-language-server","kotlin"),
                        ".lua":("lua-language-server","lua"), ".java":("jdtls","java"),
                        ".go":("gopls","go"), ".ts":("typescript-language-server","typescript"), ".tsx":("typescript-language-server","typescriptreact"),
                        ".js":("typescript-language-server","javascript"), ".jsx":("typescript-language-server","javascriptreact")}
                    if len(sys.argv)>2 and sys.argv[2]=="buffer":
                        persistent=len(sys.argv)>3 and sys.argv[3]=="session"
                        if persistent:row=session_input()
                        else:
                            raw=sys.stdin.buffer.read(400001)
                            if len(raw)>400000:raise ValueError("Buffer input limit")
                            row=json.loads(raw)
                        suffix=row.get("suffix")
                        source=row.get("text")
                        if suffix not in language_by_suffix or not isinstance(source,str) or len(source.encode("utf-8"))>65536 or "\0" in source:
                            raise ValueError("Invalid source buffer")
                        tool,language=language_by_suffix[suffix]
                        query=row.get("query")
                        position=row.get("position")
                        if query is not None:
                            if not symbols or query not in ("hover","completion","definition") or not isinstance(position,dict):
                                raise ValueError("Invalid cursor query")
                            line,character=position.get("line"),position.get("character")
                            lines=source.split("\n")
                            if type(line) is not int or type(character) is not int or not 0<=line<len(lines) or not 0<=character<=len(lines[line].encode("utf-16-le"))//2:
                                raise ValueError("Invalid cursor position")
                        if persistent:
                            result=lsp_probe(tool,commands[tool],(suffix,source,language),persistent=True,project_file=row.get("projectFile"))
                            if result:session_emit(0,"closed",[result])
                        else:
                            print("Editor buffer: "+lsp_probe(tool,commands[tool],(suffix,source,language),symbols=symbols,query=query,position=position),flush=True)
                        sys.exit(0)
                    unavailable=set()
                    count = 0
                    scanned = 0
                    for directory, dirs, names, fd in os.fwalk(".", follow_symlinks=False):
                        dirs[:] = sorted(d for d in dirs if not d.startswith(".") and d not in ("node_modules","build","vendor","target","dist"))
                        scanned += len(dirs)+len(names)+1
                        if scanned>512:
                            break
                        for name in sorted(names):
                            suffix=pathlib.Path(name).suffix.lower()
                            if suffix not in language_by_suffix or name.startswith("."):
                                continue
                            tool, language=language_by_suffix[suffix]
                            if not shutil.which(tool):
                                if tool not in unavailable:
                                    print(tool+": Not installed",flush=True)
                                    unavailable.add(tool)
                                continue
                            try:
                                desc=os.open(name,os.O_RDONLY|os.O_NOFOLLOW|os.O_NONBLOCK,dir_fd=fd)
                                with os.fdopen(desc,"rb") as stream:
                                    info=os.fstat(stream.fileno())
                                    if not stat.S_ISREG(info.st_mode) or not 0<info.st_size<=65536:
                                        continue
                                    raw=stream.read(65537)
                                if len(raw)>65536 or b"\0" in raw:
                                    continue
                                source=raw.decode("utf-8")
                            except (OSError,UnicodeError):
                                continue
                            relative=os.path.join(directory,name).replace("\n"," ").replace("\r"," ")
                            print(relative[:200]+": "+lsp_probe(tool,commands[tool],(suffix,source,language),symbols=symbols),flush=True)
                            count+=1
                            if count>=4:break
                        if count>=4:break
                    if not count:print("No eligible UTF-8 source with installed language server found within scan limits.")
                    sys.exit(0)
                for tool, args in servers:
                    print(tool + " LSP: " + lsp_probe(tool, args), flush=True)

                def debugger_probe():
                    path = shutil.which("gdb")
                    if not path:
                        return "Not installed"
                    proc = None
                    try:
                        with tempfile.TemporaryDirectory(prefix="aksara-debug-") as work:
                            # MI startup only: no target, attach, executable, or project commands.
                            proc = subprocess.Popen([path, "--nx", "--quiet", "--interpreter=mi2"],
                                cwd=work, stdin=subprocess.PIPE, stdout=subprocess.PIPE, stderr=subprocess.DEVNULL)
                            proc.stdin.write(b"1-gdb-version\n2-gdb-exit\n")
                            proc.stdin.flush()
                            deadline = time.monotonic() + 4
                            buffer = b""
                            while time.monotonic() < deadline:
                                ready, _, _ = select.select([proc.stdout], [], [], max(0, deadline-time.monotonic()))
                                if not ready:
                                    break
                                data = os.read(proc.stdout.fileno(), 4096)
                                if not data:
                                    break
                                buffer += data
                                if len(buffer) > 65536:
                                    return "Unverified (output limit)"
                                if b"1^done" in [line.rstrip(b"\r") for line in buffer.split(b"\n")[:-1]]:
                                    return "MI version response verified"
                            return "Unverified (no MI response)"
                    except Exception:
                        return "Unverified (probe could not complete)"
                    finally:
                        if proc is not None:
                            try:
                                proc.kill()
                                proc.wait(timeout=1)
                            except Exception:
                                pass

                print("gdb MI: " + debugger_probe(), flush=True)
                print("Other LSP servers: presence only; debugger attach not verified.")
                print("Android ptrace restrictions may prevent debugging even with a debugger installed.")
            """.trimIndent(),kind,if(sourceSnapshot==null)"workspace" else "buffer")
            "debugger-source"->listOf("python3","-I","-c","""
                import json, os, pathlib, re, select, shutil, subprocess, sys, tempfile, time
                persistent=len(sys.argv)>1 and sys.argv[1]=="session"
                seq=0
                def session_emit(seq,state,rows):
                    print("@AKSARA_INSPECT:"+json.dumps({"seq":seq,"state":state,"rows":[str(x)[:4000] for x in rows[:24]]},ensure_ascii=True),flush=True)
                def session_input(limit=400000):
                    raw=sys.stdin.buffer.readline(limit+1)
                    if not raw:raise EOFError("Editor session closed")
                    if len(raw)>limit or not raw.endswith(b"\n"):raise ValueError("Editor request limit")
                    row=json.loads(raw)
                    if not isinstance(row,dict):raise ValueError("Invalid editor request")
                    return row
                def main():
                    global seq
                    if persistent:row=session_input()
                    else:
                        raw=sys.stdin.buffer.read(400001)
                        if len(raw)>400000:raise ValueError("Input limit")
                        row=json.loads(raw)
                    suffix=row.get("suffix")
                    source=row.get("text")
                    position=row.get("position")
                    if suffix not in (".c",".cpp",".cc",".cxx") or not isinstance(source,str) or not 0<len(source.encode("utf-8"))<=65536 or "\0" in source:
                        raise ValueError("Invalid source")
                    attach=row.get("query")=="attach"
                    if (row.get("query") not in ("breakpoint","attach")) or (attach and not persistent) or not isinstance(position,dict):
                        raise ValueError("Invalid breakpoint")
                    line=position.get("line")
                    if type(line) is not int or not 0<=line<len(source.split("\n")):
                        raise ValueError("Invalid breakpoint line")
                    gdb=shutil.which("gdb")
                    cc=shutil.which("cc" if suffix==".c" else "c++") or shutil.which("clang" if suffix==".c" else "clang++")
                    if not gdb or not cc:
                        if persistent:session_emit(0,"closed",["Debugger: Not installed (GDB and matching compiler required)"])
                        else:print("Debugger: Not installed (GDB and matching compiler required)")
                        return
                    with tempfile.TemporaryDirectory(prefix="aksara-debug-source-") as work:
                        env=dict(os.environ,HOME=work,XDG_CONFIG_HOME=work,XDG_CACHE_HOME=work,LC_ALL="C",LANG="C",DEBUGINFOD_URLS="")
                        for key in ("GDBHISTFILE","CPATH","C_INCLUDE_PATH","CPLUS_INCLUDE_PATH","LIBRARY_PATH","GCC_EXEC_PREFIX","COMPILER_PATH"):
                            env.pop(key,None)
                        file=pathlib.Path(work,"source"+suffix)
                        file.write_text(source,encoding="utf-8")
                        target=pathlib.Path(work,"target")
                        with tempfile.TemporaryFile() as log:
                            build=subprocess.run([cc,"-g","-O0",str(file),"-o",str(target)],cwd=work,env=env,stdin=subprocess.DEVNULL,stdout=log,stderr=subprocess.STDOUT,timeout=10)
                            if build.returncode!=0:
                                log.seek(0)
                                message=log.read(8192).decode("utf-8","replace")
                                if persistent:session_emit(0,"closed",["Debugger: Compile failed",message])
                                else:
                                    print("Debugger: Compile failed")
                                    print(message)
                                return
                        proc=subprocess.Popen([gdb,"--nx","--quiet","--interpreter=mi2","-iex","set auto-load off","-iex","set disable-randomization off"],cwd=work,env=env,stdin=subprocess.PIPE,stdout=subprocess.PIPE,stderr=subprocess.STDOUT)
                        pending=b""
                        total=0
                        deadline=time.monotonic()+16
                        token=0
                        attached=None
                        attached_identity=None
                        reported_pid=None
                        def read():
                            nonlocal pending,total
                            while b"\n" not in pending:
                                remaining=deadline-time.monotonic()
                                if remaining<=0 or not select.select([proc.stdout],[],[],remaining)[0]:
                                    raise TimeoutError("Debugger response timeout")
                                data=os.read(proc.stdout.fileno(),4096)
                                if not data:raise EOFError("Debugger exited")
                                total+=len(data)
                                if total>(524288 if persistent else 65536):raise ValueError("Debugger output limit")
                                pending+=data
                            result,pending=pending.split(b"\n",1)
                            return result.decode("utf-8","replace").rstrip("\r")
                        def command(text,expected="done",stop=False):
                            nonlocal token,reported_pid
                            token+=1
                            marker=str(token)+"^"
                            proc.stdin.write((str(token)+text+"\n").encode())
                            proc.stdin.flush()
                            accepted=False
                            stopped=None
                            while True:
                                response=read()
                                if response.startswith(marker):
                                    if not (response==marker+expected or response.startswith(marker+expected+",")):
                                        raise ValueError("Debugger rejected "+text.split(" ",1)[0]+": "+response[:500])
                                    accepted=True
                                    if not stop:return response
                                elif response.startswith("=thread-group-started,"):
                                    match=re.search(r'(?:^|,)pid="([0-9]+)"(?:,|$)',response)
                                    if match:reported_pid=int(match.group(1))
                                elif response.startswith("*stopped,"):
                                    stopped=response
                                if accepted and stopped is not None:return stopped
                        def identity(child):
                            # A live unreaped Popen child cannot be replaced by an unrelated PID.
                            # Check the Linux start token, parent and executable before and after attach.
                            if child.poll() is not None:raise ValueError("Owned target already exited")
                            root=pathlib.Path("/proc",str(child.pid))
                            stat=(root/"stat").read_text()
                            fields=stat[stat.rfind(")")+2:].split()
                            if len(fields)<20 or int(fields[1])!=os.getpid() or fields[0]=="Z":
                                raise ValueError("Owned target identity not verified")
                            exe=(root/"exe").resolve(strict=True)
                            if exe!=target.resolve(strict=True):raise ValueError("Owned executable identity mismatch")
                            return (child.pid,int(fields[19]),str(exe))
                        try:
                            command("-file-exec-and-symbols "+json.dumps(str(target)))
                            # Separate inferior I/O from the debugger protocol.
                            command("-inferior-tty-set /dev/null")
                            if attach:
                                attached=subprocess.Popen([str(target)],cwd=work,env=env,stdin=subprocess.DEVNULL,stdout=subprocess.DEVNULL,stderr=subprocess.DEVNULL)
                                attached_identity=identity(attached)
                                stop=command("-target-attach "+str(attached.pid),expected="done",stop=True)
                                if reported_pid!=attached.pid or identity(attached)!=attached_identity:
                                    raise ValueError("Attach process identity not verified")
                                if 'reason="' not in stop:raise ValueError("Attach stop evidence missing")
                                session_emit(0,"ready",["Owned process attached: "+str(attached.pid),"Stop: "+stop[:1800],"Locals: "+command("-stack-list-variables --simple-values")[:3000]])
                            else:
                                bp=command("-break-insert "+json.dumps(str(file)+":"+str(line+1)))
                                match=re.search(r'number="([0-9]+)"',bp)
                                if not match:raise ValueError("Missing breakpoint receipt")
                                resolved=re.search(r'line="([0-9]+)"',bp)
                                if not resolved or int(resolved.group(1))!=line+1:
                                    raise ValueError("Breakpoint relocated or line not verified; select an executable line")
                                stop=command("-exec-run",expected="running",stop=True)
                                if 'reason="breakpoint-hit"' not in stop or ('bkptno="'+match.group(1)+'"') not in stop:
                                    raise ValueError("Requested breakpoint not reached: "+stop[:500])
                                if 'line="'+str(line+1)+'"' not in stop:
                                    raise ValueError("Breakpoint stop line not verified")
                            if persistent:
                                if not attach:session_emit(0,"ready",["Breakpoint reached: "+stop[:1800],"Locals: "+command("-stack-list-variables --simple-values")[:3000]])
                                for expected in range(1,33):
                                    row=session_input(8192)
                                    seq=expected
                                    if type(row.get("seq")) is not int or row["seq"]!=seq:raise ValueError("Debugger request sequence")
                                    action=row.get("action")
                                    deadline=time.monotonic()+16
                                    if action=="close":
                                        session_emit(seq,"closed",["Debugger stopped; owned target cleanup requested"])
                                        return
                                    if attach and identity(attached)!=attached_identity:raise ValueError("Owned target identity changed")
                                    if action=="locals":rows=["Locals: "+command("-stack-list-variables --simple-values")[:3000]]
                                    elif action=="backtrace":rows=["Stack: "+command("-stack-list-frames 0 15")[:3500]]
                                    elif action=="breakpoint":
                                        number=row.get("line")
                                        if type(number) is not int or not 0<=number<len(source.split("\n")):raise ValueError("Invalid breakpoint line")
                                        reply=command("-break-insert "+json.dumps(str(file)+":"+str(number+1)))
                                        resolved=re.search(r'line="([0-9]+)"',reply)
                                        if not resolved or int(resolved.group(1))!=number+1:raise ValueError("Breakpoint relocated or unverified")
                                        rows=["Breakpoint: "+reply[:3000]]
                                    elif action in ("next","step","finish","continue"):
                                        stopped=command({"next":"-exec-next","step":"-exec-step","finish":"-exec-finish","continue":"-exec-continue"}[action],expected="running",stop=True)
                                        reason=re.search(r'reason="([^"]+)"',stopped)
                                        if not reason:raise ValueError("Missing debugger stop reason")
                                        if reason.group(1) in ("exited","exited-normally","exited-signalled"):
                                            session_emit(seq,"closed",["Target exit: "+stopped[:1800]])
                                            return
                                        rows=["Stop: "+stopped[:1800],"Locals: "+command("-stack-list-variables --simple-values")[:3000]]
                                    else:raise ValueError("Unsupported debugger action")
                                    session_emit(seq,"closed" if seq==32 else "ready",rows)
                                    if seq==32:return
                                return
                            print("Breakpoint reached: "+stop[:1800],flush=True)
                            print("Locals: "+command("-stack-list-variables --simple-values")[:3000],flush=True)
                            stepped=command("-exec-next",expected="running",stop=True)
                            print("Step: "+stepped[:1800],flush=True)
                            if 'reason="end-stepping-range"' not in stepped:
                                print("Debugger: Step stopped with a different reason; not verified",flush=True)
                                return
                            print("Locals after step: "+command("-stack-list-variables --simple-values")[:3000],flush=True)
                            print("Debugger: Breakpoint, locals and step verified; target will be terminated, not continued",flush=True)
                        finally:
                            if proc.poll() is None:
                                try:
                                    proc.stdin.write(b"999-gdb-exit\n");proc.stdin.flush()
                                    proc.wait(timeout=1)
                                except (OSError,subprocess.TimeoutExpired):
                                    proc.kill();proc.wait(timeout=1)
                            if attached is not None and attached.poll() is None:
                                attached.terminate()
                                try:attached.wait(timeout=2)
                                except subprocess.TimeoutExpired:
                                    attached.kill();attached.wait(timeout=2)
                try:
                    main()
                except (ValueError,OSError,EOFError,TimeoutError,subprocess.TimeoutExpired) as exc:
                    if persistent:session_emit(seq,"closed",["Debugger: Unverified ("+str(exc)[:800]+")"])
                    else:print("Debugger: Unverified ("+str(exc)[:800]+")")
            """.trimIndent())
            "debugger-target"->listOf("python3","-I","-c","""
                import os, re, shutil, subprocess, tempfile
                gdb=shutil.which("gdb")
                cc=shutil.which("cc") or shutil.which("clang")
                if not gdb or not cc:
                    print("Debugger target: Not installed (requires GDB and C compiler)")
                    raise SystemExit(0)
                try:
                    with tempfile.TemporaryDirectory(prefix="aksara-owned-debug-") as work:
                        env=dict(os.environ,HOME=work,XDG_CONFIG_HOME=work,XDG_CACHE_HOME=work,LC_ALL="C",LANG="C",DEBUGINFOD_URLS="")
                        source=os.path.join(work,"probe.c")
                        target=os.path.join(work,"probe")
                        with open(source,"w",encoding="ascii") as out:
                            out.write("int main(void) {\n    volatile int value=42;\n    return value==42 ? 0 : 1;\n}\n")
                        build=subprocess.run([cc,"-g","-O0",source,"-o",target],cwd=work,env=env,stdin=subprocess.DEVNULL,stdout=subprocess.DEVNULL,stderr=subprocess.DEVNULL,timeout=8)
                        if build.returncode!=0:
                            print("Debugger target: Unverified (fixture compile failed)")
                            raise SystemExit(0)
                        with tempfile.TemporaryFile() as log:
                            run=subprocess.run([gdb,"--nx","--quiet","--batch","-iex","set auto-load off","-ex","set disable-randomization off","-ex","file "+target,"-ex","break main","-ex","run","-ex","next","-ex","print value","-ex","continue"],cwd=work,env=env,stdin=subprocess.DEVNULL,stdout=log,stderr=subprocess.STDOUT,timeout=12)
                            log.seek(0)
                            output=log.read(65537)
                        verified=run.returncode==0 and len(output)<=65536 and re.search(rb"Breakpoint 1, main\b",output) and re.search(rb"\$1 = 42(?:\r?\n|$)",output) and re.search(rb"(?m)^3\s+return value==42",output) and re.search(rb"exited normally\]",output)
                        print("Debugger target: Breakpoint and expression verified; step and normal exit verified" if verified else "Debugger target: Unverified (launch, ptrace, step, value or exit evidence unavailable)")
                except (OSError,subprocess.TimeoutExpired):
                    print("Debugger target: Unverified (runtime or timeout)")
                print("Owned synthetic executable only; no attach to other processes or user binaries.")
            """.trimIndent())
            "skill-audit"->listOf("bash","/usr/local/bin/aksara-doctor","--skill-audit")
            "tools"->if(id=="hermes")listOf("bash",script,"headless",id,"tools","list") else listOf("bash",script,"headless",id,"tools","--summary")
            "provider"->if(id=="opencode")listOf("bash",script,"headless",id,"auth","list") else listOf("bash",script,"headless",id,"status")
            "compatibility"->if(id=="opencode")listOf("bash",script,"headless",id,"run","--help") else listOf("bash",script,"headless",id,"chat","--help")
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
                if(vault!=null){
                    val credential=vault.credential()
                    if(id=="opencode")credential.applyTo(environment())
                    else credential.applyHermes(environment(),vault.info.provider,vault.info.model)
                }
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
                "project-turn","project-shell"->900000
                "project-verify"->210000
                "skill-audit"->360000
                else->if(kind=="engineering")45000 else if(kind in setOf("workspace-diagnostics","workspace-symbols","debugger-source"))45000 else 30000
            }
            val outputLimit=if(kind=="project-turn")512*1024 else 128*1024
            var offset=0L
            while(running.isAlive){
                ensureActive()
                if(out.length()>outputLimit||SystemClock.elapsedRealtime()-start>timeout)error("Inspection timed out or output limit reached.")
                if(kind=="project-turn"&&out.length()>offset){
                    RandomAccessFile(out,"r").use{stream->
                        stream.seek(offset)
                        while(stream.filePointer<stream.length()){
                            val line=stream.readLine()?:break
                            val next=stream.filePointer
                            stream.seek(next-1)
                            if(stream.read()!='\n'.code)break
                            offset=next
                            val event=runCatching{JSONObject(line)}.getOrNull()?:continue
                            if(approvalJob!=null&&event.optString("job_id")==approvalJob){
                                parse(id,event.toString())?.let{approval->
                                    withContext(Dispatchers.Main){project?.approval?.invoke(approval)}
                                }
                            }
                            if(event.has("count"))withContext(Dispatchers.Main){
                                project?.progress?.invoke(event.getString("type"),event.getInt("count"))
                            }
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
                if(running.exitValue()!=0)return@withContext listOf("Project exit "+running.exitValue()+" · outcome unverified")
                return@withContext content.lineSequence().filter{it.isNotBlank()}.take(1024).toList()
            }
            if(running.exitValue()!=0&&kind=="skill-audit")listOf("Audit exit "+running.exitValue())+clean(content).lines().filter{it.isNotBlank()}.take(180)
            else if(running.exitValue()!=0)listOf("Inspector exit "+running.exitValue()+". Use official terminal for details.")
            else if(kind=="history"&&id=="opencode") {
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
