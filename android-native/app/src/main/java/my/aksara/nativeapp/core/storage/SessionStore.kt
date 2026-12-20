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

data class SessionSnapshot(val messages: List<Message>, val sessionStarts: List<String> = emptyList(), val damagedSessions: Int = 0)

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
    private val archive = SegmentedArchive(File(context.noBackupFilesDir, "sessions-v2"), AesGcmArchiveCipher { key() })
    private val workspaceCheckpoint=AtomicFile(File(context.noBackupFilesDir,"workspace-checkpoint-v1.enc"))
    private val outputDirectory=context.noBackupFilesDir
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
        require(archive.exists()&&message.role=="assistant"&&message.incomplete&&message.id.length in 1..200&&message.text.length in 1..SESSION_MESSAGE_MAX_CHARS)
        val previous=readCheckpoint()
        if(previous==null||previous.id!=message.id||previous.at!=message.at||
            (message.text.length>previous.text.length&&message.text.startsWith(previous.text))) {
            writeEncrypted(streamCheckpoint,StreamingCheckpoint(message.id,message.at,message.text).encode())
        }
    }
    suspend fun load(): List<Message> = loadSnapshot().messages
    suspend fun loadSnapshot(): SessionSnapshot = withContext(Dispatchers.IO) {
        val loaded = archive.load()
        val checkpoint = readCheckpoint()
        val recovered = if (checkpoint == null) loaded.messages else loaded.messages.map { m -> if (checkpoint.appliesTo(m)) m.copy(text = checkpoint.text) else m }
        SessionSnapshot(recovered, loaded.starts, loaded.damagedSessions)
    }
    /** Session list straight from the encrypted manifest; no message is read or decrypted. */
    suspend fun sessionIndex(): List<SessionInfo> = withContext(Dispatchers.IO) { archive.index() }
    /** One session's messages, decrypted on demand. */
    suspend fun loadSession(startId: String): List<Message>? = withContext(Dispatchers.IO) { archive.loadSession(startId) }
    /** Only sessions whose messages changed are rewritten; see [SegmentedArchive]. */
    suspend fun save(messages: List<Message>, starts: List<String>? = null) = withContext(Dispatchers.IO) {
        archive.commit(messages, starts ?: archive.currentStarts())
        // Only discard the sidecar after the canonical commit succeeds.
        if (exists(streamCheckpoint)) {
            val checkpoint = readCheckpoint()
            if (checkpoint == null || messages.none { checkpoint.appliesTo(it) }) streamCheckpoint.delete()
        }
    }
}
