package my.aksara.engine.voice

import kotlinx.coroutines.channels.Channel
import java.text.BreakIterator
import java.util.Locale

/**
 * One serial synthesis consumer. The chat producer never waits for network/audio backpressure:
 * committed text accumulates losslessly (no separate unbounded packet queue), and a conflated
 * signal wakes the consumer. Until a trusted transport commits append-only text, callers must
 * not pass deltas here. Terminal text remains authoritative.
 */
internal class CommittedVoiceSpeech(language:String) : AutoCloseable {
    private val source=StringBuilder()
    private val changed=Channel<Unit>(Channel.CONFLATED)
    private val locale=when(language){
        "ms"->Locale.forLanguageTag("ms-MY")
        "zh"->Locale.SIMPLIFIED_CHINESE
        else->Locale.ENGLISH
    }
    private val firstMinimum=if(language=="zh")8 else 20
    private val chinese=language=="zh"
    private var cursor=0
    private var terminal=false
    private var closed=false

    @Synchronized fun append(delta:String) {
        if(closed||terminal||delta.isEmpty())return
        source.append(if(source.isEmpty())delta.trimStart() else delta)
        changed.trySend(Unit)
    }

    /** Never resend any prefix already admitted to synthesis, even if no PCM has arrived. */
    @Synchronized fun finish(answer:String):Boolean {
        if(closed)return false
        val finalText=answer.trimStart()
        if(cursor>0&&(finalText.length<cursor||!finalText.regionMatches(0,source.substring(0,cursor),0,cursor))){
            close()
            return false
        }
        source.setLength(0)
        source.append(finalText)
        terminal=true
        changed.trySend(Unit)
        return true
    }

    /** Returns only stable sentence-aligned portions before terminal; after terminal, the full
     * remaining answer is sent, grouping longer text at natural boundaries; no total length cap. */
    suspend fun next(bufferedPackets:()->Int={0}):String? {
        while(true){
            synchronized(this){
                if(closed)return null
                val remaining=source.substring(cursor)
                if(terminal){
                    if(remaining.isBlank())return null
                    while(cursor<source.length){
                        val tail=source.substring(cursor)
                        val wireEnd=VoiceTtsText.endOfPart(tail,0)
                        // Short terminal answers use one request. Long answers can synthesize
                        // a complete initial group and continue preparing the next while its
                        // PCM drains. Prefer larger groups when audio is already buffered.
                        val longThreshold=if(chinese)180 else 500
                        val baseMinimum=if(cursor==0){if(chinese)48 else 140} else if(chinese){
                            if(bufferedPackets()<8)100 else 160
                        }else{if(bufferedPackets()<8)300 else 500}
                        val minimum=maxOf(baseMinimum,minOf(9_000,source.length/(if(cursor==0)40 else 12)))
                        val boundary=if(tail.length>=longThreshold)sentenceEnd(tail,minimum,committed=false)else 0
                        val split=boundary.takeIf{it>0&&it<=wireEnd&&tail.length-it>=(if(chinese)40 else 100)}?:wireEnd
                        val end=cursor+split
                        val part=source.substring(cursor,end)
                        cursor=end
                        if(part.isNotBlank())return part
                    }
                    return null
                }
                // First meaningful sentence for responsiveness. Subsequent portions gather larger
                // groups when audio is buffered, preventing tiny paid requests and excessive prosody resets.
                val baseMinimum=if(cursor==0)firstMinimum else if(chinese)
                    (if(bufferedPackets()<8)40 else 100) else (if(bufferedPackets()<8)120 else 240)
                val minimum=maxOf(baseMinimum,if(cursor==0)0 else minOf(9_000,source.length/12))
                val end=sentenceEnd(remaining,minimum)
                if(end>0){
                    cursor+=end
                    return remaining.substring(0,end)
                }
            }
            if(changed.receiveCatching().isClosed)return null
        }
    }

    /** A boundary exactly at the current stream edge is provisional. The v3 reply envelope also
     * reserves 120 trailing characters for the gateway terminal partial marker. Incomplete abbreviations,
     * numbers and punctuation stay in the tail until the next text confirms the boundary. */
    private fun sentenceEnd(text:String,minimum:Int,committed:Boolean=true):Int {
        if(text.length<=minimum)return 0
        val iterator=BreakIterator.getSentenceInstance(locale)
        iterator.setText(text)
        iterator.first()
        var end=iterator.next()
        while(end!=BreakIterator.DONE&&end<text.length&&end<=10_000&&(!committed||cursor+end<=SAFE_COMMITTED_CHARS)){
            if(end>=minimum&&text.substring(0,end).trimEnd().trimEnd('"','”','’','）',')','】',']').lastOrNull()?.let{it in ".!?。！？"}==true)return end
            end=iterator.next()
        }
        return 0
    }

    @Synchronized override fun close(){closed=true;changed.close()}

    private companion object { const val SAFE_COMMITTED_CHARS=512_000-120 }
}
