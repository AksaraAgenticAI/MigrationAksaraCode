package my.aksara.nativeapp.feature.chat

import android.content.Context
import my.aksara.nativeapp.core.design.SaraDayPhase
import org.json.JSONObject
import java.time.ZonedDateTime
import kotlin.random.Random

/** Read-only packaged catalogue. Never owns memory, execution, permissions or a network client. */
internal object SaraContentCatalog {
    private val packaged=java.util.concurrent.ConcurrentHashMap<String,JSONObject>()
    fun homeContents(context:Context):Map<String,JSONObject?> = listOf("02_fixed_identity","05_tell_me","06_my_story","07_your_day","08_dear_you").associateWith{read(context,it)}
    fun read(context:Context, file:String):JSONObject? = packaged[file] ?: runCatching {
        context.assets.open("sara/"+file+".json").bufferedReader(Charsets.UTF_8).use {
            JSONObject(it.readText()).getJSONObject("content")
        }
    }.getOrNull()?.let{packaged.putIfAbsent(file,it)?:it}

    fun rows(content:JSONObject?, key:String):List<JSONObject> {
        val array=content?.optJSONArray(key) ?: return emptyList()
        return (0 until array.length()).mapNotNull{array.optJSONObject(it)}
    }
    fun strings(row:JSONObject,key:String):List<String> {
        val array=row.optJSONArray(key) ?: return emptyList()
        return (0 until array.length()).map{array.optString(it)}
    }
    fun localized(text:JSONObject?,english:Boolean):String =
        text?.optString(if(english)"en" else "ms-MY").orEmpty().ifBlank{text?.optString("en").orEmpty()}
    // Owner-approved My Memory label; leave the frozen source catalogue byte-for-byte intact.
    fun memoryLabel(text:String):String=text.replace("My Story","My Memory").replace("Kisah Saya","Memori Saya")
    fun entry(content:JSONObject?, id:String, english:Boolean, array:String="entries"):String =
        localized(rows(content,array).firstOrNull{it.optString("id")==id}?.optJSONObject("text"),english)

    /** Unknown context predicates are excluded, rather than inferred from a greeting. */
    fun freshGreeting(content:JSONObject?,now:ZonedDateTime,english:Boolean,recent:List<String>,
                      priorLaunch:Boolean,random:Random=Random.Default):Pair<String,String>? {
        val facts=buildSet {
            add("fresh_launch_confirmed");add("valid_local_time")
            if(priorLaunch)add("prior_launch_confirmed")
        }
        val phase=SaraDayPhase.atHour(now.hour).id
        val eligible=rows(content,"entries").filter {
            val requirements=strings(it,"eligibility_all")
            val phases=strings(it,"time_phases")
            val label=localized(it.optJSONObject("text"),english)
            "fresh_launch_confirmed" in requirements && requirements.all{fact->fact in facts} &&
                ("any" in phases||phase in phases)&&label.isNotBlank()&&label.length<=32
        }
        val fresh=eligible.filter{it.optString("id") !in recent}.ifEmpty{eligible}
        val selected=fresh.randomOrNull(random)?:return null
        return selected.optString("id") to localized(selected.optJSONObject("text"),english)
    }

    /** The same letter ID survives recomposition and locale changes throughout the local phase. */
    fun dearLetter(content:JSONObject?,now:ZonedDateTime):JSONObject? {
        val phase=SaraDayPhase.atHour(now.hour)
        val all=rows(content,"fallback_letters")
        val pool=all.filter{it.optString("phase")==phase.id}.ifEmpty{all.filter{it.optString("phase")=="any"}}
        if(pool.isEmpty())return null
        val index=Math.floorMod(now.toLocalDate().toEpochDay()+phase.ordinal.toLong(),pool.size.toLong()).toInt()
        return pool[index]
    }

    /** The frozen expression describes communication, never an inferred user emotion. */
    fun motionForStatus(content:JSONObject?,id:String?,fallback:SaraMotionState):SaraMotionState {
        if(id==null||fallback in setOf(SaraMotionState.LISTENING,SaraMotionState.SPEAKING,SaraMotionState.INTERRUPTED))return fallback
        return when(rows(content,"entries").firstOrNull{it.optString("id")==id}?.optString("expression")){
            "attentive"->SaraMotionState.ATTENTIVE
            "focused"->SaraMotionState.FOCUSED
            "calm"->SaraMotionState.CALM
            "concerned"->SaraMotionState.CONCERNED
            "relieved"->SaraMotionState.RELIEVED
            "playful"->SaraMotionState.PLAYFUL
            "soft_smile"->SaraMotionState.COMPLETED
            "thoughtful"->SaraMotionState.THINKING
            "bright"->SaraMotionState.GREETING
            else->fallback
        }
    }

    /** Only stages whose existing owners establish the exact predicate are translated. */
    fun chatStatusId(phase:String,approvalPending:Boolean,tools:Map<String,String> = emptyMap()):String? = when {
        approvalPending->"sara.di.permission.approval"
        phase=="recall_validate"->"sara.di.memory_retrieval.match"
        phase=="recall"->"sara.di.memory_retrieval.search"
        phase=="semantic_intent"->"sara.di.intent.interpret"
        phase=="native_tool" && tools["mcp.scope"]=="running"->"sara.di.intent.scope"
        phase=="native_tool" && tools["autonomous.project.compare"]=="running"->"sara.di.thinking.compare"
        phase=="native_tool" && tools["autonomous.project.validate"]=="running"->"sara.di.thinking.check"
        phase=="native_tool" && tools["autonomous.project.revise"]=="running"->"sara.di.planning.revise"
        phase=="native_tool" && tools["research.dates"]=="running"->"sara.di.web_search.check"
        phase=="native_tool" && tools["autonomous.native.audio"]=="running"->"sara.di.audio.export"
        phase=="native_tool" && tools["web.page.open"]=="running"->"sara.di.web_search.open"
        phase=="native_tool" && tools["web.search"]=="running"->"sara.di.web_search.search"
        phase=="native_tool" && tools["research.verify"]=="running"->"sara.di.research.verify"
        phase=="native_tool" && tools["research.compare"]=="running"->"sara.di.research.compare"
        phase=="native_tool" && tools["autonomous.project.restore"]=="running"->"sara.di.continuity.restore"
        phase=="native_tool" && tools["autonomous.project.dependencies"]=="running"->"sara.di.planning.order"
        phase=="native_tool" && tools["native.read.retry"]=="queued"->"sara.di.retry.queued"
        phase=="native_tool" && tools["native.read.retry"]=="running"->"sara.di.retry.active"
        phase=="native_tool" && tools["native.result.validate"]=="running"->"sara.di.tool_execution.result"
        phase=="native_tool" && tools["autonomous.queue.network"]=="running"->"sara.di.offline.needed"
        phase=="native_tool" && tools.any{(key,state)->key.startsWith("autonomous.project.step.")&&state=="running"}->"sara.di.autonomous.step"
        phase=="native_tool" && tools["autonomous.project.plan"]=="running"->"sara.di.planning.outline"
        phase=="native_tool" && (tools["autonomous.research"]=="running"||tools["deep_research"]=="running"||tools.any{(key,state)->key.startsWith("research.angle.")&&state=="running"}||tools["research.synthesis"]=="running")->"sara.di.research.review"
        phase=="native_tool" && tools.any{(key,state)->key.startsWith("autonomous.project.step.")&&state=="queued"} && tools.values.none{it=="running"}->"sara.di.autonomous.queued"
        phase=="native_tool" && tools.any{(key,state)->key!="mcp.disclosure"&&state=="running"}->"sara.di.tool_execution.running"
        phase=="native_tool" && tools.any{(key,state)->key!="mcp.disclosure"&&state=="queued"}->"sara.di.tool_execution.queued"
        else->null
    }

    /** A failure receipt is not a cancellation or retry receipt. */
    fun recoveryStatusId(failureClass:String?):String?=when(failureClass){
        "timeout"->"sara.di.errors.timeout"
        "backend","transport"->"sara.di.errors.generic"
        "provider_unavailable"->"sara.di.errors.unavailable"
         else->null
    }

    /** These statuses are emitted only by the measured Live Voice presentation owner. */
    fun voiceStatusId(phase:String):String?=when(phase){
        "listening"->"sara.di.voice.listen"
        "speaking"->"sara.di.voice.respond"
        "paused"->"sara.di.voice.pause"
        "reconnecting"->"sara.di.recovery.active"
        "thinking"->"sara.di.thinking.active"
        else->null
    }
}
