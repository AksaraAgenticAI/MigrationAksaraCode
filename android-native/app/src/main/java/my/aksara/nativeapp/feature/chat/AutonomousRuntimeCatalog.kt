package my.aksara.nativeapp.feature.chat

import android.content.Context
import kotlinx.coroutines.*
import my.aksara.nativeapp.core.design.appText
import my.aksara.nativeapp.core.linux.CortexAgentRuntime
import my.aksara.nativeapp.core.network.ChatApi
import java.io.File

/** Runtime capability metadata, not an authority to execute arbitrary commands. */
internal object AutonomousRuntimeCatalog {
    /** Collected within one service job. No prompts, file contents, raw errors or account IDs. */
    internal class Steps: kotlin.coroutines.AbstractCoroutineContextElement(Key) {
        companion object Key:kotlin.coroutines.CoroutineContext.Key<Steps>
        private val rows=linkedMapOf<String,String>()
        private val document=linkedMapOf<String,String>()
        @Synchronized fun documentPlan(draft:DocumentSections.Draft){
            document["Document sections planned"]=draft.outline.size.toString()
            if(draft.targetWords>0)document["Provider planned words"]=draft.targetWords.toString()
            if(draft.chapters>0)document["Document chapters planned"]=draft.chapters.toString()
            document["Document sections completed"]=draft.parts.size.toString()
        }
        @Synchronized fun record(phase:String,answer:my.aksara.nativeapp.core.network.ChatEvent.Done?,status:String,elapsed:Long){
            if(rows.size>=48)return
            val route=if(answer!=null&&answer.adaptiveTaskRouteVerified&&
                my.aksara.nativeapp.core.network.PersonalProviderCatalog.validModel(answer.model)&&
                !my.aksara.nativeapp.core.network.NativeSensitiveInput.detected(answer.model))answer.provider+" / "+answer.model else "unverified"
            rows["Task "+(rows.size+1)+" "+phase]="$route · $status · $elapsed ms"
        }
        @Synchronized fun snapshot()=rows.toMap()+document.toMap()
    }
    data class Skill(val id:String,val label:String,val paths:List<String>)
    val skills=listOf(
        Skill("python","Python scientific / automation",listOf("usr/bin/python3","usr/local/bin/python3")),
        Skill("numpy","Numerical computing",listOf("usr/lib/python3/dist-packages/numpy")),
        Skill("matplotlib","Scientific graphs",listOf("usr/lib/python3/dist-packages/matplotlib")),
        Skill("pandas","Tabular data",listOf("usr/lib/python3/dist-packages/pandas")),
        Skill("scipy","Scientific computing",listOf("usr/lib/python3/dist-packages/scipy")),
        Skill("node","Web development",listOf("usr/bin/node","usr/local/bin/node")),
        Skill("ffmpeg","Media processing",listOf("usr/bin/ffmpeg")),
        Skill("imagemagick","Image conversion",listOf("usr/bin/magick","usr/bin/convert")),
        Skill("blender","3D rendering",listOf("usr/bin/blender")),
        Skill("libreoffice","Office conversion",listOf("usr/bin/libreoffice")),
        Skill("git","Version control",listOf("usr/bin/git")),
        Skill("gcc","Native compilation",listOf("usr/bin/gcc")),
        Skill("sqlite","Local database",listOf("usr/bin/sqlite3")),
        Skill("opencode","OpenCode Agent",listOf("usr/local/bin/opencode"))
    )
    fun available(context:Context,skill:Skill):Boolean {
        if(!CortexAgentRuntime.installed(context))return false
        val root=CortexAgentRuntime.root(context)
        if(skill.id=="opencode") return CortexAgentRuntime.detected(context,skill.id)
        return skill.paths.any{File(root,it).exists()}
    }
    fun inventory(context:Context):String = skills.joinToString("\n"){s->
        s.id+" · "+s.label+" · "+if(available(context,s))"detected (not execution-tested)" else "not detected"
    }
    fun metrics():String {
        val rows=NativeRuntimeBus.state.value.metrics.filterKeys{it.startsWith("autonomous.operation.")||it.startsWith("autonomous.provider.")}
        return if(rows.isEmpty())appText("No runtime measurements yet since Aksara started.","Belum ada metrik runtime dalam proses ini.") else rows.entries.sortedBy{it.key}.joinToString("\n"){(id,m)->appText("$id · ${m.success}/${m.calls} succeeded · last ${m.lastMs} ms","$id · ${m.success}/${m.calls} berjaya · ${m.lastMs} ms terakhir")}
    }
    // Direct inference must not be cut off by old gateway-oriented planner wrappers.
    // Parent task cancellation and the actual provider transport remain authoritative.
    fun inferenceWait(api:ChatApi,legacyMs:Long):Long =
        if(api.usesPersonalInference())my.aksara.nativeapp.core.network.ChatTransportBudget.DIRECT_COLLECTION_TIMEOUT_MS else legacyMs
    suspend fun query(api:ChatApi,question:String,synthesis:Boolean=false,publicEvidence:Boolean=false,mode:String="gelap",phase:String="inference"):my.aksara.nativeapp.core.network.ChatEvent.Done{
        val started=android.os.SystemClock.elapsedRealtime()
        val steps=currentCoroutineContext()[Steps]
        val metric=if(api.usesPersonalInference()&&!publicEvidence)"autonomous.provider.personal" else "autonomous.provider.gateway"
        try{
            val result=DeepResearchEngine.query(api,question,synthesis,publicEvidence,mode)
            steps?.record(phase,result,if(result.partial)result.partialReason.ifBlank{"partial"} else "returned",android.os.SystemClock.elapsedRealtime()-started)
            require(result.reply.isNotBlank()){appText("The gateway returned no content.","Gateway tidak mengembalikan kandungan.")}
            NativeRuntimeBus.publish(metric,if(result.partial)"partial" else "ok",android.os.SystemClock.elapsedRealtime()-started,true)
            if(result.provider in ProviderConnectionStatus.served)NativeRuntimeBus.publish("autonomous.provider.route."+result.provider,if(result.partial)"partial" else "ok",android.os.SystemClock.elapsedRealtime()-started,true)
            return result
        }catch(e:TimeoutCancellationException){steps?.record(phase,null,"timeout",android.os.SystemClock.elapsedRealtime()-started);NativeRuntimeBus.publish(metric,"timeout",android.os.SystemClock.elapsedRealtime()-started,true);throw e}
        catch(e:CancellationException){throw e}
        catch(e:Exception){steps?.record(phase,null,if(e is my.aksara.nativeapp.core.network.ApiFailure&&e.interruption=="timeout")"timeout" else "unavailable",android.os.SystemClock.elapsedRealtime()-started);NativeRuntimeBus.publish(metric,"unavailable",android.os.SystemClock.elapsedRealtime()-started,true);throw e}
    }
    /** Read-only preflight: require only dependencies actually used by the task. */
    fun setupWarning(task:AutonomousCore.Task,linux:Boolean,opencode:Boolean,ffmpeg:Boolean):String? {
        if(task.personalMedia!=null)return null // Cloud media does not require a Linux/FFmpeg installation.
        val agent=task.agent in setOf(AutonomousCore.Agent.MEDIA_AGENT,AutonomousCore.Agent.PROJECT_AGENT)
        val nativeVideo=task.kind==AutonomousCore.Kind.VIDEO&&!agent
        if((!agent||linux&&opencode)&&(!nativeVideo||linux&&ffmpeg))return null
        return buildString{
            append(appText("This task needs some setup first. Nothing was run.\n\n","Setup diperlukan sebelum tugasan ini boleh dimulakan. Tiada operasi execution dimulakan.\n\n"))
            if(!linux)append(appText("• Choose Code at the top of Main Chat and tap Install Ubuntu.\n","• Pilih Code di atas Main Chat dan tekan Pasang Ubuntu.\n"))
            if(agent&&!opencode)append(appText("• Open Cortex → OpenCode → Launch, install OpenCode and set up a provider if needed.\n","• Buka Cortex → OpenCode → Launch, pasang OpenCode dan konfigurasi provider jika perlu.\n"))
            if(nativeVideo&&!ffmpeg)append(appText("• Install FFmpeg in Ubuntu: sudo apt-get install -y ffmpeg\n","• Pasang FFmpeg dalam Ubuntu: sudo apt-get install -y ffmpeg\n"))
            append(appText("\nTry again after the setup. An installed OpenCode does not prove that its provider works.","\nSemak Runtime Readiness dan cuba semula selepas setup. Pengesanan binari bukan bukti konfigurasi provider berjaya."))
        }
    }
    fun setupWarning(context:Context,task:AutonomousCore.Task):String? {
        if(task.agent==AutonomousCore.Agent.LOCAL&&NativeExecutionIntent.matches(task.objective))return null
        val linux=CortexAgentRuntime.installed(context)
        fun detected(id:String)=linux&&skills.firstOrNull{it.id==id}?.let{available(context,it)}==true
        return setupWarning(task,linux,detected("opencode"),detected("ffmpeg"))
    }
}
