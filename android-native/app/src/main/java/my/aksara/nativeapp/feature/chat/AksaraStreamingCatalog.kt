package my.aksara.nativeapp.feature.chat

import android.net.Uri
import my.aksara.nativeapp.BuildConfig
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
    AUDIUS("Audius"),
    JAMENDO("Jamendo"),
    RADIO_BROWSER("Radio Browser")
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
    val licenseUrl: String?
) {
    fun toMediaItem(): MediaItem {
        val metadata = MediaMetadata.Builder()
            .setTitle(title)
            .setArtist(artist)
            .apply {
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
    private val client = OkHttpClient.Builder()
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
        val cleanQuery = query.trim().take(300)
        when (provider) {
            AksaraStreamProvider.AUDIUS -> if (cleanQuery.isBlank()) emptyList() else searchAudius(cleanQuery)
            AksaraStreamProvider.JAMENDO -> if (cleanQuery.isBlank()) emptyList() else searchJamendo(cleanQuery)
            AksaraStreamProvider.RADIO_BROWSER -> searchRadioBrowser(cleanQuery, radioCountry)
        }
    }

    private suspend fun searchAudius(query: String): List<AksaraStreamTrack> {
        // Audius public client API key is optional for public read endpoints.
        // Never package an API secret or an authenticated bearer token here.
        val apiKey = BuildConfig.AUDIUS_API_KEY
        val url = HttpUrl.Builder()
            .scheme("https")
            .host("api.audius.co")
            .addPathSegments("v1/tracks/search")
            .addQueryParameter("query", query)
            .addQueryParameter("limit", "25")
            .apply { if(apiKey.isBlank()) addQueryParameter("app_name", "Aksara AI") }
            .build()
        val request = Request.Builder().url(url).apply {
            if(apiKey.isNotBlank()) header("x-api-key", apiKey)
        }.get().build()
        val root = executeJson(request)
        val data = root.optJSONArray("data") ?: return emptyList()
        return (0 until data.length()).mapNotNull { index ->
            val item = data.optJSONObject(index) ?: return@mapNotNull null
            val id = item.optString("id").takeIf(String::isNotBlank) ?: return@mapNotNull null
            val title = item.optString("title").takeIf(String::isNotBlank) ?: "Untitled track"
            val user = item.optJSONObject("user")
            val artist = user?.optString("name")?.takeIf(String::isNotBlank) ?: "Audius artist"
            val artwork = item.optJSONObject("artwork")
            val artworkUrl = artwork?.optString("480x480")?.takeIf(String::isNotBlank)
                ?: artwork?.optString("150x150")?.takeIf(String::isNotBlank)
            val streamUrl = HttpUrl.Builder()
                .scheme("https")
                .host("api.audius.co")
                .addPathSegments("v1/tracks")
                .addPathSegment(id)
                .addPathSegment("stream")
                .apply {
                    if(apiKey.isNotBlank()) addQueryParameter("api_key", apiKey)
                    else addQueryParameter("app_name", "Aksara AI")
                }
                .build()
                .toString()
            val duration = item.optLong("duration", 0L).takeIf { it > 0L }?.times(1000L)
            AksaraStreamTrack(
                id, title, artist, item.optString("album_name").takeIf(String::isNotBlank),
                artworkUrl?.let(::safeStreamUrl), streamUrl, AksaraStreamProvider.AUDIUS, duration,
                "Provider stream · access checked on playback",
                "Audius · $artist", null
            )
        }
    }

    private suspend fun searchJamendo(query: String): List<AksaraStreamTrack> {
        val clientId = BuildConfig.JAMENDO_CLIENT_ID
        if (clientId.isBlank()) {
            throw IOException("Jamendo belum dikonfigurasi. Tambah JAMENDO_CLIENT_ID pada environment/Gradle properties.")
        }
        val url = HttpUrl.Builder()
            .scheme("https")
            .host("api.jamendo.com")
            .addPathSegments("v3.0/tracks")
            .addQueryParameter("client_id", clientId)
            .addQueryParameter("format", "json")
            .addQueryParameter("limit", "25")
            .addQueryParameter("search", query)
            .addQueryParameter("audioformat", "mp32")
            .addQueryParameter("include", "licenses,musicinfo")
            .build()
        val root = executeJson(Request.Builder().url(url).get().build())
        val data = root.optJSONArray("results") ?: return emptyList()
        return (0 until data.length()).mapNotNull { index ->
            val item = data.optJSONObject(index) ?: return@mapNotNull null
            val id = item.optString("id").takeIf(String::isNotBlank) ?: return@mapNotNull null
            val streamUrl = safeStreamUrl(item.optString("audio")) ?: return@mapNotNull null
            val title = item.optString("name").takeIf(String::isNotBlank) ?: "Untitled track"
            val artist = item.optString("artist_name").takeIf(String::isNotBlank) ?: "Jamendo artist"
            val license = item.optString("license_ccurl").takeIf(String::isNotBlank)
            AksaraStreamTrack(
                id, title, artist, item.optString("album_name").takeIf(String::isNotBlank),
                safeStreamUrl(item.optString("image")), streamUrl,
                AksaraStreamProvider.JAMENDO,
                item.optLong("duration", 0L).takeIf { it > 0L }?.times(1000L),
                "Jamendo stream · license shown when supplied",
                "Jamendo · $artist", license
            )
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
                "Live radio stream · station availability may change",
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
