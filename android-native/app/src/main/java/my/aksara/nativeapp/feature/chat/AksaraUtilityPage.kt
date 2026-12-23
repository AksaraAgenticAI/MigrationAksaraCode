package my.aksara.nativeapp.feature.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import my.aksara.nativeapp.core.design.*

private data class HubTool(val title:String,val description:String,val icon:String,val route:String)
private val tools=listOf(
    HubTool("Explorer","Workspace & fail","file-text","explorer"),
    HubTool("System Monitor","Runtime & resources","network","monitor"),
    HubTool("Deep Research","Kajian & sumber","research","research"),
    HubTool("Media Engine","FFmpeg","video","media"),
    HubTool("Aksara Linux Cortex","Native ELF Loader · Ubuntu ARM64","terminal","linux-observe"),
)
/** Routes of retired applications; reaching one (stale deep link, old state) closes the overlay. */
internal val RetiredMediaRoutes=setOf("music-player","video-editor")

/** One independently navigable page per native capability. Header is fixed;
 * scrollable tool content never expands the Settings directory. */
@Composable
internal fun AksaraUtilityPage(route:String,state:ChatState,onBack:()->Unit,onClose:()->Unit,onNavigate:(String)->Unit){
    val tool=tools.firstOrNull{it.route==route}?:if(route=="studio-observe")HubTool("Studio","Creative Intelligence","image",route)else return
    var workspace by remember(route){mutableStateOf(false)}
    fluidityBackProgress(enabled=true,animated=aksaraMotionAllowed()){if(workspace)workspace=false else onBack()}
    Box(Modifier.fillMaxSize().background(AksaraThemeState.background.copy(alpha=.82f)).safeDrawingPadding().padding(9.dp)){
        AksaraGlassSurface(Modifier.fillMaxSize(),radius=20.dp,blur=8.dp,border=AksaraModalStyle.border){
            Column(Modifier.fillMaxSize().padding(14.dp)){
                AksaraDialogHeader(tool.title,onBack={if(workspace)workspace=false else onBack()},size=18f)
                Spacer(Modifier.height(14.dp))
                key(route){
                    AksaraModalPages(Modifier.weight(1f).fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(8.dp)){
                        if(!workspace){
                            AksaraModuleObservatory(route,state)
                            when(route){
                                "monitor"->AksaraSystemMonitor(state)
                                "linux-observe"->AksaraButton(uiLabel("Open terminal","Buka terminal"),{onNavigate("linux-page")},Modifier.fillMaxWidth(),height=38.dp)
                                "studio-observe"->AksaraButton(uiLabel("Open Studio","Buka Studio"),{onNavigate("studio")},Modifier.fillMaxWidth(),height=38.dp)
                                else->AksaraButton(when(route){"explorer"->uiLabel("Open workspace","Buka workspace");"research"->uiLabel("Open research","Buka ruang kajian");else->uiLabel("Open media workspace","Buka ruang media")},{workspace=true},Modifier.fillMaxWidth(),height=38.dp)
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
