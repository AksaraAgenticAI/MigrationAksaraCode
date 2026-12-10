package my.aksara.nativeapp.feature.chat.videoeditor

/** Stable presentation lanes for overlapping segments, with no timeline model mutation. */
internal fun timelinePresentationLanes(segments:List<TimelineSegment>):Map<String,Int>{
    val ends=mutableListOf<Long>()
    val lanes=linkedMapOf<String,Int>()
    segments.sortedWith(compareBy<TimelineSegment>{it.timelineStartUs}.thenBy{it.timelineEndUs}.thenBy{it.id}).forEach{segment->
        val free=ends.indexOfFirst{it<=segment.timelineStartUs}
        val lane=if(free<0){ends.add(segment.timelineEndUs);ends.lastIndex}else{ends[free]=segment.timelineEndUs;free}
        lanes[segment.id]=lane
    }
    return lanes
}
