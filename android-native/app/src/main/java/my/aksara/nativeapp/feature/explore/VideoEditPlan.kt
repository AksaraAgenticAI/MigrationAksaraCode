package my.aksara.nativeapp.feature.explore

import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import java.security.MessageDigest
import java.util.UUID

/** A plan is only a proposal over already selected source ranges. No URI,
 * network or filesystem action may be supplied by a model. */
internal object VideoEditPlan {
    data class Request(val token:String,val fingerprint:String){
        fun save()=JSONObject().put("token",token).put("fingerprint",fingerprint).toString()
    }
    fun fingerprint(items:List<VideoSlice>):String {
        val encoded=JSONArray().apply{items.forEach{put(JSONArray(listOf(it.source,it.start,it.end)))}}.toString()
        return MessageDigest.getInstance("SHA-256").digest(encoded.toByteArray()).joinToString(""){"%02x".format(it)}
    }
    fun request(items:List<VideoSlice>)=Request(UUID.randomUUID().toString(),fingerprint(items))
    fun restore(raw:String):Request=JSONObject(raw).let{Request(it.getString("token"),it.getString("fingerprint"))}
    fun prompt(request:Request,items:List<VideoSlice>,goal:String):String {
        require(items.isNotEmpty()&&goal.isNotBlank()&&request.fingerprint==fingerprint(items))
        val ranges=items.mapIndexed{i,c->"${i+1}: ${c.start}–${c.end} ms"}.joinToString("\n")
        return """Propose a Video timeline edit for the user goal below. You have only source time metadata, not video frames or audio. Do not claim to have viewed the clips. Return only one JSON object with token ${request.token} and a cuts array. Each element has exactly clip (1-based original clip number), startMs, endMs, integer milliseconds within that original range. Order the entries for the desired timeline; omit unwanted clips. Never invent a source or an effect. This is a proposal for user review, not execution.
Existing selected clips:
$ranges
User goal: $goal
Schema: {"token":"${request.token}","cuts":[{"clip":1,"startMs":${items.first().start},"endMs":${items.first().end}}]}"""
    }
    fun parse(raw:String,request:Request,items:List<VideoSlice>):List<VideoSlice>{
        require(request.fingerprint==fingerprint(items))
        val text=raw.trim().let{if(it.startsWith("```json\n")&&it.endsWith("```"))it.removePrefix("```json\n").removeSuffix("```").trim() else it}
        val parser=JSONTokener(text)
        val value=parser.nextValue() as? JSONObject ?: error("Expected an edit object")
        require(parser.nextClean()=='\u0000')
        require(value.keys().asSequence().toSet()==setOf("token","cuts")&&value.getString("token")==request.token)
        val rows=value.getJSONArray("cuts")
        require(rows.length()>0)
        fun integer(value:Any):Long {
            require(value is Int||value is Long)
            return (value as Number).toLong()
        }
        return List(rows.length()){i->
            val row=rows.getJSONObject(i)
            require(row.keys().asSequence().toSet()==setOf("clip","startMs","endMs"))
            val index=integer(row.get("clip"))
            require(index>=1&&index<=items.size)
            val original=items[index.toInt()-1]
            val start=integer(row.get("startMs"));val end=integer(row.get("endMs"))
            require(start>=original.start&&end<=original.end&&end>start)
            VideoSlice(original.source,start,end)
        }.also{VideoTimeline.duration(it)}
    }
}
