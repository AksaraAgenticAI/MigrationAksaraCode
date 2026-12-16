package my.aksara.nativeapp.feature.today

import my.aksara.nativeapp.feature.chat.AutonomousCore
import my.aksara.nativeapp.feature.chat.AutonomousTaskQueue
import my.aksara.nativeapp.feature.chat.AutonomousVideo

/** Offline intent matching and command construction. No network or execution side effects. */
internal object TutorialIntelligence {
    private val filler=setOf("aku","saya","nak","mahu","boleh","kau","tolong","macam","mana","cara","untuk","yang","ni","tu","buat","guna","how","to","a","the","can","i")
    private val synonyms=mapOf(
        "video" to setOf("animasi","animation","render","ffmpeg","mp4","motion"),
        "gambar" to setOf("imej","image","foto","studio","ilustrasi","flux"),
        "audio" to setOf("suara","voice","tts","wav","narasi","sound"),
        "excel" to setOf("xlsx","spreadsheet","jadual","csv","inventori"),
        "pptx" to setOf("powerpoint","presentation","slaid","slides","pembentangan"),
        "coding" to setOf("kod","code","program","programming","opencode","skrip","software","aplikasi"),
        "sambung" to setOf("resume","recovery","checkpoint","pulih","recover"),
        "queue" to setOf("barisan","priority","tugasan","pause","continue","scheduler"),
        "error" to setOf("gagal","ralat","troubleshooting","timeout","sangkut"),
        "internet" to setOf("network","rangkaian","online","sambungan"),
        "background" to setOf("notifikasi","foreground","screen","latar"),
        "kajian" to setOf("research","kaji","selidik","sumber","bukti"),
        "fail" to setOf("file","artifak","artifact","eksport","save","share"),
        "pakej" to setOf("package","setup","dependency","apt","install","pasang"),
        "memori" to setOf("memory","recall","ingatan","privasi","privacy"),
        "provider" to setOf("routing","fallback","adaptive","gemini","groq","benchmark"))
    private fun words(text:String)=text.lowercase(java.util.Locale.ROOT).split(Regex("[^\\p{L}\\p{N}_]+")).filter{it.isNotBlank()}
    private fun related(word:String)=setOf(word)+synonyms.filter{(k,v)->word==k||word in v}.flatMap{(k,v)->v+k}
    fun search(query:String,english:Boolean=false):List<TutorialRegistry.Hit>{
        val tokens=words(query).filterNot{it in filler}.distinct()
        val all=TutorialRegistry.categoriesForLanguage(english).flatMap{c->c.lessons.map{TutorialRegistry.Hit(c,it)}}
        if(tokens.isEmpty())return all
        val normalized=query.trim().lowercase(java.util.Locale.ROOT)
        return all.mapNotNull{h->
            val l=h.lesson
            val title=words(l.title).toSet()
            val category=words(h.category.title).toSet()
            val original=if(english)TutorialRegistry.lessons.firstOrNull{it.id==l.id} else null
            val body=words(listOf(l.purpose,l.steps,l.engine,l.keywords,l.trouble,l.examples.joinToString(" "){it.text},original?.title.orEmpty(),original?.purpose.orEmpty(),original?.steps.orEmpty()).joinToString(" ")).toSet()
            val per=tokens.map{t->val variants=related(t);when{
                t in title->12;t in category->7;t in body->5
                variants.any{it in title}->6;variants.any{it in category}->4;variants.any{it in body}->2
                else->0
            }}
            if(per.none{it>0})null else h to (per.sum()+per.count{it>0}*3+(if(l.title.lowercase(java.util.Locale.ROOT).contains(normalized))20 else 0))
        }.sortedWith(compareByDescending<Pair<TutorialRegistry.Hit,Int>>{it.second}.thenBy{it.first.lesson.id}).map{it.first}
    }
    enum class Builder(val label:String){ VIDEO("Video"),PDF("PDF"),DOCX("DOCX"),XLSX("Excel"),PPTX("PPTX"),JSON("JSON"),IMAGE("Studio"),RESEARCH("Research"),PROJECT("Project"),TEAM("Team"),PYTHON("Python") }
    data class Request(val type:Builder,val subject:String,val seconds:Int=10,val resolution:String="720p",val fps:Int=24,val ratio:String="16:9")
    fun builderNeeds(type:Builder):Set<TutorialRegistry.Need>{
        val native=TutorialRegistry.Need.NATIVE
        val internet=TutorialRegistry.Need.INTERNET
        val kali=TutorialRegistry.Need.KALI
        return when(type){
            Builder.VIDEO->setOf(native,kali,TutorialRegistry.Need.FFMPEG)
            Builder.PYTHON->setOf(native,kali,TutorialRegistry.Need.PYTHON)
            Builder.PROJECT->setOf(native,internet,kali)
            Builder.TEAM->setOf(native,internet,kali,TutorialRegistry.Need.HERMES,TutorialRegistry.Need.OPENCODE)
            Builder.IMAGE->setOf(native,internet,TutorialRegistry.Need.STUDIO)
            else->setOf(native,internet)
        }
    }
    fun build(r:Request):String{
        val topic=r.subject.trim()
        require(topic.isNotBlank()){ "Masukkan topik, objektif atau kod dahulu." }
        require(topic.length<=2000&&!topic.contains('\u0000')){"Topik mesti tidak melebihi 2000 aksara dan bebas aksara NUL."}
        val command=when(r.type){
            Builder.VIDEO->{
                require(r.seconds in 1..300&&r.resolution in AutonomousVideo.resolutions&&r.fps in AutonomousVideo.frameRates&&r.ratio in AutonomousVideo.ratios){"Pilih durasi 1–300 saat, 720p/1080p, 24/30 FPS dan nisbah 16:9/9:16."}
                require(!topic.contains('\n')&&!topic.contains('\r')){"Subjek video mesti satu baris."}
                val objective="buat video animasi "+topic+" "+r.seconds+" saat "+r.resolution+" "+r.fps+" FPS "+r.ratio
                val profile=AutonomousVideo.mediaProfile(objective)
                val short=if(r.resolution=="720p")720 else 1080
                val long=if(short==720)1280 else 1920
                require(profile.seconds==r.seconds&&profile.fps==r.fps&&profile.width==(if(r.ratio=="16:9")long else short)&&profile.height==(if(r.ratio=="9:16")long else short)){"Subjek mengandungi parameter bercanggah; masukkan subjek sahaja."}
                if(AutonomousCore.parse("/agent "+objective).agent==AutonomousCore.Agent.MEDIA_AGENT)"/agent run media: "+objective else {AutonomousVideo.spec(objective);"/agent video: "+objective}
            }
            Builder.RESEARCH->"/agent project: kaji "+topic+" dan hasilkan PDF serta PPTX"
            Builder.PROJECT->"/agent run project: "+topic
            Builder.TEAM->"/agent run team: "+topic
            Builder.PYTHON->"/agent run python: "+topic
            Builder.IMAGE->"/agent image: "+topic
            else->"/agent "+r.type.name.lowercase(java.util.Locale.ROOT)+": "+topic
        }
        AutonomousCore.parse(command)
        return command
    }
    data class Check(val lesson:String,val command:String,val result:String,val detail:String)
    fun check(example:TutorialRegistry.Example):Pair<String,String>{
        val q=example.text
        return try{
            when(example.route){
                TutorialRegistry.Route.STATUS->{require(AutonomousCore.isStatus(q));"PASS" to "Status parser"}
                TutorialRegistry.Route.CONTROL->{require(AutonomousTaskQueue.isControl(q));"PASS" to "Queue control parser"}
                TutorialRegistry.Route.AGENT->{val task=AutonomousCore.parse(q);"PASS" to (task.agent.name+" / "+(task.kind?.name?:"AUTO"))}
                TutorialRegistry.Route.TEMPLATE->{
                    val id="12345678-1234-1234-1234-123456789abc"
                    val command=q.replace(Regex("ID_(?:PROJEK|QUEUE|ARTIFAK|VIDEO)"),id)
                    if(command.startsWith("/agent artifact:"))"MANUAL" to "Artifact lookup memerlukan ID sebenar"
                    else{AutonomousCore.parse(command);"PASS" to "Template parser; ID sebenar diperlukan"}
                }
                else->"MANUAL" to "Laluan chat/UI; uji dengan pengguna"
            }
        }catch(e:Exception){"FAIL" to (e.message?:"Parser menolak contoh").take(180)}
    }
    fun checks():List<Check> = TutorialRegistry.lessons.flatMap{l->l.examples.map{e->val (result,detail)=check(e);Check(l.title,e.text,result,detail)}}
    fun answer(question:String):String?{
        val q=question.trim()
        val prefix=Regex("""^(?:tutorial|panduan aksara|cara guna aksara)\s*:\s*(.*)$""",RegexOption.IGNORE_CASE).matchEntire(q)
        val topic=prefix?.groupValues?.get(1)?:if(q.equals("tutorial aksara",true)||q.equals("aksara tutorial",true)||q.equals("aksara ai tutorial",true))"" else return null
        if(topic.isBlank())return "**Aksara Tutorial · Master the Intelligence**\n\n"+TutorialRegistry.categories.joinToString("\n"){"- "+it.title}+"\n\nTaip tutorial: nama fungsi untuk panduan setempat. Tiada arahan dijalankan."
        val hits=search(topic).take(3)
        if(hits.isEmpty())return "Tiada panduan sepadan dalam registry. Buka Aksara Tutorial untuk kategori lengkap."
        return hits.joinToString("\n\n"){h->val l=h.lesson;"**"+l.title+"**\n"+l.purpose+"\n\nCara: "+l.steps+"\nEngine: "+l.engine+"\nKeperluan: "+l.requirements.joinToString{it.name}.ifBlank{"Tiada keperluan khas"}+
            (if(l.examples.isEmpty())"" else "\nContoh:\n"+l.examples.joinToString("\n"){"- "+it.text})+
            (if(l.trouble.isBlank())"" else "\nJika gagal: "+l.trouble)
        }+"\n\nPanduan "+TutorialRegistry.VERSION+" · offline · tiada tugasan dijalankan."
    }
    data class Fix(val title:String,val symptoms:Set<String>,val lesson:String,val advice:String,val command:String?=null)
    val fixes=listOf(
        Fix("Provider / kuota",setOf("429","quota","rate","limit","provider"),"routing","Refresh Adaptive AI dan semak provider. Jangan ulang benchmark berkali-kali.","status adaptive ai"),
        Fix("Authentication",setOf("401","403","auth","api","key"),"providers","Semak konfigurasi backend atau provider agent; jangan tampal API key ke chat.","status adaptive ai"),
        Fix("Backend / Internet",setOf("timeout","offline","internet","backend","network"),"runtime-status","Semak sambungan dan status gateway. Retry hanya apabila sesuai.","/agent diagnostics"),
        Fix("Linux / dependency",setOf("kali","cortex","ubuntu","ffmpeg","python","binary","dependency","package","apt"),"packages","Semak runtime Linux semasa dan binari dikesan sebelum setup.","/agent skills"),
        Fix("Agent",setOf("hermes","opencode","team","agent","uid","ownership"),"team","Semak slot agent, View Logs, pemasangan dan provider masing-masing. Jangan ulang repair jika ralat ownership berulang.","/agent capabilities"),
        Fix("RAM / thermal / storage",setOf("ram","thermal","storan","storage","memory","heat"),"monitor","Kurangkan resolusi, durasi atau tugas serentak; semak sumber telefon.","/agent diagnostics"),
        Fix("Background / notifikasi",setOf("notification","notifikasi","background","stop","screen"),"background-agent","Semak kebenaran notifikasi, had OS dan tetapan bateri.","/agent status"),
        Fix("Queue / recovery",setOf("queue","checkpoint","resume","partial","interrupted"),"recovery","Semak ID dan state; jangan ulang tindakan luar secara membuta tuli.","/agent queue status"),
        Fix("Fail / eksport",setOf("artifact","artifak","fail","file","zip","export"),"artifacts","Semak indeks artifak dan ruang storan. Gunakan Fail individu pada bundle.","/agent artifacts"))
    fun fixes(query:String):List<Fix>{val tokens=words(query);return if(tokens.isEmpty())fixes else fixes.filter{f->tokens.any{it in f.symptoms}||f.title.lowercase(java.util.Locale.ROOT).contains(query.lowercase(java.util.Locale.ROOT))}}
    val changelog=listOf(
        "Unified Runtime V25" to "Queue, foreground chat, checkpoint, notifikasi, fail individu dan provider benchmark.",
        "Autonomous Workspace V7–V15" to "Project DAG, native Office exports, research, agent teams dan Studio pipeline.",
        "Autonomous Master V6" to "Dynamic scene, Python runtime dan advanced media execution.",
        "Tutorial V1–V10" to "Kad Today, jam/cuaca gabungan, registry offline, carian, contoh dan draf chat.",
        "Tutorial V11–V20" to "Intent search, command builder, readiness, guided steps, troubleshooting, local knowledge dan parser checks.",
        "Tutorial V21" to "Kad jam dan cuaca berasingan, glyph tutorial khusus, validasi input, panduan setup mengikut jenis arahan dan bacaan tutorial scroll berterusan tanpa butang langkah.")
}
