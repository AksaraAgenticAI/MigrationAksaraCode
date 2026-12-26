package my.aksara.nativeapp.feature.sara

import android.content.Context
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.AtomicFile
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.RandomAccessFile
import java.lang.ref.SoftReference
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import org.json.JSONObject

/** Who appears, and where. [name] is that of the imported character. */
internal data class SaraChoice(val imported: Boolean = false, val name: String = "", val voice: Boolean = true, val listen: Boolean = true, val music: Boolean = true, val sing: Boolean = true, val revision: Long = 0) {
    fun json(): String = JSONObject().put("imported", imported).put("name", name).put("voice", voice).put("listen", listen).put("music", music).put("sing", sing).put("revision", revision).toString()
    companion object {
        fun of(text: String?): SaraChoice = runCatching { JSONObject(text!!).let { SaraChoice(it.optBoolean("imported"), it.optString("name").take(60), it.optBoolean("voice", true), it.optBoolean("listen", true), it.optBoolean("music", true), it.optBoolean("sing", true), it.optLong("revision")) } }.getOrDefault(SaraChoice())
    }
}

/** A character on this phone: the packaged one, or a file that the person chose. */
internal data class SaraSource(val file: File?, val revision: Long)

/**
 * The body that Aksara's voice has: Sara, or a VRM character of the person's own. She is not another assistant: she keeps
 * no memory, says nothing by herself and reaches no network. The choice is a file, because the wallpaper of the phone
 * runs in a process of its own and has to read it too.
 */
internal object SaraCharacter {
    private const val SETTINGS = "aksara_character.json"
    /** Where the first releases kept every character. */
    private const val MODEL = "aksara_character.vrm"
    private val OLDER = Regex("aksara_character-\\d+\\.vrm")
    var choice by mutableStateOf(SaraChoice()); private set
    private var known = false

    /** The file of a character. Every import has its own, so that a failed one never touches the character in use. */
    fun file(context: Context, of: SaraChoice = choice): File = context.applicationContext.filesDir.let { dir ->
        File(dir, model(of.revision)).takeIf { it.isFile } ?: File(dir, MODEL)
    }
    private fun model(revision: Long) = "aksara_character-$revision.vrm"
    /** What is saved now; also read again by the other process each time its wallpaper is shown. */
    fun read(context: Context): SaraChoice {
        val saved = SaraChoice.of(runCatching { AtomicFile(File(context.applicationContext.filesDir, SETTINGS)).readFully().decodeToString() }.getOrNull())
        return if (saved.imported && !file(context, saved).isFile) saved.copy(imported = false) else saved
    }
    fun load(context: Context): SaraCharacter { if (!known) { known = true; choice = read(context) }; return this }
    fun source(context: Context, from: SaraChoice = choice) = SaraSource(file(context, from).takeIf { from.imported }, if (from.imported) from.revision else 0)
    /** Shown only once it is on disk. False leaves the choice as it was. */
    fun save(context: Context, next: SaraChoice): Boolean {
        val saved = store(File(context.applicationContext.filesDir, SETTINGS), next)
        if (saved) { choice = next; known = true }
        return saved
    }
    private fun store(file: File, next: SaraChoice): Boolean {
        val atomic = AtomicFile(file); val out = try { atomic.startWrite() } catch (_: IOException) { return false }
        return try { out.write(next.json().toByteArray()); atomic.finishWrite(out); true } catch (_: IOException) { atomic.failWrite(out); false }
    }

    /**
     * Copies a VRM file into the app after reading all of it. Null on success, or why it cannot be a character.
     * The new character is chosen in one step, by the settings that name its file; until then the old one stays complete.
     */
    suspend fun import(context: Context, uri: Uri): VrmRefused? {
        val app = context.applicationContext
        val dir = app.filesDir
        return withContext(Dispatchers.IO) {
            val arriving = File(dir, "aksara_character.new")
            var made: File? = null
            try {
                (app.contentResolver.openInputStream(uri) ?: throw VrmRefused("The file could not be opened.", "Fail itu tidak dapat dibuka.")).use { input ->
                    FileOutputStream(arriving).use { out ->
                        val part = ByteArray(1 shl 16); var all = 0L
                        while (true) { val n = input.read(part); if (n < 0) break; all += n; if (all > VrmModel.MAX_BYTES) throw VrmRefused("This character is larger than 128 MB.", "Watak ini lebih besar daripada 128 MB."); out.write(part, 0, n) }
                        out.fd.sync()
                    }
                }
                val model = VrmModel.read(mapped(arriving), decodedLimit())
                model.materials.map { it.baseMap }.filter { it >= 0 }.distinct().forEach { t ->
                    val image = model.image(model.textures.getOrElse(t) { -1 }) ?: throw VrmRefused("A picture of this character is missing.", "Satu gambar watak ini tiada.")
                    val size = BitmapFactory.Options().apply { inJustDecodeBounds = true }; BitmapFactory.decodeByteArray(image, 0, image.size, size)
                    if (size.outWidth !in 1..8192 || size.outHeight !in 1..8192) throw VrmRefused("A picture of this character cannot be read.", "Satu gambar watak ini tidak dapat dibaca.")
                }
                val next = withContext(Dispatchers.Main) { load(app).choice }.let { it.copy(imported = true, name = model.title.ifBlank { "VRM" }, revision = it.revision + 1) }
                val file = File(dir, model(next.revision)).also { made = it }
                if (!arriving.renameTo(file)) throw IOException("The character was not saved")
                if (!withContext(NonCancellable + Dispatchers.Main) { save(app, next).also { if (it) made = null } }) throw IOException("The choice was not saved")
                dir.listFiles { f -> f.name != file.name && (f.name == MODEL || OLDER.matches(f.name)) }?.forEach { it.delete() }
                null
            } catch (e: VrmRefused) { e } catch (e: OutOfMemoryError) { VrmRefused("This character is too large for this phone.", "Watak ini terlalu besar untuk telefon ini.") }
            catch (e: IOException) { VrmRefused("The file could not be saved.", "Fail itu tidak dapat disimpan.") } catch (e: SecurityException) { VrmRefused("The file could not be opened.", "Fail itu tidak dapat dibuka.") }
            finally { arriving.delete(); made?.delete() }
        }
    }
    /** Read from the disk as it is needed, so that a large file does not have to fit in memory beside what it describes. */
    private fun mapped(file: File): ByteBuffer = RandomAccessFile(file, "r").use { it.channel.map(FileChannel.MapMode.READ_ONLY, 0, it.length()) }
    /** Half of what Android allows this app, and never more than any phone should spend on one character. */
    private fun decodedLimit() = minOf(256L shl 20, Runtime.getRuntime().maxMemory() / 2)

    private var kept: Pair<SaraSource, SoftReference<VrmModel>>? = null
    /** Reads the character once for every place that shows it; never on the main thread. */
    @Synchronized fun model(context: Context, source: SaraSource): VrmModel {
        kept?.takeIf { it.first == source }?.second?.get()?.let { return it }
        val bytes = source.file?.let(::mapped) ?: ByteBuffer.wrap(context.applicationContext.assets.open("sara/sara.vrm").use { it.readBytes() })
        return VrmModel.read(bytes).also { kept = source to SoftReference(it) }
    }
}
