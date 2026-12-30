package my.aksara.nativeapp.core.linux

import androidx.compose.foundation.*
import androidx.compose.animation.core.spring
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import my.aksara.nativeapp.core.design.*
import my.aksara.nativeapp.feature.chat.AksaraSettingsCluster
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*

/** The last health report of this process: reopening Doctor shows it instead of starting another run. */
internal object CortexDoctorMemory {
    data class Snapshot(val report:CortexDoctorHealth.Report,val recordedAt:Long)
    @Volatile var latest:Snapshot?=null
        private set
    val report get()=latest?.report
    fun record(report:CortexDoctorHealth.Report){latest=Snapshot(report,System.currentTimeMillis())}
}

@Composable
private fun cortexHealthColour(status:CortexDoctorHealth.Status?)=when(status) {
    CortexDoctorHealth.Status.PASSED -> AksaraSemanticColour.success
    CortexDoctorHealth.Status.FAILED -> AksaraSemanticColour.error
    CortexDoctorHealth.Status.LIMITED -> AksaraSemanticColour.warning
    else -> AksaraUnifiedGlass.secondary
}

/**
 * Cortex Doctor: runtime health only. One action runs every check of the four categories (Runtime, Development,
 * Package Management, Network); each category shows one status and opens its evidence in place. Nothing runs until
 * the person asks, and nothing is repaired automatically: the repairs below are separate, consented utilities.
 */
@Composable
internal fun CortexDoctorPanel(runtime:String,command:(String)->Unit,recheck:()->Unit,onInventory:()->Unit,onJournal:()->Unit) {
    val context=LocalContext.current
    if(runtime!="Ready"){CortexRuntimeRequired(runtime,recheck);return}
    var report by remember { mutableStateOf(CortexDoctorMemory.report) }
    var request by remember { mutableIntStateOf(0) }
    var running by remember { mutableStateOf(false) }
    var live by remember { mutableStateOf<CortexDoctorHealth.Report?>(null) }
    var expanded by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(request) {
        if(request<=0) return@LaunchedEffect
        var seen=emptyList<String>()
        // Every outcome replaces the previous report: an earlier pass can never stand in for this run.
        fun record(parsed:CortexDoctorHealth.Report){report=parsed;CortexDoctorMemory.record(parsed)}
        running=true;live=null
        try {
            val result=CortexPanelProbe.health(context){lines->seen=lines;live=CortexDoctorHealth.parse(lines,0,running=true)}
            val parsed=CortexDoctorHealth.parse(result.lines,result.exit,stopped=result.stopped)
            record(parsed)
            // Completion sound only for a run that finished with every category's evidence and no failure.
            AksaraFeedback.play(context,if(parsed.complete&&parsed.categories.none{it.status==CortexDoctorHealth.Status.FAILED}) AksaraSound.COMPLETE else AksaraSound.ERROR)
        } catch(e:CancellationException){
            // Cancel stops the run and its child processes (CortexPanelProbe); it is reported as Cancelled, not failed.
            record(CortexDoctorHealth.parse(seen,-1,cancelled=true))
            throw e
        } catch(e:Exception){
            record(CortexDoctorHealth.parse(seen,-1,stopped="Doctor could not run: "+(e.message?.take(200)?:e.javaClass.simpleName)))
            AksaraFeedback.play(context,AksaraSound.ERROR)
        } finally{running=false;live=null}
    }
    val shown=if(running) live else report
    AksaraSettingsCluster {
        if(running) LinearProgressIndicator(modifier=Modifier.fillMaxWidth().height(2.dp),color=uiTextColor(AksaraUnifiedGlass.primary),trackColor=uiTextColor(AksaraUnifiedGlass.muted).copy(alpha=.18f))
        CortexDoctorHealth.CATEGORIES.forEach { name ->
            val category=shown?.categories?.firstOrNull{it.name==name}
            val evidence=category?.evidence.orEmpty()
            val status=when {
                running && category?.finished!=true && category?.status!=CortexDoctorHealth.Status.FAILED -> "Running"
                else -> category?.status?.label ?: CortexDoctorHealth.Status.NOT_TESTED.label
            }
            val open=expanded==name
            Column(Modifier.fillMaxWidth().then(if(aksaraMotionAllowed()) Modifier.animateContentSize(spring(dampingRatio=.9f,stiffness=650f)) else Modifier)) {
                Row(Modifier.fillMaxWidth().heightIn(min=43.dp).aksaraBouncyClick(enabled=evidence.isNotEmpty()){expanded=if(open) null else name}.padding(vertical=5.dp),
                    verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                    AksaraText(name,Modifier.weight(1f),size=13f,weight=500)
                    AksaraText(status,size=11.5f,weight=600,color=if(status=="Running") AksaraUnifiedGlass.secondary else cortexHealthColour(category?.status))
                }
                if(!open && category!=null && category.reason.isNotBlank() && category.status!=CortexDoctorHealth.Status.PASSED)
                    AksaraText(category.reason,Modifier.padding(bottom=6.dp),size=11f,line=15f,weight=450,color=AksaraUnifiedGlass.secondary,maxLines=1,overflow=androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                if(open) androidx.compose.foundation.text.selection.SelectionContainer {
                    Column(Modifier.fillMaxWidth().padding(bottom=8.dp),verticalArrangement=Arrangement.spacedBy(7.dp)) {
                        evidence.forEach { item ->
                            Column(Modifier.fillMaxWidth()) {
                                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                                    AksaraText(item.label,Modifier.weight(1f),size=12f,weight=500,color=AksaraUnifiedGlass.primary)
                                    AksaraText(item.status.label,size=11f,weight=550,color=cortexHealthColour(item.status))
                                }
                                if(item.detail.isNotBlank()) AksaraText(item.detail,size=11f,line=15f,color=AksaraUnifiedGlass.secondary)
                            }
                        }
                    }
                }
            }
        }
        if(!running) report?.problem?.let { AksaraText(if(report?.cancelled==true) "Cancelled. Categories the run did not finish are Not Tested." else "$it. Categories the run did not finish are Not Tested.",
            Modifier.padding(bottom=6.dp),size=11f,line=15f,color=if(report?.cancelled==true) AksaraUnifiedGlass.secondary else AksaraSemanticColour.warning) }
    }
    AksaraSettingsCluster {
        CortexDoctorControl("Run Diagnostics",if(running) "Cancel" else "Run") { if(running) request=0 else request++ }
        CortexDoctorControl("Dependency Inventory","View",onInventory)
        CortexDoctorControl("Runtime Event Journal","View",onJournal)
        // Repairs are separate utilities that only run after their own explicit consent prompt in the terminal.
        CortexDoctorControl("Repair APT","Run"){command("aksara-doctor --repair-apt")}
        if(CortexPreviewRuntime.hasWorkstation(context))
            CortexDoctorControl("Repair Workstation","Run"){command("aksara-doctor --repair-workstation")}
    }
}

/** The agents' required programs, each run once (`aksara-doctor --dependencies`). */
@Composable
internal fun CortexDependencyInventory() {
    val context=LocalContext.current
    var request by remember { mutableIntStateOf(1) }
    var running by remember { mutableStateOf(false) }
    var lines by remember { mutableStateOf<List<CortexDoctorHealth.Evidence>>(emptyList()) }
    var exit by remember { mutableStateOf<Int?>(null) }
    var problem by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(request) {
        running=true;exit=null;problem=null
        try {
            val result=CortexPanelProbe.dependencies(context){lines=CortexDoctorHealth.inventory(it)}
            lines=CortexDoctorHealth.inventory(result.lines);exit=result.exit
            problem=result.stopped ?: if(result.exit!=0&&lines.none{it.status!=CortexDoctorHealth.Status.PASSED})
                "The inventory exited with code ${result.exit}"+(result.lines.firstOrNull{!it.startsWith("[")}?.let{": "+it.take(200)}?:"") else null
        } catch(e:CancellationException){throw e}
        catch(e:Exception){exit=70;problem="The inventory could not run: "+(e.message?.take(200)?:e.javaClass.simpleName)}
        finally{running=false}
    }
    AksaraSettingsCluster {
        if(running) LinearProgressIndicator(modifier=Modifier.fillMaxWidth().height(2.dp),color=uiTextColor(AksaraUnifiedGlass.primary),trackColor=uiTextColor(AksaraUnifiedGlass.muted).copy(alpha=.18f))
        val passed=lines.count{it.status==CortexDoctorHealth.Status.PASSED}
        Row(Modifier.fillMaxWidth().heightIn(min=43.dp).padding(vertical=5.dp),verticalAlignment=Alignment.CenterVertically) {
            AksaraText("Verified",Modifier.weight(1f),size=13f,weight=500)
            AksaraText(if(running&&lines.isEmpty()) "Running" else "$passed / ${lines.size}",size=11f,weight=550,
                color=if(exit==0&&problem==null&&lines.isNotEmpty()&&passed==lines.size) AksaraSemanticColour.success else if(exit!=null&&exit!=0) AksaraSemanticColour.error else AksaraUnifiedGlass.secondary)
        }
        problem?.let { AksaraText("$it. The list may be incomplete.",Modifier.padding(bottom=6.dp),size=10.5f,line=14.5f,color=AksaraSemanticColour.warning) }
        androidx.compose.foundation.text.selection.SelectionContainer {
            Column(Modifier.fillMaxWidth().padding(bottom=6.dp),verticalArrangement=Arrangement.spacedBy(6.dp)) {
                lines.forEach { item ->
                    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                        AksaraText(item.label,Modifier.weight(1f),size=11.5f,weight=500,color=AksaraUnifiedGlass.primary)
                        AksaraText(item.status.label,size=10.5f,color=cortexHealthColour(item.status))
                    }
                    if(item.detail.isNotBlank()) AksaraText(item.detail,size=10.5f,color=AksaraUnifiedGlass.secondary)
                }
            }
        }
    }
    if(!running) CortexDoctorControl("Dependency Inventory","Run Again"){request++}
}
