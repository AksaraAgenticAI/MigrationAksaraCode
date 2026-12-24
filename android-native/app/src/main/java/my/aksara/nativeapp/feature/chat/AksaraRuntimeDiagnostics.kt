package my.aksara.nativeapp.feature.chat

import android.os.SystemClock
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*
import my.aksara.nativeapp.BuildConfig
import my.aksara.nativeapp.core.design.*

/** Only known metadata channels are displayed. Never display prompts, tool arguments or output. */
internal fun safeRuntimeEvents(snapshot:NativeRuntimeBus.Snapshot):List<NativeRuntimeBus.Signal> {
    val modules=setOf("chat.lifecycle","provider.health","cortex.agent.ubuntu","cortex.agent.opencode","cortex.agent.hermes","studio.generate")
    val statuses=setOf("idle","checking","installing","running","cancelling","ok","partial","interrupted","cancelled","failed","unknown","unverified","queued","unavailable")
    return snapshot.recent.filter{it.module in modules&&it.status in statuses}.takeLast(32).asReversed()
}
@Composable internal fun AksaraRuntimeJournal(){
    val snapshot by NativeRuntimeBus.state.collectAsState()
    val rows=remember(snapshot){safeRuntimeEvents(snapshot)}
    AksaraSettingsCluster{
        if(rows.isEmpty())AksaraText(uiLabel("No runtime events observed","Tiada acara runtime diperhatikan"),size=11f,color=AksaraUnifiedGlass.secondary)
        rows.forEach{row->
            val time=remember(row.at){java.text.DateFormat.getTimeInstance(java.text.DateFormat.MEDIUM).format(java.util.Date(row.at))}
            Row(Modifier.fillMaxWidth().padding(vertical=5.dp),horizontalArrangement=Arrangement.spacedBy(8.dp)){
                AksaraText(time, size=10f,color=AksaraUnifiedGlass.secondary)
                Column(Modifier.weight(1f)){
                    AksaraText(row.module.removePrefix("cortex.agent.").replaceFirstChar{it.uppercase()},size=11.5f,weight=500)
                    AksaraText(uiStatusLabel(row.status)+(if(row.elapsedMs>0)" · "+row.elapsedMs+" ms" else ""),size=10.5f,color=AksaraUnifiedGlass.secondary)
                }
            }
        }
    }
}
@Composable internal fun AksaraSelfDiagnostic(state:ChatState?){
    val context=LocalContext.current.applicationContext
    var checks by remember{mutableStateOf<List<Pair<String,String>>>(emptyList())}
    var tick by remember{mutableIntStateOf(0)}
    var running by remember{mutableStateOf(true)}
    LaunchedEffect(tick){
        running=true
        checks=withContext(Dispatchers.IO){
            buildList{
                add("Local Journey" to runCatching{
                    val groups=loadLocalJourneys(context).groupBy{it.group}
                    val chapters=loadJourneyChapters(context).size
                    if(chapters>0&&listOf("philosophy","poetry").all{!groups[it].isNullOrEmpty()})"${chapters+groups.values.sumOf{it.size}} entries readable" else "Unexpected entry count"
                }.getOrDefault("Read failed"))
                add("Resource governor" to if(NativeResourceGovernor.allowExtraWork(context))"Normal" else "Restricted")
                add("Available storage" to android.text.format.Formatter.formatFileSize(context,context.filesDir.usableSpace))
                add("Android ABI" to android.os.Build.SUPPORTED_ABIS.joinToString())
            }
        }
        running=false
    }
    AksaraSettingsCluster{
        if(running)AksaraText(uiLabel("Checking…","Menyemak…"),size=11f)
        checks.forEach{(name,value)->Row(Modifier.fillMaxWidth().padding(vertical=5.dp)){AksaraText(uiStatusLabel(name),Modifier.weight(1f),size=11.5f);AksaraText(uiStatusLabel(value),size=10.5f,color=AksaraUnifiedGlass.secondary)}}
        if(state!=null){
            AksaraText(uiLabel("Chat archive · ","Arkib chat · ")+uiStatusLabel(if(state.loaded)"Loaded" else "Loading"),size=11f)
            AksaraText(uiLabel("Provider snapshot · ","Snapshot provider · ")+uiStatusLabel(if(state.providerHealth!=null)"Observed" else "Not observed"),size=11f)
        }
    }
    AksaraButton(uiLabel("Run Local Checks","Jalankan semakan setempat"),{tick++},Modifier.fillMaxWidth(),height=36.dp,enabled=!running)
}
