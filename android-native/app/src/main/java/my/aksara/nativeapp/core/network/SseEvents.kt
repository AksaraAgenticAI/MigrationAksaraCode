package my.aksara.nativeapp.core.network

import java.io.IOException
import okio.BufferedSource

/** Bounded server-sent-event reader shared by every direct transport. Comment lines are keepalives. */
internal object SseEvents {
    private const val MAX_FRAME=512_000
    suspend fun read(source:BufferedSource,terminal:()->Boolean,onEvent:suspend (String)->Unit){
        val frame=StringBuilder()
        suspend fun flush(){
            if(frame.isEmpty())return
            val event=frame.toString()
            frame.clear()
            onEvent(event)
        }
        while(!source.exhausted()&&!terminal()){
            val line=source.readUtf8LineStrict(MAX_FRAME.toLong())
            if(line.isEmpty())flush()
            else if(line.startsWith("data:")){
                if(frame.isNotEmpty())frame.append('\n')
                frame.append(line.substring(5).trimStart())
                if(frame.length>MAX_FRAME)throw IOException("Provider event exceeds local safety limit")
            }
        }
        flush()
    }
}
