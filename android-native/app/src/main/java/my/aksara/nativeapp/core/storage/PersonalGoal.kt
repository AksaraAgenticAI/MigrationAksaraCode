package my.aksara.nativeapp.core.storage

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID

/** Explicit owner-entered goals in the existing encrypted conversation context.
 * Completion evidence is a user-confirmed note, not proof of external task execution. */
data class PersonalGoal(val id:String,val title:String,val progress:Int,
    val evidence:String,val reviewDate:String,val updatedAt:Long,val completedAt:Long?=null,val milestoneAt:Long?=null)

internal data class PersonalGoalDraft(val id:String?,val title:String,val progress:Int,
    val evidence:String,val reviewDate:String,val milestoneConfirmed:Boolean=false)

internal object PersonalGoals {
    const val MAX_GOALS=32
    private val datePattern=Regex("[0-9]{4}-[0-9]{2}-[0-9]{2}")
    private fun validId(id:String)=runCatching{UUID.fromString(id).toString()==id}.getOrDefault(false)
    private fun validDate(value:String)=value.isEmpty()||
        (datePattern.matches(value)&&runCatching{LocalDate.parse(value)}.isSuccess)

    fun validate(goals:List<PersonalGoal>):List<PersonalGoal> {
        require(goals.size<=MAX_GOALS&&goals.map{it.id}.distinct().size==goals.size)
        require(goals.all{g->validId(g.id)&&g.title.isNotBlank()&&g.title.length<=160&&
            g.progress in 0..100&&g.evidence.length<=500&&validDate(g.reviewDate)&&g.updatedAt>0&&
            (if(g.progress==100)g.evidence.isNotBlank()&&g.completedAt!=null&&g.completedAt in 1..g.updatedAt
            else g.completedAt==null)&&
            (g.milestoneAt==null||g.progress in 1..99&&g.evidence.isNotBlank()&&g.milestoneAt in 1..g.updatedAt)})
        return goals
    }

    fun validDraft(draft:PersonalGoalDraft):Boolean =
        (draft.id==null||validId(draft.id))&&draft.title.trim().let{it.isNotEmpty()&&it.length<=160}&&
        draft.progress in 0..100&&draft.evidence.trim().length<=500&&validDate(draft.reviewDate.trim())&&
        (draft.progress!=100||draft.evidence.isNotBlank())&&
        (!draft.milestoneConfirmed||draft.progress in 1..99&&draft.evidence.isNotBlank())

    fun save(goals:List<PersonalGoal>,draft:PersonalGoalDraft,now:Long,
             newId:String=UUID.randomUUID().toString()):List<PersonalGoal> {
        validate(goals);require(validDraft(draft)&&now>0)
        val previous=draft.id?.let{id->goals.singleOrNull{it.id==id}?:error("Unknown goal")}
        val id=previous?.id?:newId
        require(validId(id)&&(previous!=null||goals.none{it.id==id}))
        val updated=maxOf(now,previous?.updatedAt?:now)
        val sameMilestone=previous?.progress==draft.progress&&previous?.evidence==draft.evidence.trim()&&previous?.title==draft.title.trim()
        val milestone=when{
            draft.progress !in 1..99->null
            sameMilestone&&previous?.milestoneAt!=null->previous.milestoneAt
            draft.milestoneConfirmed->updated
            else->null
        }
        val goal=PersonalGoal(id,draft.title.trim(),draft.progress,draft.evidence.trim(),
            draft.reviewDate.trim(),updated,if(draft.progress==100)previous?.completedAt?:updated else null,milestone)
        return validate(if(previous==null)goals+goal else goals.map{if(it.id==id)goal else it})
    }

    fun delete(goals:List<PersonalGoal>,id:String):List<PersonalGoal> {
        validate(goals);require(goals.any{it.id==id})
        return goals.filterNot{it.id==id}
    }

    /** Read-only local event projection: no scheduling, inferred achievements or provider calls. */
    fun dayIds(goals:List<PersonalGoal>,today:LocalDate,zone:ZoneId):List<String> = buildList {
        if(goals.any{it.progress<100&&it.reviewDate.isNotEmpty()&&LocalDate.parse(it.reviewDate)<=today})
            add("sara.day.goals.review")
        if(goals.any{it.progress==100&&it.evidence.isNotBlank()&&it.completedAt?.let{at->
                Instant.ofEpochMilli(at).atZone(zone).toLocalDate()==today}==true})
            add("sara.day.achievements.completed")
        if(goals.any{it.progress in 1..99&&it.evidence.isNotBlank()&&it.milestoneAt?.let{at->
                Instant.ofEpochMilli(at).atZone(zone).toLocalDate()==today}==true})
            add("sara.day.achievements.milestone")
    }
}
