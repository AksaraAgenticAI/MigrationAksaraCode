package my.aksara.nativeapp.core.linux

import android.content.Context
import androidx.compose.foundation.*
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import my.aksara.nativeapp.core.design.*
import my.aksara.nativeapp.feature.chat.AksaraSettingsCluster
import my.aksara.nativeapp.feature.chat.NativeResourceGovernor
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*

internal data class CortexMetrics(val cpu:Float?,val memory:Float?,val storage:Float?,val availableRam:Long?,val availableStorage:Long?,val thermal:String,val governor:Boolean,val uptime:Long,val sampledAt:Long,val lowMemory:Boolean=false)
internal fun cortexAppCpuFraction(cpuDelta:Long,elapsed:Long,cores:Int):Float? =
    if(cpuDelta<0 || elapsed<500L || cores<1)null else (cpuDelta.toDouble()/(elapsed.toDouble()*cores)).coerceIn(0.0,1.0).toFloat()

/** One lifecycle-scoped measurement shared by compact header metrics and Runtime & Performance. */
@Composable internal fun rememberCortexMetrics(readySince:Long):CortexMetrics? {
    val context=LocalContext.current.applicationContext
    val lifecycle=androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    var metrics by remember { mutableStateOf<CortexMetrics?>(null) }
    LaunchedEffect(lifecycle,readySince) {
        try {
            lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
                var previousCpu=android.os.Process.getElapsedCpuTime()
                var previousTime=android.os.SystemClock.elapsedRealtime()
                metrics=null
                while(true) {
                    delay(1000)
                    val now=android.os.SystemClock.elapsedRealtime()
                    val cpu=android.os.Process.getElapsedCpuTime()
                    val cpuLoad=cortexAppCpuFraction(cpu-previousCpu,now-previousTime,Runtime.getRuntime().availableProcessors())
                    previousCpu=cpu;previousTime=now
                    metrics=withContext(Dispatchers.IO) {
                        val memory=runCatching {
                            val manager=requireNotNull(context.getSystemService(android.app.ActivityManager::class.java))
                            android.app.ActivityManager.MemoryInfo().also{manager.getMemoryInfo(it)}
                        }.getOrNull()
                        val disk=runCatching{android.os.StatFs(context.filesDir.absolutePath)}.getOrNull()
                        CortexMetrics(cpuLoad,
                            memory?.takeIf{it.totalMem>0}?.let{(1f-it.availMem.toFloat()/it.totalMem).coerceIn(0f,1f)},
                            disk?.takeIf{it.totalBytes>0}?.let{(1f-it.availableBytes.toFloat()/it.totalBytes).coerceIn(0f,1f)},
                            memory?.availMem,disk?.availableBytes,
                            runCatching{CortexThermalLabel(context)}.getOrDefault("Unknown"),
                            NativeResourceGovernor.allowExtraWork(context),if(readySince>0)(now-readySince).coerceAtLeast(0L) else 0L,
                            System.currentTimeMillis(),memory?.lowMemory==true)
                    }
                    delay(2000)
                }
            }
        } finally { metrics=null }
    }
    return metrics
}
@Composable
internal fun CortexMonitor(active:Int,total:Int,status:String,readySince:Long,overlayReady:Boolean?,metrics:CortexMetrics?) {
    val context=LocalContext.current
    val appPss by produceState<Long?>(initialValue=null){
        value=withContext(Dispatchers.IO){
            android.os.Debug.MemoryInfo().also{android.os.Debug.getMemoryInfo(it)}.totalPss.toLong()
                .takeIf{it>0}?.times(1024L)
        }
    }
    val m=metrics
    fun bytes(value:Long?)=value?.let{android.text.format.Formatter.formatFileSize(context,it)}
    if(m==null) AksaraSettingsCluster(readable=true){AksaraText(uiLabel("Waiting for runtime readings…","Menunggu bacaan runtime…"),Modifier.padding(vertical=12.dp),size=14f,line=20f)}
    else {
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(10.dp)) {
            MonitorDial("App CPU",m.cpu,Modifier.weight(1f))
            MonitorDial("RAM",m.memory,Modifier.weight(1f))
            MonitorDial("Storage",m.storage,Modifier.weight(1f))
        }
        AksaraSettingsCluster(readable=true) {
            MonitorLine("Available RAM",bytes(m.availableRam)?:"—")
            MonitorLine("Free Storage",bytes(m.availableStorage)?:"—")
            MonitorLine(uiLabel("App PSS snapshot","Bacaan PSS aplikasi"),bytes(appPss)?:uiLabel("Unavailable","Tidak tersedia"))
            MonitorLine("Runtime Uptime",if(readySince>0) android.text.format.DateUtils.formatElapsedTime(m.uptime/1000) else "—")
            MonitorLine("Sampled",java.text.DateFormat.getTimeInstance().format(java.util.Date(m.sampledAt)))
        }
    }
    AksaraSettingsCluster(readable=true) {
        if(m!=null){
            MonitorLine("Thermal Status",m.thermal)
            MonitorLine("Resource Governor",if(m.governor) "Normal" else "Restricted",if(m.governor)AksaraUnifiedGlass.primary else AksaraSemanticColour.warning)
        }
        MonitorLine("Active Sessions",active.toString())
        MonitorLine("Native ELF Loader",if(status=="Ready") "Verified" else status,if(status=="Ready")AksaraUnifiedGlass.primary else AksaraSemanticColour.status(status))
        MonitorLine("Developer Overlay",when(overlayReady){true->"Verified";false->"Degraded";null->"Not Checked"},if(overlayReady==false) AksaraSemanticColour.warning else AksaraUnifiedGlass.primary)
    }
}
/** One of the three numbers that matter at a glance. */
@Composable private fun MonitorDial(label:String,value:Float?,modifier:Modifier) {
    AksaraGlassSurface(modifier,radius=24.dp,border=Color.Transparent,refractionScale=.7f,readable=true) {
        Column(Modifier.fillMaxWidth().padding(14.dp),verticalArrangement=Arrangement.spacedBy(4.dp)) {
            AksaraText(label,size=13f,line=18f,weight=550)
            AksaraText(value?.let{"${(it*100).toInt()}%"}?:"—",size=25f,line=31f,weight=700,tabularNums=true)
            val ink=uiTextColor(AksaraUnifiedGlass.primary)
            Box(Modifier.padding(top=4.dp).fillMaxWidth().height(5.dp).clip(CircleShape).background(ink.copy(alpha=.24f))) {
                if(value!=null)Box(Modifier.fillMaxWidth(value.coerceIn(0f,1f)).fillMaxHeight().clip(CircleShape).background(ink))
            }
        }
    }
}
@Composable private fun MonitorLine(label:String,value:String,color:Color=AksaraUnifiedGlass.primary)=
    Row(Modifier.fillMaxWidth().heightIn(min=38.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)) {
        AksaraText(label,Modifier.weight(1f),size=14f,line=19f,weight=500)
        AksaraText(value,size=14f,line=19f,weight=650,color=color,tabularNums=true)
    }

private fun CortexThermalLabel(context:Context):String = when(context.getSystemService(android.os.PowerManager::class.java)?.currentThermalStatus) {
    0 -> "Normal"; 1 -> "Light"; 2 -> "Moderate"; 3 -> "Severe"; 4 -> "Critical"; 5 -> "Emergency"; 6 -> "Shutdown"; else -> "Unknown"
}
