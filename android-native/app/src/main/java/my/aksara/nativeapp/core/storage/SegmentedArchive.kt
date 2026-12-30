package my.aksara.nativeapp.core.storage

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import javax.crypto.Cipher
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Authenticated encryption for one stored blob. The associated data binds a blob to its role
 * and file name, so an encrypted file cannot be swapped for another one. */
internal interface ArchiveCipher {
    fun seal(plain: ByteArray, aad: ByteArray): ByteArray
    fun open(blob: ByteArray, aad: ByteArray): ByteArray
}

internal class AesGcmArchiveCipher(private val key: () -> SecretKey) : ArchiveCipher {
    override fun seal(plain: ByteArray, aad: ByteArray): ByteArray {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, key()); updateAAD(aad) }
        val iv=cipher.iv
        require(iv.size==12)
        val result=ByteArray(1+iv.size+cipher.getOutputSize(plain.size))
        result[0]=FORMAT
        iv.copyInto(result,1)
        val written=cipher.doFinal(plain,0,plain.size,result,1+iv.size)
        check(written==result.size-1-iv.size)
        return result
    }
    override fun open(blob: ByteArray, aad: ByteArray): ByteArray {
        require(blob.size > 29 && blob[0] == FORMAT) { "Session format is not recognised." }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, blob, 1, 12))
        cipher.updateAAD(aad)
        return cipher.doFinal(blob, 13, blob.size - 13)
    }
    private companion object { const val FORMAT: Byte = 2 }
}

/**
 * The conversation archive as one encrypted file per session plus an encrypted manifest.
 *
 * - A save serialises, encrypts and writes only sessions whose messages changed; everything else
 *   is reused untouched. A turn therefore costs O(active session), not O(history).
 * - Segment files are content addressed (`seg-<session>-<digest>.enc`), so a changed session is
 *   written as a NEW file. The manifest rename is the single commit point: a crash before it
 *   leaves the previous manifest and every file it names intact, a crash after it leaves only
 *   unreferenced files, which the next commit or load removes.
 * - Every blob is AES-GCM sealed with its role/file name as associated data, and the manifest
 *   records each segment's plaintext digest.
 * - A damaged segment drops only that session, and its encrypted file is set aside as `damaged-…`
 *   instead of being deleted by the next save. A damaged manifest is rebuilt from the segments.
 * - Only content that fails authentication or parsing is damage. A key store or disk that does not
 *   answer is not: [load] then throws, and [commit] refuses until a load succeeded, because a save
 *   built on an archive nobody could read would delete it.
 * - Deleting a session removes its file, and [erase] also removes set-aside files, so deleted text
 *   does not remain on disk. A file that cannot be removed is emptied; [erase] fails when text is left.
 */
internal class SegmentedArchive(private val directory: File, private val cipher: ArchiveCipher, private val unlink: (File) -> Boolean = File::delete) {
    data class Loaded(val messages: List<Message>, val starts: List<String>, val damagedSessions: Int = 0, val rebuilt: Boolean = false)
    private data class Entry(val start: String, val file: String, val digest: String, val count: Int, val firstAt: Long, val lastAt: Long)
    private class Part(val start: String, val messages: MutableList<Message> = ArrayList())

    private val manifest = File(directory, MANIFEST)
    /** What the disk holds now: the segment's messages and its entry, to skip unchanged sessions. */
    private var committed: Map<String, Pair<List<Message>, Entry>> = emptyMap()
    private var committedManifest: List<Entry>? = null

    /** The last load could not reach the stored sessions, so nothing may replace them. */
    private var unreadable = false

    fun exists(): Boolean = manifest.isFile

    /** Null when [file] is gone or its content is unusable. Every other failure is thrown; see [StoredRead]. */
    private fun <T> undamaged(file: File, read: () -> T): T? = StoredRead.of({ file.exists() }, read).orNull()
    private fun storedManifest(): List<Entry>? = undamaged(manifest) { readManifest() }

    /** Session boundaries as currently committed; used when a caller saves without naming them. */
    @Synchronized fun currentStarts(): List<String> =
        (committedManifest ?: storedManifest().orEmpty())
            .map { it.start }.filter { it.isNotEmpty() }

    @Synchronized fun load(): Loaded {
        unreadable = true
        return read().also { unreadable = false }
    }

    private fun read(): Loaded {
        if (!directory.isDirectory) return Loaded(emptyList(), emptyList())
        val entries = storedManifest()
        if (entries == null) return if (manifest.isFile || segmentFiles().isNotEmpty()) rebuild() else Loaded(emptyList(), emptyList())
        val parts = ArrayList<Pair<Entry, List<Message>>>()
        val damaged = ArrayList<String>()
        for (entry in entries) {
            val messages = undamaged(File(directory, entry.file)) { readSegment(entry) }
            if (messages == null) damaged += entry.file else parts += entry to messages
        }
        damaged.forEach(::setAside)
        remember(parts, entries.takeIf { damaged.isEmpty() })
        removeUnreferenced(entries.mapTo(HashSet()) { it.file })
        return Loaded(parts.flatMap { it.second }, parts.map { it.first.start }.filter { it.isNotEmpty() }, damaged.size)
    }

    @Synchronized fun commit(messages: List<Message>, starts: List<String>) {
        check(!unreadable) { "The stored sessions could not be read, so they are not replaced." }
        directory.mkdirs()
        val boundaries = starts.toHashSet()
        val parts = ArrayList<Part>()
        val used = HashSet<String>()
        for (message in messages) {
            if (message.id in boundaries && used.add(message.id)) parts += Part(message.id)
            else if (parts.isEmpty()) parts += Part("")
            parts.last().messages += message
        }
        val entries = ArrayList<Entry>(parts.size)
        val next = HashMap<String, Pair<List<Message>, Entry>>()
        for (part in parts) {
            val prior = committed[part.start]
            val entry = if (prior != null && prior.first == part.messages && File(directory, prior.second.file).isFile) prior.second
            else writeSegment(part)
            entries += entry
            next[part.start] = part.messages to entry
        }
        if (entries != committedManifest || !manifest.isFile) atomicWrite(manifest, cipher.seal(encodeManifest(entries).toByteArray(Charsets.UTF_8), MANIFEST.toByteArray()))
        committed = next
        committedManifest = entries
        removeUnreferenced(entries.mapTo(HashSet()) { it.file })
    }

    /** The owner erases everything, including sessions that were set aside because they are damaged. */
    @Synchronized fun erase() {
        unreadable = false
        commit(emptyList(), emptyList())
        directory.listFiles()?.filter { it.name.startsWith(DAMAGED) }?.forEach(::discard)
        check(directory.listFiles().orEmpty().all { it.name == MANIFEST || it.length() == 0L }) { "A session file could not be deleted." }
    }

    private fun setAside(name: String) {
        val file = File(directory, name)
        if (file.isFile) Files.move(file.toPath(), File(directory, DAMAGED + name).toPath(), StandardCopyOption.REPLACE_EXISTING)
    }

    private fun remember(parts: List<Pair<Entry, List<Message>>>, entries: List<Entry>?) {
        committed = parts.associate { (entry, messages) -> entry.start to (messages to entry) }
        committedManifest = entries
    }

    private fun writeSegment(part: Part): Entry {
        val rows = JSONArray().also { array -> part.messages.forEach { array.put(MessageCodec.encode(it)) } }
        val plain = JSONObject().put("start", part.start).put("messages", rows).toString().toByteArray(Charsets.UTF_8)
        val digest = sha256(plain)
        val name = "seg-" + sha256(part.start.toByteArray(Charsets.UTF_8)).take(32) + "-" + digest.take(16) + ".enc"
        val target = File(directory, name)
        // A generation that comes back is the newest again; an emptied one has to be written anew.
        if (!target.isFile || target.length() == 0L) atomicWrite(target, cipher.seal(plain, name.toByteArray()))
        else target.setLastModified(System.currentTimeMillis())
        return Entry(part.start, name, digest, part.messages.size, part.messages.first().at, part.messages.last().at)
    }

    private fun readSegment(entry: Entry): List<Message> {
        val plain = cipher.open(File(directory, entry.file).readBytes(), entry.file.toByteArray())
        require(sha256(plain) == entry.digest) { "Segmen sesi rosak." }
        return decodeSegment(plain).also { require(it.second == entry.start) }.first
    }

    private fun decodeSegment(plain: ByteArray): Pair<List<Message>, String> {
        val json = JSONObject(String(plain, Charsets.UTF_8))
        val rows = json.getJSONArray("messages")
        return (0 until rows.length()).map { MessageCodec.decode(rows.getJSONObject(it)) } to json.getString("start")
    }

    private fun readManifest(): List<Entry> {
        val json = JSONObject(String(cipher.open(manifest.readBytes(), MANIFEST.toByteArray()), Charsets.UTF_8))
        require(json.getInt("v") == 2)
        val rows = json.getJSONArray("segments")
        return (0 until rows.length()).map { rows.getJSONObject(it) }.map {
            Entry(it.getString("s"), it.getString("f").also { f -> require(SEGMENT_NAME.matches(f)) }, it.getString("h"),
                it.getInt("n"), it.getLong("a"), it.getLong("z"))
        }
    }

    private fun encodeManifest(entries: List<Entry>): String = JSONObject().put("v", 2).put("segments", JSONArray().also { rows ->
        entries.forEach { rows.put(JSONObject().put("s", it.start).put("f", it.file).put("h", it.digest).put("n", it.count).put("a", it.firstAt).put("z", it.lastAt)) }
    }).toString()

    /** The manifest is unreadable: rebuild the order from the sessions themselves. For a session
     * present in several generations the one written last wins: an older one can be longer because the
     * owner has shortened the conversation since. */
    private fun rebuild(): Loaded {
        val best = HashMap<String, Pair<Entry, List<Message>>>()
        val damaged = ArrayList<String>()
        for (file in segmentFiles()) {
            val decoded = undamaged(file) {
                val plain = cipher.open(file.readBytes(), file.name.toByteArray())
                decodeSegment(plain).let { (messages, start) -> Entry(start, file.name, sha256(plain), messages.size, messages.first().at, messages.last().at) to messages }
            }
            if (decoded == null) { damaged += file.name; continue }
            val current = best[decoded.first.start]
            if (current == null || compareValuesBy(decoded.first, current.first, { File(directory, it.file).lastModified() }, { it.lastAt }, { it.count }) > 0) best[decoded.first.start] = decoded
        }
        val ordered = best.values.sortedWith(compareBy({ it.first.firstAt }, { it.first.start }))
        damaged.forEach(::setAside)
        remember(ordered, null)
        return Loaded(ordered.flatMap { it.second }, ordered.map { it.first.start }.filter { it.isNotEmpty() }, damaged.size, rebuilt = true)
    }

    private fun segmentFiles(): List<File> = directory.listFiles { f -> SEGMENT_NAME.matches(f.name) }.orEmpty().toList()

    private fun removeUnreferenced(keep: Set<String>) {
        directory.listFiles()?.forEach { if (it.name != MANIFEST && it.name !in keep && !it.name.startsWith(DAMAGED)) discard(it) }
    }

    /** Text that was deleted must not come back, also when the file system keeps the name. */
    private fun discard(file: File) {
        if (!unlink(file) && file.isFile) runCatching { FileOutputStream(file).use { } }
    }

    private fun atomicWrite(target: File, bytes: ByteArray) {
        val temporary = File(target.parentFile, target.name + ".tmp")
        FileOutputStream(temporary).use { it.write(bytes); it.fd.sync() }
        Files.move(temporary.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
    }

    private fun sha256(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).hex()

    private companion object {
        const val MANIFEST = "manifest-v2.enc"
        const val DAMAGED = "damaged-"
        val SEGMENT_NAME = Regex("seg-[a-f0-9]{32}-[a-f0-9]{16}\\.enc")
    }
}
