package my.aksara.nativeapp.core.storage

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import my.aksara.nativeapp.core.network.ProviderUsage
import java.io.File
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

internal const val SESSION_MESSAGE_MAX_CHARS=100_000

data class Message(
    val id: String, val role: String, val text: String,
    val at: Long = System.currentTimeMillis(), val incomplete: Boolean = false,
    val provider: String? = null,
    // Optional per-answer backend facts. Defaults preserve older encrypted archives.
    val model: String? = null, val researchStatus: String? = null,
    val toolsUsed: List<String> = emptyList(), val evidenceLevel: String? = null,
    val reviewApplied: Boolean? = null, val studioImageId:String?=null,
    val routingMode:String?=null,val thinkingTarget:String?=null,val firstTokenMs:Long?=null,
    val durationMs:Long?=null,val fallbackUsed:Boolean?=null,val failureClass:String?=null,
    val saraExperience:Boolean?=null,
    val providerUsage:ProviderUsage?=null,
    val routingAdmission:String?=null,
    val intentPreflightMs:Long?=null,
    val gatewayRoutingMs:Long?=null,
    val connectorRepository:String?=null,
    val connectorWriteReceipts:List<String> = emptyList(),
    // Public bundled skill identity only, never guide text or a tool permission.
    val selectedSkillIds:List<String> = emptyList(),
    val selectedSkillDigest:String?=null
)

internal object SkillSelectionJournal {
    fun validId(value:String)=value.matches(Regex("[a-f0-9]{24}"))
    fun validDigest(value:String)=value.matches(Regex("[a-f0-9]{64}"))
    fun ids(rows:JSONArray?):List<String> = if(rows==null||rows.length()>128)emptyList() else
        (0 until rows.length()).map{rows.optString(it)}.takeIf{it.all(::validId)&&it.distinct().size==it.size}.orEmpty()
    fun digest(value:String):String?=value.takeIf(::validDigest)
}

/** Local-only metadata; no connector arguments, remote content or credentials. */
internal object ConnectorWriteJournal {
    private val format=Regex("mcp\\.[A-Za-z0-9_-]{1,64}\\.[A-Za-z0-9_.-]{1,96}:[a-f0-9]{64}:(pending|returned)")
    fun valid(value:String):Boolean=format.matches(value)
    fun entry(tool:String,key:String,state:String):String {
        val digest=java.security.MessageDigest.getInstance("SHA-256")
            .digest(key.toByteArray(Charsets.UTF_8)).joinToString(""){"%02x".format(it)}
        return (tool+":"+digest+":"+state).also{require(valid(it))}
    }
    fun record(previous:List<String>,value:String):List<String>? {
        if(!valid(value)||previous.any{!valid(it)})return null
        val identity=value.substringBeforeLast(":")
        val old=previous.firstOrNull{it.substringBeforeLast(":")==identity}
        if(value.endsWith(":pending"))return if(old==null&&previous.size<32)previous+value else null
        if(old?.endsWith(":pending")!=true)return null
        return previous.map{if(it==old)value else it}
    }
}
data class SessionSnapshot(val messages: List<Message>, val sessionStarts: List<String> = emptyList())

/** Conversation v1 stays an encrypted JSON array for downgrade compatibility.
 * Session boundaries live in a second encrypted AtomicFile, never plaintext preferences. */
internal object SessionIndexJournal {
    private fun digest(payload:String):String = java.security.MessageDigest.getInstance("SHA-256")
        .digest(payload.toByteArray(Charsets.UTF_8)).joinToString(""){"%02x".format(it)}
    fun encode(payload:String,starts:List<String>):String =
        JSONObject().put("archiveSha256",digest(payload)).put("starts",JSONArray(starts)).toString()
    fun matching(payload:String,journal:String):List<String>? {
        val obj=JSONObject(journal)
        if(obj.getString("archiveSha256")!=digest(payload))return null
        val rows=obj.getJSONArray("starts")
        return (0 until rows.length()).map{rows.getString(it)}.distinct()
    }
}

/** One encrypted progress sidecar; canonical v1 remains downgrade compatible. */
internal data class StreamingCheckpoint(val id:String,val at:Long,val text:String) {
    fun appliesTo(message:Message):Boolean = message.id==id&&message.at==at&&message.role=="assistant"&&
        message.incomplete&&text.length>message.text.length&&text.startsWith(message.text)
    fun encode():String=JSONObject().put("schema",1).put("id",id).put("at",at).put("text",text).toString()
    companion object {
        fun decode(value:String):StreamingCheckpoint {
            val j=JSONObject(value)
            require(j.getInt("schema")==1)
            val id=j.getString("id")
            val text=j.getString("text")
            require(id.length in 1..200&&text.length in 1..SESSION_MESSAGE_MAX_CHARS)
            return StreamingCheckpoint(id,j.getLong("at"),text)
        }
    }
}

class SessionStore(context: Context) {
    private val file = AtomicFile(File(context.noBackupFilesDir, "conversation.enc"))
    private val index = AtomicFile(File(context.noBackupFilesDir, "session-index-v1.enc"))
    private val journal = AtomicFile(File(context.noBackupFilesDir, "session-index-pending-v1.enc"))
    private val workspaceCheckpoint=AtomicFile(File(context.noBackupFilesDir,"workspace-checkpoint-v1.enc"))
    private val outputDirectory=context.noBackupFilesDir
    @Volatile private var lastCommitted:String?=null
    private fun terminalOutput(slot:String):AtomicFile {
        require(slot in TerminalOutputCheckpoint.slots)
        return AtomicFile(File(outputDirectory,"cortex-output-"+slot.lowercase(java.util.Locale.ROOT)+"-v1.enc"))
    }
    internal suspend fun saveTerminalOutput(value:TerminalOutputCheckpoint)=withContext(Dispatchers.IO) {
        writeEncrypted(terminalOutput(value.slot),value.encode())
    }
    internal suspend fun loadTerminalOutput(slot:String):TerminalOutputCheckpoint?=withContext(Dispatchers.IO) {
        val target=terminalOutput(slot)
        if(!exists(target))null else TerminalOutputCheckpoint.decode(readEncrypted(target)).also{require(it.slot==slot)}
    }
    internal suspend fun deleteTerminalOutput(slot:String)=withContext(Dispatchers.IO) {terminalOutput(slot).delete()}
    internal suspend fun readWorkspaceCheckpoint():WorkspaceCheckpoint? = withContext(Dispatchers.IO) {
        if(!exists(workspaceCheckpoint))null else WorkspaceCheckpoint.decode(readEncrypted(workspaceCheckpoint))
    }
    internal suspend fun writeWorkspaceCheckpoint(value:WorkspaceCheckpoint) = withContext(Dispatchers.IO) {
        writeEncrypted(workspaceCheckpoint,value.encode())
    }
    internal suspend fun clearWorkspaceCheckpoint() = withContext(Dispatchers.IO) { workspaceCheckpoint.delete() }
    private val streamCheckpoint = AtomicFile(File(context.noBackupFilesDir, "session-stream-checkpoint-v1.enc"))
    private fun exists(target:AtomicFile)=target.baseFile.exists()||File(target.baseFile.path+".bak").exists()
    private fun journalStarts(payload:String):List<String>? = if(exists(journal))SessionIndexJournal.matching(payload,readEncrypted(journal))else null
    // The Keystore key handle is stable for the process; resolving it per read/write cost an IPC
    // round trip each (several per archive save).
    private val cachedKey: SecretKey by lazy(LazyThreadSafetyMode.SYNCHRONIZED) { resolveKey() }
    private fun key(): SecretKey = cachedKey
    private fun resolveKey(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        return (store.getKey("aksara.sessions.v1", null) as? SecretKey) ?: KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
            init(KeyGenParameterSpec.Builder("aksara.sessions.v1", KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())
        }.generateKey()
    }
    private fun readEncrypted(target: AtomicFile): String {
        val bytes = target.readFully()
        require(bytes.size > 29 && bytes[0].toInt() == 1) { "Format sesi tidak dikenali." }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, bytes, 1, 12))
        return String(cipher.doFinal(bytes, 13, bytes.size - 13), Charsets.UTF_8)
    }
    private fun writeEncrypted(target: AtomicFile, plaintext: String) {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, key()) }
        val encrypted = byteArrayOf(1) + cipher.iv + cipher.doFinal(plaintext.toByteArray(Charsets.UTF_8))
        val stream = target.startWrite()
        try { stream.write(encrypted); target.finishWrite(stream) }
        catch (e: Exception) { target.failWrite(stream); throw e }
    }
    private fun readCheckpoint():StreamingCheckpoint? = if(exists(streamCheckpoint))
        runCatching{StreamingCheckpoint.decode(readEncrypted(streamCheckpoint))}.getOrNull() else null
    internal suspend fun saveStreamingCheckpoint(message:Message) = withContext(Dispatchers.IO) {
        require(exists(file)&&message.role=="assistant"&&message.incomplete&&message.id.length in 1..200&&message.text.length in 1..SESSION_MESSAGE_MAX_CHARS)
        val previous=readCheckpoint()
        if(previous==null||previous.id!=message.id||previous.at!=message.at||
            (message.text.length>previous.text.length&&message.text.startsWith(previous.text))) {
            writeEncrypted(streamCheckpoint,StreamingCheckpoint(message.id,message.at,message.text).encode())
        }
    }
    suspend fun load(): List<Message> = loadSnapshot().messages
    suspend fun loadSnapshot(): SessionSnapshot = withContext(Dispatchers.IO) {
        if (!file.baseFile.exists()&&!File(file.baseFile.path+".bak").exists()) return@withContext SessionSnapshot(emptyList())
        val payload = readEncrypted(file)
        // A previous experimental snapshot may have written an object; retain compatibility.
        val envelope = if (payload.trimStart().startsWith("[")) null else JSONObject(payload)
        val rows = envelope?.getJSONArray("messages") ?: JSONArray(payload)
        val embedded = envelope?.optJSONArray("sessionStarts")?.let { saved ->
            (0 until saved.length()).map { saved.optString(it) }
        } ?: emptyList()
        val messages = (0 until rows.length()).map { index ->
            val it = rows.getJSONObject(index)
            Message(it.getString("id"), it.getString("role"), it.getString("text"), it.getLong("at"),
                it.optBoolean("incomplete"), it.optString("provider").takeIf { id ->
                    !it.isNull("provider") && id.isNotBlank() && id != "null"
                },
                it.optString("model").takeIf { v -> v.isNotBlank() && v != "null" },
                it.optString("researchStatus").takeIf { v -> v.isNotBlank() && v != "null" },
                it.optJSONArray("toolsUsed")?.let { tools ->
                    (0 until minOf(tools.length(),12)).mapNotNull { index ->
                        tools.optString(index).takeIf { entry -> entry.isNotBlank() }
                    }
                } ?: emptyList(),
                it.optString("evidenceLevel").takeIf { v -> v.isNotBlank() && v != "null" },
                it.opt("reviewApplied") as? Boolean, it.optString("studioImageId").takeIf{v->v.matches(Regex("[a-f0-9-]{36}"))},
                it.optString("routingMode").takeIf{v->v in setOf("cahaya","adaptive","gelap")},
                it.optString("thinkingTarget").takeIf{v->v.isNotBlank()&&v!="null"}?.take(64),
                it.optLong("firstTokenMs",-1).takeIf{v->v>=0},
                it.optLong("durationMs",-1).takeIf{v->v>=0},
                it.opt("fallbackUsed") as? Boolean,
                it.optString("failureClass").takeIf { v -> v in setOf("timeout","cancelled","backend","transport","provider_unavailable","partial") },
                if(it.optString("role")=="user")it.opt("saraExperience") as? Boolean else null,
                ProviderUsage.parse(it.optJSONObject("providerUsage")),
                it.optString("routingAdmission").takeIf{v->v in setOf("protected_context","consented_context","standalone","consented_image","consented_document","reduced_context")},
                it.optLong("intentPreflightMs",-1).takeIf{v->v in 0L..200_000L},
                it.optLong("gatewayRoutingMs",-1).takeIf{v->v in 0L..200_000L},
                it.optString("connectorRepository").takeIf{v->it.optString("role")=="assistant"&&
                    v.matches(Regex("[A-Za-z0-9][A-Za-z0-9-]{0,38}/[A-Za-z0-9_.-]{1,100}"))},
                if(it.optString("role")=="assistant")it.optJSONArray("connectorWriteReceipts")?.let{receipts->
                    (0 until minOf(receipts.length(),32)).mapNotNull{i->receipts.optString(i).takeIf(ConnectorWriteJournal::valid)}
                }.orEmpty() else emptyList(),
                if(it.optString("role")=="user")SkillSelectionJournal.ids(it.optJSONArray("selectedSkillIds")) else emptyList(),
                if(it.optString("role")=="user")SkillSelectionJournal.digest(it.optString("selectedSkillDigest")) else null)
        }
        val fromIndex = runCatching {
            if (!index.baseFile.exists()&&!File(index.baseFile.path+".bak").exists()) emptyList()
            else JSONArray(readEncrypted(index)).let { arr ->
                (0 until arr.length()).map { arr.optString(it) }
            }
        }.getOrDefault(emptyList())
        val pending=runCatching{journalStarts(payload)}.getOrNull()
        val validIds = messages.mapTo(HashSet()) { it.id }
        val checkpoint=readCheckpoint()
        val recovered=if(checkpoint==null)messages else messages.map{m->if(checkpoint.appliesTo(m))m.copy(text=checkpoint.text)else m}
        SessionSnapshot(recovered, (pending ?: (embedded + fromIndex)).distinct().filter { it in validIds })
    }
    suspend fun save(messages: List<Message>, starts: List<String>? = null) = withContext(Dispatchers.IO) {
        val data = JSONArray().apply {
            messages.forEach { put(JSONObject().put("id", it.id).put("role", it.role)
                .put("text", it.text).put("at", it.at).put("incomplete", it.incomplete)
                .put("provider", it.provider ?: JSONObject.NULL)
                .put("model", it.model ?: JSONObject.NULL)
                .put("researchStatus", it.researchStatus ?: JSONObject.NULL)
                .put("toolsUsed", JSONArray(it.toolsUsed.take(12)))
                .put("evidenceLevel", it.evidenceLevel ?: JSONObject.NULL)
                .put("reviewApplied", it.reviewApplied ?: JSONObject.NULL).put("studioImageId",it.studioImageId ?: JSONObject.NULL)
                .put("routingMode",it.routingMode?:JSONObject.NULL).put("thinkingTarget",it.thinkingTarget?:JSONObject.NULL)
                .put("firstTokenMs",it.firstTokenMs?:JSONObject.NULL).put("durationMs",it.durationMs?:JSONObject.NULL)
                .put("fallbackUsed",it.fallbackUsed?:JSONObject.NULL)
                .put("providerUsage",it.providerUsage?.toJson()?:JSONObject.NULL)
                .put("routingAdmission",it.routingAdmission?:JSONObject.NULL)
                .put("connectorRepository",if(it.role=="assistant")it.connectorRepository?:JSONObject.NULL else JSONObject.NULL)
                .put("connectorWriteReceipts",JSONArray(if(it.role=="assistant")it.connectorWriteReceipts.filter(ConnectorWriteJournal::valid).take(32) else emptyList<String>()))
                .put("selectedSkillIds",JSONArray(if(it.role=="user")it.selectedSkillIds.filter(SkillSelectionJournal::validId).distinct().take(128) else emptyList<String>()))
                .put("selectedSkillDigest",if(it.role=="user")it.selectedSkillDigest?.let(SkillSelectionJournal::digest)?:JSONObject.NULL else JSONObject.NULL)
                .put("intentPreflightMs",it.intentPreflightMs?:JSONObject.NULL).put("gatewayRoutingMs",it.gatewayRoutingMs?:JSONObject.NULL)
                .put("failureClass",it.failureClass?:JSONObject.NULL).put("saraExperience",if(it.role=="user")it.saraExperience?:JSONObject.NULL else JSONObject.NULL)) }
        }
        // Finish any previous committed journal before replacing it.
        if(exists(journal)){
            val pending=if(exists(file))journalStarts(readEncrypted(file))else null
            if(pending!=null)writeEncrypted(index,JSONArray(pending).toString())
            journal.delete()
        }
        val payload=data.toString()
        // Skip an identical commit (for example a persist that follows a turn which changed nothing
        // in the archive). Only a previous successful commit of exactly these bytes can short-circuit,
        // and only while the committed file and a clean journal state are still present.
        val fingerprint=java.security.MessageDigest.getInstance("SHA-256")
            .digest((payload+"\u0000"+(starts?.distinct()?.joinToString(",")?:"-")).toByteArray(Charsets.UTF_8))
            .joinToString(""){"%02x".format(it)}
        if(fingerprint==lastCommitted&&exists(file)&&!exists(journal))return@withContext
        // Preserve the v1 array and write an encrypted, archive-bound intent before
        // the archive. After the archive commit, the journal is authoritative until
        // the separate legacy index is safely committed.
        if(starts==null){writeEncrypted(file,payload)}
        else{
            val allowed=messages.mapTo(HashSet()){it.id}
            val selected=starts.distinct().filter{it in allowed}
            writeEncrypted(journal,SessionIndexJournal.encode(payload,selected))
            writeEncrypted(file,payload)
            // An index write failure after the archive commit is recoverable via
            // the journal. Do not roll back the visible archive or claim it failed.
            runCatching{writeEncrypted(index,JSONArray(selected).toString())}.onSuccess{journal.delete()}
        }
        lastCommitted=fingerprint
        // Only discard the sidecar after the canonical commit succeeds.
        if(exists(streamCheckpoint)){
            val checkpoint=readCheckpoint()
            if(checkpoint==null||messages.none{checkpoint.appliesTo(it)})streamCheckpoint.delete()
        }
    }
}
