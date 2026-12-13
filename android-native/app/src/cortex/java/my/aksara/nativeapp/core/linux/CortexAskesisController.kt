package my.aksara.nativeapp.core.linux

import android.app.Application
import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import kotlinx.coroutines.*
import my.aksara.nativeapp.feature.chat.AksaraRuntimeService
import my.aksara.nativeapp.feature.chat.NativeResourceGovernor
import my.aksara.nativeapp.feature.chat.NativeRuntimeBus
import java.io.File
import java.io.RandomAccessFile
import java.util.concurrent.TimeUnit

/** One owner in the existing Cortex ViewModel; no training in Compose lifecycle or remote SSH. */
internal class CortexAskesisController(
    private val app:Application,
    private val scope:CoroutineScope,
    private val changed:()->Unit
) {
    var active by mutableStateOf(false); private set
    var profile by mutableStateOf("train_v1"); private set
    var status by mutableStateOf("Idle"); private set
    var lines by mutableStateOf(emptyList<String>()); private set
    private var job:Job?=null
    private val actions=mapOf("status" to "Checking","prepare" to "Preparing","prepare-offline" to "Preparing","dataset" to "Dataset","embed-smoke" to "Embedding","embed" to "Embedding","train" to "Training","train-quick" to "Training","evaluate" to "Evaluating","registry" to "Checking","rollback" to "Checking")
    private val embeddingProgress=Regex("""(?:Embedded|Committed rows:)\s+(\d+)/(\d+)""")
    private val epochProgress=Regex("""epoch\s+(\d+)/(\d+)""")

    fun selectProfile() { if(!active)profile=if(profile=="train_20k")"train_v1" else "train_20k" }
    fun pause() { if(active) { status="Pausing"; job?.cancel() } }

    fun start(action:String) {
        val label=actions[action]?:return
        if(active || !CortexPreviewRuntime.installed(app))return
        val expensive=action !in setOf("status","registry","rollback")
        fun permitted()=when(action) {
            "embed","embed-smoke","evaluate","prepare","prepare-offline"->NativeResourceGovernor.allowEmbeddingWork(app)
            else->NativeResourceGovernor.allowExtraWork(app)
        }
        active=true; status=label; lines=emptyList()
        AksaraRuntimeService.start(app)
        changed()
        NativeRuntimeBus.publish("cortex.askesis.progress","idle")
        NativeRuntimeBus.publish("cortex.askesis.operation",label)
        val selected=profile
        job=scope.launch(start=CoroutineStart.UNDISPATCHED) {
            var process:Process?=null
            var log:File?=null
            var resourcePause=false
            try {
                if(expensive && !withContext(Dispatchers.IO){permitted()}) {
                    status="Resource restricted"; return@launch
                }
                // Creation is non-cancellable until the owned handle is assigned.
                // Cancellation always passes through the cleanup below.
                withContext(NonCancellable+Dispatchers.IO) {
                    if(action in setOf("prepare","prepare-offline")) CortexPreviewRuntime.stageAskesisAssets(app)
                    val f=File.createTempFile("askesis-", ".log", app.cacheDir)
                    log=f
                    process=CortexAgentRuntime.builder(app,CortexPreviewRuntime.home(app),
                        listOf("bash","/usr/local/bin/aksara-askesis",action,selected))
                        .redirectErrorStream(true).redirectOutput(f).start()
                    process!!.outputStream.close()
                }
                val p=checkNotNull(process); val f=checkNotNull(log)
                var lastLength=-1L
                var nextResourceCheck=0L
                suspend fun sample() {
                    val tail=withContext(Dispatchers.IO) {
                        RandomAccessFile(f,"r").use { r->
                            val n=minOf(r.length(),16384L).toInt()
                            r.seek(r.length()-n)
                            ByteArray(n).also{r.readFully(it)}.toString(Charsets.UTF_8)
                        }.lines().filter{it.isNotBlank()}.takeLast(24)
                    }
                    lines=tail
                    // Embedding progress is overall; epoch progress is per model,
                    // so never present a model's epoch as overall training percent.
                    if(action in setOf("embed","embed-smoke")) {
                        val match=tail.asReversed().firstNotNullOfOrNull{embeddingProgress.find(it)}
                        val n=match?.groupValues?.get(1)?.toLongOrNull()
                        val total=match?.groupValues?.get(2)?.toLongOrNull()
                        if(n!=null && total!=null && total>0 && n in 0..total)
                            NativeRuntimeBus.publish("cortex.askesis.progress",(n*100/total).toString())
                    } else if(action in setOf("train","train-quick")) {
                        val last=tail.asReversed().firstOrNull{epochProgress.containsMatchIn(it)}
                        if(last!=null)status=last.substringBefore(" | train loss").take(100)
                    }
                }
                while(p.isAlive) {
                    val now=SystemClock.elapsedRealtime()
                    if(expensive && now>=nextResourceCheck) {
                        nextResourceCheck=now+5000
                        if(!withContext(Dispatchers.IO){permitted()}) {
                            resourcePause=true
                            break
                        }
                    }
                    if(f.length()>4L*1024*1024)error("Askesis log exceeds limit")
                    if(f.length()!=lastLength) {lastLength=f.length();sample()}
                    delay(300)
                }
                if(resourcePause)status="Paused by resource governor; resume from checkpoint"
                else {
                    sample()
                    status=if(p.exitValue()==0)"Completed" else "Failed (exit "+p.exitValue()+")"
                }
            } catch(e:CancellationException) {
                status="Paused; resume from committed checkpoint"
                throw e
            } catch(e:Exception) {
                status="Failed"
                lines=lines+listOf((e.message?:"Execution failed").take(250))
            } finally {
                withContext(NonCancellable+Dispatchers.IO) {
                    process?.takeIf{it.isAlive}?.let{p->
                        runCatching {p.destroy();if(!p.waitFor(3,TimeUnit.SECONDS)){p.destroyForcibly();p.waitFor(3,TimeUnit.SECONDS)}}
                    }
                    log?.delete()
                }
                active=false
                NativeRuntimeBus.publish("cortex.askesis.progress","idle")
                NativeRuntimeBus.publish("cortex.askesis.operation","idle")
                changed()
            }
        }
    }
}
