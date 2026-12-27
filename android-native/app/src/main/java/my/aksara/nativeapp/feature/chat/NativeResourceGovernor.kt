package my.aksara.nativeapp.feature.chat

import android.app.ActivityManager
import android.content.Context
import android.content.BroadcastReceiver
import android.content.ComponentCallbacks2
import android.content.Intent
import android.content.IntentFilter
import android.content.res.Configuration
import android.os.Build
import android.os.PowerManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.shareIn
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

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

    private val observerScope by lazy { CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate) }
    /** One sample of the device: [extraWork] also respects the battery, [effects] never does. */
    private data class Sample(val extraWork:Boolean,val effects:Boolean)
    private var shared:SharedFlow<Sample>? = null

    /** One application-context observer for all active UI collectors. Stop and
     * discard the last sample when nobody is subscribed; resume samples afresh. */
    fun observeExtraWork(context:Context):Flow<Boolean> = samples(context).map { it.extraWork }.distinctUntilChanged()
    /** For effects with their own setting: only memory pressure and heat may pause them. */
    fun observeEffects(context:Context):Flow<Boolean> = samples(context).map { it.effects }.distinctUntilChanged()

    @Synchronized private fun samples(context:Context):Flow<Sample> {
        shared?.let { return it }
        val app=context.applicationContext
        return resourceEvents(app).shareIn(observerScope,
            SharingStarted.WhileSubscribed(stopTimeoutMillis=0,replayExpirationMillis=0),
            replay=1).also { shared=it }
    }

    /** Optional UI motion samples on resume and resource changes, not a short polling loop. */
    private fun resourceEvents(app:Context):Flow<Sample> =
        callbackFlow<Unit> {
            val receiver=object:BroadcastReceiver(){
                override fun onReceive(context:Context?,intent:Intent?){trySend(Unit)}
            }
            val filter=IntentFilter().apply {
                addAction(Intent.ACTION_BATTERY_CHANGED)
                addAction(Intent.ACTION_POWER_CONNECTED)
                addAction(Intent.ACTION_POWER_DISCONNECTED)
                addAction(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED)
            }
            val power=app.getSystemService(PowerManager::class.java)
            val thermal=PowerManager.OnThermalStatusChangedListener { trySend(Unit) }
            val memory=object:ComponentCallbacks2 {
                override fun onConfigurationChanged(newConfig:Configuration){trySend(Unit)}
                override fun onLowMemory(){trySend(Unit)}
                override fun onTrimMemory(level:Int){trySend(Unit)}
            }
            val receiverRegistered=runCatching {
                if(Build.VERSION.SDK_INT>=33) app.registerReceiver(receiver,filter,Context.RECEIVER_NOT_EXPORTED)
                else app.registerReceiver(receiver,filter)
            }.isSuccess
            val thermalRegistered=runCatching {
                power?.addThermalStatusListener(app.mainExecutor,thermal)
                power!=null
            }.getOrDefault(false)
            val memoryRegistered=runCatching { app.registerComponentCallbacks(memory) }.isSuccess
            trySend(Unit)
            awaitClose {
                if(receiverRegistered)runCatching { app.unregisterReceiver(receiver) }
                if(thermalRegistered)runCatching { power?.removeThermalStatusListener(thermal) }
                if(memoryRegistered)runCatching { app.unregisterComponentCallbacks(memory) }
            }
        }.conflate().map { withContext(Dispatchers.IO){Sample(allowExtraWork(app),allowEffects(app))} }.distinctUntilChanged()

    /** The same memory and thermal limits as other optional work, without its battery limits. */
    fun allowEffects(context:Context):Boolean=hasHeadroom(context,384L*1024*1024)
    /** Android itself reports low memory or severe heat. Neither the battery nor a fixed amount of free memory counts. */
    fun critical(context:Context):Boolean=!hasHeadroom(context,0L)

    private fun allowWork(context:Context, minimumAvailableBytes:Long):Boolean=hasHeadroom(context,minimumAvailableBytes)&&
        !heavyWorkBatteryWarning(context)&&runCatching{context.getSystemService(PowerManager::class.java)?.isPowerSaveMode!=true}.getOrDefault(false)

    private fun hasHeadroom(context:Context, minimumAvailableBytes:Long):Boolean=runCatching{
        val am=context.getSystemService(ActivityManager::class.java)
        val power=context.getSystemService(PowerManager::class.java)
        val mem=ActivityManager.MemoryInfo()
        am?.getMemoryInfo(mem)
        am!=null&&!mem.lowMemory&&mem.availMem>=minimumAvailableBytes&&
            (power?.currentThermalStatus?:PowerManager.THERMAL_STATUS_NONE)<PowerManager.THERMAL_STATUS_SEVERE
    }.getOrDefault(false)
    /** The 235 MB local embedding model needs a larger headroom than ordinary optional work. */
    fun allowEmbeddingWork(context:Context):Boolean=allowWork(context,768L*1024*1024)
}
