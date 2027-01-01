package my.aksara.nativeapp.feature.puzzles

import java.io.File
import org.junit.Assert.*
import org.junit.Test

class PuzzleBoardTest {
    private fun level(vararg rows:String)=PuzzleLevel("t","small","t",rows.toList())
    private fun PuzzleBoard.pull(vararg cells:Int):PuzzleBoard {
        val drag=PuzzleDrag.start(this,cells.first())!!
        cells.drop(1).forEach(drag::to)
        return place(drag.end())!!
    }
    private val packaged by lazy{PuzzleLibrary.parse(File("src/main/assets/ordinary-puzzles.txt").readText())}

    @Test fun aNumberGrowsUntilItIsCompleteAndStopsAtTheOthers() {
        val board=PuzzleBoard(level("3__2","____"))
        assertEquals(PuzzleLine(false,0,2),board.pull(0,1,2,3).lines[0])
        assertTrue(board.pull(0,2).complete(0))
        assertFalse(board.pull(0,1).complete(0))
        assertNull("An empty cell holds nothing",PuzzleDrag.start(board,1))
        assertEquals("A diagonal cell changes nothing",PuzzleLine(false,0,1),board.pull(0,1,5).lines[0])
    }
    @Test fun aLineKeepsItsOtherSideOnTheSameAxisOnly() {
        val one=PuzzleBoard(level("_____","__5__","_____")).pull(7,6,5)
        assertEquals(PuzzleLine(false,2,0),one.lines[0])
        assertEquals(PuzzleLine(false,2,2),one.pull(7,8,9).lines[0])
        assertEquals(PuzzleLine(true,1,0),one.pull(7,2).lines[0])
    }
    @Test fun theEndOfALineCanBePulledBackAndAcross() {
        val both=PuzzleBoard(level("__5__")).pull(2,0).pull(2,4)
        assertEquals(PuzzleLine(false,1,2),both.pull(0,1).lines[0])
        assertEquals(PuzzleLine(false,0,2),both.pull(0,1,2).lines[0])
        assertEquals(PuzzleLine(false,0,2),both.pull(0,1,2,3).lines[0])
        assertEquals("Pulling back to the number in one go leaves only the number",PuzzleLine(),PuzzleBoard(level("__5__")).pull(2,3,2).lines[0])
    }
    @Test fun aTapOnTheNumberTakesItsLineAwayAndATapOnTheLineDoesNot() {
        val board=PuzzleBoard(level("3__")).pull(0,2)
        assertEquals(PuzzleLine(),board.pull(0).lines[0])
        assertEquals(board.lines,board.pull(2).lines)
        assertSame(board,board.place(PuzzleMove(0,board.lines[0])))
    }
    @Test fun aPuzzleIsSolvedOnlyWithEveryNumberAndEveryDot() {
        val start=PuzzleBoard(level("2_.","3__"))
        assertFalse(start.pull(0,1).pull(3,5).solved)
        val solved=PuzzleBoard(level("3_.","2__")).pull(0,2).pull(3,4)
        assertTrue(solved.solved)
        assertFalse(solved.undo().solved)
    }
    @Test fun undoTakesBackOneMoveAtATime() {
        val first=PuzzleBoard(level("3__","2__")).pull(0,1)
        val second=first.pull(0,2).pull(3,4)
        assertEquals(first.lines,second.undo().undo().lines)
        assertEquals(List(2){PuzzleLine()},second.undo().undo().undo().lines)
        assertEquals(emptyList<PuzzleMove>(),PuzzleBoard(level("3__")).undo().moves)
    }
    @Test fun aSavedGameComesBackAndADamagedOneStartsAgain() {
        val level=level("3__","2_.")
        val board=PuzzleBoard(level).pull(0,2).pull(3,4)
        val back=PuzzleBoard.restore(level,board.save())
        assertEquals(board.lines,back.lines);assertEquals(board.moves,back.moves)
        for(bad in listOf("x","0,0,0","0,0,0,9","9,0,0,1","0,2,0,1","0,0,-1,1","0,1,0,1","0,0,0,2147483647"))
            assertEquals(bad,emptyList<PuzzleMove>(),PuzzleBoard.restore(level,bad).moves)
    }
    @Test fun thePackagedPuzzlesAreReadAndTheNextOneIsUnsolved() {
        assertEquals(689,packaged.size)
        assertEquals(PuzzleLibrary.sizes.toSet(),packaged.map{it.size}.toSet())
        assertTrue(packaged.all{level->level.numbers.isNotEmpty()&&level.rows.all{it.length==level.width}})
        val small=packaged.filter{it.size=="small"}
        assertEquals(small[0],PuzzleLibrary.next(small,emptySet(),null))
        assertEquals(small[2],PuzzleLibrary.next(small,setOf(small[1].id),small[0].id))
        assertEquals(small[0],PuzzleLibrary.next(small,setOf(small.last().id),small.last().id))
        val all=small.map{it.id}.toSet()
        assertEquals("With all solved they can be played again",small[1],PuzzleLibrary.next(small,all,small[0].id))
        assertNull(PuzzleLibrary.next(emptyList(),emptySet(),null))
    }
}
