package my.aksara.nativeapp.feature.chat

import android.text.Html
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import my.aksara.nativeapp.core.network.awaitBoundedText
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

internal data class OpenMusicPlaylist(val title:String,val query:String)
internal data class CommonsCursor(val token:String,val offset:String)
internal data class CommonsPage(val tracks:List<AksaraStreamTrack>,val next:CommonsCursor?)

/** Actual open-license recordings, not a fabricated playlist or an unofficial music-service scraper. */
internal object AksaraOpenMusic {
    val playlists=listOf(
        OpenMusicPlaylist("Classical Essentials","classical music"),
        OpenMusicPlaylist("Piano Sessions","piano music"),
        OpenMusicPlaylist("Acoustic Guitar","acoustic guitar music"),
        OpenMusicPlaylist("Jazz Recordings","jazz music"),
        OpenMusicPlaylist("Orchestral","orchestra music"),
        OpenMusicPlaylist("Traditional Music","traditional music")
    )
    private val client=OkHttpClient.Builder().connectTimeout(12,TimeUnit.SECONDS)
        .readTimeout(20,TimeUnit.SECONDS).callTimeout(30,TimeUnit.SECONDS)
        .followRedirects(false).followSslRedirects(false).build()

    suspend fun page(query:String,cursor:CommonsCursor?=null):CommonsPage=withContext(Dispatchers.IO){
        val builder=HttpUrl.Builder().scheme("https").host("commons.wikimedia.org").addPathSegments("w/api.php")
            .addQueryParameter("action","query").addQueryParameter("format","json")
            .addQueryParameter("formatversion","2").addQueryParameter("generator","search")
            .addQueryParameter("gsrnamespace","6").addQueryParameter("gsrlimit","24")
            .addQueryParameter("gsrsearch","filetype:audio "+query.trim())
            .addQueryParameter("prop","imageinfo").addQueryParameter("iiprop","url|mime|extmetadata")
            .addQueryParameter("iiextmetadatalanguage","en")
        cursor?.let{builder.addQueryParameter("continue",it.token).addQueryParameter("gsroffset",it.offset)}
        val response=client.newCall(Request.Builder().url(builder.build())
            .header("User-Agent","Aksara/1.0 (Android open music player; https://github.com/AksaraAgenticAI/MigrationAksaraCode)")
            .build()).awaitBoundedText(4_000_000)
        if(!response.isSuccessful)throw IOException("Music catalog HTTP "+response.code)
        val root=JSONObject(response.text)
        if(root.has("error"))throw IOException("Music catalog returned an error")
        val pages=root.optJSONObject("query")?.optJSONArray("pages")
        val tracks=if(pages==null)emptyList() else (0 until pages.length()).mapNotNull{pages.optJSONObject(it)}.sortedBy{it.optInt("index",Int.MAX_VALUE)}.mapNotNull(::parseTrack)
        val next=root.optJSONObject("continue")?.let{continuation->
            val offset=continuation.optString("gsroffset")
            val token=continuation.optString("continue")
            if(offset.isNotBlank()&&token.isNotBlank())CommonsCursor(token,offset) else null
        }
        CommonsPage(tracks.distinctBy{it.id},next)
    }
    private fun text(value:String)=if(value.any{it=='<'||it=='&'})Html.fromHtml(value,Html.FROM_HTML_MODE_LEGACY).toString().trim() else value.trim()
    private fun httpsHost(value:String,host:String):String? {
        val url=value.toHttpUrlOrNull()?:return null
        return url.takeIf{it.isHttps&&it.host==host&&it.username.isEmpty()&&it.password.isEmpty()&&it.fragment==null}?.toString()
    }
    internal fun parseTrack(page:JSONObject):AksaraStreamTrack? {
        val info=page.optJSONArray("imageinfo")?.optJSONObject(0)?:return null
        if(!info.optString("mime").startsWith("audio/"))return null
        val media=httpsHost(info.optString("url"),"upload.wikimedia.org")?:return null
        val source=httpsHost(info.optString("descriptionurl"),"commons.wikimedia.org")?:return null
        val metadata=info.optJSONObject("extmetadata")?:return null
        fun field(name:String)=text(metadata.optJSONObject(name)?.optString("value").orEmpty())
        val license=field("LicenseShortName")
        // Admit only the explicitly listed open-license recordings; keep creator and source attribution.
        // Avoid accepting unidentified or non-commercial-only recordings.
        val pd=license.equals("Public domain",true)
        val cc0=license.equals("CC0",true)||license.equals("CC0 1.0",true)
        val ccBy=license in setOf("CC BY 2.0","CC BY 2.5","CC BY 3.0","CC BY 4.0","CC BY-SA 2.0","CC BY-SA 2.5","CC BY-SA 3.0","CC BY-SA 4.0")
        if(!pd&&!cc0&&!ccBy)return null
        val licenseUrl=httpsHost(field("LicenseUrl").replaceFirst("http://","https://"),"creativecommons.org")
        if(ccBy&&licenseUrl==null)return null
        val artist=field("Artist").ifBlank{field("Attribution")}
        if(ccBy&&artist.isBlank())return null
        val id=page.optLong("pageid").takeIf{it>0}?:return null
        val filename=page.optString("title").removePrefix("File:").substringBeforeLast('.').replace('_',' ').trim()
        val title=field("ObjectName").ifBlank{filename}.takeIf{it.isNotBlank()}?:return null
        return AksaraStreamTrack(id.toString(),title,artist.ifBlank{"Uncredited recording"},null,null,media,
            AksaraStreamProvider.COMMONS,null,"Open-license audio",license,licenseUrl,source)
    }
}
