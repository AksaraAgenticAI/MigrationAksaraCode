package my.aksara.nativeapp.core.storage

import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class PersonalGoalsTest {
    private val id="11111111-1111-1111-1111-111111111111"
    private val zone=ZoneId.of("Asia/Kuala_Lumpur")
    private val day=LocalDate.of(2026,12,14)
    private val now=day.atStartOfDay(zone).toInstant().toEpochMilli()
    @Test fun explicitGoalProgressCorrectionAndDeletion(){
        val created=PersonalGoals.save(emptyList(),PersonalGoalDraft(null,"Write a poem",0,"","2026-12-14"),now,id)
        assertEquals(id,created.single().id)
        assertEquals(listOf("sara.day.goals.review"),PersonalGoals.dayIds(created,day,zone))
        val updated=PersonalGoals.save(created,PersonalGoalDraft(id,"Write a free verse poem",50,"Draft written","2026-12-15"),now+1)
        assertEquals(50,updated.single().progress)
        assertEquals("Write a free verse poem",updated.single().title)
        assertTrue(PersonalGoals.dayIds(updated,day,zone).isEmpty())
        val complete=PersonalGoals.save(updated,PersonalGoalDraft(id,"Write a poem",100,"Owner confirmed finished",""),now+2)
        assertEquals(now+2,complete.single().completedAt)
        assertEquals(listOf("sara.day.achievements.completed"),PersonalGoals.dayIds(complete,day,zone))
        assertTrue(PersonalGoals.dayIds(complete,day.plusDays(1),zone).isEmpty())
        val reopened=PersonalGoals.save(complete,PersonalGoalDraft(id,"Revise poem",80,"",""),now+3)
        assertNull(reopened.single().completedAt)
        assertTrue(PersonalGoals.dayIds(reopened,day,zone).isEmpty())
        assertTrue(PersonalGoals.delete(reopened,id).isEmpty())
    }
    @Test fun invalidOrUnconfirmedGoalCannotBeAdmitted(){
        assertFalse(PersonalGoals.validDraft(PersonalGoalDraft(null,"Goal",100,"","")))
        assertFalse(PersonalGoals.validDraft(PersonalGoalDraft(null,"Goal",101,"done","")))
        assertFalse(PersonalGoals.validDraft(PersonalGoalDraft(null,"Goal",10,"","2026-02-30")))
        assertFalse(PersonalGoals.validDraft(PersonalGoalDraft(null," ",10,"","")))
        assertTrue(runCatching{PersonalGoals.save(emptyList(),PersonalGoalDraft(id,"Unknown",20,"",""),now)}.isFailure)
        assertTrue(runCatching{PersonalGoals.delete(emptyList(),id)}.isFailure)
        assertTrue(runCatching{PersonalGoals.validate(listOf(PersonalGoal(id,"Goal",100,"","",now,now)))}.isFailure)
    }
}
