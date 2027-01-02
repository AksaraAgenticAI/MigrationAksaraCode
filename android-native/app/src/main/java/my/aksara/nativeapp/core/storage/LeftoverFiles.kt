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

    // Only app-private output names derived from canonical message IDs. Never interpret a path in chat text.
    private val taskId = Regex("[a-f0-9]{8}-(?:[a-f0-9]{4}-){3}[a-f0-9]{12}")
    fun eraseSession(files: File, private: File, removed: Set<String>, retained: Set<String>) {
        val owners = (removed - retained).filter(taskId::matches).toSet()
        if (owners.isEmpty()) return
        val projects = File(files, "autonomous-projects")
        val artifacts = File(files, "autonomous-artifacts")
        val journal = File(files, "autonomous-journal")
        for (root in listOf(projects, artifacts, journal, private)) check(!Files.isSymbolicLink(root.toPath()))
        // Project steps have their own IDs. A receipt in another project protects a shared result.
        val protected = retained.toMutableSet()
        val steps = mutableSetOf<String>()
        if (projects.exists()) for (folder in checkNotNull(projects.listFiles())) {
            if (!taskId.matches(folder.name) || Files.isSymbolicLink(folder.toPath()) || !folder.isDirectory) continue
            for (name in listOf("project.json", "project.json.bak", "project.json.new")) {
                val manifest = File(folder, name)
                check(!Files.isSymbolicLink(manifest.toPath()))
                if (!manifest.isFile) continue
                check(manifest.length() <= 8L * 1024 * 1024)
                val body = manifest.readText()
                if (folder.name !in owners) {
                    taskId.findAll(body).forEach { protected.add(it.value) }
                } else {
                    val receipts = org.json.JSONObject(body).optJSONObject("receipts") ?: continue
                    for (key in receipts.keys()) {
                        val id = receipts.optJSONObject(key)?.optString("artifactId") ?: continue
                        if (taskId.matches(id)) steps.add(id)
                    }
                }
            }
        }
        // A retained reference to a project protects its children too.
        val exclusive = owners - protected
        val outputs = if (exclusive == owners) (exclusive + steps) - protected else exclusive
        for (id in outputs) {
            remove(File(artifacts, id).toPath())
            for (kind in listOf("json","stage","sections")) for (suffix in listOf("",".bak",".new"))
                remove(File(journal, "$id.$kind$suffix").toPath())
        }
        for (id in exclusive) remove(File(projects, id).toPath())
        val checkpoint = Regex("research-project-($taskId)-[a-z][a-z0-9_-]{0,31}[.]enc(?:[.](?:bak|new))?")
        for (entry in private.listFiles().orEmpty()) {
            val owner = checkpoint.matchEntire(entry.name)?.groupValues?.get(1) ?: continue
            if (owner in exclusive) remove(entry.toPath())
        }
    }

    /** A link is removed as a link. What it points to belongs to somebody else. */
    private fun remove(path: Path) {
        if (!Files.exists(path, LinkOption.NOFOLLOW_LINKS)) return
        Files.walk(path).use { all -> all.sorted(Comparator.reverseOrder()).forEach(Files::delete) }
    }

    private fun working(cache: File) = cache.listFiles().orEmpty().filter { it.isFile && WORKING.matches(it.name) }
    private fun photos(cache: File) = File(cache, CAMERA).listFiles().orEmpty().filter { it.isFile }
}
