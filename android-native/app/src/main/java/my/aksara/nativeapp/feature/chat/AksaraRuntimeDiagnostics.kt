package my.aksara.nativeapp.feature.chat

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*
import androidx.compose.ui.platform.LocalContext
import my.aksara.nativeapp.core.apps.AppExits
import my.aksara.nativeapp.core.design.*

/** Only known metadata channels are displayed. Never display prompts, tool arguments or output. */
internal fun safeRuntimeEvents(snapshot:NativeRuntimeBus.Snapshot):List<NativeRuntimeBus.Signal> {
    val modules=setOf("chat.lifecycle","provider.health","cortex.agent.ubuntu","cortex.agent.opencode","studio.generate")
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
    AksaraAppRecord()
}

@Composable private fun exitLabel(why:AppExits.Why)=when(why){
    AppExits.Why.CRASH->uiLabel("Crashed","Ranap")
    AppExits.Why.STUCK->uiLabel("Stopped responding","Tidak bertindak balas")
    AppExits.Why.MEMORY->uiLabel("Phone ran out of memory","Memori telefon tidak cukup")
    AppExits.Why.RESOURCES->uiLabel("Used too much power","Guna terlalu banyak kuasa")
    AppExits.Why.SYSTEM->uiLabel("Closed by Android","Ditutup oleh Android")
    AppExits.Why.PERSON->uiLabel("Closed by you","Ditutup oleh anda")
    AppExits.Why.UPDATE->uiLabel("Updated","Dikemas kini")
}
/** Android's own record of this app, read once when the page opens. */
@Composable private fun AksaraAppRecord(){
    val context=LocalContext.current.applicationContext
    val record by produceState<Pair<List<AppExits.Opening>,List<AppExits.Exit>>?>(null){
        value=withContext(Dispatchers.IO){runCatching{AppExits.openings(context)}.getOrDefault(emptyList()) to runCatching{AppExits.read(context)}.getOrDefault(emptyList())}
    }
    val (openings,exits)=record?:return
    val format=remember{java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.SHORT,java.text.DateFormat.SHORT)}
    @Composable fun line(at:Long,title:String,detail:String,where:String?=null)=Row(Modifier.fillMaxWidth().padding(vertical=5.dp),horizontalArrangement=Arrangement.spacedBy(8.dp)){
        AksaraText(remember(at){format.format(java.util.Date(at))},size=10f,color=AksaraUnifiedGlass.secondary)
        Column(Modifier.weight(1f)){
            AksaraText(title,size=11.5f,weight=500)
            AksaraText(detail,size=10.5f,color=AksaraUnifiedGlass.secondary)
            if(where!=null)AksaraText(where,size=9.5f,color=AksaraUnifiedGlass.secondary)
        }
    }
    if(openings.isNotEmpty())AksaraSettingsCluster{
        openings.forEach{line(it.at,uiLabel("Opening","Pembukaan"),String.format(java.util.Locale.ROOT,"%.2f s",it.millis/1000f))}
    }
    if(exits.isNotEmpty())AksaraSettingsCluster{exits.forEach{line(it.at,it.app,exitLabel(it.why),it.where)}}
}
