package my.aksara.nativeapp.core.network

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.conflate

/** Tells when the device starts using another network, reported by the system instead of asked for. */
internal object DeviceNetwork{
    /** Emits for each network after the one in use at the start, and when a lost connection comes back. */
    fun changes(context:Context):Flow<Unit> = callbackFlow{
        val manager=context.applicationContext.getSystemService(ConnectivityManager::class.java)
        var current:Network?=manager?.activeNetwork
        val callback=object:ConnectivityManager.NetworkCallback(){
            override fun onAvailable(network:Network){if(network!=current){current=network;trySend(Unit)}}
            override fun onLost(network:Network){if(network==current)current=null}
        }
        // Without this observer the next question still tries the providers; only the early check is missed.
        val registered=runCatching{checkNotNull(manager).registerDefaultNetworkCallback(callback)}.isSuccess
        awaitClose{if(registered)runCatching{manager?.unregisterNetworkCallback(callback)}}
    }.conflate()
}
