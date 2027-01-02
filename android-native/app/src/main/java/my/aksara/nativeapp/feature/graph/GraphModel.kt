package my.aksara.nativeapp.feature.graph

import kotlin.math.min

/** What a node is. */
internal enum class GraphKind {
    SELF,TOPIC,FACT,KNOWLEDGE,IDEA,PROJECT,PERSON,CHAT,
    APP,MODEL,ENGINE,DESIGN,TOOL,PART,MANY,
    FEATURE,CORTEX,SHARED
}
/** [size] is a radius in dp at the ordinary zoom. [at] is when it became known, 0 when that was not noted. [count] is how
 * many things a node stands for. [lines] are written under its name. An [inner] node is seen only in the web of what holds it.
 * [art] is the picture of a node and [glyph] the name of its line icon; without either it is a knot in the web. */
internal data class GraphNode(val id:String,val label:String,val kind:GraphKind,val size:Float,val at:Long=0,val count:Int=0,
    val disputed:Boolean=false,val licence:String="",val lines:List<String> = emptyList(),val inner:Boolean=false,
    val art:Int=0,val glyph:String="") {val drawn get()=art!=0||glyph.isNotEmpty()}
/** [near] is a link by closeness or sharing; any other is where something came from.
 * The ends of a [far] link need not stand near each other: a long thread joins them. */
internal data class GraphLink(val from:Int,val to:Int,val near:Boolean=false,val score:Float=1f,val sayEn:String="",val sayMs:String="",val far:Boolean=false)

internal class Graph(val nodes:List<GraphNode>,val links:List<GraphLink>) {
    val index:Map<String,Int> = nodes.withIndex().associate{it.value.id to it.index}
    /** Places in [links], for each node. */
    val around:List<IntArray>
    init {
        val rows=List(nodes.size){ArrayList<Int>(4)}
        links.forEachIndexed{at,link->rows[link.from]+=at;if(link.to!=link.from)rows[link.to]+=at}
        around=rows.map{it.toIntArray()}
    }
    fun other(link:Int,node:Int)=links[link].let{if(it.from==node)it.to else it.from}
    val isEmpty get()=nodes.isEmpty()
    /** A node with everything that is linked to it, as a graph of its own. [say] writes the lines under a neighbour. */
    fun around(node:Int,leave:(GraphNode)->Boolean={false},say:(GraphNode,GraphLink)->List<String>):Graph {
        val builder=GraphBuilder();val middle=nodes[node];builder.node(middle)
        around[node].map{links[it] to nodes[other(it,node)]}.filterNot{(_,other)->leave(other)}.forEach{(link,other)->
            builder.node(other.copy(size=if(other.drawn)other.size else other.size.coerceIn(2.5f,4f),lines=say(other,link),inner=false))
            builder.link(middle.id,other.id,near=link.near,score=link.score,sayEn=link.sayEn,sayMs=link.sayMs)}
        return builder.build()
    }
    /** The nodes of the shortest way between two, both included, or null when nothing shown joins them. */
    fun path(start:Int,end:Int,shown:GraphShown):List<Int>? {
        val before=IntArray(nodes.size){-1};before[start]=start
        val queue=ArrayDeque(listOf(start))
        while(queue.isNotEmpty()){
            val node=queue.removeFirst()
            if(node==end)break
            for(link in around[node])if(shown.links[link]){val next=other(link,node);if(shown.nodes[next]&&before[next]<0){before[next]=node;queue+=next}}
        }
        if(before[end]<0)return null
        return generateSequence(end){node->before[node].takeIf{it!=node}}.toList().asReversed()
    }
    fun linkBetween(a:Int,b:Int)=around[a].firstOrNull{other(it,a)==b}?.let(links::get)
}

/** Builds a graph by names. A link to something that is not there is left out. */
internal class GraphBuilder {
    private val nodes=LinkedHashMap<String,GraphNode>()
    private val links=LinkedHashMap<Pair<String,String>,GraphLink>()
    fun node(node:GraphNode){nodes.putIfAbsent(node.id,node)}
    fun link(from:String,to:String,near:Boolean=false,score:Float=1f,sayEn:String="",sayMs:String="",far:Boolean=false){
        if(from==to||from !in nodes||to !in nodes||(to to from) in links)return
        links.putIfAbsent(from to to,GraphLink(0,0,near,score,sayEn,sayMs,far))
    }
    fun build(change:(GraphNode,links:Int)->GraphNode={node,_->node}):Graph {
        val place=nodes.keys.withIndex().associate{it.value to it.index}
        val joined=IntArray(nodes.size)
        val rows=links.map{(ends,link)->link.copy(from=place.getValue(ends.first),to=place.getValue(ends.second)).also{joined[it.from]++;joined[it.to]++}}
        return Graph(nodes.values.mapIndexed{at,node->change(node,joined[at])},rows)
    }
}

internal enum class GraphShow{EVERYTHING,DISAGREEING,UNLINKED}
/** What the owner chose to see. Nothing here changes the graph or what is remembered. */
internal data class GraphFilter(val hidden:Set<GraphKind> = emptySet(),val cameFrom:Boolean=true,val close:Boolean=true,
    val show:GraphShow=GraphShow.EVERYTHING,val closeness:Float=0f,val from:Long=Long.MIN_VALUE,val to:Long=Long.MAX_VALUE)
internal class GraphShown(val nodes:BooleanArray,val links:BooleanArray){val count=nodes.count{it}}

internal fun Graph.shown(filter:GraphFilter):GraphShown {
    val near=links.filter{it.near&&it.score<1f}.map{it.score}
    val least=if(near.isEmpty())0f else near.min()+(near.max()-near.min())*filter.closeness
    val visible=BooleanArray(nodes.size){at->val node=nodes[at]
        node.kind !in filter.hidden&&(node.at==0L||node.at in filter.from..filter.to)&&
            (filter.show!=GraphShow.DISAGREEING||node.disputed||node.kind==GraphKind.TOPIC||node.kind==GraphKind.CHAT)}
    val joined=BooleanArray(links.size){at->val link=links[at]
        visible[link.from]&&visible[link.to]&&(if(link.near)filter.close&&(link.score>=1f||link.score>=least) else filter.cameFrom)}
    if(filter.show==GraphShow.UNLINKED){
        nodes.indices.forEach{at->if(around[at].any{joined[it]})visible[at]=false}
        joined.fill(false)
        nodes.indices.forEach{if(nodes[it].kind==GraphKind.TOPIC||nodes[it].kind==GraphKind.CHAT)visible[it]=false}
    }else nodes.indices.forEach{at->
        // A topic or a chat says something only together with what belongs to it.
        val kind=nodes[at].kind
        if((kind==GraphKind.TOPIC||kind==GraphKind.CHAT)&&around[at].none{link->joined[link]&&nodes[other(link,at)].kind.let{it!=GraphKind.TOPIC&&it!=GraphKind.CHAT}})visible[at]=false
    }
    links.indices.forEach{if(joined[it]&&!(visible[links[it].from]&&visible[links[it].to]))joined[it]=false}
    return GraphShown(visible,joined)
}

/** How many became known in each of [bars] equal stretches, from the first to [now]. Empty without two different days. */
internal class GraphTime(val first:Long,val last:Long,val bars:IntArray) {
    fun at(part:Float)=first+((last-first)*part.coerceIn(0f,1f).toDouble()).toLong()
}
internal fun Graph.time(now:Long,bars:Int=46):GraphTime? {
    val times=nodes.filter{it.at>0&&it.kind!=GraphKind.TOPIC&&it.kind!=GraphKind.CHAT}.map{min(it.at,now)}
    val first=times.minOrNull()?:return null
    if(now-first<86_400_000L)return null
    return GraphTime(first,now,IntArray(bars).also{counts->times.forEach{counts[((it-first).toDouble()/(now-first)*(bars-1)).toInt()]++}})
}
