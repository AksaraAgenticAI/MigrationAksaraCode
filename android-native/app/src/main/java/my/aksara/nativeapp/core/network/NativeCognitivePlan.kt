package my.aksara.nativeapp.core.network

import org.json.JSONArray
import org.json.JSONObject

/** Bounded intent, continuity and output budget. No generated system instructions. */
internal object NativeCognitivePlan {
    private val follow=Regex("""^(sambung|teruskan|lagi|yang tadi|yang tu|yang itu|betulkan|buat yang|nombor|pilihan|cadangan|pastu|lepas tu|kenapa|macam mana|buat semua|laksanakan|implementasikan|pendekkan|ringkaskan|singkatkan|rumuskan|jelaskan semula|ubah|tulis semula)\b""",RegexOption.IGNORE_CASE)
    private val deep=Regex("""\b(analisis|audit|hipotesis|mendalam|terperinci|bandingkan|kritik|semak semula|punca|trade-off|tradeoff|senario)\b""",RegexOption.IGNORE_CASE)
    private val concise=Regex("""\b(ringkas|ringkaskan|singkat|singkatkan|pendek|pendekkan|rumuskan|tiga ayat|jawapan sahaja|just the answer)\b""",RegexOption.IGNORE_CASE)
    private val correction=Regex("""\b(bukan itu|bukan tu|maksud aku|sebenarnya|pembetulan|betulkan|salah tadi)\b""",RegexOption.IGNORE_CASE)
    private val sensitive=Regex("""\b(password|kata laluan|token|api key|secret|credential|akaun|bank|alamat|telefon|kesihatan|diagnosis|ubat|peribadi|medical|gaji|salary|private key|kad pengenalan|nric|passport|pasport|otp|pin number|access key|authorization|bearer|recovery code|seed phrase|frasa pemulihan|kata sandi|kata kunci rahsia)\b|[\w.+-]+@[\w.-]+\.[a-z]{2,}|\d{6,}|https?://""",RegexOption.IGNORE_CASE)
    private val publicSearch=Regex("""^cari sumber awam:\s*(.+)$""",RegexOption.IGNORE_CASE)
    private val denySearch=Regex("""\b(jangan cari|tanpa carian|jangan guna web|tak perlu cari|jangan buka|no search|do not browse)\b""",RegexOption.IGNORE_CASE)
    data class Strategy(val continuity:Boolean,val correction:Boolean,val budget:Int,val publicQuery:String?,val reasoning:String)
    fun plan(question:String,history:JSONArray?,effort:String,mode:String="cahaya"):Strategy{
        val q=normalizeIntent(question)
        val continuity=history!=null&&history.length()>0&&follow.containsMatchIn(q)
        val correcting=correction.containsMatchIn(q)
        val publicQuery=publicSearch.matchEntire(q)?.groupValues?.get(1)?.trim()?.takeIf{it.length in 4..180&&!sensitive.containsMatchIn(it)&&!denySearch.containsMatchIn(it)}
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
    fun format(question:String):String = when {
        Regex("""\b(?:json sahaja|json only|objek json)\b""",RegexOption.IGNORE_CASE).containsMatchIn(question)->"json"
        Regex("""\b(?:tiga|3) ayat\b""",RegexOption.IGNORE_CASE).containsMatchIn(question)->"three_sentences"
        Regex("""\b(?:dua|2) ayat\b""",RegexOption.IGNORE_CASE).containsMatchIn(question)->"two_sentences"
        Regex("""\b(?:satu|1) ayat\b""",RegexOption.IGNORE_CASE).containsMatchIn(question)->"one_sentence"
        Regex("""\b(jangan|tak nak|tak mahu)\s+(terlalu\s+)?(ringkas|pendek)\b""",RegexOption.IGNORE_CASE).containsMatchIn(question)->"default"
        concise.containsMatchIn(question)->"concise"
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
