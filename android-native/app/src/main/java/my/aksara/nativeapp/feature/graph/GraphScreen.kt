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
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import my.aksara.nativeapp.core.design.*
import my.aksara.nativeapp.feature.chat.*
import my.aksara.nativeapp.feature.dashboard.openInBrowser

internal enum class GraphTab(val en:String,val ms:String,val findEn:String,val findMs:String) {
    SOURCE("Open Source","Open Source","Search projects","Cari projek"),
    EXPLORE("Explore","Explore","Search Explore","Cari Explore"),
    MEMORY("Memory","Memory","Search memories","Cari memori")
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
/** The webs that were last worked out, so that opening the Graph again shows them at once. They go with the process. */
private object GraphPlaces {
    private val kept=ArrayDeque<Triple<Graph,Int?,GraphWeb>>()
    @Synchronized fun find(graph:Graph,middle:Int?)=kept.firstOrNull{it.second==middle&&it.first.nodes==graph.nodes&&it.first.links==graph.links}?.let{it.first to it.third}
    @Synchronized fun keep(graph:Graph,middle:Int?,web:GraphWeb){kept.addFirst(Triple(graph,middle,web));while(kept.size>6)kept.removeLast()}
}
internal suspend fun placed(graph:Graph,middle:Int?=graph.nodes.indexOfFirst{it.kind==GraphKind.SELF}.takeIf{it>=0}):GraphView {
    GraphPlaces.find(graph,middle)?.let{return GraphView(it.first,it.second)}
    val context=currentCoroutineContext()
    return GraphView(graph,GraphWeb(graph,middle){context.ensureActive()}.also{GraphPlaces.keep(graph,middle,it)})
}
/** The web of one node: itself in the middle, and all that is linked to it round it. */
internal fun GraphPage.about(node:Int,tab:GraphTab,english:Boolean):Graph {
    val others=graph.around[node].map{graph.nodes[graph.other(it,node)]}
    return graph.around(node,leave={tab==GraphTab.SOURCE&&it.kind==GraphKind.SELF&&others.size>1}){other,link->when(tab){
        GraphTab.SOURCE->other.lines
        GraphTab.EXPLORE->listOf(if(english)link.sayEn else link.sayMs).filter{it.isNotBlank()}
        GraphTab.MEMORY->if(notes[other.id]==null)other.lines else
            listOfNotNull(cameFrom(graph,graph.index.getValue(other.id)).takeIf{it.isNotBlank()&&graph.nodes[node].kind!=GraphKind.CHAT},
                other.at.takeIf{it>0}?.let{shortDay(it,english)})
    }}
}
internal fun cameFrom(graph:Graph,node:Int)=graph.around[node].map{graph.nodes[graph.other(it,node)]}.firstOrNull{it.kind==GraphKind.CHAT}?.label.orEmpty()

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
                pages[tab]=GraphPage(placed(SourceGraph.build(inventory,parts,english)),works=SourceGraph.cards(inventory),parts=parts.associateBy{it.name})
            }
            GraphTab.EXPLORE->{
                val works=SourceGraph.all(OpenSourceInventory.load(context),OpenSourceInventory.entries(context,OpenSourceList.PARTS))
                pages[tab]=GraphPage(placed(ExploreGraph.build(works,english)),works=works)
            }
        }}
    }
    return pages[tab]
}

@Composable internal fun GraphScreen(state:ChatState,close:suspend (String)->List<Triple<String,String,Float>>,actions:GraphActions){
    val english=uiLabel("en","ms")=="en";val animated=aksaraMotionAllowed()
    var tab by rememberSaveable{mutableStateOf(GraphTab.SOURCE)}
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
    val graph=page.graph
    val scope=rememberCoroutineScope();val density=LocalDensity.current
    // What is close in meaning crosses the whole web, so it is there when it is asked for.
    var filter by remember{mutableStateOf(GraphFilter(close=tab!=GraphTab.MEMORY))}
    var spacing by rememberSaveable{mutableFloatStateOf(1f)}
    var words by rememberSaveable{mutableStateOf("")}
    var chosen by rememberSaveable{mutableStateOf<String?>(null)}
    var joined by rememberSaveable{mutableStateOf<String?>(null)}
    var joining by rememberSaveable{mutableStateOf(false)}
    var filters by rememberSaveable{mutableStateOf(false)}
    var tall by rememberSaveable{mutableStateOf(false)}
    val now=remember(graph){System.currentTimeMillis()}
    val time=remember(graph){if(tab==GraphTab.MEMORY)graph.time(now) else null}
    var span by remember(graph){mutableStateOf(0f to 1f)}
    val shown=remember(graph,filter,span,time){
        graph.shown(if(time==null||span==0f to 1f)filter else filter.copy(from=if(span.first<=0f)Long.MIN_VALUE else time.at(span.first),to=if(span.second>=1f)Long.MAX_VALUE else time.at(span.second)))}
    val picked=graph.index[chosen];val end=graph.index[joined]
    // A way through the links counts all of them, also those that are not drawn.
    val path=remember(graph,picked,end){if(picked!=null&&end!=null)graph.path(picked,end,graph.shown(GraphFilter())) else null}
    val found=remember(page,words,shown){page.matches(words).filter{shown.nodes[it]}}
    // The web of the chosen node takes the place of the whole one; the middle of the whole one is its own already.
    val own=picked!=null&&end==null&&!joining&&picked!=page.view.web.middle
    val near by produceState<Pair<String,GraphView>?>(null,page,chosen,own,english){
        if(!own){value=null;return@produceState}
        val node=checkNotNull(picked);val id=graph.nodes[node].id;val from=value?.second?:page.view
        // Bisik throws a thread to what was touched and leaps there; that place is then the middle of a web of its own.
        from.graph.index[id]?.takeIf{animated&&it!=from.web.middle}?.let{from.bisik.hunt(from.web.x[it],from.web.y[it])}
        val next=withContext(Dispatchers.Default){id to placed(page.about(node,tab,english),0)}
        if(animated)withTimeoutOrNull(1_600){snapshotFlow{from.bisik.arrived}.first{it}}
        value=next}
    LaunchedEffect(own){if(!own)page.view.bisik.release()}
    val inner=near?.takeIf{own}?.second;val view=inner?:page.view
    val whole=remember(view,shown){if(view===page.view)shown else view.graph.shown(GraphFilter())}
    val lit=remember(graph,view,picked,end,path,found,words){when{
        view!==page.view->null
        picked!=null&&end!=null->(path?:listOf(picked,end)).toSet()
        words.isNotBlank()&&picked==null->found.toSet()
        else->null
    }?.let{on->BooleanArray(graph.nodes.size){it in on}}}
    val sheet=when{filters->Sheet.FILTERS;picked==null->Sheet.NONE;end!=null->Sheet.PATH;else->Sheet.NODE}
    fun clear(){chosen=null;joined=null;joining=false;tall=false}
    val focus=androidx.compose.ui.platform.LocalFocusManager.current
    fun choose(node:Int?){
        focus.clearFocus()
        if(joining){if(node!=null&&node!=picked){joined=graph.nodes[node].id;joining=false};return}
        if(node==null){clear();return}
        joined=null;words="";chosen=graph.nodes[node].id
    }
    BackHandler(enabled=sheet!=Sheet.NONE||words.isNotBlank()){when{filters->filters=false;tall->tall=false;picked!=null->clear();else->words=""}}

    var space by remember{mutableStateOf(Size.Zero)};var covered by remember{mutableIntStateOf(0)}
    SideEffect{view.spacing=spread(spacing);view.density=density.density;view.room=Size(space.width,(space.height-covered).coerceAtLeast(0f))}
    val appear=remember(view){Animatable(if(view.placed&&view===page.view)1f else 0f)}
    LaunchedEffect(view,space,covered){
        if(space.height<=0||covered<=0)return@LaunchedEffect
        // The card of a node comes up in the same moment as its web, which then has the room that is left.
        if(!view.placed||view!==page.view)view.place(whole)
        if(appear.value<1f){if(animated)appear.animateTo(1f,tween(320)) else appear.snapTo(1f)}
    }
    LaunchedEffect(page.view,picked,end,covered){
        if(!page.view.placed||filters||view!==page.view)return@LaunchedEffect
        if(end==null)page.view.goBack(animated)
        else{page.view.keep();page.view.look(graph.nodes.indices.filter{lit?.get(it)==true},animated,1.6f)}
    }
    key(view){
        GraphCanvas(view,whole,lit,if(view===page.view)listOfNotNull(picked,end) else emptyList(),path.takeIf{view===page.view},
            uiLabel("Graph, ${whole.count} nodes","Graf, ${whole.count} nod"),animated,{appear.value},
            Modifier.fillMaxSize().onSizeChanged{space=Size(it.width.toFloat(),it.height.toFloat())},{at->scope.launch{view.nearer(at,whole,animated)}}){at->
            if(view===page.view)choose(at) else if(at!=view.web.middle)choose(at?.let{graph.index[view.graph.nodes[it].id]})
        }
    }

    Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().onSizeChanged{if(!tall)covered=it.height}){
        when(sheet){
            Sheet.NONE->Column(Modifier.fillMaxWidth().padding(horizontal=12.dp).padding(bottom=8.dp),verticalArrangement=Arrangement.spacedBy(6.dp)){
                if(words.isNotBlank())Found(page,found,::choose) else if(time!=null)Timeline(time,span,english){span=it}
                Row(Modifier.fillMaxWidth().padding(top=2.dp),horizontalArrangement=Arrangement.spacedBy(8.dp),verticalAlignment=Alignment.CenterVertically){
                    val ask=uiLabel(tab.findEn,tab.findMs)
                    Box(Modifier.weight(1f)){AksaraGlobalSearchField(words,{words=it},contentDescription=ask)}
                    Round("tune",uiLabel("Filters","Tapisan"),"graph-filters"){filters=true}
                }
            }
            Sheet.FILTERS->Panel(uiLabel("Filters","Tapisan"),"",{filters=false}){Filters(tab,graph,filter,{filter=it},spacing,{spacing=it;page.view.spacing=spread(it)})}
            Sheet.PATH->PathSheet(page,checkNotNull(picked),checkNotNull(end),path,actions,::clear)
            Sheet.NODE->if(joining)Panel(graph.nodes[checkNotNull(picked)].label,uiLabel("Tap another memory","Tekan memori yang lain"),{joining=false}){}
                else NodeSheet(tab,page,checkNotNull(picked),tall,{tall=it},english,actions,{joining=true;tall=false},{choose(it)},::clear)
        }
    }
}

@Composable private fun Round(icon:String,label:String,tag:String,onClick:()->Unit)=
    AksaraGlassSurface(Modifier.size(52.dp).aksaraMotionClick(onClick=onClick).semantics{contentDescription=label;role=Role.Button;testTag=tag},radius=26.dp,border=Color.Transparent,
        surfaceTint=if(AksaraThemeState.isDefault)null else AksaraThemeState.secondarySurface){
        AksaraIcon(icon,Modifier.align(Alignment.Center).size(20.dp),AksaraUnifiedGlass.primary,navigationInk=true)
    }

private fun kinds(tab:GraphTab)=when(tab){
    GraphTab.MEMORY->listOf(GraphKind.FACT,GraphKind.KNOWLEDGE,GraphKind.IDEA,GraphKind.PROJECT,GraphKind.PERSON,GraphKind.CHAT)
    GraphTab.SOURCE->listOf(GraphKind.PERSON,GraphKind.APP,GraphKind.MODEL,GraphKind.ENGINE,GraphKind.DESIGN,GraphKind.TOOL,GraphKind.PART,GraphKind.MANY,GraphKind.SHARED)
    GraphTab.EXPLORE->listOf(GraphKind.APP,GraphKind.FEATURE,GraphKind.ENGINE,GraphKind.CORTEX,GraphKind.SHARED)
}
/** One of it, and several. */
@Composable internal fun graphWord(kind:GraphKind,many:Boolean)=when(kind){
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

internal fun day(at:Long)=Instant.ofEpochMilli(at).atZone(ZoneId.systemDefault()).toLocalDate()
internal fun locale(english:Boolean)=if(english)Locale.ENGLISH else Locale.forLanguageTag("ms-MY")
internal fun shortDay(at:Long,english:Boolean):String {
    val date=day(at);val near=date.isAfter(day(System.currentTimeMillis()).minusMonths(11))
    return date.format(DateTimeFormatter.ofPattern(if(near)"d MMM" else "MMM yyyy",locale(english)))
}

/** How memory grew. Its two ends choose a time. */
@Composable private fun Timeline(time:GraphTime,span:Pair<Float,Float>,english:Boolean,onSpan:(Pair<Float,Float>)->Unit){
    val latest by rememberUpdatedState(span);val change by rememberUpdatedState(onSpan)
    val ink=AksaraUnifiedGlass.primary;val most=remember(time){time.bars.max().coerceAtLeast(1)}
    val until=if(span.second>=1f)uiLabel("today","hari ini") else shortDay(time.at(span.second),english)
    val label=shortDay(time.at(span.first),english)+" – "+until
    Canvas(Modifier.fillMaxWidth().height(40.dp).semantics{contentDescription=label;testTag="graph-timeline"}.pointerInput(time){
        var end=1
        detectHorizontalDragGestures(onDragStart={val at=it.x/size.width;end=if(kotlin.math.abs(at-latest.first)<kotlin.math.abs(at-latest.second))0 else 1}){move,_->
            move.consume();val at=(move.position.x/size.width).coerceIn(0f,1f)
            change(if(end==0)at.coerceAtMost(latest.second-.03f).coerceAtLeast(0f) to latest.second else latest.first to at.coerceAtLeast(latest.first+.03f).coerceAtMost(1f))
        }
    }){
        val wide=size.width/time.bars.size;val floor=size.height-6.dp.toPx();val pen=2.4.dp.toPx()
        time.bars.forEachIndexed{at,count->
            val x=wide*(at+.5f);val inside=(at+.5f)/time.bars.size in span.first..span.second
            val tall=3.dp.toPx()+(floor-10.dp.toPx())*kotlin.math.sqrt(count/most.toFloat())
            drawLine(ink.copy(alpha=if(inside).8f else .25f),Offset(x,floor),Offset(x,floor-tall),pen,StrokeCap.Round)
        }
        listOf(span.first,span.second).forEach{val x=(it*size.width).coerceIn(pen/2,size.width-pen/2);drawLine(ink,Offset(x,3.dp.toPx()),Offset(x,size.height-3.dp.toPx()),2.dp.toPx(),StrokeCap.Round)}
    }
}

@Composable private fun Found(page:GraphPage,found:List<Int>,onChoose:(Int)->Unit){
    AksaraGlassSurface(Modifier.fillMaxWidth(),radius=22.dp,border=Color.Transparent,surfaceTint=if(AksaraThemeState.isDefault)null else AksaraThemeState.surface){
        if(found.isEmpty())AksaraText(uiLabel("Nothing found","Tiada dijumpai"),Modifier.padding(16.dp),size=13f,color=AksaraUnifiedGlass.secondary)
        else LazyColumn(Modifier.fillMaxWidth().heightIn(max=196.dp),contentPadding=PaddingValues(vertical=6.dp)){
            items(found){at->val node=page.graph.nodes[at]
                Row(Modifier.fillMaxWidth().heightIn(min=46.dp).aksaraBouncyClick{onChoose(at)}.padding(horizontal=16.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(11.dp)){
                    GraphMark(node);AksaraText(node.label,Modifier.weight(1f),size=14f,line=19f,maxLines=1,overflow=TextOverflow.Ellipsis)
                    AksaraText(graphWord(node.kind,false),size=11.5f,line=16f,color=AksaraUnifiedGlass.secondary)
                }
            }
        }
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

@Composable private fun Filters(tab:GraphTab,graph:Graph,filter:GraphFilter,onFilter:(GraphFilter)->Unit,spacing:Float,onSpacing:(Float)->Unit){
    val counts=remember(graph){graph.nodes.filter{!it.inner}.groupingBy{it.kind}.eachCount()}
    kinds(tab).filter{it in counts}.forEach{kind->val on=kind !in filter.hidden;val name=graphWord(kind,true)
        Row(Modifier.fillMaxWidth().heightIn(min=42.dp).aksaraBouncyClick{onFilter(filter.copy(hidden=if(on)filter.hidden+kind else filter.hidden-kind))}
            .semantics(mergeDescendants=true){role=Role.Switch;toggleableState=androidx.compose.ui.state.ToggleableState(on)},verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(11.dp)){
            AksaraText(name,Modifier.weight(1f),size=14f,line=19f,weight=500)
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
