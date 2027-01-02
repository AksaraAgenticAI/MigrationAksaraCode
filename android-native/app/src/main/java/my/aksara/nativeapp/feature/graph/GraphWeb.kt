package my.aksara.nativeapp.feature.graph

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

/** The silk, as an orb weaver spins it: threads that run out of the middle at [turns] and past the edge, and a close weave
 * across them. [far] says for each thread how far from the middle each crossing is. Places are in dp from the middle. */
internal class GraphSilk(val turns:FloatArray,private val far:Array<FloatArray>,private val flat:Float=1f) {
    val threads get()=turns.size
    val rings=far.firstOrNull()?.size?:0
    fun x(thread:Int,ring:Int)=cos(turns[thread])*far[thread][ring]
    fun y(thread:Int,ring:Int)=sin(turns[thread])*far[thread][ring]*flat
    fun endX(thread:Int)=x(thread,rings-1)*BEYOND
    fun endY(thread:Int)=y(thread,rings-1)*BEYOND
    fun next(thread:Int)=(thread+1)%threads
    /** The thread that is the mirror of another, in a web that was [spun]. */
    fun mirror(thread:Int)=(threads-thread)%threads
    /** Where the cross thread after [thread] hangs to, a little towards the middle. */
    fun bendX(thread:Int,ring:Int)=(x(thread,ring)+x(next(thread),ring))/2*HANG
    fun bendY(thread:Int,ring:Int)=(y(thread,ring)+y(next(thread),ring))/2*HANG

    private var bestX=0f;private var bestY=0f;private var best=0f
    private fun near(px:Float,py:Float,ax:Float,ay:Float,bx:Float,by:Float){
        val dx=bx-ax;val dy=by-ay;val length=dx*dx+dy*dy
        val part=if(length==0f)0f else (((px-ax)*dx+(py-ay)*dy)/length).coerceIn(0f,1f)
        val x=ax+dx*part;val y=ay+dy*part;val gap=(px-x)*(px-x)+(py-y)*(py-y)
        if(gap<best){best=gap;bestX=x;bestY=y}
    }
    /** The place on a thread nearest to one in the air, or that place itself when no thread is within [reach]. */
    fun hold(px:Float,py:Float,reach:Float):Pair<Float,Float> {
        best=reach*reach;bestX=px;bestY=py
        for(thread in turns.indices){
            near(px,py,0f,0f,endX(thread),endY(thread))
            for(ring in 0 until rings){
                // The hanging thread as two straight halves, through the point where it hangs lowest.
                val ax=x(thread,ring);val ay=y(thread,ring);val bx=x(next(thread),ring);val by=y(next(thread),ring)
                val mx=(ax+bx)/4+bendX(thread,ring)/2;val my=(ay+by)/4+bendY(thread,ring)/2
                near(px,py,ax,ay,mx,my);near(px,py,mx,my,bx,by)
            }
        }
        return bestX to bestY
    }
    companion object{const val TURN=(2*PI).toFloat();private const val BEYOND=1.25f;private const val HANG=.955f

        /** A web in a frame [wide] and [tall] from its middle. Its left is the mirror of its right, and it is a little uneven,
         * as no spider measures. [threads] is even: one runs straight up and one straight down. */
        fun spun(wide:Float,tall:Float,threads:Int,rings:Int,seed:Int=5):GraphSilk {
            val random=Random(seed);val half=threads/2
            val turns=FloatArray(threads);val far=Array(threads){FloatArray(rings)}
            for(thread in 0..half){
                val straight=thread==0||thread==half;val turn=(thread+(if(straight)0f else (random.nextFloat()-.5f)*.3f))/threads*TURN-TURN/4
                // Between an ellipse and a rectangle, so that the corners are part of the web.
                val edge=1f/((abs(cos(turn))/wide).pow(3.4f)+(abs(sin(turn))/tall).pow(3.4f)).pow(1/3.4f)
                val row=FloatArray(rings){ring->edge*(.17f+.83f*max(0f,(ring+(random.nextFloat()-.5f)*.24f)/(rings-1)))}
                turns[thread]=turn;far[thread]=row
                if(!straight){turns[threads-thread]=TURN/2-turn;far[threads-thread]=row}
            }
            return GraphSilk(turns,far)
        }
    }
}
/** Where a name stands, from its node: [x] and [y] are its left top. Its lines are centred. */
internal class GraphSpot(val x:Float,val y:Float,val wide:Float,val tall:Float)

/** Names as they are drawn in a web at zoom 1. The widths are close enough to keep names apart. */
internal object GraphType {
    const val NAME=8.25f;const val INNER=7.5f;const val LINE=6.5f;const val NAME_TALL=9f;const val LINE_TALL=7.25f
    fun short(label:String)=if(label.length<=28)label else label.take(27).trimEnd()+"…"
    private fun wide(text:String,size:Float,each:Float)=short(text).sumOf{(if(it.code>=0x2E80)1f else each).toDouble()}.toFloat()*size
    fun wide(node:GraphNode,strong:Boolean)=max(wide(node.label,if(strong)NAME else INNER,if(strong).56f else .52f),node.lines.maxOfOrNull{wide(it,LINE,.515f)}?:0f)+4f
    fun tall(node:GraphNode)=NAME_TALL+node.lines.size*LINE_TALL
}

/**
 * Places a graph on a spider's web: what it is about in the middle, every other node tied where two threads cross, and
 * what belongs together close together. The same graph is always placed the same way.
 */
internal class GraphWeb(private val graph:Graph,val middle:Int?,private val check:()->Unit={}) {
    val x=FloatArray(graph.nodes.size);val y=FloatArray(graph.nodes.size)
    val spots=arrayOfNulls<GraphSpot>(graph.nodes.size)
    /** What holds a node, or -1 when it hangs from the middle itself or from nothing. */
    val holder=IntArray(graph.nodes.size){-1}
    /** How many names and nodes cover each other in the chosen places, for the tests. */
    var clashes=0;private set
    private val inside=graph.nodes.indices.filter{it!=middle&&!graph.nodes[it].inner}
    private val insideSet=inside.toHashSet()
    /** What hangs from the middle, each with all that hangs from it. */
    private val held=LinkedHashMap<Int,MutableList<Int>>()
    val strong=BooleanArray(graph.nodes.size)
    val silk:GraphSilk

    init {
        hold()
        held.keys.forEach{strong[it]=true};middle?.let{strong[it]=true};inside.forEach{if(graph.around[it].any{link->graph.links[link].far})strong[it]=true}
        val named=held.keys.size+held.values.sumOf{row->row.count(::named)}
        silk=if(named>MOST)wound() else woven(named,60,1).let{if(clashes==0)it else woven(named,46,12)}
        middle?.let{spots[it]=GraphSpot(-GraphType.wide(graph.nodes[it],true)/2,UNDER,GraphType.wide(graph.nodes[it],true),GraphType.tall(graph.nodes[it]))}
        graph.nodes.indices.filter{graph.nodes[it].inner}.forEach{node->
            graph.around[node].map{graph.other(it,node)}.firstOrNull{!graph.nodes[it].inner}?.let{x[node]=x[it];y[node]=y[it]}}
    }
    /** A single small memory carries no name in the whole web; its own web and the lists name it. */
    private fun named(node:Int)=graph.nodes[node].let{it.label.isNotBlank()&&(it.size>=NAMED||it.kind !in SINGLE)}

    /** Whether a thread runs from the middle to a node. Where a web is about nothing in particular, all hang from it. */
    fun fromMiddle(node:Int)=node!=middle&&holder[node]<0&&(middle==null||graph.linkBetween(middle,node)!=null)

    private fun hold(){
        val seen=BooleanArray(graph.nodes.size);middle?.let{seen[it]=true}
        fun below(node:Int)=graph.around[node].filter{!graph.links[it].near}.map{graph.other(it,node)}.filter{it in insideSet&&!seen[it]}
        val first=if(middle!=null)graph.around[middle].map{graph.other(it,middle)}.filter{it in insideSet}
            else graph.nodes.indices.filter{it in insideSet&&graph.nodes[it].kind.let{kind->kind==GraphKind.TOPIC||kind==GraphKind.CHAT}}
        first.forEach{seen[it]=true;held[it]=mutableListOf()}
        // A memory hangs from its chat before its topic: the chat says where it came from.
        first.sortedByDescending{graph.nodes[it].kind==GraphKind.CHAT}.forEach{top->
            var edge=listOf(top)
            while(edge.isNotEmpty())edge=edge.flatMap{from->below(from).filter{middle!=null||graph.nodes[it].kind!=GraphKind.CHAT}.onEach{seen[it]=true;holder[it]=from;held.getValue(top)+=it}}
        }
        inside.filter{!seen[it]}.forEach{held[it]=mutableListOf()}
    }
    /** Nodes without a name stand close round what holds them, in the order of a sunflower. */
    private fun cluster(count:Int)=if(count==0)0f else 6f+sqrt(count.toFloat())*3.9f
    private fun gather(top:Int,below:List<Int>)=below.forEachIndexed{place,node->val away=6f+sqrt(place+.6f)*3.9f;val spin=place*2.3999632f;x[node]=x[top]+cos(spin)*away;y[node]=y[top]+sin(spin)*away}

    // ---- up to a hundred names: looks for the crossings where they cover each other least and have the shortest ties ----

    private class Row(val node:Int,val size:Float,val wide:Float,val tall:Float)
    /** What is placed in one move: two that hold equally much, each the mirror of the other, or one by itself. */
    private class Twin(val a:Int,val b:Int)
    private fun below(node:Int)=held.getValue(generateSequence(node){holder[it].takeIf{up->up>=0}}.last()).filter{holder[it]==node&&named(it)}
    private fun shape(node:Int):String=below(node).map(::shape).sorted().joinToString("","(",")")
    private fun pairs(rowOf:IntArray):List<Twin> {
        val pairs=ArrayList<Twin>()
        fun match(a:Int,b:Int){pairs+=Twin(rowOf[a],rowOf[b]);below(a).sortedBy(::shape).zip(below(b).sortedBy(::shape)).forEach{(one,two)->match(one,two)}}
        fun divide(nodes:List<Int>){
            val alone=ArrayList<Int>()
            nodes.groupBy{shape(it) to graph.nodes[it].drawn}.values.forEach{same->same.chunked(2).forEach{if(it.size==2)match(it[0],it[1]) else alone+=it[0]}}
            alone.groupBy(::shape).values.forEach{same->same.chunked(2).forEach{if(it.size==2)match(it[0],it[1]) else{pairs+=Twin(rowOf[it[0]],-1);divide(below(it[0]))}}}
        }
        divide(held.keys.toList());return pairs
    }
    /** A web for more than [crowd] names is taller. It is looked at afresh until no name covers another, [times] at most. */
    private fun woven(named:Int,crowd:Int,times:Int):GraphSilk {
        val whole=middle==null||graph.nodes[middle].kind==GraphKind.SELF
        val wide=if(whole)161f else 150f
        val tall=when{whole->if(middle==null)232f else 252f;named<=8->96f;named<=14->132f;else->168f}*(if(named>crowd)sqrt(named/crowd.toFloat()) else 1f)
        val silk=GraphSilk.spun(wide,tall,if(named<=14)22 else 30,max(7,(tall/19.4f).roundToInt()))
        val rows=ArrayList<Row>();val rowOf=IntArray(graph.nodes.size){-1};val clusters=LinkedHashMap<Int,List<Int>>()
        held.forEach{(top,below)->
            (listOf(top)+below.filter(::named)).forEach{node->
                val around=if(node==top)below.filter{!named(it)} else emptyList();if(around.isNotEmpty())clusters[node]=around
                rowOf[node]=rows.size;rows+=Row(node,max(graph.nodes[node].size,cluster(around.size)),GraphType.wide(graph.nodes[node],strong[node]),GraphType.tall(graph.nodes[node]))}
        }
        if(rows.isEmpty())return silk
        val ties=List(rows.size){ArrayList<Pair<Int,Float>>(4)}
        graph.links.filterNot{it.far}.forEach{link->val a=rowOf[link.from];val b=rowOf[link.to];if(a>=0&&b>=0&&!(middle==null&&link.near)){val pull=if(link.near).8f else 1.1f;ties[a]+=b to pull;ties[b]+=a to pull}}
        val tied=BooleanArray(rows.size){fromMiddle(rows[it].node)}

        val alone=BooleanArray(rows.size)
        val person=BooleanArray(rows.size){graph.nodes[rows[it].node].let{node->node.kind==GraphKind.PERSON&&node.art!=0}}
        // Every crossing that leaves the middle and its spider free.
        val hole=floatArrayOf(-42f,-40f,42f,UNDER+(middle?.let{GraphType.tall(graph.nodes[it])}?:0f)+2f).also{if(middle!=null){val half=GraphType.wide(graph.nodes[middle],true)/2;it[0]=min(it[0],-half);it[2]=max(it[2],half)}}
        val cx=ArrayList<Float>();val cy=ArrayList<Float>();val threadOf=ArrayList<Int>();val ringOf=ArrayList<Int>()
        for(thread in 0 until silk.threads)for(ring in 1 until silk.rings){val px=silk.x(thread,ring);val py=silk.y(thread,ring)
            if(hypot(px,py)>=FREE&&!(px in hole[0]..hole[2]&&py in hole[1]..hole[3])){cx+=px;cy+=py;threadOf+=thread;ringOf+=ring}}
        // More names than crossings cannot be: the frame grows with them.
        val places=cx.size;check(places>=rows.size){"${rows.size} names on $places crossings"}
        var random=Random(7);val at=IntArray(rows.size);val above=BooleanArray(rows.size);val taken=BooleanArray(places)
        val mirror=IntArray(places){place->val thread=silk.mirror(threadOf[place]);(0 until places).first{threadOf[it]==thread&&ringOf[it]==ringOf[place]}}
        val pairs=pairs(rowOf);val twos=pairs.filter{it.b>=0};val ones=pairs.filter{it.b<0}
        // Left, top, right, bottom of each name, and of each node.
        fun name(row:Int,place:Int,up:Boolean,into:FloatArray){val about=rows[row];val top=if(up)cy[place]-about.size-2.5f-about.tall else cy[place]+about.size+2f
            into[0]=cx[place]-about.wide/2;into[1]=top;into[2]=cx[place]+about.wide/2;into[3]=top+about.tall}
        fun dot(row:Int,place:Int,into:FloatArray){val size=rows[row].size+1.5f;into[0]=cx[place]-size;into[1]=cy[place]-size;into[2]=cx[place]+size;into[3]=cy[place]+size}
        val names=Array(rows.size){FloatArray(4)};val dots=Array(rows.size){FloatArray(4)}
        // A name and its node together: most of them are nowhere near each other.
        val apart=Array(rows.size){FloatArray(4)}
        fun over(a:FloatArray,b:FloatArray):Float {
            val w=min(a[2],b[2])-max(a[0],b[0]);if(w<=0)return 0f
            val h=min(a[3],b[3])-max(a[1],b[1]);return if(h<=0)0f else w*h*4+90f
        }
        fun out(a:FloatArray)=(max(0f,-wide-7-a[0])+max(0f,a[2]-wide-7)+max(0f,-tall-3-a[1])+max(0f,a[3]-tall-7))*160f
        fun cost(row:Int):Float {
            val label=names[row];val node=dots[row];val place=at[row];var cost=0f
            for(other in rows.indices)if(other!=row&&apart[row][0]<apart[other][2]&&apart[other][0]<apart[row][2]&&apart[row][1]<apart[other][3]&&apart[other][1]<apart[row][3])cost+=over(label,names[other])+over(label,dots[other])+over(node,names[other])+over(node,dots[other])
            cost+=(over(label,hole)+over(node,hole))*3+out(label)+out(node)
            for((other,pull) in ties[row]){val gap=hypot(cx[place]-cx[at[other]],cy[place]-cy[at[other]]);cost+=gap*2*pull+max(0f,rows[row].size+rows[other].size+13f-gap)*8f}
            if(tied[row])cost+=hypot(cx[place],cy[place])*.24f
            // What has no other like it stands on the line that the web is mirrored in.
            if(alone[row])cost+=abs(cx[place])*4f
            // People stand where they are seen at once, not out at the edge.
            if(person[row])cost+=max(0f,hypot(cx[place],cy[place])-125f)*12f
            return cost
        }
        ones.forEach{alone[it.a]=true}
        fun sit(row:Int,place:Int,up:Boolean){at[row]=place;above[row]=up;name(row,place,up,names[row]);dot(row,place,dots[row])
            val n=names[row];val d=dots[row];val both=apart[row];both[0]=min(n[0],d[0]);both[1]=min(n[1],d[1]);both[2]=max(n[2],d[2]);both[3]=max(n[3],d[3])}
        fun costs(one:Twin,two:Twin?):Float {
            var all=cost(one.a)+(if(one.b>=0)cost(one.b) else 0f);if(two!=null)all+=cost(two.a)+(if(two.b>=0)cost(two.b) else 0f);return all}
        fun free(pair:Twin)=(listOf(pair.a,pair.b)).forEach{if(it>=0)taken[at[it]]=false}
        fun take(pair:Twin)=(listOf(pair.a,pair.b)).forEach{if(it>=0)taken[at[it]]=true}
        fun put(pair:Twin,place:Int,up:Boolean){sit(pair.a,place,up);if(pair.b>=0)sit(pair.b,mirror[place],up)}
        fun covered():Int {var all=0;for(a in rows.indices)for(b in 0 until a)for(one in listOf(names[a],dots[a]))for(two in listOf(names[b],dots[b]))if(over(one,two)>0)all++;return all}
        fun look(seed:Int){
            random=Random(seed);taken.fill(false)
            pairs.forEach{pair->var place:Int
                do place=random.nextInt(places) while(taken[place]||pair.b>=0&&(mirror[place]==place||taken[mirror[place]]))
                taken[place]=true;at[pair.a]=place;if(pair.b>=0){taken[mirror[place]]=true;at[pair.b]=mirror[place]}}
            rows.indices.forEach{sit(it,at[it],false)}
            val tries=if(pairs.size<2)400 else min(110_000,pairs.size*4200)
            for(go in 0 until tries){
                if(go and 255==0)check()
                val heat=320f*(1-go/tries.toFloat()).let{it*it}+.5f;val most=-ln(1f-random.nextFloat())*heat
                val pair=pairs[random.nextInt(pairs.size)];val was=at[pair.a];val wasUp=above[pair.a]
                if(random.nextFloat()<.66f||pairs.size==1){
                    var place=random.nextInt(places)
                    // Half of the time no further than a few crossings away.
                    if(go and 1==0){var hops=0;while(hops++<24&&abs(cx[place]-cx[was])+abs(cy[place]-cy[was])>55f)place=random.nextInt(places)}
                    if(pair.b>=0&&mirror[place]==place)continue
                    free(pair);val ok=!taken[place]&&(pair.b<0||!taken[mirror[place]])
                    if(ok){val before=costs(pair,null);put(pair,place,random.nextInt(4)==0);if(costs(pair,null)-before>most)put(pair,was,wasUp)}
                    take(pair)
                }else{
                    // Two change places, or one goes over to the other side.
                    val same=if(pair.b>=0)twos else ones;val other=same[random.nextInt(same.size)]
                    if(other===pair){if(pair.b<0)continue;val before=costs(pair,null);put(pair,mirror[was],wasUp);if(costs(pair,null)-before>most)put(pair,was,wasUp);continue}
                    val there=at[other.a];val thereUp=above[other.a];val before=costs(pair,other)
                    put(pair,there,wasUp);put(other,was,thereUp)
                    if(costs(pair,other)-before>most){put(pair,was,wasUp);put(other,there,thereUp)}
                }
            }
        }
        var best=IntArray(0);var bestUp=BooleanArray(0);clashes=Int.MAX_VALUE
        for(seed in 7 until 7+times){look(seed);val now=covered();if(now<clashes){clashes=now;best=at.copyOf();bestUp=above.copyOf()};if(now==0)break}
        rows.indices.forEach{sit(it,best[it],bestUp[it])}
        rows.forEachIndexed{row,about->x[about.node]=cx[at[row]];y[about.node]=cy[at[row]]
            spots[about.node]=GraphSpot(names[row][0]-x[about.node],names[row][1]-y[about.node],about.wide,about.tall)}
        clusters.forEach(::gather)
        return silk
    }

    // ---- hundreds or thousands: ring after ring, the largest groups nearest to the middle ----

    private fun wound():GraphSilk {
        val groups=held.entries.sortedByDescending{it.value.size*4+graph.nodes[it.key].size}
        val rings=ArrayList<Float>();var from=46f;var at=0
        while(at<groups.size){
            check()
            val reach=cluster(groups[at].value.size);val thick=reach*2+38f;val ring=from+thick/2
            // As many as fit next to each other on this ring.
            val row=ArrayList<Map.Entry<Int,List<Int>>>();var used=0f;val room=GraphSilk.TURN*ring
            while(at<groups.size){val wide=max(GraphType.wide(graph.nodes[groups[at].key],true),cluster(groups[at].value.size)*2)+8f;if(row.isNotEmpty()&&used+wide>room)break;used+=wide;row+=groups[at++]}
            val spare=(room-used).coerceAtLeast(0f)/row.size;var along=rings.size*.7f*ring
            row.forEach{(top,below)->
                val wide=max(GraphType.wide(graph.nodes[top],true),cluster(below.size)*2)+8f+spare;val turn=(along+wide/2)/ring;along+=wide
                x[top]=cos(turn)*ring;y[top]=sin(turn)*ring*TALL;gather(top,below)
                val about=graph.nodes[top];val name=GraphType.wide(about,true)
                if(about.label.isNotBlank())spots[top]=GraphSpot(-name/2,max(about.size,cluster(below.size))+2f,name,GraphType.tall(about))
            }
            rings+=ring;from+=thick
        }
        val last=rings.last();val threads=min(48,max(18,ceil(GraphSilk.TURN*last/90f).toInt()))
        return GraphSilk(FloatArray(threads){it*GraphSilk.TURN/threads},Array(threads){rings.toFloatArray()},TALL)
    }
    companion object {
        const val NAMED=2.4f
        private val SINGLE=setOf(GraphKind.FACT,GraphKind.KNOWLEDGE,GraphKind.IDEA)
        private const val TALL=1.3f
        /** More names than this cannot be read side by side. */
        private const val MOST=100
        /** Nothing is tied nearer to the middle: that is where the spider sits. */
        private const val FREE=56f
        /** The name of what a web is about stands under its spider. */
        private const val UNDER=39f
    }
}
