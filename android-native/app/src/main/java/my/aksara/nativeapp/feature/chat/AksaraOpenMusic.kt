package my.aksara.nativeapp.feature.chat

import android.content.Context
import android.text.Html
import kotlinx.coroutines.*
import my.aksara.nativeapp.core.network.awaitBoundedText
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

internal data class OpenMusicPlaylist(val title:String,val query:String,val icon:String)
internal data class MusicCursor(val page:Int)
internal data class MusicPage(val tracks:List<AksaraStreamTrack>,val next:MusicCursor?)
internal object AksaraOpenMusic {
    val playlists=listOf(OpenMusicPlaylist("Indie Mix","indie","music"),OpenMusicPlaylist("Chill","chill","audio"),
        OpenMusicPlaylist("Electronic","electronic","waveform"),OpenMusicPlaylist("Acoustic","acoustic","music"),
        OpenMusicPlaylist("Jazz & Blues","jazz","audio"),OpenMusicPlaylist("Instrumental","instrumental","music"))
    private val client=my.aksara.nativeapp.core.network.SharedHttp.builder().connectTimeout(10,TimeUnit.SECONDS).readTimeout(15,TimeUnit.SECONDS)
        .callTimeout(20,TimeUnit.SECONDS).followRedirects(false).followSslRedirects(false).build()
    private fun url(host:String,path:String)=HttpUrl.Builder().scheme("https").host(host).addPathSegments(path)
    private suspend fun body(url:HttpUrl):String{
        val response=client.newCall(Request.Builder().url(url).header("User-Agent","Aksara/1.0 (Android music discovery; https://github.com/AksaraAgenticAI/MigrationAksaraCode)").build()).awaitBoundedText(4_000_000)
        if(!response.isSuccessful)throw IOException("Catalog HTTP "+response.code)
        return response.text
    }
    private fun rows(a:JSONArray?)=(0 until (a?.length()?:0)).mapNotNull{a?.optJSONObject(it)}
    private fun clean(s:String)=if(s.any{it=='<'||it=='&'})Html.fromHtml(s,Html.FROM_HTML_MODE_LEGACY).toString().trim()else s.trim()
    private fun https(s:String):String?{
        val u=s.replaceFirst("http://","https://").toHttpUrlOrNull()?:return null
        return u.takeIf{it.isHttps&&it.username.isEmpty()&&it.password.isEmpty()&&it.fragment==null}?.toString()
    }
    private fun owned(s:String,domain:String):String?=https(s)?.takeIf{v->v.toHttpUrlOrNull()?.host?.let{it==domain||it.endsWith("."+domain)}==true}
    private fun license(s:String):String?{
        val u=owned(s,"creativecommons.org")?:return null
        val parts=u.toHttpUrlOrNull()!!.pathSegments
        return u.takeIf{(parts.firstOrNull()=="licenses"&&parts.getOrNull(1) in setOf("by","by-sa"))||(parts.firstOrNull()=="publicdomain"&&parts.getOrNull(1) in setOf("zero","mark"))}
    }
    private fun track(id:String,title:String,artist:String,stream:String,source:String,rights:String,provider:AksaraStreamProvider,art:String?=null,album:String?=null):AksaraStreamTrack?{
        val l=license(rights)?:return null
        val media=https(stream)?:return null
        val landing=https(source)?:return null
        if(id.isBlank()||title.isBlank()||artist.isBlank())return null
        val credit=clean(title)+" · "+clean(artist)+" · "+l
        return AksaraStreamTrack(id,clean(title),clean(artist),album,art?.let(::https),media,provider,null,"Open-license music",credit,l,landing)
    }
    internal fun parseMixter(row:JSONObject):AksaraStreamTrack?{
        val file=rows(row.optJSONArray("files")).firstOrNull{it.optString("file_name").endsWith(".mp3",true)||it.optString("download_url").substringBefore('?').endsWith(".mp3",true)}?:return null
        val media=owned(file.optString("download_url"),"ccmixter.org")?:return null
        val landing=owned(row.optString("file_page_url"),"ccmixter.org")?:return null
        return track(row.optString("upload_id"),row.optString("upload_name"),row.optString("user_real_name").ifBlank{row.optString("user_name")},media,landing,row.optString("license_url"),AksaraStreamProvider.CCMIXTER)
    }
    private suspend fun mixter(q:String,page:Int):List<AksaraStreamTrack>{
        val u=url("ccmixter.org","api/query").addQueryParameter("f","json").addQueryParameter("dataview","info")
            .addQueryParameter("reqtags","remix").addQueryParameter("lic","by").addQueryParameter("search",q)
            .addQueryParameter("limit","20").addQueryParameter("offset",((page-1)*20).toString()).build()
        return rows(JSONArray(body(u))).mapNotNull(::parseMixter)
    }
    internal fun parseArchive(id:String,data:JSONObject):List<AksaraStreamTrack>{
        val m=data.optJSONObject("metadata")?:return emptyList()
        val rights=license(m.optString("licenseurl"))?:return emptyList()
        if(m.optString("mediatype")!="audio")return emptyList()
        val creator=m.optString("creator").takeIf{it.isNotBlank()}?:return emptyList()
        return rows(data.optJSONArray("files")).mapNotNull{file->
            val name=file.optString("name")
            if(!name.endsWith(".mp3",true)||file.optString("source") !in setOf("original","derivative")||file.optString("private")=="true")return@mapNotNull null
            val title=file.optString("title").ifBlank{name.substringBeforeLast('.').replace('_',' ')}
            val media=url("archive.org","download").addPathSegment(id).addPathSegments(name).build().toString()
            track(id+":"+name,title,file.optString("artist").ifBlank{creator},media,url("archive.org","details").addPathSegment(id).build().toString(),rights,AksaraStreamProvider.ARCHIVE,album=m.optString("title"))
        }
    }
    private suspend fun archive(q:String,page:Int):List<AksaraStreamTrack>{
        val escaped=q.replace("\\","\\\\").replace("\"","\\\"")
        val u=url("archive.org","advancedsearch.php").addQueryParameter("q","collection:netlabels AND mediatype:audio AND (subject:\""+escaped+"\" OR title:\""+escaped+"\")")
            .addQueryParameter("fl[]","identifier").addQueryParameter("rows","4").addQueryParameter("page",page.toString()).addQueryParameter("output","json").build()
        val docs=JSONObject(body(u)).optJSONObject("response")?.optJSONArray("docs")
        return rows(docs).mapNotNull{it.optString("identifier").takeIf{v->v.isNotBlank()}}.flatMap{id->
            try{parseArchive(id,JSONObject(body(url("archive.org","metadata").addPathSegment(id).build())))}catch(e:CancellationException){throw e}catch(_:Exception){emptyList()}
        }
    }
    internal fun parseOpenverse(r:JSONObject):AksaraStreamTrack?{
        if(r.optString("category")!="music"||r.optBoolean("mature"))return null
        val source=r.optString("source").lowercase()
        // Openverse is an index; only providers already selected for this player are accepted.
        if(source !in setOf("ccmixter","internet_archive","archive","archive.org"))return null
        val domain=if(source=="ccmixter")"ccmixter.org" else "archive.org"
        val stream=owned(r.optString("url"),domain)?:return null
        val landing=owned(r.optString("foreign_landing_url"),domain)?:return null
        return track(r.optString("id"),r.optString("title"),r.optString("creator"),stream,landing,r.optString("license_url"),AksaraStreamProvider.OPENVERSE,r.optString("thumbnail"))
    }
    private suspend fun openverse(q:String,page:Int):List<AksaraStreamTrack>{
        val u=url("api.openverse.org","v1/audio/").addQueryParameter("q",q).addQueryParameter("category","music")
            .addQueryParameter("license","by,by-sa,cc0,pdm").addQueryParameter("page_size","20").addQueryParameter("page",page.toString()).build()
        return rows(JSONObject(body(u)).optJSONArray("results")).mapNotNull(::parseOpenverse)
    }
    internal fun unique(tracks:List<AksaraStreamTrack>):List<AksaraStreamTrack>{
        val urls=mutableSetOf<String>();val names=mutableSetOf<Pair<String,String>>()
        return tracks.filter{track->
            val key=track.title.trim().lowercase() to track.artist.trim().lowercase()
            if(track.streamUrl in urls||key in names)false else {urls.add(track.streamUrl);names.add(key);true}
        }
    }
    // Curated from the artist's official CC BY 4.0 catalog; the filename is not inferred from the title.
    private data class DirectMusic(val title:String,val filename:String,val tags:String)
    private val directMusic=listOf(
        DirectMusic("Carefree","Carefree.mp3","indie acoustic instrumental"),
        DirectMusic("Life of Riley","Life of Riley.mp3","indie acoustic instrumental"),
        DirectMusic("Wallpaper","Wallpaper.mp3","chill electronic instrumental"),
        DirectMusic("Dreamer","Dreamer.mp3","chill instrumental"),
        DirectMusic("Chill Wave","Chill Wave.mp3","chill electronic instrumental"),
        DirectMusic("Cipher","Cipher2.mp3","electronic instrumental"),
        DirectMusic("District Four","District Four.mp3","electronic instrumental"),
        DirectMusic("Bossa Antigua","Bossa Antigua.mp3","jazz chill instrumental"),
        DirectMusic("Airport Lounge","Airport Lounge.mp3","jazz chill instrumental"),
        DirectMusic("Local Forecast - Elevator","Local Forecast - Elevator.mp3","jazz instrumental"),
        DirectMusic("Lobby Time","Lobby Time.mp3","jazz instrumental")
    )
    private fun directTracks(q:String):List<AksaraStreamTrack> = directMusic.filter{
        q.isBlank()||it.title.contains(q,true)||it.tags.contains(q,true)||"Kevin MacLeod".contains(q,true)
    }.mapNotNull{
        track("incompetech:"+it.filename,it.title,"Kevin MacLeod",
            url("incompetech.com","music/royalty-free/mp3-royaltyfree").addPathSegment(it.filename).build().toString(),
            url("incompetech.com","music/royalty-free/index.html").addQueryParameter("keywords",it.title).addQueryParameter("Search","Search").build().toString(),
            "https://creativecommons.org/licenses/by/4.0/",AksaraStreamProvider.INCOMPETECH)
    }
    private val playbackProbeClient=client.newBuilder().connectTimeout(5,TimeUnit.SECONDS)
        .readTimeout(5,TimeUnit.SECONDS).callTimeout(7,TimeUnit.SECONDS).build()
    // Probe the actual response bytes, not just a catalog entry or a nominal URL.
    // Never follow an untrusted redirect. A failed probe is not a playable result.
    private suspend fun reachable(track:AksaraStreamTrack):Boolean=withContext(Dispatchers.IO){
        try{
            ensureActive()
            var endpoint=track.streamUrl.toHttpUrlOrNull()?:return@withContext false
            val domain=when(track.provider){
                AksaraStreamProvider.INCOMPETECH->"incompetech.com"
                AksaraStreamProvider.CCMIXTER->"ccmixter.org"
                AksaraStreamProvider.ARCHIVE->"archive.org"
                AksaraStreamProvider.OPENVERSE->if(owned(track.streamUrl,"ccmixter.org")!=null)"ccmixter.org" else "archive.org"
                else->return@withContext false
            }
            repeat(4){
                ensureActive()
                if(owned(endpoint.toString(),domain)==null)return@withContext false
                val result=playbackProbeClient.newCall(Request.Builder().url(endpoint)
                    .header("Range","bytes=0-31").header("Accept","audio/*,application/octet-stream").build()).execute().use{r->
                    if(r.code in 300..399){
                        r.header("Location")?.let{endpoint.resolve(it)} ?: return@withContext false
                    }else{
                        if(!r.isSuccessful)return@withContext false
                        val mime=r.header("Content-Type").orEmpty().substringBefore(';').lowercase()
                        if(!mime.startsWith("audio/")&&mime!="application/octet-stream")return@withContext false
                        val stream=r.body?.byteStream()?:return@withContext false
                        val data=ByteArray(4)
                        var count=0
                        while(count<data.size){val n=stream.read(data,count,data.size-count);if(n<=0)break;count+=n}
                        val mp3=count>=3&&((data[0]==73.toByte()&&data[1]==68.toByte()&&data[2]==51.toByte())||
                            ((data[0].toInt() and 255)==255&&(data[1].toInt() and 224)==224))
                        val ogg=count==4&&String(data,Charsets.US_ASCII)=="OggS"
                        val wave=count==4&&String(data,Charsets.US_ASCII)=="RIFF"
                        val flac=count==4&&String(data,Charsets.US_ASCII)=="fLaC"
                        return@withContext mp3||ogg||wave||flac
                    }
                }
                endpoint=result
            }
            false
        }catch(e:CancellationException){throw e}catch(_:Exception){false}
    }
    private suspend fun reachableTracks(tracks:List<AksaraStreamTrack>):List<AksaraStreamTrack> = coroutineScope{
        tracks.chunked(6).flatMap{batch->batch.map{candidate->async{candidate.takeIf{reachable(candidate)}}}.awaitAll().filterNotNull()}
    }
    suspend fun page(query:String,cursor:MusicCursor?=null):MusicPage=withContext(Dispatchers.IO){
        val requested=cursor?.page?:1
        if(requested==1){
            val direct=reachableTracks(directTracks(query))
            if(direct.isNotEmpty())return@withContext MusicPage(direct,MusicCursor(2))
        }
        val n=(requested-1).coerceAtLeast(1)
        suspend fun attempt(block:suspend()->List<AksaraStreamTrack>):List<AksaraStreamTrack>?=try{block()}catch(e:CancellationException){throw e}catch(_:Exception){null}
        val primary=async{attempt{mixter(query,n)}}
        val secondary=async{attempt{archive(query,n)}}
        val extra=async{attempt{openverse(query,n)}}
        val results=listOf(primary.await(),secondary.await(),extra.await())
        if(results.all{it==null})throw IOException("Music sources unavailable")
        val combined=reachableTracks(unique(results.filterNotNull().flatten()).take(24))
        MusicPage(combined,if(combined.isEmpty())null else MusicCursor(maxOf(3,requested+1)))
    }
    // A cached catalog is rechecked for reachable audio bytes before being offered again.
    suspend fun cached(context:Context,query:String):List<AksaraStreamTrack> = withContext(Dispatchers.IO){
        val entries=runCatching{
            val raw=context.getSharedPreferences("aksara_music_discovery_v3",Context.MODE_PRIVATE).getString(query,"[]")?:"[]"
            rows(JSONArray(raw)).mapNotNull{r->
                val provider=runCatching{AksaraStreamProvider.valueOf(r.optString("provider"))}.getOrNull()?:return@mapNotNull null
                if(provider==AksaraStreamProvider.RADIO_BROWSER)return@mapNotNull null
                track(r.optString("id"),r.optString("title"),r.optString("artist"),r.optString("stream"),r.optString("source"),r.optString("license"),provider,r.optString("art"),r.optString("album"))
            }
        }.getOrDefault(emptyList())
        reachableTracks(entries)
    }
    suspend fun store(context:Context,query:String,tracks:List<AksaraStreamTrack>)=withContext(Dispatchers.IO){
        if(tracks.isNotEmpty()){
            val a=JSONArray();tracks.forEach{t->a.put(JSONObject().put("id",t.id).put("title",t.title).put("artist",t.artist).put("stream",t.streamUrl).put("source",t.sourceUrl).put("license",t.licenseUrl).put("provider",t.provider.name).put("art",t.artworkUrl).put("album",t.album))}
            context.getSharedPreferences("aksara_music_discovery_v3",Context.MODE_PRIVATE).edit().putString(query,a.toString()).apply()
        }
    }
}
