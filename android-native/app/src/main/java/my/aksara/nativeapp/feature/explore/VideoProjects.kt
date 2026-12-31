package my.aksara.nativeapp.feature.explore

import android.content.Context
import android.net.Uri
import android.util.AtomicFile
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

/** Named local projects keep URI grants and non-destructive ranges, never media bytes.
 * The active timeline also keeps the original Explore reader contract. */
internal data class VideoMedia(val uri:String,val name:String,val duration:Long) {
    init { require(uri.startsWith("content://")&&name.isNotBlank()&&name.length<=240&&duration in 1..Long.MAX_VALUE/1000) }
}
internal enum class VideoEffect { NONE, MONOCHROME, ROTATE_RIGHT }
internal data class VideoOptions(
    val precise:Boolean=true,val mute:Boolean=false,val soundtrack:String?=null,
    val height:Int=0,val effect:VideoEffect=VideoEffect.NONE
) {
    init {
        require(height in setOf(0,480,720,1080))
        require(soundtrack==null||soundtrack.startsWith("content://"))
        require(soundtrack==null||!mute)
        require(precise||(height==0&&effect==VideoEffect.NONE))
    }
}
internal data class VideoProject(
    val id:String=UUID.randomUUID().toString(),val name:String="Untitled",
    val clips:List<VideoSlice> = emptyList(),val media:List<VideoMedia> = emptyList(),
    val options:VideoOptions=VideoOptions(),val playhead:Long=0L
) {
    init {
        UUID.fromString(id);require(name.isNotBlank()&&name.length<=100)
        require(clips.size<=120&&media.size<=64&&media.map{it.uri}.distinct().size==media.size)
        require(clips.all{c->c.source.startsWith("content://")&&media.any{it.uri==c.source&&c.end<=it.duration}})
        require(playhead in 0..VideoTimeline.duration(clips))
    }
    fun withClips(items:List<VideoSlice>,time:Long=playhead)=copy(clips=items,playhead=time.coerceIn(0,VideoTimeline.duration(items)))
    fun sources():List<String> = (media.map{it.uri}+listOfNotNull(options.soundtrack)).distinct()
    fun timelineJson():String = JSONObject().put("items",JSONArray().apply {
        clips.forEach{put(JSONObject().put("uri",it.source).put("start",it.start).put("end",it.end))}
    }).put("audio",options.soundtrack.orEmpty()).put("mute",options.mute).put("precise",options.precise)
        .put("height",options.height).put("effect",options.effect.name).toString()
    private fun json()=JSONObject(timelineJson()).put("id",id).put("name",name).put("playhead",playhead)
        .put("media",JSONArray().apply{media.forEach{put(JSONObject().put("uri",it.uri).put("name",it.name).put("duration",it.duration))}})
    companion object {
        fun fromJson(data:JSONObject,legacyTitle:String="Untitled"):VideoProject {
            val items=data.getJSONArray("items")
            val clips=List(items.length()){i->items.getJSONObject(i).let{VideoSlice(it.getString("uri"),it.getLong("start"),it.getLong("end"))}}
            val media=data.optJSONArray("media")?.let{arr->List(arr.length()){i->arr.getJSONObject(i).let{VideoMedia(it.getString("uri"),it.getString("name"),it.getLong("duration"))}}}
                ?:clips.groupBy{it.source}.entries.mapIndexed{i,(uri,slices)->VideoMedia(uri,"Clip ${i+1}",slices.maxOf{it.end})}
            val effect=VideoEffect.valueOf(data.optString("effect","NONE"))
            return VideoProject(data.optString("id",UUID.randomUUID().toString()),data.optString("name",legacyTitle),clips,media,
                VideoOptions(data.optBoolean("precise",true),data.optBoolean("mute",false),data.optString("audio").takeIf{it.isNotBlank()},data.optInt("height",0),effect),
                data.optLong("playhead",0L).coerceIn(0,VideoTimeline.duration(clips)))
        }
    }
    internal fun encoded()=json()
}
internal data class VideoCatalog(val active:String,val projects:List<VideoProject>){
    init { require(projects.isNotEmpty()&&projects.size<=30&&projects.map{it.id}.distinct().size==projects.size&&projects.any{it.id==active}) }
    val project get()=projects.first{it.id==active}
    fun update(project:VideoProject):VideoCatalog{require(projects.any{it.id==project.id});return copy(projects=projects.map{if(it.id==project.id)project else it})}
    fun add(project:VideoProject)=VideoCatalog(project.id,projects+project)
    fun select(id:String)=copy(active=id)
    fun delete(id:String):VideoCatalog {
        require(id!=active)
        return copy(projects=projects.filterNot{it.id==id})
    }
    fun encode()=JSONObject().put("version",1).put("active",active).put("projects",JSONArray().apply{projects.forEach{put(it.encoded())}}).toString()
    companion object {
        fun decode(raw:String):VideoCatalog{
            val obj=JSONObject(raw);require(obj.getInt("version")==1)
            val arr=obj.getJSONArray("projects");require(arr.length() in 1..30)
            return VideoCatalog(obj.getString("active"),List(arr.length()){VideoProject.fromJson(arr.getJSONObject(it))})
        }
    }
}
internal object VideoProjectStore {
    private fun file(context:Context)=AtomicFile(File(context.noBackupFilesDir,"explore-video-projects.json"))
    @Synchronized fun readSaved(context:Context):VideoCatalog? {
        val raw=try{file(context).readFully().toString(Charsets.UTF_8)}catch(_:java.io.FileNotFoundException){""}
        if(raw.isNotBlank())return VideoCatalog.decode(raw)
        val legacy=ExploreStore.read(context,"timeline")
        if(legacy.isBlank())return null
        val project=VideoProject.fromJson(JSONObject(legacy))
        return VideoCatalog(project.id,listOf(project))
    }
    @Synchronized fun load(context:Context,title:String):VideoCatalog {
        return readSaved(context)?:VideoProject(name=title).let{VideoCatalog(it.id,listOf(it))}
    }
    fun requireGrants(context:Context,project:VideoProject) {
        val allowed=context.contentResolver.persistedUriPermissions.filter{it.isReadPermission}.map{it.uri.toString()}.toSet()
        require(project.sources().all{it in allowed}){"Media access expired. Re-import source files."}
    }
    @Synchronized fun save(context:Context,catalog:VideoCatalog) {
        requireGrants(context,catalog.project)
        val f=file(context);val out=f.startWrite()
        try{out.write(catalog.encode().toByteArray());f.finishWrite(out)}
        catch(e:Throwable){f.failWrite(out);throw e}
        // Retain previous reader schema; no source bytes/URIs leave the local store.
        ExploreStore.save(context,"timeline",catalog.project.timelineJson())
    }
    fun persistRead(context:Context,uri:Uri){
        ExploreStore.requireDocumentUri(uri)
        if(context.contentResolver.persistedUriPermissions.none{it.uri==uri&&it.isReadPermission})
            context.contentResolver.takePersistableUriPermission(uri,android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
}
/** Timeline positions use the original source clock, like OpenReel timeline-splice.ts:
 * removal keeps the pieces before/after the deleted interval rather than restarting source time.
 * OpenReel mobile-timeline-layout.ts uses a compact distinct video/audio lane. */
internal object VideoWorkspaceTimeline {
    const val VIDEO_LANE_DP=60
    const val AUDIO_LANE_DP=32
    data class Position(val clip:Int,val offset:Long)
    fun at(items:List<VideoSlice>,time:Long):Position? {
        if(items.isEmpty())return null
        val target=time.coerceIn(0,VideoTimeline.duration(items))
        var start=0L
        for((i,item) in items.withIndex()){
            val end=start+item.length
            if(target<end||i==items.lastIndex)return Position(i,(target-start).coerceIn(0,item.length))
            start=end
        }
        return null
    }
    fun time(items:List<VideoSlice>,position:Position):Long=
        VideoTimeline.startOf(items,position.clip)+position.offset.coerceIn(0,items[position.clip].length)
    fun remove(items:List<VideoSlice>,from:Long,to:Long):List<VideoSlice>{
        require(from>=0&&to>=from&&to<=VideoTimeline.duration(items))
        if(from==to)return items
        var cursor=0L
        return buildList{
            items.forEach{clip->
                val end=cursor+clip.length
                val before=minOf(end,from)-cursor
                if(before>0)add(clip.copy(end=clip.start+before))
                val after=maxOf(cursor,to)
                if(end>after)add(clip.copy(start=clip.start+(after-cursor)))
                cursor=end
            }
        }
    }
}
