package my.aksara.nativeapp.feature.chat

import android.content.Context
import kotlinx.coroutines.*
import my.aksara.nativeapp.core.linux.AksaraLinuxRuntime
import my.aksara.nativeapp.core.linux.CortexAgentRuntime
import my.aksara.nativeapp.BuildConfig
import my.aksara.nativeapp.core.network.AdaptiveCredentialProviders
import my.aksara.nativeapp.core.network.BackendRoutes
import my.aksara.nativeapp.core.network.ChatApi
import org.json.JSONObject
import java.io.File
import java.nio.file.Files

/** Runtime capability metadata, not an authority to execute arbitrary commands. */
internal object AutonomousRuntimeCatalog {
    data class Skill(val id:String,val label:String,val paths:List<String>,val packages:List<String>)
    val skills=listOf(
        Skill("python","Python scientific / automation",listOf("usr/bin/python3","usr/local/bin/python3"),listOf("python3")),
        Skill("numpy","Numerical computing",listOf("usr/lib/python3/dist-packages/numpy"),listOf("python3-numpy")),
        Skill("matplotlib","Scientific graphs",listOf("usr/lib/python3/dist-packages/matplotlib"),listOf("python3-matplotlib")),
        Skill("pandas","Tabular data",listOf("usr/lib/python3/dist-packages/pandas"),listOf("python3-pandas")),
        Skill("scipy","Scientific computing",listOf("usr/lib/python3/dist-packages/scipy"),listOf("python3-scipy")),
        Skill("node","Web development",listOf("usr/bin/node","usr/local/bin/node"),listOf("nodejs","npm")),
        Skill("ffmpeg","Media processing",listOf("usr/bin/ffmpeg"),listOf("ffmpeg")),
        Skill("imagemagick","Image conversion",listOf("usr/bin/magick","usr/bin/convert"),listOf("imagemagick")),
        Skill("blender","3D rendering",listOf("usr/bin/blender"),listOf("blender")),
        Skill("libreoffice","Office conversion",listOf("usr/bin/libreoffice"),listOf("libreoffice-core","libreoffice-writer","libreoffice-calc","libreoffice-impress")),
        Skill("git","Version control",listOf("usr/bin/git"),listOf("git")),
        Skill("gcc","Native compilation",listOf("usr/bin/gcc"),listOf("build-essential")),
        Skill("sqlite","Local database",listOf("usr/bin/sqlite3"),listOf("sqlite3")),
        Skill("hermes","Hermes Agent",listOf("root/.local/bin/hermes","usr/local/bin/hermes"),emptyList()),
        Skill("opencode","OpenCode Agent",listOf("usr/local/bin/opencode"),emptyList())
    )
    fun available(context:Context,skill:Skill):Boolean {
        if(!(if(BuildConfig.CORTEX_PREVIEW) CortexAgentRuntime.installed(context) else AksaraLinuxRuntime.installed(context)))return false
        val root=if(BuildConfig.CORTEX_PREVIEW) CortexAgentRuntime.root(context) else AksaraLinuxRuntime.rootfs(context)
        if(BuildConfig.CORTEX_PREVIEW && skill.id in setOf("hermes","opencode")) return CortexAgentRuntime.detected(context,skill.id)
        return skill.paths.any{File(root,it).exists()}
    }
    fun inventory(context:Context):String = skills.joinToString("\n"){s->
        s.id+" · "+s.label+" · "+if(available(context,s))"detected (not execution-tested)" else "not detected"
    }
    fun missing(context:Context):List<Skill> = skills.filterNot{available(context,it)}
    fun packages(ids:String):List<String>{
        val selected=ids.trim().lowercase().split(Regex("[,\\s]+")).filter{it.isNotBlank()}.distinct()
        require(selected.isNotEmpty()&&selected.size<=skills.size)
        return selected.flatMap{id->requireNotNull(skills.firstOrNull{it.id==id&&it.packages.isNotEmpty()}){"Setup tidak mengenali skill: "+id}.packages}.distinct()
    }
    fun metrics():String {
        val rows=NativeRuntimeBus.state.value.metrics.filterKeys{it.startsWith("autonomous.operation.")||it.startsWith("autonomous.provider.")}
        return if(rows.isEmpty())"Belum ada metrik runtime dalam proses ini." else rows.entries.sortedBy{it.key}.joinToString("\n"){(id,m)->"$id · ${m.success}/${m.calls} berjaya · ${m.lastMs} ms terakhir"}
    }
    // Direct inference must not be cut off by old gateway-oriented planner wrappers.
    // Parent task cancellation and the actual provider transport remain authoritative.
    fun inferenceWait(api:ChatApi,legacyMs:Long):Long =
        if(api.usesPersonalInference())my.aksara.nativeapp.core.network.ChatTransportBudget.DIRECT_COLLECTION_TIMEOUT_MS else legacyMs
    suspend fun query(api:ChatApi,question:String,synthesis:Boolean=false,publicEvidence:Boolean=false):my.aksara.nativeapp.core.network.ChatEvent.Done{
        val started=android.os.SystemClock.elapsedRealtime()
        val metric=if(api.usesPersonalInference()&&!publicEvidence)"autonomous.provider.personal" else "autonomous.provider.gateway"
        try{
            val result=DeepResearchEngine.query(api,question,synthesis,publicEvidence)
            require(result.reply.isNotBlank()){"Gateway tidak mengembalikan kandungan."}
            NativeRuntimeBus.publish(metric,"ok",android.os.SystemClock.elapsedRealtime()-started,true)
            if(result.provider in ProviderConnectionStatus.expected)NativeRuntimeBus.publish("autonomous.provider.route."+result.provider,"ok",android.os.SystemClock.elapsedRealtime()-started,true)
            return result
        }catch(e:TimeoutCancellationException){NativeRuntimeBus.publish(metric,"timeout",android.os.SystemClock.elapsedRealtime()-started,true);throw e}
        catch(e:CancellationException){throw e}
        catch(e:Exception){NativeRuntimeBus.publish(metric,"unavailable",android.os.SystemClock.elapsedRealtime()-started,true);throw e}
    }
    /** Read-only preflight: require only dependencies actually used by the task.
     * Remote provider benchmarks do not execute a local Linux agent. */
    fun setupWarning(task:AutonomousCore.Task,linux:Boolean,hermes:Boolean,opencode:Boolean,python:Boolean,ffmpeg:Boolean):String? {
        if(task.personalMedia!=null)return null // Cloud media does not require a Linux/FFmpeg installation.
        val needs=when(task.agent){
            AutonomousCore.Agent.PROJECT_TEAM->!linux||!hermes||!opencode
            AutonomousCore.Agent.HERMES->!linux||!hermes
            AutonomousCore.Agent.OPENCODE->!linux||!opencode
            AutonomousCore.Agent.AGENTIC_AUTO,AutonomousCore.Agent.MEDIA_AGENT,AutonomousCore.Agent.PROJECT_AGENT->!linux||(!hermes&&!opencode)
            AutonomousCore.Agent.PYTHON->!linux||!python
            AutonomousCore.Agent.SETUP->!linux
            else->false
        }
        val nativeVideo=task.kind==AutonomousCore.Kind.VIDEO&&task.agent!=AutonomousCore.Agent.MEDIA_AGENT
        if(!needs&&(!nativeVideo||(linux&&ffmpeg)))return null
        return buildString{
            append("Setup diperlukan sebelum tugasan ini boleh dimulakan. Tiada operasi execution dimulakan.\n\n")
            if(!linux)append("1. Buka Aksara Linux dan taip setuju untuk memasang distro.\n")
            when(task.agent){
                AutonomousCore.Agent.PROJECT_TEAM->{
                    if(!hermes)append("• Buka Cortex → Hermes Agent → Launch, pasang Hermes Agent dan konfigurasi provider.\n")
                    if(!opencode)append("• Buka Cortex → OpenCode → Launch, pasang OpenCode dan konfigurasi provider.\n")
                }
                AutonomousCore.Agent.HERMES->if(!hermes)append("• Cortex → Hermes Agent → Launch; pasang dan konfigurasi provider.\n")
                AutonomousCore.Agent.OPENCODE->if(!opencode)append("• Cortex → OpenCode → Launch; pasang dan konfigurasi provider.\n")
                AutonomousCore.Agent.AGENTIC_AUTO,AutonomousCore.Agent.MEDIA_AGENT,AutonomousCore.Agent.PROJECT_AGENT->if(!hermes&&!opencode)append("• Cortex → OpenCode → Launch atau Launch Hermes; pasang sekurang-kurangnya satu dan konfigurasi provider.\n")
                AutonomousCore.Agent.PYTHON->if(!python)append("• Pasang Python dalam Linux menggunakan skill setup.\n")
                else->Unit
            }
            if(nativeVideo&&!ffmpeg)append("• Pasang FFmpeg dalam Linux menggunakan skill setup.\n")
            append("\nSemak Runtime Readiness dan cuba semula selepas setup. Pengesanan binari bukan bukti konfigurasi provider berjaya.")
        }
    }
    fun setupWarning(context:Context,task:AutonomousCore.Task):String? {
        if(task.agent==AutonomousCore.Agent.LOCAL&&NativeExecutionIntent.matches(task.objective))return null
        val linux=(if(BuildConfig.CORTEX_PREVIEW) CortexAgentRuntime.installed(context) else AksaraLinuxRuntime.installed(context))
        fun detected(id:String)=linux&&skills.firstOrNull{it.id==id}?.let{available(context,it)}==true
        return setupWarning(task,linux,detected("hermes"),detected("opencode"),detected("python"),detected("ffmpeg"))
    }
    data class BenchmarkReport(val text:String,val completed:Int,val partial:Int,val unavailable:Int){
        val successful:Boolean get()=completed>0
        val status:String get()=when{
            completed==0&&partial==0->"Tidak tersedia"
            partial>0||unavailable>0->"Hasil separa"
            else->"Selesai"
        }
    }
    suspend fun benchmark(api:ChatApi,emit:(String,String)->Unit):String = benchmarkReport(api,emit).text
    /** Providers the gateway serves and can report on; the rest are contacted by this device. */
    private val gatewayProviders=ProviderConnectionStatus.expected.filter{it in AdaptiveCredentialProviders.chatIds}
    suspend fun benchmarkReport(api:ChatApi,emit:(String,String)->Unit):BenchmarkReport {
        emit("autonomous.provider.probe","running")
        val start=android.os.SystemClock.elapsedRealtime()
        val health=withTimeout(45_000){api.post(BackendRoutes.CHAT,JSONObject().put("providerStatus",true).put("probe",true))}
        val snapshot=ProviderHealthParser.parse(health)
        val rows=snapshot.providers.associateBy{it.id}
        val report=buildString{
            append("Provider probe · ").append(android.os.SystemClock.elapsedRealtime()-start).append(" ms gateway round trip\n")
            for(id in gatewayProviders){
                val row=rows[id]
                if(row==null){append(id).append(" · unreported\n");continue}
                append(id).append(" · ").append(row.status)
                row.http?.let{append(" · HTTP ").append(it)}
                row.latencyMs?.let{ms->
                    append(" · ").append(ms).append(" ms")
                    NativeRuntimeBus.publish("autonomous.provider.probe."+id,if(row.status=="online"&&row.http==200)"ok" else "unavailable",ms,true)
                }
                val features=snapshot.potential.firstOrNull{it.id==id}?.features.orEmpty()
                if(features.isEmpty())append(" · capabilities unreported")
                else for(f in features){
                    append("\n  ").append(f.id).append(": ").append(when{
                        !f.supported->"unsupported"
                        !f.configured->"not configured"
                        f.verified->"gateway reports verified"
                        else->"configured, unverified"
                    })
                }
                append("\n")
            }
            append("Penyedia awam (IP Based/Anonymous) disemak terus oleh peranti melalui Refresh dalam Aksara Free Fallback, bukan oleh gateway.\n")
            append("Probe ialah readiness/latency, bukan benchmark kualiti setiap model.")
        }
        emit("autonomous.provider.probe","returned")
        val measured=mutableListOf<String>()
        var completed=0; var partial=0; var unavailable=0
        for(id in gatewayProviders){
            currentCoroutineContext().ensureActive()
            val row=rows[id]?:continue
            if(row.status in setOf("off","offline","unconfigured","misconfigured","auth error","rate limited","cooldown","unavailable","timeout")||(row.retryAfterSeconds?:0)>0){unavailable++;measured+=id+" · "+row.status+" · benchmark skipped";continue}
            val key="autonomous.provider.benchmark."+id
            emit(key,"running")
            val started=android.os.SystemClock.elapsedRealtime()
            val result=try{withTimeout(30_000){api.post(BackendRoutes.CHAT,JSONObject().put("nativeBenchmark",true).put("benchmarkProvider",id))}}
                catch(e:TimeoutCancellationException){null}catch(e:CancellationException){throw e}catch(_:Exception){null}
            val ms=android.os.SystemClock.elapsedRealtime()-started
            val valid=result?.optString("provider")==id&&result.optString("model").isNotBlank()&&result.optInt("total",-1) in 1..10000&&result.optInt("passed",-1) in 0..result.optInt("total",-1)
            if(valid){val passed=result!!.optInt("passed");val total=result.optInt("total");val complete=result.optBoolean("completed")&&total>0&&passed==total
                if(complete)completed++ else partial++
                measured+=id+" · "+result.optString("model")+" · "+passed+"/"+total+" · "+ms+" ms"+if(complete)"" else " · partial"
                NativeRuntimeBus.publish(key,if(complete&&passed==total)"ok" else "partial",ms,true);emit(key,if(complete)"returned" else "partial")
            }else{unavailable++;measured+=id+" · benchmark tidak tersedia atau gateway belum dikemas kini";NativeRuntimeBus.publish(key,"unavailable",ms,true);emit(key,"unavailable")}
        }
        val missing=gatewayProviders.filter{it !in rows}
        unavailable+=missing.size
        missing.forEach{measured+=it+" · tidak dilaporkan oleh gateway"}
        return BenchmarkReport(report+"\n\nExact-contract benchmark (bukan skor IQ):\n"+measured.joinToString("\n"),completed,partial,unavailable)
    }
    suspend fun setup(context:Context,requested:String,emit:(String,String)->Unit):String=withContext(Dispatchers.IO){
        val packages=packages(requested)
        require((if(BuildConfig.CORTEX_PREVIEW) CortexAgentRuntime.installed(context) else AksaraLinuxRuntime.installed(context))){"Linux belum dipasang."}
        require(NativeResourceGovernor.allowExtraWork(context)){"Sumber peranti tidak mencukupi."}
        val root=if(BuildConfig.CORTEX_PREVIEW) CortexAgentRuntime.root(context) else AksaraLinuxRuntime.rootfs(context)
        val l2s=File(root,".l2s")
        if(!BuildConfig.CORTEX_PREVIEW){require(!Files.isSymbolicLink(l2s.toPath())&&(l2s.isDirectory||l2s.mkdirs()));android.system.Os.chmod(l2s.absolutePath,0x1c0)}
        val log=File.createTempFile("autonomous-setup-",".log",context.cacheDir)
        var process:Process?=null
        suspend fun apt(args:List<String>){
            val prefix=if(BuildConfig.CORTEX_PREVIEW) emptyList() else listOf(AksaraLinuxRuntime.proot(context).absolutePath,"-0","--kill-on-exit","--link2symlink","-r",root.absolutePath,"-b","/dev","-b","/proc","-b","/sys","-w","/root","/usr/bin/apt-get")
            val builder=(if(BuildConfig.CORTEX_PREVIEW) CortexAgentRuntime.builder(context,CortexAgentRuntime.home(context),listOf("sudo","apt-get")+args) else ProcessBuilder(prefix+args)).redirectErrorStream(true).redirectOutput(log)
            if(!BuildConfig.CORTEX_PREVIEW) builder.environment().apply{
                clear();put("HOME","/root");put("PATH","/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin")
                put("LANG","C.UTF-8");put("DEBIAN_FRONTEND","noninteractive")
                put("PROOT_LOADER",AksaraLinuxRuntime.loader(context).absolutePath);put("PROOT_NO_SECCOMP","1")
                put("PROOT_TMP_DIR",context.cacheDir.absolutePath);put("PROOT_L2S_DIR",l2s.absolutePath)
            }
            AutonomousProcessSupervisor.release(process)
            val running=AutonomousProcessSupervisor.track(builder.start(),"APT");process=running;running.outputStream.close()
            val started=android.os.SystemClock.elapsedRealtime()
            while(running.isAlive){
                ensureActive()
                require(android.os.SystemClock.elapsedRealtime()-started<1_800_000&&log.length()<16L*1024*1024){"Setup timeout atau log terlalu besar."}
                require(root.usableSpace>128L*1024*1024){"Storan hampir penuh."}
                delay(1000)
            }
            require(running.exitValue()==0){"APT gagal (exit "+running.exitValue()+"). Semak terminal; jangan jalankan setup berulang kali secara automatik."}
        }
        try{
            emit("autonomous.setup","running")
            apt(listOf("update"))
            apt(listOf("install","-y","--no-install-recommends")+(if(BuildConfig.CORTEX_PREVIEW) listOf("--no-remove") else emptyList())+packages)
            emit("autonomous.setup","returned")
            "APT exit 0. Pakej diminta: "+packages.joinToString()+"\n\n"+inventory(context)
        }finally{
            AutonomousProcessSupervisor.release(process)
            log.delete()
        }
    }
}
