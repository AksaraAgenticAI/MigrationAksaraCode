package my.aksara.nativeapp.core.network

import org.json.JSONArray
import org.json.JSONObject

/** Bounded intent, continuity and output budget. No generated system instructions. */
internal object NativeCognitivePlan {
    private val follow=Regex("""^(sambung|teruskan|lagi|yang tadi|yang tu|yang itu|betulkan|buat yang|nombor|pilihan|cadangan|pastu|lepas tu|kenapa|macam mana|buat semua|laksanakan|implementasikan|pendekkan|ringkaskan|singkatkan|rumuskan|jelaskan semula|ubah|tulis semula)\b""",RegexOption.IGNORE_CASE)
    private val deep=Regex("""\b(analisis|audit|hipotesis|mendalam|terperinci|bandingkan|kritik|semak semula|punca|trade-off|tradeoff|senario)\b""",RegexOption.IGNORE_CASE)
    private val concise=Regex("""\b(ringkas|ringkaskan|singkat|singkatkan|pendek|pendekkan|rumuskan|tiga ayat|jawapan sahaja|just the answer)\b""",RegexOption.IGNORE_CASE)
    private val correction=Regex("""\b(bukan itu|bukan tu|maksud aku|sebenarnya|pembetulan|betulkan|salah tadi)\b""",RegexOption.IGNORE_CASE)
    private val urlPattern=Regex("https?://",RegexOption.IGNORE_CASE)
    private val publicSearch=Regex("""^cari sumber awam:\s*(.+)$""",RegexOption.IGNORE_CASE)
    private val denySearch=Regex("""\b(?:jangan cari|tanpa carian|jangan guna web|jangan guna internet|tanpa web|tanpa internet|tak perlu cari|jangan buka|no search|no web|without web|do not browse|don't browse|do not search|don't search|do not use the internet|don't use the internet)\b""",RegexOption.IGNORE_CASE)
    private val explicitResearch=Regex("""^(?:(?:tolong|please|cuba|boleh(?:kah)?(?: kau)?|can you|could you|aku nak kau|saya mahu anda)\s+)*(?:cari(?:kan)?\s+(?:sumber|maklumat|di web|dalam talian|online|web|berita|artikel|kajian|fakta)|carian\s+web|google(?=\s+\S)|web search|search(?:\s+(?:the web|online|for|web))?\b|find\s+(?:sources|articles|news|information)|look\s+up|semak\s+fakta|fact[- ]check|deep research|kajian mendalam|research\s+(?:on|about)|penyelidikan\s+(?:tentang|mengenai))\b""",RegexOption.IGNORE_CASE)
    private val personalStatement=Regex("""^(?:aku|saya|i|my|nama aku|nama saya|projek aku|projek saya|my project|my name)\b""",RegexOption.IGNORE_CASE)
    private val personalReference=Regex("""\b(?:aku|saya|kau|awak|anda|aksara|my|your|you)\b""",RegexOption.IGNORE_CASE)
    private val freshness=Regex("""\b(?:terkini|sekarang|hari ini|hari ni|latest|current|today|right now|this week|minggu ini|baru-baru ini|recent)\b""",RegexOption.IGNORE_CASE)
    private val publicSubject=Regex("""\b(?:berita|news|harga|price|prices|cuaca|weather|suhu|temperature|ramalan|forecast|keputusan|results|scores|skor|jadual|schedule|kadar|rate|exchange rate|presiden|president|perdana menteri|prime minister|pilihan raya|election|versi|version|release|kemas kini|updates?|status|outage|gangguan|population|populasi|model|models)\b""",RegexOption.IGNORE_CASE)
    private val inquiry=Regex("""^(?:(?:tolong|please|cuba)\s+)*(?:apa(?:kah)?|siapa(?:kah)?|berapa(?:kah)?|bila(?:kah)?|di mana|macam mana|bagaimana|what|who|when|where|how|semak|check|tunjuk(?:kan)?|show|senaraikan|list|berikan|give|harga|price|cuaca|weather|berita|news|latest|terkini|current|status|keputusan|jadual)\b""",RegexOption.IGNORE_CASE)
    /** Hints only: isolated freshness words and vendor names are not consent or research intent.
     * Ambiguous requests stay in the ordinary semantic/model path. */
    fun requestsResearch(question:String):Boolean{
        val q=normalizeIntent(question)
        if(q.isBlank()||deniesSearch(q)||q.startsWith("/"))return false
        if(explicitResearch.containsMatchIn(q)&&!Regex("""^google\s+.+\b(?:ialah|adalah|merupakan|is|are|was|were|mempunyai|has|have|telah|sudah)\b""",RegexOption.IGNORE_CASE).containsMatchIn(q))return true
        if(personalStatement.containsMatchIn(q)||personalReference.containsMatchIn(q))return false
        return inquiry.containsMatchIn(q)&&freshness.containsMatchIn(q)&&publicSubject.containsMatchIn(q)
    }
    fun requestsUrlRead(question:String):Boolean {
        val q=normalizeIntent(question)
        return !deniesSearch(q)&&(Regex("""^https://[^\s<>]+$""",RegexOption.IGNORE_CASE).matches(q)||
            Regex("""^(?:(?:tolong|please|cuba|boleh(?:kah)?(?: kau)?|can you|could you|aku nak kau)\s+)*(?:buka|baca|lawat|layari|melayari|masuk|tengok|lihat|review|semak|audit|periksa|analisis|check|crawl|crawler|rayap|merayap|teroka|open|read|visit|inspect|summari[sz]e|ringkaskan|compare|bandingkan|explain|terangkan|what|apa|apakah)\b""",RegexOption.IGNORE_CASE).containsMatchIn(q))
    }
    fun requestsPreviousUrl(question:String):Boolean =
        !deniesSearch(question)&&Regex("""(?:\b(?:buka|baca|lawat|layari|melayari|masuk|tengok|lihat|review|semak|audit|periksa|analisis|check)\b.{0,55}\b(?:web|website|laman|link|pautan|url)\b|\b(?:web|website|laman|link|pautan|url)\b.{0,35}\b(?:tadi|itu|tu|tersebut)\b|^(?:review|audit|buka|baca|masuk|semak|tengok|lihat)\s+(?:yang\s+)?(?:tadi|tu|itu)\b|^(?:crawl|crawler|merayap|rayap|teroka)\b)""",RegexOption.IGNORE_CASE).containsMatchIn(normalizeIntent(question))
    /** The explicit public-query envelope is independent of answer planning. */
    fun explicitPublicQuery(question:String):String? =
        publicSearch.matchEntire(normalizeIntent(question))?.groupValues?.get(1)?.trim()?.takeIf{it.length in 4..180&&!NativeSensitiveInput.detected(it)&&!urlPattern.containsMatchIn(it)&&!denySearch.containsMatchIn(it)}
    data class Strategy(val continuity:Boolean,val correction:Boolean,val budget:Int,val publicQuery:String?,val reasoning:String)
    fun plan(question:String,history:JSONArray?,effort:String,mode:String="cahaya"):Strategy{
        val q=normalizeIntent(question)
        val continuity=history!=null&&history.length()>0&&follow.containsMatchIn(q)
        val correcting=correction.containsMatchIn(q)
        val publicQuery=explicitPublicQuery(question)
        val reasoning=when{
            correcting->"repair"
            continuity->"continuity"
            deep.containsMatchIn(q)||mode=="gelap"&&effort!="low"&&format(q)=="default"->"analysis"
            else->"direct"
        }
        // Answer length and hidden reasoning are separate capabilities. A detailed
        // response does not require a more expensive reasoning mode.
        val budget=when{format(q) in setOf("concise","one_sentence","two_sentences","three_sentences")->1000;effort=="high"||depth(q,history)=="deep"->4400;effort=="medium"->2500;else->1600}
        return Strategy(continuity,correcting,budget,publicQuery,reasoning)
    }
    /** Adaptive local intent estimate; gateway independently validates the reasoning budget. */
    fun resolveMode(mode:String,question:String,history:JSONArray?):String {
        if(mode!="adaptive")return if(mode=="gelap")"gelap" else "cahaya"
        val q=normalizeIntent(question)
        val domain=domain(q)
        val task=when{deep.containsMatchIn(q)->"critical";domain in setOf("coding","math","science","philosophy")->"technical";else->"general"}
        val resolvedDepth=depth(q,history)
        val resolvedFormat=format(q)
        val effort=adaptiveEffort(q,task,resolvedDepth,resolvedFormat,mode)
        return if(effort=="high" || (effort=="medium" && resolvedFormat=="default" && (task!="general" || deep.containsMatchIn(q) || resolvedDepth=="deep"))) "gelap" else "cahaya"
    }
    fun adaptiveEffort(question:String,task:String,depth:String,format:String,mode:String):String {
        val q=normalizeIntent(question)
        if(Regex("""^/agent\b|\b(audit|debug|root cause|analisis mendalam|deep research|prove|buktikan|hipotesis|trade.?off)\b""",RegexOption.IGNORE_CASE).containsMatchIn(q)||task in setOf("critical","research")&&depth=="deep")return "high"
        if(task in setOf("research","technical","critical")||depth=="deep"||q.length>220||Regex("""\b(kenapa|mengapa|bagaimana|macam mana|bandingkan|jelaskan|explain|why|how)\b""",RegexOption.IGNORE_CASE).containsMatchIn(q))return "medium"
        return "low"
    }
    fun normalizeIntent(question:String):String = question.trim().replace(Regex("""\b(?:tlg|tolg)\b""",RegexOption.IGNORE_CASE),"tolong")
        .replace(Regex("""\b(?:camne|cane|cmne|mcm mana)\b""",RegexOption.IGNORE_CASE),"macam mana")
        .replace(Regex("""\b(?:sambg|smbung)\b""",RegexOption.IGNORE_CASE),"sambung")
        .replace(Regex("""\b(?:ringkaskn|pendekkn)\b""",RegexOption.IGNORE_CASE),"ringkaskan")
        .replace(Regex("""\b(?:skrg|skang|sekrang)\b""",RegexOption.IGNORE_CASE),"sekarang")
        .replace(Regex("""\b(?:bole|blh)\b""",RegexOption.IGNORE_CASE),"boleh")
    fun domain(question:String):String = when {
        Regex("""\b(kotlin|python|linux|gradle|compiler|kod|code|debug|programming|javascript)\b""",RegexOption.IGNORE_CASE).containsMatchIn(question)->"coding"
        Regex("""\b(matematik|math|persamaan|kira|algebra|integral)\b""",RegexOption.IGNORE_CASE).containsMatchIn(question)->"math"
        Regex("""\b(fizik|sains|kuantum|biologi|kimia|relativiti)\b""",RegexOption.IGNORE_CASE).containsMatchIn(question)->"science"
        Regex("""\b(puisi|sastera|sajak|diksi|caption|cerpen)\b""",RegexOption.IGNORE_CASE).containsMatchIn(question)->"literature"
        Regex("""\b(falsafah|epistemologi|eksistensial|etika|metafizik)\b""",RegexOption.IGNORE_CASE).containsMatchIn(question)->"philosophy"
        else->"general"
    }
    private fun requestedSentenceCount(q:String,count:String):Boolean =
        Regex("""^(?:(?:tolong|please|cuba)\s+)*(?:jawab|ringkaskan|pendekkan|singkatkan|rumuskan|terangkan|jelaskan|answer|summarize|respond|explain)\b.{0,65}\b(?:$count)\s+(?:ayat|sentences?)\b|^\s*(?:$count)\s+(?:ayat|sentences?)(?:\s+(?:sahaja|only))?[.!?]*$""",RegexOption.IGNORE_CASE).containsMatchIn(q)
    fun format(question:String):String = when {
        Regex("""\b(?:json sahaja|json only|(?:pulangkan|hasilkan|return|output|generate)\s+(?:satu\s+|an?\s+)?objek json)\b""",RegexOption.IGNORE_CASE).containsMatchIn(question)->"json"
        requestedSentenceCount(question,"tiga|3")->"three_sentences"
        requestedSentenceCount(question,"dua|2")->"two_sentences"
        requestedSentenceCount(question,"satu|1")->"one_sentence"
        Regex("""\b(jangan|tak nak|tak mahu)\s+(terlalu\s+)?(ringkas|pendek)\b""",RegexOption.IGNORE_CASE).containsMatchIn(question)->"default"
        Regex("""^(?:(?:tolong|please|cuba)\s+)*(?:ringkaskan|singkatkan|pendekkan|rumuskan)\b|\b(?:jawab|terangkan|jelaskan|berikan jawapan|answer|explain|respond)\s+(?:(?:secara|dengan|in|very)\s+)?(?:ringkas|singkat|pendek|briefly|concisely)\b|^\s*(?:jawapan (?:ringkas|singkat|pendek)|brief answer|concise answer)\s*[.!?]*$|(?:jawapan sahaja|just the answer)\s*[.!?]*$""",RegexOption.IGNORE_CASE).containsMatchIn(question)->"concise"
        else->"default"
    }
    fun depth(question:String,history:JSONArray?):String {
        val q=normalizeIntent(question)
        if(Regex("""\b(jangan|tak nak|tak mahu)\s+(terlalu\s+)?(ringkas|pendek)\b""",RegexOption.IGNORE_CASE).containsMatchIn(q))return "deep"
        if(format(q)!="default")return if(format(q)=="json")"normal" else "brief"
        if(Regex("""\b(detail|terperinci|mendalam|kupas|huraikan|elaborate|langkah demi langkah)\b""",RegexOption.IGNORE_CASE).containsMatchIn(q))return "deep"
        if((history?.length()?:0)>0&&Regex("""^(lagi|sambung|teruskan|jelaskan lagi|terangkan lagi)[?.!\s]*$""",RegexOption.IGNORE_CASE).matches(q))return "deep"
        return "normal"
    }
    fun skills(question:String,task:String,document:Boolean,media:Boolean):List<String>{
        val q=normalizeIntent(question)
        val skills=mutableListOf<String>()
        if(document||media&&Regex("""\b(pdf|dokumen|lampiran|fail|file)\b""",RegexOption.IGNORE_CASE).containsMatchIn(q))skills.add("document")
        if(task=="research")skills.add("research")
        if(domain(q)=="coding"&&Regex("""\b(audit|debug|fix|baiki|ujian|uji|test|error|ralat|build|deploy|merge)\b""",RegexOption.IGNORE_CASE).containsMatchIn(q))skills.add("debug")
        if(Regex("""\b(csv|xlsx|dataset|dataframe|analisis data|statistik)\b""",RegexOption.IGNORE_CASE).containsMatchIn(q))skills.add("data")
        if(task=="critical")skills.add("critique")
        if(domain(q)=="literature"||task=="creative")skills.add("writing")
        return skills.distinct().take(2)
    }
    fun deniesSearch(question:String)=denySearch.containsMatchIn(question)
}
