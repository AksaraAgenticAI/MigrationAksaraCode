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

private data class CortexPackageGroup(val name:String,val packages:List<String>,val command:String)
private val cortexPackageGroups=listOf(
    CortexPackageGroup("Git & Essential",listOf("git","gh","openssh-client","curl","wget","nano"),"git gh openssh-client curl wget nano"),
    CortexPackageGroup("Language Runtime",listOf("python3","python3-venv","python3-pip","nodejs","npm"),"python3 python3-venv python3-pip nodejs npm"),
    CortexPackageGroup("Native Toolchain",listOf("gcc","g++","dpkg-dev","cmake","make","rustc","cargo"),"gcc g++ dpkg-dev cmake make rustc cargo"),
    CortexPackageGroup("Media & Utilities",listOf("ffmpeg","vim","tmux","htop","dnsutils"),"ffmpeg vim tmux htop dnsutils")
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
                versions=CortexPanelProbe.packageAliases(result.lines.mapNotNull { line ->
                    val columns=line.split('\t')
                    if(columns.size==3 && columns[1].trim()=="ii") columns[0] to columns[2] else null
                }.toMap())
                issue=result.exit !in setOf(0,1)
            } catch(e:CancellationException){throw e} catch(_:Exception){issue=true}
        }
    }
    if(runtime!="Ready"){CortexRuntimeRequired(runtime,onRuntimeSetup);return}
    val inventory=versions
    Text(uiLabel("Developer Environment","Persekitaran Pembangun"),color=uiAccent(),fontSize=13.sp,fontFamily=FluidityTypography.heading)
    if(issue) Text(uiLabel("Inventory unavailable. Reopen the dialog to retry.","Inventory tidak tersedia. Buka semula dialog untuk cuba lagi."),color=uiAccent(),fontSize=11.sp)
    if(inventory==null&&!issue) LinearProgressIndicator(modifier=Modifier.fillMaxWidth(),color=uiAccent(),trackColor=AksaraUnifiedGlass.muted.copy(alpha=.22f))
    if(selected==null) {
        for(group in cortexPackageGroups) {
            val count=inventory?.let{m->group.packages.count{it in m}}
            AksaraGlassSurface(Modifier.fillMaxWidth().clickable {selected=group;query=""},radius=13.dp,blur=4.dp,brush=GlassGradient,border=AksaraUnifiedGlass.edge) {
                Row(Modifier.fillMaxWidth().padding(9.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                    AksaraIcon(when(group.name){"Git & Essentials"->"repo-branch";"Language Runtime"->"code";"Native Toolchain"->"toolchain";else->"utilities"},Modifier.size(17.dp),AksaraUnifiedGlass.primary)
                    Column(Modifier.weight(1f)) {
                        Text(group.name,color=uiTextColor(AksaraUnifiedGlass.primary),fontSize=13.sp,fontWeight=FontWeight(AksaraVisualPolicy.opticalWeight(500)))
                    }
                    Text(packageCountLabel(count,group.packages.size),color=if(count==group.packages.size) AksaraUnifiedGlass.ready else AksaraUnifiedGlass.primary,fontSize=11.sp)
                }
            }
        }
        if(inventory==null || cortexPackageGroups.any{g->g.packages.any{inventory?.containsKey(it)!=true}}) CortexModalAction("Install All Developer Tools","package"){command(CortexPreviewRuntime.packageCommand)}
    } else {
        val group=selected!!
        TextButton(onClick={selected=null}){Text(uiLabel("Back to Packages","Kembali ke Pakej"),color=uiAccent())}
        Text(group.name,color=uiAccent(),fontSize=14.sp,fontFamily=FluidityTypography.heading)
        CortexSearchField(query,{query=it})
        group.packages.filter{it.contains(query,true)}.forEach{pkg->
            CortexStatusLine(pkg,inventory?.get(pkg) ?: if(inventory==null) "Checking" else "Missing")
        }
        val missing=group.packages.filter{inventory?.containsKey(it)!=true}
        if(inventory!=null && missing.isNotEmpty()) CortexModalAction("Install Missing Packages","package"){command("sudo apt-get update && sudo apt-get install --no-remove -y "+missing.joinToString(" "))}
    }
}
