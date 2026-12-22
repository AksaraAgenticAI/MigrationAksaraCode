package my.aksara.nativeapp.core.network

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged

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

    /** Whether a large download may run now: the network reaches the Internet and Data Saver does not hold it back.
     * Every change is delivered, so a short loss is not missed. */
    fun downloadable(context:Context):Flow<Boolean> = callbackFlow{
        val app=context.applicationContext
        val manager=app.getSystemService(ConnectivityManager::class.java)
        var capabilities=manager?.getNetworkCapabilities(manager.activeNetwork)
        fun publish(){
            val saver=manager?.restrictBackgroundStatus==ConnectivityManager.RESTRICT_BACKGROUND_STATUS_ENABLED
            trySend(capabilities?.let{it.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)&&
                (!saver||it.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED))}==true)
        }
        val callback=object:ConnectivityManager.NetworkCallback(){
            override fun onCapabilitiesChanged(network:Network,value:NetworkCapabilities){capabilities=value;publish()}
            override fun onLost(network:Network){capabilities=null;publish()}
        }
        val dataSaver=object:BroadcastReceiver(){override fun onReceive(context:Context,intent:Intent){publish()}}
        publish()
        val registered=runCatching{checkNotNull(manager).registerDefaultNetworkCallback(callback)}.isSuccess
        // Without the observer nothing would ever end the wait, so let the transfer itself report the network.
        if(!registered)trySend(true)
        app.registerReceiver(dataSaver,IntentFilter(ConnectivityManager.ACTION_RESTRICT_BACKGROUND_CHANGED))
        awaitClose{
            if(registered)runCatching{manager?.unregisterNetworkCallback(callback)}
            app.unregisterReceiver(dataSaver)
        }
    }.distinctUntilChanged()
}
