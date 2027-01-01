package my.aksara.nativeapp

import acr.browser.lightning.BrowserApp
import android.content.Context
import android.os.Build
import android.webkit.WebView
import androidx.work.Configuration
import androidx.work.ListenableWorker
import androidx.work.WorkerFactory
import androidx.work.WorkerParameters
import app.concat.editor.ConcatApplication
import com.mochyy.mochymusic.App as MochyApp
import com.mochyy.mochymusic.host.MochyHostApplication
import dagger.hilt.android.HiltAndroidApp
import dev.warden.WardenApp
import java.io.File
import my.aksara.nativeapp.core.apps.AppExits
import my.aksara.nativeapp.core.apps.AppPresence
import my.aksara.nativeapp.core.apps.HiddenMemory
import my.aksara.nativeapp.core.design.AppLanguage
import my.aksara.nativeapp.core.design.integratedLook
import my.aksara.nativeapp.core.design.migrateRetiredAppearanceSwatches
import my.aksara.nativeapp.feature.backup.RestoreRecovery
import my.aksara.nativeapp.feature.dashboard.IslandInApps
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
        if(processSuffix().isEmpty()) {
            RestoreRecovery.start(this)
            // A module can cold-start the owner via IPC without opening MainActivity.
            // Do not write over an incomplete rollback; recovery migrates after it succeeds.
            if(RestoreRecovery.state.value==RestoreRecovery.State.READY)
                migrateRetiredAppearanceSwatches(this)
        }
        AppExits.follow(baseContext)
        // Before any other start-up: Mochy's process has folders of its own, and the language is Aksara's.
        AppLanguage.follow(baseContext)
        AppPresence.follow(this, baseContext)
        val process = processSuffix()
        if (process == BrowserApp.INCOGNITO_PROCESS) BrowserApp.forgetIncognito(this)
        // Two processes may not share one WebView data directory.
        if (process.isNotEmpty() && Build.VERSION.SDK_INT >= 28) WebView.setDataDirectorySuffix(process.drop(1))
        if (process.isEmpty()) HiddenMemory.follow(this)
        when (process) {
            ConcatApplication.PROCESS -> ConcatApplication.start(this) { integratedLook(this) }
            WardenApp.PROCESS -> WardenApp.start(this) { integratedLook(this) }
            NewPipeApp.PROCESS -> NewPipeApp.start(this,{integratedLook(this)})
            // Mochy's process has folders of its own; Aksara's appearance is read from Aksara's.
            MochyApp.PROCESS -> MochyApp.start(this) { integratedLook(baseContext) }
            BrowserApp.PROCESS -> BrowserApp.start(this, incognito = false) { integratedLook(this) }
            BrowserApp.INCOGNITO_PROCESS -> BrowserApp.start(this, incognito = true) { integratedLook(this) }
        }
        when (process) {
            ConcatApplication.PROCESS -> island("editor")
            WardenApp.PROCESS -> island("firewall")
            NewPipeApp.PROCESS -> island("streaming")
            MochyApp.PROCESS -> island("music")
            BrowserApp.PROCESS, BrowserApp.INCOGNITO_PROCESS -> island("browser")
        }
    }

    /** The Dynamic Island inside the app of this process. Aksara's own window has its own. */
    private fun island(module: String) = registerActivityLifecycleCallbacks(IslandInApps(baseContext, module))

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
                    name.startsWith("org.schabi.newpipe.") -> NewPipeApp.start(this@AksaraApplication,{integratedLook(this@AksaraApplication)})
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
