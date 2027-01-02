package my.aksara.nativeapp.feature.graph

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import my.aksara.nativeapp.core.design.*
import my.aksara.nativeapp.feature.chat.*
import my.aksara.nativeapp.feature.dashboard.openInBrowser

/** One thing in the long list of a card: what it is, a word about it at the right, and where it comes from. [id] is its node. */
internal class GraphRow(val id:String,val node:GraphNode,val name:String,val say:String,val from:String)

/** A card inside the page: the web stays in view above it. Pulled up it takes the whole page and shows its long list. */
@Composable internal fun Panel(title:String,about:String,onClose:()->Unit,tall:Boolean=false,onTall:((Boolean)->Unit)?=null,rows:List<GraphRow> = emptyList(),heading:String="",
    onRow:(GraphRow)->Unit={},buttons:List<Pair<String,()->Unit>> = emptyList(),content:@Composable ColumnScope.()->Unit){
    val most=(LocalConfiguration.current.screenHeightDp*.52f).dp;val motion=aksaraMotionAllowed()
    val far=with(LocalDensity.current){28.dp.toPx()};var pulled by remember{mutableFloatStateOf(0f)}
    val pull=if(onTall==null)Modifier else Modifier.draggable(rememberDraggableState{pulled+=it},Orientation.Vertical,onDragStarted={pulled=0f},onDragStopped={speed->
        val way=pulled+speed*.08f
        if(way<-far)onTall(true) else if(way>far){if(tall)onTall(false) else onClose()}
    })
    AksaraGlassSurface(Modifier.fillMaxWidth().then(if(motion)Modifier.animateContentSize(tween(260)) else Modifier).then(if(tall)Modifier.fillMaxHeight() else Modifier).padding(bottom=8.dp),radius=28.dp,border=Color.Transparent,
        surfaceTint=if(AksaraThemeState.isDefault)null else if(AksaraThemeState.isLight)AksaraThemeState.surface else AksaraThemeState.secondarySurface){
        Column(Modifier.fillMaxWidth().then(if(tall)Modifier.fillMaxHeight() else Modifier.heightIn(max=most)).semantics{testTag="graph-sheet"}.padding(start=20.dp,end=12.dp,bottom=14.dp)){
            Column(Modifier.fillMaxWidth().then(pull)){
                if(onTall!=null){
                    val say=if(tall)uiLabel("Show less","Papar kurang") else uiLabel("Show more","Papar lagi")
                    Box(Modifier.align(Alignment.CenterHorizontally).size(width=72.dp,height=18.dp).aksaraMotionClick{onTall(!tall)}.semantics{contentDescription=say;role=Role.Button;testTag="graph-sheet-pull"},contentAlignment=Alignment.Center){
                        Box(Modifier.size(width=32.dp,height=3.dp).clip(RoundedCornerShape(50)).background(AksaraUnifiedGlass.primary.copy(alpha=.22f)))}
                }else Spacer(Modifier.height(12.dp))
                Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.Top){
                    Column(Modifier.weight(1f).padding(top=4.dp)){
                        AksaraText(title,Modifier.semantics{heading()},size=18f,line=23f,weight=650,maxLines=3,overflow=TextOverflow.Ellipsis)
                        if(about.isNotBlank())AksaraText(about,Modifier.padding(top=3.dp),size=13f,line=18f,color=AksaraUnifiedGlass.secondary)
                    }
                    val shut=uiLabel("Close","Tutup")
                    Box(Modifier.size(40.dp).aksaraBouncyClick(onClick=onClose).semantics{contentDescription=shut;role=Role.Button},contentAlignment=Alignment.Center){AksaraIcon("close",Modifier.size(17.dp),AksaraUnifiedGlass.primary)}
                }
            }
            if(tall)LazyColumn(Modifier.weight(1f).fillMaxWidth().semantics{testTag="graph-sheet-list"}.padding(end=8.dp),contentPadding=PaddingValues(top=6.dp,bottom=6.dp)){
                item{Column(Modifier.fillMaxWidth(),content=content)}
                if(rows.isNotEmpty())item{
                    Column(Modifier.fillMaxWidth().padding(top=8.dp)){
                        Box(Modifier.fillMaxWidth().height(1.dp).background(AksaraUnifiedGlass.primary.copy(alpha=.1f)))
                        AksaraText(heading+" · "+rows.size,Modifier.padding(top=10.dp,bottom=4.dp).semantics{heading()},size=13f,line=18f,weight=650)
                    }
                }
                items(rows){row->
                    Row(Modifier.fillMaxWidth().heightIn(min=46.dp).aksaraMotionClick{onRow(row)}.padding(vertical=4.dp),verticalAlignment=Alignment.Top,horizontalArrangement=Arrangement.spacedBy(10.dp)){
                        GraphMark(row.node)
                        Column(Modifier.weight(1f)){
                            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(12.dp)){
                                AksaraText(row.name,Modifier.weight(1f),size=13.5f,line=19f,weight=600)
                                if(row.say.isNotBlank())AksaraText(row.say,Modifier.widthIn(max=150.dp),size=12f,line=19f,color=AksaraUnifiedGlass.secondary,textAlign=TextAlign.End)
                            }
                            if(row.from.isNotBlank())AksaraText(row.from,size=11.5f,line=16f,color=AksaraUnifiedGlass.secondary)
                        }
                    }
                }
            }else Column(Modifier.weight(1f,fill=false).verticalScroll(rememberScrollState()).padding(top=6.dp,end=8.dp),content=content)
            if(buttons.isNotEmpty())Row(Modifier.fillMaxWidth().padding(top=10.dp,end=8.dp),horizontalArrangement=Arrangement.spacedBy(8.dp)){
                buttons.forEach{(label,act)->AksaraButton(label,act,Modifier.weight(1f),size=14f,height=44.dp,radius=22.dp,fit=true)}}
        }
    }
}
@Composable private fun Line(name:String,value:String)=Row(Modifier.fillMaxWidth().heightIn(min=28.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(16.dp)){
    AksaraText(name,size=13f,line=18f,color=AksaraUnifiedGlass.secondary)
    AksaraText(value,Modifier.weight(1f).padding(vertical=4.dp),size=13f,line=18f,weight=550,textAlign=TextAlign.End)
}

/** An address as a person reads it: without its scheme, and without the pinned commit, which has a line of its own. */
internal fun plainAddress(source:String)=source.trim().replace(Regex("^https?://(www\\.)?"),"").replace(Regex("/(tree|commit|blob)/.*$"),"").trimEnd('/')
internal fun megabytes(bytes:Long)=java.util.Locale.ENGLISH.let{if(bytes>=100_000_000)"%.0f MB".format(it,bytes/1e6) else if(bytes>=100_000)"%.1f MB".format(it,bytes/1e6) else "%.0f kB".format(it,bytes/1e3)}
/** "24 · GPL 12, MIT 3, other 9" */
internal fun countedLicences(licences:List<String>,other:String)=licences.groupingBy{LicenceFamily.of(it)}.eachCount().let{counts->
    "${licences.size} · "+LicenceFamily.entries.filter{it in counts}.joinToString(", "){(it.label.ifBlank{other})+" "+counts.getValue(it)}}

@Composable internal fun NodeSheet(tab:GraphTab,page:GraphPage,at:Int,tall:Boolean,onTall:(Boolean)->Unit,english:Boolean,actions:GraphActions,onConnect:()->Unit,onChoose:(Int)->Unit,onClose:()->Unit)=when(tab){
    GraphTab.SOURCE->SourceSheet(page,at,tall,onTall,english,actions,onChoose,onClose)
    GraphTab.EXPLORE->ExploreSheet(page,at,tall,onTall,english,actions,onChoose,onClose)
    GraphTab.MEMORY->MemorySheet(page,at,tall,onTall,english,actions,onConnect,onChoose,onClose)
}
private fun list(node:GraphNode)=OpenSourceList.entries.firstOrNull{SourceGraph.LIST+it.name==node.id}
private fun Graph.others(at:Int,near:Boolean?=null)=around[at].filter{near==null||links[it].near==near}.map{nodes[other(it,at)]}

@Composable private fun SourceSheet(page:GraphPage,at:Int,tall:Boolean,onTall:(Boolean)->Unit,english:Boolean,actions:GraphActions,onChoose:(Int)->Unit,onClose:()->Unit){
    val graph=page.graph;val node=graph.nodes[at];val context=LocalContext.current
    val work=page.works[node.id];val piece=if(node.kind==GraphKind.PART)page.parts[node.label] else null;val address=work?.source?:piece?.source.orEmpty()
    // What a work holds: other works of the Journal that hang from it, then its parts. The middle holds every work.
    val held=remember(page,at){graph.around[at].map{graph.links[it]}.filter{!it.near&&it.from==at}.map{graph.nodes[it.to]}}
    val holds=held.filter{it.kind!=GraphKind.MANY}
    val rows=held.map{other->val source=page.works[other.id]?.source?:page.parts[other.label]?.source.orEmpty()
        GraphRow(other.id,other,other.label,other.licence.ifBlank{other.lines.firstOrNull().orEmpty()},if(other.kind==GraphKind.MANY)other.lines.getOrElse(1){""} else plainAddress(source))}
    val open:(()->Unit)?=address.takeIf{it.isNotBlank()}?.let{{runCatching{openInBrowser(context,it)};Unit}}
    val about=when{work!=null->if(english)work.descriptionEn else work.descriptionMs;node.kind==GraphKind.MANY->list(node)?.let{if(english)it.aboutEn else it.aboutMs}.orEmpty();node.kind==GraphKind.SELF->"";else->graphWord(node.kind,false)}
    val licences=uiLabel("Licence","Lesen") to actions.licences
    val explored=ExploreGraph.partOf(node.id)
    val other=uiLabel("other","lain-lain")
    Panel(node.label,about,onClose,tall,onTall.takeIf{rows.isNotEmpty()},rows,if(rows.any{page.works[it.id]?.group==SourceGraph.CRAFT})uiLabel("Made by Aksara","Dibuat oleh Aksara") else if(work?.group==SourceGraph.MAKERS)uiLabel("With","Bersama") else uiLabel("Parts and their sources","Bahagian dan sumbernya"),{row->graph.index[row.id]?.let(onChoose)},when{
        open!=null->listOf((if(journalRepository(address)!=null)"View Repo" else uiLabel("Source","Sumber")) to open,licences)
        node.kind==GraphKind.MANY->list(node)?.let{list->listOf(uiLabel("Open the list","Buka senarai") to {actions.list(list)})}.orEmpty()
        work!=null->emptyList()
        else->listOf(licences)}){
        if(work!=null&&work.name!=node.label&&work.group!=SourceGraph.CRAFT)Line(if(node.label=="Sara")uiLabel("Original model","Model asal") else uiLabel("Name","Nama"),work.name)
        if(work!=null&&work.origin.isNotBlank())Line(uiLabel("Developer","Pembangun"),work.origin)
        if(node.licence.isNotBlank())Line(uiLabel("Licence","Lesen"),node.licence)
        if(piece!=null&&piece.version.isNotBlank())Line(uiLabel("Version","Versi"),piece.version)
        if(address.isNotBlank())journalRepository(address).let{repo->if(repo!=null&&!tall)Line(uiLabel("Repository","Repositori"),repo.first+"/"+repo.second) else Line(uiLabel("Source","Sumber"),plainAddress(address))}
        val pinned=work?.let{Regex("/(?:tree|commit|blob)/([0-9a-f]{7})[0-9a-f]*").find(it.source)?.groupValues?.get(1)?:it.version}.orEmpty()
        if(pinned.isNotBlank())Line(uiLabel("Pinned at","Ditetapkan pada"),pinned)
        val licensed=holds.filter{it.licence.isNotBlank()}
        if(licensed.isNotEmpty())Line(if(node.kind==GraphKind.SELF)uiLabel("Works","Karya") else uiLabel("Parts","Bahagian"),countedLicences(licensed.map{it.licence},other))
        if(work!=null&&work.files>0)Line(uiLabel("In the app","Dalam aplikasi"),uiLabel("${work.files} file"+(if(work.files==1)"" else "s"),"${work.files} fail")+" · "+megabytes(work.bytes))
        if(node.kind==GraphKind.MANY)Line(uiLabel("Packages","Pakej"),node.count.toString())
        val made=work?.group==SourceGraph.MAKERS||work?.name=="Victoria Rubin"
        fun tied(near:Boolean,out:Boolean)=graph.around[at].map{graph.links[it]}.filter{it.near==near&&(it.from==at)==out}.joinToString{graph.nodes[if(out)it.to else it.from].label}.takeIf{it.isNotBlank()}
        if(node.kind!=GraphKind.SELF)tied(near=false,out=false)?.let{Line(if(made)uiLabel("With","Bersama") else uiLabel("Inside","Dalam"),it)}
        if(!made){tied(near=true,out=true)?.let{Line(uiLabel("Also uses","Turut menggunakan"),it)};if(explored==null)tied(near=true,out=false)?.let{Line(uiLabel("Used by","Digunakan oleh"),it)}}
        explored?.let{part->
            ExploreGraph.usedBy(part).takeIf{it.isNotEmpty()}?.let{Line(uiLabel("Used by","Digunakan oleh"),it.joinToString())}
            ExploreGraph.sharedWith(part).forEach{(engine,with)->Line(uiLabel("Shares $engine with","Kongsi $engine dengan"),with.joinToString())}
        }
    }
}
@Composable private fun ExploreSheet(page:GraphPage,at:Int,tall:Boolean,onTall:(Boolean)->Unit,english:Boolean,actions:GraphActions,onChoose:(Int)->Unit,onClose:()->Unit){
    val graph=page.graph;val node=graph.nodes[at];val context=LocalContext.current
    val part=ExploreGraph.part(node.id)?:return;val work=ExploreGraph.work(node.id,page.works);val aksara=uiLabel("Aksara, on this phone","Aksara, dalam telefon ini")
    // Where a part comes from: the work of the Journal that it is, a service, or Aksara itself.
    fun from(other:GraphNode)=ExploreGraph.work(other.id,page.works)?.let{plainAddress(it.source)+" · "+SourceGraph.licence(it.license)}?:when(other.id){"ILMU"->if(english)"YTL AI Labs, service" else "YTL AI Labs, perkhidmatan";else->aksara}
    val rows=graph.around[at].map{graph.links[it] to graph.nodes[graph.other(it,at)]}.filter{it.second.kind!=GraphKind.SELF}.sortedByDescending{it.first.near}
        .map{(link,other)->GraphRow(other.id,other,other.label,if(english)link.sayEn else link.sayMs,from(other))}
    val open=if(part.module.isNotBlank()||part.route.isNotBlank())uiLabel("Open ${part.id}","Buka ${part.id}") to {actions.part(part)} else null
    val repo=work?.source?.takeIf{it.isNotBlank()}?.let{source->(if(journalRepository(source)!=null)"View Repo" else uiLabel("Source","Sumber")) to {runCatching{openInBrowser(context,source)};Unit}}
    Panel(node.label,if(english)part.en else part.ms,onClose,tall,onTall.takeIf{rows.isNotEmpty()},rows,uiLabel("What it works with, and where that comes from","Yang bekerja dengannya, dan dari mana"),{row->graph.index[row.id]?.let(onChoose)},listOfNotNull(open,repo)){
        if(node.kind==GraphKind.SELF){
            graph.nodes.filter{it.kind!=GraphKind.SELF}.groupBy{it.kind}.forEach{(kind,all)->Line(graphWord(kind,true),all.size.toString())}
            return@Panel
        }
        if(work!=null){Line(uiLabel("Developer","Pembangun"),work.origin);Line(uiLabel("Licence","Lesen"),work.license)}else if(node.kind==GraphKind.SHARED||node.id=="Ubuntu")Line(uiLabel("Developer","Pembangun"),node.lines.firstOrNull().orEmpty())
        val shared=graph.others(at,true)
        graph.others(at,false).filter{it.kind!=GraphKind.SELF}.takeIf{it.isNotEmpty()}?.let{Line(uiLabel("Direct","Terus"),it.joinToString{other->other.label})}
        if(shared.isNotEmpty())Line(if(node.kind==GraphKind.SHARED)uiLabel("Used by","Digunakan oleh") else uiLabel("Shared","Dikongsi"),shared.joinToString{it.label})
        if(node.kind!=GraphKind.SHARED)shared.flatMap{other->graph.others(graph.index.getValue(other.id))}.filter{it.id!=node.id}.distinct()
            .takeIf{it.isNotEmpty()}?.let{Line(uiLabel("Also use them","Turut menggunakannya"),it.joinToString{other->other.label})}
    }
}

private fun clock(at:Long)=Instant.ofEpochMilli(at).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("HH:mm"))
@Composable private fun MemorySheet(page:GraphPage,at:Int,tall:Boolean,onTall:(Boolean)->Unit,english:Boolean,actions:GraphActions,onConnect:()->Unit,onChoose:(Int)->Unit,onClose:()->Unit){
    val graph=page.graph;val node=graph.nodes[at];val note=page.notes[node.id]
    val byYou=uiLabel("Written by you","Ditulis oleh kau");val unknown=uiLabel("Source not noted","Sumber tidak dicatat")
    /** The chat a memory was learned in, or that its owner typed it. */
    fun home(other:GraphNode)=cameFrom(graph,graph.index.getValue(other.id)).let{chat->if(chat.isNotBlank())"Chat: $chat" else if(page.notes[other.id]?.typed==true)byYou else unknown}
    val group=node.kind==GraphKind.TOPIC||node.kind==GraphKind.CHAT
    val memories=remember(page,at){if(group)graph.others(at,false).sortedByDescending{it.at} else emptyList()}
    val rows=memories.map{other->GraphRow(other.id,other,page.notes[other.id]?.text?:other.label,other.at.takeIf{it>0}?.let{shortDay(it,english)+", "+clock(it)}.orEmpty(),
        if(node.kind==GraphKind.CHAT)graph.others(graph.index.getValue(other.id)).firstOrNull{it.kind==GraphKind.TOPIC}?.label?:graphWord(other.kind,false) else home(other))}
    fun long(at:Long)=day(at).format(DateTimeFormatter.ofPattern("d MMMM yyyy",locale(english)))
    Panel(note?.text?:node.label,graphWord(node.kind,false),onClose,tall,onTall.takeIf{rows.isNotEmpty()},rows,uiLabel("Memories and where they came from","Memori dan asalnya"),{row->graph.index[row.id]?.let(onChoose)},
        listOf(uiLabel("Connect","Sambung") to onConnect,"Dreaming Memory" to actions.memory)){
        if(group){
            Line(uiLabel("Memories","Memori"),memories.size.toString())
            memories.groupingBy{it.kind}.eachCount().takeIf{it.size>1}?.forEach{(kind,count)->Line(graphWord(kind,true),count.toString())}
            if(node.kind==GraphKind.CHAT&&node.at>0)Line(uiLabel("Started","Bermula"),long(node.at))
            val times=memories.map{it.at}.filter{it>0}
            if(times.isNotEmpty()){val first=shortDay(times.min(),english);val last=shortDay(times.max(),english);Line(uiLabel("Learned","Dipelajari"),if(first==last)first else uiLabel("$first to $last","$first hingga $last"))}
            if(node.kind==GraphKind.TOPIC){
                val chats=memories.map{cameFrom(graph,graph.index.getValue(it.id))}.filter{it.isNotBlank()}.distinct().size;val typed=memories.any{page.notes[it.id]?.typed==true&&cameFrom(graph,graph.index.getValue(it.id)).isBlank()}
                listOfNotNull(if(chats>0)uiLabel("$chats chat"+(if(chats==1)"" else "s"),"$chats chat") else null,if(typed)uiLabel("you","kau") else null).takeIf{it.isNotEmpty()}?.let{Line(uiLabel("Came from","Datang dari"),it.joinToString(uiLabel(" and "," dan ")))}
            }
        }else{
            graph.others(at,false).filter{it.kind==GraphKind.TOPIC}.joinToString{it.label}.takeIf{it.isNotBlank()}?.let{Line(uiLabel("Topic","Topik"),it)}
            Line(uiLabel("Came from","Datang dari"),home(node).removePrefix("Chat: "))
            if(node.at>0)Line(uiLabel("Learned","Dipelajari"),long(node.at)+", "+clock(node.at))
            if(note!=null&&note.changes>0)Line(uiLabel("Changed","Berubah"),uiLabel("${note.changes} times","${note.changes} kali"))
            graph.others(at,true).takeIf{it.isNotEmpty()}?.let{Line(if(node.disputed)uiLabel("Disagrees with","Bercanggah dengan") else uiLabel("Close in meaning","Maksud hampir"),it.joinToString{other->other.label})}
        }
    }
}

@Composable internal fun PathSheet(page:GraphPage,from:Int,to:Int,path:List<Int>?,actions:GraphActions,onClose:()->Unit){
    val graph=page.graph;val links=(path?.size?:1)-1
    Panel(uiLabel("How they connect","Bagaimana ia bersambung"),
        if(path==null)uiLabel("Nothing joins them","Tiada yang menyambungkannya") else uiLabel(if(links==1)"1 link" else "$links links, the shortest way",if(links==1)"1 pautan" else "$links pautan, jalan terdekat"),onClose,
        buttons=listOf(uiLabel("Open Dreaming Memory","Buka Dreaming Memory") to actions.memory)){
        Spacer(Modifier.height(2.dp))
        val line=AksaraUnifiedGlass.primary.copy(alpha=.4f);val rows=path?:listOf(from,to)
        rows.forEachIndexed{place,at->val node=graph.nodes[at];val link=if(place==0||path==null)null else graph.linkBetween(rows[place-1],at)
            Row(Modifier.fillMaxWidth().height(32.dp).drawBehind{
                val x=5.dp.toPx();if(path!=null){if(place>0)drawLine(line,Offset(x,0f),Offset(x,size.height/2),1.dp.toPx());if(place<rows.lastIndex)drawLine(line,Offset(x,size.height/2),Offset(x,size.height),1.dp.toPx())}
            },verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)){
                GraphMark(node)
                AksaraText(node.label,Modifier.weight(1f),size=13.5f,line=18f,weight=550,maxLines=1,overflow=TextOverflow.Ellipsis)
                if(path!=null)AksaraText(if(link==null)uiLabel("start","mula") else if(!link.near&&(node.kind==GraphKind.TOPIC||graph.nodes[rows[place-1]].kind==GraphKind.TOPIC))uiLabel("topic","topik") else if(!link.near)uiLabel("came from","datang dari") else if(link.score>=1f)uiLabel("disagrees","bercanggah") else uiLabel("close in meaning","maksud hampir"),size=12f,line=16f,color=AksaraUnifiedGlass.secondary)
            }
        }
    }
}
