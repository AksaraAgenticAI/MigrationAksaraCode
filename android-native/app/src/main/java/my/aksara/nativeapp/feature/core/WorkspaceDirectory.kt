package my.aksara.nativeapp.feature.core

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.testTag
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.hazeSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import my.aksara.nativeapp.core.design.*
import my.aksara.nativeapp.core.linux.cortexDestinations
import my.aksara.nativeapp.feature.chat.*
import my.aksara.nativeapp.feature.dashboard.*
import my.aksara.nativeapp.feature.graph.*
import my.aksara.nativeapp.feature.writing.PersonaTypewriter

/** Directory roots are lazy; module routes continue to use their existing owners. */
@Composable internal fun WorkspaceDirectory(destination:WorkspaceDestination,state:ChatState=ChatState(),onRefresh:()->Unit={},onMode:(String)->Unit={},
    closeNotes:suspend (String)->List<Triple<String,String,Float>> = {emptyList()}) {
    val navigation=LocalWorkspaceNavigation.current
    val context=LocalContext.current
    val core=destination==WorkspaceDestination.CORE
    var persona by rememberSaveable{mutableStateOf(false)}
    var graph by rememberSaveable{mutableStateOf(false)}
    // Provider details are a child of Core, not a Chat overlay. Leaving Core closes the detail.
    var modelPage by remember{mutableStateOf("")}
    fun backFromModel(){modelPage=AdaptiveMenuRoutes.parent(modelPage)}
    val journal=if(core)rememberOpenSourceJournal() else null
    var licences by remember{mutableStateOf(false)}
    var works by remember{mutableStateOf(false)}
    var openList by remember{mutableStateOf<OpenSourceList?>(null)}
    val ilmu=remember{IlmuCheck()}
    val byok=remember{ByokCheck()}
    var cortex by rememberSaveable{mutableStateOf(false)}
    var category by rememberSaveable{mutableStateOf<String?>(null)}
    val coreCards=remember{listOf(
        DashboardModule("persona","Persona","","heart",route="persona"),
        DashboardModule("dreaming-memory","Dreaming Memory","","dreaming-memory",route="memory")
    )}
    val aksaraModules=remember(context){availableModules(DashboardModules.all){moduleResolves(context,it)}}
    val modules=if(core)coreCards else if(cortex)cortexDestinations else aksaraModules
    val cards=remember(modules){modules.distinctBy{it.category}}
    val margins=aksaraDeviceMargins()
    val coreScroll=rememberLazyGridState()
    val exploreScroll=rememberLazyGridState()
    val cortexScroll=rememberLazyGridState()
    var launchCard by rememberSaveable{mutableStateOf<String?>(null)}
    val grid=when{core->coreScroll;cortex->cortexScroll;else->exploreScroll}
    val density=androidx.compose.ui.platform.LocalDensity.current
    if(!core){
        var returning by remember{mutableStateOf(launchCard)}
        LaunchedEffect(returning,grid,cards){
            val id=returning ?: return@LaunchedEffect
            // Do not observe layoutInfo in composition: it changes on each layout pass.
            snapshotFlow{grid.layoutInfo.viewportSize.height}.first{it>0}
            kotlinx.coroutines.delay(160)
            launchCard=null
            if(grid.isScrollInProgress){returning=null;return@LaunchedEffect}
            val index=cards.indexOfFirst{it.id==id}
            if(index>=0){
                val layout=grid.layoutInfo
                val item=layout.visibleItemsInfo.firstOrNull{it.key==id}
                val inset=with(density){32.dp.roundToPx()}
                if(item==null||item.offset.y<layout.viewportStartOffset||item.offset.y+item.size.height/2>layout.viewportEndOffset-inset)grid.scrollToItem(index)
            }
            returning=null
        }
    }
    BackHandler(enabled=category==null&&openList==null&&!licences&&!works){
        if(modelPage.isNotBlank())backFromModel() else if(persona)persona=false else if(graph)graph=false else navigation?.select(WorkspaceDestination.CHAT)
    }
    // What opens over a directory has the focus of every other window: the directory itself, blurred, and the window sharp.
    val windowOpen=category!=null||openList!=null||licences||works
    val focus=aksaraModalFocusProgress(windowOpen)
    val clearing by remember{derivedStateOf{focus.value>.001f}}
    val focusVisible=windowOpen||clearing
    val flat=aksaraFlatTheme()
    val flatScene=remember{HazeState()}
    // A flat theme blurs the page on its plain ground. Over a wallpaper the page leaves and the wallpaper is blurred.
    val behind=if(flat&&focusVisible)Modifier.hazeSource(flatScene).background(AksaraThemeState.background) else Modifier
    Column(Modifier.fillMaxSize().then(behind).aksaraModalForeground(focusVisible&&!flat).safeDrawingPadding().imePadding().padding(horizontal=margins.horizontal)
        .padding(top=margins.top,bottom=margins.bottom),horizontalAlignment=Alignment.CenterHorizontally){
        if(modelPage.isNotBlank()) {
            AksaraDialogHeader(requireNotNull(AdaptiveMenuRoutes.title(modelPage)),onBack={backFromModel()},closeModal=false,
                onRefresh=adaptiveRefresh(modelPage,state,ilmu,onRefresh,byok))
        }else WorkspaceHeaderRow(bisik=!graph){
            if(persona||graph){
                // Absolute Unified Header (owner decision 2027-01-01): back left,
                // Bisik centre (WorkspaceHeaderRow), Settings right, no title. In Graph he is on the web instead.
                WorkspaceHeaderIcon("arrow-left",uiLabel("Back","Kembali"),{persona=false;graph=false})
                Spacer(Modifier.weight(1f))
                WorkspaceHeaderIcon("settings","Settings",{AksaraFeedback.play(context,AksaraSound.DIALOG_OPEN);navigation?.fromDirectory(destination,"settings")})
            }else{
                WorkspaceHeaderIcon("menu","Dashboard",{AksaraFeedback.play(context,AksaraSound.DASHBOARD);navigation?.fromDirectory(destination,"dashboard")})
                Spacer(Modifier.weight(1f))
                WorkspaceHeaderIcon("settings","Settings",{AksaraFeedback.play(context,AksaraSound.DIALOG_OPEN);navigation?.fromDirectory(destination,"settings")})
            }
        }
        WorkspaceIslandSlot(false)
        if(modelPage.isNotBlank()){
            Box(Modifier.weight(1f).widthIn(max=WorkspaceContentMaxWidth).fillMaxWidth().padding(horizontal=DashboardLayout.PADDING.dp)) {
                AdaptiveAccessContent(state,onRefresh,expandedId=modelPage,onExpandedChange={modelPage=it},ilmu=ilmu,onMode=onMode,byok=byok)
            }
        }else if(persona){
            Box(Modifier.weight(1f).widthIn(max=WorkspaceContentMaxWidth).fillMaxWidth()){PersonaTypewriter(onBack={persona=false})}
        }else if(graph){
            Box(Modifier.weight(1f).widthIn(max=WorkspaceContentMaxWidth).fillMaxWidth()){
                GraphScreen(state,closeNotes,GraphActions(
                    memory={navigation?.fromDirectory(destination,"settings:core-memory")},licences={licences=true},list={openList=it},
                    part={part->
                        val module=dashboardModule(part.module)
                        when{
                            module!=null->openModule(context,module){route->if(route=="today")navigation?.today() else navigation?.fromDirectory(destination,route)}
                            part.route=="chat"->navigation?.select(WorkspaceDestination.CHAT)
                            part.route=="cortex"->navigation?.linux()
                            else->navigation?.fromDirectory(destination,part.route)
                        }
                    }))
            }
        }else{
            if(!core)ExploreCategorySelector(cortex){next->cortex=next;category=null}
            val edgeRoom=remember{EdgeRoom()}
            BoxWithConstraints(Modifier.weight(1f).widthIn(max=WorkspaceContentMaxWidth).fillMaxWidth().edgeRoom(edgeRoom)){
                val columns=if(core)2 else DashboardLayout.columns(maxWidth.value,androidx.compose.ui.platform.LocalDensity.current.fontScale)
                val fit=dashboardTitleFit(cards,maxWidth,columns)
                val heights=dashboardCardHeights(cards,maxWidth,columns,fit)
                val edge=rememberScrollEdge(edgeRoom,above=margins.top,below=margins.bottom,topSoft=14.dp,bottomSoft=18.dp,dissolve=52.dp)
                val beyond=remember(grid){grid.beyond()}
                // Core is refreshed as Today and Crypto are; Explore has nothing to read again.
                val pull=rememberPullRefresh(core){journal?.refresh()}
                LazyVerticalGrid(GridCells.Fixed(columns),modifier=Modifier.reachOut(edge.top,edge.bottom).fillMaxSize().pullToRefresh(pull,core){journal?.refresh()}.scrollEdge(edge,beyond).then(pull.moved).testTag("explore-grid"),state=grid,
                    contentPadding=PaddingValues(start=DashboardLayout.PADDING.dp,end=DashboardLayout.PADDING.dp,top=edge.top+DashboardLayout.PADDING.dp,bottom=edge.bottom+DashboardLayout.PADDING.dp),horizontalArrangement=Arrangement.spacedBy(DashboardLayout.GAP.dp),verticalArrangement=Arrangement.spacedBy(DashboardLayout.GAP.dp)){
                    itemsIndexed(cards,key={_,item->item.id}){index,item->
                        DashboardCard(item,heights[index],fit){
                            if(core){if(item.id=="persona")persona=true else navigation?.fromDirectory(destination,"settings:core-memory")}
                            else category=item.category
                        }
                    }
                    if(core)item(key="graph",span={GridItemSpan(maxLineSpan)}){
                        Box{
                            DashboardCard(graphCard,heights[0],fit){graph=true}
                            GraphTotals(state,journal?.inventory,Modifier.align(Alignment.CenterEnd).padding(horizontal=18.dp,vertical=DashboardLayout.CARD_PADDING.dp))
                        }
                    }
                    if(core)item(key="core-ai-models",span={GridItemSpan(maxLineSpan)}) {
                        AdaptiveMenuContent(state,showThinking=false,onOpen={modelPage=it})
                    }
                    if(journal!=null)item(key="journal",span={GridItemSpan(maxLineSpan)}){OpenSourceJournalHome(journal){works=true}}
                }
            }
        }
        WorkspaceBottomNavigation(destination)
    }
    DirectoryWindows(if(flat)flatScene else LocalBackdrop.current,{focus.value}){
        // One window at a time; Back from a list or the notices returns to the Journal that opened it.
        val list=openList
        if(list!=null)OpenSourceListPage(list,{openList=null})
        else if(licences)OpenSourceNoticesPage{licences=false}
        else if(works&&journal!=null)OpenSourceJournalPage(journal,{works=false},{licences=true}){openList=it}
        category?.let { title->
            ExploreMenu(title,modules,{category=null}){module->
                launchCard=cards.firstOrNull{it.category==title}?.id
                if(cortex)module.route?.let{navigation?.fromDirectory(destination,it,cortex=true)}
                else openModule(context,module){route->if(route=="today")navigation?.today() else navigation?.fromDirectory(destination,route)}
            }
        }
    }
}

private val graphCard=DashboardModule("graph","Graph","","graph",route="graph")

/** What the three perspectives of Graph hold. No number is written before it has been counted. */
@Composable private fun GraphTotals(state:ChatState,inventory:OpenSourceInventory?,modifier:Modifier){
    val memories by produceState<Int?>(null,state.loaded,state.memoryEnabled,state.memoryNotes){
        if(state.loaded)value=withContext(Dispatchers.Default){if(state.memoryEnabled)MemoryBook.entries(state.memoryNotes).size else 0}}
    val totals=listOf(inventory?.components?.size to uiLabel("Works","Karya"),ExploreGraph.parts.count{it.kind!=GraphKind.SELF} to uiLabel("Parts","Bahagian"),memories to uiLabel("Memories","Ingatan"))
    // Two columns, so that the names stand under each other however long a number is.
    Row(modifier.testTag("graph-totals"),horizontalArrangement=Arrangement.spacedBy(6.dp)){
        Column(horizontalAlignment=Alignment.End){totals.forEach{AksaraText(it.first?.toString().orEmpty(),size=12f,line=18f,weight=650)}}
        Column{totals.forEach{AksaraText(it.second,size=12f,line=18f,color=AksaraUnifiedGlass.secondary)}}
    }
}

/** Only this follows the focus frame by frame, not the directory with its grid. */
@Composable private fun DirectoryWindows(scene:HazeState,focus:()->Float,windows:@Composable ()->Unit){
    val focused=AksaraModalFocusLayer(scene,focus,Modifier.fillMaxSize())
    val visibleFocus=LocalWorkspaceVisibleFocus.current
    SideEffect{visibleFocus?.value=focused}
    DisposableEffect(visibleFocus){onDispose{visibleFocus?.value=null}}
    CompositionLocalProvider(LocalBackdrop provides scene,LocalFocusedGlassBackdrop provides focused,content=windows)
}

/** Same measured title, icon slot, shape, height and padding as Core's cards. */
@Composable private fun ExploreCategorySelector(cortex:Boolean,onCategory:(Boolean)->Unit){
    val selectors=remember{listOf(
        DashboardModule("category-aksara","Aksara Playground","","sparkles"),
        DashboardModule("category-cortex","Cortex Ubuntu LTS","","server")
    )}
    BoxWithConstraints(Modifier.widthIn(max=WorkspaceContentMaxWidth).fillMaxWidth()){
        val fit=dashboardTitleFit(selectors,maxWidth,2)
        val heights=dashboardCardHeights(selectors,maxWidth,2,fit)
        Row(Modifier.fillMaxWidth().selectableGroup().padding(horizontal=DashboardLayout.PADDING.dp,vertical=8.dp),
            horizontalArrangement=Arrangement.spacedBy(DashboardLayout.GAP.dp)){
            selectors.forEachIndexed{index,module->
                Box(Modifier.weight(1f)){
                    DashboardCard(module,heights[index],fit,selected=(index==1)==cortex){onCategory(index==1)}
                }
            }
        }
    }
}

@Composable internal fun PersonaAbout(){
    AksaraText(uiLabel("About this file. This document defines Aksara's identity, personality and way of interacting with you. It begins with a default persona and can evolve through your guidance. You can edit it at any time. This note is not part of the file. Custom text is shared with eligible models when Context Sharing is enabled; never include secrets.",
        "Tentang fail ini. Dokumen ini menentukan identiti, personaliti dan cara Aksara berinteraksi dengan anda. Anda boleh mengubahnya pada bila-bila masa. Nota ini bukan sebahagian fail. Teks tersuai dikongsi dengan model layak apabila Perkongsian Konteks aktif; jangan masukkan rahsia."),
        size=12f,line=18f,color=AksaraUnifiedGlass.secondary)
}
@Composable internal fun MemoryAbout(){
    AksaraText(uiLabel("About this memory. Aksara learns from your conversations, retaining meaningful facts, preferences and experiences over time. Dreaming Memory helps refine and organise these memories, while relevant context supports future conversations. Memories may become outdated or inaccurate. You can review them and manage what Aksara remembers.",
        "Tentang memori ini. Aksara belajar daripada perbualan anda, menyimpan fakta, keutamaan dan pengalaman yang bermakna. Dreaming Memory membantu memperhalusi dan mengatur memori ini. Memori boleh menjadi lapuk atau tersilap. Anda boleh menyemak dan mengurus perkara yang Aksara ingat."),
        size=12f,line=18f,color=AksaraUnifiedGlass.secondary)
}
