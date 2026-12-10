package my.aksara.nativeapp.feature.chat

import android.app.ActivityManager
import android.content.Context
import android.os.PowerManager

/** Do not block normal chat. Only skip optional learning work under resource pressure. */
internal object NativeResourceGovernor{
    @Volatile private var lastSampleAt=Long.MIN_VALUE
    @Volatile private var lastInterval=80L
    @Synchronized fun streamInterval(context:Context):Long {
        val now=android.os.SystemClock.elapsedRealtime()
        if(lastSampleAt==Long.MIN_VALUE||now-lastSampleAt>=2000L){
            lastInterval=if(allowExtraWork(context))32L else 80L
            lastSampleAt=now
        }
        return lastInterval
    }
    fun batteryPercent(context:Context):Int?=runCatching{
        context.getSystemService(android.os.BatteryManager::class.java)?.getIntProperty(android.os.BatteryManager.BATTERY_PROPERTY_CAPACITY)?.takeIf{it in 0..100}
    }.getOrNull()
    fun charging(context:Context):Boolean=runCatching{context.getSystemService(android.os.BatteryManager::class.java)?.isCharging==true}.getOrDefault(false)
    fun heavyWorkBatteryWarning(context:Context):Boolean=(batteryPercent(context)?:100)<20&&!charging(context)
    // The shared admission check already includes the low-battery predicate.
    fun parallelism(context:Context):Int=if(allowExtraWork(context))2 else 1
    fun allowExtraWork(context:Context):Boolean=allowWork(context,384L*1024*1024)
    fun allowModelWork(context:Context,requiredAvailableBytes:Long):Boolean=requiredAvailableBytes>0&&allowWork(context,requiredAvailableBytes)
    private fun allowWork(context:Context, minimumAvailableBytes:Long):Boolean=runCatching{
        val am=context.getSystemService(ActivityManager::class.java)
        val power=context.getSystemService(PowerManager::class.java)
        val mem=ActivityManager.MemoryInfo()
        am?.getMemoryInfo(mem)
        am!=null&&!mem.lowMemory&&mem.availMem>=minimumAvailableBytes&&!heavyWorkBatteryWarning(context)&&
            power?.isPowerSaveMode!=true&&(power?.currentThermalStatus?:PowerManager.THERMAL_STATUS_NONE)<PowerManager.THERMAL_STATUS_SEVERE
    }.getOrDefault(false)
    /** The 235 MB local embedding model needs a larger headroom than ordinary optional work. */
    fun allowEmbeddingWork(context:Context):Boolean=allowWork(context,768L*1024*1024)
}
