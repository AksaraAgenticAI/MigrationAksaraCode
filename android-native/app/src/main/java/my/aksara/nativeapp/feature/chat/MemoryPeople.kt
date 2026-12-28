package my.aksara.nativeapp.feature.chat

import java.time.LocalDate
import java.time.Period
import java.time.temporal.ChronoUnit
import java.util.Locale

/** One person the owner told Aksara about, kept as one line of the same encrypted notes. */
internal data class KnownPerson(val name:String,val relation:String="",val age:String="",val place:String="",val more:List<String> = emptyList())

/** People are kept only when the owner said clearly who they are, and go to a provider only when a question is about them. */
internal object MemoryPeople {
    private const val FACT="[Pengetahuan pengguna] "
    private const val TOPIC="Individu "
    private const val AGE="Umur "
    private const val PLACE="Lokasi "
    // Words that name the same relation, so that a question in the other language still finds it.
    private val relations=listOf(
        setOf("kawan","sahabat","rakan","member","friend","best friend","bestfriend","kawan baik"),setOf("adik","adik perempuan","adik lelaki"),
        setOf("abang","brother"),setOf("kakak","sister"),setOf("isteri","wife"),setOf("suami","husband"),setOf("tunang","fiance","fiancee"),
        setOf("girlfriend","awek","teman wanita"),setOf("boyfriend","pakwe","teman lelaki"),setOf("anak","anak perempuan","anak lelaki","son","daughter"),
        setOf("ibu","mak","emak","mama","mother","mom"),setOf("ayah","bapa","abah","father","dad"),setOf("sepupu","cousin"),setOf("nenek","grandmother"),
        setOf("atuk","datuk","grandfather"),setOf("jiran","neighbour","neighbor"),setOf("bos","boss"),setOf("cikgu","teacher"),setOf("rakan sekerja","colleague","coworker"))
    private val relationWords=relations.flatten().sortedByDescending{it.length}
    private val rel="(?:"+relationWords.joinToString("|"){Regex.escape(it)}+")"
    private const val WORD="[\\p{L}][\\p{L}'-]*"
    private const val NAME="$WORD(?: $WORD){0,3}?"
    private const val OWNER="(?:aku|saya|ku)"
    private const val REST="((?:\\s*[,;]\\s*|\\s+)(?:dan\\s+)?(?:umur|berumur|tinggal|duduk|menetap|lives?|aged?)\\b.*)?"
    private fun re(text:String)=Regex("^$text$",RegexOption.IGNORE_CASE)
    // The first two say "named", so a name in small letters is still clear; the others need a written name.
    private val named=listOf(
        re("(?:(?:nama\\s+)?($rel)\\s+$OWNER|(?:$OWNER)\\s+(?:ada|punya)\\s+(?:seorang\\s+)?($rel))\\s+(?:nama(?:nya)?|bernama)\\s+(?:(?:ialah|adalah)\\s+)?($NAME)$REST"),
        re("(?:my|i have an?)\\s+($rel)(?:'s name is| is called| is named| named| called)()\\s+($NAME)$REST"))
    private val written=listOf(
        re("nama\\s+($rel)\\s+$OWNER()\\s+(?:(?:ialah|adalah)\\s+)?($NAME)$REST"),
        re("($rel)\\s+$OWNER()\\s*,?\\s+(?:(?:ialah|adalah)\\s+)?($NAME)$REST"),
        re("my\\s+($rel)()\\s+(?:is\\s+)?($NAME)$REST"))
    private val nameFirst=listOf(
        re("($NAME)(?:\\s+(?:ni|tu|ini|itu))?(?:\\s+(?:ialah|adalah))?\\s+($rel)\\s+$OWNER$REST"),
        re("($NAME)\\s+is\\s+my\\s+($rel)$REST"))
    private val aboutKnown=re("($NAME)((?:\\s+(?:dah|sudah|sekarang))?\\s+(?:umur|berumur|tinggal|duduk|menetap|lives|pindah)\\b.*)")
    private val agePart=Regex("""^(?:umur|berumur|aged?)\s+(?:dia\s+)?([0-9]{1,3})(?:\s+tahun|\s+years old)?$""",RegexOption.IGNORE_CASE)
    private val placePart=Regex("""^(?:tinggal|duduk|menetap|lives?|pindah)\s+(?:di\s+|kat\s+|ke\s+|in\s+)(.{2,60})$""",RegexOption.IGNORE_CASE)
    private val split=Regex("""\s*[,;]\s*(?:dan\s+)?|\s+dan\s+(?=(?:umur|berumur|tinggal|duduk|menetap)\b)|\s+(?=(?:umur|berumur|tinggal|duduk|menetap)\b)""",RegexOption.IGNORE_CASE)
    private val joke=Regex("""(?:\b(?:gurau|gurauan|bergurau|joke|joking|kidding|lawak|lol|lmao|konon)\b|(?:ha){2,}|(?:he){2,}|(?:hi){3,}|\bw(?:k|kw)k*\b)""",RegexOption.IGNORE_CASE)
    private val notAName=("aku saya ku kau ko awak anda dia beliau mereka kami kita ni tu ini itu siapa apa mana bila kenapa bukan tak tidak bukanlah pernah bekas nama umur orang semua ramai "+
        "ada nak mahu suka kata cakap tanya bagi baru lama baik dulu memang lagi pun dah sudah jangan contoh kalau jika mungkin watak yang dan atau ialah adalah "+
        "he she they it this that these those not my your his her their who what is was the a an").split(' ').toSet()
    private val follows=Regex("""\s+""")

    private fun key(name:String)=name.trim().replace(follows," ").lowercase(Locale.ROOT)
    private fun isRelation(text:String)=key(text) in relationWords
    private val relationTokens=relationWords.filterNot{' ' in it}.toSet()
    fun isRelationWord(word:String)=word in relationTokens
    private fun name(raw:String,mustBeWritten:Boolean):String? {
        val words=raw.trim().split(' ').filter{it.isNotBlank()}
        if(words.size !in 1..4||raw.trim().length !in 2..50||words.any{it.lowercase(Locale.ROOT) in notAName}||isRelation(raw))return null
        if(mustBeWritten&&words.any{!it.first().isUpperCase()&&it.lowercase(Locale.ROOT) !in setOf("bin","binti")})return null
        return words.joinToString(" "){word->if(word.lowercase(Locale.ROOT) in setOf("bin","binti"))word.lowercase(Locale.ROOT) else word.replaceFirstChar{it.uppercase()}}
    }

    fun of(line:String):KnownPerson? {
        if(!line.startsWith(FACT)||" => " !in line)return null
        val topic=line.removePrefix(FACT).substringBefore(" => ").trim();val value=line.substringAfter(" => ").trim()
        // Earlier builds kept "kawan => Jenna".
        if(isRelation(topic))return name(value,true)?.let{KnownPerson(it,topic.lowercase(Locale.ROOT).replaceFirstChar{c->c.uppercase()})}
        if(!topic.startsWith(TOPIC,true))return null
        val parts=value.split(';').map{it.trim()}.filter{it.isNotBlank()}
        val age=parts.firstOrNull{it.startsWith(AGE,true)};val place=parts.firstOrNull{it.startsWith(PLACE,true)};val relation=parts.firstOrNull(::isRelation)
        return KnownPerson(topic.drop(TOPIC.length).trim(),relation.orEmpty(),age?.drop(AGE.length).orEmpty(),place?.drop(PLACE.length).orEmpty(),parts-listOfNotNull(age,place,relation).toSet())
    }
    fun row(person:KnownPerson)=FACT+TOPIC+person.name+" => "+(listOf(person.age.let{if(it.isBlank())"" else AGE+it},person.relation,person.place.let{if(it.isBlank())"" else PLACE+it})+person.more)
        .filter{it.isNotBlank()}.joinToString("; ")

    /** Adds what is new about a person to what is already known; the newest word on the same thing is used. */
    fun merge(notes:String,person:KnownPerson):String {
        val rows=NativeMemoryIntegrity.consolidate(notes).lines().filter{it.isNotBlank()}
        val old=rows.filter{of(it)?.let{p->key(p.name)==key(person.name)}==true}
        val known=old.mapNotNull(::of)
        fun newest(read:(KnownPerson)->String)=read(person).ifBlank{known.map(read).lastOrNull{it.isNotBlank()}.orEmpty()}
        val next=row(KnownPerson(known.lastOrNull()?.name?:person.name,newest{it.relation},newest{it.age},newest{it.place},
            (known.flatMap{it.more}+person.more).distinctBy(::key).takeLast(6)))
        if(next.substringAfter(" => ").isBlank()||next.length>500||!NativeMemoryIntegrity.eligibleNote(next)||NativeSemanticRetrieval.blocksMemory(next))return notes
        return if(old.size==1&&old.single()==next)notes else (rows-old.toSet()+next).joinToString("\n")
    }

    /** A person this sentence introduces, or says more about when the notes already know them. Null when anything is unclear. */
    fun stated(sentence:String,notes:String=""):KnownPerson? {
        val q=sentence.trim().trimEnd('.','!').replace(follows," ")
        if(q.length !in 8..200||'?' in q||joke.containsMatchIn(q))return null
        for((patterns,mustBeWritten) in listOf(named to false,written to true))for(pattern in patterns)pattern.matchEntire(q)?.let{m->
            return described(name(m.groupValues[3],mustBeWritten)?:return@let,m.groupValues[1].ifBlank{m.groupValues[2]},m.groupValues[4])}
        for(pattern in nameFirst)pattern.matchEntire(q)?.let{m->return described(name(m.groupValues[1],true)?:return@let,m.groupValues[2],m.groupValues[3])}
        aboutKnown.matchEntire(q)?.let{m->
            val person=name(m.groupValues[1],false)?:return null
            if(NativeMemoryIntegrity.consolidate(notes).lines().none{of(it)?.let{p->key(p.name)==key(person)}==true})return null
            return described(person,"",m.groupValues[2].trim().replace(Regex("""^(?:dah|sudah|sekarang)\s+""",RegexOption.IGNORE_CASE),""))
        }
        return null
    }
    private fun described(name:String,relation:String,rest:String):KnownPerson? {
        var person=KnownPerson(name,relation.lowercase(Locale.ROOT).replaceFirstChar{it.uppercase()})
        for(part in rest.split(split).map{it.trim()}.filter{it.isNotBlank()}){
            val age=agePart.matchEntire(part)?.groupValues?.get(1)?.toIntOrNull();val place=placePart.matchEntire(part)?.groupValues?.get(1)?.trim()
            person=when{age!=null&&age in 1..120->person.copy(age="$age tahun")
                place!=null&&notAName.none{it in place.lowercase(Locale.ROOT).split(' ')}->person.copy(place=place)
                else->return null}
        }
        return person
    }

    /** The people in a model's proposal: topic "Person Jenna: age". Someone new needs a relation, or nothing is kept. */
    private val proposed=Regex("""^(?:person|individu)\s+(.{2,50}?)\s*:\s*(relation(?:ship)?|age|location|about)$""",RegexOption.IGNORE_CASE)
    fun isProposed(topic:String)=proposed.matches(topic.trim())
    fun isRelationTopic(topic:String)=proposed.matchEntire(topic.trim())?.groupValues?.get(2)?.startsWith("rel",true)==true
    fun nameIn(topic:String)=proposed.matchEntire(topic.trim())?.groupValues?.get(1)?.let{name(it,false)}
    fun part(topic:String,value:String):KnownPerson? {
        val m=proposed.matchEntire(topic.trim())?:return null
        val person=KnownPerson(name(m.groupValues[1],false)?:return null)
        val text=value.replace(';',',').trim()
        return when(m.groupValues[2].lowercase(Locale.ROOT).take(3)){
            "rel"->relationWords.firstOrNull{Regex("""(?<!\p{L})"""+Regex.escape(it)+"""(?!\p{L})""",RegexOption.IGNORE_CASE).containsMatchIn(text)}?.let{person.copy(relation=it.replaceFirstChar{c->c.uppercase()})}
            "age"->Regex("[0-9]{1,3}").find(text)?.value?.toIntOrNull()?.takeIf{it in 1..120}?.let{person.copy(age="$it tahun")}
            "loc"->text.takeIf{it.length in 2..60}?.let{person.copy(place=it)}
            else->text.takeIf{it.length in 2..120}?.let{person.copy(more=listOf(it))}
        }
    }
    fun knows(notes:String,name:String)=NativeMemoryIntegrity.consolidate(notes).lines().any{of(it)?.let{p->key(p.name)==key(name)}==true}

    private val pronouns=setOf("dia","beliau","he","she","him","her","his","hers")
    private val word=Regex("""[\p{L}\p{N}]+""")
    // What may stand before "dia" when the question names nobody itself. Any other word there may be someone new.
    private val asking=("apa apakah berapa berapakah siapa siapakah mana bila bilakah kenapa mengapa macam bagaimana adakah masih lagi sekarang dan lepas tu habis pastu ok okay so then and "+
        "umur nama rumah kerja tempat tarikh lahir hari jadi birthday hobi alamat asal tinggal duduk suka minat pasal tentang cerita ceritakan bagitahu beritahu tahu ingat kau aku "+
        "what where when who how why which old is was does do did can tell me more about the age name job").split(' ').toSet()
    /** The owner's own earlier questions, newest first. For a cloud answer they end at the first one that never left the phone. */
    fun asked(history:List<my.aksara.nativeapp.core.storage.Message>,onDevice:Boolean=false):List<String> =
        history.asReversed().asSequence().filter{it.role=="user"}
            .takeWhile{onDevice||!LocalChatRoute.localUser(it)&&it.researchStatus?.startsWith("mcp_private")!=true&&!NativeSemanticRetrieval.isPrivate(it.text)}
            .map{it.text}.take(4).toList()
    /** "Umur dia berapa?": someone is meant, and nobody is named before that word. */
    private fun unresolved(question:String):Boolean {
        val words=word.findAll(question.lowercase(Locale.ROOT)).map{it.value}.toList()
        val at=words.indexOfFirst{it in pronouns}
        return at>=0&&words.take(at).all{it in asking}
    }
    /** The people [question] is about. One it leaves unnamed is the only one the owner had just asked about; never a guess between two. */
    fun meant(known:List<KnownPerson>,question:String,earlier:List<String>):List<KnownPerson> {
        var text=question;val before=earlier.take(4).iterator()
        while(true){
            val named=known.filter{isAbout(it,text)}
            if(named.isNotEmpty())return if(text===question)named else named.singleOrNull()?.let(::listOf).orEmpty()
            if(!unresolved(text)||!before.hasNext())return emptyList()
            text=before.next()
        }
    }

    /** Whether [question] is about this person: by name, or as the owner's friend, sister and so on. */
    fun isAbout(person:KnownPerson,question:String):Boolean {
        fun says(text:String)=Regex("""(?<![\p{L}\p{N}])"""+Regex.escape(text)+"""(?![\p{L}\p{N}])""",RegexOption.IGNORE_CASE).containsMatchIn(question)
        if(says(person.name)||person.name.substringBefore(' ').let{it.length>=3&&says(it)})return true
        return relations.firstOrNull{key(person.relation) in it}?.any{word->
            Regex("""(?<!\p{L})(?:"""+Regex.escape(word)+"""(?:s?\s+(?:aku|saya|ku)|ku)|my\s+"""+Regex.escape(word)+"""s?)(?!\p{L})""",RegexOption.IGNORE_CASE).containsMatchIn(question)}==true
    }
}

/** The owner's birth date stays on this phone; a provider only ever gets the age it makes today. */
internal object OwnerBirth {
    const val TOPIC="Tarikh lahir"
    private const val ROW="[Pengetahuan pengguna] $TOPIC => "
    private val months=listOf("jan","feb","mac|mar","apr","mei|may","jun","jul","ogo|aug","sep","okt|oct","nov","dis|dec").map{it.split('|')}
    fun parse(text:String,today:LocalDate=LocalDate.now()):LocalDate? {
        val parts=text.trim().lowercase(Locale.ROOT).split('/','-','.',' ',',').filter{it.isNotBlank()}
        if(parts.size!=3)return null
        val month=parts[1].toIntOrNull()?:months.indexOfFirst{names->names.any{parts[1].startsWith(it)}}.takeIf{it>=0}?.plus(1)?:return null
        val (year,day)=if(parts[0].length==4)parts[0] to parts[2] else parts[2] to parts[0]
        if(year.length!=4)return null
        return runCatching{LocalDate.of(year.toInt(),month,day.toInt())}.getOrNull()?.takeIf{it.isBefore(today)&&ChronoUnit.YEARS.between(it,today)<=120}
    }
    fun written(date:LocalDate)="${date.dayOfMonth}/${date.monthValue}/${date.year}"
    fun row(lines:List<String>)=lines.lastOrNull{it.startsWith(ROW,true)}
    fun age(birth:LocalDate,today:LocalDate=LocalDate.now())=Period.between(birth,today).years
    /** The lines with the birth date turned into today's age, which replaces an older stated one. */
    fun asAge(lines:List<String>,today:LocalDate=LocalDate.now()):List<String> {
        val row=row(lines)?:return lines
        val birth=parse(row.substringAfter(" => "),today)?:return lines.filterNot{it==row}
        return lines.filterNot{it.startsWith(ROW,true)||NativeMemoryIntegrity.revisionTopic(it)?.let(NativeMemoryIntegrity::topicKey)=="umur"}+
            "[Pengetahuan pengguna] Umur => ${age(birth,today)} tahun"
    }
}
