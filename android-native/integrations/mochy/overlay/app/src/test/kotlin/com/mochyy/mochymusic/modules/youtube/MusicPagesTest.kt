// Aksara: the built-in catalog, read from pages cut down to the parts it uses. Names and links are made up; the shapes are YouTube Music's.

package com.mochyy.mochymusic.modules.youtube

import com.mochyy.mochymusic.module.catalog.AlbumItem
import com.mochyy.mochymusic.module.catalog.ArtistItem
import com.mochyy.mochymusic.module.catalog.PlaylistItem
import com.mochyy.mochymusic.module.catalog.SongItem
import com.mochyy.mochymusic.module.catalog.WatchEndpoint
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MusicPagesTest {
    private fun json(text: String): JsonElement = Json.parseToJsonElement(text)
    private fun link(name: String, id: String, type: String) =
        """{"text":"$name","navigationEndpoint":{"browseEndpoint":{"browseId":"$id","browseEndpointContextSupportedConfigs":{"browseEndpointContextMusicConfig":{"pageType":"$type"}}}}}"""
    private val dot = """{"text":" • "}"""
    private fun column(vararg runs: String) = """{"musicResponsiveListItemFlexColumnRenderer":{"text":{"runs":[${runs.joinToString(",")}]}}}"""
    private fun song(id: String, title: String, vararg about: String) = """{"musicResponsiveListItemRenderer":{
        "thumbnail":{"musicThumbnailRenderer":{"thumbnail":{"thumbnails":[{"url":"//img.example/a=w60-h60-l90","width":60},{"url":"//img.example/a=w120-h120-l90","width":120}]}}},
        "flexColumns":[${column("""{"text":"$title","navigationEndpoint":{"watchEndpoint":{"videoId":"$id","watchEndpointMusicSupportedConfigs":{"watchEndpointMusicConfig":{"musicVideoType":"MUSIC_VIDEO_TYPE_ATV"}}}}}""")},${column(*about)}],
        "playlistItemData":{"videoId":"$id"}}}"""
    private fun list(contents: String) = """{"contents":{"singleColumnBrowseResultsRenderer":{"tabs":[{"tabRenderer":{"content":{"sectionListRenderer":{"contents":[$contents]}}}}]}}}"""

    @Test fun `a song row gives the importer everything it scores on`() {
        val row = song("vid00000001", "Night Bus", link("Mira Tan", "UC1", "MUSIC_PAGE_TYPE_ARTIST"), """{"text":" & "}""", link("Oro", "UC2", "MUSIC_PAGE_TYPE_ARTIST"), dot,
            link("Last Stop", "MPREb_1", "MUSIC_PAGE_TYPE_ALBUM"), dot, """{"text":"5:55"}""")
        val song = MusicPages.shelves(json(list("""{"musicShelfRenderer":{"contents":[$row],"continuations":[{"nextContinuationData":{"continuation":"more"}}]}}"""))).single()
            .also { assertEquals("more", it.continuation) }.items.single() as SongItem
        assertEquals("vid00000001", song.id)
        assertEquals(listOf("Mira Tan", "Oro"), song.artists.map { it.name })
        assertEquals("Last Stop", song.album?.name)
        assertEquals(355, song.duration)
        assertEquals(WatchEndpoint.MUSIC_VIDEO_TYPE_ATV, song.musicVideoType)
        assertEquals("https://img.example/a=w544-h544-l90", song.thumbnail)
    }

    @Test fun `names without links are found and counts are not taken for names`() {
        val plain = MusicPages.shelves(json(list("""{"musicShelfRenderer":{"contents":[${song("v1", "A", """{"text":"Mira Tan, Oro"}""", dot, """{"text":"2.7B plays"}""", dot, """{"text":"3:01"}""")}]}}""")))
        assertEquals(listOf("Mira Tan", "Oro"), (plain.single().items.single() as SongItem).artists.map { it.name })
        // a mixed search says what each row is first
        val typed = MusicPages.shelves(json(list("""{"musicShelfRenderer":{"contents":[${song("v1", "A", """{"text":"Song"}""", dot, """{"text":"Mira Tan"}""")}]}}""")), typed = true)
        assertEquals(listOf("Mira Tan"), (typed.single().items.single() as SongItem).artists.map { it.name })
    }

    @Test fun `songs under an artist's card belong to that artist`() {
        val card = """{"musicCardShelfRenderer":{"title":{"runs":[${link("Mira Tan", "UC1", "MUSIC_PAGE_TYPE_ARTIST")}]},"subtitle":{"runs":[{"text":"Artist"}]},"contents":[${song("v1", "A", """{"text":"Song"}""", dot, """{"text":"3:01"}""")}]}}"""
        val items = MusicPages.shelves(json(list(card)), typed = true).single().items
        assertEquals("UC1", (items[0] as ArtistItem).id)
        assertEquals("Mira Tan", (items[1] as SongItem).artists.single().name)
    }

    @Test fun `cards become albums, playlists and artists`() {
        fun card(title: String, id: String, type: String, about: String) =
            """{"musicTwoRowItemRenderer":{"title":{"runs":[{"text":"$title"}]},"subtitle":{"runs":[$about]},"navigationEndpoint":{"browseEndpoint":{"browseId":"$id","browseEndpointContextSupportedConfigs":{"browseEndpointContextMusicConfig":{"pageType":"$type"}}}}}}"""
        val items = MusicPages.shelves(json(list("""{"musicCarouselShelfRenderer":{"header":{"musicCarouselShelfBasicHeaderRenderer":{"title":{"runs":[{"text":"For you"}]}}},"contents":[
            ${card("Last Stop", "MPREb_1", "MUSIC_PAGE_TYPE_ALBUM", """{"text":"Album"},$dot,{"text":"Mira Tan"},$dot,{"text":"1978"}""")},
            ${card("Rain", "VLPL9", "MUSIC_PAGE_TYPE_PLAYLIST", """{"text":"Playlist"},$dot,{"text":"40 songs"}""")},
            ${card("Mira Tan", "UC1", "MUSIC_PAGE_TYPE_ARTIST", """{"text":"1.2M subscribers"}""")}]}}"""))).single().items
        val album = items[0] as AlbumItem
        assertEquals("Mira Tan" to 1978, album.artists?.single()?.name to album.year)
        assertEquals("PL9", (items[1] as PlaylistItem).id)
        assertEquals("UC1", (items[2] as ArtistItem).id)
    }

    @Test fun `album tracks take what the page says once`() {
        val header = """{"musicResponsiveHeaderRenderer":{"title":{"runs":[{"text":"Last Stop"}]},"subtitle":{"runs":[{"text":"Album"},$dot,{"text":"1978"}]},"straplineTextOne":{"runs":[${link("Mira Tan", "UC1", "MUSIC_PAGE_TYPE_ARTIST")}]}}}"""
        val track = """{"musicResponsiveListItemRenderer":{"flexColumns":[${column("""{"text":"Night Bus"}""")},{"musicResponsiveListItemFlexColumnRenderer":{"text":{}}}],"fixedColumns":[{"musicResponsiveListItemFixedColumnRenderer":{"text":{"runs":[{"text":"4:16"}]}}}],"playlistItemData":{"videoId":"v1"}}}"""
        val page = MusicPages.album("MPREb_1", json("""{"contents":{"twoColumnBrowseResultsRenderer":{"tabs":[{"tabRenderer":{"content":{"sectionListRenderer":{"contents":[$header]}}}}],
            "secondaryContents":{"sectionListRenderer":{"contents":[{"musicShelfRenderer":{"contents":[$track]}}]}}}},"microformat":{"microformatDataRenderer":{"urlCanonical":"https://music.youtube.com/playlist?list=OLAK5uy_x"}}}"""))!!
        assertEquals("OLAK5uy_x" to 1978, page.album.playlistId to page.album.year)
        val song = page.songs.single()
        assertEquals(listOf("Mira Tan", "Last Stop", 256), listOf(song.artists.single().name, song.album?.name, song.duration))
    }

    @Test fun `a long playlist carries on from either kind of token`() {
        val last = """{"continuationItemRenderer":{"continuationEndpoint":{"continuationCommand":{"token":"next"}}}}"""
        val more = MusicPages.more(json("""{"onResponseReceivedActions":[{"appendContinuationItemsAction":{"continuationItems":[${song("v1", "A", """{"text":"B"}""")},$last]}}]}"""))
        assertEquals(1 to "next", more.items.size to more.continuation)
        assertNull(MusicPages.more(json("""{"continuationContents":{"musicPlaylistShelfContinuation":{"contents":[]}}}""")).continuation)
    }

    @Test fun `an unknown page is empty instead of a crash`() {
        for (page in listOf(JsonNull, json("{}"), json("""{"contents":[1,"x",null]}"""), json(list("""{"brandNewRenderer":{"contents":[{"odd":1}]}}""")))) {
            assertTrue(MusicPages.shelves(page).isEmpty())
            assertTrue(MusicPages.home(page).sections.isEmpty())
            assertNull(MusicPages.artist("a", page)); assertNull(MusicPages.album("a", page)); assertNull(MusicPages.playlist("a", page))
            assertNull(MusicPages.next(WatchEndpoint("v"), page)); assertNull(MusicPages.lyrics(page))
        }
    }

    @Test fun `captions keep their times and drop empty lines`() {
        val cues = YouTubeMusicModule.cues(json("""{"events":[{"tStartMs":0,"dDurationMs":900},{"tStartMs":1000,"dDurationMs":500,"segs":[{"utf8":"la "},{"utf8":"la"}]}]}"""))
        assertEquals(listOf(Triple(1000L, 1500L, "la la")), cues.map { Triple(it.startMs, it.endMs, it.text) })
    }

    @Test fun `lyrics are only timed for a recording of the same length`() {
        val rows = json("""[{"duration":300,"syncedLyrics":"[00:01.00]long cut","plainLyrics":"long cut"},{"duration":201.5,"syncedLyrics":"[00:01.00]right","plainLyrics":"right"},{"duration":200,"instrumental":true}]""").list
        assertEquals("[00:01.00]right", OpenLyricsModule.choose(rows, 200_000))
        assertEquals("right", OpenLyricsModule.choose(rows, 210_000))
        assertNull(OpenLyricsModule.choose(rows, 90_000))
    }
}
