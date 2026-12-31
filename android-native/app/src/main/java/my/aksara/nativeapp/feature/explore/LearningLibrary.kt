package my.aksara.nativeapp.feature.explore

import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/** Local course state. Reading position and completed scenes are independent:
 * a learner jumping to the last scene does not complete unvisited material.
 * Adapts OpenMAIC's scene-progress semantics; no browser or server runtime. */
internal data class LessonPoint(val x:Float,val y:Float){
    init{require(x.isFinite()&&y.isFinite()&&x in 0f..1f&&y in 0f..1f)}
}
/** OpenMAIC lib/whiteboard/viewport.ts: normalize persisted height/width, repair inverted ratio. */
internal fun learningBoardRatio(ratio:Float):Float =
    if(!ratio.isFinite())9f/16f else (if(ratio>1f)1f/ratio else ratio).coerceIn(.4f,1f)

/** OpenMAIC lib/classroom/course-end.ts, ordered available actions (at most two). */
internal enum class LearningEndAction{QUIZ,REVIEW,RESTART}
internal fun learningEndActions(unattempted:Boolean,wrong:Boolean):List<LearningEndAction> = buildList {
    if(unattempted)add(LearningEndAction.QUIZ)
    if(wrong)add(LearningEndAction.REVIEW)
    if(size<2)add(LearningEndAction.RESTART)
}

internal data class LearningLesson(
    val id:String,
    val title:String,
    val material:String,
    val page:Int=0,
    val visited:Set<Int> = emptySet(),
    val quiz:String="",
    val classroom:String="",
    val inquiry:String="",
    val board:List<List<LessonPoint>> = emptyList(),
    val boardBackup:List<List<LessonPoint>> = emptyList(),
    val boardRatio:Float=9f/16f,
    val personalNotes:String="",
    val pages:List<String> = LearningMaterial.pages(material)
){
    init{
        require(UUID.fromString(id).toString()==id)
        require(title.isNotBlank()&&title.length<=160&&material.isNotBlank()&&material.length<=1_000_000)
        require(page in pages.indices&&visited.all{it in pages.indices})
        require(personalNotes.length<=120_000)
        require(quiz.length<=1_500_000&&classroom.length<=400_000&&inquiry.length<=40_000)
        require(listOf(board,boardBackup).all{strokes->strokes.size<=250&&strokes.all{it.isNotEmpty()&&it.size<=256}})
        require(boardRatio==learningBoardRatio(boardRatio))
    }
    val completed get()=visited.size==pages.size
    /** Mark the visible scene completed before advancing. A directory jump alone is not completion. */
    fun completePage()=copy(visited=visited+page,page=(page+1).coerceAtMost(pages.lastIndex))
    fun jump(index:Int)=copy(page=index)
    fun addStroke(stroke:List<LessonPoint>):LearningLesson{
        require(board.size<250&&stroke.isNotEmpty()&&stroke.size<=256)
        return copy(board=board+listOf(stroke))
    }
    fun undoStroke()=copy(board=board.dropLast(1))
    fun clearBoard()=if(board.isEmpty())this else copy(board=emptyList(),boardBackup=board)
    fun restoreBoard()=if(boardBackup.isEmpty())this else copy(board=boardBackup,boardBackup=board)
    fun restartReading()=copy(page=0,visited=emptySet())
    private fun boardJson(strokes:List<List<LessonPoint>>)=JSONArray().apply{strokes.forEach{stroke->put(JSONArray().apply{
        stroke.forEach{p->put(JSONArray().put(p.x.toDouble()).put(p.y.toDouble()))}
    })}}
    private fun json()=JSONObject().put("id",id).put("title",title).put("material",material)
        .put("page",page).put("visited",JSONArray(visited.sorted())).put("quiz",quiz)
        .put("classroom",classroom).put("inquiry",inquiry)
        .put("board",boardJson(board)).put("boardBackup",boardJson(boardBackup)).put("boardRatio",boardRatio.toDouble()).put("personalNotes",personalNotes)
    companion object {
        fun create(material:String,title:String=material.lineSequence().firstOrNull{it.isNotBlank()}
            ?.trim()?.trimStart('#')?.trim()?.take(100).orEmpty().ifBlank{"Untitled lesson"}) =
            LearningLesson(UUID.randomUUID().toString(),title.trim(),material)
        fun restore(json:JSONObject):LearningLesson{
            val marks=json.getJSONArray("visited")
            fun readBoard(strokes:JSONArray):List<List<LessonPoint>>{
                require(strokes.length()<=250)
                return List(strokes.length()){i->strokes.getJSONArray(i).let{row->
                    require(row.length() in 1..256)
                    List(row.length()){j->row.getJSONArray(j).let{p->require(p.length()==2);LessonPoint(p.getDouble(0).toFloat(),p.getDouble(1).toFloat())}}
                }}
            }
            return LearningLesson(json.getString("id"),json.getString("title"),json.getString("material"),
                json.getInt("page"),List(marks.length()){marks.getInt(it)}.toSet(),
                json.getString("quiz"),json.getString("classroom"),json.getString("inquiry"),readBoard(json.getJSONArray("board")),
                readBoard(json.optJSONArray("boardBackup")?:JSONArray()),learningBoardRatio(json.optDouble("boardRatio",9.0/16.0).toFloat()),json.optString("personalNotes",""))
        }
    }
    fun saveJson()=json()
}

internal data class LearningLibrary(val lessons:List<LearningLesson> = emptyList(),val activeId:String?=null){
    init{require(lessons.size<=40&&lessons.map{it.id}.distinct().size==lessons.size);require(activeId==null||lessons.any{it.id==activeId})}
    val active get()=lessons.firstOrNull{it.id==activeId}
    fun select(id:String)=copy(activeId=id)
    fun import(material:String,title:String?=null):LearningLibrary{
        val existing=lessons.firstOrNull{it.material==material}
        if(existing!=null)return select(existing.id)
        val item=if(title.isNullOrBlank())LearningLesson.create(material) else LearningLesson.create(material,title)
        return copy(lessons=listOf(item)+lessons,activeId=item.id)
    }
    fun remove(id:String):LearningLibrary{
        require(lessons.any{it.id==id})
        val remaining=lessons.filterNot{it.id==id}
        return copy(lessons=remaining,activeId=if(activeId==id)remaining.firstOrNull()?.id else activeId)
    }
    fun update(lesson:LearningLesson):LearningLibrary{
        require(activeId==lesson.id)
        return copy(lessons=lessons.map{if(it.id==lesson.id)lesson else it})
    }
    fun save()=JSONObject().put("version",1).put("active",activeId.orEmpty())
        .put("lessons",JSONArray().apply{lessons.forEach{put(it.saveJson())}}).toString()
    companion object{
        fun restore(raw:String):LearningLibrary{
            require(raw.length<=16_000_000)
            val json=JSONObject(raw);require(json.getInt("version")==1)
            val items=json.getJSONArray("lessons");require(items.length()<=40)
            return LearningLibrary(List(items.length()){LearningLesson.restore(items.getJSONObject(it))},json.getString("active").ifBlank{null})
        }
        /** Migrate original single-course records without guessing a match for a distinct quiz.
         * Copies stay intact until the new library is successfully committed. */
        fun migrate(notes:String,lesson:String,attempt:String,classroom:String,inquiry:String):LearningLibrary{
            val lessonSource=lesson.substringAfter('\n',"")
            val attemptSource=attempt.takeIf{it.isNotBlank()}?.let{StudyAttempt.restore(it).first}.orEmpty()
            val classroomTopic=classroom.takeIf{it.isNotBlank()}?.let{Classroom.restore(it).topic}.orEmpty()
            var library=LearningLibrary()
            for(source in listOf(notes,lessonSource,attemptSource).filter{it.isNotBlank()}.distinct())library=library.import(source)
            if(library.lessons.isEmpty()&&(classroomTopic.isNotBlank()||inquiry.isNotBlank()))
                library=library.import(classroomTopic.ifBlank{"Free fall"})
            if(library.lessons.isEmpty())return library
            val primary=library.lessons.firstOrNull{it.material==notes}?:library.lessons.first()
            val migrated=library.lessons.map{record->
                val index=if(record.material==lessonSource)lesson.substringBefore('\n').toIntOrNull()?.coerceIn(record.pages.indices)?:0 else 0
                record.copy(page=index,quiz=if(record.material==attemptSource)attempt else "",
                    classroom=if(record.id==primary.id)classroom else "",inquiry=if(record.id==primary.id)inquiry else "")
            }
            return LearningLibrary(migrated,primary.id)
        }
    }
}
