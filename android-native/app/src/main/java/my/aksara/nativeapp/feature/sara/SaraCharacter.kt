package my.aksara.nativeapp.feature.sara

import android.content.Context
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.AtomicFile
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.io.ByteArrayOutputStream
import java.io.File
import java.lang.ref.SoftReference
import kotlinx.coroutines.Dispatchers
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
    private const val MODEL = "aksara_character.vrm"
    var choice by mutableStateOf(SaraChoice()); private set
    private var known = false

    fun file(context: Context) = File(context.applicationContext.filesDir, MODEL)
    /** What is saved now; also read again by the other process each time its wallpaper is shown. */
    fun read(context: Context): SaraChoice {
        val saved = SaraChoice.of(runCatching { AtomicFile(File(context.applicationContext.filesDir, SETTINGS)).readFully().decodeToString() }.getOrNull())
        return if (saved.imported && !file(context).isFile) saved.copy(imported = false) else saved
    }
    fun load(context: Context): SaraCharacter { if (!known) { known = true; choice = read(context) }; return this }
    fun source(context: Context, from: SaraChoice = choice) = SaraSource(file(context).takeIf { from.imported }, if (from.imported) from.revision else 0)
    fun save(context: Context, next: SaraChoice) {
        choice = next; known = true
        val atomic = AtomicFile(File(context.applicationContext.filesDir, SETTINGS)); val out = runCatching { atomic.startWrite() }.getOrNull() ?: return
        try { out.write(next.json().toByteArray()); atomic.finishWrite(out) } catch (e: Exception) { atomic.failWrite(out) }
    }

    /** Copies a VRM file into the app after reading all of it. Null on success, or why it cannot be a character. */
    suspend fun import(context: Context, uri: Uri): VrmRefused? {
        val app = context.applicationContext
        return withContext(Dispatchers.IO) {
            try {
                val bytes = app.contentResolver.openInputStream(uri)?.use { input ->
                    val all = ByteArrayOutputStream(); val part = ByteArray(1 shl 16)
                    while (true) { val n = input.read(part); if (n < 0) break; all.write(part, 0, n); if (all.size() > VrmModel.MAX_BYTES) throw VrmRefused("This character is larger than 128 MB.", "Watak ini melebihi 128 MB.") }
                    all.toByteArray()
                } ?: throw VrmRefused("The file could not be opened.", "Fail itu tidak dapat dibuka.")
                val model = VrmModel.read(bytes)
                model.materials.map { it.baseMap }.filter { it >= 0 }.distinct().forEach { t ->
                    val image = model.image(model.textures.getOrElse(t) { -1 }) ?: throw VrmRefused("A picture of this character is missing.", "Satu gambar watak ini tiada.")
                    val size = BitmapFactory.Options().apply { inJustDecodeBounds = true }; BitmapFactory.decodeByteArray(image, 0, image.size, size)
                    if (size.outWidth !in 1..8192 || size.outHeight !in 1..8192) throw VrmRefused("A picture of this character cannot be read.", "Satu gambar watak ini tidak dapat dibaca.")
                }
                val atomic = AtomicFile(file(app)); val out = atomic.startWrite()
                try { out.write(bytes); atomic.finishWrite(out) } catch (e: Exception) { atomic.failWrite(out); throw e }
                withContext(Dispatchers.Main) { save(app, choice.copy(imported = true, name = model.title.ifBlank { "VRM" }, revision = choice.revision + 1)) }
                null
            } catch (e: VrmRefused) { e } catch (e: OutOfMemoryError) { VrmRefused("This character is too large for this phone.", "Watak ini terlalu besar untuk telefon ini.") }
            catch (e: java.io.IOException) { VrmRefused("The file could not be saved.", "Fail itu tidak dapat disimpan.") } catch (e: SecurityException) { VrmRefused("The file could not be opened.", "Fail itu tidak dapat dibuka.") }
        }
    }

    private var kept: Pair<SaraSource, SoftReference<VrmModel>>? = null
    /** Reads the character once for every place that shows it; never on the main thread. */
    @Synchronized fun model(context: Context, source: SaraSource): VrmModel {
        kept?.takeIf { it.first == source }?.second?.get()?.let { return it }
        val bytes = source.file?.readBytes() ?: context.applicationContext.assets.open("sara/sara.vrm").use { it.readBytes() }
        return VrmModel.read(bytes).also { kept = source to SoftReference(it) }
    }
}
