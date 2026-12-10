package my.aksara.nativeapp

import my.aksara.nativeapp.feature.chat.videoeditor.TimelineSegment
import my.aksara.nativeapp.feature.chat.videoeditor.timelinePresentationLanes
import org.junit.Assert.*
import org.junit.Test

class TimelinePresentationTest {
    private fun clip(id:String,start:Long,end:Long)=TimelineSegment(
        id=id,trackId="track",assetUri="content://test/$id",sourceStartUs=0L,
        sourceEndUs=end-start,timelineStartUs=start,timelineDurationUs=end-start
    )
    @Test fun overlapsAreSeparateAndAdjacentClipsReuseLane(){
        val segments=listOf(clip("a",0,100),clip("b",20,60),clip("c",60,90),clip("d",100,120))
        val lanes=timelinePresentationLanes(segments)
        assertEquals(mapOf("a" to 0,"b" to 1,"c" to 1,"d" to 0),lanes)
        assertEquals(lanes,timelinePresentationLanes(segments.reversed()))
        assertTrue(timelinePresentationLanes(emptyList()).isEmpty())
    }
}
