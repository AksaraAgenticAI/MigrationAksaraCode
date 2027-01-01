package my.aksara.nativeapp.core.network

import android.content.Context
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.json.JSONObject
import java.util.concurrent.TimeUnit
import java.util.concurrent.CompletableFuture

/**
 * Anonymous installation identity for the Aksara gateway. The token is signed by the gateway,
 * carries no user data and is not a credential for any provider. It lets the gateway rate-limit and
 * budget per installation instead of per shared carrier IP. Minting is best effort: when the gateway
 * has authentication switched off, or is unreachable, requests proceed exactly as before.
 */
internal object InstallationToken {
    const val HEADER = "X-Aksara-Installation"
    private const val PREFS = "aksara_installation"
    private const val KEY = "token"
    private const val RETRY_AFTER_MS = 10 * 60 * 1000L
    private const val MINT_PATH = "/.netlify/functions/aksara-installation"
    @Volatile private var preferences: android.content.SharedPreferences? = null
    @Volatile private var token: String? = null
    @Volatile private var lastAttempt = 0L
    private val lock = Any()
    private var inFlight: CompletableFuture<String?>? = null
    private val mintClient by lazy {
        my.aksara.nativeapp.core.network.SharedHttp.builder().connectTimeout(8, TimeUnit.SECONDS).readTimeout(8, TimeUnit.SECONDS)
            .retryOnConnectionFailure(false).followRedirects(false).followSslRedirects(false).build()
    }

    fun install(context: Context) {
        val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        preferences = prefs
        token = prefs.getString(KEY, null)
    }

    internal fun gatewayHosts(): Set<String> =
        listOf(BackendRoutes.configuredOrigin)
            .mapNotNull { it.trimEnd('/').toHttpUrlOrNull()?.host }.toSet()

    /**
     * The cached token only. Minting is a network call and never runs on a request's path: a slow or
     * unreachable mint endpoint must not hold up chat (it did, through the lock, for up to 16 s).
     * A missing token simply means this request is served per IP, exactly as before.
     */
    fun current(): String? {
        token?.let { return it }
        refreshAsync()
        return null
    }

    /** Background callers and 401 recovery share the same mint. */
    fun refreshAsync() { beginMint() }

    private fun beginMint(): CompletableFuture<String?>? = synchronized(lock) {
        token?.let { return@synchronized CompletableFuture.completedFuture<String?>(it) }
        inFlight?.let { return@synchronized it }
        val now=System.currentTimeMillis()
        if(preferences==null || now-lastAttempt<RETRY_AFTER_MS)return@synchronized null
        lastAttempt=now
        val future=CompletableFuture<String?>()
        inFlight=future
        Thread {
            val issued=runCatching{mint()}.getOrNull()
            synchronized(lock){if(inFlight===future)inFlight=null}
            future.complete(issued)
        }.apply { isDaemon=true; name="aksara-installation" }.start()
        future
    }

    private fun mint(): String? {
        val origin = BackendRoutes.configuredOrigin.trimEnd('/')
        val request = Request.Builder().url(origin + MINT_PATH).header("Origin", origin)
            .post("{}".toRequestBody("application/json".toMediaType())).build()
        mintClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return null
            val text = response.body?.string().orEmpty()
            val issued = JSONObject(text).optString("token")
            if (!issued.startsWith("v1.") || issued.length > 200) return null
            token = issued
            preferences?.edit()?.putString(KEY, issued)?.apply()
            return issued
        }
    }

    /** What every transport does when the gateway refuses the token it [sent]: drop that one and ask for the next. */
    fun rejected(sent: String) { invalidate(sent); refreshAsync() }

    internal fun invalidate(sent: String) {
        synchronized(lock) {
            if (token == sent) { token = null; preferences?.edit()?.remove(KEY)?.apply(); lastAttempt = 0L }
        }
    }

    /** Join a background mint when the first protected request gets a 401. */
    private fun mintBlocking(): String? =
        runCatching{beginMint()?.get(20,TimeUnit.SECONDS)}.getOrNull()

    val interceptor = Interceptor { chain ->
        val request = chain.request()
        val eligible = request.header(HEADER) == null && request.url.host in gatewayHosts()
        val sent = if (eligible) current() else null
        val response: Response = chain.proceed(if (sent != null) request.newBuilder().header(HEADER, sent).build() else request)
        // A rejected or missing token (first launch, expiry, rotated secret)
        // mints once and retries once when the body can be replayed. This is
        // what makes gateway enforce mode safe to enable.
        val repeatable = request.body?.isOneShot() != true
        if (eligible && response.code == 401 && repeatable) {
            if (sent != null) invalidate(sent)
            val fresh = mintBlocking()
            if (fresh != null && fresh != sent) {
                response.close()
                return@Interceptor chain.proceed(request.newBuilder().header(HEADER, fresh).build())
            }
        }
        response
    }
}
