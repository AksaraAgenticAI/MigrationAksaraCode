// Aksara: a built-in catalog for Mochy, so search, import, radio and playback work without adding a pack.
// Written for Aksara; not part of upstream Mochy. Pages come from YouTube Music's public web API, streams from NewPipeExtractor (GPL-3.0).

package com.mochyy.mochymusic.modules.youtube

import com.mochyy.mochymusic.module.CatalogModule
import com.mochyy.mochymusic.module.CatalogSessionConfig
import com.mochyy.mochymusic.module.ModuleHost
import com.mochyy.mochymusic.module.ModuleInfo
import com.mochyy.mochymusic.module.catalog.AlbumItem
import com.mochyy.mochymusic.module.catalog.AlbumPage
import com.mochyy.mochymusic.module.catalog.ArtistItem
import com.mochyy.mochymusic.module.catalog.ArtistItemsContinuationPage
import com.mochyy.mochymusic.module.catalog.ArtistItemsPage
import com.mochyy.mochymusic.module.catalog.ArtistPage
import com.mochyy.mochymusic.module.catalog.BackendAudioStream
import com.mochyy.mochymusic.module.catalog.BackendVideoFormat
import com.mochyy.mochymusic.module.catalog.BackendVideoStreams
import com.mochyy.mochymusic.module.catalog.BrowseEndpoint
import com.mochyy.mochymusic.module.catalog.BrowseResult
import com.mochyy.mochymusic.module.catalog.CaptionCue
import com.mochyy.mochymusic.module.catalog.CaptionTrackInfo
import com.mochyy.mochymusic.module.catalog.ChartsPage
import com.mochyy.mochymusic.module.catalog.ExplorePage
import com.mochyy.mochymusic.module.catalog.HomePage
import com.mochyy.mochymusic.module.catalog.MediaInfo
import com.mochyy.mochymusic.module.catalog.MoodAndGenres
import com.mochyy.mochymusic.module.catalog.NextResult
import com.mochyy.mochymusic.module.catalog.PlaylistContinuationPage
import com.mochyy.mochymusic.module.catalog.PlaylistItem
import com.mochyy.mochymusic.module.catalog.PlaylistPage
import com.mochyy.mochymusic.module.catalog.RelatedPage
import com.mochyy.mochymusic.module.catalog.SearchFilter
import com.mochyy.mochymusic.module.catalog.SearchResult
import com.mochyy.mochymusic.module.catalog.SearchSuggestions
import com.mochyy.mochymusic.module.catalog.SearchSummary
import com.mochyy.mochymusic.module.catalog.SearchSummaryPage
import com.mochyy.mochymusic.module.catalog.SongItem
import com.mochyy.mochymusic.module.catalog.VideoCaptionsInfo
import com.mochyy.mochymusic.module.catalog.WatchEndpoint
import java.io.IOException
import java.net.URLDecoder
import java.util.Locale
import kotlin.math.abs
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.runInterruptible
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.schabi.newpipe.extractor.MediaFormat
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.localization.ContentCountry
import org.schabi.newpipe.extractor.localization.Localization
import org.schabi.newpipe.extractor.services.youtube.YoutubeParsingHelper
import org.schabi.newpipe.extractor.stream.AudioStream
import org.schabi.newpipe.extractor.stream.AudioTrackType
import org.schabi.newpipe.extractor.stream.DeliveryMethod
import org.schabi.newpipe.extractor.stream.Stream
import org.schabi.newpipe.extractor.stream.StreamExtractor

/**
 * YouTube Music without an account. What needs one (a library, likes, history, playlists on the
 * account) keeps the interface's empty answers; a pack the user adds takes this module's place.
 */
class YouTubeMusicModule(
    http: () -> OkHttpClient,
    private val api: String = "https://music.youtube.com/youtubei/v1",
) : CatalogModule {
    private val client by lazy(http)

    // the id Mochy's own settings already use for its catalog source, switched on by default
    override val info = ModuleInfo(
        id = "youtube",
        name = "YouTube Music",
        version = "1.0.0",
        description = "Search, charts, radio and playback from YouTube Music, without an account.",
        author = "Aksara",
    )

    @Volatile private var session = CatalogSessionConfig()
    @Volatile private var visitor: String? = null

    override fun attach(host: ModuleHost) = Unit

    override fun configureSession(config: CatalogSessionConfig) {
        session = config
        config.visitorData?.takeIf { it.isNotBlank() }?.let { visitor = it }
    }

    override fun currentVisitorData(): String? = visitor
    override fun clearGuestSession() { visitor = null }

    // ---- requests ----

    private suspend fun call(path: String, body: JsonObjectBuilder.() -> Unit): JsonElement {
        if (session.offline) throw IOException("Offline")
        val payload = buildJsonObject {
            putJsonObject("context") {
                putJsonObject("client") {
                    put("clientName", "WEB_REMIX")
                    put("clientVersion", ClientVersion)
                    put("hl", session.locale.hl)
                    put("gl", session.locale.gl)
                    visitor?.let { put("visitorData", it) }
                }
            }
            body()
        }
        val request = Request.Builder().url("$api/$path?prettyPrint=false")
            .header("User-Agent", BrowserAgent)
            .header("Origin", "https://music.youtube.com")
            .header("Referer", "https://music.youtube.com/")
            .header("X-YouTube-Client-Name", "67")
            .header("X-YouTube-Client-Version", ClientVersion)
            .apply { visitor?.let { header("X-Goog-Visitor-Id", it) } }
            .post(payload.toString().toRequestBody(JsonType))
            .build()
        return runInterruptible(Dispatchers.IO) {
            client.newCall(request).execute().use { response ->
                val text = response.body.string()
                if (!response.isSuccessful) throw IOException("YouTube Music answered ${response.code}")
                Json.parseToJsonElement(text)
            }
        }.also { page -> if (visitor == null) visitor = page.at("responseContext", "visitorData").string }
    }

    private suspend fun page(browseId: String, params: String? = null) = call("browse") {
        put("browseId", browseId)
        params?.let { put("params", it) }
    }

    private suspend fun more(path: String, token: String) = call(path) { put("continuation", token) }

    // ---- search ----

    override suspend fun searchSuggestions(query: String): SearchSuggestions {
        val page = call("music/get_search_suggestions") { put("input", query) }
        return SearchSuggestions(MusicPages.suggestions(page))
    }

    override suspend fun searchSummary(query: String): SearchSummaryPage {
        val shelves = MusicPages.shelves(call("search") { put("query", query) }, typed = true)
        // the page mixes everything in one list, the app shows it by kind
        val items = shelves.flatMap { it.items }.distinctBy { it.id }
        val top = shelves.firstOrNull()?.items?.firstOrNull()
        val groups = listOf(
            "Songs" to items.filter { it is SongItem && !it.isVideoSong },
            "Videos" to items.filter { it is SongItem && it.isVideoSong },
            "Artists" to items.filterIsInstance<ArtistItem>(),
            "Albums" to items.filterIsInstance<AlbumItem>(),
            "Playlists" to items.filterIsInstance<PlaylistItem>(),
        ).filter { it.second.isNotEmpty() }.map { SearchSummary(it.first, it.second) }
        return SearchSummaryPage(listOfNotNull(top?.let { SearchSummary("Top result", listOf(it)) }) + groups)
    }

    override suspend fun search(query: String, filter: SearchFilter): SearchResult {
        val shelves = MusicPages.shelves(call("search") {
            put("query", query)
            put("params", URLDecoder.decode(filter.value, "UTF-8"))
        })
        return SearchResult(shelves.flatMap { it.items }.distinctBy { it.id }, shelves.firstNotNullOfOrNull { it.continuation })
    }

    override suspend fun searchContinuation(continuation: String): SearchResult =
        MusicPages.more(more("search", continuation)).let { SearchResult(it.items, it.continuation) }

    // ---- discovery ----

    override suspend fun home(continuation: String?, params: String?): HomePage {
        if (continuation != null) return MusicPages.home(more("browse", continuation))
        val home = MusicPages.home(page("FEmusic_home", params))
        if (params != null || home.continuation != null || home.sections.size >= 4) return home
        // without an account YouTube fills very little here, so charts and new music make the rest
        val rest = coroutineScope {
            listOf("FEmusic_charts", "FEmusic_explore").map { id -> async { attempt { MusicPages.shelves(page(id)) }.orEmpty() } }.awaitAll()
        }.flatten().filter { it.title.isNotBlank() }.map(MusicPages::section)
        return home.copy(sections = (home.sections + rest).distinctBy { it.title })
    }

    override suspend fun explore(): ExplorePage {
        val page = page("FEmusic_explore")
        return ExplorePage(
            newReleaseAlbums = MusicPages.shelves(page).map { it.items.filterIsInstance<AlbumItem>() }.firstOrNull { it.isNotEmpty() }.orEmpty(),
            moodAndGenres = MusicPages.moods(page).flatMap { it.items },
        )
    }

    override suspend fun charts(continuation: String?): ChartsPage {
        if (continuation != null) return ChartsPage()
        return ChartsPage(MusicPages.shelves(page("FEmusic_charts")).filter { it.title.isNotBlank() }.map { shelf ->
            val trending = shelf.items.all { it is PlaylistItem }
            ChartsPage.ChartSection(shelf.title, shelf.items, if (trending) ChartsPage.ChartType.TRENDING else ChartsPage.ChartType.TOP)
        })
    }

    override suspend fun moodAndGenres(): List<MoodAndGenres> =
        attempt { MusicPages.moods(page("FEmusic_moods_and_genres")) }?.takeIf { it.isNotEmpty() } ?: MusicPages.moods(page("FEmusic_explore"))

    override suspend fun newReleaseAlbums(): List<AlbumItem> =
        MusicPages.shelves(page("FEmusic_new_releases_albums")).flatMap { it.items }.filterIsInstance<AlbumItem>()

    override suspend fun browse(browseId: String, params: String?): BrowseResult {
        val page = page(browseId, params)
        return BrowseResult(MusicPages.title(page), MusicPages.shelves(page).map { BrowseResult.Item(it.title.takeIf(String::isNotBlank), it.items) })
    }

    // ---- artists, albums, playlists ----

    override suspend fun artist(browseId: String): ArtistPage? = MusicPages.artist(browseId, page(browseId))

    override suspend fun channelId(browseId: String): String? = artist(browseId)?.artist?.channelId

    override suspend fun artistItems(endpoint: BrowseEndpoint): ArtistItemsPage? {
        val page = page(endpoint.browseId, endpoint.params)
        val shelves = MusicPages.shelves(page)
        if (shelves.isEmpty()) return MusicPages.playlist(endpoint.browseId.removePrefix("VL"), page)?.let {
            ArtistItemsPage(it.playlist.title, it.songs, it.songsContinuation)
        }
        return ArtistItemsPage(MusicPages.title(page).orEmpty(), shelves.flatMap { it.items }, shelves.firstNotNullOfOrNull { it.continuation })
    }

    override suspend fun artistItemsContinuation(continuation: String): ArtistItemsContinuationPage =
        MusicPages.more(more("browse", continuation)).let { ArtistItemsContinuationPage(it.items, it.continuation) }

    override suspend fun album(browseId: String, withSongs: Boolean): AlbumPage? = MusicPages.album(browseId, page(browseId))

    override suspend fun albumSongs(playlistId: String): List<SongItem> = playlist(playlistId)?.songs.orEmpty()

    override suspend fun playlist(playlistId: String): PlaylistPage? = playlistId.removePrefix("VL").let { MusicPages.playlist(it, page("VL$it")) }

    override suspend fun playlistContinuation(continuation: String): PlaylistContinuationPage =
        MusicPages.more(more("browse", continuation)).let { PlaylistContinuationPage(it.items.filterIsInstance<SongItem>(), it.continuation) }

    // ---- queue ----

    override suspend fun next(endpoint: WatchEndpoint, continuation: String?): NextResult? {
        val list = endpoint.playlistId ?: endpoint.videoId?.let { "RDAMVM$it" }
        val page = call("next") {
            endpoint.videoId?.let { put("videoId", it) }
            list?.let { put("playlistId", it) }
            endpoint.playlistSetVideoId?.let { put("playlistSetVideoId", it) }
            endpoint.index?.let { put("index", it) }
            endpoint.params?.let { put("params", it) }
            continuation?.let { put("continuation", it) }
            put("isAudioOnly", true)
            put("enablePersistentPlaylistPanel", true)
            put("tunerSettingValue", "AUTOMIX_SETTING_NORMAL")
        }
        return MusicPages.next(endpoint.copy(playlistId = list), page)
    }

    override suspend fun related(endpoint: BrowseEndpoint): RelatedPage {
        val page = page(endpoint.browseId, endpoint.params)
        val items = MusicPages.shelves(page).flatMap { it.items }.distinctBy { it.id }
        return RelatedPage(items.filterIsInstance<SongItem>(), items.filterIsInstance<AlbumItem>(), items.filterIsInstance<ArtistItem>(), items.filterIsInstance<PlaylistItem>())
    }

    override suspend fun queue(videoIds: List<String>?, playlistId: String?): List<SongItem> {
        val batches = videoIds?.chunked(QueueBatch) ?: listOf(null)
        return batches.flatMap { batch ->
            call("music/get_queue") {
                batch?.let { ids -> put("videoIds", buildJsonArray { ids.forEach { add(JsonPrimitive(it)) } }) }
                playlistId?.let { put("playlistId", it) }
            }["queueDatas"].list.mapNotNull { MusicPages.queued(it.every("playlistPanelVideoRenderer").firstOrNull()) }
        }
    }

    /** Plain words of a song from its Lyrics tab, null when YouTube Music has none. */
    internal suspend fun lyrics(videoId: String): String? {
        val tab = next(WatchEndpoint(videoId = videoId), null)?.lyricsEndpoint ?: return null
        return MusicPages.lyrics(page(tab.browseId, tab.params))
    }

    // ---- streams ----

    private suspend fun extract(videoId: String): StreamExtractor {
        if (session.offline) throw IOException("Offline")
        return runInterruptible(Dispatchers.IO) {
            synchronized(NewPipe::class.java) {
                if (NewPipe.getDownloader() !is ExtractorDownloader) NewPipe.init(ExtractorDownloader(client))
            }
            ServiceList.YouTube.getStreamExtractor("https://www.youtube.com/watch?v=$videoId").apply {
                forceLocalization(Localization(session.locale.hl.ifBlank { "en" }))
                forceContentCountry(ContentCountry(session.locale.gl.ifBlank { "US" }))
                fetchPage()
            }
        }
    }

    private fun direct(stream: Stream) = stream.isUrl && stream.deliveryMethod == DeliveryMethod.PROGRESSIVE_HTTP

    private fun headersFor(url: String) =
        mapOf("User-Agent" to if (YoutubeParsingHelper.isVisionOsStreamingUrl(url)) YoutubeParsingHelper.getVisionOsUserAgent(null) else BrowserAgent)

    private fun lifetime(url: String): Int {
        val end = Regex("""[?&/]expire[=/](\d+)""").find(url)?.groupValues?.get(1)?.toLongOrNull() ?: return 3600
        return (end - System.currentTimeMillis() / 1000).coerceIn(60, 21_600).toInt()
    }

    override suspend fun resolveAudioStream(
        videoId: String,
        playlistId: String?,
        quality: String,
        networkMetered: Boolean,
        preferVideo: Boolean,
        preferStudio: Boolean,
        preferMp4: Boolean,
    ): BackendAudioStream? {
        val source = extract(videoId)
        val all = source.audioStreams.filter(::direct)
        val stream = chooseAudio(all, quality, networkMetered, preferMp4) ?: return null
        val url = stream.content
        return BackendAudioStream(
            streamUrl = url,
            itag = stream.itag,
            mimeType = "${stream.format?.mimeType ?: "audio/mp4"}; codecs=\"${stream.codec.orEmpty()}\"",
            bitrate = stream.bitrate.takeIf { it > 0 } ?: (stream.averageBitrate.coerceAtLeast(0) * 1000),
            sampleRate = stream.itagItem?.sampleRate?.takeIf { it > 0 },
            contentLength = stream.itagItem?.contentLength?.takeIf { it > 0 },
            durationSec = source.length.toInt().takeIf { it > 0 },
            expiresInSeconds = lifetime(url),
            clientName = "newpipe-extractor",
            headers = headersFor(url),
            title = source.name,
            author = source.uploaderName,
            thumbnailUrl = source.thumbnails.maxByOrNull { it.width }?.url,
        )
    }

    override suspend fun resolveVideoStreams(videoId: String): BackendVideoStreams? {
        val source = extract(videoId)
        val length = source.length * 1000
        val video = source.videoOnlyStreams.filter(::direct).map { stream ->
            BackendVideoFormat(
                url = stream.content, itag = stream.itag, mimeType = "${stream.format?.mimeType ?: "video/mp4"}; codecs=\"${stream.codec.orEmpty()}\"",
                width = stream.width, height = stream.height, fps = stream.fps.takeIf { it > 0 }, bitrate = stream.bitrate,
                contentLength = stream.itagItem?.contentLength?.takeIf { it > 0 },
                initRangeStart = stream.initStart.toLong(), initRangeEnd = stream.initEnd.toLong(),
                indexRangeStart = stream.indexStart.toLong(), indexRangeEnd = stream.indexEnd.toLong(), durationMs = length,
            )
        }
        if (video.isEmpty()) return null
        val sound = chooseAudio(source.audioStreams.filter(::direct), "AUTO", false, true)?.let { stream ->
            BackendVideoFormat(
                url = stream.content, itag = stream.itag, mimeType = "${stream.format?.mimeType ?: "audio/mp4"}; codecs=\"${stream.codec.orEmpty()}\"",
                width = 0, height = 0, bitrate = stream.bitrate, contentLength = stream.itagItem?.contentLength?.takeIf { it > 0 },
                initRangeStart = stream.initStart.toLong(), initRangeEnd = stream.initEnd.toLong(),
                indexRangeStart = stream.indexStart.toLong(), indexRangeEnd = stream.indexEnd.toLong(), durationMs = length, isAudioOnly = true,
            )
        }
        return BackendVideoStreams(videoId, video, sound, headersFor(video.first().url), "newpipe-extractor", lifetime(video.first().url))
    }

    override suspend fun mediaInfo(videoId: String): MediaInfo {
        val source = extract(videoId)
        return MediaInfo(
            videoId = videoId,
            title = source.name,
            author = source.uploaderName,
            authorId = source.uploaderUrl?.substringAfterLast('/'),
            authorThumbnail = attempt { source.uploaderAvatars.maxByOrNull { it.width }?.url },
            description = attempt { source.description?.content },
            uploadDate = attempt { source.textualUploadDate },
            viewCount = attempt { source.viewCount.takeIf { it >= 0 }?.coerceAtMost(Int.MAX_VALUE.toLong())?.toInt() },
            like = attempt { source.likeCount.takeIf { it >= 0 }?.coerceAtMost(Int.MAX_VALUE.toLong())?.toInt() },
        )
    }

    // ---- captions ----

    override suspend fun videoCaptions(videoId: String): VideoCaptionsInfo? {
        val tracks = extract(videoId).getSubtitles(MediaFormat.TTML).filter { it.isUrl }.map {
            CaptionTrackInfo(baseUrl = it.content, languageCode = it.languageTag, name = it.displayLanguageName, isAutoGenerated = it.isAutoGenerated)
        }
        return tracks.takeIf { it.isNotEmpty() }?.let { VideoCaptionsInfo(videoId, it, "newpipe-extractor") }
    }

    override suspend fun captionCues(captions: VideoCaptionsInfo, track: CaptionTrackInfo): List<CaptionCue> {
        val url = track.baseUrl.replace(Regex("""([?&])fmt=[^&]*&?"""), "$1").trimEnd('&', '?') + "&fmt=json3"
        val text = runInterruptible(Dispatchers.IO) {
            client.newCall(Request.Builder().url(url).header("User-Agent", BrowserAgent).build()).execute().use { response ->
                if (!response.isSuccessful) throw IOException("Captions answered ${response.code}")
                response.body.string()
            }
        }
        return cues(Json.parseToJsonElement(text))
    }

    /** Null for a failure that only costs a part of the answer; a cancelled call stays cancelled. */
    private inline fun <T> attempt(block: () -> T): T? = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }

    companion object {
        private const val ClientVersion = "1.20261215.01.00"
        internal const val BrowserAgent = "Mozilla/5.0 (Windows NT 10.0; Win64; x64; rv:153.0) Gecko/20100101 Firefox/153.0"
        private const val QueueBatch = 50
        private val JsonType = "application/json".toMediaType()

        /** What the quality setting means here. The dubbed tracks of a video never win over its own sound. */
        internal fun chooseAudio(streams: List<AudioStream>, quality: String, metered: Boolean, preferMp4: Boolean): AudioStream? {
            val own = streams.filter { it.audioTrackType == null || it.audioTrackType == AudioTrackType.ORIGINAL }.ifEmpty { streams }
            val pool = if (preferMp4) own.filter { it.format == MediaFormat.M4A }.ifEmpty { own } else own
            fun rate(stream: AudioStream) = maxOf(stream.averageBitrate, stream.bitrate / 1000)
            return when (quality.uppercase(Locale.ROOT)) {
                "LOW" -> pool.minByOrNull(::rate)
                "MEDIUM" -> pool.minByOrNull { abs(rate(it) - 96) }
                "AUTO" -> if (metered) pool.minByOrNull { abs(rate(it) - 128) } else pool.maxByOrNull(::rate)
                else -> pool.maxByOrNull(::rate)
            }
        }

        internal fun cues(page: JsonElement): List<CaptionCue> = page["events"].list.mapNotNull { event ->
            val start = event["tStartMs"].string?.toLongOrNull() ?: return@mapNotNull null
            val words = event["segs"].list.joinToString("") { it["utf8"].string.orEmpty() }.trim()
            CaptionCue(start, start + (event["dDurationMs"].string?.toLongOrNull() ?: 0), words).takeIf { words.isNotEmpty() }
        }
    }
}
