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
        fun counted(links:Int)=if(english)(if(links==1)"1 memory" else "$links memories") else "$links memori"
        val graph=GraphBuilder()
        // One subject can be in two notes only when a person wrote both; the later one is the one that counts.
        val notes=entries.associateBy{MemoryBook.subjectRef(it)}
        notes.forEach{(ref,entry)->
            graph.node(GraphNode(ref,label(entry),kind(entry),if(kind(entry) in setOf(GraphKind.PERSON,GraphKind.PROJECT))3f else 1.7f,entry.at,disputed=entry.dream?.conflict==true))
        }
        notes.forEach{(ref,entry)->
            topics[ref]?.let(MemoryMeaning::subject)?.let{subject->
                graph.node(GraphNode(TOPIC+subject.id,if(english)subject.english else subject.malay,GraphKind.TOPIC,3f));graph.link(TOPIC+subject.id,ref)}
            val message=entry.dream?.source?:sources[NativeMemoryIntegrity.topicKey(entry.topic)]
            message?.let(home::get)?.let{(chat,title)->
                graph.node(GraphNode(CHAT+chat.startId,title,GraphKind.CHAT,3f,chat.messages.first().at));graph.link(CHAT+chat.startId,ref)}
            MemoryBook.rivals(entries,entry).forEach{graph.link(ref,MemoryBook.subjectRef(it),near=true)}
        }
        close.forEach{(from,to,score)->graph.link(from,to,near=true,score=score.coerceAtMost(.999f))}
        // A link between notes is not one of what belongs to a topic or a chat, and neither of those links to the other.
        return graph.build{node,links->when(node.kind){
            GraphKind.TOPIC->node.copy(size=(3f+sqrt(links.toFloat())*.3f).coerceAtMost(5.5f),count=links,lines=listOf(counted(links)))
            GraphKind.CHAT->node.copy(size=(2.8f+sqrt(links.toFloat())*.25f).coerceAtMost(4.5f),count=links,lines=listOf(counted(links)))
            GraphKind.PROJECT,GraphKind.PERSON->node.copy(lines=listOf(if(node.kind==GraphKind.PROJECT)(if(english)"Project" else "Projek") else if(english)"Person" else "Orang"))
            else->node
        }}
    }
    private const val LABEL=34
}

/** The works inside Aksara, from the same inventory as the Journal, and who and what Aksara was made with. */
internal object SourceGraph {
    const val AKSARA="Aksara"
    const val OWNER="Shaiful Ridhwan"
    const val LIST="list:"
    const val DATA="data"
    /** People and tools are no licensed works: their cards say what they did and nothing about a licence. */
    const val MAKERS="makers"
    const val CRAFT="craft"
    private const val SARA="Victoria Rubin"
    private const val BISIK="Bisik"
    /** What a work is part of, where that is not Aksara itself. Each is stated in the description of the work. */
    private val inside=mapOf("FFmpeg decoder for Media3, Jellyfin" to "Mochy","Kuromoji with the IPADIC dictionary" to "Mochy","firestack" to "Warden","Tor for Android" to "Warden",
        "DB-IP Lite and Natural Earth" to "Warden","Tiny Malaysian STT Transducer" to "sherpa-onnx","Silero VAD" to "sherpa-onnx","Bergamot translation models" to "DuckDuckGo TranslateKit",
        "Hugging Face Tokenizers" to "E5-Small","SmolLM2-135M-Instruct" to "llama.cpp","Victoria Rubin" to OWNER,
        "OpenCode" to "Cortex","uv" to "Cortex","pnpm" to "Cortex","python-pptx" to "Cortex","GitHub CLI" to "Cortex","Pebble" to "Cortex")
    /** Parts of an app that are known well enough to stand in the whole web. */
    private val known=setOf("FFmpeg","whisper.cpp")
    private val lists=mapOf(OpenSourceList.LIBRARIES to AKSARA,OpenSourceList.MODULES to AKSARA,OpenSourceList.UBUNTU to "Cortex",OpenSourceList.WORKSTATION to "Cortex")
    private val listNames=mapOf(OpenSourceList.MODULES to "Go and Rust",OpenSourceList.UBUNTU to "Ubuntu",OpenSourceList.WORKSTATION to "Node.js")
    private class Maker(val name:String,val under:String,val kind:GraphKind,val en:List<String>,val ms:List<String>,val aboutEn:String,val aboutMs:String)
    private val makers=listOf(
        Maker(OWNER,AKSARA,GraphKind.PERSON,listOf("Creator of Aksara"),listOf("Pencipta Aksara"),"Made Aksara.","Membina Aksara."),
        Maker("Jenna",OWNER,GraphKind.PERSON,listOf("Design and direction"),listOf("Reka bentuk, arah tuju"),"Design and direction of Aksara.","Reka bentuk dan arah tuju Aksara."),
        Maker("李珍娜","Jenna",GraphKind.PERSON,emptyList(),emptyList(),"Jenna.","Jenna."),
        Maker("Claude",OWNER,GraphKind.TOOL,listOf("Built with","Anthropic"),listOf("Dibina dengan","Anthropic"),"Aksara was built with it. It is not part of the app, and Anthropic does not endorse Aksara.","Aksara dibina dengannya. Ia bukan sebahagian daripada aplikasi, dan Anthropic tidak mengesahkan Aksara."),
        Maker("Codex",OWNER,GraphKind.TOOL,listOf("Built with","OpenAI"),listOf("Dibina dengan","OpenAI"),"Aksara was built with it. It is not part of the app, and OpenAI does not endorse Aksara.","Aksara dibina dengannya. Ia bukan sebahagian daripada aplikasi, dan OpenAI tidak mengesahkan Aksara."),
        Maker("Bisik",OWNER,GraphKind.DESIGN,listOf("Aksara's own work","Drawn in Blender"),listOf("Karya Aksara sendiri","Dilukis dalam Blender"),"The mascot of Aksara.","Maskot Aksara."),
        Maker("Muse.ai","Bisik",GraphKind.TOOL,listOf("Idea for Bisik"),listOf("Idea untuk Bisik"),"The idea for Bisik came from it. It is not part of the app, and does not endorse Aksara.","Idea Bisik datang daripadanya. Ia bukan sebahagian daripada aplikasi, dan tidak mengesahkan Aksara."))
    /** What Aksara itself made of its two characters, seen in the web of each. Evidence: docs/SARA_ENGINE.md and docs/BISIK_BRANDING.md. */
    private class Craft(val of:String,val en:String,val ms:String,val shortEn:String,val shortMs:String,val sayEn:String,val sayMs:String)
    private val crafts=listOf(
        Craft(SARA,"Aksara's engine","Enjin Aksara","Kotlin, OpenGL ES 3","Kotlin, OpenGL ES 3","Reads the model and draws her. It contains no code of a VRM library.","Membaca model dan melukisnya. Tiada kod library VRM di dalamnya."),
        Craft(SARA,"Model","Model","VRM 0.x, pixiv Inc.","VRM 0.x, pixiv Inc.","Victoria Rubin, a VRoid sample model. Only her eyes and their light were worked on.","Victoria Rubin, model contoh VRoid. Hanya mata dan pantulan cahayanya dikemaskan."),
        Craft(SARA,"Toon shading","Lorekan toon","MToon, blush and tears","MToon, pipi merah dan air mata","Follows the public MToon specification, with blush, tears and full cheeks added.","Mengikut spesifikasi awam MToon, ditambah pipi merah, air mata dan pipi penuh."),
        Craft(SARA,"Expressions","Riak wajah","41 face shapes","41 bentuk wajah","Looks that follow one another and lean to one side, mixed from the shapes of the model.","Riak yang bersambung dan boleh senget sebelah, dicampur daripada bentuk model."),
        Craft(SARA,"Lip-sync","Gerak bibir","From the sound itself","Daripada bunyi sebenar","Vowels are read from the sound that is heard; lips close on b, m and p.","Vokal dibaca daripada bunyi yang didengar; bibir tertutup pada b, m dan p."),
        Craft(SARA,"Gaze","Pandangan","Eyes, head, then back","Mata, kepala, kemudian badan","The eyes go first, the head follows, then the back.","Mata bergerak dahulu, diikuti kepala, kemudian badan."),
        Craft(SARA,"Dance","Tarian","Beat read by Mochy","Rentak dibaca Mochy","Moves and phrases chosen by the kind of song and by verse or chorus.","Gerak dan rangkap dipilih ikut jenis lagu, serta rangkap atau korus."),
        Craft(SARA,"Steps","Langkah","Feet stay planted","Kaki tidak menggelongsor","Each foot has a place on the floor; knees, ankles and hips are solved for it.","Setiap kaki ada tempatnya di lantai; lutut, buku lali dan pinggul dikira untuknya."),
        Craft(SARA,"Hands","Tangan","Each finger on its own","Setiap jari tersendiri","Two-bone arms and independent fingers, kept out of her face and skirt.","Lengan dua tulang dan jari yang bergerak sendiri, tidak menembusi muka dan skirt."),
        Craft(SARA,"Hair and skirt","Rambut dan skirt","Spring physics","Fizik spring","Hair, ribbons and skirt swing with what she does.","Rambut, reben dan skirt berayun ikut pergerakannya."),
        Craft(SARA,"Movement","Pergerakan","Motion inertialization","Motion inertialization","Joints keep their speed when the goal changes, so nothing cuts.","Sendi mengekalkan kelajuan bila arah berubah, jadi tiada yang terputus."),
        Craft(SARA,"Camera","Kamera","Follows and goes round","Mengikut dan mengelilingi","Near while somebody speaks, whole in a chorus, and moving with her in a dance.","Dekat bila ada yang bercakap, penuh ketika korus, dan bergerak bersamanya dalam tarian."),
        Craft(SARA,"Light and wind","Cahaya dan angin","From the wallpaper","Daripada wallpaper","The wallpaper behind her lights her and moves her hair.","Wallpaper di belakangnya memberi cahaya dan menggerakkan rambutnya."),
        Craft(BISIK,"Rig","Rig","38 bones, Blender","38 tulang, Blender","Built by code from simple shapes. No downloaded model.","Dibina dengan kod daripada bentuk ringkas. Tiada model yang dimuat turun."),
        Craft(BISIK,"Ears","Telinga","Lie flat, swing late","Layu, berayun lewat","Three joints in each ear, which trail the head.","Tiga sendi pada setiap telinga, yang mengikut kepala."),
        Craft(BISIK,"Tail","Ekor","Six joints","Enam sendi","A tapered brush with a cream tip that swings past its place.","Ekor tirus berhujung krim yang berayun melepasi tempatnya."),
        Craft(BISIK,"Paws","Tapak tangan dan kaki","12 digits","12 jari","Each digit has its own hinge.","Setiap jari ada engselnya sendiri."),
        Craft(BISIK,"Eyes and mouth","Mata dan mulut","Look, blink, speak","Memandang, berkelip, bercakap","Each lid moves alone; the mouth speaks in syllables.","Setiap kelopak bergerak sendiri; mulut bercakap ikut suku kata."),
        Craft(BISIK,"Body","Badan","Gives way in a hop","Membal bila melompat","Springs carry his weight, and the body squashes and stretches.","Spring membawa beratnya, dan badan mengecut serta meregang."),
        Craft(BISIK,"Performances","Lakonan","One for every kind of work","Satu bagi setiap jenis kerja","Loops with their own entrances that follow what Aksara is really doing.","Gelung dengan permulaan sendiri yang mengikut kerja sebenar Aksara."),
        Craft(BISIK,"At rest","Ketika rehat","Seven things he does","Tujuh perkara dibuatnya","Little acts while nothing else happens.","Lakonan kecil ketika tiada apa berlaku."),
        Craft(BISIK,"Clips","Klip","32 pictures a second","32 gambar sesaat","Drawn once in Blender and played from the app.","Dilukis sekali dalam Blender dan dimainkan daripada aplikasi."),
        Craft(BISIK,"Identity","Identiti","Icon, splash, header","Ikon, splash, header","One Bisik everywhere, drawn from the same rig.","Satu Bisik di semua tempat, dilukis daripada rig yang sama."))
    /** Libraries that a person may look for by name. They are also in the list that the build writes. */
    internal class Library(val name:String,val module:String,val under:String,val by:String,val licence:String,val source:String,val en:String,val ms:String)
    internal val libraries=listOf(
        Library("Jetpack Compose","androidx.compose.ui:ui",LIST+"LIBRARIES","Google","Apache-2.0","https://github.com/androidx/androidx","Draws the screens of Aksara.","Melukis skrin Aksara."),
        Library("Ktor","io.ktor:ktor-client-core",LIST+"LIBRARIES","JetBrains","Apache-2.0","https://github.com/ktorio/ktor","Network requests.","Permintaan rangkaian."),
        Library("Media3","androidx.media3:media3-exoplayer",LIST+"LIBRARIES","Google","Apache-2.0","https://github.com/androidx/media","Plays audio and video.","Memainkan audio dan video."),
        Library("OkHttp","com.squareup.okhttp3:okhttp",LIST+"LIBRARIES","Square","Apache-2.0","https://github.com/square/okhttp","Network connections.","Sambungan rangkaian."),
        Library("ONNX Runtime","com.microsoft.onnxruntime:onnxruntime-android","sherpa-onnx","Microsoft","MIT","https://github.com/microsoft/onnxruntime","Runs the speech and Memory models on this phone.","Menjalankan model suara dan Memory dalam telefon ini."),
        Library("Termux terminal","com.termux.termux-app:terminal-view","Cortex","Termux","Apache-2.0","https://github.com/termux/termux-app","The terminal view of Code.","Paparan terminal Code."))
    /** Works that also use something which hangs from another. */
    private val also=listOf("Shaiful Ridhwan" to "Muse.ai","Editor" to "Silero VAD","E5-Small" to "ONNX Runtime","Editor" to LIST+"MODULES","Warden" to LIST+"MODULES","Mochy" to "Media3")
    fun kind(group:String)=when(group){"apps"->GraphKind.APP;"models"->GraphKind.MODEL;"engines"->GraphKind.ENGINE;"design"->GraphKind.DESIGN;else->GraphKind.TOOL}
    /** Names that say at a glance what a work is, where its own is a description. */
    private val names=mapOf("Victoria Rubin" to "Sara","Provider marks" to "Service marks","Tiny Malaysian STT Transducer" to "Malaysian STT","Bergamot translation models" to "Bergamot",
        "DM Sans, Inter, JetBrains Mono, Manrope and Space Grotesk" to "Fonts","Tesseract language data" to "Tesseract","SmolLM2-135M-Instruct" to "SmolLM2","Hugging Face Tokenizers" to "Tokenizers",
        "LLVM C++ runtime" to "LLVM runtime","Tor for Android" to "Tor")
    private fun short(name:String)=name.substringBefore(" with ").substringBefore(" for Media3").substringBefore(", ").substringBefore(" and ").removePrefix("DuckDuckGo ")

    /** A licence in the few letters that a web has room for. */
    fun licence(said:String)=Regex("-only|-or-later| WITH .*?(?= AND |$)| or none.*|;.*| / .*").replace(said,"").replace(" AND ",", ").replace(" OR ",", ").replace("BSD-3-Clause","BSD-3").let{if(it=="Free with attribution")"Attribution" else it}
    private fun by(origin:String)=origin.removeSuffix(" contributors")
    /** Long credits go on as many lines as they need; no name in them is left out. */
    private fun rows(text:String):List<String> {
        val rows=ArrayList<String>();text.split(", ").forEach{word->if(rows.isNotEmpty()&&rows.last().length+word.length+2<=WIDE)rows[rows.lastIndex]+=", $word" else rows+=word};return rows
    }
    private const val WIDE=24
    /** One line under a work that hangs from another, two under one that hangs from Aksara. */
    private fun lines(licence:String,by:String,hub:Boolean)=if(!hub&&licence.length+by.length+3<=28)listOf(listOf(licence,by).filter{it.isNotBlank()}.joinToString(" · ")) else rows(licence)+(if(by.isBlank())emptyList() else rows(by))
    private fun homeOf(list:OpenSourceList)=if(list==OpenSourceList.LIBRARIES)"Maven" else ""

    fun build(inventory:OpenSourceInventory,parts:List<OpenSourceEntry>,english:Boolean):Graph {
        val graph=GraphBuilder();val works=inventory.components.map{it.name}.toSet();val made=parts.groupingBy{it.inside}.eachCount()
        fun put(node:GraphNode,hub:Boolean)=graph.node(GraphArt.dress(node,hub))
        graph.node(GraphNode(AKSARA,AKSARA,GraphKind.SELF,MIDDLE,licence="AGPL-3.0-only",lines=listOf("AGPL-3.0")))
        makers.forEach{put(GraphNode(it.name,it.name,it.kind,0f,lines=if(english)it.en else it.ms),it.under==AKSARA)}
        inventory.components.forEach{work->
            val hub=inside[work.name].let{it==null||it==OWNER};val pieces=made[work.name]?:0
            val said=licence(work.license)+(if(pieces==0)"" else if(english)" · $pieces part"+(if(pieces==1)"" else "s") else " · $pieces bahagian")
            val name=names[work.name]?:short(work.name);val maker=by(work.origin).takeIf{it!=name}.orEmpty()
            val credits=if(work.name==SARA)listOf("$said · ${by(work.origin)}")+(if(english)listOf("Aksara's own 3D engine","Face, lips, dance, camera") else listOf("Enjin 3D Aksara sendiri","Wajah, bibir, tari, kamera")) else lines(said,maker,hub)
            put(GraphNode(work.name,name,kind(work.group),0f,licence=work.license,lines=credits),hub)
        }
        lists.forEach{(list,owner)->
            val count=inventory.counts[list]?:0
            if(count>0&&(owner==AKSARA||owner in works))put(GraphNode(LIST+list.name,listNames[list]?:if(english)list.en else list.ms,GraphKind.MANY,0f,count=count,
                lines=listOf(if(list==OpenSourceList.MODULES)(if(english)"$count modules" else "$count modul") else if(english)"$count packages" else "$count pakej",homeOf(list)).filter{it.isNotBlank()}),owner==AKSARA)
        }
        libraries.forEach{put(GraphNode(it.name,it.name,GraphKind.ENGINE,0f,licence=it.licence,lines=lines(it.licence,it.by,false)),false)}
        if(inventory.references.isNotEmpty())put(GraphNode(DATA,if(english)"Data sources" else "Sumber data",GraphKind.SHARED,0f,lines=listOf(inventory.references.size.toString()+(if(english)" services" else " perkhidmatan"))),true)

        makers.forEach{graph.link(it.under,it.name,far=it.under!=AKSARA)}
        inventory.components.forEach{work->graph.link(inside[work.name]?.takeIf{it in works||it==OWNER}?:AKSARA,work.name,far=inside[work.name]==OWNER)}
        lists.forEach{(list,owner)->graph.link(owner,LIST+list.name)}
        libraries.forEach{graph.link(it.under,it.name)}
        graph.link(AKSARA,DATA)
        // The parts of a work hang in its own web; the whole web says how many there are and shows the best known.
        parts.filter{it.inside in works}.forEach{part->
            val id=if(part.name in works)part.name+" · "+part.inside else part.name;val shown=part.name in known
            put(GraphNode(id,part.name,GraphKind.PART,0f,licence=part.license,lines=lines(licence(part.license),if(shown)journalRepository(part.source)?.first.orEmpty() else "",false),inner=!shown),false);graph.link(part.inside,id)}
        inventory.references.forEach{graph.node(GraphNode(DATA+":"+it.name,it.name,GraphKind.SHARED,2f,lines=rows(it.origin),inner=true));graph.link(DATA,DATA+":"+it.name)}
        crafts.forEach{val id=CRAFT+":"+it.of+":"+it.en;graph.node(GraphNode(id,if(english)it.en else it.ms,GraphKind.PART,2.5f,lines=listOf(if(english)it.shortEn else it.shortMs),inner=true));graph.link(it.of,id)}
        also.forEach{(from,to)->graph.link(from,to,near=true,far=from==OWNER)}
        return graph.build()
    }
    const val MIDDLE=20f
    /** All that a card can say something about, by the id of its node. */
    fun cards(inventory:OpenSourceInventory):Map<String,OpenSourceComponent> =
        makers.associate{it.name to OpenSourceComponent(it.name,"","","",MAKERS,it.aboutEn,it.aboutMs)}+
        libraries.associate{it.name to OpenSourceComponent(it.name,it.by,it.licence,it.source,"engines",it.en,it.ms)}+
        crafts.associate{(CRAFT+":"+it.of+":"+it.en) to OpenSourceComponent(it.en,"","","",CRAFT,it.sayEn,it.sayMs)}+
        inventory.references.associate{(DATA+":"+it.name) to OpenSourceComponent(it.name,it.origin,"",it.source,DATA,it.descriptionEn,it.descriptionMs)}+
        inventory.components.associateBy{it.name}
    /** Works and parts by name, for what Explore says about where something comes from. */
    fun all(inventory:OpenSourceInventory,parts:List<OpenSourceEntry>):Map<String,OpenSourceComponent> =
        parts.associate{it.name to OpenSourceComponent(it.name,journalRepository(it.source)?.first.orEmpty(),it.license,it.source,"parts","","")}+cards(inventory)
}

/** Licences by family, as they decide what may be done with a work. */
internal enum class LicenceFamily(val label:String){GPL("GPL"),MIT("MIT"),APACHE("Apache"),MPL("MPL"),OTHER("");
    companion object{fun of(licence:String)=when{"GPL" in licence->GPL;"MPL" in licence->MPL;"MIT" in licence->MIT;"Apache" in licence->APACHE;else->OTHER}}}

/** How the parts of Aksara work together. A direct link is one part using another; a shared one is an engine that several use. */
internal object ExploreGraph {
    internal data class Part(val id:String,val kind:GraphKind,val en:String,val ms:String,val module:String="",val route:String="",
        /** A few words under the name; where there are none, who made the [work] of the Journal that it is. */
        val short:String="",val pendek:String="",val work:String="")
    val parts=listOf(
        Part("Aksara",GraphKind.SELF,"Everything in one app.","Semuanya dalam satu aplikasi.",short=SourceGraph.OWNER,pendek=SourceGraph.OWNER),
        Part("Chat",GraphKind.FEATURE,"Ask, attach and act in your own words.","Tanya, lampir dan lakukan dengan ayat sendiri.",route="chat",short="Ask and act",pendek="Tanya dan lakukan"),
        Part("Voice Chat",GraphKind.FEATURE,"Talk with Aksara. Stop ends the conversation.","Berbual dengan Aksara. Stop menamatkan perbualan.",route="voice",short="Talk with Aksara",pendek="Berbual dengan Aksara"),
        Part("Memory",GraphKind.FEATURE,"What Aksara remembers, on this phone.","Apa yang Aksara ingat, dalam telefon ini.",route="settings:core-memory",short="On this phone",pendek="Dalam telefon ini"),
        Part("Live Translation",GraphKind.FEATURE,"Translates what is said.","Menterjemah apa yang disebut.",short="Spoken translation",pendek="Terjemahan pertuturan"),
        Part("Bisik",GraphKind.FEATURE,"The mascot of Aksara.","Maskot Aksara.",short="Mascot of Aksara",pendek="Maskot Aksara"),
        Part("Journal",GraphKind.FEATURE,"The open source works inside Aksara.","Karya sumber terbuka dalam Aksara.",short="Open source works",pendek="Karya sumber terbuka"),
        Part("Cortex",GraphKind.CORTEX,"Ubuntu in the app, for real work.","Ubuntu dalam aplikasi, untuk kerja sebenar.",route="cortex",short="Ubuntu workstation",pendek="Stesen kerja Ubuntu",work="Cortex"),
        Part("Mochy",GraphKind.APP,"Music, lyrics and downloads.","Muzik, lirik dan muat turun.","music",short="Music and lyrics",pendek="Muzik dan lirik",work="Mochy"),
        Part("Stream",GraphKind.APP,"Videos and channels.","Video dan saluran.","streaming",short="Video",pendek="Video",work="Stream"),
        Part("Editor",GraphKind.APP,"Edits video on several tracks.","Menyunting video pada beberapa trek.","editor",short="Video editing",pendek="Suntingan video",work="Editor"),
        Part("Studio",GraphKind.APP,"Makes images and video from a prompt.","Menghasilkan imej dan video daripada prompt.","studio",short="Images, video",pendek="Imej, video"),
        Part("Today",GraphKind.APP,"Weather, prayer times and the date.","Cuaca, waktu solat dan tarikh.","today",short="Weather, prayer",pendek="Cuaca, solat"),
        Part("Crypto",GraphKind.APP,"Prices and headlines.","Harga dan tajuk berita.","crypto",short="Prices, headlines",pendek="Harga, berita"),
        Part("Browser",GraphKind.APP,"The web, with ads blocked.","Web, dengan iklan disekat.","browser",short="Ads blocked",pendek="Iklan disekat",work="Browser"),
        Part("Warden",GraphKind.APP,"Blocks network access per app.","Menyekat akses rangkaian setiap aplikasi.","firewall",short="Network control",pendek="Kawalan rangkaian",work="Warden"),
        Part("Gutenberg",GraphKind.APP,"Classic books, read offline.","Buku klasik, dibaca tanpa rangkaian.","gutenberg",short="Classic books",pendek="Buku klasik"),
        Part("Philosophy",GraphKind.APP,"Words of Wisdom with their sources.","Kata hikmah dengan sumbernya.","philosophy",short="Words of Wisdom",pendek="Kata hikmah"),
        Part("Typewriter",GraphKind.APP,"A quiet page to write on.","Halaman tenang untuk menulis.","writing",short="Writing",pendek="Penulisan"),
        Part("Literature",GraphKind.APP,"Puisi Gaya Bebas.","Puisi Gaya Bebas.","literature",short="Puisi",pendek="Puisi"),
        Part("Ordinary Puzzles",GraphKind.APP,"A number logic game.","Permainan logik nombor.","puzzles",short="Number logic",pendek="Logik nombor",work="Ordinary Puzzles"),
        Part("Askesis",GraphKind.ENGINE,"Answers short chats without internet.","Menjawab chat ringkas tanpa internet.",work="SmolLM2-135M-Instruct",short="Offline chat",pendek="Chat tanpa internet"),
        Part("E5-Small",GraphKind.ENGINE,"Finds Memory by meaning, on this phone.","Mencari Memory ikut maksud, dalam telefon ini.",work="E5-Small"),
        Part("Sara",GraphKind.ENGINE,"The character of the voice.","Watak bagi suara.",work="Victoria Rubin"),
        Part("sherpa-onnx",GraphKind.ENGINE,"Runs speech recognition on this phone.","Menjalankan pengecaman suara dalam telefon ini.",work="sherpa-onnx"),
        Part("TranslateKit",GraphKind.ENGINE,"Runs the translation models.","Menjalankan model terjemahan.",work="DuckDuckGo TranslateKit"),
        Part("llama.cpp",GraphKind.ENGINE,"Runs Askesis on this phone.","Menjalankan Askesis dalam telefon ini.",work="llama.cpp"),
        Part("whisper.cpp",GraphKind.ENGINE,"Writes captions in Editor.","Menulis kapsyen dalam Editor.",work="whisper.cpp"),
        Part("Kuromoji",GraphKind.ENGINE,"Reads Japanese lyrics in Mochy.","Membaca lirik Jepun dalam Mochy.",work="Kuromoji with the IPADIC dictionary"),
        Part("firestack",GraphKind.ENGINE,"Filters network traffic in Warden.","Menapis trafik rangkaian dalam Warden.",work="firestack"),
        Part("DB-IP Lite",GraphKind.ENGINE,"Places IP addresses on a map in Warden.","Meletakkan alamat IP pada peta dalam Warden.",work="DB-IP Lite and Natural Earth"),
        Part("OpenCode",GraphKind.ENGINE,"The coding agent in Code.","Ejen pengaturcaraan dalam Code.",work="OpenCode"),
        Part("Ubuntu",GraphKind.ENGINE,"The Linux workstation.","Stesen kerja Linux.",short="Canonical",pendek="Canonical"),
        Part("GitHub CLI",GraphKind.ENGINE,"GitHub from the command line.","GitHub melalui baris arahan.",work="GitHub CLI"),
        Part("SSH",GraphKind.ENGINE,"Workspaces on other computers.","Ruang kerja pada komputer lain.",short="Other computers",pendek="Komputer lain"),
        Part("Cortex Doctor",GraphKind.ENGINE,"Checks the workstation.","Menyemak stesen kerja.",short="Self check",pendek="Semak diri"),
        Part("ILMU",GraphKind.SHARED,"The main provider, by YTL AI Labs.","Provider utama, oleh YTL AI Labs.",short="YTL AI Labs",pendek="YTL AI Labs"),
        Part("Silero VAD",GraphKind.SHARED,"Hears when someone starts and stops speaking.","Mengesan bila seseorang mula dan berhenti bercakap.",work="Silero VAD"),
        Part("FFmpeg",GraphKind.SHARED,"Reads and writes media.","Membaca dan menulis media.",work="FFmpeg decoder for Media3, Jellyfin"),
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
    /** The part that a work of the Journal is, where it is one. */
    fun partOf(work:String)=parts.firstOrNull{it.work==work||it.id==work}?.id
    fun usedBy(id:String)=direct.filter{it.to==id}.map{it.from}+shared.filter{it.from==id}.map{it.to}
    /** What a part shares with others, each with those others. */
    fun sharedWith(id:String)=shared.filter{it.to==id}.map{use->use.from to shared.filter{it.from==use.from&&it.to!=id}.map{it.to}}.filter{it.second.isNotEmpty()}
    /** Who made a part, when it is a work of the Journal. */
    fun work(id:String,works:Map<String,OpenSourceComponent>)=part(id)?.work?.takeIf{it.isNotBlank()}?.let(works::get)
    fun build(works:Map<String,OpenSourceComponent> = emptyMap(),english:Boolean=true):Graph {
        val graph=GraphBuilder()
        parts.forEach{part->val node=GraphNode(part.id,part.id,part.kind,SourceGraph.MIDDLE);graph.node(if(part.kind==GraphKind.SELF)node else GraphArt.dress(node,part.kind!=GraphKind.ENGINE))}
        parts.filter{it.kind==GraphKind.FEATURE||it.kind==GraphKind.APP||it.kind==GraphKind.CORTEX}.forEach{graph.link("Aksara",it.id)}
        direct.forEach{graph.link(it.from,it.to,sayEn=it.en,sayMs=it.ms)}
        shared.forEach{graph.link(it.from,it.to,near=true,sayEn=it.en,sayMs=it.ms)}
        return graph.build{node,links->
            val part=checkNotNull(part(node.id));val said=(if(english)part.short else part.pendek).ifBlank{work(node.id,works)?.origin?.removeSuffix(" contributors").orEmpty()}
            // The link to the middle is not one that says anything.
            val uses=links-(if(node.kind==GraphKind.FEATURE||node.kind==GraphKind.APP||node.kind==GraphKind.CORTEX)1 else 0)
            val count=when{node.kind==GraphKind.SHARED->if(english)"$uses uses" else "$uses kegunaan"
                node.kind==GraphKind.ENGINE||node.kind==GraphKind.SELF||uses==0->"";else->if(english)"$uses link"+(if(uses==1)"" else "s") else "$uses pautan"}
            node.copy(lines=listOf(said,count).filter{it.isNotBlank()})
        }
    }
}
