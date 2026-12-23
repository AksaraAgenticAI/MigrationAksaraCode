package my.aksara.nativeapp

import android.app.Application
import android.os.Build
import android.webkit.WebView
import androidx.work.Configuration
import androidx.work.ListenableWorker
import androidx.work.WorkerFactory
import androidx.work.WorkerParameters
import android.content.Context
import dev.warden.WardenApp
import java.io.File
import com.aryan.reader.MyApplication as ReaderApp
import org.schabi.newpipe.App as NewPipeApp

/**
 * Integrated apps run in their own processes, and each needs its own process-wide setup. Aksara's
 * main process starts none of it, so opening Aksara costs the same with or without them.
 */
class AksaraApplication : Application(), Configuration.Provider {
    override fun onCreate() {
        super.onCreate()
        val process = processSuffix()
        // Two processes may not share one WebView data directory.
        if (process.isNotEmpty() && Build.VERSION.SDK_INT >= 28) WebView.setDataDirectorySuffix(process.drop(1))
        when (process) {
            WardenApp.PROCESS -> WardenApp.start(this)
            NewPipeApp.PROCESS -> NewPipeApp.start(this)
            ReaderApp.PROCESS -> ReaderApp.start(this)
        }
    }

    /**
     * WorkManager runs every job in the main process. A job of an integrated app needs that app's
     * setup first, and only then: Aksara's own jobs are made the default way.
     */
    override val workManagerConfiguration: Configuration by lazy {
        Configuration.Builder().setWorkerFactory(object : WorkerFactory() {
            override fun createWorker(context: Context, name: String, parameters: WorkerParameters): ListenableWorker? {
                when {
                    name.startsWith("org.schabi.newpipe.") -> NewPipeApp.start(this@AksaraApplication)
                    name.startsWith("com.aryan.reader.") -> ReaderApp.start(this@AksaraApplication)
                }
                return null
            }
        }).build()
    }

    /** The part of the process name after the package: ":warden", or empty in the main process. */
    private fun processSuffix(): String {
        val name = if (Build.VERSION.SDK_INT >= 28) getProcessName()
        else File("/proc/self/cmdline").readText().substringBefore('\u0000')
        return name.removePrefix(packageName)
    }
}
