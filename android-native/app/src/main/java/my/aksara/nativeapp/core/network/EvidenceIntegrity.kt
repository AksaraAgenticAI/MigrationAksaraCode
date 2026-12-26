package my.aksara.nativeapp.core.network

import my.aksara.nativeapp.core.design.appText

/**
 * A source link is not proof that a page was read, or that a factual claim is correct.
 * Never promote unverified model/tool metadata into a stronger evidence label.
 */
object EvidenceIntegrity {
    private val pageTools=setOf("owned_page_html","tavily_extract","url_context","native_web_read","native_web_crawl")
    private val searchTools=setOf("google_search","browser_search","groq_browser_search",
        "tavily_search","brave_search","publisher_rss","wikipedia_summary","anthropic_web_search","openai_web_search")
    fun normalizeLevel(reported:String,toolsUsed:List<String>,sourceCount:Int):String {
        if(sourceCount<=0)return "no_external_evidence"
        val tools=toolsUsed.toSet()
        val page=tools.any { it in pageTools }
        val grounded="google_search" in tools
        val search=tools.any { it in searchTools }
        return when(reported) {
            "page_text" -> when {
                page -> "page_text"
                grounded -> "grounded_search"
                search -> "search_excerpt"
                else -> "links_only"
            }
            "grounded_search" -> if(grounded) "grounded_search"
                else if(search) "search_excerpt" else "links_only"
            "search_excerpt" -> if(search) "search_excerpt" else "links_only"
            else -> "links_only"
        }
    }
    fun formatSources(sources:List<Pair<String,String>>,evidenceLevel:String):String {
        if(sources.isEmpty())return ""
        val valid=sources.filter { (_, url) ->
            runCatching {
                val uri=java.net.URI(url)
                uri.scheme.equals("https",ignoreCase=true) && !uri.host.isNullOrBlank() &&
                    uri.userInfo==null
            }.getOrDefault(false)
        }.distinctBy { it.second }.take(12)
        if(valid.isEmpty())return ""
        val lines=valid.joinToString("\n") { (title,url) ->
            val safeTitle=title.replace(Regex("""[\[\]()\r\n\t]""")," ")
                .replace('\\',' ').replace(Regex("""\s+""")," ").trim().take(180).ifBlank { appText("Source","Sumber") }
            val safeUrl=url.replace("(", "%28").replace(")", "%29")
            "[$safeTitle]($safeUrl)"
        }
        val disclaimer=when(evidenceLevel) {
            "page_text" -> appText("\n\n_The page text was read; check each claim yourself._","\n\n_Teks halaman dirujuk; ketepatan setiap dakwaan masih perlu disemak._")
            "grounded_search","search_excerpt" ->
                appText("\n\n_From search results or excerpts; the full pages were not checked._","\n\n_Rujukan hasil carian atau petikan; kandungan penuh halaman belum disahkan._")
            else -> appText("\n\n_Links only. The pages were not checked._","\n\n_Pautan rujukan sahaja. Kandungan laman belum disahkan._")
        }
        return "\n\n"+lines+disclaimer
    }
}
