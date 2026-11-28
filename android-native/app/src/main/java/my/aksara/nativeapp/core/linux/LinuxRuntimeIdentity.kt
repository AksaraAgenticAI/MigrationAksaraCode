package my.aksara.nativeapp.core.linux

import java.io.File
import java.nio.file.Files
import java.nio.file.LinkOption

/** Read actual guest data, never infer distro from the APK or model memory. */
internal object LinuxRuntimeIdentity {
    data class Identity(val id: String, val version: String, val name: String, val packageManager: String) {
        val label: String get() = listOf(name, version).filter { it.isNotBlank() }.joinToString(" ")
    }

    private fun safeGuestFile(root: File, relative: String, max: Long): File? = runCatching {
        val base = root.canonicalFile
        val f = File(base, relative)
        if (!Files.isRegularFile(f.toPath(), LinkOption.NOFOLLOW_LINKS) ||
            !f.canonicalFile.toPath().startsWith(base.toPath()) || f.length() > max) null else f
    }.getOrNull()

    fun detect(root: File): Identity? {
        val f = safeGuestFile(root, "etc/os-release", 65536)
            ?: safeGuestFile(root, "usr/lib/os-release", 65536) ?: return null
        val fields = f.useLines { lines -> lines.filter { !it.startsWith("#") && '=' in it }
            .associate { it.substringBefore('=').trim() to it.substringAfter('=').trim().removeSurrounding("\"").removeSurrounding("'") } }
        val id = fields["ID"]?.lowercase()?.takeIf { it.matches(Regex("[a-z0-9_-]{1,32}")) } ?: return null
        val version = fields["VERSION_ID"].orEmpty().filterNot { it.isISOControl() }.take(80)
        val name = fields["NAME"].orEmpty().filterNot { it.isISOControl() }.take(80).ifBlank { id }
        val manager = when (id) {
            "kali", "debian", "ubuntu" -> "APT/DPKG"
            "alpine" -> "APK"
            else -> "unknown"
        }
        return Identity(id, version, name, manager)
    }

    fun packages(root: File, identity: Identity): Map<String, String>? {
        return when (identity.packageManager) {
            "APT/DPKG" -> safeGuestFile(root, "var/lib/dpkg/status", 32L * 1024 * 1024)
                ?.useLines { parseDpkg(it) }
            "APK" -> safeGuestFile(root, "lib/apk/db/installed", 32L * 1024 * 1024)
                ?.useLines { lines ->
                    val result = mutableMapOf<String,String>()
                    var name = ""
                    lines.forEach { line -> when {
                        line.startsWith("P:") -> name = line.substring(2)
                        line.startsWith("V:") && name.isNotBlank() -> result[name] = line.substring(2)
                        line.isBlank() -> name = ""
                    } }
                    result
                }
            else -> null
        }
    }

    internal fun parseDpkg(lines: Sequence<String>): Map<String, String> {
        val result = linkedMapOf<String, String>()
        var name = ""
        var version = ""
        var status = ""
        fun flush() {
            if (name.isNotBlank() && version.isNotBlank() && status == "install ok installed") result[name] = version
            name = ""; version = ""; status = ""
        }
        lines.forEach { line ->
            when {
                line.isBlank() -> flush()
                line.startsWith("Package: ") -> name = line.substringAfter(": ").trim()
                line.startsWith("Version: ") -> version = line.substringAfter(": ").trim()
                line.startsWith("Status: ") -> status = line.substringAfter(": ").trim()
            }
        }
        flush()
        return result
    }
}
