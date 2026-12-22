package my.aksara.nativeapp.core.linux

import org.cortex.terminal.runtime.AptConfigurator
import org.cortex.terminal.runtime.DevPackages
import org.cortex.terminal.runtime.DpkgStatus
import org.cortex.terminal.runtime.FileInstaller
import java.io.File
import java.nio.file.Files

/**
 * Completes the dpkg record of the one package the Cortex runtime registers itself.
 *
 * On its first start (after the rootfs is extracted, so never visible while the workstation is built) the upstream
 * runtime adds a `coreutils-from-uutils` stand-in to dpkg's status file with an empty file list, but no `md5sums`
 * control file. `dpkg --audit` rightly reports that record as incomplete.
 *
 * The stand-in owns no files, so its complete manifest is an empty one: exactly what dpkg writes itself when it
 * unpacks a package without files. Nothing is written for any other package, for a stand-in that owns files, or over
 * an existing manifest, so a real database fault stays visible to `dpkg --audit`.
 */
internal object CortexPackageDatabase {
    enum class Result { COMPLETE, REGISTERED, NOT_APPLICABLE, BUSY }

    private const val PACKAGE = "coreutils-from-uutils"
    private val version = field(AptConfigurator.UUTILS_STAND_IN, "Version")

    /** Idempotent; heals a new and an existing installation alike. Leaves the database alone while apt or dpkg runs. */
    fun completeStandIn(root: File): Result {
        val status = File(root, "var/lib/dpkg/status")
        val info = File(root, "var/lib/dpkg/info")
        val manifest = File(info, "$PACKAGE.md5sums")
        if (!status.isFile || !info.isDirectory) return Result.NOT_APPLICABLE
        if (Files.exists(manifest.toPath(), java.nio.file.LinkOption.NOFOLLOW_LINKS)) return Result.COMPLETE
        val locks = DpkgStatus.tryLock(root) ?: return Result.BUSY
        return locks.use {
            synchronized(DpkgStatus.lock) {
                if (!ownsNoFiles(status.readText(), File(info, "$PACKAGE.list"))) Result.NOT_APPLICABLE
                else { FileInstaller.install(manifest, "", 420); Result.REGISTERED }
            }
        }
    }

    /** The installed record is the Cortex stand-in itself, and its file list names nothing but the root directory. */
    private fun ownsNoFiles(status: String, list: File): Boolean {
        if (!DevPackages.isInstalled(status, PACKAGE)) return false
        val stanza = status.split(Regex("\\n\\n+")).firstOrNull { field(it, "Package") == PACKAGE } ?: return false
        return version != null && field(stanza, "Version") == version &&
            list.isFile && list.readLines().all { it.isBlank() || it == "/." }
    }

    private fun field(stanza: String, name: String): String? =
        stanza.lineSequence().firstOrNull { it.startsWith("$name:") }?.substringAfter(':')?.trim()
}
