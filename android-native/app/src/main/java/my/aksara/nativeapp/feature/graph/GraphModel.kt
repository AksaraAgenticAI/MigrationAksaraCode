package my.aksara.nativeapp.feature.graph

import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/** What a node is. The colour and the size of a node say this and nothing else. */
internal enum class GraphKind {
    SELF,TOPIC,FACT,KNOWLEDGE,IDEA,PROJECT,PERSON,CHAT,
    APP,MODEL,ENGINE,DESIGN,TOOL,PART,MANY,
    FEATURE,CORTEX,SHARED
}
/** [size] is a radius in dp at the ordinary zoom. [at] is when it became known, 0 when that was not noted. [count] is
 * shown after the name of a node that stands for several things. */
internal data class GraphNode(val id:String,val label:String,val kind:GraphKind,val size:Float,val at:Long=0,val count:Int=0,
    val disputed:Boolean=false,val licence:String="")
/** [near] is a link by closeness or sharing, drawn dashed; any other is where something came from. */
internal data class GraphLink(val from:Int,val to:Int,val near:Boolean=false,val score:Float=1f,val sayEn:String="",val sayMs:String="")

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
    /** Nodes up to [steps] links from [start], over what is shown. */
    fun within(start:Int,steps:Int,shown:GraphShown):Set<Int> {
        val seen=linkedSetOf(start);var edge=listOf(start)
        repeat(steps){edge=edge.flatMap{node->around[node].filter{shown.links[it]}.map{other(it,node)}}.filter{shown.nodes[it]&&seen.add(it)}}
        return seen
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
    fun link(from:String,to:String,near:Boolean=false,score:Float=1f,sayEn:String="",sayMs:String=""){
        if(from==to||from !in nodes||to !in nodes||(to to from) in links)return
        links.putIfAbsent(from to to,GraphLink(0,0,near,score,sayEn,sayMs))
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

/**
 * Places the nodes: linked ones pull together, all push apart, and the whole stays round its middle. The same graph is
 * always placed the same way. Far groups are taken as one (Barnes-Hut), so thousands of nodes stay quick.
 */
internal class GraphLayout(private val graph:Graph,private val tall:Float=1.35f) {
    val x=FloatArray(graph.nodes.size);val y=FloatArray(graph.nodes.size)
    private val dx=FloatArray(x.size);private val dy=FloatArray(x.size)
    private val weight=FloatArray(x.size){graph.nodes[it].size/6f+.5f}
    private val degree=IntArray(x.size){graph.around[it].size}
    private var heat=1f
    private val many=x.size>1200
    private var turn=0
    val settled get()=heat<.02f||x.size<2
    init {
        // Spread like the seeds of a sunflower, the most linked in the middle.
        x.indices.sortedByDescending{degree[it]}.forEachIndexed{place,node->
            val far=14f*sqrt(place+.5f);val turn=place*2.3999632f
            x[node]=cos(turn)*far;y[node]=sin(turn)*far*tall
        }
    }
    fun step(times:Int=1){repeat(times){if(!settled)once()}}
    fun settle(check:()->Unit={}){while(!settled){check();once()}}
    private fun once(){
        dx.fill(0f);dy.fill(0f)
        push()
        for(link in graph.links){
            val a=link.from;val b=link.to
            val gx=x[b]-x[a];val gy=y[b]-y[a];val gap=max(sqrt(gx*gx+gy*gy),.1f)
            val rest=(if(link.near)70f else 20f)+graph.nodes[a].size+graph.nodes[b].size
            // A node with many links is not dragged about by each of them.
            val pull=(gap-rest)/gap*(if(link.near).03f else .5f)/max(1f,sqrt(min(degree[a],degree[b]).toFloat()))
            val share=degree[a].toFloat()/(degree[a]+degree[b])
            dx[a]+=gx*pull*(1-share);dy[a]+=gy*pull*(1-share);dx[b]-=gx*pull*share;dy[b]-=gy*pull*share
        }
        for(at in x.indices){
            val hold=if(degree[at]==0).05f else .035f
            dx[at]-=x[at]*hold*tall*tall;dy[at]-=y[at]*hold/(tall*tall)
            val far=sqrt(dx[at]*dx[at]+dy[at]*dy[at]);val most=24f*heat+1f
            val part=if(far>most)most/far else 1f
            x[at]+=dx[at]*part*max(heat,.12f);y[at]+=dy[at]*part*max(heat,.12f)
        }
        // Thousands of nodes cool sooner, and make room for each other only now and then until the end.
        if(!many||heat<.06f||++turn%4==0)apart()
        heat*=if(many).965f else .985f
    }
    // A quadtree in flat arrays: four places for each cell, and the middle and weight of what it holds.
    private var child=IntArray(0);private var body=IntArray(0);private var cx=FloatArray(0);private var cy=FloatArray(0);private var mass=FloatArray(0);private var cells=0
    private fun cell():Int {
        if(cells==body.size){val size=max(64,cells*2);child=child.copyOf(size*4);body=body.copyOf(size);cx=cx.copyOf(size);cy=cy.copyOf(size);mass=mass.copyOf(size)}
        child.fill(-1,cells*4,cells*4+4);body[cells]=-1;cx[cells]=0f;cy[cells]=0f;mass[cells]=0f
        return cells++
    }
    private val stack=IntArray(512);private val wide=FloatArray(512)
    private fun push(){
        var half=1f;for(at in x.indices)half=max(half,max(kotlin.math.abs(x[at]),kotlin.math.abs(y[at])))
        half+=1f;cells=0;cell()
        for(at in x.indices)insert(at,half)
        for(cell in 0 until cells)if(mass[cell]>0){cx[cell]/=mass[cell];cy[cell]/=mass[cell]}
        for(at in x.indices){
            var top=0;stack[0]=0;wide[0]=half*2
            while(top>=0){
                val cell=stack[top];val width=wide[top];top--
                if(mass[cell]==0f||body[cell]==at)continue
                val gx=x[at]-cx[cell];val gy=y[at]-cy[cell];val far=gx*gx+gy*gy
                val inner=body[cell]<0
                if(inner&&width*width>far*.81f){for(part in 0..3)child[cell*4+part].let{if(it>=0){top++;stack[top]=it;wide[top]=width/2}};continue}
                if(far>REACH*REACH)continue
                val force=PUSH*mass[cell]*weight[at]/max(far,16f)
                dx[at]+=gx*force;dy[at]+=gy*force
            }
        }
    }
    private fun insert(node:Int,span:Float){
        var cell=0;var half=span;var mx=0f;var my=0f;var deep=0
        while(true){
            val w=weight[node]
            val held=body[cell]
            if(mass[cell]==0f){body[cell]=node;cx[cell]=x[node]*w;cy[cell]=y[node]*w;mass[cell]=w;return}
            cx[cell]+=x[node]*w;cy[cell]+=y[node]*w;mass[cell]+=w
            if(++deep>24){body[cell]=-1;return}
            half/=2
            if(held>=0){
                body[cell]=-1
                val part=(if(x[held]>mx)1 else 0)+(if(y[held]>my)2 else 0)
                val next=cell();child[cell*4+part]=next
                val v=weight[held];body[next]=held;cx[next]=x[held]*v;cy[next]=y[held]*v;mass[next]=v
            }
            val part=(if(x[node]>mx)1 else 0)+(if(y[node]>my)2 else 0)
            mx+=if(part and 1==1)half else -half;my+=if(part and 2==2)half else -half
            var next=child[cell*4+part]
            if(next<0){next=cell();child[cell*4+part]=next}
            cell=next
        }
    }
    /** No node lies on another: neighbours are found in a grid of the widest node. */
    private fun apart(){
        val wide=graph.nodes.maxOf{it.size}*2+GAP
        val grid=HashMap<Long,MutableList<Int>>()
        fun key(a:Int,b:Int)=a.toLong() shl 32 xor (b.toLong() and 0xffffffffL)
        for(at in x.indices){
            val column=Math.floorDiv(x[at].toInt(),wide.toInt());val row=Math.floorDiv(y[at].toInt(),wide.toInt())
            for(a in column-1..column+1)for(b in row-1..row+1)grid[key(a,b)]?.forEach{other->
                val need=graph.nodes[at].size+graph.nodes[other].size+GAP
                val gx=x[at]-x[other];val gy=y[at]-y[other];val gap=sqrt(gx*gx+gy*gy)
                if(gap<need){
                    val way=if(gap>.01f)(need-gap)/gap/2 else 1f
                    val mx=if(gap>.01f)gx*way else need/2;val my=if(gap>.01f)gy*way else 0f
                    // The larger stays; the smaller gives way.
                    val share=graph.nodes[other].size/(graph.nodes[at].size+graph.nodes[other].size)*2
                    x[at]+=mx*share;y[at]+=my*share;x[other]-=mx*(2-share);y[other]-=my*(2-share)
                }
            }
            grid.getOrPut(key(column,row)){mutableListOf()}+=at
        }
    }
    private companion object{const val PUSH=34f;const val REACH=420f;const val GAP=5f}
}
