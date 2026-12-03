package my.aksara.nativeapp.core.linux

import android.content.Context
import android.os.Build
import android.util.Log
import android.system.Os
import android.system.ErrnoException
import android.system.OsConstants
import com.termux.terminal.TerminalSession
import com.termux.terminal.TerminalSessionClient
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.util.zip.GZIPInputStream

/**
 * Kali ARM64 userland installed inside Aksara's private directory.
 * PRoot provides path translation, not Android root privileges.
 *
 * The payload is built from the official Kali ARM64 image and pinned by CI
 * with a SHA-256 validation step. Android target SDK 29+ normally forbids
 * executing freshly installed userland binaries; the isolated debug
 * preview has its own documented compatibility gate.
 */
data class LinuxInstallProgress(
    val percent: Int,
    val stage: String,
    val filesDone: Int = 0,
    val filesTotal: Int = 0
)

internal object AksaraLinuxRuntime {
    private const val manifestAsset = "linux/kali-payload.properties"
    private const val marker = ".aksara-kali-installed"
    private const val imageRevision = "kali-arm64-v1"
    private const val maxEntries = 800_000
    private const val maxUncompressedBytes = 12L * 1024 * 1024 * 1024

    private data class Payload(val download: LinuxPayloadDownload.Manifest, val entries: Int, val expanded: Long)
    private fun payload(context: Context): Payload {
        val props = java.util.Properties()
        context.assets.open(manifestAsset).use { props.load(it) }
        require(props.getProperty("architecture") == "arm64")
        require(props.getProperty("distribution") == "kali")
        val entries = props.getProperty("entries").toInt()
        val expanded = props.getProperty("expanded").toLong()
        require(entries in 1..maxEntries && expanded in 1..maxUncompressedBytes)
        return Payload(LinuxPayloadDownload.Manifest(props.getProperty("url"),
            props.getProperty("sha256"), props.getProperty("bytes").toLong()), entries, expanded)
    }
    fun distroLabel(context: Context): String =
        if (installed(context)) LinuxRuntimeIdentity.detect(rootfs(context))?.label ?: "Linux" else "NOT INITIALIZED"

    fun rootfs(context: Context): File = File(context.filesDir, "kali-arm64")
    fun workspace(context: Context): File =
        File(context.filesDir, "linux-workspace").apply { mkdirs() }
    fun proot(context: Context): File =
        File(context.applicationInfo.nativeLibraryDir, "libaksara_proot.so")
    fun loader(context: Context): File =
        File(context.applicationInfo.nativeLibraryDir, "libaksara_proot_loader.so")

    internal fun bundleProblem(arm64: Boolean, prootPresent: Boolean, loaderPresent: Boolean, manifestValid: Boolean): String? {
        val missing = mutableListOf<String>()
        if (!arm64) missing.add("ARM64 ABI")
        if (!prootPresent) missing.add("libaksara_proot.so")
        if (!loaderPresent) missing.add("libaksara_proot_loader.so")
        if (!manifestValid) missing.add("manifest Kali (hilang atau tidak sah)")
        return if (missing.isEmpty()) null else "Kali tidak tersedia: " + missing.joinToString(", ")
    }

    fun bundleProblem(context: Context): String? = bundleProblem(
        Build.SUPPORTED_ABIS.contains("arm64-v8a"),
        proot(context).isFile, loader(context).isFile,
        runCatching { payload(context) }.isSuccess
    )

    fun bundled(context: Context): Boolean = bundleProblem(context) == null

    fun installed(context: Context): Boolean {
        val root = rootfs(context)
        return Build.SUPPORTED_ABIS.contains("arm64-v8a") && proot(context).isFile && loader(context).isFile &&
            runCatching { LinuxRuntimeIdentity.detect(root)?.id == "kali" }.getOrDefault(false) &&
            runCatching { File(root, marker).readText().trim() == imageRevision }.getOrDefault(false) &&
            LinuxRootfsVerifier.hasRequiredCommands(root) &&
            listOf("usr/bin/git", "usr/bin/python3", "usr/bin/gcc", "usr/bin/g++",
                "usr/bin/clang", "usr/bin/node", "usr/bin/rustc", "usr/bin/go")
                .all { relative ->
                    val path = File(root, relative).toPath()
                    Files.isRegularFile(path, java.nio.file.LinkOption.NOFOLLOW_LINKS) ||
                        Files.isSymbolicLink(path)
                }
    }

    /**
     * Called by an explicit install button, never automatically during app
     * startup. All work MUST run on Dispatchers.IO.
     */
    @Synchronized fun install(
        context: Context,
        onProgress: (LinuxInstallProgress) -> Unit = {}
    ) {
        val bundleError = bundleProblem(context)
        require(bundleError == null) { bundleError ?: "Bundle Kali tidak tersedia." }
        if (installed(context)) return
        checkGuestExecutionPolicy(context)
        // A revision mismatch is NOT permission to erase the owner's Linux files.
        require(!rootfs(context).exists()) {
            "Rootfs Kali sedia ada dikesan. Backup dan pemulihan diperlukan; " +
                "fail/pakej lama tidak akan dipadam."
        }

        onProgress(LinuxInstallProgress(0, "Menyediakan ruang Linux"))
        val target = rootfs(context)
        val staging = File(context.filesDir, "kali-arm64.installing")
        if (staging.exists()) require(deleteStaging(staging)) { "Tidak dapat membersihkan pemasangan lama." }
        require(staging.mkdirs()) { "Tidak dapat menyediakan storan Linux." }

        try {
            LinuxLegacyRecovery.preserve(context.filesDir)?.let { onProgress(LinuxInstallProgress(0, it)) }
            val spec = payload(context)
            val totalEntries = spec.entries
            val downloadDir = File(context.filesDir, "linux-download")
            require(context.filesDir.usableSpace >= spec.expanded + spec.download.bytes + 512L * 1024 * 1024) {
                "Storan tidak mencukupi untuk Kali Linux"
            }
            val downloaded = LinuxPayloadDownload.fetch(spec.download, downloadDir) { done, total ->
                onProgress(LinuxInstallProgress((done * 45 / total).toInt(),
                    "Memuat turun Kali ARM64: " + (done / 1048576) + "/" + (total / 1048576) + " MiB"))
            }
            onProgress(LinuxInstallProgress(45, "SHA-256 payload disahkan"))
            var lastReportedPercent = 45
            val pendingSymlinks = mutableListOf<Pair<File, String>>()
            val pendingHardlinks = mutableListOf<Pair<File, String>>()
            val stagingCanonical = staging.canonicalPath + File.separator
            var count = 0
            var uncompressed = 0L

            downloaded.inputStream().buffered().use { source ->
                source.let { verifiedStream ->
                    GZIPInputStream(verifiedStream).use { gzip ->
                        TarArchiveInputStream(gzip).use { tar ->
                            // Reuse one buffer across every entry. A full developer image can
                            // contain hundreds of thousands of files; do not allocate per-file.
                            val buffer = ByteArray(64 * 1024)
                            while (true) {
                                val entry = tar.nextTarEntry ?: break
                                count++
                                require(count <= maxEntries) { "Terlalu banyak fail dalam arkib Linux." }
                                val path = entry.name.removePrefix("./").trimStart('/')
                                if (path.isBlank() || path == ".") continue
                                val file = File(staging, path)
                                require(file.canonicalPath.startsWith(stagingCanonical)) {
                                    "Laluan arkib berada di luar direktori Linux."
                                }
                                when {
                                    entry.isDirectory -> require(file.isDirectory || file.mkdirs()) {
                                        "Tidak dapat mencipta direktori Linux."
                                    }
                                    entry.isSymbolicLink -> pendingSymlinks += file to entry.linkName
                                    entry.isLink -> pendingHardlinks += file to entry.linkName
                                    entry.isFile -> {
                                        require(file.parentFile?.mkdirs() == true || file.parentFile?.isDirectory == true)
                                        FileOutputStream(file).use { output ->
                                            while (true) {
                                                val read = tar.read(buffer)
                                                if (read < 0) break
                                                output.write(buffer, 0, read)
                                                uncompressed += read
                                                require(uncompressed <= maxUncompressedBytes) {
                                                    "Saiz pemasangan melebihi had."
                                                }
                                            }
                                        }
                                        if ((entry.mode and 73) != 0) file.setExecutable(true, false)
                                    }
                                }
                                // Count entries as the extractor completes them, not when it opens them.
                                // Emit at most one UI update per percentage point.
                                val percent = (45L + count * 40L / totalEntries)
                                    .coerceIn(45L, 85L).toInt()
                                if (percent > lastReportedPercent) {
                                    lastReportedPercent = percent
                                    onProgress(LinuxInstallProgress(
                                        percent, "Mengekstrak Kali ARM64", count, totalEntries
                                    ))
                                }
                            }
                        }
                    }
                }
            }
            require(count == totalEntries) { "Manifest Kali tidak sepadan dengan arkib." }
            require(uncompressed == spec.expanded) { "Saiz ekstrak tidak sepadan dengan manifest." }
            onProgress(LinuxInstallProgress(87, "Manifest disahkan", count, totalEntries))

            // Apply links only after regular files to avoid traversing links
            // while processing archive paths.
            onProgress(LinuxInstallProgress(90, "Memulihkan pautan fail", count, totalEntries))
            for ((file, link) in pendingHardlinks) {
                val source = File(staging, link.removePrefix("./").trimStart('/'))
                require(source.canonicalPath.startsWith(stagingCanonical) && source.isFile)
                file.parentFile?.mkdirs()
                // SELinux may reject hardlinks in app-private storage even under fake-root.
                // For initial rootfs extraction, fall back to a copy with execute bits.
                try {
                    Os.link(source.absolutePath, file.absolutePath)
                } catch (failure: ErrnoException) {
                    if (failure.errno !in listOf(
                            OsConstants.EPERM, OsConstants.EACCES,
                            OsConstants.ENOSYS, OsConstants.EOPNOTSUPP
                        )
                    ) throw failure
                    Files.copy(source.toPath(), file.toPath())
                    if (source.canExecute()) file.setExecutable(true, false)
                }
            }
            for ((file, link) in pendingSymlinks) {
                require(file.parentFile?.canonicalPath?.let { it == staging.canonicalPath || it.startsWith(stagingCanonical) } == true)
                file.parentFile?.mkdirs()
                require(!file.exists() && !Files.isSymbolicLink(file.toPath())) { "Arkib mempunyai laluan pautan berganda." }
                Os.symlink(link, file.absolutePath)
            }
            onProgress(LinuxInstallProgress(96, "Menyediakan konfigurasi Linux", count, totalEntries))
            require(LinuxRuntimeIdentity.detect(staging)?.id == "kali") { "Distro payload bukan Kali" }
            val missing = LinuxRootfsVerifier.missingRequiredCommands(staging)
            require(missing.isEmpty()) {
                "Pemasangan Kali tidak lengkap: " + missing.joinToString(", ") +
                    " tiada sebagai fail atau symbolic link."
            }
            // Install once, without modifying any user-created shell profiles.
            installShellIdentity(staging)
            installLinuxExtras(context, staging)
            // An absolute guest symlink must not be followed in Android's
            // host namespace when writing a resolver configuration.
            val resolv = File(staging, "etc/resolv.conf")
            if (Files.isSymbolicLink(resolv.toPath())) Files.delete(resolv.toPath())
            require(resolv.parentFile.isDirectory || resolv.parentFile.mkdirs())
            resolv.writeText("nameserver 1.1.1.1\nnameserver 8.8.8.8\n")
            val guestTmp = File(staging, "tmp")
            require(guestTmp.isDirectory || guestTmp.mkdirs()) { "Cannot create guest /tmp" }
            Os.chmod(guestTmp.absolutePath, 0x3ff) // 01777 sticky directory
            File(staging, marker).writeText(imageRevision + "\n")
            onProgress(LinuxInstallProgress(99, "Mengaktifkan Linux", count, totalEntries))
            require(!target.exists()) {
            "Rootfs wujud semasa install; aktivasi dibatalkan tanpa overwrite."
        }
            verifyGuest(staging, context)
            require(staging.renameTo(target)) { "Tidak dapat mengaktifkan rootfs Linux." }
            downloaded.delete()
            onProgress(LinuxInstallProgress(100, "Kali sedia digunakan", count, totalEntries))
        } catch (failure: Exception) {
            deleteStaging(staging)
            throw failure
        }
    }


    /**
     * Idempotent shell-only cosmetic hook. Kali login /etc/profile sources
     * shell scripts under /etc/profile.d. Never overwrite a user's existing file or create
     * profiles outside the guest rootfs.
     */
    private fun deleteStaging(root: File): Boolean = runCatching {
        java.nio.file.Files.walk(root.toPath()).use { paths ->
            paths.sorted(java.util.Comparator.reverseOrder()).forEach { java.nio.file.Files.deleteIfExists(it) }
        }
        true
    }.getOrDefault(false)

    // Test the platform's app-data execution policy before downloading gigabytes.
    // This is a compatibility check, not a workaround for Android security.
    private fun checkGuestExecutionPolicy(context: Context) {
        if (context.applicationInfo.targetSdkVersion < 29) return
        val probe = File.createTempFile("aksara-exec-probe-", ".bin", context.cacheDir)
        var process: Process? = null
        try {
            proot(context).inputStream().use { input -> probe.outputStream().use { input.copyTo(it) } }
            require(probe.setExecutable(true, true)) { "Tidak dapat menyediakan probe runtime." }
            val log = File.createTempFile("aksara-exec-result-", ".log", context.cacheDir)
            try {
                val running = ProcessBuilder(probe.absolutePath, "--version").redirectErrorStream(true).redirectOutput(log).start()
                process = running
                require(running.waitFor(5, java.util.concurrent.TimeUnit.SECONDS) && running.exitValue() == 0) {
                    "Probe runtime tidak lulus."
                }
            } finally { log.delete() }
        } catch (e: Exception) {
            throw IllegalStateException("Android SDK moden tidak membenarkan runtime Linux ini dijalankan. Pemasangan dihentikan sebelum muat turun; tiada fail pengguna dipadam.", e)
        } finally {
            process?.destroyForcibly()
            probe.delete()
        }
    }

    private fun verifyGuest(root: File, context: Context) {
        val binary = proot(context)
        val command = listOf(binary.absolutePath, "-0", "--kill-on-exit", "-r", root.absolutePath,
            "-b", "/dev", "-b", "/proc", "-w", "/", "/usr/bin/dpkg", "--print-architecture")
        val log = File.createTempFile("kali-validation-", ".log", context.cacheDir)
        var process: Process? = null
        try {
            val builder = ProcessBuilder(command).redirectErrorStream(true).redirectOutput(log)
            builder.environment().apply {
                clear()
                put("PATH", "/usr/bin:/bin")
                put("HOME", "/root")
                put("PROOT_LOADER", loader(context).absolutePath)
                put("PROOT_TMP_DIR", context.cacheDir.absolutePath)
                put("PROOT_NO_SECCOMP", "1")
            }
            val running = builder.start()
            process = running
            require(running.waitFor(20, java.util.concurrent.TimeUnit.SECONDS)) { "Ujian runtime Kali tamat masa" }
            require(running.exitValue() == 0 && log.length() <= 65536 && log.readLines().any { it.trim() == "arm64" }) {
                "Runtime Kali ARM64 tidak dapat dijalankan"
            }
        } finally { process?.destroyForcibly(); log.delete() }
    }

    private fun installShellIdentity(root: File) {
        val file = File(root, LinuxShellIdentity.relativePath)
        val dir = file.parentFile ?: return
        val rootPath = root.canonicalPath + File.separator
        require(dir.canonicalPath.startsWith(rootPath)) { "Linux profile directory escaped rootfs" }
        if (!dir.isDirectory) require(dir.mkdirs()) { "Cannot create Kali profile directory" }
        if (file.exists() || Files.isSymbolicLink(file.toPath())) return
        val staging = File.createTempFile(".aksara-prompt-", ".tmp", dir)
        try {
            staging.writeText(LinuxShellIdentity.profile, Charsets.UTF_8)
            if (!file.exists() && !staging.renameTo(file)) {
                error("Cannot install Kali profile")
            }
        } finally {
            if (staging.exists()) staging.delete()
        }
    }

    /** Optional in-guest utilities; user modifications are never overwritten. */
    private fun installLinuxExtras(context: Context, root: File) {
        val scripts = listOf(
            "linux/aksara-path.sh" to "etc/profile.d/00-aksara-path.sh",
            "linux/terminal-theme.sh" to "etc/profile.d/zz-aksara-theme.sh",
            "linux/aksara-doctor.sh" to "usr/local/bin/aksara-doctor",
            "linux/aksara-capabilities.sh" to "usr/local/bin/aksara-capabilities",
            "linux/aksara-share.sh" to "usr/local/bin/aksara-share",
            "linux/aksara-agents.sh" to "usr/local/bin/aksara-agents",
            "linux/zz-aksara-agents.sh" to "etc/profile.d/zz-aksara-agents.sh"
        )
        for ((asset, relative) in scripts) {
            val file = File(root, relative)
            val parent = file.parentFile ?: error("Linux directory missing")
            require(parent.canonicalPath.startsWith(root.canonicalPath + File.separator)) {
                "Unsafe Linux script destination"
            }
            require(parent.isDirectory || parent.mkdirs()) { "Cannot create Linux script directory" }
            if (file.exists() || Files.isSymbolicLink(file.toPath())) continue
            val temp = File.createTempFile(".aksara-v4-", ".tmp", parent)
            try {
                context.assets.open(asset).use { input ->
                    temp.outputStream().use { output -> input.copyTo(output) }
                }
                temp.setExecutable(true, false)
                if (!file.exists()) require(temp.renameTo(file)) { "Failed to activate Linux script" }
            } finally { if (temp.exists()) temp.delete() }
        }
    }

    /**
     * Update only the exact legacy branding shipped by Aksara, not customized guest
     * files. This also fixes already-downloaded payloads without resetting the rootfs.
     */
    private fun migrateKaliBranding(context: Context, root: File) {
        val legacy = listOf(
            Triple("aksara-fetch.sh", "usr/local/bin/aksara-fetch", "adc34f9cbfe6f2cef47e6b100700124839568b38"),
            Triple("fastfetch-compact.jsonc", "usr/share/aksara/fastfetch-compact.jsonc", "52b34b172c64b0e8101e317bef546eddb2384d1c"),
            Triple("fastfetch-wide.jsonc", "usr/share/aksara/fastfetch-wide.jsonc", "bde0fb93c7f77292668bb559a45a6ee7ce9a91c8"),
            Triple("aksara-logo.txt", "usr/share/aksara/aksara-logo.txt", "1bef5770e8020f3c7b155e82b6005ec043c8cd11"),
            Triple("90-aksara-intro.sh", "etc/profile.d/90-aksara-intro.sh", "7f682e264df9bdae4b39fd414b3e07b6ad9d768a"),
            // Prior Kali dragon branding (PR #358); migrate existing installations too.
            Triple("aksara-fetch.sh", "usr/local/bin/aksara-fetch", "1402413f9e5f05e18ddc71fb97c4df4126c6073b"),
            Triple("fastfetch-compact.jsonc", "usr/share/aksara/fastfetch-compact.jsonc", "5cef774a38781ebb37e2d477e41d89bffadf7830"),
            Triple("fastfetch-wide.jsonc", "usr/share/aksara/fastfetch-wide.jsonc", "ba3ac0e18d4669a26c363cf05ccd472bf28c71bd")
        )
        val rootPath = root.canonicalPath + File.separator
        for ((asset, relative, previousBlob) in legacy) {
            val file = File(root, relative)
            val parent = file.parentFile ?: continue
            if (!parent.canonicalPath.startsWith(rootPath) || !parent.isDirectory ||
                Files.isSymbolicLink(file.toPath())) continue
            val replacement = context.assets.open("linux/branding/" + asset).use { it.readBytes() }
            if (!file.isFile || file.length() > 65536) continue
            val current = file.readBytes()
            if (current.contentEquals(replacement)) continue
            val digest = java.security.MessageDigest.getInstance("SHA-1")
            digest.update(("blob " + current.size + "\u0000").toByteArray(Charsets.UTF_8))
            val blob = digest.digest(current).joinToString("") { "%02x".format(it.toInt() and 255) }
            if (blob != previousBlob) continue
            val temp = File.createTempFile(".aksara-brand-", ".tmp", parent)
            try {
                temp.writeBytes(replacement)
                Os.chmod(temp.absolutePath, if (asset == "aksara-fetch.sh") 0x1ed else 0x1a4)
                // Recheck before replacement; preserve edits made since the first read.
                if (!Files.isSymbolicLink(file.toPath()) && file.isFile &&
                    file.length() == current.size.toLong() && file.readBytes().contentEquals(current)) {
                    Files.move(temp.toPath(), file.toPath(),
                        java.nio.file.StandardCopyOption.ATOMIC_MOVE,
                        java.nio.file.StandardCopyOption.REPLACE_EXISTING)
                }
            } finally { if (temp.exists()) temp.delete() }
        }
    }

    /** Replace only previous stock agent scripts; never overwrite customized files or profiles. */
    private fun migrateAgentBootstrap(context:Context,root:File) {
        val legacy=listOf(
            Triple("aksara-agents.sh","usr/local/bin/aksara-agents","91af35f8d720f8b3c4d02a93d485488fe045e527"),
            Triple("zz-aksara-agents.sh","etc/profile.d/zz-aksara-agents.sh","fb216bc97efac138ab4c31833eac0d8ba8ec86d3")
        )
        for((asset,relative,previousBlob) in legacy){
            val file=File(root,relative)
            val parent=file.parentFile?:continue
            if(!parent.canonicalPath.startsWith(root.canonicalPath+File.separator)||Files.isSymbolicLink(file.toPath())||!file.isFile||file.length()>65536)continue
            val current=file.readBytes()
            val digest=java.security.MessageDigest.getInstance("SHA-1")
            digest.update(("blob "+current.size+"\u0000").toByteArray(Charsets.UTF_8))
            val blob=digest.digest(current).joinToString(""){"%02x".format(it.toInt() and 255)}
            if(blob!=previousBlob)continue
            val temp=File.createTempFile(".aksara-agent-",".tmp",parent)
            try{
                context.assets.open("linux/"+asset).use{input->temp.outputStream().use{output->input.copyTo(output)}}
                Os.chmod(temp.absolutePath,0x1ed)
                if(!Files.isSymbolicLink(file.toPath())&&file.isFile&&file.readBytes().contentEquals(current)){
                    Files.move(temp.toPath(),file.toPath(),java.nio.file.StandardCopyOption.ATOMIC_MOVE,java.nio.file.StandardCopyOption.REPLACE_EXISTING)
                }
            }finally{if(temp.exists())temp.delete()}
        }
    }

    private val pendingAgent= kotlinx.coroutines.flow.MutableStateFlow<String?>(null)
    internal val agentRequest: kotlinx.coroutines.flow.StateFlow<String?> = pendingAgent
    fun requestAgent(id:String) { require(id in setOf("opencode","hermes")); pendingAgent.value=id }
    internal fun consumeAgent(id:String) { pendingAgent.compareAndSet(id,null) }

    fun createSession(context: Context, client: TerminalSessionClient, agent:String?=null): TerminalSession {
        require(agent==null || agent in setOf("opencode","hermes"))
        require(installed(context)) { "Kali belum dipasang atau belum disahkan." }
        // The old V1 rootfs was installed before this non-destructive identity hook.
        runCatching {
            installShellIdentity(rootfs(context))
            installLinuxExtras(context, rootfs(context))
        }.onFailure { Log.w("AksaraLinuxRuntime", "Optional Linux setup scripts failed", it) }
        runCatching { migrateAgentBootstrap(context, rootfs(context)) }
            .onFailure { Log.w("AksaraLinuxRuntime", "Agent bootstrap migration failed", it) }
        runCatching { migrateKaliBranding(context, rootfs(context)) }
            .onFailure { Log.w("AksaraLinuxRuntime", "Kali branding migration failed", it) }
        val workspace = workspace(context)
        val root = rootfs(context)
        val binary = proot(context)
        // Keep link2symlink backing files in a private, non-symlink directory.
        val l2s = File(root, ".l2s")
        require(!Files.isSymbolicLink(l2s.toPath())) { "Unsafe PRoot hardlink store" }
        require(l2s.isDirectory || l2s.mkdirs()) { "Cannot prepare PRoot hardlink store" }
        Os.chmod(l2s.absolutePath, 0x1c0) // 0700
        val env = arrayOf(
            "HOME=/root",
            "TERM=xterm-256color",
            "LANG=C.UTF-8",
            "PATH=/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin",
            "PROOT_LOADER=" + loader(context).absolutePath,
            "PROOT_NO_SECCOMP=1",
            "PROOT_TMP_DIR=" + context.cacheDir.absolutePath,
            "PROOT_L2S_DIR=" + l2s.absolutePath,
            "TMPDIR=/tmp"
        )
        val args = arrayOf(
            binary.absolutePath,
            "-0",
            "--kill-on-exit",
            "--link2symlink",
            "-r", root.absolutePath,
            "-b", "/dev",
            "-b", "/proc",
            "-b", "/sys",
            "-b", workspace.absolutePath + ":/workspace",
            "-w", "/workspace",
            "/bin/sh", "-l"
        )
        val launchArgs=if(agent==null) args else args.dropLast(2).toTypedArray()+arrayOf("/bin/bash","-lc","exec /usr/local/bin/aksara-agents run "+agent)
        return TerminalSession(binary.absolutePath, workspace.absolutePath, launchArgs, env, 3000, client)
    }
}
