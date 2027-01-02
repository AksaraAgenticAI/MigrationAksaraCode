package my.aksara.nativeapp.feature.chat

import my.aksara.nativeapp.core.storage.FactStamp
import java.util.Locale

/** The Dreaming Memory pages over the one encrypted notes text: what a row says, and one safe change at a time. Every
 * change is made on the notes as they are now, so a page left open never undoes what was learned meanwhile. */
internal object MemoryBook {
    private const val FACT="[Pengetahuan pengguna] "
    private const val PREFERENCE="[Pilihan pengguna] "
    private const val SKILL="[Kemahiran Aksara] "
    private const val INTEREST="Minat: "
    private const val LIKES="Suka "

    /** About Me. [always] fields reach the model in every chat that uses memory; the rest when a question is about them. */
    enum class Field(val topic:String,private val preferred:Boolean,val always:Boolean){
        NAME("Identiti",false,true),CALLED("Panggilan",true,true),LANGUAGE("Bahasa",true,true),STYLE("Gaya jawapan",true,true),
        WORK("Peranan",false,false),PROJECT("Projek utama",false,false),AGE("Umur",false,false),BIRTH(OwnerBirth.TOPIC,false,false),LOCATION("Lokasi",false,false),
        INTERESTS("Minat",true,false),OTHER("Tentang aku",false,false);
        val marker get()=if(preferred)PREFERENCE else FACT
    }
    enum class Group{FACTS,PEOPLE,PROJECTS,KNOWLEDGE,DECISIONS,IDEAS,DISAGREE,SKILLS}

    /** [dream] is set only for what came from a chat by itself: an AI answer, or an idea the owner told there. */
    data class Entry(val line:String,val topic:String,val text:String,val group:Group,val at:Long=0,val changes:Int=0,
        val typed:Boolean=false,val dream:DreamingKnowledge.Entry?=null,val person:KnownPerson?=null,val revision:Int=0){
        /** The owner's own idea. */
        val idea get()=dream?.kind==DreamingKnowledge.Kind.IDEA
    }

    private fun rows(notes:String)=NativeMemoryIntegrity.consolidate(notes).lines().filter{it.isNotBlank()}
    private fun key(topic:String)=NativeMemoryIntegrity.topicKey(topic)
    private fun topicOf(line:String)=NativeMemoryIntegrity.revisionTopic(line)
    private fun has(line:String,field:Field)=topicOf(line)?.let{key(it)==key(field.topic)}==true
    private fun likes(line:String)=line.startsWith(PREFERENCE+INTEREST,true)&&line.substringAfter(" => ","").startsWith(LIKES,true)

    fun entries(notes:String,stamps:List<FactStamp> = emptyList()):List<Entry> {
        val byTopic=stamps.filterNot{it.forgotten}.associateBy{key(it.topic)}
        return rows(notes).mapNotNull{line->
            if(AksaraMemoryProfile.isProviderEvidence(line)){
                val dream=DreamingKnowledge.decode(line)?:return@mapNotNull null
                return@mapNotNull Entry(line,dream.slot,dream.text,when(dream.kind){
                    DreamingKnowledge.Kind.DECISION,DreamingKnowledge.Kind.RESEARCH->Group.DECISIONS
                    DreamingKnowledge.Kind.IDEA->Group.IDEAS
                    else->Group.KNOWLEDGE
                },dream.at,dream=dream)
            }
            if(line.startsWith(SKILL))return@mapNotNull line.removePrefix(SKILL).let{
                Entry(line,it.substringBefore(" => "),it.substringAfter(" => "),Group.SKILLS)}
            val topic=topicOf(line)?:return@mapNotNull Entry(line,"",line.removePrefix(FACT).removePrefix(PREFERENCE).removePrefix("Nota eksplisit: "),Group.FACTS,typed=true)
            val stamp=byTopic[key(topic)]
            val person=MemoryPeople.of(line)
            Entry(line,topic,person?.name?:line.substringAfter(" => ").trim(),if(person!=null)Group.PEOPLE else if(key(topic).startsWith("projek"))Group.PROJECTS else Group.FACTS,
                stamp?.at?:0,stamp?.previous?.size?:0,stamp!=null&&stamp.sourceMessageId.isBlank(),person=person,revision=stamp?.revision?:0)
        }
    }
    fun of(entries:List<Entry>,group:Group)=if(group==Group.DISAGREE)entries.filter{it.dream?.conflict==true} else entries.filter{it.group==group}
    /** Other AI answers about the same thing that say something else. */
    fun rivals(entries:List<Entry>,entry:Entry)=entry.dream?.takeIf{it.conflict&&it.slot.isNotBlank()}?.let{own->
        entries.filter{it.line!=entry.line&&it.dream?.slot==own.slot&&it.dream.kind==own.kind}}.orEmpty()

    /** Points at a saved note as it is now, without saying what is in it: which note, and which writing of it. A fact is
     * marked with its revision and the time of it, so a later value, or the same subject told again after it was
     * forgotten, is never taken for the one that was used. An answer and a free note are found by their own words. */
    fun ref(entry:Entry)=subject(entry.line)+mark(entry)?.let{"@$it"}.orEmpty()
    /** The same note whatever it says now. */
    fun subjectRef(entry:Entry)=subject(entry.line)
    private fun mark(entry:Entry):String?=when{
        entry.dream!=null->null
        entry.group==Group.SKILLS->entry.text.hashCode().toUInt().toString()
        topicOf(entry.line)!=null->"${entry.revision}.${entry.at}"
        else->null
    }
    private fun subject(line:String):String {
        val dream=DreamingKnowledge.decode(line)
        val subject=when{
            dream!=null->"answer:"+dream.source+":"+DreamingKnowledge.normalized(dream.text)
            line.startsWith(SKILL)->"skill:"+key(line.removePrefix(SKILL).substringBefore(" => "))
            else->topicOf(line)?.let{"fact:"+key(it)}?:"note:"+line.trim()
        }
        return java.security.MessageDigest.getInstance("SHA-256").digest(subject.toByteArray(Charsets.UTF_8)).take(8).joinToString(""){"%02x".format(it)}
    }
    /** The notes behind some references: those that still say what they said, those with another value since, and how many
     * are no longer there. */
    data class Found(val same:List<Entry>,val changed:List<Entry>,val gone:Int)
    /** [at] is when the references were noted. Build 793 noted no revision, so there only a later time tells a change. */
    fun find(entries:List<Entry>,refs:List<String>,at:Long):Found {
        val known=entries.associateBy{subject(it.line)}
        val (same,changed)=refs.mapNotNull{ref->known[ref.substringBefore('@')]?.let{ref to it}}
            .partition{(ref,entry)->if('@' in ref)ref==ref(entry) else mark(entry)==null||entry.at<=at}
        return Found(same.map{it.second},changed.map{it.second},refs.size-same.size-changed.size)
    }
    /** What of [notes] is in the text a question was sent with. An age that a birth date makes counts as the birth date. */
    fun used(notes:String,delivered:String,stamps:List<FactStamp> = emptyList()):List<String> {
        val rows=rows(notes);val known=entries(notes,stamps).associate{subject(it.line) to ref(it)}
        val answers=rows.mapNotNull{line->DreamingKnowledge.decode(line)?.let{it.text to known[subject(line)]}}
        return delivered.lines().filter{it.isNotBlank()}.mapNotNull{line->
            if(line.startsWith(DreamingKnowledge.DELIVERY)||line.startsWith(DreamingKnowledge.IDEA_DELIVERY))answers.firstOrNull{line.endsWith(it.first)}?.second
            else (if(topicOf(line)?.let(::key)=="umur")OwnerBirth.row(rows)?.let{known[subject(it)]} else null)?:known[subject(line)]
        }.distinct()
    }

    /** One line of plain text, or null when it may not be kept: a password, a private number, a link or an instruction. */
    fun clean(raw:String,line:(String)->String={FACT+"x => "+it}):String? {
        val text=raw.map{if(it.isISOControl())' ' else it}.joinToString("").replace("=>","→").replace('[','(').replace(']',')')
            .split(' ').filter{it.isNotBlank()}.joinToString(" ").trim()
        val row=line(text)
        return text.takeIf{it.isNotEmpty()&&NativeMemoryIntegrity.eligibleNote(it)&&
            (!NativeSemanticRetrieval.blocksMemory(it)||AksaraMemoryProfile.isLocalWebsiteNote(row))}
    }

    fun read(notes:String,field:Field):String =
        if(field==Field.INTERESTS)rows(notes).filter(::likes).joinToString(", "){it.substringAfter(" => ").trim().drop(LIKES.length)}
        else rows(notes).lastOrNull{has(it,field)}?.substringAfter(" => ")?.trim().orEmpty()

    /** The notes with About Me [changes], and the fields that could not be kept. An empty value forgets the field. */
    fun write(notes:String,changes:Map<Field,String>):Pair<String,Set<Field>> {
        var rows=rows(notes)
        val refused=mutableSetOf<Field>()
        for((field,raw) in changes){
            if(raw.isBlank()){rows=rows.filterNot{if(field==Field.INTERESTS)likes(it) else has(it,field)};continue}
            if(field==Field.INTERESTS){
                val items=raw.split(',','\n').filter{it.isNotBlank()}.map{clean(it)}
                if(items.any{it==null}){refused+=field;continue}
                val wanted=items.filterNotNull().distinctBy(::key).map{PREFERENCE+INTEREST+it.lowercase(Locale.ROOT)+" => "+LIKES+it}
                val topics=wanted.mapNotNull(::topicOf).map(::key).toSet()
                // A changed mind replaces the older opinion about the same subject.
                rows=rows.filterNot{line->likes(line)&&line !in wanted||line !in wanted&&topicOf(line)?.let{key(it) in topics}==true}
                rows=rows+wanted.filterNot{it in rows}
                continue
            }
            val value=if(field==Field.BIRTH)OwnerBirth.parse(raw)?.let(OwnerBirth::written) else clean(raw){field.marker+field.topic+" => "+it}
            if(value==null){refused+=field;continue}
            // From now on the birth date says how old the owner is.
            if(field==Field.BIRTH)rows=rows.filterNot{has(it,Field.AGE)}
            val row=field.marker+field.topic+" => "+value
            if(row !in rows)rows=rows.filterNot{has(it,field)}+row
        }
        return rows.joinToString("\n") to refused
    }

    /** Corrected in the owner's words. A corrected AI answer becomes the owner's own note. Null when it may not be kept. */
    fun correct(notes:String,entry:Entry,raw:String):String? {
        val rows=rows(notes)
        val at=rows.indexOf(entry.line)
        if(at<0)return null
        fun row(value:String)=when{
            entry.dream?.kind==DreamingKnowledge.Kind.IDEA->entry.dream.copy(text=value).row()
            entry.dream!=null->FACT+(entry.topic.ifBlank{value.split(' ').take(6).joinToString(" ")}).let{clean(it)?:"nota"}.take(80)+" => "+value
            " => " in entry.line->entry.line.substringBefore(" => ")+" => "+value
            else->entry.line.removeSuffix(entry.text)+value
        }
        val next=row((if(entry.topic==OwnerBirth.TOPIC)OwnerBirth.parse(raw)?.let(OwnerBirth::written) else clean(raw,::row))?:return null)
        // The owner's word on a subject ends every AI answer's claim about it.
        val without=if(entry.dream==null)rows else rows.filterNot{line->line!=entry.line&&topicOf(line)!=null&&topicOf(line)?.let(::key)==topicOf(next)?.let(::key)}
        return settle(without.map{if(it==entry.line)next else it}).joinToString("\n")
    }
    /** A person as the owner wrote them. Null when a field may not be kept or no name is left. */
    fun correctPerson(notes:String,entry:Entry,person:KnownPerson):String? {
        val rows=rows(notes)
        if(entry.line !in rows)return null
        fun kept(raw:String)=if(raw.isBlank())"" else clean(raw)?.replace(';',',')
        val age=person.age.filter{it.isDigit()}.toIntOrNull()?.takeIf{it in 1..120}
        if(person.age.isNotBlank()&&age==null)return null
        val name=kept(person.name)?.takeIf{it.length in 2..50}?:return null
        val more=person.more.map{kept(it)?:return null}.filter{it.isNotBlank()}
        val next=MemoryPeople.row(KnownPerson(name,kept(person.relation)?:return null,age?.let{"$it tahun"}.orEmpty(),kept(person.place)?:return null,more))
        // Someone nothing else is known about is still someone.
        val line=if(next.substringAfter(" => ").isBlank())next+"Dikenali" else next
        return rows.filterNot{it!=entry.line&&topicOf(it)?.let(::key)==topicOf(line)?.let(::key)}.map{if(it==entry.line)line else it}.joinToString("\n")
    }
    fun forget(notes:String,entry:Entry):String=settle(rows(notes).filterNot{it==entry.line}).joinToString("\n")
    /** [entry] is right: the answers that disagree with it go. */
    fun keep(notes:String,entry:Entry):String {
        val others=rivals(entries(notes),entry).map{it.line}.toSet()
        return settle(rows(notes).filterNot{it in others}).joinToString("\n")
    }
    /** An answer with nothing left to disagree with is no longer disputed. */
    private fun settle(rows:List<String>):List<String> {
        val disputed=rows.mapNotNull(DreamingKnowledge::decode).filter{it.conflict}.groupingBy{it.kind to it.slot}.eachCount()
        return rows.map{line->DreamingKnowledge.decode(line)?.takeIf{it.conflict&&disputed[it.kind to it.slot]==1}?.copy(conflict=false)?.row()?:line}
    }
}
