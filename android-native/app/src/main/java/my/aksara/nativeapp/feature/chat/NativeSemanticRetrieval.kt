package my.aksara.nativeapp.feature.chat

import my.aksara.nativeapp.core.network.ChatApi
import my.aksara.nativeapp.core.network.BackendRoutes
import my.aksara.nativeapp.core.storage.LearningLedger
import org.json.JSONArray
import org.json.JSONObject

/** Explicit opt-in. Only bounded query and approved skill TOPICS go to the embedding provider. */
internal object NativeSemanticRetrieval{
    private val privatePattern=Regex("""\b(password|kata laluan|api key|token|secret|kesihatan|diagnosis|medical|alamat|peribadi|akaun|bank|credential|nombor telefon|telefon|ubat|gaji|salary|private key|kad pengenalan|nric|passport|pasport|otp|pin number|access key|authorization|bearer|recovery code|seed phrase|frasa pemulihan|kata sandi|kata kunci rahsia|kad kredit|credit card|debit card|social security|ssn|date of birth|tarikh lahir|birth date|home address|alamat rumah|iban|swift code|routing number|nombor akaun|account number|credit card number)\b|https?://|[\w.+-]+@[\w.-]+\.[a-z]{2,}|\d{6,}|\b(?:\d[ -]?){13,19}\b""",RegexOption.IGNORE_CASE)
    fun isPrivate(q:String):Boolean=privatePattern.containsMatchIn(q)
    suspend fun rank(api:ChatApi,q:String,l:LearningLedger):List<String>{
        if(q.length !in 4..240||privatePattern.containsMatchIn(q))return emptyList()
        val topics=l.skills.filter{!it.retired&&(it.negative<2||it.positive>=it.negative)}.filter{NativeLearningQuality.safeLesson(it.topic,it.lesson)&&!privatePattern.containsMatchIn(it.topic)}.map{it.topic}.distinct().take(16)
        if(topics.isEmpty())return emptyList()
        val result=api.post(BackendRoutes.CHAT,JSONObject().put("semanticQuery",q).put("semanticTopics",JSONArray(topics)))
        val matches=result.optJSONArray("matches")?:return emptyList()
        return (0 until minOf(16,matches.length())).mapNotNull{i->matches.optJSONObject(i)?.let{m->
            val topic=m.optString("topic");val score=m.optDouble("similarity",0.0)
            if(topic in topics&&score.isFinite()&&score in 0.62..1.0) topic to score else null
        }}.sortedByDescending{it.second}.distinctBy{it.first}.take(2).map{it.first}
    }
}
