package dev.warden

import android.app.Application
import dev.warden.data.CrashLog
import dev.warden.data.History
import dev.warden.data.UsageStore
import dev.warden.rules.Rules
import my.aksara.look.AksaraLook
import my.aksara.look.AksaraWindows

/** Process-wide startup: rules and the history writer run whether the UI or only the VPN is alive. */
object WardenApp {
    /** Suffix of the manifest process that holds the UI and the VPN service. */
    const val PROCESS = ":warden"

    fun start(app: Application, look: () -> AksaraLook) {
        AksaraWindows().follow(app, look)
        CrashLog.install(app)
        Rules.init(app)
        History.init(app)
        UsageStore.init(app)
    }
}
