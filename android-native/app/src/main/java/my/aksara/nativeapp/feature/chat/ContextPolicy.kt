package my.aksara.nativeapp.feature.chat

import my.aksara.nativeapp.core.storage.Message
import my.aksara.nativeapp.core.storage.ThoughtEntry
import my.aksara.nativeapp.core.storage.FactStamp
import java.util.Locale

/**
 * Android selects eligible history and memory before route-specific serialization.
 */
object ContextPolicy {
    /** Preserve canonical history while excluding assertions superseded by an
     * explicit owner fact revision or forget event from ordinary inference. */
    fun withoutSupersededPairs(rows: List<Message>, stamps: List<FactStamp>): List<Message> {
        if (stamps.isEmpty()) return rows
        val rules = stamps.filter { it.topic.isNotBlank() && it.at > 0 }.map { stamp ->
            stamp to Regex("(?<![\\p{L}\\p{N}])" + Regex.escape(stamp.topic) +
                "(?![\\p{L}\\p{N}])", RegexOption.IGNORE_CASE)
        }
        // Compute natural fact topics at most once per source row in this scan.
        // Do not retain a second persistent cache of owner statements.
        val topicCache=mutableMapOf<String,Set<String>>()
        fun match(row:Message,stamp:FactStamp,pattern:Regex):Boolean =
            stamp.previous.any{it.sourceMessageId.isNotBlank()&&it.sourceMessageId==row.id} ||
            pattern.containsMatchIn(row.text) || row.role=="user" &&
                NativeMemoryIntegrity.topicKey(stamp.topic) in topicCache.getOrPut(row.id){
                    AksaraMemoryProfile.factTopics(row.text).map(NativeMemoryIntegrity::topicKey).toSet()
                }
        val matching = rows.filter { row -> rules.any { (stamp, pattern) ->
            stamp.at > row.at && match(row,stamp,pattern)
        } }.map { it.id }.toSet()
        val paired = rows.zipWithNext().filter { (user, answer) ->
            user.role == "user" && answer.role == "assistant" && rules.any { (stamp, pattern) ->
                stamp.at > user.at && (match(user,stamp,pattern)||pattern.containsMatchIn(answer.text))
            }
        }.flatMap { listOf(it.first.id, it.second.id) }.toSet()
        return rows.filterNot { it.id in matching || it.id in paired }
    }
    fun mergeThoughtLedger(existing:List<ThoughtEntry>, incoming:List<ThoughtEntry>):List<ThoughtEntry> {
        val result=existing.toMutableList()
        incoming.take(6).forEach { item ->
            val idea=item.idea.trim().take(170)
            if(idea.isNotEmpty() && result.none { it.idea.equals(idea,ignoreCase=true) })
                result.add(ThoughtEntry(idea,item.status.take(35)))
        }
        return result.takeLast(12)
    }
    private val stop=setOf("yang","dan","atau","untuk","dalam","adalah","dengan","saya",
        "aku","kau","kamu","awak","pada","dari","tentang","apa","bagaimana","kenapa","itu","ini")
    private val correction=Regex("revert|batalkan|default|maksud aku|bukan begitu|bukan macam tu|sebenarnya|pembetulan|jangan ubah|jangan usik|aku pilih|keputusan akhir|kekalkan|yang aku nak",RegexOption.IGNORE_CASE)
    private val universal=Regex("bahasa|gaya|format|panggil|sentiasa|kekalkan|jangan|elakkan|pilihan|aku suka|aku tak suka|aku nak",RegexOption.IGNORE_CASE)
    private val ordinalWords=listOf("pertama","kedua","ketiga","keempat","kelima","keenam","ketujuh","kelapan","kesembilan","kesepuluh","kesebelas","kedua belas")
    private fun requestedOrdinal(question:String):Int {
        val choice=Regex("""\b(?:yang|pilihan|opsyen|cadangan|nombor|no\.?|item)\s*(kedua belas|pertama|kedua|ketiga|keempat|kelima|keenam|ketujuh|kelapan|kesembilan|kesepuluh|kesebelas|1[0-2]|[1-9])\b""",
            RegexOption.IGNORE_CASE).find(question)?.groupValues?.get(1)?.lowercase(Locale.forLanguageTag("ms-MY")) ?: return 0
        return choice.toIntOrNull() ?: (ordinalWords.indexOf(choice)+1).coerceAtLeast(0)
    }
    private val ordinalPatterns = ordinalWords.mapIndexed { offset, word ->
        val index = offset + 1
        Regex("""(?:\b$word\b|(?:^|\n)\s*$index\s*[).:]|\b(?:pilihan|opsyen|cadangan|nombor)\s*$index\b)""",
            RegexOption.IGNORE_CASE)
    }
    private fun ordinalMention(text:String,index:Int):Boolean =
        ordinalPatterns.getOrNull(index-1)?.containsMatchIn(text) == true
    private val conceptTokenPattern = Regex("[\\p{L}\\p{N}]{3,}")
    private val malayLocale = Locale.forLanguageTag("ms-MY")
    private fun tokens(text:String):Set<String> = conceptTokenPattern.findAll(text.lowercase(malayLocale))
        .map { it.value }.filter { it !in stop }.toSet()
    private val sessionFirstPattern=Regex("""^(?:(?:apa|apakah)\s+(?:mesej|message|soalan|pesanan)\s+(?:pertama|mula-mula)(?:\s+(?:aku|saya|ku))?(?:\s+(?:(?:dalam|di)\s+)?(?:sesi|chat|perbualan)(?:\s+(?:ini|ni))?)?|what was my first (?:message|question)(?: in this (?:chat|session|conversation))?)$""",RegexOption.IGNORE_CASE)
    private val sessionLastPattern=Regex("""^(?:(?:apa|apakah)\s+(?:mesej|message|soalan|pesanan)\s+(?:terakhir|sebelum ini|sebelum ni|tadi)(?:\s+(?:aku|saya|ku))?|what was my (?:last|previous) (?:message|question))$""",RegexOption.IGNORE_CASE)
    /** Exact active-session recall uses the on-device conversation, not a provider's selected context. */
    internal fun sessionRecall(messages:List<Message>,question:String):String? {
        val q=question.trim().trimEnd('?','.','!').trim()
        val isFirst=sessionFirstPattern.matches(q)
        if(!isFirst&&!sessionLastPattern.matches(q))return null
        val eligible: (Message) -> Boolean = { it.role=="user"&&!it.incomplete&&it.text.isNotBlank() }
        val match=if(isFirst)messages.firstOrNull(eligible) else messages.lastOrNull(eligible)
        return if(match==null)"Tiada mesej pengguna terdahulu dalam sesi ini." else
            (if(isFirst)"Mesej pertama kau dalam sesi ini:" else "Mesej pengguna sebelum ini:")+"\n\n"+match.text
    }
    fun selectHistory(messages:List<Message>,question:String,maxChars:Int=28_000,maxTurns:Int=24,fillSpare:Boolean=true):List<Message> {
        val eligible=messages.filter { !it.incomplete && it.text.isNotBlank() && it.role in setOf("user","assistant") }
        // Rank the complete eligible session; limit the delivered context,
        // not the candidate corpus. Preserve first/last/semantic candidates.
        val rows=eligible.distinctBy{it.id}
        if(rows.isEmpty())return emptyList()
        val chosen=mutableSetOf<Int>()
        val compressed=mutableMapOf<Int,Message>()
        val turnLimit=maxTurns.coerceIn(1,300)
        val budget=maxChars.coerceIn(0,if(turnLimit>24)500_000 else 60_000)
        if(budget<256)return emptyList()
        var remaining=budget
        fun include(i:Int, cap:Int=remaining):Boolean {
            if(chosen.contains(i) || chosen.size>=turnLimit || remaining<256)return false
            val original=rows[i]
            val available=minOf(remaining,cap).coerceAtMost(if(turnLimit>24)100_000 else 30_000)
            if(original.text.length>available){
                if(available<256)return false
                val limit=minOf(available,if(turnLimit>24)100_000 else 16000)
                val marker="\n[... konteks dipendekkan ...]\n"
                val head=(limit-marker.length)*2/3
                compressed[i]=original.copy(text=original.text.take(head)+marker+original.text.takeLast(limit-marker.length-head))
            }
            chosen.add(i);remaining -= (compressed[i]?:original).text.length
            return true
        }
        val recentStart=(rows.size-if(turnLimit>24)(turnLimit*2/3).coerceAtLeast(7) else 7).coerceAtLeast(0)
        // Keep the last exchange, then reserve a small anchor for the start of the
        // session before longer recent answers can consume the whole budget.
        // Reserve capacity for relevant older context before a verbose recent exchange
        // can spend the entire budget. Preserve both ends of truncated messages.
        for(i in rows.lastIndex downTo (rows.size-2).coerceAtLeast(0))include(i, budget/3)
        val anchor=rows.indexOfFirst{it.role=="user"}
        // Do not reintroduce an unrelated old URL or a sensitive first turn
        // purely because it was first. Explicit recall still uses local history.
        val oldUrl=Regex("""https?://""",RegexOption.IGNORE_CASE)
        if(anchor>=0 && anchor<recentStart && !oldUrl.containsMatchIn(rows[anchor].text)&&
            !NativeSemanticRetrieval.blocksMemory(rows[anchor].text)){
            include(anchor,(budget/8).coerceAtLeast(256))
            val next=rows.getOrNull(anchor+1)
            if(next?.role=="assistant"&&anchor+1<recentStart&&!oldUrl.containsMatchIn(next.text)&&
                !NativeSemanticRetrieval.blocksMemory(next.text))include(anchor+1,(budget/8).coerceAtLeast(256))
        }
        // The backend resolves URL follow-ups from recent user turns. Preserve the
        // referenced turn when relevance scoring would otherwise drop it.
        val followUpUrl=Regex("(?:\\b(?:buka|baca|lawat|layari|melayari|masuk|tengok|lihat|review|semak|audit|periksa|analisis|check)\\b.{0,55}\\b(?:web|website|laman|link|pautan|url)\\b|\\b(?:web|website|laman|link|pautan|url)\\b.{0,35}\\b(?:tadi|itu|tu|tersebut)\\b|^(?:review|audit|buka|baca|masuk|semak|tengok|lihat)\\s+(?:yang\\s+)?(?:tadi|tu|itu)\\b)",RegexOption.IGNORE_CASE)
        val denied=Regex("\\b(?:jangan|tak\\s+(?:nak|perlu)|tidak\\s+(?:mahu|perlu)|don't|never)\\b",RegexOption.IGNORE_CASE)
        val url=Regex("https?://[^\\s<>\"']+",RegexOption.IGNORE_CASE)
        val q=question.trim()
        if(q.length in 3..180 && !denied.containsMatchIn(q) && !url.containsMatchIn(q) && followUpUrl.containsMatchIn(q)) {
            val index=(rows.lastIndex downTo (rows.size-18).coerceAtLeast(0))
                .firstOrNull { rows[it].role=="user" && url.containsMatchIn(rows[it].text) }
            if(index!=null) include(index)
        }
        val query=conceptTokens(question)
        val ordinal=requestedOrdinal(question)
        val followUp=Regex("^(lagi|teruskan|sambung|yang tadi|yang tu|itu|dia|kenapa|bukan tu|pastu|lepas tu|jadi|macam mana|okay|ya|buat semua|betulkan|laksanakan|implementasikan)\\b",RegexOption.IGNORE_CASE)
            .containsMatchIn(question.trim())
        val candidates=(0 until recentStart).mapNotNull { i ->
            val row=rows[i]
            val overlap=if(query.isEmpty())0 else conceptTokens(row.text).count { it in query }
            val correctionHit=row.role=="user"&&correction.containsMatchIn(row.text)&&(overlap>0||followUp)
            val ordinalHit=ordinalMention(row.text,ordinal)
            if(overlap==0&&!correctionHit&&!ordinalHit)null else
                i to (overlap*6+(if(ordinalHit && row.role=="assistant")28 else if(ordinalHit)12 else 0)+
                    (if(correctionHit)if(followUp)12 else 5 else 0)+i.toDouble()/rows.size)
        }.sortedWith(compareByDescending<Pair<Int,Double>> { it.second }.thenByDescending { it.first })
        for((i,_) in candidates.take(if(turnLimit>24)(turnLimit/3).coerceAtLeast(9) else 9)) {
            // Preserve the adjacent turn that introduced an older retrieved answer.
            // A disconnected assistant response can otherwise imply the wrong subject.
            if(rows[i].role=="assistant" && i>0 && rows[i-1].role=="user" && i-1<recentStart)
                include(i-1)
            include(i)
            if(rows[i].role=="user" && i+1<recentStart && rows[i+1].role=="assistant")
                include(i+1)
        }
        for(i in rows.size-3 downTo recentStart)if(i>=0)include(i)
        // Use otherwise unused capacity for ordinary chronological conversation,
        // even if its vocabulary does not overlap the current short follow-up.
        // Old unrelated links still require a specific relevance/URL match.
        if(fillSpare)for(i in recentStart-1 downTo 0){
            if(chosen.size>=turnLimit || remaining<256)break
            if(i in chosen)continue
            val row=rows[i]
            if(!oldUrl.containsMatchIn(row.text)&&!NativeSemanticRetrieval.blocksMemory(row.text))include(i)
        }
        // Keep retrieved older assistant option lists even when the initiating user
        // turn falls outside the bounded history. Dropping everything before the
        // first selected user silently loses the numbered choice being referenced.
        return rows.mapIndexedNotNull { i,row -> if(i in chosen)compressed[i]?:row else null }
    }
    fun summaryWindow(size:Int,summarizedThrough:Int):IntRange? {
        val start=summarizedThrough.coerceIn(0,size)
        if(size<20 || size-start<12)return null
        val end=minOf(size-12,start+18)
        if(end-start<4)return null
        return start until end
    }
    private const val skillMarker="[Kemahiran Aksara] "
    private const val factMarker="[Pengetahuan pengguna] "
    private val conceptAliases=listOf(
        setOf("debug","debugging","ralat","troubleshoot","nyahpepijat"),
        setOf("build","compile","kompilasi","compiler","binaan"),
        setOf("research","kajian","penyelidikan"),
        setOf("source","sources","sumber","rujukan","evidence","bukti"),
        setOf("memory","memori","ingatan"),
        setOf("project","projek"),
        setOf("personal","peribadi"),
        setOf("main","utama"),
        setOf("favorite","favourite","kegemaran"),
        setOf("color","colour","warna"),
        setOf("age","umur","usia"),
        setOf("job","occupation","role","pekerjaan","peranan","kerja"),
        setOf("location","lokasi","residence","tinggal","menetap"),
        setOf("cat","kucing"),
        setOf("interest","interests","minat","meminati","gemar"),
        setOf("test","tests","testing","ujian","menguji"),
        setOf("workflow","prosedur","langkah"),
        setOf("code","coding","kod","pengaturcaraan"),
        // Cross-language concept bridges improve bounded episodic recall without
        // introducing a second embedding index or changing provider routing.
        setOf("semantic","semantik","meaning","makna","erti"),
        setOf("memory","memori","ingatan","remember","remembering"),
        setOf("episodic","episodik","episode","sesi","perbualan","conversation"),
        setOf("retrieval","retrieve","recall","carian","cari","rujuk","rujukan"),
        setOf("context","konteks","continuity","kesinambungan","sambungan")
    )
    internal fun conceptTokens(text:String):Set<String> = expandConceptTokens(tokens(text))
    private fun expandConceptTokens(base:Set<String>):Set<String> =
        base+conceptAliases.filter{group->group.any{it in base}}.flatten()
    internal fun canRankHistory(question: String, rows: Int, notes:String="") =
        (rows >= 2||NativeMemoryIntegrity.factKeys(notes).isNotEmpty()||
             notes.lineSequence().any{it.startsWith(skillMarker)&&NativeLearningQuality.safeLesson(it.removePrefix(skillMarker).substringBefore(" => ").trim(),it.substringAfter(" => ",""))}) &&
            question.length>=3 && !NativeSemanticRetrieval.blocksMemory(question)

    /** Semantic archive matches are only evidence of relevance. The actual
     * value always comes from canonical owner facts, not archived model replies. */
    internal fun semanticFactTopics(notes:String,matches:List<Message>,stamps:List<FactStamp> = emptyList()):List<String> {
        val known=NativeMemoryIntegrity.factKeys(notes)
        if(known.isEmpty())return emptyList()
        val bySource=stamps.filter{!it.forgotten&&it.sourceMessageId.isNotBlank()}.groupBy{it.sourceMessageId}
        return matches.asSequence().filter{it.role=="user"&&!it.incomplete&&!NativeSemanticRetrieval.blocksMemory(it.text)}
            .flatMap{row->(bySource[row.id].orEmpty().map{it.topic}+AksaraMemoryProfile.factTopics(row.text)).asSequence()}
            .map(NativeMemoryIntegrity::topicKey).filter{it in known}.distinct().toList()
    }

    internal fun transportIdentity(line:String):String {
        val topic=NativeMemoryIntegrity.revisionTopic(line)?:return line
        val whitespace=Regex("""\s+""")
        // Preserve case and punctuation in values (e.g. code identifiers),
        // and preserve distinct subjects even when their values are identical.
        return line.substringBefore(']')+"] "+NativeMemoryIntegrity.topicKey(topic)+
            " => "+line.substringAfter(" => ").trim().replace(whitespace," ")
    }

    fun selectMemory(notes:String,question:String,ledger:my.aksara.nativeapp.core.storage.LearningLedger?=null,semanticTopics:List<String> = emptyList(),enabled:Boolean=true,semanticFactTopics:List<String> = emptyList(),availableChars:Int?=null,localOnly:Boolean=false):String {
        if(!enabled||NativeSemanticRetrieval.blocksMemory(question))return ""
        val questionTokens=tokens(question)
        val target=expandConceptTokens(questionTokens)
        val lines=NativeMemoryIntegrity.consolidateForDelivery(notes).trim().lines().map{it.trim()}.filter{it.isNotEmpty()&&NativeMemoryIntegrity.eligibleNote(it)&&(!NativeSemanticRetrieval.blocksMemory(it)||localOnly&&AksaraMemoryProfile.isLocalWebsiteNote(it))&&!LinuxMigrationContext.obsoleteNote(it)}
        val active=ledger?.skills?.associateBy{it.topic.trim().lowercase(Locale.ROOT)}.orEmpty()
        // When a structured ledger is supplied it is authoritative for inference.
        // Notes remain the editable compatibility projection; never resurrect a
        // removed or mismatched lesson from that projection.
        val skillLines=if(ledger==null)lines.filter{it.startsWith(skillMarker)} else
            ledger.skills.map{"$skillMarker${it.topic} => ${it.lesson}"}
                .filter{NativeMemoryIntegrity.eligibleNote(it)&&!LinuxMigrationContext.obsoleteNote(it)}
        val ranked=skillLines.mapNotNull{line->
            val topic=line.removePrefix(skillMarker).substringBefore(" => ").trim()
            if(!NativeLearningQuality.safeLesson(topic,line.substringAfter(" => ","")))return@mapNotNull null
            val topicTokens=tokens(topic)
            val exact=topicTokens.count{it in questionTokens}
            val related=expandConceptTokens(topicTokens).count{it in target}
            val semantic=semanticTopics.indexOfFirst{it.equals(topic,true)}
            val record=active[topic.lowercase(Locale.ROOT)]
            if((related==0&&semantic<0&&!topic.equals(question.trim(),true))||record!=null&&(record.retired||record.negative>=2&&record.negative>record.positive))null
            else line to (exact*20+related*4+(if(semantic>=0)12-semantic*3 else 0)+(record?.let{(it.positive-it.negative).coerceIn(-4,4)-(if(it.updatedAt>0&&System.currentTimeMillis()-it.updatedAt>90L*86400000L)2 else 0)}?:0))
        }.sortedByDescending{it.second}.distinctBy{it.first.substringBefore(" => ").trim().lowercase(Locale.ROOT)}.map{it.first}
        val profileRecall=AksaraMemoryProfile.isProfileRecall(question)
        val localFactHints=semanticFactTopics.map(NativeMemoryIntegrity::topicKey).toSet()
        val facts=lines.filter{it.startsWith(factMarker)}
            .mapIndexed{index,line->
                val body=line.removePrefix(factMarker)
                val key=body.substringBefore(" => ").trim()
                val topic=conceptTokens(key)
                val value=conceptTokens(body.substringAfter(" => ",""))
                val semantic=if(NativeMemoryIntegrity.topicKey(key) in localFactHints)3 else 0
                Triple(index,line,topic.count{it in target}*4+value.count{it in target}+semantic)
            }.filter{profileRecall||it.third>0}
            .sortedWith(compareByDescending<Triple<Int,String,Int>>{it.third}.thenByDescending{it.first})
            .map{it.second}
        val preferenceRecall=Regex("""\b(?:suka|gemar|minat|kegemaran|pilihan|favourite|favorite|preferences|interests|like|enjoy)\b""",RegexOption.IGNORE_CASE).containsMatchIn(question)
        val preferences=lines.filter{it.startsWith("[Pilihan pengguna] ")}
            .mapIndexed{index,line->Triple(index,line,conceptTokens(line).count{it in target}+
                if(NativeMemoryIntegrity.revisionTopic(line)?.let(NativeMemoryIntegrity::topicKey) in localFactHints)3 else 0)}
            .sortedWith(compareByDescending<Triple<Int,String,Int>>{it.third}.thenByDescending{it.first})
            .filter{profileRecall||preferenceRecall||it.third>0||
                it.second.substringBefore(" => ").removePrefix("[Pilihan pengguna] ").lowercase(Locale.ROOT) in setOf("bahasa","gaya jawapan","gaya","panjang","tahap teknikal","format")}.map{it.second}
        // Archived assistant snippets are evidence, not a free-form owner note.
        val ordinary=lines.filterNot{it.startsWith(skillMarker)||it.startsWith(factMarker)||it.startsWith("[Pilihan pengguna] ")||AksaraMemoryProfile.isProviderEvidence(it)}
        val raw=ordinary.joinToString("\n")
        val selected=mutableListOf<String>()
        // Transport ceilings are not storage limits. Use the remaining model budget
        // when known; otherwise keep within the gateway's 8k memory field.
        var left=(availableChars?:8000).coerceIn(0,8000)
        // Deduplicate delivery only, never canonical storage. E5 neighbors may
        // be paraphrases or contradictions; collapse only verifiably identical
        // subject, category and value after whitespace normalization.
        val delivered=mutableSetOf<String>()
        fun add(line:String){
            val key=transportIdentity(line)
            if(line.length+2<=left&&delivered.add(key)){
                selected.add(line);left-=line.length+2
            }
        }
        // Round-robin relevant categories so a large skill list cannot
        // consume all the context before owner facts/preferences.
        // Reserve a best-scoring canonical fact for each explicit question
        // before the general ranking spends the rest of the context budget.
        val requests=question.split(Regex("""\s+(?:dan|and)\s+(?=(?:apa(?:kah)?|siapa(?:kah)?|berapa(?:kah)?|what|who|where|which|how)\b)|(?<=\?)\s+""",RegexOption.IGNORE_CASE))
            .map{it.trim()}.filter{it.length>=3}
        if(requests.size>1){
            for(request in requests){
                val terms=conceptTokens(request)-setOf("apakah","apa","siapa","berapa","what","who","where","which","how","nama","name")
                val scored=(facts+preferences).map{row->
                    val key=NativeMemoryIntegrity.revisionTopic(row).orEmpty()
                    row to (conceptTokens(key).count{it in terms}*4+conceptTokens(row.substringAfter(" => ","")).count{it in terms})
                }.filter{it.second>0}
                val best=scored.maxOfOrNull{it.second}
                if(best!=null)scored.filter{it.second==best}.forEach{add(it.first)}
            }
        }
        val groups=listOf(preferences.iterator(),facts.iterator(),ranked.iterator())
        while(groups.any{it.hasNext()}){
            groups.forEach{if(it.hasNext())add(it.next())}
            if(left<=0)break
        }
        if(raw.length<=1400){ordinary.forEach(::add)}
        else ordinary.mapIndexed{i,item->
            Triple(i,item,tokens(item).count{it in target}*8+if(universal.containsMatchIn(item))4 else 0)
        }.filter{it.third>0}.sortedWith(compareByDescending<Triple<Int,String,Int>>{it.third}.thenBy{it.first})
            .forEach{add(it.second)}
        return selected.joinToString("\n")
    }
}
