package my.aksara.nativeapp.core.linux

import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/**
 * Publishes a fully written file under its final name exactly once.
 *
 * A hard link would refuse an existing name by itself, but Android's SELinux policy gives apps no `link` permission on
 * their own files, so it always fails there. The app is the only writer of these names: one lock keeps two of its
 * threads apart, and the rename shows a reader either nothing or the whole file.
 */
internal object LinuxPublishOnce {
    /** False, with [target] unchanged, when that name is already taken. Both files are in the same directory. */
    @Synchronized fun publish(temp: File, target: File): Boolean {
        require(temp.parentFile == target.parentFile)
        if (Files.exists(target.toPath(), java.nio.file.LinkOption.NOFOLLOW_LINKS)) return false
        Files.move(temp.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE)
        return true
    }
}

/** Safe names for files a user brings into the Linux workspace. */
internal object LinuxFileNames {
    fun safeName(displayName: String?): String {
        val leaf = displayName.orEmpty().replace('\\', '/').substringAfterLast('/')
        val clean = leaf.map { char ->
            when {
                char.isLetterOrDigit() || char in "._-() " -> char
                else -> '_'
            }
        }.joinToString("").trim(' ', '.').take(96).trimEnd(' ', '.')
        return clean.ifEmpty { "imported-file" }
    }

    fun numbered(name: String, index: Int): String {
        require(index >= 0)
        if (index == 0) return name
        val dot = name.lastIndexOf('.')
        val base = if (dot > 0) name.substring(0, dot) else name
        val extension = if (dot > 0) name.substring(dot) else ""
        return base.take(80) + "-" + index + extension
    }
}
