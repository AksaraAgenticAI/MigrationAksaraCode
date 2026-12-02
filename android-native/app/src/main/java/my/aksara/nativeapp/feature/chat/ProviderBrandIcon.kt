package my.aksara.nativeapp.feature.chat

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.ConcurrentHashMap

/**
 * Uses the provider's own website favicon as its brand mark.
 * The existing native glyph remains the offline/failed-fetch fallback.
 * Only static public favicon files are requested; no credentials or user data are sent.
 */
private object ProviderFaviconCache {
    private val urls = mapOf(
        "gemini" to "https://gemini.google.com/favicon.ico",
        "groq" to "https://groq.com/favicon.ico",
        "workers_ai" to "https://www.cloudflare.com/favicon.ico",
        "openrouter" to "https://openrouter.ai/favicon.ico",
        "sealion" to "https://sea-lion.ai/favicon.ico",
        "crowllm" to "https://crowllm.com/favicon.ico",
        "apisfreellm" to "https://apisfreellm.com/favicon.ico",
        "kilo" to "https://kilo.ai/favicon.ico",
        "ai_horde" to "https://stablehorde.net/favicon.ico"
    )
    private val bitmaps = ConcurrentHashMap<String, Bitmap>()
    private val attempted = ConcurrentHashMap.newKeySet<String>()

    fun cached(id: String): Bitmap? = bitmaps[id]
    fun url(id: String): String? = urls[id]
    fun markAttempted(id: String) { attempted.add(id) }
    fun wasAttempted(id: String): Boolean = id in attempted

    suspend fun load(id: String): Bitmap? = withContext(Dispatchers.IO) {
        val address = urls[id] ?: return@withContext null
        runCatching {
            val connection = (URL(address).openConnection() as HttpURLConnection).apply {
                connectTimeout = 2500
                readTimeout = 2500
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", "AksaraAI-ProviderIcon/1.0")
            }
            try {
                connection.connect()
                if (connection.responseCode !in 200..299) return@runCatching null
                val bytes = connection.inputStream.use { input ->
                    val output = java.io.ByteArrayOutputStream()
                    val buffer = ByteArray(8192)
                    var total = 0
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        total += count
                        if (total > 512 * 1024) return@runCatching null
                        output.write(buffer, 0, count)
                    }
                    output.toByteArray()
                }
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.also { bitmaps[id] = it }
            } finally {
                connection.disconnect()
            }
        }.getOrNull()
    }
}

@Composable
internal fun ProviderBrandIcon(id: String, modifier: Modifier = Modifier, fallbackColor: Color) {
    var bitmap by remember(id) { mutableStateOf(ProviderFaviconCache.cached(id)) }
    LaunchedEffect(id) {
        if (bitmap == null && !ProviderFaviconCache.wasAttempted(id)) {
            ProviderFaviconCache.markAttempted(id)
            bitmap = ProviderFaviconCache.load(id)
        }
    }
    if (bitmap != null) {
        Image(bitmap = bitmap!!.asImageBitmap(), contentDescription = null,
            modifier = modifier, contentScale = ContentScale.Fit)
    } else {
        AksaraIcon(ProviderIdentity.of(id)?.icon ?: "network", modifier, fallbackColor)
    }
}
