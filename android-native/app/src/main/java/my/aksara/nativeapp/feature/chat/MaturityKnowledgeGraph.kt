package my.aksara.nativeapp.feature.chat

/** Typed local relationships. Lexical overlap is not a verified fact. */
internal object MaturityKnowledgeGraph {
    data class Node(val topic:String,val kind:String)
    data class Edge(val first:Node,val second:Node,val overlap:Int)
    fun nodes(notes:String,skills:List<SkillMetric>):List<Node>{
        val known=skills.filter{!it.retired&&!(it.negative>=2&&it.negative>it.positive)}
            .map{Node(it.topic,"Kemahiran")}
        val facts=NativeMemoryIntegrity.factKeys(notes).map{Node(it,"Fakta pengguna")}
        return (known+facts).distinctBy{it.topic.lowercase(java.util.Locale.ROOT) to it.kind}
    }
    fun edges(nodes:List<Node>):List<Edge> {
        val words=nodes.map{it to ContextPolicy.conceptTokens(it.topic)}
        return words.flatMapIndexed{i,(a,known)->words.subList(i+1,words.size).mapNotNull{(b,other)->
            val score=known.intersect(other).size
            if(score>0)Edge(a,b,score) else null
        }}.sortedByDescending{it.overlap}
    }
}
