package my.aksara.nativeapp.feature.dashboard

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.hazeSource
import kotlinx.coroutines.launch
import my.aksara.nativeapp.core.design.*
import my.aksara.nativeapp.feature.chat.*
import kotlin.math.roundToInt

private val panelRadius=28.dp

/** Main Chat's Dashboard. */
@Composable internal fun DashboardPanel(
    state:ChatState,scroll:LazyGridState,active:Boolean,onClose:()->Unit,onNavigate:(String)->Unit,onNewChat:()->Unit,
    onRestoreSession:(String)->Unit,onPin:suspend(String,Boolean)->Boolean,onRename:suspend(String,String)->Boolean,
    onExportSession:(String?)->Unit,onDeleteSession:suspend(String)->Boolean,
    onSearchMeaning:suspend(String)->List<String> = {emptyList()},onFound:(ChatSearchHit,String)->Unit={hit,_->onRestoreSession(hit.session.startId)}
) {
    // Stream updates change the active reply, not the saved conversation
    // boundaries. Group history once per archive revision; retain exact order.
    val archive=remember(state.archive,state.sessionStarts){ConversationArchiveProjection(state.archive,state.sessionStarts)}
    val currentId=state.messages.firstOrNull()?.id
    val alreadySaved=remember(archive,currentId){archive.contains(currentId)}
    val sessions=remember(archive,state.messages,alreadySaved){archive.withVisible(state.messages,alreadySaved)}
    var actionsFor by rememberSaveable{mutableStateOf<String?>(null)}
    val actionSession=sessions.firstOrNull{it.startId==actionsFor}
    var search by rememberSaveable{mutableStateOf<String?>(null)}
    DashboardFrame(active,onClose,dialogOpen=actionSession!=null,chatPanel=true,dialog={
        if(actionSession!=null)ConversationActionsDialog(actionSession,state.sessionMarks,enabled=state.loaded&&!state.busy,onClose={actionsFor=null},
            onPin=onPin,onRename=onRename,onExport=onExportSession,onDelete=onDeleteSession)
    }) { columns,close->
        val query=search.orEmpty()
        if(query.isNotBlank())ChatSearchResults(query,sessions,state.sessionMarks,state.loaded&&!state.busy,onSearchMeaning){hit->
            onFound(hit,query);close()
        } else DashboardContent(state,sessions,scroll,columns,
            onNavigate=onNavigate,
            onRestore={id->onRestoreSession(id);close()},
            onActions={actionsFor=it})
        // Both actions remain fixed below the scrolling history and search results.
        val newChatLabel=uiLabel("New Chat","Chat Baharu")
        Row(Modifier.fillMaxWidth().padding(horizontal=DashboardLayout.PADDING.dp,vertical=10.dp).testTag("dashboard-footer"),
            horizontalArrangement=Arrangement.spacedBy(10.dp),verticalAlignment=Alignment.CenterVertically){
            DashboardSearchPill(uiLabel("Search Messages","Cari Mesej"),search,{search=it},"dashboard-search",
                Modifier.weight(1f),height=48.dp,restingCentered=false)
            AksaraButton("",onNewChat,Modifier.width(48.dp).testTag("dashboard-new-chat").semantics{contentDescription=newChatLabel},
                icon="new-message",height=48.dp,radius=999.dp,enabled=state.loaded&&!state.busy,contentColor=AksaraUnifiedGlass.primary,dashboardControlSurface=true)
        }
    }
}

/**
 * The Dashboard of either workspace: a glass panel with the live wallpaper beside it. It draws no focus layer, because
 * the wallpaper has to stay sharp; a tap beside the panel, a swipe to the left or back closes it. [content] receives the
 * number of card columns and a function that closes the panel with its motion; [dialog] is drawn over the panel.
 */
@Composable internal fun DashboardFrame(
    active:Boolean,onClose:()->Unit,dialogOpen:Boolean=false,chatPanel:Boolean=false,dialog:@Composable ()->Unit={},
    content:@Composable ColumnScope.(columns:Int,close:()->Unit)->Unit
) {
    val scope=rememberCoroutineScope()
    val motion=aksaraMotionAllowed()
    // 1 is fully off screen, 0 is open.
    val page=LocalFluidPage.current
    val hidden=remember{Animatable(if(motion&&page?.uncovered!=true)1f else 0f)}
    var closing by remember{mutableStateOf(false)}
    // Also when it is opened again on its way out.
    LaunchedEffect(page?.live){if(page?.live!=false){closing=false;if(motion)hidden.animateTo(0f,spring(dampingRatio=.95f,stiffness=420f))else hidden.snapTo(0f)}}
    /** [speed] is that of the finger, in panels a second. */
    fun close(speed:Float=0f) {
        if(closing)return
        closing=true
        scope.launch{
            if(motion){
                // The scene clears while the panel is still leaving.
                if(page!=null)onClose()
                hidden.animateTo(1f,spring(dampingRatio=1f,stiffness=420f,visibilityThreshold=.01f),speed.coerceIn(0f,FluidMotion.FASTEST))
            }
            if(!motion||page==null)onClose()
        }
    }
    val back=fluidityBackProgress(enabled=active&&!dialogOpen,animated=motion,holds=true,onBack={close()})
    val scene=LocalBackdrop.current
    val density=LocalDensity.current
    val flat=aksaraFlatTheme()
    val flatPanel=remember{HazeState()}
    val dialogFocus by aksaraModalFocusProgress(dialogOpen)
    val dialogVisible=dialogOpen||dialogFocus>.001f
    val closeLabel=uiLabel("Close Dashboard","Tutup Papan Pemuka")
    BoxWithConstraints(Modifier.fillMaxSize().testTag("dashboard")) {
        val width=(if(chatPanel)DashboardLayout.chatPanelWidth(maxWidth.value) else DashboardLayout.panelWidth(maxWidth.value)).dp
        val columns=DashboardLayout.columns(width.value,density.fontScale)
        val widthPx=with(density){width.toPx()}
        val drag=rememberDraggableState{delta->
            if(!closing)scope.launch{hidden.snapTo((hidden.value-delta/widthPx).coerceIn(0f,1f))}
        }
        Box(Modifier.fillMaxSize()
            .then(if(flat&&dialogVisible)Modifier.hazeSource(flatPanel) else Modifier)
            .aksaraModalForeground(dialogVisible&&!flat)
            .draggable(drag,Orientation.Horizontal,enabled=active&&!dialogOpen,onDragStopped={velocity->
                val speed=velocity/density.density
                if(DashboardLayout.closes(-hidden.value*widthPx,widthPx,speed))close(-velocity/widthPx)
                else scope.launch{hidden.animateTo(0f,spring(dampingRatio=.9f,stiffness=520f))}
            })) {
            Box(Modifier.fillMaxSize().clickable(remember{MutableInteractionSource()},indication=null,onClickLabel=closeLabel){close()}
                .semantics{contentDescription=closeLabel})
            // The left corners stay outside the window, so the shared glass keeps one uniform radius and rim.
            AksaraGlassSurface(Modifier.offset{IntOffset((-panelRadius.toPx()-(hidden.value+.12f*back.value).coerceAtMost(1f)*(widthPx+1f)).roundToInt(),0)}
                .width(width+panelRadius).fillMaxHeight()
                // Keeps taps on the panel from closing it. Not clickable: that would merge everything inside into one button.
                .pointerInput(Unit){detectTapGestures{}}
                .testTag("dashboard-panel"),
                radius=panelRadius,blur=AksaraModalStyle.blur,role=LiquidGlassRole.Modal,border=Color.Transparent,physics=false,
                // The common material's shell shoulder ends before its cards.
                // No child replaces a displaced parent pixel at a card boundary.
                bevelLimitDp=DashboardLayout.PADDING-2f) {
                Column(Modifier.fillMaxSize().padding(start=panelRadius)
                    .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Start+WindowInsetsSides.Vertical))
                    .padding(top=LocalWorkspaceIslandHeight.current)) {
                    content(columns){close()}
                }
            }
        }
        val dialogScene=if(flat)flatPanel else scene
        val focused=AksaraModalFocusLayer(dialogScene,dialogFocus,Modifier.fillMaxSize())
        if(dialogOpen)CompositionLocalProvider(LocalBackdrop provides dialogScene,LocalFocusedGlassBackdrop provides focused,LocalFluidPages provides null,LocalFluidPage provides null) { dialog() }
    }
}

/**
 * Dashboard scrolling uses the shared progressive edge effect, including behind fixed footer controls.
 */
@Composable internal fun ColumnScope.DashboardScroll(content:@Composable BoxWithConstraintsScope.(ScrollEdge)->Unit) {
    val room=remember{EdgeRoom()}
    val edge=rememberScrollEdge(room,above=LocalWorkspaceIslandHeight.current,topSoft=14.dp,bottomSoft=18.dp,dissolve=52.dp)
    BoxWithConstraints(Modifier.weight(1f).fillMaxWidth().edgeRoom(room)) { content(edge) }
}

@Composable private fun ColumnScope.DashboardContent(
    state:ChatState,sessions:List<ArchivedConversation>,scroll:LazyGridState,columns:Int,
    onNavigate:(String)->Unit,onRestore:(String)->Unit,onActions:(String)->Unit
) {
    val marks=state.sessionMarks
    val byId=remember(sessions){sessions.associateBy{it.startId}}
    val pinned=remember(byId,marks.pinned){marks.pinned.mapNotNull(byId::get)}
    val recent=remember(sessions,marks.pinned){sessions.filterNot{it.startId in marks.pinned}}
    val fullRow:LazyGridItemSpanScope.()->GridItemSpan={GridItemSpan(maxLineSpan)}
    val enabled=state.loaded&&!state.busy
    val currentId=state.messages.firstOrNull()?.id
    val beyond=remember(scroll){scroll.beyond()}
    DashboardScroll { edge->
    LazyVerticalGrid(GridCells.Fixed(columns),Modifier.reachOut(edge.top,edge.bottom).fillMaxSize().scrollEdge(edge,beyond).testTag("dashboard-grid"),state=scroll,
        contentPadding=PaddingValues(start=DashboardLayout.PADDING.dp,end=DashboardLayout.PADDING.dp,top=edge.top+14.dp,bottom=edge.bottom+12.dp),
        horizontalArrangement=Arrangement.spacedBy(DashboardLayout.GAP.dp),verticalArrangement=Arrangement.spacedBy(0.dp)) {
        items(dashboardTools,key={"tool-"+it.route},span={GridItemSpan(maxLineSpan)},contentType={"tool"}){tool->DashboardToolRow(tool){onNavigate(tool.route)}}
        item("tools-divider",span=fullRow){DashboardDivider(Modifier.padding(horizontal=8.dp,vertical=10.dp))}
        if(pinned.isNotEmpty()) {
            item("pinned",span=fullRow){DashboardSection(uiLabel("Pinned","Disemat"),emphasized=true)}
            items(pinned,key={"pinned-"+it.startId},span={GridItemSpan(maxLineSpan)},contentType={"chat"}){session->
                DashboardChatRow(conversationTitle(session,marks),session.messages.any{it.id==currentId},enabled,{onRestore(session.startId)},pinned=true){onActions(session.startId)}
            }
            item("pinned-divider",span=fullRow){DashboardDivider(Modifier.padding(horizontal=8.dp,vertical=10.dp))}
        }
        item("chats",span=fullRow){
            DashboardSection(uiLabel("Chats","Chat"),onMore={onNavigate("memory-session-manager")},emphasized=true)
        }
        if(recent.isEmpty()&&pinned.isEmpty())item("no-chats",span=fullRow){
            AksaraText(uiLabel("No saved chats yet.","Belum ada chat tersimpan."),Modifier.padding(horizontal=4.dp),size=12f,color=AksaraUnifiedGlass.secondary)
        }
        items(recent,key={"chat-"+it.startId},span={GridItemSpan(maxLineSpan)},contentType={"chat"}){session->
            DashboardChatRow(conversationTitle(session,marks),session.messages.any{it.id==currentId},enabled,{onRestore(session.startId)}){onActions(session.startId)}
        }
    }
    }
}

@Composable private fun primaryStyle(fit:Float)=aksaraResolvedTextStyle(16f*fit,20f,600,AksaraUnifiedGlass.primary)

/**
 * One size for every card title: the largest at which each category fits on one line.
 * Each candidate is measured, because the resolved size does not follow the requested one in proportion.
 */
@Composable internal fun dashboardTitleFit(modules:List<DashboardModule>,grid:Dp,columns:Int):Float {
    val density=LocalDensity.current
    val measurer=rememberTextMeasurer(cacheSize=0)
    val styles=titleFits.map{primaryStyle(it)}
    return remember(modules,grid,columns,density,measurer,styles) {
        val width=with(density){DashboardLayout.labelWidth(grid.value,columns).dp.roundToPx()}
        val words=modules.map{it.category}
        titleFits.zip(styles).firstOrNull{(_,style)->
            words.all{measurer.measure(AnnotatedString(it),style,softWrap=false,maxLines=1).size.width<=width}
        }?.first?:titleFits.last()
    }
}
private val titleFits=List(17){1f-it*.025f}

/** Measured with the styles the cards draw with, at the current font scale and language. */
@Composable internal fun dashboardCardHeights(modules:List<DashboardModule>,grid:Dp,columns:Int,fit:Float):List<Dp> {
    val density=LocalDensity.current
    val measurer=rememberTextMeasurer(cacheSize=0)
    val primary=primaryStyle(fit)
    return remember(modules,grid,columns,density,measurer,primary) {
        val width=Constraints(maxWidth=with(density){DashboardLayout.labelWidth(grid.value,columns).dp.roundToPx()})
        fun lines(text:String,style:androidx.compose.ui.text.TextStyle)=
            measurer.measure(AnnotatedString(text),style,overflow=TextOverflow.Ellipsis,maxLines=1,constraints=width).size.height
        DashboardLayout.rowHeights(modules.map{
            with(density){lines(it.category,primary).toDp().value}+DashboardLayout.CARD_CHROME
        },columns).map{it.dp}
    }
}

/** Always one line: the size follows the panel, never the other way round. */
@Composable internal fun DashboardHeading(text:String) {
    BoxWithConstraints(Modifier.fillMaxWidth().padding(start=4.dp,end=4.dp,bottom=6.dp)) {
        val measured=rememberTextMeasurer().measure(AnnotatedString(text),aksaraResolvedTextStyle(22f,28f,650,AksaraUnifiedGlass.primary,family=FluidityTypography.dialog),softWrap=false,maxLines=1).size.width
        val fit=(constraints.maxWidth.toFloat()/measured.coerceAtLeast(1)*.98f).coerceIn(.4f,1f)
        AksaraText(text,Modifier.semantics{heading()},size=22f*fit,line=28f*fit,weight=650,color=AksaraUnifiedGlass.primary,
            family=FluidityTypography.dialog,maxLines=1,softWrap=false)
    }
}

/** The answer to a tap on something that opens: the logo springs up, then the page or app follows. */
private class DashboardLaunch(val logo:Animatable<Float,AnimationVector1D>,val open:()->Unit)

/**
 * A card leaves the Dashboard, so its tap gets the full answer: a sound, a firm click and the logo's spring.
 * The page opens [LAUNCH_MS] later, because it would otherwise cover the card before any of it is seen.
 * With reduced motion nothing moves and nothing waits.
 */
@Composable private fun rememberDashboardLaunch(onClick:()->Unit):DashboardLaunch {
    val context=LocalContext.current
    val view=LocalView.current
    val scope=rememberCoroutineScope()
    val motion=aksaraMotionAllowed()
    val logo=remember{Animatable(1f)}
    val latest by rememberUpdatedState(onClick)
    val opening=remember{booleanArrayOf(false)}
    return DashboardLaunch(logo) {
        if(!opening[0]) {
            AksaraFeedback.play(context,AksaraSound.SWITCH)
            AksaraHaptics.play(view,AksaraHapticEvent.CONFIRM)
            if(!motion)latest() else {
                opening[0]=true
                scope.launch {
                    try {
                        logo.animateTo(1.24f,tween(LAUNCH_MS,easing=FastOutSlowInEasing))
                        latest()
                    } finally { opening[0]=false }
                    logo.animateTo(1f,spring(dampingRatio=.42f,stiffness=420f))
                }
            }
        }
    }
}
private const val LAUNCH_MS=130

@Composable internal fun DashboardCard(module:DashboardModule,height:Dp,fit:Float,selected:Boolean?=null,onClick:()->Unit) {
    val primary=module.category
    val launch=rememberDashboardLaunch(onClick)
    val touch=rememberTouchMotion()
    val context=LocalContext.current
    // A category changes the visible grid in place; it does not launch an app.
    val activate:()->Unit=if(selected==null)launch.open else {
        { if(selected==false){AksaraFeedback.play(context,AksaraSound.SWITCH);onClick()} }
    }
    val selectionTone=if(selected!=null)aksaraMotionColor(if(selected)AksaraThemeState.selectedSurface else Color.Transparent) else Color.Transparent
    AksaraGlassSurface(Modifier.fillMaxWidth().heightIn(min=height)
        .then(touch?.observer ?: Modifier).aksaraMotionClick(hapticFeedback=selected!=null,selected=selected,onClick=activate)
        .then(touch?.tilt ?: Modifier)
        .semantics(mergeDescendants=true){contentDescription=primary}.testTag("dashboard-module-${module.id}"),
        radius=18.dp,role=LiquidGlassRole.Row,border=Color.Transparent,
        surfaceTint=if(AksaraThemeState.isLight) AksaraThemeState.surface else null) {
        if(selected!=null)Box(Modifier.matchParentSize().background(selectionTone).testTag("dashboard-selection-${module.id}"))
        if(touch!=null) Box(Modifier.matchParentSize().then(touch.spotlight))
        Column(Modifier.fillMaxWidth().padding(DashboardLayout.CARD_PADDING.dp)) {
            AksaraText(primary,size=16f*fit,line=20f,weight=600,color=AksaraUnifiedGlass.primary,maxLines=1,overflow=TextOverflow.Ellipsis)
            Spacer(Modifier.height(DashboardLayout.CARD_ICON_GAP.dp))
            Box(Modifier.size(DashboardLayout.CARD_ICON.dp).then(touch?.magnet ?: Modifier).graphicsLayer{scaleX=launch.logo.value;scaleY=launch.logo.value},contentAlignment=Alignment.Center) {
                if(module.artwork!=null)Image(painterResource(module.artwork),null,Modifier.size(DashboardLayout.CARD_ICON.dp),contentScale=ContentScale.Fit)
                else AksaraIcon(module.icon,Modifier.size(22.dp),AksaraUnifiedGlass.primary,navigationInk=true)
            }
        }
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable internal fun ExploreMenu(
    title:String,modules:List<DashboardModule>,onClose:()->Unit,onSelect:(DashboardModule)->Unit
) {
    val options=remember(modules,title){modules.filter{it.category==title}}
    val heading=options.firstOrNull()?.secondary?:title
    AksaraGlassModal(onClose=onClose,preferredHeight=Dp.Unspecified,refinedWallpaperOptics=true) {
        // Distinct semantic row IDs let UIAutomator select an actual foreground
        // destination, never its same-named card behind the modal.
        AksaraModalPages(Modifier.fillMaxWidth().semantics{testTagsAsResourceId=true}.padding(AksaraSpacing.dialogPadding),verticalArrangement=Arrangement.spacedBy(9.dp)) {
            AksaraDialogHeader(heading,onBack=onClose)
            options.forEach { module->
                Row(Modifier.fillMaxWidth().heightIn(min=52.dp).testTag("explore-option-${module.id}")
                    .aksaraBouncyClick{onClose();onSelect(module)}.padding(8.dp),
                    verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                    if(module.artwork!=null)Image(painterResource(module.artwork),null,Modifier.size(DashboardLayout.CARD_ICON.dp),contentScale=ContentScale.Fit)
                    else AksaraIcon(module.icon,Modifier.size(22.dp),AksaraUnifiedGlass.primary,navigationInk=true)
                    AksaraText(module.primary,Modifier.weight(1f),size=15f,line=20f,weight=600,color=AksaraUnifiedGlass.primary)
                }
            }
        }
    }
}

@Composable internal fun DashboardSection(label:String,emphasized:Boolean=false,onMore:(()->Unit)?=null) {
    Row(Modifier.fillMaxWidth().heightIn(min=40.dp).padding(horizontal=4.dp),verticalAlignment=Alignment.CenterVertically) {
        AksaraText(label,Modifier.weight(1f).semantics{heading()},size=if(emphasized)16f else 12f,line=if(emphasized)20f else 16f,weight=600,color=if(emphasized)AksaraUnifiedGlass.primary else AksaraUnifiedGlass.secondary)
        if(onMore!=null)DashboardMore(uiLabel("Manage sessions","Urus sesi"),onMore)
    }
}

internal data class DashboardTool(val label:String,val icon:String,val route:String)
/** What serves every chat stands above the chats (owner decision 2027-01-01). */
internal val dashboardTools=listOf(DashboardTool("Web Search","globe","web-search-info"),DashboardTool("Connector","attachment-connector","connectors"))

@Composable private fun DashboardToolRow(tool:DashboardTool,onOpen:()->Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min=48.dp).testTag("dashboard-tool-"+tool.route).semantics{role=Role.Button}.aksaraBouncyClick(onClick=onOpen)
        .padding(horizontal=8.dp,vertical=9.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)) {
        AksaraIcon(tool.icon,Modifier.size(22.dp),AksaraUnifiedGlass.primary,navigationInk=true)
        AksaraText(tool.label,size=15f,line=20f,weight=600,color=AksaraUnifiedGlass.primary)
    }
}

@Composable private fun DashboardChatRow(title:String,current:Boolean,enabled:Boolean,onOpen:()->Unit,pinned:Boolean=false,onActions:()->Unit) {
    val selectedTone=aksaraMotionColor(if(current)AksaraThemeState.selectedSurface else Color.Transparent)
    Row(Modifier.fillMaxWidth().heightIn(min=48.dp)
        .background(selectedTone,RoundedCornerShape(14.dp))
        .aksaraMotionCombinedClick(enabled=enabled,onLongClickLabel=uiLabel("Chat actions","Tindakan chat"),onLongClick=onActions,onClick=onOpen)
        .semantics{selected=current}.padding(horizontal=8.dp,vertical=9.dp),verticalAlignment=Alignment.CenterVertically) {
        AksaraText(title,Modifier.weight(1f),size=15f,line=20f,weight=if(current)600 else 500,
            color=AksaraUnifiedGlass.primary,maxLines=1,overflow=TextOverflow.Ellipsis)
        if(pinned)AksaraIcon("pin",Modifier.padding(start=8.dp).size(18.dp),AksaraUnifiedGlass.secondary)
    }
}

@Composable private fun DashboardMore(description:String,onClick:()->Unit,icon:String="more") {
    Box(Modifier.size(40.dp).aksaraBouncyClick(onClick=onClick).semantics{contentDescription=description},contentAlignment=Alignment.Center) {
        AksaraIcon(icon,Modifier.size(18.dp),AksaraUnifiedGlass.secondary)
    }
}

@Composable internal fun DashboardDivider(modifier:Modifier=Modifier) {
    Box(modifier.fillMaxWidth().height(1.dp).background(AksaraUnifiedGlass.secondary.copy(alpha=.16f)))
}
