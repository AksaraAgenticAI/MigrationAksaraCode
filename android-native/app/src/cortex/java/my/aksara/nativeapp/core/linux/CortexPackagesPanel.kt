package my.aksara.nativeapp.core.linux

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import my.aksara.nativeapp.core.design.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.*

internal data class CortexPackageGroup(val name:String,val icon:String,val packages:List<String>)
internal val cortexPackageGroups=listOf(
    CortexPackageGroup("Git & Essential","repo-branch",listOf("git","gh","openssh-client","curl","wget","nano")),
    CortexPackageGroup("Language Runtime","code",listOf("python3","python3-venv","python3-pip","nodejs","npm")),
    CortexPackageGroup("Native Toolchain","toolchain",listOf("gcc","g++","dpkg-dev","cmake","make","rustc","cargo")),
    CortexPackageGroup("Media & Utilities","utilities",listOf("ffmpeg","vim","tmux","htop","dnsutils"))
)

@Composable
internal fun CortexPackagesPanel(runtime:String,command:(String)->Unit,onRuntimeSetup:()->Unit) {
    val context=LocalContext.current
    var versions by remember { mutableStateOf<Map<String,String>?>(null) }
    var selected by remember { mutableStateOf<CortexPackageGroup?>(null) }
    var query by remember { mutableStateOf("") }
    var issue by remember { mutableStateOf(false) }
    val resume = CortexResumeTick()
    LaunchedEffect(runtime,resume) {
        versions=null
        issue=false
        if(runtime=="Ready") {
            try {
                val result=CortexPanelProbe.packages(context)
                versions=CortexPanelProbe.installedPackages(result.lines)
                issue=result.exit !in setOf(0,1)
            } catch(e:CancellationException){throw e} catch(_:Exception){issue=true}
        }
    }
    if(runtime!="Ready"){CortexRuntimeRequired(runtime,onRuntimeSetup);return}
    val inventory=versions
    AksaraText(uiLabel("Developer Environment","Persekitaran Pembangun"),size=13f,weight=600,family=FluidityTypography.heading,color=AksaraUnifiedGlass.primary)
    if(issue) AksaraText(uiLabel("Inventory unavailable. Reopen the dialog to retry.","Inventory tidak tersedia. Buka semula dialog untuk cuba lagi."),size=11f,color=AksaraUnifiedGlass.primary)
    if(inventory==null&&!issue) LinearProgressIndicator(modifier=Modifier.fillMaxWidth(),color=uiTextColor(AksaraUnifiedGlass.primary),trackColor=uiTextColor(AksaraUnifiedGlass.muted).copy(alpha=.22f))
    if(selected==null) {
        for(group in cortexPackageGroups) {
            val count=inventory?.let{m->group.packages.count{it in m}}
            AksaraGlassSurface(Modifier.fillMaxWidth().clickable {selected=group;query=""},radius=13.dp,blur=4.dp,brush=GlassGradient,border=AksaraUnifiedGlass.edge) {
                Row(Modifier.fillMaxWidth().padding(9.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                    AksaraIcon(group.icon,Modifier.size(17.dp),AksaraUnifiedGlass.primary)
                    Column(Modifier.weight(1f)) {
                        AksaraText(group.name,size=13f,weight=500,color=AksaraUnifiedGlass.primary)
                    }
                    AksaraText(packageCountLabel(count,group.packages.size),size=11f,weight=500,color=if(count==group.packages.size) AksaraUnifiedGlass.ready else AksaraUnifiedGlass.primary)
                }
            }
        }
        if(inventory!=null && cortexPackageGroups.any{g->g.packages.any{it !in inventory}}) CortexModalAction("Install All Developer Tools","package"){command(CortexPreviewRuntime.packageCommand)}
    } else {
        val group=selected!!
        TextButton(onClick={selected=null}){AksaraText(uiLabel("Back to Packages","Kembali ke Pakej"),size=14f,weight=500,color=AksaraUnifiedGlass.primary)}
        AksaraText(group.name,size=14f,weight=600,family=FluidityTypography.heading,color=AksaraUnifiedGlass.primary)
        CortexSearchField(query,{query=it})
        group.packages.filter{it.contains(query,true)}.forEach{pkg->
            CortexStatusLine(pkg,inventory?.get(pkg) ?: if(inventory==null) "Checking" else "Missing")
        }
        val missing=group.packages.filter{inventory?.containsKey(it)!=true}
        if(inventory!=null && missing.isNotEmpty()) CortexModalAction("Install Missing Packages","package"){command("sudo apt-get update && sudo apt-get install --no-remove -y "+missing.joinToString(" "))}
    }
}
