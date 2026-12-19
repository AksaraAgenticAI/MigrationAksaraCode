package my.aksara.nativeapp.feature.chat

import android.net.Uri
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import my.aksara.nativeapp.core.network.awaitBoundedText
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.IOException
import java.net.InetAddress
import java.util.concurrent.TimeUnit

internal enum class AksaraStreamProvider(val label: String) {
    RADIO_BROWSER("Radio Browser"), CCMIXTER("ccMixter"), ARCHIVE("Internet Archive"), OPENVERSE("Openverse"), INCOMPETECH("Incompetech")
}

internal data class AksaraStreamTrack(
    val id: String,
    val title: String,
    val artist: String,
    val album: String?,
    val artworkUrl: String?,
    val streamUrl: String,
    val provider: AksaraStreamProvider,
    val durationMs: Long?,
    val capability: String,
    val attribution: String?,
    val licenseUrl: String?,
    val sourceUrl: String? = null
) {
    fun toMediaItem(): MediaItem {
        val metadata = MediaMetadata.Builder()
            .setTitle(title)
            .setArtist(artist)
            .apply {
                attribution?.let { setDescription(it) }
                album?.let { setAlbumTitle(it) }
                artworkUrl?.let { setArtworkUri(Uri.parse(it)) }
            }
            .build()
        return MediaItem.Builder()
            .setMediaId("${provider.name}:$id")
            .setUri(Uri.parse(streamUrl))
            .setMediaMetadata(metadata)
            .build()
    }

    fun queueLabel(): String = "$title — $artist"
}

/**
 * Native provider adapters. Catalog search runs off the main thread; playback is handed
 * to Media3 as the provider's actual stream URL. No page scraping or embedded web player.
 */
internal const val DEFAULT_RADIO_COUNTRY = "Malaysia"
internal const val AKSARA_MUSIC_PREFERENCES = "aksara_music_preferences"
internal const val RADIO_COUNTRY_PREFERENCE_KEY = "radio_country"

internal object AksaraStreamingCatalog {
    private val client = my.aksara.nativeapp.core.network.SharedHttp.builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .callTimeout(25, TimeUnit.SECONDS)
        .followRedirects(false)
        .followSslRedirects(false)
        .build()

    suspend fun search(
        provider: AksaraStreamProvider,
        query: String,
        radioCountry: String = DEFAULT_RADIO_COUNTRY
    ): List<AksaraStreamTrack> = withContext(Dispatchers.IO) {
        val cleanQuery = query.trim()
        when (provider) {
            AksaraStreamProvider.RADIO_BROWSER -> searchRadioBrowser(cleanQuery, radioCountry)
            else -> AksaraOpenMusic.page(cleanQuery).tracks
        }
    }

    suspend fun resolveRadioBrowserPlayback(track: AksaraStreamTrack): AksaraStreamTrack =
        withContext(Dispatchers.IO) {
            if (track.provider != AksaraStreamProvider.RADIO_BROWSER) return@withContext track
            val url = HttpUrl.Builder()
                .scheme("https")
                .host(radioBrowserHost())
                .addPathSegments("json/url")
                .addPathSegment(track.id)
                .build()
            val resolved = try {
                safeStreamUrl(executeJson(Request.Builder().url(url)
                    .header("User-Agent", "AksaraAI/1.0 (native Android media player)")
                    .get().build()).optString("url"))
            } catch(e:CancellationException){throw e}catch(_:Exception){null}
            if (resolved.isNullOrBlank()) track else track.copy(streamUrl = resolved)
        }

    private fun radioBrowserHost(): String {
        val discovered = runCatching {
            InetAddress.getAllByName("all.api.radio-browser.info")
                .mapNotNull { address ->
                    address.canonicalHostName.takeIf {
                        it.endsWith(".api.radio-browser.info") && !it.startsWith("all.")
                    }
                }
                .firstOrNull()
        }.getOrNull()
        return discovered ?: "de1.api.radio-browser.info"
    }

    private suspend fun searchRadioBrowser(query: String, country: String): List<AksaraStreamTrack> {
        val urlBuilder = HttpUrl.Builder()
            .scheme("https")
            .host(radioBrowserHost())
            .addPathSegments("json/stations/search")
            .addQueryParameter("country", country.trim().ifBlank { DEFAULT_RADIO_COUNTRY })
            .addQueryParameter("limit", "25")
            .addQueryParameter("hidebroken", "true")
            .addQueryParameter("order", "clickcount")
            .addQueryParameter("reverse", "true")
        if (query.isNotBlank()) urlBuilder.addQueryParameter("name", query)
        val url = urlBuilder.build()
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", "AksaraAI/1.0 (native Android media player)")
            .get()
            .build()
        val body = executeBody(request)
        val data = org.json.JSONArray(body)
        return (0 until data.length()).mapNotNull { index ->
            val item = data.optJSONObject(index) ?: return@mapNotNull null
            if (item.optInt("lastcheckok", 1) == 0) return@mapNotNull null
            val id = item.optString("stationuuid").takeIf(String::isNotBlank) ?: return@mapNotNull null
            val streamUrl = item.optString("url_resolved").takeIf(String::isNotBlank)
                ?: item.optString("url").takeIf(String::isNotBlank)
                ?: return@mapNotNull null
            val safeUrl = safeStreamUrl(streamUrl) ?: return@mapNotNull null
            val title = item.optString("name").takeIf(String::isNotBlank) ?: "Internet radio"
            val country = item.optString("country").takeIf(String::isNotBlank)
            AksaraStreamTrack(
                id, title, country ?: "Radio Browser", null,
                safeStreamUrl(item.optString("favicon")), safeUrl,
                AksaraStreamProvider.RADIO_BROWSER, null,
                "Live radio stream",
                "Radio Browser · $title", null
            )
        }
    }

    internal fun safeStreamUrl(value:String):String? {
        if(value.length !in 1..4096||value.any{it.isISOControl()})return null
        val url=value.toHttpUrlOrNull()?:return null
        return url.takeIf{it.isHttps&&it.username.isEmpty()&&it.password.isEmpty()&&it.fragment==null}?.toString()
    }
    private suspend fun executeJson(request: Request): JSONObject = JSONObject(executeBody(request))

    private suspend fun executeBody(request: Request): String {
        val response=client.newCall(request).awaitBoundedText(1_000_000)
        if(!response.isSuccessful)throw IOException("Provider returned HTTP ${response.code}")
        if(response.text.isBlank())throw IOException("Provider returned an empty response")
        return response.text
    }
}
