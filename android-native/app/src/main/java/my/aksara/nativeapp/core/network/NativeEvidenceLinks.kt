package my.aksara.nativeapp.core.network

import org.json.JSONObject

data class NativeEvidenceLink(
    val claimId:String,
    val claim:String,
    val sourceTitle:String,
    val sourceUrl:String,
    val relation:String,
    val matchedTerms:List<String> = emptyList(),
    val evidenceExcerpt:String = ""
)
internal object NativeEvidenceLinks {
    fun parse(item:JSONObject, reportedUrls:Set<String>):List<NativeEvidenceLink>{
        val graph=item.optJSONObject("evidenceGraph")?:return emptyList()
        val sources=graph.optJSONArray("sources")?:return emptyList()
        val claims=graph.optJSONArray("claims")?:return emptyList()
        val allowed=mutableMapOf<String,Pair<String,String>>()
        val seen=mutableSetOf<String>()
        val ambiguous=mutableSetOf<String>()
        for(i in 0 until minOf(sources.length(),6)){
            val s=sources.optJSONObject(i)?:continue
            val id=s.optString("id")
            val url=s.optString("url")
            val valid=runCatching{val uri=java.net.URI(url);uri.scheme=="https"&&uri.host!=null&&uri.userInfo==null}.getOrDefault(false)
            if(!id.matches(Regex("s[1-6]")))continue
            if(!seen.add(id)){ambiguous.add(id);allowed.remove(id);continue}
            if(valid&&url.length<=2048&&url in reportedUrls&&id !in ambiguous)
                allowed[id]=s.optString("title").take(140) to url
        }
        val result=mutableListOf<NativeEvidenceLink>()
        for(i in 0 until minOf(claims.length(),12)){
            val c=claims.optJSONObject(i)?:continue
            val id=c.optString("id")
            val text=c.optString("text").take(240)
            if(!id.matches(Regex("c([1-9]|1[0-2])"))||text.isBlank())continue
            val edges=c.optJSONArray("edges")?:continue
            for(j in 0 until minOf(edges.length(),6)){
                val e=edges.optJSONObject(j)?:continue
                val source=allowed[e.optString("source")]?:continue
                val relation=e.optString("relation")
                if(relation in setOf("cited","lexical_overlap")){
                    val terms=e.optJSONArray("matchedTerms")
                    val matchedTerms=if(terms==null) emptyList() else (0 until minOf(terms.length(),12))
                        .mapNotNull{terms.optString(it).takeIf{value->value.matches(Regex("[\\p{L}\\p{N}]{3,40}"))}}
                    val excerpt=if(relation=="lexical_overlap")e.optString("evidenceExcerpt")
                        .filterNot{Character.isISOControl(it)}.take(360) else ""
                    // Metadata claiming lexical overlap needs both terms and an excerpt.
                    // An ordinary citation remains just a citation, not entailment.
                    val boundedTerms=matchedTerms.distinct()
                    val verifiedRelation=if(relation=="lexical_overlap"&&
                        (boundedTerms.isEmpty()||excerpt.isBlank()))"cited" else relation
                    result.add(NativeEvidenceLink(id,text,source.first,source.second,verifiedRelation,
                        if(verifiedRelation=="lexical_overlap")boundedTerms else emptyList(),
                        if(verifiedRelation=="lexical_overlap")excerpt else ""))
                }
            }
        }
        return result.distinct().take(36)
    }
}
