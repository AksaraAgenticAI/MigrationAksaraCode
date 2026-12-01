package my.aksara.nativeapp.feature.chat

import androidx.compose.foundation.background
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import my.aksara.nativeapp.core.design.*

internal class WorkspaceNavigation(val navigate:(Int)->Unit) {
    var requestedSlot by mutableStateOf<String?>(null)
        private set
    fun today(){ requestedSlot=null; navigate(0) }
    fun chat(){ requestedSlot=null; navigate(1) }
    fun linux(slot:String?=null) { requestedSlot=slot; navigate(2) }
    fun consumeSlot(){requestedSlot=null}
}
internal val LocalWorkspaceSelection=staticCompositionLocalOf<State<Float>?>{null}
internal val LocalWorkspaceNavigation=staticCompositionLocalOf<WorkspaceNavigation?>{null}

@Composable internal fun AksaraWorkspaceSwitch(linux:Boolean,modifier:Modifier=Modifier) {
    val navigation=LocalWorkspaceNavigation.current
    val focus=LocalFocusManager.current
    val keyboard=LocalSoftwareKeyboardController.current
    // Keep the allocated header slot and its center; narrow only the glass and its hit area.
    Box(modifier,contentAlignment=Alignment.Center) {
    AksaraGlassSurface(Modifier.fillMaxWidth(.88f).height(40.dp),radius=999.dp,blur=1.dp,role=LiquidGlassRole.Floating,border=Color.Transparent,refractionScale=.35f) {
        BoxWithConstraints(Modifier.fillMaxSize().padding(3.dp)) {
        val sharedPosition=LocalWorkspaceSelection.current
        val position by animateFloatAsState(if(linux)1f else 0f,animationSpec=spring(dampingRatio=.88f,stiffness=650f),label="workspace selection")
        val thumbWidth=maxWidth/2
        Box(Modifier.width(thumbWidth).fillMaxHeight().graphicsLayer { translationX=thumbWidth.toPx()*(sharedPosition?.value?:position) }.clip(CircleShape).background(AksaraUnifiedGlass.primary.copy(alpha=.15f)))
        Row(Modifier.fillMaxSize(),verticalAlignment=Alignment.CenterVertically) {
            listOf("Chat","Linux").forEachIndexed { index,label ->
                val selected=(index==1)==linux
                Box(Modifier.weight(1f).fillMaxHeight().clip(CircleShape)
                    .aksaraMotionClick(selected=selected,onClick={
                        if(!selected) {
                            focus.clearFocus(force=true)
                            keyboard?.hide()
                            if(index==0)navigation?.chat() else navigation?.linux()
                        }
                    }),contentAlignment=Alignment.Center) {
                    AksaraText(label,size=12f,weight=500,color=if(selected)AksaraUnifiedGlass.primary else AksaraUnifiedGlass.secondary)
                }
            }
        }
        }
    }
    }
}

@Composable internal fun WorkspaceHeaderIcon(icon:String,label:String,onClick:()->Unit,modifier:Modifier=Modifier) {
    Box(modifier.size(40.dp).clip(CircleShape).aksaraBouncyClick(onClick=onClick)
        .semantics{contentDescription=label},contentAlignment=Alignment.Center) {
        AksaraIcon(icon,Modifier.size(20.dp),AksaraUnifiedGlass.primary)
    }
}

/** Status-only bridge. An open but idle terminal is not a running task. */
internal data class WorkspaceActivity(val label:String,val status:String)
internal val LocalWorkspaceActivity=staticCompositionLocalOf<List<WorkspaceActivity>>{emptyList()}

internal fun activeWorkspaceOperations(chat:ChatState,runtime:NativeRuntimeBus.Snapshot,media:AutonomousMediaService.Snapshot?=null):List<WorkspaceActivity> = buildList {
    if(chat.busy) add(WorkspaceActivity("Chat",ChatResponseLifecycle.label(chat.responsePhase).ifBlank{"Active"}))
    if(media?.state in setOf("queued","running")) add(WorkspaceActivity("Autonomous",media!!.state.replaceFirstChar{it.uppercase()}))
    if(runtime.latest["studio.generate"]?.status=="running")add(WorkspaceActivity("Studio","Generating"))
    for((id,label) in listOf("ubuntu" to "Ubuntu","opencode" to "OpenCode","hermes" to "Hermes")) {
        val status=runtime.latest["cortex.agent."+id]?.status
        if(status in setOf("checking","installing","running","cancelling")) add(WorkspaceActivity(label,status!!.replaceFirstChar{it.uppercase()}))
    }
}

@Composable internal fun WorkspaceLiveActivity(linux:Boolean) {
    val operations=LocalWorkspaceActivity.current.filter { if(linux) it.label in setOf("Chat","Autonomous","Studio") else it.label !in setOf("Chat","Autonomous","Studio") }
    if(operations.isEmpty())return
    val navigation=LocalWorkspaceNavigation.current
    AksaraGlassSurface(Modifier.fillMaxWidth(),radius=18.dp,role=LiquidGlassRole.Row,border=Color.Transparent) {
        Column(Modifier.fillMaxWidth().padding(horizontal=12.dp,vertical=5.dp),verticalArrangement=Arrangement.spacedBy(3.dp)) {
            operations.forEach { operation ->
                Row(Modifier.fillMaxWidth().aksaraBouncyClick { if(linux)navigation?.chat() else navigation?.linux(operation.label.lowercase()) },
                    verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(7.dp)) {
                    AksaraIcon("activity",Modifier.size(16.dp),AksaraUnifiedGlass.primary)
                    AksaraText(operation.label,Modifier.weight(1f),size=11f,weight=500)
                    AksaraText(operation.status,size=11f,color=AksaraUnifiedGlass.secondary)
                }
            }
        }
    }
}
