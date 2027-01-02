package my.aksara.nativeapp.core.network

import android.content.Context
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.json.JSONObject
import android.os.SystemClock
import java.util.concurrent.TimeUnit
import java.util.concurrent.CompletableFuture

/**
 * Anonymous installation identity for the Aksara gateway. It carries no user data and is not a credential for any provider. It lets
 * the gateway limit and budget per phone instead of per shared carrier address, and lets one phone be refused without the others.
 *
 * [DeviceRegistration] holds a key of the phone's secure hardware and gets access for an hour at a time. A gateway from before that
 * still gives the older signed token. Both are best effort: when the gateway has authentication switched off, or is unreachable,
 * requests proceed exactly as before.
 */
internal object InstallationToken {
    const val HEADER = "X-Aksara-Installation"
    private const val PREFS = "aksara_installation"
    private const val KEY = "token"
    private const val RETRY_AFTER_MS = 10 * 60 * 1000L
    /** Asked for anew this long before it ends, so that no request meets the end. */
    private const val RENEW_BEFORE_SECONDS = 10 * 60L
    /** How long a request waits for the access that is on its way when there is none yet: just after installation or a long pause. */
    private const val FIRST_WAIT_MS = 1_500L
    /** How long a request the gateway has refused waits before the answer is left to the other routes. */
    private const val REFUSED_WAIT_MS = 6_000L
    private const val MINT_PATH = "/.netlify/functions/aksara-installation"
    @Volatile private var preferences: android.content.SharedPreferences? = null
    @Volatile private var registration: DeviceRegistration? = null
    /** The newest access and the one before it, which a request may already carry. */
    @Volatile private var sessions: List<DeviceRegistration.Session> = emptyList()
    /** The token of a gateway, or of an installation, from before registration. */
    @Volatile private var older: String? = null
    @Volatile private var lastAttempt = 0L
    private val lock = Any()
    private var inFlight: CompletableFuture<String?>? = null
    private val mintClient by lazy {
        my.aksara.nativeapp.core.network.SharedHttp.builder().connectTimeout(8, TimeUnit.SECONDS).readTimeout(8, TimeUnit.SECONDS)
            .retryOnConnectionFailure(false).followRedirects(false).followSslRedirects(false).build()
    }

    fun install(context: Context) {
        if (registration != null) return
        val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        install(prefs, DeviceRegistration(prefs, AndroidDeviceKeys, { SystemClock.elapsedRealtime() / 1000 }, ::ask))
    }
    internal fun install(prefs: android.content.SharedPreferences, device: DeviceRegistration, hosts: Set<String> = emptySet()) = synchronized(lock) {
        preferences = prefs; older = prefs.getString(KEY, null); registration = device; testHosts = hosts
        sessions = emptyList(); inFlight = null; lastAttempt = 0L
    }
    private var testHosts: Set<String> = emptySet()

    internal fun gatewayHosts(): Set<String> = testHosts +
        listOf(BackendRoutes.configuredOrigin)
            .mapNotNull { it.trimEnd('/').toHttpUrlOrNull()?.host }.toSet()

    /**
     * What is at hand only. Renewing is a network call in the background: a slow or unreachable gateway
     * must not hold up chat (it did, through the lock, for up to 16 s). [interceptor] says how long it may.
     */
    fun current(): String? {
        val session = sessions.firstOrNull()?.takeIf { it.fresh() }
        if (session == null || !session.fresh(RENEW_BEFORE_SECONDS)) refreshAsync()
        return session?.token ?: older
    }

    /** Background callers and 401 recovery share the same renewal. */
    fun refreshAsync() { beginMint() }

    private fun beginMint(): CompletableFuture<String?>? = synchronized(lock) {
        sessions.firstOrNull()?.takeIf { it.fresh(RENEW_BEFORE_SECONDS) }?.let { return@synchronized CompletableFuture.completedFuture<String?>(it.token) }
        inFlight?.let { return@synchronized it }
        val now=System.currentTimeMillis()
        if(registration==null || now-lastAttempt in 0 until RETRY_AFTER_MS)return@synchronized null
        lastAttempt=now
        val future=CompletableFuture<String?>()
        inFlight=future
        Thread {
            val issued=runCatching{connect()}.getOrNull()
            synchronized(lock){if(inFlight===future)inFlight=null}
            future.complete(issued)
        }.apply { isDaemon=true; name="aksara-installation" }.start()
        future
    }

    private fun connect(): String? {
        val outcome = registration?.connect()
        synchronized(lock) {
            when (outcome) {
                is DeviceRegistration.Outcome.Ready -> {
                    sessions = (listOf(outcome.session) + sessions).take(2)
                    keepOlder(null)
                }
                // One that still works stays: a new one each time would be a new phone each time.
                is DeviceRegistration.Outcome.Older -> if (older == null) keepOlder(outcome.token)
                DeviceRegistration.Outcome.Ended -> { sessions = emptyList(); keepOlder(null) }
                else -> Unit
            }
            return sessions.firstOrNull()?.takeIf { it.fresh() }?.token ?: older
        }
    }
    private fun keepOlder(token: String?) {
        older = token
        preferences?.edit()?.apply { if (token == null) remove(KEY) else putString(KEY, token) }?.apply()
    }

    private fun ask(body: JSONObject): DeviceRegistration.Reply? = runCatching {
        val origin = BackendRoutes.configuredOrigin.trimEnd('/')
        val request = Request.Builder().url(origin + MINT_PATH).header("Origin", origin)
            .post(body.toString().toRequestBody("application/json".toMediaType())).build()
        mintClient.newCall(request).execute().use { response ->
            val source = response.body?.source() ?: return null
            if (source.request(16_385)) return null
            DeviceRegistration.Reply(response.code, JSONObject(source.readUtf8()))
        }
    }.getOrNull()

    /** What every transport does when the gateway refuses the token it [sent]: drop that one and ask for the next. */
    fun rejected(sent: String) { invalidate(sent); refreshAsync() }

    internal fun invalidate(sent: String) {
        synchronized(lock) {
            if (sessions.firstOrNull()?.token == sent) { sessions = emptyList(); lastAttempt = 0L }
            if (older == sent) { keepOlder(null); lastAttempt = 0L }
        }
    }

    /** Part of deleting everything on this phone: its key is ended at the gateway when that can be reached, and removed here in any case. */
    fun erase() {
        registration?.erase()
        synchronized(lock) { sessions = emptyList(); keepOlder(null); lastAttempt = 0L }
    }

    /** Joins the renewal in the background. It goes on by itself when this request no longer waits for it. */
    private fun awaitToken(milliseconds: Long): String? =
        runCatching{beginMint()?.get(milliseconds,TimeUnit.MILLISECONDS)}.getOrNull()

    /** The request as it leaves: with the proof that belongs to its token, made for this request alone. */
    internal fun proven(request: Request): Request {
        val token = request.header(HEADER) ?: return request
        if (request.url.host !in gatewayHosts() || request.body?.isOneShot() == true) return request
        return sessions.firstOrNull { it.token == token }?.let { DeviceRegistration.signed(request, it) } ?: request
    }
    private fun Request.with(token: String) = proven(newBuilder().header(HEADER, token).build())

    val interceptor = Interceptor { chain ->
        val request = chain.request()
        val eligible = request.header(HEADER) == null && request.url.host in gatewayHosts()
        val sent = if (eligible) current() ?: awaitToken(FIRST_WAIT_MS) else null
        val response: Response = chain.proceed(if (sent != null) request.with(sent) else request)
        // A rejected or missing token (first launch, expiry, rotated secret)
        // renews once and retries once when the body can be replayed. This is
        // what makes gateway enforce mode safe to enable.
        val repeatable = request.body?.isOneShot() != true
        if (eligible && response.code == 401 && repeatable) {
            if (sent != null) invalidate(sent)
            val fresh = awaitToken(REFUSED_WAIT_MS)
            if (fresh != null && fresh != sent) {
                response.close()
                return@Interceptor chain.proceed(request.with(fresh))
            }
        }
        response
    }
}
