package my.aksara.nativeapp.feature.dashboard

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.hazeSource
import kotlinx.coroutines.launch
import my.aksara.nativeapp.core.design.*
import my.aksara.nativeapp.feature.chat.*
import kotlin.math.roundToInt

private val panelRadius=28.dp

/**
 * The Dashboard: a glass panel over Main Chat with the live wallpaper beside it. It draws no focus layer, because the
 * wallpaper has to stay sharp; a tap beside the panel, a swipe to the left or back closes it.
 */
@Composable internal fun DashboardPanel(
    state:ChatState,scroll:LazyGridState,active:Boolean,onClose:()->Unit,onNavigate:(String)->Unit,onNewChat:()->Unit,
    onRestoreSession:(String)->Unit,onPin:suspend(String,Boolean)->Boolean,onRename:suspend(String,String)->Boolean,
    onExportSession:(String?)->Unit,onDeleteSession:suspend(String)->Boolean
) {
    val context=LocalContext.current
    val scope=rememberCoroutineScope()
    val motion=aksaraMotionAllowed()
    val sessions=remember(state.archive,state.sessionStarts,state.messages){conversationList(state)}
    var actionsFor by rememberSaveable{mutableStateOf<String?>(null)}
    val actionSession=sessions.firstOrNull{it.startId==actionsFor}
    // 1 is fully off screen, 0 is open.
    val hidden=remember{Animatable(if(motion)1f else 0f)}
    LaunchedEffect(Unit){hidden.animateTo(0f,spring(dampingRatio=.95f,stiffness=420f))}
    var closing by remember{mutableStateOf(false)}
    fun close() {
        if(closing)return
        closing=true
        scope.launch{
            if(motion)hidden.animateTo(1f,tween(AksaraMotionTokens.entranceMs))
            onClose()
        }
    }
    val back=fluidityBackProgress(enabled=active&&actionSession==null,animated=motion,onBack={close()})
    val scene=LocalBackdrop.current
    val density=LocalDensity.current
    val flat=aksaraFlatTheme()
    val flatPanel=remember{HazeState()}
    val dialogFocus by aksaraModalFocusProgress(actionSession!=null)
    val dialogVisible=actionSession!=null||dialogFocus>.001f
    val closeLabel=uiLabel("Close Dashboard","Tutup Papan Pemuka")
    BoxWithConstraints(Modifier.fillMaxSize().testTag("dashboard")) {
        val width=DashboardLayout.panelWidth(maxWidth.value).dp
        val columns=DashboardLayout.columns(width.value,density.fontScale)
        val widthPx=with(density){width.toPx()}
        val drag=rememberDraggableState{delta->
            if(!closing)scope.launch{hidden.snapTo((hidden.value-delta/widthPx).coerceIn(0f,1f))}
        }
        Box(Modifier.fillMaxSize()
            .then(if(flat&&dialogVisible)Modifier.hazeSource(flatPanel) else Modifier)
            .aksaraModalForeground(dialogVisible&&!flat)
            .draggable(drag,Orientation.Horizontal,enabled=active&&actionSession==null,onDragStopped={velocity->
                val speed=velocity/density.density
                if(DashboardLayout.closes(-hidden.value*widthPx,widthPx,speed))close()
                else scope.launch{hidden.animateTo(0f,spring(dampingRatio=.9f,stiffness=520f))}
            })) {
            Box(Modifier.fillMaxSize().clickable(remember{MutableInteractionSource()},indication=null,onClickLabel=closeLabel){close()}
                .semantics{contentDescription=closeLabel})
            // The left corners stay outside the window, so the shared glass keeps one uniform radius and rim.
            AksaraGlassSurface(Modifier.offset{IntOffset((-panelRadius.toPx()-(hidden.value+.12f*back.value).coerceAtMost(1f)*(widthPx+1f)).roundToInt(),0)}
                .width(width+panelRadius).fillMaxHeight()
                .clickable(remember{MutableInteractionSource()},indication=null){}
                .testTag("dashboard-panel"),
                radius=panelRadius,blur=AksaraModalStyle.blur,role=LiquidGlassRole.Modal,border=Color.Transparent,physics=false) {
                Column(Modifier.fillMaxSize().padding(start=panelRadius)
                    .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Start+WindowInsetsSides.Vertical))
                    .padding(top=LocalWorkspaceIslandHeight.current)) {
                    DashboardContent(state,sessions,scroll,columns,Modifier.weight(1f),
                        onNavigate=onNavigate,
                        onRestore={id->onRestoreSession(id);close()},
                        onActions={actionsFor=it})
                    DashboardDivider(Modifier.padding(horizontal=DashboardLayout.PADDING.dp))
                    AksaraButton(uiLabel("New Chat","Chat Baharu"),onNewChat,
                        Modifier.fillMaxWidth().padding(horizontal=DashboardLayout.PADDING.dp,vertical=10.dp).testTag("dashboard-new-chat"),
                        icon="new-message",height=46.dp,size=13f,radius=999.dp,enabled=state.loaded&&!state.busy,contentColor=AksaraUnifiedGlass.primary)
                }
            }
        }
        val dialogScene=if(flat)flatPanel else scene
        AksaraModalFocusLayer(dialogScene,dialogFocus,Modifier.fillMaxSize())
        if(actionSession!=null)CompositionLocalProvider(LocalBackdrop provides dialogScene) {
            ConversationActionsDialog(actionSession,state.sessionMarks,enabled=state.loaded&&!state.busy,onClose={actionsFor=null},
                onPin=onPin,onRename=onRename,onExport=onExportSession,onDelete=onDeleteSession)
        }
    }
}

@Composable private fun DashboardContent(
    state:ChatState,sessions:List<ArchivedConversation>,scroll:LazyGridState,columns:Int,modifier:Modifier,
    onNavigate:(String)->Unit,onRestore:(String)->Unit,onActions:(String)->Unit
) {
    val context=LocalContext.current
    val modules=remember(context){availableModules(DashboardModules.all){moduleResolves(context,it)}}
    val marks=state.sessionMarks
    val byId=remember(sessions){sessions.associateBy{it.startId}}
    val pinned=remember(byId,marks.pinned){marks.pinned.mapNotNull(byId::get)}
    val recent=remember(sessions,marks.pinned){sessions.filterNot{it.startId in marks.pinned}}
    val fullRow:LazyGridItemSpanScope.()->GridItemSpan={GridItemSpan(maxLineSpan)}
    val enabled=state.loaded&&!state.busy
    val currentId=state.messages.firstOrNull()?.id
    LazyVerticalGrid(GridCells.Fixed(columns),modifier.fillMaxWidth().testTag("dashboard-grid"),state=scroll,
        contentPadding=PaddingValues(start=DashboardLayout.PADDING.dp,end=DashboardLayout.PADDING.dp,top=14.dp,bottom=12.dp),
        horizontalArrangement=Arrangement.spacedBy(DashboardLayout.GAP.dp),verticalArrangement=Arrangement.spacedBy(DashboardLayout.GAP.dp)) {
        item("heading",span=fullRow){DashboardHeading()}
        items(modules,key={"module-"+it.id},contentType={"module"}){module->
            DashboardCard(module){
                if(module.route!=null)onNavigate(module.route)
                else module.activity?.let{name->
                    // The class resolved when the grid was built; a failure here means the module refused to start.
                    runCatching{context.startActivity(moduleIntent(context,name))}
                        .onFailure{android.util.Log.w("AksaraDashboard","Module did not start: ${module.id}",it)}
                }
            }
        }
        item("shortcuts",span=fullRow){
            Column(Modifier.fillMaxWidth().padding(top=6.dp)) {
                DashboardShortcut("Words of Wisdom","react"){onNavigate("quote-library")}
                DashboardShortcut("Puisi Gaya Bebas","novel"){onNavigate("library-shortcut")}
                DashboardShortcut("Beyond the Code","code-module"){onNavigate("beyond-the-code")}
                DashboardDivider(Modifier.padding(top=6.dp))
            }
        }
        if(pinned.isNotEmpty()) {
            item("pinned",span=fullRow){DashboardSection(uiLabel("Pinned","Disemat"))}
            items(pinned,key={"pinned-"+it.startId},span={GridItemSpan(maxLineSpan)},contentType={"chat"}){session->
                DashboardChatRow(conversationTitle(session,marks),session.messages.any{it.id==currentId},enabled,{onRestore(session.startId)}){onActions(session.startId)}
            }
        }
        item("chats",span=fullRow){
            DashboardSection(uiLabel("Chats","Chat"),onMore={onNavigate("memory-session-manager")})
        }
        if(recent.isEmpty()&&pinned.isEmpty())item("no-chats",span=fullRow){
            AksaraText(uiLabel("No saved chats yet.","Belum ada chat tersimpan."),Modifier.padding(horizontal=4.dp),size=12f,color=AksaraUnifiedGlass.secondary)
        }
        items(recent,key={"chat-"+it.startId},span={GridItemSpan(maxLineSpan)},contentType={"chat"}){session->
            DashboardChatRow(conversationTitle(session,marks),session.messages.any{it.id==currentId},enabled,{onRestore(session.startId)}){onActions(session.startId)}
        }
    }
}

/** Always one line: the size follows the panel, never the other way round. */
@Composable private fun DashboardHeading() {
    val text="Explore AKSARA"
    BoxWithConstraints(Modifier.fillMaxWidth().padding(start=4.dp,end=4.dp,bottom=6.dp)) {
        val measured=rememberTextMeasurer().measure(AnnotatedString(text),aksaraResolvedTextStyle(22f,28f,650,AksaraUnifiedGlass.primary,family=FluidityTypography.dialog),softWrap=false,maxLines=1).size.width
        val fit=(constraints.maxWidth.toFloat()/measured.coerceAtLeast(1)*.98f).coerceIn(.4f,1f)
        AksaraText(text,Modifier.semantics{heading()},size=22f*fit,line=28f*fit,weight=650,color=AksaraUnifiedGlass.primary,
            family=FluidityTypography.dialog,maxLines=1,softWrap=false)
    }
}

@Composable private fun DashboardCard(module:DashboardModule,onClick:()->Unit) {
    val primary=uiLabel(module.primary,module.primaryMs)
    val secondary=uiLabel(module.secondary,module.secondaryMs)
    // Two text lines each are reserved at the current font scale, so every card in a row has the same height.
    val height=(60f+72f*LocalDensity.current.fontScale).dp
    AksaraGlassSurface(Modifier.fillMaxWidth().height(height).aksaraBouncyClick(onClick=onClick)
        .semantics(mergeDescendants=true){contentDescription="$primary, $secondary"}.testTag("dashboard-module-${module.id}"),
        radius=18.dp,role=LiquidGlassRole.Row,border=Color.Transparent) {
        Column(Modifier.fillMaxSize().padding(11.dp)) {
            Box(Modifier.size(26.dp),contentAlignment=Alignment.Center) {
                if(module.artwork!=null)Image(painterResource(module.artwork),null,Modifier.size(26.dp),contentScale=ContentScale.Fit)
                else AksaraIcon(module.icon,Modifier.size(24.dp),AksaraUnifiedGlass.primary,navigationInk=true)
            }
            Spacer(Modifier.height(9.dp))
            AksaraText(primary,size=16f,line=20f,weight=600,color=AksaraUnifiedGlass.primary,maxLines=2,overflow=TextOverflow.Ellipsis)
            Spacer(Modifier.height(2.dp))
            AksaraText(secondary,size=12f,line=16f,weight=550,color=AksaraUnifiedGlass.secondary,maxLines=2,overflow=TextOverflow.Ellipsis)
        }
    }
}

@Composable private fun DashboardShortcut(label:String,icon:String,onClick:()->Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min=46.dp).aksaraBouncyClick(onClick=onClick).padding(horizontal=4.dp),
        verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)) {
        AksaraIcon(icon,Modifier.size(20.dp),AksaraUnifiedGlass.primary,navigationInk=true)
        AksaraText(label,Modifier.weight(1f),size=14f,line=19f,weight=550,color=AksaraUnifiedGlass.primary)
    }
}

@Composable private fun DashboardSection(label:String,onMore:(()->Unit)?=null) {
    Row(Modifier.fillMaxWidth().heightIn(min=40.dp).padding(horizontal=4.dp),verticalAlignment=Alignment.CenterVertically) {
        AksaraText(label,Modifier.weight(1f).semantics{heading()},size=12f,line=16f,weight=600,color=AksaraUnifiedGlass.secondary)
        if(onMore!=null)DashboardMore(uiLabel("Manage sessions","Urus sesi"),onMore)
    }
}

@Composable private fun DashboardChatRow(title:String,current:Boolean,enabled:Boolean,onOpen:()->Unit,onActions:()->Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min=44.dp),verticalAlignment=Alignment.CenterVertically) {
        AksaraText(title,Modifier.weight(1f)
            .aksaraMotionCombinedClick(enabled=enabled,onLongClickLabel=uiLabel("Chat actions","Tindakan chat"),onLongClick=onActions,onClick=onOpen)
            .padding(horizontal=4.dp,vertical=11.dp),size=13.5f,line=18f,weight=if(current)650 else 500,
            color=AksaraUnifiedGlass.primary,maxLines=1,overflow=TextOverflow.Ellipsis)
        DashboardMore(uiLabel("Chat actions","Tindakan chat")+": "+title,onActions)
    }
}

@Composable private fun DashboardMore(description:String,onClick:()->Unit) {
    Box(Modifier.size(40.dp).aksaraBouncyClick(onClick=onClick).semantics{contentDescription=description},contentAlignment=Alignment.Center) {
        AksaraIcon("more",Modifier.size(18.dp),AksaraUnifiedGlass.secondary)
    }
}

@Composable private fun DashboardDivider(modifier:Modifier=Modifier) {
    Box(modifier.fillMaxWidth().height(1.dp).background(AksaraUnifiedGlass.secondary.copy(alpha=.16f)))
}
