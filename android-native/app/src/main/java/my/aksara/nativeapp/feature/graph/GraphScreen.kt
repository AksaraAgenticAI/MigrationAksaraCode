package my.aksara.nativeapp.feature.graph

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import my.aksara.nativeapp.core.design.*
import my.aksara.nativeapp.feature.chat.*
import my.aksara.nativeapp.feature.dashboard.openInBrowser

internal enum class GraphTab(val en:String,val ms:String,val findEn:String,val findMs:String) {
    MEMORY("Memory","Memory","Search memories","Cari memori"),
    SOURCE("Open Source","Open Source","Search projects","Cari projek"),
    EXPLORE("Explore","Explore","Search Explore","Cari Explore")
}
/** What the graph can open. None of it is done without a tap. */
internal class GraphActions(val memory:()->Unit={},val licences:()->Unit={},val list:(OpenSourceList)->Unit={},val part:(ExploreGraph.Part)->Unit={})

/** One perspective: its graph, and what is known about a node beyond its name. */
internal class GraphPage(val view:GraphView,val notes:Map<String,MemoryBook.Entry> = emptyMap(),val works:Map<String,OpenSourceComponent> = emptyMap(),
    val parts:Map<String,OpenSourceEntry> = emptyMap()) {
    val graph get()=view.graph
    fun matches(words:String):List<Int> {
        val asked=words.trim().lowercase().split(' ').filter{it.isNotBlank()}
        if(asked.isEmpty())return emptyList()
        return graph.nodes.indices.filter{at->val node=graph.nodes[at]
            val said=(node.label+" "+notes[node.id]?.let{it.topic+" "+it.text}.orEmpty()+" "+works[node.id]?.name.orEmpty()).lowercase()
            asked.all{it in said}}
    }
}
internal suspend fun placed(graph:Graph):GraphView {
    val layout=GraphLayout(graph)
    val context=currentCoroutineContext()
    layout.settle{context.ensureActive()}
    return GraphView(graph,layout.x,layout.y)
}

/** Only read while the screen is open. Nothing is kept of it, and nothing leaves the phone. */
@Composable private fun rememberPage(tab:GraphTab,state:ChatState,close:suspend (String)->List<Triple<String,String,Float>>,english:Boolean):GraphPage? {
    val context=LocalContext.current.applicationContext
    val pages=remember{mutableStateMapOf<GraphTab,GraphPage>()}
    val memory=listOf(state.memoryNotes,state.learning.topics,state.learning.factStamps,state.sessionStarts,state.sessionMarks,state.archive.size,state.memoryEnabled,state.loaded)
    LaunchedEffect(tab,english,if(tab==GraphTab.MEMORY)memory else null){
        if(tab==GraphTab.MEMORY&&!state.loaded)return@LaunchedEffect
        withContext(Dispatchers.Default){when(tab){
            GraphTab.MEMORY->coroutineScope{
                val entries=if(state.memoryEnabled)MemoryBook.entries(state.memoryNotes,state.learning.factStamps) else emptyList()
                val sources=state.learning.factStamps.filter{!it.forgotten&&it.sourceMessageId.isNotBlank()}.associate{NativeMemoryIntegrity.topicKey(it.topic) to it.sourceMessageId}
                val chats=if(entries.isEmpty())emptyList() else conversationList(state).map{it to conversationTitle(it,state.sessionMarks)}
                val notes=entries.associateBy{MemoryBook.subjectRef(it)}
                suspend fun show(near:List<Triple<String,String,Float>>){pages[tab]=GraphPage(placed(MemoryGraph.build(entries,state.learning.topics,sources,chats,near,english)),notes)}
                // A dream at work, or thousands of notes, can keep this waiting; the graph does not.
                val near=async{if(entries.isEmpty())emptyList() else close(state.memoryNotes)}
                withTimeoutOrNull(1_200){near.await()}?.let{show(it)}?:run{show(emptyList());near.await().takeIf{it.isNotEmpty()}?.let{show(it)}}
            }
            GraphTab.SOURCE->{
                val inventory=OpenSourceInventory.load(context);val parts=OpenSourceInventory.entries(context,OpenSourceList.PARTS)
                pages[tab]=GraphPage(placed(SourceGraph.build(inventory,parts,english)),works=inventory.components.associateBy{it.name},parts=parts.associateBy{it.name})
            }
            GraphTab.EXPLORE->pages[tab]=GraphPage(placed(ExploreGraph.build()))
        }}
    }
    return pages[tab]
}

@Composable internal fun GraphScreen(state:ChatState,close:suspend (String)->List<Triple<String,String,Float>>,actions:GraphActions){
    val english=uiLabel("en","ms")=="en";val animated=aksaraMotionAllowed()
    var tab by rememberSaveable{mutableStateOf(GraphTab.MEMORY)}
    val page=rememberPage(tab,state,close,english)
    Column(Modifier.fillMaxSize()){
        val labels=GraphTab.entries.map{if(english)it.en else it.ms}
        Box(Modifier.padding(horizontal=12.dp,vertical=4.dp)){AksaraGlobalSelector(labels,labels[tab.ordinal]){tab=GraphTab.entries[labels.indexOf(it)]}}
        Box(Modifier.weight(1f).fillMaxWidth()){
            if(page!=null)key(tab){
                if(page.graph.isEmpty)AksaraText(if(state.memoryEnabled)uiLabel("Nothing remembered yet","Belum ada yang diingati") else uiLabel("Memory is off","Memory dimatikan"),
                    Modifier.align(Alignment.Center),size=14f,color=AksaraUnifiedGlass.secondary)
                else Perspective(tab,page,english,animated,actions)
            }
        }
    }
}

/** The slider runs from 0 to 2, with the ordinary distance in its middle. */
private fun spread(slider:Float)=.6f+.4f*slider*slider.coerceAtLeast(1f)
private enum class Sheet{NONE,FILTERS,NODE,PATH}

@Composable private fun BoxScope.Perspective(tab:GraphTab,page:GraphPage,english:Boolean,animated:Boolean,actions:GraphActions){
    val view=page.view;val graph=page.graph
    val scope=rememberCoroutineScope();val density=LocalDensity.current
    var filter by remember{mutableStateOf(GraphFilter())}
    var spacing by rememberSaveable{mutableFloatStateOf(1f)}
    var byLicence by rememberSaveable{mutableStateOf(true)}
    var words by rememberSaveable{mutableStateOf("")}
    var chosen by rememberSaveable{mutableStateOf<String?>(null)}
    var joined by rememberSaveable{mutableStateOf<String?>(null)}
    var joining by rememberSaveable{mutableStateOf(false)}
    var filters by rememberSaveable{mutableStateOf(false)}
    var steps by rememberSaveable{mutableIntStateOf(1)}
    val now=remember(graph){System.currentTimeMillis()}
    val time=remember(graph){if(tab==GraphTab.MEMORY)graph.time(now) else null}
    var span by remember(graph){mutableStateOf(0f to 1f)}
    val shown=remember(graph,filter,span,time){
        graph.shown(if(time==null||span==0f to 1f)filter else filter.copy(from=if(span.first<=0f)Long.MIN_VALUE else time.at(span.first),to=if(span.second>=1f)Long.MAX_VALUE else time.at(span.second)))}
    val picked=graph.index[chosen]?.takeIf{shown.nodes[it]};val end=graph.index[joined]?.takeIf{shown.nodes[it]}
    val path=remember(graph,picked,end,shown){if(picked!=null&&end!=null)graph.path(picked,end,shown) else null}
    val found=remember(page,words,shown){page.matches(words).filter{shown.nodes[it]}}
    val lit=remember(graph,picked,end,path,steps,shown,found,words,joining){when{
        picked!=null&&end!=null->(path?:listOf(picked,end)).toSet()
        picked!=null&&!joining->graph.within(picked,steps,shown)
        words.isNotBlank()->found.toSet()
        else->null
    }?.let{on->BooleanArray(graph.nodes.size){it in on}}}
    val sheet=when{filters->Sheet.FILTERS;picked==null->Sheet.NONE;end!=null->Sheet.PATH;else->Sheet.NODE}
    fun clear(){chosen=null;joined=null;joining=false;steps=1}
    val focus=androidx.compose.ui.platform.LocalFocusManager.current
    fun choose(node:Int?){
        focus.clearFocus()
        if(joining){if(node!=null&&node!=picked){joined=graph.nodes[node].id;joining=false};return}
        if(node==null){clear();return}
        joined=null;steps=1;words="";chosen=graph.nodes[node].id
    }
    BackHandler(enabled=sheet!=Sheet.NONE||words.isNotBlank()){when{filters->filters=false;picked!=null->clear();else->words=""}}

    var whole by remember{mutableStateOf(Size.Zero)};var covered by remember{mutableIntStateOf(0)}
    SideEffect{view.spacing=spread(spacing);view.density=density.density;view.room=Size(whole.width,(whole.height-covered).coerceAtLeast(0f))}
    val appear=remember(view){Animatable(if(view.placed)1f else 0f)}
    LaunchedEffect(view,whole,covered>0){
        if(whole.height<=0||covered<=0||view.placed)return@LaunchedEffect
        view.place(shown)
        if(animated)appear.animateTo(1f,tween(360)) else appear.snapTo(1f)
    }
    LaunchedEffect(view,picked,end,steps,sheet,covered){
        if(!view.placed||filters)return@LaunchedEffect
        if(picked==null||joining)view.goBack(animated)
        else{view.keep();view.look(graph.nodes.indices.filter{lit?.get(it)==true},animated,if(path!=null)1.6f else 1.9f)}
    }
    GraphCanvas(view,shown,lit,listOfNotNull(picked,end),path,tab==GraphTab.SOURCE&&byLicence,tab==GraphTab.EXPLORE&&steps==1,english,
        uiLabel("Graph, ${shown.count} nodes","Graf, ${shown.count} nod"),{appear.value},
        Modifier.fillMaxSize().onSizeChanged{whole=Size(it.width.toFloat(),it.height.toFloat())},::choose)

    Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().onSizeChanged{covered=it.height}){
        when(sheet){
            Sheet.NONE->Column(Modifier.fillMaxWidth().padding(horizontal=12.dp).padding(bottom=8.dp),verticalArrangement=Arrangement.spacedBy(6.dp)){
                if(words.isBlank()){
                    Legend(tab,graph,byLicence,english)
                    if(tab==GraphTab.SOURCE)LicenceOrType(byLicence){byLicence=it}
                    if(time!=null)Timeline(time,span,english){span=it}
                }else Found(page,found,english,byLicence&&tab==GraphTab.SOURCE,::choose)
                Row(Modifier.fillMaxWidth().padding(top=2.dp),horizontalArrangement=Arrangement.spacedBy(8.dp),verticalAlignment=Alignment.CenterVertically){
                    val ask=uiLabel(tab.findEn,tab.findMs)
                    Box(Modifier.weight(1f)){AksaraGlobalSearchField(words,{words=it},contentDescription=ask)}
                    Round("tune",uiLabel("Filters","Tapisan"),"graph-filters"){filters=true}
                    Round("fit",uiLabel("Show all","Papar semua"),"graph-fit"){scope.launch{view.look(graph.nodes.indices.filter{shown.nodes[it]},animated)}}
                }
            }
            Sheet.FILTERS->Panel(uiLabel("Filters","Tapisan"),"",{filters=false}){Filters(tab,graph,filter,{filter=it},spacing,{spacing=it;view.spacing=spread(it)},english)}
            Sheet.PATH->PathSheet(page,checkNotNull(picked),checkNotNull(end),path,english,actions,::clear)
            Sheet.NODE->if(joining)Panel(graph.nodes[checkNotNull(picked)].label,uiLabel("Tap another memory","Tekan memori yang lain"),{joining=false}){}
                else NodeSheet(tab,page,checkNotNull(picked),steps,{steps=it},graph.within(picked,steps,shown).size,english,actions,{joining=true},::clear)
        }
    }
}

@Composable private fun Round(icon:String,label:String,tag:String,onClick:()->Unit)=
    AksaraGlassSurface(Modifier.size(52.dp).aksaraMotionClick(onClick=onClick).semantics{contentDescription=label;role=Role.Button;testTag=tag},radius=26.dp,border=Color.Transparent,
        surfaceTint=if(AksaraThemeState.isDefault)null else AksaraThemeState.secondarySurface){
        AksaraIcon(icon,Modifier.align(Alignment.Center).size(20.dp),AksaraUnifiedGlass.primary,navigationInk=true)
    }

@Composable private fun Mark(colour:Color,ring:Boolean)=Box(Modifier.size(9.dp).drawBehind{if(ring)drawCircle(colour,size.minDimension/2-.8.dp.toPx(),style=Stroke(1.5.dp.toPx())) else drawCircle(colour)})
private fun ring(kind:GraphKind)=kind==GraphKind.CHAT||kind==GraphKind.SHARED||kind==GraphKind.MANY

private fun kinds(tab:GraphTab)=when(tab){
    GraphTab.MEMORY->listOf(GraphKind.FACT,GraphKind.KNOWLEDGE,GraphKind.IDEA,GraphKind.PROJECT,GraphKind.PERSON,GraphKind.CHAT)
    GraphTab.SOURCE->listOf(GraphKind.APP,GraphKind.MODEL,GraphKind.ENGINE,GraphKind.DESIGN,GraphKind.TOOL,GraphKind.PART,GraphKind.MANY)
    GraphTab.EXPLORE->listOf(GraphKind.APP,GraphKind.FEATURE,GraphKind.ENGINE,GraphKind.CORTEX,GraphKind.SHARED)
}
/** One of it, and several. */
@Composable private fun word(kind:GraphKind,many:Boolean)=when(kind){
    GraphKind.TOPIC->uiLabel(if(many)"Topics" else "Topic","Topik")
    GraphKind.FACT->uiLabel(if(many)"Facts" else "Fact","Fakta")
    GraphKind.KNOWLEDGE->if(many)uiLabel("Knowledge and decisions","Pengetahuan dan keputusan") else uiLabel("Knowledge","Pengetahuan")
    GraphKind.IDEA->uiLabel(if(many)"Ideas" else "Idea","Idea")
    GraphKind.PROJECT->uiLabel(if(many)"Projects" else "Project","Projek")
    GraphKind.PERSON->uiLabel(if(many)"People" else "Person","Orang")
    GraphKind.CHAT->uiLabel(if(many)"Chats" else "Chat","Chat")
    GraphKind.APP->uiLabel(if(many)"Apps" else "App","Aplikasi")
    GraphKind.MODEL->uiLabel(if(many)"Models" else "Model","Model")
    GraphKind.ENGINE->uiLabel(if(many)"Engines" else "Engine","Enjin")
    GraphKind.DESIGN->uiLabel("Design","Reka bentuk")
    GraphKind.TOOL->uiLabel(if(many)"Tools" else "Tool","Alat")
    GraphKind.PART->uiLabel(if(many)"Parts" else "Part","Bahagian")
    GraphKind.MANY->uiLabel(if(many)"Package lists" else "Package list","Senarai pakej")
    GraphKind.FEATURE->uiLabel(if(many)"Features" else "Feature","Fungsi")
    GraphKind.CORTEX->"Cortex"
    GraphKind.SHARED->uiLabel("Shared","Dikongsi")
    GraphKind.SELF->"Aksara"
}

@OptIn(ExperimentalLayoutApi::class)
@Composable private fun Legend(tab:GraphTab,graph:Graph,byLicence:Boolean,english:Boolean){
    val palette=GraphPalette.now;val there=remember(graph){graph.nodes.map{it.kind}.toSet()}
    @Composable fun item(name:String,colour:Color,hollow:Boolean=false)=Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(5.dp)){
        Mark(colour,hollow);AksaraText(name,size=11f,line=15f,color=AksaraUnifiedGlass.secondary,maxLines=1)}
    FlowRow(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(12.dp,Alignment.CenterHorizontally),verticalArrangement=Arrangement.spacedBy(3.dp)){
        if(tab==GraphTab.SOURCE&&byLicence)LicenceFamily.entries.forEach{family->
            item(when(family){LicenceFamily.GPL->uiLabel("GPL family","Keluarga GPL");LicenceFamily.OTHER->uiLabel("Other","Lain-lain");else->family.label},palette.of(family))}
        else{
            if(tab==GraphTab.MEMORY&&GraphKind.TOPIC in there)item(word(GraphKind.TOPIC,false),palette.topic)
            kinds(tab).filter{it in there}.forEach{kind->item(word(kind,false),palette.of(GraphNode("","",kind,1f),false),ring(kind))}
        }
        if(tab==GraphTab.EXPLORE)listOf(false to uiLabel("Direct integration","Integrasi terus"),true to uiLabel("Shared dependency","Dikongsi bersama")).forEach{(near,name)->
            val ink=AksaraUnifiedGlass.secondary
            Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(5.dp)){
                Canvas(Modifier.size(width=16.dp,height=9.dp)){drawLine(ink,Offset(0f,size.height/2),Offset(size.width,size.height/2),1.dp.toPx(),
                    pathEffect=if(near)androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(),3.dp.toPx())) else null)}
                AksaraText(name,size=11f,line=15f,color=AksaraUnifiedGlass.secondary,maxLines=1)
            }
        }
    }
}

@Composable private fun LicenceOrType(byLicence:Boolean,onLicence:(Boolean)->Unit)=Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.Center,verticalAlignment=Alignment.CenterVertically){
    AksaraText(uiLabel("Colour by","Warna ikut"),size=12f,line=16f,color=AksaraUnifiedGlass.secondary)
    listOf(true to uiLabel("Licence","Lesen"),false to uiLabel("Type","Jenis")).forEachIndexed{at,(licence,name)->
        if(at==1)AksaraText("·",size=12f,line=16f,color=AksaraUnifiedGlass.secondary)
        Box(Modifier.heightIn(min=36.dp).aksaraMotionClick(selected=byLicence==licence){onLicence(licence)}.padding(horizontal=7.dp),contentAlignment=Alignment.Center){
            AksaraText(name,size=12f,line=16f,weight=if(byLicence==licence)700 else 400,color=if(byLicence==licence)AksaraUnifiedGlass.primary else AksaraUnifiedGlass.secondary)}
    }
}

private fun day(at:Long)=Instant.ofEpochMilli(at).atZone(ZoneId.systemDefault()).toLocalDate()
private fun locale(english:Boolean)=if(english)Locale.ENGLISH else Locale.forLanguageTag("ms-MY")
private fun month(at:Long,english:Boolean):String {
    val date=day(at);val near=date.isAfter(day(System.currentTimeMillis()).minusMonths(11))
    return date.format(DateTimeFormatter.ofPattern(if(near)"d MMM" else "MMM yyyy",locale(english)))
}

/** How memory grew. The two ends choose a time; play lets it grow again. */
@Composable private fun Timeline(time:GraphTime,span:Pair<Float,Float>,english:Boolean,onSpan:(Pair<Float,Float>)->Unit){
    val scope:CoroutineScope=rememberCoroutineScope();var playing by remember{mutableStateOf<kotlinx.coroutines.Job?>(null)}
    val latest by rememberUpdatedState(span);val change by rememberUpdatedState(onSpan)
    val ink=AksaraUnifiedGlass.primary
    fun play(){
        playing?.let{it.cancel();playing=null;return}
        playing=scope.launch{
            val from=latest.first;val to=latest.second;val grow=Animatable(from)
            grow.animateTo(to,tween(((to-from)*7000).toInt().coerceAtLeast(800),easing=LinearEasing)){
                // One step for each bar: the graph is filtered no more often than it can change.
                val next=((value*time.bars.size).toInt()/time.bars.size.toFloat()).coerceAtLeast(from+.001f);if(next!=latest.second)change(from to next)}
            change(from to to);playing=null
        }
    }
    val until=if(span.second>=1f)uiLabel("today","hari ini") else month(time.at(span.second),english)
    val label=month(time.at(span.first),english)+" – "+until
    Row(Modifier.fillMaxWidth().height(44.dp).padding(start=2.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)){
        val say=if(playing!=null)uiLabel("Pause","Jeda") else uiLabel("Play from the start","Main dari mula")
        Box(Modifier.size(36.dp).aksaraBouncyClick(onClick=::play).semantics{contentDescription=say;role=Role.Button},contentAlignment=Alignment.Center){
            AksaraIcon(if(playing!=null)"pause" else "play",Modifier.size(16.dp),ink,navigationInk=true)}
        val most=remember(time){time.bars.max().coerceAtLeast(1)}
        Canvas(Modifier.weight(1f).height(36.dp).semantics{contentDescription=label;testTag="graph-timeline"}.pointerInput(time){
            var end=1
            detectHorizontalDragGestures(onDragStart={playing?.cancel();playing=null;val at=it.x/size.width;end=if(kotlin.math.abs(at-latest.first)<kotlin.math.abs(at-latest.second))0 else 1}){move,_->
                move.consume();val at=(move.position.x/size.width).coerceIn(0f,1f)
                change(if(end==0)at.coerceAtMost(latest.second-.03f).coerceAtLeast(0f) to latest.second else latest.first to at.coerceAtLeast(latest.first+.03f).coerceAtMost(1f))
            }
        }){
            val wide=size.width/time.bars.size;val floor=size.height-4.dp.toPx();val pen=2.4.dp.toPx()
            time.bars.forEachIndexed{at,count->
                val x=wide*(at+.5f);val inside=(at+.5f)/time.bars.size in span.first..span.second
                val tall=3.dp.toPx()+(floor-8.dp.toPx())*kotlin.math.sqrt(count/most.toFloat())
                drawLine(ink.copy(alpha=if(inside).8f else .25f),Offset(x,floor),Offset(x,floor-tall),pen,StrokeCap.Round)
            }
            listOf(span.first,span.second).forEach{val x=(it*size.width).coerceIn(pen/2,size.width-pen/2);drawLine(ink,Offset(x,1.dp.toPx()),Offset(x,size.height-1.dp.toPx()),2.dp.toPx(),StrokeCap.Round)}
        }
        AksaraText(label,size=11.5f,line=16f,color=AksaraUnifiedGlass.secondary,maxLines=1)
    }
}

@Composable private fun Found(page:GraphPage,found:List<Int>,english:Boolean,byLicence:Boolean,onChoose:(Int)->Unit){
    val palette=GraphPalette.now
    AksaraGlassSurface(Modifier.fillMaxWidth(),radius=22.dp,border=Color.Transparent,surfaceTint=if(AksaraThemeState.isDefault)null else AksaraThemeState.surface){
        if(found.isEmpty())AksaraText(uiLabel("Nothing found","Tiada dijumpai"),Modifier.padding(16.dp),size=13f,color=AksaraUnifiedGlass.secondary)
        else LazyColumn(Modifier.fillMaxWidth().heightIn(max=196.dp),contentPadding=PaddingValues(vertical=6.dp)){
            items(found){at->val node=page.graph.nodes[at]
                Row(Modifier.fillMaxWidth().heightIn(min=46.dp).aksaraBouncyClick{onChoose(at)}.padding(horizontal=16.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(11.dp)){
                    Mark(palette.of(node,byLicence),ring(node.kind));AksaraText(node.label,Modifier.weight(1f),size=14f,line=19f,maxLines=1,overflow=TextOverflow.Ellipsis)
                    AksaraText(word(node.kind,false),size=11.5f,line=16f,color=AksaraUnifiedGlass.secondary)
                }
            }
        }
    }
}

/** A sheet inside the page: the graph stays in view above it. */
@Composable private fun Panel(title:String,about:String,onClose:()->Unit,content:@Composable ColumnScope.()->Unit)=BoxWithConstraints(Modifier.fillMaxWidth()){
    val most=(androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp*.52f).dp
    AksaraGlassSurface(Modifier.fillMaxWidth().padding(bottom=8.dp),radius=28.dp,border=Color.Transparent,surfaceTint=if(AksaraThemeState.isDefault)null else if(AksaraThemeState.isLight)AksaraThemeState.surface else AksaraThemeState.secondarySurface){
        Column(Modifier.fillMaxWidth().heightIn(max=most).semantics{testTag="graph-sheet"}.padding(start=20.dp,end=12.dp,top=12.dp,bottom=14.dp)){
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.Top){
                Column(Modifier.weight(1f).padding(top=7.dp)){
                    AksaraText(title,Modifier.semantics{heading()},size=18f,line=23f,weight=650,maxLines=3,overflow=TextOverflow.Ellipsis)
                    if(about.isNotBlank())AksaraText(about,Modifier.padding(top=3.dp),size=13f,line=18f,color=AksaraUnifiedGlass.secondary)
                }
                val shut=uiLabel("Close","Tutup")
                Box(Modifier.size(40.dp).aksaraBouncyClick(onClick=onClose).semantics{contentDescription=shut;role=Role.Button},contentAlignment=Alignment.Center){AksaraIcon("close",Modifier.size(17.dp),AksaraUnifiedGlass.primary)}
            }
            Column(Modifier.weight(1f,fill=false).verticalScroll(rememberScrollState()).padding(end=8.dp),content=content)
        }
    }
}
@Composable private fun Line(name:String,value:String)=Row(Modifier.fillMaxWidth().heightIn(min=32.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(16.dp)){
    AksaraText(name,size=13f,line=18f,color=AksaraUnifiedGlass.secondary)
    AksaraText(value,Modifier.weight(1f).padding(vertical=5.dp),size=13f,line=18f,weight=550,textAlign=TextAlign.End)
}
@Composable private fun Buttons(vararg buttons:Pair<String,()->Unit>)=Row(Modifier.fillMaxWidth().padding(top=10.dp),horizontalArrangement=Arrangement.spacedBy(8.dp)){
    buttons.forEach{(label,act)->AksaraButton(label,act,Modifier.weight(1f),size=14f,height=44.dp,radius=22.dp,fit=true)}}

@Composable private fun NodeSheet(tab:GraphTab,page:GraphPage,at:Int,steps:Int,onSteps:(Int)->Unit,count:Int,english:Boolean,actions:GraphActions,onConnect:()->Unit,onClose:()->Unit){
    val graph=page.graph;val node=graph.nodes[at];val context=LocalContext.current
    fun others(near:Boolean)=graph.around[at].filter{graph.links[it].near==near}.map{graph.nodes[graph.other(it,at)]}
    val note=page.notes[node.id];val work=page.works[node.id];val piece=page.parts[node.label].takeIf{node.kind==GraphKind.PART};val part=if(tab==GraphTab.EXPLORE)ExploreGraph.part(node.id) else null
    val about=when{work!=null->if(english)work.descriptionEn else work.descriptionMs;part!=null->if(english)part.en else part.ms
        node.kind==GraphKind.MANY->list(node)?.let{if(english)it.aboutEn else it.aboutMs}.orEmpty();else->word(node.kind,false)}
    Panel(note?.text?:node.label,about,onClose){
        Spacer(Modifier.height(6.dp))
        if(tab==GraphTab.MEMORY){
            val near=others(false)
            near.filter{it.kind==GraphKind.TOPIC}.joinToString{it.label}.takeIf{it.isNotBlank()}?.let{Line(uiLabel("Topic","Topik"),it)}
            near.filter{it.kind==GraphKind.CHAT}.joinToString{it.label}.takeIf{it.isNotBlank()}?.let{Line(uiLabel("Came from","Datang dari"),it)}
            if(node.at>0)Line(uiLabel(if(node.kind==GraphKind.CHAT)"Started" else "Learned",if(node.kind==GraphKind.CHAT)"Bermula" else "Dipelajari"),day(node.at).format(DateTimeFormatter.ofPattern("d MMMM yyyy",locale(english))))
            others(true).takeIf{it.isNotEmpty()}?.let{Line(if(node.disputed)uiLabel("Disagrees with","Bercanggah dengan") else uiLabel("Close in meaning","Maksud hampir"),it.joinToString{other->other.label})}
            if(node.kind==GraphKind.TOPIC||node.kind==GraphKind.CHAT)Line(uiLabel("Memories","Memori"),near.count{it.kind!=GraphKind.TOPIC&&it.kind!=GraphKind.CHAT}.toString())
        }
        if(work!=null){
            Line(uiLabel("Developer","Pembangun"),work.origin);Line(uiLabel("Licence","Lesen"),work.license)
            journalRepository(work.source)?.let{Line(uiLabel("Repository","Repositori"),it.first+"/"+it.second)}
            val pinned=Regex("/(?:tree|commit|blob)/([0-9a-f]{7})[0-9a-f]*").find(work.source)?.groupValues?.get(1)?:work.version
            if(pinned.isNotBlank())Line(uiLabel("Pinned at","Ditetapkan pada"),pinned)
            Line("Status",uiLabel("Integrated","Diintegrasi"))
        }else if(node.id==SourceGraph.AKSARA&&tab==GraphTab.SOURCE)Line(uiLabel("Licence","Lesen"),node.licence)
        if(piece!=null){if(piece.version.isNotBlank())Line(uiLabel("Version","Versi"),piece.version);Line(uiLabel("Licence","Lesen"),piece.license);Line(uiLabel("Inside","Dalam"),others(false).joinToString{it.label})}
        if(node.kind==GraphKind.MANY)Line(uiLabel("Packages","Pakej"),node.count.toString())
        if(part!=null&&node.kind!=GraphKind.SELF){
            val shared=others(true)
            others(false).filter{it.kind!=GraphKind.SELF}.takeIf{it.isNotEmpty()}?.let{Line(uiLabel("Direct","Terus"),it.joinToString{other->other.label})}
            if(shared.isNotEmpty())Line(if(node.kind==GraphKind.SHARED)uiLabel("Used by","Digunakan oleh") else uiLabel("Shared","Dikongsi"),shared.joinToString{it.label})
            if(node.kind!=GraphKind.SHARED)shared.flatMap{other->val id=graph.index.getValue(other.id);graph.around[id].map{graph.nodes[graph.other(it,id)]}}.filter{it.id!=node.id}.distinct()
                .takeIf{it.isNotEmpty()}?.let{Line(uiLabel("Also use them","Turut menggunakannya"),it.joinToString{other->other.label})}
        }
        if(graph.around[at].isNotEmpty())Row(Modifier.fillMaxWidth().padding(top=6.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)){
            AksaraText(uiLabel("Links away","Jarak pautan"),size=13f,line=18f,color=AksaraUnifiedGlass.secondary)
            Box(Modifier.width(138.dp)){AksaraGlobalSelector(listOf("1","2","3"),steps.toString()){onSteps(it.toInt())}}
            AksaraText(uiLabel("$count nodes","$count nod"),Modifier.weight(1f),size=13f,line=18f,color=AksaraUnifiedGlass.secondary,textAlign=TextAlign.End,maxLines=1)
        }
        when{
            tab==GraphTab.MEMORY->Buttons(uiLabel("Connect","Sambung") to onConnect,"Dreaming Memory" to actions.memory)
            work!=null->Buttons("View Repo" to {runCatching{openInBrowser(context,work.source)};Unit},uiLabel("Licence","Lesen") to actions.licences)
            node.kind==GraphKind.MANY->list(node)?.let{list->Buttons(uiLabel("Open the list","Buka senarai") to {actions.list(list)})}
            tab==GraphTab.SOURCE->Buttons(uiLabel("Licence","Lesen") to actions.licences)
            part!=null&&(part.module.isNotBlank()||part.route.isNotBlank())->Buttons(uiLabel("Open ${part.id}","Buka ${part.id}") to {actions.part(part)})
        }
    }
}
private fun list(node:GraphNode)=OpenSourceList.entries.firstOrNull{SourceGraph.LIST+it.name==node.id}

@Composable private fun PathSheet(page:GraphPage,from:Int,to:Int,path:List<Int>?,english:Boolean,actions:GraphActions,onClose:()->Unit){
    val graph=page.graph;val palette=GraphPalette.now;val links=(path?.size?:1)-1
    Panel(uiLabel("How they connect","Bagaimana ia bersambung"),
        if(path==null)uiLabel("Nothing joins them","Tiada yang menyambungkannya") else uiLabel(if(links==1)"1 link" else "$links links, the shortest way",if(links==1)"1 pautan" else "$links pautan, jalan terdekat"),onClose){
        Spacer(Modifier.height(8.dp))
        val line=AksaraUnifiedGlass.primary.copy(alpha=.4f);val rows=path?:listOf(from,to)
        rows.forEachIndexed{place,at->val node=graph.nodes[at];val link=if(place==0||path==null)null else graph.linkBetween(rows[place-1],at)
            Row(Modifier.fillMaxWidth().height(32.dp).drawBehind{
                val x=5.dp.toPx();if(path!=null){if(place>0)drawLine(line,Offset(x,0f),Offset(x,size.height/2),1.dp.toPx());if(place<rows.lastIndex)drawLine(line,Offset(x,size.height/2),Offset(x,size.height),1.dp.toPx())}
            },verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)){
                Mark(palette.of(node,false),ring(node.kind))
                AksaraText(node.label,Modifier.weight(1f),size=13.5f,line=18f,weight=550,maxLines=1,overflow=TextOverflow.Ellipsis)
                if(path!=null)AksaraText(if(link==null)uiLabel("start","mula") else if(!link.near&&(node.kind==GraphKind.TOPIC||graph.nodes[rows[place-1]].kind==GraphKind.TOPIC))uiLabel("topic","topik") else if(!link.near)uiLabel("came from","datang dari") else if(link.score>=1f)uiLabel("disagrees","bercanggah") else uiLabel("close in meaning","maksud hampir"),size=12f,line=16f,color=AksaraUnifiedGlass.secondary)
            }
        }
        Buttons(uiLabel("Open Dreaming Memory","Buka Dreaming Memory") to actions.memory)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable private fun Choices(title:String,choices:List<Triple<String,Boolean,()->Unit>>){
    AksaraText(title,Modifier.padding(top=8.dp,bottom=5.dp),size=12f,line=17f,color=AksaraUnifiedGlass.secondary)
    FlowRow(horizontalArrangement=Arrangement.spacedBy(6.dp),verticalArrangement=Arrangement.spacedBy(6.dp)){choices.forEach{(name,on,act)->
        Box(Modifier.height(36.dp).clip(RoundedCornerShape(50)).background(AksaraUnifiedGlass.primary.copy(alpha=if(on).16f else .05f)).aksaraMotionClick(selected=on,onClick=act).padding(horizontal=13.dp),contentAlignment=Alignment.Center){
            AksaraText(name,size=12.5f,line=17f,weight=if(on)650 else 500,maxLines=1)}
    }}
}

@Composable private fun Filters(tab:GraphTab,graph:Graph,filter:GraphFilter,onFilter:(GraphFilter)->Unit,spacing:Float,onSpacing:(Float)->Unit,english:Boolean){
    val palette=GraphPalette.now;val counts=remember(graph){graph.nodes.groupingBy{it.kind}.eachCount()}
    kinds(tab).filter{it in counts}.forEach{kind->val on=kind !in filter.hidden;val name=word(kind,true)
        Row(Modifier.fillMaxWidth().heightIn(min=42.dp).aksaraBouncyClick{onFilter(filter.copy(hidden=if(on)filter.hidden+kind else filter.hidden-kind))}
            .semantics(mergeDescendants=true){role=Role.Switch;toggleableState=androidx.compose.ui.state.ToggleableState(on)},verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(11.dp)){
            Mark(palette.of(GraphNode("","",kind,1f),false),ring(kind));AksaraText(name,Modifier.weight(1f),size=14f,line=19f,weight=500)
            AksaraText(counts.getValue(kind).toString(),size=12f,line=17f,color=AksaraUnifiedGlass.secondary,tabularNums=true);AksaraSwitchMark(on)
        }
    }
    if(graph.links.any{it.near}){
        val memory=tab==GraphTab.MEMORY
        Choices(uiLabel("Links","Pautan"),listOf(
            Triple(if(memory)uiLabel("Came from","Datang dari") else uiLabel("Direct","Terus"),filter.cameFrom){onFilter(filter.copy(cameFrom=!filter.cameFrom))},
            Triple(if(memory)uiLabel("Close in meaning","Maksud hampir") else uiLabel("Shared","Dikongsi"),filter.close){onFilter(filter.copy(close=!filter.close))}))
    }
    if(tab==GraphTab.MEMORY)Choices(uiLabel("Show","Papar"),listOf(GraphShow.EVERYTHING to uiLabel("Everything","Semua"),GraphShow.DISAGREEING to uiLabel("Disagreeing","Bercanggah"),GraphShow.UNLINKED to uiLabel("Unlinked","Tanpa pautan"))
        .map{(show,name)->Triple(name,filter.show==show){onFilter(filter.copy(show=show))}})
    @Composable fun slider(name:String,value:Float,tag:String,tick:Float?,change:(Float)->Unit)=Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
        AksaraText(name,Modifier.width(88.dp),size=13f,line=18f,color=AksaraUnifiedGlass.secondary)
        AksaraSlider(value,change,name,"${(value*100).toInt()}%",tag,Modifier.weight(1f),tick=tick)}
    Spacer(Modifier.height(4.dp))
    if(tab==GraphTab.MEMORY&&graph.links.any{it.near&&it.score<1f})slider(uiLabel("Closeness","Kehampiran"),filter.closeness,"graph-closeness",null){onFilter(filter.copy(closeness=it))}
    slider(uiLabel("Spacing","Jarak"),spacing/2f,"graph-spacing",.5f){onSpacing(it*2f)}
}

/** The card in Core. Its picture is the Explore graph, which every phone has. */
@Composable internal fun GraphCardPicture(modifier:Modifier){
    val view by produceState<GraphView?>(card){if(value==null)value=withContext(Dispatchers.Default){placed(ExploreGraph.build())}.also{card=it}}
    view?.let{GraphPicture(it,modifier)}
}
@Volatile private var card:GraphView?=null
