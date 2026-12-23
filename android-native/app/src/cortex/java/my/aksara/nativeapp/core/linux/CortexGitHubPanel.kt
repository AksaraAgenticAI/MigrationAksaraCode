package my.aksara.nativeapp.core.linux

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import my.aksara.nativeapp.core.design.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.*

/** Local credential presence is not proof of a successful GitHub network connection. */
@Composable
internal fun CortexHubGitHubStatus(runtime:String):String {
    val context=LocalContext.current
    val resume=CortexResumeTick()
    var status by remember(runtime,resume){mutableStateOf(if(runtime=="Ready")"Checking" else "Not connected")}
    LaunchedEffect(runtime,resume){
        if(runtime=="Ready")try{
            val local=CortexPanelProbe.github(context,false)
            status=when{
                local.lines.any{it=="auth\tConfigured"} -> "Configured"
                local.lines.any{it=="auth\tNot Configured"} -> "Not connected"
                else -> "Unknown"
            }
        }catch(e:CancellationException){throw e}catch(_:Exception){status="Unknown"}
    }
    return uiStatusLabel(status)
}

@Composable
internal fun CortexGitHubPanel(runtime:String,command:(String)->Unit,onRuntimeSetup:()->Unit) {
    val context=LocalContext.current
    var local by remember { mutableStateOf<Map<String,String>>(emptyMap()) }
    var account by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var verify by remember { mutableIntStateOf(0) }
    val resume = CortexResumeTick()
    LaunchedEffect(runtime,resume) {
        local=emptyMap()
        account=null
        if(runtime=="Ready") try {
            local=CortexPanelProbe.github(context,false).lines.mapNotNull{line->line.split('\t',limit=2).takeIf{it.size==2}?.let{it[0] to it[1]}}.toMap()
        } catch(e:CancellationException){throw e} catch(_:Exception){local=mapOf("auth" to "Unknown")}
    }
    LaunchedEffect(verify,runtime) {
        if(verify>0&&runtime=="Ready") {
            busy=true
            try {account=CortexPanelProbe.github(context,true).lines.firstOrNull{it.startsWith("account\t")}?.substringAfter('\t') ?: "Verification Failed"}
            catch(e:CancellationException){throw e}catch(_:Exception){account="Verification Failed"}finally{busy=false}
        }
    }
    if(runtime!="Ready"){CortexRuntimeRequired(runtime,onRuntimeSetup);return}
    Text(uiLabel("Connection Status","Status Sambungan"),color=uiAccent(),fontSize=13.sp,fontFamily=FluidityTypography.heading)
    for((key,label) in listOf("git" to "Git Runtime","gh" to "GitHub CLI","auth" to "Authentication","helper" to "Credential Helper","ssh" to "SSH Client")) {
        val value=local[key] ?: "Checking"
        CortexStatusLine(label,value)
    }
    account?.let{CortexStatusLine("GitHub Account",it,if(it=="Verification Failed") AksaraSemanticColour.error else AksaraUnifiedGlass.primary)}
    if(local["gh"]=="Missing") CortexModalAction("Install GitHub CLI","package"){command("sudo apt-get update && sudo apt-get install --no-remove -y gh git")}
    if(local["gh"]=="Detected"&&local["auth"]=="Not Configured") CortexModalAction("Connect GitHub","key"){command("PATH=/usr/local/bin:/usr/bin:/bin gh auth login --hostname github.com --web --git-protocol https")}
    if(local["auth"]=="Configured"&&local["helper"]!="Configured") CortexModalAction("Setup Git Credentials","settings"){command(CortexPreviewRuntime.credentialCommand)}
    if(local["git"]=="Detected") {
        CortexModalAction("Open Projects Folder","cortex-folder") {
            command("mkdir -p \"\$HOME/projects\" && cd \"\$HOME/projects\" && printf 'Projects: %s\\n' \"\$PWD\"")
        }
        CortexModalAction("Trust Current Repository","shield"){command(CortexPreviewRuntime.trustCommand)}
    }
    if(local["auth"]=="Configured") {
        TextButton(enabled=!busy,onClick={verify++}){Text(if(busy)"Verifying…" else "Verify Connection",color=uiAccent())}
        CortexModalAction("Logout GitHub","arrow-right"){command("gh auth logout --hostname github.com")}
    }
}
