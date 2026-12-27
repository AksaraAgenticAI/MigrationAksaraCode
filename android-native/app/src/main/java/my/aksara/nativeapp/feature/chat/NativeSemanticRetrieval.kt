package my.aksara.nativeapp.feature.chat

import my.aksara.nativeapp.core.network.ChatApi
import my.aksara.nativeapp.core.network.BackendRoutes
import my.aksara.nativeapp.core.storage.LearningLedger
import org.json.JSONArray
import org.json.JSONObject

/** Owner-controlled cloud semantic ranking; only the query and approved skill topics are sent. */
internal object NativeSemanticRetrieval{
    private val urlPattern=Regex("https?://",RegexOption.IGNORE_CASE)
    /** A real private value. A link the owner shares is not one; a link carrying a login or key is. */
    fun isPrivate(q:String):Boolean=my.aksara.nativeapp.core.network.NativeSensitiveInput.detected(q)
    /** What may be kept as a lasting note. Plain website facts have their own explicit local-only path. */
    fun blocksMemory(q:String):Boolean=my.aksara.nativeapp.core.network.NativeSensitiveInput.namesSecret(q)||isPrivate(q)||urlPattern.containsMatchIn(q)
    suspend fun rank(api:ChatApi,q:String,l:LearningLedger):List<String>{
        if(q.length !in 4..1000||urlPattern.containsMatchIn(q)||isPrivate(q))return emptyList()
        val topics=l.skills.filter{!it.retired&&(it.negative<2||it.positive>=it.negative)}.filter{NativeLearningQuality.safeLesson(it.topic,it.lesson)&&!urlPattern.containsMatchIn(it.topic)&&!isPrivate(it.topic)}.map{it.topic}.distinct().take(16)
        if(topics.isEmpty())return emptyList()
        val result=api.post(BackendRoutes.CHAT,JSONObject().put("semanticQuery",q).put("semanticTopics",JSONArray(topics)))
        val matches=result.optJSONArray("matches")?:return emptyList()
        return (0 until minOf(16,matches.length())).mapNotNull{i->matches.optJSONObject(i)?.let{m->
            val topic=m.optString("topic");val score=m.optDouble("similarity",0.0)
            if(topic in topics&&score.isFinite()&&score in 0.62..1.0) topic to score else null
        }}.sortedByDescending{it.second}.distinctBy{it.first}.take(2).map{it.first}
    }
}
