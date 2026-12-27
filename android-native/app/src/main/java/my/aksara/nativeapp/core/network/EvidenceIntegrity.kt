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
    /**
     * Whether a search was about this exchange at all. A model may have searched for an earlier topic; such links say
     * nothing about the answer above them. One word in common is enough, and writing in another script is not judged.
     */
    internal fun concerns(sources:List<Pair<String,String>>,question:String,answer:String):Boolean {
        val said=words("$question $answer").map{it.take(STEM)}.toSet()
        val found=sources.flatMap{(title,url)->words(title+" "+url.substringAfter("://"))-WEB}
        return said.isEmpty()||found.isEmpty()||found.any{word->word.any{it.isLetter()&&it.code>0x24F}||word.take(STEM) in said}
    }
    private fun words(text:String)=WORD.findAll(java.text.Normalizer.normalize(text.lowercase(),java.text.Normalizer.Form.NFD)
        .replace(MARKS,"")).map{it.value}.toList()
    private val WORD=Regex("""[\p{L}\p{N}]{3,}""")
    private val MARKS=Regex("""\p{M}+""")
    /** Part of almost every address. */
    private val WEB=setOf("www","com","org","net","html","https","http","php","index")
    /** Long enough to tell topics apart, short enough for Zoroaster and Zoroastrianism to meet. */
    private const val STEM=6

    /** With [question] and [answer], links of a search about something else are replaced by one honest line. */
    fun formatSources(sources:List<Pair<String,String>>,evidenceLevel:String,question:String="",answer:String=""):String {
        if(sources.isEmpty())return ""
        if(evidenceLevel in setOf("grounded_search","search_excerpt")&&answer.isNotBlank()&&!concerns(sources,question,answer))
            return appText("\n\n_A search was made, but its results were about something else and are not shown._","\n\n_Carian telah dibuat, tetapi hasilnya mengenai perkara lain dan tidak dipaparkan._")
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
