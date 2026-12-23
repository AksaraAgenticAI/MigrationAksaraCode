package my.aksara.nativeapp.feature.today

/** Offline answers from the tutorial registry. No network or execution side effects. */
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
    /** Null unless [question] explicitly asks for the tutorial. */
    fun answer(question:String,english:Boolean):String?{
        val q=question.trim()
        val prefix=Regex("""^(?:tutorial|panduan aksara|cara guna aksara)\s*:\s*(.*)$""",RegexOption.IGNORE_CASE).matchEntire(q)
        val topic=prefix?.groupValues?.get(1)?:if(q.equals("tutorial aksara",true)||q.equals("aksara tutorial",true)||q.equals("aksara ai tutorial",true))"" else return null
        fun t(en:String,ms:String)=if(english)en else ms
        if(topic.isBlank())return "**Aksara Tutorial**\n\n"+TutorialRegistry.categoriesForLanguage(english).joinToString("\n"){"- "+it.title}+
            t("\n\nType tutorial: followed by a feature name for the on-device guide. No command is run.","\n\nTaip tutorial: nama fungsi untuk panduan setempat. Tiada arahan dijalankan.")
        val hits=TutorialRegistry.search(topic,english).take(3)
        if(hits.isEmpty())return t("No matching guide in the registry. Type tutorial aksara for the category list.","Tiada panduan sepadan dalam registry. Taip tutorial aksara untuk senarai kategori.")
        return hits.joinToString("\n\n"){h->val l=h.lesson;"**"+l.title+"**\n"+l.purpose+t("\n\nHow: ","\n\nCara: ")+l.steps+"\nEngine: "+l.engine+
            t("\nRequires: ","\nKeperluan: ")+l.requirements.joinToString{it.name}.ifBlank{t("Nothing specific","Tiada keperluan khas")}+
            (if(l.examples.isEmpty())"" else t("\nExamples:\n","\nContoh:\n")+l.examples.joinToString("\n"){"- "+it.text})+
            (if(l.trouble.isBlank())"" else t("\nIf it fails: ","\nJika gagal: ")+l.trouble)
        }+t("\n\nGuide ","\n\nPanduan ")+TutorialRegistry.VERSION+t(" · offline · no task was run."," · offline · tiada tugasan dijalankan.")
    }
}
