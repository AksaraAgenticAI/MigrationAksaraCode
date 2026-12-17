package my.aksara.nativeapp.feature.chat

import org.json.JSONObject
import java.time.ZonedDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Trusted bundled project facts, not user memory or model-generated claims.
 * The same JSON is loaded by the server. Explicit simple module questions can
 * be answered locally, even when production Netlify is on an older release. */
internal object AksaraIntelligenceV8 {
    private val moduleIds=setOf("linux","explorer","monitor","research","media","today","voice","studio","chat","providers","privacy","design","identity","memory-profile","agents","offline","web-intelligence","sara","connectors","fallback","brain","byok","hybrid","camera","browser","media-suite","skills","autonomous","documents","forge","local-llm")
    private val simple=Regex("^(?:apa (?:itu|fungsi|beza|perbezaan|maksud)|apakah (?:fungsi|perbezaan)|bezakan|bandingkan|terangkan|jelaskan|kenalkan|what is|difference between)\\b",RegexOption.IGNORE_CASE)
    private val exclusion=Regex("\\b(?:terkini|sekarang|status|versi|harga|ujian|benchmark|prestasi|kenapa|mengapa|bagaimana|cara|tutorial|kod|skrip|bina|buat|reka|lakonan|puisi|cerita|terjemah|sumber|web|internet|berapa|adakah|bolehkah|kelemahan|risiko|cadang|optimum|install|pasang)\\b",RegexOption.IGNORE_CASE)
    data class Entry(val id:String,val title:String,val facts:List<String>,val aliases:List<String> = emptyList())
    fun entries(raw:String):List<Entry>{
        val root=JSONObject(raw)
        if(root.optInt("schema_version")!=1)return emptyList()
        val arr=root.optJSONArray("entries")?:return emptyList()
        return (0 until arr.length()).mapNotNull{i->
            val row=arr.optJSONObject(i)?:return@mapNotNull null
            val id=row.optString("id")
            val title=row.optString("title")
            val facts=row.optJSONArray("facts")?:return@mapNotNull null
            if(id !in moduleIds||title.isBlank())return@mapNotNull null
            Entry(id,title,(0 until minOf(facts.length(),8)).map{facts.optString(it).take(500)}.filter{it.isNotBlank()},row.optJSONArray("aliases")?.let{a->(0 until minOf(a.length(),24)).map{a.optString(it)}.filter{it.isNotBlank()}}.orEmpty())
        }.filter{it.facts.isNotEmpty()}
    }
    private val explicitAliases=setOf("brain","byok","hybrid","camera","browser","media-suite","skills","autonomous","documents","forge","local-llm","sara","connectors","fallback","memory-profile","agents","offline","web-intelligence")
    private fun names(entry:Entry):List<String>{
        val short=when(entry.id){"monitor"->"system monitor";"research"->"deep research";"media"->"media engine";"explorer"->"aksara explorer";"linux"->"aksara linux";else->entry.title}
        return (listOf(entry.title,short)+(if(entry.id in explicitAliases)entry.aliases else emptyList()))
            .map(LocalJourneyMatcher::normalize).filter{it.isNotBlank()}.distinct().sortedByDescending{it.length}
    }
    fun matching(question:String,raw:String):List<Entry>{
        val q=LocalJourneyMatcher.normalize(question).replace("aksara kali linux","aksara linux")
        return entries(raw).filter{entry->
            names(entry).any{(" "+q+" ").contains(" "+it+" ")}
        }.sortedBy{entry->names(entry).map{q.indexOf(it)}.filter{it>=0}.minOrNull()?:Int.MAX_VALUE}
    }
    fun answer(question:String,raw:String):String?{
        val q=question.trim()
        // Exact topic-only requests are safe offline facts, not runtime observations.
        val topic=LocalJourneyMatcher.normalize(q)
        if(topic in setOf("forge","aksara forge","apa itu aksara forge","apa itu forge")){
            return entries(raw).firstOrNull{it.id=="forge"}?.facts?.joinToString("\n\n")
        }
        if(topic in setOf("aksara cortex","apa itu aksara cortex","apa itu cortex","cortex engine","apa itu cortex engine","kali linux","aksara kali linux","aksara linux","apa itu kali linux","apa itu aksara kali linux","terangkan kali linux","jelaskan kali linux")){
            val e=entries(raw).firstOrNull{it.id=="linux"}?:return null
            return "**"+e.title+"**\n"+e.facts.joinToString("\n\n")+"\n\nStatus pemasangan sebenar boleh disemak dengan status Linux."
        }
        if(q.length>220||!simple.containsMatchIn(q)||exclusion.containsMatchIn(q)||q.contains("http",true))return null
        val hits=matching(q,raw)
        if(hits.isEmpty()||hits.size>3)return null
        val compare=Regex("\\b(?:beza|perbezaan|bezakan|bandingkan|difference)\\b",RegexOption.IGNORE_CASE).containsMatchIn(q)
        if(compare&&hits.size<2)return null
        // Only answer straightforward requests mentioning complete known names.
        var rest=LocalJourneyMatcher.normalize(q).replace("aksara kali linux","aksara linux")
        hits.forEach{entry->
            names(entry).forEach{name->rest=(" "+rest+" ").replace(" "+name+" "," ").trim()}
        }
        val allowed=setOf("apa","apakah","itu","fungsi","beza","perbezaan","maksud","bezakan","bandingkan","terangkan","jelaskan","kenalkan","what","is","difference","between","and","dengan","dan","antara","vs","versus","secara","ringkas","detail","lebih","sikit","sebenarnya","tu","ni","ini","tentang","the","dalam","app","aplikasi","aksara")
        if(rest.split(Regex("\\s+")).any{it.isNotBlank()&&it !in allowed})return null
        val intro=if(compare)"Bezanya terletak pada peranan masing-masing dalam ekosistem Aksara Android.\n\n" else ""
        return intro+hits.joinToString("\n\n"){e->"**"+e.title+"**\n"+e.facts.joinToString(" ")}+"\n\nMaklumat ini daripada registri projek dalam APK, bukan ukuran status langsung. ⚙️📚"
    }
    /** Exact self-inventory intent, deliberately not a general search classifier. */
    fun inventoryIntent(question:String):String? {
        if(question.contains('\n')||question.length>180)return null
        val q=question.lowercase(Locale.ROOT).trim().trimEnd('?','!','.')
            .replace(Regex("\\s+")," ")
        if(q in setOf("senaraikan semua kemampuan kau sekarang","senarai kemampuan kau","apa kemampuan kau","apa kemampuan kau sekarang","apakah kemampuan kau","apakah kemampuan kau sekarang","apa yang kau boleh buat","senaraikan kemampuan aksara","senaraikan semua kemampuan aksara","what can you do","list your capabilities"))return "capabilities"
        if(q in setOf("apa itu aksara on-device llm","aksara on-device llm","apa itu aksara ai llm","aksara ai llm","apakah model ai offline yang disokong oleh aksara","model ai offline","model offline aksara","senaraikan model offline","what local models are supported"))return "models"
        return null
    }

    /** Reuse the actual bundled corpus, model catalogue and current provider snapshot.
     * Configured and source-present are not equivalent to operational verification. */
    suspend fun inventory(app:android.app.Application,question:String,raw:String,state:ChatState):String? {
        val kind=inventoryIntent(question)?:return null
        if(kind=="models"){
            val rows=try{LocalChatRuntime.models(app)}catch(e:kotlinx.coroutines.CancellationException){throw e}catch(_:Exception){return "Katalog model setempat tidak dapat dibaca. Semak Aksara On-Device LLM dalam AI Models."}
            return buildString{
                append("**Aksara On-Device LLM**\nModel GGUF dimuat turun atas tindakan pengguna. Inferens local tidak mempunyai fallback cloud.\n\n")
                rows.forEach{row->
                    append("- "+row.candidate.name+" · "+row.candidate.tier+" · "+row.candidate.sizeLabel+" · ")
                    append(when{row.selected->"Default";row.installed->"Installed";row.available->"Download";else->row.status.ifBlank{"Unavailable"}}+"\n")
                }
                append("\nStatus daripada pengurus model dalam build ini, bukan ujian inferens.")
            }
        }
        return buildString{
            append("**Kemampuan Aksara dalam build ini**\n\n")
            append(if(my.aksara.nativeapp.BuildConfig.CORTEX_PREVIEW)"Chat | Code · Cortex Ubuntu ARM64\n" else "Chat | Code\n")
            append(if(my.aksara.nativeapp.BuildConfig.NATIVE_CORE_ENABLED)"Native Core aktif dalam build.\n\n" else "Native Core tidak diaktifkan dalam build.\n\n")
            append("**Modul yang direkodkan dalam APK**\n")
            entries(raw).filter{it.id!="forge"}.forEach{append("- "+it.title+"\n")}
            append("\n**Provider dan tools (snapshot semasa)**\n")
            if(state.capabilities.isEmpty())append("Manifest gateway belum tersedia.\n")
            else state.capabilities.distinctBy{it.provider to it.name}.forEach{append("- "+it.provider+" · "+it.name+": "+(if(it.configured)"Configured" else "Not enabled")+"\n")}
            append("\nAdaptive AI memilih laluan berdasarkan kemampuan, konteks dan status sebenar, bukan bilangan tetap.\n")
            state.providers.filter{it.first!="backend"}.distinctBy{it.first}.forEach{(id,status)->append("- "+(ProviderIdentity.of(id)?.name?:id)+": "+status+"\n")}
            append("\nChatGPT (Codex): sambungan pilihan yang memerlukan akses sah. Alibaba (Cloud): Incoming sahaja; Paid Core tidak aktif. Forge: infrastruktur pembangunan, bukan fungsi runtime. Pemasangan, izin, capaian dan keberhasilan sebenar perlu disahkan.")
        }
    }
    /** Only complete, independent registry questions may bypass provider inference as a batch. */
    fun batchQuestions(question:String):List<String>? {
        if(question.length>1800)return null
        val lines=question.lineSequence().map{it.trim().replace(Regex("""^\d+[.)]\s+"""),"")}.filter{it.isNotBlank()}.toList()
        return lines.takeIf{it.size in 2..12&&it.all{line->line.length<=220}}
    }
    suspend fun selfKnowledge(app:android.app.Application,question:String,raw:String,state:ChatState):String? {
        suspend fun single(q:String):String? =
            inventory(app,q,raw,state)
                ?: (if(my.aksara.nativeapp.BuildConfig.NATIVE_CORE_ENABLED) NativeIdentity.answer(q)
                    ?: my.aksara.nativeapp.core.network.NativeSkillRegistryV9.answer(q) else null)
                ?: answer(q,raw)
        if(!question.contains('\n'))return single(question)
        val questions=batchQuestions(question)?:return null
        val results=mutableListOf<String>()
        for(q in questions) {
            val resolved=single(q)?:return null
            results.add("**"+q+"**\n"+resolved)
        }
        return results.joinToString("\n\n")
    }
    fun followUp(question:String,priorQuestion:String,raw:String):String?{
        val q=LocalJourneyMatcher.normalize(question)
        val m=Regex("^(?:(?:jelaskan|terangkan|hurai|huraikan) )?(?:yang |pilihan |nombor )?(pertama|kedua|ketiga|1|2|3)(?: tadi| tu| itu)?$").matchEntire(q)?:return null
        if(answer(priorQuestion,raw)==null)return null
        val index=when(m.groupValues[1]){"pertama","1"->0;"kedua","2"->1;else->2}
        val entry=matching(priorQuestion,raw).getOrNull(index)?:return null
        return "**"+entry.title+"**\n"+entry.facts.joinToString("\n\n")+"\n\nFakta daripada registri projek APK. ⚙️📚"
    }
    fun clockAnswer(question:String,now:ZonedDateTime=ZonedDateTime.now(ZoneId.of("Asia/Kuala_Lumpur"))):String?{
        val q=question.lowercase().trim().trimEnd('?','!','.')
        val date=now.withZoneSameInstant(ZoneId.of("Asia/Kuala_Lumpur"))
        val ms=Locale.forLanguageTag("ms-MY")
        val isDate=Regex("^(?:apa tarikh hari (?:ini|ni)|tarikh hari (?:ini|ni)|hari (?:ini|ni) (?:hari|tarikh) apa|hari apa sekarang|sekarang hari apa|what is today's date)$").matches(q)
        val isTime=Regex("^(?:pukul berapa sekarang|jam berapa sekarang|sekarang pukul berapa|sekarang jam berapa|what time is it)$").matches(q)
        if(!isDate&&!isTime)return null
        return if(isDate)"Hari ini "+date.format(DateTimeFormatter.ofPattern("EEEE, d MMMM uuuu",ms))+" (waktu Malaysia). 📅🕒" else "Sekarang pukul "+date.format(DateTimeFormatter.ofPattern("HH:mm",ms))+" MYT (waktu Malaysia). 🕒📍"
    }
    fun clock(now:ZonedDateTime=ZonedDateTime.now(ZoneId.of("Asia/Kuala_Lumpur"))):String =
        now.withZoneSameInstant(ZoneId.of("Asia/Kuala_Lumpur")).format(DateTimeFormatter.ofPattern("d MMMM uuuu, HH:mm z",Locale.forLanguageTag("ms-MY")))
    fun repairLegacyGuard(reply:String,sources:List<Pair<String,String>>):String{
        if(sources.isNotEmpty()||!reply.contains("tiada hasil Browser Search yang dapat disahkan")||!reply.contains("berita 2 November 2026"))return reply
        return reply.replace("berita 2 November 2026","berita terkini").replace("Ini kegagalan carian semasa","Tarikh semakan peranti: "+clock()+". Ini kegagalan carian semasa")
    }
}
