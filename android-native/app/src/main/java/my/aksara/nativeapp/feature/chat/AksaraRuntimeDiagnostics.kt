package my.aksara.nativeapp.feature.chat

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*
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
