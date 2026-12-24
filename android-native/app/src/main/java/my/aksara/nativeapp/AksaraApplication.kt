package my.aksara.nativeapp

import android.os.Build
import android.webkit.WebView
import androidx.work.Configuration
import androidx.work.ListenableWorker
import androidx.work.WorkerFactory
import androidx.work.WorkerParameters
import android.content.Context
import acr.browser.lightning.BrowserApp
import com.mochyy.mochymusic.host.MochyHostApplication
import my.aksara.nativeapp.core.design.browserLook
import my.aksara.nativeapp.core.design.streamLook
import dagger.hilt.android.HiltAndroidApp
import dev.warden.WardenApp
import java.io.File
import com.mochyy.mochymusic.App as MochyApp
import org.schabi.newpipe.App as NewPipeApp

/**
 * Integrated apps run in their own processes, and each needs its own process-wide setup. Aksara's
 * main process starts none of it, so opening Aksara costs the same with or without them.
 *
 * Android hands this one object to every process as the application context. Its base class gives
 * Mochy's process Mochy's own folders and is plain Android everywhere else. It is also Hilt's root:
 * the graph holds only Mochy's bindings, and none of them is created before Mochy asks for it.
 */
@HiltAndroidApp
class AksaraApplication : MochyHostApplication(), Configuration.Provider {
    override fun onCreate() {
        super.onCreate()
        val process = processSuffix()
        if (process == BrowserApp.INCOGNITO_PROCESS) BrowserApp.forgetIncognito(this)
        // Two processes may not share one WebView data directory.
        if (process.isNotEmpty() && Build.VERSION.SDK_INT >= 28) WebView.setDataDirectorySuffix(process.drop(1))
        when (process) {
            WardenApp.PROCESS -> WardenApp.start(this)
            NewPipeApp.PROCESS -> NewPipeApp.start(this,{streamLook(this)})
            MochyApp.PROCESS -> MochyApp.start(this)
            BrowserApp.PROCESS -> BrowserApp.start(this, incognito = false) { browserLook(this) }
            BrowserApp.INCOGNITO_PROCESS -> BrowserApp.start(this, incognito = true) { browserLook(this) }
        }
    }

    /**
     * WorkManager runs every job in the main process. A job of an integrated app needs that app's
     * setup first, and only then: Aksara's own jobs are made the default way. Mochy has no jobs
     * here. Its folders are its own, so a WorkManager started there would be a second one.
     */
    override val workManagerConfiguration: Configuration by lazy {
        check(!processSuffix().startsWith(MochyApp.PROCESS)) { "WorkManager does not run in Mochy's process" }
        Configuration.Builder().setWorkerFactory(object : WorkerFactory() {
            override fun createWorker(context: Context, name: String, parameters: WorkerParameters): ListenableWorker? {
                when {
                    name.startsWith("org.schabi.newpipe.") -> NewPipeApp.start(this@AksaraApplication,{streamLook(this@AksaraApplication)})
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
