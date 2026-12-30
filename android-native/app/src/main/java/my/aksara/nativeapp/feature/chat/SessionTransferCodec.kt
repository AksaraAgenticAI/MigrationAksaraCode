package my.aksara.nativeapp.feature.chat

import my.aksara.nativeapp.core.design.appText
import my.aksara.nativeapp.core.storage.Message
import my.aksara.nativeapp.core.storage.SESSION_MESSAGE_MAX_CHARS
import my.aksara.nativeapp.core.storage.SessionSnapshot
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/**
 * Explicit user-controlled plaintext exchange. Encrypted local storage is untouched
 * until a complete and validated import is committed using the archive mutex.
 * Raw attachment bytes, signed upload receipts, memory and secrets are not exported.
 */
internal object SessionTransferCodec {
    const val MIME = "application/json"
    const val MAX_BYTES = 12_000_000
    private const val FORMAT = "aksara.native.session-export.v1"

    fun encode(archive: List<Message>, starts: List<String>): String {
        val sessions = groupSessions(archive,starts)
        return JSONObject().put("format",FORMAT)
            .put("conversations",JSONArray().apply {
                sessions.forEach { session ->
                    put(JSONArray().apply { session.messages.forEach { m ->
                        put(JSONObject().put("role",m.role).put("text",m.text)
                            .put("at",m.at).put("incomplete",m.incomplete)
                            .put("provider",m.provider ?: JSONObject.NULL)
                            .put("model",m.model ?: JSONObject.NULL)
                            .put("researchStatus",m.researchStatus ?: JSONObject.NULL)
                            .put("toolsUsed",JSONArray(m.toolsUsed.take(12)))
                            .put("evidenceLevel",m.evidenceLevel ?: JSONObject.NULL)
                            .put("reviewApplied",m.reviewApplied ?: JSONObject.NULL)
                            )
                    } })
                }
            }).toString()
    }

    /** An export is always whole, also when it is larger than an import may be. */
    fun importable(text: String): Boolean = text.length <= MAX_BYTES && runCatching { decode(text) }.isSuccess

    fun decode(text: String): SessionSnapshot {
        require(text.toByteArray(Charsets.UTF_8).size <= MAX_BYTES) {
            "Import file exceeds 12 MB."
        }
        val root=try { JSONObject(text) } catch(e: Exception) {
            throw IllegalArgumentException("File is not a valid AKSARA archive in JSON.",e)
        }
        require(root.optString("format")==FORMAT) { "Format arkib bukan AKSARA v1." }
        val sessions=root.getJSONArray("conversations")
        require(sessions.length() in 1..1000) { "The number of sessions in the archive is invalid." }
        val messages=ArrayList<Message>()
        val starts=ArrayList<String>()
        for(i in 0 until sessions.length()) {
            val rows=sessions.getJSONArray(i)
            require(rows.length() in 1..8000 && messages.size+rows.length()<=8000) {
                appText("The archive is over the import limit of 8,000 messages.","Arkib melebihi had import 8,000 mesej.")
            }
            var firstId=""
            for(j in 0 until rows.length()) {
                val row=rows.getJSONObject(j)
                val role=row.getString("role")
                require(role=="user" || role=="assistant") { "Message role is invalid." }
                val content=row.getString("text")
                require(content.length <= SESSION_MESSAGE_MAX_CHARS) { appText("A message is over the import limit.","Mesej melebihi had import.") }
                val id=UUID.randomUUID().toString()
                if(firstId.isBlank())firstId=id
                val time=row.optLong("at",System.currentTimeMillis()).coerceIn(0L,System.currentTimeMillis()+86_400_000L)
                val provider=row.optString("provider").takeIf {
                    it.matches(Regex("[A-Za-z0-9_.-]{1,64}"))
                }
                val model=row.optString("model").takeIf { it.isNotBlank() && it!="null" }?.take(100)
                val research=row.optString("researchStatus").takeIf { it.isNotBlank() && it!="null" }?.take(65)
                val tools=row.optJSONArray("toolsUsed")?.let { arr ->
                    (0 until minOf(12,arr.length())).mapNotNull { index ->
                        arr.optString(index).take(70).takeIf { it.isNotBlank() }
                    }
                } ?: emptyList()
                val evidence=row.optString("evidenceLevel").takeIf { it.isNotBlank() && it!="null" }?.take(50)
                val reviewed=row.opt("reviewApplied") as? Boolean
                messages.add(Message(id,role,content,time,row.optBoolean("incomplete",false),
                    provider,model,research,tools,evidence,reviewed))
            }
            starts.add(firstId)
        }
        return SessionSnapshot(messages,starts)
    }
}
