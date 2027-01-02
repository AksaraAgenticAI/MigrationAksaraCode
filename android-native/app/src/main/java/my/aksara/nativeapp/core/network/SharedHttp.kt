package my.aksara.nativeapp.core.network

import java.io.IOException
import okhttp3.Call
import okhttp3.Dispatcher
import okhttp3.EventListener
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Request
import my.aksara.nativeapp.core.design.appText

/**
 * One connection pool and dispatcher for the whole app. Individual subsystems keep their own
 * timeouts, redirect and DNS policy by deriving from [builder]; they no longer each create a private
 * pool, thread set and TLS session cache.
 */
internal object SharedHttp {
    /** Aksara's gateway writes its own messages in the app's language. No other server is told it. */
    private val gatewayLanguage = Interceptor { chain ->
        val request = chain.request()
        chain.proceed(if (request.url.host !in InstallationToken.gatewayHosts()) request
            // Voice brings its token itself; what it sends is proven here.
            else InstallationToken.proven(request.newBuilder().header("Accept-Language", appText("en", "ms")).build()))
    }
    val base: OkHttpClient by lazy {
        OkHttpClient.Builder()
            // Streaming chat holds a call open for minutes; do not let unrelated lookups queue behind it.
            .dispatcher(Dispatcher().apply { maxRequests = 64; maxRequestsPerHost = 16 })
            .addInterceptor(gatewayLanguage)
            .build()
    }

    fun builder(): OkHttpClient.Builder = base.newBuilder()

    /** Idle connections of the network the device left can look open and still lead nowhere. Calls in flight are untouched. */
    fun networkChanged() = base.connectionPool.evictAll()
}

/**
 * Whether a complete request left the device. A failure before that point, whatever its type (no address, a
 * connect timeout, a failed secure handshake, a pooled connection that died while the question was being written),
 * certainly produced no answer, so another route may be asked.
 */
internal class Dispatch {
    @Volatile private var watched = false
    @Volatile private var sent = false
    /** False as well when nobody watched the call: unknown is not proof. */
    val neverSent get() = watched && !sent
    open class Listener : EventListener() {
        // Final: a listener that replaced one of these would make every delivered request look unsent, and repeatable.
        final override fun callStart(call: Call) { call.request().tag(Dispatch::class.java)?.watched = true }
        // A server cannot act on a request with a body until it has the whole body.
        final override fun requestHeadersEnd(call: Call, request: Request) { if (request.body == null) mark(call) }
        final override fun requestBodyEnd(call: Call, byteCount: Long) = mark(call)
        /** The complete request has left the device. */
        protected open fun delivered() = Unit
        private fun mark(call: Call) { call.request().tag(Dispatch::class.java)?.sent = true; delivered() }
    }
    companion object {
        fun track(request: Request): Request = request.newBuilder().tag(Dispatch::class.java, Dispatch()).build()
        fun neverSent(call: Call) = !call.isCanceled() && call.request().tag(Dispatch::class.java)?.neverSent == true
    }
}
/** Marks a failure whose request never left the device completely. The original failure is its cause. */
internal class NeverSentException(cause: IOException) : IOException(cause.message, cause)
