package my.aksara.nativeapp.core.design

internal data class MarkdownFenceSlice(val text: String, val language: String? = null)

private val fencePattern=Regex("(?m)^(`{3,}|~{3,})([A-Za-z0-9_+.#-]*)[ \\t]*\\r?\\n")

/** Same fence grammar as the original segmentation. Only commit a close whose
 * terminating newline has arrived; a provisional close at EOF may be changed
 * by later characters. Until a fence is closed, keep the original prose path.
 *
 * Append-only ordinary prose needs only a search of its newly appended lines;
 * settled code and preceding prose are also never segmented again. */
internal class MarkdownFenceCursor {
    private var previous = ""
    private var result: List<MarkdownFenceSlice> = listOf(MarkdownFenceSlice(""))
    private val settled = ArrayList<MarkdownFenceSlice>()
    private var cursor = 0
    private var search = 0

    fun split(source: String): List<MarkdownFenceSlice> {
        if (source == previous) return result
        if (!source.startsWith(previous)) {
            settled.clear()
            cursor = 0
            search = 0
        }

        val provisional=ArrayList<MarkdownFenceSlice>()
        var remainder=cursor
        while(cursor<source.length) {
            val open=fencePattern.find(source,search)
            if(open==null){
                // An opening fence requires a newline. The final unfinished
                // line alone can become an opening on the next append.
                search=(source.lastIndexOf('\n')+1).coerceAtLeast(cursor)
                break
            }
            val fence=open.groupValues[1]
            val close=Regex("(?m)^"+Regex.escape(fence)+"["+fence.first()+"]*[ \\t]*(?:\\r?\\n|$)").find(source,open.range.last+1)
            if(close==null) {
                search=open.range.first
                break
            }
            val pair=ArrayList<MarkdownFenceSlice>(2)
            if(open.range.first>cursor)pair.add(MarkdownFenceSlice(source.substring(cursor,open.range.first)))
            pair.add(MarkdownFenceSlice(source.substring(open.range.last+1,close.range.first),open.groupValues[2].ifBlank{"Code"}))
            val end=close.range.last+1
            if(source[end-1]=='\n'){
                settled.addAll(pair)
                cursor=end
                search=end
                remainder=end
            }else{
                // Preserve the old visible segmentation now, but reconsider
                // it if a future append invalidates the end-of-input close.
                provisional.addAll(pair)
                search=open.range.first
                remainder=end
                break
            }
        }
        val parts=ArrayList<MarkdownFenceSlice>(settled.size+provisional.size+1)
        parts.addAll(settled)
        parts.addAll(provisional)
        if(remainder<source.length)parts.add(MarkdownFenceSlice(source.substring(remainder)))
        if(parts.isEmpty())parts.add(MarkdownFenceSlice(source))
        previous=source
        return parts.also { result=it }
    }
}
