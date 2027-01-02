package my.aksara.nativeapp.feature.graph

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
    private fun layout(graph:Graph)=GraphLayout(graph).apply{settle()}
    private val everything=GraphFilter()

    @Test fun `a graph is placed the same way each time, no node on another`(){
        val builder=GraphBuilder()
        repeat(20){topic->builder.node(GraphNode("t$topic","t$topic",GraphKind.TOPIC,12f))
            repeat(15){builder.node(GraphNode("n$topic.$it","n",GraphKind.FACT,3.6f));builder.link("t$topic","n$topic.$it")}}
        repeat(30){builder.node(GraphNode("alone$it","a",GraphKind.FACT,3.6f))}
        val graph=builder.build();val first=layout(graph);val second=layout(graph)
        assertArrayEquals(first.x,second.x,0f);assertArrayEquals(first.y,second.y,0f)
        graph.nodes.indices.forEach{a->for(b in a+1 until graph.nodes.size){
            val gap=hypot(first.x[a]-first.x[b],first.y[a]-first.y[b])
            assertTrue("$a and $b are $gap apart",gap>=graph.nodes[a].size+graph.nodes[b].size-.5f)}}
        // What belongs to a topic is nearer to it than to the other topics.
        val right=(0 until 300).count{at->val node=graph.index.getValue("n${at/15}.${at%15}")
            (0 until 20).minByOrNull{val topic=graph.index.getValue("t$it");hypot(first.x[node]-first.x[topic],first.y[node]-first.y[topic])}==at/15}
        assertTrue("$right of 300",right>=290)
    }
    @Test fun `thousands of memories are placed in reasonable time`(){
        val builder=GraphBuilder()
        repeat(34){builder.node(GraphNode("t$it","t",GraphKind.TOPIC,14f))}
        repeat(5000){builder.node(GraphNode("n$it","n",GraphKind.FACT,3.6f));if(it%3!=0)builder.link("t${it%34}","n$it");if(it>0&&it%4==0)builder.link("n$it","n${it/2}",near=true,score=.5f)}
        val started=System.nanoTime();val placed=layout(builder.build())
        val seconds=(System.nanoTime()-started)/1e9
        println("5000 memories placed in $seconds s")
        assertTrue(placed.x.all{it.isFinite()}&&placed.y.all{it.isFinite()});assertTrue("$seconds s",seconds<30)
    }
    @Test fun `the same place for every node does not stop the layout`(){
        assertTrue(layout(graph("a-b")).settled);assertTrue(layout(GraphBuilder().build()).settled)
    }
    @Test fun `the shortest way follows only what is shown`(){
        val graph=graph("a-b","b-c","c-d","a~d")
        fun names(shown:GraphShown)=graph.path(graph.index.getValue("a"),graph.index.getValue("d"),shown)?.map{graph.nodes[it].id}
        assertEquals(listOf("a","d"),names(graph.shown(everything)))
        assertEquals(listOf("a","b","c","d"),names(graph.shown(everything.copy(close=false))))
        assertNull(names(graph.shown(everything.copy(close=false,cameFrom=false))))
    }
    @Test fun `links away counts steps`(){
        val graph=graph("a-b","b-c","c-d");val shown=graph.shown(everything);val a=graph.index.getValue("a")
        assertEquals(listOf(2,3,4),(1..3).map{graph.within(a,it,shown).size})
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
        assertFalse("nothing of a list without owner is invented",SourceGraph.LIST+"MODULES" in graph.index)
    }
    /** For looking at the places: writes them when asked to. */
    @Test fun `the places of the real works`(){
        val folder=java.io.File("build/intermediates/assets/debug/mergeDebugAssets/open-source");val out=System.getenv("AKSARA_GRAPH_OUT")?:return
        if(!folder.isDirectory)return
        val inventory=OpenSourceInventory.parse(folder.resolve("inventory.json").readText());val parts=OpenSourceInventory.entries(folder.resolve("parts.tsv").readText())
        listOf("source" to SourceGraph.build(inventory,parts,true),"explore" to ExploreGraph.build()).forEach{(name,graph)->val at=layout(graph)
            java.io.File(out,"$name.tsv").writeText(graph.nodes.indices.joinToString("\n"){"n\t${at.x[it]}\t${at.y[it]}\t${graph.nodes[it].size}\t${graph.nodes[it].label}\t${graph.nodes[it].kind}"}+"\n"+graph.links.joinToString("\n"){"l\t${it.from}\t${it.to}\t${it.near}"})}
    }
}
