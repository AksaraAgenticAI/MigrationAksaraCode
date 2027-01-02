package my.aksara.nativeapp.feature.puzzles

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit

/** The packaged puzzles and how far the player is. Nothing is sent anywhere; progress leaves the phone only inside a backup the owner makes. */
internal object PuzzleLibrary {
    val sizes=listOf("small","medium","large","extraordinary")
    private const val ASSET="ordinary-puzzles.txt"
    @Volatile private var loaded:List<PuzzleLevel>?=null

    /** Reads a file the first time: call it off the main thread. */
    fun levels(context:Context):List<PuzzleLevel> = loaded?:context.assets.open(ASSET).bufferedReader().use{parse(it.readText())}.also{loaded=it}
    /** One puzzle a line: size, id, name and the rows with _ for an empty cell. Easier ones come first within a size. */
    fun parse(text:String):List<PuzzleLevel> = text.lineSequence().filter{it.isNotBlank()}.map{row->
        val (size,id,name,cells)=row.split('|')
        PuzzleLevel(id,size,name,cells.split('/'))
    }.toList()

    /** The next puzzle that is not solved yet, after [current] and then from the start; once all are solved, simply the next one. */
    fun next(levels:List<PuzzleLevel>,solved:Set<String>,current:String?):PuzzleLevel? {
        if(levels.isEmpty())return null
        val at=levels.indexOfFirst{it.id==current}
        val order=levels.drop(at+1)+levels.take(at+1)
        return order.firstOrNull{it.id !in solved&&it.id!=current}?:order.first()
    }
}

internal class PuzzleProgress(private val store:SharedPreferences) {
    constructor(context:Context):this(context.getSharedPreferences("aksara_puzzles",Context.MODE_PRIVATE))

    fun solved():Set<String> = store.getStringSet(SOLVED,null).orEmpty().toSet()
    fun finish(id:String)=store.edit{putStringSet(SOLVED,solved()+id)}
    /** The game left open in a size. */
    fun open(size:String,levels:List<PuzzleLevel>):PuzzleBoard? {
        val id=store.getString("$size.id",null)?:return null
        return levels.firstOrNull{it.id==id}?.let{PuzzleBoard.restore(it,store.getString("$size.moves",null).orEmpty())}
    }
    fun keep(board:PuzzleBoard)=store.edit{putString("${board.level.size}.id",board.level.id);putString("${board.level.size}.moves",board.save())}
    private companion object{const val SOLVED="solved"}
}
