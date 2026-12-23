package my.aksara.nativeapp.core.network

import java.io.EOFException
import java.io.IOException
import okio.BufferedSource

/**
 * The one server-sent-event reader of every direct transport: chat providers, ChatGPT, router music and MCP.
 * It owns framing only (lines, multi-line data, comments, a missing final line break, size limits). What an
 * event means stays with each protocol. `contracts/sse-events.json` is the behaviour shared with the gateway.
 */
internal object SseEvents {
    private const val MAX_FRAME=512_000

    /** Collects `data:` lines; the blank line after them ends the event. Other fields and comments carry no answer. */
    class Frame(private val max:Int=MAX_FRAME){
        private val data=StringBuilder()
        private var open=false
        fun line(line:String):String?{
            if(line.isEmpty())return end()
            if(!line.startsWith("data:"))return null
            if(open)data.append('\n')
            open=true
            data.append(line,if(line.startsWith("data: "))6 else 5,line.length)
            if(data.length>max)throw IOException("Provider event exceeds local safety limit")
            return null
        }
        fun end():String?{
            val event=data.toString()
            data.clear();open=false
            return event.takeIf{it.isNotBlank()}
        }
    }

    /** Next line, or null at the end. The last line may come without a line break; it still belongs to the answer. */
    fun line(source:BufferedSource,max:Int=MAX_FRAME):String?{
        if(source.exhausted())return null
        return try{source.readUtf8LineStrict(max.toLong())}catch(e:EOFException){
            if(source.buffer.size in 1..max.toLong())source.readUtf8() else throw e
        }
    }
    fun lines(source:BufferedSource,max:Int=MAX_FRAME):Sequence<String> = generateSequence{line(source,max)}

    /** Complete events in order. Nothing is read beyond the event being taken. */
    fun events(lines:Sequence<String>,max:Int=MAX_FRAME):Sequence<String> = sequence{
        val frame=Frame(max)
        for(line in lines)frame.line(line)?.let{yield(it)}
        frame.end()?.let{yield(it)}
    }

    suspend fun read(source:BufferedSource,terminal:()->Boolean,onEvent:suspend (String)->Unit){
        val frame=Frame()
        while(!terminal())frame.line(line(source)?:break)?.let{onEvent(it)}
        if(!terminal())frame.end()?.let{onEvent(it)}
    }
}
