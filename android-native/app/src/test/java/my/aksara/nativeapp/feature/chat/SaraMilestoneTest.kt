package my.aksara.nativeapp.feature.chat
import org.junit.Assert.*
import org.junit.Test
import my.aksara.nativeapp.core.storage.*
import java.time.Instant
import java.time.ZoneId

class SaraMilestoneTest {
    @Test fun milestoneRequiresExplicitOwnerConfirmation(){
        val now=Instant.parse("2026-12-14T10:00:00Z").toEpochMilli()
        val zone=ZoneId.of("Asia/Kuala_Lumpur")
        val date=Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
        val draft=PersonalGoalDraft(null,"Poem",50,"first draft","")
        val ordinary=PersonalGoals.save(emptyList(),draft,now)
        assertFalse(PersonalGoals.dayIds(ordinary,date,zone).contains("sara.day.achievements.milestone"))
        val confirmed=PersonalGoals.save(emptyList(),draft.copy(milestoneConfirmed=true),now)
        assertTrue(PersonalGoals.dayIds(confirmed,date,zone).contains("sara.day.achievements.milestone"))
        assertFalse(PersonalGoals.validDraft(draft.copy(evidence="",milestoneConfirmed=true)))
    }
}
