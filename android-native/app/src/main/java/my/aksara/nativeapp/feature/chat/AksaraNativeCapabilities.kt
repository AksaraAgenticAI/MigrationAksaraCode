package my.aksara.nativeapp.feature.chat

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.BatteryManager
import android.os.PowerManager
import android.os.Process
import android.os.StatFs
import android.os.SystemClock
import androidx.compose.foundation.layout.*
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import androidx.compose.runtime.*
import my.aksara.nativeapp.core.design.*
import java.io.File
import java.nio.file.Files
import java.util.Locale

/** Explorer exposes only the existing app-private Linux workspace.
 * Never walk symlinks, the Linux rootfs, or Android private application data. */
internal object WorkspaceExplorerPolicy {
    data class Entry(val name: String, val directory: Boolean, val bytes: Long)
    fun resolve(root: File, parts: List<String>): File {
        require(parts.size <= 32)
        require(!Files.isSymbolicLink(root.toPath()))
        val boundary = root.canonicalFile
        var current = boundary
        for (part in parts) {
            require(part.isNotBlank() && part != "." && part != ".." && '/' !in part && '\\' !in part && '\u0000' !in part)
            current = File(current, part)
            require(!Files.isSymbolicLink(current.toPath()))
            require(current.canonicalFile.toPath().startsWith(boundary.toPath()))
        }
        require(current.isDirectory)
        return current
    }
    fun list(root: File, parts: List<String>): List<Entry> {
        val directory = resolve(root, parts)
        val rows = ArrayList<Entry>()
        Files.newDirectoryStream(directory.toPath()).use { stream ->
            for (path in stream) {
                if (rows.size >= 200) break
                val attrs = runCatching {
                    Files.readAttributes(path, java.nio.file.attribute.BasicFileAttributes::class.java,
                        java.nio.file.LinkOption.NOFOLLOW_LINKS)
                }.getOrNull() ?: continue
                if (!attrs.isDirectory && !attrs.isRegularFile) continue
                rows.add(Entry(path.fileName.toString(), attrs.isDirectory, if (attrs.isDirectory) 0L else attrs.size()))
            }
        }
        return rows.sortedWith(compareByDescending<Entry> { it.directory }.thenBy { it.name.lowercase(Locale.ROOT) })
    }
}

private fun bytesLabel(n: Long): String = String.format(Locale.ROOT, "%.1f MiB", n / 1048576.0)

/** OS-reported measurements only. This is not a device-wide process/CPU profiler. */
internal object AksaraRuntimeSampler {
    data class Sample(val memory: String, val storage: String, val heap: String,
        val thermal: String, val battery: String, val network: String, val cpuMs: Long, val elapsedMs: Long,
        val pssKiB:Long?=null,val rxBytes:Long?=null,val txBytes:Long?=null)
    fun sample(context: Context): Sample {
        val am = requireNotNull(context.getSystemService(ActivityManager::class.java))
        val mem = ActivityManager.MemoryInfo().also { am.getMemoryInfo(it) }
        val storage = StatFs(context.filesDir.absolutePath)
        val runtime = Runtime.getRuntime()
        val pm = requireNotNull(context.getSystemService(PowerManager::class.java))
        val thermal = when (pm.currentThermalStatus) {
            PowerManager.THERMAL_STATUS_NONE -> "Normal"
            PowerManager.THERMAL_STATUS_LIGHT -> "Ringan"
            PowerManager.THERMAL_STATUS_MODERATE -> "Sederhana"
            PowerManager.THERMAL_STATUS_SEVERE -> "Teruk"
            PowerManager.THERMAL_STATUS_CRITICAL -> "Kritikal"
            PowerManager.THERMAL_STATUS_EMERGENCY -> "Kecemasan"
            PowerManager.THERMAL_STATUS_SHUTDOWN -> "Shutdown"
            else -> "Unavailable"
        }
        val batteryIntent = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val level = batteryIntent?.getIntExtra(BatteryManager.EXTRA_LEVEL,-1) ?: -1
        val scale = batteryIntent?.getIntExtra(BatteryManager.EXTRA_SCALE,-1) ?: -1
        val temperature = batteryIntent?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE,Int.MIN_VALUE) ?: Int.MIN_VALUE
        val battery = if (level >= 0 && scale > 0) "${level * 100 / scale}%" else "Unavailable"
        val cm = requireNotNull(context.getSystemService(ConnectivityManager::class.java))
        val network = cm.getNetworkCapabilities(cm.activeNetwork)
        val transport = when {
            network == null -> "No active network"
            network.hasTransport(NetworkCapabilities.TRANSPORT_VPN) -> "VPN"
            network.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "Wi-Fi"
            network.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "Selular"
            network.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "Ethernet"
            else -> "Rangkaian lain"
        }
        return Sample(bytesLabel(mem.availMem)+" tersedia / "+bytesLabel(mem.totalMem),
            bytesLabel(storage.availableBytes)+" tersedia / "+bytesLabel(storage.totalBytes),
            bytesLabel(runtime.totalMemory()-runtime.freeMemory())+" / "+bytesLabel(runtime.maxMemory()),
            thermal, battery + if (temperature != Int.MIN_VALUE) " · ${temperature / 10.0} °C (bateri)" else "",
            transport, Process.getElapsedCpuTime(), SystemClock.elapsedRealtime(),
            android.os.Debug.getPss().takeIf{it>=0},
            android.net.TrafficStats.getUidRxBytes(Process.myUid()).takeIf{it>=0},
            android.net.TrafficStats.getUidTxBytes(Process.myUid()).takeIf{it>=0})
    }
    fun processCpuPercent(previous: Sample?, current: Sample): Double? {
        if (previous == null) return null
        val wall = current.elapsedMs - previous.elapsedMs
        val cpu = current.cpuMs - previous.cpuMs
        if (wall <= 0 || cpu < 0) return null
        return cpu * 100.0 / wall
    }
}
