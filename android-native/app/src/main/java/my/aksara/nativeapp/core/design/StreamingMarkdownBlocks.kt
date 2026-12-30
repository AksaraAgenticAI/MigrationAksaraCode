package my.aksara.nativeapp.core.design

import my.aksara.nativeapp.feature.chat.StreamingMessageList

/** Incremental presentation only. The original immutable chunks remain authoritative.
 * For ordinary formatted prose, use exactly the existing GrowingPiecesCursor's
 * settled boundaries. A table/fence/link/reference/math/HTML/escape can change
 * earlier paragraphs, so it permanently selects the full existing renderer for
 * that append chain. A replacement resets everything. */
internal class StreamingMarkdownBlocks {
    private var previous:StreamingMessageList?=null
    private var unsafe=false
    private var formatted=false
    private var active=false
    private var hadContentLine=false
    private var lineHasContent=false
    private var blankAfterContent=false
    private var boundaries=0
    private var attempted=0
    private val probe=StringBuilder(16)
    private val formatAtLineStart=Regex("^(?:[-+>]\\s|\\d+[.)]\\s)")
    private val stable=ArrayList<String>()
    private var tail=StringBuilder()
    private var cursor=GrowingPiecesCursor()
    private var result:List<String>?=null
    internal val retainedTailChars get()=tail.length

    fun pieces(snapshot:StreamingMessageList):List<String>? {
        if(snapshot===previous)return result
        var slices=snapshot.slicesAfter(previous)
        if(slices==null){
            reset()
            slices=checkNotNull(snapshot.slicesAfter(null))
        }
        previous=snapshot
        if(unsafe)return null
        // This is a conservative *rendering optimization* predicate, not a content
        // restriction. Potentially cross-block syntax (including internal display
        // headers in square brackets) always goes to the unchanged full parser.
        if(slices.any{slice->slice.any{it in "[<|" || it=='`'||it=='~'||it=='$'||it=='\\'}}){
            unsafe=true;clearPieces();return null
        }

        if(!active){
            // Before eligibility, examine only new characters; do not build a second
            // full String for plain prose, short replies, or a huge single paragraph.
            slices.forEach(::scanAdmission)
            if(!formatted||snapshot.tailLength<=512||boundaries<=attempted)return null
            attempted=boundaries
            slices=checkNotNull(snapshot.slicesAfter(null))
        }
        slices.forEach{tail.append(it)}
        // MarkdownTable's no-table path removes trailing LF for nonblank prose.
        val raw=tail.toString()
        val source=if(raw.isBlank())raw else raw.trimEnd('\n')
        val pieces=cursor.split(source)
        val count=cursor.settledCount
        if(!active && (count==0||!markdownPresentationNeeded(source))){
            // A blank line inside a list may be only speculative. Do not keep
            // copying the still-unsettled whole answer: retry at a new boundary.
            clearPieces();return null
        }
        active=true
        if(count>0){
            stable.addAll(pieces.take(count))
            tail=StringBuilder(tail.substring(cursor.settledEnd))
            // The next block starts at the existing cursor's completed boundary.
            // Recreate only its local parser state, not any preceding paragraph.
            cursor=GrowingPiecesCursor()
        }
        result=ArrayList<String>(stable.size+pieces.size-count).apply{
            addAll(stable);addAll(pieces.drop(count))
        }
        return result
    }

    private fun scanAdmission(slice:String){
        for(ch in slice){
            if(ch=='*'||ch=='_'||ch=='#')formatted=true
            if(ch=='\n'){
                if(lineHasContent){
                    if(blankAfterContent){boundaries++;blankAfterContent=false}
                    hadContentLine=true
                    if(!formatted&&formatAtLineStart.containsMatchIn(probe))formatted=true
                }else if(hadContentLine)blankAfterContent=true
                lineHasContent=false;probe.setLength(0)
            }else{
                if(!ch.isWhitespace())lineHasContent=true
                if(lineHasContent&&probe.length<16)probe.append(ch)
            }
        }
    }

    private fun clearPieces(){
        stable.clear();tail=StringBuilder();cursor=GrowingPiecesCursor();result=null
    }
    private fun reset(){
        previous=null;unsafe=false;formatted=false;active=false;hadContentLine=false
        lineHasContent=false;blankAfterContent=false;boundaries=0;attempted=0;probe.setLength(0)
        clearPieces()
    }
}
