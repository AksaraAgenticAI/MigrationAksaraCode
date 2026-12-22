package my.aksara.nativeapp.core.network

import java.io.IOException
import okhttp3.Call
import okhttp3.Dispatcher
import okhttp3.EventListener
import okhttp3.OkHttpClient
import okhttp3.Request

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

/**
 * Whether anything of a request left the device. A failure before that point, whatever its type (no address, a
 * connect timeout, a failed secure handshake), certainly produced no answer, so another route may be asked.
 */
internal class Dispatch {
    @Volatile private var watched = false
    @Volatile private var sent = false
    /** False as well when nobody watched the call: unknown is not proof. */
    val neverSent get() = watched && !sent
    open class Listener : EventListener() {
        override fun callStart(call: Call) { call.request().tag(Dispatch::class.java)?.watched = true }
        override fun requestHeadersStart(call: Call) { call.request().tag(Dispatch::class.java)?.sent = true }
    }
    companion object {
        fun track(request: Request): Request = request.newBuilder().tag(Dispatch::class.java, Dispatch()).build()
        fun neverSent(call: Call) = !call.isCanceled() && call.request().tag(Dispatch::class.java)?.neverSent == true
    }
}
/** Marks a failure whose request never left the device. The original failure is its cause. */
internal class NeverSentException(cause: IOException) : IOException(cause.message, cause)
