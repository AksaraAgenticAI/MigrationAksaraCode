package my.aksara.nativeapp.feature.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import my.aksara.nativeapp.core.design.*

private data class HubTool(val title:String,val description:String,val icon:String,val route:String)
private val tools=listOf(
    HubTool("Explorer","Workspace & fail","file-text","explorer"),
    HubTool("System Monitor","Runtime & resources","network","monitor"),
    HubTool("Deep Research","Kajian & sumber","research","research"),
    HubTool("Media Engine","FFmpeg","video","media"),
    HubTool(if(my.aksara.nativeapp.BuildConfig.CORTEX_PREVIEW) "Aksara Linux Cortex" else "Aksara Kali Linux",if(my.aksara.nativeapp.BuildConfig.CORTEX_PREVIEW) "Native ELF Loader · Ubuntu ARM64" else "Rootless · on-demand","terminal","linux-observe"),
)
/** Hub is a launcher only; technical tools live in Settings. */
internal data class HubDestination(val title:String,val description:String,val icon:String,val route:String)
internal val AksaraHubDestinations=listOf(

    HubDestination("Browser","Shared web browser","globe","browser"),
    HubDestination("Literature","Prose, classics and philosophical literature","novel","literary-notice"),
    HubDestination("Music Player","","audio","music-player"),
    HubDestination("Video Editor","","video","video-editor"),
    HubDestination("Image Generation","FLUX · Cloudflare Workers AI","image","studio")
)

/** Use the exact Settings shell and directory cards instead of stretching tiles. */
@Composable internal fun AksaraHub(onClose:()->Unit,onNavigate:(String)->Unit){
    AksaraGlassModal(onClose=onClose,preferredHeight=androidx.compose.ui.unit.Dp.Unspecified,refinedWallpaperOptics=true){
        Box(Modifier.fillMaxWidth().padding(AksaraSpacing.dialogPadding)){
            AksaraModalPages(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(6.dp),enabled=false){
                AksaraDialogHeader("Aksara HUB",onClose)
                Spacer(Modifier.height(10.dp))
                AksaraSettingsCluster {
                    AksaraHubDestinations.forEach{destination->
                        val label=if(destination.route=="external-home")uiLabel("Main Website","Laman Utama") else destination.title
                        val artwork=when(destination.route){
                            "browser"->"browser"
                            "literary-notice"->"sastera"
                            "music-player"->"music-player"
                            "video-editor"->"video-editor"
                            "studio"->"image-generation"
                            else->destination.icon
                        }
                        AksaraSettingsRow(label,artwork,{onNavigate(destination.route)},iconColor=AksaraUnifiedGlass.primary,navigationInk=true)
                    }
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
