package my.aksara.nativeapp.feature.chat

import java.util.Locale
import my.aksara.nativeapp.core.mcp.McpConnectorCatalog
import org.json.JSONObject

/** What the owner ruled out in their own words, read with its object: "guna GitHub, jangan guna Notion" is about Notion.
 * This only narrows what the model may propose. Which connector or change fits a request is the model's choice, and every
 * change is still approved by hand with its exact arguments. */
internal object McpRequestLimits {
    /** Connectors not to be used in this request; [all] when the refusal names none. */
    data class Connectors(val all:Boolean=false,val ids:Set<String> = emptySet()){
        fun refuses(id:String)=all||id in ids
    }
    /** Changes not to be made: all of them, merging, deleting, or those to one named branch or file. */
    data class Changes(val all:Boolean=false,val merge:Boolean=false,val delete:Boolean=false,val targets:Set<String> = emptySet()){
        val none get()=!all&&!merge&&!delete
        fun allows(args:JSONObject):Boolean {
            if(targets.isEmpty())return true
            val files=args.optJSONArray("files")
            val touched=listOf(args.optString("branch").lowercase(Locale.ROOT).removePrefix("refs/heads/"),args.optString("path").lowercase(Locale.ROOT))+
                (0 until (files?.length()?:0)).map{files?.optJSONObject(it)?.optString("path").orEmpty().lowercase(Locale.ROOT)}
            return touched.none{it.isNotEmpty()&&targets.any{t->it==t||it.endsWith("/$t")||it.startsWith(t.trimEnd('/')+"/")}}
        }
    }

    private fun words(text:String)=text.split(' ').toSet()
    private val names=McpConnectorCatalog.entries.associate{it.name.lowercase(Locale.ROOT) to it.id}
    private val quoted=Regex("""["“«]([^"”»]{0,400})["”»]|`([^`]{0,400})`""")
    private val token=Regex("""[^\s,;!?:()]+|[,;!?:()\n]""")
    private val stops=words(", ; ! ? : ( ) . \n")
    private val joins=words("dan atau or and mahupun serta")
    private val turns=words("tapi tetapi but sebaliknya instead untuk to for lepas kemudian then lalu sebelum before")
    private val fillers=words("kau awak tolong please any making lagi sesekali pernah pun ever")
    private val uses=words("guna gunakan pakai use using call calling panggil akses access accessing cari search searching read reading baca semak check checking "+
        "sentuh touch touching connect sambung hantar send sending")
    private val links=words("di dalam dari daripada kat dekat ke to from in on via melalui my the any data apa-apa anything kandungan content akaun account server yang")
    private val connectorWords=words("connector connectors penyambung mcp")
    private val toolWords=words("tool tools")
    private val others=words("lain other others selain besides except")
    private val merges=words("merge merging gabung gabungkan")
    private val deletes=words("delete deleting padam padamkan buang remove removing hapus")
    private val changes=words("ubah edit editing change changing changes modify modifying write writing tulis push pushing create creating cipta update updating kemas perubahan")
    private val makes=words("buat make open buka")
    private val made=words("perubahan change changes commit commits pr branch cawangan pull apa-apa anything")
    private val places=words("di dalam ke to on in into fail file branch cawangan the any kini")
    private val branches=words("main master production release")
    private val file=Regex("""[^\s]*(?:/[^\s]*|\.[a-z0-9]{1,8})""")
    private val reads=words("semak cek check inspect audit baca read senaraikan list cari search find review status tunjuk tunjukkan show ringkaskan summarize summarise "+
        "terangkan explain bandingkan compare lihat tengok view apa apakah siapa berapa bila mana kenapa mengapa bagaimana macam what who when where why how which is are adakah")
    private val asks=words("tolong please aku nak kau cuba boleh can could you just")

    /** A quotation is what someone wrote, not an order; one quoted name or file still counts. */
    private fun read(text:String):List<String> = token.findAll(quoted.replace(text.replace('’','\'')){m->
            m.groupValues.drop(1).firstOrNull{it.isNotBlank()}?.trim()?.takeIf{' ' !in it&&'\n' !in it}?.let{" $it "}?:" "
        }.replace("\n"," \n ")).flatMap{m->
            val word=m.value.lowercase(Locale.ROOT)
            if(word.length>1&&word.endsWith('.'))sequenceOf(word.trimEnd('.'),".")
            else word.split('/').takeIf{it.size>1&&it.all(names::containsKey)}?.flatMap{listOf(it,"atau")}?.dropLast(1)?.asSequence()?:sequenceOf(word)
        }.filter{it.isNotEmpty()}.toList()

    /** How many words from [at] say "do not"; 0 when none do. */
    private fun negation(t:List<String>,at:Int):Int = when {
        t[at] in setOf("jangan","janganlah","jgn","never","without","tanpa","don't","dont","taknak")->1
        t[at] in setOf("tak","tidak")&&t.getOrNull(at+1) in setOf("nak","mahu","payah","perlu")->2
        t[at]=="do"&&t.getOrNull(at+1)=="not"->2
        else->0
    }
    private fun ends(word:String?)=word==null||word in stops||word in turns

    fun connectors(question:String):Connectors {
        val t=read(question);val ids=mutableSetOf<String>();val named=mutableSetOf<String>()
        var all=false;var rest=false;var i=0
        while(i<t.size){
            val no=negation(t,i)
            if(no==0){names[t[i]]?.let(named::add);i++;continue}
            val before=t.subList(0,i).lastOrNull{it !in setOf("tu","itu","pula","pun")}
            i+=no
            while(t.getOrNull(i) in fillers)i++
            val used=t.getOrNull(i) in uses
            if(used)i++
            if(ends(t.getOrNull(i))){
                // "Notion jangan guna" names it first; "jangan guna" alone rules out every connector.
                val name=names[before]
                if(name!=null){ids+=name;named-=name}else if(used)all=true
                continue
            }
            var other=false;var group=false;var found=false
            while(i<t.size){
                val word=t[i];val next=t.getOrNull(i+1)
                when {
                    word in names->{if(other)named+=names.getValue(word) else ids+=names.getValue(word);found=true}
                    word in others->other=true
                    word in connectorWords->group=true
                    word in toolWords&&(ends(next)||next in others||next in joins||next in names)->group=true
                    word in links->Unit
                    // A list goes on only with another connector: "jangan guna Notion, GitHub boleh" is about Notion.
                    found&&word==","&&next in names&&(t.getOrNull(i+2).let{ends(it)||it in joins})->Unit
                    found&&word in joins&&next in names->Unit
                    else->break
                }
                i++
            }
            if(group&&other)rest=true else if(group&&!found)all=true
        }
        if(rest){if(named.isEmpty())all=true else ids+=names.values.filter{it !in named}}
        return Connectors(all,ids)
    }

    fun changes(question:String,repository:String=""):Changes {
        val t=read(question);var all=false;var merge=false;var delete=false;val targets=mutableSetOf<String>();var i=0
        while(i<t.size){
            val no=negation(t,i)
            if(no==0){i++;continue}
            i+=no
            while(t.getOrNull(i) in fillers)i++
            // "jangan ubah, padam atau merge" rules out each of them.
            while(i<t.size){
                val word=t[i]
                when {
                    word in merges->{merge=true;i++}
                    word in makes->{i++;while(t.getOrNull(i) in links)i++;if(t.getOrNull(i) in made||t.getOrNull(i-1) in made)all=true}
                    word in deletes||word in changes->{
                        i++
                        while(t.getOrNull(i) in places)i++
                        var one=false
                        while(t.getOrNull(i)?.let{it in branches||it!=repository.lowercase(Locale.ROOT)&&file.matches(it)}==true){
                            targets+=t[i];one=true;i++
                            if((t.getOrNull(i)==","||t.getOrNull(i) in joins)&&t.getOrNull(i+1)?.let{it in branches||file.matches(it)}==true)i++
                        }
                        if(!one)if(word in deletes)delete=true else all=true
                    }
                    else->break
                }
                if((t.getOrNull(i)==","||t.getOrNull(i) in joins)&&t.getOrNull(i+1).let{it in merges||it in deletes||it in changes})i++ else break
            }
        }
        return Changes(all,merge,delete,targets)
    }

    private fun parts(question:String):List<List<String>> {
        val out=mutableListOf(mutableListOf<String>())
        for(word in read(question))if(word in stops||word in joins||word in setOf("lepas","kemudian","then","lalu"))out+=mutableListOf<String>() else out.last()+=word
        return out.map{part->part.dropWhile{it in asks}}.filter{it.isNotEmpty()}
    }
    /** Every part asks to look at something. Any other request may lead to a change, whatever verb it uses. */
    fun readOnly(question:String):Boolean=parts(question).let{all->all.isNotEmpty()&&all.all{it.first() in reads||negation(it,0)>0}}
    fun opensWithRead(question:String):Boolean=parts(question).firstOrNull()?.first() in reads
}
