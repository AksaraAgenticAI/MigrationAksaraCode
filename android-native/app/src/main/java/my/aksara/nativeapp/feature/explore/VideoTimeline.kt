package my.aksara.nativeapp.feature.explore

/** Single sequential media track; source times are half-open milliseconds.
 * Modified from OpenReel clip-fragments.ts and ripple-trim-playhead.ts (MIT,
 * ed150e8900a6b75713d4fd57418ea132e1a0a888). The single track closes gaps by
 * deriving positions from preceding durations. No speed/overlay claim. */
internal data class VideoSlice(val source:String,val start:Long,val end:Long){
    init { require(source.isNotBlank() && start>=0 && end>start && end<=Long.MAX_VALUE/1000) }
    val length get()=end-start
}
internal object VideoTimeline {
    fun duration(items:List<VideoSlice>)=items.fold(0L){sum,item->Math.addExact(sum,item.length)}
    fun startOf(items:List<VideoSlice>,index:Int):Long {
        require(index in items.indices)
        return duration(items.take(index))
    }
    // Like OpenReel's strict interior playhead split, preserve source ranges and exclusive right edge.
    fun split(items:List<VideoSlice>,index:Int,sourceTime:Long):List<VideoSlice>{
        val item=items[index]
        require(sourceTime>item.start && sourceTime<item.end)
        return items.take(index)+listOf(item.copy(end=sourceTime),item.copy(start=sourceTime))+items.drop(index+1)
    }
    fun trim(items:List<VideoSlice>,index:Int,sourceTime:Long,trimStart:Boolean):List<VideoSlice>{
        val item=items[index]
        require(sourceTime>item.start && sourceTime<item.end)
        return items.toMutableList().apply{set(index,if(trimStart)item.copy(start=sourceTime) else item.copy(end=sourceTime))}
    }
    fun move(items:List<VideoSlice>,index:Int,to:Int):List<VideoSlice>{
        require(index in items.indices && to in items.indices)
        return items.toMutableList().apply{add(to,removeAt(index))}
    }
    /** Metadata only: no URI, filename, file grant, bytes, frames or private AI request. */
    fun savedSummary(raw:String):String {
        if(raw.isBlank())return ""
        val data=org.json.JSONObject(raw)
        val clips=data.getJSONArray("items")
        val ranges=List(clips.length()){i->clips.getJSONObject(i).let{VideoSlice("selected",it.getLong("start"),it.getLong("end"))}}
        val audio=if(data.getBoolean("mute"))"muted" else if(data.optString("audio").isNotBlank())"replacement" else "original"
        return "Saved timeline metadata: ${ranges.size} clips, ${duration(ranges)} ms; audio $audio; ${if(data.optBoolean("precise",true))"precise render" else "fast keyframe copy"}.\n"+
            ranges.take(50).mapIndexed{i,c->"Clip ${i+1}: ${c.start}–${c.end} ms"}.joinToString("\n")+
            (if(ranges.size>50)"\n[Additional clips omitted from the reader.]" else "")
    }
}
