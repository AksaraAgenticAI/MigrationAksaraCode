package my.aksara.nativeapp.core.linux

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import my.aksara.nativeapp.core.design.AksaraButton
import my.aksara.nativeapp.core.design.AksaraText
import my.aksara.nativeapp.core.design.AksaraUnifiedGlass

@Composable
internal fun CortexGitHubConnectPanel(
    onTerminalCommand: (String) -> Unit,
    onRepoClone: (String) -> Unit
) {
    val context = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    val controller = remember(context) { CortexGitHubController(context) }
    var status by remember { mutableStateOf<CortexGitHubStatus?>(null) }
    var checking by remember { mutableStateOf(false) }
    var repo by remember { mutableStateOf("") }

    suspend fun refresh() {
        checking = true
        status = controller.status()
        checking = false
    }

    LaunchedEffect(Unit) { refresh() }

    Column(
        modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        AksaraText("GitHub", size = 14f, weight = 650)

        val current = status
        if (checking) {
            AksaraText("Checking GitHub authentication…", size = 12f)
        } else if (current != null) {
            AksaraText(current.state, size = 12f, weight = 600)
            if (current.login.isNotBlank()) {
                AksaraText("Account: " + current.login, size = 11f, color = AksaraUnifiedGlass.secondary)
            }
            if (current.detail.isNotBlank()) {
                AksaraText(current.detail, size = 10f, line = 15f, color = AksaraUnifiedGlass.secondary)
            }
        }

        if (current?.state != "Connected") {
            AksaraButton("Connect GitHub", {
                onTerminalCommand("gh auth login --hostname github.com --git-protocol https --web")
                scope.launch { refresh() }
            }, Modifier.fillMaxWidth())
        } else {
            AksaraButton("Disconnect GitHub", {
                onTerminalCommand("gh auth logout --hostname github.com --yes")
                status = CortexGitHubStatus("Disconnected", detail = "Logout command sent")
            }, Modifier.fillMaxWidth())
        }

        AksaraButton("Refresh GitHub Status", {
            scope.launch {
                try { refresh() } catch (e: CancellationException) { throw e } catch (_: Exception) {
                    status = CortexGitHubStatus("Unavailable", detail = "Could not read GitHub status")
                    checking = false
                }
            }
        }, Modifier.fillMaxWidth(), enabled = !checking)

        AksaraText("Repository", size = 12f, weight = 600)
        BasicTextField(
            value = repo,
            onValueChange = { repo = it.take(201) },
            modifier = Modifier.fillMaxWidth().height(44.dp),
            singleLine = true,
            textStyle = TextStyle.Default
        )

        AksaraButton("Clone Repository", {
            val clean = repo.trim()
            if (Regex("[A-Za-z0-9_.-]{1,100}/[A-Za-z0-9_.-]{1,100}").matches(clean)) {
                onRepoClone(clean)
            } else {
                status = CortexGitHubStatus(status?.state ?: "Disconnected", detail = "Use owner/repository")
            }
        }, Modifier.fillMaxWidth(), enabled = repo.trim().isNotBlank())
    }
}
