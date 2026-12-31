package my.aksara.nativeapp.feature.explore

import org.junit.Assert.*
import org.junit.Test

class LearningLibraryTest{
    @Test fun courseSelectionAndCompletionAreIndependent(){
        val a="Gravity\nTwo balls have equal acceleration\nWatch them fall"
        val b="Ocean currents\nWater moves with wind"
        var library=LearningLibrary().import(a).let{it.update(it.active!!.jump(2))}
        assertFalse(library.active!!.completed)
        assertEquals(0,library.active!!.visited.size)
        library=library.update(library.active!!.completePage())
        assertEquals(setOf(2),library.active!!.visited)
        val original=library.active!!
        library=library.import(b).let{it.update(it.active!!.completePage())}
        assertEquals(2,library.lessons.size)
        library=LearningLibrary.restore(library.save()).select(original.id)
        assertEquals(original,library.active)
        assertEquals(library,library.import(a))
        assertEquals(2,library.lessons.size)
    }
    @Test fun savedQuizAndBoardRemainWithTheirOwnLesson(){
        val source="Which body falls? :: Both\nWhat causes acceleration? :: Gravity"
        val library=LearningLibrary().import(source)
        val original=library.active!!
        val attempt=StudyAttempt(LearningMaterial.questions(source))
        val quiz=attempt.answer(attempt.current!!.key.single()).save(source)
        val stroke=listOf(LessonPoint(.1f,.25f),LessonPoint(.8f,.75f))
        val withBoard=original.copy(quiz=quiz).addStroke(stroke)
        val cleared=withBoard.clearBoard()
        assertTrue(cleared.board.isEmpty())
        val restored=LearningLibrary.restore(library.update(cleared).save()).active!!
        assertEquals(listOf(stroke),restored.boardBackup)
        assertEquals(withBoard.board,restored.restoreBoard().board)
        assertEquals(emptyList<List<LessonPoint>>(),restored.restoreBoard().undoStroke().board)
        assertEquals(1,StudyAttempt.restore(restored.quiz).second.answers.size)
        assertEquals("",library.import("Another lesson").active!!.quiz)
    }
    @Test fun personalNotesPersistPerLessonAndOldRecordsStillRestore(){
        val library=LearningLibrary().import("Mechanics\nGravity")
        val original=library.active!!
        val saved=library.update(original.copy(personalNotes="My private note"))
        val next=saved.import("Biology")
        assertEquals("",next.active!!.personalNotes)
        assertEquals("My private note",LearningLibrary.restore(next.save()).select(original.id).active!!.personalNotes)
        assertEquals(original.material,LearningLibrary.restore(next.save()).select(original.id).active!!.material)
        val legacy=original.saveJson().apply{remove("personalNotes")}
        assertEquals(original,LearningLesson.restore(legacy))
        assertThrows(IllegalArgumentException::class.java){original.copy(personalNotes="x".repeat(120_001))}
    }
    @Test fun legacyDistinctAttemptIsRetainedSeparately(){
        val source="Q1 :: A1\nQ2 :: A2"
        val quiz=StudyAttempt(LearningMaterial.questions(source)).save(source)
        val classroom=Classroom("Gravity").save()
        val inquiry=Inquiry("10","9.81").predict("Same").save()
        val library=LearningLibrary.migrate("Gravity\nAcceleration","1\nGravity\nAcceleration",quiz,classroom,inquiry)
        assertEquals(2,library.lessons.size)
        assertEquals(classroom,library.active!!.classroom)
        assertEquals(1,library.active!!.page)
        assertEquals(inquiry,library.active!!.inquiry)
        assertEquals(quiz,library.lessons.single{it.material==source}.quiz)
    }
    @Test fun upstreamEndActionsAndViewportRules(){
        assertEquals(listOf(LearningEndAction.QUIZ,LearningEndAction.REVIEW),learningEndActions(true,true))
        assertEquals(listOf(LearningEndAction.REVIEW,LearningEndAction.RESTART),learningEndActions(false,true))
        assertEquals(listOf(LearningEndAction.RESTART),learningEndActions(false,false))
        assertEquals(9f/16f,learningBoardRatio(Float.NaN),.00001f)
        assertEquals(9f/16f,learningBoardRatio(16f/9f),.00001f)
        assertEquals(.4f,learningBoardRatio(.1f),.00001f)
        assertEquals(1f,learningBoardRatio(1f),.00001f)
        assertThrows(IllegalArgumentException::class.java){LessonPoint(Float.NaN,.5f)}
    }
}
