package my.aksara.nativeapp.core.linux

import android.content.Context
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import org.cortex.terminal.runtime.BootstrapManager
import java.io.File
import java.nio.file.Files

/**
 * Ubuntu's name servers. Android gives its programs the servers of the network in use, but programs in Ubuntu read
 * /etc/resolv.conf: written once at installation, it named the servers of that network for ever.
 */
internal object CortexGuestNetwork {
    /** The servers of the network in use, each time they change. The system reports them as soon as it is asked. */
    fun servers(context: Context): Flow<List<String>> = callbackFlow {
        val manager = context.applicationContext.getSystemService(ConnectivityManager::class.java)
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onLinkPropertiesChanged(network: Network, properties: LinkProperties) {
                trySend(properties.dnsServers.mapNotNull { it.hostAddress })
            }
        }
        val registered = runCatching { checkNotNull(manager).registerDefaultNetworkCallback(callback) }.isSuccess
        awaitClose { if (registered) runCatching { manager?.unregisterNetworkCallback(callback) } }
    }.distinctUntilChanged().conflate()

    /** Writes the servers of the network in use, unless the user made the file their own. */
    fun refresh(context: Context, root: File) {
        if (ours(File(root, "etc/resolv.conf"))) BootstrapManager.updateDnsConfiguration(context, root)
    }

    /** True for a missing file and for one the runtime wrote: name servers, then its fixed options and nothing else. */
    internal fun ours(file: File): Boolean {
        if (Files.isSymbolicLink(file.toPath())) return false
        if (!file.exists()) return true
        if (!file.isFile || file.length() > 4096) return false
        val lines = runCatching { file.readText() }.getOrNull()?.trimEnd('\n')?.lines() ?: return false
        return lines.last() == "options timeout:1 attempts:2" && lines.size > 1 && lines.dropLast(1).all { it.startsWith("nameserver ") }
    }
}
