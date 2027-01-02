package my.aksara.nativeapp.feature.graph

import kotlin.math.sqrt
import my.aksara.nativeapp.core.storage.Message
import my.aksara.nativeapp.feature.chat.*

/** What is remembered: each note once, joined to its chat and its topic. */
internal object MemoryGraph {
    const val TOPIC="topic:"
    const val CHAT="chat:"
    fun kind(entry:MemoryBook.Entry)=when{
        entry.idea->GraphKind.IDEA
        entry.group==MemoryBook.Group.PEOPLE->GraphKind.PERSON
        entry.group==MemoryBook.Group.PROJECTS->GraphKind.PROJECT
        entry.dream!=null->GraphKind.KNOWLEDGE
        else->GraphKind.FACT
    }
    /** A few words of a note, for its name in the graph. The sheet shows all of it. */
    fun label(entry:MemoryBook.Entry):String {
        val dream=entry.dream
        val said=if(dream!=null&&!entry.idea&&entry.topic.length in 3..40)entry.topic.substringAfterLast(" / ").replaceFirstChar{it.uppercase()} else entry.text.lineSequence().first()
        if(said.length<=LABEL)return said
        return said.take(LABEL).substringBeforeLast(' ').trimEnd(',','.',':',';')+"…"
    }
    /** [chats] are all conversations with their titles; [sources] says which message an owner fact came from. */
    fun build(entries:List<MemoryBook.Entry>,topics:Map<String,String>,sources:Map<String,String>,chats:List<Pair<ArchivedConversation,String>>,
              close:List<Triple<String,String,Float>>,english:Boolean):Graph {
        val home=HashMap<String,Pair<ArchivedConversation,String>>()
        chats.forEach{chat->chat.first.messages.forEach{home[it.id]=chat}}
        val graph=GraphBuilder()
        // One subject can be in two notes only when a person wrote both; the later one is the one that counts.
        val notes=entries.associateBy{MemoryBook.subjectRef(it)}
        notes.forEach{(ref,entry)->
            graph.node(GraphNode(ref,label(entry),kind(entry),if(kind(entry) in setOf(GraphKind.PERSON,GraphKind.PROJECT))6f else 3.6f,entry.at,disputed=entry.dream?.conflict==true))
        }
        notes.forEach{(ref,entry)->
            topics[ref]?.let(MemoryMeaning::subject)?.let{subject->
                graph.node(GraphNode(TOPIC+subject.id,if(english)subject.english else subject.malay,GraphKind.TOPIC,9f));graph.link(TOPIC+subject.id,ref)}
            val message=entry.dream?.source?:sources[NativeMemoryIntegrity.topicKey(entry.topic)]
            message?.let(home::get)?.let{(chat,title)->
                graph.node(GraphNode(CHAT+chat.startId,title,GraphKind.CHAT,3.6f,chat.messages.first().at));graph.link(CHAT+chat.startId,ref)}
            MemoryBook.rivals(entries,entry).forEach{graph.link(ref,MemoryBook.subjectRef(it),near=true)}
        }
        close.forEach{(from,to,score)->graph.link(from,to,near=true,score=score.coerceAtMost(.999f))}
        return graph.build{node,links->when(node.kind){
            GraphKind.TOPIC->node.copy(size=(8f+sqrt(links.toFloat())*1.2f).coerceAtMost(18f),count=links)
            GraphKind.CHAT->node.copy(size=(3f+sqrt(links.toFloat())*.6f).coerceAtMost(7f))
            else->node
        }}
    }
    private const val LABEL=34
}

/** The works inside Aksara, from the same inventory as the Journal. */
internal object SourceGraph {
    const val AKSARA="Aksara"
    const val LIST="list:"
    /** What a work of the Journal is part of, where that is one of the apps or models and not Aksara itself. Each is stated
     * in the description of the work. */
    private val inside=mapOf("FFmpeg decoder for Media3, Jellyfin" to "Mochy","Kuromoji with the IPADIC dictionary" to "Mochy","firestack" to "Warden",
        "DB-IP Lite and Natural Earth" to "Warden","Tiny Malaysian STT Transducer" to "sherpa-onnx","Bergamot translation models" to "DuckDuckGo TranslateKit",
        "OpenCode" to "Cortex","uv" to "Cortex","pnpm" to "Cortex","python-pptx" to "Cortex","GitHub CLI" to "Cortex","Pebble" to "Cortex")
    private val lists=mapOf(OpenSourceList.LIBRARIES to listOf(AKSARA),OpenSourceList.MODULES to listOf("Editor","Warden"),
        OpenSourceList.UBUNTU to listOf("Cortex"),OpenSourceList.WORKSTATION to listOf("Cortex"))
    fun kind(group:String)=when(group){"apps"->GraphKind.APP;"models"->GraphKind.MODEL;"engines"->GraphKind.ENGINE;"design"->GraphKind.DESIGN;else->GraphKind.TOOL}
    private fun short(name:String)=name.substringBefore(" with ").substringBefore(" for Media3").substringBefore(", ").substringBefore(" and ").removePrefix("DuckDuckGo ")

    fun build(inventory:OpenSourceInventory,parts:List<OpenSourceEntry>,english:Boolean):Graph {
        val graph=GraphBuilder()
        graph.node(GraphNode(AKSARA,AKSARA,GraphKind.SELF,17f,licence="AGPL-3.0-only"))
        val works=inventory.components.map{it.name}.toSet()
        inventory.components.forEach{work->
            val size=if(work.name=="Cortex")11f else if(work.group=="apps")10f else if(work.group=="models")6.5f else 5.5f
            graph.node(GraphNode(work.name,short(work.name),kind(work.group),size,licence=work.license))
        }
        inventory.components.forEach{work->graph.link(inside[work.name]?.takeIf{it in works}?:AKSARA,work.name)}
        parts.filter{it.inside in works}.forEach{part->
            val id=if(part.name in works)part.name+" · "+part.inside else part.name
            graph.node(GraphNode(id,part.name,GraphKind.PART,3.2f,licence=part.license));graph.link(part.inside,id)}
        lists.forEach{(list,owners)->
            val count=inventory.counts[list]?:0
            if(count>0&&owners.any{it==AKSARA||it in works}){
                graph.node(GraphNode(LIST+list.name,if(english)list.en else list.ms,GraphKind.MANY,(6f+sqrt(count.toFloat())*.36f),count=count))
                owners.forEach{graph.link(it,LIST+list.name)}
            }
        }
        return graph.build()
    }
}

/** Licences by family, as they decide what may be done with a work. */
internal enum class LicenceFamily(val label:String){GPL("GPL"),MIT("MIT"),APACHE("Apache"),MPL("MPL"),OTHER("");
    companion object{fun of(licence:String)=when{"GPL" in licence->GPL;"MPL" in licence->MPL;"MIT" in licence->MIT;"Apache" in licence->APACHE;else->OTHER}}}

/** How the parts of Aksara work together. A direct link is one part using another; a shared one is an engine that several use. */
internal object ExploreGraph {
    internal data class Part(val id:String,val kind:GraphKind,val en:String,val ms:String,val module:String="",val route:String="")
    val parts=listOf(
        Part("Aksara",GraphKind.SELF,"Everything in one app.","Semuanya dalam satu aplikasi."),
        Part("Chat",GraphKind.FEATURE,"Ask, attach and act in your own words.","Tanya, lampir dan lakukan dengan ayat sendiri.",route="chat"),
        Part("Voice Chat",GraphKind.FEATURE,"Talk with Aksara. Stop ends the conversation.","Berbual dengan Aksara. Stop menamatkan perbualan.",route="voice"),
        Part("Memory",GraphKind.FEATURE,"What Aksara remembers, on this phone.","Apa yang Aksara ingat, dalam telefon ini.",route="settings:core-memory"),
        Part("Live Translation",GraphKind.FEATURE,"Translates what is said.","Menterjemah apa yang disebut."),
        Part("Journal",GraphKind.FEATURE,"The open source works inside Aksara.","Karya sumber terbuka dalam Aksara."),
        Part("Cortex",GraphKind.CORTEX,"Ubuntu in the app, for real work.","Ubuntu dalam aplikasi, untuk kerja sebenar.",route="cortex"),
        Part("Mochy",GraphKind.APP,"Music, lyrics and downloads.","Muzik, lirik dan muat turun.","music"),
        Part("Stream",GraphKind.APP,"Videos and channels.","Video dan saluran.","streaming"),
        Part("Editor",GraphKind.APP,"Edits video on several tracks.","Menyunting video pada beberapa trek.","editor"),
        Part("Studio",GraphKind.APP,"Makes images and video from a prompt.","Menghasilkan imej dan video daripada prompt.","studio"),
        Part("Today",GraphKind.APP,"Weather, prayer times and the date.","Cuaca, waktu solat dan tarikh.","today"),
        Part("Crypto",GraphKind.APP,"Prices and headlines.","Harga dan tajuk berita.","crypto"),
        Part("Browser",GraphKind.APP,"The web, with ads blocked.","Web, dengan iklan disekat.","browser"),
        Part("Warden",GraphKind.APP,"Blocks network access per app.","Menyekat akses rangkaian setiap aplikasi.","firewall"),
        Part("Gutenberg",GraphKind.APP,"Classic books, read offline.","Buku klasik, dibaca tanpa rangkaian.","gutenberg"),
        Part("Philosophy",GraphKind.APP,"Words of Wisdom with their sources.","Kata hikmah dengan sumbernya.","philosophy"),
        Part("Typewriter",GraphKind.APP,"A quiet page to write on.","Halaman tenang untuk menulis.","writing"),
        Part("Literature",GraphKind.APP,"Puisi Gaya Bebas.","Puisi Gaya Bebas.","literature"),
        Part("Ordinary Puzzles",GraphKind.APP,"A number logic game.","Permainan logik nombor.","puzzles"),
        Part("Askesis",GraphKind.ENGINE,"Answers short chats without internet.","Menjawab chat ringkas tanpa internet."),
        Part("E5-Small",GraphKind.ENGINE,"Finds Memory by meaning, on this phone.","Mencari Memory ikut maksud, dalam telefon ini."),
        Part("Sara",GraphKind.ENGINE,"The character of the voice.","Watak bagi suara."),
        Part("sherpa-onnx",GraphKind.ENGINE,"Runs speech recognition on this phone.","Menjalankan pengecaman suara dalam telefon ini."),
        Part("TranslateKit",GraphKind.ENGINE,"Runs the translation models.","Menjalankan model terjemahan."),
        Part("llama.cpp",GraphKind.ENGINE,"Runs Askesis on this phone.","Menjalankan Askesis dalam telefon ini."),
        Part("whisper.cpp",GraphKind.ENGINE,"Writes captions in Editor.","Menulis kapsyen dalam Editor."),
        Part("Kuromoji",GraphKind.ENGINE,"Reads Japanese lyrics in Mochy.","Membaca lirik Jepun dalam Mochy."),
        Part("firestack",GraphKind.ENGINE,"Filters network traffic in Warden.","Menapis trafik rangkaian dalam Warden."),
        Part("DB-IP Lite",GraphKind.ENGINE,"Places IP addresses on a map in Warden.","Meletakkan alamat IP pada peta dalam Warden."),
        Part("OpenCode",GraphKind.ENGINE,"The coding agent in Code.","Ejen pengaturcaraan dalam Code."),
        Part("Ubuntu",GraphKind.ENGINE,"The Linux workstation.","Stesen kerja Linux."),
        Part("GitHub CLI",GraphKind.ENGINE,"GitHub from the command line.","GitHub melalui baris arahan."),
        Part("SSH",GraphKind.ENGINE,"Workspaces on other computers.","Ruang kerja pada komputer lain."),
        Part("Cortex Doctor",GraphKind.ENGINE,"Checks the workstation.","Menyemak stesen kerja."),
        Part("ILMU",GraphKind.SHARED,"The main provider, by YTL AI Labs.","Provider utama, oleh YTL AI Labs."),
        Part("Silero VAD",GraphKind.SHARED,"Hears when someone starts and stops speaking.","Mengesan bila seseorang mula dan berhenti bercakap."),
        Part("FFmpeg",GraphKind.SHARED,"Reads and writes media.","Membaca dan menulis media."),
    )
    private data class Use(val from:String,val to:String,val en:String,val ms:String)
    private val direct=listOf(
        Use("Chat","Memory","what it knows","apa yang ia tahu"),Use("Chat","Mochy","plays a song","mainkan lagu"),Use("Chat","Askesis","answers offline","jawab tanpa internet"),
        Use("Chat","Stream","opens a search","buka carian"),Use("Chat","Browser","opens a page","buka halaman"),Use("Chat","Studio","makes an image","hasilkan imej"),
        Use("Chat","Typewriter","starts a draft","mulakan draf"),Use("Chat","Literature","reads a poem","baca puisi"),Use("Chat","Gutenberg","finds a book","cari buku"),
        Use("Chat","Philosophy","finds a quotation","cari kata hikmah"),Use("Chat","Today","asks the weather","tanya cuaca"),Use("Chat","Crypto","asks a price","tanya harga"),
        Use("Voice Chat","Memory","what it knows","apa yang ia tahu"),Use("Voice Chat","Mochy","plays a song","mainkan lagu"),
        Use("Voice Chat","Sara","lips and face","bibir dan wajah"),Use("Voice Chat","sherpa-onnx","offline speech","suara tanpa internet"),
        Use("Memory","E5-Small","finds by meaning","cari ikut maksud"),Use("Studio","Editor","opens the result","buka hasilnya"),
        Use("Crypto","Browser","opens a headline","buka tajuk berita"),Use("Journal","Browser","opens the source","buka sumbernya"),
        Use("Live Translation","TranslateKit","offline translation","terjemahan tanpa internet"),Use("Askesis","llama.cpp","runs the model","jalankan model"),
        Use("Editor","whisper.cpp","captions","kapsyen"),Use("Mochy","Kuromoji","Japanese lyrics","lirik Jepun"),
        Use("Warden","firestack","filters traffic","tapis trafik"),Use("Warden","DB-IP Lite","places on a map","tempat pada peta"),
        Use("Cortex","OpenCode","writes code","tulis kod"),Use("Cortex","Ubuntu","runs in","berjalan dalam"),
        Use("Cortex","GitHub CLI","GitHub","GitHub"),Use("Cortex","SSH","other computers","komputer lain"),Use("Cortex","Cortex Doctor","checks itself","semak diri"))
    private val shared=listOf(
        Use("ILMU","Chat","answers","menjawab"),Use("ILMU","Voice Chat","listens and speaks","mendengar dan bercakap"),
        Use("ILMU","Gutenberg","reads aloud","membaca kuat"),Use("ILMU","Live Translation","listens and speaks","mendengar dan bercakap"),
        Use("Silero VAD","Voice Chat","hears you start","dengar bila kau mula"),Use("Silero VAD","Editor","finds speech","cari pertuturan"),
        Use("FFmpeg","Editor","video and sound","video dan bunyi"),Use("FFmpeg","Mochy","audio formats","format audio"))
    val uses get()=direct.size+shared.size
    fun part(id:String)=parts.firstOrNull{it.id==id}
    fun build():Graph {
        val graph=GraphBuilder()
        parts.forEach{part->graph.node(GraphNode(part.id,part.id,part.kind,when(part.kind){
            GraphKind.SELF->17f;GraphKind.CORTEX->13f;GraphKind.FEATURE->9f;GraphKind.APP->8f;GraphKind.SHARED->8f;else->5.5f}))}
        parts.filter{it.kind==GraphKind.FEATURE||it.kind==GraphKind.APP||it.kind==GraphKind.CORTEX}.forEach{graph.link("Aksara",it.id)}
        direct.forEach{graph.link(it.from,it.to,sayEn=it.en,sayMs=it.ms)}
        shared.forEach{graph.link(it.from,it.to,near=true,sayEn=it.en,sayMs=it.ms)}
        return graph.build()
    }
}
