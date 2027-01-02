package my.aksara.nativeapp.feature.graph

import java.io.File
import kotlin.math.abs
import kotlin.math.hypot
import my.aksara.nativeapp.core.storage.FactStamp
import my.aksara.nativeapp.core.storage.Message
import my.aksara.nativeapp.feature.chat.*
import my.aksara.nativeapp.feature.dashboard.DashboardModules
import org.junit.Assert.*
import org.junit.Test

class GraphTest {
    private fun graph(vararg links:String,kind:(String)->GraphKind={GraphKind.FACT}):Graph {
        val builder=GraphBuilder()
        links.flatMap{it.split("-","~")}.distinct().forEach{builder.node(GraphNode(it,it,kind(it),4f))}
        links.filter{"-" in it}.forEach{builder.link(it.substringBefore("-"),it.substringAfter("-"))}
        links.filter{"~" in it}.forEachIndexed{at,it->builder.link(it.substringBefore("~"),it.substringAfter("~"),near=true,score=.4f+at*.2f)}
        return builder.build()
    }
    private fun web(graph:Graph)=GraphWeb(graph,graph.nodes.indexOfFirst{it.kind==GraphKind.SELF}.takeIf{it>=0})
    private val everything=GraphFilter()

    private val inventory=OpenSourceInventory.parse(File("build/intermediates/assets/debug/mergeDebugAssets/open-source/inventory.json").takeIf{it.isFile}?.readText()?:SMALL)
    private val parts=File("build/intermediates/assets/debug/mergeDebugAssets/open-source/parts.tsv").takeIf{it.isFile}?.readText()?.let(OpenSourceInventory::entries)?:emptyList()

    @Test fun `a web is the same each time and no name covers another`(){
        for(english in listOf(true,false))for(graph in listOf(SourceGraph.build(inventory,parts,english),ExploreGraph.build(english=english))){
            val started=System.nanoTime();val first=web(graph);println("${graph.nodes.size} nodes placed in ${(System.nanoTime()-started)/1_000_000} ms");val second=web(graph)
            assertArrayEquals(first.x,second.x,0f);assertArrayEquals(first.y,second.y,0f);assertEquals(0,first.clashes)
            assertTrue("inside the frame",graph.nodes.indices.all{abs(first.x[it])<=170&&abs(first.y[it])<=262})
        }
    }
    @Test fun `every node stands on the web and the web is a mirror of itself`(){
        val graph=SourceGraph.build(inventory,parts,true);val web=web(graph)
        val nodes=graph.nodes.indices.filter{it!=web.middle&&!graph.nodes[it].inner}
        nodes.forEach{val (x,y)=web.silk.hold(web.x[it],web.y[it],1f);assertEquals(0f,hypot(x-web.x[it],y-web.y[it]),.01f)
            assertTrue(graph.nodes[it].id,nodes.any{other->abs(web.x[other]+web.x[it])<.1f&&abs(web.y[other]-web.y[it])<.1f}||abs(web.x[it])<60)}
        fun at(id:String)=graph.index.getValue(id).let{web.x[it] to web.y[it]}
        for((one,two) in listOf("Claude" to "Codex","Jenna" to "Bisik")){assertEquals(at(one).first,-at(two).first,.1f);assertEquals(at(one).second,at(two).second,.1f)}
    }
    @Test fun `who made Aksara, its characters and its known works are in Open Source`(){
        val graph=SourceGraph.build(inventory,parts,true)
        fun joined(a:String,b:String)=graph.linkBetween(graph.index.getValue(a),graph.index.getValue(b))!=null
        for((one,two) in listOf("Aksara" to "Shaiful Ridhwan","Shaiful Ridhwan" to "Jenna","Jenna" to "李珍娜","Shaiful Ridhwan" to "Claude","Shaiful Ridhwan" to "Codex","Shaiful Ridhwan" to "Muse.ai","Shaiful Ridhwan" to "Bisik","Bisik" to "Muse.ai"))assertTrue("$one, $two",joined(one,two))
        val cards=SourceGraph.cards(inventory)
        graph.nodes.filter{it.kind!=GraphKind.MANY&&it.kind!=GraphKind.SELF&&it.id!=SourceGraph.DATA&&it.id !in parts.map{part->part.name}}.forEach{assertTrue(it.id,it.id in cards||it.kind==GraphKind.PART)}
        // A name and licence that is written here must be what the build found.
        val found=File("../../docs/licenses/android-libraries.tsv").readLines().map{it.split('\t')}.groupBy{it[0]}
        SourceGraph.libraries.filter{it.module.isNotEmpty()}.forEach{assertTrue(it.name,found.getValue(it.module).all{row->row[2]==it.licence})}
        inventory.components.forEach{assertTrue(it.name,it.name in graph.index)}
    }
    @Test fun `what hangs from a node is a web of its own`(){
        val whole=SourceGraph.build(inventory,parts,true);val page=GraphPage(GraphView(whole,web(whole)),works=SourceGraph.cards(inventory),parts=parts.associateBy{it.name})
        for(name in listOf("Bisik","Victoria Rubin","Mochy","Cortex","Shaiful Ridhwan").filter{it in whole.index}){
            val own=page.about(whole.index.getValue(name),GraphTab.SOURCE,true);val placed=GraphWeb(own,0)
            assertEquals(name,own.nodes[0].id);assertEquals(name,0,placed.clashes);assertTrue(name,own.nodes.drop(1).none{it.inner})
        }
        assertTrue(page.about(whole.index.getValue("Bisik"),GraphTab.SOURCE,true).nodes.size>=11)
    }
    @Test fun `thousands of memories are placed in reasonable time`(){
        val builder=GraphBuilder()
        repeat(34){builder.node(GraphNode("t$it","topic $it",GraphKind.TOPIC,5f))}
        repeat(5000){builder.node(GraphNode("n$it","n",GraphKind.FACT,1.7f));if(it%3!=0)builder.link("t${it%34}","n$it");if(it>0&&it%4==0)builder.link("n$it","n${it/2}",near=true,score=.5f)}
        val started=System.nanoTime();val placed=web(builder.build());val seconds=(System.nanoTime()-started)/1e9
        println("5000 memories placed in $seconds s")
        assertTrue(placed.x.all{it.isFinite()}&&placed.y.all{it.isFinite()});assertTrue("$seconds s",seconds<30)
    }
    @Test fun `one node, two nodes and none are webs as well`(){
        assertEquals(0,web(graph("a-b")).clashes);assertEquals(0,web(GraphBuilder().apply{node(GraphNode("a","a",GraphKind.FACT,2f))}.build()).clashes);web(GraphBuilder().build())
    }
    @Test fun `Bisik leaps between threads, goes where he is sent and comes home`(){
        val graph=ExploreGraph.build();val web=web(graph);val bisik=GraphBisik(web.silk);var far=0f;var home=false;val moments=HashSet<Int>()
        repeat(60*120){val x=bisik.x;val y=bisik.y;bisik.step(1/60f);moments+=bisik.moment;far=maxOf(far,hypot(bisik.x,bisik.y));if(far>30&&hypot(bisik.x,bisik.y)<.5f)home=true
            assertTrue("no jump in one picture",hypot(bisik.x-x,bisik.y-y)<6f);assertTrue(abs(bisik.lean)<=9f)
            if(bisik.sitting){assertEquals(0f,bisik.lift,0f);val (hx,hy)=web.silk.hold(bisik.x,bisik.y,40f);assertTrue(hypot(hx-bisik.x,hy-bisik.y)<1f)}}
        assertTrue("it went $far",far>50);assertTrue(home);assertEquals("every moment of the picture is used",(0..19).toSet(),moments)
        val to=graph.index.getValue("Mochy");bisik.hunt(web.x[to],web.y[to]);var steps=0;while(!bisik.arrived&&steps++<600)bisik.step(1/60f)
        assertTrue("$steps",steps<90);assertEquals(web.x[to],bisik.x,1f);bisik.release();var back=0;while(hypot(bisik.x,bisik.y)>=1f&&back++<60*40)bisik.step(1/60f)
        assertTrue("home after $back",back<60*40);assertFalse(bisik.arrived)
    }
    @Test fun `the shortest way follows only what is shown`(){
        val graph=graph("a-b","b-c","c-d","a~d")
        fun names(shown:GraphShown)=graph.path(graph.index.getValue("a"),graph.index.getValue("d"),shown)?.map{graph.nodes[it].id}
        assertEquals(listOf("a","d"),names(graph.shown(everything)))
        assertEquals(listOf("a","b","c","d"),names(graph.shown(everything.copy(close=false))))
        assertNull(names(graph.shown(everything.copy(close=false,cameFrom=false))))
    }
    @Test fun `filters hide and never invent`(){
        val graph=graph("t-a","t-b","c~a","c~b",kind={if(it=="t")GraphKind.TOPIC else if(it=="a")GraphKind.IDEA else GraphKind.FACT})
        fun names(filter:GraphFilter)=graph.shown(filter).nodes.withIndex().filter{it.value}.map{graph.nodes[it.index].id}
        assertEquals(listOf("t","a","b","c"),names(everything))
        assertEquals(listOf("t","b","c"),names(everything.copy(hidden=setOf(GraphKind.IDEA))))
        assertEquals("a topic with nothing in it says nothing",emptyList<String>(),names(everything.copy(hidden=setOf(GraphKind.IDEA,GraphKind.FACT))))
        assertEquals(2,graph.shown(everything).links.zip(graph.links).count{it.first&&it.second.near})
        assertEquals("only the closest",1,graph.shown(everything.copy(closeness=.9f)).links.zip(graph.links).count{it.first&&it.second.near})
        assertEquals(listOf("c"),names(everything.copy(show=GraphShow.UNLINKED,close=false)))
    }
    @Test fun `time shows what was known then`(){
        val day=86_400_000L;val builder=GraphBuilder()
        (1..10).forEach{builder.node(GraphNode("n$it","n",GraphKind.FACT,4f,at=it*day))};builder.node(GraphNode("old","old",GraphKind.FACT,4f))
        val graph=builder.build();val time=checkNotNull(graph.time(10*day,10))
        assertEquals(10,time.bars.sum());assertEquals(day,time.at(0f));assertEquals(10*day,time.at(1f))
        assertEquals("a memory with no known time is always there",6,graph.shown(everything.copy(to=5*day)).count)
        assertNull(GraphBuilder().apply{node(GraphNode("a","a",GraphKind.FACT,4f,at=day))}.build().time(day))
    }
    @Test fun `memory is joined to its topic, its chat and what is close`(){
        val notes="[Pengetahuan pengguna] minuman => kopi tanpa gula\n[Pengetahuan pengguna] kerja => jurutera awam"
        val stamps=listOf(FactStamp("minuman",1,1_000,sourceMessageId="m1"),FactStamp("kerja",1,2_000))
        val entries=MemoryBook.entries(notes,stamps);val refs=entries.map{MemoryBook.subjectRef(it)}
        val chat=ArchivedConversation("m1",listOf(Message(id="m1",role="user",text="aku suka kopi",at=500)))
        val graph=MemoryGraph.build(entries,mapOf(refs[0] to "cooking",refs[1] to "no-such-topic"),mapOf(NativeMemoryIntegrity.topicKey("minuman") to "m1"),
            listOf(chat to "Kopi"),listOf(Triple(refs[0],refs[1],.5f),Triple(refs[0],"gone",.9f)),true)
        assertEquals(setOf(GraphKind.FACT,GraphKind.TOPIC,GraphKind.CHAT),graph.nodes.map{it.kind}.toSet());assertEquals(4,graph.nodes.size)
        assertEquals(listOf(false,false,true),graph.links.map{it.near})
        assertEquals("Kopi",graph.nodes.single{it.kind==GraphKind.CHAT}.label);assertEquals(1,graph.nodes.single{it.kind==GraphKind.TOPIC}.count)
        assertEquals("the graph never changes a note",notes,entries.joinToString("\n"){it.line})
    }
    @Test fun `there is no limit on how many memories it holds`(){
        val notes=(1..3000).joinToString("\n"){"[Pengetahuan pengguna] perkara $it => nilai nombor $it"}
        val entries=MemoryBook.entries(notes)
        assertEquals(3000,MemoryGraph.build(entries,emptyMap(),emptyMap(),emptyList(),emptyList(),true).nodes.size)
    }
    @Test fun `every app is in Explore and every link has both names`(){
        val graph=ExploreGraph.build()
        assertEquals(DashboardModules.all.map{it.id}.toSet(),ExploreGraph.parts.map{it.module}.filter{it.isNotBlank()}.toSet())
        assertEquals(ExploreGraph.parts.size,graph.nodes.size);assertEquals(ExploreGraph.parts.size,ExploreGraph.parts.distinctBy{it.id}.size)
        graph.nodes.indices.forEach{assertTrue(graph.nodes[it].id,graph.around[it].isNotEmpty())}
        val inside=graph.links.filter{graph.nodes[it.from].kind!=GraphKind.SELF};assertTrue(inside.all{it.sayEn.isNotBlank()&&it.sayMs.isNotBlank()})
        assertEquals("no use names a part that is missing",ExploreGraph.uses,inside.size)
    }
    @Test fun `the whole inventory is in Open Source`(){
        fun work(name:String,group:String,licence:String="MIT")=OpenSourceComponent(name,"by",licence,"https://github.com/a/b",group,"","")
        val inventory=OpenSourceInventory(listOf(work("Mochy","apps","GPL-3.0-only"),work("Cortex","workstation"),work("Kuromoji with the IPADIC dictionary","engines"),work("uv","workstation"),work("Silero VAD","models")),
            emptyList(),OpenSourceList.entries.associateWith{if(it==OpenSourceList.PARTS)1 else 10},java.time.LocalDate.now())
        val graph=SourceGraph.build(inventory,listOf(OpenSourceEntry("libFLAC","1","BSD-3-Clause","Mochy"),OpenSourceEntry("Leptonica","","BSD","Android libraries")),true)
        fun joined(a:String,b:String)=graph.linkBetween(graph.index.getValue(a),graph.index.getValue(b))!=null
        assertTrue(joined("Aksara","Mochy"));assertTrue(joined("Mochy","Kuromoji with the IPADIC dictionary"));assertTrue(joined("Cortex","uv"));assertTrue(joined("Mochy","libFLAC"));assertTrue(joined("Aksara","Silero VAD"))
        assertTrue(joined("Cortex",SourceGraph.LIST+"UBUNTU"));assertEquals(10,graph.nodes.single{it.id==SourceGraph.LIST+"LIBRARIES"}.count)
        assertEquals(listOf(LicenceFamily.GPL,LicenceFamily.GPL,LicenceFamily.MPL,LicenceFamily.APACHE,LicenceFamily.MIT,LicenceFamily.OTHER),
            listOf("LGPL-2.1-or-later","AGPL-3.0-only","MPL-2.0","Apache-2.0 AND NAIST-2003","MIT AND Apache-2.0","CC-BY-4.0").map(LicenceFamily::of))
        assertTrue("modules are also used by what they are in",graph.links.any{it.near&&graph.nodes[it.to].id==SourceGraph.LIST+"MODULES"}||"Editor" !in graph.index)
    }
    /** For looking at the webs: writes them when asked to. */
    @Test fun `the places of the real works`(){
        val out=System.getenv("AKSARA_GRAPH_OUT")?:return
        fun write(name:String,graph:Graph,web:GraphWeb){val silk=web.silk
            File(out,"$name.tsv").writeText((graph.nodes.indices.filter{!graph.nodes[it].inner}.map{val node=graph.nodes[it];val spot=web.spots[it]
                listOf("n",it,web.x[it],web.y[it],node.size,node.label,node.lines.joinToString("|"),if(web.strong[it])1 else 0,if(web.fromMiddle(it))1 else 0,spot?.y?:0f,if(it==web.middle)1 else 0).joinToString("\t")}+
                graph.links.filter{!graph.nodes[it.to].inner}.map{"l\t${it.from}\t${it.to}\t${it.near}"}+
                (0 until silk.threads).map{thread->"s\t"+silk.endX(thread)+"\t"+silk.endY(thread)+"\t"+(0 until silk.rings).joinToString("\t"){ring->"${silk.x(thread,ring)}\t${silk.y(thread,ring)}"}}).joinToString("\n"))}
        val source=SourceGraph.build(inventory,parts,true);val whole=web(source);write("source",source,whole);ExploreGraph.build(SourceGraph.all(inventory,parts)).let{write("explore",it,web(it))}
        val page=GraphPage(GraphView(source,whole),works=SourceGraph.cards(inventory),parts=parts.associateBy{it.name})
        for(name in listOf("Bisik","Victoria Rubin","Mochy","Shaiful Ridhwan"))page.about(source.index.getValue(name),GraphTab.SOURCE,true).let{write(name.substringBefore(' '),it,GraphWeb(it,0))}
    }
    private companion object{const val SMALL="""{"components":[{"name":"Victoria Rubin","by":"pixiv Inc.","licence":"CC0-1.0","source":"","group":"design","en":"","ms":""}],"references":[],"counts":{},"examined":{"date":"2027-01-01"}}"""}
}
