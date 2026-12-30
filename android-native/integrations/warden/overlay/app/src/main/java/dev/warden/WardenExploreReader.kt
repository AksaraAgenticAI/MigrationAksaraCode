package dev.warden

import dev.warden.engine.Engine
import dev.warden.rules.Blocklists
import dev.warden.rules.Rules

/** Only the current protection/rule aggregates: not connection logs, domains, IPs or application history. */
object WardenExploreReader {
    fun read(): String {
        val states=Blocklists.states.value.values
        return "Protection running: ${Engine.running.value}\nEncrypted DNS active: ${Engine.dnsEncrypted.value}\n"+
            "Enabled blocklists: ${states.count{it.enabled}}\nLoaded rule entries: ${states.filter{it.enabled}.sumOf{it.entries.toLong()}}\n"+
            "Custom domain rules: ${Rules.domains.value.size}\nCurrent status and aggregate configuration only; individual connection logs are not read."
    }
}
