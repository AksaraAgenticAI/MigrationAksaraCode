package my.aksara.nativeapp.feature.explore

import org.junit.Assert.*
import org.junit.Test

class VideoTimelineTest {
    @Test fun savedTimelineReaderNeverReturnsSourceUris(){
        val raw="""{"items":[{"uri":"content://private/secret","start":100,"end":300}],"audio":"content://private/audio","mute":false,"precise":true}"""
        val summary=VideoTimeline.savedSummary(raw)
        assertTrue(summary.contains("200 ms"));assertTrue(summary.contains("100–300 ms"))
        assertTrue(summary.contains("replacement"));assertFalse(summary.contains("content://"));assertFalse(summary.contains("secret"))
    }
    @Test fun timelineEditsKeepExactSourceRangesAndRipplePositions(){
        val a=VideoSlice("content://a",100,1100)
        val b=VideoSlice("content://b",200,700)
        val original=listOf(a,b)
        val split=VideoTimeline.split(original,0,600)
        assertEquals(listOf(a.copy(end=600),a.copy(start=600),b),split)
        assertEquals(1500L,VideoTimeline.duration(split))
        assertEquals(1000L,VideoTimeline.startOf(split,2))
        val trimmed=VideoTimeline.trim(split,1,900,true)
        assertEquals(700L,VideoTimeline.startOf(trimmed,2))
        val moved=VideoTimeline.move(trimmed,2,0)
        assertEquals(b,moved.first())
        assertEquals(500L,VideoTimeline.startOf(moved,1))
        assertEquals(original,listOf(a,b))
        assertThrows(IllegalArgumentException::class.java){VideoTimeline.split(original,0,a.start)}
        assertThrows(IllegalArgumentException::class.java){VideoTimeline.split(original,0,a.end)}
    }
    @Test fun planCanOnlyUseExistingSourceRangesAndCurrentRequest(){
        val selected=listOf(VideoSlice("content://a",100,1100),VideoSlice("content://b",200,700))
        val req=VideoEditPlan.request(selected)
        val restored=VideoEditPlan.restore(req.save())
        assertEquals(req,restored)
        val prompt=VideoEditPlan.prompt(req,selected,"remove the first half of clip 1")
        assertFalse(prompt.contains("content://"))
        assertTrue(prompt.contains(req.token))
        val expected=listOf(selected[1],selected[0].copy(start=600))
        val raw=org.json.JSONObject().put("token",req.token).put("cuts",org.json.JSONArray().put(org.json.JSONObject().put("clip",2).put("startMs",200).put("endMs",700)).put(org.json.JSONObject().put("clip",1).put("startMs",600).put("endMs",1100))).toString()
        assertEquals(expected,VideoEditPlan.parse(raw,req,selected))
        assertThrows(Exception::class.java){VideoEditPlan.parse(raw,req,selected.reversed())}
        assertThrows(Exception::class.java){VideoEditPlan.parse(raw.replace(req.token,"unrelated"),req,selected)}
        assertThrows(Exception::class.java){VideoEditPlan.parse(raw.replace("\"startMs\":600","\"startMs\":0"),req,selected)}
        assertThrows(Exception::class.java){VideoEditPlan.parse(raw.replace("\"clip\":2","\"clip\":3"),req,selected)}
        assertThrows(Exception::class.java){VideoEditPlan.parse(raw.replace("\"clip\":2","\"clip\":2,\"uri\":\"content://other\""),req,selected)}
        assertThrows(Exception::class.java){VideoEditPlan.parse(raw+" trailing",req,selected)}
    }
}
