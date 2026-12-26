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
    const val MAX_VALUE=300

    /** About Me. [always] fields reach the model in every chat that uses memory; the rest when a question is about them. */
    enum class Field(val topic:String,private val preferred:Boolean,val always:Boolean){
        NAME("Identiti",false,true),CALLED("Panggilan",true,true),LANGUAGE("Bahasa",true,true),STYLE("Gaya jawapan",true,true),
        WORK("Peranan",false,false),PROJECT("Projek utama",false,false),AGE("Umur",false,false),LOCATION("Lokasi",false,false),
        INTERESTS("Minat",true,false),OTHER("Tentang aku",false,false);
        val marker get()=if(preferred)PREFERENCE else FACT
    }
    enum class Group{FACTS,PROJECTS,KNOWLEDGE,DECISIONS,DISAGREE,SKILLS}

    /** [dream] is set only for what came from an AI answer; everything else is the owner's. */
    data class Entry(val line:String,val topic:String,val text:String,val group:Group,val at:Long=0,val changes:Int=0,
        val typed:Boolean=false,val dream:DreamingKnowledge.Entry?=null)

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
                    else->Group.KNOWLEDGE
                },dream.at,dream=dream)
            }
            if(line.startsWith(SKILL))return@mapNotNull line.removePrefix(SKILL).let{
                Entry(line,it.substringBefore(" => "),it.substringAfter(" => "),Group.SKILLS)}
            val topic=topicOf(line)?:return@mapNotNull Entry(line,"",line.removePrefix(FACT).removePrefix(PREFERENCE).removePrefix("Nota eksplisit: "),Group.FACTS,typed=true)
            val stamp=byTopic[key(topic)]
            Entry(line,topic,line.substringAfter(" => ").trim(),if(key(topic).startsWith("projek"))Group.PROJECTS else Group.FACTS,
                stamp?.at?:0,stamp?.previous?.size?:0,stamp!=null&&stamp.sourceMessageId.isBlank())
        }
    }
    fun of(entries:List<Entry>,group:Group)=if(group==Group.DISAGREE)entries.filter{it.dream?.conflict==true} else entries.filter{it.group==group}
    /** Other AI answers about the same thing that say something else. */
    fun rivals(entries:List<Entry>,entry:Entry)=entry.dream?.takeIf{it.conflict&&it.slot.isNotBlank()}?.let{own->
        entries.filter{it.line!=entry.line&&it.dream?.slot==own.slot&&it.dream.kind==own.kind}}.orEmpty()

    /** One line of plain text, or null when it may not be kept: a password, a private number, a link or an instruction. */
    fun clean(raw:String,line:(String)->String={FACT+"x => "+it}):String? {
        val text=raw.map{if(it.isISOControl())' ' else it}.joinToString("").replace("=>","→").replace('[','(').replace(']',')')
            .split(' ').filter{it.isNotBlank()}.joinToString(" ").take(MAX_VALUE).trim()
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
            val value=clean(raw){field.marker+field.topic+" => "+it}
            if(value==null){refused+=field;continue}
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
            entry.dream!=null->FACT+(entry.topic.ifBlank{value.split(' ').take(6).joinToString(" ")}).let{clean(it)?:"nota"}.take(80)+" => "+value
            " => " in entry.line->entry.line.substringBefore(" => ")+" => "+value
            else->entry.line.removeSuffix(entry.text)+value
        }
        val next=row(clean(raw,::row)?:return null)
        // The owner's word on a subject ends every AI answer's claim about it.
        val without=if(entry.dream==null)rows else rows.filterNot{line->line!=entry.line&&topicOf(line)!=null&&topicOf(line)?.let(::key)==topicOf(next)?.let(::key)}
        return settle(without.map{if(it==entry.line)next else it}).joinToString("\n")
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
