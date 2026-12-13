package my.aksara.nativeapp.feature.chat

import android.content.Context
import android.os.SystemClock
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import my.aksara.nativeapp.core.network.ChatEvent
import my.aksara.nativeapp.core.storage.Message
import my.aksara.nativeapp.core.storage.SavedConversationContext
import my.aksara.nativeapp.core.linux.AksaraLinuxRuntime
import my.aksara.nativeapp.core.linux.CortexAgentRuntime
import my.aksara.nativeapp.BuildConfig
import java.io.File
import java.util.Locale

/** Typed, process-local metadata only: no private file names, prompts, output or coordinates. */
internal object NativeRuntimeBus {
    // Owner-scoped UI stop callbacks; never persisted or used to execute new work.
    internal val cancellations=WorkspaceCancellationRegistry()
    data class Signal(val module:String,val status:String,val at:Long,val elapsedMs:Long=0,val startedAtElapsedMs:Long=0)
    data class Metric(val calls:Int=0,val success:Int=0,val lastMs:Long=0)
    data class Snapshot(val latest:Map<String,Signal> = emptyMap(),val metrics:Map<String,Metric> = emptyMap(),val recent:List<Signal> = emptyList())
    private const val MAX_MODULES=256
    private val mutable=MutableStateFlow(Snapshot())
    val state=mutable.asStateFlow()
    private val noticeMutable=MutableStateFlow<WorkspaceNotice?>(null)
    val notice=noticeMutable.asStateFlow()
    fun publishNotice(kind:WorkspaceNoticeKind){
        val now=SystemClock.elapsedRealtime()
        noticeMutable.update{previous->if(previous?.kind==kind&&previous.remaining(now)>0L)previous else WorkspaceNotice(kind,now+6_000L)}
    }
    fun expireNotice(expected:WorkspaceNotice,now:Long=SystemClock.elapsedRealtime()){
        noticeMutable.update{current->if(current==expected&&expected.remaining(now)==0L)null else current}
    }
    fun publish(module:String,status:String,elapsedMs:Long=0,count:Boolean=false){
        val nowElapsed=AksaraMonotonicClock.nowMillis()
        val nowWall=System.currentTimeMillis()
        mutable.update{old->
            val previous=old.latest[module]
            val signal=Signal(module,status,nowWall,elapsedMs.coerceAtLeast(0),
                if(isActiveStatus(status)||module=="voice.live"&&status=="paused") previous?.takeIf{isActiveStatus(it.status)||module=="voice.live"&&it.status=="paused"}?.startedAtElapsedMs?.takeIf{it>0}?:nowElapsed else 0)
            val metric=old.metrics[module]?:Metric()
            // Dynamic task/step IDs must not grow process-lifetime maps without bound.
            val latest=(old.latest-module)+(module to signal)
            val bounded=latest.entries.toList().takeLast(MAX_MODULES).associate{it.key to it.value}
            val metrics=if(count)old.metrics+(module to metric.copy(calls=metric.calls+1,success=metric.success+if(status=="ok")1 else 0,lastMs=signal.elapsedMs))else old.metrics
            old.copy(latest=bounded,recent=(old.recent+signal).takeLast(64),
                metrics=metrics.filterKeys{it in bounded})
        }
    }
    private fun isActiveStatus(status:String)=status.lowercase(Locale.ROOT) in setOf(
        "running","active","queued","starting","connecting","reconnecting","listening","thinking","speaking",
        "recording","capturing","processing","installing","downloading","waiting-network","authorizing","verifying",
        "generating","synthesizing","playing","finalizing","saving","checking","cancelling"
    )
    /** Shared metadata only: agents retain independent lifecycle and credentials. */
    fun publishAgentState(agent:String,status:String,elapsedMs:Long=0){
        if(agent !in setOf("opencode","hermes"))return
        val normalized=when(status){
            "Idle"->"idle";"Installing"->"installing";"Running"->"running";"Cancelling"->"cancelling"
            "Completed","Verified","Completed Before Stop"->"ok"
            "Partial / Unverified"->"partial";"Interrupted"->"interrupted";"Cancelled"->"cancelled"
            "Failed","Failed Before Stop"->"failed";"Outcome Unknown"->"unknown";else->"unverified"
        }
        publish("cortex.agent."+agent,normalized,elapsedMs,count=normalized in setOf("ok","partial","failed","cancelled","unknown"))
    }
    fun publishHeadlessState(agent:String,status:String,elapsedMs:Long=0){
        if(agent !in setOf("opencode","hermes","python")||status !in setOf("running","ok","failed","cancelled","partial","unknown"))return
        publish("execution.headless."+agent,status,elapsedMs,count=status!="running")
    }
    fun agentReport():String = listOf("opencode","hermes","python").joinToString("\n"){id->
        val interactive=state.value.latest["cortex.agent."+id]
        val headless=state.value.latest["execution.headless."+id]
        fun format(signal:Signal?)=(signal?.status?:"not observed")+(signal?.let{" · "+it.elapsedMs+" ms"}?:"")
        id+" · Code: "+format(interactive)+" · Main Chat: "+format(headless)
    }
    fun clearSkillMetrics(){mutable.update{old->old.copy(latest=old.latest.filterKeys{!it.startsWith("skill.v9.")},metrics=old.metrics.filterKeys{!it.startsWith("skill.v9.")},recent=old.recent.filterNot{it.module.startsWith("skill.v9.")})}}
    fun reset(){mutable.value=Snapshot();noticeMutable.value=null}
}

/** Monotonic process clock shared by runtime owners and their UI elapsed labels. */
internal object AksaraMonotonicClock {
    fun nowMillis()=System.nanoTime()/1_000_000L
}

internal object NativeRuntimePlanner {
    data class Plan(val requests:List<NativeToolRouter.Request>,val readiness:Boolean=false,val sequential:Boolean=false)
    private fun norm(q:String)=my.aksara.nativeapp.core.network.NativeCognitivePlan.normalizeIntent(q).lowercase(Locale.ROOT).trimEnd('?','!','.')
    private val blocked=Regex("\\b(padam|hapus|ubah|overwrite|install|pasang|jalankan skrip|sudo|root|hack|serang|puisi|caption|cerita|terjemah)\\b")
    private val follow=Regex("^(?:semak(?:kan)?|check|cek|refresh|segar semula|ulang semakan|cuba lagi)(?: (?:lagi|semula|sekali lagi|balik|yang tadi|tu|itu))?$")
    // Check explicit refusal before image, package, compound or heuristic matching.
    // Do not treat "mampu tak nak compile" or "jangan terlalu ringkas" as denial.
    private val deniedExecution=Regex("""\b(?:jangan|tak nak|tak mahu|tidak mahu|do not|don't|never|tanpa|without)\s+(?:(?:kau|anda|tolong|please|buat|perlu)\s+)*(?:semak|semakkan|periksa|check|inspect|lihat|tunjukkan|senarai(?:kan)?|list|uji|test|jalankan|execute|jana|hasilkan|generate|lukis(?:kan)?|draw|akses|access|cari|search)\b""",RegexOption.IGNORE_CASE)
    fun plan(question:String,previous:List<Message> = emptyList()):Plan?{
        if(deniedExecution.containsMatchIn(my.aksara.nativeapp.core.network.NativeCognitivePlan.normalizeIntent(question)))return null
        StudioIntent.prompt(question)?.let{return Plan(listOf(NativeToolRouter.Request(NativeToolRouter.Tool.STUDIO_GENERATE,it)))}
        if(StudioIntent.explicitRepeat(question)){
            val last=previous.lastOrNull()
            val prior=previous.getOrNull(previous.size-2)
            if(last?.role=="assistant" && !last.incomplete && last.studioImageId!=null && last.toolsUsed.contains("studio.generate") && prior?.role=="user"){
                StudioIntent.prompt(prior.text)?.let{return Plan(listOf(NativeToolRouter.Request(NativeToolRouter.Tool.STUDIO_GENERATE,it)))}
            }
            return null
        }
        val q=norm(question)
        // Explicit compound observations stay local and do not send one tool's output to another.
        if(q.length<=500 && !q.contains('\n') && !blocked.containsMatchIn(q)){
            val clauses=question.split(';').map{it.trim()}
            if(clauses.size in 2..4 && clauses.none{it.isBlank()}){
                val requests=clauses.mapNotNull{NativeToolRouter.explicit(LiveExecutionIntent.nativeQuestion(it))}
                val local=setOf(NativeToolRouter.Tool.MONITOR,NativeToolRouter.Tool.LINUX,NativeToolRouter.Tool.EXPLORER,NativeToolRouter.Tool.STUDIO,NativeToolRouter.Tool.REGISTRY)
                if(requests.size==clauses.size&&requests.all{it.tool in local}&&requests.map{it.tool}.distinct().size==requests.size)
                    return Plan(requests,sequential=true)
                return null
            }
        }
        NativeToolRouter.explicit(question)?.let{return Plan(listOf(it))}
        if(q.length>500||q.contains('\n'))return null
        if(follow.matches(q)){
            val prior=previous.asReversed().filter{it.role=="user"}.take(5).firstOrNull{!follow.matches(norm(it.text))}?:return null
            val p=plan(LiveExecutionIntent.nativeQuestion(prior.text))?:return null
            if(p.requests.any{it.tool in setOf(NativeToolRouter.Tool.RESEARCH,NativeToolRouter.Tool.STUDIO_GENERATE,NativeToolRouter.Tool.LINUX_PROBE)})return null
            return p.copy(requests=p.requests.map{it.copy(refresh=true)})
        }
        // Joint package questions need one inventory observation, not guessed model answers.
        val packageNames=Regex("\\b(gcc|python3?|clang|ffmpeg|tmux|rustc|nodejs|git)\\b").findAll(q).map{it.value}.distinct().toList()
        if(packageNames.size in 2..4 && Regex("\\b(dipasang|terpasang|versi|ada|semak)\\b").containsMatchIn(q)&&!blocked.containsMatchIn(q))
            return Plan(listOf(NativeToolRouter.Request(NativeToolRouter.Tool.LINUX,packageNames.joinToString(","),true)))
        if(blocked.containsMatchIn(q))return null
        if(Regex("\\b(compile|kompilasi|kompil|compiler)\\b").containsMatchIn(q)&&Regex("\\b(mampu|boleh|cukup|laju|sesuai|kuat|ready)\\b").containsMatchIn(q))
            return Plan(listOf(NativeToolRouter.Request(NativeToolRouter.Tool.MONITOR),NativeToolRouter.Request(NativeToolRouter.Tool.LINUX)),true)
        val pieces=q.split(Regex("\\s+(?:dan|serta|and)\\s+|\\s*;\\s*"))
        if(pieces.size in 2..4){
            val requests=pieces.mapNotNull{piece->NativeToolRouter.explicit(LiveExecutionIntent.nativeQuestion(piece))?:semantic(piece)}
            if(requests.size==pieces.size&&requests.none{it.tool in setOf(NativeToolRouter.Tool.RESEARCH,NativeToolRouter.Tool.STUDIO_GENERATE,NativeToolRouter.Tool.LINUX_PROBE,NativeToolRouter.Tool.PROVIDER_HEALTH)})
                return Plan(requests.distinct())
        }
        return semantic(q)?.let{Plan(listOf(it))}
    }
    /** Explicit /agent can reuse the existing evidence-backed read-only native plan.
     * Artifact creation, external execution and status/control commands stay in AutonomousCore. */
    fun autonomousObservation(question:String):Plan? {
        if(!AutonomousCore.isRequest(question)||AutonomousCore.isStatus(question))return null
        val objective=question.trim().substringAfter(' ').trim()
        if(objective.isBlank()||objective.length>500||objective.contains(':')&&Regex("""^[a-z]+\s*:""",RegexOption.IGNORE_CASE).containsMatchIn(objective))return null
        val research=Regex("""^(?:(?:buat|jalankan|mulakan)\s+)?(?:kajian mendalam|deep research)\b""",RegexOption.IGNORE_CASE).containsMatchIn(objective)
        if(!research&&!Regex("""^(?:semak(?:kan)?|cek|check|status|lihat|berapa|apa|tunjuk(?:kan)?|senarai(?:kan)?|refresh|cuaca|ramalan|waktu solat|harga|diagnostik)\b""",RegexOption.IGNORE_CASE).containsMatchIn(objective))return null
        if(Regex("""\b(?:hasilkan|simpan|export|eksport|jana|buat(?:kan)?|cipta(?:kan)?|bina|tulis(?:kan)?)\s+(?:fail|pdf|docx|xlsx|pptx|csv|json|laporan|video|imej|gambar)\b""",RegexOption.IGNORE_CASE).containsMatchIn(objective))return null
        val candidate=plan(LiveExecutionIntent.nativeQuestion(objective))?:return null
        val allowed=setOf(NativeToolRouter.Tool.MONITOR,NativeToolRouter.Tool.LINUX,NativeToolRouter.Tool.REGISTRY,NativeToolRouter.Tool.EXPLORER,NativeToolRouter.Tool.STUDIO,NativeToolRouter.Tool.CRYPTO,NativeToolRouter.Tool.PROVIDER_HEALTH,NativeToolRouter.Tool.WEATHER,NativeToolRouter.Tool.FORECAST,NativeToolRouter.Tool.PRAYER,NativeToolRouter.Tool.COMMIT)
        if(research)return candidate.takeIf{it.requests.singleOrNull()?.tool==NativeToolRouter.Tool.RESEARCH}
        return candidate.takeIf{it.requests.isNotEmpty()&&it.requests.size<=4&&it.requests.all{r->r.tool in allowed}}
    }
    fun retrySafe(tool:NativeToolRouter.Tool):Boolean=tool in setOf(NativeToolRouter.Tool.MONITOR,NativeToolRouter.Tool.LINUX,NativeToolRouter.Tool.REGISTRY)
    // Explicit local agent request: only typed read-only observations, never arbitrary commands.
    fun agentPlan(question:String):Plan?{
        if(!question.trim().startsWith("/agent native:",ignoreCase=true))return null
        val objective=question.trim().substringAfter(':').trim()
        if(objective.isBlank()||objective.length>500)return null
        val p=plan(objective)?:return null
        val allowed=setOf(NativeToolRouter.Tool.MONITOR,NativeToolRouter.Tool.LINUX,NativeToolRouter.Tool.REGISTRY)
        return p.takeIf{it.requests.isNotEmpty()&&it.requests.size<=4&&it.requests.all{r->r.tool in allowed}}
    }
    private fun semantic(q:String):NativeToolRouter.Request?{
        val ask=Regex("\\b(mac(am mana|amana)|bagaimana|keadaan|status|semak|berapa|tinggal|sekarang|terkini|hari ni|hari ini|check|ada)\\b").containsMatchIn(q)
        if(!ask||Regex("\\b(kenapa|mengapa|sejarah|ramalan harga|beli|jual|pelaburan|tutorial|skrip)\\b").containsMatchIn(q))return null
        if(Regex("\\b(market|pasaran kripto|crypto|kripto|bitcoin|btc|eth|solana)\\b").containsMatchIn(q)){
            val symbols=buildList{if(Regex("\\b(bitcoin|btc)\\b").containsMatchIn(q))add("BTC");if(Regex("\\b(eth|ethereum)\\b").containsMatchIn(q))add("ETH");if(Regex("\\b(sol|solana)\\b").containsMatchIn(q))add("SOL")}
            return NativeToolRouter.Request(NativeToolRouter.Tool.CRYPTO,symbols.ifEmpty{listOf("BTC","ETH","SOL")}.joinToString(","),true)
        }
        if(Regex("\\b(ram|bateri|storage|storan|thermal|memori peranti)\\b").containsMatchIn(q)&&Regex("\\b(aku|telefon|peranti|sekarang|tinggal)\\b").containsMatchIn(q))
            return NativeToolRouter.Request(NativeToolRouter.Tool.MONITOR)
        if(Regex("\\b(gcc|python3?|clang|ffmpeg|tmux|rustc)\\b").containsMatchIn(q)&&Regex("\\b(linux|kali|alpine|aksara|aku|sekarang)\\b").containsMatchIn(q)){
            val pkg=Regex("\\b(gcc|python3?|clang|ffmpeg|tmux|rustc)\\b").find(q)!!.value
            return NativeToolRouter.Request(NativeToolRouter.Tool.LINUX,pkg)
        }
        return null
    }
    /** Adapt only scheduling; past success cannot create permissions or change factual results. */
    fun adapt(plan:Plan,s:SavedConversationContext):Plan{
        if(!s.memoryEnabled||plan.requests.size<2)return plan
        val recent=s.learning.events.takeLast(24).filter{it.startsWith("native-tool: ")}
        val relevant=recent.filter{event->plan.requests.any{event.substringBefore(" · ").split("+").any{id->id.removePrefix("native-tool: ")==it.tool.id}}}
        val unstable=relevant.takeLast(6).count{it.contains("native_unavailable")||it.contains("native_partial")||it.contains("native_stale")}
        return plan.copy(sequential=plan.sequential||unstable>=2)
    }
    fun learn(s:SavedConversationContext,requests:List<NativeToolRouter.Request>,result:ChatEvent.Done,elapsed:Long):SavedConversationContext{
        if(!s.memoryEnabled)return s
        val event="native-tool: "+requests.joinToString("+"){it.tool.id}+" · "+result.researchStatus+" · "+elapsed.coerceIn(0,180000)+"ms"
        return s.copy(learning=s.learning.copy(events=(s.learning.events+event).takeLast(60)))
    }
}

/** Explicit, bounded diagnostics: no shell interpolation, no terminal session takeover. */
internal object NativeLinuxProbe {
    private val commands=mapOf("gcc" to listOf("/usr/bin/gcc","--version"),"python" to listOf("/usr/bin/python3","--version"),
        "python3" to listOf("/usr/bin/python3","--version"),"clang" to listOf("/usr/bin/clang","--version"),
        "ffmpeg" to listOf("/usr/bin/ffmpeg","-version"),"tmux" to listOf("/usr/bin/tmux","-V"))
    fun supported(name:String)=name in commands
    suspend fun run(context:Context,name:String):String=withContext(Dispatchers.IO){
        val cortex=BuildConfig.CORTEX_PREVIEW
        require(if(cortex)CortexAgentRuntime.installed(context)else AksaraLinuxRuntime.installed(context)){
            "Runtime Linux aktif belum dipasang/disahkan"
        }
        require(NativeResourceGovernor.allowExtraWork(context)){"Sumber peranti tidak mengizinkan diagnostik"}
        val command=requireNotNull(commands[name])
        val root=if(cortex)CortexAgentRuntime.root(context)else AksaraLinuxRuntime.rootfs(context)
        val guest=File(root,command.first().removePrefix("/"))
        require(guest.exists()||java.nio.file.Files.isSymbolicLink(guest.toPath())){"Binari tidak ditemui"}
        val output=File.createTempFile("native-probe-",".txt",context.cacheDir)
        var process:Process?=null
        val started=SystemClock.elapsedRealtime()
        try {
            val builder=if(cortex)CortexAgentRuntime.builder(context,CortexAgentRuntime.home(context),command)
                else ProcessBuilder(listOf(AksaraLinuxRuntime.proot(context).absolutePath,"-0","--kill-on-exit","-r",root.absolutePath,"-w","/")+command).apply{
                    environment().apply{clear();put("PATH","/usr/bin:/bin");put("HOME","/root");put("LANG","C");put("PROOT_LOADER",AksaraLinuxRuntime.loader(context).absolutePath);put("PROOT_TMP_DIR",context.cacheDir.absolutePath);put("PROOT_NO_SECCOMP","1")}
                }
            process=builder.redirectErrorStream(true).redirectOutput(output).start()
            val p=checkNotNull(process)
            p.outputStream.close()
            while(p.isAlive&&SystemClock.elapsedRealtime()-started<8000&&output.length()<65536){delay(50)}
            if(p.isAlive||output.length()>65536){if(p.isAlive)p.destroyForcibly();error("Diagnostik melebihi had masa atau output")}
            val result=output.inputStream().use{val b=ByteArray(8192);val n=it.read(b);if(n<=0)"" else String(b,0,n,Charsets.UTF_8)}
            "Exit code: "+p.exitValue()+" · "+(SystemClock.elapsedRealtime()-started)+" ms\nstdout/stderr gabungan:\n"+result
        }finally{process?.destroyForcibly();output.delete()}
    }
}
