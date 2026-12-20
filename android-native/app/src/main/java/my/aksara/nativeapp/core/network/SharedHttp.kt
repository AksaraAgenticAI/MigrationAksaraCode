package my.aksara.nativeapp.core.network

import okhttp3.Dispatcher
import okhttp3.OkHttpClient

/**
 * One connection pool and dispatcher for the whole app. Individual subsystems keep their own
 * timeouts, redirect and DNS policy by deriving from [builder]; they no longer each create a private
 * pool, thread set and TLS session cache.
 */
internal object SharedHttp {
    val base: OkHttpClient by lazy {
        OkHttpClient.Builder()
            // Streaming chat holds a call open for minutes; do not let unrelated lookups queue behind it.
            .dispatcher(Dispatcher().apply { maxRequests = 64; maxRequestsPerHost = 16 })
            .build()
    }

    fun builder(): OkHttpClient.Builder = base.newBuilder()
}
