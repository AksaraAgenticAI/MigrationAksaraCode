package my.aksara.nativeapp.core.linux

import android.content.Context
import androidx.compose.foundation.*
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import my.aksara.nativeapp.core.design.*
import my.aksara.nativeapp.feature.chat.NativeResourceGovernor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.sp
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
    if(m==null) Text(uiLabel("Waiting for runtime readings…","Menunggu bacaan runtime…"),color=uiTextColor(AksaraUnifiedGlass.secondary),fontSize=12.sp)
    else {
        CortexMeter("Aksara App CPU",m.cpu)
        CortexMeter("Device RAM",m.memory)
        CortexMeter("Storage Usage",m.storage)
        CortexStatusLine("Available RAM",m.availableRam?.let{android.text.format.Formatter.formatFileSize(context,it)} ?: "—")
        CortexStatusLine("Free Storage",m.availableStorage?.let{android.text.format.Formatter.formatFileSize(context,it)} ?: "—")
        CortexStatusLine("Sampled",java.text.DateFormat.getTimeInstance().format(java.util.Date(m.sampledAt)))
        CortexStatusLine("Thermal Status",m.thermal)
        CortexStatusLine("Resource Governor",if(m.governor) "Normal" else "Restricted",if(m.governor) AksaraSemanticColour.success else AksaraSemanticColour.warning)
        CortexStatusLine("Runtime Uptime",if(readySince>0) android.text.format.DateUtils.formatElapsedTime(m.uptime/1000) else "—")
    }
    CortexStatusLine(uiLabel("App PSS snapshot","Bacaan PSS aplikasi"),
        appPss?.let{android.text.format.Formatter.formatFileSize(context,it)}?:uiLabel("Unavailable","Tidak tersedia"))
    HorizontalDivider(color=AksaraUnifiedGlass.edge)
    CortexStatusLine("Active Sessions",active.toString(),AksaraUnifiedGlass.primary)
    CortexStatusLine("Native ELF Loader",if(status=="Ready") "Verified" else status,AksaraSemanticColour.status(status))
    CortexStatusLine("Developer Overlay",when(overlayReady){true->"Verified";false->"Degraded";null->"Not Checked"},if(overlayReady==false) AksaraSemanticColour.warning else AksaraUnifiedGlass.primary)
}

private fun CortexThermalLabel(context:Context):String = when(context.getSystemService(android.os.PowerManager::class.java)?.currentThermalStatus) {
    0 -> "Normal"; 1 -> "Light"; 2 -> "Moderate"; 3 -> "Severe"; 4 -> "Critical"; 5 -> "Emergency"; 6 -> "Shutdown"; else -> "Unknown"
}
