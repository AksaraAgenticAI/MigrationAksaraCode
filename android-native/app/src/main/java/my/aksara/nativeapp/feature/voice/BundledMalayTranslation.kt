package my.aksara.nativeapp.feature.voice

import android.content.Context
import android.os.Build
import android.os.Process
import com.duckduckgo.translatekit.ModelSpec
import com.duckduckgo.translatekit.TranslateKit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest

/** APK-owned model assets; no network or model-download operation in this path. */
internal object BundledMalayTranslation {
    private const val ROOT = "translation-malay-v1"
    private val preparation = Mutex()
    private var prepared: File? = null
    private val names = listOf("ms-en", "en-ms").flatMap { pair ->
        val key = pair.replace("-", "")
        listOf("model.$key.intgemm.alphas.bin", "lex.50.50.$key.s2t.bin", "vocab.$key.spm").map { "$pair/$it" }
    }

    fun isPackaged(context: Context): Boolean =
        Process.is64Bit() && Build.SUPPORTED_64_BIT_ABIS.any { it == "arm64-v8a" || it == "x86_64" } &&
            runCatching {
                context.assets.list(ROOT).orEmpty().contains("manifest.tsv") &&
                    names.all { path -> context.assets.list("$ROOT/${path.substringBefore('/')}").orEmpty().contains(path.substringAfter('/')) }
            }.getOrDefault(false)

    private data class Entry(val path: String, val bytes: Long, val sha: String)

    private fun digest(file: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        file.inputStream().buffered().use { input ->
            val buffer = ByteArray(65536)
            while (true) {
                val n = input.read(buffer)
                if (n < 0) break
                md.update(buffer, 0, n)
            }
        }
        return md.digest().joinToString("") { "%02x".format(it.toInt() and 255) }
    }

    suspend fun prepare(context: Context): File = preparation.withLock {
        prepared?.let { return@withLock it }
        withContext(Dispatchers.IO) {
            check(isPackaged(context)) { "Built-in Malay model unavailable on this device" }
            val entries = context.assets.open("$ROOT/manifest.tsv").bufferedReader().useLines { lines ->
                lines.filter { it.isNotBlank() }.map { line ->
                    val fields = line.split('\t')
                    check(fields.size == 3)
                    Entry(fields[0], fields[1].toLong(), fields[2])
                }.toList()
            }
            check(entries.size == names.size && entries.map { it.path }.toSet() == names.toSet())
            val root = File(context.noBackupFilesDir, ROOT)
            for (entry in entries) {
                val dest = File(root, entry.path)
                fun valid(file: File) = file.isFile && file.length() == entry.bytes && digest(file) == entry.sha
                if (!valid(dest)) {
                    check(dest.parentFile!!.isDirectory || dest.parentFile!!.mkdirs())
                    val tmp = File.createTempFile("model-", ".partial", dest.parentFile)
                    try {
                        context.assets.open("$ROOT/${entry.path}").use { input ->
                            tmp.outputStream().use { output -> input.copyTo(output) }
                        }
                        check(valid(tmp)) { "Built-in Malay model checksum mismatch" }
                        Files.move(tmp.toPath(), dest.toPath(), StandardCopyOption.REPLACE_EXISTING)
                    } finally { tmp.delete() }
                }
            }
            try { TranslateKit.init(context.applicationContext) }
            catch (e: LinkageError) { throw IllegalStateException("Bergamot runtime unavailable", e) }
            check(TranslateKit.isInitialized()) { "Bergamot runtime unavailable" }
            root
        }.also { prepared = it }
    }

    suspend fun translate(context: Context, text: String, source: String, target: String): String {
        require(setOf(source, target) == setOf("ms", "en"))
        val root = prepare(context)
        return withContext(Dispatchers.IO) {
            val dir = File(root, "$source-$target")
            val key = "$source$target"
            try {
                val model = TranslateKit.loadModel(ModelSpec(
                    sourceLang = source, targetLang = target,
                    modelPath = File(dir, "model.$key.intgemm.alphas.bin").absolutePath,
                    vocabPaths = listOf(File(dir, "vocab.$key.spm").absolutePath),
                    shortlistPath = File(dir, "lex.50.50.$key.s2t.bin").absolutePath
                ))
                try { model.translate(text, false).text.also { check(it.isNotBlank()) } }
                finally { model.close() }
            } catch (e: LinkageError) { throw IllegalStateException("Bergamot runtime unavailable", e) }
        }
    }
}
