// Aksara: turns YouTube Music's page JSON into Mochy's catalog models. Written for Aksara; not part of upstream Mochy.

package com.mochyy.mochymusic.modules.youtube

import com.mochyy.mochymusic.module.catalog.AlbumItem
import com.mochyy.mochymusic.module.catalog.AlbumPage
import com.mochyy.mochymusic.module.catalog.ArtistItem
import com.mochyy.mochymusic.module.catalog.ArtistPage
import com.mochyy.mochymusic.module.catalog.ArtistSection
import com.mochyy.mochymusic.module.catalog.BrowseEndpoint
import com.mochyy.mochymusic.module.catalog.CatalogAlbumRef
import com.mochyy.mochymusic.module.catalog.CatalogArtistRef
import com.mochyy.mochymusic.module.catalog.CatalogItem
import com.mochyy.mochymusic.module.catalog.HomePage
import com.mochyy.mochymusic.module.catalog.MoodAndGenres
import com.mochyy.mochymusic.module.catalog.NextResult
import com.mochyy.mochymusic.module.catalog.PlaylistItem
import com.mochyy.mochymusic.module.catalog.PlaylistPage
import com.mochyy.mochymusic.module.catalog.QueueChip
import com.mochyy.mochymusic.module.catalog.SongItem
import com.mochyy.mochymusic.module.catalog.WatchEndpoint
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull

internal operator fun JsonElement?.get(key: String): JsonElement? = (this as? JsonObject)?.get(key)
internal val JsonElement?.list: List<JsonElement> get() = (this as? JsonArray).orEmpty()
internal val JsonElement?.string: String? get() = (this as? JsonPrimitive)?.contentOrNull
internal fun JsonElement?.at(vararg path: String): JsonElement? = path.fold(this) { node, key -> node[key] }

/** Every value stored under [key], in document order. A match is not searched further. */
internal fun JsonElement?.every(key: String): List<JsonElement> = buildList {
    fun visit(node: JsonElement?) {
        when (node) {
            is JsonObject -> node.forEach { (name, value) -> if (name == key) add(value) else visit(value) }
            is JsonArray -> node.forEach(::visit)
            else -> Unit
        }
    }
    visit(this@every)
}

internal object MusicPages {
    private const val Bullet = "•"
    private val Clock = Regex("""\d+(?::\d{2})+""")
    private val Year = Regex("""(?:19|20)\d{2}""")
    // "2.7B plays", "172M views", "15.9M subscribers", "14M likes": counts, never an artist
    private val Count = Regex("""[\d.,]+\s?[KMB]?\s+(?:plays?|views?|subscribers?|likes?|listeners?)""", RegexOption.IGNORE_CASE)
    private val Size = Regex("""=w\d+-h\d+""")

    /** One shelf of a page, whichever of YouTube Music's layouts it came in. */
    class Shelf(val title: String, val more: BrowseEndpoint?, val items: List<CatalogItem>, val continuation: String?)

    // ---- small parts ----

    private fun runs(node: JsonElement?): List<JsonElement> = node["runs"].list

    fun text(node: JsonElement?): String =
        runs(node).joinToString("") { it["text"].string.orEmpty() }.ifEmpty { node["simpleText"].string ?: node["content"].string.orEmpty() }

    fun seconds(clock: String): Int? = clock.trim().takeIf(Clock::matches)?.split(':')?.fold(0) { total, part -> total * 60 + part.toInt() }

    /** The largest picture on offer; YouTube's own image server scales square art to any size asked for. */
    fun picture(node: JsonElement?): String? = node.every("thumbnails").firstOrNull().list.lastOrNull()["url"].string
        ?.let { if (it.startsWith("//")) "https:$it" else it }
        ?.replace(Size, "=w544-h544")

    fun browse(node: JsonElement?): BrowseEndpoint? {
        val endpoint = node["browseEndpoint"] ?: return null
        return BrowseEndpoint(
            browseId = endpoint["browseId"].string ?: return null,
            params = endpoint["params"].string,
            pageType = endpoint.at("browseEndpointContextSupportedConfigs", "browseEndpointContextMusicConfig", "pageType").string,
        )
    }

    fun watch(node: JsonElement?): WatchEndpoint? {
        (node["watchEndpoint"] ?: node["watchPlaylistEndpoint"])?.let { endpoint ->
            return WatchEndpoint(
                videoId = endpoint["videoId"].string,
                playlistId = endpoint["playlistId"].string,
                playlistSetVideoId = endpoint["playlistSetVideoId"].string,
                params = endpoint["params"].string,
                index = endpoint["index"].string?.toIntOrNull(),
                musicVideoType = endpoint.at("watchEndpointMusicSupportedConfigs", "watchEndpointMusicConfig", "musicVideoType").string,
            )
        }
        return null
    }

    private fun play(node: JsonElement?): WatchEndpoint? =
        listOf("overlay", "thumbnailOverlay").firstNotNullOfOrNull { watch(node[it].every("playNavigationEndpoint").firstOrNull()) }

    private fun explicit(node: JsonElement?): Boolean =
        (node["badges"].list + node["subtitleBadges"].list).any { "MUSIC_EXPLICIT_BADGE" in it.every("iconType").map { icon -> icon.string } }

    /** The runs between bullets, each a list: "Queen • A Night At The Opera • 5:55". */
    private fun segments(runs: List<JsonElement>): List<List<JsonElement>> {
        val out = mutableListOf(mutableListOf<JsonElement>())
        for (run in runs) if (run["text"].string?.trim() == Bullet) out += mutableListOf<JsonElement>() else out.last() += run
        return out.filter { it.isNotEmpty() }
    }

    private class Line(val artists: List<CatalogArtistRef>, val album: CatalogAlbumRef?, val seconds: Int?, val year: Int?, val plain: List<String>)

    /**
     * Reads a subtitle. Linked names are certain. Unlinked ones are taken from the first part that is
     * neither a count, a length nor a year; [typed] rows start with a word such as "Song", which goes.
     */
    private fun line(columns: List<List<JsonElement>>, typed: Boolean = false): Line {
        val artists = mutableListOf<CatalogArtistRef>()
        var album: CatalogAlbumRef? = null
        var seconds: Int? = null
        var year: Int? = null
        val plain = mutableListOf<String>()
        for (part in columns.flatMap(::segments)) {
            var linked = false
            for (run in part) {
                val target = browse(run["navigationEndpoint"]) ?: continue
                val name = run["text"].string ?: continue
                linked = true
                if (target.isAlbumEndpoint || target.browseId.startsWith("MPREb")) album = CatalogAlbumRef(name, target.browseId)
                else if (target.isArtistEndpoint || target.browseId.startsWith("UC")) artists += CatalogArtistRef(name, target.browseId)
            }
            val whole = part.joinToString("") { it["text"].string.orEmpty() }.trim()
            when {
                linked || whole.isEmpty() || Count.matches(whole) -> Unit
                Clock.matches(whole) -> seconds = seconds(whole)
                Year.matches(whole) -> year = whole.toInt()
                else -> plain += whole
            }
        }
        val names = if (typed) plain.drop(1) else plain
        if (artists.isEmpty()) names.firstOrNull()?.split(Regex("""\s*(?:,|&)\s+"""))?.filter { it.isNotBlank() }?.mapTo(artists) { CatalogArtistRef(it) }
        return Line(artists, album, seconds, year, plain)
    }

    private fun collection(target: BrowseEndpoint, title: String, picture: String?, line: Line, count: String?, play: WatchEndpoint?, explicit: Boolean): CatalogItem? = when {
        target.isAlbumEndpoint || target.browseId.startsWith("MPREb") -> AlbumItem(
            browseId = target.browseId,
            playlistId = play?.playlistId.orEmpty(),
            title = title,
            artists = line.artists.takeIf { it.isNotEmpty() },
            year = line.year,
            thumbnail = picture.orEmpty(),
            explicit = explicit,
            externalShareUrl = "https://music.youtube.com/browse/${target.browseId}",
        )
        target.isArtistEndpoint || target.pageType == BrowseEndpoint.MUSIC_PAGE_TYPE_USER_CHANNEL || target.browseId.startsWith("UC") -> ArtistItem(
            id = target.browseId,
            title = title,
            thumbnail = picture,
            playEndpoint = play,
            externalShareUrl = "https://music.youtube.com/channel/${target.browseId}",
        )
        // a podcast's page is its playlist behind another prefix
        target.isPlaylistEndpoint || target.browseId.startsWith("VL") || target.browseId.startsWith("MPSP") ->
            playlist(target.browseId.removePrefix("VL").removePrefix("MPSP"), title, line.artists.firstOrNull(), count, picture)
        else -> null
    }

    fun playlist(id: String, title: String, author: CatalogArtistRef?, count: String?, picture: String?) = PlaylistItem(
        id = id,
        title = title,
        author = author,
        songCountText = count,
        thumbnail = picture,
        playEndpoint = WatchEndpoint(playlistId = id),
        shuffleEndpoint = WatchEndpoint(playlistId = id, params = "wAEB8gECKAE%3D"),
        radioEndpoint = WatchEndpoint(playlistId = "RDAMPL$id", params = "wAEB"),
        externalShareUrl = "https://music.youtube.com/playlist?list=$id",
    )

    private fun shareSong(id: String) = "https://music.youtube.com/watch?v=$id"

    // ---- rows and cards ----

    /** A row of a list: a song, or a link to an artist, album or playlist. */
    fun row(node: JsonElement?, typed: Boolean = false): CatalogItem? {
        val columns = node["flexColumns"].list.map { runs(it.at("musicResponsiveListItemFlexColumnRenderer", "text")) }
        val title = columns.firstOrNull()?.joinToString("") { it["text"].string.orEmpty() }?.takeIf { it.isNotBlank() } ?: return null
        val target = browse(node["navigationEndpoint"])
        val fixed = node["fixedColumns"].list.map { runs(it.at("musicResponsiveListItemFixedColumnRenderer", "text")) }
        val link = columns.first().firstNotNullOfOrNull { watch(it["navigationEndpoint"]) }
        val videoId = node.at("playlistItemData", "videoId").string ?: link?.videoId
        val line = line(columns.drop(1) + fixed, typed)
        val picture = picture(node["thumbnail"])
        if (videoId == null) return collection(target ?: return null, title, picture, line, line.plain.lastOrNull { it.any(Char::isDigit) }, play(node), explicit(node))
        val place = node.at("customIndexColumn", "musicCustomIndexColumnRenderer")
        return SongItem(
            id = videoId,
            title = title,
            artists = line.artists,
            album = line.album,
            duration = line.seconds,
            musicVideoType = link?.musicVideoType ?: play(node)?.musicVideoType,
            chartPosition = text(place["text"]).toIntOrNull(),
            chartChange = place.at("icon", "iconType").string,
            thumbnail = picture ?: "https://i.ytimg.com/vi/$videoId/hqdefault.jpg",
            explicit = explicit(node),
            endpoint = link,
            setVideoId = node.at("playlistItemData", "playlistSetVideoId").string,
            externalShareUrl = shareSong(videoId),
        )
    }

    /** A card of a carousel or grid. */
    fun card(node: JsonElement?): CatalogItem? {
        val title = text(node["title"]).takeIf { it.isNotBlank() } ?: return null
        val picture = picture(node["thumbnailRenderer"])
        val line = line(listOf(runs(node["subtitle"])))
        val video = watch(node["navigationEndpoint"])
        if (video?.videoId != null) return SongItem(
            id = video.videoId!!,
            title = title,
            artists = line.artists,
            album = line.album,
            duration = line.seconds,
            musicVideoType = video.musicVideoType,
            thumbnail = picture ?: "https://i.ytimg.com/vi/${video.videoId}/hqdefault.jpg",
            explicit = explicit(node),
            endpoint = video,
            externalShareUrl = shareSong(video.videoId!!),
        )
        val target = browse(node["navigationEndpoint"]) ?: return null
        // an album card without links says "Album • Queen" or "Album • 1978"; the first word is its kind
        val named = if (line.artists.any { it.id != null }) line
        else Line(line.plain.drop(1).firstOrNull()?.let { listOf(CatalogArtistRef(it)) }.orEmpty(), line.album, line.seconds, line.year, line.plain)
        return collection(target, title, picture, named, line.plain.lastOrNull { it.any(Char::isDigit) }, play(node), explicit(node))
    }

    /** A podcast episode or long recording, in a row of its own shape. */
    private fun episode(node: JsonElement?): SongItem? {
        val video = watch(node["onTap"]) ?: return null
        val id = video.videoId ?: return null
        val names = line(listOf(runs(node["secondTitle"]), runs(node["subtitle"]))).artists.filter { it.id != null }
        return SongItem(
            id = id,
            title = text(node["title"]).ifBlank { return null },
            artists = names,
            musicVideoType = video.musicVideoType,
            thumbnail = picture(node["thumbnail"]) ?: "https://i.ytimg.com/vi/$id/hqdefault.jpg",
            endpoint = video,
            externalShareUrl = shareSong(id),
        )
    }

    /** A song in the play queue. */
    fun queued(node: JsonElement?): SongItem? {
        val id = node["videoId"].string ?: return null
        val line = line(listOf(runs(node["longBylineText"])))
        val video = watch(node["navigationEndpoint"])
        return SongItem(
            id = id,
            title = text(node["title"]).ifBlank { return null },
            artists = line.artists,
            album = line.album,
            duration = seconds(text(node["lengthText"])),
            musicVideoType = video?.musicVideoType,
            thumbnail = picture(node["thumbnail"]) ?: "https://i.ytimg.com/vi/$id/hqdefault.jpg",
            explicit = explicit(node),
            endpoint = video,
            setVideoId = node["playlistSetVideoId"].string,
            externalShareUrl = shareSong(id),
        )
    }

    private fun item(node: JsonElement?, typed: Boolean): CatalogItem? =
        node["musicResponsiveListItemRenderer"]?.let { row(it, typed) }
            ?: node["musicTwoRowItemRenderer"]?.let(::card)
            ?: node["musicMultiRowListItemRenderer"]?.let(::episode)

    // ---- shelves ----

    /** The token that fetches more of [node], from either of the two shapes YouTube uses. */
    fun continuation(node: JsonElement?): String? =
        node["continuations"].list.firstNotNullOfOrNull { (it["nextContinuationData"] ?: it["nextRadioContinuationData"])["continuation"].string }
            ?: (node["contents"].list + node["items"].list + node["continuationItems"].list).lastOrNull()
                .at("continuationItemRenderer", "continuationEndpoint", "continuationCommand", "token").string

    private fun shelf(node: JsonElement?, typed: Boolean): Shelf? {
        val (kind, body) = (node as? JsonObject)?.entries?.firstOrNull { it.value is JsonObject } ?: return null
        val header = body["header"]
        val title = when (kind) {
            "musicShelfRenderer" -> text(body["title"])
            "gridRenderer" -> text(header.at("gridHeaderRenderer", "title"))
            else -> text(header.at("musicCarouselShelfBasicHeaderRenderer", "title"))
        }
        val more = browse(body["bottomEndpoint"])
            ?: runs(header.at("musicCarouselShelfBasicHeaderRenderer", "title")).firstNotNullOfOrNull { browse(it["navigationEndpoint"]) }
        val rows = (body["contents"].list + body["items"].list).mapNotNull { item(it, typed) }
        // the best match of a search is the header of its own card
        val items = if (kind == "musicCardShelfRenderer") {
            val best = best(body)
            // songs listed under an artist's card do not repeat the artist
            val by = (best as? ArtistItem)?.let { CatalogArtistRef(it.title, it.id) }
            listOfNotNull(best) + rows.map { if (by != null && it is SongItem && it.artists.isEmpty()) it.copy(artists = listOf(by)) else it }
        } else rows
        return Shelf(title, more, items, continuation(body)).takeIf { items.isNotEmpty() }
    }

    private fun best(card: JsonElement?): CatalogItem? {
        val run = runs(card["title"]).firstOrNull()
        val title = run["text"].string ?: return null
        val line = line(listOf(runs(card["subtitle"])), typed = true)
        val picture = picture(card["thumbnail"])
        val video = watch(run["navigationEndpoint"])
        val id = video?.videoId ?: return browse(run["navigationEndpoint"])?.let { collection(it, title, picture, line, null, null, explicit(card)) }
        return SongItem(
            id = id, title = title, artists = line.artists, album = line.album, duration = line.seconds, musicVideoType = video.musicVideoType,
            thumbnail = picture ?: "https://i.ytimg.com/vi/$id/hqdefault.jpg", explicit = explicit(card), endpoint = video, externalShareUrl = shareSong(id),
        )
    }

    /** The lists of sections a page holds: one for most pages, two for an album or a playlist. */
    private fun sectionLists(page: JsonElement?): List<JsonElement> = page["contents"].every("sectionListRenderer")

    fun shelves(page: JsonElement?, typed: Boolean = false): List<Shelf> =
        sectionLists(page).flatMap { it["contents"].list }.mapNotNull { shelf(it, typed) }

    /** What a continuation request answers with. */
    fun more(page: JsonElement?): Shelf {
        val body = (page["continuationContents"] as? JsonObject)?.values?.firstOrNull()
            ?: page["onResponseReceivedActions"].list.firstNotNullOfOrNull { it["appendContinuationItemsAction"] }
        val rows = body["contents"].list + body["items"].list + body["continuationItems"].list
        return Shelf("", null, rows.mapNotNull { item(it, false) }, continuation(body))
    }

    // ---- whole pages ----

    fun home(page: JsonElement?): HomePage {
        val more = page.at("continuationContents", "sectionListContinuation")
        val lists = more?.let { listOf(it) } ?: sectionLists(page)
        return HomePage(
            chips = lists.firstNotNullOfOrNull { it.at("header", "chipCloudRenderer", "chips") }.list.mapNotNull { chip ->
                val node = chip["chipCloudChipRenderer"]
                HomePage.Chip(text(node["text"]), browse(node["navigationEndpoint"]), browse(node["onDeselectedCommand"])).takeIf { it.title.isNotBlank() }
            }.takeIf { it.isNotEmpty() },
            sections = lists.flatMap { it["contents"].list }.mapNotNull { shelf(it, false) }.map(::section),
            continuation = lists.firstNotNullOfOrNull(::continuation),
        )
    }

    fun section(shelf: Shelf) = HomePage.Section(title = shelf.title, endpoint = shelf.more, items = shelf.items)

    /** Mood and genre buttons, grouped the way the page groups them. */
    fun moods(page: JsonElement?): List<MoodAndGenres> = sectionLists(page).flatMap { it["contents"].list }.mapNotNull { section ->
        val body = section["gridRenderer"] ?: section["musicCarouselShelfRenderer"] ?: return@mapNotNull null
        val title = text(body.at("header", "gridHeaderRenderer", "title")).ifBlank { text(body.at("header", "musicCarouselShelfBasicHeaderRenderer", "title")) }
        val buttons = (body["items"].list + body["contents"].list).mapNotNull { entry ->
            val button = entry["musicNavigationButtonRenderer"]
            // only the coloured ones are moods; the others are the page's own tabs
            val color = button.at("solid", "leftStripeColor").string?.toLongOrNull() ?: return@mapNotNull null
            MoodAndGenres.Item(text(button["buttonText"]), color, browse(button["clickCommand"]) ?: return@mapNotNull null)
        }
        MoodAndGenres(title, buttons).takeIf { buttons.isNotEmpty() }
    }

    fun title(page: JsonElement?): String? = (page["header"] as? JsonObject)?.values?.firstNotNullOfOrNull { text(it["title"]).takeIf(String::isNotBlank) }

    fun artist(id: String, page: JsonElement?): ArtistPage? {
        val header = page.at("header", "musicImmersiveHeaderRenderer") ?: page.at("header", "musicVisualHeaderRenderer") ?: page.at("header", "musicHeaderRenderer") ?: return null
        val follow = header.at("subscriptionButton", "subscribeButtonRenderer")
        val about = text(header["description"]).ifBlank { text(page["contents"].every("musicDescriptionShelfRenderer").firstOrNull()["description"]) }
        return ArtistPage(
            artist = ArtistItem(
                id = id,
                title = text(header["title"]).ifBlank { return null },
                thumbnail = picture(header["thumbnail"]) ?: picture(header["foregroundThumbnail"]),
                channelId = follow["channelId"].string,
                shuffleEndpoint = watch(header.at("playButton", "buttonRenderer", "navigationEndpoint")),
                radioEndpoint = watch(header.at("startRadioButton", "buttonRenderer", "navigationEndpoint")),
                externalShareUrl = "https://music.youtube.com/channel/$id",
            ),
            sections = shelves(page).map { ArtistSection(it.title, it.items, it.more) },
            description = about.takeIf { it.isNotBlank() },
            subscriberCountText = text(follow["longSubscriberCountText"]).ifBlank { text(follow["subscriberCountText"]) }.takeIf { it.isNotBlank() },
            monthlyListenerCount = text(header["monthlyListenerCount"]).takeIf { it.isNotBlank() },
        )
    }

    fun album(id: String, page: JsonElement?): AlbumPage? {
        val header = page["contents"].every("musicResponsiveHeaderRenderer").firstOrNull() ?: return null
        val title = text(header["title"]).ifBlank { return null }
        val listId = page.at("microformat", "microformatDataRenderer", "urlCanonical").string?.substringAfter("list=", "")?.substringBefore('&').orEmpty()
        val artists = line(listOf(runs(header["straplineTextOne"]))).artists
        val picture = picture(header["thumbnail"]).orEmpty()
        val shelves = sectionLists(page).flatMap { it["contents"].list }
        val songs = shelves.mapNotNull { it["musicShelfRenderer"] }.flatMap { it["contents"].list }
            .mapNotNull { row(it["musicResponsiveListItemRenderer"]) as? SongItem }
        val others = shelves.mapNotNull { shelf(it, false) }.map { it.items.filterIsInstance<AlbumItem>() }.filter { it.isNotEmpty() }
        return AlbumPage(
            album = AlbumItem(
                browseId = id, playlistId = listId, title = title, artists = artists, thumbnail = picture, explicit = explicit(header),
                year = line(listOf(runs(header["subtitle"]))).year,
                externalShareUrl = "https://music.youtube.com/playlist?list=$listId",
            ),
            // a track of an album names neither the album nor, when it is the album's own, the artist
            songs = songs.map { song ->
                song.copy(
                    artists = song.artists.ifEmpty { artists }, album = CatalogAlbumRef(title, id),
                    thumbnail = song.thumbnail.takeUnless { "/hqdefault.jpg" in it } ?: picture.ifEmpty { song.thumbnail },
                )
            },
            otherVersions = others.getOrNull(0).orEmpty(),
            releasesForYou = others.getOrNull(1).orEmpty(),
            description = text(header.at("description", "musicDescriptionShelfRenderer", "description")).takeIf { it.isNotBlank() },
        )
    }

    fun playlist(id: String, page: JsonElement?): PlaylistPage? {
        val header = page["contents"].every("musicResponsiveHeaderRenderer").firstOrNull() ?: page["header"].every("musicDetailHeaderRenderer").firstOrNull()
        val body = sectionLists(page).flatMap { it["contents"].list }.firstNotNullOfOrNull { it["musicPlaylistShelfRenderer"] ?: it["musicShelfRenderer"] }
        if (header == null && body == null) return null
        val face = header.at("facepile", "avatarStackViewModel")
        val author = line(listOf(runs(header["straplineTextOne"]))).artists.firstOrNull()
            ?: face.at("text", "content").string?.let { name ->
                CatalogArtistRef(name, browse(face.at("rendererContext", "commandContext", "onTap", "innertubeCommand"))?.browseId)
            }
        // "1B views • 182 tracks • 13 hours": the count sits before the length
        val facts = segments(runs(header["secondSubtitle"])).map { part -> part.joinToString("") { it["text"].string.orEmpty() } }.filterNot(Count::matches)
        return PlaylistPage(
            playlist = playlist(id, text(header["title"]), author, facts.firstOrNull(), picture(header["thumbnail"])),
            songs = body["contents"].list.mapNotNull { row(it["musicResponsiveListItemRenderer"]) as? SongItem },
            songsContinuation = continuation(body),
        )
    }

    fun next(endpoint: WatchEndpoint, page: JsonElement?): NextResult? {
        val more = page.at("continuationContents", "playlistPanelContinuation")
        val panel = more ?: page["contents"].every("playlistPanelRenderer").firstOrNull() ?: return null
        // a song that has both a video and a recording comes wrapped with its twin
        val rows = panel["contents"].list.mapNotNull { entry ->
            entry["playlistPanelVideoRenderer"] ?: entry.at("playlistPanelVideoWrapperRenderer", "primaryRenderer", "playlistPanelVideoRenderer")
        }
        val tabs = page["contents"].every("tabRenderer").mapNotNull { browse(it["endpoint"]) }
        return NextResult(
            title = text(panel["titleText"]).ifBlank { panel["title"].string.orEmpty() }.takeIf { it.isNotBlank() },
            items = rows.mapNotNull(::queued),
            currentIndex = rows.indexOfFirst { (it["selected"] as? JsonPrimitive)?.booleanOrNull == true }.takeIf { it >= 0 },
            lyricsEndpoint = tabs.firstOrNull { it.pageType == BrowseEndpoint.MUSIC_PAGE_TYPE_TRACK_LYRICS },
            relatedEndpoint = tabs.firstOrNull { it.pageType == BrowseEndpoint.MUSIC_PAGE_TYPE_TRACK_RELATED },
            continuation = continuation(panel),
            endpoint = endpoint,
            chips = page["contents"].every("musicQueueHeaderRenderer").flatMap { it.every("chipCloudChipRenderer") }.mapNotNull { chip ->
                val target = watch(chip["navigationEndpoint"]) ?: chip["navigationEndpoint"].every("watchPlaylistEndpoint").firstOrNull()?.let {
                    WatchEndpoint(playlistId = it["playlistId"].string, params = it["params"].string)
                }
                QueueChip(text(chip["text"]), target ?: return@mapNotNull null, (chip["isSelected"] as? JsonPrimitive)?.booleanOrNull == true)
            },
        )
    }

    fun suggestions(page: JsonElement?): List<String> =
        page.every("searchSuggestionRenderer").mapNotNull { it.at("navigationEndpoint", "searchEndpoint", "query").string ?: text(it["suggestion"]).takeIf(String::isNotBlank) }

    /** The plain words of a song, from its Lyrics tab. */
    fun lyrics(page: JsonElement?): String? =
        text(page["contents"].every("musicDescriptionShelfRenderer").firstOrNull()["description"]).replace("\r\n", "\n").takeIf { it.isNotBlank() }
}
