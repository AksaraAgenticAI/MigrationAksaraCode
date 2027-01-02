package my.aksara.nativeapp.core.storage

import android.os.Process
import android.os.SystemClock
import java.io.File
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path

/**
 * Plain working copies of what somebody attached, recorded or restored. Whoever makes one also deletes it, but a
 * process that Android ends in between cannot, and the cache would keep the copy until the phone is short of space.
 */
internal object LeftoverFiles {
    private val WORKING = Regex("(?:voice-note-.+\\.m4a|aksara-document-.+\\.pdf|native-ocr-.+\\.pdf|agent-(?:out|err)-.+\\.txt|native-probe-.+\\.txt|restore-.+\\.aksara)")
    private const val CAMERA = "camera"
    private const val DAY = 24 * 60 * 60 * 1000L

    fun processStart(): Long = System.currentTimeMillis() - (SystemClock.elapsedRealtime() - Process.getStartElapsedRealtime())

    /** Working copies from before this process. A camera photo may still be on its way back from the camera app. */
    fun clear(cache: File, started: Long) {
        working(cache).filter { it.lastModified() < started }.forEach { it.delete() }
        photos(cache).filter { it.lastModified() < started - DAY }.forEach { it.delete() }
    }

    /** All of them, for somebody who deletes their data. */
    fun erase(cache: File) = (working(cache) + photos(cache)).forEach { check(it.delete() || !it.exists()) { "A temporary file remains" } }

    /** What tasks made inside a chat: only the cards in its messages lead to these files, so they end with the messages. */
    fun eraseMadeInChat(files: File, private: File) {
        listOf("autonomous-artifacts", "autonomous-journal", "autonomous-projects").forEach { remove(File(files, it).toPath()) }
        private.listFiles().orEmpty().filter { it.name.startsWith("research-checkpoint-") || it.name.startsWith("research-project-") }.forEach { remove(it.toPath()) }
    }

    /** A link is removed as a link. What it points to belongs to somebody else. */
    private fun remove(path: Path) {
        if (!Files.exists(path, LinkOption.NOFOLLOW_LINKS)) return
        Files.walk(path).use { all -> all.sorted(Comparator.reverseOrder()).forEach(Files::delete) }
    }

    private fun working(cache: File) = cache.listFiles().orEmpty().filter { it.isFile && WORKING.matches(it.name) }
    private fun photos(cache: File) = File(cache, CAMERA).listFiles().orEmpty().filter { it.isFile }
}
