package my.aksara.nativeapp.core.storage

import org.json.JSONArray
import org.json.JSONObject

data class SkillRecord(
    val topic:String, val lesson:String, val revision:Int=1, val uses:Int=0,
    val positive:Int=0, val negative:Int=0, val updatedAt:Long=0,
    val previous:List<String> = emptyList(), val origin:String="owner",val retired:Boolean=false
)
/** Provenance only: historical values stay in the existing encrypted archive. */
data class FactRevision(val revision:Int,val recordedAt:Long,val sourceMessageId:String,val supersededBy:String)
data class FactStamp(val topic:String,val revision:Int,val at:Long,val forgotten:Boolean=false,val sourceMessageId:String="",
    val previous:List<FactRevision> = emptyList())
data class EvidenceLink(val at:Long,val title:String,val url:String,val level:String,val batch:String)
/** One quiet stretch in which finished chats were read: how many, and what came of it. No text: [added] and [revised] only
 * point at notes that still exist, so what is forgotten leaves nothing here. Null on dreams from before this was noted. */
data class DreamRecord(val at:Long,val read:Int,val learned:Int,val changed:Int,val added:List<String>?=null,val revised:List<String>?=null)
data class LearningSample(val at:Long,val latencyMs:Long,val retrieved:Int,val contextChars:Int,val gap:Boolean,val failed:Boolean=false,val reviewed:Boolean=false)

data class LearningLedger(
    val skills:List<SkillRecord> = emptyList(),
    val events:List<String> = emptyList(),
    val reviews:Int=0, val failures:Int=0, val attempts:Int=0, val proposals:Int=0,
    val lastAttemptAt:Long=0, val evolutions:Int=0, val rollbacks:Int=0,
    val samples:List<LearningSample> = emptyList(), val skillChecks:Int=0,val skillPasses:Int=0,
    val reviewDay:Long=0,val dailyReviews:Int=0,val semanticEnabled:Boolean=true,val evidenceLinks:List<EvidenceLink> = emptyList(),val factStamps:List<FactStamp> = emptyList(),
    val pendingMemorySources:List<String> = emptyList(),
    // IDs and deletion fingerprints only. No answer text is queued here.
    val pendingDreamingAnswers:List<String> = emptyList(),
    val forgottenDreamingKnowledge:List<String> = emptyList(),
    val dreams:List<DreamRecord> = emptyList(),
    /** The subject a note is plainly about, by the note's reference. An addition to the notes, which stay as they are. */
    val topics:Map<String,String> = emptyMap()
) {
    fun encode():JSONObject=JSONObject().put("reviews",reviews).put("failures",failures)
        .put("attempts",attempts).put("proposals",proposals).put("lastAttemptAt",lastAttemptAt)
        .put("evolutions",evolutions).put("rollbacks",rollbacks)
        .put("skillChecks",skillChecks).put("skillPasses",skillPasses).put("reviewDay",reviewDay).put("dailyReviews",dailyReviews).put("semanticEnabled",semanticEnabled)
        .put("pendingMemorySources",JSONArray(pendingMemorySources.distinct()))
        .put("pendingDreamingAnswers",JSONArray(pendingDreamingAnswers.distinct()))
        .put("forgottenDreamingKnowledge",JSONArray(forgottenDreamingKnowledge.distinct()))
        .put("topics",JSONObject(topics))
        .put("dreams",JSONArray().apply{dreams.forEach{put(JSONObject().put("at",it.at).put("read",it.read).put("learned",it.learned).put("changed",it.changed)
            .apply{it.added?.let{refs->put("added",JSONArray(refs))};it.revised?.let{refs->put("revised",JSONArray(refs))}})}})
        .put("factStamps",JSONArray().apply{factStamps.forEach{e->put(JSONObject().put("topic",e.topic).put("revision",e.revision).put("at",e.at).put("forgotten",e.forgotten).put("sourceMessageId",e.sourceMessageId)
            .put("previous",JSONArray().apply{if(!e.forgotten)e.previous.forEach{r->put(JSONObject()
                .put("revision",r.revision).put("recordedAt",r.recordedAt)
                .put("sourceMessageId",r.sourceMessageId).put("supersededBy",r.supersededBy))}}))}})
        .put("evidenceLinks",JSONArray().apply{evidenceLinks.takeLast(48).forEach{e->put(JSONObject().put("at",e.at).put("title",e.title).put("url",e.url).put("level",e.level).put("batch",e.batch))}})
        .put("samples",JSONArray().apply{samples.takeLast(96).forEach{s->put(JSONObject().put("at",s.at).put("ms",s.latencyMs).put("retrieved",s.retrieved).put("context",s.contextChars).put("gap",s.gap).put("failed",s.failed).put("reviewed",s.reviewed))}})
        .put("events",JSONArray().apply{events.takeLast(60).forEach{put(it.take(180))}})
        .put("skills",JSONArray().apply{skills.forEach{s->
            put(JSONObject().put("topic",s.topic).put("lesson",s.lesson).put("revision",s.revision)
                .put("uses",s.uses).put("positive",s.positive).put("negative",s.negative)
                .put("updatedAt",s.updatedAt).put("origin",s.origin).put("retired",s.retired)
                .put("previous",JSONArray().apply{s.previous.forEach{put(it.take(500))}}))
        }})
    companion object{
        private val topicFormat=Regex("[a-z-]{2,40}")
        private val refFormat=Regex("""[0-9a-f]{16}(?:@[0-9]{1,10}(?:\.[0-9]{1,19})?)?""")
        /** Pointers to notes; null when none were recorded. */
        fun refs(a:JSONArray?):List<String>? = a?.let{rows->strings(rows,Int.MAX_VALUE,64).filter(refFormat::matches).distinct()}
        private fun strings(a:JSONArray?,max:Int,len:Int):List<String> =
            if(a==null)emptyList() else (0 until minOf(a.length(),max)).mapNotNull{i->(a.opt(i) as? String)?.take(len)}
        fun decode(o:JSONObject?):LearningLedger{
            if(o==null)return LearningLedger()
            val a=o.optJSONArray("skills")?:JSONArray()
            return LearningLedger(
                skills=(0 until a.length()).mapNotNull{i->a.optJSONObject(i)?.let{s->
                    val topic=s.optString("topic").take(80)
                    val lesson=s.optString("lesson").take(500)
                    if(topic.isBlank()||lesson.isBlank())null else SkillRecord(topic,lesson,
                        s.optInt("revision",1).coerceAtLeast(1),s.optInt("uses").coerceAtLeast(0),
                        s.optInt("positive").coerceAtLeast(0),s.optInt("negative").coerceAtLeast(0),
                        s.optLong("updatedAt"),strings(s.optJSONArray("previous"),Int.MAX_VALUE,500),s.optString("origin","owner").take(30),s.optBoolean("retired"))
                }},
                events=strings(o.optJSONArray("events"),60,180),reviews=o.optInt("reviews").coerceAtLeast(0),
                failures=o.optInt("failures").coerceAtLeast(0),attempts=o.optInt("attempts").coerceAtLeast(0),
                proposals=o.optInt("proposals").coerceAtLeast(0),lastAttemptAt=o.optLong("lastAttemptAt"),
                evolutions=o.optInt("evolutions").coerceAtLeast(0),rollbacks=o.optInt("rollbacks").coerceAtLeast(0),
                skillChecks=o.optInt("skillChecks").coerceAtLeast(0),skillPasses=o.optInt("skillPasses").coerceAtLeast(0),
                reviewDay=o.optLong("reviewDay"),dailyReviews=o.optInt("dailyReviews").coerceIn(0,12),semanticEnabled=o.optBoolean("semanticEnabled",true),
                pendingMemorySources=(o.optJSONArray("pendingMemorySources")?:JSONArray()).let{rows->
                    (0 until rows.length()).mapNotNull{i->(rows.opt(i) as? String)?.takeIf{it.isNotBlank()&&it.length<=120}}.distinct()},
                pendingDreamingAnswers=strings(o.optJSONArray("pendingDreamingAnswers"),Int.MAX_VALUE,120).distinct(),
                forgottenDreamingKnowledge=o.optJSONArray("forgottenDreamingKnowledge")?.let{rows->
                    (0 until rows.length()).mapNotNull{i->
                        (rows.opt(i) as? String)?.takeIf{it.length==64&&it.all{ch->ch in '0'..'9'||ch in 'a'..'f'}}
                    }.distinct()
                }.orEmpty(),
                topics=o.optJSONObject("topics")?.let{rows->rows.keys().asSequence().filter(refFormat::matches).mapNotNull{key->(rows.opt(key) as? String)?.takeIf{topicFormat.matches(it)}?.let{key to it}}.toMap()}.orEmpty(),
                dreams=(o.optJSONArray("dreams")?:JSONArray()).let{rows->(0 until rows.length()).mapNotNull{i->
                    rows.optJSONObject(i)?.let{DreamRecord(it.optLong("at"),it.optInt("read").coerceAtLeast(0),it.optInt("learned").coerceAtLeast(0),it.optInt("changed").coerceAtLeast(0),refs(it.optJSONArray("added")),refs(it.optJSONArray("revised")))}}},
                factStamps=(o.optJSONArray("factStamps")?:JSONArray()).let{rows->(0 until rows.length()).mapNotNull{i->rows.optJSONObject(i)?.let{e->FactStamp(e.optString("topic"),e.optInt("revision",1).coerceAtLeast(1),e.optLong("at"),e.optBoolean("forgotten"),e.optString("sourceMessageId").take(120),
                    if(e.optBoolean("forgotten"))emptyList() else e.optJSONArray("previous")?.let{past->
                        (0 until past.length()).mapNotNull{j->past.optJSONObject(j)?.let{r->
                            FactRevision(r.optInt("revision",1).coerceAtLeast(1),r.optLong("recordedAt"),
                                r.optString("sourceMessageId").take(120),r.optString("supersededBy"))
                        }}
                    }.orEmpty())}}},
                evidenceLinks=(o.optJSONArray("evidenceLinks")?:JSONArray()).let{rows->(maxOf(0,rows.length()-48) until rows.length()).mapNotNull{i->rows.optJSONObject(i)?.let{e->EvidenceLink(e.optLong("at"),e.optString("title").take(120),e.optString("url").take(1800),e.optString("level").take(30),e.optString("batch").take(40))}}},
                samples=(o.optJSONArray("samples")?:JSONArray()).let{rows->(maxOf(0,rows.length()-96) until rows.length()).mapNotNull{i->rows.optJSONObject(i)?.let{s->LearningSample(s.optLong("at"),s.optLong("ms").coerceIn(0,180000),s.optInt("retrieved").coerceIn(0,2),s.optInt("context").coerceIn(0,28000),s.optBoolean("gap"),s.optBoolean("failed"),s.optBoolean("reviewed"))}}}
            )
        }
    }
}
