package my.aksara.nativeapp.core.linux

import java.io.File
import java.nio.file.Files
import java.nio.file.LinkOption

/**
 * The Terminal shell's actual working directory, resolved for agent execution.
 *
 * The kernel is the authority: `/proc/<shell>/cwd` names the directory the live shell is really in, so a
 * directory renamed after `cd` resolves to its new name and a deleted one is reported as deleted. The shell's own
 * `cwd:` report (its guest `$PWD`) is used only when `/proc` cannot answer. Guest paths are resolved inside the
 * Ubuntu root, following guest symlinks with the root as `/`, so a link can never lead execution outside it.
 * A directory that cannot be used is reported with its reason; callers never substitute another directory.
 */
internal object CortexWorkingDirectory {
    enum class Reason { UNKNOWN, DELETED, MISSING, OUTSIDE_ROOT, NOT_DIRECTORY, NOT_ACCESSIBLE }

    sealed interface Result {
        /** [host] is the canonical Android path for process execution; [guest] is the path the user sees. */
        data class Ready(val host: File, val guest: String) : Result
        data class Unavailable(val guest: String?, val reason: Reason) : Result
    }

    private const val DELETED = " (deleted)"
    private const val MAX_LINKS = 40

    /**
     * [root] is the Ubuntu root; [aliases] are other names of the same directory (Android exposes app data as
     * both /data/user/0 and /data/data), so a kernel path under either is recognised.
     */
    fun resolve(proc: File, shellPid: Int?, root: File, reportedGuest: String?, aliases: List<File> = emptyList()): Result =
        shellPid?.takeIf { it > 0 }?.let { fromKernel(proc, it, root, aliases) }
            ?: reportedGuest?.let { fromGuest(root, it, aliases) }
            ?: Result.Unavailable(null, Reason.UNKNOWN)

    private fun prefixes(root: File, aliases: List<File>): List<String> =
        (listOf(root.canonicalFile) + aliases).flatMap { listOf(it.absolutePath, runCatching { it.canonicalPath }.getOrDefault(it.absolutePath)) }
            .map { it.trimEnd('/') }.filter { it.isNotEmpty() }.distinct().sortedByDescending { it.length }

    /** The guest path of a host path under the root (any alias), or null when it lies outside. */
    fun guestOf(prefixes: List<String>, host: String): String? {
        val prefix = prefixes.firstOrNull { host == it || host.startsWith("$it/") } ?: return null
        return "/" + host.removePrefix(prefix).trimStart('/')
    }

    /** Null when the kernel link cannot be read (process gone, /proc restricted): fall back to the report. */
    fun fromKernel(proc: File, pid: Int, root: File, aliases: List<File> = emptyList()): Result? {
        val link = runCatching { Files.readSymbolicLink(File(proc, "$pid/cwd").toPath()).toString() }.getOrNull() ?: return null
        val known = prefixes(root, aliases)
        if (link.endsWith(DELETED)) return Result.Unavailable(guestOf(known, link.removeSuffix(DELETED)), Reason.DELETED)
        val guest = guestOf(known, link) ?: return Result.Unavailable(null, Reason.OUTSIDE_ROOT)
        // Execution uses the canonical root plus the guest path, never the alias spelling.
        return fromGuest(root, guest, aliases)
    }

    /** Like [fromGuest] for a path the shell may name either way: from `/` or under the root's Android path. */
    fun fromPath(root: File, path: String, aliases: List<File> = emptyList()): Result =
        fromGuest(root, guestOf(prefixes(root, aliases), path) ?: path, aliases)

    /** Resolve a guest absolute path inside [root]; guest symlinks are followed with [root] as `/`. */
    fun fromGuest(root: File, guest: String, aliases: List<File> = emptyList()): Result {
        if (!guest.startsWith("/") || guest.contains('\u0000')) return Result.Unavailable(guest, Reason.UNKNOWN)
        val base = root.canonicalFile
        val pending = ArrayDeque(guest.split('/').filter { it.isNotEmpty() && it != "." })
        val resolved = ArrayList<String>()
        var links = 0
        while (pending.isNotEmpty()) {
            val part = pending.removeFirst()
            if (part == "..") { resolved.removeLastOrNull(); continue }
            val candidate = File(base, (resolved + part).joinToString("/"))
            val path = candidate.toPath()
            if (Files.isSymbolicLink(path)) {
                if (++links > MAX_LINKS) return Result.Unavailable(guest, Reason.NOT_ACCESSIBLE)
                val target = runCatching { Files.readSymbolicLink(path).toString() }.getOrNull()
                    ?: return Result.Unavailable(guest, Reason.NOT_ACCESSIBLE)
                // A link rewritten to the host root (absolute-symlink repair) is still a guest path.
                val guestTarget = guestOf(prefixes(root, aliases), target) ?: target
                if (guestTarget.startsWith("/")) resolved.clear()
                guestTarget.split('/').filter { it.isNotEmpty() && it != "." }.asReversed().forEach { pending.addFirst(it) }
                continue
            }
            if (!Files.exists(path, LinkOption.NOFOLLOW_LINKS)) return Result.Unavailable(guest, Reason.MISSING)
            resolved += part
        }
        val host = File(base, resolved.joinToString("/"))
        // No symlink remains in the walked path; the canonical form must still be inside the root.
        val canonical = runCatching { host.canonicalFile }.getOrNull() ?: return Result.Unavailable(guest, Reason.NOT_ACCESSIBLE)
        val inside = guestOf(prefixes(root, aliases), canonical.path) ?: return Result.Unavailable(guest, Reason.OUTSIDE_ROOT)
        return usable(canonical, inside)
    }

    /** Re-validate a directory resolved earlier, immediately before execution. */
    fun recheck(host: File, root: File, aliases: List<File> = emptyList()): Result {
        val guest = guestOf(prefixes(root, aliases), host.absolutePath) ?: return Result.Unavailable(null, Reason.OUTSIDE_ROOT)
        return fromGuest(root, guest, aliases)
    }

    private fun usable(host: File, guest: String): Result = when {
        !host.exists() -> Result.Unavailable(guest, Reason.MISSING)
        !host.isDirectory -> Result.Unavailable(guest, Reason.NOT_DIRECTORY)
        !host.canRead() || !host.canExecute() -> Result.Unavailable(guest, Reason.NOT_ACCESSIBLE)
        else -> Result.Ready(host, guest)
    }

    /** One line for the composer; the path shown is always the guest path. */
    fun explain(result: Result.Unavailable, english: Boolean): String {
        val path = result.guest ?: if (english) "the Terminal directory" else "direktori Terminal"
        return when (result.reason) {
            Reason.DELETED -> if (english) "$path was deleted. cd to an existing directory first; no task was started." else "$path telah dipadam. cd ke direktori yang wujud dahulu; tiada tugasan dimulakan."
            Reason.MISSING -> if (english) "$path no longer exists. No task was started." else "$path tidak wujud lagi. Tiada tugasan dimulakan."
            Reason.OUTSIDE_ROOT -> if (english) "The Terminal is outside the Ubuntu filesystem. cd into Ubuntu first; no task was started." else "Terminal berada di luar sistem fail Ubuntu. cd ke dalam Ubuntu dahulu; tiada tugasan dimulakan."
            Reason.NOT_DIRECTORY -> if (english) "$path is not a directory. No task was started." else "$path bukan direktori. Tiada tugasan dimulakan."
            Reason.NOT_ACCESSIBLE -> if (english) "$path is not accessible. No task was started." else "$path tidak boleh diakses. Tiada tugasan dimulakan."
            Reason.UNKNOWN -> if (english) "The Terminal directory could not be determined. Press Enter in the Terminal, then retry." else "Direktori Terminal tidak dapat ditentukan. Tekan Enter di Terminal, kemudian cuba semula."
        }
    }
}
