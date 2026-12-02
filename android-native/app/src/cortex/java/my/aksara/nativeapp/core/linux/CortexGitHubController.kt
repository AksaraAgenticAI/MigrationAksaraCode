package my.aksara.nativeapp.core.linux

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.TimeUnit

internal data class CortexGitHubStatus(
    val state: String,
    val login: String = "",
    val gitProtocol: String = "",
    val detail: String = ""
)

internal object CortexGitHubStatusParser {
    fun parse(output: String, exitCode: Int): CortexGitHubStatus {
        if (exitCode != 0) {
            val detail = output.lineSequence()
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .joinToString(" · ")
                .take(240)
            return CortexGitHubStatus("Disconnected", detail = detail)
        }

        val login = Regex("(?:Logged in to github\\.com account|account) ([^\\s]+)", RegexOption.IGNORE_CASE)
            .find(output)?.groupValues?.get(1)
            .orEmpty()
        val protocol = Regex("Git operations protocol: ([^\\r\\n]+)", RegexOption.IGNORE_CASE)
            .find(output)?.groupValues?.get(1)
            ?.trim().orEmpty()

        return if (login.isNotBlank() || output.contains("Logged in", ignoreCase = true)) {
            CortexGitHubStatus("Connected", login, protocol, output.lineSequence().firstOrNull { it.isNotBlank() }?.trim().orEmpty().take(240))
        } else {
            CortexGitHubStatus("Disconnected", detail = "GitHub auth did not return a verified account")
        }
    }
}

internal class CortexGitHubController(private val context: Context) {
    suspend fun status(): CortexGitHubStatus = withContext(Dispatchers.IO) {
        if (!CortexPreviewRuntime.installed(context)) {
            return@withContext CortexGitHubStatus("Unavailable", detail = "Ubuntu Cortex is not installed")
        }

        val home = CortexPreviewRuntime.home(context)
        val workspace = try {
            CortexAgentRuntime.workspace(context)
        } catch (_: Exception) {
            home
        }

        var process: Process? = null
        var output = ""
        var exitCode = -1
        try {
            val running = CortexAgentRuntime.builder(context, workspace, listOf("gh", "auth", "status", "--hostname", "github.com"))
                .redirectErrorStream(true)
                .start()
            process = running
            running.outputStream.close()
            val completed = running.waitFor(25, TimeUnit.SECONDS)
            if (!completed) {
                running.destroyForcibly()
                return@withContext CortexGitHubStatus("Disconnected", detail = "GitHub auth check timed out")
            }
            exitCode = running.exitValue()
            output = running.inputStream.use { it.readNBytes(16384).toString(Charsets.UTF_8) }
        } catch (_: Exception) {
            return@withContext CortexGitHubStatus("Unavailable", detail = "GitHub CLI is not executable")
        } finally {
            process?.takeIf { it.isAlive }?.destroyForcibly()
        }

        CortexGitHubStatusParser.parse(output, exitCode)
    }

    suspend fun probeRepository(owner: String, repo: String): CortexGitHubStatus = withContext(Dispatchers.IO) {
        val ownerValue = owner.trim()
        val repoValue = repo.trim()
        if (!Regex("[A-Za-z0-9_.-]{1,100}").matches(ownerValue) ||
            !Regex("[A-Za-z0-9_.-]{1,100}").matches(repoValue)
        ) {
            return@withContext CortexGitHubStatus("Disconnected", detail = "Invalid owner or repository")
        }

        val workspace = CortexAgentRuntime.workspace(context)
        val result = CortexAgentRuntime.builder(context, workspace, listOf(
            "gh", "repo", "view", "$ownerValue/$repoValue",
            "--json", "nameWithOwner,visibility,viewerPermission"
        )).start()
        result.outputStream.close()
        val completed = result.waitFor(30, TimeUnit.SECONDS)
        if (!completed) {
            result.destroyForcibly()
            return@withContext CortexGitHubStatus("Disconnected", detail = "Repository check timed out")
        }
        val output = result.inputStream.use { it.readNBytes(16384).toString(Charsets.UTF_8) }
        if (result.exitValue() != 0) {
            CortexGitHubStatus("Disconnected", detail = "Repository is not accessible with the current GitHub account")
        } else {
            CortexGitHubStatus("Connected", detail = output.take(240))
        }
    }
}
