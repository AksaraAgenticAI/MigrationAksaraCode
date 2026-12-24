// Aksara: built-in lyrics for Mochy, so songs have words without adding a pack. Written for Aksara; not part of upstream Mochy.

package com.mochyy.mochymusic.modules.youtube

import com.mochyy.mochymusic.module.ModuleHost
import com.mochyy.mochymusic.module.ModuleInfo
import com.mochyy.mochymusic.module.MultiLyricsModule
import com.mochyy.mochymusic.module.TrackQuery
import com.mochyy.mochymusic.module.catalog.LyricsProviderDescriptor
import java.io.IOException
import kotlin.math.abs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request

/** LRCLIB's open library of timed lyrics, then the plain words YouTube Music shows for a song. */
class OpenLyricsModule(
    http: () -> OkHttpClient,
    private val catalog: YouTubeMusicModule,
    private val api: String = "https://lrclib.net/api",
) : MultiLyricsModule {
    private val client by lazy(http)

    override val info = ModuleInfo(
        id = Id,
        name = "Lyrics",
        version = "1.0.0",
        description = "Timed lyrics from LRCLIB, and plain lyrics from YouTube Music when LRCLIB has none.",
        author = "Aksara",
    )

    override val lyricsProviders = listOf(
        // the name Mochy's own setting for this service already uses
        LyricsProviderDescriptor("LrcLib", "LRCLIB", 10, websiteUrl = "https://lrclib.net"),
        LyricsProviderDescriptor("YouTubeMusic", "YouTube Music", 90, isLastResort = true, websiteUrl = "https://music.youtube.com"),
    )

    override fun attach(host: ModuleHost) = Unit

    override suspend fun lyricsFrom(providerId: String, track: TrackQuery): String? = when (providerId) {
        "LrcLib" -> lrclib(track)
        "YouTubeMusic" -> track.videoId?.let { catalog.lyrics(it) }
        else -> null
    }

    private suspend fun lrclib(track: TrackQuery): String? {
        val artist = track.artists.firstOrNull().orEmpty()
        if (track.title.isBlank()) return null
        val found = get("$api/search".toHttpUrl().newBuilder().addQueryParameter("track_name", track.title).apply {
            if (artist.isNotBlank()) addQueryParameter("artist_name", artist)
        }.build()).list
        return choose(found, track.durationMs)
    }

    private suspend fun get(url: HttpUrl): JsonElement? = runInterruptible(Dispatchers.IO) {
        client.newCall(Request.Builder().url(url).header("User-Agent", "Aksara (Mochy lyrics)").build()).execute().use { response ->
            if (response.code == 404) return@use null
            if (!response.isSuccessful) throw IOException("LRCLIB answered ${response.code}")
            Json.parseToJsonElement(response.body.string())
        }
    }

    companion object {
        const val Id = "aksara-lyrics"

        // words timed for a cut of another length would run ahead or behind
        private const val TimedWithinSeconds = 3.0
        private const val SameSongWithinSeconds = 20.0

        /** Timed words for a recording of the same length, else the plain words of the nearest one. */
        internal fun choose(found: List<JsonElement>, durationMs: Long?): String? {
            val length = durationMs?.takeIf { it > 0 }?.div(1000.0)
            fun off(row: JsonElement) = if (length == null) 0.0 else row["duration"].string?.toDoubleOrNull()?.let { abs(it - length) } ?: Double.MAX_VALUE
            val sung = found.filter { (it["instrumental"] as? JsonPrimitive)?.booleanOrNull != true }.sortedBy(::off)
            return sung.firstOrNull { off(it) <= TimedWithinSeconds && !it["syncedLyrics"].string.isNullOrBlank() }?.get("syncedLyrics").string
                ?: sung.firstOrNull { off(it) <= SameSongWithinSeconds && !it["plainLyrics"].string.isNullOrBlank() }?.get("plainLyrics").string
        }
    }
}
