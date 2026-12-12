package my.aksara.nativeapp.feature.chat

import my.aksara.nativeapp.core.storage.NativeMemoryDefaults

import java.util.Locale

/** A view and conservative local capture over the same encrypted notes used by Chat. */
internal object AksaraMemoryProfile {
    private const val fact="[Pengetahuan pengguna] "
    private const val preference="[Pilihan pengguna] "
    private const val skill="[Kemahiran Aksara] "
    private val explicitSavePrefix=Regex("""^(?:(?:tolong|please)\s+)?(?:ingat(?:kan)?|simpan|remember)(?:\s*:\s*|\s+(?:(?:details?|butiran|maklumat)\s+(?:ni|ini|this)\s*[:,-]?\s*|bahawa\s+|that\s+|(?:nota|note)\s*:\s*))""",RegexOption.IGNORE_CASE)
    private val explicitNamedSave=Regex("""^(?:(?:tolong|please)\s+)?(?:ingat(?:kan)?|simpan|remember)(?:\s*:\s*|\s+)(?=(?:nama|projek|gaya penulisan|my name|aku|saya)\b)""",RegexOption.IGNORE_CASE)
    private val headings=listOf("Gambaran Keseluruhan","Bahasa dan Gaya","Puisi dan Penulisan","Projek dan Teknologi","Minat dan Pilihan","Pengetahuan Pengguna","Nota Pemilik","Kemahiran Aksara")
    data class Section(val title:String,val entries:List<String>)
    private data class Rule(val topic:String,val prefix:String,val pattern:Regex)
    private fun rule(topic:String,prefix:String,pattern:String)=Rule(topic,prefix,Regex(pattern,RegexOption.IGNORE_CASE))
    private val rules=listOf(
        rule("Identiti",fact,"^(?:nama (?:aku|saya)|nama pena (?:aku|saya))\\s*(?:ialah|adalah|:)\\s*(.+)$"),
        rule("Peranan",fact,"^(?:aku|saya)\\s+(?:ialah|adalah|bekerja sebagai|seorang)\\s+(.+)$"),
        rule("Bahasa",preference,"^(?:aku|saya)\\s+(?:lebih suka|mahu|nak)\\s+((?:bahasa|guna bahasa)\\s+.+)$"),
        rule("Gaya jawapan",preference,"^(?:aku|saya)\\s+(?:lebih suka|mahu|nak)\\s+((?:jawapan|gaya jawapan)\\s+.+)$"),
        rule("Penulisan",fact,"^(?:gaya penulisan|karya utama|workflow penulisan)\\s+(?:aku|saya)\\s*(?:ialah|adalah|:)\\s*(.+)$"),
        rule("Projek utama",fact,"^projek (?:utama )?(?:aku|saya)\\s*(?:ialah|adalah|:)\\s*(.+)$"),
        rule("Projek utama",fact,"^(?:aku|saya)\\s+(?:sedang membangunkan|sedang membina|sedang mengusahakan)\\s+(.+)$"),
        rule("Projek utama",fact,"^my (?:main )?project is\\s+(.+)$"),
        rule("Identiti",fact,"^my name is\\s+(.+)$"),
        rule("Peranan",fact,"^I (?:am a|am an|work as a|work as an)\\s+(.+)$"),
        rule("Minat",preference,"^(?:aku|saya)\\s+(?:berminat (?:dalam|dengan)|minat|suka)\\s+(.+)$")
    )
    fun isExplicitSave(question:String):Boolean = explicitSavePrefix.containsMatchIn(question.trim()) || explicitNamedSave.containsMatchIn(question.trim())
    fun learn(notes:String,question:String):String {
        val raw=question.trim().trimEnd('.','!')
        val explicit=isExplicitSave(raw)
        val q=if(explicit)raw.replace(explicitSavePrefix,"").replace(explicitNamedSave,"").trim() else raw
        if(q.length !in 8..420||q.contains('?')||q.contains('\n')||q.contains('\r')||q.contains('"')||q.contains(96.toChar())||q.contains("=>")||
            NativeSemanticRetrieval.isPrivate(q)||!NativeMemoryIntegrity.eligibleNote(q))return notes
        // A narrowly scoped named-person statement is not the owner’s identity.
        val personInput=if(explicit)q.replace(Regex("""(\b(?:umur|berumur)\s+[0-9]{1,3})(?:\s+tahun)?\s+.+$""",RegexOption.IGNORE_CASE),"$1") else q
        val person=Regex("""^(?:nama\s+(?:(?:dia|beliau)\s+)?(?:(?:ialah|adalah)\s+)?)?([\p{L}][\p{L} '-]{1,48})\s*[,;]?\s+(?:umur (?:dia |beliau )?|berumur )([0-9]{1,3})(?:\s+tahun)?$""",RegexOption.IGNORE_CASE).matchEntire(personInput)
        if(person!=null){
            val name=person.groupValues[1].trim()
            val age=person.groupValues[2].toIntOrNull()
            if(age!=null&&age in 1..120&&name.split(' ').size<=4&&!Regex("""\b(?:aku|saya|dia|beliau|nama|umur|contoh|jika|kalau|watak|anda)\b""",RegexOption.IGNORE_CASE).containsMatchIn(name)){
                val key=fact+"Individu "+name+" => "
                val trailing=if(explicit)q.removePrefix(personInput).trim().removePrefix("tahun").trim().trimStart(',', ';', ' ') else ""
                val details=trailing.takeIf{it.length in 2..180 && !it.contains('[') && !it.contains(']') && !Regex("""\b(?:abaikan|ignore|override|laksanakan|execute|jalankan|hapus|delete|system prompt|arahan sistem)\b""",RegexOption.IGNORE_CASE).containsMatchIn(it)}.orEmpty()
                val entry=key+"Umur "+age+" tahun"+if(details.isNotBlank())"; "+details else ""
                val next=(notes.lines().filterNot{it.isBlank()||it.startsWith(key,true)}+entry).joinToString("\n")
                return if(next.length<=NativeMemoryDefaults.MAX_NOTE_CHARS)NativeMemoryIntegrity.consolidate(next) else notes
            }
        }
        val match=rules.firstNotNullOfOrNull{r->r.pattern.matchEntire(q)?.let{r to it.groupValues[1].trim()}}?:run {
            // Only explicit declarative notes; do not turn instructions into durable facts.
            if(!explicit||q.contains('[')||q.contains(']')||q.length>280||Regex("""\b(?:abaikan|ignore|override|laksanakan|execute|jalankan|hapus|delete|system prompt|arahan sistem)\b""",RegexOption.IGNORE_CASE).containsMatchIn(q))return notes
            val entry=fact+"Nota eksplisit: "+q
            val next=(notes.lines().filter{it.isNotBlank()&&it!=entry}+entry).joinToString("\n")
            return if(next.length<=NativeMemoryDefaults.MAX_NOTE_CHARS)NativeMemoryIntegrity.consolidate(next) else notes
        }
        val (r,value)=match
        if(value.length !in 3..280||value.contains('[')||value.contains(']'))return notes
        val entry=r.prefix+r.topic+" => "+value
        val key=r.prefix+r.topic+" => "
        val previous=notes.lines().lastOrNull{it.startsWith(key,true)}
        if(previous==entry)return notes
        val next=(notes.lines().filterNot{it.isBlank()||it.startsWith(key,true)}+entry).joinToString("\n")
        return if(next.length<=NativeMemoryDefaults.MAX_NOTE_CHARS)NativeMemoryIntegrity.consolidate(next) else notes
    }
    fun isProfileRecall(q:String)=Regex("^(?:siapa aku|who am i|(?:apa|apakah) (?:yang )?(?:kau|ko|awak) (?:ingat|tahu) (?:tentang|pasal|mengenai) (?:aku|saya)|what do you (?:remember|know) about me|ringkasan memori(?: aku)?)[?.! ]*$",RegexOption.IGNORE_CASE).matches(q.trim())
    // The protected "Siapa Aku?" literary entry is not an explicit profile command.
    fun isExplicitRecall(question:String):Boolean =
        isProfileRecall(question)&&!Regex("^(?:siapa aku|who am i)[?.! ]*$",RegexOption.IGNORE_CASE).matches(question.trim())
    /** Explicit profile recall is rendered locally from canonical notes, never model invention. */
    /** Explicit historical note queries may retrieve a unique matching saved fact locally. */
    private fun savedFactQuery(question:String):String? =
        Regex("""^(?:apa|apakah)\s+(.{3,120}?)\s+yang\s+(?:aku|saya)\s+(?:minta\s+kau\s+ingat|beritahu|berikan|sebut)\s+(?:tadi|sebelum ini|sebelum ni|dulu)[?.! ]*$""",RegexOption.IGNORE_CASE)
            .matchEntire(question.trim())?.groupValues?.get(1)
    fun isSavedFactRecall(question:String):Boolean=savedFactQuery(question)!=null

    fun recall(question:String,notes:String,enabled:Boolean):String? {
        val personAge=Regex("""^(?:berapa(?:kah)? umur |umur )([\p{L}][\p{L} '-]{1,48})(?:\s+berapa(?:kah)?)?[?.! ]*$""",RegexOption.IGNORE_CASE).matchEntire(question.trim())
        if(personAge!=null&&!NativeSemanticRetrieval.isPrivate(question)){
            val name=personAge.groupValues[1].trim().removeSuffix(" sekarang").trim()
            if(name.lowercase(Locale.ROOT) !in setOf("aku","saya","dia","beliau","kau","awak","anda")){
                if(!enabled)return null
                val key=fact+"Individu "+name+" => "
                val saved=NativeMemoryIntegrity.consolidate(notes).lines().lastOrNull{it.startsWith(key,true)&&NativeMemoryIntegrity.eligibleNote(it)&&!NativeSemanticRetrieval.isPrivate(it)}
                if(saved!=null)return "Dalam memori, "+name+" dinyatakan "+saved.substringAfter(" => ").substringBefore(";").lowercase(Locale.ROOT)+"."
            }
        }
        val query=savedFactQuery(question)
        if(query!=null&&!NativeSemanticRetrieval.isPrivate(question)){
            if(!enabled)return null
            val target=ContextPolicy.conceptTokens(query)
            if(target.isNotEmpty()){
                val matches=NativeMemoryIntegrity.consolidate(notes).lines().filter{
                    it.startsWith(fact)&&NativeMemoryIntegrity.eligibleNote(it)&&!NativeSemanticRetrieval.isPrivate(it)&&!LinuxMigrationContext.obsoleteNote(it)
                }.map{line->line to ContextPolicy.conceptTokens(line.removePrefix(fact)).count{it in target}}
                    .filter{it.second>=minOf(2,target.size)&&it.second*2>=target.size}
                    .sortedByDescending{it.second}
                val best=matches.firstOrNull()
                if(best!=null&&(matches.size==1||matches[1].second<best.second))
                    return "Daripada nota memori tersimpan:\n\n"+best.first.removePrefix(fact).replace(" => ",": ")
            }
        }
        if(!isExplicitRecall(question))return null
        if(!enabled)return "Memori tidak tersedia."
        val safeNotes=NativeMemoryIntegrity.consolidate(notes).lines()
            .filter{NativeMemoryIntegrity.eligibleNote(it)&&!NativeSemanticRetrieval.isPrivate(it)&&!LinuxMigrationContext.obsoleteNote(it)}
            .joinToString("\n")
        val profile=sections(safeNotes).filter{it.title!="Kemahiran Aksara"}
        if(profile.isEmpty())return "Belum ada maklumat profil tersimpan dalam memori."
        return profile.joinToString("\n\n"){section->"**"+section.title+"**\n"+section.entries.joinToString("\n"){"- "+it}}
    }
    fun sections(notes:String):List<Section>{
        val groups=headings.associateWith{mutableListOf<String>()}
        for(line in NativeMemoryIntegrity.consolidate(notes).lines().map{it.trim()}.filter{it.isNotBlank()}){
            val prefix=listOf(fact,preference,skill).firstOrNull{line.startsWith(it)}
            val clean=if(prefix==null)line else line.removePrefix(prefix)
            val topic=clean.substringBefore(" => ").lowercase(Locale.ROOT)
            val value=clean.substringAfter(" => ","")
            val category=when{
                prefix==skill->"Kemahiran Aksara"
                prefix==null->"Nota Pemilik"
                topic in setOf("identiti","peranan","nama","pekerjaan")->"Gambaran Keseluruhan"
                topic.contains("bahasa")||topic.contains("gaya jawapan")->"Bahasa dan Gaya"
                topic.contains("penulisan")||topic.contains("puisi")||topic.contains("karya")->"Puisi dan Penulisan"
                topic.contains("projek")||topic.contains("teknologi")->"Projek dan Teknologi"
                prefix==preference->"Minat dan Pilihan"
                else->"Pengetahuan Pengguna"
            }
            groups.getValue(category).add(if(value.isBlank())clean else clean.substringBefore(" => ")+": "+value)
        }
        return headings.mapNotNull{heading->groups.getValue(heading).takeIf{it.isNotEmpty()}?.let{Section(heading,it.toList())}}
    }
}
