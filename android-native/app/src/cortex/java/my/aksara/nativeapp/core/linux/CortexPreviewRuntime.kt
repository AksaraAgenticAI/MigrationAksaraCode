package my.aksara.nativeapp.core.linux

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.cortex.terminal.runtime.BootstrapManager
import org.cortex.terminal.runtime.Environment
import org.cortex.terminal.runtime.DevPackages
import org.cortex.terminal.runtime.ShellScriptsInstaller
import java.io.File
import java.nio.file.Files
import java.util.concurrent.TimeUnit

/** Dedicated Ubuntu runtime, isolated from the legacy Linux implementation and its state. */
internal object CortexPreviewRuntime {
    const val sourceRevision = "50ccea5b22f029d576a6810d3dd0d4786424ebcf"
    const val packageCommand = "sudo apt-get update && sudo apt-get install --no-remove -y git gh openssh-client python3 python3-venv python3-pip nodejs npm gcc g++ dpkg-dev cmake make rustc cargo ffmpeg curl wget nano vim tmux htop dnsutils"
    const val credentialCommand = "PATH=/usr/local/bin:/usr/bin:/bin gh auth setup-git --hostname github.com --force"
    const val trustCommand = "repo=\$(git rev-parse --show-toplevel 2>/dev/null) || { printf '%s\\n' 'Not inside a Git repository. Open ~/projects, then clone with gh repo clone OWNER/REPO.'; exit 2; }; git config --global --add safe.directory \"\$repo\" && git -C \"\$repo\" status"
    private val installLock = Any()
    @Volatile var workstationWarning: String? = null
        private set
    private const val repairWheel = "python_pptx-1.0.2-py3-none-any.whl"
    private const val repairGh = "gh-linux-arm64"

    /** Replace the bundled guest GitHub CLI atomically on fresh and upgraded rootfs installs. */
    private fun stageGhRepair(context: Context) {
        val manifest = context.assets.open("workstation-manifest.json").bufferedReader().use {
            org.json.JSONObject(it.readText())
        }
        require(manifest.getString("ghVersion") == "2.46.0")
        val expected = manifest.getString("ghSha256")
        require(Regex("[a-f0-9]{64}").matches(expected))
        val root = Environment.getCortexRoot(context).canonicalFile
        val dir = File(root, "usr/bin").canonicalFile
        check(dir.path.startsWith(root.path + "/") && dir.isDirectory)
        val target = File(dir, "gh")
        fun digest(file: File): String {
            val md = java.security.MessageDigest.getInstance("SHA-256")
            file.inputStream().use { input ->
                val buffer = ByteArray(65536)
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    md.update(buffer, 0, count)
                }
            }
            return md.digest().joinToString("") { "%02x".format(it.toInt() and 0xff) }
        }
        if (target.isFile && !Files.isSymbolicLink(target.toPath()) &&
            runCatching { digest(target) == expected }.getOrDefault(false)) return
        check(!Files.isSymbolicLink(target.toPath())) { "GitHub CLI target cannot be a symbolic link." }
        val temp = File.createTempFile(".gh-repair-", ".tmp", dir)
        try {
            context.assets.open(repairGh).use { input ->
                temp.outputStream().use { output ->
                    val buffer = ByteArray(65536)
                    var total = 0L
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        total += count
                        check(total <= 80L * 1024 * 1024) { "GitHub CLI repair asset exceeds limit." }
                        output.write(buffer, 0, count)
                    }
                }
            }
            check(digest(temp) == expected) { "GitHub CLI repair checksum mismatch." }
            android.system.Os.chmod(temp.absolutePath, 0x1ED)
            try {
                Files.move(temp.toPath(), target.toPath(),
                    java.nio.file.StandardCopyOption.ATOMIC_MOVE,
                    java.nio.file.StandardCopyOption.REPLACE_EXISTING)
            } catch (_: java.nio.file.AtomicMoveNotSupportedException) {
                Files.move(temp.toPath(), target.toPath(),
                    java.nio.file.StandardCopyOption.REPLACE_EXISTING)
            }
        } finally {
            temp.delete()
        }
    }

    fun home(context: Context): File = Environment.getHomeDir(context)
    fun runner(context: Context) = File(context.applicationInfo.nativeLibraryDir, "libcortex-exec.so")
    private fun downloadDescriptor(context: Context) = context.assets.open("workstation-download.json").bufferedReader().use {
        org.json.JSONObject(it.readText())
    }

    fun isBasic(context: Context): Boolean = context.assets.list("")?.contains("workstation-download.json") == true

    private fun workstationManifest(context: Context) = context.assets.open("workstation-manifest.json").bufferedReader().use {
        org.json.JSONObject(it.readText())
    }

    private fun downloadSpec(context: Context): LinuxPayloadDownload.Manifest {
        val url = downloadDescriptor(context).getString("url")
        // cortex-qa: releases made before the permanent identity still carry the current workstation. The hash below decides.
        require(Regex("https://github[.]com/AksaraAgenticAI/MigrationAksaraCode/releases/download/(?:aksara|cortex-qa)-[a-f0-9]{40}-[0-9]+-[0-9]+/bootstrap-arm64[.]tar[.]zst").matches(url)) { "Invalid workstation download source." }
        val manifest = workstationManifest(context)
        require(manifest.getString("profile") == "full-workstation" && manifest.getString("architecture") == "arm64")
        return LinuxPayloadDownload.Manifest(url, manifest.getString("payloadSha256"), manifest.getLong("payloadBytes"))
    }

    fun installationNotice(context: Context, english:Boolean=true): String {
        val payload = runCatching { workstationManifest(context).getLong("payloadBytes") }.getOrDefault(0L)
        val size = if (payload > 0) String.format(java.util.Locale.US, "%.2f GiB", payload / 1073741824.0) else ""
        val space = if (payload > 0) String.format(java.util.Locale.US, "%.2f GiB", requiredStorage(payload, isBasic(context)) / 1073741824.0) else ""
        val basic=isBasic(context)
        return buildList {
            if(english){
                if(basic){
                    if(size.isNotEmpty())add("Download size: $size")
                    add("Internet connection required.")
                }else add("Ubuntu Workstation and OpenCode are bundled. Installation does not require Internet.")
                if(space.isNotEmpty())add("Recommended free storage: $space.")
            }else{
                if(basic){
                    if(size.isNotEmpty())add("Saiz muat turun: $size")
                    add("Internet diperlukan.")
                }else add("Ubuntu Workstation dan OpenCode telah disertakan. Pemasangan tidak memerlukan internet.")
                if(space.isNotEmpty())add("Ruang kosong disyorkan: $space.")
            }
        }.joinToString("\n")
    }

    private fun requiredStorage(payload: Long, basic: Boolean): Long = CortexInstallMaintenance.requiredBytes(payload, basic)

    private fun installationMarker(context: Context) = File(context.noBackupFilesDir, "cortex-install-pending")

    private fun transaction(context: Context) =
        CortexInstallTransaction(installationMarker(context), File(context.noBackupFilesDir, "cortex-install-incomplete"))

    /** The current installation phase: NONE (complete or never started), EXTRACT or FINALIZE (extraction done). */
    fun installPhase(context: Context): CortexInstallTransaction.Phase = transaction(context).phase

    fun available(context: Context) = android.os.Process.is64Bit() &&
        android.os.Build.SUPPORTED_ABIS.contains("arm64-v8a") &&
        runner(context).isFile && (if (isBasic(context)) runCatching { downloadSpec(context); true }.getOrDefault(false)
        else BootstrapManager.findBootstrapAsset(context) == "bootstrap-arm64.tar.zst")

    fun installed(context: Context) = access(context) == CortexInstallTransaction.Access.READY

    /**
     * The single gate for every use of the rootfs. Public callers (sessions, agents, storage, tools) require READY;
     * only the installer's verification steps accept VERIFICATION, so an unverified rootfs is never exposed as ready
     * while the installation can still verify itself before it is recorded complete.
     */
    private fun access(context: Context): CortexInstallTransaction.Access =
        if (!available(context)) CortexInstallTransaction.Access.NONE
        else transaction(context).access(BootstrapManager.isBootstrapInstalled(context), hasWorkstation(context))

    private fun requireAccess(context: Context, verification: Boolean) {
        val access = access(context)
        check(access == CortexInstallTransaction.Access.READY || verification && access == CortexInstallTransaction.Access.VERIFICATION) {
            if (access == CortexInstallTransaction.Access.VERIFICATION) NOT_FINISHED else NOT_INSTALLED
        }
    }

    const val NOT_INSTALLED = "Ubuntu is not installed."
    const val NOT_FINISHED = "Ubuntu installation has not finished. Retry to complete configuration and verification."

    /** Free space required before extraction starts; the bundled archive size is read, never assumed. */
    private fun storagePreflight(context: Context, manifest: org.json.JSONObject?, basic: Boolean) {
        val payload = manifest?.getLong("payloadBytes")
            ?: if (basic) 0L else runCatching { context.assets.openFd("bootstrap-arm64.tar.zst").use { it.length } }.getOrDefault(0L)
        check(payload in 0..(8L * 1024 * 1024 * 1024)) { "Invalid workstation payload size." }
        val required = CortexInstallMaintenance.requiredBytes(payload, basic)
        val available = context.filesDir.usableSpace
        check(available > required) {
            "Not enough storage: " + CortexInstallMaintenance.gib(required) + " free space required, " + CortexInstallMaintenance.gib(available) + " available."
        }
    }

    /**
     * Install, or resume, the Ubuntu rootfs and report each stage as it is reached. The installation stays recorded
     * as incomplete until [completeInstall] runs after the Doctor check, so cancelling or killing it at any stage
     * never leaves it reported as installed. Extraction is skipped once it has finished, so a retry after a later
     * stage resumes from configuration. Returns whether the developer overlay is complete.
     */
    fun install(context: Context, report: (CortexInstallUpdate) -> Unit) = synchronized(installLock) {
        check(available(context)) { "The Cortex ARM64 payload is not available in this build." }
        val basic = isBasic(context)
        val transaction = transaction(context)
        val manifest = runCatching { workstationManifest(context) }.getOrNull()
        CortexInstaller(transaction, object : CortexInstallSteps {
            override fun bootstrapInstalled() = BootstrapManager.isBootstrapInstalled(context)
            override fun hasWorkstation() = hasWorkstation(context)
            override fun checkCleanTarget() {
                // Never extract over an existing user environment that was not created by this
                // install transaction. A failed fresh install may be retried explicitly.
                val root = Environment.getCortexRoot(context)
                check(!Files.isSymbolicLink(root.toPath())) { "The Ubuntu directory is a link; refusing to install into it." }
                val entries = root.listFiles().orEmpty()
                check(entries.all { it.name in setOf("home", "tmp") && it.isDirectory &&
                    !Files.isSymbolicLink(it.toPath()) && it.listFiles()?.isEmpty() == true }) {
                    "An incomplete Ubuntu environment already exists. Back it up before reinstalling."
                }
            }
            override fun preflight() {
                check(!Files.isSymbolicLink(Environment.getCortexRoot(context).toPath())) { "The Ubuntu directory is a link; refusing to install into it." }
                storagePreflight(context, manifest, basic)
            }
            override fun extract(report: (CortexInstallUpdate) -> Unit): Boolean = if (basic) {
                val spec = downloadSpec(context)
                report(CortexInstallUpdate(CortexInstallStage.DOWNLOAD, 0f))
                val archive = LinuxPayloadDownload.fetch(spec, File(context.noBackupFilesDir, "cortex-download")) { done, total ->
                    report(CortexInstallUpdate(CortexInstallStage.DOWNLOAD, if (total > 0) done.toFloat() / total else null, done, total.takeIf { it > 0 }))
                }
                check(LinuxPayloadDownload.verify(archive, spec)) { "Workstation download checksum does not match." }
                report(CortexInstallUpdate(CortexInstallStage.EXTRACT, 0f))
                val extracted = BootstrapManager.installBootstrap(context, { archive.inputStream() },
                    onProgress = { report(CortexInstallUpdate(CortexInstallStage.EXTRACT, it.coerceIn(0, 100) / 100f)) })
                if (extracted && hasWorkstation(context)) archive.delete()
                extracted
            } else {
                report(CortexInstallUpdate(CortexInstallStage.EXTRACT, 0f))
                BootstrapManager.installBootstrapFromAssets(context) { report(CortexInstallUpdate(CortexInstallStage.EXTRACT, it.coerceIn(0, 100) / 100f)) }
            }
            override fun extractionMustIncludeWorkstation() = manifest != null
            override fun configure() = BootstrapManager.initializeFileSystem(context)
            override fun verify(access: CortexInstallTransaction.Access) =
                verifyShell(context, installing = access == CortexInstallTransaction.Access.VERIFICATION)
        }).run(report)
    }

    /** Record the installation as complete. Called only after a Doctor check that ran to its end. */
    fun completeInstall(context: Context) = synchronized(installLock) { transaction(context).complete() }

    /**
     * Doctor 3.0 quick functional verification, run once after installation (never at app startup). Bounded,
     * offline and isolated; the parsed report decides whether the new installation is healthy.
     */
    fun quickDoctor(context: Context): CortexDoctorReport {
        val log = File.createTempFile("cortex-doctor-", ".txt", context.cacheDir)
        var child: Process? = null
        try {
            // Runs before the installation is recorded complete; it is part of the installer's own verification.
            val args = argv(context, true, "-c", "exec bash /usr/local/bin/aksara-doctor-functional quick")
            val process = ProcessBuilder(listOf(runner(context).absolutePath) + args.drop(1))
                .directory(home(context)).redirectErrorStream(true).redirectOutput(log).apply {
                    environment().clear()
                    env(context).forEach { value -> environment()[value.substringBefore('=')] = value.substringAfter('=') }
                }.start()
            child = process
            val exit = if (process.waitFor(180, TimeUnit.SECONDS)) process.exitValue() else 124
            val output = log.inputStream().use { it.readNBytes(65536).toString(Charsets.UTF_8) }
            return CortexDoctorReport.parse(output, exit)
        } finally {
            child?.takeIf { it.isAlive }?.destroyForcibly()
            log.delete()
        }
    }

    /** Logs of probes and checks. Each is deleted when its check ends, so one from an earlier process was cut off. */
    private val LEFTOVERS = listOf("cortex-probe-", "cortex-doctor-", "cortex-workstation-", "cortex-health-", "cortex-evidence-", "cortex-panel-", "cortex-inspect-")
    /** Remove the installer's leftover download and temporary files; the installed rootfs is untouched. */
    fun cleanInstallerCache(context: Context): Long {
        if (transaction(context).phase == CortexInstallTransaction.Phase.EXTRACT) return 0L
        // A check or project task of this process may still be writing its own.
        val started = System.currentTimeMillis() - (android.os.SystemClock.elapsedRealtime() - android.os.Process.getStartElapsedRealtime())
        val targets = listOf(File(context.noBackupFilesDir, "cortex-download")) +
            context.cacheDir.listFiles { f -> f.lastModified() < started && LEFTOVERS.any { f.name.startsWith(it) } }.orEmpty()
        var freed = 0L
        for (target in targets) {
            val size = runCatching { Files.walk(target.toPath()).use { s -> s.filter { Files.isRegularFile(it, java.nio.file.LinkOption.NOFOLLOW_LINKS) }.mapToLong { Files.size(it) }.sum() } }.getOrDefault(0L)
            if (CortexInstallMaintenance.deleteTree(target)) freed += size
        }
        return freed
    }

    /**
     * Uninstall Ubuntu: removes the rootfs, its home directory included, without following any link out of it.
     * The caller must have stopped every session and obtained explicit confirmation.
     */
    fun uninstall(context: Context) = synchronized(installLock) {
        val root = Environment.getCortexRoot(context)
        check(!Files.isSymbolicLink(root.toPath())) { "Cortex root is a link; refusing to remove it." }
        check(CortexInstallMaintenance.deleteTree(root)) { "Some Ubuntu files could not be removed. Try again." }
        transaction(context).clear()
        cleanInstallerCache(context)
        workstationWarning = null
    }

    fun hasWorkstation(context:Context):Boolean =
        File(Environment.getCortexRoot(context),"opt/aksara/workstation.revision").isFile

    private fun stageRepairWheel(context:Context) {
        val root = Environment.getCortexRoot(context).canonicalFile
        val dir = File(root,"opt/aksara").canonicalFile
        check(dir.path.startsWith(root.path + "/") && dir.isDirectory)
        val temp = File.createTempFile(".pptx-repair-", ".whl", dir)
        try {
            context.assets.open(repairWheel).use { input -> temp.outputStream().use { input.copyTo(it) } }
            val digest = java.security.MessageDigest.getInstance("SHA-256").digest(temp.readBytes())
                .joinToString("") { "%02x".format(it.toInt() and 0xff) }
            check(digest == "160838e0b8565a8b1f67947675886e9fea18aa5e795db7ae531606d68e785cba") { "PPTX repair asset checksum mismatch." }
            Files.move(temp.toPath(),File(dir,repairWheel).toPath(),java.nio.file.StandardCopyOption.REPLACE_EXISTING)
        } finally { temp.delete() }
    }

    private fun stagePnpmRepair(context:Context) {
        val archive="pnpm-10.34.7.tgz"
        val manifest=context.assets.open("workstation-manifest.json").bufferedReader().use{org.json.JSONObject(it.readText())}
        val expected=manifest.getString("pnpmSha256")
        require(manifest.getString("pnpmVersion")=="10.34.7" && Regex("[a-f0-9]{64}").matches(expected))
        val root=Environment.getCortexRoot(context).canonicalFile
        val dir=File(root,"opt/aksara").canonicalFile
        check(dir.path.startsWith(root.path+"/")&&dir.isDirectory)
        val temp=File.createTempFile(".pnpm-repair-",".tgz",dir)
        try {
            val digest=java.security.MessageDigest.getInstance("SHA-256")
            context.assets.open(archive).use{input->temp.outputStream().use{output->
                val buffer=ByteArray(65536);var size=0L
                while(true){val n=input.read(buffer);if(n<0)break;size+=n;check(size<=32L*1024*1024);digest.update(buffer,0,n);output.write(buffer,0,n)}
            }}
            check(digest.digest().joinToString(""){"%02x".format(it.toInt() and 0xff)}==expected){"PNPM repair asset checksum mismatch"}
            Files.move(temp.toPath(),File(dir,archive).toPath(),java.nio.file.StandardCopyOption.REPLACE_EXISTING)
        }finally{temp.delete()}
    }

    private fun verifyWorkstation(context:Context, installing:Boolean) {
        // An updated APK can repair an already extracted rootfs without wiping user data.
        runCatching { stageRepairWheel(context) }.onFailure {
            android.util.Log.w("AksaraCortex", "Offline PPTX repair asset unavailable", it)
        }
        runCatching { stagePnpmRepair(context) }.onFailure {
            android.util.Log.w("AksaraCortex", "Offline PNPM repair asset unavailable", it)
        }
        val log=File.createTempFile("cortex-workstation-", ".log",context.cacheDir)
        var child:Process?=null
        try {
            val args=argv(context,installing,"-c","exec bash /usr/local/bin/aksara-workstation --runtime").map { agentPath(context,it) }
            val p=ProcessBuilder(listOf(runner(context).absolutePath)+args.drop(1)).directory(home(context))
                .redirectErrorStream(true).redirectOutput(log).apply {
                    environment().clear()
                    agentEnv(context,appIdentity=true).forEach { v -> environment()[v.substringBefore('=')]=v.substringAfter('=') }
                }.start()
            child=p
            p.outputStream.close()
            check(p.waitFor(720,TimeUnit.SECONDS)){"Full Workstation verification timeout."}
            val output=log.inputStream().use{it.readNBytes(16384).toString(Charsets.UTF_8)}
            check(p.exitValue()==0&&output.lineSequence().any{it=="WORKSTATION_LOCAL_OK"}) {
                "Full Workstation local verification failed (exit "+p.exitValue()+"): "+output.takeLast(1000)
            }
        } finally { child?.takeIf{it.isAlive}?.destroyForcibly();log.delete() }
    }

    fun shell(context: Context): File = shell(context, verification = false)

    private fun shell(context: Context, verification: Boolean): File {
        requireAccess(context, verification)
        val root = Environment.getCortexRoot(context).canonicalFile
        val shell = File(BootstrapManager.getInitialShellCommand(context)).canonicalFile
        check(shell.isFile && shell.path.startsWith(root.path + "/")) { "Invalid Ubuntu shell; the Android shell fallback is blocked." }
        check(CortexArm64Elf.valid(shell)) { "Cortex doctor: invalid Ubuntu ARM64 shell ELF" }
        return shell
    }

    // Use the same ld.so --argv0 <name> <program> launch contract as upstream cortex-pty.
    // The runner maps the loader itself, avoiding direct exec from writable app data.
    private fun loader(context: Context): File {
        val root = Environment.getCortexRoot(context).canonicalFile
        val candidates = listOf("usr/lib/aarch64-linux-gnu/ld-linux-aarch64.so.1",
            "usr/lib/aarch64-linux-gnu/ld-2.43.so", "lib/ld-linux-aarch64.so.1",
            "lib/aarch64-linux-gnu/ld-linux-aarch64.so.1", "usr/lib/ld-linux-aarch64.so.1")
        return candidates.asSequence().mapNotNull { runCatching { File(root, it).canonicalFile }.getOrNull() }.distinct()
            .firstOrNull { it.path.startsWith(root.path + "/") && CortexArm64Elf.valid(it, loader=true) }
            ?: error("Cortex doctor: Ubuntu glibc loader not found.")
    }

    fun argv(context: Context, vararg args: String): Array<String> = argv(context, false, *args)

    private fun argv(context: Context, verification: Boolean, vararg args: String): Array<String> {
        val target = shell(context, verification)
        return arrayOf(loader(context).absolutePath, "--argv0", target.name, target.absolutePath, *args)
    }

    /**
     * Keep PATH in Ubuntu's guest namespace. Go's os/exec (used by gh) resolves
     * a command to an absolute PATH entry; Cortex's official gosys patch then
     * maps that guest path and routes execution through Ubuntu's loader/runner.
     * Do not widen rootfs directory permissions: the pinned Cortex runtime
     * already owns path translation and child ELF execution.
     */
    private fun guestPath(context: Context, path: String): String {
        val root = Environment.getCortexRoot(context)
        val physicalAlias = agentRoot(context)
        val prefixes = listOf(root.absolutePath, root.canonicalPath,
            physicalAlias.absolutePath, physicalAlias.canonicalPath)
            .distinct().sortedByDescending { it.length }
        return path.split(File.pathSeparatorChar)
            .asSequence()
            .filter { it.isNotBlank() }
            .map { entry ->
                val prefix = prefixes.firstOrNull { entry == it || entry.startsWith("$it/") }
                if (prefix == null) entry
                else "/" + entry.removePrefix(prefix).trimStart('/')
            }
            .distinct()
            .joinToString(File.pathSeparator)
    }

    fun env(context: Context): Array<String> {
        val environment = Environment.buildEnvironment(context)
        val base = environment
            .filterNot {
                it.startsWith("CORTEX_EXEC_BIN=") ||
                    it.startsWith("BROWSER=") ||
                    it.startsWith("PATH=")
            }
        val originalPath = environment
            .firstOrNull { it.startsWith("PATH=") }
            ?.substringAfter('=') ?: "/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin"
        return (base + arrayOf(
            "PATH=" + guestPath(context, originalPath),
            "CORTEX_EXEC_BIN=" + loader(context).absolutePath,
            // Guest path: Cortex maps it inside Ubuntu and the UI consumes the queued request.
            "BROWSER=/usr/local/bin/aksara-browser",
            "AKSARA_SHARED_STORAGE=/storage/emulated/0"
        ) + CortexToolchain.environment(Environment.getCortexRoot(context), base)).toTypedArray()
    }

    // Python's realpath can return /data/data on user 0 while Android Context
    // exposes /data/user/0. The upstream hook classifies paths by root prefix.
    // Keep the agent environment consistent with the physical rootfs spelling.
    private fun agentRoot(context: Context): File {
        val root = Environment.getCortexRoot(context)
        val physical = root.canonicalFile
        val alias = if (root.absolutePath.startsWith("/data/user/0/"))
            File("/data/data/" + root.absolutePath.removePrefix("/data/user/0/")) else physical
        return if (runCatching { Files.isSameFile(root.toPath(), alias.toPath()) }.getOrDefault(false)) alias else physical
    }

    fun agentPath(context: Context, value: String): String {
        val root = Environment.getCortexRoot(context)
        val target = agentRoot(context).absolutePath
        // Replace only complete root prefixes in root-derived environment/argv values.
        val aliases = listOf(root.absolutePath, root.canonicalPath).distinct().sortedByDescending { it.length }
        val pattern = Regex(aliases.joinToString("|", "(?:", ")(?=/|:|$)") { Regex.escape(it) })
        return pattern.replace(value) { target }
    }

    fun agentEnv(context: Context, appIdentity: Boolean = false): Array<String> {
        val values = env(context).map { agentPath(context,it) }
        if (!appIdentity) return values.toTypedArray()
        // The workstation check runs without fake root, as the pinned Cortex hook/ids.c allows since v1.29.1.
        val uid = android.os.Process.myUid()
        val gid = android.system.Os.getgid()
        check(uid > 0 && gid > 0) { "Invalid Android application identity" }
        return (values.filterNot { it.startsWith("CORTEX_IDS=") || it.startsWith("CORTEX_BECOME=") } + "CORTEX_IDS=$uid,$uid,$uid:$gid,$gid,$gid").toTypedArray()
    }

    fun agentArgv(context: Context, vararg args: String): Array<String> =
        argv(context,*args).map { agentPath(context,it) }.toTypedArray()

    /** Upstream overlay registers real matching glibc development files without unholding libc6. */
    private fun ensureDeveloperOverlay(context: Context): Boolean {
        val root = Environment.getCortexRoot(context)
        BootstrapManager.ensureDevPackages(context, root)
        val status = File(root, "var/lib/dpkg/status").readText()
        return DevPackages.PACKAGES.all { DevPackages.isInstalled(status, it) }
    }

    /** Termux-style private HOME layout. Never replaces existing files or follows home symlinks. */
    private fun ensureTermuxHome(context: Context) {
        val home = home(context).canonicalFile
        check(home.isDirectory || home.mkdirs()) { "Cannot prepare the Cortex home directory." }
        for (name in listOf("bin", "projects", "tmp", "storage")) {
            val dir = File(home, name)
            // Preserve a user-managed link, but never create through it.
            if (Files.isSymbolicLink(dir.toPath())) continue
            check(dir.isDirectory || dir.mkdirs()) { "Cannot prepare ~/$name." }
            check(dir.canonicalFile.parentFile == home) { "Invalid home directory entry: ~/$name." }
        }
    }
    /** A cancelled installation must stop, not be recorded as a degraded component. */
    private fun rethrowInterrupt(error: Throwable) {
        if (error is InterruptedException || error is java.io.InterruptedIOException || Thread.currentThread().isInterrupted)
            throw (error as? InterruptedException ?: InterruptedException("Installation cancelled.").apply { initCause(error) })
    }

    /** The runtime's own shell tools, once per runtime: an installation made by an earlier application has the older ones. */
    private fun refreshRuntimeTools(context: Context) {
        val root = Environment.getCortexRoot(context)
        val marker = File(root, "opt/aksara/.runtime-tools")
        if (runCatching { marker.readText().trim() }.getOrNull() == sourceRevision) return
        ShellScriptsInstaller.ensureAptAutoUpdate(root, context)
        BootstrapManager.ensureEssentialBinaries(root, Environment.getHomeDir(context), context)
        if (marker.parentFile?.isDirectory == true || marker.parentFile?.mkdirs() == true) marker.writeText(sourceRevision + "\n")
    }

    /** A bounded actual native process, never a static Ready flag. */
    @Synchronized
    fun verifyShell(context: Context): Boolean = verifyShell(context, installing = false)

    /** [installing] is true only for the installer, against an extracted rootfs that is not yet recorded complete. */
    @Synchronized
    private fun verifyShell(context: Context, installing: Boolean): Boolean {
        requireAccess(context, installing)
        // An Ubuntu system set up by an earlier app version keeps the hook library it was extracted with: the
        // runtime fixes an app update brings (tar's openat2, termios on a pty, exec paths) reach every program
        // only once that library is replaced. Upstream does this before its first session; both calls are
        // non-destructive, rewrite a file only when it differs, and do nothing for a current system.
        if (!installing) {
            runCatching { BootstrapManager.updateInstalledSystem(context) }
                .onFailure { rethrowInterrupt(it); android.util.Log.e("AksaraCortex", "Installed system update failed", it) }
            BootstrapManager.ensureHookLibrary(context, Environment.getCortexRoot(context))
            runCatching { refreshRuntimeTools(context) }
                .onFailure { rethrowInterrupt(it); android.util.Log.e("AksaraCortex", "Runtime tools update failed", it) }
            CortexGuestNetwork.refresh(context, Environment.getCortexRoot(context))
        }
        // Repair both fresh and existing Ubuntu installations before the shell opens.
        val developerReady = runCatching { ensureDeveloperOverlay(context) }
            .onFailure { rethrowInterrupt(it); android.util.Log.e("AksaraCortex", "Development overlay failed", it) }
            .getOrDefault(false)
        val root = Environment.getCortexRoot(context)
        // The runtime initialization above registers its own package record; complete it before anything audits dpkg.
        runCatching { CortexPackageDatabase.completeStandIn(root) }
            .onFailure { rethrowInterrupt(it); android.util.Log.e("AksaraCortex", "Package record completion failed", it) }
        // Restore upstream runtime links after APT has populated the compiler and linker.
        BootstrapManager.ensureDynamicLinkerSymlinks(root)
        BootstrapManager.fixAbsoluteSymlinks(root)
        BootstrapManager.patchAllDynamicLinkers(root)
        if (hasWorkstation(context)) stageGhRepair(context)
        ensureTermuxHome(context)
        installFoundationScripts(context)
        runCatching { my.aksara.nativeapp.AksaraSharedStorage.initialize(context) }
            .onFailure { android.util.Log.w("AksaraStorage", "Shortcut setup failed", it) }
        val log = File.createTempFile("cortex-probe-", ".txt", context.cacheDir)
        var child: Process? = null
        try {
            val args = argv(context, installing, "-c",
                "test -n \"\$CORTEX_ROOT\" && test -x /usr/bin/apt && grep -q '^ID=ubuntu' /etc/os-release && test \"\$(uname -m)\" = aarch64 && /usr/bin/apt --version && printf 'CORTEX_PROBE_OK\\n'")
            val process = ProcessBuilder(listOf(runner(context).absolutePath) + args.drop(1))
                .directory(home(context)).redirectErrorStream(true).redirectOutput(log).apply {
                    environment().clear()
                    env(context).forEach { value -> environment()[value.substringBefore('=')] = value.substringAfter('=') }
                }.start()
            child = process
            if (!process.waitFor(30, TimeUnit.SECONDS)) error("Cortex doctor: shell probe timeout.")
            val output = log.inputStream().use { it.readNBytes(8192).toString(Charsets.UTF_8) }
            check(process.exitValue() == 0 && output.contains("CORTEX_PROBE_OK")) {
                "Cortex doctor: exit " + process.exitValue() + "\n" +
                    output.replace(context.filesDir.absolutePath, "<app-data>").take(650).ifBlank { "No output from the loader." }
            }
        } finally {
            child?.takeIf { it.isAlive }?.destroyForcibly()
            log.delete()
        }
        workstationWarning = null
        if(hasWorkstation(context)) {
            // The core native shell has already passed. Optional workstation failures
            // must remain visible but never lock the user out of the repair terminal.
            runCatching { verifyWorkstationIfNeeded(context, installing) }.onFailure {
                rethrowInterrupt(it)
                workstationWarning = (it.message ?: "Full Workstation verification failed").takeLast(650)
                android.util.Log.e("AksaraCortex", "Workstation degraded; native shell remains usable", it)
            }
        }
        return developerReady
    }

    private fun verifyWorkstationIfNeeded(context:Context, installing:Boolean) {
        val root=Environment.getCortexRoot(context)
        val revision=File(root,"opt/aksara/workstation.revision").readText().trim()
        require(Regex("[a-f0-9]{40}").matches(revision))
        val stamp=File(root,".aksara-workstation-verified")
        val expected=revision+":"+sourceRevision+":workstation-repair-v2-pnpm-v1"
        if(stamp.isFile&&!Files.isSymbolicLink(stamp.toPath())&&stamp.readText().trim()==expected)return
        verifyWorkstation(context, installing)
        val marker=android.util.AtomicFile(stamp)
        val output=marker.startWrite()
        try{output.write(expected.toByteArray());marker.finishWrite(output)}catch(e:Exception){marker.failWrite(output);throw e}
    }

    fun prepareAgentScripts(context:Context) { check(installed(context)); installFoundationScripts(context) }

    private fun foundationScriptCurrent(context: Context, name: String, target: File): Boolean = runCatching {
        val path = target.toPath()
        if (!Files.isRegularFile(path, java.nio.file.LinkOption.NOFOLLOW_LINKS)) return@runCatching false
        val stat = android.system.Os.lstat(target.absolutePath)
        if ((stat.st_mode and 0xFFF) != 0x16D) return@runCatching false
        context.assets.open("cortex-foundation/$name").use { expected ->
            Files.newInputStream(path, java.nio.file.LinkOption.NOFOLLOW_LINKS).use { actual ->
                FoundationScriptContent.matches(expected, actual)
            }
        }
    }.getOrDefault(false)

    @Synchronized
    private fun installFoundationScripts(context: Context) {
        val root = Environment.getCortexRoot(context).canonicalFile
        val dir = File(root, "usr/local/bin").canonicalFile
        check(dir.path.startsWith(root.path + "/") && (dir.isDirectory || dir.mkdirs()))
        CortexRetiredAgent.removeFrom(root)
        for (name in listOf("aksara_approval_decision.py", "aksara-workspace", "aksara-signature-terminal", "aksara_process_capture.py", "aksara_agent_protocol.py", "aksara_agent_workloads.py", "aksara_binary_transaction.py", "aksara_opencode_bridge.py", "aksara-agent-verify.py", "aksara-resilience", "aksara-acceptance.py", "aksara-supervisor.py", "aksara-command-evidence", "aksara-doctor", "aksara-browser", "aksara-agents", "aksara-workstation", "aksara-pkg", "aksara-capabilities", "aksara-setup-storage", "aksara-native", "aksara-doctor-functional", "go", "gh")) {
            val target = File(dir,name)
            // Recheck immutable content and guest-readable executable mode on every
            // preparation. Never trust a stale installation marker or a symlink.
            if (foundationScriptCurrent(context, name, target)) continue
            val temp = File.createTempFile(".aksara-", ".tmp",dir)
            try {
                context.assets.open("cortex-foundation/$name").use { input -> temp.outputStream().use { input.copyTo(it) } }
                // Scripts are immutable runtime assets. 0555 avoids the
                // owner-only 0700 mode that breaks gh/Go child-process launches
                // when the guest identity differs from the Android file owner.
                android.system.Os.chmod(temp.absolutePath, 0x16D)
                try {
                    Files.move(temp.toPath(),target.toPath(),java.nio.file.StandardCopyOption.ATOMIC_MOVE,java.nio.file.StandardCopyOption.REPLACE_EXISTING)
                } catch (_: java.nio.file.AtomicMoveNotSupportedException) {
                    Files.move(temp.toPath(),target.toPath(),java.nio.file.StandardCopyOption.REPLACE_EXISTING)
                }
            } finally { temp.delete() }
        }
        // Keep gh's Go executable lookup stable on both fresh and upgraded rootfs installs.
        // The absolute target is resolved inside the Ubuntu guest, not Android's host filesystem.
        val git = File(dir,"git")
        if (!git.exists() && !Files.isSymbolicLink(git.toPath())) {
            Files.createSymbolicLink(git.toPath(), File("/usr/bin/git").toPath())
        }
        val opener = File(dir,"xdg-open")
        if (!opener.exists() && !Files.isSymbolicLink(opener.toPath())) {
            Files.createSymbolicLink(opener.toPath(),File("aksara-browser").toPath())
        }
    }

    // Foreground UI consumes only a bounded HTTP(S) request. No intent URI or shell eval.
    fun takeBrowserRequest(context: Context): String? {
        val root = Environment.getCortexRoot(context).canonicalFile
        val request = File(root,"tmp/aksara-browser-request")
        if (!request.isFile || Files.isSymbolicLink(request.toPath()) ||
            !request.canonicalPath.startsWith(root.path + "/") || request.length()>4096L) return null
        val value = runCatching { Files.newInputStream(request.toPath(), java.nio.file.LinkOption.NOFOLLOW_LINKS).use { it.readNBytes(4096).toString(Charsets.UTF_8).trim() } }.getOrNull()
        request.delete()
        val url = value ?: return null
        val uri = Uri.parse(url)
        return url.takeIf { uri.scheme in setOf("https","http") && !uri.host.isNullOrBlank() && uri.userInfo==null && url.none { it.isISOControl() } }
    }

    /** SAF import: private home, sanitized name, bounded copy; no broad storage grant. */
    suspend fun importFile(context: Context, uri: Uri): String = withContext(Dispatchers.IO) {
        check(installed(context))
        val base = home(context).canonicalFile
        val dir = File(base, "aksara-imports")
        check(!Files.isSymbolicLink(dir.toPath()) && (dir.isDirectory || dir.mkdirs()))
        check(dir.canonicalFile.parentFile == base)
        val display = context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { if (it.moveToFirst()) it.getString(0) else null }
        val name = LinuxFileNames.safeName(display)
        val temp = File.createTempFile(".import-", ".part", dir)
        try {
            context.contentResolver.openInputStream(uri)!!.use { input ->
                temp.outputStream().use { out ->
                    val bytes = ByteArray(65536)
                    while (true) {
                        val n = input.read(bytes)
                        if (n < 0) break
                        out.write(bytes, 0, n)
                    }
                }
            }
            var i = 0
            var dest = File(dir, name)
            while (Files.exists(dest.toPath(), java.nio.file.LinkOption.NOFOLLOW_LINKS)) {
                check(++i <= 999)
                dest = File(dir, LinuxFileNames.numbered(name, i))
            }
            Files.move(temp.toPath(), dest.toPath())
            "Import: /home/aksara-imports/" + dest.name
        } finally { temp.delete() }
    }

    private const val maxDirectoryEntries = 500
    data class StorageEntry(val name: String, val relative: String, val directory: Boolean, val bytes: Long, val modified: Long)
    data class StorageListing(val entries: List<StorageEntry>, val truncated: Boolean)

    // Keep the browser and the export action on the same policy. Never follow symlinks
    // or expose hidden application state / Git credentials through this convenience UI.
    internal fun privateStorageName(name: String): Boolean {
        val n = name.lowercase(java.util.Locale.ROOT)
        return n.startsWith(".") || n in setOf("credentials","credentials.json","auth.json","id_rsa","id_ed25519","secrets","secrets.json") ||
            n.endsWith(".pem") || n.endsWith(".key") || n.endsWith(".p12") || n.endsWith(".pfx")
    }

    private fun storagePath(context: Context, relative: String): File {
        check(installed(context)) { NOT_INSTALLED }
        val base = home(context).canonicalFile
        val clean = relative.removePrefix("/home/")
        if (clean.isEmpty()) return base
        val parts = clean.split('/')
        check(parts.all { it.isNotBlank() && !privateStorageName(it) && it != ".." }) { "This storage path is not allowed." }
        var current = base
        for (part in parts) {
            current = File(current, part)
            check(!Files.isSymbolicLink(current.toPath())) { "Symbolic links cannot be opened from Storage." }
        }
        val canonical = current.canonicalFile
        check(canonical.path.startsWith(base.path + "/")) { "The file is outside the Ubuntu home directory." }
        return canonical
    }

    suspend fun listStorage(context: Context, relative: String): StorageListing = withContext(Dispatchers.IO) {
        val dir = storagePath(context, relative)
        check(dir.isDirectory) { "Folder not found." }
        val entries = mutableListOf<StorageEntry>()
        var truncated = false
        Files.newDirectoryStream(dir.toPath()).use { stream ->
            for (path in stream) {
                val name = path.fileName.toString()
                if (privateStorageName(name) || Files.isSymbolicLink(path)) continue
                val directory = Files.isDirectory(path, java.nio.file.LinkOption.NOFOLLOW_LINKS)
                if (!directory && !Files.isRegularFile(path, java.nio.file.LinkOption.NOFOLLOW_LINKS)) continue
                if (entries.size >= maxDirectoryEntries) { truncated = true; break }
                val file = path.toFile()
                val child = if (relative.isEmpty()) name else "$relative/$name"
                entries.add(StorageEntry(name, child, directory, if (directory) 0L else file.length(), file.lastModified()))
            }
        }
        StorageListing(entries.sortedWith(compareBy<StorageEntry> { !it.directory }.thenBy { it.name.lowercase(java.util.Locale.ROOT) }), truncated)
    }

    fun exportSource(context: Context, relative: String): File {
        val file = storagePath(context, relative)
        check(file.isFile) { "Invalid file." }
        return file
    }

    suspend fun exportFile(context: Context, relative: String, uri: Uri) = withContext(Dispatchers.IO) {
        val file = exportSource(context, relative)
        // NOFOLLOW_LINKS also rejects a last-component symlink swapped in after listing.
        Files.newInputStream(file.toPath(), java.nio.file.LinkOption.NOFOLLOW_LINKS).use { input ->
            val output = context.contentResolver.openOutputStream(uri, "w") ?: error("The destination cannot be opened.")
            output.use {
                val buffer = ByteArray(65536)
                while (true) {
                    val n = input.read(buffer)
                    if (n < 0) break
                    it.write(buffer, 0, n)
                }
            }
        }
    }
}
