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
    fun parse(item:JSONObject):List<NativeEvidenceLink>{
        val graph=item.optJSONObject("evidenceGraph")?:return emptyList()
        val sources=graph.optJSONArray("sources")?:return emptyList()
        val claims=graph.optJSONArray("claims")?:return emptyList()
        val allowed=mutableMapOf<String,Pair<String,String>>()
        for(i in 0 until minOf(sources.length(),6)){
            val s=sources.optJSONObject(i)?:continue
            val id=s.optString("id")
            val url=s.optString("url")
            val valid=runCatching{val uri=java.net.URI(url);uri.scheme=="https"&&uri.host!=null&&uri.userInfo==null}.getOrDefault(false)
            if(id.matches(Regex("s[1-6]"))&&valid&&url.length<=2048)allowed[id]=s.optString("title").take(140) to url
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
                    result.add(NativeEvidenceLink(id,text,source.first,source.second,relation,matchedTerms,excerpt))
                }
            }
        }
        return result.distinct().take(36)
    }
}
