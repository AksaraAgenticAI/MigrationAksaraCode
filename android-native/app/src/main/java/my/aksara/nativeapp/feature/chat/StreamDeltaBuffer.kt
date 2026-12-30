package my.aksara.nativeapp.feature.chat

/** Lossless stream-to-frame aggregation. Mutable only on the owning chat coroutine.
 * A one-delta frame can publish its original immutable string without copying. A burst
 * only reuses bounded scratch capacity; large bursts never keep a giant backing array
 * alive for the rest of a long session. No change to cadence, checkpoint, Stop or text. */
internal class StreamDeltaBuffer(private val publish:(String)->Unit) {
    private var first:String?=null
    private var combined=false
    private var scratch=StringBuilder()
    fun append(text:String) {
        if(text.isEmpty())return
        val initial=first
        if(initial==null){first=text;return}
        if(!combined){scratch.append(initial);combined=true}
        scratch.append(text)
    }
    fun flush() {
        val initial=first?:return
        val batch=if(combined)scratch.toString() else initial
        first=null;combined=false
        if(scratch.capacity()>64*1024)scratch=StringBuilder() else scratch.setLength(0)
        publish(batch)
    }
}
