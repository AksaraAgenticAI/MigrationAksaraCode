package my.aksara.nativeapp.core.storage

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import org.json.JSONArray
import java.io.File
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Separate encrypted session summary and owner-controlled memory (default ON). Old conversation.enc format is untouched. */
data class ThoughtEntry(val idea:String, val status:String)
internal object NativeMemoryDefaults {
    const val ENABLED = true
    // Respect a recorded choice; only absent settings inherit the owner default.
    fun enabled(obj:JSONObject):Boolean = if(!obj.has("memoryEnabled")) ENABLED else obj.optBoolean("memoryEnabled",false)
}
data class SavedConversationContext(
    val sessionFirstId:String="",
    val summary:String="",
    val summarizedThrough:Int=0,
    val memoryEnabled:Boolean=NativeMemoryDefaults.ENABLED,
    val memoryNotes:String="",
    val thoughtLedger:List<ThoughtEntry> = emptyList(),
    val adaptiveDrafts:List<String> = emptyList(),
    val lastReflection:String = "",
    val learning:LearningLedger = LearningLedger(),
    // 0 = legacy editable notes; 1 = structured ledger is authoritative on load.
    val skillLedgerRevision:Int = 0,
    val personalGoals:List<PersonalGoal> = emptyList()
) {
    /** Only remove session-owned derived state, never the owner's learning or notes. */
    internal fun withoutRemovedSession(removedIds:Set<String>):SavedConversationContext =
        if(sessionFirstId.isNotBlank() && sessionFirstId in removedIds)
            copy(sessionFirstId="",summary="",summarizedThrough=0,thoughtLedger=emptyList()) else this
}
class SessionContextStore(context:Context) {
    private val file=AtomicFile(File(context.noBackupFilesDir,"context-v1.enc"))
    private fun key():SecretKey {
        val store=KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        return (store.getKey("aksara.context.v1",null) as? SecretKey)
            ?:KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES,"AndroidKeyStore").apply {
                init(KeyGenParameterSpec.Builder("aksara.context.v1",
                    KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())
            }.generateKey()
    }
    suspend fun load():SavedConversationContext=withContext(Dispatchers.IO) {
        if(!file.baseFile.exists()&&!File(file.baseFile.path+".bak").exists())return@withContext SavedConversationContext()
        val bytes=file.readFully()
        require(bytes.size>29&&bytes[0].toInt()==1){"Format konteks tersulit tidak dikenali."}
        val cipher=Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE,key(),GCMParameterSpec(128,bytes.copyOfRange(1,13)))
        val obj=JSONObject(String(cipher.doFinal(bytes.copyOfRange(13,bytes.size)),Charsets.UTF_8))
        val revision=obj.optInt("skillLedgerRevision",0)
        require(revision in 0..1) { "Revisi ledger tidak dikenali." }
        val rawLedger=obj.optJSONObject("learning")
        val ledger=LearningLedger.decode(rawLedger)
        if(revision==1){
            val rawSkills=rawLedger?.optJSONArray("skills")
            require(rawSkills!=null&&rawSkills.length()==ledger.skills.size&&
                ledger.skills.map{it.topic.trim().lowercase(java.util.Locale.ROOT)}.distinct().size==ledger.skills.size){
                "Ledger kemahiran tidak lengkap; fail asal dikekalkan."
            }
        }
        val goalRows=if(obj.has("personalGoals"))obj.getJSONArray("personalGoals") else JSONArray()
        require(goalRows.length()<=PersonalGoals.MAX_GOALS)
        val goals=PersonalGoals.validate(List(goalRows.length()){index->
            val row=goalRows.getJSONObject(index)
            PersonalGoal(row.getString("id"),row.getString("title"),row.getInt("progress"),
                row.getString("evidence"),row.getString("reviewDate"),row.getLong("updatedAt"),
                if(row.isNull("completedAt"))null else row.getLong("completedAt"),
                if(row.isNull("milestoneAt"))null else row.getLong("milestoneAt"))
        })
        SavedConversationContext(
            personalGoals=goals,
            sessionFirstId=obj.optString("sessionFirstId").take(120),
            summary=obj.optString("summary").take(4000),
            summarizedThrough=obj.optInt("summarizedThrough",0).coerceAtLeast(0),
            memoryEnabled=NativeMemoryDefaults.enabled(obj),
            memoryNotes=obj.optString("memoryNotes"),
            adaptiveDrafts=(obj.optJSONArray("adaptiveDrafts") ?: JSONArray()).let { rows ->
                (0 until minOf(rows.length(),12)).mapNotNull { i -> (rows.opt(i) as? String)?.take(600) }
            },
            lastReflection=obj.optString("lastReflection").take(400),
            learning=ledger,skillLedgerRevision=revision,
            thoughtLedger=(obj.optJSONArray("thoughtLedger") ?: JSONArray()).let { rows ->
                (0 until rows.length()).mapNotNull { i -> rows.optJSONObject(i)?.let { row ->
                    (row.opt("idea") as? String)?.trim()?.take(170)?.takeIf { it.isNotBlank() }
                        ?.let { ThoughtEntry(it, row.optString("status", "premis").take(35)) }
                } }.takeLast(12)
            }
        )
    }
    suspend fun save(data:SavedConversationContext)=withContext(Dispatchers.IO) {
        val obj=JSONObject().put("sessionFirstId",data.sessionFirstId.take(120))
            .put("summary",data.summary.take(4000))
            .put("summarizedThrough",data.summarizedThrough.coerceAtLeast(0))
            .put("memoryEnabled",data.memoryEnabled)
            .put("memoryNotes",data.memoryNotes)
            .put("adaptiveDrafts",JSONArray().apply { data.adaptiveDrafts.takeLast(12).forEach { put(it.take(600)) } })
            .put("lastReflection",data.lastReflection.take(400))
            .put("learning",data.learning.encode())
            .put("skillLedgerRevision",data.skillLedgerRevision)
            .put("personalGoals",JSONArray().apply { PersonalGoals.validate(data.personalGoals).forEach { goal ->
                put(JSONObject().put("id",goal.id).put("title",goal.title).put("progress",goal.progress)
                    .put("evidence",goal.evidence).put("reviewDate",goal.reviewDate).put("updatedAt",goal.updatedAt)
                    .put("completedAt",goal.completedAt?:JSONObject.NULL).put("milestoneAt",goal.milestoneAt?:JSONObject.NULL))
            } })
            .put("thoughtLedger",JSONArray().apply { data.thoughtLedger.takeLast(12).forEach {
                put(JSONObject().put("idea",it.idea.take(170)).put("status",it.status.take(35)))
            } })
        val cipher=Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE,key()) }
        val bytes=byteArrayOf(1)+cipher.iv+cipher.doFinal(obj.toString().toByteArray(Charsets.UTF_8))
        val available=file.baseFile.parentFile?.usableSpace?:Long.MAX_VALUE
        require(available>=bytes.size.toLong()) { "Insufficient storage for encrypted memory; previous record retained." }
        val stream=file.startWrite()
        try{stream.write(bytes);file.finishWrite(stream)}
        catch(e:Exception){file.failWrite(stream);throw e}
    }
}
