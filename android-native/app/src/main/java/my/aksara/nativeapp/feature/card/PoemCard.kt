package my.aksara.nativeapp.feature.card

import my.aksara.nativeapp.feature.library.EditorialMotif

/** The picture behind the words. [PAINTING] is the drawing the poem or school of thought already has in Aksara. */
internal enum class CardBackground { PAINTING,KITTENS,MIST }

/** Where the words sit, in pixels of the finished picture. Stories keep clear of the bars other apps draw over them. */
internal enum class CardShape(val width:Int,val height:Int) { STORY(1080,1920),POST(1080,1080) }

internal sealed interface CardArt {
    data class Poem(val id:Int):CardArt
    data class Wisdom(val motif:EditorialMotif,val cloth:Long):CardArt
    data object Writing:CardArt
}

/** What goes on a card. [credit] is the author of a quotation; a poem carries its title only. */
internal data class CardContent(val body:String,val title:String="",val credit:String="",val art:CardArt=CardArt.Writing,val face:android.graphics.Typeface?=null)

internal object PoemCards {
    /** A set larger than this is a document, which the PDF export already serves better. */
    const val MOST=10

    fun stanzas(text:String):List<String> = text.replace("\r\n","\n").trim('\n',' ').split(Regex("\\n[ \\t]*(?:\\n[ \\t]*)+")).map{it.trimEnd()}.filter{it.isNotBlank()}

    /**
     * Fills one card after another. A stanza stays whole whenever it fits on a card of its own; only a longer one is
     * divided, first between lines, then between words. Nothing is dropped or reworded. The list stops one past [most],
     * so the caller can tell that there was more.
     */
    fun pack(stanzas:List<String>,most:Int=MOST,fits:(String)->Boolean):List<String> {
        val cards=mutableListOf<String>()
        var current=""
        fun add(piece:String,glue:String) {
            if(cards.size>most)return
            val joined=if(current.isEmpty())piece else current+glue+piece
            if(fits(joined)){current=joined;return}
            if(fits(piece)||piece.length<2){if(current.isNotEmpty())cards+=current;current=piece;return}
            val (parts,inner)=when{
                '\n' in piece->piece.split('\n') to "\n"
                ' ' in piece.trim()->piece.trim().split(Regex(" +")) to " "
                else->{
                    val half=piece.length/2
                    val cut=if(Character.isLowSurrogate(piece[half]))half+1 else half
                    if(cut>=piece.length){if(current.isNotEmpty())cards+=current;current=piece;return}
                    listOf(piece.substring(0,cut),piece.substring(cut)) to ""
                }
            }
            parts.forEachIndexed{index,part->add(part,if(index==0)glue else inner)}
        }
        stanzas.forEach{add(it,"\n\n")}
        if(current.isNotBlank())cards+=current
        return cards.take(most+1)
    }
}
