package my.aksara.nativeapp.feature.puzzles

/**
 * The rules of Ordinary Puzzles, an independent Kotlin implementation of mmazzarolo/ordinary-puzzles-app (MIT).
 * Every number grows into one straight line with that many cells. Lines never cross, and every dot lies under a line.
 */
internal data class PuzzleLevel(val id:String,val size:String,val name:String,val rows:List<String>) {
    val height get()=rows.size
    val width=rows.first().length
    /** Cells that hold a number, in reading order. A cell is its row times the width plus its column. */
    val numbers:List<Int> = (0 until rows.size*width).filter{value(it)>0}
    val dots:List<Int> = (0 until rows.size*width).filter{rows[it/width][it%width]=='.'}
    fun value(cell:Int)=rows[cell/width][cell%width].let{if(it in '1'..'9')it-'0' else 0}
}

/** How far the line of one number reaches before (left or above) and after (right or below) its own cell. */
internal data class PuzzleLine(val vertical:Boolean=false,val before:Int=0,val after:Int=0) {
    val length get()=before+after+1
}

/** One change that the player made: the line of the [number]th number became [line]. */
internal data class PuzzleMove(val number:Int,val line:PuzzleLine)

/** A position, which is its moves played from the empty board. Undo and a saved game need nothing else. */
internal class PuzzleBoard private constructor(val level:PuzzleLevel,val lines:List<PuzzleLine>,val moves:List<PuzzleMove>) {
    constructor(level:PuzzleLevel):this(level,List(level.numbers.size){PuzzleLine()},emptyList())

    /** The number whose line covers a cell, or -1. */
    private val owners=IntArray(level.height*level.width){-1}.also{owners->
        lines.forEachIndexed{number,line->cells(number,line)?.forEach{owners[it]=number}}
    }
    fun owner(cell:Int)=owners[cell]
    fun complete(number:Int)=lines[number].length==level.value(level.numbers[number])
    val solved:Boolean get()=lines.indices.all(::complete)&&level.dots.all{owners[it]>=0}

    /** The cells of a line, or null when it leaves the board. */
    private fun cells(number:Int,line:PuzzleLine):List<Int>? {
        val origin=level.numbers[number]
        val at=if(line.vertical)origin/level.width else origin%level.width
        val end=if(line.vertical)level.height else level.width
        if(line.before !in 0..at||line.after !in 0 until end-at)return null
        val step=if(line.vertical)level.width else 1
        return (-line.before..line.after).map{origin+it*step}
    }

    /** The board after a move, this board when nothing changes, or null when the line leaves the board or meets another. */
    fun place(move:PuzzleMove):PuzzleBoard? {
        val current=lines.getOrNull(move.number)?:return null
        val line=if(move.line.length==1)PuzzleLine() else move.line
        if(line==current)return this
        if(cells(move.number,line)?.all{owners[it]==-1||owners[it]==move.number}!=true)return null
        return PuzzleBoard(level,lines.mapIndexed{number,old->if(number==move.number)line else old},moves+PuzzleMove(move.number,line))
    }
    fun undo():PuzzleBoard = replay(level,moves.dropLast(1))?:this

    fun save():String = moves.joinToString(";"){"${it.number},${if(it.line.vertical)1 else 0},${it.line.before},${it.line.after}"}

    companion object {
        private const val MAX_MOVES=4000
        private fun replay(level:PuzzleLevel,moves:List<PuzzleMove>)=moves.fold(PuzzleBoard(level) as PuzzleBoard?){board,move->board?.place(move)}
        /** A saved game that no longer fits its puzzle starts again from the empty board. */
        fun restore(level:PuzzleLevel,saved:String):PuzzleBoard {
            if(saved.isEmpty())return PuzzleBoard(level)
            val rows=saved.split(';')
            if(rows.size>MAX_MOVES)return PuzzleBoard(level)
            val moves=rows.map{row->
                val part=row.split(',').map{it.toIntOrNull()?:return PuzzleBoard(level)}
                if(part.size!=4||part[1] !in 0..1)return PuzzleBoard(level)
                PuzzleMove(part[0],PuzzleLine(part[1]==1,part[2],part[3]))
            }
            return replay(level,moves)?:PuzzleBoard(level)
        }
    }
}

/** One finger on the board. It holds the line under [start] until it is lifted; [line] is what it would leave behind. */
internal class PuzzleDrag private constructor(private val board:PuzzleBoard,val number:Int,private val start:Int) {
    private val level=board.level
    private val origin=level.numbers[number]
    private val base=board.lines[number]
    /** The side of the number that the finger took hold of: -1 before, 1 after, 0 the number itself. */
    private val held=start.compareTo(origin)
    private var side=0
    private var vertical=base.vertical
    private var moved=false
    var line=base
        private set

    fun to(cell:Int) {
        if(cell!=start)moved=true
        if(cell==origin) {
            if(held!=0)line=without(base,held)
            else if(side!=0)line=without(line,side)
            return
        }
        val down=cell%level.width==origin%level.width
        if(!down&&cell/level.width!=origin/level.width)return
        side=cell.compareTo(origin);vertical=down
        val same=base.length==1||base.vertical==down
        val crossed=same&&held==-side
        // A number pulled from the middle of its line starts a new one.
        val fresh=held==0&&base.before>0&&base.after>0
        val other=if(!same||crossed||fresh)0 else reach(base,-side)
        val wanted=free(cell,down)
        val length=if(crossed)maxOf(wanted,reach(base,side)) else wanted
        line=if(side<0)PuzzleLine(down,length,other) else PuzzleLine(down,other,length)
    }
    /** A tap on the number itself takes its line away. */
    fun end():PuzzleMove = PuzzleMove(number,if(!moved&&held==0)PuzzleLine() else line)

    private fun reach(line:PuzzleLine,side:Int)=if(side<0)line.before else line.after
    private fun without(line:PuzzleLine,side:Int)=(if(side<0)line.copy(before=0) else line.copy(after=0)).let{if(it.length==1)PuzzleLine() else it}
    private fun free(cell:Int,down:Boolean):Int {
        val step=if(down)level.width else 1
        val distance=kotlin.math.abs(cell-origin)/step
        return (1..distance).takeWhile{board.owner(origin+side*it*step).let{owner->owner==-1||owner==number}}.size
    }
    companion object {
        fun start(board:PuzzleBoard,cell:Int):PuzzleDrag? = board.owner(cell).takeIf{it>=0}?.let{PuzzleDrag(board,it,cell)}
    }
}
