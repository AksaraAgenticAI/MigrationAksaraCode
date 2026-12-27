package my.aksara.nativeapp.feature.chat

import java.util.Locale
import my.aksara.nativeapp.core.mcp.McpConnectorCatalog
import org.json.JSONArray
import org.json.JSONObject

/** What the owner ruled out in their own words, read with its object: "guna GitHub, jangan guna Notion" is about Notion.
 * Where a refusal is unclear it counts: whatever connector, branch or file it mentions stays out of the request.
 * This only narrows what the model may propose. Which connector or change fits a request is the model's choice, and every
 * change is still approved by hand with its exact arguments. */
internal object McpRequestLimits {
    /** Connectors not to be used in this request; [all] when the refusal names none. */
    data class Connectors(val all:Boolean=false,val ids:Set<String> = emptySet()){
        fun refuses(id:String)=all||id in ids
    }
    /** Changes not to be made: all of them, merging, deleting, or those to one named branch or file. */
    data class Changes(val all:Boolean=false,val merge:Boolean=false,val delete:Boolean=false,val targets:Set<String> = emptySet()){
        /** Nothing was ruled out: only then may an operation run whose effect is not known here. */
        val none get()=!all&&!merge&&!delete&&targets.isEmpty()
        /** A merge names no files, so whether it leaves a protected one alone cannot be checked here. */
        val protects get()=targets.isNotEmpty()
        fun allows(args:JSONObject):Boolean {
            fun touches(value:Any?,key:String):Boolean = when(value){
                is JSONObject->value.keys().asSequence().any{touches(value.opt(it),it)}
                is JSONArray->(0 until value.length()).any{touches(value.opt(it),key)}
                // Free text may mention a file, and the base of a pull request is not changed by opening one.
                is String->key !in prose&&value.trim().lowercase(Locale.ROOT).removePrefix("refs/heads/").removePrefix("./").let{v->
                    targets.any{t->v==t||v.endsWith("/$t")||v.startsWith(t.trimEnd('/')+"/")}}
                else->false
            }
            return targets.isEmpty()||!touches(args,"")
        }
    }

    private val prose=setOf("content","message","title","body","description","commit_title","commit_message","base")
    private fun words(text:String)=text.split(' ').toSet()
    private val names=McpConnectorCatalog.entries.associate{it.name.lowercase(Locale.ROOT) to it.id}
    private val quoted=Regex("""["“«]([^"”»]{0,400})["”»]|`([^`]{0,400})`""")
    private val token=Regex("""[^\s,;!?:()]+|[,;!?:()\n]""")
    private val stops=words(", ; ! ? : ( ) . \n")
    private val joins=words("dan atau or and mahupun serta")
    private val turns=words("tapi tetapi but sebaliknya instead untuk to for lepas kemudian then lalu sebelum before when bila semasa while")
    private val fillers=words("kau awak tolong please any making lagi sesekali pernah pun ever langsung terus directly just even")
    private val uses=words("guna gunakan pakai use using call calling panggil akses access accessing cari search searching read reading baca semak check checking "+
        "sentuh touch touching connect sambung hantar send sending")
    private val harmless=words("lupa lupakan risau bimbang mind forget worry")
    private val connectorWords=words("connector connectors penyambung mcp")
    private val toolWords=words("tool tools")
    private val others=words("lain other others selain besides except")
    private val merges=words("merge merging gabung gabungkan")
    private val deletes=words("delete deleting padam padamkan buang remove removing hapus")
    private val changes=words("ubah edit editing change changing changes modify modifying write writing tulis push pushing create creating cipta update updating kemas perubahan")
    private val touches=words("sentuh touch touching usik kacau tukar ganti alter altering replace rename")
    private val deniable=merges+deletes+changes+touches
    private val makes=words("buat make making open buka")
    private val made=words("perubahan change changes commit commits pr branch cawangan pull apa-apa anything")
    private val places=words("di dalam ke to on in into fail file branch cawangan the any kini")
    private val reading=words("sahaja saja je only")
    private val branches=words("main master production release")
    private val file=Regex("""[^\s]*(?:/[^\s]*|\.[a-z0-9]{1,8})""")
    private val reads=words("semak cek check inspect audit baca read senaraikan list cari search find review status tunjuk tunjukkan show ringkaskan summarize summarise "+
        "terangkan explain bandingkan compare lihat tengok view apa apakah siapa berapa bila mana kenapa mengapa bagaimana macam what who when where why how which is are adakah")
    private val asks=words("tolong please aku nak kau cuba boleh can could you just terus selepas tu itu pastu guna gunakan pakai use using github untuk to dalam di in on repo repository repositori projek project")
    /** Starts a change in a request that began by looking. Without one of these such a request stays read-only. */
    private val works=changes+deletes+merges+touches+makes+words("baiki fix betulkan perbaiki refactor kemaskan optimumkan optimize optimise migrate patch apply commit tambah add rerun restart jalankan implement upgrade revert balas reply tutup close")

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
            val verb=t.getOrNull(i)
            // "jangan ubah GitHub" is about changes, "jangan lupa semak GitHub" about nothing.
            if(verb in works&&verb !in touches||verb in harmless)continue
            val used=verb in uses||verb in touches
            if(used)i++
            while(t.getOrNull(i) in fillers)i++
            if(ends(t.getOrNull(i))){
                // "Notion jangan guna" names it first; "jangan guna" alone rules out every connector.
                val name=names[before]
                if(name!=null){ids+=name;named-=name}else if(used)all=true
                continue
            }
            var other=false;var group=false;var found=false
            while(i<t.size){
                val word=t[i];val next=t.getOrNull(i+1)
                // A list goes on only with another connector: "jangan guna Notion, GitHub boleh" is about Notion.
                if(word==","){if(!(found&&next in names&&t.getOrNull(i+2).let{ends(it)||it in joins}))break}
                else if(ends(word)||word in joins&&next in uses+works||negation(t,i)>0)break
                else if(word in names){if(other)named+=names.getValue(word) else ids+=names.getValue(word);found=true}
                else if(word in others)other=true
                else if(word in connectorWords||word in toolWords&&(ends(next)||next in others||next in joins||next in names))group=true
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
            // Whatever the verb, the branches and files of this part are out of bounds.
            var at=i
            while(at<t.size&&t[at] !in stops-","&&t[at] !in turns&&negation(t,at)==0&&!(t[at] in joins+","&&t.getOrNull(at+1).let{it in uses||it in works&&it !in changes+deletes+merges})){
                val word=t[at];if((word in branches||file.matches(word))&&word!=repository.lowercase(Locale.ROOT))targets+=word
                at++
            }
            // "jangan ubah, padam atau merge" rules out each of them.
            while(i<t.size){
                val word=t[i]
                when {
                    word in merges->{merge=true;i++}
                    word in makes->{i++;while(t.getOrNull(i) in places)i++;if(t.getOrNull(i) in made||t.getOrNull(i-1) in made)all=true}
                    word in deletes||word in changes||word in touches->{
                        i++
                        // "jangan tukar isi README.md" is about that file; "jangan ubah kod atau README.md" about more.
                        var to=i
                        while(to<t.size&&t[to] !in stops&&t[to] !in turns&&t[to] !in joins&&t[to] !in targets)to++
                        if(t.getOrNull(to) in targets)i=to
                        var one=false
                        while(t.getOrNull(i)?.let{it in branches||it!=repository.lowercase(Locale.ROOT)&&file.matches(it)}==true){
                            one=true;i++
                            if((t.getOrNull(i)==","||t.getOrNull(i) in joins)&&t.getOrNull(i+1)?.let{it in branches||file.matches(it)}==true)i++
                        }
                        if(!one)if(word in deletes)delete=true else all=true
                    }
                    else->break
                }
                // The next verb of the same refusal, also past an object: "jangan merge PR 5 dan padam fail".
                var to=i
                while(to<t.size&&t[to] !in stops&&t[to] !in turns&&t[to] !in joins)to++
                if((t.getOrNull(to)==","||t.getOrNull(to) in joins)&&t.getOrNull(to+1) in deniable)i=to+1 else break
            }
        }
        return Changes(all,merge,delete,targets)
    }

    private class Part(val words:List<String>,val denied:Boolean)
    private fun parts(question:String):List<Part> {
        val out=mutableListOf<Part>();var words=mutableListOf<String>();var by=""
        fun close(next:String){
            val part=words.dropWhile{it in asks||file.matches(it)};words=mutableListOf()
            if(part.isEmpty()){by=next;return}
            // A refusal goes on through its list: "jangan merge dan padam". Beside a request to look, "dan" always continues it.
            val goesOn=out.lastOrNull()?.denied==true&&(by==","&&part.first() in deniable||
                by in joins&&(part.first() in deniable||out.first().let{!it.denied&&it.words.first() in reads}))
            out+=Part(part,negation(part,0)>0||goesOn);by=next
        }
        for(word in read(question))if(word in stops||word in joins||word in setOf("lepas","kemudian","then","lalu"))close(word) else words+=word
        close("")
        return out
    }
    /** "read-only", "baca sahaja". Inside a change it may describe what is changed: "baiki bug read-only filesystem". */
    private fun marked(part:List<String>):Boolean {
        val said=part.dropLastWhile{it in asks||it in fillers||it in reading&&part.first() !in reads}
        return said.isNotEmpty()&&(said.any{it in setOf("read-only","readonly")}&&(said.first() !in works||said.last() in setOf("read-only","readonly"))||
            said.size>=2&&said.last()=="only"&&said[said.size-2] in reads||said.size==2&&said[0] in reads&&said[1] in reading)
    }
    /** The request says so, or it starts by looking and no later part starts a change. A request that starts with anything
     * else may lead to a change, whatever verb it uses. */
    fun readOnly(question:String):Boolean {
        val asked=parts(question).filterNot{it.denied}.map{it.words}
        return asked.any(::marked)||(asked.isEmpty()||asked.first().first() in reads)&&asked.none{it.first() in works}
    }
}
