package my.aksara.nativeapp.core.linux

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.cortex.terminal.runtime.BootstrapManager
import org.cortex.terminal.runtime.Environment
import org.cortex.terminal.runtime.DevPackages
import java.io.File
import java.nio.file.Files
import java.util.concurrent.TimeUnit

/** A separate runtime. Never aliases the Kali rootfs or tells the legacy agent it is installed. */
internal object CortexPreviewRuntime {
    const val sourceRevision = "8f0c2c9408738c95c31bb5fcf73a4d419f15b054"
    const val packageCommand = "sudo apt-get update && sudo apt-get install --no-remove -y git gh openssh-client python3 python3-venv python3-pip nodejs npm build-essential cmake make rustc cargo golang-go ffmpeg curl wget nano vim tmux htop dnsutils"
    const val doctorCommand = "cat /etc/os-release; uname -m; for p in apt git gh ssh python3 node npm gcc g++ cmake make rustc cargo go ffmpeg curl wget nano vim tmux htop; do command -v \$p || printf 'Missing: %s\\n' \$p; done"
    private val installLock = Any()

    fun home(context: Context): File = Environment.getHomeDir(context)
    fun runner(context: Context) = File(context.applicationInfo.nativeLibraryDir, "libcortex-exec.so")
    fun available(context: Context) = android.os.Process.is64Bit() &&
        android.os.Build.SUPPORTED_ABIS.contains("arm64-v8a") &&
        runner(context).isFile && BootstrapManager.findBootstrapAsset(context) == "bootstrap-arm64.tar.zst"
    fun installed(context: Context) = available(context) && BootstrapManager.isBootstrapInstalled(context)

    fun install(context: Context, progress: (Int) -> Unit) = synchronized(installLock) {
        check(available(context)) { "Cortex ARM64 payload tidak tersedia." }
        if (!installed(context)) {
            check(BootstrapManager.installBootstrapFromAssets(context, progress)) { "Bootstrap Ubuntu gagal." }
        }
        BootstrapManager.initializeFileSystem(context)
        verifyShell(context)
    }

    fun shell(context: Context): File {
        check(installed(context)) { "Ubuntu belum dipasang." }
        val root = Environment.getCortexRoot(context).canonicalFile
        val shell = File(BootstrapManager.getInitialShellCommand(context)).canonicalFile
        check(shell.isFile && shell.path.startsWith(root.path + "/")) { "Ubuntu shell tidak sah; Android fallback disekat." }
        return shell
    }

    // Use the same ld.so --argv0 <name> <program> launch contract as upstream cortex-pty.
    // The runner maps the loader itself, avoiding direct exec from writable app data.
    private fun loader(context: Context): File {
        val root = Environment.getCortexRoot(context).canonicalFile
        val candidates = listOf("usr/lib/aarch64-linux-gnu/ld-linux-aarch64.so.1",
            "usr/lib/aarch64-linux-gnu/ld-2.43.so", "lib/ld-linux-aarch64.so.1",
            "lib/aarch64-linux-gnu/ld-linux-aarch64.so.1", "usr/lib/ld-linux-aarch64.so.1")
        return candidates.asSequence().map { File(root, it).canonicalFile }
            .firstOrNull { it.isFile && it.path.startsWith(root.path + "/") }
            ?: error("Cortex doctor: Ubuntu glibc loader tidak ditemui.")
    }

    fun argv(context: Context, vararg args: String): Array<String> {
        val target = shell(context)
        return arrayOf(loader(context).absolutePath, "--argv0", target.name, target.absolutePath, *args)
    }

    fun env(context: Context): Array<String> = Environment.buildEnvironment(context)
        .filterNot { it.startsWith("CORTEX_EXEC_BIN=") }.toTypedArray() +
        arrayOf("CORTEX_EXEC_BIN=" + loader(context).absolutePath)

    /** Upstream overlay registers real matching glibc development files without unholding libc6. */
    private fun ensureDeveloperOverlay(context: Context): Boolean {
        val root = Environment.getCortexRoot(context)
        BootstrapManager.ensureDevPackages(context, root)
        val status = File(root, "var/lib/dpkg/status").readText()
        return DevPackages.PACKAGES.all { DevPackages.isInstalled(status, it) }
    }

    /** A bounded actual native process, never a static Ready flag. */
    fun verifyShell(context: Context): Boolean {
        // Repair both fresh and existing Ubuntu installations before the shell opens.
        val developerReady = runCatching { ensureDeveloperOverlay(context) }
            .onFailure { android.util.Log.e("AksaraCortex", "Development overlay failed", it) }
            .getOrDefault(false)
        val log = File.createTempFile("cortex-probe-", ".txt", context.cacheDir)
        var child: Process? = null
        try {
            val args = argv(context, "-c",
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
                    output.replace(context.filesDir.absolutePath, "<app-data>").take(650).ifBlank { "Tiada output loader." }
            }
        } finally {
            child?.takeIf { it.isAlive }?.destroyForcibly()
            log.delete()
        }
        return developerReady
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
            var total = 0L
            context.contentResolver.openInputStream(uri)!!.use { input ->
                temp.outputStream().use { out ->
                    val bytes = ByteArray(65536)
                    while (true) {
                        val n = input.read(bytes)
                        if (n < 0) break
                        total += n
                        check(total <= 256L * 1024 * 1024) { "Had import 256 MiB." }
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

    fun exportSource(context: Context, relative: String): File {
        val home = home(context).canonicalFile
        val file = File(home, relative.removePrefix("/home/")).canonicalFile
        check(file.path.startsWith(home.path + "/") && file.isFile && file.length() <= 256L * 1024 * 1024) { "Fail home tidak sah." }
        val parts = file.relativeTo(home).invariantSeparatorsPath.split("/")
        check(parts.none { it in setOf(".ssh", ".gnupg", ".git", ".config", ".netrc", ".git-credentials") }) { "Folder credential tidak boleh dieksport melalui bridge." }
        return file
    }

    suspend fun exportFile(context: Context, relative: String, uri: Uri) = withContext(Dispatchers.IO) {
        val file = exportSource(context, relative)
        context.contentResolver.openOutputStream(uri, "w")!!.use { output -> file.inputStream().use { it.copyTo(output) } }
    }
}
