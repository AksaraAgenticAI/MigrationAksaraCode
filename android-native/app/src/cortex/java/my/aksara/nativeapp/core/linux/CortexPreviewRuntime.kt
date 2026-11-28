package my.aksara.nativeapp.core.linux

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.cortex.terminal.runtime.BootstrapManager
import org.cortex.terminal.runtime.Environment
import java.io.File
import java.nio.file.Files
import java.util.concurrent.TimeUnit

/** A separate runtime. Never aliases the Kali rootfs or tells the legacy agent it is installed. */
internal object CortexPreviewRuntime {
    const val sourceRevision = "8f0c2c9408738c95c31bb5fcf73a4d419f15b054"
    const val packageCommand = "sudo apt update && sudo apt install -y git gh openssh-client python3 python3-venv python3-pip nodejs npm build-essential cmake make rustc cargo golang-go ffmpeg curl wget nano vim tmux htop dnsutils"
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

    fun env(context: Context): Array<String> = Environment.buildEnvironment(context) +
        arrayOf("CORTEX_EXEC_BIN=" + shell(context).absolutePath)

    /** A bounded actual native process, never a static Ready flag. */
    fun verifyShell(context: Context) {
        val executable = shell(context)
        val log = File.createTempFile("cortex-probe-", ".txt", context.cacheDir)
        try {
            val process = ProcessBuilder(runner(context).absolutePath, "-c",
                "test -x /usr/bin/apt && test -n \"\$CORTEX_ROOT\" && grep -q '^ID=ubuntu' /etc/os-release && test \"\$(uname -m)\" = aarch64")
                .directory(home(context)).redirectErrorStream(true).redirectOutput(log).apply {
                    environment().clear()
                    env(context).forEach { value -> environment()[value.substringBefore('=')] = value.substringAfter('=') }
                    environment()["CORTEX_EXEC_BIN"] = executable.absolutePath
                }.start()
            if (!process.waitFor(30, TimeUnit.SECONDS)) {
                process.destroyForcibly()
                error("Cortex doctor: shell probe timeout.")
            }
            check(process.exitValue() == 0) { "Cortex doctor: Ubuntu/ARM64/APT probe gagal (exit " + process.exitValue() + ")." }
        } finally { log.delete() }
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
