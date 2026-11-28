package my.aksara.nativeapp.feature.chat

/** Typed, bounded local relationships. Lexical overlap is not a verified fact. */
internal object MaturityKnowledgeGraph {
    data class Node(val topic:String,val kind:String)
    data class Edge(val first:Node,val second:Node,val overlap:Int)
    fun nodes(notes:String,skills:List<SkillMetric>):List<Node>{
        val known=skills.filter{!it.retired&&!(it.negative>=2&&it.negative>it.positive)}
            .map{Node(it.topic,"Kemahiran")}
        val facts=NativeMemoryIntegrity.factKeys(notes).map{Node(it,"Fakta pengguna")}
        return (known+facts).distinctBy{it.topic.lowercase(java.util.Locale.ROOT) to it.kind}.take(40)
    }
    fun edges(nodes:List<Node>):List<Edge> {
        val bounded=nodes.take(40)
        return bounded.flatMapIndexed{i,a->bounded.drop(i+1).mapNotNull{b->
            val score=ContextPolicy.conceptTokens(a.topic).intersect(ContextPolicy.conceptTokens(b.topic)).size
            if(score>0)Edge(a,b,score) else null
        }}.sortedByDescending{it.overlap}.take(20)
    }
}
