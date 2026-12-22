package my.aksara.nativeapp.core.network

import java.io.File
import java.io.IOException
import java.io.InputStream
import kotlinx.coroutines.runBlocking
import okio.Buffer
import okio.buffer
import okio.source
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

/** Framing behaviour shared with the gateway; the same cases run in `gateway/tests/aksara-native-gateway.test.cjs`. */
class SseEventsTest {
    private val cases=JSONObject(listOf("../../contracts/sse-events.json","contracts/sse-events.json")
        .map(::File).first(File::isFile).readText()).getJSONArray("cases").let{rows->List(rows.length(),rows::getJSONObject)}

    /** Delivers at most [size] bytes per read, like a slow network. */
    private fun chunked(text:String,size:Int)=object:InputStream(){
        val bytes=text.toByteArray();var at=0
        override fun read()=if(at<bytes.size)bytes[at++].toInt() and 0xff else -1
        override fun read(target:ByteArray,off:Int,len:Int):Int{
            if(at>=bytes.size)return -1
            val n=minOf(size,len,bytes.size-at)
            bytes.copyInto(target,off,at,at+n);at+=n
            return n
        }
    }.source().buffer()
    private fun JSONObject.expected()=getJSONArray("events").let{rows->List(rows.length()){rows.getJSONObject(it).toString()}}

    @Test fun suspendingAndBlockingReadersAgreeWithTheContract(){
        assertTrue(cases.size>=12)
        for(case in cases)for(size in listOf(1,3,8192)){
            val name=case.getString("name")+" / "+size
            val stream=case.getString("stream")
            var done=false
            val suspending=mutableListOf<String>()
            runBlocking{SseEvents.read(chunked(stream,size),{done}){if(it.trim()=="[DONE]")done=true else suspending+=JSONObject(it).toString()}}
            assertEquals(name,case.expected(),suspending)
            assertEquals(name,case.getBoolean("done"),done)
            val blocking=SseEvents.events(SseEvents.lines(chunked(stream,size))).takeWhile{it.trim()!="[DONE]"}.map{JSONObject(it).toString()}.toList()
            assertEquals(name,case.expected(),blocking)
        }
    }
    @Test fun anEventIsDeliveredBeforeTheNextOneArrives(){
        val open=object:InputStream(){
            val bytes="data: {\"n\":1}\n\n".toByteArray();var at=0
            override fun read():Int{check(at<bytes.size){"Must not wait for the next event."};return bytes[at++].toInt()}
            override fun read(target:ByteArray,off:Int,len:Int):Int{target[off]=read().toByte();return 1}
        }.source().buffer()
        assertEquals("{\"n\":1}",SseEvents.events(SseEvents.lines(open)).first())
    }
    @Test fun oversizedEventsAreRefusedInsteadOfTruncated(){
        val line="data: "+"a".repeat(600)+"\n"
        assertThrows(IOException::class.java){SseEvents.events(SseEvents.lines(Buffer().writeUtf8(line+line+"\n"),1_000),1_000).toList()}
        assertThrows(IOException::class.java){SseEvents.events(SseEvents.lines(Buffer().writeUtf8("data: "+"a".repeat(2_000)+"\n\n"),1_000),1_000).toList()}
    }
}
