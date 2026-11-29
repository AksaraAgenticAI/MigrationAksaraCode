package my.aksara.nativeapp.feature.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import my.aksara.nativeapp.core.design.*

private data class HubTool(val title:String,val description:String,val icon:String,val route:String)
private val tools=listOf(
    HubTool("Explorer","Workspace & fail","file-text","explorer"),
    HubTool("System Monitor","Runtime & resources","network","monitor"),
    HubTool("Deep Research","Kajian & sumber","research","research"),
    HubTool("Media Engine","FFmpeg","video","media"),
    HubTool(if(my.aksara.nativeapp.BuildConfig.CORTEX_PREVIEW) "Aksara Linux Cortex" else "Aksara Kali Linux",if(my.aksara.nativeapp.BuildConfig.CORTEX_PREVIEW) "Native ELF Loader · Ubuntu ARM64" else "Rootless · on-demand","terminal","linux-observe"),
    HubTool("Game","Chess & Cahaya vs Gelap","crossed-swords","game-hub")
)
/** Hub is a launcher only; technical tools live in Settings. */
internal data class HubDestination(val title:String,val description:String,val icon:String,val route:String)
internal val AksaraHubDestinations=listOf(
    HubDestination("Laman Utama","Laman web rasmi Shaiful Ridhwan","home","external-home"),
    HubDestination("Novel • Perpustakaan","Prosa, klasik dan sastera falsafah","novel","literary-notice"),
    HubDestination("Studio • Jana Imej","FLUX · Cloudflare Workers AI","image","studio"),
    HubDestination("Game","Stockfish Engine","crossed-swords","game-hub")
)

/** Use the exact Settings shell and directory cards instead of stretching tiles. */
@Composable internal fun AksaraHub(onClose:()->Unit,onNavigate:(String)->Unit){
    AksaraGlassModal(onClose=onClose,preferredHeight=370.dp){
        BoxWithConstraints(Modifier.fillMaxSize().padding(16.dp)){
            AksaraModalPages(Modifier.fillMaxSize(),verticalArrangement=Arrangement.spacedBy(6.dp)){
                Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
                    Column(Modifier.weight(1f)){
                        AksaraText("AKSARA HUB",size=16f,weight=700,family=AksaraTypography.heading)
                        AksaraText("Aplikasi & kreativiti",size=10f,color=AksaraColors.muted)
                    }
                    AksaraButton("×",onClose,Modifier.width(44.dp),height=44.dp,size=20f,radius=13.dp)
                }
                Spacer(Modifier.height(10.dp))
                AksaraHubDestinations.forEach{destination->
                        SettingsGroup(destination.title,destination.description,destination.icon,false,{onNavigate(destination.route)}){}
                    }
            }
        }
    }
}

/** One independently navigable page per native capability. Header is fixed;
 * scrollable tool content never expands the Settings directory. */
@Composable
internal fun AksaraUtilityPage(route:String,state:ChatState,onBack:()->Unit,onClose:()->Unit,onNavigate:(String)->Unit){
    val tool=tools.firstOrNull{it.route==route}?:if(route=="studio-observe")HubTool("Studio Antara","Creative Intelligence","image",route)else return
    var workspace by remember(route){mutableStateOf(false)}
    androidx.activity.compose.BackHandler(workspace){workspace=false}
    Box(Modifier.fillMaxSize().background(Color(6,10,17,205)).safeDrawingPadding().padding(9.dp)){
        AksaraGlassSurface(Modifier.fillMaxSize(),radius=20.dp,blur=8.dp,border=AksaraModalStyle.border){
            Column(Modifier.fillMaxSize().padding(14.dp)){
                Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)){
                    AksaraButton("‹",{if(workspace)workspace=false else onBack()},Modifier.width(42.dp),height=42.dp,size=23f)
                    AksaraIcon(tool.icon,Modifier.size(23.dp),AksaraColors.gold)
                    Column(Modifier.weight(1f)){
                        AksaraText(tool.title,size=18f,weight=700,family=AksaraTypography.heading)
                        AksaraText((if(route in setOf("explorer","monitor","research"))"SETTINGS · " else "AKSARA HUB · ")+tool.description,size=10f,color=AksaraColors.muted)
                    }
                    AksaraButton("×",onClose,Modifier.width(42.dp),height=42.dp,size=21f)
                }
                Spacer(Modifier.height(14.dp))
                key(route){
                    AksaraModalPages(Modifier.weight(1f).fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(8.dp)){
                        if(!workspace){
                            AksaraModuleObservatory(route,state)
                            when(route){
                                "monitor"->AksaraSystemMonitor(state)
                                "linux-observe"->AksaraButton("Buka terminal",{onNavigate("linux-page")},Modifier.fillMaxWidth(),height=38.dp)
                                "studio-observe"->AksaraButton("Buka Studio",{onNavigate("studio")},Modifier.fillMaxWidth(),height=38.dp)
                                else->AksaraButton(when(route){"explorer"->"Buka workspace";"research"->"Buka ruang kajian";else->"Buka ruang media"},{workspace=true},Modifier.fillMaxWidth(),height=38.dp)
                            }
                        }else when(route){
                            "explorer"->AksaraExplorer()
                            "research"->AksaraDeepResearch()
                            "media"->AksaraMediaPanel()
                        }
                        Spacer(Modifier.height(12.dp))
                    }
                }
            }
        }
    }
}
