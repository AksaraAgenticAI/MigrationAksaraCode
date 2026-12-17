package my.aksara.engine.localinference

import android.app.ActivityManager
import android.content.Context
import android.os.PowerManager
import java.io.File

/** Native Android resource probe. Does not depend on Ubuntu/Cortex, network,
 * microphone or storage permissions. Missing thermal telemetry fails closed. */
object AndroidLocalInference {
    fun privateModelRoot(context: Context): File =
        File(context.applicationContext.noBackupFilesDir, "local-models-v1").canonicalFile

    fun resources(context: Context): LocalResourceSnapshot {
        val app = context.applicationContext
        val memory = ActivityManager.MemoryInfo()
        val manager = app.getSystemService(ActivityManager::class.java)
        if (manager == null) return LocalResourceSnapshot(0, true, null, 0)
        manager.getMemoryInfo(memory)
        val thermal = runCatching { app.getSystemService(PowerManager::class.java)?.currentThermalStatus }.getOrNull()
        return LocalResourceSnapshot(memory.availMem, memory.lowMemory || memory.availMem <= memory.threshold,
            thermal, Runtime.getRuntime().availableProcessors())
    }

    suspend fun configure(context: Context,chatTrial:Boolean=false) {
        val app = context.applicationContext
        CpuLocalInferenceEngine.configure(privateModelRoot(app),chatTrial) { resources(app) }
    }

    fun modelStore(context: Context): LocalModelStore = LocalModelStore(privateModelRoot(context))
}
