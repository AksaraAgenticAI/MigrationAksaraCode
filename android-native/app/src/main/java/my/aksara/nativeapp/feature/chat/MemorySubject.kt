package my.aksara.nativeapp.feature.chat

import java.util.Locale

/**
 * Whom a value in the owner's message is about. That a name and a value both stand in a message says nothing about
 * whether they belong together: in "Jenna kawan aku. Mira umur 25" the age is Mira's. A model proposes the pair, and it is
 * kept only when the words themselves carry it. Anything unclear is not kept: a fact that is missing can be told again, and
 * one about the wrong person is believed.
 */
internal object MemorySubject {
    private fun set(words:String)=words.split(' ').toSet()
    private val joins=set("dan and")
    private val breaks=set("tapi tetapi namun manakala sementara but while whereas")
    private val owner=set("aku saya ku i me my mine kami our we im")
    private val possessive=set("my our")
    private val has=set("ada punya mempunyai have got")
    private val pronouns=set("dia beliau she he her his him")
    private val not=set("bukan tak tidak bukanlah takkan bekas not never don doesn isn wasn didn ex")
    private val places=set("di kat ke dari dekat in at from near to")
    /** Informal Malay leaves "di" out: "duk Klang". */
    private val dwells=set("tinggal duduk duk menetap pindah lokasi")
    /** What a clause says about someone who was named just before it. */
    private val attributes=set("umur umurnya berumur berusia aged age tinggal duduk duk menetap pindah lives live living moved kerja bekerja works suka gemar minat likes loves lokasi")
    private val openings=set("si tu ni ini itu the a an oh eh btw by way ya yes ok okay so skrg jadi lepas pastu then also juga pun dah sudah sekarang now semalam tadi hari dulu baru memang nama namanya name named called bernama "+
        "ialah adalah is are was semua orang kat di ingat remember bahawa that tolong please rupanya sebenarnya actually panggil call dua both diorang mereka they yang lagi masih still selalu dengan with untuk for bila when sebab because")
    private val naming=set("nama namanya name named called bernama")
    /** A word that opens a sentence and names nothing itself: "eh", "sekarang", "lepas". */
    fun isOpening(word:String)=word.lowercase(Locale.ROOT).let{it in openings&&it !in naming}
    private data class Word(val text:String,val clause:Int,val capital:Boolean){val low=text.lowercase(Locale.ROOT)}

    private class Reading(q:String,name:String) {
        val names=MemoryGrounding.words(name)
        val words:List<Word>
        init{
            val out=ArrayList<Word>();var clause=0;val current=StringBuilder()
            fun end(){if(current.isNotEmpty()){
                val text=current.toString();current.setLength(0);val low=text.lowercase(Locale.ROOT)
                val head=out.filter{it.clause==clause}
                // "Jenna dan Mira" is one subject; elsewhere the word begins another statement.
                val joint=low in joins&&head.isNotEmpty()&&head.all{it.low in joins||it.low in names||capitalName(it)}
                if(low in breaks||low in joins&&!joint)clause++ else out+=Word(text,clause,text.first().isUpperCase())
            }}
            for(ch in q){
                if(ch.isLetterOrDigit()||Character.getType(ch)==Character.NON_SPACING_MARK.toInt()||Character.getType(ch)==Character.COMBINING_SPACING_MARK.toInt())current.append(ch)
                else{end();if(ch in ".!?,;:\n()")clause++}
            }
            end();words=out
        }
        private fun capitalName(w:Word)=w.capital&&!common(w.low)
        fun common(low:String)=low in owner||low in pronouns||low in attributes||low in openings||low in not||low in has||low in joins||MemoryPeople.isRelationWord(low)
        fun range(clause:Int)=words.indices.filter{words[it].clause==clause}
        fun person(i:Int)=names.isNotEmpty()&&(words[i].low==names[0]||words[i].low in names&&i>0&&words[i-1].low in names&&words[i-1].clause==words[i].clause)
        /** Someone who is named and is not the person asked about. A place after "di" or "duk" is nobody. */
        fun other(i:Int):Boolean {
            if(!capitalName(words[i])||person(i))return false
            var at=i
            while(at>0&&words[at-1].clause==words[i].clause&&words[at-1].capital&&!common(words[at-1].low)&&!person(at-1))at--
            val before=words.getOrNull(at-1)?.takeIf{it.clause==words[i].clause}?:return true
            return before.low !in places&&before.low !in dwells&&!person(at-1)
        }
        /** Whether the relation at [i] is one to the owner: "kawan sekolah aku", "my sister", "aku ada kawan". */
        fun ofOwner(i:Int):Boolean {
            for(j in i+1..minOf(i+3,words.lastIndex)){
                if(words[j].clause!=words[i].clause||person(j)||other(j)||relation(j))break
                if(words[j].low in owner)return true
            }
            for(j in i-1 downTo maxOf(i-3,0)){
                if(words[j].clause!=words[i].clause||person(j)||other(j))break
                if(words[j].low in possessive)return true
                if(words[j].low in has)return j>0&&words[j-1].low in owner&&!possessed(j-1)
            }
            return false
        }
        private fun possessed(i:Int)=(i-1 downTo maxOf(i-3,0)).any{words[it].clause==words[i].clause&&MemoryPeople.isRelationWord(words[it].low)&&ofOwner(it)}
        /** The owner as the one who is spoken of, not as the one whose friend it is. */
        fun ownerItself(i:Int)=words[i].low in owner&&!possessed(i)&&
            !(words[i].low in possessive&&(i+1..minOf(i+3,words.lastIndex)).any{words[it].clause==words[i].clause&&MemoryPeople.isRelationWord(words[it].low)})&&
            words.getOrNull(i+1)?.low !in has
        fun relation(i:Int)=MemoryPeople.isRelationWord(words[i].low)

        /** Joining words may have been dropped between clauses, so a quotation is compared without them. */
        private val content by lazy{words.indices.filter{words[it].low !in joins}}
        private fun spoken(text:String)=MemoryGrounding.words(text).filterNot{it in breaks||it in joins}
        private fun at(from:Int,until:Int,span:List<String>)=if(span.isEmpty())emptyList() else (from..until-span.size).filter{s->span.indices.all{words[content[s+it]].low==span[it]}}
        /** Every place where [value] stands inside [evidence]. */
        fun places(evidence:String,value:String):List<IntRange> {
            val span=spoken(evidence);val wanted=spoken(value)
            return at(0,content.size,span).flatMap{at(it,it+span.size,wanted)}.distinct().map{content[it]..content[it+wanted.size-1]}
        }
        fun known(i:Int)=person(i)||common(words[i].low)

        /** The clause before one that names nobody: it has to be about the person and about no one else. */
        fun carries(clause:Int,silent:Boolean):Boolean {
            if(clause<0)return false
            val all=range(clause)
            if(all.isEmpty())return carries(clause-1,silent)
            if(all.any(::other)||all.any{relation(it)&&!ofOwner(it)}||silent&&all.any(::ownerItself))return false
            if(!known(all.first()))return false
            if(all.any(::person))return true
            return all.none(::relation)&&carries(clause-1,silent&&all.none{words[it].low in pronouns})
        }
    }

    private val spoken=Regex("""[\p{L}\p{N}\p{Mn}\p{Mc}]+""")
    private val clauseEnd=Regex("""[.!?,;:\n]+""")
    private val states=set("umur umurnya berumur berusia aged age kerja bekerja live lives living stay moved")
    private val hedges=set("sebenarnya actually sekarang skrg now je ja saja jer lagi still masih tau")
    private fun frame(low:String)=low in owner||low in dwells||low in states||low in places
    /**
     * The fact inside a value that a model quoted as a whole sentence: "aku still duk selangor sebenarnya" is "selangor".
     * Only words around the fact are left out, never one inside it. Null when no single fact is left, so a sentence is
     * never stored as the place where the owner lives. A value that is not a sentence about the owner stays as it is.
     */
    fun bare(value:String):String? {
        fun words(text:String)=spoken.findAll(text).toList()
        fun sentence(text:String)=words(text).map{it.value.lowercase(Locale.ROOT)}.let{all->all.any{it in owner}||all.firstOrNull() in dwells}
        if(!sentence(value))return value
        val clause=value.split(clauseEnd).filter(::sentence).singleOrNull()?:return null
        val left=words(clause).dropWhile{val low=it.value.lowercase(Locale.ROOT);frame(low)||low in openings}
            .dropLastWhile{val low=it.value.lowercase(Locale.ROOT);frame(low)||low in hedges}
        if(left.isEmpty()||left.any{val low=it.value.lowercase(Locale.ROOT);low in owner||low in dwells||low in not||low in breaks})return null
        return clause.substring(left.first().range.first,left.last().range.last+1)
    }

    /** Whether [value], as it stands in [evidence], is said of [name]. */
    fun isOf(name:String,q:String,evidence:String,value:String,relation:Boolean):Boolean {
        val r=Reading(q,name)
        return r.places(evidence,value).any{value->
            val clause=r.words[value.first].clause;val all=r.range(clause)
            val rest=all.filterNot{it in value};val before=rest.filter{it<value.first}
            val head=all.takeWhile{r.person(it)||r.other(it)||r.words[it].low in joins}
            val joint=head.any{r.words[it].low in joins}&&head.any(r::person)
            if(rest.any{r.other(it)&&!(joint&&it in head)}||before.any{r.words[it].low in not})return@any false
            if(before.isNotEmpty()&&!r.known(all.first())&&!joint)return@any false
            // Somebody's sister is somebody else.
            if((if(relation)all else rest).any{r.relation(it)&&!r.ofOwner(it)})return@any false
            if(relation&&value.none(r::relation))return@any false
            if(before.any(r::ownerItself))return@any false
            if(rest.any(r::person))return@any true
            if(before.any(r::relation))return@any false
            r.carries(clause-1,before.none{r.words[it].low in pronouns})
        }
    }

    /** Whether [value] can be the owner's own. False when it is said of someone else. [self] is the owner's known name.
     * Without [evidence] nothing says which place is meant, so every place in the message has to be the owner's. */
    fun isOwners(q:String,evidence:String,value:String,self:String=""):Boolean {
        val r=Reading(q,self)
        val at=r.places(evidence.ifBlank{q},value)
        val own={value:IntRange->
            generateSequence(r.words[value.first].clause){it-1}.takeWhile{it>=0}.firstNotNullOfOrNull{clause->
                val rest=r.range(clause).filterNot{it in value}
                val opens=rest.firstOrNull()
                when{
                    rest.any(r::ownerItself)||rest.any(r::person)->true
                    rest.any(r::other)||rest.any(r::relation)||rest.any{r.words[it].low in pronouns}->false
                    // A name in small letters: "mira umur 25".
                    opens!=null&&!r.known(opens)&&r.words.getOrNull(opens+1)?.let{it.clause==clause&&it.low in attributes}==true->false
                    else->null
                }
            }?:true
        }
        return at.isNotEmpty()&&if(evidence.isBlank())at.all(own) else at.any(own)
    }
}
